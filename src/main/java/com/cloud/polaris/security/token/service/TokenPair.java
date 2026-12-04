package com.cloud.polaris.security.token.service;

import java.time.Duration;

public record TokenPair(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds
) {
    public static TokenPair bearer(
            String accessToken,
            String refreshToken,
            Duration accessTokenTtl
    ) {
        return new TokenPair(
                accessToken,
                refreshToken,
                "Bearer",
                accessTokenTtl.toSeconds()
        );
    }
}
