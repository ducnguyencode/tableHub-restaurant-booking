package com.dto.me;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterDeviceRequest(
    @NotBlank(message = "FCM token must not be blank")
    @Size(max = 512, message = "FCM token must be at most 512 characters")
    String fcmToken,

    @NotBlank(message = "Platform is required (WEB, ANDROID or IOS)")
    @Pattern(regexp = "WEB|ANDROID|IOS", message = "Platform must be WEB, ANDROID or IOS")
    String platform
) {
}
