package com.atoms.common.tree;

/**
 * 增量补丁操作：op in {create, update, delete}。
 */
public record PatchOp(String op, String path, String content) {

    public static final String CREATE = "create";
    public static final String UPDATE = "update";
    public static final String DELETE = "delete";
}
