package com.atoms.builder.config;

import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.llm.OpenAiCompatLlmClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BuilderConfig {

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
}
