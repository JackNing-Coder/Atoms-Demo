package com.atoms.builder.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildOrchestratorTest {

    @Test
    void emptyLogsFallsBackToExitCode() {
        assertEquals("构建失败（退出码 1）", BuildOrchestrator.summarizeFailure(1, ""));
        assertEquals("构建失败（退出码 2）", BuildOrchestrator.summarizeFailure(2, null));
    }

    @Test
    void reactEsbuildTransformFailureIsPickedAsSummary() {
        String logs = """
                > react-demo@0.0.0 build
                > vite build

                vite v5.2.0 building for production...
                transforming...
                [vite:esbuild] Transform failed with 1 error:
                /workspace/src/App.jsx:6:8: ERROR: Expected "}" but found "<"
                file: /workspace/src/App.jsx:6:8
                   4 |   return (
                   5 |     <main>
                   6 |       <h1>标题</h1
                     |         ^
                   7 |     </main>
                   8 |   )
                """;
        String summary = BuildOrchestrator.summarizeFailure(1, logs);
        assertTrue(summary.contains("构建失败（退出码 1）"));
        assertTrue(summary.contains("Transform failed"), "应优先提取 vite:esbuild 转换失败行: " + summary);
    }

    @Test
    void cannotFindModuleIsPickedAsSummary() {
        String logs = """
                node:internal/modules/cjs/loader:1147
                  throw err;
                  ^

                Error: Cannot find module 'antd'
                Require stack:
                - /workspace/vite.config.js
                """;
        String summary = BuildOrchestrator.summarizeFailure(1, logs);
        assertTrue(summary.contains("Cannot find module 'antd'"), "应提取模块缺失错误: " + summary);
    }

    @Test
    void pluginViteLineIsPreferredOverGenericTail() {
        String logs = """
                vite v5.2.0 building for production...
                ✓ 3 modules transformed.
                plugin:vite:import-analysis: Failed to resolve import "antd" from "src/App.jsx". Does the file exist?
                /workspace/src/App.jsx
                error during build:
                Build failed with errors.
                """;
        String summary = BuildOrchestrator.summarizeFailure(1, logs);
        assertTrue(summary.contains("plugin:vite:") || summary.contains("Failed to resolve import"),
                "应提取 plugin:vite 关键错误行: " + summary);
    }
}
