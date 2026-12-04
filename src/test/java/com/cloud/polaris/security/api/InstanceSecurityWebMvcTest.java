package com.cloud.polaris.security.api;

import com.cloud.polaris.common.exception.GlobalExceptionHandler;
import com.cloud.polaris.instance.api.InstanceController;
import com.cloud.polaris.instance.api.InstanceResponse;
import com.cloud.polaris.instance.domain.CurrentState;
import com.cloud.polaris.instance.domain.DesiredState;
import com.cloud.polaris.instance.service.InstanceCommandService;
import com.cloud.polaris.instance.service.InstanceQueryService;
import com.cloud.polaris.reconcile.domain.ProviderObservedState;
import com.cloud.polaris.security.config.JwtConfig;
import com.cloud.polaris.security.config.SecurityConfig;
import com.cloud.polaris.security.iam.domain.MembershipStatus;
import com.cloud.polaris.security.iam.repository.TenantMembershipRepository;
import com.cloud.polaris.security.iam.service.TenantAccessService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = InstanceController.class)
@Import({
        SecurityConfig.class,
        JwtConfig.class,
        TenantAccessService.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "jwt.issuer=polaris",
        "jwt.secret=polaris-webmvc-test-secret-key-at-least-32-bytes!",
        "jwt.access-token-ttl=15m",
        "jwt.refresh-token-ttl=7d"
})
class InstanceSecurityWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @MockitoBean
    private InstanceQueryService instanceQueryService;

    @MockitoBean
    private InstanceCommandService instanceCommandService;

    @MockitoBean
    private TenantMembershipRepository tenantMembershipRepository;

    @Test
    void should_Return401_whenAuthorizationHeaderMissing() throws Exception {
        mockMvc.perform(get("/api/v1/instances/{id}", UUID.randomUUID())
                        .header("X-Tenant-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(instanceQueryService);
    }

    @Test
    void should_Return401_whenBearerTokenInvalid() throws Exception {
        mockMvc.perform(get("/api/v1/instances/{id}", UUID.randomUUID())
                        .header("Authorization", "Bearer invalid.jwt.token")
                        .header("X-Tenant-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(instanceQueryService);
    }

    @Test
    void should_Return403_whenAuthenticatedUserLacksActiveTenantMembership() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID otherTenantId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        String token = signAccessToken(userId, "user-a");

        when(tenantMembershipRepository.existsByUser_IdAndTenant_IdAndStatus(
                userId, otherTenantId, MembershipStatus.ACTIVE
        )).thenReturn(false);

        mockMvc.perform(get("/api/v1/instances/{id}", instanceId)
                        .header("Authorization", "Bearer " + token)
                        .header("X-Tenant-Id", otherTenantId.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TENANT_ACCESS_DENIED"));

        verifyNoInteractions(instanceQueryService);
    }

    @Test
    void should_Return200_whenAuthenticatedUserHasActiveTenantMembership() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        String token = signAccessToken(userId, "user-a");

        when(tenantMembershipRepository.existsByUser_IdAndTenant_IdAndStatus(
                userId, tenantId, MembershipStatus.ACTIVE
        )).thenReturn(true);

        InstanceResponse response = new InstanceResponse(
                instanceId,
                tenantId,
                "web-01",
                "nginx:alpine",
                1,
                256,
                DesiredState.RUNNING,
                CurrentState.RUNNING,
                "container-123",
                null,
                1L,
                1L,
                ProviderObservedState.RUNNING,
                Instant.now(),
                true,
                false,
                Instant.now(),
                Instant.now()
        );
        when(instanceQueryService.getInstance(tenantId, instanceId)).thenReturn(response);

        mockMvc.perform(get("/api/v1/instances/{id}", instanceId)
                        .header("Authorization", "Bearer " + token)
                        .header("X-Tenant-Id", tenantId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(instanceId.toString()))
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()))
                .andExpect(jsonPath("$.name").value("web-01"));
    }

    private String signAccessToken(UUID userId, String username) {
        Instant now = Instant.now();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("polaris")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(900))
                .subject(userId.toString())
                .claim("username", username)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
