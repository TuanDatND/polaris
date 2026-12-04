package com.cloud.polaris.security.auth.service;

import com.cloud.polaris.security.auth.config.GoogleAuthProperties;
import com.cloud.polaris.security.token.service.InvalidTokenException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

@Component
public class GoogleIdTokenVerifier {

    private static final Set<String> ALLOWED_ISSUERS = Set.of(
            "https://accounts.google.com",
            "accounts.google.com"
    );

    private final GoogleAuthProperties properties;
    private final JwtDecoder googleJwtDecoder;

    @Autowired
    public GoogleIdTokenVerifier(GoogleAuthProperties properties) {
        this(
                properties,
                NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri()).build()
        );
    }

    GoogleIdTokenVerifier(GoogleAuthProperties properties, JwtDecoder googleJwtDecoder) {
        this.properties = properties;
        this.googleJwtDecoder = googleJwtDecoder;
    }

    public GoogleUserInfo verify(String idToken) {
        if (!properties.isEnabled()) {
            throw new InvalidTokenException("Google login is not configured");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new InvalidTokenException("Google ID token must not be blank");
        }

        Jwt jwt;
        try {
            jwt = googleJwtDecoder.decode(idToken);
        } catch (JwtException exception) {
            throw new InvalidTokenException("Invalid Google ID token");
        }

        String issuer = jwt.getClaimAsString("iss");
        if (issuer == null || !ALLOWED_ISSUERS.contains(issuer)) {
            throw new InvalidTokenException("Invalid Google token issuer");
        }

        List<String> audiences = jwt.getAudience();
        if (audiences == null || !audiences.contains(properties.clientId())) {
            throw new InvalidTokenException("Invalid Google token audience");
        }

        Boolean emailVerified = jwt.getClaimAsBoolean("email_verified");
        if (!Boolean.TRUE.equals(emailVerified)) {
            throw new InvalidTokenException("Google account email is not verified");
        }

        String subject = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        if (subject == null || subject.isBlank() || email == null || email.isBlank()) {
            throw new InvalidTokenException("Google ID token missing required claims");
        }

        return new GoogleUserInfo(
                subject,
                email.trim().toLowerCase(Locale.ROOT),
                jwt.getClaimAsString("name")
        );
    }
}
