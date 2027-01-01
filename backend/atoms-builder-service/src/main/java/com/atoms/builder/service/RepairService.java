package com.atoms.builder.service;

import com.atoms.builder.messaging.BuildEventPublisher;
import com.atoms.common.api.BizException;
import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.RepairAttempt;
import com.atoms.common.prompt.PromptTemplates;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.RepairAttemptRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.tree.FileTreeValidator;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.PatchApplier;
import com.atoms.common.tree.TreeMerge;
import com.atoms.common.util.IdGen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 构建失败一键 AI 修复：
 * 取失败日志尾部（6KB）与当前工作文件树请求模型输出 ops 补丁，校验并应用成功后
 * 更新工作文件树、创建 source=REPAIR 的新构建任务与 ASSISTANT 消息；
 * 补丁非法时不修改任何文件树。同一失败任务只允许一个修复并发执行（Redis 锁），
 * 且受 repair.max-attempts（默认 3）上限约束。
 */
@Service
public class RepairService {

    private static final Logger log = LoggerFactory.getLogger(RepairService.class);

    private static final String LOCK_KEY_PREFIX = "atoms:repair:lock:";
    private static final long LOCK_TTL_SECONDS = 180L;
    private static final int LOG_TAIL_CHARS = 6000;

    public record RepairView(
            boolean ignored,
            String message,
            String buildJobId,
            String messageId,
            String status,
            String summary) {
    }

    private record RepairOutcome(List<FileEntry> mergedTree, String summary, String model) {
    }

    private final BuildJobService buildJobService;
    private final BuildJobRepo buildJobRepo;
    private final ProjectRepo projectRepo;
    private final ProjectFileRepo projectFileRepo;
    private final MessageRepo messageRepo;
    private final RepairAttemptRepo repairAttemptRepo;
    private final BuildEventPublisher eventPublisher;
    private final StringRedisTemplate redis;
    private final LlmClient llmClient;
    private final ModelFallbackRunner fallbackRunner;
    private final List<String> models;
    private final int maxAttemptsPerModel;
    private final int maxRepairAttempts;

    public RepairService(BuildJobService buildJobService,
                         BuildJobRepo buildJobRepo,
                         ProjectRepo projectRepo,
                         ProjectFileRepo projectFileRepo,
                         MessageRepo messageRepo,
                         RepairAttemptRepo repairAttemptRepo,
                         BuildEventPublisher eventPublisher,
                         StringRedisTemplate redis,
                         LlmClient llmClient,
                         ModelFallbackRunner fallbackRunner,
                         @Value("${atoms.llm.models:qwen4-max,glm-5.4,kimi-k3.1-pro}") String models,
                         @Value("${atoms.llm.max-attempts-per-model:2}") int maxAttemptsPerModel,
                         @Value("${atoms.repair.max-attempts:3}") int maxRepairAttempts) {
        this.buildJobService = buildJobService;
        this.buildJobRepo = buildJobRepo;
        this.projectRepo = projectRepo;
        this.projectFileRepo = projectFileRepo;
        this.messageRepo = messageRepo;
        this.repairAttemptRepo = repairAttemptRepo;
        this.eventPublisher = eventPublisher;
        this.redis = redis;
        this.llmClient = llmClient;
        this.fallbackRunner = fallbackRunner;
        this.models = parseModels(models);
        this.maxAttemptsPerModel = Math.max(1, maxAttemptsPerModel);
        this.maxRepairAttempts = Math.max(1, maxRepairAttempts);
    }

