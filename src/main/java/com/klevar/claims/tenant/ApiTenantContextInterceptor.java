package com.klevar.claims.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class ApiTenantContextInterceptor implements HandlerInterceptor {

    private final ApiTenantContextResolver resolver;

    public ApiTenantContextInterceptor(ApiTenantContextResolver resolver) {
        if (resolver == null) {
            throw new IllegalArgumentException("resolver is required");
        }
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        resolver.resolve(request);
        return true;
    }
}
