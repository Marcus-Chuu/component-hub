package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Rewriting changes npm registry prefixes, never dependency selectors, pinned versions or integrity values. */
class PreviewYarnLockRegistryTest {
    @TempDir Path root;
    private static final String OLD = "http://obsolete.invalid:80/artifactory/api/npm/old-group/";
    private static final String REGISTRY = "https://npm.internal/storages/public-project/virtual-npm/";
    private static final String HASH = "0123456789abcdef0123456789abcdef01234567";
    private static final List<String> COMMAND = List.of("yarn.cmd", "install", "--pure-lockfile", "--registry", REGISTRY);

    private static String entry(String selector, String url) {
        return selector + ":\n  version \"1.2.3\"\n  resolved \"" + url + "#" + HASH
                + "\"\n  integrity sha512-original-integrity\n  dependencies:\n    another-package \"^4.0.0\"\n\n";
    }

    @ParameterizedTest @ValueSource(strings = {"\n", "\r\n"})
    void alignsUnscopedScopedGroupedAndAliasedPackagesWithoutChangingOtherBytes(String newline) throws Exception {
        String source = "# yarn lockfile v1\n\n"
                + entry("\"fixture@^1\", fixture@~1.2.3", OLD + "fixture/-/fixture-1.2.3.tgz")
                + entry("\"@company/upload@^1\"", OLD + "@company%2fupload/-/upload-1.2.3.tgz")
                + entry("\"legacy@npm:fixture@^1\"", OLD + "fixture/-/fixture-1.2.3.tgz");
        source = source.replace("\n", newline);
        Files.writeString(root.resolve("yarn.lock"), source);
        assertThat(PreviewYarnLockRegistry.align(root, COMMAND)).isEqualTo(3);
        assertThat(Files.readString(root.resolve("yarn.lock")))
                .isEqualTo(source.replace(OLD, REGISTRY).replace("@company%2fupload", "@company/upload"));
        assertThat(PreviewYarnLockRegistry.align(root, COMMAND)).isZero();
    }

    @Test
    void changesRegistryPathsEvenWhenTheHostIsTheSameAndHonorsTheActualCommandRegistry() throws Exception {
        String old = "https://npm.internal/artifactory/api/npm/retired/fixture/-/fixture-1.2.3.tgz";
        Files.writeString(root.resolve("yarn.lock"), entry("fixture@1.2.3", old));
        assertThat(PreviewYarnLockRegistry.align(root, List.of("/opt/yarn/bin/yarn", "install", "--pure-lockfile", "--registry=" + REGISTRY))).isEqualTo(1);
        assertThat(Files.readString(root.resolve("yarn.lock"))).contains(REGISTRY + "fixture/-/fixture-1.2.3.tgz");
    }

    @Test
    void preservesCustomTarballsGitFileUrlsAndSignedOrCredentialedDownloads() throws Exception {
        String canonical = OLD + "fixture/-/fixture-1.2.3.tgz";
        String source = entry("\"fixture@https://custom.invalid/fixture/-/fixture-1.2.3.tgz\"", canonical)
                + entry("\"fixture@git+https://git.invalid/project.git\"", canonical)
                + entry("\"fixture@file:../fixture\"", canonical)
                + entry("fixture@1.2.3", "https://downloads.invalid/artifact-1.2.3.tgz")
                + entry("fixture@1.2.3", canonical + "?token=private-value")
                + entry("fixture@1.2.3", canonical.replace("http://", "http://user:password@"));
        Files.writeString(root.resolve("yarn.lock"), source);
        assertThat(PreviewYarnLockRegistry.align(root, COMMAND)).isZero();
        assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(source);
    }

    @Test
    void neverChangesOtherManagersFrozenInstallsOrAnUnspecifiedOrInvalidRegistry() throws Exception {
        String source = entry("fixture@1.2.3", OLD + "fixture/-/fixture-1.2.3.tgz");
        Files.writeString(root.resolve("yarn.lock"), source);
        for (List<String> command : List.of(
                List.of("npm", "install", "--registry", REGISTRY),
                List.of("pnpm", "install", "--registry", REGISTRY),
                List.of("yarn", "install", "--immutable", "--registry", REGISTRY),
                List.of("yarn", "install", "--pure-lockfile", "--frozen-lockfile", "--registry", REGISTRY),
                List.of("yarn", "install", "--pure-lockfile", "--no-lockfile", "--registry", REGISTRY),
                List.of("yarn", "install", "--pure-lockfile"),
                List.of("yarn", "install", "--pure-lockfile", "--registry=https://user:secret@npm.internal/"),
                List.of("yarn", "install", "--pure-lockfile", "--registry=https://npm.internal/?token=secret"))) {
            assertThat(PreviewYarnLockRegistry.align(root, command)).as("%s", command).isZero();
        }
        assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(source);
    }

    @ParameterizedTest @ValueSource(strings = {"success", "failure", "timeout", "interrupted", "strict"})
    void restoresTheSourceLockAfterEveryInstallationOutcome(String outcome) throws Exception {
        String source = entry("fixture@1.2.3", OLD + "fixture/-/fixture-1.2.3.tgz");
        Files.writeString(root.resolve("yarn.lock"), source);
        Files.writeString(root.resolve("package.json"), "{\"packageManager\":\"yarn@1.22.19\"}");
        var properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setStrictLockfile(outcome.equals("strict"));
        properties.setRegistry(REGISTRY);
        properties.setLogDirectory(root.resolve("diagnostics").toString());
        var calls = new AtomicInteger();
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.incrementAndGet();
            assertThat(Files.readString(work.resolve("yarn.lock")))
                    .isEqualTo(outcome.equals("strict") ? source : source.replace(OLD, REGISTRY));
            if (outcome.equals("timeout")) throw new IOException("install timed out");
            if (outcome.equals("interrupted")) throw new InterruptedException();
            return outcome.equals("failure") ? 1 : 0;
        });
        try {
            var notes = installer.ensure(root);
            assertThat(notes.isEmpty()).isEqualTo(outcome.equals("success") || outcome.equals("strict"));
            assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(source);
            assertThat(calls.get()).isEqualTo(1);
            if (outcome.equals("success")) {
                assertThat(installer.ensure(root)).isEmpty();
                assertThat(calls.get()).isEqualTo(1);
            }
        } finally { Thread.interrupted(); }
    }
}
