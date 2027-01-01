package com.atoms.builder.client;

import com.atoms.common.json.JsonUtil;
import com.atoms.common.tree.Framework;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 通过 docker-socket-proxy 的 Docker Engine REST API 调度一次性构建容器：
 * --network none --cpus 1 --memory 1g --memory-swap 1g --pids-limit 256
 * --user 1000:1000 --read-only --tmpfs /tmp，仅挂载任务工作目录；
 * Tty=true 使日志无需解 multiplex 帧；构建结束/超时后强制删除容器（等价 --rm 且保证先取到日志）。
 */
@Component
public class SandboxClient {

    private static final Logger log = LoggerFactory.getLogger(SandboxClient.class);

    public record SandboxResult(int exitCode, boolean timedOut, String logs) {
    }

    // 沙箱容器内存上限 1G（512m 时真实模型生成的较大应用会触发 Node 堆 OOM）
    private static final long MEMORY_BYTES = 1024L * 1024 * 1024;
    private static final long NANO_CPUS = 1_000_000_000L;
    private static final int PIDS_LIMIT = 256;

    static String buildCommand(Framework framework) {
        return "ln -s /opt/atoms/" + framework.nodeModulesDirName()
                + " /workspace/node_modules 2>/dev/null; npm run build";
    }

    private final HttpClient httpClient;
    private final String baseUrl;
    private final String image;
    private final int timeoutSeconds;
    private final long pollIntervalMs;

    public SandboxClient(@Value("${atoms.docker-proxy-url:http://docker-socket-proxy:2375}") String baseUrl,
                         @Value("${atoms.build.image:atoms-builder-image:latest}") String image,
                         @Value("${atoms.build.timeout-seconds:120}") int timeoutSeconds,
                         @Value("${atoms.build.poll-interval-ms:500}") long pollIntervalMs) {
        String normalized = baseUrl == null ? "" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        this.baseUrl = normalized;
        this.image = image;
        this.timeoutSeconds = Math.max(10, timeoutSeconds);
        this.pollIntervalMs = Math.max(100, pollIntervalMs);
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public SandboxResult runBuild(String jobId, Path workDir, Framework framework) throws IOException, InterruptedException {
        String containerName = "atoms-build-" + jobId;
        Map<String, Object> body = createContainerBody(workDir, framework);
        JsonNode created = request("POST", "/containers/create?name=" + containerName, body);
        String containerId = created.path("Id").asText();
        if (containerId == null || containerId.isBlank()) {
            throw new IOException("docker create container 未返回容器 ID");
        }
        try {
            request("POST", "/containers/" + containerId + "/start", null);
            long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            boolean timedOut = false;
            int exitCode = -1;
            while (true) {
                JsonNode info = request("GET", "/containers/" + containerId + "/json", null);
                JsonNode state = info.path("State");
                boolean running = state.path("Running").asBoolean(false);
                if (!running) {
                    exitCode = state.path("ExitCode").asInt(1);
                    break;
                }
                if (System.currentTimeMillis() > deadline) {
                    timedOut = true;
                    exitCode = 124;
                    try {
                        request("POST", "/containers/" + containerId + "/kill", null);
                    } catch (Exception e) {
                        log.warn("kill timed out container {} failed: {}", containerId, e.getMessage());
                    }
                    break;
                }
                Thread.sleep(pollIntervalMs);
            }
            String logs = "";
            try {
                HttpRequest req = HttpRequest.newBuilder(
                                URI.create(baseUrl + "/containers/" + containerId + "/logs?stdout=true&stderr=true&tail=2000"))
                        .timeout(Duration.ofSeconds(15))
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() / 100 == 2) {
                    logs = stripAnsi(resp.body() == null ? "" : resp.body());
                } else {
                    logs = "logs unavailable HTTP " + resp.statusCode();
                }
            } catch (Exception e) {
                logs = "logs unavailable: " + e.getMessage();
            }
            return new SandboxResult(exitCode, timedOut, logs);
        } finally {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/containers/" + containerId + "?force=true"))
                        .timeout(Duration.ofSeconds(10))
                        .DELETE()
                        .build();
                httpClient.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                log.warn("remove container {} failed: {}", containerId, e.getMessage());
            }
        }
    }

    /**
     * Tty=true 下日志带 ANSI 控制序列、\r 与行首残留的反斜杠（光标定位序列被剥离后遗留）：
     * 去掉 CSI 转义、规范换行并丢弃纯控制残留行，避免日志与错误摘要出现乱码。
     */
    private static String stripAnsi(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String cleaned = ANSI_PATTERN.matcher(text).replaceAll("");
        cleaned = cleaned.replace("\r\n", "\n").replace("\r", "\n");
        StringBuilder out = new StringBuilder(cleaned.length());
        for (String line : cleaned.split("\n", -1)) {
            String normalized = line;
            boolean hadLeadingBackslash = normalized.startsWith("\\");
            while (normalized.startsWith("\\")) {
                normalized = normalized.substring(1);
            }
            if (hadLeadingBackslash && normalized.isBlank()) {
                // 仅剩反斜杠的控制残留行（如 "\\"），直接丢弃
                continue;
            }
            out.append(normalized).append('\n');
        }
        return out.toString().stripTrailing();
    }

    private static final java.util.regex.Pattern ANSI_PATTERN =
            java.util.regex.Pattern.compile("\\u001B\\[[0-9;?]*[ -/]*[@-~]");

    Map<String, Object> createContainerBody(Path workDir, Framework framework) {
        String hostPath = workDir.toAbsolutePath().toString().replace('\\', '/');
        Map<String, Object> hostConfig = new LinkedHashMap<>();
        hostConfig.put("AutoRemove", false);
        hostConfig.put("NetworkMode", "none");
        hostConfig.put("Binds", List.of(hostPath + ":/workspace:rw"));
        hostConfig.put("Memory", MEMORY_BYTES);
        hostConfig.put("MemorySwap", MEMORY_BYTES);
        hostConfig.put("NanoCpus", NANO_CPUS);
        hostConfig.put("PidsLimit", PIDS_LIMIT);
        hostConfig.put("ReadonlyRootfs", true);
        hostConfig.put("Tmpfs", Map.of("/tmp", "rw,size=64m"));
        hostConfig.put("SecurityOpt", List.of("no-new-privileges"));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Image", image);
        body.put("Tty", true);
        body.put("OpenStdin", false);
        // 容器内存上限 1g，Node 默认堆按宿主机内存推算会超过 cgroup 限制而被 OOM 中止：
        // 显式限制 V8 堆为 768m（约为 cgroup 上限的 3/4，给原生内存留余量）
        body.put("Env", List.of("NODE_OPTIONS=--max-old-space-size=768"));
        body.put("Cmd", List.of("sh", "-c", buildCommand(framework)));
        body.put("WorkingDir", "/workspace");
        body.put("User", "1000:1000");
        body.put("NetworkDisabled", true);
        body.put("HostConfig", hostConfig);
        return body;
    }

    private JsonNode request(String method, String path, Object body) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30));
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(body), StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> resp = httpClient.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 != 2) {
            throw new IOException("docker api " + method + " " + path + " -> HTTP " + resp.statusCode()
                    + ": " + abbreviate(resp.body(), 300));
        }
        String text = resp.body();
        if (text == null || text.isBlank()) {
            return JsonUtil.mapper().createObjectNode();
        }
        try {
            return JsonUtil.readTree(text);
        } catch (Exception e) {
            return JsonUtil.mapper().createObjectNode();
        }
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }
}
