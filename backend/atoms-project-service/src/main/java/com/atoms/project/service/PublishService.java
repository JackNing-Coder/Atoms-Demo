package com.atoms.project.service;

import com.atoms.common.api.BizException;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.Project;
import com.atoms.common.model.Publish;
import com.atoms.common.repo.PublishRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.util.FsUtil;
import com.atoms.common.util.IdGen;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 发布分享：将当前成功版本的 dist 复制到 /data/atoms/published/{slug}/，重发复用 slug，取消发布删除目录。
 */
@Service
public class PublishService {

    private final ProjectService projectService;
    private final PublishRepo publishRepo;
    private final VersionRepo versionRepo;
    private final Path dataRoot;

    public PublishService(ProjectService projectService,
                          PublishRepo publishRepo,
                          VersionRepo versionRepo,
                          @Value("${atoms.data-root:/data/atoms}") String dataRoot) {
        this.projectService = projectService;
        this.publishRepo = publishRepo;
        this.versionRepo = versionRepo;
        this.dataRoot = Path.of(dataRoot);
    }

    public record PublishView(
            boolean published,
            boolean active,
            String slug,
            String url,
            String versionId,
            LocalDateTime publishedAt,
            LocalDateTime updatedAt) {
    }

    public PublishView status(String projectId, String anonId) {
        projectService.requireOwned(projectId, anonId);
        return publishRepo.findByProject(projectId).map(this::toView)
                .orElse(new PublishView(false, false, null, null, null, null, null));
    }

    public PublishView publish(String projectId, String anonId) {
        Project project = projectService.requireOwned(projectId, anonId);
        AppVersion version = resolveCurrentVersion(project);
        Path sourceDir = dataRoot.resolve("preview").resolve(projectId).resolve(version.id());
        if (!Files.exists(sourceDir.resolve("index.html"))) {
            throw BizException.badRequest("ARTIFACT_UNAVAILABLE", "当前版本产物不可用，请先重新构建后再发布");
        }
        LocalDateTime now = LocalDateTime.now();
        Optional<Publish> existing = publishRepo.findByProject(projectId);
        String slug;
        if (existing.isPresent()) {
            Publish p = existing.get();
            slug = p.slug();
            publishRepo.updatePublish(p.id(), version.id(), true, now);
        } else {
            do {
                slug = IdGen.slug(12);
            } while (publishRepo.findBySlug(slug).isPresent());
            Publish p = new Publish(IdGen.uuid(), projectId, slug, version.id(), true, now, now);
            publishRepo.insert(p);
        }
        Path targetDir = dataRoot.resolve("published").resolve(slug);
        try {
            FsUtil.copyRecursively(sourceDir, targetDir);
        } catch (IOException e) {
            throw new BizException(500, "PUBLISH_COPY_FAILED", "发布产物复制失败: " + e.getMessage());
        }
        return publishRepo.findByProject(projectId).map(this::toView)
                .orElse(new PublishView(true, true, slug, "/p/" + slug + "/", version.id(), now, now));
    }

    public PublishView unpublish(String projectId, String anonId) {
        projectService.requireOwned(projectId, anonId);
        Optional<Publish> existing = publishRepo.findByProject(projectId);
        if (existing.isPresent()) {
            Publish p = existing.get();
            publishRepo.deactivate(p.id(), LocalDateTime.now());
            FsUtil.deleteRecursively(dataRoot.resolve("published").resolve(p.slug()));
        }
        return publishRepo.findByProject(projectId).map(this::toView)
                .orElse(new PublishView(false, false, null, null, null, null, null));
    }

    private AppVersion resolveCurrentVersion(Project project) {
        if (project.currentVersionId() != null && !project.currentVersionId().isBlank()) {
            Optional<AppVersion> current = versionRepo.findByIdAndProject(project.currentVersionId(), project.id());
            if (current.isPresent()) {
                return current.get();
            }
        }
        return versionRepo.listByProjectDesc(project.id()).stream().findFirst()
                .orElseThrow(() -> BizException.badRequest("NO_VERSION", "项目尚无成功构建的版本，请先完成一次成功构建"));
    }

    private PublishView toView(Publish p) {
        boolean active = p.active();
        return new PublishView(true, active, p.slug(), active ? "/p/" + p.slug() + "/" : null,
                p.versionId(), p.publishedAt(), p.updatedAt());
    }
}
