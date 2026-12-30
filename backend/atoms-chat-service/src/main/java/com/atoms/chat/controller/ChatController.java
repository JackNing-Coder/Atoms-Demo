package com.atoms.chat.controller;

import com.atoms.common.api.BizException;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.chat.service.ChatService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    public record SendMessageRequest(String projectId, String content) {
    }

    @PostMapping("/messages")
    public SseEmitter sendMessage(
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId,
            @RequestBody(required = false) SendMessageRequest request) {
        String owner = AuthHeaders.requireAnonId(anonId);
        if (request == null || request.projectId() == null || request.projectId().isBlank()) {
            throw BizException.badRequest("PROJECT_ID_REQUIRED", "缺少 projectId");
        }
        return chatService.sendMessage(owner, request.projectId(), request.content());
    }
}
