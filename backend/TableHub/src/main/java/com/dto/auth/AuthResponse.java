package com.dto.auth;

import com.dto.me.ProfileResponse;

public record AuthResponse(String accessToken, String refreshToken, String tokenType, long expiresInSeconds,
                           ProfileResponse user) {

    public static AuthResponse bearer(String accessToken, String refreshToken, long expiresInSeconds,
                                      ProfileResponse user) {
        return new AuthResponse(accessToken, refreshToken, "Bearer", expiresInSeconds, user);
    }
}
