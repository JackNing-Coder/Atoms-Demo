package com.atoms.builder.messaging;

import com.atoms.builder.service.BuildOrchestrator;
import com.atoms.common.json.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 构建请求消费者：并发度 1（见 application.yml listener.concurrency），
 * 同版本键由 Redis 锁与 QUEUED->BUILDING 条件更新保证只执行一次；
 * 消费失败不抛异常，由 QUEUED 超时补偿扫描兜底重投。
 */
@Component
public class BuildJobConsumer {

    private static final Logger log = LoggerFactory.getLogger(BuildJobConsumer.class);

    private final BuildOrchestrator orchestrator;

    public BuildJobConsumer(BuildOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @KafkaListener(
            topics = BuildEventPublisher.TOPIC_BUILD_REQUEST,
            groupId = "${spring.kafka.consumer.group-id:atoms-builder-service}")
    public void onMessage(String payload) {
        String buildJobId = extractJobId(payload);
        if (buildJobId == null || buildJobId.isBlank()) {
            log.warn("ignore build request without buildJobId: {}", payload);
            return;
        }
        try {
            orchestrator.process(buildJobId);
        } catch (Exception e) {
            log.warn("consume build request failed jobId={}: {}", buildJobId, e.getMessage(), e);
        }
    }

    private static String extractJobId(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode node = JsonUtil.readTree(payload);
            JsonNode id = node.get("buildJobId");
            return id == null || id.isNull() ? null : id.asText();
        } catch (Exception e) {
            return null;
        }
    }
}
