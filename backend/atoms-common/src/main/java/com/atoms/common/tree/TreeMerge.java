package com.atoms.common.tree;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 构建前合并：按所属框架的模板提供必须的工程骨架与受保护配置文件，生成文件覆盖其余模板默认文件。
 */
public final class TreeMerge {

    private TreeMerge() {
    }

    public static List<FileEntry> mergeForBuild(Framework framework, List<FileEntry> candidate) {
        Objects.requireNonNull(framework, "framework");
        Map<String, String> merged = new LinkedHashMap<>();
        for (FileEntry file : TemplateFiles.loadAll(framework)) {
            merged.put(file.path(), file.content());
        }
        if (candidate != null) {
            for (FileEntry file : candidate) {
                if (TemplateFiles.PROTECTED_PATHS.contains(file.path())) {
                    continue;
                }
                merged.put(file.path(), file.content());
            }
        }
        return merged.entrySet().stream()
                .map(e -> new FileEntry(e.getKey(), e.getValue()))
                .toList();
    }
}
