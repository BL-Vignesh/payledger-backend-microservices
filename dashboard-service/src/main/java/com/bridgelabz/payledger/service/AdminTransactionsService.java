package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminTransactionsResponse;
import com.bridgelabz.payledger.dto.AdminTransactionsResponse.AdminTransactionDetailResponse;
import com.bridgelabz.payledger.dto.AdminTransactionsResponse.AdminTransactionItemResponse;
import com.bridgelabz.payledger.dto.AdminTransactionsResponse.AdminTransactionStepResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.PaymentIntent;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PaymentIntentRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only query service aggregating platform-wide transfers, gateway payment intents,
 * and standalone ledger journals for the operations console.
 */
@Service
public class AdminTransactionsService {

    private static final int FETCH_WINDOW = 500;
    private static final int MAX_PAGE_SIZE = 500;
    private static final Set<String> SUPPORTED_STANDALONE_TYPES =
            Set.of("TOPUP", "REFUND", "SETTLEMENT");

    private final TransferRepository transferRepository;
    private final PaymentIntentRepository paymentIntentRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;
    private final AccountRepository accountRepository;
    private final SagaStepLogRepository sagaStepLogRepository;

    public AdminTransactionsService(
            TransferRepository transferRepository,
            PaymentIntentRepository paymentIntentRepository,
            JournalEntryRepository journalEntryRepository,
            PostingRepository postingRepository,
            AccountRepository accountRepository,
            SagaStepLogRepository sagaStepLogRepository
    ) {
        this.transferRepository = transferRepository;
        this.paymentIntentRepository = paymentIntentRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
        this.accountRepository = accountRepository;
        this.sagaStepLogRepository = sagaStepLogRepository;
    }

