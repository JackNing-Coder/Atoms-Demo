package com.atoms.builder.service;

import com.atoms.builder.messaging.BuildEventPublisher;
import com.atoms.common.api.BizException;
import com.atoms.common.llm.LlmClient;
import com.atoms.common.llm.LlmMessage;
import com.atoms.common.llm.ModelFallbackRunner;
import com.atoms.common.model.BuildJob;
import com.atoms.common.model.Message;
import com.atoms.common.model.Project;
import com.atoms.common.model.RepairAttempt;
import com.atoms.common.repo.BuildJobRepo;
import com.atoms.common.repo.MessageRepo;
import com.atoms.common.repo.ProjectFileRepo;
import com.atoms.common.repo.ProjectRepo;
import com.atoms.common.repo.RepairAttemptRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RepairServiceTest {

    @Mock
    private BuildJobService buildJobService;
    @Mock
    private BuildJobRepo buildJobRepo;
    @Mock
    private ProjectRepo projectRepo;
    @Mock
    private ProjectFileRepo projectFileRepo;
    @Mock
    private MessageRepo messageRepo;
    @Mock
    private RepairAttemptRepo repairAttemptRepo;
    @Mock
    private BuildEventPublisher eventPublisher;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private LlmClient llmClient;

    private RepairService repairService;

    @BeforeEach
    void setUp() {
        lenient().when(redis.opsForValue()).thenReturn(valueOps);
        repairService = new RepairService(
                buildJobService, buildJobRepo, projectRepo, projectFileRepo, messageRepo,
                repairAttemptRepo, eventPublisher, redis, llmClient, new ModelFallbackRunner(),
                "qwen4-max,glm-5.4,kimi-k3.1-pro", 2, 3);
    }

    private static BuildJob job(String id, String status, String logText) {
        LocalDateTime now = LocalDateTime.now();
        return new BuildJob(id, "p1", "vk-" + id, "[]", status, 1,
                BuildJob.FAILED.equals(status) ? "构建失败" : null,
                logText, null, BuildJob.SOURCE_GEN, now, now, now);
    }

    private static Project project(String framework) {
        LocalDateTime now = LocalDateTime.now();
        return new Project("p1", "anon-1", "测试项目", framework, Project.STATUS_DRAFT,
                null, null, null, now, now);
    }

    @Test
    void successAppliesPatchAndCreatesRepairBuildJob() {
        BuildJob failed = job("job-1", BuildJob.FAILED, "error: failed to resolve import './Missing.vue'");
        when(buildJobService.requireOwnedJob("job-1", "anon-1")).thenReturn(failed);
        when(repairAttemptRepo.countByBuildJobId("job-1")).thenReturn(0);
        AtomicReference<String> lockVal = new AtomicReference<>();
        when(valueOps.setIfAbsent(eq("atoms:repair:lock:job-1"), anyString(), any(Duration.class)))
                .thenAnswer(inv -> {
                    lockVal.set(inv.getArgument(1));
                    return true;
                });
        when(valueOps.get("atoms:repair:lock:job-1")).thenAnswer(inv -> lockVal.get());
        when(projectRepo.findById("p1")).thenReturn(Optional.of(project("VUE")));
        when(projectFileRepo.loadTree("p1"))
                .thenReturn(List.of(new FileEntry("src/App.vue", "<template><div>旧</div></template>")));
        String llmJson = "{\"ops\":[{\"op\":\"update\",\"path\":\"src/App.vue\","
                + "\"content\":\"<template><div>新</div></template>\"}],\"summary\":\"修复了组件引用\"}";
        when(llmClient.complete(eq("qwen4-max"), anyList(), eq(true))).thenReturn(llmJson);

        RepairService.RepairView view = repairService.repair("job-1", "anon-1");

        assertFalse(view.ignored());
        assertNotNull(view.buildJobId());
        assertNotNull(view.messageId());
        assertEquals(BuildJob.QUEUED, view.status());
        assertEquals("修复了组件引用", view.summary());

        verify(repairAttemptRepo).insert(any(RepairAttempt.class));
        ArgumentCaptor<RepairAttempt> attemptCaptor = ArgumentCaptor.forClass(RepairAttempt.class);
        verify(repairAttemptRepo).insert(attemptCaptor.capture());
        assertEquals(1, attemptCaptor.getValue().attemptNo());
        assertEquals(RepairAttempt.IN_PROGRESS, attemptCaptor.getValue().status());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FileEntry>> treeCaptor = ArgumentCaptor.forClass(List.class);
        verify(projectFileRepo).replaceAll(eq("p1"), treeCaptor.capture());
        List<FileEntry> merged = treeCaptor.getValue();
        assertTrue(merged.stream().anyMatch(f -> "src/App.vue".equals(f.path()) && f.content().contains("新")));
        assertTrue(merged.stream().anyMatch(f -> "package.json".equals(f.path())));
        assertTrue(merged.stream().anyMatch(f -> "vite.config.js".equals(f.path())));

        verify(repairAttemptRepo).updateStatus(anyString(), eq(RepairAttempt.SUCCESS), eq("修复了组件引用"));

        ArgumentCaptor<BuildJob> jobCaptor = ArgumentCaptor.forClass(BuildJob.class);
        verify(buildJobRepo).insert(jobCaptor.capture());
        BuildJob repairJob = jobCaptor.getValue();
        assertEquals(view.buildJobId(), repairJob.id());
        assertEquals("p1", repairJob.projectId());
        assertEquals(BuildJob.SOURCE_REPAIR, repairJob.source());
        assertEquals(BuildJob.QUEUED, repairJob.status());
        assertNotNull(repairJob.versionKey());
        List<FileEntry> candidate = FileTreeCodec.fromJson(repairJob.candidateTree());
        assertTrue(candidate.stream().anyMatch(f -> "src/App.vue".equals(f.path()) && f.content().contains("新")));

        ArgumentCaptor<Message> msgCaptor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepo).insert(msgCaptor.capture());
        Message msg = msgCaptor.getValue();
        assertEquals(view.messageId(), msg.id());
        assertEquals(Message.ROLE_ASSISTANT, msg.role());
        assertEquals(Message.STATUS_BUILDING, msg.status());
        assertEquals(Message.TYPE_REPAIR, msg.msgType());
        assertEquals("qwen4-max", msg.model());
        assertEquals(view.buildJobId(), msg.buildJobId());
        assertEquals("修复了组件引用", msg.content());

        verify(projectRepo).markBuildStarted("p1", view.buildJobId());
        verify(eventPublisher).publishRequest(any(BuildJob.class));
        verify(redis).delete("atoms:repair:lock:job-1");
    }

    @Test
    void invalidPatchKeepsTreeUntouchedAndFails() {
        BuildJob failed = job("job-2", BuildJob.FAILED, "error: something broke");
        when(buildJobService.requireOwnedJob("job-2", "anon-1")).thenReturn(failed);
        when(repairAttemptRepo.countByBuildJobId("job-2")).thenReturn(0);
        when(valueOps.setIfAbsent(eq("atoms:repair:lock:job-2"), anyString(), any(Duration.class)))
                .thenReturn(true);
        when(valueOps.get(anyString())).thenReturn("stale-other-value");
        when(projectRepo.findById("p1")).thenReturn(Optional.of(project("VUE")));
        when(projectFileRepo.loadTree("p1"))
                .thenReturn(List.of(new FileEntry("src/App.vue", "<template><div/></template>")));
        when(llmClient.complete(anyString(), anyList(), anyBoolean()))
                .thenReturn("{\"ops\":[{\"op\":\"update\",\"path\":\"src/Missing.vue\",\"content\":\"x\"}],"
                        + "\"summary\":\"改不存在文件\"}");

        BizException ex = assertThrows(BizException.class, () -> repairService.repair("job-2", "anon-1"));
        assertEquals(502, ex.getStatus());
        assertEquals("REPAIR_FAILED", ex.getCode());

        // 3 个模型 × 每模型 2 次尝试
        verify(llmClient, times(6)).complete(anyString(), anyList(), anyBoolean());
        verify(projectFileRepo, never()).replaceAll(anyString(), anyList());
        verify(buildJobRepo, never()).insert(any());
        verify(messageRepo, never()).insert(any());
        verify(repairAttemptRepo).updateStatus(anyString(), eq(RepairAttempt.FAILED), anyString());
        // 已尝试释放锁，但值不匹配时不删除他人锁
        verify(valueOps).get("atoms:repair:lock:job-2");
        verify(redis, never()).delete(anyString());
    }

    @Test
    void reactProjectRepairUsesReactPromptAndRules() {
        BuildJob failed = job("job-6", BuildJob.FAILED,
                "[vite:esbuild] Transform failed with 1 error: Expected '>'");
        when(buildJobService.requireOwnedJob("job-6", "anon-1")).thenReturn(failed);
        when(repairAttemptRepo.countByBuildJobId("job-6")).thenReturn(0);
        AtomicReference<String> lockVal = new AtomicReference<>();
        when(valueOps.setIfAbsent(eq("atoms:repair:lock:job-6"), anyString(), any(Duration.class)))
                .thenAnswer(inv -> {
                    lockVal.set(inv.getArgument(1));
                    return true;
                });
        when(valueOps.get("atoms:repair:lock:job-6")).thenAnswer(inv -> lockVal.get());
        when(projectRepo.findById("p1")).thenReturn(Optional.of(project("REACT")));
        when(projectFileRepo.loadTree("p1"))
                .thenReturn(List.of(new FileEntry("src/App.jsx", "export default function App() { return <div>旧</div> }")));
        String llmJson = "{\"ops\":[{\"op\":\"update\",\"path\":\"src/App.jsx\","
                + "\"content\":\"export default function App() { return <div>新</div> }\"}],\"summary\":\"修复 JSX\"}";
        when(llmClient.complete(eq("qwen4-max"), anyList(), eq(true))).thenReturn(llmJson);

        RepairService.RepairView view = repairService.repair("job-6", "anon-1");

        assertFalse(view.ignored());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> promptCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmClient).complete(eq("qwen4-max"), promptCaptor.capture(), eq(true));
        String systemPrompt = promptCaptor.getValue().stream()
                .filter(m -> "system".equals(m.role()))
                .map(LlmMessage::content)
                .findFirst().orElse("");
        assertTrue(systemPrompt.contains("antd"), "REACT 修复提示词应含 antd 规则");
        assertFalse(systemPrompt.contains("App.vue"), "REACT 修复提示词不应含 App.vue");
        assertTrue(systemPrompt.contains("src/App.jsx"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FileEntry>> treeCaptor = ArgumentCaptor.forClass(List.class);
        verify(projectFileRepo).replaceAll(eq("p1"), treeCaptor.capture());
        List<FileEntry> merged = treeCaptor.getValue();
        assertTrue(merged.stream().anyMatch(f -> "src/App.jsx".equals(f.path()) && f.content().contains("新")));
        assertTrue(merged.stream().anyMatch(f -> "package.json".equals(f.path())
                && f.content().contains("\"antd\"")));
        assertTrue(merged.stream().noneMatch(f -> f.path().endsWith(".vue")));
    }

    @Test
    void limitReachedRejectedWith409() {
        BuildJob failed = job("job-3", BuildJob.FAILED, "error");
        when(buildJobService.requireOwnedJob("job-3", "anon-1")).thenReturn(failed);
        when(repairAttemptRepo.countByBuildJobId("job-3")).thenReturn(3);

        BizException ex = assertThrows(BizException.class, () -> repairService.repair("job-3", "anon-1"));
        assertEquals(409, ex.getStatus());
        assertEquals("REPAIR_LIMIT_REACHED", ex.getCode());
        assertTrue(ex.getMessage().contains("3"));
        verifyNoInteractions(llmClient, redis);
        verify(repairAttemptRepo, never()).insert(any());
    }

    @Test
    void concurrentRepairIgnoredWhenLockHeld() {
        BuildJob failed = job("job-4", BuildJob.FAILED, "error");
        when(buildJobService.requireOwnedJob("job-4", "anon-1")).thenReturn(failed);
        when(repairAttemptRepo.countByBuildJobId("job-4")).thenReturn(0);
        when(valueOps.setIfAbsent(eq("atoms:repair:lock:job-4"), anyString(), any(Duration.class)))
                .thenReturn(false);

        RepairService.RepairView view = repairService.repair("job-4", "anon-1");

        assertTrue(view.ignored());
        assertEquals("AI 修复进行中，请稍候", view.message());
        verifyNoInteractions(llmClient);
        verify(repairAttemptRepo, never()).insert(any());
        verify(messageRepo, never()).insert(any());
        verify(buildJobRepo, never()).insert(any());
        verify(redis, never()).delete(anyString());
    }

    @Test
    void nonFailedJobRejectedWith400() {
        BuildJob building = job("job-5", BuildJob.BUILDING, "running");
        when(buildJobService.requireOwnedJob("job-5", "anon-1")).thenReturn(building);

        BizException ex = assertThrows(BizException.class, () -> repairService.repair("job-5", "anon-1"));
        assertEquals(400, ex.getStatus());
        assertEquals("JOB_NOT_FAILED", ex.getCode());
        verifyNoInteractions(llmClient, redis);
        verify(repairAttemptRepo, never()).insert(any());
    }

    @Test
    void ownershipMismatchReturns404() {
        when(buildJobService.requireOwnedJob(eq("job-9"), eq("other")))
                .thenThrow(BizException.notFound("JOB_NOT_FOUND", "构建任务不存在"));

        BizException ex = assertThrows(BizException.class, () -> repairService.repair("job-9", "other"));
        assertEquals(404, ex.getStatus());
        assertEquals("JOB_NOT_FOUND", ex.getCode());
        verifyNoInteractions(llmClient, redis);
        verify(repairAttemptRepo, never()).insert(any());
    }
}
