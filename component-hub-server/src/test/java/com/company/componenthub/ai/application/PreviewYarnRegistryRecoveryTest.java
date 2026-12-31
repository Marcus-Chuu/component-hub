package com.company.componenthub.ai.application;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real Yarn + a local mock registry. Never contacts a company registry or a public fallback. */
class PreviewYarnRegistryRecoveryTest {
    @ParameterizedTest @ValueSource(strings = {"fixture-runtime", "@company/fixture-runtime", "alias"})
    void installsPinnedVersionThroughTheConfiguredRegistryWithoutQueryingTheRetiredHostOrMetadata(
            String dependency, @TempDir Path root) throws Exception {
        String shim = System.getProperty("os.name", "").toLowerCase().contains("win") ? "yarn.cmd" : "yarn";
        Path yarn = Path.of("..", "test-data", "tools", "preview-test-tools", "node_modules", ".bin", shim).toAbsolutePath().normalize();
        assumeTrue(Files.isRegularFile(yarn), "需要可选的 Yarn 1.22.19 本地测试工具");
        String name = dependency.equals("alias") ? "fixture-runtime" : dependency;
        String range = dependency.equals("alias") ? "npm:fixture-runtime@^1.0.0" : "^1.0.0";
        byte[] archive = archive(name);
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(archive));
        var downloads = new AtomicInteger();
        var otherRequests = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String registry = "http://127.0.0.1:" + server.getAddress().getPort() + "/central/";
        String tarball = name + "/-/fixture-runtime-1.0.0.tgz";
        server.createContext("/", exchange -> {
            boolean expected = exchange.getRequestURI().getPath().equals("/central/" + tarball);
            if (expected) downloads.incrementAndGet(); else otherRequests.incrementAndGet();
            byte[] body = expected ? archive : "unexpected metadata request".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(expected ? 200 : 404, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        server.start();
        try {
            Files.writeString(root.resolve("package.json"), "{\"name\":\"fixture-app\",\"version\":\"1.0.0\",\"packageManager\":\"yarn@1.22.19\",\"dependencies\":{\"" + dependency + "\":\"" + range + "\"}}");
            Files.writeString(root.resolve(".yarnrc"), "disable-self-update-check true\nnetwork-timeout 3000\n");
            String lock = "# yarn lockfile v1\n\n\"" + dependency + "@" + range + "\":\n  version \"1.0.0\"\n"
                    + "  resolved \"http://retired.invalid:80/artifactory/api/npm/old/" + tarball + "#" + checksum + "\"\n";
            Files.writeString(root.resolve("yarn.lock"), lock);
            var properties = new PreviewBundleProperties();
            properties.setTrustedBuildEnvironment(true);
            properties.setStrictLockfile(false);
            properties.setRegistry(registry);
            properties.setInstallCommand("\"" + yarn + "\" install");
            properties.setInstallTimeout(Duration.ofSeconds(15));
            properties.setCacheDirectory(root.resolve("cache").toString());
            properties.setLogDirectory(root.resolve("diagnostics").toString());
            var actual = new ProcessPreviewCommandRunner(properties);
            var commands = new ArrayList<List<String>>();
            var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
                commands.add(command);
                return actual.run(command, work, stdin, stdout, stderr, timeout);
            });
            assertThat(installer.ensure(root)).isEmpty();
            assertThat(commands).hasSize(1);
            assertThat(commands.getFirst()).contains("--pure-lockfile", "--ignore-scripts").doesNotContain("--no-lockfile");
            assertThat(downloads.get()).isEqualTo(1);
            assertThat(otherRequests.get()).isZero();
            assertThat(Files.readString(root.resolve("node_modules/" + dependency + "/package.json"))).contains("\"version\":\"1.0.0\"");
            assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(lock);
            assertThat(installer.ensure(root)).isEmpty();
            assertThat(commands).hasSize(1);
        } finally { server.stop(0); }
    }

    @Test
    void resolvesFreshTarballFromTheSameRegistryWithoutChangingSourceLock(@TempDir Path root) throws Exception {
        run(root, true, false);
    }

    @Test
    void reportsGenuinelyMissingTarballAfterExactlyOneRetry(@TempDir Path root) throws Exception {
        run(root, false, false);
    }

    @Test
    void strictModeNeverRetriesWithUnlockedResolution(@TempDir Path root) throws Exception {
        run(root, true, true);
    }

