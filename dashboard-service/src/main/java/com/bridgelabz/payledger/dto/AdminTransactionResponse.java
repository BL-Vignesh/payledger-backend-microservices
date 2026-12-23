package com.bridgelabz.payledger.dto;

import java.time.Instant;

/**
 * Operations transaction row returned by {@code GET /api/v1/admin/transactions}.
 */
public record AdminTransactionResponse(
        String id,
        Instant createdAt,
        String type,
        String fromName,
        String toName,
        long amountPaise,
        String status,
        String failReasonMessage,
        String journalId
) {
}
