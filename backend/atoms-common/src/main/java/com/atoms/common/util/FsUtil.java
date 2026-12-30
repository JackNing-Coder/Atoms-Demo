package com.atoms.common.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * 产物目录与导出文件名相关的文件系统工具。
 */
public final class FsUtil {

    private FsUtil() {
    }

    /**
     * 递归删除目录或文件；不存在时静默返回。
     */
    public static void deleteRecursively(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    /**
     * 递归复制目录（目标已存在时先清空）。
     */
    public static void copyRecursively(Path source, Path target) throws IOException {
        if (!Files.exists(source)) {
            throw new IOException("源目录不存在: " + source);
        }
        deleteRecursively(target);
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path src : walk.toList()) {
                Path dest = target.resolve(source.relativize(src).toString());
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Path parent = dest.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.copy(src, dest);
                }
            }
        }
    }

    /**
     * 清洗用于下载文件名的用户输入，移除路径分隔符、控制字符与 Windows 非法字符。
     */
    public static String sanitizeFileName(String raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t\\x00-\\x1f]", "").trim();
        cleaned = cleaned.replaceAll("\\s+", " ");
        if (cleaned.length() > 60) {
            cleaned = cleaned.substring(0, 60).trim();
        }
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return fallback;
        }
        return cleaned;
    }
}
