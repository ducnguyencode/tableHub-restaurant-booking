package com.services.user;

import com.common.ApiException;
import com.dto.me.ChangePasswordRequest;
import com.dto.me.ProfileResponse;
import com.dto.me.UpdateProfileRequest;
import com.entities.User;
import com.repositories.RestaurantMembershipRepository;
import com.repositories.UserRepository;
import com.security.PasswordPolicy;
import com.services.auth.RefreshTokenService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

@Service
public class UserService {

    private final UserRepository users;
    private final RestaurantMembershipRepository memberships;
    private final PasswordEncoder encoder;
    private final RefreshTokenService refreshTokens;

    public UserService(UserRepository users, RestaurantMembershipRepository memberships,
                       PasswordEncoder encoder, RefreshTokenService refreshTokens) {
        this.users = users;
        this.memberships = memberships;
        this.encoder = encoder;
        this.refreshTokens = refreshTokens;
    }

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(Long userId) {
        return toProfile(load(userId));
    }

    @Transactional
    public ProfileResponse updateProfile(Long userId, UpdateProfileRequest request) {
        User user = load(userId);
        if (request.fullName() != null) {
            user.setFullName(request.fullName().trim());
        }
        if (request.phone() != null) {
            user.setPhone(blankToNull(request.phone()));
        }
        if (request.avatarUrl() != null) {
            user.setAvatarUrl(blankToNull(request.avatarUrl()));
        }
        user.setUpdatedAt(new Date());
        return toProfile(user);
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        PasswordPolicy.requireFitsBcrypt(request.newPassword());
        User user = load(userId);
        if (!PasswordPolicy.fitsBcrypt(request.currentPassword())
            || !encoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("WRONG_PASSWORD", "Current password is incorrect");
        }
        user.setPasswordHash(encoder.encode(request.newPassword()));
        user.setUpdatedAt(new Date());
        refreshTokens.revokeAllForUser(userId);
    }

    public ProfileResponse toProfile(User user) {
        return new ProfileResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(),
            user.getAvatarUrl(), user.getPlatformRole(), user.isForceDepositFlag(),
            memberships.findActiveMemberships(user.getId()));
    }

    private User load(Long userId) {
        return users.findById(userId)
            .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
