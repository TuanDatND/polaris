package com.cloud.polaris.security.iam.repository;

import com.cloud.polaris.security.iam.domain.MembershipStatus;
import com.cloud.polaris.security.iam.domain.TenantMembership;
import com.cloud.polaris.security.iam.domain.id.MembershipId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TenantMembershipRepository extends JpaRepository<TenantMembership, MembershipId> {

    boolean existsByUser_IdAndTenant_IdAndStatus(UUID userId, UUID tenantId, MembershipStatus status);

    List<TenantMembership> findByUser_IdAndStatus(UUID userId, MembershipStatus status);

    @Query("""
            select m
            from TenantMembership m
            join fetch m.tenant
            where m.user.id = :userId
              and m.status = :status
            """)
    List<TenantMembership> findByUserIdAndStatusWithTenant(
            @Param("userId") UUID userId,
            @Param("status") MembershipStatus status
    );
}
