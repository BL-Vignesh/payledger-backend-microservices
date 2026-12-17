package com.bridgelabz.payledger.events;

import java.time.Instant;

public record KycApprovedEvent(
        Long userId,
        String keycloakSub,
        String tierCode,
        String kycStatus,
        Long submissionId,
        Instant decidedAt
) {
}
