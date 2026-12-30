package com.atoms.common.model;

import java.time.LocalDateTime;

public record Publish(
        String id,
        String projectId,
        String slug,
        String versionId,
        boolean active,
        LocalDateTime publishedAt,
        LocalDateTime updatedAt
) {
}
