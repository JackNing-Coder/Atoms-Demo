package com.atoms.common.tree;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 生成框架的单一事实源：模板目录、允许扩展名、依赖白名单与沙箱依赖目录均由框架决定。
 */
public enum Framework {

    VUE("vue",
            Set.of(".vue", ".js", ".css", ".html", ".json", ".svg"),
            List.of("vue", "vue-router", "pinia", "axios", "element-plus", "echarts", "dayjs")),

    REACT("react",
            Set.of(".jsx", ".js", ".css", ".html", ".json", ".svg"),
            List.of("react", "react-dom", "react-router-dom", "antd", "@ant-design/icons", "axios", "echarts", "dayjs"));

    private final String templateDir;
    private final Set<String> allowedExtensions;
    private final List<String> allowedDeps;

    Framework(String templateDir, Set<String> allowedExtensions, List<String> allowedDeps) {
        this.templateDir = templateDir;
        this.allowedExtensions = Set.copyOf(allowedExtensions);
        this.allowedDeps = List.copyOf(allowedDeps);
    }

    public String templateDir() {
        return templateDir;
    }

    public Set<String> allowedExtensions() {
        return allowedExtensions;
    }

    public List<String> allowedDeps() {
        return allowedDeps;
    }

    /**
     * 沙箱镜像中该框架预烘焙依赖目录名（/opt/atoms/node_modules-{vue|react}）。
     */
    public String nodeModulesDirName() {
        return "node_modules-" + templateDir;
    }

    /**
     * 严格解析（API 边界）：去空白、大小写不敏感，非法值返回 empty。
     */
    public static Optional<Framework> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (Framework framework : values()) {
            if (framework.name().equals(normalized)) {
                return Optional.of(framework);
            }
        }
        return Optional.empty();
    }

    /**
     * 宽松解析（读库）：空值或未知值回落 VUE，兼容存量项目。
     */
    public static Framework fromStored(String stored) {
        return parse(stored).orElse(VUE);
    }
}
