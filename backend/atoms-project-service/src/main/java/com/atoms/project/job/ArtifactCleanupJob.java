package com.atoms.project.job;

import com.atoms.common.model.AppVersion;
import com.atoms.common.model.Project;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.util.FsUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;

/**
 * 旧版本产物保留策略：每个项目默认仅保留最近 N 个版本的 preview 产物目录，
 * 更早版本的 version 记录仍保留（前端展示为产物不可用），发布目录不受影响。
 */
@Component
public class ArtifactCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(ArtifactCleanupJob.class);

    private final ProjectRepo projectRepo;
    private final VersionRepo versionRepo;
    private final Path dataRoot;
    private final int retainVersions;

    public ArtifactCleanupJob(ProjectRepo projectRepo,
                              VersionRepo versionRepo,
                              @Value("${atoms.data-root:/data/atoms}") String dataRoot,
                              @Value("${atoms.artifact.retain-versions:5}") int retainVersions) {
        this.projectRepo = projectRepo;
        this.versionRepo = versionRepo;
        this.dataRoot = Path.of(dataRoot);
        this.retainVersions = Math.max(1, retainVersions);
    }

    @Scheduled(fixedDelayString = "${atoms.artifact.cleanup-interval-ms:3600000}", initialDelay = 300000)
    public void cleanup() {
        List<Project> projects = projectRepo.listAll();
        for (Project project : projects) {
            try {
                cleanupProject(project.id());
            } catch (Exception e) {
                log.warn("artifact cleanup failed for project {}: {}", project.id(), e.getMessage());
            }
        }
    }

    public int cleanupProject(String projectId) {
        List<AppVersion> versions = versionRepo.listByProjectDesc(projectId);
        int removed = 0;
        for (int i = retainVersions; i < versions.size(); i++) {
            AppVersion old = versions.get(i);
            Path dir = dataRoot.resolve("preview").resolve(projectId).resolve(old.id());
            if (dir.toFile().exists()) {
                FsUtil.deleteRecursively(dir);
                removed++;
            }
        }
        return removed;
    }
}
