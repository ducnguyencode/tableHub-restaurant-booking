package com.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// No role or status field: clients can never pick their own privileges.
public record RegisterRequest(
    @NotBlank(message = "Full name must not be blank")
    @Size(max = 150, message = "Full name must be at most 150 characters")
    String fullName,

    @NotBlank(message = "Email must not be blank")
    @Email(message = "Email is invalid")
    @Size(max = 255, message = "Email must be at most 255 characters")
    String email,

    @NotBlank(message = "Password must not be blank")
    @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
    String password,

    @Pattern(regexp = "^$|^[0-9+()\\-\\s]{8,20}$", message = "Phone number is invalid")
    String phone,

    @Size(max = 255, message = "Device info must be at most 255 characters")
    String deviceInfo
) {
}
