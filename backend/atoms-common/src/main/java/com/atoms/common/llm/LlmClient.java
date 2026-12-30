package com.atoms.common.llm;

import java.util.List;
import java.util.function.Consumer;

/**
 * OpenAI 兼容协议的模型客户端抽象（真实实现见 OpenAiCompatLlmClient，测试可替换为桩）。
 */
public interface LlmClient {

    /**
     * 流式调用：每收到增量内容回调 onDelta，最终返回完整文本。
     *
     * @param jsonMode 是否要求模型以 JSON 对象输出（response_format=json_object）
     */
    String stream(String model, List<LlmMessage> messages, boolean jsonMode, Consumer<String> onDelta);

    default String complete(String model, List<LlmMessage> messages, boolean jsonMode) {
        return stream(model, messages, jsonMode, delta -> {
        });
    }
}
