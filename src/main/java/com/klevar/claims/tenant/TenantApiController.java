package com.klevar.claims.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class TenantApiController {

    private final TenantRegistrationService registrationService;
    private final ApiTenantContextResolver apiTenantContextResolver;
    private final TenantProfileService profileService;
    private final TenantApiKeyRotationService rotationService;

    public TenantApiController(
            TenantRegistrationService registrationService,
            ApiTenantContextResolver apiTenantContextResolver,
            TenantProfileService profileService,
            TenantApiKeyRotationService rotationService) {
        this.registrationService = registrationService;
        this.apiTenantContextResolver = apiTenantContextResolver;
        this.profileService = profileService;
        this.rotationService = rotationService;
    }

    @PostMapping("/tenants/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TenantRegistrationResponse register(@Valid @RequestBody TenantRegistrationApiRequest request) {
        TenantRegistrationResult result = registrationService.register(request.toDomainRequest());
        return TenantRegistrationResponse.from(result);
    }

    @GetMapping("/tenants/me")
    public TenantProfileService.TenantProfile me(HttpServletRequest request) {
        return profileService.profileFor(apiTenantContextResolver.currentTenant(request));
    }

    @PostMapping("/api-keys/rotate")
    public TenantApiKeyRotationService.TenantApiKeyRotationResult rotateApiKey(HttpServletRequest request) {
        return rotationService.rotate(apiTenantContextResolver.currentTenant(request));
    }

    public record TenantRegistrationApiRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = "^[A-Za-z0-9-]+$") String slug,
            @NotBlank @Size(max = 200) String displayName,
            @Size(max = 240) String legalName,
            @NotBlank @Email @Size(max = 240) String adminEmail,
            @NotBlank @Size(max = 200) String adminDisplayName,
            @Size(max = 500) String adminPasswordHash,
            @Size(max = 80) String timezone,
            @Size(min = 3, max = 3) String defaultCurrency) {

        TenantRegistrationRequest toDomainRequest() {
            return new TenantRegistrationRequest(
                    slug,
                    displayName,
                    legalName,
                    adminEmail,
                    adminDisplayName,
                    adminPasswordHash,
                    timezone,
                    defaultCurrency,
                    "api");
        }
    }

    public record TenantRegistrationResponse(
            java.util.UUID tenantId,
            String slug,
            String displayName,
            String adminUserEmail,
            String apiKey) {

        static TenantRegistrationResponse from(TenantRegistrationResult result) {
            return new TenantRegistrationResponse(
                    result.tenantId(),
                    result.slug(),
                    result.displayName(),
                    result.adminUserEmail(),
                    result.apiKey());
        }
    }
}
