package com.atoms.builder.service;

import com.atoms.common.api.BizException;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Project;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.util.IdGen;
import com.atoms.builder.messaging.BuildEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 构建任务管理：内部创建（按 versionKey 幂等）、状态/日志查询、失败重试。
 * 状态真源在 MySQL build_job，Kafka 仅作异步投递。
 */
@Service
public class BuildJobService {

    private final BuildJobRepo buildJobRepo;
    private final ProjectRepo projectRepo;
    private final MessageRepo messageRepo;
    private final VersionRepo versionRepo;
    private final BuildEventPublisher eventPublisher;

    public BuildJobService(BuildJobRepo buildJobRepo,
                           ProjectRepo projectRepo,
                           MessageRepo messageRepo,
                           VersionRepo versionRepo,
                           BuildEventPublisher eventPublisher) {
        this.buildJobRepo = buildJobRepo;
        this.projectRepo = projectRepo;
        this.messageRepo = messageRepo;
        this.versionRepo = versionRepo;
        this.eventPublisher = eventPublisher;
    }

    public record CreateJobRequest(
            String projectId,
            String candidateTree,
            String source,
            String messageId,
            String versionKey) {
    }

    public record CreateJobResult(String id, String status, String versionKey, boolean reused) {
    }

    public record BuildJobView(
            String id,
            String projectId,
            String status,
            int attempt,
            String errorSummary,
            String source,
            String artifactRelPath,
            String versionId,
            Integer versionSeq,
            String versionName,
            LocalDateTime createdAt,
            LocalDateTime startedAt,
            LocalDateTime finishedAt) {
    }

    public record BuildLogView(String id, String status, String errorSummary, String log) {
    }

    /**
     * 内部创建构建任务：versionKey 相同则幂等返回既有任务；否则落库并投递 atoms.build.request。
     */
    public CreateJobResult createInternal(CreateJobRequest req) {
        if (req == null || req.projectId() == null || req.projectId().isBlank()
                || req.candidateTree() == null || req.candidateTree().isBlank()) {
            throw BizException.badRequest("INVALID_BUILD_REQUEST", "缺少 projectId 或 candidateTree");
        }
        String versionKey = req.versionKey() == null || req.versionKey().isBlank()
                ? IdGen.uuid() : req.versionKey().trim();
        Optional<BuildJob> existing = buildJobRepo.findByVersionKey(versionKey);
        if (existing.isPresent()) {
            BuildJob e = existing.get();
            return new CreateJobResult(e.id(), e.status(), versionKey, true);
        }
        try {
            FileTreeCodec.fromJson(req.candidateTree());
        } catch (Exception e) {
            throw BizException.badRequest("INVALID_CANDIDATE_TREE", "候选文件树格式非法");
        }
        String source = req.source() == null || req.source().isBlank()
                ? BuildJob.SOURCE_REBUILD : req.source();
        String id = IdGen.uuid();
        LocalDateTime now = LocalDateTime.now();
        BuildJob job = new BuildJob(id, req.projectId(), versionKey, req.candidateTree(),
                BuildJob.QUEUED, 0, null, null, null, source, now, null, null);
        try {
            buildJobRepo.insert(job);
        } catch (DuplicateKeyException e) {
            BuildJob dup = buildJobRepo.findByVersionKey(versionKey)
                    .orElseThrow(() -> new BizException(409, "DUPLICATE_BUILD", "构建任务版本键冲突"));
            return new CreateJobResult(dup.id(), dup.status(), versionKey, true);
        }
        if (req.messageId() != null && !req.messageId().isBlank()) {
            messageRepo.linkBuildJob(req.messageId(), id);
        }
        projectRepo.markBuildStarted(req.projectId(), id);
        eventPublisher.publishRequest(job);
        return new CreateJobResult(id, BuildJob.QUEUED, versionKey, false);
    }

    public BuildJobView getJob(String jobId, String anonId) {
        return toView(requireOwnedJob(jobId, anonId));
    }

    public BuildLogView getLog(String jobId, String anonId) {
        BuildJob job = requireOwnedJob(jobId, anonId);
        return new BuildLogView(job.id(), job.status(), job.errorSummary(),
                job.logText() == null ? "" : job.logText());
    }

    /**
     * 失败任务重试：重置为 QUEUED、attempt+1、清空错误与产物引用，重新投递构建请求。
     */
    public BuildJobView retry(String jobId, String anonId) {
        BuildJob job = requireOwnedJob(jobId, anonId);
        if (!BuildJob.FAILED.equals(job.status())) {
            throw BizException.badRequest("JOB_NOT_FAILED", "仅构建失败的任务可以重试");
        }
        buildJobRepo.resetForRetry(jobId);
        messageRepo.markBuildingByBuildJob(jobId);
        projectRepo.markBuildStarted(job.projectId(), jobId);
        BuildJob updated = buildJobRepo.findById(jobId).orElse(job);
        eventPublisher.publishRequest(updated);
        return toView(updated);
    }

    /**
     * 校验构建任务存在且归属当前匿名身份，不匹配统一按 404 处理，不泄露资源信息。
     */
    public BuildJob requireOwnedJob(String jobId, String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        BuildJob job = buildJobRepo.findById(jobId)
                .orElseThrow(() -> BizException.notFound("JOB_NOT_FOUND", "构建任务不存在"));
        Project project = projectRepo.findById(job.projectId())
                .orElseThrow(() -> BizException.notFound("JOB_NOT_FOUND", "构建任务不存在"));
        if (!owner.equals(project.anonId())) {
            throw BizException.notFound("JOB_NOT_FOUND", "构建任务不存在");
        }
        return job;
    }

    public BuildJobView toView(BuildJob job) {
        Optional<AppVersion> version = versionRepo.findByBuildJobId(job.id());
        return new BuildJobView(
                job.id(),
                job.projectId(),
                job.status(),
                job.attempt(),
                job.errorSummary(),
                job.source(),
                job.artifactRelPath(),
                version.map(AppVersion::id).orElse(null),
                version.map(AppVersion::seq).orElse(null),
                version.map(AppVersion::name).orElse(null),
                job.createdAt(),
                job.startedAt(),
                job.finishedAt());
    }
}
