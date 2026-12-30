package com.atoms.common.model;

import java.time.LocalDateTime;

public record ProjectFile(
        long id,
        String projectId,
        String path,
        String content,
        LocalDateTime updatedAt
) {
}
