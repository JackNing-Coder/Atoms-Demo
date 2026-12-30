package com.atoms.common.model;

import java.time.LocalDateTime;

public record AppVersion(
        String id,
        String projectId,
        int seq,
        String name,
        String summary,
        String model,
        String fileSnapshot,
        String artifactRelPath,
        String buildJobId,
        LocalDateTime createdAt
) {
}
