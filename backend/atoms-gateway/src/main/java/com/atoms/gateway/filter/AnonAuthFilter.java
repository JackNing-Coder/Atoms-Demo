package com.atoms.gateway.filter;

import com.atoms.common.auth.AuthHeaders;
import com.atoms.common.json.JsonUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * 匿名身份认证 + 接口场景限流 + 内部接口屏蔽。
 * <p>
 * 1. 屏蔽 /api/internal/** 外部访问；
 * 2. 除 /api/anonymous/session 外，校验 X-Anon-Token（Redis 缓存 + project-service 回填校验）；
 * 3. 校验通过后移除客户端传入的 X-Anon-Id 并覆写为真实 anonId；
 * 4. 对 POST /api/chat/messages 按 X-Anon-Id 与来源 IP 做固定窗口限流（Sentinel 规则作为第二层防护）。
 */
@Component
public class AnonAuthFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AnonAuthFilter.class);
    private static final String CACHE_PREFIX = "atoms:anon:valid:";
    private static final String SESSION_PATH = "/api/anonymous/session";
    private static final String CHAT_MESSAGES_PATH = "/api/chat/messages";

    private final ReactiveStringRedisTemplate redis;
    private final WebClient webClient;
    private final long anonPerMinute;
    private final long ipPerMinute;

    public AnonAuthFilter(ReactiveStringRedisTemplate redis,
                          @Value("${atoms.gateway.project-service-url:http://localhost:8081}") String projectServiceUrl,
                          @Value("${atoms.gateway.ratelimit.chat-anon-per-min:5}") long anonPerMinute,
                          @Value("${atoms.gateway.ratelimit.chat-ip-per-min:30}") long ipPerMinute) {
        this.redis = redis;
        this.webClient = WebClient.builder().baseUrl(projectServiceUrl).build();
        this.anonPerMinute = anonPerMinute;
        this.ipPerMinute = ipPerMinute;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (!path.startsWith("/api/")) {
            return chain.filter(exchange);
        }
        if (HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }
        if (path.startsWith("/api/internal/")) {
            return writeJson(exchange, HttpStatus.NOT_FOUND, "NOT_FOUND", "接口不存在");
        }
        if (SESSION_PATH.equals(path)) {
            return chain.filter(exchange);
        }
        String token = exchange.getRequest().getHeaders().getFirst(AuthHeaders.ANON_TOKEN);
        if (token == null || token.isBlank()) {
            return writeJson(exchange, HttpStatus.UNAUTHORIZED, "ANON_TOKEN_INVALID", "匿名身份无效，请刷新页面重试");
        }
        String anonId = token.trim();
        return validateToken(anonId).flatMap(valid -> {
            if (!valid) {
                return writeJson(exchange, HttpStatus.UNAUTHORIZED, "ANON_TOKEN_INVALID", "匿名身份无效，请刷新页面重试");
            }
            ServerWebExchange mutated = exchange.mutate()
                    .request(builder -> builder.headers(headers -> {
                        headers.remove(AuthHeaders.ANON_ID);
                        headers.set(AuthHeaders.ANON_ID, anonId);
                    }))
                    .build();
            boolean isChatGenerate = HttpMethod.POST.equals(exchange.getRequest().getMethod())
                    && CHAT_MESSAGES_PATH.equals(path);
            if (isChatGenerate) {
                String ip = resolveIp(exchange);
                return checkRateLimit(anonId, ip).flatMap(allowed -> allowed
                        ? chain.filter(mutated)
                        : writeJson(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "请求过于频繁，请稍后再试"));
            }
            return chain.filter(mutated);
        });
    }

    private Mono<Boolean> validateToken(String token) {
        String cacheKey = CACHE_PREFIX + token;
        return redis.hasKey(cacheKey)
                .onErrorResume(e -> Mono.just(false))
                .flatMap(cached -> {
                    if (Boolean.TRUE.equals(cached)) {
                        return Mono.just(true);
                    }
                    String encoded = URLEncoder.encode(token, StandardCharsets.UTF_8);
                    return webClient.get()
                            .uri("/api/internal/anonymous/validate?token=" + encoded)
                            .retrieve()
                            .bodyToMono(ValidateResponse.class)
                            .flatMap(resp -> {
                                boolean valid = resp != null && "OK".equals(resp.code())
                                        && resp.data() != null && resp.data().valid();
                                if (valid) {
                                    return redis.opsForValue().set(cacheKey, "1", Duration.ofHours(1))
                                            .onErrorResume(e -> Mono.just(true))
                                            .thenReturn(true);
                                }
                                return Mono.just(false);
                            })
                            .onErrorResume(e -> {
                                log.warn("validate anon token failed: {}", e.getMessage());
                                return Mono.just(false);
                            });
                });
    }

    private Mono<Boolean> checkRateLimit(String anonId, String ip) {
        long minute = System.currentTimeMillis() / 60_000L;
        String anonKey = "atoms:ratelimit:chat:anon:" + anonId + ":" + minute;
        String ipKey = "atoms:ratelimit:chat:ip:" + ip + ":" + minute;
        return increment(anonKey, anonPerMinute)
                .flatMap(ok -> ok ? increment(ipKey, ipPerMinute) : Mono.just(false));
    }

    private Mono<Boolean> increment(String key, long limit) {
        return redis.opsForValue().increment(key)
                .flatMap(count -> {
                    Mono<Boolean> expire = count != null && count == 1L
                            ? redis.expire(key, Duration.ofSeconds(70))
                            : Mono.just(true);
                    return expire.thenReturn(count != null && count <= limit);
                })
                .onErrorResume(e -> {
                    log.warn("rate limit redis error, fallback allow: {}", e.getMessage());
                    return Mono.just(true);
                });
    }

    private String resolveIp(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote != null && remote.getAddress() != null) {
            return remote.getAddress().getHostAddress();
        }
        return "unknown";
    }

    private Mono<Void> writeJson(ServerWebExchange exchange, HttpStatus status, String code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = Map.of("code", code, "message", message);
        byte[] bytes = JsonUtil.toJson(body).getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    public record ValidateResponse(String code, String message, ValidateData data) {
    }

    public record ValidateData(boolean valid, String anonId) {
    }
}
