package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.AdminAdjustmentItemResponse;
import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.AdminAdjustmentsListResponse;
import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.CreateAdjustmentRequest;
import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.EligibleAdjustmentAccountResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.service.AdminStaffService.StaffRecord;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Operations maker-checker manual adjustment service posting immutable
 * double-entry journals against {@code PLT-5900} upon approval.
 */
@Service
public class AdminAdjustmentsService {

    private static final String ADJUSTMENT_OFFSET_ACCOUNT_NO = "PLT-5900";

    private final JdbcClient jdbcClient;
    private final AdminStaffService adminStaffService;
    private final AccountRepository accountRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final HoldRepository holdRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;

    public AdminAdjustmentsService(
            JdbcClient jdbcClient,
            AdminStaffService adminStaffService,
            AccountRepository accountRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            HoldRepository holdRepository,
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository
    ) {
        this.jdbcClient = jdbcClient;
        this.adminStaffService = adminStaffService;
        this.accountRepository = accountRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.holdRepository = holdRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
    }

    @Transactional(readOnly = true)
    public AdminAdjustmentsListResponse listAdjustments(CurrentUser staff) {
        StaffRecord current = adminStaffService.ensureStaffUser(staff);

        List<AdminAdjustmentItemResponse> adjustments = jdbcClient.sql("""
                SELECT a.id,
                       a.account_id,
                       acc.name AS account_name,
                       acc.account_no,
                       a.direction,
                       a.amount,
                       a.reason,
                       a.maker_id,
                       maker.name AS maker_name,
                       checker.name AS checker_name,
                       a.status,
                       je.journal_no,
                       a.created_at,
                       a.decided_at
                FROM payledger.adjustment a
                JOIN payledger.account acc ON acc.id = a.account_id
                JOIN payledger.staff_user maker ON maker.id = a.maker_id
                LEFT JOIN payledger.staff_user checker ON checker.id = a.checker_id
                LEFT JOIN payledger.journal_entry je ON je.id = a.journal_id
                ORDER BY CASE WHEN a.status = 'PENDING' THEN 0 ELSE 1 END, a.created_at DESC, a.id DESC
                """)
                .query((rs, rowNum) -> {
                    long id = rs.getLong("id");
                    long journalNo = rs.getLong("journal_no");
                    String journalNumber = !rs.wasNull() ? "JE-" + journalNo : null;
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    Timestamp decidedAt = rs.getTimestamp("decided_at");
                    return new AdminAdjustmentItemResponse(
                            id,
                            "ADJ-" + id,
                            rs.getLong("account_id"),
                            rs.getString("account_name"),
                            rs.getString("account_no"),
                            formatDirection(rs.getString("direction")),
                            rs.getLong("amount"),
                            rs.getString("reason"),
                            rs.getLong("maker_id"),
                            rs.getString("maker_name"),
                            rs.getString("checker_name"),
                            formatStatus(rs.getString("status")),
                            journalNumber,
                            createdAt != null ? createdAt.toInstant() : null,
                            decidedAt != null ? decidedAt.toInstant() : null
                    );
                })
                .list();

        List<EligibleAdjustmentAccountResponse> accounts = jdbcClient.sql("""
                SELECT acc.id AS account_id,
                       acc.account_no,
                       acc.type,
                       acc.name,
                       u.mobile
                FROM payledger.account acc
                LEFT JOIN payledger.app_user u
                  ON acc.owner_type = 'USER' AND acc.owner_id = u.id
                WHERE acc.type IN ('USER_WALLET', 'MERCHANT')
                  AND acc.status = 'ACTIVE'
                ORDER BY acc.name ASC, acc.id ASC
                """)
                .query((rs, rowNum) -> new EligibleAdjustmentAccountResponse(
                        rs.getLong("account_id"),
                        rs.getString("account_no"),
                        rs.getString("type"),
                        rs.getString("name"),
                        AdminStaffService.maskMobile(rs.getString("mobile"))
                ))
                .list();

        return new AdminAdjustmentsListResponse(current.id(), adjustments, accounts);
    }

