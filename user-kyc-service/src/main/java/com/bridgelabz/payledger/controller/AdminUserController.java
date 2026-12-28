package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminUserDtos.AdminUserSummaryResponse;
import com.bridgelabz.payledger.dto.AdminUserDtos.DisableUserRequest;
import com.bridgelabz.payledger.dto.AdminUserDtos.UserStatusResponse;
import com.bridgelabz.payledger.service.AdminUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Operations Admin user lookup and account disable endpoints ({@code /api/v1/admin/users/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@Tag(name = "Admin Users", description = "Platform admin customer lookup and lifecycle controls")
@SecurityRequirement(name = "bearerAuth")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @Operation(summary = "List or search customer and merchant users")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping
    public ResponseEntity<List<AdminUserSummaryResponse>> listUsers(
            @RequestParam(required = false) String q
    ) {
        return ResponseEntity.ok(adminUserService.listUsers(q));
    }

    @Operation(summary = "Freeze or close a user account in PostgreSQL and disable it in Keycloak")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/{id}/disable")
    public ResponseEntity<UserStatusResponse> disableUser(
            @PathVariable String id,
            @RequestBody(required = false) DisableUserRequest request
    ) {
        return ResponseEntity.ok(adminUserService.disableUser(id, request));
    }
}
