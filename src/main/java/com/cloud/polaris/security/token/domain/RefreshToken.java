package com.cloud.polaris.security.token.domain;

import com.cloud.polaris.security.user.domain.AppUser;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "refresh_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "replaced_by_token_id")
    private UUID replacedByTokenId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static RefreshToken issue(
            AppUser user,
            UUID familyId,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    ) {
        Objects.requireNonNull(user, "user must not be null");
        Objects.requireNonNull(familyId, "familyId must not be null");
        Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");

        if (tokenHash.length() != 64) {
            throw new IllegalArgumentException("Refresh token hash must be 64 hex characters");
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("Refresh token expiry must be after createdAt");
        }

        RefreshToken token = new RefreshToken();
        token.user = user;
        token.familyId = familyId;
        token.tokenHash = tokenHash;
        token.createdAt = createdAt;
        token.expiresAt = expiresAt;
        return token;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return !now.isBefore(expiresAt);
    }

    public void revoke(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.revokedAt == null) {
            this.revokedAt = now;
        }
    }

    public void rotateTo(UUID replacementTokenId, Instant now) {
        Objects.requireNonNull(replacementTokenId, "replacementTokenId must not be null");
        Objects.requireNonNull(now, "now must not be null");
        if (isRevoked()) {
            throw new IllegalStateException("Cannot rotate an already revoked refresh token");
        }
        this.revokedAt = now;
        this.replacedByTokenId = replacementTokenId;
    }
}
