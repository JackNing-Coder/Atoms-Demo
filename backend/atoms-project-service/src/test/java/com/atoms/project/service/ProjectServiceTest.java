package com.atoms.project.service;

import com.atoms.common.api.BizException;
import com.atoms.common.model.Project;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.PublishRepo;
import com.atoms.common.repo.RepairAttemptRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.TemplateFiles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {

    @Mock
    private ProjectRepo projectRepo;
    @Mock
    private ProjectFileRepo projectFileRepo;
    @Mock
    private MessageRepo messageRepo;
    @Mock
    private BuildJobRepo buildJobRepo;
    @Mock
    private VersionRepo versionRepo;
    @Mock
    private PublishRepo publishRepo;
    @Mock
    private RepairAttemptRepo repairAttemptRepo;

    @BeforeEach
    void setUp() {
        lenient().when(projectRepo.listByAnon(anyString())).thenReturn(List.of());
    }

    private ProjectService service(String defaultFramework, String enabled) {
        return new ProjectService(projectRepo, projectFileRepo, messageRepo, buildJobRepo,
                versionRepo, publishRepo, repairAttemptRepo, "/tmp/atoms-test", defaultFramework, enabled);
    }

    @SuppressWarnings("unchecked")
    private String createdFramework(ProjectService service, String rawFramework) {
        Project project = service.create("anon-1", "测试项目", rawFramework);
        ArgumentCaptor<Project> captor = ArgumentCaptor.forClass(Project.class);
        verify(projectRepo).insert(captor.capture());
        assertEquals(project.framework(), captor.getValue().framework());
        return project.framework();
    }

    @Test
    void omittedFrameworkUsesReactDefault() {
        ProjectService service = service("REACT", "REACT,VUE");
        assertEquals("REACT", createdFramework(service, null));
        ArgumentCaptor<List<FileEntry>> files = ArgumentCaptor.forClass(List.class);
        verify(projectFileRepo).replaceAll(anyString(), files.capture());
        assertTrue(files.getValue().stream().anyMatch(f -> "src/App.jsx".equals(f.path())));
        assertEquals(TemplateFiles.loadAll(com.atoms.common.tree.Framework.REACT).size(), files.getValue().size());
    }

    @Test
    void blankFrameworkTreatedAsOmitted() {
        assertEquals("REACT", createdFramework(service("REACT", "REACT,VUE"), "   "));
    }

    @Test
    void lowercaseVueRequestCreatesVueProjectWithVueTemplate() {
        ProjectService service = service("REACT", "REACT,VUE");
        assertEquals("VUE", createdFramework(service, "vue"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FileEntry>> files = ArgumentCaptor.forClass(List.class);
        verify(projectFileRepo).replaceAll(anyString(), files.capture());
        assertTrue(files.getValue().stream().anyMatch(f -> "src/App.vue".equals(f.path())));
        assertTrue(files.getValue().stream().noneMatch(f -> "src/App.jsx".equals(f.path())));
    }

    @Test
    void unknownFrameworkRejectedWithInvalidFramework() {
        ProjectService service = service("REACT", "REACT,VUE");
        BizException ex = assertThrows(BizException.class, () -> service.create("anon-1", "测试", "svelte"));
        assertEquals(400, ex.getStatus());
        assertEquals("INVALID_FRAMEWORK", ex.getCode());
    }

    @Test
    void disabledFrameworkRejectedWithFrameworkDisabled() {
        ProjectService service = service("REACT", "REACT");
        BizException ex = assertThrows(BizException.class, () -> service.create("anon-1", "测试", "VUE"));
        assertEquals(400, ex.getStatus());
        assertEquals("FRAMEWORK_DISABLED", ex.getCode());
    }

    @Test
    void invalidConfiguredDefaultFallsBackToReact() {
        ProjectService service = service("svelte", "REACT,VUE");
        assertEquals("REACT", createdFramework(service, null));
    }

    @Test
    void configuredDefaultVueIsHonoredWhenOmitted() {
        ProjectService service = service("VUE", "REACT,VUE");
        assertEquals("VUE", createdFramework(service, null));
    }
}
