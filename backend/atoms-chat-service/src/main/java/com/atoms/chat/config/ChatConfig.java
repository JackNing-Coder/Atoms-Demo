package com.atoms.chat.config;

import com.atoms.common.client.BuilderInternalClient;
import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.llm.OpenAiCompatLlmClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class ChatConfig {

    @Bean
    public LlmClient llmClient(
            @Value("${atoms.llm.base-url:https://dashscope.aliyuncs.com/compatible-mode/v1}") String baseUrl,
            @Value("${atoms.llm.api-key:}") String apiKey,
            @Value("${atoms.llm.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${atoms.llm.request-timeout-ms:120000}") long requestTimeoutMs) {
        return new OpenAiCompatLlmClient(baseUrl, apiKey, connectTimeoutMs, requestTimeoutMs);
    }

    @Bean
    public ModelFallbackRunner modelFallbackRunner() {
        return new ModelFallbackRunner();
    }

    @Bean
    public BuilderInternalClient builderInternalClient(
            @Value("${atoms.builder-url:http://localhost:8083}") String builderUrl) {
        return new BuilderInternalClient(builderUrl, 3000, 10000);
    }

    @Bean(name = "generationExecutor", destroyMethod = "shutdown")
    public ExecutorService generationExecutor() {
        AtomicInteger seq = new AtomicInteger(1);
        return Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "atoms-gen-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }
}
