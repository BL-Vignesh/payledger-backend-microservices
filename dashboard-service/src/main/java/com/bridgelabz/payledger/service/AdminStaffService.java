package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Shared staff identity resolution and display formatting helpers across
 * Operations Admin services.
 */
@Service
public class AdminStaffService {

    private final JdbcClient jdbcClient;

    public AdminStaffService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Resolves an existing {@code payledger.staff_user} row or provisions one for
     * the authenticated Keycloak staff principal so audit/decision foreign keys are satisfied.
     */
    public StaffRecord ensureStaffUser(CurrentUser staff) {
        String email = StringUtils.hasText(staff.email())
                ? staff.email().trim().toLowerCase()
                : (StringUtils.hasText(staff.username())
                        ? staff.username().trim().toLowerCase() + "@payledger.local"
                        : "admin@payledger.local");
        String displayName = StringUtils.hasText(staff.username()) ? staff.username().trim() : "Platform Admin";
        UUID keycloakUuid = parseUuidOrDeterministic(staff.subject(), email);

        Optional<StaffRecord> existing = jdbcClient.sql("""
                SELECT id, name
                FROM payledger.staff_user
                WHERE keycloak_id = :keycloakId OR lower(email) = lower(:email)
                LIMIT 1
                """)
                .param("keycloakId", keycloakUuid)
                .param("email", email)
                .query((rs, rowNum) -> new StaffRecord(rs.getLong("id"), rs.getString("name")))
                .optional();

        if (existing.isPresent()) {
            return existing.get();
        }

        long id = jdbcClient.sql("""
                INSERT INTO payledger.staff_user (keycloak_id, name, email, role)
                VALUES (:keycloakId, :name, :email, 'PLATFORM_ADMIN')
                RETURNING id
                """)
                .param("keycloakId", keycloakUuid)
                .param("name", displayName)
                .param("email", email)
                .query(Long.class)
                .single();
        return new StaffRecord(id, displayName);
    }

    public Map<Long, String> loadStaffNames(Collection<Long> staffIds) {
        Map<Long, String> names = new HashMap<>();
        if (staffIds == null || staffIds.isEmpty()) {
            return names;
        }
        jdbcClient.sql("SELECT id, name FROM payledger.staff_user WHERE id IN (:ids)")
                .param("ids", staffIds)
                .query((rs, rowNum) -> {
                    names.put(rs.getLong("id"), rs.getString("name"));
                    return null;
                })
                .list();
        return names;
    }

    public static String maskMobile(String mobile) {
        if (!StringUtils.hasText(mobile) || mobile.length() < 5) {
            return "—";
        }
        return mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3);
    }

    private static UUID parseUuidOrDeterministic(String subject, String fallback) {
        if (StringUtils.hasText(subject)) {
            try {
                return UUID.fromString(subject.trim());
            } catch (IllegalArgumentException ignored) {
                // Fall back to deterministic UUID below.
            }
        }
        return UUID.nameUUIDFromBytes(fallback.getBytes(StandardCharsets.UTF_8));
    }

    public record StaffRecord(long id, String name) {
    }
}
