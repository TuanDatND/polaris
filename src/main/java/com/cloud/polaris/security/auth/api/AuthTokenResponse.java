package com.cloud.polaris.security.auth.api;

import com.cloud.polaris.security.token.service.TokenPair;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds
) {
    public static AuthTokenResponse from(TokenPair tokenPair) {
        return new AuthTokenResponse(
                tokenPair.accessToken(),
                tokenPair.refreshToken(),
                tokenPair.tokenType(),
                tokenPair.expiresInSeconds()
        );
    }
}
