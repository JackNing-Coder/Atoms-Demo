package com.atoms.common.llm;

import com.atoms.common.tree.OutputValidationException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelFallbackRunnerTest {

    private final ModelFallbackRunner runner = new ModelFallbackRunner();
    private final List<String> models = List.of("qwen4-max", "glm-5.4", "kimi-k3.1-pro");

    @Test
    void firstModelSucceedsWithoutFallback() {
        List<String> attempted = new ArrayList<>();
        ModelFallbackRunner.Result<String> result = runner.run(models, 2, (model, attempt) -> {
            attempted.add(model + "#" + attempt);
            return "ok";
        });
        assertEquals("ok", result.value());
        assertEquals("qwen4-max", result.model());
        assertEquals(1, result.totalAttempts());
        assertEquals(List.of("qwen4-max#1"), attempted);
    }

    @Test
    void retriesSameModelThenFallsBackInOrder() {
        List<String> attempted = new ArrayList<>();
        ModelFallbackRunner.Result<String> result = runner.run(models, 2, (model, attempt) -> {
            attempted.add(model + "#" + attempt);
            if (!"glm-5.4".equals(model)) {
                throw new OutputValidationException("输出结构不合法");
            }
            return "fallback-ok";
        });
        assertEquals("fallback-ok", result.value());
        assertEquals("glm-5.4", result.model());
        assertEquals(3, result.totalAttempts());
        assertEquals(List.of("qwen4-max#1", "qwen4-max#2", "glm-5.4#1"), attempted);
    }

    @Test
    void usesThirdModelWhenFirstTwoFail() {
        List<String> attempted = new ArrayList<>();
        ModelFallbackRunner.Result<String> result = runner.run(models, 2, (model, attempt) -> {
            attempted.add(model + "#" + attempt);
            if (!"kimi-k3.1-pro".equals(model)) {
                throw new LlmException("服务不可用");
            }
            return "third-ok";
        });
        assertEquals("third-ok", result.value());
        assertEquals("kimi-k3.1-pro", result.model());
        assertEquals(5, result.totalAttempts());
        assertEquals(List.of("qwen4-max#1", "qwen4-max#2", "glm-5.4#1", "glm-5.4#2", "kimi-k3.1-pro#1"), attempted);
    }

    @Test
    void allModelsFailThrowsLlmException() {
        List<String> attempted = new ArrayList<>();
        LlmException ex = assertThrows(LlmException.class, () -> runner.run(models, 2, (model, attempt) -> {
            attempted.add(model + "#" + attempt);
            throw new LlmException("调用失败 " + model);
        }));
        assertEquals(List.of("qwen4-max#1", "qwen4-max#2", "glm-5.4#1", "glm-5.4#2",
                "kimi-k3.1-pro#1", "kimi-k3.1-pro#2"), attempted);
        assertEquals(6, attempted.size());
        assertTrue(ex.getMessage().contains("所有模型均生成失败"));
        assertTrue(ex.getMessage().contains("qwen4-max"));
        assertTrue(ex.getMessage().contains("kimi-k3.1-pro"));
    }

    @Test
    void emptyModelsThrowsLlmException() {
        assertThrows(LlmException.class, () -> runner.run(List.of(), 2, (model, attempt) -> "ok"));
    }
}