    @Transactional(readOnly = true)
    public AdminTransactionsResponse listTransactions(
            int page,
            int size,
            String search,
            String typeFilter,
            String statusFilter
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        List<Transfer> transfers = transferRepository.findAll(
                PageRequest.of(0, FETCH_WINDOW, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
        ).getContent();

        List<PaymentIntent> paymentIntents = paymentIntentRepository.findAll(
                PageRequest.of(0, FETCH_WINDOW, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
        ).getContent();

        List<JournalEntry> recentJournals = journalEntryRepository.findAll(
                PageRequest.of(0, FETCH_WINDOW, Sort.by(Sort.Order.desc("postedAt"), Sort.Order.desc("id")))
        ).getContent();

        Set<Long> referencedJournalIds = new HashSet<>();
        Set<Long> linkedJournalIds = new HashSet<>();
        Set<Long> accountIds = new HashSet<>();

        for (Transfer t : transfers) {
            accountIds.add(t.getFromAccountId());
            accountIds.add(t.getToAccountId());
            if (t.getJournalId() != null) {
                referencedJournalIds.add(t.getJournalId());
                linkedJournalIds.add(t.getJournalId());
            }
        }
        for (PaymentIntent pi : paymentIntents) {
            accountIds.add(pi.getWalletAccountId());
            if (pi.getJournalId() != null) {
                referencedJournalIds.add(pi.getJournalId());
                linkedJournalIds.add(pi.getJournalId());
            }
        }

        List<JournalEntry> standaloneJournals = new ArrayList<>();
        Set<Long> standaloneJournalIds = new HashSet<>();
        for (JournalEntry je : recentJournals) {
            if (!referencedJournalIds.contains(je.getId()) && SUPPORTED_STANDALONE_TYPES.contains(je.getType())) {
                standaloneJournals.add(je);
                standaloneJournalIds.add(je.getId());
            }
        }

        Map<Long, List<Posting>> postingsByJournal = new HashMap<>();
        if (!standaloneJournalIds.isEmpty()) {
            for (Posting p : postingRepository.findByJournalIdInOrderByIdAsc(standaloneJournalIds)) {
                postingsByJournal.computeIfAbsent(p.getJournalId(), k -> new ArrayList<>()).add(p);
                accountIds.add(p.getAccountId());
            }
        }

        Map<Long, JournalEntry> journalsById = new HashMap<>();
        if (!linkedJournalIds.isEmpty()) {
            for (JournalEntry je : journalEntryRepository.findAllById(linkedJournalIds)) {
                journalsById.put(je.getId(), je);
            }
        }

        Map<Long, Account> accountsById = new HashMap<>();
        if (!accountIds.isEmpty()) {
            for (Account acct : accountRepository.findAllById(accountIds)) {
                accountsById.put(acct.getId(), acct);
            }
        }

        List<AdminTransactionItemResponse> items = new ArrayList<>(
                transfers.size() + paymentIntents.size() + standaloneJournals.size()
        );

        for (Transfer t : transfers) {
            items.add(mapTransfer(t, accountsById, journalsById));
        }
        for (PaymentIntent pi : paymentIntents) {
            items.add(mapPaymentIntent(pi, accountsById, journalsById));
        }
        for (JournalEntry je : standaloneJournals) {
            items.add(mapStandaloneJournal(je, postingsByJournal.getOrDefault(je.getId(), List.of()), accountsById));
        }

        items.sort(Comparator.comparing(AdminTransactionItemResponse::createdAt,
                Comparator.nullsLast(Comparator.reverseOrder())));

        String normalizedType = normalizeTypeFilter(typeFilter);
        String normalizedStatus = normalizeStatusFilter(statusFilter);
        String normalizedQuery = StringUtils.hasText(search) ? search.trim().toLowerCase(Locale.ROOT) : "";

        List<AdminTransactionItemResponse> filtered = items.stream()
                .filter(item -> normalizedType.isEmpty() || normalizedType.equals(item.type()))
                .filter(item -> normalizedStatus.isEmpty() || normalizedStatus.equals(item.status()))
                .filter(item -> matchesSearch(item, normalizedQuery))
                .toList();

        long totalElements = filtered.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = Math.min(safePage * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        return new AdminTransactionsResponse(
                filtered.subList(fromIndex, toIndex),
                safePage,
                safeSize,
                totalElements,
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public AdminTransactionDetailResponse getTransactionDetail(String rawId) {
        if (!StringUtils.hasText(rawId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transaction ID is required");
        }
        String trimmed = rawId.trim().toUpperCase(Locale.ROOT);

        Transfer transfer = null;
        if (trimmed.startsWith("TXN") && !trimmed.startsWith("TXN-")) {
            Long txnNo = parseLongOrNull(trimmed.substring(3));
            if (txnNo != null) {
                transfer = transferRepository.findByTransferNo(txnNo).orElse(null);
            }
        } else if (trimmed.startsWith("TR-")) {
            Long trId = parseLongOrNull(trimmed.substring(3));
            if (trId != null) {
                transfer = transferRepository.findById(trId).orElse(null);
            }
        }

        if (transfer != null) {
            return buildTransferDetail(transfer);
        }

        if (trimmed.startsWith("PI-")) {
            Long piId = parseLongOrNull(trimmed.substring(3));
            if (piId != null) {
                PaymentIntent pi = paymentIntentRepository.findById(piId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found: " + rawId));
                return buildPaymentIntentDetail(pi);
            }
        }

        if (trimmed.startsWith("TXN-")) {
            Long jeId = parseLongOrNull(trimmed.substring(4));
            if (jeId != null) {
                JournalEntry je = journalEntryRepository.findById(jeId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found: " + rawId));
                return buildJournalDetail(je);
            }
        }

        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found: " + rawId);
    }

    private AdminTransactionDetailResponse buildTransferDetail(Transfer t) {
        Map<Long, Account> accounts = new HashMap<>();
        accountRepository.findAllById(List.of(t.getFromAccountId(), t.getToAccountId()))
                .forEach(a -> accounts.put(a.getId(), a));
        String journalCode = t.getJournalId() != null
                ? journalEntryRepository.findById(t.getJournalId()).map(TransactionViewMapper::formatJournalCode).orElse(null)
                : null;
        List<AdminTransactionStepResponse> steps = sagaStepLogRepository.findByTransferIdOrderByIdAsc(t.getId()).stream()
                .map(s -> new AdminTransactionStepResponse(s.getStep(), s.getOutcome(), s.getDetail(), s.getAt()))
                .toList();
        String txId = t.getTransferNo() != null ? "TXN" + t.getTransferNo() : "TR-" + t.getId();
        return new AdminTransactionDetailResponse(
                txId,
                t.getType(),
                t.getStatus(),
                resolveAccountName(accounts, t.getFromAccountId()),
                resolveAccountName(accounts, t.getToAccountId()),
                t.getAmount() != null ? t.getAmount() : 0L,
                t.getFee() != null ? t.getFee() : 0L,
                "INR",
                t.getNote(),
                t.getIdempotencyKey() != null ? t.getIdempotencyKey().toString() : null,
                null,
                t.getFraudScore(),
                t.getFailReason(),
                journalCode,
                t.getCreatedAt(),
                steps
        );
    }

    private AdminTransactionDetailResponse buildPaymentIntentDetail(PaymentIntent pi) {
        Account wallet = accountRepository.findById(pi.getWalletAccountId()).orElse(null);
        String toName = wallet != null && StringUtils.hasText(wallet.getName()) ? wallet.getName() : "Wallet #" + pi.getWalletAccountId();
        JournalEntry je = pi.getJournalId() != null ? journalEntryRepository.findById(pi.getJournalId()).orElse(null) : null;
        String journalCode = je != null ? TransactionViewMapper.formatJournalCode(je) : null;
        String txId = je != null ? "TXN-" + je.getId() : "PI-" + pi.getId();
        return new AdminTransactionDetailResponse(
                txId,
                "TOPUP",
                mapPaymentIntentStatus(pi.getStatus()),
                "Gateway",
                toName,
                pi.getAmount() != null ? pi.getAmount() : 0L,
                0L,
                pi.getCurrency() != null ? pi.getCurrency().trim() : "INR",
                null,
                pi.getIdempotencyKey() != null ? pi.getIdempotencyKey().toString() : null,
                pi.getGatewayPaymentId(),
                null,
                pi.getFailureReason(),
                journalCode,
                pi.getCreatedAt(),
                List.of()
        );
    }

    private AdminTransactionDetailResponse buildJournalDetail(JournalEntry je) {
        List<Posting> postings = postingRepository.findByJournalIdOrderByIdAsc(je.getId());
        Set<Long> acctIds = new HashSet<>();
        postings.forEach(p -> acctIds.add(p.getAccountId()));
        Map<Long, Account> accounts = new HashMap<>();
        accountRepository.findAllById(acctIds).forEach(a -> accounts.put(a.getId(), a));
        AdminTransactionItemResponse mapped = mapStandaloneJournal(je, postings, accounts);
        return new AdminTransactionDetailResponse(
                mapped.id(),
                mapped.type(),
                mapped.status(),
                mapped.fromName(),
                mapped.toName(),
                mapped.amountPaise(),
                mapped.feePaise(),
                mapped.currency(),
                je.getMemo(),
                null,
                null,
                null,
                mapped.failureReason(),
                mapped.journalNumber(),
                mapped.createdAt(),
                List.of()
        );
    }

    private static Long parseLongOrNull(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private AdminTransactionItemResponse mapTransfer(
            Transfer t,
            Map<Long, Account> accountsById,
            Map<Long, JournalEntry> journalsById
    ) {
        String txId = t.getTransferNo() != null ? "TXN" + t.getTransferNo() : "TR-" + t.getId();
        String fromName = resolveAccountName(accountsById, t.getFromAccountId());
        String toName = resolveAccountName(accountsById, t.getToAccountId());
        JournalEntry journal = t.getJournalId() != null ? journalsById.get(t.getJournalId()) : null;
        String journalCode = journal != null ? TransactionViewMapper.formatJournalCode(journal) : null;

        return new AdminTransactionItemResponse(
                txId,
                t.getType(),
                t.getStatus(),
                fromName,
                toName,
                t.getAmount() != null ? t.getAmount() : 0L,
                t.getFee() != null ? t.getFee() : 0L,
                "INR",
                journalCode,
                t.getFailReason(),
                t.getCreatedAt()
        );
    }

    private AdminTransactionItemResponse mapPaymentIntent(
            PaymentIntent pi,
            Map<Long, Account> accountsById,
            Map<Long, JournalEntry> journalsById
    ) {
        String toName = resolveAccountName(accountsById, pi.getWalletAccountId());
        JournalEntry journal = pi.getJournalId() != null ? journalsById.get(pi.getJournalId()) : null;
        String journalCode = journal != null ? TransactionViewMapper.formatJournalCode(journal) : null;
        String txId = journal != null ? "TXN-" + journal.getId() : "PI-" + pi.getId();

        return new AdminTransactionItemResponse(
                txId,
                "TOPUP",
                mapPaymentIntentStatus(pi.getStatus()),
                "Gateway",
                toName,
                pi.getAmount() != null ? pi.getAmount() : 0L,
                0L,
                pi.getCurrency() != null ? pi.getCurrency().trim() : "INR",
                journalCode,
                pi.getFailureReason(),
                pi.getCreatedAt()
        );
    }

    private AdminTransactionItemResponse mapStandaloneJournal(
            JournalEntry je,
            List<Posting> postings,
            Map<Long, Account> accountsById
    ) {
        String fromName = "TOPUP".equals(je.getType()) ? "Gateway" : "System";
        String toName = je.getReferenceId();
        long amountPaise = 0L;

        for (Posting p : postings) {
            if ("DEBIT".equals(p.getDirection())) {
                if (!"TOPUP".equals(je.getType())) {
                    fromName = resolveAccountName(accountsById, p.getAccountId());
                }
                amountPaise = Math.max(amountPaise, p.getAmount() != null ? p.getAmount() : 0L);
            } else if ("CREDIT".equals(p.getDirection())) {
                toName = resolveAccountName(accountsById, p.getAccountId());
                amountPaise = Math.max(amountPaise, p.getAmount() != null ? p.getAmount() : 0L);
            }
        }

        return new AdminTransactionItemResponse(
                "TXN-" + je.getId(),
                je.getType(),
                "COMPLETED",
                fromName,
                toName,
                amountPaise,
                0L,
                "INR",
                TransactionViewMapper.formatJournalCode(je),
                null,
                je.getPostedAt()
        );
    }

    private static String resolveAccountName(Map<Long, Account> accountsById, Long accountId) {
        if (accountId == null) {
            return "—";
        }
        Account account = accountsById.get(accountId);
        return account != null && StringUtils.hasText(account.getName())
                ? account.getName()
                : "Wallet #" + accountId;
    }

    private static String mapPaymentIntentStatus(String rawStatus) {
        if (!StringUtils.hasText(rawStatus)) {
            return "INITIATED";
        }
        String upper = rawStatus.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "CAPTURED", "PAID", "COMPLETED", "SUCCESS" -> "COMPLETED";
            case "FAILED", "ERROR" -> "FAILED";
            default -> "INITIATED";
        };
    }

    private static String normalizeTypeFilter(String rawType) {
        if (!StringUtils.hasText(rawType)) {
            return "";
        }
        String upper = rawType.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "TOP-UP", "TOP_UP", "TOPUP" -> "TOPUP";
            case "P2P", "P2P_TRANSFER" -> "P2P";
            case "MERCHANT", "MERCHANT_PAYMENT" -> "MERCHANT";
            case "REFUND", "MERCHANT_REFUND" -> "REFUND";
            case "SETTLEMENT", "GATEWAY_SETTLEMENT" -> "SETTLEMENT";
            default -> upper;
        };
    }

    private static String normalizeStatusFilter(String rawStatus) {
        if (!StringUtils.hasText(rawStatus)) {
            return "";
        }
        String upper = rawStatus.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "COMPLETED", "SUCCESS" -> "COMPLETED";
            case "FAILED", "ERROR" -> "FAILED";
            case "UNDER REVIEW", "UNDER_REVIEW" -> "UNDER_REVIEW";
            case "HELD", "ON_HOLD" -> "HELD";
            case "INITIATED", "PENDING" -> "INITIATED";
            case "REVERSED" -> "REVERSED";
            default -> upper;
        };
    }

    private static boolean matchesSearch(AdminTransactionItemResponse item, String query) {
        if (query.isEmpty()) {
            return true;
        }
        return containsIgnoreCase(item.id(), query)
                || containsIgnoreCase(item.journalNumber(), query)
                || containsIgnoreCase(item.fromName(), query)
                || containsIgnoreCase(item.toName(), query)
                || containsIgnoreCase(item.type(), query)
                || containsIgnoreCase(item.status(), query);
    }

    private static boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }
}
