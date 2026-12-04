package com.cloud.polaris.security.token.service;

import com.cloud.polaris.security.config.JwtConfig;
import com.cloud.polaris.security.config.JwtProperties;
import com.cloud.polaris.security.token.domain.RefreshToken;
import com.cloud.polaris.security.token.repository.RefreshTokenRepository;
import com.cloud.polaris.security.user.domain.AppUser;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TokenServiceTest {

    private static final String TEST_SECRET = "polaris-unit-test-secret-key-at-least-32-bytes!";

    private JwtProperties jwtProperties;
    private JwtDecoder jwtDecoder;
    private RefreshTokenRepository refreshTokenRepository;
    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties(
                "polaris",
                TEST_SECRET,
                Duration.ofMinutes(15),
                Duration.ofDays(7)
        );
        JwtConfig jwtConfig = new JwtConfig();
        JwtEncoder jwtEncoder = jwtConfig.polarisJwtEncoder(jwtProperties);
        jwtDecoder = jwtConfig.polarisJwtDecoder(jwtProperties);
        refreshTokenRepository = Mockito.mock(RefreshTokenRepository.class);
        tokenService = new TokenService(jwtEncoder, jwtProperties, refreshTokenRepository);
    }

    @Test
    void should_RejectInvalidJwtProperties() {
        assertThatThrownBy(() -> new JwtProperties(
                "polaris",
                "too-short-secret-31-bytes-12345",
                Duration.ofMinutes(15),
                Duration.ofDays(7)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 bytes");

        assertThatThrownBy(() -> new JwtProperties(
                "polaris",
                TEST_SECRET,
                Duration.ofHours(1),
                Duration.ofMinutes(30)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longer than");
    }

    @Test
    void should_IssueValidSignedAccessJwt_andStoreHashedRefreshToken() {
        AppUser user = persistedUser("dat", true);
        when(refreshTokenRepository.save(any(RefreshToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TokenPair pair = tokenService.issueTokenPair(user);

        assertThat(pair.tokenType()).isEqualTo("Bearer");
        assertThat(pair.expiresInSeconds()).isEqualTo(900L);
        assertThat(pair.refreshToken()).isNotBlank();

        Jwt decoded = jwtDecoder.decode(pair.accessToken());
        assertThat(decoded.getSubject()).isEqualTo(user.getId().toString());
        assertThat(decoded.getClaimAsString("username")).isEqualTo("dat");
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("polaris");

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());
        RefreshToken saved = captor.getValue();
        assertThat(saved.getTokenHash()).hasSize(64);
        assertThat(saved.getTokenHash()).isNotEqualTo(pair.refreshToken());
        assertThat(saved.getTokenHash()).isEqualTo(tokenService.hashToken(pair.refreshToken()));
        assertThat(saved.isRevoked()).isFalse();
    }

    @Test
    void should_RotateRefreshToken_andLinkOldTokenToReplacement() {
        AppUser user = persistedUser("dat", true);
        UUID familyId = UUID.randomUUID();
        String rawOldToken = "valid-raw-refresh-token-value";
        String oldHash = tokenService.hashToken(rawOldToken);

        RefreshToken existing = RefreshToken.issue(
                user,
                familyId,
                oldHash,
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(3600)
        );
        UUID replacementId = UUID.randomUUID();

        when(refreshTokenRepository.findByTokenHashForUpdate(oldHash))
                .thenReturn(Optional.of(existing));
        when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class)))
                .thenAnswer(invocation -> {
                    RefreshToken replacement = invocation.getArgument(0);
                    ReflectionTestUtils.setField(replacement, "id", replacementId);
                    return replacement;
                });

        TokenPair rotated = tokenService.rotateRefreshToken(rawOldToken);

        assertThat(rotated.refreshToken()).isNotEqualTo(rawOldToken);
        assertThat(existing.isRevoked()).isTrue();
        assertThat(existing.getReplacedByTokenId()).isEqualTo(replacementId);

        Jwt decoded = jwtDecoder.decode(rotated.accessToken());
        assertThat(decoded.getSubject()).isEqualTo(user.getId().toString());
    }

    @Test
    void should_RevokeEntireFamily_whenRevokedRefreshTokenIsReused() {
        AppUser user = persistedUser("dat", true);
        UUID familyId = UUID.randomUUID();
        String rawReusedToken = "reused-refresh-token-value";
        String hash = tokenService.hashToken(rawReusedToken);

        RefreshToken revoked = RefreshToken.issue(
                user,
                familyId,
                hash,
                Instant.now().minusSeconds(120),
                Instant.now().plusSeconds(3600)
        );
        revoked.revoke(Instant.now().minusSeconds(30));

        when(refreshTokenRepository.findByTokenHashForUpdate(hash))
                .thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> tokenService.rotateRefreshToken(rawReusedToken))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Refresh token has been revoked");

        verify(refreshTokenRepository).revokeFamily(eq(familyId), any(Instant.class));
    }

    @Test
    void should_RejectAndRevoke_whenRefreshTokenIsExpired() {
        AppUser user = persistedUser("dat", true);
        String rawExpiredToken = "expired-refresh-token-value";
        String hash = tokenService.hashToken(rawExpiredToken);

        RefreshToken expired = RefreshToken.issue(
                user,
                UUID.randomUUID(),
                hash,
                Instant.now().minusSeconds(120),
                Instant.now().minusSeconds(10)
        );
        when(refreshTokenRepository.findByTokenHashForUpdate(hash))
                .thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> tokenService.rotateRefreshToken(rawExpiredToken))
                .isInstanceOf(InvalidTokenException.class);

        assertThat(expired.isRevoked()).isTrue();
    }

    @Test
    void should_RevokeRefreshTokenIdempotently_onLogout() {
        AppUser user = persistedUser("dat", true);
        String rawToken = "logout-refresh-token-value";
        String hash = tokenService.hashToken(rawToken);

        RefreshToken active = RefreshToken.issue(
                user,
                UUID.randomUUID(),
                hash,
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(3600)
        );
        when(refreshTokenRepository.findByTokenHashForUpdate(hash))
                .thenReturn(Optional.of(active));

        tokenService.revokeRefreshToken(rawToken);
        assertThat(active.isRevoked()).isTrue();

        tokenService.revokeRefreshToken("   ");
    }

    private AppUser persistedUser(String username, boolean enabled) {
        AppUser user = AppUser.create(username, "$2a$12$dummyhashvalueforunitestingonly1234567890");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(user, "enabled", enabled);
        return user;
    }
}
