package com.atoms.project.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.project.service.PublishService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects/{id}/publish")
public class PublishController {

    private final PublishService publishService;

    public PublishController(PublishService publishService) {
        this.publishService = publishService;
    }

    @GetMapping
    public ApiResponse<PublishService.PublishView> status(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(publishService.status(id, owner));
    }

    @PostMapping
    public ApiResponse<PublishService.PublishView> publish(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(publishService.publish(id, owner));
    }

    @DeleteMapping
    public ApiResponse<PublishService.PublishView> unpublish(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(publishService.unpublish(id, owner));
    }
}
