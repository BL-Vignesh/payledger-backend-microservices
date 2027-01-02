package com.bridgelabz.payledger.dto;

import java.time.Instant;

/**
 * DTOs for Admin User directory & lifecycle endpoints ({@code /api/v1/admin/users/**}).
 */
public final class AdminUserDtos {

    private AdminUserDtos() {
    }

    public record AdminUserSummaryResponse(
            long id,
            String keycloakUserId,
            String username,
            String name,
            String maskedMobile,
            String tierCode,
            String kycStatus,
            String status,
            String role
    ) {
    }

    public record DisableUserRequest(String status) {
    }

    public record UserStatusResponse(
            long id,
            String keycloakUserId,
            String username,
            String realm,
            String role,
            String status,
            boolean keycloakEnabled,
            Instant updatedAt,
            String message
    ) {
    }
}
