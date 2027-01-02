package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.Instant;
import java.util.List;

/**
 * DTOs for Operations Limits & Fraud Rules settings APIs ({@code /api/v1/admin/settings/**}).
 */
public final class AdminSettingsDtos {

    private AdminSettingsDtos() {
    }

    public record AdminTierItem(
            String code,
            String name,
            long balanceCapPaise,
            long monthlyLoadLimitPaise,
            long p2pDailyLimitPaise,
            int txnCountDaily,
            boolean p2pAllowed,
            Instant updatedAt
    ) {
    }

    public record AdminRiskThresholds(
            int reviewThreshold,
            int blockThreshold,
            long failSafeReviewAbovePaise
    ) {
    }

    public record AdminFraudRuleItem(
            long id,
            String code,
            int version,
            String description,
            int weight,
            boolean enabled,
            Instant createdAt
    ) {
    }

    public record AdminSettingsResponse(
            List<AdminTierItem> tiers,
            AdminRiskThresholds thresholds,
            List<AdminFraudRuleItem> rules
    ) {
    }

    public record UpdateThresholdsRequest(
            @Min(value = 1, message = "Review threshold must be at least 1")
            @Max(value = 200, message = "Review threshold must not exceed 200")
            int reviewThreshold,

            @Min(value = 1, message = "Block threshold must be at least 1")
            @Max(value = 200, message = "Block threshold must not exceed 200")
            int blockThreshold
    ) {
    }

    public record UpdateRuleWeightRequest(
            @Min(value = 0, message = "Weight must be >= 0")
            @Max(value = 100, message = "Weight must be <= 100")
            int weight
    ) {
    }

    public record UpdateRuleEnabledRequest(boolean enabled) {
    }
}
