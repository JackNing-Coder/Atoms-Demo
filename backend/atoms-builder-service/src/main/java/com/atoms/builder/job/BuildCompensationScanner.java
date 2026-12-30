package com.atoms.builder.job;

import com.atoms.builder.messaging.BuildEventPublisher;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 构建补偿扫描（状态真源为 MySQL build_job，Kafka 仅投递）：
 * 1) QUEUED 超过 queue-timeout 仍未开始：重新投递 atoms.build.request（丢弃消息/消费者重启自愈）；
 * 2) BUILDING 超过 timeout+宽限仍未结束：判定执行中断，标记 FAILED 并回写项目与消息状态。
 */
@Component
public class BuildCompensationScanner {

    private static final Logger log = LoggerFactory.getLogger(BuildCompensationScanner.class);
    private static final int BATCH_LIMIT = 20;
    private static final long BUILD_GRACE_SECONDS = 120L;

    private final BuildJobRepo buildJobRepo;
    private final ProjectRepo projectRepo;
    private final MessageRepo messageRepo;
    private final BuildEventPublisher eventPublisher;
    private final int queueTimeoutSeconds;
    private final int timeoutSeconds;

    public BuildCompensationScanner(BuildJobRepo buildJobRepo,
                                    ProjectRepo projectRepo,
                                    MessageRepo messageRepo,
                                    BuildEventPublisher eventPublisher,
                                    @Value("${atoms.build.queue-timeout-seconds:60}") int queueTimeoutSeconds,
                                    @Value("${atoms.build.timeout-seconds:120}") int timeoutSeconds) {
        this.buildJobRepo = buildJobRepo;
        this.projectRepo = projectRepo;
        this.messageRepo = messageRepo;
        this.eventPublisher = eventPublisher;
        this.queueTimeoutSeconds = Math.max(5, queueTimeoutSeconds);
        this.timeoutSeconds = Math.max(10, timeoutSeconds);
    }

    @Scheduled(fixedDelayString = "${atoms.build.queue-scan-interval-ms:15000}", initialDelay = 10000)
    public void scan() {
        try {
            rescanStaleQueued();
        } catch (Exception e) {
            log.warn("compensation scan (QUEUED) error: {}", e.getMessage());
        }
        try {
            failStaleBuilding();
        } catch (Exception e) {
            log.warn("compensation scan (BUILDING) error: {}", e.getMessage());
        }
    }

    void rescanStaleQueued() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(queueTimeoutSeconds);
        List<BuildJob> stale = buildJobRepo.listQueuedBefore(cutoff, BATCH_LIMIT);
        for (BuildJob job : stale) {
            log.info("rescan stale QUEUED build job {} (versionKey {})", job.id(), job.versionKey());
            eventPublisher.publishRequest(job);
        }
    }

    void failStaleBuilding() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(timeoutSeconds + BUILD_GRACE_SECONDS);
        List<BuildJob> stale = buildJobRepo.listBuildingBefore(cutoff, BATCH_LIMIT);
        for (BuildJob job : stale) {
            LocalDateTime now = LocalDateTime.now();
            String error = "构建执行中断（服务重启或超时）";
            buildJobRepo.markFailed(job.id(), error,
                    job.logText() == null ? "" : job.logText(), now);
            projectRepo.markBuildFailed(job.projectId());
            messageRepo.updateByBuildJob(job.id(), Message.STATUS_FAILED, null);
            buildJobRepo.clearBuildJobLink(job.id());
            eventPublisher.publishResult(job, BuildJob.FAILED, null, error);
            log.info("marked stale BUILDING build job {} as FAILED", job.id());
        }
    }
}
