package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreeMergeTest {

    @Test
    void vueTemplateProvidesProtectedConfigAndCandidateOverridesApp() {
        List<FileEntry> candidate = List.of(
                new FileEntry("src/App.vue", "<template>generated</template>"),
                new FileEntry("package.json", "{\"dependencies\":{\"evil\":\"1.0.0\"}}"),
                new FileEntry("vite.config.js", "export default {}"));
        List<FileEntry> merged = TreeMerge.mergeForBuild(Framework.VUE, candidate);

        String app = contentOf(merged, "src/App.vue");
        assertEquals("<template>generated</template>", app);

        String pkg = contentOf(merged, "package.json");
        assertTrue(pkg.contains("element-plus"));
        assertTrue(!pkg.contains("evil"));

        String vite = contentOf(merged, "vite.config.js");
        assertTrue(vite.contains("base: './'"));

        assertTrue(merged.stream().anyMatch(f -> f.path().equals("index.html")));
        assertTrue(merged.stream().anyMatch(f -> f.path().equals("src/main.js")));
    }

    @Test
    void reactTemplateProvidesProtectedConfigAndCandidateOverridesApp() {
        List<FileEntry> candidate = List.of(
                new FileEntry("src/App.jsx", "export default function App() { return null }"),
                new FileEntry("package.json", "{\"dependencies\":{\"evil\":\"1.0.0\"}}"),
                new FileEntry("vite.config.js", "export default {}"));
        List<FileEntry> merged = TreeMerge.mergeForBuild(Framework.REACT, candidate);

        assertEquals("export default function App() { return null }", contentOf(merged, "src/App.jsx"));

        String pkg = contentOf(merged, "package.json");
        assertTrue(pkg.contains("antd"));
        assertTrue(pkg.contains("@ant-design/icons"));
        assertFalse(pkg.contains("evil"));

        String vite = contentOf(merged, "vite.config.js");
        assertTrue(vite.contains("base: './'"));

        assertTrue(merged.stream().anyMatch(f -> f.path().equals("index.html")));
        assertTrue(merged.stream().anyMatch(f -> f.path().equals("src/main.jsx")));
        assertFalse(merged.stream().anyMatch(f -> f.path().equals("src/App.vue")));
    }

    private static String contentOf(List<FileEntry> tree, String path) {
        return tree.stream().filter(f -> f.path().equals(path)).findFirst().orElseThrow().content();
    }
}
