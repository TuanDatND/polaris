package com.cloud.polaris.security.user.api;

import com.cloud.polaris.security.user.domain.AppUser;
import com.cloud.polaris.tenant.domain.Tenant;
import java.util.UUID;

public record UserResponse(
        UUID userId,
        String username,
        UUID tenantId,
        String tenantName
) {
    public static UserResponse from(AppUser user, Tenant tenant) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                tenant.getId(),
                tenant.getUsername()
        );
    }
}
