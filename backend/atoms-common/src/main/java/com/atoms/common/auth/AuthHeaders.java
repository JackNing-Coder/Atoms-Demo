package com.atoms.common.auth;

import com.atoms.common.api.BizException;

/**
 * 匿名身份相关 Header 常量。X-Anon-Id 只允许网关注入，外部传入会被网关覆写。
 */
public final class AuthHeaders {

    public static final String ANON_TOKEN = "X-Anon-Token";
    public static final String ANON_ID = "X-Anon-Id";

    private AuthHeaders() {
    }

    /**
     * 下游服务统一校验网关注入的 X-Anon-Id；缺失时视为未认证。
     */
    public static String requireAnonId(String anonId) {
        if (anonId == null || anonId.isBlank()) {
            throw BizException.unauthorized("ANON_TOKEN_INVALID", "匿名身份无效，请刷新页面重试");
        }
        return anonId.trim();
    }
}
