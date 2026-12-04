package com.cloud.polaris.security.user.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "app_users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "username", nullable = false, unique = true, length = 100)
    private String username;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "google_sub", unique = true, length = 255)
    private String googleSub;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    public static AppUser create(String username, String passwordHash) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username must not be blank");
        }
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalArgumentException("Password hash must not be blank");
        }

        AppUser user = new AppUser();
        user.username = username;
        user.passwordHash = passwordHash;
        user.enabled = true;
        return user;
    }

    public static AppUser createGoogleUser(String username, String email, String googleSub) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username must not be blank");
        }
        if (googleSub == null || googleSub.isBlank()) {
            throw new IllegalArgumentException("Google subject must not be blank");
        }

        AppUser user = new AppUser();
        user.username = username;
        user.email = email;
        user.googleSub = googleSub;
        user.enabled = true;
        return user;
    }

    public void linkGoogleAccount(String googleSub, String email) {
        Objects.requireNonNull(googleSub, "googleSub must not be null");
        if (googleSub.isBlank()) {
            throw new IllegalArgumentException("Google subject must not be blank");
        }
        if (this.googleSub != null && !this.googleSub.equals(googleSub)) {
            throw new IllegalStateException("User is already linked to a different Google account");
        }
        this.googleSub = googleSub;
        if (email != null && !email.isBlank()) {
            this.email = email;
        }
    }
}
