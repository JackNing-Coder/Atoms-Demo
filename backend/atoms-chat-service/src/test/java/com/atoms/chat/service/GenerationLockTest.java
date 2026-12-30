package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GenerationLockTest {

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private GenerationLock lock;

    @BeforeEach
    void setUp() {
        lock = new GenerationLock(redis);
    }

    @Test
    void acquireSuccessSetsKeyWithTtlAndReturnsUniqueValue() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("atoms:gen:lock:p1"), anyString(), eq(Duration.ofSeconds(600))))
                .thenReturn(true);

        String first = lock.acquire("p1");
        String second = lock.acquire("p1");

        assertNotNull(first);
        assertEquals(32, first.length());
        assertNotEquals(first, second);
        verify(valueOps, org.mockito.Mockito.times(2))
                .setIfAbsent(eq("atoms:gen:lock:p1"), anyString(), eq(Duration.ofSeconds(600)));
    }

    @Test
    void acquireConflictThrows409GenerationInProgress() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("atoms:gen:lock:p1"), anyString(), eq(Duration.ofSeconds(600))))
                .thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> lock.acquire("p1"));

        assertEquals(409, ex.getStatus());
        assertEquals("GENERATION_IN_PROGRESS", ex.getCode());
    }

    @Test
    void releaseDeletesKeyOnlyWhenValueMatches() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("atoms:gen:lock:p1")).thenReturn("value-1");

        lock.release("p1", "value-1");
        verify(redis).delete("atoms:gen:lock:p1");
    }

    @Test
    void releaseIgnoresMismatchedValue() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("atoms:gen:lock:p1")).thenReturn("value-2");

        lock.release("p1", "value-1");
        verify(redis, never()).delete(anyString());
    }

    @Test
    void acquireFailsWith503WhenRedisUnavailable() {
        when(redis.opsForValue()).thenThrow(new IllegalStateException("redis down"));

        BizException ex = assertThrows(BizException.class, () -> lock.acquire("p1"));
        assertEquals(503, ex.getStatus());
        assertEquals("LOCK_UNAVAILABLE", ex.getCode());
    }
}
