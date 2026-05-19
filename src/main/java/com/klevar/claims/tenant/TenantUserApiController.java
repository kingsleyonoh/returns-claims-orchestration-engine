package com.klevar.claims.tenant;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class TenantUserApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final TenantUserService tenantUserService;

    public TenantUserApiController(ApiTenantContextResolver tenantContextResolver, TenantUserService tenantUserService) {
        if (tenantContextResolver == null) {
            throw new IllegalArgumentException("tenantContextResolver is required");
        }
        if (tenantUserService == null) {
            throw new IllegalArgumentException("tenantUserService is required");
        }
        this.tenantContextResolver = tenantContextResolver;
        this.tenantUserService = tenantUserService;
    }

    @GetMapping
    public TenantUsersResponse list(HttpServletRequest request) {
        List<TenantUserResponse> users = tenantUserService
                .list(tenantContextResolver.currentTenant(request))
                .stream()
                .map(TenantUserResponse::from)
                .toList();
        return new TenantUsersResponse(users);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantUserResponse create(@Valid @RequestBody CreateTenantUserApiRequest body, HttpServletRequest request) {
        return TenantUserResponse.from(tenantUserService.create(
                tenantContextResolver.currentTenant(request),
                new TenantUserService.CreateTenantUserCommand(
                        body.email(), body.displayName(), body.role(), body.passwordHash())));
    }

    @PatchMapping("/{id}")
    public TenantUserResponse patch(
            @PathVariable UUID id,
            @Valid @RequestBody PatchTenantUserApiRequest body,
            HttpServletRequest request) {
        return TenantUserResponse.from(tenantUserService.patch(
                tenantContextResolver.currentTenant(request),
                id,
                new TenantUserService.PatchTenantUserCommand(body.displayName(), body.role(), body.active())));
    }

    public record TenantUsersResponse(List<TenantUserResponse> users) {
    }

    public record CreateTenantUserApiRequest(
            @NotBlank @Email @Size(max = 240) String email,
            @NotBlank @Size(max = 200) String displayName,
            @NotBlank @Pattern(regexp = "admin|manager|agent|viewer") String role,
            @Size(max = 500) String passwordHash) {
    }

    public record PatchTenantUserApiRequest(
            @Size(max = 200) String displayName,
            @Pattern(regexp = "admin|manager|agent|viewer") String role,
            Boolean active) {
    }

    public record TenantUserResponse(
            UUID id,
            String email,
            String displayName,
            String role,
            boolean active,
            java.time.Instant createdAt,
            java.time.Instant updatedAt) {

        static TenantUserResponse from(TenantUserService.TenantUser user) {
            return new TenantUserResponse(
                    user.id(),
                    user.email(),
                    user.displayName(),
                    user.role(),
                    user.active(),
                    user.createdAt(),
                    user.updatedAt());
        }
    }
}
