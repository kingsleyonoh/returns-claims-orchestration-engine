package com.klevar.claims.tenant;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class TenantWebMvcConfiguration implements WebMvcConfigurer {

    private final ApiTenantContextInterceptor apiInterceptor;
    private final SessionTenantContextInterceptor sessionInterceptor;

    public TenantWebMvcConfiguration(
            ApiTenantContextInterceptor apiInterceptor,
            SessionTenantContextInterceptor sessionInterceptor) {
        if (apiInterceptor == null) {
            throw new IllegalArgumentException("apiInterceptor is required");
        }
        if (sessionInterceptor == null) {
            throw new IllegalArgumentException("sessionInterceptor is required");
        }
        this.apiInterceptor = apiInterceptor;
        this.sessionInterceptor = sessionInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(apiInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/tenants/register", "/api/health", "/api/ready", "/api/metrics");
        registry.addInterceptor(sessionInterceptor)
                .addPathPatterns("/app/**", "/claims/**", "/shipments/**", "/settings/**", "/exports/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/static/**")
                .addResourceLocations("classpath:/static/");
    }
}