    @Transactional
    public AdminAdjustmentItemResponse createAdjustment(CreateAdjustmentRequest request, CurrentUser staff) {
        String normalizedDir = normalizeDirection(request.direction());
        String cleanReason = request.reason() != null ? request.reason().trim() : "";
        if (cleanReason.length() < 10) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reason must be at least 10 characters");
        }
        if (request.amountPaise() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        }

        Account target = accountRepository.findById(request.accountId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target account not found"));
        if (!"ACTIVE".equalsIgnoreCase(target.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Target account is not active");
        }

        StaffRecord maker = adminStaffService.ensureStaffUser(staff);

        long id = jdbcClient.sql("""
                INSERT INTO payledger.adjustment (account_id, direction, amount, reason, maker_id, status)
                VALUES (:accountId, :direction, :amount, :reason, :makerId, 'PENDING')
                RETURNING id
                """)
                .param("accountId", target.getId())
                .param("direction", normalizedDir)
                .param("amount", request.amountPaise())
                .param("reason", cleanReason)
                .param("makerId", maker.id())
                .query(Long.class)
                .single();

        return loadSingleAdjustment(id);
    }

    @Transactional
    public AdminAdjustmentItemResponse approveAdjustment(long adjustmentId, CurrentUser staff) {
        StaffRecord checker = adminStaffService.ensureStaffUser(staff);
        AdjustmentRecord adj = loadAdjustmentForDecision(adjustmentId);

        if (adj.makerId() == checker.id()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Two-person rule: you cannot approve your own adjustment."
            );
        }

        Account customerAccount = accountRepository.findById(adj.accountId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target account not found"));
        Account offsetAccount = accountRepository.findByAccountNo(ADJUSTMENT_OFFSET_ACCOUNT_NO)
                .orElseThrow(() -> new IllegalStateException("Platform account PLT-5900 not initialized"));

        if ("DEBIT".equals(adj.direction()) && !Boolean.TRUE.equals(customerAccount.getAllowNegative())) {
            long balance = Optional.ofNullable(balanceSnapshotRepository.findBalanceByAccountId(customerAccount.getId()))
                    .orElse(0L);
            long held = Optional.ofNullable(holdRepository.sumActiveHeldAmountByAccountId(customerAccount.getId(), Instant.now()))
                    .orElse(0L);
            long available = Math.max(0L, balance - held);
            if (available < adj.amountPaise()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Insufficient available wallet balance to debit "
                                + TransactionViewMapper.formatPaiseInr(adj.amountPaise())
                );
            }
        }

        JournalEntry journal = new JournalEntry();
        journal.setType("ADJUSTMENT");
        journal.setReferenceType("ADJUSTMENT");
        journal.setReferenceId("ADJ-" + adjustmentId);
        journal.setActorType("STAFF");
        journal.setActorId(String.valueOf(checker.id()));
        journal.setMemo(adj.reason());
        JournalEntry savedJournal = journalEntryRepository.saveAndFlush(journal);

        Posting debitPosting;
        Posting creditPosting;
        if ("CREDIT".equals(adj.direction())) {
            debitPosting = Posting.of(savedJournal.getId(), offsetAccount.getId(), "DEBIT", adj.amountPaise());
            creditPosting = Posting.of(savedJournal.getId(), customerAccount.getId(), "CREDIT", adj.amountPaise());
        } else {
            debitPosting = Posting.of(savedJournal.getId(), customerAccount.getId(), "DEBIT", adj.amountPaise());
            creditPosting = Posting.of(savedJournal.getId(), offsetAccount.getId(), "CREDIT", adj.amountPaise());
        }
        postingRepository.saveAllAndFlush(List.of(debitPosting, creditPosting));

        jdbcClient.sql("""
                UPDATE payledger.adjustment
                SET status = 'APPROVED',
                    checker_id = :checkerId,
                    journal_id = :journalId,
                    decided_at = now(),
                    version = version + 1
                WHERE id = :id
                """)
                .param("checkerId", checker.id())
                .param("journalId", savedJournal.getId())
                .param("id", adjustmentId)
                .update();

        return loadSingleAdjustment(adjustmentId);
    }

