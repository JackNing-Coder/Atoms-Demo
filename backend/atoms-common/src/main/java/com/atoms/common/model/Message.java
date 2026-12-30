package com.atoms.common.model;

import java.time.LocalDateTime;

public record Message(
        String id,
        String projectId,
        String role,
        String content,
        String status,
        String model,
        String msgType,
        String versionId,
        String buildJobId,
        String parentId,
        LocalDateTime createdAt
) {
    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";

    public static final String STATUS_STREAMING = "STREAMING";
    public static final String STATUS_BUILDING = "BUILDING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_FAILED = "FAILED";

    public static final String TYPE_CHAT = "CHAT";
    public static final String TYPE_GEN = "GEN";
    public static final String TYPE_PATCH = "PATCH";
    public static final String TYPE_REPAIR = "REPAIR";
    public static final String TYPE_ROLLBACK = "ROLLBACK";
}
