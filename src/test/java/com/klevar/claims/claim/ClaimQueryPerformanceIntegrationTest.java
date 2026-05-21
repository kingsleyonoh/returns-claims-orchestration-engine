package com.klevar.claims.claim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimQueryPerformanceIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ClaimQueryService claimQueryService;

    @Autowired
    private ClaimDetailQueryService claimDetailQueryService;

    @Test
    void claimsQueueBuildsFilteredClaimsCteBeforeEnrichmentJoins() throws Exception {
        ClaimQueryService.ClaimQueueFilter filter = new ClaimQueryService.ClaimQueueFilter(
                "intake", UUID.randomUUID(), "high", "dhl", "due_7d", "delivery_exception", null);

        String sql = sqlFrom(ReflectionTestUtils.invokeMethod(claimQueryService, "queueSql", UUID.randomUUID(), filter));

        assertThat(sql).contains("with filtered_claims as materialized");
        assertThat(sql).contains("from claim_cases c");
        assertThat(sql).contains("exists (");
        assertThat(sql).contains("s_filter.tenant_id = c.tenant_id");
        assertThat(sql).contains("s_filter.id = c.shipment_id");
        assertThat(sql).contains("s_filter.carrier = ?");
        assertThat(sql).contains("from filtered_claims c");
        assertThat(sql).contains("left join tenant_users u");
        assertThat(sql).contains("left join shipments s");
        assertThat(sql.indexOf("with filtered_claims as materialized"))
                .isLessThan(sql.indexOf("from filtered_claims c"));
    }

    @Test
    void claimDetailBuildsRootClaimCteBeforeChildAggregates() throws Exception {
        String sql = (String) ReflectionTestUtils.invokeMethod(claimDetailQueryService, "detailSql");

        assertThat(sql).contains("with root_claim as materialized");
        assertThat(sql).contains("where c.tenant_id = ? and c.id = ?");
        assertThat(sql).contains("join root_claim rc on e.tenant_id = rc.tenant_id and e.case_id = rc.id");
        assertThat(sql).contains("join root_claim rc on a.tenant_id = rc.tenant_id and a.case_id = rc.id");
        assertThat(sql).contains("join root_claim rc on x.tenant_id = rc.tenant_id and x.case_id = rc.id");
        assertThat(sql).contains("join root_claim rc on al.tenant_id = rc.tenant_id and al.entity_id = rc.id");
        assertThat(sql).contains("join root_claim rc on se.tenant_id = rc.tenant_id and se.shipment_id = rc.shipment_id");
        assertThat(sql.indexOf("with root_claim as materialized"))
                .isLessThan(sql.indexOf("evidence_rows as"));
        assertThat(sql.indexOf("with root_claim as materialized"))
                .isLessThan(sql.indexOf("select rc.id"));
    }

    @Test
    void migrationsCreateTenantScopedIndexesForQueueAndDetailReads() {
        Set<String> indexes = Set.copyOf(jdbcTemplate.queryForList("""
                select indexname from pg_indexes
                where schemaname = 'public'
                """, String.class));

        assertThat(indexes).contains(
                "claim_cases_tenant_queue_filter_idx",
                "claim_cases_tenant_queue_deadline_idx",
                "shipments_tenant_id_carrier_idx",
                "evidence_items_tenant_case_created_idx",
                "resolution_actions_tenant_case_created_idx",
                "carrier_exports_tenant_case_created_idx");
    }

    @Test
    void queueRejectsUnsupportedFilterBeforeRunningQueueRead() {
        TenantRegistrationResult tenant = registerTenant("claim-query-performance-invalid");
        TenantContext context = TenantContext.session(tenant.tenantId(), tenant.slug(), tenant.displayName());
        ClaimQueryService.ClaimQueueFilter filter = new ClaimQueryService.ClaimQueueFilter(
                "not_a_status", null, null, null, null, null, null);

        assertThatThrownBy(() -> claimQueryService.queue(context, filter))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unsupported filter value for status");
    }

    private static String sqlFrom(Object sqlParts) throws Exception {
        assertThat(sqlParts).isNotNull();
        var method = sqlParts.getClass().getDeclaredMethod("sql");
        method.setAccessible(true);
        return (String) method.invoke(sqlParts);
    }
}
