package com.atoms.chat.controller;

import com.atoms.common.api.ApiResponse;
import com.atoms.common.auth.AuthHeaders;
import com.atoms.common.model.Message;
import com.atoms.chat.service.ChatService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/projects/{id}/messages")
public class MessageController {

    private final ChatService chatService;

    public MessageController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    public ApiResponse<List<Message>> list(
            @PathVariable String id,
            @RequestHeader(value = AuthHeaders.ANON_ID, required = false) String anonId) {
        String owner = AuthHeaders.requireAnonId(anonId);
        return ApiResponse.ok(chatService.listMessages(id, owner));
    }
}
