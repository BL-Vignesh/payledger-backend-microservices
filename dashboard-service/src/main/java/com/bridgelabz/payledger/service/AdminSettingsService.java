package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminFraudRuleItem;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminRiskThresholds;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminSettingsResponse;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.AdminTierItem;
import com.bridgelabz.payledger.dto.AdminSettingsDtos.UpdateThresholdsRequest;
import com.bridgelabz.payledger.entity.Tier;
import com.bridgelabz.payledger.repository.TierRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.service.AdminStaffService.StaffRecord;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Operations Platform Admin configuration service for {@code tier},
 * {@code risk_setting}, and versioned {@code fraud_rule} persistence.
 */
@Service
public class AdminSettingsService {

    private static final int DEFAULT_REVIEW_THRESHOLD = 60;
    private static final int DEFAULT_BLOCK_THRESHOLD = 90;
    private static final long DEFAULT_FAIL_SAFE_ABOVE = 200_000L;

    private final TierRepository tierRepository;
    private final JdbcClient jdbcClient;
    private final AdminStaffService adminStaffService;

    public AdminSettingsService(
            TierRepository tierRepository,
            JdbcClient jdbcClient,
            AdminStaffService adminStaffService
    ) {
        this.tierRepository = tierRepository;
        this.jdbcClient = jdbcClient;
        this.adminStaffService = adminStaffService;
    }

    @Transactional(readOnly = true)
    public AdminSettingsResponse getSettings() {
        List<AdminTierItem> tiers = tierRepository.findAll().stream()
                .sorted(Comparator.comparing(t -> "BASIC".equalsIgnoreCase(t.getCode()) ? 0 : 1))
                .map(AdminSettingsService::toTierItem)
                .toList();

        AdminRiskThresholds thresholds = loadThresholds();
        List<AdminFraudRuleItem> rules = loadActiveRules();
        return new AdminSettingsResponse(tiers, thresholds, rules);
    }

    @Transactional
    public AdminRiskThresholds updateThresholds(UpdateThresholdsRequest request, CurrentUser staff) {
        if (request.reviewThreshold() > request.blockThreshold()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Review threshold cannot exceed block threshold"
            );
        }
        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);

        upsertRiskSetting("REVIEW_THRESHOLD", request.reviewThreshold(), staffRecord.id());
        upsertRiskSetting("BLOCK_THRESHOLD", request.blockThreshold(), staffRecord.id());
        return loadThresholds();
    }

    @Transactional
    public AdminFraudRuleItem updateRuleEnabled(String rawCode, boolean enabled, CurrentUser staff) {
        adminStaffService.ensureStaffUser(staff);
        AdminFraudRuleItem active = requireActiveRule(rawCode);

        // trg_fraud_rule_guard permits in-place updates only to "enabled".
        jdbcClient.sql("UPDATE payledger.fraud_rule SET enabled = :enabled WHERE id = :id")
                .param("enabled", enabled)
                .param("id", active.id())
                .update();

        return requireActiveRule(active.code());
    }

    @Transactional
    public AdminFraudRuleItem updateRuleWeight(String rawCode, int weight, CurrentUser staff) {
        if (weight < 0 || weight > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rule weight must be between 0 and 100");
        }
        StaffRecord staffRecord = adminStaffService.ensureStaffUser(staff);
        AdminFraudRuleItem active = requireActiveRule(rawCode);

        if (active.weight() == weight) {
            return active;
        }

        // trg_fraud_rule_guard forbids mutating weight in place; insert next immutable rule version.
        int nextVersion = active.version() + 1;
        jdbcClient.sql("""
                INSERT INTO payledger.fraud_rule (code, version, description, weight, params, enabled, created_by)
                SELECT code, :nextVersion, description, :weight, params, enabled, :createdBy
                FROM payledger.fraud_rule
                WHERE id = :id
                """)
                .param("nextVersion", nextVersion)
                .param("weight", weight)
                .param("createdBy", staffRecord.id())
                .param("id", active.id())
                .update();

        return requireActiveRule(active.code());
    }

    private void upsertRiskSetting(String key, long value, long staffId) {
        jdbcClient.sql("""
                INSERT INTO payledger.risk_setting (key, value, updated_by, updated_at)
                VALUES (:key, :value, :staffId, now())
                ON CONFLICT (key) DO UPDATE
                SET value = EXCLUDED.value,
                    updated_by = EXCLUDED.updated_by,
                    updated_at = now()
                """)
                .param("key", key)
                .param("value", value)
                .param("staffId", staffId)
                .update();
    }

    private AdminRiskThresholds loadThresholds() {
        Map<String, Long> map = new HashMap<>();
        jdbcClient.sql("SELECT key, value FROM payledger.risk_setting")
                .query((rs, rowNum) -> {
                    map.put(rs.getString("key"), rs.getLong("value"));
                    return null;
                })
                .list();

        return new AdminRiskThresholds(
                map.getOrDefault("REVIEW_THRESHOLD", (long) DEFAULT_REVIEW_THRESHOLD).intValue(),
                map.getOrDefault("BLOCK_THRESHOLD", (long) DEFAULT_BLOCK_THRESHOLD).intValue(),
                map.getOrDefault("FAIL_SAFE_REVIEW_ABOVE", DEFAULT_FAIL_SAFE_ABOVE)
        );
    }

    private List<AdminFraudRuleItem> loadActiveRules() {
        return jdbcClient.sql("""
                SELECT id, code, version, description, weight, enabled, created_at
                FROM payledger.v_active_rule
                ORDER BY code ASC
                """)
                .query((rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    return new AdminFraudRuleItem(
                            rs.getLong("id"),
                            rs.getString("code"),
                            rs.getInt("version"),
                            rs.getString("description"),
                            rs.getInt("weight"),
                            rs.getBoolean("enabled"),
                            createdAt != null ? createdAt.toInstant() : null
                    );
                })
                .list();
    }

    private AdminFraudRuleItem requireActiveRule(String rawCode) {
        if (!StringUtils.hasText(rawCode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rule code is required");
        }
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        return jdbcClient.sql("""
                SELECT id, code, version, description, weight, enabled, created_at
                FROM payledger.v_active_rule
                WHERE upper(code) = :code
                """)
                .param("code", code)
                .query((rs, rowNum) -> {
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    return new AdminFraudRuleItem(
                            rs.getLong("id"),
                            rs.getString("code"),
                            rs.getInt("version"),
                            rs.getString("description"),
                            rs.getInt("weight"),
                            rs.getBoolean("enabled"),
                            createdAt != null ? createdAt.toInstant() : null
                    );
                })
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud rule not found: " + rawCode));
    }

    private static AdminTierItem toTierItem(Tier t) {
        return new AdminTierItem(
                t.getCode(),
                t.getName(),
                t.getBalanceCap() != null ? t.getBalanceCap() : 0L,
                t.getMonthlyLoadLimit() != null ? t.getMonthlyLoadLimit() : 0L,
                t.getP2pDailyLimit() != null ? t.getP2pDailyLimit() : 0L,
                t.getTxnCountDaily() != null ? t.getTxnCountDaily() : 0,
                Boolean.TRUE.equals(t.getP2pAllowed()),
                t.getUpdatedAt()
        );
    }
}
