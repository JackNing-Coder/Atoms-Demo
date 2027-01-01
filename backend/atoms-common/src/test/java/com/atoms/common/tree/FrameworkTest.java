package com.atoms.common.tree;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameworkTest {

    @Test
    void parseIsCaseInsensitiveAndTrims() {
        assertEquals(Optional.of(Framework.REACT), Framework.parse("react"));
        assertEquals(Optional.of(Framework.VUE), Framework.parse("VUE"));
        assertEquals(Optional.of(Framework.REACT), Framework.parse("  React "));
    }

    @Test
    void parseRejectsUnknownOrBlankValues() {
        assertTrue(Framework.parse("svelte").isEmpty());
        assertTrue(Framework.parse("").isEmpty());
        assertTrue(Framework.parse("   ").isEmpty());
        assertTrue(Framework.parse(null).isEmpty());
    }

    @Test
    void fromStoredFallsBackToVue() {
        assertEquals(Framework.VUE, Framework.fromStored(null));
        assertEquals(Framework.VUE, Framework.fromStored("unknown"));
        assertEquals(Framework.VUE, Framework.fromStored(""));
        assertEquals(Framework.VUE, Framework.fromStored("vue"));
        assertEquals(Framework.REACT, Framework.fromStored("REACT"));
    }

    @Test
    void frameworkCarriesTemplateDirExtensionsAndDeps() {
        assertEquals("vue", Framework.VUE.templateDir());
        assertEquals("react", Framework.REACT.templateDir());
        assertEquals("node_modules-vue", Framework.VUE.nodeModulesDirName());
        assertEquals("node_modules-react", Framework.REACT.nodeModulesDirName());

        assertTrue(Framework.REACT.allowedExtensions().contains(".jsx"));
        assertFalse(Framework.REACT.allowedExtensions().contains(".vue"));
        assertTrue(Framework.REACT.allowedDeps().contains("antd"));
        assertTrue(Framework.REACT.allowedDeps().contains("@ant-design/icons"));
        assertFalse(Framework.REACT.allowedDeps().contains("element-plus"));

        assertTrue(Framework.VUE.allowedExtensions().contains(".vue"));
        assertFalse(Framework.VUE.allowedExtensions().contains(".jsx"));
        assertTrue(Framework.VUE.allowedDeps().contains("element-plus"));
        assertFalse(Framework.VUE.allowedDeps().contains("antd"));
    }
}
