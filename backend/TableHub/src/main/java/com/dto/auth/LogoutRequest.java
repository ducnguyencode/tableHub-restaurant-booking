package com.dto.auth;

import jakarta.validation.constraints.NotBlank;

public record LogoutRequest(
    @NotBlank(message = "Refresh token must not be blank") String refreshToken,
    String fcmToken
) {
}
