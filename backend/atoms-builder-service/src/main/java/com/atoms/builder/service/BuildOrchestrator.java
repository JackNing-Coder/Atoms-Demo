package com.atoms.builder.service;

import com.atoms.builder.client.SandboxClient;
import com.atoms.builder.messaging.BuildEventPublisher;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.TreeMerge;
import com.atoms.common.util.FsUtil;
import com.atoms.common.util.IdGen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 构建编排：QUEUED -> BUILDING -> BUILT/FAILED。
 * 幂等保障：版本键 Redis 锁 + markBuilding 条件更新（QUEUED->BUILDING 影响行数）。
 * 成功时在单个数据库事务内创建 version、回写 project 指针与 message 状态。
 */
@Service
public class BuildOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(BuildOrchestrator.class);
    private static final int MAX_LOG_CHARS = 64_000;

    private final BuildJobRepo buildJobRepo;
    private final ProjectRepo projectRepo;
    private final MessageRepo messageRepo;
    private final VersionRepo versionRepo;
    private final SandboxClient sandboxClient;
    private final BuildEventPublisher eventPublisher;
    private final StringRedisTemplate redis;
    private final TransactionTemplate transactionTemplate;
    private final Path dataRoot;
    private final int timeoutSeconds;

    public BuildOrchestrator(BuildJobRepo buildJobRepo,
                             ProjectRepo projectRepo,
                             MessageRepo messageRepo,
                             VersionRepo versionRepo,
                             SandboxClient sandboxClient,
                             BuildEventPublisher eventPublisher,
                             StringRedisTemplate redis,
                             TransactionTemplate transactionTemplate,
                             @Value("${atoms.data-root:/data/atoms}") String dataRoot,
                             @Value("${atoms.build.timeout-seconds:120}") int timeoutSeconds) {
        this.buildJobRepo = buildJobRepo;
        this.projectRepo = projectRepo;
        this.messageRepo = messageRepo;
        this.versionRepo = versionRepo;
        this.sandboxClient = sandboxClient;
        this.eventPublisher = eventPublisher;
        this.redis = redis;
        this.transactionTemplate = transactionTemplate;
        this.dataRoot = Path.of(dataRoot);
        this.timeoutSeconds = timeoutSeconds;
    }

    public void process(String buildJobId) {
        Optional<BuildJob> maybe = buildJobRepo.findById(buildJobId);
        if (maybe.isEmpty()) {
            return;
        }
        BuildJob job = maybe.get();
        if (!BuildJob.QUEUED.equals(job.status())) {
            // 重复投递或已处理：直接忽略
            return;
        }
        String lockKey = "atoms:build:lock:" + job.versionKey();
        Boolean locked;
        try {
            locked = redis.opsForValue().setIfAbsent(lockKey, job.id(),
                    Duration.ofSeconds(timeoutSeconds + 180L));
        } catch (Exception e) {
            log.warn("build lock unavailable for job {}: {}", buildJobId, e.getMessage());
            return;
        }
        if (!Boolean.TRUE.equals(locked)) {
            log.info("build job {} skipped: lock held for versionKey {}", buildJobId, job.versionKey());
            return;
        }
        Path workDir = null;
        try {
            int updated = buildJobRepo.markBuilding(buildJobId, LocalDateTime.now());
            if (updated == 0) {
                return;
            }
            messageRepo.markBuildingByBuildJob(buildJobId);

            Framework framework = projectRepo.findById(job.projectId())
                    .map(p -> Framework.fromStored(p.framework()))
                    .orElse(Framework.VUE);
            List<FileEntry> merged = TreeMerge.mergeForBuild(framework, FileTreeCodec.fromJson(job.candidateTree()));
            workDir = prepareWorkDir(buildJobId);
            writeTree(workDir, merged);

            SandboxClient.SandboxResult result;
            try {
                result = sandboxClient.runBuild(buildJobId, workDir, framework);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failIfNotFinished(job, "构建执行被中断", "interrupted");
                return;
            } catch (Exception e) {
                failIfNotFinished(job, "构建容器执行异常：" + safeMessage(e), "sandbox error: " + e);
                return;
            }
            if (result.timedOut()) {
                failIfNotFinished(job, "构建超时（超过 " + timeoutSeconds + " 秒）已终止", result.logs());
                return;
            }
            if (result.exitCode() != 0) {
                failIfNotFinished(job, summarizeFailure(result.exitCode(), result.logs()), result.logs());
                return;
            }
            Path distDir = workDir.resolve("dist");
            if (!Files.exists(distDir.resolve("index.html"))) {
                failIfNotFinished(job, "构建未产出 dist/index.html", result.logs());
                return;
            }
            completeSuccess(job, merged, distDir, result.logs());
        } catch (Exception e) {
            log.warn("build job {} failed unexpectedly: {}", buildJobId, e.getMessage(), e);
            failIfNotFinished(job, "构建服务内部错误：" + safeMessage(e), e.toString());
        } finally {
            if (workDir != null) {
                FsUtil.deleteRecursively(workDir);
            }
            releaseLock(lockKey, job.id());
        }
    }

    private Path prepareWorkDir(String jobId) throws IOException {
        Path dir = dataRoot.resolve("build-tmp").resolve(jobId);
        FsUtil.deleteRecursively(dir);
        Files.createDirectories(dir);
        setPermissions(dir, "rwxrwxrwx");
        return dir;
    }

    private void writeTree(Path workDir, List<FileEntry> tree) throws IOException {
        for (FileEntry file : tree) {
            Path target = workDir.resolve(file.path()).normalize();
            if (!target.startsWith(workDir)) {
                continue;
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(target, file.content() == null ? "" : file.content(), StandardCharsets.UTF_8);
            setPermissions(target, "rw-r--r--");
        }
        // 目录统一 0777：容器内以 uid 1000 运行，需要在工作目录创建 node_modules 符号链接与 dist
        try (Stream<Path> walk = Files.walk(workDir)) {
            walk.filter(Files::isDirectory).forEach(p -> setPermissions(p, "rwxrwxrwx"));
        }
    }

    private static void setPermissions(Path path, String perm) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(perm));
        } catch (Exception ignored) {
            // 非 POSIX 文件系统（如本地 Windows 单测）忽略
        }
    }

    private void completeSuccess(BuildJob job, List<FileEntry> mergedTree, Path distDir, String logs) {
        String versionId = IdGen.uuid();
        String artifactRelPath = "preview/" + job.projectId() + "/" + versionId;
        Path targetDir = dataRoot.resolve(artifactRelPath);
        try {
            FsUtil.copyRecursively(distDir, targetDir);
        } catch (IOException e) {
            failIfNotFinished(job, "构建产物落盘失败：" + e.getMessage(), logs);
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int seq = versionRepo.maxSeq(job.projectId()) + 1;
                Optional<Message> msgOpt = messageRepo.findLatestByBuildJobId(job.id());
                String summary = msgOpt.map(Message::content).orElse("");
                String model = msgOpt.map(Message::model).orElse(null);
                AppVersion version = new AppVersion(versionId, job.projectId(), seq, "版本 " + seq, summary, model,
                        FileTreeCodec.toJson(mergedTree), artifactRelPath, job.id(), now);
                versionRepo.insert(version);
                buildJobRepo.markSuccess(job.id(), artifactRelPath, truncate(logs, MAX_LOG_CHARS), now);
                projectRepo.markBuildSuccess(job.projectId(), versionId);
                messageRepo.updateByBuildJob(job.id(), Message.STATUS_DONE, versionId);
            });
        } catch (Exception e) {
            FsUtil.deleteRecursively(targetDir);
            failIfNotFinished(job, "构建结果保存失败：" + safeMessage(e), logs);
            return;
        }
        eventPublisher.publishResult(job, BuildJob.BUILT, artifactRelPath, null);
        log.info("build job {} succeeded, version {} (seq {})", job.id(), versionId,
                versionRepo.findByBuildJobId(job.id()).map(AppVersion::seq).orElse(-1));
    }

    private void failIfNotFinished(BuildJob job, String errorSummary, String logs) {
        Optional<BuildJob> current = buildJobRepo.findById(job.id());
        if (current.isPresent() && !BuildJob.BUILDING.equals(current.get().status())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        buildJobRepo.markFailed(job.id(), truncate(errorSummary, 500),
                truncate(logs == null ? "" : logs, MAX_LOG_CHARS), now);
        projectRepo.markBuildFailed(job.projectId());
        messageRepo.updateByBuildJob(job.id(), Message.STATUS_FAILED, null);
        eventPublisher.publishResult(job, BuildJob.FAILED, null, errorSummary);
        log.info("build job {} failed: {}", job.id(), errorSummary);
    }

    private void releaseLock(String lockKey, String lockValue) {
        try {
            String current = redis.opsForValue().get(lockKey);
            if (lockValue.equals(current)) {
                redis.delete(lockKey);
            }
        } catch (Exception ignored) {
            // TTL 兜底释放
        }
    }

    /**
     * 从日志中提取可读的失败摘要：跳过栈帧与源码片段，优先取 error 提示行并附带下一行关键信息，
     * 避免取到末尾无意义的控制残留或堆栈行。
     */
    static String summarizeFailure(int exitCode, String logs) {
        String window = tailOf(logs == null ? "" : logs, 4000).trim();
        if (window.isEmpty()) {
            return "构建失败（退出码 " + exitCode + "）";
        }
        List<String> lines = window.lines()
                .map(String::trim)
                .filter(l -> !l.isEmpty())
                .filter(l -> !l.startsWith("at ") && !l.startsWith("file:"))
                .filter(l -> !l.matches("^[\\\\/|^~\\-=\\s]+$"))
                .filter(l -> !l.matches("^\\d+\\s*\\|.*"))
                .toList();
        if (lines.isEmpty()) {
            return "构建失败（退出码 " + exitCode + "）";
        }
        int picked = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (ERROR_PRIORITY.matcher(lines.get(i)).find()) {
                picked = i;
                break;
            }
        }
        if (picked < 0) {
            for (int i = 0; i < lines.size(); i++) {
                if (ERROR_FALLBACK.matcher(lines.get(i)).find()) {
                    picked = i;
                    break;
                }
            }
        }
        if (picked < 0) {
            picked = lines.size() - 1;
        }
        StringBuilder detail = new StringBuilder(lines.get(picked));
        if (picked + 1 < lines.size()) {
            String next = lines.get(picked + 1);
            if (!next.startsWith("^") && !next.startsWith("/workspace")
                    && !next.matches("^[\\\\/|^~\\-=\\s]+$")) {
                detail.append(" ").append(next);
            }
        }
        return truncate("构建失败（退出码 " + exitCode + "）：" + detail, 400);
    }

    private static final java.util.regex.Pattern ERROR_PRIORITY = java.util.regex.Pattern.compile(
            "(?i)(error during build|error:|syntaxerror|syntax error|not found|cannot find|failed to|invalid expression|\\[vite:|transform failed|plugin:vite:|cannot find module)");
    private static final java.util.regex.Pattern ERROR_FALLBACK = java.util.regex.Pattern.compile(
            "(?i)(error|failed|cannot|invalid)");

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
