package com.cloud.polaris.security.iam.service;

import com.cloud.polaris.common.exception.TenantIsolationException;
import com.cloud.polaris.security.iam.domain.MembershipStatus;
import com.cloud.polaris.security.iam.repository.TenantMembershipRepository;
import com.cloud.polaris.security.token.service.InvalidTokenException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TenantAccessService {

    private final TenantMembershipRepository tenantMembershipRepository;

    public UUID requireUserId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new InvalidTokenException("Missing user subject in token");
        }
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException exception) {
            throw new InvalidTokenException("Invalid user subject in token");
        }
    }

    @Transactional(readOnly = true)
    public void requireActiveMembership(Jwt jwt, UUID tenantId) {
        requireActiveMembership(requireUserId(jwt), tenantId);
    }

    @Transactional(readOnly = true)
    public void requireActiveMembership(UUID userId, UUID tenantId) {
        if (userId == null || tenantId == null) {
            throw new TenantIsolationException("Tenant access denied");
        }

        boolean activeMember = tenantMembershipRepository.existsByUser_IdAndTenant_IdAndStatus(
                userId,
                tenantId,
                MembershipStatus.ACTIVE
        );

        if (!activeMember) {
            throw new TenantIsolationException("Access denied for tenant: " + tenantId);
        }
    }
}
