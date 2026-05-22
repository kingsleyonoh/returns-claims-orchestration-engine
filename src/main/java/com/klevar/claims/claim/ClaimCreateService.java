package com.klevar.claims.claim;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.notification.NotificationOutboxService;
import com.klevar.claims.observability.ObservabilityMetrics;

@Service
public class ClaimCreateService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AuditWriter auditWriter;
    private final ClaimQueryService queryService;
    private final NotificationOutboxService notificationOutboxService;
    private final ObservabilityMetrics metrics;

    public ClaimCreateService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock, AuditWriter auditWriter,
            ClaimQueryService queryService, NotificationOutboxService notificationOutboxService,
            ObservabilityMetrics metrics) {
        if (jdbcTemplate == null || objectMapper == null || clock == null || auditWriter == null
                || queryService == null || notificationOutboxService == null || metrics == null) {
            throw new IllegalArgumentException(
                    "jdbcTemplate, objectMapper, clock, auditWriter, queryService, notificationOutboxService and metrics are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.auditWriter = auditWriter;
        this.queryService = queryService;
        this.notificationOutboxService = notificationOutboxService;
        this.metrics = metrics;
    }

    @Transactional
    public ClaimCase create(TenantContext tenantContext, CreateClaimCommand command) {
        requireTenant(tenantContext);
        ClaimValues values = ClaimValues.from(command, objectMapper, tenantDefaultCurrency(tenantContext));
        assertTenantShipment(tenantContext, values.shipmentId());
        assertTenantOwner(tenantContext, values.ownerUserId());
        Instant now = Instant.now(clock);
        String claimNumber = nextClaimNumber(tenantContext);
        UUID id = jdbcTemplate.queryForObject("""
                insert into claim_cases (
                    tenant_id, shipment_id, claim_number, case_type, status, priority, owner_user_id,
                    carrier_deadline_at, customer_deadline_at, estimated_amount, refund_amount,
                    reimbursement_amount, currency, summary, classification, created_at, updated_at
                ) values (?, ?, ?, ?, 'intake', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                returning id
                """, UUID.class, tenantContext.tenantId(), values.shipmentId(), claimNumber, values.caseType(),
                values.priority(), values.ownerUserId(), timestamp(values.carrierDeadlineAt()),
                timestamp(values.customerDeadlineAt()), values.estimatedAmount(), values.refundAmount(),
                values.reimbursementAmount(), values.currency(), values.summary(), values.classification(),
                Timestamp.from(now), Timestamp.from(now));
        ClaimCase claim = getInserted(tenantContext, id);
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "claim_case", claim.id(), "claim.created", java.util.Map.of(), ClaimAuditState.from(claim), clock));
        notificationOutboxService.enqueueClaimLifecycleEvent(tenantContext, "claim.created", claim);
        metrics.recordClaimCreated(claim.caseType());
        return claim;
    }

    private String tenantDefaultCurrency(TenantContext tenantContext) {
        return jdbcTemplate.queryForObject("select default_currency from tenants where id = ?", String.class,
                tenantContext.tenantId());
    }

    private void assertTenantShipment(TenantContext tenantContext, UUID shipmentId) {
        if (shipmentId == null) {
            return;
        }
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from shipments where tenant_id = ? and id = ?", Integer.class,
                tenantContext.tenantId(), shipmentId);
        if (count == null || count == 0) {
            throw new TenantResourceNotFoundException("Shipment was not found for tenant");
        }
    }

    private void assertTenantOwner(TenantContext tenantContext, UUID ownerUserId) {
        if (ownerUserId == null) {
            return;
        }
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from tenant_users where tenant_id = ? and id = ? and is_active = true", Integer.class,
                tenantContext.tenantId(), ownerUserId);
        if (count == null || count == 0) {
            throw new TenantResourceNotFoundException("Owner user was not found for tenant");
        }
    }

    private String nextClaimNumber(TenantContext tenantContext) {
        jdbcTemplate.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                tenantContext.tenantId() + ":claim-number");
        Integer next = jdbcTemplate.queryForObject(
                "select count(*) + 1 from claim_cases where tenant_id = ?", Integer.class, tenantContext.tenantId());
        return "CLM-%06d".formatted(next == null ? 1 : next);
    }

    private ClaimCase getInserted(TenantContext tenantContext, UUID id) {
        return queryService.get(tenantContext, id);
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record CreateClaimCommand(UUID shipmentId, String caseType, String priority, UUID ownerUserId,
            Instant carrierDeadlineAt, Instant customerDeadlineAt, BigDecimal estimatedAmount, BigDecimal refundAmount,
            BigDecimal reimbursementAmount, String currency, String summary, String classification) {
    }

    private record ClaimValues(UUID shipmentId, String caseType, String priority, UUID ownerUserId,
            Instant carrierDeadlineAt, Instant customerDeadlineAt, BigDecimal estimatedAmount, BigDecimal refundAmount,
            BigDecimal reimbursementAmount, String currency, String summary, String classification) {

        static ClaimValues from(CreateClaimCommand command, ObjectMapper objectMapper, String tenantDefaultCurrency) {
            if (command == null) {
                throw new IllegalArgumentException("command is required");
            }
            return new ClaimValues(command.shipmentId(), ClaimFieldNormalizer.caseType(command.caseType()),
                    ClaimFieldNormalizer.priority(command.priority()), command.ownerUserId(), command.carrierDeadlineAt(),
                    command.customerDeadlineAt(), ClaimFieldNormalizer.amount(command.estimatedAmount(), "estimatedAmount"),
                    ClaimFieldNormalizer.amount(command.refundAmount(), "refundAmount"),
                    ClaimFieldNormalizer.amount(command.reimbursementAmount(), "reimbursementAmount"),
                    ClaimFieldNormalizer.currency(command.currency(), tenantDefaultCurrency),
                    ClaimFieldNormalizer.requiredText(command.summary(), "summary"),
                    ClaimFieldNormalizer.json(command.classification(), objectMapper, "classification"));
        }
    }
}
