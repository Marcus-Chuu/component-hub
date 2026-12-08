package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class PreviewRepositoryLayoutTest {
    @TempDir Path root;
    private Path write(String path, String content) throws Exception {
        Path file = root.resolve(path); Files.createDirectories(file.getParent()); Files.writeString(file, content); return file;
    }
    @Test void selectsNestedFrontendNotUnrelatedBackendRoot() throws Exception {
        write("package.json", "{\"name\":\"backend-tools\"}"); write("frontend/package.json", "{}");
        var layout = PreviewRepositoryLayout.resolve(root, "frontend/src/Widget.vue");
        assertThat(layout.packageDirectory()).isEqualTo(root.resolve("frontend").toRealPath());
        assertThat(layout.installDirectory()).isEqualTo(layout.packageDirectory());
    }
    @Test void usesRootForRootComponent() throws Exception {
        write("package.json", "{}");
        assertThat(PreviewRepositoryLayout.resolve(root, "src/Widget.vue").installDirectory()).isEqualTo(root.toRealPath());
    }
    @Test void findsNpmWorkspaceRootWhileKeepingPackageResolutionDirectory() throws Exception {
        write("package.json", "{\"workspaces\":[\"packages/*\"]}"); write("packages/ui/package.json", "{}");
        var layout = PreviewRepositoryLayout.resolve(root, "packages/ui/src/Widget.vue");
        assertThat(layout.packageDirectory()).isEqualTo(root.resolve("packages/ui").toRealPath());
        assertThat(layout.installDirectory()).isEqualTo(root.toRealPath());
    }
    @Test void supportsObjectWorkspacesAndExclusions() throws Exception {
        write("package.json", "{\"workspaces\":{\"packages\":[\"packages/*\",\"!packages/standalone\"]}}");
        write("packages/standalone/package.json", "{}");
        assertThat(PreviewRepositoryLayout.resolve(root, "packages/standalone/src/Widget.vue").installDirectory())
                .isEqualTo(root.resolve("packages/standalone").toRealPath());
    }
    @Test void usesPnpmWorkspaceEvenWithoutRootManifest() throws Exception {
        write("pnpm-workspace.yaml", "packages:\n  - 'apps/*'\n"); write("apps/web/package.json", "{}");
        assertThat(PreviewRepositoryLayout.resolve(root, "apps/web/src/Widget.vue").installDirectory()).isEqualTo(root.toRealPath());
    }
    @Test void rejectsTraversal() throws Exception {
        assertThatThrownBy(() -> PreviewRepositoryLayout.resolve(root, "../../outside.vue")).hasMessageContaining("超出仓库");
    }
}
