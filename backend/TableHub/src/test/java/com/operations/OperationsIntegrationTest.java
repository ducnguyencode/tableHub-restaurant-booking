package com.operations;

import com.dto.operations.ScheduleDtos.UpsertOpeningHourRequest;
import com.dto.operations.ScheduleDtos.UpsertSpecialScheduleRequest;
import com.dto.operations.StaffDtos.InviteStaffRequest;
import com.dto.operations.StaffDtos.MemberResponse;
import com.dto.operations.ScheduleDtos.ClosureImpactResponse;
import com.dto.operations.TableDtos.CreateTableRequest;
import com.dto.operations.TableDtos.UpdateTableRequest;
import com.dto.operations.WaitlistDtos.CreateWaitlistRequest;
import com.dto.operations.WaitlistDtos.SeatWaitlistRequest;
import com.dto.operations.WaitlistDtos.WaitlistResponse;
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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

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
            jdbc.update("DELETE FROM notification WHERE restaurant_id = ?", id);
            jdbc.update("DELETE h FROM reservation_status_history h JOIN reservation r ON h.reservation_id = r.id"
                + " WHERE r.restaurant_id = ?", id);
            jdbc.update("DELETE FROM reservation_table WHERE restaurant_id = ?", id);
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
            new UpsertSpecialScheduleRequest(holiday, true, null, null, false, null, "Tet", null));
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

    @Test
    void closingADateWithBookingsNeedsConfirmationThenCancelsAndApologises_E05() {
        long restaurant = restaurant();
        long owner = user("owner");
        long guest = user("guest");
        member(restaurant, owner, "OWNER");
        long table = table(restaurant, "T01", 4);
        LocalDate day = LocalDate.now(VN).plusDays(15);
        long confirmed = reservation(restaurant, guest, table, day, 3, "CONFIRMED", 200_000);
        long otherDay = reservation(restaurant, guest, table, day.plusDays(1), 2, "CONFIRMED", 0);

        actAs(owner);
        ClosureImpactResponse preview = scheduleService.previewClosure(restaurant, day);
        assertThat(preview.reservationCount()).isEqualTo(1);
        assertThat(preview.totalDeposit()).isEqualTo(200_000);
        assertThat(preview.reservations()).singleElement().satisfies(r -> assertThat(r.id()).isEqualTo(confirmed));

        // without confirmation the owner is stopped and nothing changes
        assertError(() -> scheduleService.upsertSpecialSchedule(restaurant,
            new UpsertSpecialScheduleRequest(day, true, null, null, false, null, "Repairs", null)),
            HttpStatus.CONFLICT, "DATE_HAS_FUTURE_RESERVATIONS");
        assertThat(status(confirmed)).isEqualTo("CONFIRMED");

        scheduleService.upsertSpecialSchedule(restaurant,
            new UpsertSpecialScheduleRequest(day, true, null, null, false, null, "Repairs", true));
        assertThat(status(confirmed)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM reservation WHERE id = ?", String.class, confirmed))
            .contains(day.toString()).contains("Repairs");
        assertThat(status(otherDay)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE recipient_user_id = ? AND reservation_id = ?"
            + " AND type = 'RESERVATION_CANCELLED_BY_RESTAURANT'", Integer.class, guest, confirmed)).isEqualTo(1);
        assertThat(scheduleService.listUpcomingSpecialSchedules(restaurant))
            .singleElement().satisfies(s -> assertThat(s.isClosed()).isTrue());
    }

    @Test
    void floorPlanAndShiftChangesThatBreakFutureBookingsAreBlocked_E27() {
        long restaurant = restaurant();
        long owner = user("owner");
        member(restaurant, owner, "OWNER");
        long busy = table(restaurant, "T01", 6);
        long seated = table(restaurant, "T02", 4);
        table(restaurant, "T03", 4);
        LocalDate day = LocalDate.now(VN).plusDays(10);
        reservation(restaurant, null, busy, day, 5, "CONFIRMED", 0);
        reservation(restaurant, null, seated, LocalDate.now(VN), 2, "CHECKED_IN", 0);

        actAs(owner);
        // shrinking below the booked party or switching the table off would strand that booking
        assertError(() -> tableService.updateTable(restaurant, busy,
            new UpdateTableRequest("Main", "T01", 1, 4, false, 0, 0, true)), HttpStatus.CONFLICT, "TABLE_HAS_FUTURE_RESERVATIONS");
        assertError(() -> tableService.updateTable(restaurant, busy,
            new UpdateTableRequest("Main", "T01", 1, 6, false, 0, 0, false)), HttpStatus.CONFLICT, "TABLE_HAS_FUTURE_RESERVATIONS");
        // shrinking that still fits is fine
        assertThat(tableService.updateTable(restaurant, busy,
            new UpdateTableRequest("Main", "T01", 1, 5, false, 2, 1, true)).capacity()).isEqualTo(5);
        // a table with guests seated right now cannot be resized or disabled
        assertError(() -> tableService.updateTable(restaurant, seated,
            new UpdateTableRequest("Main", "T02", 1, 4, false, 0, 0, false)), HttpStatus.CONFLICT, "TABLE_CURRENTLY_OCCUPIED");

        // removing the shift that holds a future booking is blocked; another day's shift can go
        var bookedShift = scheduleService.addOpeningHour(restaurant,
            new UpsertOpeningHourRequest(day.getDayOfWeek().getValue(), "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0)));
        int otherDay = day.getDayOfWeek().getValue() % 7 + 1;
        var spareShift = scheduleService.addOpeningHour(restaurant,
            new UpsertOpeningHourRequest(otherDay, "Lunch", LocalTime.of(10, 0), LocalTime.of(14, 0)));
        scheduleService.addOpeningHour(restaurant,
            new UpsertOpeningHourRequest(otherDay, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0)));
        assertError(() -> scheduleService.deleteOpeningHour(restaurant, bookedShift.id()),
            HttpStatus.CONFLICT, "SHIFT_HAS_FUTURE_RESERVATIONS");
        scheduleService.deleteOpeningHour(restaurant, spareShift.id());
    }

    // ---------------------------------------------------------------- fixtures

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private long table(long restaurant, String code, int capacity) {
        return insert("INSERT INTO dining_table (restaurant_id, area_name, table_code, min_party_size, capacity,"
            + " is_combinable, pos_x, pos_y, is_active) VALUES (?, 'Main', ?, 1, ?, 0, 0, 0, 1)", restaurant, code, capacity);
    }

    // a booking from 19:00 to 21:00 on the given day (or starting now for CHECKED_IN), assigned to one table
    private long reservation(long restaurant, Long customer, long table, LocalDate day, int guests, String status, long deposit) {
        java.time.ZonedDateTime start = "CHECKED_IN".equals(status)
            ? java.time.ZonedDateTime.now(VN).minusMinutes(30) : day.atTime(19, 0).atZone(VN);
        String code = "K4" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long id = insert("INSERT INTO reservation (restaurant_id, customer_id, booking_code, qr_token, source, contact_name, guest_count,"
            + " starts_at, ends_at, status, deposit_required_amount) VALUES (?, ?, ?, ?, 'ONLINE', 'Guest', ?, ?, ?, ?, ?)",
            restaurant, customer, code, code, guests, java.sql.Timestamp.from(start.toInstant()),
            java.sql.Timestamp.from(start.plusHours(2).toInstant()), status, deposit);
        jdbc.update("INSERT INTO reservation_table (reservation_id, restaurant_id, table_id) VALUES (?, ?, ?)", id, restaurant, table);
        return id;
    }

    private String status(long reservation) {
        return jdbc.queryForObject("SELECT status FROM reservation WHERE id = ?", String.class, reservation);
    }

    // same authentication type the API sets for a signed-in user (cookie-session JWT)
    private void actAs(long userId) {
        Jwt jwt = Jwt.withTokenValue("test-" + userId).header("alg", "none").subject(String.valueOf(userId)).build();
        SecurityContextHolder.getContext().setAuthentication(
            new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_USER")), String.valueOf(userId)));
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
