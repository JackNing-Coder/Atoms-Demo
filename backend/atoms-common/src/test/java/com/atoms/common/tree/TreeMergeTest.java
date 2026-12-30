package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreeMergeTest {

    @Test
    void templateProvidesProtectedConfigAndCandidateOverridesApp() {
        List<FileEntry> candidate = List.of(
                new FileEntry("src/App.vue", "<template>generated</template>"),
                new FileEntry("package.json", "{\"dependencies\":{\"evil\":\"1.0.0\"}}"),
                new FileEntry("vite.config.js", "export default {}"));
        List<FileEntry> merged = TreeMerge.mergeForBuild(candidate);

        String app = merged.stream().filter(f -> f.path().equals("src/App.vue")).findFirst().orElseThrow().content();
        assertEquals("<template>generated</template>", app);

        String pkg = merged.stream().filter(f -> f.path().equals("package.json")).findFirst().orElseThrow().content();
        assertTrue(pkg.contains("element-plus"));
        assertTrue(!pkg.contains("evil"));

        String vite = merged.stream().filter(f -> f.path().equals("vite.config.js")).findFirst().orElseThrow().content();
        assertTrue(vite.contains("base: './'"));

        assertTrue(merged.stream().anyMatch(f -> f.path().equals("index.html")));
        assertTrue(merged.stream().anyMatch(f -> f.path().equals("src/main.js")));
    }
}
