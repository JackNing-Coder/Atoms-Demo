package com.atoms.project.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.common.model.Project;
import com.atoms.project.service.ProjectService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    public record CreateProjectRequest(String name, String framework) {
    }

    public record RenameProjectRequest(String name) {
    }

    @PostMapping
    public ApiResponse<Project> create(
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId,
            @RequestBody(required = false) CreateProjectRequest body) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(projectService.create(owner,
                body == null ? null : body.name(),
                body == null ? null : body.framework()));
    }

    @GetMapping
    public ApiResponse<List<ProjectService.ProjectSummary>> list(
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(projectService.list(owner));
    }

    @GetMapping("/{id}")
    public ApiResponse<Project> get(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(projectService.get(id, owner));
    }

    @PutMapping("/{id}")
    public ApiResponse<Project> rename(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId,
            @RequestBody RenameProjectRequest body) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(projectService.rename(id, owner, body == null ? null : body.name()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        projectService.delete(id, owner);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/files")
    public ApiResponse<List<ProjectService.FileView>> files(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(projectService.files(id, owner));
    }
}
