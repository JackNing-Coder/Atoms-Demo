package com.atoms.common.api;

/**
 * 业务异常：携带 HTTP 状态码与业务码，由全局异常处理器转为统一返回体。
 */
public class BizException extends RuntimeException {

    private final int status;
    private final String code;

    public BizException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public static BizException badRequest(String code, String message) {
        return new BizException(400, code, message);
    }

    public static BizException unauthorized(String code, String message) {
        return new BizException(401, code, message);
    }

    public static BizException forbidden(String code, String message) {
        return new BizException(403, code, message);
    }

    public static BizException notFound(String code, String message) {
        return new BizException(404, code, message);
    }

    public static BizException conflict(String code, String message) {
        return new BizException(409, code, message);
    }

    public static BizException tooManyRequests(String code, String message) {
        return new BizException(429, code, message);
    }
}
