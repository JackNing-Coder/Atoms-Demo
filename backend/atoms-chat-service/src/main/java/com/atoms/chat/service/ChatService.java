package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.common.client.BuilderInternalClient;
import com.atoms.common.json.JsonUtil;
import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.LlmException;
import com.atoms.common.llm.LlmMessage;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.Project;
import com.atoms.common.prompt.PromptTemplates;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.tree.FileTreeValidator;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.PatchApplier;
import com.atoms.common.tree.TreeMerge;
import com.atoms.common.util.IdGen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 对话式代码生成主流程：
 * 同步校验（归属/内容/互斥锁/配额）→ 持久化用户消息与助手占位消息 → 异步流式生成（SSE）
 * → 校验与落库工作文件树 → 触发构建 → 轮询构建状态并推送版本事件。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    public static final int MAX_CONTENT_LENGTH = 4000;
    private static final long SSE_TIMEOUT_MS = 300_000L;
    private static final long BUILD_POLL_INTERVAL_MS = 1000L;
    private static final long BUILD_POLL_MAX_MS = 240_000L;

    private final ProjectRepo projectRepo;
    private final ProjectFileRepo projectFileRepo;
    private final MessageRepo messageRepo;
    private final VersionRepo versionRepo;
    private final BuildJobRepo buildJobRepo;
    private final GenerationLock generationLock;
    private final QuotaService quotaService;
    private final LlmClient llmClient;
    private final ModelFallbackRunner fallbackRunner;
    private final BuilderInternalClient builderClient;
    private final Executor generationExecutor;
    private final List<String> models;
    private final int maxAttemptsPerModel;

    public ChatService(ProjectRepo projectRepo,
                       ProjectFileRepo projectFileRepo,
                       MessageRepo messageRepo,
                       VersionRepo versionRepo,
                       BuildJobRepo buildJobRepo,
                       GenerationLock generationLock,
                       QuotaService quotaService,
                       LlmClient llmClient,
                       ModelFallbackRunner fallbackRunner,
                       BuilderInternalClient builderClient,
                       @Qualifier("generationExecutor") Executor generationExecutor,
                       @Value("${atoms.llm.models:qwen4-max,glm-5.4,kimi-k3.1-pro}") String models,
                       @Value("${atoms.llm.max-attempts-per-model:2}") int maxAttemptsPerModel) {
        this.projectRepo = projectRepo;
        this.projectFileRepo = projectFileRepo;
        this.messageRepo = messageRepo;
        this.versionRepo = versionRepo;
        this.buildJobRepo = buildJobRepo;
        this.generationLock = generationLock;
        this.quotaService = quotaService;
        this.llmClient = llmClient;
        this.fallbackRunner = fallbackRunner;
        this.builderClient = builderClient;
        this.generationExecutor = generationExecutor;
        this.models = Arrays.stream(models.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        this.maxAttemptsPerModel = Math.max(1, maxAttemptsPerModel);
    }

    public List<Message> listMessages(String projectId, String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        projectRepo.findByIdAndAnon(projectId, owner)
                .orElseThrow(() -> BizException.notFound("PROJECT_NOT_FOUND", "项目不存在或无权访问"));
        return messageRepo.listByProject(projectId);
    }

    /**
     * 发送消息并开始流式生成。同步阶段完成所有校验与持久化准备，之后在后台线程推送 SSE 事件。
     */
    public SseEmitter sendMessage(String anonId, String projectId, String content) {
        String owner = AuthHeaders.requireAnonId(anonId);
        if (content == null || content.isBlank()) {
            throw BizException.badRequest("CONTENT_REQUIRED", "消息内容不能为空");
        }
        String trimmed = content.trim();
        if (trimmed.length() > MAX_CONTENT_LENGTH) {
            throw BizException.badRequest("CONTENT_TOO_LONG", "消息内容过长（最多 " + MAX_CONTENT_LENGTH + " 字）");
        }
        Project project = projectRepo.findByIdAndAnon(projectId, owner)
                .orElseThrow(() -> BizException.notFound("PROJECT_NOT_FOUND", "项目不存在或无权访问"));

        // 互斥锁先于配额：生成中的重复请求直接 409，不扣减配额也不调用模型
        String lockValue = generationLock.acquire(projectId);
        try {
            quotaService.consume(owner);
        } catch (RuntimeException e) {
            generationLock.release(projectId, lockValue);
            throw e;
        }

        List<FileEntry> currentTree = projectFileRepo.loadTree(projectId);
        List<Message> historyMessages = messageRepo.listByProject(projectId);
        boolean firstRound = isFirstRound(projectId, historyMessages);
        List<LlmMessage> history = toLlmHistory(historyMessages);

        LocalDateTime now = LocalDateTime.now();
        Message userMessage = new Message(IdGen.uuid(), projectId, Message.ROLE_USER, trimmed,
                Message.STATUS_DONE, null, Message.TYPE_CHAT, null, null, null, now);
        Message assistantMessage = new Message(IdGen.uuid(), projectId, Message.ROLE_ASSISTANT, "",
                Message.STATUS_STREAMING, null, firstRound ? Message.TYPE_GEN : Message.TYPE_PATCH,
                null, null, userMessage.id(), now.plusNanos(1_000_000));
        try {
            messageRepo.insert(userMessage);
            messageRepo.insert(assistantMessage);
        } catch (RuntimeException e) {
            generationLock.release(projectId, lockValue);
            throw e;
        }

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onCompletion(() -> log.debug("sse completed: {}", assistantMessage.id()));
        emitter.onTimeout(() -> log.debug("sse timeout: {}", assistantMessage.id()));
        emitter.onError(e -> log.debug("sse error: {}", e.getMessage()));
        try {
            generationExecutor.execute(() -> runGeneration(emitter, project, assistantMessage.id(),
                    firstRound, currentTree, history, trimmed, lockValue));
        } catch (RejectedExecutionException e) {
            messageRepo.updateStatusAndContent(assistantMessage.id(), Message.STATUS_FAILED,
                    "生成失败：系统繁忙，请稍后重试", null);
            generationLock.release(projectId, lockValue);
            throw new BizException(503, "SYSTEM_BUSY", "系统繁忙，请稍后重试");
        }
        return emitter;
    }

    private boolean isFirstRound(String projectId, List<Message> historyMessages) {
        if (!versionRepo.listByProjectDesc(projectId).isEmpty()) {
            return false;
        }
        // 尚无版本但已有一次成功产出文件树（GEN/PATCH 且 model 非空）：按追问补丁协议继续
        return historyMessages.stream().noneMatch(m -> Message.ROLE_ASSISTANT.equals(m.role())
                && (Message.TYPE_GEN.equals(m.msgType()) || Message.TYPE_PATCH.equals(m.msgType()))
                && m.model() != null);
    }

    private List<LlmMessage> toLlmHistory(List<Message> historyMessages) {
        List<LlmMessage> history = new ArrayList<>();
        for (Message m : historyMessages) {
            if (Message.ROLE_USER.equals(m.role())) {
                if (m.content() != null && !m.content().isBlank()) {
                    history.add(LlmMessage.user(m.content()));
                }
            } else if (Message.ROLE_ASSISTANT.equals(m.role())
                    && Message.STATUS_DONE.equals(m.status())
                    && m.content() != null && !m.content().isBlank()) {
                history.add(LlmMessage.assistant(m.content()));
            }
        }
        return history;
    }

    private record GenerationOutcome(List<FileEntry> tree, String summary, String model) {
    }

    private void runGeneration(SseEmitter emitter,
                               Project project,
                               String assistantMsgId,
                               boolean firstRound,
                               List<FileEntry> currentTree,
                               List<LlmMessage> history,
                               String userRequest,
                               String lockValue) {
        String projectId = project.id();
        Framework framework = Framework.fromStored(project.framework());
        try {
            List<LlmMessage> prompt = firstRound
                    ? PromptTemplates.generateFiles(framework, currentTree, history, userRequest)
                    : PromptTemplates.generatePatch(framework, currentTree, history, userRequest);

            ModelFallbackRunner.Result<GenerationOutcome> result = fallbackRunner.run(
                    models, maxAttemptsPerModel, (model, attempt) -> {
                        if (attempt > 1) {
                            // 同模型重试或降级后重置前端已累积的流式片段
                            sendEvent(emitter, "message.delta",
                                    payload("messageId", assistantMsgId, "delta", "", "reset", true));
                        }
                        String raw = llmClient.stream(model, prompt, true, delta ->
                                sendEvent(emitter, "message.delta",
                                        payload("messageId", assistantMsgId, "delta", delta)));
                        if (firstRound) {
                            FileTreeValidator.GenerationPlan plan = FileTreeValidator.parseGeneration(framework, raw);
                            List<FileEntry> merged = TreeMerge.mergeForBuild(framework, plan.files());
                            return new GenerationOutcome(merged, plan.summary(), model);
                        }
                        FileTreeValidator.PatchPlan plan = FileTreeValidator.parsePatch(framework, raw);
                        List<FileEntry> applied = PatchApplier.apply(currentTree, plan.ops(), framework);
                        List<FileEntry> merged = TreeMerge.mergeForBuild(framework, applied);
                        return new GenerationOutcome(merged, plan.summary(), model);
                    });

            GenerationOutcome outcome = result.value();
            projectFileRepo.replaceAll(projectId, outcome.tree());
            messageRepo.updateGenerationSuccess(assistantMsgId, Message.STATUS_BUILDING,
                    outcome.summary(), outcome.model());
            sendEvent(emitter, "message.status", payload(
                    "messageId", assistantMsgId,
                    "status", Message.STATUS_BUILDING,
                    "content", outcome.summary(),
                    "model", outcome.model()));

            BuilderInternalClient.BuildJobCreated job;
            try {
                job = builderClient.createBuildJob(new BuilderInternalClient.CreateBuildJobRequest(
                        projectId,
                        FileTreeCodec.toJson(outcome.tree()),
                        firstRound ? BuildJob.SOURCE_GEN : BuildJob.SOURCE_PATCH,
                        assistantMsgId,
                        IdGen.uuid()));
            } catch (RuntimeException e) {
                String failText = (outcome.summary() == null ? "" : outcome.summary() + "\n\n")
                        + "构建任务创建失败：" + safeMessage(e) + "，请重试";
                messageRepo.updateStatusAndContent(assistantMsgId, Message.STATUS_FAILED,
                        failText, outcome.model());
                sendError(emitter, assistantMsgId, "BUILD_SUBMIT_FAILED", "构建任务创建失败，请稍后重试");
                sendEvent(emitter, "message.status", payload(
                        "messageId", assistantMsgId, "status", Message.STATUS_FAILED));
                return;
            }

            messageRepo.linkBuildJob(assistantMsgId, job.id());
            projectRepo.markBuildStarted(projectId, job.id());
            sendEvent(emitter, "build.status", payload(
                    "messageId", assistantMsgId,
                    "buildJobId", job.id(),
                    "status", job.status() == null ? BuildJob.QUEUED : job.status()));

            pollBuild(emitter, assistantMsgId, job.id());
        } catch (Exception e) {
            log.warn("generation failed for project {}: {}", projectId, e.getMessage());
            String reason = e instanceof LlmException || e.getMessage() != null
                    ? safeMessage(e) : "未知错误";
            String failText = "生成失败：" + truncate(reason, 300) + "，请重试";
            try {
                messageRepo.updateStatusAndContent(assistantMsgId, Message.STATUS_FAILED, failText, null);
            } catch (Exception persistError) {
                log.warn("mark message failed error: {}", persistError.getMessage());
            }
            sendError(emitter, assistantMsgId, "GENERATION_FAILED", failText);
            sendEvent(emitter, "message.status", payload(
                    "messageId", assistantMsgId, "status", Message.STATUS_FAILED));
        } finally {
            generationLock.release(projectId, lockValue);
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 客户端可能已断开
            }
        }
    }

    private void pollBuild(SseEmitter emitter, String assistantMsgId, String buildJobId) {
        long deadline = System.currentTimeMillis() + BUILD_POLL_MAX_MS;
        String lastStatus = BuildJob.QUEUED;
        while (System.currentTimeMillis() < deadline) {
            Optional<BuildJob> maybe = buildJobRepo.findById(buildJobId);
            if (maybe.isEmpty()) {
                sendError(emitter, assistantMsgId, "BUILD_JOB_NOT_FOUND", "构建任务不存在");
                sendEvent(emitter, "message.status", payload(
                        "messageId", assistantMsgId, "status", Message.STATUS_FAILED));
                return;
            }
            BuildJob job = maybe.get();
            String status = job.status() == null ? BuildJob.QUEUED : job.status();
            if (!status.equals(lastStatus)) {
                lastStatus = status;
                sendEvent(emitter, "build.status", payload(
                        "messageId", assistantMsgId, "buildJobId", buildJobId, "status", status));
            }
            if (BuildJob.BUILT.equals(status)) {
                Optional<AppVersion> versionOpt = versionRepo.findByBuildJobId(buildJobId);
                if (versionOpt.isPresent()) {
                    AppVersion v = versionOpt.get();
                    sendEvent(emitter, "version.created", payload(
                            "messageId", assistantMsgId,
                            "version", versionPayload(v)));
                    sendEvent(emitter, "message.status", payload(
                            "messageId", assistantMsgId,
                            "status", Message.STATUS_DONE,
                            "versionId", v.id()));
                } else {
                    sendEvent(emitter, "message.status", payload(
                            "messageId", assistantMsgId, "status", Message.STATUS_DONE));
                }
                return;
            }
            if (BuildJob.FAILED.equals(status) || BuildJob.CANCELLED.equals(status)) {
                String summary = job.errorSummary() == null || job.errorSummary().isBlank()
                        ? "构建失败，请查看日志或使用 AI 修复" : job.errorSummary();
                sendError(emitter, assistantMsgId, "BUILD_FAILED", summary);
                sendEvent(emitter, "message.status", payload(
                        "messageId", assistantMsgId,
                        "status", Message.STATUS_FAILED,
                        "buildJobId", buildJobId));
                return;
            }
            if (!sleepQuietly(BUILD_POLL_INTERVAL_MS)) {
                return;
            }
        }
        // 轮询窗口结束仍在构建：保持 BUILDING，前端可继续通过构建状态接口查询
        sendEvent(emitter, "build.status", payload(
                "messageId", assistantMsgId, "buildJobId", buildJobId, "status", lastStatus));
    }

    private static Map<String, Object> versionPayload(AppVersion v) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", v.id());
        map.put("projectId", v.projectId());
        map.put("seq", v.seq());
        map.put("name", v.name());
        map.put("summary", v.summary());
        map.put("model", v.model());
        map.put("buildJobId", v.buildJobId());
        map.put("createdAt", v.createdAt() == null ? null : v.createdAt().toString());
        map.put("artifactAvailable", true);
        return map;
    }

    private void sendError(SseEmitter emitter, String messageId, String code, String message) {
        sendEvent(emitter, "error", payload(
                "messageId", messageId, "code", code, "message", message));
    }

    private void sendEvent(SseEmitter emitter, String eventName, Map<String, Object> data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(JsonUtil.toJson(data)));
        } catch (IOException | IllegalStateException e) {
            // 客户端断开或流已关闭：忽略，生成继续执行并落库
            log.debug("sse send ignored ({}): {}", eventName, e.getMessage());
        }
    }

    private static Map<String, Object> payload(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] != null) {
                map.put(String.valueOf(kv[i]), kv[i + 1]);
            }
        }
        return map;
    }

    private static boolean sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String safeMessage(Throwable e) {
        String msg = e.getMessage();
        return msg == null || msg.isBlank() ? e.getClass().getSimpleName() : msg;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }
}
