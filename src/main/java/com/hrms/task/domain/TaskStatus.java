package com.hrms.task.domain;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

public enum TaskStatus {
    DRAFT("Draft"),
    PENDING_APPROVAL("Pending Approval"),
    IN_PROGRESS("In Progress"),
    IN_REVIEW("In Review"),
    COMPLETED("Completed"),
    REJECTED("Rejected"),
    CHANGE_REQUESTED("Change Requested"),
    CANCELLED("Cancelled");

    private final String displayName;

    TaskStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** Normalized lifecycle name aligned with DRAFT, ASSIGNED, IN_PROGRESS, UNDER_REVIEW, CHANGES_REQUESTED, COMPLETED, CANCELLED. */
    public String getLifecycleState() {
        return switch (this) {
            case DRAFT -> "DRAFT";
            case PENDING_APPROVAL -> "ASSIGNED";
            case IN_PROGRESS -> "IN_PROGRESS";
            case IN_REVIEW -> "UNDER_REVIEW";
            case CHANGE_REQUESTED -> "CHANGES_REQUESTED";
            case COMPLETED -> "COMPLETED";
            case CANCELLED, REJECTED -> "CANCELLED";
        };
    }

    public boolean isClosedOrNonActionable() {
        return this == COMPLETED || this == REJECTED || this == CANCELLED || this == DRAFT;
    }

    public boolean isTerminalExcludedFromEligibility() {
        return this == DRAFT || this == CANCELLED || this == REJECTED;
    }

    // Strict workflow state machine (supports authorized reopening of COMPLETED -> IN_PROGRESS)
    private static final Map<TaskStatus, Set<TaskStatus>> VALID_TRANSITIONS = Map.of(
            DRAFT, Set.of(PENDING_APPROVAL, CANCELLED),
            PENDING_APPROVAL, Set.of(IN_PROGRESS, REJECTED, CHANGE_REQUESTED, CANCELLED),
            IN_PROGRESS, Set.of(IN_REVIEW, CHANGE_REQUESTED, CANCELLED),
            IN_REVIEW, Set.of(IN_PROGRESS, COMPLETED, CHANGE_REQUESTED, CANCELLED),
            CHANGE_REQUESTED, Set.of(IN_PROGRESS, IN_REVIEW, PENDING_APPROVAL, CANCELLED),
            COMPLETED, Set.of(IN_PROGRESS),
            REJECTED, Set.of(PENDING_APPROVAL, CANCELLED),
            CANCELLED, Set.of(DRAFT, PENDING_APPROVAL)
    );

    public boolean canTransitionTo(TaskStatus targetStatus) {
        return targetStatus != null && VALID_TRANSITIONS.getOrDefault(this, Set.of()).contains(targetStatus);
    }

    public static TaskStatus fromString(String value) {
        if (value == null || value.isBlank()) {
            return PENDING_APPROVAL;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        switch (normalized) {
            case "ASSIGNED" -> { return PENDING_APPROVAL; }
            case "UNDER_REVIEW" -> { return IN_REVIEW; }
            case "CHANGES_REQUESTED" -> { return CHANGE_REQUESTED; }
            case "CANCELED", "CANCELLED" -> { return CANCELLED; }
            default -> {
                try {
                    return TaskStatus.valueOf(normalized);
                } catch (IllegalArgumentException e) {
                    for (TaskStatus status : values()) {
                        if (status.displayName.equalsIgnoreCase(value.trim())) {
                            return status;
                        }
                    }
                    throw new IllegalArgumentException("Invalid task status: " + value);
                }
            }
        }
    }

    public static Set<TaskStatus> getActiveStatuses() {
        return Set.of(PENDING_APPROVAL, IN_PROGRESS, IN_REVIEW, CHANGE_REQUESTED);
    }

    public static Set<TaskStatus> getCompletedStatuses() {
        return Set.of(COMPLETED, REJECTED, CANCELLED);
    }
}
