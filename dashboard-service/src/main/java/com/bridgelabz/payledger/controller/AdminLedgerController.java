package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminLedgerDtos.AdminLedgerOverviewResponse;
import com.bridgelabz.payledger.service.AdminLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations Ledger and Trial Balance endpoint ({@code /api/v1/admin/ledger}).
 */
@RestController
@RequestMapping("/api/v1/admin/ledger")
@Tag(name = "Admin Ledger", description = "Trial balance and journal summary queries")
@SecurityRequirement(name = "bearerAuth")
public class AdminLedgerController {

    private final AdminLedgerService adminLedgerService;

    public AdminLedgerController(AdminLedgerService adminLedgerService) {
        this.adminLedgerService = adminLedgerService;
    }

    @Operation(
            summary = "Get trial balance and ledger health summary",
            description = "Returns per-account debits/credits from v_trial_balance, global imbalance, and latest immutable journals."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Ledger overview returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks PLATFORM_ADMIN role", content = @Content)
    })
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping
    public ResponseEntity<AdminLedgerOverviewResponse> getLedgerOverview() {
        return ResponseEntity.ok(adminLedgerService.getLedgerOverview());
    }
}
