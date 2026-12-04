package com.cloud.polaris.security.auth.service;

import com.cloud.polaris.security.auth.api.AuthTokenResponse;
import com.cloud.polaris.security.auth.api.GoogleLoginRequest;
import com.cloud.polaris.security.auth.api.LoginRequest;
import com.cloud.polaris.security.auth.api.LogoutRequest;
import com.cloud.polaris.security.auth.api.RefreshTokenRequest;
import com.cloud.polaris.security.token.service.InvalidTokenException;
import com.cloud.polaris.security.token.service.TokenService;
import com.cloud.polaris.security.user.api.RegisterUserRequest;
import com.cloud.polaris.security.user.api.UserResponse;
import com.cloud.polaris.security.user.domain.AppUser;
import com.cloud.polaris.security.user.repository.AppUserRepository;
import com.cloud.polaris.security.user.service.AppUserPrincipal;
import com.cloud.polaris.security.user.service.UserRegistrationService;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AppUserRepository appUserRepository;
    private final UserRegistrationService userRegistrationService;
    private final TokenService tokenService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;

    public UserResponse register(RegisterUserRequest request) {
        return userRegistrationService.register(request);
    }

    public AuthTokenResponse login(LoginRequest request) {
        String normalizedUsername = request.username()
                .trim()
                .toLowerCase(Locale.ROOT);

        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        normalizedUsername,
                        request.password()
                )
        );

        AppUserPrincipal principal = (AppUserPrincipal) authentication.getPrincipal();
        AppUser user = appUserRepository.findById(principal.id())
                .orElseThrow(() -> new InvalidTokenException("User account not found"));

        return AuthTokenResponse.from(tokenService.issueTokenPair(user));
    }

    public AuthTokenResponse loginWithGoogle(GoogleLoginRequest request) {
        GoogleUserInfo googleUser = googleIdTokenVerifier.verify(request.idToken());
        AppUser user = userRegistrationService.findOrCreateGoogleUser(googleUser);
        return AuthTokenResponse.from(tokenService.issueTokenPair(user));
    }

    public AuthTokenResponse refresh(RefreshTokenRequest request) {
        return AuthTokenResponse.from(
                tokenService.rotateRefreshToken(request.refreshToken())
        );
    }

    public void logout(LogoutRequest request) {
        tokenService.revokeRefreshToken(request.refreshToken());
    }
}
