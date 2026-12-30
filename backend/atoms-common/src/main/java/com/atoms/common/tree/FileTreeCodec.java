package com.atoms.common.tree;

import com.fasterxml.jackson.core.type.TypeReference;

import java.util.List;

/**
 * 文件树与数据库/接口之间的 JSON 编解码。
 */
public final class FileTreeCodec {

    private static final TypeReference<List<FileEntry>> LIST_TYPE = new TypeReference<>() {
    };

    private FileTreeCodec() {
    }

    public static String toJson(List<FileEntry> files) {
        return com.atoms.common.json.JsonUtil.toJson(files);
    }

    public static List<FileEntry> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return com.atoms.common.json.JsonUtil.fromJson(json, LIST_TYPE);
    }
}
