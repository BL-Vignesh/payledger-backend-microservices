package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminReconciliationDtos.AdminReconExceptionItem;
import com.bridgelabz.payledger.dto.AdminReconciliationDtos.AdminReconLineItem;
import com.bridgelabz.payledger.dto.AdminReconciliationDtos.AdminReconciliationResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.service.AdminStaffService.StaffRecord;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Operations Gateway Reconciliation service persisting settlement files,
 * reconciliation runs, and exceptions in PostgreSQL.
 */
@Service
public class AdminReconciliationService {

    private static final String GATEWAY_CLEARING_ACCOUNT_NO = "PLT-1200";
    private static final String GATEWAY_RAZORPAY = "RAZORPAY";

    private final JdbcClient jdbcClient;
    private final AdminStaffService adminStaffService;

    public AdminReconciliationService(JdbcClient jdbcClient, AdminStaffService adminStaffService) {
        this.jdbcClient = jdbcClient;
        this.adminStaffService = adminStaffService;
    }

    @Transactional(readOnly = true)
    public AdminReconciliationResponse getOverview(String message) {
        Optional<LatestRunRow> latestRunOpt = jdbcClient.sql("""
                SELECT r.id AS run_id,
                       r.file_id,
                       sf.gateway,
                       sf.file_date,
                       sf.file_name,
                       r.status AS run_status,
                       COALESCE(r.finished_at, r.started_at) AS ran_at
                FROM payledger.recon_run r
                JOIN payledger.settlement_file sf ON sf.id = r.file_id
                ORDER BY r.id DESC
                LIMIT 1
                """)
                .query((rs, rowNum) -> {
                    Date fileDate = rs.getDate("file_date");
                    Timestamp ranAt = rs.getTimestamp("ran_at");
                    return new LatestRunRow(
                            rs.getLong("run_id"),
                            rs.getLong("file_id"),
                            rs.getString("gateway"),
                            fileDate != null ? fileDate.toLocalDate() : LocalDate.now(ZoneOffset.UTC),
                            rs.getString("file_name"),
                            rs.getString("run_status"),
                            ranAt != null ? ranAt.toInstant() : null
                    );
                })
                .optional();

        List<AdminReconLineItem> lines = List.of();
        if (latestRunOpt.isPresent()) {
            lines = jdbcClient.sql("""
                    SELECT sr.id,
                           sr.gateway_payment_id,
                           sr.amount,
                           sr.fee,
                           sr.tax,
                           sr.match_status,
                           sr.settled_at,
                           sr.payment_intent_id
                    FROM payledger.settlement_record sr
                    WHERE sr.file_id = :fileId
                    ORDER BY sr.line_no ASC, sr.id ASC
                    """)
                    .param("fileId", latestRunOpt.get().fileId())
                    .query((rs, rowNum) -> {
                        Timestamp settledAt = rs.getTimestamp("settled_at");
                        long intentId = rs.getLong("payment_intent_id");
                        String txnId = !rs.wasNull() ? "PAY-" + intentId : null;
                        return new AdminReconLineItem(
                                rs.getLong("id"),
                                rs.getString("gateway_payment_id"),
                                rs.getLong("amount"),
                                rs.getLong("fee"),
                                rs.getLong("tax"),
                                txnId,
                                formatMatchStatus(rs.getString("match_status")),
                                settledAt != null ? settledAt.toInstant() : null
                        );
                    })
                    .list();
        }

        List<AdminReconExceptionItem> exceptions = jdbcClient.sql("""
                SELECT re.id,
                       re.type,
                       re.amount,
                       re.detail,
                       re.status,
                       re.resolution_note,
                       re.adjustment_id,
                       re.created_at,
                       re.resolved_at,
                       COALESCE(sr.gateway_payment_id, pi.gateway_payment_id, pi.gateway_order_id, 'N/A') AS gateway_payment_id,
                       su.name AS resolved_by_name
                FROM payledger.recon_exception re
                LEFT JOIN payledger.settlement_record sr ON sr.id = re.settlement_record_id
                LEFT JOIN payledger.payment_intent pi ON pi.id = re.payment_intent_id
                LEFT JOIN payledger.staff_user su ON su.id = re.resolved_by
                ORDER BY CASE WHEN re.status = 'OPEN' THEN 0 ELSE 1 END, re.created_at DESC, re.id DESC
                """)
                .query((rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    Timestamp resolvedAt = rs.getTimestamp("resolved_at");
                    long adjId = rs.getLong("adjustment_id");
                    Long adjustmentId = rs.wasNull() ? null : adjId;
                    long amount = rs.getLong("amount");
                    long id = rs.getLong("id");
                    String rawType = rs.getString("type");
                    return new AdminReconExceptionItem(
                            id,
                            "EX-" + id,
                            formatExceptionType(rawType),
                            rawType,
                            rs.getString("gateway_payment_id"),
                            rs.wasNull() ? 0L : amount,
                            rs.getString("detail"),
                            formatExceptionStatus(rs.getString("status")),
                            rs.getString("resolution_note"),
                            rs.getString("resolved_by_name"),
                            adjustmentId,
                            createdAt != null ? createdAt.toInstant() : null,
                            resolvedAt != null ? resolvedAt.toInstant() : null
                    );
                })
                .list();

        long clearingBalance = computeGatewayClearingBalance();
        int matchedCount = (int) lines.stream().filter(l -> "Matched".equals(l.matchStatus())).count();
        int openExceptions = (int) exceptions.stream().filter(e -> "Open".equals(e.status())).count();

        LatestRunRow run = latestRunOpt.orElse(null);
        return new AdminReconciliationResponse(
                run != null ? run.runId() : null,
                run != null ? run.gateway() : GATEWAY_RAZORPAY,
                run != null ? run.fileDate() : LocalDate.now(ZoneOffset.UTC),
                run != null ? run.fileName() : null,
                run != null ? run.runStatus() : null,
                run != null ? run.ranAt() : null,
                lines.size(),
                matchedCount,
                openExceptions,
                clearingBalance,
                0L,
                message,
                lines,
                exceptions
        );
    }

