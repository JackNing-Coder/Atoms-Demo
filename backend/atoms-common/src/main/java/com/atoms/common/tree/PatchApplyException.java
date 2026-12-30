package com.atoms.common.tree;

/**
 * 补丁无法应用到当前工作文件树（不修改任何已有内容）。
 */
public class PatchApplyException extends RuntimeException {

    public PatchApplyException(String message) {
        super(message);
    }
}
