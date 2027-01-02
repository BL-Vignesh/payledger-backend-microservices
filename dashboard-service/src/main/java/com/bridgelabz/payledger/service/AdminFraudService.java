package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminFraudDtos.AdminFraudCaseResponse;
import com.bridgelabz.payledger.dto.AdminFraudDtos.AdminFraudRuleHitResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.FraudCase;
import com.bridgelabz.payledger.entity.Hold;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.KnownPayee;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.BalanceSnapshotRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.KnownPayeeRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.service.AdminStaffService.StaffRecord;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Operations Fraud Review service managing held transfers, rule hits,
 * hold release/capture, and double-entry settlement upon manual approval.
 */
@Service
public class AdminFraudService {

    private static final String PLATFORM_FEE_INCOME_ACCOUNT_NO = "PLT-4100";
    private static final int DEFAULT_REVIEW_THRESHOLD = 60;
    private static final int DEFAULT_BLOCK_THRESHOLD = 90;

    private final FraudCaseRepository fraudCaseRepository;
    private final TransferRepository transferRepository;
    private final HoldRepository holdRepository;
    private final AccountRepository accountRepository;
    private final AppUserRepository appUserRepository;
    private final BalanceSnapshotRepository balanceSnapshotRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final KnownPayeeRepository knownPayeeRepository;
    private final TransferSagaExecutor sagaExecutor;
    private final AdminStaffService adminStaffService;
    private final JdbcClient jdbcClient;

    public AdminFraudService(
            FraudCaseRepository fraudCaseRepository,
            TransferRepository transferRepository,
            HoldRepository holdRepository,
            AccountRepository accountRepository,
            AppUserRepository appUserRepository,
            BalanceSnapshotRepository balanceSnapshotRepository,
            JournalEntryRepository journalEntryRepository,
            KnownPayeeRepository knownPayeeRepository,
            TransferSagaExecutor sagaExecutor,
            AdminStaffService adminStaffService,
            JdbcClient jdbcClient
    ) {
        this.fraudCaseRepository = fraudCaseRepository;
        this.transferRepository = transferRepository;
        this.holdRepository = holdRepository;
        this.accountRepository = accountRepository;
        this.appUserRepository = appUserRepository;
        this.balanceSnapshotRepository = balanceSnapshotRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.knownPayeeRepository = knownPayeeRepository;
        this.sagaExecutor = sagaExecutor;
        this.adminStaffService = adminStaffService;
        this.jdbcClient = jdbcClient;
    }

    @Transactional(readOnly = true)
    public List<AdminFraudCaseResponse> listFraudCases(String statusFilter) {
        List<FraudCase> cases = fraudCaseRepository.findAllByOrderByCreatedAtDescIdDesc();
        if (StringUtils.hasText(statusFilter)) {
            String normalized = statusFilter.trim().toUpperCase(Locale.ROOT);
            cases = cases.stream()
                    .filter(c -> normalized.equalsIgnoreCase(c.getStatus()))
                    .toList();
        }
        if (cases.isEmpty()) {
            return List.of();
        }

        Map<String, Integer> thresholds = loadRiskThresholds();
        int reviewThreshold = thresholds.getOrDefault("REVIEW_THRESHOLD", DEFAULT_REVIEW_THRESHOLD);
        int blockThreshold = thresholds.getOrDefault("BLOCK_THRESHOLD", DEFAULT_BLOCK_THRESHOLD);

        Set<Long> transferIds = new HashSet<>();
        Set<Long> caseIds = new HashSet<>();
        Set<Long> staffIds = new HashSet<>();
        for (FraudCase fc : cases) {
            caseIds.add(fc.getId());
            transferIds.add(fc.getTransferId());
            if (fc.getDecidedBy() != null) {
                staffIds.add(fc.getDecidedBy());
            }
        }

        Map<Long, Transfer> transfersById = new HashMap<>();
        Set<Long> accountIds = new HashSet<>();
        Set<Long> journalIds = new HashSet<>();
        for (Transfer t : transferRepository.findAllById(transferIds)) {
            transfersById.put(t.getId(), t);
            accountIds.add(t.getFromAccountId());
            accountIds.add(t.getToAccountId());
            if (t.getJournalId() != null) {
                journalIds.add(t.getJournalId());
            }
        }

        Map<Long, Account> accountsById = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        for (Account acct : accountRepository.findAllById(accountIds)) {
            accountsById.put(acct.getId(), acct);
            if ("USER".equalsIgnoreCase(acct.getOwnerType()) && acct.getOwnerId() != null) {
                userIds.add(acct.getOwnerId());
            }
        }

        Map<Long, AppUser> usersById = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (AppUser u : appUserRepository.findAllById(userIds)) {
                usersById.put(u.getId(), u);
            }
        }