    private void run(Path root, boolean tarballAvailable, boolean strict) throws Exception {
        String shim = System.getProperty("os.name", "").toLowerCase().contains("win") ? "yarn.cmd" : "yarn";
        Path yarn = Path.of("..", "test-data", "tools", "preview-test-tools", "node_modules", ".bin", shim).toAbsolutePath().normalize();
        assumeTrue(Files.isRegularFile(yarn), "需要可选的 Yarn 1.22.19 本地测试工具");
        byte[] archive = archive();
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(archive));
        var oldRequests = new AtomicInteger();
        var metadataRequests = new AtomicInteger();
        var freshRequests = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String registry = "http://127.0.0.1:" + server.getAddress().getPort() + "/registry/";
        String old = registry + "old/fixture-runtime-1.0.0.tgz";
        String fresh = registry + "new/fixture-runtime-1.0.0.tgz";
        server.createContext("/", exchange -> {
            String request = exchange.getRequestURI().getPath();
            int code = 404;
            byte[] body = "not found".getBytes(StandardCharsets.UTF_8);
            if (request.equals("/registry/old/fixture-runtime-1.0.0.tgz")) oldRequests.incrementAndGet();
            else if (request.equals("/registry/fixture-runtime")) {
                metadataRequests.incrementAndGet(); code = 200;
                body = ("{\"name\":\"fixture-runtime\",\"dist-tags\":{\"latest\":\"1.0.0\"},\"versions\":{\"1.0.0\":{"
                        + "\"name\":\"fixture-runtime\",\"version\":\"1.0.0\",\"main\":\"index.js\","
                        + "\"dist\":{\"tarball\":\"" + fresh + "\",\"shasum\":\"" + checksum + "\"}}}}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
            } else if (request.equals("/registry/new/fixture-runtime-1.0.0.tgz")) {
                freshRequests.incrementAndGet();
                if (tarballAvailable) { code = 200; body = archive; }
            }
            exchange.sendResponseHeaders(code, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        server.start();
        try {
            Files.writeString(root.resolve("package.json"), "{\"name\":\"fixture-app\",\"version\":\"1.0.0\",\"packageManager\":\"yarn@1.22.19\",\"dependencies\":{\"fixture-runtime\":\"1.0.0\"}}");
            Files.writeString(root.resolve(".yarnrc"), "disable-self-update-check true\nnetwork-timeout 3000\n");
            String sourceLock = "# yarn lockfile v1\n\nfixture-runtime@1.0.0:\n  version \"1.0.0\"\n  resolved \"" + old + "#" + checksum + "\"\n";
            Files.writeString(root.resolve("yarn.lock"), sourceLock);
            var properties = new PreviewBundleProperties();
            properties.setTrustedBuildEnvironment(true);
            properties.setStrictLockfile(strict);
            properties.setRegistry(registry);
            properties.setInstallCommand("\"" + yarn + "\" install");
            properties.setInstallTimeout(Duration.ofSeconds(15));
            properties.setCacheDirectory(root.resolve("cache").toString());
            properties.setLogDirectory(root.resolve("diagnostics").toString());
            var actual = new ProcessPreviewCommandRunner(properties);
            var commands = new ArrayList<List<String>>();
            var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
                commands.add(command);
                return actual.run(command, work, stdin, stdout, stderr, timeout);
            });
            var notes = installer.ensure(root);
            assertThat(oldRequests.get()).isPositive();
            assertThat(commands).hasSize(strict ? 1 : 2);
            assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(sourceLock);
            if (strict) {
                assertThat(metadataRequests.get()).isZero();
                assertThat(notes).isNotEmpty();
            } else {
                assertThat(commands.get(1)).contains("--no-lockfile", "--ignore-scripts").containsSequence("--registry", registry);
                assertThat(metadataRequests.get()).isPositive();
                assertThat(freshRequests.get()).isPositive();
                if (tarballAvailable) {
                    assertThat(notes).isEmpty();
                    assertThat(Files.readString(root.resolve("node_modules/fixture-runtime/index.js"))).contains("FixtureRuntime");
                    assertThat(installer.ensure(root)).isEmpty();
                    assertThat(commands).hasSize(2);
                } else {
                    assertThat(notes).singleElement().asString().contains("404", "dist.tarball", "仓库管理员");
                    assertThat(root.resolve("node_modules/.component-hub-install")).doesNotExist();
                }
            }
        } finally { server.stop(0); }
    }

    private static byte[] archive() throws Exception {
        return archive("fixture-runtime");
    }

    private static byte[] archive(String name) throws Exception {
        var tar = new ByteArrayOutputStream();
        entry(tar, "package/package.json", "{\"name\":\"" + name + "\",\"version\":\"1.0.0\",\"main\":\"index.js\"}");
        entry(tar, "package/index.js", "module.exports = { name: 'FixtureRuntime' };\n");
        tar.write(new byte[1024]);
        var compressed = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(compressed)) { gzip.write(tar.toByteArray()); }
        return compressed.toByteArray();
    }

    private static void entry(ByteArrayOutputStream tar, String name, String text) throws Exception {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        byte[] header = new byte[512];
        field(header, 0, name);
        field(header, 100, "0000644\0"); field(header, 108, "0000000\0"); field(header, 116, "0000000\0");
        field(header, 124, String.format("%011o", content.length) + "\0"); field(header, 136, "00000000000\0");
        java.util.Arrays.fill(header, 148, 156, (byte) ' '); header[156] = '0';
        field(header, 257, "ustar\0"); field(header, 263, "00");
        int sum = 0; for (byte value : header) sum += value & 0xff;
        field(header, 148, String.format("%06o", sum) + "\0 ");
        tar.write(header); tar.write(content); tar.write(new byte[(512 - content.length % 512) % 512]);
    }

    private static void field(byte[] header, int position, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, header, position, bytes.length);
    }
}
