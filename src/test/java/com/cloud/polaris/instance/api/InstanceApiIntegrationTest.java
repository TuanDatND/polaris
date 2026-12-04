package com.cloud.polaris.instance.api;

import com.cloud.polaris.instance.repository.InstanceRepository;
import com.cloud.polaris.reconcile.domain.ReconcileRequestStatus;
import com.cloud.polaris.reconcile.repository.ReconcileRequestRepository;
import com.cloud.polaris.reconcile.worker.ReconcileWorker;
import com.cloud.polaris.security.iam.domain.TenantMembership;
import com.cloud.polaris.security.iam.repository.TenantMembershipRepository;
import com.cloud.polaris.security.user.domain.AppUser;
import com.cloud.polaris.security.user.repository.AppUserRepository;
import com.cloud.polaris.tenant.domain.Tenant;
import com.cloud.polaris.tenant.repository.TenantRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "polaris.reconcile.worker-enabled=false")
@AutoConfigureMockMvc
class InstanceApiIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    MockMvc mockMvc;
    @Autowired
    TenantRepository tenantRepository;
    @Autowired
    InstanceRepository instanceRepository;
    @Autowired
    ReconcileRequestRepository reconcileRequestRepository;
    @Autowired
    AppUserRepository appUserRepository;
    @Autowired
    TenantMembershipRepository tenantMembershipRepository;
    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    ReconcileWorker reconcileWorker;

    private AppUser testUser;

    @BeforeEach
    void cleanDatabase() {
        reconcileRequestRepository.deleteAll();
        instanceRepository.deleteAll();
        tenantMembershipRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();

        testUser = appUserRepository.save(
                AppUser.create("api-test-user", "$2a$12$dummyhashvalueforintegrationtest1234567890")
        );
    }

    @Test
    void should_CreateInstance_when_RequestValid() throws Exception {
        Tenant tenant = createTenantWithMembership("tenant-a", 2, 1024, 2);

        mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "nginx-1",
                                  "imageName": "nginx:latest",
                                  "cpu": 1,
                                  "ramMb": 512
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.name").value("nginx-1"))
                .andExpect(jsonPath("$.imageName").value("nginx:latest"))
                .andExpect(jsonPath("$.desiredState").value("RUNNING"))
                .andExpect(jsonPath("$.currentState").value("PENDING"));

        Tenant updatedTenant = tenantRepository.findById(tenant.getId()).orElseThrow();

        assertThat(updatedTenant.getAllocatedCpu()).isEqualTo(1);
        assertThat(updatedTenant.getAllocatedRamMb()).isEqualTo(512);
        assertThat(updatedTenant.getAllocatedInstanceCount()).isEqualTo(1);

        assertThat(reconcileRequestRepository.findAll())
                .singleElement()
                .satisfies(request -> {
                    assertThat(request.getStatus()).isEqualTo(ReconcileRequestStatus.READY);
                    assertThat(request.getRequestedGeneration()).isEqualTo(1L);
                });
    }

    @Test
    void should_RejectCreateInstance_when_QuotaExceeded() throws Exception {
        Tenant tenant = createTenantWithMembership("tenant-a", 1, 512, 1);

        mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "too-big",
                                  "imageName": "nginx:latest",
                                  "cpu": 2,
                                  "ramMb": 1024
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        Tenant updatedTenant = tenantRepository.findById(tenant.getId()).orElseThrow();

        assertThat(updatedTenant.getAllocatedCpu()).isZero();
        assertThat(updatedTenant.getAllocatedRamMb()).isZero();
        assertThat(updatedTenant.getAllocatedInstanceCount()).isZero();
    }

    @Test
    void should_RejectCreateInstance_when_NameDuplicatedInSameTenant() throws Exception {
        Tenant tenant = createTenantWithMembership("tenant-a", 4, 2048, 5);

        String body = """
                {
                  "name": "nginx-1",
                  "imageName": "nginx:latest",
                  "cpu": 1,
                  "ramMb": 512
                }
                """;

        mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));
    }

    @Test
    void should_ReturnValidationError_when_CpuInvalid() throws Exception {
        Tenant tenant = createTenantWithMembership("tenant-a", 2, 1024, 2);

        mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "bad-instance",
                                  "imageName": "nginx:latest",
                                  "cpu": 0,
                                  "ramMb": 512
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void should_GetInstance_when_InstanceBelongsToTenant() throws Exception {
        Tenant tenant = createTenantWithMembership("tenant-a", 2, 1024, 2);

        String response = mockMvc.perform(post("/api/v1/instances")
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "nginx-1",
                                  "imageName": "nginx:latest",
                                  "cpu": 1,
                                  "ramMb": 512
                                }
                                """))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode json = objectMapper.readTree(response);
        UUID instanceId = UUID.fromString(json.get("id").asText());

        mockMvc.perform(get("/api/v1/instances/{id}", instanceId)
                        .with(userJwt())
                        .header("X-Tenant-Id", tenant.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(instanceId.toString()))
                .andExpect(jsonPath("$.desiredState").value("RUNNING"))
                .andExpect(jsonPath("$.currentState").value("PENDING"));
    }

    private Tenant createTenantWithMembership(String name, int cpu, int ramMb, int instanceCount) {
        Tenant tenant = tenantRepository.save(Tenant.create(name, cpu, ramMb, instanceCount));
        tenantMembershipRepository.save(TenantMembership.create(tenant, testUser));
        return tenant;
    }

    private SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor userJwt() {
        return jwt().jwt(j -> j
                .subject(testUser.getId().toString())
                .claim("username", testUser.getUsername()));
    }
}
