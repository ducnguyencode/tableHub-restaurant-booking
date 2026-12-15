package com.operations;

import com.dto.operations.ScheduleDtos.UpsertOpeningHourRequest;
import com.dto.operations.ScheduleDtos.UpsertSpecialScheduleRequest;
import com.dto.operations.StaffDtos.InviteStaffRequest;
import com.dto.operations.StaffDtos.MemberResponse;
import com.dto.operations.TableDtos.CreateTableRequest;
import com.dto.operations.WaitlistDtos.CreateWaitlistRequest;
import com.dto.operations.WaitlistDtos.SeatWaitlistRequest;
import com.dto.operations.WaitlistDtos.WaitlistResponse;
import com.security.AuthenticatedUser;
import com.services.operations.DiningTableService;
import com.services.operations.ScheduleService;
import com.services.operations.StaffManagementService;
import com.services.operations.WaitlistService;
import com.services.operations.port.NotificationMailPort;
import com.services.operations.port.OperationsException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * K4 operations: staff invitations, tables, shifts, special schedules and waitlist guardrails.
 * Runs against the local MySQL schema like the K3 integration tests and removes its own rows.
 */
@SpringBootTest
class OperationsIntegrationTest {

    private static final AtomicReference<String> LAST_INVITATION_TOKEN = new AtomicReference<>();

    @TestConfiguration
    static class CaptureMailConfig {
        // keeps the raw token that would be emailed, so the test can accept the invitation
        @Bean
        @Primary
        NotificationMailPort capturingMailPort() {
            return (toEmail, restaurantId, invitedRole, rawToken) -> LAST_INVITATION_TOKEN.set(rawToken);
        }
    }

    @Autowired private StaffManagementService staffService;
    @Autowired private DiningTableService tableService;
    @Autowired private ScheduleService scheduleService;
    @Autowired private WaitlistService waitlistService;
    @Autowired private JdbcTemplate jdbc;

