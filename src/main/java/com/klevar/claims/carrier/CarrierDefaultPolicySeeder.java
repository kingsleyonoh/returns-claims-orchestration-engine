package com.klevar.claims.carrier;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class CarrierDefaultPolicySeeder {

    private static final List<DefaultCarrierPolicy> DEFAULT_POLICIES = List.of(
            new DefaultCarrierPolicy("dhl", "DHL default policy", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new DefaultCarrierPolicy("dpd", "DPD default policy", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new DefaultCarrierPolicy("gls", "GLS default policy", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new DefaultCarrierPolicy("manual", "Manual carrier default policy", 30,
                    "{\"required\":[\"tracking_history\",\"customer_message\",\"operator_notes\"]}", "json"));

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public CarrierDefaultPolicySeeder(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public void seedDefaults(UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        Instant now = Instant.now(clock);
        for (DefaultCarrierPolicy policy : DEFAULT_POLICIES) {
            jdbcTemplate.update("""
                    insert into carrier_accounts (
                        tenant_id, carrier, display_name, claim_deadline_days,
                        evidence_requirements, export_format, enabled, created_at, updated_at
                    ) values (?, ?, ?, ?, ?::jsonb, ?, true, ?, ?)
                    on conflict (tenant_id, carrier, display_name) do nothing
                    """,
                    tenantId,
                    policy.carrier(),
                    policy.displayName(),
                    policy.claimDeadlineDays(),
                    policy.evidenceRequirements(),
                    policy.exportFormat(),
                    Timestamp.from(now),
                    Timestamp.from(now));
        }
    }

    private record DefaultCarrierPolicy(
            String carrier,
            String displayName,
            int claimDeadlineDays,
            String evidenceRequirements,
            String exportFormat) {
    }
}
