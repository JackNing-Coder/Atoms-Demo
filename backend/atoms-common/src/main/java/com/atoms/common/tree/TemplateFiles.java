package com.atoms.common.tree;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 按框架分发的模板文件，随 atoms-common 打包，供项目初始化与构建合并使用。
 * 资源位于 classpath:template/{vue,react}/**；修改模板时需同步 sandbox/template-{vue,react}-vite 下的同名文件。
 */
public final class TemplateFiles {

    private static final Map<Framework, List<String>> TEMPLATE_PATHS = Map.of(
            Framework.VUE, List.of(
                    "index.html",
                    "package.json",
                    "vite.config.js",
                    "src/main.js",
                    "src/App.vue",
                    "src/style.css"),
            Framework.REACT, List.of(
                    "index.html",
                    "package.json",
                    "vite.config.js",
                    "src/main.jsx",
                    "src/App.jsx",
                    "src/style.css"));

    /**
     * 构建期受保护的配置文件：始终以模板版本为准，避免模型改动导致构建不可控。
     */
    public static final List<String> PROTECTED_PATHS = List.of("package.json", "vite.config.js");

    private static final Map<Framework, List<FileEntry>> CACHED = loadAllFrameworks();

    private TemplateFiles() {
    }

    public static List<FileEntry> loadAll(Framework framework) {
        Objects.requireNonNull(framework, "framework");
        return CACHED.get(framework);
    }

    private static Map<Framework, List<FileEntry>> loadAllFrameworks() {
        Map<Framework, List<FileEntry>> map = new EnumMap<>(Framework.class);
        for (Framework framework : Framework.values()) {
            map.put(framework, load(framework));
        }
        return map;
    }

    private static List<FileEntry> load(Framework framework) {
        List<FileEntry> files = new ArrayList<>();
        for (String path : TEMPLATE_PATHS.get(framework)) {
            String resource = "template/" + framework.templateDir() + "/" + path;
            try (InputStream in = TemplateFiles.class.getClassLoader().getResourceAsStream(resource)) {
                if (in == null) {
                    throw new IllegalStateException("模板文件缺失: " + resource);
                }
                files.add(new FileEntry(path, new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            } catch (IOException e) {
                throw new IllegalStateException("读取模板文件失败: " + resource, e);
            }
        }
        return List.copyOf(files);
    }
}
