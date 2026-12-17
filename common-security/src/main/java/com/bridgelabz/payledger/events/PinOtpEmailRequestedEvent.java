package com.bridgelabz.payledger.events;

import java.time.Instant;

public record PinOtpEmailRequestedEvent(
        Long userId,
        String recipientEmail,
        String recipientName,
        String otpCode,
        String purpose,
        int expiryMinutes,
        Instant requestedAt
) {
}
