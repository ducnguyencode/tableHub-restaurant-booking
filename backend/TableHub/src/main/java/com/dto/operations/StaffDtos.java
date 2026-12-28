package com.dto.operations;

import com.entities.RestaurantMember;
import com.entities.StaffInvitation;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;

public final class StaffDtos {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private StaffDtos() {}

    public record InviteStaffRequest(
        @NotBlank(message = "Staff email is required")
        @Email(message = "Invalid email format")
        String email,

        @NotBlank(message = "Invited role is required (OWNER or STAFF)")
        @Pattern(regexp = "OWNER|STAFF", message = "Invited role must be OWNER or STAFF")
        String invitedRole
    ) {}

    public record UpdateMemberRequest(
        @NotBlank
        @Pattern(regexp = "OWNER|STAFF", message = "Member role must be OWNER or STAFF")
        String memberRole,

        @NotBlank
        @Pattern(regexp = "ACTIVE|INACTIVE", message = "Member status must be ACTIVE or INACTIVE")
        String status
    ) {}

    public record MemberResponse(
        Long id,
        Long restaurantId,
        Long userId,
        String fullName,
        String email,
        String memberRole,
        String status,
        OffsetDateTime createdAt
    ) {
        public static MemberResponse from(RestaurantMember m) {
            return new MemberResponse(
                m.getId(),
                m.getRestaurant() != null ? m.getRestaurant().getId() : null,
                m.getUser() != null ? m.getUser().getId() : null,
                m.getUser() != null ? m.getUser().getFullName() : null,
                m.getUser() != null ? m.getUser().getEmail() : null,
                m.getMemberRole(),
                m.getStatus(),
                toOffsetDateTime(m.getCreatedAt())
            );
        }
    }

    public record InvitationResponse(
        Long id,
        Long restaurantId,
        String email,
        String invitedRole,
        String status,
        OffsetDateTime expiresAt,
        OffsetDateTime createdAt
    ) {
        public static InvitationResponse from(StaffInvitation i) {
            return new InvitationResponse(
                i.getId(),
                i.getRestaurant() != null ? i.getRestaurant().getId() : null,
                i.getEmail(),
                i.getInvitedRole(),
                i.getStatus(),
                toOffsetDateTime(i.getExpiresAt()),
                toOffsetDateTime(i.getCreatedAt())
            );
        }
    }

    private static OffsetDateTime toOffsetDateTime(Date date) {
        return date == null ? null : date.toInstant().atZone(VN_ZONE).toOffsetDateTime();
    }
}
