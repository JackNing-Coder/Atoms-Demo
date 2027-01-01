package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 防漂移测试：sandbox/template-*-vite 下的模板文件必须与 classpath template/* 资源逐文件一致。
 */
class TemplateDriftTest {

    private static Map<String, String> sandboxFiles(String templateDir) throws IOException {
        Path root = Path.of("..", "..", "sandbox", templateDir);
        assertFalse(!Files.isDirectory(root), "沙箱模板目录不存在: " + root.toAbsolutePath());
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> paths = walk.filter(Files::isRegularFile).toList();
            for (Path path : paths) {
                String rel = root.relativize(path).toString().replace('\\', '/');
                files.put(rel, Files.readString(path, StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    private static Map<String, String> classpathFiles(Framework framework) {
        Map<String, String> files = new TreeMap<>();
        for (FileEntry entry : TemplateFiles.loadAll(framework)) {
            files.put(entry.path(), entry.content());
        }
        return files;
    }

    @Test
    void vueTemplateMatchesSandbox() throws IOException {
        assertTemplatesInSync(Framework.VUE, "template-vue-vite");
    }

    @Test
    void reactTemplateMatchesSandbox() throws IOException {
        assertTemplatesInSync(Framework.REACT, "template-react-vite");
    }

    private static void assertTemplatesInSync(Framework framework, String sandboxDir) throws IOException {
        Map<String, String> sandbox = sandboxFiles(sandboxDir);
        Map<String, String> resources = classpathFiles(framework);
        assertEquals(sandbox.keySet(), resources.keySet(),
                framework + " 模板文件列表与 sandbox/" + sandboxDir + " 不一致");
        for (String path : sandbox.keySet()) {
            assertEquals(sandbox.get(path).trim(), resources.get(path).trim(),
                    path + " 内容与 sandbox/" + sandboxDir + " 不一致");
        }
    }
}
