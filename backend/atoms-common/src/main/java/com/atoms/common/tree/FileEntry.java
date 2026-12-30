package com.atoms.common.tree;

/**
 * 工程文件（path 为相对工程根目录的 POSIX 路径）。
 */
public record FileEntry(String path, String content) {
}
