package com.atoms.common.model;

import java.time.LocalDateTime;

public record BuildJob(
        String id,
        String projectId,
        String versionKey,
        String candidateTree,
        String status,
        int attempt,
        String errorSummary,
        String logText,
        String artifactRelPath,
        String source,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime finishedAt
) {
    public static final String QUEUED = "QUEUED";
    public static final String BUILDING = "BUILDING";
    public static final String BUILT = "BUILT";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    public static final String SOURCE_GEN = "GEN";
    public static final String SOURCE_PATCH = "PATCH";
    public static final String SOURCE_REPAIR = "REPAIR";
    public static final String SOURCE_ROLLBACK = "ROLLBACK";
    public static final String SOURCE_REBUILD = "REBUILD";
}
