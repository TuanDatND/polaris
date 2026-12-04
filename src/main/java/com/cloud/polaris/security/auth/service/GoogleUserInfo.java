package com.cloud.polaris.security.auth.service;

public record GoogleUserInfo(
        String subject,
        String email,
        String name
) {
}
