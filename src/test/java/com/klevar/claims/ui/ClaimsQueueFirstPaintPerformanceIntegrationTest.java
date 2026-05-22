package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimsQueueFirstPaintPerformanceIntegrationTest extends ApiIntegrationTestSupport {

    private static final int QUEUE_CASES = 10_000;
    private static final int FIRST_PAINT_LIMIT = 100;
    private static final Duration FIRST_PAINT_BUDGET = Duration.ofSeconds(1);

    @Test
    void claimsQueueFirstPaintStaysUnderOneSecondForTenThousandTenantCases() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claims-queue-first-paint");
        TenantRegistrationResult otherTenant = registerTenant("claims-queue-first-paint-other");
        seedClaimCases(tenant, QUEUE_CASES, "Bulk first paint case");
        seedClaimCases(otherTenant, 1, "Tenant B hidden first paint case");
        mockMvc.perform(get("/claims").session(sessionFor(tenant)).param("status", "closed"))
                .andExpect(status().isOk());

        Instant started = Instant.now();
        MvcResult result = mockMvc.perform(get("/claims").session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Claims Queue")))
                .andExpect(content().string(containsString("Showing first %d of %d cases"
                        .formatted(FIRST_PAINT_LIMIT, QUEUE_CASES))))
                .andExpect(content().string(containsString("BULK-00100")))
                .andExpect(content().string(not(containsString("BULK-00101"))))
                .andExpect(content().string(not(containsString("Tenant B hidden first paint case"))))
                .andReturn();

        Duration elapsed = Duration.between(started, Instant.now());
        assertThat(result.getResponse().getContentAsString()).contains("Bulk first paint case 00100");
        assertThat(elapsed)
                .as("claims queue first paint for 10,000 cases")
                .isLessThan(FIRST_PAINT_BUDGET);
    }

    @Test
    void claimsQueueFirstPaintRejectsInvalidFiltersWithoutRenderingBulkRows() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claims-queue-first-paint-invalid");
        seedClaimCases(tenant, 250, "Invalid filter hidden case");

        mockMvc.perform(get("/claims").session(sessionFor(tenant)).param("status", "not_a_status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Unsupported filter value for status")))
                .andExpect(content().string(not(containsString("Invalid filter hidden case"))))
                .andExpect(content().string(not(containsString("Showing first"))));
    }

    private void seedClaimCases(TenantRegistrationResult tenant, int count, String summaryPrefix) {
        jdbcTemplate.update("""
                insert into claim_cases (
                    tenant_id, claim_number, case_type, status, priority, carrier_deadline_at,
                    currency, summary, classification, created_at, updated_at
                )
                select ?,
                       'BULK-' || lpad(series::text, 5, '0'),
                       'delivery_exception',
                       'intake',
                       'high',
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       'GBP',
                       ? || ' ' || lpad(series::text, 5, '0'),
                       '{}'::jsonb,
                       now(),
                       now()
                from generate_series(1, ?) as series
                """, tenant.tenantId(), summaryPrefix, count);
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
