package com.cloud.polaris.tenant.service;

import com.cloud.polaris.common.exception.DuplicateResourceException;
import com.cloud.polaris.common.exception.ResourceNotFoundException;
import com.cloud.polaris.security.iam.domain.MembershipStatus;
import com.cloud.polaris.security.iam.domain.TenantMembership;
import com.cloud.polaris.security.iam.repository.TenantMembershipRepository;
import com.cloud.polaris.security.user.domain.AppUser;
import com.cloud.polaris.security.user.repository.AppUserRepository;
import com.cloud.polaris.tenant.api.CreateTenantRequest;
import com.cloud.polaris.tenant.api.TenantResponse;
import com.cloud.polaris.tenant.domain.Tenant;
import com.cloud.polaris.tenant.repository.TenantRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TenantService {

    private final TenantRepository tenantRepository;
    private final AppUserRepository appUserRepository;
    private final TenantMembershipRepository tenantMembershipRepository;

    @Transactional
    public TenantResponse createTenant(UUID ownerUserId, CreateTenantRequest request) {
        AppUser owner = appUserRepository.findById(ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + ownerUserId));

        if (tenantRepository.existsByUsername(request.username())) {
            throw new DuplicateResourceException(request.username());
        }

        Tenant tenant = tenantRepository.save(Tenant.create(
                request.username(),
                request.quotaCpu(),
                request.quotaRamMb(),
                request.quotaInstanceCount()
        ));

        tenantMembershipRepository.save(TenantMembership.create(tenant, owner));
        return TenantResponse.from(tenant);
    }

    @Transactional(readOnly = true)
    public List<TenantResponse> listTenantsForUser(UUID userId) {
        return tenantMembershipRepository
                .findByUserIdAndStatusWithTenant(userId, MembershipStatus.ACTIVE)
                .stream()
                .map(membership -> TenantResponse.from(membership.getTenant()))
                .toList();
    }
}
