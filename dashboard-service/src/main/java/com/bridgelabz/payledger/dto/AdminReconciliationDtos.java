package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * DTOs for the Operations Reconciliation endpoints ({@code /api/v1/admin/reconciliation/**}).
 */
public final class AdminReconciliationDtos {

    private AdminReconciliationDtos() {
    }

    public record AdminReconLineItem(
            long id,
            String gatewayPaymentId,
            long amountPaise,
            long feePaise,
            long taxPaise,
            String txnId,
            String matchStatus,
            Instant settledAt
    ) {
    }

    public record AdminReconExceptionItem(
            long id,
            String code,
            String type,
            String rawType,
            String gatewayPaymentId,
            long amountPaise,
            String detail,
            String status,
            String resolutionNote,
            String resolvedByName,
            Long adjustmentId,
            Instant createdAt,
            Instant resolvedAt
    ) {
    }

    public record AdminReconciliationResponse(
            Long runId,
            String gateway,
            LocalDate fileDate,
            String fileName,
            String runStatus,
            Instant lastRunAt,
            int totalLines,
            int matchedCount,
            int openExceptionsCount,
            long gatewayClearingBalancePaise,
            long expectedClearingPaise,
            String message,
            List<AdminReconLineItem> lines,
            List<AdminReconExceptionItem> exceptions
    ) {
    }

    public record ResolveReconExceptionRequest(String note) {
    }
}
