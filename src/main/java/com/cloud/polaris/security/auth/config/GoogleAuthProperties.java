package com.cloud.polaris.security.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "security.google")
public record GoogleAuthProperties(
        String clientId,
        String jwkSetUri
) {
    public static final String DEFAULT_JWK_SET_URI = "https://www.googleapis.com/oauth2/v3/certs";

    public GoogleAuthProperties {
        if (jwkSetUri == null || jwkSetUri.isBlank()) {
            jwkSetUri = DEFAULT_JWK_SET_URI;
        }
    }

    public boolean isEnabled() {
        return clientId != null && !clientId.isBlank();
    }
}
