package com.atoms.project.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.project.service.ProjectService;
import com.atoms.project.service.VersionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects/{id}/versions")
public class VersionController {

    private final VersionService versionService;

    public VersionController(VersionService versionService) {
        this.versionService = versionService;
    }

    @GetMapping
    public ApiResponse<List<VersionService.VersionView>> list(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(versionService.list(id, owner));
    }

    @GetMapping("/{versionId}/files")
    public ApiResponse<List<ProjectService.FileView>> files(
            @PathVariable String id,
            @PathVariable String versionId,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(versionService.versionFiles(id, versionId, owner));
    }

    @PostMapping("/{versionId}/rollback")
    public ApiResponse<Map<String, Object>> rollback(
            @PathVariable String id,
            @PathVariable String versionId,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(versionService.rollback(id, versionId, owner));
    }
}
