package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.AdminAdjustmentItemResponse;
import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.AdminAdjustmentsListResponse;
import com.bridgelabz.payledger.dto.AdminAdjustmentsDtos.CreateAdjustmentRequest;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AdminAdjustmentsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations Manual Adjustments endpoints ({@code /api/v1/admin/adjustments/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/adjustments")
@Tag(name = "Admin Adjustments", description = "Maker-checker manual ledger adjustments")
@SecurityRequirement(name = "bearerAuth")
public class AdminAdjustmentsController {

    private final AdminAdjustmentsService adjustmentsService;
    private final KeycloakSecurityProperties securityProperties;

    public AdminAdjustmentsController(
            AdminAdjustmentsService adjustmentsService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.adjustmentsService = adjustmentsService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "List manual adjustments and eligible wallet accounts")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping
    public ResponseEntity<AdminAdjustmentsListResponse> listAdjustments(Authentication authentication) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adjustmentsService.listAdjustments(staff));
    }

    @Operation(summary = "Raise a maker-checked manual adjustment (PENDING)")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping
    public ResponseEntity<AdminAdjustmentItemResponse> createAdjustment(
            @Valid @RequestBody CreateAdjustmentRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adjustmentsService.createAdjustment(request, staff));
    }

    @Operation(summary = "Approve a pending manual adjustment as checker and post journal")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/{adjustmentId}/approve")
    public ResponseEntity<AdminAdjustmentItemResponse> approveAdjustment(
            @Parameter(description = "Numeric adjustment ID", example = "1")
            @PathVariable long adjustmentId,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adjustmentsService.approveAdjustment(adjustmentId, staff));
    }

    @Operation(summary = "Reject a pending manual adjustment as checker")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/{adjustmentId}/reject")
    public ResponseEntity<AdminAdjustmentItemResponse> rejectAdjustment(
            @Parameter(description = "Numeric adjustment ID", example = "1")
            @PathVariable long adjustmentId,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adjustmentsService.rejectAdjustment(adjustmentId, staff));
    }
}
