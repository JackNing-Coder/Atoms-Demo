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

    private List<FileEntry> reactBase() {
        List<FileEntry> tree = new ArrayList<>();
        tree.add(new FileEntry("src/App.jsx", "export default function App() { return null }"));
        tree.add(new FileEntry("src/style.css", "body{}"));
        return tree;
    }

    @Test
    void appliesCreateUpdateDelete() {
        List<FileEntry> result = PatchApplier.apply(base(), List.of(
                new PatchOp("update", "src/App.vue", "<template>new</template>"),
                new PatchOp("create", "src/Note.vue", "<template>note</template>"),
                new PatchOp("delete", "src/style.css", null)), Framework.VUE);
        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/App.vue") && f.content().contains("new")));
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/Note.vue")));
        assertFalse(result.stream().anyMatch(f -> f.path().equals("src/style.css")));
    }

    @Test
    void reactAppliesJsxPatch() {
        List<FileEntry> result = PatchApplier.apply(reactBase(), List.of(
                new PatchOp("update", "src/App.jsx", "export default function App() { return <div>new</div> }"),
                new PatchOp("create", "src/Card.jsx", "export default function Card() { return null }")),
                Framework.REACT);
        assertEquals(3, result.size());
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/App.jsx") && f.content().contains("new")));
        assertTrue(result.stream().anyMatch(f -> f.path().equals("src/Card.jsx")));
    }

    @Test
    void reactRejectsVueFileInPatch() {
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(reactBase(),
                List.of(new PatchOp("create", "src/Old.vue", "<template/>")), Framework.REACT));
    }

    @Test
    void updateMissingTargetFailsWithoutChangingSource() {
        List<FileEntry> original = base();
        List<PatchOp> ops = List.of(
                new PatchOp("update", "src/App.vue", "changed"),
                new PatchOp("update", "src/Missing.vue", "x"));
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(original, ops, Framework.VUE));
        // 原列表未被修改
        assertEquals("<template>old</template>", original.get(0).content());
        assertEquals(2, original.size());
    }

    @Test
    void createExistingOrDeleteMissingFails() {
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("create", "src/App.vue", "dup")), Framework.VUE));
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("delete", "src/Nope.vue", null)), Framework.VUE));
    }

    @Test
    void rejectsInvalidFinalTree() {
        assertThrows(PatchApplyException.class, () -> PatchApplier.apply(base(),
                List.of(new PatchOp("create", "../evil.js", "x")), Framework.VUE));
    }
}
