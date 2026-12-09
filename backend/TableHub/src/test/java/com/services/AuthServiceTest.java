package com.services;

import com.common.ApiException;
import com.dto.auth.AuthResponse;
import com.dto.auth.LoginRequest;
import com.dto.auth.LogoutRequest;
import com.dto.auth.RefreshRequest;
import com.dto.auth.RegisterRequest;
import com.dto.me.ProfileResponse;
import com.entities.User;
import com.repositories.UserRepository;
import com.security.JwtService;
import com.services.auth.AuthService;
import com.services.auth.RefreshTokenService;
import com.services.device.UserDeviceService;
import com.services.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private static final String PASSWORD = "correct-horse-battery";

    private UserRepository users;
    private RefreshTokenService refreshTokens;
    private UserService userService;
    private UserDeviceService devices;
    private PasswordEncoder encoder;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        refreshTokens = mock(RefreshTokenService.class);
        userService = mock(UserService.class);
        devices = mock(UserDeviceService.class);
        encoder = new BCryptPasswordEncoder(4);
        JwtService jwt = new JwtService("0123456789-0123456789-0123456789-ab", 15);
        service = new AuthService(users, encoder, jwt, refreshTokens, userService, devices);

        when(refreshTokens.issue(any(User.class), any())).thenReturn("raw-refresh-token");
        when(userService.toProfile(any(User.class)))
            .thenReturn(new ProfileResponse(1L, "Test User", "test@example.com", null, null, "USER", false, List.of()));
    }

    private User storedUser(String status) {
        Date now = new Date();
        User user = new User("Test User", "test@example.com", encoder.encode(PASSWORD), "USER", status, 0, false, now, now);
        user.setId(1L);
        return user;
    }

    private static RegisterRequest registration(String email) {
        return new RegisterRequest("  Test User ", email, PASSWORD, "", null);
    }

    @Test
    void registerNormalizesEmailAndCreatesPlainUser() {
        when(users.existsByEmail("test@example.com")).thenReturn(false);
        when(users.saveAndFlush(any(User.class))).thenAnswer(call -> call.getArgument(0));

        AuthResponse response = service.register(registration("  Test@Example.COM "));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertEquals("test@example.com", saved.getValue().getEmail());
        assertEquals("Test User", saved.getValue().getFullName());
        assertEquals("USER", saved.getValue().getPlatformRole());
        assertEquals("ACTIVE", saved.getValue().getStatus());
        assertNotNull(response.accessToken());
        assertEquals("raw-refresh-token", response.refreshToken());
    }

    @Test
    void registerRejectsAnEmailThatIsAlreadyTaken() {
        when(users.existsByEmail("test@example.com")).thenReturn(true);

        ApiException ex = assertThrows(ApiException.class, () -> service.register(registration("test@example.com")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(users, never()).saveAndFlush(any(User.class));
    }

    @Test
    void registerRejectsAPasswordLongerThanBcryptCanUse() {
        // 25 x 3 bytes = 75 bytes, although only 25 characters
        RegisterRequest request = new RegisterRequest("Test User", "test@example.com", "ế".repeat(25), null, null);

        ApiException ex = assertThrows(ApiException.class, () -> service.register(request));

        assertEquals("PASSWORD_TOO_LONG", ex.getErrorCode());
    }

    @Test
    void loginWithTheRightPasswordIssuesTokens() {
        when(users.findByEmail("test@example.com")).thenReturn(Optional.of(storedUser("ACTIVE")));

        AuthResponse response = service.login(new LoginRequest("Test@Example.com", PASSWORD, "laptop"));

        assertNotNull(response.accessToken());
        assertEquals("Bearer", response.tokenType());
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() {
        when(users.findByEmail("test@example.com")).thenReturn(Optional.of(storedUser("ACTIVE")));
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        ApiException wrongPassword = assertThrows(ApiException.class,
            () -> service.login(new LoginRequest("test@example.com", "not-the-password", null)));
        ApiException unknownEmail = assertThrows(ApiException.class,
            () -> service.login(new LoginRequest("nobody@example.com", PASSWORD, null)));

        assertEquals(HttpStatus.UNAUTHORIZED, wrongPassword.getStatus());
        assertEquals(wrongPassword.getErrorCode(), unknownEmail.getErrorCode());
    }

    @Test
    void lockedAccountCannotLogIn() {
        when(users.findByEmail("test@example.com")).thenReturn(Optional.of(storedUser("LOCKED")));

        ApiException ex = assertThrows(ApiException.class,
            () -> service.login(new LoginRequest("test@example.com", PASSWORD, null)));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("ACCOUNT_LOCKED", ex.getErrorCode());
    }

    @Test
    void refreshForALockedAccountRevokesEverySession() {
        when(refreshTokens.consume("old-token")).thenReturn(storedUser("LOCKED"));

        assertThrows(ApiException.class, () -> service.refresh(new RefreshRequest("old-token")));

        verify(refreshTokens).revokeAllForUser(1L);
    }

    @Test
    void logoutRemovesTheDeviceOfTheSessionOwner() {
        when(refreshTokens.revoke("token")).thenReturn(Optional.of(5L));

        service.logout(new LogoutRequest("token", "fcm-123"));

        verify(devices).unregister(5L, "fcm-123");
    }

    @Test
    void logoutWithoutFcmTokenLeavesDevicesAlone() {
        when(refreshTokens.revoke("token")).thenReturn(Optional.of(5L));

        service.logout(new LogoutRequest("token", null));

        verify(devices, never()).unregister(any(), any());
    }
}
