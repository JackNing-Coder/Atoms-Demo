package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import com.atoms.common.json.JsonUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每日生成配额：Redis INCR atoms:quota:{anonId}:{yyyyMMdd}（TTL 默认 2 天），
 * 超限返回 429 QUOTA_EXCEEDED；放行后异步发送 atoms.usage.event 供 usage_daily 审计。
 */
@Service
public class QuotaService {

    private static final Logger log = LoggerFactory.getLogger(QuotaService.class);

    public static final String TOPIC_USAGE_EVENT = "atoms.usage.event";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final StringRedisTemplate redis;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int dailyLimit;
    private final int ttlDays;

    public QuotaService(StringRedisTemplate redis,
                        KafkaTemplate<String, String> kafkaTemplate,
                        @Value("${atoms.quota.daily-limit:30}") int dailyLimit,
                        @Value("${atoms.quota.ttl-days:2}") int ttlDays) {
        this.redis = redis;
        this.kafkaTemplate = kafkaTemplate;
        this.dailyLimit = dailyLimit;
        this.ttlDays = ttlDays;
    }

    /**
     * 占用一次当日配额；超限抛 429 且不发送使用事件。
     */
    public void consume(String anonId) {
        String statDate = today();
        String key = quotaKey(anonId, statDate);
        Long count;
        try {
            count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofDays(ttlDays));
            }
        } catch (Exception e) {
            throw new BizException(503, "QUOTA_UNAVAILABLE", "配额服务暂不可用，请稍后重试");
        }
        if (count == null) {
            throw new BizException(503, "QUOTA_UNAVAILABLE", "配额服务暂不可用，请稍后重试");
        }
        if (count > dailyLimit) {
            throw BizException.tooManyRequests("QUOTA_EXCEEDED",
                    "今日生成次数已用完（" + dailyLimit + " 次/日），明日重置");
        }
        publishUsageEvent(anonId, statDate);
    }

    public int dailyLimit() {
        return dailyLimit;
    }

    static String today() {
        return LocalDate.now(ZONE).format(DAY_FORMAT);
    }

    static String quotaKey(String anonId, String statDate) {
        return "atoms:quota:" + anonId + ":" + statDate;
    }

    private void publishUsageEvent(String anonId, String statDate) {
        try {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("anonId", anonId);
            // 事件消费端按 ISO 日期（yyyy-MM-dd）解析，统计 Key 仍用紧凑格式 yyyyMMdd
            event.put("statDate", LocalDate.parse(statDate, DAY_FORMAT).toString());
            event.put("delta", 1);
            event.put("type", "GEN");
            kafkaTemplate.send(TOPIC_USAGE_EVENT, anonId, JsonUtil.toJson(event));
        } catch (Exception e) {
            // 审计事件异步落库，失败不阻塞生成主流程
            log.warn("publish usage event failed: {}", e.getMessage());
        }
    }
}
