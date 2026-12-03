package com.dto.me;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// PATCH semantics: null means "leave unchanged", empty phone/avatarUrl clears the value.
public record UpdateProfileRequest(
    @Size(max = 150, message = "Full name must be at most 150 characters")
    @Pattern(regexp = ".*\\S.*", message = "Full name must not be blank")
    String fullName,

    @Pattern(regexp = "^$|^[0-9+()\\-\\s]{8,20}$", message = "Phone number is invalid")
    String phone,

    @Size(max = 1000, message = "Avatar URL must be at most 1000 characters")
    String avatarUrl
) {
}
