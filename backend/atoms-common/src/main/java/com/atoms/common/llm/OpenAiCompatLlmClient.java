package com.atoms.common.llm;

import com.atoms.common.json.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 阿里云百炼 OpenAI 兼容端点客户端（/chat/completions，stream=true）。
 */
public class OpenAiCompatLlmClient implements LlmClient {

    private final String baseUrl;
    private final String apiKey;
    private final long requestTimeoutMs;
    private final HttpClient httpClient;

    public OpenAiCompatLlmClient(String baseUrl, String apiKey, long connectTimeoutMs, long requestTimeoutMs) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("LLM base-url 不能为空");
        }
        String normalized = baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        this.baseUrl = normalized;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.requestTimeoutMs = requestTimeoutMs;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
    }

    @Override
    public String stream(String model, List<LlmMessage> messages, boolean jsonMode, Consumer<String> onDelta) {
        if (apiKey.isBlank()) {
            throw new LlmException("LLM API Key 未配置");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", true);
        body.put("temperature", 0.2);
        List<Map<String, String>> msgPayload = new ArrayList<>();
        for (LlmMessage m : messages) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("role", m.role());
            item.put("content", m.content());
            msgPayload.add(item);
        }
        body.put("messages", msgPayload);
        if (jsonMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofMillis(requestTimeoutMs))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<Stream<String>> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (IOException e) {
            throw new LlmException("模型调用失败（网络/超时）: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", e);
        }
        if (response.statusCode() / 100 != 2) {
            String errorBody = readJoined(response.body());
            throw new LlmException("模型调用失败 HTTP " + response.statusCode() + ": " + truncate(errorBody, 300));
        }
        StringBuilder full = new StringBuilder();
        try (Stream<String> lines = response.body()) {
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next().trim();
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode node = JsonUtil.readTree(data);
                if (node.has("error") && !node.get("error").isNull()) {
                    throw new LlmException("模型返回错误: " + truncate(node.get("error").toString(), 300));
                }
                JsonNode choices = node.path("choices");
                if (choices.isArray() && choices.size() > 0) {
                    JsonNode contentNode = choices.get(0).path("delta").path("content");
                    if (contentNode.isTextual()) {
                        String delta = contentNode.asText();
                        if (!delta.isEmpty()) {
                            full.append(delta);
                            onDelta.accept(delta);
                        }
                    }
                }
            }
        }
        if (full.length() == 0) {
            throw new LlmException("模型未返回内容");
        }
        return full.toString();
    }

    private static String readJoined(Stream<String> lines) {
        try (Stream<String> s = lines) {
            return String.join("\n", s.limit(50).toList());
        }
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }
}
