package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminTransactionsResponse;
import com.bridgelabz.payledger.dto.AdminTransactionsResponse.AdminTransactionDetailResponse;
import com.bridgelabz.payledger.service.AdminTransactionsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations/Admin transactions query endpoints ({@code /api/v1/admin/transactions/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/transactions")
@Tag(name = "Admin Transactions", description = "Platform-wide operations transaction queries")
@SecurityRequirement(name = "bearerAuth")
public class AdminTransactionsController {

    private final AdminTransactionsService adminTransactionsService;

    public AdminTransactionsController(AdminTransactionsService adminTransactionsService) {
        this.adminTransactionsService = adminTransactionsService;
    }

    @Operation(
            summary = "List platform transactions for operations console",
            description = "Returns paginated transfers, gateway top-ups, and ledger transactions ordered newest-first."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transactions returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks authorized staff role in payledger-staff realm", content = @Content)
    })
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MAKER','OPERATIONS_CHECKER','COMPLIANCE_OFFICER','FINANCE_OFFICER','AUDITOR')")
    @GetMapping
    public ResponseEntity<AdminTransactionsResponse> listTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(adminTransactionsService.listTransactions(page, size, q, type, status));
    }

    @Operation(
            summary = "Get transaction details including saga step execution log",
            description = "Resolves TXN<transferNo>, TR-<id>, PI-<paymentIntentId>, or TXN-<journalId>."
    )
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MAKER','OPERATIONS_CHECKER','COMPLIANCE_OFFICER','FINANCE_OFFICER','AUDITOR')")
    @GetMapping("/{transactionId}")
    public ResponseEntity<AdminTransactionDetailResponse> getTransactionDetail(
            @Parameter(description = "Transaction identifier (TXN..., TR-..., PI-..., or TXN-...)")
            @PathVariable String transactionId
    ) {
        return ResponseEntity.ok(adminTransactionsService.getTransactionDetail(transactionId));
    }
}
