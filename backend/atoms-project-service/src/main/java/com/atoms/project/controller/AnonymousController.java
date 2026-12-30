package com.atoms.project.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.project.service.AnonymousService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/anonymous")
public class AnonymousController {

    private final AnonymousService anonymousService;

    public AnonymousController(AnonymousService anonymousService) {
        this.anonymousService = anonymousService;
    }

    public record SessionRequest(String token) {
    }

    @PostMapping("/session")
    public ApiResponse<Map<String, Object>> session(
            @RequestHeader(value = AuthHeaders.ANON_TOKEN, required = false) String headerToken,
            @RequestBody(required = false) SessionRequest body) {
        String candidate = body != null && body.token() != null && !body.token().isBlank()
                ? body.token() : headerToken;
        AnonymousService.SessionResult result = anonymousService.issue(candidate);
        return ApiResponse.ok(Map.of("token", result.token(), "reused", result.reused()));
    }
}
