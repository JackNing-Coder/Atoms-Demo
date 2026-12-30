package com.atoms.builder.controller;

import com.atoms.builder.service.BuildJobService;
import com.atoms.builder.service.RepairService;
import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 构建任务对外接口：状态查询、日志查询、失败重试与 AI 修复。
 * 归属校验统一在服务层按 X-Anon-Id 执行，不匹配返回 404。
 */
@RestController
@RequestMapping("/api/build/jobs")
public class BuildJobController {

    private final BuildJobService buildJobService;
    private final RepairService repairService;

    public BuildJobController(BuildJobService buildJobService, RepairService repairService) {
        this.buildJobService = buildJobService;
        this.repairService = repairService;
    }

    @GetMapping("/{id}")
    public ApiResponse<BuildJobService.BuildJobView> getJob(
            @PathVariable("id") String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        return ApiResponse.ok(buildJobService.getJob(id, anonId));
    }

    @GetMapping("/{id}/log")
    public ApiResponse<BuildJobService.BuildLogView> getLog(
            @PathVariable("id") String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        return ApiResponse.ok(buildJobService.getLog(id, anonId));
    }

    @PostMapping("/{id}/retry")
    public ApiResponse<BuildJobService.BuildJobView> retry(
            @PathVariable("id") String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        return ApiResponse.ok(buildJobService.retry(id, anonId));
    }

    @PostMapping("/{id}/repair")
    public ApiResponse<RepairService.RepairView> repair(
            @PathVariable("id") String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        return ApiResponse.ok(repairService.repair(id, anonId));
    }
}
