package com.klevar.claims.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.ApiTenantContextResolver;

class StructuredLoggingContextFilterTest {

    @Test
    void filterAddsTenantCaseShipmentIntegrationAndIdempotencyContextDuringRequest() throws Exception {
        StructuredLoggingContextFilter filter = new StructuredLoggingContextFilter();
        UUID tenantId = UUID.randomUUID();
        UUID caseId = UUID.randomUUID();
        UUID shipmentId = UUID.randomUUID();
        AtomicReference<String> observed = new AtomicReference<>();
        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/claims/" + caseId + "/shipments/" + shipmentId + "/events");
        request.addHeader("Idempotency-Key", "claim-action-123");
        request.addHeader("X-Integration-Name", "delivery-gateway");
        request.setAttribute(ApiTenantContextResolver.TENANT_CONTEXT_ATTRIBUTE,
                TenantContext.api(tenantId, "tenant-a", "Tenant A"));

        FilterChain chain = (servletRequest, servletResponse) -> observed.set(String.join("|",
                MDC.get("tenant_id"), MDC.get("case_id"), MDC.get("shipment_id"),
                MDC.get("integration"), MDC.get("idempotency_key")));

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(observed.get()).isEqualTo(String.join("|", tenantId.toString(), caseId.toString(),
                shipmentId.toString(), "delivery-gateway", "claim-action-123"));
        assertThat(MDC.get("tenant_id")).isNull();
    }

    @Test
    void filterOmitsMissingContextInsteadOfWritingBlankMdcValues() throws Exception {
        StructuredLoggingContextFilter filter = new StructuredLoggingContextFilter();
        AtomicReference<String> observed = new AtomicReference<>();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) ->
                observed.set(String.valueOf(MDC.get("case_id")) + "|" + MDC.get("idempotency_key")));

        assertThat(observed.get()).isEqualTo("null|null");
        assertThat(MDC.get("case_id")).isNull();
    }
}
