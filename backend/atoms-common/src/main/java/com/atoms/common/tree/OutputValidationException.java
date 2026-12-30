package com.atoms.common.tree;

/**
 * 模型输出校验不通过（格式、路径安全、大小限制、依赖白名单等）。
 */
public class OutputValidationException extends RuntimeException {

    public OutputValidationException(String message) {
        super(message);
    }
}
