package com.cloud.polaris.security.auth.service;

import com.cloud.polaris.security.auth.config.GoogleAuthProperties;
import com.cloud.polaris.security.token.service.InvalidTokenException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class GoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "polaris-google-client-id.apps.googleusercontent.com";

    @Test
    void should_ReturnGoogleUserInfo_whenTokenValid() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties(CLIENT_ID, GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );

        Jwt jwt = buildJwt(
                "https://accounts.google.com",
                List.of(CLIENT_ID),
                "google-sub-123",
                "  Dat.User@Gmail.com ",
                true,
                "Tuan Dat"
        );
        when(decoder.decode("valid-id-token")).thenReturn(jwt);

        GoogleUserInfo userInfo = verifier.verify("valid-id-token");

        assertThat(userInfo.subject()).isEqualTo("google-sub-123");
        assertThat(userInfo.email()).isEqualTo("dat.user@gmail.com");
        assertThat(userInfo.name()).isEqualTo("Tuan Dat");
    }

    @Test
    void should_RejectToken_whenGoogleLoginNotConfigured() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties("", GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );

        assertThatThrownBy(() -> verifier.verify("any-token"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Google login is not configured");
    }

    @Test
    void should_RejectToken_whenDecoderFails() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties(CLIENT_ID, GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );
        when(decoder.decode("tampered")).thenThrow(new JwtException("bad signature"));

        assertThatThrownBy(() -> verifier.verify("tampered"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Invalid Google ID token");
    }

    @Test
    void should_RejectToken_whenIssuerInvalid() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties(CLIENT_ID, GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );
        Jwt jwt = buildJwt(
                "https://evil-issuer.example.com",
                List.of(CLIENT_ID),
                "google-sub-123",
                "user@gmail.com",
                true,
                "User"
        );
        when(decoder.decode("wrong-iss")).thenReturn(jwt);

        assertThatThrownBy(() -> verifier.verify("wrong-iss"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Invalid Google token issuer");
    }

    @Test
    void should_RejectToken_whenAudienceDoesNotMatchClientId() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties(CLIENT_ID, GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );
        Jwt jwt = buildJwt(
                "https://accounts.google.com",
                List.of("other-app-client-id.apps.googleusercontent.com"),
                "google-sub-123",
                "user@gmail.com",
                true,
                "User"
        );
        when(decoder.decode("wrong-aud")).thenReturn(jwt);

        assertThatThrownBy(() -> verifier.verify("wrong-aud"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Invalid Google token audience");
    }

    @Test
    void should_RejectToken_whenEmailNotVerified() {
        JwtDecoder decoder = Mockito.mock(JwtDecoder.class);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(
                new GoogleAuthProperties(CLIENT_ID, GoogleAuthProperties.DEFAULT_JWK_SET_URI),
                decoder
        );
        Jwt jwt = buildJwt(
                "https://accounts.google.com",
                List.of(CLIENT_ID),
                "google-sub-123",
                "user@gmail.com",
                false,
                "User"
        );
        when(decoder.decode("unverified")).thenReturn(jwt);

        assertThatThrownBy(() -> verifier.verify("unverified"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Google account email is not verified");
    }

    private Jwt buildJwt(
            String issuer,
            List<String> audience,
            String subject,
            String email,
            Boolean emailVerified,
            String name
    ) {
        Instant now = Instant.now();
        return new Jwt(
                "token-value",
                now,
                now.plusSeconds(3600),
                Map.of("alg", "RS256"),
                Map.of(
                        "iss", issuer,
                        "aud", audience,
                        "sub", subject,
                        "email", email,
                        "email_verified", emailVerified,
                        "name", name
                )
        );
    }
}
