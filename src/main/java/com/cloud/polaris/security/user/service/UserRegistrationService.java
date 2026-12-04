package com.cloud.polaris.security.user.service;

import com.cloud.polaris.common.exception.DuplicateResourceException;
import com.cloud.polaris.common.exception.ResourceNotFoundException;
import com.cloud.polaris.security.iam.domain.TenantMembership;
import com.cloud.polaris.security.iam.repository.TenantMembershipRepository;
import com.cloud.polaris.security.user.api.RegisterUserRequest;
import com.cloud.polaris.security.user.api.UserResponse;
import com.cloud.polaris.security.user.domain.AppUser;
import com.cloud.polaris.security.user.repository.AppUserRepository;
import com.cloud.polaris.tenant.domain.Tenant;
import com.cloud.polaris.tenant.repository.TenantRepository;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserRegistrationService {

    private final AppUserRepository appUserRepository;
    private final TenantRepository tenantRepository;
    private final TenantMembershipRepository tenantMembershipRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserResponse register(RegisterUserRequest request) {
        String normalizedUsername = request.username()
                .trim()
                .toLowerCase(Locale.ROOT);

        if (appUserRepository.existsByUsername(normalizedUsername)) {
            throw new DuplicateResourceException("Username has already been registered");
        }

        Tenant tenant = resolveOrCreateTenant(request.tenantId(), normalizedUsername);

        String encodedPassword = passwordEncoder.encode(request.password());
        AppUser user = appUserRepository.save(AppUser.create(normalizedUsername, encodedPassword));

        TenantMembership membership = TenantMembership.create(tenant, user);
        tenantMembershipRepository.save(membership);

        return UserResponse.from(user, tenant);
    }

    public Tenant createPersonalTenant(String baseUsername) {
        String candidate = baseUsername;
        if (tenantRepository.existsByUsername(candidate)) {
            candidate = baseUsername + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
        return tenantRepository.save(Tenant.create(candidate, null, null, null));
    }

    private Tenant resolveOrCreateTenant(UUID tenantId, String normalizedUsername) {
        if (tenantId != null) {
            return tenantRepository.findById(tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Tenant not found: " + tenantId));
        }
        return createPersonalTenant(normalizedUsername);
    }
}
