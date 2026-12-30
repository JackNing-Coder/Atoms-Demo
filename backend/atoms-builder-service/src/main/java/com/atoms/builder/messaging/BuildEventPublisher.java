package com.atoms.builder.messaging;

import com.atoms.common.json.JsonUtil;
import com.atoms.common.model.BuildJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 构建相关 Kafka 事件生产：build.request 投递构建任务，build.result 广播构建结果（审计/扩展用）。
 * Kafka 仅作投递解耦，状态真源为 MySQL build_job；发送失败由 QUEUED 补偿扫描兜底重投。
 */
@Component
public class BuildEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(BuildEventPublisher.class);

    public static final String TOPIC_BUILD_REQUEST = "atoms.build.request";
    public static final String TOPIC_BUILD_RESULT = "atoms.build.result";

    private final KafkaTemplate<String, String> kafkaTemplate;

    public BuildEventPublisher(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishRequest(BuildJob job) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("buildJobId", job.id());
        payload.put("projectId", job.projectId());
        payload.put("versionKey", job.versionKey());
        payload.put("source", job.source());
        send(TOPIC_BUILD_REQUEST, job.id(), payload);
    }

    public void publishResult(BuildJob job, String status, String artifactPath, String errorSummary) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("buildJobId", job.id());
        payload.put("projectId", job.projectId());
        payload.put("status", status);
        payload.put("artifactPath", artifactPath);
        payload.put("errorSummary", errorSummary);
        send(TOPIC_BUILD_RESULT, job.id(), payload);
    }

    private void send(String topic, String key, Map<String, Object> payload) {
        try {
            kafkaTemplate.send(topic, key, JsonUtil.toJson(payload));
        } catch (Exception e) {
            log.warn("publish kafka event failed topic={} key={}: {}", topic, key, e.getMessage());
        }
    }
}
