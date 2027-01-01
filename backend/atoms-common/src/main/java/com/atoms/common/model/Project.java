package com.atoms.common.model;

import java.time.LocalDateTime;

public record Project(
        String id,
        String anonId,
        String name,
        String framework,
        String status,
        String currentVersionId,
        String previewVersionId,
        String activeBuildJobId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_READY = "READY";
}
