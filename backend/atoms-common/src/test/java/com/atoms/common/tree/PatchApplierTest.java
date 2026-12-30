package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatchApplierTest {

    private List<FileEntry> base() {
        List<FileEntry> tree = new ArrayList<>();
        tree.add(new FileEntry("src/App.vue", "<template>old</template>"));
        tree.add(new FileEntry("src/style.css", "body{}"));
        return tree;
    }

    @Test
    void appliesCreateUpdateDelete() {
        List<FileEntry> result = PatchApplier.apply(base(), List.of(
                new PatchOp("update", "src/App.vue", "<template>new</template>"),
                new PatchOp("create", "src/Note.vue", "<template>note</template>"),
                new PatchOp("delete", "src/style.css", null)));
        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/App.vue") && f.content().contains("new")));
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/Note.vue")));
        assertFalse(result.stream().anyMatch(f -> f.path().equals("src/style.css")));
    }

    @Test
    void updateMissingTargetFailsWithoutChangingSource() {
        List<FileEntry> original = base();
        List<PatchOp> ops = List.of(
                new PatchOp("update", "src/App.vue", "changed"),
                new PatchOp("update", "src/Missing.vue", "x"));
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(original, ops));
        // 原列表未被修改
        assertEquals("<template>old</template>", original.get(0).content());
        assertEquals(2, original.size());
    }

    @Test
    void createExistingOrDeleteMissingFails() {
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("create", "src/App.vue", "dup"))));
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("delete", "src/Nope.vue", null))));
    }

    @Test
    void rejectsInvalidFinalTree() {
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("create", "../evil.js", "x"))));
    }
}
