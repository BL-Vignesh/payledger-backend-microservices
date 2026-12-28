package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminFraudDtos.AdminFraudCaseResponse;
import com.bridgelabz.payledger.dto.AdminFraudDtos.AdminFraudDecisionRequest;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AdminFraudService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Operations Fraud Review queue and decision endpoints ({@code /api/v1/admin/fraud-cases/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/fraud-cases")
@Tag(name = "Admin Fraud Review", description = "Fraud review queue and release/reject/escalate decisions")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
public class AdminFraudController {

    private final AdminFraudService adminFraudService;
    private final KeycloakSecurityProperties securityProperties;

    public AdminFraudController(
            AdminFraudService adminFraudService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.adminFraudService = adminFraudService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "List fraud review cases", description = "Returns held transfers in the fraud review queue ordered newest-first.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Fraud cases returned"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks PLATFORM_ADMIN role in payledger-staff realm", content = @Content)
    })
    @GetMapping
    public ResponseEntity<List<AdminFraudCaseResponse>> listFraudCases(
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(adminFraudService.listFraudCases(status));
    }

    @Operation(summary = "Release fraud case", description = "Posts the double-entry journal, captures the hold, and completes the transfer.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transfer released and completed"),
            @ApiResponse(responseCode = "404", description = "Fraud case not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Fraud case already decided", content = @Content)
    })
    @PostMapping("/{caseId}/release")
    public ResponseEntity<AdminFraudCaseResponse> releaseFraudCase(
            @PathVariable String caseId,
            @RequestBody(required = false) AdminFraudDecisionRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adminFraudService.releaseFraudCase(caseId, staff, request != null ? request.note() : null));
    }

    @Operation(summary = "Reject fraud case", description = "Releases the reserved hold back to the sender and marks the transfer as FAILED.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Fraud case rejected and hold released"),
            @ApiResponse(responseCode = "404", description = "Fraud case not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Fraud case already decided", content = @Content)
    })
    @PostMapping("/{caseId}/reject")
    public ResponseEntity<AdminFraudCaseResponse> rejectFraudCase(
            @PathVariable String caseId,
            @RequestBody(required = false) AdminFraudDecisionRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adminFraudService.rejectFraudCase(caseId, staff, request != null ? request.note() : null));
    }

    @Operation(summary = "Escalate fraud case", description = "Marks an open fraud case as ESCALATED while keeping the funds held.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Fraud case escalated"),
            @ApiResponse(responseCode = "404", description = "Fraud case not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Fraud case already decided", content = @Content)
    })
    @PostMapping("/{caseId}/escalate")
    public ResponseEntity<AdminFraudCaseResponse> escalateFraudCase(
            @PathVariable String caseId,
            @RequestBody(required = false) AdminFraudDecisionRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(adminFraudService.escalateFraudCase(caseId, staff, request != null ? request.note() : null));
    }
}
