package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.util.List;

/**
 * DTOs for the Operations Ledger overview API ({@code GET /api/v1/admin/ledger}).
 */
public final class AdminLedgerDtos {

    private AdminLedgerDtos() {
    }

    public record AdminLedgerAccountRow(
            long id,
            String accountNo,
            String name,
            String type,
            String normalSide,
            long totalDebitsPaise,
            long totalCreditsPaise
    ) {
    }

    public record AdminLatestJournalRow(
            String id,
            String type,
            String referenceType,
            String referenceId,
            Instant postedAt,
            int lineCount
    ) {
    }

    public record AdminLedgerOverviewResponse(
            long journalCount,
            long postingCount,
            long totalDebitsPaise,
            long totalCreditsPaise,
            long imbalancePaise,
            List<AdminLedgerAccountRow> accounts,
            List<AdminLatestJournalRow> latestJournals
    ) {
    }
}