        Map<Long, JournalEntry> journalsById = new HashMap<>();
        if (!journalIds.isEmpty()) {
            for (JournalEntry je : journalEntryRepository.findAllById(journalIds)) {
                journalsById.put(je.getId(), je);
            }
        }

        Map<Long, List<AdminFraudRuleHitResponse>> hitsByCase = loadRuleHitsByCase(caseIds);
        Map<Long, String> staffNamesById = adminStaffService.loadStaffNames(staffIds);

        Instant now = Instant.now();
        Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
        Map<Long, Long> availableByAccount = new HashMap<>();
        Map<Long, Long> avg30ByAccount = new HashMap<>();

        List<AdminFraudCaseResponse> result = new ArrayList<>(cases.size());
        for (FraudCase fc : cases) {
            Transfer transfer = transfersById.get(fc.getTransferId());
            if (transfer == null) {
                continue;
            }
            Long fromAccountId = transfer.getFromAccountId();
            long avail = availableByAccount.computeIfAbsent(fromAccountId, id -> computeAvailableBalance(id, now));
            Long avg30 = avg30ByAccount.computeIfAbsent(fromAccountId, id -> compute30DayAverage(id, thirtyDaysAgo));

            result.add(toResponse(
                    fc,
                    transfer,
                    accountsById,
                    usersById,
                    journalsById,
                    hitsByCase.get(fc.getId()),
                    staffNamesById.get(fc.getDecidedBy()),
                    avail,
                    avg30,
                    reviewThreshold,
                    blockThreshold
            ));
        }
        return result;
    }

    @Transactional
    public AdminFraudCaseResponse releaseFraudCase(String rawCaseId, CurrentUser staff, String note) {
        long caseId = parseCaseId(rawCaseId);
        FraudCase fraudCase = fraudCaseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud case not found: " + rawCaseId));

        if (!"OPEN".equalsIgnoreCase(fraudCase.getStatus()) && !"ESCALATED".equalsIgnoreCase(fraudCase.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Fraud case is already " + fraudCase.getStatus().toLowerCase(Locale.ROOT));
        }

        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);
        Transfer transfer = transferRepository.findById(fraudCase.getTransferId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer not found for fraud case"));

        Account senderWallet = accountRepository.findById(transfer.getFromAccountId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sender account not found"));
        Account receiverWallet = accountRepository.findById(transfer.getToAccountId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Receiver account not found"));

        Hold hold = transfer.getHoldId() != null
                ? holdRepository.findById(transfer.getHoldId()).orElse(null)
                : null;

        List<SagaStepLog> stepLogs = new ArrayList<>(3);
        sagaExecutor.recordSagaStep(stepLogs, transfer.getId(), "SCORE", "OK",
                "Released by fraud review (" + staffRecord.name() + ")");

        long amountPaise = transfer.getAmount() != null ? transfer.getAmount() : 0L;
        long feePaise = transfer.getFee() != null ? transfer.getFee() : 0L;

        TransferSagaExecutor.JournalPostingResult posted;
        if ("MERCHANT".equalsIgnoreCase(transfer.getType())) {
            long netMerchantPaise = amountPaise - feePaise;
            List<TransferSagaExecutor.PostingLine> lines = new ArrayList<>(3);
            lines.add(new TransferSagaExecutor.PostingLine(senderWallet, "DEBIT", amountPaise));
            lines.add(new TransferSagaExecutor.PostingLine(receiverWallet, "CREDIT", netMerchantPaise));
            if (feePaise > 0) {
                Account feeAccount = accountRepository.findByAccountNo(PLATFORM_FEE_INCOME_ACCOUNT_NO)
                        .orElseThrow(() -> new IllegalStateException("Platform account PLT-4100 not initialized"));
                lines.add(new TransferSagaExecutor.PostingLine(feeAccount, "CREDIT", feePaise));
            }
            String memo = StringUtils.hasText(transfer.getNote())
                    ? transfer.getNote()
                    : "Merchant payment to " + receiverWallet.getName();
            posted = sagaExecutor.postBalancedJournal(
                    "MERCHANT_PAYMENT",
                    transfer.getId(),
                    transfer.getInitiatedBy(),
                    memo,
                    amountPaise,
                    lines,
                    stepLogs
            );
        } else {
            String memo = StringUtils.hasText(transfer.getNote())
                    ? transfer.getNote()
                    : "P2P transfer to " + receiverWallet.getName();
            posted = sagaExecutor.postBalancedJournal(
                    "P2P_TRANSFER",
                    transfer.getId(),
                    transfer.getInitiatedBy(),
                    memo,
                    amountPaise,
                    List.of(
                            new TransferSagaExecutor.PostingLine(senderWallet, "DEBIT", amountPaise),
                            new TransferSagaExecutor.PostingLine(receiverWallet, "CREDIT", amountPaise)
                    ),
                    stepLogs
            );

            if ("USER".equalsIgnoreCase(senderWallet.getOwnerType()) && senderWallet.getOwnerId() != null) {
                KnownPayee payeeRecord = knownPayeeRepository
                        .findByUserIdAndPayeeAccountId(senderWallet.getOwnerId(), receiverWallet.getId())
                        .orElseGet(() -> KnownPayee.create(senderWallet.getOwnerId(), receiverWallet.getId()));
                payeeRecord.recordPayment();
                knownPayeeRepository.saveAndFlush(payeeRecord);
            }
        }

        if (hold != null) {
            transfer = sagaExecutor.captureHoldAndComplete(hold, transfer, posted.journal(), stepLogs);
        } else {
            transfer.markCompleted(posted.journal().getId());
            transfer = transferRepository.saveAndFlush(transfer);
            sagaExecutor.recordSagaStep(stepLogs, transfer.getId(), "CAPTURE", "OK", "Completed via fraud review");
        }

        fraudCase.setStatus("RELEASED");
        fraudCase.setDecidedBy(staffRecord.id());
        fraudCase.setDecidedAt(Instant.now());
        if (StringUtils.hasText(note)) {
            fraudCase.setNote(note.trim());
        }
        FraudCase savedCase = fraudCaseRepository.saveAndFlush(fraudCase);

        return buildSingleResponse(savedCase, transfer, staffRecord.name());
    }

    @Transactional
    public AdminFraudCaseResponse rejectFraudCase(String rawCaseId, CurrentUser staff, String note) {
        long caseId = parseCaseId(rawCaseId);
        FraudCase fraudCase = fraudCaseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud case not found: " + rawCaseId));

        if (!"OPEN".equalsIgnoreCase(fraudCase.getStatus()) && !"ESCALATED".equalsIgnoreCase(fraudCase.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Fraud case is already " + fraudCase.getStatus().toLowerCase(Locale.ROOT));
        }

        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);
        Transfer transfer = transferRepository.findById(fraudCase.getTransferId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer not found for fraud case"));

        if (transfer.getHoldId() != null) {
            holdRepository.findById(transfer.getHoldId()).ifPresent(hold -> {
                if ("ACTIVE".equalsIgnoreCase(hold.getStatus())) {
                    hold.release();
                    holdRepository.saveAndFlush(hold);
                }
            });
        }

        String failReason = StringUtils.hasText(note) ? note.trim() : "Rejected by fraud review";
        transfer.setStatus("FAILED");
        transfer.setSagaStep("SCORE");
        transfer.setFailReason(failReason);
        Transfer savedTransfer = transferRepository.saveAndFlush(transfer);

        sagaExecutor.recordSagaStep(new ArrayList<>(1), savedTransfer.getId(), "SCORE", "FAILED",
                "Rejected by " + staffRecord.name() + ": hold released");

        fraudCase.setStatus("REJECTED");
        fraudCase.setDecidedBy(staffRecord.id());
        fraudCase.setDecidedAt(Instant.now());
        if (StringUtils.hasText(note)) {
            fraudCase.setNote(note.trim());
        }
        FraudCase savedCase = fraudCaseRepository.saveAndFlush(fraudCase);

        return buildSingleResponse(savedCase, savedTransfer, staffRecord.name());
    }

    @Transactional
    public AdminFraudCaseResponse escalateFraudCase(String rawCaseId, CurrentUser staff, String note) {
        long caseId = parseCaseId(rawCaseId);
        FraudCase fraudCase = fraudCaseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud case not found: " + rawCaseId));

        if (!"OPEN".equalsIgnoreCase(fraudCase.getStatus()) && !"ESCALATED".equalsIgnoreCase(fraudCase.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Fraud case is already " + fraudCase.getStatus().toLowerCase(Locale.ROOT));
        }

        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);
        Transfer transfer = transferRepository.findById(fraudCase.getTransferId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer not found for fraud case"));

        fraudCase.setStatus("ESCALATED");
        fraudCase.setAssigneeId(staffRecord.id());
        if (StringUtils.hasText(note)) {
            fraudCase.setNote(note.trim());
        }
        FraudCase savedCase = fraudCaseRepository.saveAndFlush(fraudCase);

        return buildSingleResponse(savedCase, transfer, staffRecord.name());
    }

    private AdminFraudCaseResponse buildSingleResponse(FraudCase fc, Transfer transfer, String decidedByName) {
        Map<String, Integer> thresholds = loadRiskThresholds();
        Map<Long, Account> accountsById = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        for (Account acct : accountRepository.findAllById(List.of(transfer.getFromAccountId(), transfer.getToAccountId()))) {
            accountsById.put(acct.getId(), acct);
            if ("USER".equalsIgnoreCase(acct.getOwnerType()) && acct.getOwnerId() != null) {
                userIds.add(acct.getOwnerId());
            }
        }
        Map<Long, AppUser> usersById = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (AppUser u : appUserRepository.findAllById(userIds)) {
                usersById.put(u.getId(), u);
            }
        }
        Map<Long, JournalEntry> journalsById = new HashMap<>();
        if (transfer.getJournalId() != null) {
            journalEntryRepository.findById(transfer.getJournalId())
                    .ifPresent(je -> journalsById.put(je.getId(), je));
        }

        Instant now = Instant.now();
        long avail = computeAvailableBalance(transfer.getFromAccountId(), now);
        Long avg30 = compute30DayAverage(transfer.getFromAccountId(), now.minus(30, ChronoUnit.DAYS));
        List<AdminFraudRuleHitResponse> hits = loadRuleHitsByCase(Set.of(fc.getId())).get(fc.getId());

        return toResponse(
                fc,
                transfer,
                accountsById,
                usersById,
                journalsById,
                hits,
                decidedByName,
                avail,
                avg30,
                thresholds.getOrDefault("REVIEW_THRESHOLD", DEFAULT_REVIEW_THRESHOLD),
                thresholds.getOrDefault("BLOCK_THRESHOLD", DEFAULT_BLOCK_THRESHOLD)
        );
    }

    private AdminFraudCaseResponse toResponse(
            FraudCase fc,
            Transfer transfer,
            Map<Long, Account> accountsById,
            Map<Long, AppUser> usersById,
            Map<Long, JournalEntry> journalsById,
            List<AdminFraudRuleHitResponse> dbHits,
            String decidedByName,
            long senderAvailPaise,
            Long sender30DayAvgPaise,
            int reviewThreshold,
            int blockThreshold
    ) {
        Account fromAcct = accountsById.get(transfer.getFromAccountId());
        Account toAcct = accountsById.get(transfer.getToAccountId());
        AppUser senderUser = fromAcct != null && fromAcct.getOwnerId() != null
                ? usersById.get(fromAcct.getOwnerId())
                : null;

        String senderName = senderUser != null && StringUtils.hasText(senderUser.getName())
                ? senderUser.getName()
                : (fromAcct != null ? fromAcct.getName() : "Account #" + transfer.getFromAccountId());
        String senderMobile = senderUser != null ? AdminStaffService.maskMobile(senderUser.getMobile()) : "—";
        String receiverName = toAcct != null && StringUtils.hasText(toAcct.getName())
                ? toAcct.getName()
                : "Account #" + transfer.getToAccountId();

        String txnId = transfer.getTransferNo() != null
                ? "TXN" + transfer.getTransferNo()
                : "TR-" + transfer.getId();

        JournalEntry journal = transfer.getJournalId() != null ? journalsById.get(transfer.getJournalId()) : null;
        String journalNumber = journal != null ? TransactionViewMapper.formatJournalCode(journal) : null;

        List<AdminFraudRuleHitResponse> ruleHits = (dbHits != null && !dbHits.isEmpty())
                ? dbHits
                : List.of(new AdminFraudRuleHitResponse(
                        "NEW_PAYEE_HIGH",
                        StringUtils.hasText(fc.getNote()) ? fc.getNote() : "Flagged by transfer risk scoring",
                        fc.getScore() != null ? fc.getScore() : 0
                ));

        return new AdminFraudCaseResponse(
                fc.getId(),
                "FC-" + fc.getId(),
                txnId,
                transfer.getType(),
                fc.getStatus(),
                fc.getScore() != null ? fc.getScore() : 0,
                fc.getNote(),
                senderName,
                senderMobile,
                receiverName,
                transfer.getAmount() != null ? transfer.getAmount() : 0L,
                sender30DayAvgPaise,
                senderAvailPaise,
                reviewThreshold,
                blockThreshold,
                ruleHits,
                decidedByName,
                fc.getDecidedAt(),
                journalNumber,
                fc.getCreatedAt()
        );
    }

    private long computeAvailableBalance(Long accountId, Instant now) {
        Long rawBalance = balanceSnapshotRepository.findBalanceByAccountId(accountId);
        long balance = rawBalance != null ? rawBalance : 0L;
        Long rawHeld = holdRepository.sumActiveHeldAmountByAccountId(accountId, now);
        long held = rawHeld != null ? rawHeld : 0L;
        return Math.max(0L, balance - held);
    }

    private Long compute30DayAverage(Long fromAccountId, Instant since) {
        return jdbcClient.sql("""
                SELECT ROUND(AVG(amount))::bigint
                FROM payledger.transfer
                WHERE from_account_id = :accountId
                  AND status = 'COMPLETED'
                  AND created_at >= :since
                """)
                .param("accountId", fromAccountId)
                .param("since", java.sql.Timestamp.from(since))
                .query(Long.class)
                .optional()
                .orElse(null);
    }

    private Map<String, Integer> loadRiskThresholds() {
        Map<String, Integer> map = new HashMap<>();
        jdbcClient.sql("SELECT key, value FROM payledger.risk_setting")
                .query((rs, rowNum) -> {
                    map.put(rs.getString("key"), rs.getInt("value"));
                    return null;
                })
                .list();
        return map;
    }

    private Map<Long, List<AdminFraudRuleHitResponse>> loadRuleHitsByCase(Set<Long> caseIds) {
        Map<Long, List<AdminFraudRuleHitResponse>> map = new HashMap<>();
        if (caseIds.isEmpty()) {
            return map;
        }
        jdbcClient.sql("""
                SELECT frh.case_id, fr.code, fr.description, frh.score
                FROM payledger.fraud_rule_hit frh
                JOIN payledger.fraud_rule fr ON fr.id = frh.rule_id
                WHERE frh.case_id IN (:caseIds)
                ORDER BY frh.score DESC, fr.code ASC
                """)
                .param("caseIds", caseIds)
                .query((rs, rowNum) -> {
                    long cid = rs.getLong("case_id");
                    map.computeIfAbsent(cid, k -> new ArrayList<>()).add(new AdminFraudRuleHitResponse(
                            rs.getString("code"),
                            rs.getString("description"),
                            rs.getInt("score")
                    ));
                    return null;
                })
                .list();
        return map;
    }

    private static long parseCaseId(String rawCaseId) {
        if (!StringUtils.hasText(rawCaseId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fraud case ID is required");
        }
        String cleaned = rawCaseId.trim().toUpperCase(Locale.ROOT);
        if (cleaned.startsWith("FC-")) {
            cleaned = cleaned.substring(3);
        }
        try {
            return Long.parseLong(cleaned);
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid fraud case ID: " + rawCaseId);
        }
    }
}
