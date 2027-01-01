package com.atoms.project.service;

import com.atoms.common.api.BizException;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.Project;
import com.atoms.common.model.Publish;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.PublishRepo;
import com.atoms.common.repo.RepairAttemptRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.TemplateFiles;
import com.atoms.common.util.FsUtil;
import com.atoms.common.util.IdGen;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class ProjectService {

    private final ProjectRepo projectRepo;
    private final ProjectFileRepo projectFileRepo;
    private final MessageRepo messageRepo;
    private final BuildJobRepo buildJobRepo;
    private final VersionRepo versionRepo;
    private final PublishRepo publishRepo;
    private final RepairAttemptRepo repairAttemptRepo;
    private final Path dataRoot;
    private final Framework defaultFramework;
    private final Set<Framework> enabledFrameworks;

    public ProjectService(ProjectRepo projectRepo,
                          ProjectFileRepo projectFileRepo,
                          MessageRepo messageRepo,
                          BuildJobRepo buildJobRepo,
                          VersionRepo versionRepo,
                          PublishRepo publishRepo,
                          RepairAttemptRepo repairAttemptRepo,
                          @Value("${atoms.data-root:/data/atoms}") String dataRoot,
                          @Value("${atoms.default-framework:REACT}") String defaultFramework,
                          @Value("${atoms.frameworks.enabled:REACT,VUE}") String enabledFrameworks) {
        this.projectRepo = projectRepo;
        this.projectFileRepo = projectFileRepo;
        this.messageRepo = messageRepo;
        this.buildJobRepo = buildJobRepo;
        this.versionRepo = versionRepo;
        this.publishRepo = publishRepo;
        this.repairAttemptRepo = repairAttemptRepo;
        this.dataRoot = Path.of(dataRoot);
        // 配置值非法时回落 REACT，保证新建项目始终可用
        this.defaultFramework = Framework.parse(defaultFramework).orElse(Framework.REACT);
        this.enabledFrameworks = parseEnabled(enabledFrameworks);
    }

    public record FileView(String path, String content) {
    }

    public record ProjectSummary(
            String id,
            String name,
            String framework,
            String status,
            String currentVersionId,
            String previewVersionId,
            String activeBuildJobId,
            boolean published,
            String publishSlug,
            String latestBuildStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public Project requireOwned(String projectId, String anonId) {
        return projectRepo.findByIdAndAnon(projectId, anonId)
                .orElseThrow(() -> BizException.notFound("PROJECT_NOT_FOUND", "项目不存在或无权访问"));
    }

    @Transactional
    public Project create(String anonId, String rawName, String rawFramework) {
        Framework framework = resolveFramework(rawFramework);
        String name = normalizeName(rawName);
        if (name == null) {
            int count = projectRepo.listByAnon(anonId).size();
            name = "未命名项目 " + (count + 1);
        }
        String id = IdGen.uuid();
        LocalDateTime now = LocalDateTime.now();
        Project project = new Project(id, anonId, name, framework.name(), Project.STATUS_DRAFT,
                null, null, null, now, now);
        projectRepo.insert(project);
        // 按框架初始化对应模板的基础工程文件树（尚未构建、无版本）
        projectFileRepo.replaceAll(id, TemplateFiles.loadAll(framework));
        return project;
    }

    /**
     * 解析创建请求的框架：省略取服务端默认框架；显式传入严格校验并在启用列表内。
     */
    private Framework resolveFramework(String rawFramework) {
        if (rawFramework == null || rawFramework.isBlank()) {
            return defaultFramework;
        }
        Framework framework = Framework.parse(rawFramework).orElseThrow(() ->
                BizException.badRequest("INVALID_FRAMEWORK", "不支持的生成框架: " + rawFramework.trim()));
        if (!enabledFrameworks.contains(framework)) {
            throw BizException.badRequest("FRAMEWORK_DISABLED", "当前未启用该生成框架: " + framework.name());
        }
        return framework;
    }

    private static Set<Framework> parseEnabled(String raw) {
        Set<Framework> result = EnumSet.noneOf(Framework.class);
        if (raw == null || raw.isBlank()) {
            return result;
        }
        for (String part : raw.split(",")) {
            Optional<Framework> parsed = Framework.parse(part);
            parsed.ifPresent(result::add);
        }
        return result;
    }

    public List<ProjectSummary> list(String anonId) {
        List<Project> projects = projectRepo.listByAnon(anonId);
        List<ProjectSummary> result = new ArrayList<>(projects.size());
        for (Project p : projects) {
            Publish publish = publishRepo.findByProject(p.id()).orElse(null);
            String latestBuildStatus = buildJobRepo.findLatestByProject(p.id())
                    .map(BuildJob::status).orElse(null);
            result.add(new ProjectSummary(
                    p.id(), p.name(), p.framework(), p.status(), p.currentVersionId(), p.previewVersionId(),
                    p.activeBuildJobId(),
                    publish != null && publish.active(),
                    publish == null ? null : publish.slug(),
                    latestBuildStatus,
                    p.createdAt(), p.updatedAt()));
        }
        return result;
    }

    public Project get(String projectId, String anonId) {
        return requireOwned(projectId, anonId);
    }

    public Project rename(String projectId, String anonId, String rawName) {
        requireOwned(projectId, anonId);
        String name = normalizeName(rawName);
        if (name == null) {
            throw BizException.badRequest("NAME_REQUIRED", "项目名称不能为空");
        }
        projectRepo.updateName(projectId, name);
        return projectRepo.findById(projectId).orElseThrow();
    }

    @Transactional
    public void delete(String projectId, String anonId) {
        requireOwned(projectId, anonId);
        Publish publish = publishRepo.findByProject(projectId).orElse(null);
        repairAttemptRepo.deleteByProject(projectId);
        publishRepo.deleteByProject(projectId);
        versionRepo.deleteByProject(projectId);
        messageRepo.deleteByProject(projectId);
        buildJobRepo.deleteByProject(projectId);
        projectFileRepo.deleteByProject(projectId);
        projectRepo.deleteById(projectId);
        // 清理产物目录：预览与发布；发布目录先于记录删除前定位
        FsUtil.deleteRecursively(dataRoot.resolve("preview").resolve(projectId));
        if (publish != null) {
            FsUtil.deleteRecursively(dataRoot.resolve("published").resolve(publish.slug()));
        }
    }

    public List<FileView> files(String projectId, String anonId) {
        requireOwned(projectId, anonId);
        List<FileEntry> tree = projectFileRepo.loadTree(projectId);
        List<FileView> views = new ArrayList<>(tree.size());
        for (FileEntry e : tree) {
            views.add(new FileView(e.path(), e.content()));
        }
        return views;
    }

    private String normalizeName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return null;
        }
        String name = rawName.trim();
        if (name.length() > 100) {
            throw BizException.badRequest("NAME_TOO_LONG", "项目名称不能超过 100 个字符");
        }
        return name;
    }
}
