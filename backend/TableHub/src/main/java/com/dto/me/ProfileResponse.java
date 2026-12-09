package com.dto.me;

import java.util.List;

public record ProfileResponse(
    Long id,
    String fullName,
    String email,
    String phone,
    String avatarUrl,
    String platformRole,
    boolean forceDepositFlag,
    List<MembershipView> memberships
) {
}
