package com.bridgelabz.payledger.dto;

/**
 * Operations overview KPI summary returned by {@code GET /api/v1/admin/dashboard}.
 */
public record AdminDashboardResponse(
        long holdsCount,
        long holdsAmountPaise,
        long openFraudCasesCount,
        long ledgerImbalancePaise,
        long pendingKycCount,
        long openReconExceptionsCount,
        long pendingAdjustmentsCount
) {
}
