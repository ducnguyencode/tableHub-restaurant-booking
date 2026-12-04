package com.services.auth;

import com.common.ApiException;
import com.dto.auth.AuthResponse;
import com.dto.auth.LoginRequest;
import com.dto.auth.LogoutRequest;
import com.dto.auth.RefreshRequest;
import com.dto.auth.RegisterRequest;
import com.entities.User;
import com.repositories.UserRepository;
import com.security.JwtService;
import com.security.PasswordPolicy;
import com.services.device.UserDeviceService;
import com.services.user.UserService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final RefreshTokenService refreshTokens;
    private final UserService userService;
    private final UserDeviceService devices;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt,
                       RefreshTokenService refreshTokens, UserService userService, UserDeviceService devices) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.refreshTokens = refreshTokens;
        this.userService = userService;
        this.devices = devices;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        PasswordPolicy.requireFitsBcrypt(request.password());
        String email = normalize(request.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email is already registered");
        }
        Date now = new Date();
        User user = new User(request.fullName().trim(), email, encoder.encode(request.password()),
            "USER", "ACTIVE", 0, false, now, now);
        user.setPhone(blankToNull(request.phone()));
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email is already registered");
        }
        return issue(user, request.deviceInfo());
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmail(normalize(request.email()))
            .filter(u -> PasswordPolicy.fitsBcrypt(request.password())
                && encoder.matches(request.password(), u.getPasswordHash()))
            .orElseThrow(() -> ApiException.unauthorized("BAD_CREDENTIALS", "Email or password is incorrect"));
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw ApiException.forbidden("ACCOUNT_LOCKED", "This account has been locked");
        }
        return issue(user, request.deviceInfo());
    }

    // keep the token revocations even when we end up throwing
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse refresh(RefreshRequest request) {
        User user = refreshTokens.consume(request.refreshToken());
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            refreshTokens.revokeAllForUser(user.getId());
            throw ApiException.forbidden("ACCOUNT_LOCKED", "This account has been locked");
        }
        return issue(user, null);
    }

    @Transactional
    public void logout(LogoutRequest request) {
        refreshTokens.revoke(request.refreshToken()).ifPresent(userId -> {
            if (request.fcmToken() != null && !request.fcmToken().isBlank()) {
                devices.unregister(userId, request.fcmToken());
            }
        });
    }

    private AuthResponse issue(User user, String deviceInfo) {
        String access = jwt.generateAccessToken(user);
        String refresh = refreshTokens.issue(user, deviceInfo);
        return AuthResponse.bearer(access, refresh, jwt.accessTtlSeconds(), userService.toProfile(user));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