    @Transactional
    public AdminAdjustmentItemResponse rejectAdjustment(long adjustmentId, CurrentUser staff) {
        StaffRecord checker = adminStaffService.ensureStaffUser(staff);
        AdjustmentRecord adj = loadAdjustmentForDecision(adjustmentId);

        if (adj.makerId() == checker.id()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Two-person rule: you cannot reject your own adjustment."
            );
        }

        jdbcClient.sql("""
                UPDATE payledger.adjustment
                SET status = 'REJECTED',
                    checker_id = :checkerId,
                    decided_at = now(),
                    version = version + 1
                WHERE id = :id
                """)
                .param("checkerId", checker.id())
                .param("id", adjustmentId)
                .update();

        return loadSingleAdjustment(adjustmentId);
    }

    private AdjustmentRecord loadAdjustmentForDecision(long adjustmentId) {
        AdjustmentRecord adj = jdbcClient.sql("""
                SELECT id, account_id, direction, amount, reason, maker_id, status
                FROM payledger.adjustment
                WHERE id = :id
                """)
                .param("id", adjustmentId)
                .query((rs, rowNum) -> new AdjustmentRecord(
                        rs.getLong("id"),
                        rs.getLong("account_id"),
                        rs.getString("direction"),
                        rs.getLong("amount"),
                        rs.getString("reason"),
                        rs.getLong("maker_id"),
                        rs.getString("status")
                ))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Adjustment not found: " + adjustmentId));

        if (!"PENDING".equalsIgnoreCase(adj.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Adjustment has already been decided");
        }
        return adj;
    }

    private AdminAdjustmentItemResponse loadSingleAdjustment(long id) {
        return jdbcClient.sql("""
                SELECT a.id,
                       a.account_id,
                       acc.name AS account_name,
                       acc.account_no,
                       a.direction,
                       a.amount,
                       a.reason,
                       a.maker_id,
                       maker.name AS maker_name,
                       checker.name AS checker_name,
                       a.status,
                       je.journal_no,
                       a.created_at,
                       a.decided_at
                FROM payledger.adjustment a
                JOIN payledger.account acc ON acc.id = a.account_id
                JOIN payledger.staff_user maker ON maker.id = a.maker_id
                LEFT JOIN payledger.staff_user checker ON checker.id = a.checker_id
                LEFT JOIN payledger.journal_entry je ON je.id = a.journal_id
                WHERE a.id = :id
                """)
                .param("id", id)
                .query((rs, rowNum) -> {
                    long journalNo = rs.getLong("journal_no");
                    String journalNumber = !rs.wasNull() ? "JE-" + journalNo : null;
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    Timestamp decidedAt = rs.getTimestamp("decided_at");
                    return new AdminAdjustmentItemResponse(
                            rs.getLong("id"),
                            "ADJ-" + rs.getLong("id"),
                            rs.getLong("account_id"),
                            rs.getString("account_name"),
                            rs.getString("account_no"),
                            formatDirection(rs.getString("direction")),
                            rs.getLong("amount"),
                            rs.getString("reason"),
                            rs.getLong("maker_id"),
                            rs.getString("maker_name"),
                            rs.getString("checker_name"),
                            formatStatus(rs.getString("status")),
                            journalNumber,
                            createdAt != null ? createdAt.toInstant() : null,
                            decidedAt != null ? decidedAt.toInstant() : null
                    );
                })
                .single();
    }

    private static String normalizeDirection(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Direction is required");
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "CR", "CREDIT" -> "CREDIT";
            case "DR", "DEBIT" -> "DEBIT";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid direction: " + raw);
        };
    }

    private static String formatDirection(String raw) {
        return "CREDIT".equalsIgnoreCase(raw) ? "Credit" : "Debit";
    }

    private static String formatStatus(String raw) {
        if ("APPROVED".equalsIgnoreCase(raw)) return "Approved";
        if ("REJECTED".equalsIgnoreCase(raw)) return "Rejected";
        return "Pending";
    }

    private record AdjustmentRecord(
            long id,
            long accountId,
            String direction,
            long amountPaise,
            String reason,
            long makerId,
            String status
    ) {
    }
}
