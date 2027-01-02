package com.bridgelabz.payledger.dto;

import java.time.Instant;
import java.util.List;

/**
 * DTOs for the Operations Fraud Review APIs ({@code /api/v1/admin/fraud-cases/**}).
 */
public final class AdminFraudDtos {

    private AdminFraudDtos() {
    }

    public record AdminFraudRuleHitResponse(
            String code,
            String description,
            int weight
    ) {
    }

    public record AdminFraudCaseResponse(
            long caseId,
            String id,
            String transferId,
            String transferType,
            String status,
            int score,
            String note,
            String senderName,
            String senderMobile,
            String receiverName,
            long amountPaise,
            Long sender30DayAvgPaise,
            long senderAvailableBalancePaise,
            int reviewThreshold,
            int blockThreshold,
            List<AdminFraudRuleHitResponse> ruleHits,
            String decidedByName,
            Instant decidedAt,
            String journalNumber,
            Instant createdAt
    ) {
    }

    public record AdminFraudDecisionRequest(
            String note
    ) {
    }
}
