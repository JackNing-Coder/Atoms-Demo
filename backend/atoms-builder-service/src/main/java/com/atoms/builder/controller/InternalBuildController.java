package com.atoms.builder.controller;

import com.atoms.builder.service.BuildJobService;
import com.atoms.common.api.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部构建接口：仅网关/服务内网可访问（网关屏蔽 /api/internal/** 外网暴露）。
 */
@RestController
@RequestMapping("/api/internal/build-jobs")
public class InternalBuildController {

    private final BuildJobService buildJobService;

    public InternalBuildController(BuildJobService buildJobService) {
        this.buildJobService = buildJobService;
    }

    @PostMapping
    public ApiResponse<BuildJobService.CreateJobResult> create(
            @RequestBody BuildJobService.CreateJobRequest request) {
        return ApiResponse.ok(buildJobService.createInternal(request));
    }
}
