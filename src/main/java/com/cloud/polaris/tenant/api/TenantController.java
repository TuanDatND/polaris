package com.cloud.polaris.tenant.api;

import com.cloud.polaris.security.iam.service.TenantAccessService;
import com.cloud.polaris.tenant.service.TenantService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;
    private final TenantAccessService tenantAccessService;

    @GetMapping
    public List<TenantResponse> listMyTenants(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = tenantAccessService.requireUserId(jwt);
        return tenantService.listTenantsForUser(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantResponse createTenant(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody @Valid CreateTenantRequest createTenantRequest
    ) {
        UUID userId = tenantAccessService.requireUserId(jwt);
        return tenantService.createTenant(userId, createTenantRequest);
    }
}
