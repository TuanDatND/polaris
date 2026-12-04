package com.cloud.polaris.instance.api;

import com.cloud.polaris.instance.service.InstanceCommandService;
import com.cloud.polaris.instance.service.InstanceQueryService;
import com.cloud.polaris.security.iam.service.TenantAccessService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/instances")
@RequiredArgsConstructor
public class InstanceController {

    private final InstanceQueryService instanceQueryService;
    private final InstanceCommandService instanceCommandService;
    private final TenantAccessService tenantAccessService;

    @GetMapping("/{id}")
    public InstanceResponse getInstance(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @PathVariable UUID id
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceQueryService.getInstance(tenantId, id);
    }

    @GetMapping("/{id}/reconciliation")
    public InstanceReconciliationResponse getReconciliation(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @PathVariable UUID id
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceQueryService.getReconciliation(tenantId, id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public InstanceResponse createInstance(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @RequestBody @Valid CreateInstanceRequest createInstanceRequest
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceCommandService.createInstance(tenantId, createInstanceRequest);
    }

    @PostMapping("/{instanceId}/start")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public InstanceResponse startInstance(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @PathVariable UUID instanceId
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceCommandService.startInstance(tenantId, instanceId);
    }

    @PostMapping("/{instanceId}/stop")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public InstanceResponse stopInstance(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @PathVariable UUID instanceId
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceCommandService.stopInstance(tenantId, instanceId);
    }

    @DeleteMapping("/{instanceId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public InstanceResponse deleteInstance(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("X-Tenant-Id") UUID tenantId,
            @PathVariable UUID instanceId
    ) {
        tenantAccessService.requireActiveMembership(jwt, tenantId);
        return instanceCommandService.deleteInstance(tenantId, instanceId);
    }
}
