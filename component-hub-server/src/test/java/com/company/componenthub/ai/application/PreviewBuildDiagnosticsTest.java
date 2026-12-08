package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class PreviewBuildDiagnosticsTest {
    @Test void redactsCredentialsBeforeSummaryAndPersistence() throws Exception {
        String text = "https://alice:secretpw@npm.local/pkg?token=querysecret\n_authToken=npm_secret\nAuthorization: Bearer abc.secret.xyz\npassword=passwd";
        assertThat(PreviewBuildDiagnostics.redact(text)).doesNotContain("secretpw", "querysecret", "npm_secret", "abc.secret.xyz", "passwd").contains("[REDACTED]");
        assertThat(PreviewBuildDiagnostics.summary(text)).doesNotContain("abc.secret.xyz");
    }
    @Test void classifiesCommonInstallationFailures() {
        assertThat(PreviewBuildDiagnostics.hint("npm error code EUSAGE")).contains("锁文件");
        assertThat(PreviewBuildDiagnostics.hint("ERR_PNPM_OUTDATED_LOCKFILE")).contains("锁文件");
        assertThat(PreviewBuildDiagnostics.hint("YN0028 lockfile would be modified")).contains("锁文件");
        assertThat(PreviewBuildDiagnostics.hint("error Your lockfile needs to be updated, but yarn was run with --frozen-lockfile.")).contains("锁文件", "strict-lockfile");
        assertThat(PreviewBuildDiagnostics.hint("npm ERESOLVE")).contains("peerDependencies");
        assertThat(PreviewBuildDiagnostics.hint("npm error E401")).contains("认证失败");
        assertThat(PreviewBuildDiagnostics.hint("npm error ENOTFOUND")).contains("DNS");
        assertThat(PreviewBuildDiagnostics.hint("npm error EPERM")).contains("写权限");
    }
    @Test void distinguishesTarball404FromUrlDigitsAndAuthenticationFailures() {
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("https://npm.internal:40321/pkg.tgz: Request failed \"404 Not Found\"")).isTrue();
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("HTTP/1.1 404 pkg.tgz")).isTrue();
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("npm E404 tarball missing")).isTrue();
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("error EAI_AGAIN https://npm.internal:40461/pkg.tgz")).isFalse();
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("https://npm.internal/404/pkg.tgz: Request failed \"403 Forbidden\"")).isFalse();
        assertThat(PreviewBuildDiagnostics.isTarballNotFound("404 Not Found package metadata")).isFalse();
        assertThat(PreviewBuildDiagnostics.hint("error pkg-6.26.0.tgz: Request failed \"404 Not Found\""))
                .contains("resolved", "dist.tarball", "仓库管理员");
    }
    @Test void prioritizesYarnFatalErrorOverNodeAndNodeSassWarnings() {
        String output = "(node:11444) [DEP0169] DeprecationWarning: url.parse()\n"
                + "warning node-sass@4.14.1: no longer supported\n".repeat(150)
                + "error Your lockfile needs to be updated, but yarn was run with --frozen-lockfile.\n"
                + "yarn install v1.22.19\n[1/5] Validating package.json...\n[2/5] Resolving packages...\n";
        assertThat(PreviewBuildDiagnostics.installationSummary(output)).contains("Your lockfile needs to be updated", "--frozen-lockfile")
                .doesNotContain("node-sass", "DeprecationWarning", "Validating package.json");
        assertThat(PreviewBuildDiagnostics.installationSummary(output).length()).isLessThan(500);
    }

    @Test void summarizesErrorLinesAndRetainsRedactionAndUnknownErrorFallback() {
        String output = "warning deprecated library\n".repeat(100)
                + "\u001b[31mnpm error code E401\u001b[0m\nnpm error Authorization: Bearer abc.secret.xyz\nnpm error help install\n";
        assertThat(PreviewBuildDiagnostics.installationSummary(output)).contains("E401", "[REDACTED]")
                .doesNotContain("abc.secret.xyz", "warning", "help install", "\u001b");
        assertThat(PreviewBuildDiagnostics.installationSummary("Unexpected worker exception")).contains("Unexpected worker exception");
    }
    @Test void limitsOversizedCommandOutputWithExplicitNotice(@TempDir Path root) throws Exception {
        Path log = root.resolve("large.log");
        Files.writeString(log, "x".repeat(8 * 1024 * 1024 + 1));
        assertThat(PreviewBuildDiagnostics.read(log)).endsWith("[日志超过 8MB，后续输出省略]");
    }
}
