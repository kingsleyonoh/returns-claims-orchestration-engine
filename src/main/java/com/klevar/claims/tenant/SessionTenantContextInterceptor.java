package com.klevar.claims.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.klevar.claims.common.tenant.TenantContext;

@Component
public class SessionTenantContextInterceptor implements HandlerInterceptor {

    private final SessionTenantContextResolver resolver;

    public SessionTenantContextInterceptor(SessionTenantContextResolver resolver) {
        if (resolver == null) {
            throw new IllegalArgumentException("resolver is required");
        }
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        TenantContext tenantContext = resolver.resolve(request);
        MDC.put("tenant_id", tenantContext.tenantId().toString());
        MDC.put("tenant_slug", tenantContext.slug());
        return true;
    }
}
