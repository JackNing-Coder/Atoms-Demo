package com.atoms.common.llm;

/**
 * 模型调用失败（网络、超时、非 2xx 响应、空输出等）。
 */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