    private final List<Long> restaurants = new ArrayList<>();
    private final List<Long> users = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
        for (Long id : restaurants) {
            jdbc.update("DELETE FROM waitlist_entry WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM reservation WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM staff_invitation WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM restaurant_member WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM special_schedule WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM opening_hour WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM dining_table WHERE restaurant_id = ?", id);
            jdbc.update("DELETE FROM restaurant WHERE id = ?", id);
        }
        for (Long id : users) {
            jdbc.update("DELETE FROM `user` WHERE id = ?", id);
        }
        restaurants.clear();
        users.clear();
    }

    @Test
    void invitationCanOnlyBeAcceptedByTheInvitedAddressAndOnlyOnce() {
        long restaurant = restaurant();
        long owner = user("owner");
        member(restaurant, owner, "OWNER");
        String invitedEmail = "k4-invitee-" + UUID.randomUUID().toString().substring(0, 8) + "@tablehub.local";
        long invitee = user(invitedEmail, "Invited Staff");
        long stranger = user("stranger");

        actAs(owner);
        staffService.inviteStaff(restaurant, new InviteStaffRequest(invitedEmail.toUpperCase(), "STAFF"));
        String token = LAST_INVITATION_TOKEN.get();
        assertThat(token).isNotBlank();

        // someone who got hold of the link cannot join with another account
        actAs(stranger);
        assertError(() -> staffService.acceptInvitation(token), HttpStatus.FORBIDDEN, "INVITATION_EMAIL_MISMATCH");
        assertThat(memberRole(restaurant, stranger)).isNull();

        actAs(invitee);
        MemberResponse member = staffService.acceptInvitation(token);
        assertThat(member.memberRole()).isEqualTo("STAFF");
        assertThat(member.status()).isEqualTo("ACTIVE");
        assertThat(member.email()).isEqualTo(invitedEmail);

        assertError(() -> staffService.acceptInvitation(token), HttpStatus.CONFLICT, "INVITATION_NOT_PENDING");
    }

    @Test
    void expiredInvitationIsRejectedAndStaysMarkedExpired() {
        long restaurant = restaurant();
        long owner = user("owner");
        member(restaurant, owner, "OWNER");
        String invitedEmail = "k4-late-" + UUID.randomUUID().toString().substring(0, 8) + "@tablehub.local";
        long invitee = user(invitedEmail, "Late Staff");

        actAs(owner);
        var invitation = staffService.inviteStaff(restaurant, new InviteStaffRequest(invitedEmail, "STAFF"));
        jdbc.update("UPDATE staff_invitation SET expires_at = DATE_SUB(NOW(), INTERVAL 1 HOUR) WHERE id = ?", invitation.id());

        actAs(invitee);
        assertError(() -> staffService.acceptInvitation(LAST_INVITATION_TOKEN.get()), HttpStatus.GONE, "INVITATION_EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM staff_invitation WHERE id = ?", String.class, invitation.id()))
            .isEqualTo("EXPIRED");
        assertThat(memberRole(restaurant, invitee)).isNull();
    }

    @Test
    void staffInvitationNeverDemotesAnActiveOwner() {
        long restaurant = restaurant();
        long owner = user("owner");
        member(restaurant, owner, "OWNER");
        String coOwnerEmail = "k4-coowner-" + UUID.randomUUID().toString().substring(0, 8) + "@tablehub.local";
        long coOwner = user(coOwnerEmail, "Co Owner");
        member(restaurant, coOwner, "OWNER");

        actAs(owner);
        staffService.inviteStaff(restaurant, new InviteStaffRequest(coOwnerEmail, "STAFF"));
        actAs(coOwner);
        staffService.acceptInvitation(LAST_INVITATION_TOKEN.get());

        assertThat(memberRole(restaurant, coOwner)).isEqualTo("OWNER");
    }

    @Test
    void onlyOwnersChangeTheFloorPlanAndShiftsMayNotOverlap() {
        long restaurant = restaurant();
        long owner = user("owner");
        long staff = user("staff");
        member(restaurant, owner, "OWNER");
        member(restaurant, staff, "STAFF");

        actAs(staff);
        assertThatThrownBy(() -> tableService.createTable(restaurant,
            new CreateTableRequest("Main", "S01", 1, 4, false, 0, 0)))
            .isInstanceOf(OperationsException.class)
            .extracting("status").isEqualTo(HttpStatus.FORBIDDEN);

        actAs(owner);
        assertThat(tableService.createTable(restaurant, new CreateTableRequest("Main", "T01", 1, 4, true, 1, 2)).posY())
            .isEqualTo(2);
        scheduleService.addOpeningHour(restaurant, new UpsertOpeningHourRequest(1, "Lunch", LocalTime.of(10, 0), LocalTime.of(14, 0)));
        assertError(() -> scheduleService.addOpeningHour(restaurant,
            new UpsertOpeningHourRequest(1, "Brunch", LocalTime.of(13, 0), LocalTime.of(15, 0))),
            HttpStatus.CONFLICT, "OVERLAPPING_SHIFT");

        LocalDate holiday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
        scheduleService.upsertSpecialSchedule(restaurant,
            new UpsertSpecialScheduleRequest(holiday, true, null, null, false, null, "Tet"));
        assertThat(scheduleService.listUpcomingSpecialSchedules(restaurant))
            .singleElement().satisfies(day -> {
                assertThat(day.specificDate()).isEqualTo(holiday);
                assertThat(day.isClosed()).isTrue();
            });
    }

    @Test
    void waitlistCannotBeLinkedToAnotherRestaurantsReservation() {
        long restaurant = restaurant();
        long other = restaurant();
        long staff = user("staff");
        member(restaurant, staff, "STAFF");

        actAs(staff);
        WaitlistResponse first = waitlistService.addToWaitlist(restaurant, new CreateWaitlistRequest("Guest A", "0901000001", 2, null));
        WaitlistResponse second = waitlistService.addToWaitlist(restaurant, new CreateWaitlistRequest("Guest B", "0901000002", 4, null));
        assertThat(first.queueNumber()).isNotEqualTo(second.queueNumber());

        long foreignReservation = reservation(other);
        assertError(() -> waitlistService.markSeated(restaurant, first.id(), new SeatWaitlistRequest(foreignReservation)),
            HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND");

        long ownReservation = reservation(restaurant);
        assertThat(waitlistService.markSeated(restaurant, first.id(), new SeatWaitlistRequest(ownReservation)).status())
            .isEqualTo("SEATED");
        assertThat(waitlistService.suggestCandidatesForFreedCapacity(restaurant, 4))
            .extracting(WaitlistResponse::id).containsExactly(second.id());

        // an outsider cannot read or change the queue
        actAs(user("outsider"));
        assertThatThrownBy(() -> waitlistService.listActiveQueue(restaurant))
            .isInstanceOf(OperationsException.class)
            .extracting("status").isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ---------------------------------------------------------------- fixtures

    private void actAs(long userId) {
        AuthenticatedUser principal = new AuthenticatedUser(userId, null, "USER", true);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private static void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run)
            .isInstanceOf(OperationsException.class)
            .satisfies(error -> {
                OperationsException failure = (OperationsException) error;
                assertThat(failure.getStatus()).isEqualTo(status);
                assertThat(failure.getErrorCode()).isEqualTo(code);
            });
    }

    private long insert(String sql, Object... args) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private long restaurant() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long id = insert("INSERT INTO restaurant (name, slug, address, slot_step_minutes, estimated_turn_minutes, status, created_at)"
            + " VALUES (?, ?, '1 Test Street', 30, 90, 'ACTIVE', NOW())", "K4 Ops " + suffix, "k4-ops-" + suffix);
        restaurants.add(id);
        return id;
    }

    private long user(String label) {
        return user("k4-" + label + "-" + UUID.randomUUID().toString().substring(0, 8) + "@tablehub.local", "K4 " + label);
    }

    private long user(String email, String name) {
        long id = insert("INSERT INTO `user` (full_name, email, password_hash, platform_role, status, created_at)"
            + " VALUES (?, ?, 'hashed', 'USER', 'ACTIVE', NOW())", name, email);
        users.add(id);
        return id;
    }

    private void member(long restaurant, long user, String role) {
        jdbc.update("INSERT INTO restaurant_member (restaurant_id, user_id, member_role, status, created_at)"
            + " VALUES (?, ?, ?, 'ACTIVE', NOW())", restaurant, user, role);
    }

    private String memberRole(long restaurant, long user) {
        return jdbc.query("SELECT member_role FROM restaurant_member WHERE restaurant_id = ? AND user_id = ? AND status = 'ACTIVE'",
            rs -> rs.next() ? rs.getString(1) : null, restaurant, user);
    }

    private long reservation(long restaurant) {
        String code = "K4" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return insert("INSERT INTO reservation (restaurant_id, booking_code, qr_token, source, guest_count, starts_at, ends_at, status)"
            + " VALUES (?, ?, ?, 'WALK_IN', 2, NOW(), DATE_ADD(NOW(), INTERVAL 90 MINUTE), 'CHECKED_IN')",
            restaurant, code, code);
    }
}