    @Transactional
    public AdminReconciliationResponse runReconciliation(CurrentUser staff) {
        adminStaffService.ensureStaffUser(staff);

        long fileId = resolveOrSyncSettlementFile();
        long runId = jdbcClient.sql("""
                INSERT INTO payledger.recon_run (file_id, status)
                VALUES (:fileId, 'RUNNING')
                RETURNING id
                """)
                .param("fileId", fileId)
                .query(Long.class)
                .single();

        List<SettlementRecordRow> records = jdbcClient.sql("""
                SELECT id, gateway_payment_id, amount
                FROM payledger.settlement_record
                WHERE file_id = :fileId
                ORDER BY line_no ASC, id ASC
                """)
                .param("fileId", fileId)
                .query((rs, rowNum) -> new SettlementRecordRow(
                        rs.getLong("id"),
                        rs.getString("gateway_payment_id"),
                        rs.getLong("amount")
                ))
                .list();

        int matched = 0;
        int newExceptions = 0;
        Map<String, Integer> seenPayIds = new java.util.HashMap<>();

        for (SettlementRecordRow rec : records) {
            int seenCount = seenPayIds.merge(rec.gatewayPaymentId(), 1, Integer::sum);
            Optional<IntentMatchRow> intentOpt = jdbcClient.sql("""
                    SELECT id, amount, status, journal_id
                    FROM payledger.payment_intent
                    WHERE gateway_payment_id = :payId
                    ORDER BY id DESC
                    LIMIT 1
                    """)
                    .param("payId", rec.gatewayPaymentId())
                    .query((rs, rowNum) -> {
                        long jId = rs.getLong("journal_id");
                        return new IntentMatchRow(
                                rs.getLong("id"),
                                rs.getLong("amount"),
                                rs.getString("status"),
                                rs.wasNull() ? null : jId
                        );
                    })
                    .optional();

            String matchStatus;
            String exceptionType = null;
            String detail = null;
            Long linkedIntentId = intentOpt.map(IntentMatchRow::id).orElse(null);

            if (seenCount > 1) {
                matchStatus = "DUPLICATE";
                exceptionType = "DUPLICATE";
                detail = "Duplicate gateway payment line in settlement file";
            } else if (intentOpt.isEmpty() || intentOpt.get().journalId() == null) {
                matchStatus = "MISSING_IN_LEDGER";
                exceptionType = "MISSING_IN_LEDGER";
                detail = "Gateway payment settled, but no posted ledger journal exists";
            } else if (!rec.amountPaise().equals(intentOpt.get().amountPaise())) {
                matchStatus = "AMOUNT_MISMATCH";
                exceptionType = "AMOUNT_MISMATCH";
                detail = "Settlement amount (" + TransactionViewMapper.formatPaiseInr(rec.amountPaise())
                        + ") differs from ledger intent ("
                        + TransactionViewMapper.formatPaiseInr(intentOpt.get().amountPaise()) + ")";
            } else {
                matchStatus = "MATCHED";
                matched++;
            }

            jdbcClient.sql("""
                    UPDATE payledger.settlement_record
                    SET match_status = :matchStatus,
                        payment_intent_id = :intentId
                    WHERE id = :id
                    """)
                    .param("matchStatus", matchStatus)
                    .param("intentId", linkedIntentId)
                    .param("id", rec.id())
                    .update();

            if (exceptionType != null) {
                int existingCount = jdbcClient.sql("""
                        SELECT COUNT(*)
                        FROM payledger.recon_exception
                        WHERE settlement_record_id = :recId
                          AND type = :type
                        """)
                        .param("recId", rec.id())
                        .param("type", exceptionType)
                        .query(Integer.class)
                        .single();
                if (existingCount == 0) {
                    jdbcClient.sql("""
                            INSERT INTO payledger.recon_exception
                                (run_id, settlement_record_id, payment_intent_id, type, amount, detail, status)
                            VALUES (:runId, :recId, :intentId, :type, :amount, :detail, 'OPEN')
                            """)
                            .param("runId", runId)
                            .param("recId", rec.id())
                            .param("intentId", linkedIntentId)
                            .param("type", exceptionType)
                            .param("amount", rec.amountPaise())
                            .param("detail", detail)
                            .update();
                    newExceptions++;
                }
            }
        }

        // Flag captured intents that do not appear in any settlement_record for this file
        List<MissingGatewayIntentRow> unsettledIntents = jdbcClient.sql("""
                SELECT pi.id, pi.gateway_payment_id, pi.amount
                FROM payledger.payment_intent pi
                WHERE pi.status = 'CAPTURED'
                  AND pi.gateway_payment_id IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM payledger.settlement_record sr
                      WHERE sr.file_id = :fileId
                        AND sr.gateway_payment_id = pi.gateway_payment_id
                  )
                """)
                .param("fileId", fileId)
                .query((rs, rowNum) -> new MissingGatewayIntentRow(
                        rs.getLong("id"),
                        rs.getString("gateway_payment_id"),
                        rs.getLong("amount")
                ))
                .list();

        for (MissingGatewayIntentRow missing : unsettledIntents) {
            int existingCount = jdbcClient.sql("""
                    SELECT COUNT(*)
                    FROM payledger.recon_exception
                    WHERE payment_intent_id = :intentId
                      AND type = 'MISSING_IN_GATEWAY'
                    """)
                    .param("intentId", missing.id())
                    .query(Integer.class)
                    .single();
            if (existingCount == 0) {
                jdbcClient.sql("""
                        INSERT INTO payledger.recon_exception
                            (run_id, payment_intent_id, type, amount, detail, status)
                        VALUES (:runId, :intentId, 'MISSING_IN_GATEWAY', :amount,
                                'Captured in ledger, not present in gateway settlement file', 'OPEN')
                        """)
                        .param("runId", runId)
                        .param("intentId", missing.id())
                        .param("amount", missing.amountPaise())
                        .update();
                newExceptions++;
            }
        }

        int totalOpen = jdbcClient.sql("SELECT COUNT(*) FROM payledger.recon_exception WHERE status = 'OPEN'")
                .query(Integer.class)
                .single();

        jdbcClient.sql("""
                UPDATE payledger.recon_run
                SET status = 'COMPLETED',
                    finished_at = now(),
                    matched_count = :matched,
                    exception_count = :exceptions
                WHERE id = :runId
                """)
                .param("matched", matched)
                .param("exceptions", totalOpen)
                .param("runId", runId)
                .update();

        jdbcClient.sql("""
                UPDATE payledger.settlement_file
                SET status = 'COMPLETED'
                WHERE id = :fileId
                """)
                .param("fileId", fileId)
                .update();

        String msg = String.format(
                "Reconciliation run #%d completed: %d of %d lines matched, %d open exceptions%s.",
                runId,
                matched,
                records.size(),
                totalOpen,
                newExceptions > 0 ? " (" + newExceptions + " new)" : ""
        );
        return getOverview(msg);
    }

