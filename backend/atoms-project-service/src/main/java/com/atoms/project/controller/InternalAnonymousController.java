package com.atoms.project.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.project.service.AnonymousService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内部接口：仅供网关心跳校验 Token 是否存在（网关对外屏蔽 /api/internal/**）。
 */
@RestController
@RequestMapping("/api/internal/anonymous")
public class InternalAnonymousController {

    private final AnonymousService anonymousService;

    public InternalAnonymousController(AnonymousService anonymousService) {
        this.anonymousService = anonymousService;
    }

    @GetMapping("/validate")
    public ApiResponse<Map<String, Object>> validate(@RequestParam("token") String token) {
        boolean valid = anonymousService.validate(token);
        return ApiResponse.ok(Map.of("valid", valid, "anonId", valid ? token.trim() : ""));
    }
}
