package com.atoms.common.tree;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 增量补丁应用：全部操作先在内存副本上顺序执行，任一操作失败即抛异常，不产生部分修改。
 */
public final class PatchApplier {

    private PatchApplier() {
    }

    public static List<FileEntry> apply(List<FileEntry> current, List<PatchOp> ops, Framework framework) {
        Map<String, String> tree = new LinkedHashMap<>();
        for (FileEntry file : current) {
            tree.put(file.path(), file.content());
        }
        for (PatchOp op : ops) {
            if (op == null || op.op() == null || op.path() == null) {
                throw new PatchApplyException("补丁操作不完整");
            }
            switch (op.op()) {
                case PatchOp.CREATE -> {
                    if (tree.containsKey(op.path())) {
                        throw new PatchApplyException("create 目标已存在: " + op.path());
                    }
                    tree.put(op.path(), op.content() == null ? "" : op.content());
                }
                case PatchOp.UPDATE -> {
                    if (!tree.containsKey(op.path())) {
                        throw new PatchApplyException("update 目标不存在: " + op.path());
                    }
                    tree.put(op.path(), op.content() == null ? "" : op.content());
                }
                case PatchOp.DELETE -> {
                    if (!tree.containsKey(op.path())) {
                        throw new PatchApplyException("delete 目标不存在: " + op.path());
                    }
                    tree.remove(op.path());
                }
                default -> throw new PatchApplyException("不支持的补丁操作: " + op.op());
            }
        }
        try {
            FileTreeValidator.validateTree(framework, tree);
        } catch (OutputValidationException e) {
            throw new PatchApplyException("补丁应用后的文件树不合法: " + e.getMessage());
        }
        return tree.entrySet().stream()
                .map(e -> new FileEntry(e.getKey(), e.getValue()))
                .toList();
    }
}
