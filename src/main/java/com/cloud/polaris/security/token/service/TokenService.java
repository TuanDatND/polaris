package com.cloud.polaris.security.token.service;

import com.cloud.polaris.security.config.JwtProperties;
import com.cloud.polaris.security.token.domain.RefreshToken;
import com.cloud.polaris.security.token.repository.RefreshTokenRepository;
import com.cloud.polaris.security.user.domain.AppUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TokenService {

    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;
    private final RefreshTokenRepository refreshTokenRepository;

    @Transactional
    public TokenPair issueTokenPair(AppUser user) {
        Objects.requireNonNull(user, "user must not be null");
        if (user.getId() == null) {
            throw new IllegalArgumentException("User must be persisted before issuing tokens");
        }
        if (!user.isEnabled()) {
            throw new InvalidTokenException("User account is disabled");
        }

        Instant now = Instant.now();
        UUID familyId = UUID.randomUUID();
        String rawRefreshToken = generateOpaqueToken();

        refreshTokenRepository.save(RefreshToken.issue(
                user,
                familyId,
                hashToken(rawRefreshToken),
                now,
                now.plus(jwtProperties.refreshTokenTtl())
        ));

        String accessToken = encodeAccessToken(user, now);
        return TokenPair.bearer(accessToken, rawRefreshToken, jwtProperties.accessTokenTtl());
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public TokenPair rotateRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidTokenException("Invalid refresh token");
        }

        Instant now = Instant.now();
        String tokenHash = hashToken(rawRefreshToken);

        RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        if (existing.isRevoked()) {
            log.warn(
                    "Refresh token reuse detected for user {} in family {}; revoking entire family",
                    existing.getUser().getId(),
                    existing.getFamilyId()
            );
            refreshTokenRepository.revokeFamily(existing.getFamilyId(), now);
            throw new InvalidTokenException("Refresh token has been revoked");
        }

        AppUser user = existing.getUser();
        if (existing.isExpired(now) || !user.isEnabled()) {
            existing.revoke(now);
            throw new InvalidTokenException("Refresh token is expired or user is disabled");
        }

        String newRawRefreshToken = generateOpaqueToken();
        RefreshToken replacement = refreshTokenRepository.saveAndFlush(RefreshToken.issue(
                user,
                existing.getFamilyId(),
                hashToken(newRawRefreshToken),
                now,
                now.plus(jwtProperties.refreshTokenTtl())
        ));

        existing.rotateTo(replacement.getId(), now);

        String accessToken = encodeAccessToken(user, now);
        return TokenPair.bearer(accessToken, newRawRefreshToken, jwtProperties.accessTokenTtl());
    }

    @Transactional
    public void revokeRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }

        refreshTokenRepository.findByTokenHashForUpdate(hashToken(rawRefreshToken))
                .ifPresent(token -> token.revoke(Instant.now()));
    }

    public String hashToken(String rawToken) {
        Objects.requireNonNull(rawToken, "rawToken must not be null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm is not available", exception);
        }
    }

    private String encodeAccessToken(AppUser user, Instant now) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenTtl()))
                .subject(user.getId().toString())
                .claim("username", user.getUsername())
                .build();

        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
                .getTokenValue();
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
