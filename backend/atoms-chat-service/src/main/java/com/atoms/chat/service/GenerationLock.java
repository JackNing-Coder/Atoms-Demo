package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import com.atoms.common.util.IdGen;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 同项目生成互斥锁：Redis SETNX atoms:gen:lock:{projectId}，TTL 覆盖生成+构建窗口。
 * 生成中再次发送返回 409 GENERATION_IN_PROGRESS。
 */
@Component
public class GenerationLock {

    public static final String KEY_PREFIX = "atoms:gen:lock:";
    private static final Duration LOCK_TTL = Duration.ofSeconds(600);

    private final StringRedisTemplate redis;

    public GenerationLock(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * 尝试获取项目生成锁；成功返回本次锁的唯一值（用于释放时校验归属），失败抛 409。
     */
    public String acquire(String projectId) {
        String value = IdGen.uuid();
        Boolean acquired;
        try {
            acquired = redis.opsForValue().setIfAbsent(KEY_PREFIX + projectId, value, LOCK_TTL);
        } catch (Exception e) {
            throw new BizException(503, "LOCK_UNAVAILABLE", "生成锁服务暂不可用，请稍后重试");
        }
        if (!Boolean.TRUE.equals(acquired)) {
            throw BizException.conflict("GENERATION_IN_PROGRESS", "当前项目有生成任务进行中，请稍候");
        }
        return value;
    }

    /**
     * 释放锁：仅当锁值匹配时才删除，避免误删其它请求持有的新锁；Redis 异常忽略（依赖 TTL 兜底）。
     */
    public void release(String projectId, String value) {
        if (value == null) {
            return;
        }
        String key = KEY_PREFIX + projectId;
        try {
            String current = redis.opsForValue().get(key);
            if (value.equals(current)) {
                redis.delete(key);
            }
        } catch (Exception ignored) {
            // TTL 到期后自动释放
        }
    }
}