    @Transactional
    public AdminReconciliationResponse resolveException(long exceptionId, CurrentUser staff, String rawNote) {
        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);

        ExceptionRow exception = loadExceptionForDecision(exceptionId);
        String defaultNote = switch (exception.type()) {
            case "MISSING_IN_GATEWAY" -> "Expected in next gateway settlement file";
            case "DUPLICATE" -> "Duplicate settlement line ignored; logged with gateway";
            case "AMOUNT_MISMATCH" -> "Gateway fee rounding verified against settlement";
            default -> "Verified and resolved by operations";
        };
        String note = StringUtils.hasText(rawNote) ? rawNote.trim() : defaultNote;

        jdbcClient.sql("""
                UPDATE payledger.recon_exception
                SET status = 'RESOLVED',
                    resolved_by = :staffId,
                    resolved_at = now(),
                    resolution_note = :note
                WHERE id = :id
                """)
                .param("staffId", staffRecord.id())
                .param("note", note)
                .param("id", exceptionId)
                .update();

        return getOverview("Exception EX-" + exceptionId + " marked resolved.");
    }

    @Transactional
    public AdminReconciliationResponse createAdjustmentFromException(long exceptionId, CurrentUser staff) {
        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);
        ExceptionRow exception = loadExceptionForDecision(exceptionId);

        Long walletAccountId = resolveWalletAccountForException(exception)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "No customer wallet account could be linked to exception EX-" + exceptionId
                ));

        long amountPaise = exception.amountPaise() != null && exception.amountPaise() > 0
                ? exception.amountPaise()
                : 0L;
        if (amountPaise <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Exception EX-" + exceptionId + " does not carry a positive amount for adjustment"
            );
        }

        String payRef = StringUtils.hasText(exception.gatewayPaymentId()) ? exception.gatewayPaymentId() : "N/A";
        String reason = "Recon EX-" + exceptionId + ": gateway " + payRef + " settled without ledger credit";

        long adjustmentId = jdbcClient.sql("""
                INSERT INTO payledger.adjustment
                    (account_id, direction, amount, reason, recon_exception_id, maker_id, status)
                VALUES (:accountId, 'CREDIT', :amount, :reason, :exceptionId, :makerId, 'PENDING')
                RETURNING id
                """)
                .param("accountId", walletAccountId)
                .param("amount", amountPaise)
                .param("reason", reason)
                .param("exceptionId", exceptionId)
                .param("makerId", staffRecord.id())
                .query(Long.class)
                .single();

        String resolutionNote = "Adjustment ADJ-" + adjustmentId + " raised; awaiting second approver";
        jdbcClient.sql("""
                UPDATE payledger.recon_exception
                SET status = 'RESOLVED',
                    resolved_by = :staffId,
                    resolved_at = now(),
                    resolution_note = :note,
                    adjustment_id = :adjId
                WHERE id = :id
                """)
                .param("staffId", staffRecord.id())
                .param("note", resolutionNote)
                .param("adjId", adjustmentId)
                .param("id", exceptionId)
                .update();

        return getOverview("Adjustment ADJ-" + adjustmentId + " raised for EX-" + exceptionId + ". Another approver must approve it.");
    }

    private long resolveOrSyncSettlementFile() {
        Optional<Long> existingFileId = jdbcClient.sql("""
                SELECT id FROM payledger.settlement_file ORDER BY id DESC LIMIT 1
                """)
                .query(Long.class)
                .optional();

        if (existingFileId.isPresent()) {
            long fileId = existingFileId.get();
            // Append any newly captured gateway intents since the last sync so live top-ups show up on re-run
            List<CapturedIntentRow> newIntents = jdbcClient.sql("""
                    SELECT pi.id, pi.gateway_payment_id, pi.amount, pi.created_at
                    FROM payledger.payment_intent pi
                    WHERE pi.status = 'CAPTURED'
                      AND pi.gateway_payment_id IS NOT NULL
                      AND NOT EXISTS (
                          SELECT 1 FROM payledger.settlement_record sr
                          WHERE sr.file_id = :fileId
                            AND sr.gateway_payment_id = pi.gateway_payment_id
                      )
                    ORDER BY pi.id ASC
                    """)
                    .param("fileId", fileId)
                    .query((rs, rowNum) -> {
                        Timestamp created = rs.getTimestamp("created_at");
                        return new CapturedIntentRow(
                                rs.getLong("id"),
                                rs.getString("gateway_payment_id"),
                                rs.getLong("amount"),
                                created != null ? created.toInstant() : Instant.now()
                        );
                    })
                    .list();

            if (!newIntents.isEmpty()) {
                int nextLineNo = jdbcClient.sql("""
                        SELECT COALESCE(MAX(line_no), 0) + 1 FROM payledger.settlement_record WHERE file_id = :fileId
                        """)
                        .param("fileId", fileId)
                        .query(Integer.class)
                        .single();
                for (CapturedIntentRow intent : newIntents) {
                    jdbcClient.sql("""
                            INSERT INTO payledger.settlement_record
                                (file_id, line_no, gateway_payment_id, amount, fee, tax, settled_at, match_status, payment_intent_id)
                            VALUES (:fileId, :lineNo, :payId, :amount, 0, 0, :settledAt, 'PENDING', :intentId)
                            """)
                            .param("fileId", fileId)
                            .param("lineNo", nextLineNo++)
                            .param("payId", intent.gatewayPaymentId())
                            .param("amount", intent.amountPaise())
                            .param("settledAt", Timestamp.from(intent.createdAt()))
                            .param("intentId", intent.id())
                            .update();
                }
                jdbcClient.sql("""
                        UPDATE payledger.settlement_file
                        SET line_count = (SELECT COUNT(*) FROM payledger.settlement_record WHERE file_id = :fileId)
                        WHERE id = :fileId
                        """)
                        .param("fileId", fileId)
                        .update();
            }
            return fileId;
        }

        // First run: import captured gateway payment intents into a Razorpay settlement_file
        List<CapturedIntentRow> captured = jdbcClient.sql("""
                SELECT id, gateway_payment_id, amount, created_at
                FROM payledger.payment_intent
                WHERE status = 'CAPTURED'
                  AND gateway_payment_id IS NOT NULL
                ORDER BY id ASC
                """)
                .query((rs, rowNum) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new CapturedIntentRow(
                            rs.getLong("id"),
                            rs.getString("gateway_payment_id"),
                            rs.getLong("amount"),
                            created != null ? created.toInstant() : Instant.now()
                    );
                })
                .list();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String fileName = "razorpay-settlement-" + today + "-" + System.currentTimeMillis() + ".csv";
        String checksum = sha256Hex(fileName + ":" + captured.size());

        long fileId = jdbcClient.sql("""
                INSERT INTO payledger.settlement_file (gateway, file_date, file_name, checksum, line_count, status)
                VALUES (:gateway, :fileDate, :fileName, :checksum, :lineCount, 'IMPORTED')
                RETURNING id
                """)
                .param("gateway", GATEWAY_RAZORPAY)
                .param("fileDate", Date.valueOf(today))
                .param("fileName", fileName)
                .param("checksum", checksum)
                .param("lineCount", captured.size())
                .query(Long.class)
                .single();

        int lineNo = 1;
        for (CapturedIntentRow intent : captured) {
            jdbcClient.sql("""
                    INSERT INTO payledger.settlement_record
                        (file_id, line_no, gateway_payment_id, amount, fee, tax, settled_at, match_status, payment_intent_id)
                    VALUES (:fileId, :lineNo, :payId, :amount, 0, 0, :settledAt, 'PENDING', :intentId)
                    """)
                    .param("fileId", fileId)
                    .param("lineNo", lineNo++)
                    .param("payId", intent.gatewayPaymentId())
                    .param("amount", intent.amountPaise())
                    .param("settledAt", Timestamp.from(intent.createdAt()))
                    .param("intentId", intent.id())
                    .update();
        }

        return fileId;
    }

    private ExceptionRow loadExceptionForDecision(long exceptionId) {
        ExceptionRow row = jdbcClient.sql("""
                SELECT re.id,
                       re.type,
                       re.amount,
                       re.status,
                       re.settlement_record_id,
                       re.payment_intent_id,
                       COALESCE(sr.gateway_payment_id, pi.gateway_payment_id, '') AS gateway_payment_id
                FROM payledger.recon_exception re
                LEFT JOIN payledger.settlement_record sr ON sr.id = re.settlement_record_id
                LEFT JOIN payledger.payment_intent pi ON pi.id = re.payment_intent_id
                WHERE re.id = :id
                """)
                .param("id", exceptionId)
                .query((rs, rowNum) -> {
                    long recId = rs.getLong("settlement_record_id");
                    Long settlementRecordId = rs.wasNull() ? null : recId;
                    long intId = rs.getLong("payment_intent_id");
                    Long paymentIntentId = rs.wasNull() ? null : intId;
                    long amt = rs.getLong("amount");
                    Long amountPaise = rs.wasNull() ? null : amt;
                    return new ExceptionRow(
                            rs.getLong("id"),
                            rs.getString("type"),
                            amountPaise,
                            rs.getString("status"),
                            settlementRecordId,
                            paymentIntentId,
                            rs.getString("gateway_payment_id")
                    );
                })
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Reconciliation exception not found: " + exceptionId));

        if (!"OPEN".equalsIgnoreCase(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Exception is already resolved");
        }
        return row;
    }

    private Optional<Long> resolveWalletAccountForException(ExceptionRow exception) {
        if (exception.paymentIntentId() != null) {
            return jdbcClient.sql("SELECT wallet_account_id FROM payledger.payment_intent WHERE id = :id")
                    .param("id", exception.paymentIntentId())
                    .query(Long.class)
                    .optional();
        }
        if (exception.settlementRecordId() != null) {
            return jdbcClient.sql("""
                    SELECT pi.wallet_account_id
                    FROM payledger.settlement_record sr
                    JOIN payledger.payment_intent pi
                      ON pi.id = sr.payment_intent_id OR pi.gateway_payment_id = sr.gateway_payment_id
                    WHERE sr.id = :recId
                    LIMIT 1
                    """)
                    .param("recId", exception.settlementRecordId())
                    .query(Long.class)
                    .optional();
        }
        return Optional.empty();
    }

    private long computeGatewayClearingBalance() {
        return jdbcClient.sql("""
                SELECT (v.total_debits - v.total_credits)::bigint
                FROM payledger.v_trial_balance v
                WHERE v.account_no = :accountNo
                """)
                .param("accountNo", GATEWAY_CLEARING_ACCOUNT_NO)
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    private static String formatMatchStatus(String raw) {
        if (raw == null) return "Pending";
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "MATCHED" -> "Matched";
            case "AMOUNT_MISMATCH" -> "Amount mismatch";
            case "MISSING_IN_LEDGER" -> "Missing in ledger";
            case "DUPLICATE" -> "Duplicate";
            default -> "Pending";
        };
    }

    private static String formatExceptionType(String raw) {
        if (raw == null) return "Exception";
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "AMOUNT_MISMATCH" -> "Amount mismatch";
            case "MISSING_IN_LEDGER" -> "Missing in ledger";
            case "MISSING_IN_GATEWAY" -> "Missing in gateway";
            case "DUPLICATE" -> "Duplicate";
            default -> raw;
        };
    }

    private static String formatExceptionStatus(String raw) {
        if ("RESOLVED".equalsIgnoreCase(raw)) return "Resolved";
        return "Open";
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private record LatestRunRow(
            long runId,
            long fileId,
            String gateway,
            LocalDate fileDate,
            String fileName,
            String runStatus,
            Instant ranAt
    ) {
    }

    private record SettlementRecordRow(long id, String gatewayPaymentId, Long amountPaise) {
    }

    private record IntentMatchRow(long id, Long amountPaise, String status, Long journalId) {
    }

    private record MissingGatewayIntentRow(long id, String gatewayPaymentId, Long amountPaise) {
    }

    private record CapturedIntentRow(long id, String gatewayPaymentId, Long amountPaise, Instant createdAt) {
    }

    private record ExceptionRow(
            long id,
            String type,
            Long amountPaise,
            String status,
            Long settlementRecordId,
            Long paymentIntentId,
            String gatewayPaymentId
    ) {
    }
}
