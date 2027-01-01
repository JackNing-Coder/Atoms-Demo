package com.atoms.common.prompt;

import com.atoms.common.llm.LlmMessage;
import com.atoms.common.tree.Framework;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptTemplatesTest {

    private static String systemPrompt(List<LlmMessage> messages) {
        return messages.stream()
                .filter(m -> "system".equals(m.role()))
                .map(LlmMessage::content)
                .collect(Collectors.joining("\n"));
    }

    @Test
    void reactPromptMentionsJsxAndAntdWithoutVueTemplate() {
        String system = systemPrompt(PromptTemplates.generateFiles(Framework.REACT, List.of(), List.of(), "做一个待办应用"));
        assertTrue(system.contains(".jsx"), "REACT 提示词应要求 .jsx 扩展名");
        assertTrue(system.contains("antd"), "REACT 提示词应提及 antd");
        assertTrue(system.contains("@ant-design/icons"), "REACT 提示词应提及 @ant-design/icons");
        assertTrue(system.contains("函数组件"), "REACT 提示词应约束函数组件");
        assertTrue(system.contains("hooks"), "REACT 提示词应约束 hooks");
        assertTrue(system.contains("src/main.jsx"), "REACT 提示词应给出 main.jsx 入口");
        assertFalse(system.contains("App.vue"), "REACT 提示词不应含 App.vue 主模板指引");
        assertFalse(system.contains("element-plus"), "REACT 提示词不应出现 Vue 专属依赖");
    }

    @Test
    void reactPatchAndRepairAlsoCarryReactRules() {
        String patch = systemPrompt(PromptTemplates.generatePatch(Framework.REACT, List.of(), List.of(), "加一个按钮"));
        String repair = systemPrompt(PromptTemplates.repair(Framework.REACT, List.of(), "error"));
        assertTrue(patch.contains("src/App.jsx"));
        assertFalse(patch.contains("App.vue"));
        assertTrue(repair.contains("antd"));
        assertFalse(repair.contains("App.vue"));
    }

    @Test
    void vuePromptMentionsVueWithoutAntd() {
        String system = systemPrompt(PromptTemplates.generateFiles(Framework.VUE, List.of(), List.of(), "做一个待办应用"));
        assertTrue(system.contains(".vue"), "VUE 提示词应包含 .vue 扩展名");
        assertTrue(system.contains("src/App.vue"));
        assertTrue(system.contains("element-plus"));
        assertFalse(system.contains("antd"), "VUE 提示词不应包含 antd");
        assertFalse(system.contains(".jsx"), "VUE 提示词不应包含 .jsx");
    }

    @Test
    void depsDescriptionDerivedFromFrameworkWhitelist() {
        String react = PromptTemplates.depsDescription(Framework.REACT);
        String vue = PromptTemplates.depsDescription(Framework.VUE);
        assertTrue(react.contains("react-dom") && react.contains("antd"));
        assertFalse(react.contains("element-plus"));
        assertTrue(vue.contains("vue-router") && vue.contains("element-plus"));
        assertFalse(vue.contains("antd"));
    }
}
