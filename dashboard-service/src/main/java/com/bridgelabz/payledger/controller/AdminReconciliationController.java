package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminReconciliationDtos.AdminReconciliationResponse;
import com.bridgelabz.payledger.dto.AdminReconciliationDtos.ResolveReconExceptionRequest;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AdminReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 * Operations Gateway Reconciliation endpoints ({@code /api/v1/admin/reconciliation/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/reconciliation")
@Tag(name = "Admin Reconciliation", description = "Settlement matching runs and exception resolution")
@SecurityRequirement(name = "bearerAuth")
public class AdminReconciliationController {

    private final AdminReconciliationService reconciliationService;
    private final KeycloakSecurityProperties securityProperties;

    public AdminReconciliationController(
            AdminReconciliationService reconciliationService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.reconciliationService = reconciliationService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "Get latest reconciliation run, settlement lines, and exceptions")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping
    public ResponseEntity<AdminReconciliationResponse> getOverview() {
        return ResponseEntity.ok(reconciliationService.getOverview(null));
    }

    @Operation(summary = "Run gateway settlement reconciliation and store results in PostgreSQL")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/run")
    public ResponseEntity<AdminReconciliationResponse> runReconciliation(Authentication authentication) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(reconciliationService.runReconciliation(staff));
    }

    @Operation(summary = "Resolve a reconciliation exception with a note")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/exceptions/{exceptionId}/resolve")
    public ResponseEntity<AdminReconciliationResponse> resolveException(
            @Parameter(description = "Numeric exception ID", example = "1")
            @PathVariable long exceptionId,
            @RequestBody(required = false) ResolveReconExceptionRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(reconciliationService.resolveException(exceptionId, staff, note));
    }

    @Operation(summary = "Create a maker-checked credit adjustment for a Missing in ledger exception")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PostMapping("/exceptions/{exceptionId}/credit-adjustment")
    public ResponseEntity<AdminReconciliationResponse> creditAdjustmentFromException(
            @Parameter(description = "Numeric exception ID", example = "1")
            @PathVariable long exceptionId,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(reconciliationService.createAdjustmentFromException(exceptionId, staff));
    }
}
