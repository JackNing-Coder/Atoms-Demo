package com.atoms.common.client;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.api.BizException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * chat-service / project-service 调用 builder-service 内部接口创建构建任务。
 */
public class BuilderInternalClient {

    private static final ParameterizedTypeReference<ApiResponse<Map<String, Object>>> RESPONSE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    public record CreateBuildJobRequest(
            String projectId,
            String candidateTree,
            String source,
            String messageId,
            String versionKey
    ) {
    }

    public record BuildJobCreated(String id, String status, String versionKey, boolean reused) {
    }

    private final RestTemplate restTemplate;
    private final String baseUrl;

    public BuilderInternalClient(String baseUrl, int connectTimeoutMs, int readTimeoutMs) {
        String normalized = baseUrl == null ? "" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        this.baseUrl = normalized;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        this.restTemplate = new RestTemplate(factory);
    }

    public BuildJobCreated createBuildJob(CreateBuildJobRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            ResponseEntity<ApiResponse<Map<String, Object>>> response = restTemplate.exchange(
                    baseUrl + "/api/internal/build-jobs",
                    HttpMethod.POST,
                    new HttpEntity<>(request, headers),
                    RESPONSE_TYPE);
            ApiResponse<Map<String, Object>> body = response.getBody();
            if (body == null || !"OK".equals(body.code()) || body.data() == null) {
                throw new BizException(502, "BUILDER_ERROR",
                        body == null ? "构建服务无响应" : body.message());
            }
            Map<String, Object> data = body.data();
            return new BuildJobCreated(
                    String.valueOf(data.get("id")),
                    String.valueOf(data.get("status")),
                    String.valueOf(data.get("versionKey")),
                    Boolean.TRUE.equals(data.get("reused")));
        } catch (RestClientException e) {
            throw new BizException(502, "BUILDER_UNAVAILABLE", "构建服务暂不可用：" + e.getMessage());
        }
    }
}
