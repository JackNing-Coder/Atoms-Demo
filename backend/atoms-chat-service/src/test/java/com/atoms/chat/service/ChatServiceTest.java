package com.atoms.chat.service;

import com.atoms.common.api.BizException;
import com.atoms.common.client.BuilderInternalClient;
import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.LlmMessage;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.Project;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ProjectRepo projectRepo;
    @Mock
    private ProjectFileRepo projectFileRepo;
    @Mock
    private MessageRepo messageRepo;
    @Mock
    private VersionRepo versionRepo;
    @Mock
    private BuildJobRepo buildJobRepo;
    @Mock
    private GenerationLock generationLock;
    @Mock
    private QuotaService quotaService;
    @Mock
    private LlmClient llmClient;
    @Mock
    private BuilderInternalClient builderClient;

    private ChatService chatService;

    private final Executor directExecutor = Runnable::run;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(
                projectRepo, projectFileRepo, messageRepo, versionRepo, buildJobRepo,
                generationLock, quotaService, llmClient, new ModelFallbackRunner(),
                builderClient, directExecutor,
                "qwen4-max,glm-5.4,kimi-k3.1-pro", 2);
    }

    private static Project project(String id, String anonId) {
        LocalDateTime now = LocalDateTime.now();
        return new Project(id, anonId, "测试项目", "VUE", Project.STATUS_DRAFT, null, null, null, now, now);
    }

    @Test
    void blankContentRejectedWithoutTouchingModelOrLock() {
        BizException ex = assertThrows(BizException.class,
                () -> chatService.sendMessage("anon-1", "p1", "   "));
        assertEquals(400, ex.getStatus());
        assertEquals("CONTENT_REQUIRED", ex.getCode());
        verifyNoInteractions(generationLock, quotaService, llmClient, messageRepo);
    }

    @Test
    void projectNotOwnedReturns404WithoutLock() {
        when(projectRepo.findByIdAndAnon("p1", "anon-2")).thenReturn(Optional.empty());

        BizException ex = assertThrows(BizException.class,
                () -> chatService.sendMessage("anon-2", "p1", "做一个待办事项应用"));
        assertEquals(404, ex.getStatus());
        assertEquals("PROJECT_NOT_FOUND", ex.getCode());
        verifyNoInteractions(generationLock, quotaService, llmClient, messageRepo);
    }

    @Test
    void concurrentRequestRejectedWith409AndNoModelCall() {
        when(projectRepo.findByIdAndAnon("p1", "anon-1")).thenReturn(Optional.of(project("p1", "anon-1")));
        when(generationLock.acquire("p1"))
                .thenThrow(BizException.conflict("GENERATION_IN_PROGRESS", "当前项目有生成任务进行中，请稍候"));

        BizException ex = assertThrows(BizException.class,
                () -> chatService.sendMessage("anon-1", "p1", "把主题改成绿色"));
        assertEquals(409, ex.getStatus());
        assertEquals("GENERATION_IN_PROGRESS", ex.getCode());
        verifyNoInteractions(quotaService, llmClient, messageRepo);
        verify(builderClient, never()).createBuildJob(any());
    }

    @Test
    void quotaExceededReleasesLockAndDoesNotCallModel() {
        when(projectRepo.findByIdAndAnon("p1", "anon-1")).thenReturn(Optional.of(project("p1", "anon-1")));
        when(generationLock.acquire("p1")).thenReturn("lock-1");
        org.mockito.Mockito.doThrow(BizException.tooManyRequests("QUOTA_EXCEEDED", "今日生成次数已用完"))
                .when(quotaService).consume("anon-1");

        BizException ex = assertThrows(BizException.class,
                () -> chatService.sendMessage("anon-1", "p1", "做一个待办事项应用"));
        assertEquals(429, ex.getStatus());
        assertEquals("QUOTA_EXCEEDED", ex.getCode());
        verify(quotaService).consume("anon-1");
        verify(generationLock).release("p1", "lock-1");
        verifyNoInteractions(llmClient);
        verify(messageRepo, never()).insert(any());
    }

    @Test
    void firstRoundGenerationPersistsTreeAndCreatesGenBuildJob() {
        when(projectRepo.findByIdAndAnon("p1", "anon-1")).thenReturn(Optional.of(project("p1", "anon-1")));
        when(generationLock.acquire("p1")).thenReturn("lock-1");
        when(projectFileRepo.loadTree("p1")).thenReturn(List.of());
        when(messageRepo.listByProject("p1")).thenReturn(List.of());
        when(versionRepo.listByProjectDesc("p1")).thenReturn(List.of());
        String llmJson = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"<template><div>hello</div></template>\"}],"
                + "\"deps\":[\"vue\"],\"summary\":\"完成待办应用\"}";
        when(llmClient.stream(eq("qwen4-max"), anyList(), eq(true), any()))
                .thenAnswer(inv -> {
                    Consumer<String> onDelta = inv.getArgument(3);
                    onDelta.accept("{\"files\":");
                    onDelta.accept("[]}");
                    return llmJson;
                });
        when(builderClient.createBuildJob(any()))
                .thenReturn(new BuilderInternalClient.BuildJobCreated("job-1", BuildJob.QUEUED, "vk-1", false));
        LocalDateTime now = LocalDateTime.now();
        BuildJob builtJob = new BuildJob("job-1", "p1", "vk-1", "[]", BuildJob.BUILT, 1,
                null, "build ok", "preview/p1/v1", BuildJob.SOURCE_GEN, now, now, now);
        when(buildJobRepo.findById("job-1")).thenReturn(Optional.of(builtJob));
        AppVersion version = new AppVersion("v1", "p1", 1, "版本 1", "完成待办应用", "qwen4-max",
                "[]", "preview/p1/v1", "job-1", now);
        when(versionRepo.findByBuildJobId("job-1")).thenReturn(Optional.of(version));

        var emitter = chatService.sendMessage("anon-1", "p1", "做一个待办事项应用");
        assertNotNull(emitter);

        verify(quotaService).consume("anon-1");
        verify(messageRepo, times(2)).insert(any(Message.class));
        verify(projectFileRepo).replaceAll(eq("p1"), anyList());
        verify(messageRepo).updateGenerationSuccess(anyString(), eq(Message.STATUS_BUILDING),
                eq("完成待办应用"), eq("qwen4-max"));

        ArgumentCaptor<BuilderInternalClient.CreateBuildJobRequest> jobCaptor =
                ArgumentCaptor.forClass(BuilderInternalClient.CreateBuildJobRequest.class);
        verify(builderClient).createBuildJob(jobCaptor.capture());
        BuilderInternalClient.CreateBuildJobRequest req = jobCaptor.getValue();
        assertEquals("p1", req.projectId());
        assertEquals(BuildJob.SOURCE_GEN, req.source());
        assertNotNull(req.messageId());
        List<FileEntry> candidate = FileTreeCodec.fromJson(req.candidateTree());
        assertTrue(candidate.stream().anyMatch(f -> "src/App.vue".equals(f.path())
                && f.content().contains("hello")));
        assertTrue(candidate.stream().anyMatch(f -> "package.json".equals(f.path())));
        assertTrue(candidate.stream().anyMatch(f -> "vite.config.js".equals(f.path())));

        verify(messageRepo).linkBuildJob(anyString(), eq("job-1"));
        verify(projectRepo).markBuildStarted("p1", "job-1");
        verify(generationLock).release("p1", "lock-1");
    }

    @Test
    void patchApplyFailureKeepsWorkingTreeAndMarksMessageFailed() {
        when(projectRepo.findByIdAndAnon("p1", "anon-1")).thenReturn(Optional.of(project("p1", "anon-1")));
        when(generationLock.acquire("p1")).thenReturn("lock-1");
        when(projectFileRepo.loadTree("p1"))
                .thenReturn(List.of(new FileEntry("src/App.vue", "<template><div/></template>")));
        when(messageRepo.listByProject("p1")).thenReturn(List.of());
        LocalDateTime now = LocalDateTime.now();
        AppVersion existing = new AppVersion("v1", "p1", 1, "版本 1", "已有版本", "qwen4-max",
                "[]", "preview/p1/v1", "job-0", now);
        when(versionRepo.listByProjectDesc("p1")).thenReturn(List.of(existing));
        // 模型反复返回引用不存在目标的非法补丁
        when(llmClient.stream(anyString(), anyList(), eq(true), any()))
                .thenAnswer(inv -> {
                    @SuppressWarnings("unchecked")
                    Consumer<String> onDelta = inv.getArgument(3);
                    onDelta.accept("{\"ops\":");
                    return "{\"ops\":[{\"op\":\"update\",\"path\":\"src/Missing.vue\",\"content\":\"x\"}],"
                            + "\"summary\":\"改一下\"}";
                });

        var emitter = chatService.sendMessage("anon-1", "p1", "把主题改成绿色");
        assertNotNull(emitter);

        // 3 个模型 × 每模型 2 次尝试
        verify(llmClient, times(6)).stream(anyString(), anyList(), anyBoolean(), any());
        verify(projectFileRepo, never()).replaceAll(anyString(), anyList());
        verify(builderClient, never()).createBuildJob(any());
        verify(messageRepo).updateStatusAndContent(anyString(), eq(Message.STATUS_FAILED),
                contains("生成失败"), isNull());
        verify(generationLock).release("p1", "lock-1");
    }

    @Test
    void invalidDependencyRejectedByValidatorAndFallbackTried() {
        when(projectRepo.findByIdAndAnon("p1", "anon-1")).thenReturn(Optional.of(project("p1", "anon-1")));
        when(generationLock.acquire("p1")).thenReturn("lock-1");
        when(projectFileRepo.loadTree("p1")).thenReturn(List.of());
        when(messageRepo.listByProject("p1")).thenReturn(List.of());
        when(versionRepo.listByProjectDesc("p1")).thenReturn(List.of());
        List<String> modelsCalled = new ArrayList<>();
        String llmJson = "{\"files\":[{\"path\":\"src/App.vue\",\"content\":\"<template><div/></template>\"}],"
                + "\"deps\":[\"vue\"],\"summary\":\"ok\"}";
        when(llmClient.stream(anyString(), anyList(), eq(true), any()))
                .thenAnswer(inv -> {
                    String model = inv.getArgument(0);
                    modelsCalled.add(model);
                    if ("qwen4-max".equals(model)) {
                        return "{\"files\":[{\"path\":\"../evil.vue\",\"content\":\"x\"}],\"deps\":[\"vue\"],\"summary\":\"bad\"}";
                    }
                    return llmJson;
                });
        when(builderClient.createBuildJob(any()))
                .thenReturn(new BuilderInternalClient.BuildJobCreated("job-2", BuildJob.QUEUED, "vk-2", false));
        LocalDateTime now = LocalDateTime.now();
        BuildJob builtJob = new BuildJob("job-2", "p1", "vk-2", "[]", BuildJob.BUILT, 1,
                null, "build ok", "preview/p1/v2", BuildJob.SOURCE_GEN, now, now, now);
        when(buildJobRepo.findById("job-2")).thenReturn(Optional.of(builtJob));
        when(versionRepo.findByBuildJobId("job-2")).thenReturn(Optional.empty());

        var emitter = chatService.sendMessage("anon-1", "p1", "做一个应用");
        assertNotNull(emitter);

        assertEquals(List.of("qwen4-max", "qwen4-max", "glm-5.4"), modelsCalled);
        verify(messageRepo).updateGenerationSuccess(anyString(), eq(Message.STATUS_BUILDING),
                eq("ok"), eq("glm-5.4"));
    }
}
