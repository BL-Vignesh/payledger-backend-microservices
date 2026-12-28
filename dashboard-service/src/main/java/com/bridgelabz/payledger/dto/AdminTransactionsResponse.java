package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.util.List;

/**
 * Paginated response payload for operations/admin platform transactions
 * ({@code GET /api/v1/admin/transactions}).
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
}
