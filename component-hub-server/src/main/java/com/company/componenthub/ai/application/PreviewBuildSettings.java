package com.company.componenthub.ai.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** 每次构建获取一份不可变配置。Web 端不能指定命令、可执行文件、凭据或开启受信任构建。 */
@Service
public class PreviewBuildSettings {
    private static final ObjectMapper JSON = new ObjectMapper();
    public record Options(String registry, boolean onDemand, boolean legacyPeerDeps, int maxPackages, int failureMinutes) {}
    public record View(Options options, boolean trusted, boolean strict, boolean installing, boolean toolsAvailable) {}
    record Engine(Options options, PreviewBundleProperties config, PreviewCommandRunner runner, PreviewDependencyInstaller installer) {}

    private final CurrentUser user;
    private final AuditService audit;
    private final PreviewBundleProperties base;
    private final Path directory;
    private final Path file;
    private volatile Engine current;

    public PreviewBuildSettings(CurrentUser user, AuditService audit, PreviewBundleProperties base, PreviewRuntimeProperties runtime) throws IOException {
        this.user = user;
        this.audit = audit;
        this.base = base;
        directory = Path.of(runtime.getWorkDirectory()).toAbsolutePath().normalize();
        file = directory.resolve("preview-settings.json");
        Options defaults = new Options(base.getRegistry(), true, true, base.getMaxSpecifiers(), 3);
        try {
            Options options = Files.isRegularFile(file) ? JSON.readValue(file.toFile(), Options.class) : defaults;
            current = engine(validate(options));
        } catch (BusinessException | IOException invalid) {
            LoggerFactory.getLogger(getClass()).warn("预览配置不符合内网要求，已禁止下载，请管理员检查预览设置");
            current = engine(new Options("", true, true, 8, 3));
        }
        LoggerFactory.getLogger(getClass()).info("已启用隔离预览 v2（Vue 2、Vue 3、React，扫描依赖类型归一化），按需安装={}", current.options().onDemand());
    }

    Path directory() { return directory; }
    Engine current() { return current; }

    public View view() {
        admin();
        String tools = current.config().resolvedStyleToolDirectory();
        return new View(current.options(), base.isEnabled() && base.isTrustedBuildEnvironment(), base.isStrictLockfile(),
                current.config().isInstallDependencies(), !tools.isBlank() &&
                java.util.stream.Stream.of("esbuild", "sass", "less", "@vue/compiler-sfc")
                        .allMatch(name -> Files.isRegularFile(Path.of(tools, "node_modules", name, "package.json"))));
    }

    public synchronized View save(Options request) throws IOException {
        var actor = admin();
        Options options = validate(request);
        if (options.registry().isBlank()) throw new BusinessException("PREVIEW_REGISTRY", "请填写内网 npm 镜像");
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "settings-", ".tmp");
        try {
            JSON.writeValue(temp.toFile(), options);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        current = engine(options);
        audit.success(actor.id(), "PREVIEW_SETTINGS_UPDATE", "PREVIEW_SETTINGS", 1L, "更新内网镜像及预览构建策略");
        return view();
    }

    public void clearFailures() {
        var actor = admin();
        current.installer().clearFailures();
        audit.success(actor.id(), "PREVIEW_RETRY", "PREVIEW_SETTINGS", 1L, "清除预览安装失败记录");
    }

    private CurrentUser.UserIdentity admin() {
        var actor = user.required();
        if (!actor.admin()) throw new BusinessException("AUTH_403", "仅管理员可以管理预览设置");
        return actor;
    }

    /** 运维配置的内网域名可直接复用。新增域名须解析到内网，拒绝公网、回环及带凭据地址。 */
    private Options validate(Options request) {
        if (request == null || request.maxPackages() < 1 || request.maxPackages() > 32
                || request.failureMinutes() < 0 || request.failureMinutes() > 30) {
            throw new BusinessException("PREVIEW_SETTINGS", "依赖上限应为 1 到 32，失败缓存应为 0 到 30 分钟");
        }
        String url = request.registry() == null ? "" : request.registry().trim();
        if (!url.isEmpty()) {
            try {
                URI uri = URI.create(url);
                String host = uri.getHost().toLowerCase(Locale.ROOT);
                if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) || uri.getUserInfo() != null
                        || uri.getQuery() != null || uri.getFragment() != null || uri.getPort() > 65535 || url.length() > 512
                        || !uri.getRawPath().matches("[a-zA-Z0-9_./~-]*") || !uri.normalize().equals(uri)
                        || host.equals("registry.npmjs.org") || host.equals("registry.yarnpkg.com") || host.equals("registry.npmmirror.com")) {
                    throw new IllegalArgumentException();
                }
                String provisioned = base.getRegistry().replaceFirst("/+$", "");
                if (!url.replaceFirst("/+$", "").equals(provisioned) || host.matches("[0-9.]+")) {
                    for (var address : java.net.InetAddress.getAllByName(host)) {
                        if (!address.isSiteLocalAddress() && !(address.getAddress().length == 16 && (address.getAddress()[0] & 254) == 252) && !(address.isLoopbackAddress() && url.replaceFirst("/+$", "").equals(provisioned))) {
                            throw new IllegalArgumentException();
                        }
                    }
                }
                if (!url.endsWith("/")) url += "/";
            } catch (Exception invalid) {
                throw new BusinessException("PREVIEW_REGISTRY", "请使用服务器可解析的内网 HTTP(S) 镜像地址，不能包含账号、令牌或查询参数");
            }
        }
        return new Options(url, request.onDemand(), request.legacyPeerDeps(), request.maxPackages(), request.failureMinutes());
    }

    private Engine engine(Options options) {
        var config = new PreviewBundleProperties();
        BeanUtils.copyProperties(base, config);
        config.setRegistry(options.registry());
        if (options.registry().isBlank()) config.setInstallDependencies(false);
        if (config.getStyleToolDirectory().isBlank()) {
            Path tools = Path.of("config/preview-style-tools").toAbsolutePath();
            if (Files.isRegularFile(tools.resolve("node_modules/esbuild/package.json"))) config.setStyleToolDirectory(tools.toString());
        }
        config.setMaxSpecifiers(options.maxPackages());
        config.setInstallCommand(""); // 内网镜像由受控环境变量注入，禁止旧 CLI 参数覆盖。
        var runner = new ProcessPreviewCommandRunner(config);
        return new Engine(options, config, runner, new PreviewDependencyInstaller(config, runner, options.failureMinutes()));
    }
}
