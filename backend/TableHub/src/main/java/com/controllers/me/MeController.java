package com.controllers.me;

import com.dto.PageResponse;
import com.dto.me.ChangePasswordRequest;
import com.dto.me.MarkNotificationsReadRequest;
import com.dto.me.NotificationResponse;
import com.dto.me.ProfileResponse;
import com.dto.me.RegisterDeviceRequest;
import com.dto.me.UpdateProfileRequest;
import com.security.AuthenticatedUser;
import com.services.device.UserDeviceService;
import com.services.notification.NotificationService;
import com.services.user.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final UserService userService;
    private final UserDeviceService deviceService;
    private final NotificationService notificationService;

    public MeController(UserService userService, UserDeviceService deviceService,
                        NotificationService notificationService) {
        this.userService = userService;
        this.deviceService = deviceService;
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<ProfileResponse> me(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(userService.getProfile(user.getId()));
    }

    @PatchMapping
    public ResponseEntity<ProfileResponse> update(@AuthenticationPrincipal AuthenticatedUser user,
                                                  @Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok(userService.updateProfile(user.getId(), request));
    }

    @PatchMapping("/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(user.getId(), request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/devices")
    public ResponseEntity<Void> registerDevice(@AuthenticationPrincipal AuthenticatedUser user,
                                               @Valid @RequestBody RegisterDeviceRequest request) {
        deviceService.register(user.getId(), request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/notifications")
    public ResponseEntity<PageResponse<NotificationResponse>> notifications(
        @AuthenticationPrincipal AuthenticatedUser user,
        @RequestParam(defaultValue = "false") boolean unreadOnly,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(notificationService.list(user.getId(), unreadOnly, page, size));
    }

    @PatchMapping("/notifications")
    public ResponseEntity<Map<String, Integer>> markNotificationsRead(
        @AuthenticationPrincipal AuthenticatedUser user,
        @RequestBody MarkNotificationsReadRequest request) {
        return ResponseEntity.ok(Map.of("updated", notificationService.markRead(user.getId(), request)));
    }
}
