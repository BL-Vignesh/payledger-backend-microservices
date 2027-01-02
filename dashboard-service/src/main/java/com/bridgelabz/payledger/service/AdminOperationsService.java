package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminDashboardResponse;
import com.bridgelabz.payledger.dto.AdminTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.PaymentIntent;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.FraudCaseRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.PaymentIntentRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Operations-portal read services for admin transactions and overview KPIs.
 */
@Service
public class AdminOperationsService {

    private static final int DEFAULT_SIZE = 200;
    private static final int MAX_SIZE = 500;

    private final TransferRepository transferRepository;
    private final PaymentIntentRepository paymentIntentRepository;
    private final AccountRepository accountRepository;
    private final HoldRepository holdRepository;
    private final FraudCaseRepository fraudCaseRepository;
    private final PostingRepository postingRepository;
    private final JdbcClient jdbcClient;

    public AdminOperationsService(
            TransferRepository transferRepository,
            PaymentIntentRepository paymentIntentRepository,
            AccountRepository accountRepository,
            HoldRepository holdRepository,
            FraudCaseRepository fraudCaseRepository,
            PostingRepository postingRepository,
            JdbcClient jdbcClient
    ) {
        this.transferRepository = transferRepository;
        this.paymentIntentRepository = paymentIntentRepository;
        this.accountRepository = accountRepository;
        this.holdRepository = holdRepository;
        this.fraudCaseRepository = fraudCaseRepository;
        this.postingRepository = postingRepository;
        this.jdbcClient = jdbcClient;
    }

    @Transactional(readOnly = true)
    public List<AdminTransactionResponse> getRecentTransactions(int size) {
        int clampedSize = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        PageRequest page = PageRequest.of(0, clampedSize);

        List<Transfer> transfers = transferRepository.findAllByOrderByCreatedAtDescIdDesc(page);
        List<PaymentIntent> paymentIntents = paymentIntentRepository.findAllByOrderByCreatedAtDescIdDesc(page);

        Map<Long, String> accountNames = loadAccountNames(transfers, paymentIntents);

        List<AdminTransactionResponse> combined = new ArrayList<>(transfers.size() + paymentIntents.size());
        for (Transfer transfer : transfers) {
            combined.add(toTransferRow(transfer, accountNames));
        }
        for (PaymentIntent intent : paymentIntents) {
            combined.add(toTopupRow(intent, accountNames));
        }

        combined.sort(Comparator.comparing(
                AdminTransactionResponse::createdAt,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        if (combined.size() > clampedSize) {
            return combined.subList(0, clampedSize);
        }
        return combined;
    }

    @Transactional(readOnly = true)
    public AdminDashboardResponse getDashboardSummary() {
        HoldRepository.ActiveHoldSummary holds = holdRepository.summarizeActiveHolds(Instant.now());
        long holdsCount = holds != null ? holds.getActiveCount() : 0L;
        long holdsAmountPaise = holds != null ? holds.getActiveAmountPaise() : 0L;
        long openFraudCasesCount = fraudCaseRepository.countByStatusIgnoreCase("OPEN");
        Long imbalance = postingRepository.computeLedgerImbalancePaise();

        long pendingKycCount = jdbcClient.sql("""
                SELECT COUNT(*) FROM payledger.kyc_submission
                WHERE upper(status) IN ('SUBMITTED', 'UNDER_REVIEW', 'RECOMMENDED')
                """)
                .query(Long.class)
                .single();

        long openReconExceptionsCount = jdbcClient.sql("""
                SELECT COUNT(*) FROM payledger.recon_exception
                WHERE upper(status) = 'OPEN'
                """)
                .query(Long.class)
                .single();

        long pendingAdjustmentsCount = jdbcClient.sql("""
                SELECT COUNT(*) FROM payledger.adjustment
                WHERE upper(status) = 'PENDING'
                """)
                .query(Long.class)
                .single();

        return new AdminDashboardResponse(
                holdsCount,
                holdsAmountPaise,
                openFraudCasesCount,
                imbalance != null ? imbalance : 0L,
                pendingKycCount,
                openReconExceptionsCount,
                pendingAdjustmentsCount
        );
    }

    private Map<Long, String> loadAccountNames(List<Transfer> transfers, List<PaymentIntent> paymentIntents) {
        Set<Long> accountIds = new HashSet<>();
        for (Transfer t : transfers) {
            if (t.getFromAccountId() != null) {
                accountIds.add(t.getFromAccountId());
            }
            if (t.getToAccountId() != null) {
                accountIds.add(t.getToAccountId());
            }
        }
        for (PaymentIntent p : paymentIntents) {
            if (p.getWalletAccountId() != null) {
                accountIds.add(p.getWalletAccountId());
            }
        }
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (Account account : accountRepository.findAllById(accountIds)) {
            names.put(account.getId(), account.getName());
        }
        return names;
    }

    private AdminTransactionResponse toTransferRow(Transfer transfer, Map<Long, String> accountNames) {
        String txnId = transfer.getTransferNo() != null
                ? "TXN" + transfer.getTransferNo()
                : "TXN-" + transfer.getId();
        return new AdminTransactionResponse(
                txnId,
                transfer.getCreatedAt(),
                transfer.getType(),
                accountNames.getOrDefault(transfer.getFromAccountId(), "Account #" + transfer.getFromAccountId()),
                accountNames.getOrDefault(transfer.getToAccountId(), "Account #" + transfer.getToAccountId()),
                transfer.getAmount() != null ? transfer.getAmount() : 0L,
                transfer.getStatus(),
                transfer.getFailReason(),
                transfer.getJournalId() != null ? String.valueOf(transfer.getJournalId()) : null
        );
    }

    private AdminTransactionResponse toTopupRow(PaymentIntent intent, Map<Long, String> accountNames) {
        String status = switch (intent.getStatus() != null ? intent.getStatus().toUpperCase() : "") {
            case "CAPTURED", "SUCCEEDED" -> "COMPLETED";
            case "CREATED", "AUTHORIZED" -> "INITIATED";
            default -> intent.getStatus();
        };
        return new AdminTransactionResponse(
                "PAY-" + intent.getId(),
                intent.getCreatedAt(),
                "TOPUP",
                intent.getGateway() != null ? intent.getGateway() : "Gateway",
                accountNames.getOrDefault(intent.getWalletAccountId(), "Account #" + intent.getWalletAccountId()),
                intent.getAmount() != null ? intent.getAmount() : 0L,
                status,
                intent.getFailureReason(),
                intent.getJournalId() != null ? String.valueOf(intent.getJournalId()) : null
        );
    }
}
