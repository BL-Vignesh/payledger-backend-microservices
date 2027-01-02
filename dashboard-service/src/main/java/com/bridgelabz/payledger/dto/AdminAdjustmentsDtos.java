package com.bridgelabz.payledger.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * DTOs for the Operations Manual Adjustments APIs ({@code /api/v1/admin/adjustments/**}).
 */
public final class AdminAdjustmentsDtos {

    private AdminAdjustmentsDtos() {
    }

    public record EligibleAdjustmentAccountResponse(
            long accountId,
            String accountNo,
            String accountType,
            String ownerName,
            String maskedMobile
    ) {
    }

    public record AdminAdjustmentItemResponse(
            long id,
            String code,
            long accountId,
            String accountName,
            String accountNo,
            String direction,
            long amountPaise,
            String reason,
            long makerId,
            String makerName,
            String checkerName,
            String status,
            String journalNumber,
            Instant createdAt,
            Instant decidedAt
    ) {
    }

    public record AdminAdjustmentsListResponse(
            long currentStaffId,
            List<AdminAdjustmentItemResponse> adjustments,
            List<EligibleAdjustmentAccountResponse> accounts
    ) {
    }

    public record CreateAdjustmentRequest(
            @NotNull(message = "Target account is required")
            Long accountId,

            @NotBlank(message = "Direction is required (CREDIT or DEBIT)")
            String direction,

            @Min(value = 100, message = "Minimum adjustment amount is 100 paise (INR 1)")
            long amountPaise,

            @NotBlank(message = "Reason is required")
            @Size(min = 10, max = 300, message = "Reason must be at least 10 characters")
            String reason
    ) {
    }
}
