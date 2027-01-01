package com.atoms.project.service;

import com.atoms.common.api.BizException;
import com.atoms.common.client.BuilderInternalClient;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.Project;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.TreeMerge;
import com.atoms.common.util.IdGen;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class VersionService {

    private final ProjectService projectService;
    private final VersionRepo versionRepo;
    private final ProjectFileRepo projectFileRepo;
    private final MessageRepo messageRepo;
    private final ProjectRepo projectRepo;
    private final BuilderInternalClient builderClient;
    private final Path dataRoot;

    public VersionService(ProjectService projectService,
                          VersionRepo versionRepo,
                          ProjectFileRepo projectFileRepo,
                          MessageRepo messageRepo,
                          ProjectRepo projectRepo,
                          BuilderInternalClient builderClient,
                          @Value("${atoms.data-root:/data/atoms}") String dataRoot) {
        this.projectService = projectService;
        this.versionRepo = versionRepo;
        this.projectFileRepo = projectFileRepo;
        this.messageRepo = messageRepo;
        this.projectRepo = projectRepo;
        this.builderClient = builderClient;
        this.dataRoot = Path.of(dataRoot);
    }

    public record VersionView(
            String id,
            String projectId,
            int seq,
            String name,
            String summary,
            String model,
            String artifactRelPath,
            String buildJobId,
            LocalDateTime createdAt,
            boolean artifactAvailable) {
    }

    public List<VersionView> list(String projectId, String anonId) {
        projectService.requireOwned(projectId, anonId);
        List<AppVersion> versions = versionRepo.listByProjectDesc(projectId);
        List<VersionView> views = new ArrayList<>(versions.size());
        for (AppVersion v : versions) {
            views.add(toView(v));
        }
        return views;
    }

    public List<ProjectService.FileView> versionFiles(String projectId, String versionId, String anonId) {
        Project project = projectService.requireOwned(projectId, anonId);
        AppVersion v = versionRepo.findByIdAndProject(versionId, projectId)
                .orElseThrow(() -> BizException.notFound("VERSION_NOT_FOUND", "版本不存在"));
        List<FileEntry> files = TreeMerge.mergeForBuild(
                Framework.fromStored(project.framework()), FileTreeCodec.fromJson(v.fileSnapshot()));
        List<ProjectService.FileView> views = new ArrayList<>(files.size());
        for (FileEntry f : files) {
            views.add(new ProjectService.FileView(f.path(), f.content()));
        }
        return views;
    }

    /**
     * 回滚：以目标版本快照覆盖工作文件树，创建 source=ROLLBACK 构建任务并写入回滚消息。
     * 构建失败不改当前版本指针（由 builder 的构建完成逻辑保证）。
     */
    public Map<String, Object> rollback(String projectId, String versionId, String anonId) {
        Project project = projectService.requireOwned(projectId, anonId);
        AppVersion target = versionRepo.findByIdAndProject(versionId, projectId)
                .orElseThrow(() -> BizException.notFound("VERSION_NOT_FOUND", "版本不存在"));
        List<FileEntry> snapshot = TreeMerge.mergeForBuild(
                Framework.fromStored(project.framework()), FileTreeCodec.fromJson(target.fileSnapshot()));
        projectFileRepo.replaceAll(projectId, snapshot);

        String messageId = IdGen.uuid();
        Message message = new Message(messageId, projectId, Message.ROLE_ASSISTANT,
                "已回滚到版本 " + target.seq(),
                Message.STATUS_BUILDING, target.model(), Message.TYPE_ROLLBACK,
                null, null, null, LocalDateTime.now());
        messageRepo.insert(message);

        BuilderInternalClient.BuildJobCreated created = builderClient.createBuildJob(
                new BuilderInternalClient.CreateBuildJobRequest(
                        projectId,
                        FileTreeCodec.toJson(snapshot),
                        BuildJob.SOURCE_ROLLBACK,
                        messageId,
                        IdGen.uuid()));
        messageRepo.linkBuildJob(messageId, created.id());
        projectRepo.markBuildStarted(projectId, created.id());
        projectRepo.touch(projectId);
        return Map.of(
                "messageId", messageId,
                "buildJobId", created.id(),
                "status", created.status());
    }

    private VersionView toView(AppVersion v) {
        boolean available = false;
        if (v.artifactRelPath() != null && !v.artifactRelPath().isBlank()) {
            Path dir = dataRoot.resolve(v.artifactRelPath());
            available = Files.exists(dir.resolve("index.html"));
        }
        return new VersionView(v.id(), v.projectId(), v.seq(), v.name(), v.summary(), v.model(),
                v.artifactRelPath(), v.buildJobId(), v.createdAt(), available);
    }
}
