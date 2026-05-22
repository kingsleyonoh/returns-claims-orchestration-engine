package com.klevar.claims.observability;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.ApiTenantContextResolver;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Component
public class StructuredLoggingContextFilter extends OncePerRequestFilter {

    private static final Pattern CASE_ID = Pattern.compile("/claims/([0-9a-fA-F-]{36})(?:/|$)");
    private static final Pattern SHIPMENT_ID = Pattern.compile("/shipments/([0-9a-fA-F-]{36})(?:/|$)");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            putRequestContext(request);
            filterChain.doFilter(request, response);
        } finally {
            clearRequestContext();
        }
    }

    private void putRequestContext(HttpServletRequest request) {
        putTenantContext(request);
        putIfPresent("case_id", pathUuid(request, CASE_ID));
        putIfPresent("shipment_id", pathUuid(request, SHIPMENT_ID));
        putIfPresent("integration", header(request, "X-Integration-Name"));
        putIfPresent("idempotency_key", header(request, "Idempotency-Key"));
    }

    private void putTenantContext(HttpServletRequest request) {
        Object context = request.getAttribute(ApiTenantContextResolver.TENANT_CONTEXT_ATTRIBUTE);
        if (!(context instanceof TenantContext)) {
            context = request.getAttribute(SessionTenantContextResolver.TENANT_CONTEXT_ATTRIBUTE);
        }
        if (context instanceof TenantContext tenantContext) {
            putIfPresent("tenant_id", tenantContext.tenantId().toString());
            putIfPresent("tenant_slug", tenantContext.slug());
        }
    }

    private static String pathUuid(HttpServletRequest request, Pattern pattern) {
        Matcher matcher = pattern.matcher(request.getRequestURI());
        if (!matcher.find()) {
            return null;
        }
        String candidate = matcher.group(1);
        try {
            return UUID.fromString(candidate).toString();
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String header(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        return value == null || value.isBlank() ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    private static void putIfPresent(String key, String value) {
        if (value != null && !value.isBlank()) {
            MDC.put(key, value);
        }
    }

    private static void clearRequestContext() {
        MDC.remove("tenant_id");
        MDC.remove("tenant_slug");
        MDC.remove("case_id");
        MDC.remove("shipment_id");
        MDC.remove("integration");
        MDC.remove("idempotency_key");
    }
}
