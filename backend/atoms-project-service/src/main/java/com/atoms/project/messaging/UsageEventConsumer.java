package com.atoms.project.messaging;

import com.atoms.common.json.JsonUtil;
import com.atoms.common.repo.UsageRepo;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 消费 atoms.usage.event，异步将匿名用户每日生成用量落库 usage_daily。
 * 事件格式：{"anonId":"...","statDate":"yyyy-MM-dd","delta":1,"type":"GEN","model":"..."}
 */
@Component
public class UsageEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(UsageEventConsumer.class);

    private final UsageRepo usageRepo;

    public UsageEventConsumer(UsageRepo usageRepo) {
        this.usageRepo = usageRepo;
    }

    @KafkaListener(topics = "atoms.usage.event", groupId = "${spring.kafka.consumer.group-id:atoms-project-service}")
    public void onUsageEvent(String payload) {
        try {
            JsonNode node = JsonUtil.readTree(payload);
            String anonId = node.path("anonId").asText("");
            if (anonId.isBlank()) {
                return;
            }
            String statDateText = node.path("statDate").asText("");
            LocalDate statDate = parseDate(statDateText);
            int delta = node.has("delta") ? node.path("delta").asInt(1) : 1;
            if (delta <= 0) {
                delta = 1;
            }
            usageRepo.upsertDaily(anonId, statDate, delta);
        } catch (Exception e) {
            log.warn("failed to consume usage event: {}", e.getMessage());
        }
    }

    /** 兼容历史事件的 yyyyMMdd 与标准的 yyyy-MM-dd 两种日期格式。 */
    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return LocalDate.now();
        }
        String trimmed = text.trim();
        return trimmed.length() == 8
                ? LocalDate.parse(trimmed, DateTimeFormatter.BASIC_ISO_DATE)
                : LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
