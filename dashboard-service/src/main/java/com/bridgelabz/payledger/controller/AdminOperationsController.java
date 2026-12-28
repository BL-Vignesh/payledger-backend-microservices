package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminDashboardResponse;
import com.bridgelabz.payledger.service.AdminOperationsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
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
 * Operations-portal endpoint for overview KPIs.
 */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Operations Admin", description = "Staff endpoints for operations dashboard KPIs")
@SecurityRequirement(name = "bearerAuth")
public class AdminOperationsController {

    private final AdminOperationsService adminOperationsService;

    public AdminOperationsController(AdminOperationsService adminOperationsService) {
        this.adminOperationsService = adminOperationsService;
    }

    @Operation(
            summary = "Get operations overview KPIs",
            description = "Returns active hold counts/amounts, open fraud cases, and total ledger imbalance for the operations overview."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Overview KPIs returned",
                    content = @Content(schema = @Schema(implementation = AdminDashboardResponse.class))
            ),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks PLATFORM_ADMIN role in staff realm", content = @Content)
    })
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping("/dashboard")
    public ResponseEntity<AdminDashboardResponse> getDashboardSummary() {
        return ResponseEntity.ok(adminOperationsService.getDashboardSummary());
    }
}
