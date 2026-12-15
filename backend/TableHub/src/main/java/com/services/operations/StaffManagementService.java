package com.services.operations;

import com.dto.operations.StaffDtos.*;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.StaffInvitation;
import com.entities.User;
import com.repositories.operations.RestaurantMemberRepository;
import com.repositories.operations.StaffInvitationRepository;
import com.services.operations.port.NotificationMailPort;
import com.services.operations.port.OperationsException;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class StaffManagementService {

    private final RestaurantMemberRepository memberRepository;
    private final StaffInvitationRepository invitationRepository;
    private final EntityManager entityManager;
    private final RestaurantAccessPort accessPort;
    private final NotificationMailPort mailPort;

    public StaffManagementService(
        RestaurantMemberRepository memberRepository,
        StaffInvitationRepository invitationRepository,
        EntityManager entityManager,
        RestaurantAccessPort accessPort,
        NotificationMailPort mailPort
    ) {
        this.memberRepository = memberRepository;
        this.invitationRepository = invitationRepository;
        this.entityManager = entityManager;
        this.accessPort = accessPort;
        this.mailPort = mailPort;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> listMembers(Long restaurantId) {
        requireOwner(restaurantId);
        return memberRepository.findByRestaurantIdOrderByMemberRoleAscCreatedAtAsc(restaurantId)
            .stream()
            .map(MemberResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<InvitationResponse> listInvitations(Long restaurantId) {
        requireOwner(restaurantId);
        return invitationRepository.findByRestaurantIdOrderByCreatedAtDesc(restaurantId)
            .stream()
            .map(InvitationResponse::from)
            .toList();
    }

    @Transactional
    public InvitationResponse inviteStaff(Long restaurantId, InviteStaffRequest req) {
        Long inviterId = accessPort.getCurrentUserId();
        if (!accessPort.isUserOwner(restaurantId, inviterId)) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only restaurant OWNER can invite staff");
        }

        String normalizedEmail = req.email().trim().toLowerCase();
        boolean hasPending = invitationRepository.existsByRestaurantIdAndEmailIgnoreCaseAndStatus(
            restaurantId, normalizedEmail, "PENDING"
        );
        if (hasPending) {
            throw new OperationsException(
                HttpStatus.CONFLICT,
                "INVITATION_ALREADY_PENDING",
                "A pending invitation already exists for " + normalizedEmail
            );
        }

        String rawToken = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();

        StaffInvitation invitation = new StaffInvitation();
        invitation.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        invitation.setUser(entityManager.getReference(User.class, inviterId));
        invitation.setEmail(normalizedEmail);
        invitation.setInvitedRole(req.invitedRole().toUpperCase());
        invitation.setTokenHash(sha256(rawToken));
        invitation.setStatus("PENDING");
        invitation.setCreatedAt(Date.from(now));
        invitation.setExpiresAt(Date.from(now.plus(48, ChronoUnit.HOURS)));

        StaffInvitation saved = invitationRepository.save(invitation);
        mailPort.sendStaffInvitationEmail(normalizedEmail, restaurantId, saved.getInvitedRole(), rawToken);
        return InvitationResponse.from(saved);
    }

    // noRollbackFor: an expired invitation must stay marked EXPIRED even though the request fails
    @Transactional(noRollbackFor = OperationsException.class)
    public MemberResponse acceptInvitation(String rawToken) {
        Long currentUserId = accessPort.getCurrentUserId();
        StaffInvitation invitation = invitationRepository.findByTokenHash(sha256(rawToken))
            .orElseThrow(() -> new OperationsException(HttpStatus.NOT_FOUND, "INVITATION_NOT_FOUND", "Invitation not found"));

        if (!"PENDING".equalsIgnoreCase(invitation.getStatus())) {
            throw new OperationsException(HttpStatus.CONFLICT, "INVITATION_NOT_PENDING", "Invitation has already been used or revoked");
        }

        if (Instant.now().isAfter(invitation.getExpiresAt().toInstant())) {
            invitation.setStatus("EXPIRED");
            invitationRepository.save(invitation);
            throw new OperationsException(HttpStatus.GONE, "INVITATION_EXPIRED", "Invitation has expired (48-hour limit)");
        }

        // the link alone is not enough: the signed-in account must own the invited address
        User currentUser = entityManager.find(User.class, currentUserId);
        if (currentUser == null || currentUser.getEmail() == null
            || !currentUser.getEmail().trim().equalsIgnoreCase(invitation.getEmail().trim())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "INVITATION_EMAIL_MISMATCH",
                "This invitation was sent to a different email address");
        }

        Long restaurantId = invitation.getRestaurant().getId();
        RestaurantMember member = memberRepository
            .findByRestaurantIdAndUserId(restaurantId, currentUserId)
            .orElseGet(() -> {
                RestaurantMember m = new RestaurantMember();
                m.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
                m.setUser(entityManager.getReference(User.class, currentUserId));
                m.setCreatedAt(new Date());
                return m;
            });

        // a STAFF invitation never demotes someone who is already an active owner
        boolean activeOwner = "ACTIVE".equalsIgnoreCase(member.getStatus()) && "OWNER".equalsIgnoreCase(member.getMemberRole());
        if (!activeOwner) {
            member.setMemberRole(invitation.getInvitedRole());
        }
        member.setStatus("ACTIVE");

        RestaurantMember savedMember = memberRepository.save(member);
        invitation.setStatus("ACCEPTED");
        invitationRepository.save(invitation);

        return MemberResponse.from(savedMember);
    }

    @Transactional
    public MemberResponse updateMember(Long restaurantId, Long memberId, UpdateMemberRequest req) {
        requireOwner(restaurantId);

        // Lock active members to enforce E28 (protect the last active OWNER)
        List<RestaurantMember> activeMembers = memberRepository.findActiveMembersForUpdate(restaurantId);
        RestaurantMember target = memberRepository.findByIdAndRestaurantId(memberId, restaurantId)
            .orElseThrow(() -> new OperationsException(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "Restaurant member not found"));

        boolean targetWasActiveOwner = "ACTIVE".equalsIgnoreCase(target.getStatus())
            && "OWNER".equalsIgnoreCase(target.getMemberRole());
        boolean targetRemainsActiveOwner = "ACTIVE".equalsIgnoreCase(req.status())
            && "OWNER".equalsIgnoreCase(req.memberRole());

        if (targetWasActiveOwner && !targetRemainsActiveOwner) {
            long activeOwnersCount = activeMembers.stream()
                .filter(m -> "OWNER".equalsIgnoreCase(m.getMemberRole()))
                .count();
            if (activeOwnersCount <= 1) {
                throw new OperationsException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "LAST_ACTIVE_OWNER",
                    "Cannot deactivate or demote the last active OWNER of the restaurant"
                );
            }
        }

        target.setMemberRole(req.memberRole().toUpperCase());
        target.setStatus(req.status().toUpperCase());
        return MemberResponse.from(memberRepository.save(target));
    }

    private void requireOwner(Long restaurantId) {
        if (!accessPort.isUserOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only restaurant OWNER can manage staff");
        }
    }

    private static String sha256(String input) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
