package com.atoms.common.llm;

import java.util.List;

/**
 * 模型顺序降级执行器：每个模型最多尝试 maxAttemptsPerModel 次，失败后切换到下一个模型。
 */
public class ModelFallbackRunner {

    public interface Call<T> {
        T call(String model, int attempt) throws Exception;
    }

    public record Result<T>(T value, String model, int totalAttempts) {
    }

    public <T> Result<T> run(List<String> models, int maxAttemptsPerModel, Call<T> call) {
        if (models == null || models.isEmpty()) {
            throw new LlmException("未配置可用模型");
        }
        int attemptsPerModel = Math.max(1, maxAttemptsPerModel);
        StringBuilder errors = new StringBuilder();
        int total = 0;
        for (String model : models) {
            for (int attempt = 1; attempt <= attemptsPerModel; attempt++) {
                total++;
                try {
                    T value = call.call(model, attempt);
                    return new Result<>(value, model, total);
                } catch (Exception e) {
                    errors.append('[').append(model).append('#').append(attempt).append("] ")
                            .append(e.getMessage()).append("; ");
                }
            }
        }
        String detail = errors.toString();
        if (detail.length() > 500) {
            detail = detail.substring(0, 500) + "...";
        }
        throw new LlmException("所有模型均生成失败：" + detail);
    }
}
