package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileTreeValidatorTest {

    @Test
    void parsesValidGenerationOutput() {
        String json = """
                {"files":[{"path":"index.html","content":"<div id=\\"app\\"></div>"},
                {"path":"src/App.vue","content":"<template><div>ok</div></template>"}],
                "deps":["vue","element-plus"],"summary":"一个示例应用"}
                """;
        FileTreeValidator.GenerationPlan plan = FileTreeValidator.parseGeneration(Framework.VUE, json);
        assertEquals(2, plan.files().size());
        assertEquals(List.of("vue", "element-plus"), plan.deps());
        assertEquals("一个示例应用", plan.summary());
    }

    @Test
    void stripsMarkdownCodeFence() {
        String json = "```json\n{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"x\"}],\"deps\":[],\"summary\":\"s\"}\n```";
        FileTreeValidator.GenerationPlan plan = FileTreeValidator.parseGeneration(Framework.VUE, json);
        assertEquals(1, plan.files().size());
    }

    @Test
    void rejectsPathTraversalAndAbsolutePaths() {
        for (String bad : List.of("../evil.js", "src/../../evil.js", "/etc/passwd.js", "C:/evil.js",
                "src\\evil.js", "node_modules/pkg/index.js", "dist/index.html")) {
            String json = "{\"files\":[{\"path\":\"" + bad.replace("\\", "\\\\") + "\",\"content\":\"x\"}],\"deps\":[]}";
            assertThrows(OutputValidationException.class,
                    () -> FileTreeValidator.parseGeneration(Framework.VUE, json),
                    "应拒绝非法路径: " + bad);
        }
    }

    @Test
    void rejectsUnsupportedExtension() {
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.validatePath(Framework.VUE, "scripts/run.sh"));
        assertEquals("src/App.vue", FileTreeValidator.validatePath(Framework.VUE, "src/App.vue"));
    }

    @Test
    void rejectsDependencyOutsideWhitelist() {
        String json = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"x\"}],\"deps\":[\"vue\",\"lodash\"]}";
        OutputValidationException ex = assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.VUE, json));
        assertTrue(ex.getMessage().contains("白名单"));
    }

    @Test
    void reactAcceptsJsxAndReactDeps() {
        String json = """
                {"files":[{"path":"src/App.jsx","content":"export default function App() { return null }"},
                {"path":"src/components/Card.jsx","content":"export default function Card() { return null }"}],
                "deps":["react","react-dom","antd","@ant-design/icons"],"summary":"react 应用"}
                """;
        FileTreeValidator.GenerationPlan plan = FileTreeValidator.parseGeneration(Framework.REACT, json);
        assertEquals(2, plan.files().size());
        assertEquals(List.of("react", "react-dom", "antd", "@ant-design/icons"), plan.deps());
        assertEquals("src/App.jsx", FileTreeValidator.validatePath(Framework.REACT, "src/App.jsx"));
    }

    @Test
    void reactRejectsVueFileAndVueDeps() {
        String vueFile = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"<template/>\"}],\"deps\":[\"react\"]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.REACT, vueFile));

        String vueDep = "{\"files\":[{\"path\":\"src/App.jsx\",\"content\":\"x\"}],\"deps\":[\"react\",\"element-plus\"]}";
        OutputValidationException ex = assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.REACT, vueDep));
        assertTrue(ex.getMessage().contains("白名单"));

        String vueDep2 = "{\"files\":[{\"path\":\"src/App.jsx\",\"content\":\"x\"}],\"deps\":[\"vue\"]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.REACT, vueDep2));
    }

    @Test
    void vueRejectsJsxAndReactDeps() {
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.validatePath(Framework.VUE, "src/App.jsx"));
        String antd = "{\"files\":[{\"path\":\"src/App.jsx\",\"content\":\"x\"}],\"deps\":[\"react\",\"antd\"]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.VUE, antd));
    }

    @Test
    void rejectsTooManyFiles() {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < FileTreeValidator.MAX_FILES + 1; i++) {
            items.add("{\"path\":\"src/F" + i + ".vue\",\"content\":\"x\"}");
        }
        String json = "{\"files\":[" + String.join(",", items) + "],\"deps\":[]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.VUE, json));
    }

    @Test
    void rejectsOversizedFile() {
        String big = "a".repeat(FileTreeValidator.MAX_FILE_BYTES + 10);
        String json = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"" + big + "\"}],\"deps\":[]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.VUE, json));
    }

    @Test
    void rejectsDuplicatePaths() {
        String json = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"a\"},"
                + "{\"path\":\"src/App.vue\",\"content\":\"b\"}],\"deps\":[]}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parseGeneration(Framework.VUE, json));
    }

    @Test
    void parsesValidPatch() {
        String json = """
                {"ops":[{"op":"update","path":"src/App.vue","content":"new"},
                {"op":"create","path":"src/components/A.vue","content":"<template/>"},
                {"op":"delete","path":"src/style.css"}],"summary":"改主题"}
                """;
        FileTreeValidator.PatchPlan plan = FileTreeValidator.parsePatch(Framework.VUE, json);
        assertEquals(3, plan.ops().size());
        assertEquals("改主题", plan.summary());
        assertEquals(PatchOp.DELETE, plan.ops().get(2).op());
    }

    @Test
    void reactPatchAcceptsJsxAndRejectsVuePath() {
        String jsx = "{\"ops\":[{\"op\":\"update\",\"path\":\"src/App.jsx\",\"content\":\"new\"}],\"summary\":\"改\"}";
        assertEquals(1, FileTreeValidator.parsePatch(Framework.REACT, jsx).ops().size());

        String vue = "{\"ops\":[{\"op\":\"update\",\"path\":\"src/App.vue\",\"content\":\"new\"}],\"summary\":\"改\"}";
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.parsePatch(Framework.REACT, vue));
    }

    @Test
    void rejectsIllegalPatchOpOrMissingContent() {
        assertThrows(OutputValidationException.class, () -> FileTreeValidator.parsePatch(Framework.VUE,
                "{\"ops\":[{\"op\":\"rename\",\"path\":\"src/App.vue\",\"content\":\"x\"}]}"));
        assertThrows(OutputValidationException.class, () -> FileTreeValidator.parsePatch(Framework.VUE,
                "{\"ops\":[{\"op\":\"update\",\"path\":\"src/App.vue\"}]}"));
        assertThrows(OutputValidationException.class, () -> FileTreeValidator.parsePatch(Framework.VUE,
                "{\"ops\":[]}"));
    }

    @Test
    void validateTreeChecksAllEntries() {
        FileTreeValidator.validateTree(Framework.VUE, Map.of("src/App.vue", "ok"));
        FileTreeValidator.validateTree(Framework.REACT, Map.of("src/App.jsx", "ok"));
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.validateTree(Framework.VUE, Map.of("../bad.js", "ok")));
        assertThrows(OutputValidationException.class,
                () -> FileTreeValidator.validateTree(Framework.REACT, Map.of("src/App.vue", "ok")));
        assertTrue(true);
    }
}
