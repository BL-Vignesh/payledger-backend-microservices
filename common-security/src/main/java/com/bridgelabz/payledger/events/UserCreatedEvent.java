package com.bridgelabz.payledger.events;

import java.time.Instant;

public record UserCreatedEvent(
        Long userId,
        String keycloakSub,
        String username,
        String email,
        String mobile,
        String fullName,
        String role,
        String tierCode,
        Instant createdAt
) {
}
