package com.atoms.common.model;

import java.time.LocalDateTime;

public record RepairAttempt(
        String id,
        String buildJobId,
        int attemptNo,
        String status,
        String patchSummary,
        LocalDateTime createdAt
) {
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
}
