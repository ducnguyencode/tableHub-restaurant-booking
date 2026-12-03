package com.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
    @NotBlank(message = "Email must not be blank") String email,
    @NotBlank(message = "Password must not be blank") String password,
    @Size(max = 255, message = "Device info must be at most 255 characters") String deviceInfo
) {
}
