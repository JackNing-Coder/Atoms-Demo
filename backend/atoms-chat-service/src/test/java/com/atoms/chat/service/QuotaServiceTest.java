package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuotaServiceTest {

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private QuotaService quotaService;

    @BeforeEach
    void setUp() {
        quotaService = new QuotaService(redis, kafkaTemplate, 30, 2);
    }

    @Test
    void withinQuotaIncrementsKeySetsTtlAndSendsUsageEvent() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(1L);

        quotaService.consume("anon-1");

        String expectedKey = "atoms:quota:anon-1:" + QuotaService.today();
        assertTrue(expectedKey.matches("atoms:quota:anon-1:\\d{8}"));
        verify(valueOps).increment(expectedKey);
        verify(redis).expire(expectedKey, Duration.ofDays(2));
        verify(kafkaTemplate).send(eq("atoms.usage.event"), eq("anon-1"), anyString());
    }

    @Test
    void thirtiethRequestAllowedButThirtyFirstRejected() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(30L);
        quotaService.consume("anon-1");
        verify(kafkaTemplate).send(eq("atoms.usage.event"), eq("anon-1"), anyString());

        when(valueOps.increment(anyString())).thenReturn(31L);
        BizException ex = assertThrows(BizException.class, () -> quotaService.consume("anon-1"));
        assertEquals(429, ex.getStatus());
        assertEquals("QUOTA_EXCEEDED", ex.getCode());
        assertTrue(ex.getMessage().contains("今日生成次数已用完"));
        // 仅第一次放行发送事件，超限请求不再发送
        verify(kafkaTemplate, org.mockito.Mockito.times(1)).send(eq("atoms.usage.event"), eq("anon-1"), anyString());
    }

    @Test
    void exceedingQuotaDoesNotSendUsageEvent() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(31L);

        assertThrows(BizException.class, () -> quotaService.consume("anon-1"));

        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void usageEventCarriesIsoDate() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(1L);

        quotaService.consume("anon-1");

        org.mockito.ArgumentCaptor<String> captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(eq("atoms.usage.event"), eq("anon-1"), captor.capture());
        // 消费端按 ISO 日期解析，事件体必须为 yyyy-MM-dd
        assertTrue(captor.getValue().matches(".*\"statDate\":\"\\d{4}-\\d{2}-\\d{2}\".*"));
    }

    @Test
    void nonFirstIncrementDoesNotResetTtl() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(5L);

        quotaService.consume("anon-1");

        verify(redis, never()).expire(anyString(), any(Duration.class));
    }
}