    public RepairView repair(String jobId, String anonId) {
        BuildJob job = buildJobService.requireOwnedJob(jobId, anonId);
        if (!BuildJob.FAILED.equals(job.status())) {
            throw BizException.badRequest("JOB_NOT_FAILED", "仅构建失败的任务可以发起 AI 修复");
        }
        int used = repairAttemptRepo.countByBuildJobId(jobId);
        if (used >= maxRepairAttempts) {
            throw BizException.conflict("REPAIR_LIMIT_REACHED",
                    "已达到 AI 修复次数上限（" + maxRepairAttempts + " 次），请通过对话补充说明问题");
        }
        String lockKey = LOCK_KEY_PREFIX + jobId;
        String lockValue = IdGen.uuid();
        Boolean locked;
        try {
            locked = redis.opsForValue().setIfAbsent(lockKey, lockValue, Duration.ofSeconds(LOCK_TTL_SECONDS));
        } catch (Exception e) {
            throw new BizException(503, "REPAIR_UNAVAILABLE", "修复服务暂时不可用，请稍后重试");
        }
        if (!Boolean.TRUE.equals(locked)) {
            return new RepairView(true, "AI 修复进行中，请稍候", null, null, null, null);
        }
        String attemptId = lockValue;
        try {
            LocalDateTime now = LocalDateTime.now();
            repairAttemptRepo.insert(new RepairAttempt(attemptId, jobId, used + 1,
                    RepairAttempt.IN_PROGRESS, null, now));

            List<FileEntry> currentTree = projectFileRepo.loadTree(job.projectId());
            Framework framework = projectRepo.findById(job.projectId())
                    .map(p -> Framework.fromStored(p.framework()))
                    .orElse(Framework.VUE);
            String logTail = tailOf(job.logText(), LOG_TAIL_CHARS);
            List<com.atoms.common.llm.LlmMessage> prompt = PromptTemplates.repair(framework, currentTree, logTail);

            ModelFallbackRunner.Result<RepairOutcome> result;
            try {
                result = fallbackRunner.run(models, maxAttemptsPerModel, (model, attempt) -> {
                    String raw = llmClient.complete(model, prompt, true);
                    FileTreeValidator.PatchPlan plan = FileTreeValidator.parsePatch(framework, raw);
                    List<FileEntry> applied = PatchApplier.apply(currentTree, plan.ops(), framework);
                    List<FileEntry> merged = TreeMerge.mergeForBuild(framework, applied);
                    return new RepairOutcome(merged, plan.summary(), model);
                });
            } catch (Exception e) {
                String reason = safeMessage(e);
                repairAttemptRepo.updateStatus(attemptId, RepairAttempt.FAILED, truncate(reason, 1000));
                throw new BizException(502, "REPAIR_FAILED", "AI 修复失败：" + reason + "，可稍后重试");
            }

            RepairOutcome outcome = result.value();
            String summary = outcome.summary() == null || outcome.summary().isBlank()
                    ? "已应用 AI 修复补丁" : outcome.summary();

            // 应用补丁到工作文件树（全量替换为原子操作）
            projectFileRepo.replaceAll(job.projectId(), outcome.mergedTree());
            repairAttemptRepo.updateStatus(attemptId, RepairAttempt.SUCCESS, truncate(summary, 1000));

            String newJobId = IdGen.uuid();
            String msgId = IdGen.uuid();
            LocalDateTime createdAt = LocalDateTime.now().plusNanos(1_000_000);
            BuildJob repairJob = new BuildJob(newJobId, job.projectId(), IdGen.uuid(),
                    FileTreeCodec.toJson(outcome.mergedTree()), BuildJob.QUEUED, 0,
                    null, null, null, BuildJob.SOURCE_REPAIR, createdAt, null, null);
            buildJobRepo.insert(repairJob);
            Message message = new Message(msgId, job.projectId(), Message.ROLE_ASSISTANT, summary,
                    Message.STATUS_BUILDING, outcome.model(), Message.TYPE_REPAIR,
                    null, newJobId, null, createdAt);
            messageRepo.insert(message);
            projectRepo.markBuildStarted(job.projectId(), newJobId);
            eventPublisher.publishRequest(repairJob);

            return new RepairView(false, null, newJobId, msgId, BuildJob.QUEUED, summary);
        } finally {
            releaseLock(lockKey, lockValue);
        }
    }

    private void releaseLock(String lockKey, String lockValue) {
        try {
            String current = redis.opsForValue().get(lockKey);
            if (lockValue.equals(current)) {
                redis.delete(lockKey);
            }
        } catch (Exception e) {
            log.warn("release repair lock {} failed: {}", lockKey, e.getMessage());
        }
    }

    private static List<String> parseModels(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String tailOf(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxChars ? text : text.substring(text.length() - maxChars);
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static String safeMessage(Throwable e) {
        String msg = e.getMessage();
        return msg == null || msg.isBlank() ? e.getClass().getSimpleName() : msg;
    }
}
