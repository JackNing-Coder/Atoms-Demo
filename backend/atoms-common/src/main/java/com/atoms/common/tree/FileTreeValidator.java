package com.atoms.common.tree;

import com.atoms.common.json.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 结构化输出协议校验器。
 * <p>
 * 首轮输出：{"files":[{"path":"src/App.vue","content":"..."}],"deps":["vue"],"summary":"..."}
 * 追问输出：{"ops":[{"op":"update","path":"src/App.vue","content":"..."}],"summary":"..."}
 */
public final class FileTreeValidator {

    public static final int MAX_FILES = 60;
    public static final int MAX_FILE_BYTES = 128 * 1024;
    public static final int MAX_PATH_LENGTH = 300;
    public static final int MAX_SUMMARY_LENGTH = 2000;

    public static final Set<String> ALLOWED_DEPS = Set.of(
            "vue", "vue-router", "pinia", "axios", "element-plus", "echarts", "dayjs");

    public static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".vue", ".js", ".css", ".html", ".json", ".svg");

    private static final Set<String> FORBIDDEN_SEGMENTS = Set.of(
            "node_modules", "dist", ".git", "..", ".");

    private FileTreeValidator() {
    }

    public record GenerationPlan(List<FileEntry> files, List<String> deps, String summary) {
    }

    public record PatchPlan(List<PatchOp> ops, String summary) {
    }

    public static GenerationPlan parseGeneration(String raw) {
        JsonNode root = parseObject(raw, "首轮输出");
        JsonNode filesNode = root.get("files");
        if (filesNode == null || !filesNode.isArray() || filesNode.isEmpty()) {
            throw new OutputValidationException("缺少非空的 files 数组");
        }
        if (filesNode.size() > MAX_FILES) {
            throw new OutputValidationException("文件数量超过上限 " + MAX_FILES);
        }
        List<FileEntry> files = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode item : filesNode) {
            if (!item.isObject()) {
                throw new OutputValidationException("files 元素必须为对象");
            }
            String path = validatePath(textOf(item, "path"));
            if (!seen.add(path)) {
                throw new OutputValidationException("文件路径重复: " + path);
            }
            String content = textOf(item, "content");
            validateContentSize(path, content);
            files.add(new FileEntry(path, content));
        }
        List<String> deps = new ArrayList<>();
        JsonNode depsNode = root.get("deps");
        if (depsNode != null && !depsNode.isNull()) {
            if (!depsNode.isArray()) {
                throw new OutputValidationException("deps 必须为数组");
            }
            for (JsonNode dep : depsNode) {
                if (!dep.isTextual()) {
                    throw new OutputValidationException("deps 元素必须为字符串");
                }
                String name = dep.asText().trim();
                if (!ALLOWED_DEPS.contains(name)) {
                    throw new OutputValidationException("依赖不在白名单内: " + name);
                }
                if (!deps.contains(name)) {
                    deps.add(name);
                }
            }
        }
        String summary = optionalSummary(root);
        return new GenerationPlan(List.copyOf(files), List.copyOf(deps), summary);
    }

    public static PatchPlan parsePatch(String raw) {
        JsonNode root = parseObject(raw, "补丁输出");
        JsonNode opsNode = root.get("ops");
        if (opsNode == null || !opsNode.isArray() || opsNode.isEmpty()) {
            throw new OutputValidationException("缺少非空的 ops 数组");
        }
        if (opsNode.size() > MAX_FILES) {
            throw new OutputValidationException("补丁操作数量超过上限 " + MAX_FILES);
        }
        List<PatchOp> ops = new ArrayList<>();
        for (JsonNode item : opsNode) {
            if (!item.isObject()) {
                throw new OutputValidationException("ops 元素必须为对象");
            }
            String op = textOf(item, "op").trim().toLowerCase(Locale.ROOT);
            if (!Set.of(PatchOp.CREATE, PatchOp.UPDATE, PatchOp.DELETE).contains(op)) {
                throw new OutputValidationException("不支持的补丁操作: " + op);
            }
            String path = validatePath(textOf(item, "path"));
            String content = null;
            if (!PatchOp.DELETE.equals(op)) {
                content = textOf(item, "content");
                validateContentSize(path, content);
            }
            ops.add(new PatchOp(op, path, content));
        }
        return new PatchPlan(List.copyOf(ops), optionalSummary(root));
    }

    /**
     * 校验路径安全：禁止绝对路径、盘符路径、反斜杠、路径穿越与受限目录，并限制扩展名。
     */
    public static String validatePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new OutputValidationException("文件路径不能为空");
        }
        String path = rawPath.trim();
        if (path.length() > MAX_PATH_LENGTH) {
            throw new OutputValidationException("文件路径过长: " + abbreviate(path));
        }
        if (path.startsWith("/") || path.startsWith("\\") || path.contains("\\")
                || path.matches("^[A-Za-z]:.*")) {
            throw new OutputValidationException("禁止绝对路径或非法分隔符: " + abbreviate(path));
        }
        String[] segments = path.split("/", -1);
        for (String seg : segments) {
            if (seg.isBlank() || FORBIDDEN_SEGMENTS.contains(seg)) {
                throw new OutputValidationException("非法路径片段: " + abbreviate(path));
            }
        }
        String lower = path.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        String ext = dot < 0 ? "" : lower.substring(dot);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new OutputValidationException("不支持的文件类型: " + abbreviate(path));
        }
        return path;
    }

    public static void validateContentSize(String path, String content) {
        if (content == null) {
            throw new OutputValidationException("文件内容不能为空: " + path);
        }
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new OutputValidationException("单文件超过大小上限 128KB: " + path);
        }
    }

    /**
     * 校验整棵文件树（补丁应用后调用）。
     */
    public static void validateTree(Map<String, String> tree) {
        if (tree.size() > MAX_FILES) {
            throw new OutputValidationException("文件数量超过上限 " + MAX_FILES);
        }
        for (Map.Entry<String, String> e : tree.entrySet()) {
            validatePath(e.getKey());
            validateContentSize(e.getKey(), e.getValue());
        }
    }

    public static Set<String> whitelistDeps() {
        return new LinkedHashSet<>(ALLOWED_DEPS);
    }

    private static JsonNode parseObject(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new OutputValidationException(label + "为空");
        }
        String cleaned = stripCodeFence(raw.trim());
        JsonNode root;
        try {
            root = JsonUtil.readTree(cleaned);
        } catch (Exception e) {
            throw new OutputValidationException(label + "不是合法 JSON: " + abbreviate(e.getMessage()));
        }
        if (root == null || !root.isObject()) {
            throw new OutputValidationException(label + "必须为 JSON 对象");
        }
        return root;
    }

    private static String stripCodeFence(String text) {
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            String body = firstLineEnd >= 0 ? text.substring(firstLineEnd + 1) : text;
            int fenceIndex = body.lastIndexOf("```");
            if (fenceIndex >= 0) {
                body = body.substring(0, fenceIndex);
            }
            return body.trim();
        }
        return text;
    }

    private static String textOf(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new OutputValidationException("字段 " + field + " 缺失或不是字符串");
        }
        return value.asText();
    }

    private static String optionalSummary(JsonNode root) {
        JsonNode node = root.get("summary");
        if (node == null || node.isNull()) {
            return "";
        }
        if (!node.isTextual()) {
            throw new OutputValidationException("summary 必须为字符串");
        }
        String summary = node.asText().trim();
        return summary.length() > MAX_SUMMARY_LENGTH ? summary.substring(0, MAX_SUMMARY_LENGTH) : summary;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 120 ? text.substring(0, 120) + "..." : text;
    }
}
