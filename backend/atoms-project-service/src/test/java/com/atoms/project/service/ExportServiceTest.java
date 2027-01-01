package com.atoms.project.service;

import com.atoms.common.model.AppVersion;
import com.atoms.common.model.Project;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportServiceTest {

    @Mock
    private ProjectService projectService;
    @Mock
    private VersionRepo versionRepo;

    private static Project project(String framework) {
        LocalDateTime now = LocalDateTime.now();
        return new Project("p1", "anon-1", "导出测试", framework, Project.STATUS_READY,
                "v1", "v1", null, now, now);
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    files.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return files;
    }

    @Test
    void reactProjectExportContainsAppJsxAndAntdDepsWithoutVueTemplate() throws IOException {
        when(projectService.requireOwned("p1", "anon-1")).thenReturn(project("REACT"));
        String snapshot = FileTreeCodec.toJson(List.of(
                new FileEntry("src/App.jsx", "export default function App() { return <div>Hi</div> }")));
        AppVersion version = new AppVersion("v1", "p1", 1, "版本 1", "摘要", "m",
                snapshot, "preview/p1/v1", "job-1", LocalDateTime.now());
        when(versionRepo.listByProjectDesc("p1")).thenReturn(List.of(version));

        ExportService service = new ExportService(projectService, versionRepo);
        ExportService.ExportResult result = service.export("p1", null, "anon-1");

        Map<String, String> files = unzip(result.content());
        assertTrue(files.containsKey("src/App.jsx"), files.keySet().toString());
        assertTrue(files.get("src/App.jsx").contains("Hi"));
        assertTrue(files.get("package.json").contains("\"antd\""), "React 导出应含 antd 依赖");
        assertTrue(files.get("package.json").contains("react"));
        assertFalse(files.containsKey("src/App.vue"), "React 导出不应含 App.vue");
    }

    @Test
    void vueProjectExportContainsAppVue() throws IOException {
        when(projectService.requireOwned("p1", "anon-1")).thenReturn(project("VUE"));
        String snapshot = FileTreeCodec.toJson(List.of(
                new FileEntry("src/App.vue", "<template><div>Hi</div></template>")));
        AppVersion version = new AppVersion("v1", "p1", 1, "版本 1", "摘要", "m",
                snapshot, "preview/p1/v1", "job-1", LocalDateTime.now());
        when(versionRepo.listByProjectDesc("p1")).thenReturn(List.of(version));

        ExportService service = new ExportService(projectService, versionRepo);
        ExportService.ExportResult result = service.export("p1", null, "anon-1");

        Map<String, String> files = unzip(result.content());
        assertTrue(files.containsKey("src/App.vue"), files.keySet().toString());
        assertTrue(files.get("package.json").contains("vue"));
        assertFalse(files.containsKey("src/App.jsx"), "Vue 导出不应含 App.jsx");
    }
}
