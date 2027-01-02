package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminFraudRuleItem;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminRiskThresholds;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminSettingsResponse;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.UpdateRuleEnabledRequest;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.UpdateRuleWeightRequest;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.UpdateThresholdsRequest;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.AdminSettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations Platform Admin configuration endpoints ({@code /api/v1/admin/settings/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/settings")
@Tag(name = "Admin Settings", description = "Wallet tier limits, fraud thresholds, and rule configuration")
@SecurityRequirement(name = "bearerAuth")
public class AdminSettingsController {

    private final AdminSettingsService settingsService;
    private final KeycloakSecurityProperties securityProperties;

    public AdminSettingsController(
            AdminSettingsService settingsService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.settingsService = settingsService;
        this.securityProperties = securityProperties;
    }

    @Operation(summary = "Get tier limits, risk thresholds, and active fraud rules")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @GetMapping
    public ResponseEntity<AdminSettingsResponse> getSettings() {
        return ResponseEntity.ok(settingsService.getSettings());
    }

    @Operation(summary = "Update review and block fraud score thresholds")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PutMapping("/thresholds")
    public ResponseEntity<AdminRiskThresholds> updateThresholds(
            @Valid @RequestBody UpdateThresholdsRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(settingsService.updateThresholds(request, staff));
    }

    @Operation(summary = "Enable or disable a fraud rule")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PatchMapping("/rules/{code}/enabled")
    public ResponseEntity<AdminFraudRuleItem> updateRuleEnabled(
            @PathVariable String code,
            @RequestBody UpdateRuleEnabledRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(settingsService.updateRuleEnabled(code, request.enabled(), staff));
    }

    @Operation(summary = "Update a fraud rule weight by recording a new immutable rule version")
    @PreAuthorize("hasAuthority('REALM_STAFF') and hasRole('PLATFORM_ADMIN')")
    @PatchMapping("/rules/{code}/weight")
    public ResponseEntity<AdminFraudRuleItem> updateRuleWeight(
            @PathVariable String code,
            @Valid @RequestBody UpdateRuleWeightRequest request,
            Authentication authentication
    ) {
        CurrentUser staff = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(settingsService.updateRuleWeight(code, request.weight(), staff));
    }
}
