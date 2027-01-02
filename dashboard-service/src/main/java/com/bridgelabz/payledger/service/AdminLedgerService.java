package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminLedgerDtos.AdminLatestJournalRow;
import com.bridgelabz.payledger.dto.AdminLedgerDtos.AdminLedgerAccountRow;
import com.bridgelabz.payledger.dto.AdminLedgerDtos.AdminLedgerOverviewResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;

/**
 * Read-only query service powering the Operations Trial Balance and Ledger summary.
 */
@Service
public class AdminLedgerService {

    private final JdbcClient jdbcClient;

    public AdminLedgerService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional(readOnly = true)
    public AdminLedgerOverviewResponse getLedgerOverview() {
        List<AdminLedgerAccountRow> accounts = jdbcClient.sql("""
                SELECT v.account_id,
                       v.account_no,
                       v.name,
                       v.type,
                       a.normal_side,
                       v.total_debits::bigint AS total_debits,
                       v.total_credits::bigint AS total_credits
                FROM payledger.v_trial_balance v
                JOIN payledger.account a ON a.id = v.account_id
                ORDER BY a.account_no ASC, v.account_id ASC
                """)
                .query((rs, rowNum) -> new AdminLedgerAccountRow(
                        rs.getLong("account_id"),
                        rs.getString("account_no"),
                        rs.getString("name"),
                        rs.getString("type"),
                        rs.getString("normal_side"),
                        rs.getLong("total_debits"),
                        rs.getLong("total_credits")
                ))
                .list();

        long totalDebits = accounts.stream().mapToLong(AdminLedgerAccountRow::totalDebitsPaise).sum();
        long totalCredits = accounts.stream().mapToLong(AdminLedgerAccountRow::totalCreditsPaise).sum();

        long imbalance = jdbcClient.sql("SELECT imbalance::bigint FROM payledger.v_global_imbalance")
                .query(Long.class)
                .optional()
                .orElse(0L);

        long journalCount = jdbcClient.sql("SELECT COUNT(*) FROM payledger.journal_entry")
                .query(Long.class)
                .single();

        long postingCount = jdbcClient.sql("SELECT COUNT(*) FROM payledger.posting")
                .query(Long.class)
                .single();

        List<AdminLatestJournalRow> latestJournals = jdbcClient.sql("""
                SELECT je.journal_no,
                       je.type,
                       je.reference_type,
                       je.reference_id,
                       je.posted_at,
                       (SELECT COUNT(*) FROM payledger.posting p WHERE p.journal_id = je.id) AS line_count
                FROM payledger.journal_entry je
                ORDER BY je.posted_at DESC, je.id DESC
                LIMIT 10
                """)
                .query((rs, rowNum) -> {
                    Timestamp postedAt = rs.getTimestamp("posted_at");
                    return new AdminLatestJournalRow(
                            "JE-" + rs.getLong("journal_no"),
                            rs.getString("type"),
                            rs.getString("reference_type"),
                            rs.getString("reference_id"),
                            postedAt != null ? postedAt.toInstant() : null,
                            rs.getInt("line_count")
                    );
                })
                .list();

        return new AdminLedgerOverviewResponse(
                journalCount,
                postingCount,
                totalDebits,
                totalCredits,
                imbalance,
                accounts,
                latestJournals
        );
    }
}
