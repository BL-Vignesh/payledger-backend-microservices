package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminUserDtos.AdminUserSummaryResponse;
import com.bridgelabz.payledger.dto.AdminUserDtos.DisableUserRequest;
import com.bridgelabz.payledger.dto.AdminUserDtos.UserStatusResponse;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.repository.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Operations Admin user lookup and Keycloak-synchronized account lifecycle management.
 */
@Service
public class AdminUserService {

    private final AppUserRepository appUserRepository;
    private final KeycloakAdminService keycloakAdminService;

    public AdminUserService(
            AppUserRepository appUserRepository,
            KeycloakAdminService keycloakAdminService
    ) {
        this.appUserRepository = appUserRepository;
        this.keycloakAdminService = keycloakAdminService;
    }

    @Transactional(readOnly = true)
    public List<AdminUserSummaryResponse> listUsers(String search) {
        String q = StringUtils.hasText(search) ? search.trim().toLowerCase(Locale.ROOT) : "";
        return appUserRepository.findAll().stream()
                .filter(u -> "CUSTOMER".equalsIgnoreCase(u.getRole()) || "MERCHANT".equalsIgnoreCase(u.getRole()))
                .filter(u -> q.isEmpty() || matches(u, q))
                .sorted((a, b) -> Long.compare(a.getId(), b.getId()))
                .map(u -> new AdminUserSummaryResponse(
                        u.getId(),
                        u.getKeycloakUserId(),
                        u.getUsername(),
                        u.getName(),
                        maskMobile(u.getMobile()),
                        u.getTierCode(),
                        u.getKycStatus(),
                        u.getStatus(),
                        u.getRole()
                ))
                .toList();
    }

    @Transactional
    public UserStatusResponse disableUser(String rawIdentifier, DisableUserRequest request) {
        if (!StringUtils.hasText(rawIdentifier)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User identifier is required");
        }
        String identifier = rawIdentifier.trim();
        AppUser user = resolveUser(identifier)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + identifier));

        String targetStatus = request != null && StringUtils.hasText(request.status())
                ? request.status().trim().toUpperCase(Locale.ROOT)
                : "FROZEN";
        if (!"FROZEN".equals(targetStatus) && !"CLOSED".equals(targetStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status must be FROZEN or CLOSED");
        }

        user.setStatus(targetStatus);
        AppUser saved = appUserRepository.saveAndFlush(user);

        if (StringUtils.hasText(saved.getKeycloakUserId())) {
            keycloakAdminService.setUserEnabled(saved.getRealmName(), saved.getKeycloakUserId(), false);
        }

        return new UserStatusResponse(
                saved.getId(),
                saved.getKeycloakUserId(),
                StringUtils.hasText(saved.getUsername()) ? saved.getUsername() : saved.getName(),
                saved.getRealmName(),
                saved.getRole(),
                saved.getStatus(),
                false,
                saved.getUpdatedAt() != null ? saved.getUpdatedAt() : Instant.now(),
                "User " + saved.getName() + " marked " + targetStatus + " in PostgreSQL and disabled in Keycloak."
        );
    }

    private Optional<AppUser> resolveUser(String identifier) {
        try {
            long id = Long.parseLong(identifier);
            return appUserRepository.findById(id);
        } catch (NumberFormatException ignored) {
            return appUserRepository.findByKeycloakUserId(identifier)
                    .or(() -> appUserRepository.findByUsernameIgnoreCase(identifier));
        }
    }

    private static boolean matches(AppUser u, String q) {
        return contains(u.getName(), q)
                || contains(u.getMobile(), q)
                || contains(u.getUsername(), q)
                || String.valueOf(u.getId()).equals(q);
    }

    private static boolean contains(String val, String q) {
        return val != null && val.toLowerCase(Locale.ROOT).contains(q);
    }

    private static String maskMobile(String mobile) {
        if (!StringUtils.hasText(mobile) || mobile.length() < 5) {
            return "—";
        }
        return mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3);
    }
}
