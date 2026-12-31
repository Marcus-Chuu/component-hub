package com.company.componenthub.component.application;

import com.company.componenthub.common.error.BusinessException;
import java.util.Locale;

/** 统一模型、历史草稿与编辑表单中的包类型，数据库只存三种规范值。 */
public enum ComponentDependencyType {
    RUNTIME, PEER, STYLE;

    public static String normalize(String raw, boolean generated) {
        String type = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
        return switch (type) {
            case "PEER", "PEERDEPENDENCY", "PEERDEPENDENCIES", "同级依赖", "对等依赖" -> PEER.name();
            case "STYLE", "STYLES", "CSS", "SCSS", "SASS", "LESS", "STYLUS", "样式资源", "样式依赖" -> STYLE.name();
            case "", "NPM", "RUNTIME", "DEPENDENCY", "DEPENDENCIES", "运行依赖", "运行时依赖" -> RUNTIME.name();
            default -> {
                if (generated) yield RUNTIME.name();
                throw new BusinessException("DEPENDENCY_TYPE", "依赖类型仅支持 RUNTIME、PEER 或 STYLE");
            }
        };
    }
}
