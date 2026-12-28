package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.util.List;

/**
 * Paginated and detail response payloads for operations/admin platform transactions
 * ({@code GET /api/v1/admin/transactions} and {@code GET /api/v1/admin/transactions/{id}}).
 */
public record AdminTransactionsResponse(
        List<AdminTransactionItemResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public record AdminTransactionItemResponse(
            String id,
            String type,
            String status,
            String fromName,
            String toName,
            long amountPaise,
            long feePaise,
            String currency,
            String journalNumber,
            String failureReason,
            Instant createdAt
    ) {
    }

    public record AdminTransactionStepResponse(
            String step,
            String outcome,
            String detail,
            Instant createdAt
    ) {
    }

    public record AdminTransactionDetailResponse(
            String id,
            String type,
            String status,
            String fromName,
            String toName,
            long amountPaise,
            long feePaise,
            String currency,
            String note,
            String idempotencyKey,
            String gatewayPaymentId,
            Integer fraudScore,
            String failureReason,
            String journalNumber,
            Instant createdAt,
            List<AdminTransactionStepResponse> steps
    ) {
    }
}
