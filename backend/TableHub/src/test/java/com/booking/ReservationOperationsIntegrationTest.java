package com.booking;

import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.LiveBoardDtos.CompleteReservationResponse;
import com.dto.booking.LiveBoardDtos.CreateWalkInRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationResponse;
import com.dto.booking.LiveBoardDtos.LiveBoardReservationItem;
import com.dto.booking.LiveBoardDtos.LiveBoardResponse;
import com.dto.booking.LiveBoardDtos.LiveBoardTableItem;
import com.dto.booking.LiveBoardDtos.QrCheckInRequest;
import com.dto.booking.LiveBoardDtos.ReasonRequest;
import com.dto.booking.LiveBoardDtos.ReassignTablesRequest;
import com.entities.DiningTable;
import com.entities.OpeningHour;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.User;
import com.entities.WaitlistEntry;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationTableRepository;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.RestaurantMemberRepository;
import com.repositories.operations.WaitlistEntryRepository;
import com.services.booking.BookingTime;
import com.services.booking.LiveBoardService;
import com.services.booking.ReservationOperationsService;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.sql.Time;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=15"
})
class ReservationOperationsIntegrationTest {

    // Deterministic Vietnam clock: 2026-12-06 18:00:00+07:00 (Sunday, dayOfWeek = 7).
    private static final ZonedDateTime FIXED_NOW_VN =
            ZonedDateTime.of(2026, 12, 6, 18, 0, 0, 0, BookingTime.VN_ZONE);

    private static final ThreadLocal<Long> CURRENT_TEST_USER = new ThreadLocal<>();

    @TestConfiguration
    static class OperationsTestConfig {
        @Bean
        @Primary
        Clock fixedOperationsClock() {
            return Clock.fixed(FIXED_NOW_VN.toInstant(), BookingTime.VN_ZONE);
        }

        @Bean
        @Primary
        BookingActorPort threadLocalOperationsActorPort() {
            return new BookingActorPort() {
                @Override
                public Long getCurrentUserId() {
                    Long id = CURRENT_TEST_USER.get();
                    if (id == null) {
                        throw new IllegalStateException("Test actor user ID not bound");
                    }
                    return id;
                }

                @Override
                public Optional<Long> getOptionalCurrentUserId() {
                    return Optional.ofNullable(CURRENT_TEST_USER.get());
                }
            };
        }
    }

    @Autowired
    private LiveBoardService liveBoardService;

    @Autowired
    private ReservationOperationsService operationsService;

    @Autowired
    private BookingRestaurantRepository restaurantRepository;

    @Autowired
    private BookingUserRepository userRepository;

    @Autowired
    private BookingDiningTableRepository tableRepository;

    @Autowired
    private OpeningHourRepository openingHourRepository;

    @Autowired
    private RestaurantMemberRepository memberRepository;

    @Autowired
    private WaitlistEntryRepository waitlistRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationTableRepository reservationTableRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdRestaurantIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpTestData() {
        CURRENT_TEST_USER.remove();
        for (Long restaurantId : createdRestaurantIds) {
            jdbcTemplate.update("DELETE FROM waitlist_entry WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update(
                    "DELETE h FROM reservation_status_history h "
                            + "JOIN reservation r ON h.reservation_id = r.id WHERE r.restaurant_id = ?",
                    restaurantId
            );
            jdbcTemplate.update("DELETE FROM reservation_table WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM reservation WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM restaurant_member WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM special_schedule WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM opening_hour WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM dining_table WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM restaurant WHERE id = ?", restaurantId);
        }
        createdRestaurantIds.clear();

        for (Long userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM `user` WHERE id = ?", userId);
        }
        createdUserIds.clear();
    }

    @Test
    void enforcesDynamicStaffMembershipAccessControl_E29() {
        Restaurant restaurant = createActiveRestaurant(90, 15);
        User activeStaff = createUser("Active Staff", 0, false);
        User inactiveStaff = createUser("Fired Staff", 0, false);
        User outsider = createUser("Outsider", 0, false);

        createMember(restaurant, activeStaff, "STAFF", "ACTIVE");
        createMember(restaurant, inactiveStaff, "STAFF", "INACTIVE");

        CURRENT_TEST_USER.set(activeStaff.getId());
        LiveBoardResponse board = liveBoardService.getLiveBoard(restaurant.getId(), FIXED_NOW_VN.toLocalDate());
        assertThat(board.restaurantId()).isEqualTo(restaurant.getId());

        // E29: Terminated (INACTIVE) staff is immediately blocked even if token was previously valid.
        CURRENT_TEST_USER.set(inactiveStaff.getId());
        assertThatThrownBy(() -> liveBoardService.getLiveBoard(restaurant.getId(), FIXED_NOW_VN.toLocalDate()))
                .isInstanceOf(BookingException.class)
                .satisfies(ex -> {
                    BookingException be = (BookingException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(be.getErrorCode()).isEqualTo("FORBIDDEN_RESTAURANT_ACCESS");
                });

        // Non-member outsider is also blocked.
        CURRENT_TEST_USER.set(outsider.getId());
        assertThatThrownBy(() -> liveBoardService.getLiveBoard(restaurant.getId(), FIXED_NOW_VN.toLocalDate()))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("FORBIDDEN_RESTAURANT_ACCESS");
    }

    @Test
    void walkInSupportsMultiTableWaitlistConversionAndAutoShrinkNearClosing_E06_E10() {
        int dow = FIXED_NOW_VN.getDayOfWeek().getValue();

        // Restaurant 1 closes at 18:45 (45 min left >= 30m, while turn is 90m) -> E06 shrinks endsAt to 18:45.
        Restaurant restaurant = createActiveRestaurant(90, 15);
        createOpeningShift(restaurant, dow, "Dinner", LocalTime.of(17, 0), LocalTime.of(18, 45));
        DiningTable t1 = createTable(restaurant, "Main", "T01", 4, 4, true);
        DiningTable t2 = createTable(restaurant, "Main", "T02", 4, 4, true);
        DiningTable vip = createTable(restaurant, "VIP", "VIP1", 6, 12, false);

        User staff = createUser("Hostess", 0, false);
        createMember(restaurant, staff, "STAFF", "ACTIVE");
        WaitlistEntry waiting = createWaitlistEntry(restaurant, staff, "Q001", "Pham Wait", "0901234567", 6, "WAITING");

        CURRENT_TEST_USER.set(staff.getId());

        // Pass unsorted [t2, t1] and omit contactName/Phone -> inherited from waitlist, seated atomically.
        ReservationResponse walkIn = operationsService.createWalkIn(
                restaurant.getId(),
                new CreateWalkInRequest(List.of(t2.getId(), t1.getId()), 6, null, null, waiting.getId(), "VIP family", null)
        );
        assertThat(walkIn.source()).isEqualTo("WALK_IN");
        assertThat(walkIn.status()).isEqualTo("CHECKED_IN");
        assertThat(walkIn.contactName()).isEqualTo("Pham Wait");
        assertThat(walkIn.endsAt()).isEqualTo(
                ZonedDateTime.of(FIXED_NOW_VN.toLocalDate(), LocalTime.of(18, 45), BookingTime.VN_ZONE).toOffsetDateTime()
        );
        assertThat(walkIn.assignedTables())
                .extracting("tableId")
                .containsExactly(Math.min(t1.getId(), t2.getId()), Math.max(t1.getId(), t2.getId()));

        WaitlistEntry updatedWaitlist = waitlistRepository.findById(waiting.getId()).orElseThrow();
        assertThat(updatedWaitlist.getStatus()).isEqualTo("SEATED");
        assertThat(updatedWaitlist.getReservation().getId()).isEqualTo(walkIn.id());

        // E10: 3-second anonymous walk-in for 1 guest on VIP table (min_party_size = 6) is allowed for staff.
        ReservationResponse anonWalkIn = operationsService.createWalkIn(
                restaurant.getId(),
                new CreateWalkInRequest(List.of(vip.getId()), 1, null, null, null, null, "Quick VIP bar seat")
        );
        assertThat(anonWalkIn.contactName()).isNull();
        assertThat(anonWalkIn.status()).isEqualTo("CHECKED_IN");

        // Restaurant 2 closes at 18:20 (only 20 min left < 30m) -> rejected with TOO_CLOSE_TO_CLOSING.
        Restaurant closingSoon = createActiveRestaurant(90, 15);
        createOpeningShift(closingSoon, dow, "Dinner", LocalTime.of(17, 0), LocalTime.of(18, 20));
        DiningTable csTable = createTable(closingSoon, "Main", "C01", 1, 4, false);
        createMember(closingSoon, staff, "STAFF", "ACTIVE");

        assertThatThrownBy(() -> operationsService.createWalkIn(
                closingSoon.getId(),
                new CreateWalkInRequest(List.of(csTable.getId()), 2, null, null, null, null, null)
        ))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("TOO_CLOSE_TO_CLOSING");
    }

    @Test
    void qrCheckInEnforcesTimeWindowSingleUseAndRestaurantScope_E20_E22() {
        Restaurant restA = createActiveRestaurant(90, 15);
        Restaurant restB = createActiveRestaurant(90, 15);
        DiningTable tableA = createTable(restA, "Main", "A01", 1, 4, false);

        User staffA = createUser("Staff A", 0, false);
        User staffB = createUser("Staff B", 0, false);
        User customer = createUser("Customer", 0, false);
        createMember(restA, staffA, "STAFF", "ACTIVE");
        createMember(restB, staffB, "STAFF", "ACTIVE");

        // Tomorrow booking -> E20 blocks check-in too early.
        Reservation tomorrowRes = createReservation(
                restA, customer, tableA, "CONFIRMED",
                FIXED_NOW_VN.plusDays(1), FIXED_NOW_VN.plusDays(1).plusMinutes(90)
        );
        CURRENT_TEST_USER.set(staffA.getId());
        assertThatThrownBy(() -> operationsService.checkInByQr(restA.getId(), new QrCheckInRequest(tomorrowRes.getQrToken())))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("CHECK_IN_TOO_EARLY");

        // Valid booking starting in 20 minutes (within [starts_at - 30m, ends_at)).
        Reservation readyRes = createReservation(
                restA, customer, tableA, "CONFIRMED",
                FIXED_NOW_VN.plusMinutes(20), FIXED_NOW_VN.plusMinutes(110)
        );

        // E22: Scanning Rest A's QR token at Rest B fails.
        CURRENT_TEST_USER.set(staffB.getId());
        assertThatThrownBy(() -> operationsService.checkInByQr(restB.getId(), new QrCheckInRequest(readyRes.getQrToken())))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_QR_TOKEN");

        // Scanning at Rest A succeeds once.
        CURRENT_TEST_USER.set(staffA.getId());
        ReservationResponse checkedIn = operationsService.checkInByQr(
                restA.getId(), new QrCheckInRequest(readyRes.getQrToken()));
        assertThat(checkedIn.status()).isEqualTo("CHECKED_IN");

        // E22: Re-scanning same QR token a second time fails with 409 CONFLICT.
        assertThatThrownBy(() -> operationsService.checkInByQr(restA.getId(), new QrCheckInRequest(readyRes.getQrToken())))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_STATUS_TRANSITION");
    }

    @Test
    void reassignTablesPreservesBookingCodeAndAvoidsCrossOrderDeadlock_E09() throws Exception {
        int dow = FIXED_NOW_VN.getDayOfWeek().getValue();
        Restaurant restaurant = createActiveRestaurant(90, 15);
        createOpeningShift(restaurant, dow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));

        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, true);
        DiningTable t2 = createTable(restaurant, "Main", "T2", 1, 4, true);
        DiningTable t3 = createTable(restaurant, "Main", "T3", 1, 4, true);

        User staff1 = createUser("Staff 1", 0, false);
        User staff2 = createUser("Staff 2", 0, false);
        User customer = createUser("Guest", 0, false);
        createMember(restaurant, staff1, "STAFF", "ACTIVE");
        createMember(restaurant, staff2, "STAFF", "ACTIVE");

        // Basic reassignment preserves bookingCode and qrToken.
        Reservation res = createReservation(
                restaurant, customer, t1, "CONFIRMED",
                FIXED_NOW_VN.plusHours(2), FIXED_NOW_VN.plusHours(3).plusMinutes(30)
        );
        String originalCode = res.getBookingCode();
        String originalQr = res.getQrToken();

        CURRENT_TEST_USER.set(staff1.getId());
        ReservationResponse reassigned = operationsService.reassignTables(
                restaurant.getId(),
                res.getId(),
                new ReassignTablesRequest(List.of(t3.getId(), t2.getId()), "Combined for bigger table space")
        );
        assertThat(reassigned.bookingCode()).isEqualTo(originalCode);
        assertThat(reassigned.assignedTables())
                .extracting("tableId")
                .containsExactly(Math.min(t2.getId(), t3.getId()), Math.max(t2.getId(), t3.getId()));
        Reservation reloaded = reservationRepository.findById(res.getId()).orElseThrow();
        assertThat(reloaded.getQrToken()).isEqualTo(originalQr);

        // E09: 2 staff members concurrently attempt crossed walk-in combinations ([t1, t2] vs [t2, t1]) right now.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        Future<?> f1 = pool.submit(() -> runCrossedWalkIn(
                restaurant.getId(), staff1.getId(), List.of(t1.getId(), t2.getId()),
                ready, start, successes, conflicts, unexpected));
        Future<?> f2 = pool.submit(() -> runCrossedWalkIn(
                restaurant.getId(), staff2.getId(), List.of(t2.getId(), t1.getId()),
                ready, start, successes, conflicts, unexpected));

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        f1.get(15, TimeUnit.SECONDS);
        f2.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(unexpected).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
    }

    @Test
    void liveBoardAndExtendHighlightOverstayConflictAndResolveAfterReassign_E16() {
        Restaurant restaurant = createActiveRestaurant(90, 15);
        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, false);
        DiningTable t2 = createTable(restaurant, "Main", "T2", 1, 4, false);

        User owner = createUser("Owner", 0, false);
        User g1 = createUser("Overstay Guest", 0, false);
        User g2 = createUser("Next Guest", 0, false);
        createMember(restaurant, owner, "OWNER", "ACTIVE");

        // R1 checked in 95 min ago, ended 5 min ago -> OVERSTAYING right now!
        Reservation r1 = createReservation(
                restaurant, g1, t1, "CHECKED_IN",
                FIXED_NOW_VN.minusMinutes(95), FIXED_NOW_VN.minusMinutes(5)
        );
        // R2 confirmed on same table T1 starting in 10 minutes (< now + 15m overstay buffer).
        Reservation r2 = createReservation(
                restaurant, g2, t1, "CONFIRMED",
                FIXED_NOW_VN.plusMinutes(10), FIXED_NOW_VN.plusMinutes(100)
        );

        CURRENT_TEST_USER.set(owner.getId());
        LiveBoardResponse board = liveBoardService.getLiveBoard(restaurant.getId(), FIXED_NOW_VN.toLocalDate());

        LiveBoardTableItem t1Item = board.tables().stream()
                .filter(t -> t.tableId().equals(t1.getId())).findFirst().orElseThrow();
        assertThat(t1Item.currentStatus()).isEqualTo("OVERSTAY");
        assertThat(board.summary().overstayTables()).isEqualTo(1);

        LiveBoardReservationItem r1Item = board.reservations().stream()
                .filter(r -> r.id().equals(r1.getId())).findFirst().orElseThrow();
        assertThat(r1Item.overstay()).isTrue();

        LiveBoardReservationItem r2Item = board.reservations().stream()
                .filter(r -> r.id().equals(r2.getId())).findFirst().orElseThrow();
        assertThat(r2Item.hasOverstayConflict()).isTrue();
        assertThat(r2Item.conflictingCheckedInReservationIds()).containsExactly(r1.getId());

        // Extending R1 by +30m returns R2 in conflictingReservations warning.
        ExtendReservationResponse ext = operationsService.extendReservation(
                restaurant.getId(), r1.getId(), new ExtendReservationRequest(30, null, "Guests ordered dessert"));
        assertThat(ext.hasOverlapConflict()).isTrue();
        assertThat(ext.conflictingReservations()).extracting("reservationId").containsExactly(r2.getId());

        // Staff reassigns R2 to free table T2 -> conflict disappears on live board!
        operationsService.reassignTables(
                restaurant.getId(), r2.getId(), new ReassignTablesRequest(List.of(t2.getId()), "Avoid overstay"));

        LiveBoardResponse boardAfter = liveBoardService.getLiveBoard(restaurant.getId(), FIXED_NOW_VN.toLocalDate());
        LiveBoardReservationItem r2After = boardAfter.reservations().stream()
                .filter(r -> r.id().equals(r2.getId())).findFirst().orElseThrow();
        assertThat(r2After.hasOverstayConflict()).isFalse();
    }

    @Test
    void completeFreesTableImmediatelyAndSuggestsMatchingWaitlist_E17() {
        Restaurant restaurant = createActiveRestaurant(90, 15);
        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, false);
        User staff = createUser("Staff", 0, false);
        User guest = createUser("Early Finisher", 0, false);
        createMember(restaurant, staff, "STAFF", "ACTIVE");

        // Guest checked in 30m ago, scheduled for 60m more, finishes early right now.
        Reservation active = createReservation(
                restaurant, guest, t1, "CHECKED_IN",
                FIXED_NOW_VN.minusMinutes(30), FIXED_NOW_VN.plusMinutes(60)
        );
        createWaitlistEntry(restaurant, staff, "Q001", "Small Party", "0901111111", 3, "WAITING");
        createWaitlistEntry(restaurant, staff, "Q002", "Big Party", "0902222222", 6, "WAITING");

        CURRENT_TEST_USER.set(staff.getId());
        CompleteReservationResponse completed = operationsService.completeReservation(
                restaurant.getId(), active.getId(), "Finished early");

        assertThat(completed.reservation().status()).isEqualTo("COMPLETED");
        assertThat(completed.freedCapacity()).isEqualTo(4);
        assertThat(completed.suggestedWaitlistCandidates())
                .extracting("queueNumber")
                .containsExactly("Q001"); // Only <= 4 capacity

        // E17: Table T1 is immediately free right now.
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        Date nowPlus15 = Date.from(FIXED_NOW_VN.plusMinutes(15).toInstant());
        boolean stillBusy = reservationRepository.existsActiveConflictForTables(
                restaurant.getId(), List.of(t1.getId()), now, Date.from(FIXED_NOW_VN.plusMinutes(90).toInstant()),
                now, nowPlus15);
        assertThat(stillBusy).isFalse();
    }

    @Test
    void noShowEnforcesGracePeriodAndTriggersForceDepositAtThree_E12_E20() {
        Restaurant restaurant = createActiveRestaurant(90, 15);
        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, false);
        User staff = createUser("Staff", 0, false);
        User repeatGuest = createUser("Almost Flagged", 2, false);
        createMember(restaurant, staff, "STAFF", "ACTIVE");

        // Started only 5 minutes ago (< 15m grace period) -> E20 blocks NO_SHOW.
        Reservation tooEarly = createReservation(
                restaurant, repeatGuest, t1, "CONFIRMED",
                FIXED_NOW_VN.minusMinutes(5), FIXED_NOW_VN.plusMinutes(85)
        );
        CURRENT_TEST_USER.set(staff.getId());
        assertThatThrownBy(() -> operationsService.markNoShow(restaurant.getId(), tooEarly.getId(), null))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("NO_SHOW_TOO_EARLY");

        // Started 20 minutes ago (>= 15m grace period) -> NO_SHOW succeeds & increments count to 3 -> force_deposit_flag = true!
        Reservation overdue = createReservation(
                restaurant, repeatGuest, t1, "CONFIRMED",
                FIXED_NOW_VN.minusMinutes(20), FIXED_NOW_VN.plusMinutes(70)
        );
        ReservationResponse result = operationsService.markNoShow(restaurant.getId(), overdue.getId(), "Unreachable");
        assertThat(result.status()).isEqualTo("NO_SHOW");

        User updatedGuest = userRepository.findById(repeatGuest.getId()).orElseThrow();
        assertThat(updatedGuest.getNoShowCount30d()).isEqualTo(3);
        assertThat(updatedGuest.isForceDepositFlag()).isTrue();
    }

    @Test
    void approveRejectAndConcurrentCheckInVsCancelRace_E19() throws Exception {
        Restaurant restaurant = createActiveRestaurant(90, 15);
        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, false);
        DiningTable t2 = createTable(restaurant, "Main", "T2", 1, 4, false);
        User staff1 = createUser("Staff 1", 0, false);
        User staff2 = createUser("Staff 2", 0, false);
        User customer = createUser("Guest", 0, false);
        createMember(restaurant, staff1, "STAFF", "ACTIVE");
        createMember(restaurant, staff2, "STAFF", "ACTIVE");

        // Approve & Reject manual bookings.
        Reservation pending1 = createReservation(
                restaurant, customer, t1, "PENDING_APPROVAL",
                FIXED_NOW_VN.plusHours(1), FIXED_NOW_VN.plusHours(2).plusMinutes(30)
        );
        Reservation pending2 = createReservation(
                restaurant, customer, t2, "PENDING_APPROVAL",
                FIXED_NOW_VN.plusHours(3), FIXED_NOW_VN.plusHours(4).plusMinutes(30)
        );

        CURRENT_TEST_USER.set(staff1.getId());
        assertThat(operationsService.approve(restaurant.getId(), pending1.getId(), "VIP approved").status())
                .isEqualTo("CONFIRMED");
        assertThat(operationsService.reject(restaurant.getId(), pending2.getId(), new ReasonRequest("Private event")).status())
                .isEqualTo("REJECTED");

        // E19: Concurrent check-in vs cancel on the exact same CONFIRMED reservation -> exactly 1 wins, 1 gets 409.
        Reservation raceTarget = createReservation(
                restaurant, customer, t1, "CONFIRMED",
                FIXED_NOW_VN.plusMinutes(10), FIXED_NOW_VN.plusMinutes(100)
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        Future<?> checkInFuture = pool.submit(() -> {
            CURRENT_TEST_USER.set(staff1.getId());
            try {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                operationsService.checkIn(restaurant.getId(), raceTarget.getId(), "Door check-in");
                wins.incrementAndGet();
            } catch (BookingException ex) {
                if (ex.getStatus() == HttpStatus.CONFLICT && "INVALID_STATUS_TRANSITION".equals(ex.getErrorCode())) {
                    conflicts.incrementAndGet();
                } else {
                    unexpected.add(ex);
                }
            } catch (Throwable t) {
                unexpected.add(t);
            } finally {
                CURRENT_TEST_USER.remove();
            }
        });

        Future<?> cancelFuture = pool.submit(() -> {
            CURRENT_TEST_USER.set(staff2.getId());
            try {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                operationsService.cancelByRestaurant(
                        restaurant.getId(), raceTarget.getId(), new ReasonRequest("Emergency"));
                wins.incrementAndGet();
            } catch (BookingException ex) {
                if (ex.getStatus() == HttpStatus.CONFLICT && "INVALID_STATUS_TRANSITION".equals(ex.getErrorCode())) {
                    conflicts.incrementAndGet();
                } else {
                    unexpected.add(ex);
                }
            } catch (Throwable t) {
                unexpected.add(t);
            } finally {
                CURRENT_TEST_USER.remove();
            }
        });

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        checkInFuture.get(15, TimeUnit.SECONDS);
        cancelFuture.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(unexpected).isEmpty();
        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
    }

    private void runCrossedWalkIn(
            Long restaurantId,
            Long staffUserId,
            List<Long> tableIds,
            CountDownLatch ready,
            CountDownLatch start,
            AtomicInteger successes,
            AtomicInteger conflicts,
            List<Throwable> unexpected
    ) {
        CURRENT_TEST_USER.set(staffUserId);
        try {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            operationsService.createWalkIn(
                    restaurantId,
                    new CreateWalkInRequest(tableIds, 6, "Cross WalkIn", null, null, null, null)
            );
            successes.incrementAndGet();
        } catch (BookingException ex) {
            if (ex.getStatus() == HttpStatus.CONFLICT && "TABLE_NOT_AVAILABLE".equals(ex.getErrorCode())) {
                conflicts.incrementAndGet();
            } else {
                unexpected.add(ex);
            }
        } catch (Throwable t) {
            unexpected.add(t);
        } finally {
            CURRENT_TEST_USER.remove();
        }
    }

    private Restaurant createActiveRestaurant(int turnMinutes, int graceMinutes) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        Restaurant r = new Restaurant();
        r.setName("Ops Bistro " + UUID.randomUUID().toString().substring(0, 6));
        r.setSlug("ops-bistro-" + UUID.randomUUID().toString().substring(0, 8));
        r.setAddress("45 Le Loi, District 1");
        r.setDistrict("District 1");
        r.setCity("Ho Chi Minh City");
        r.setSlotStepMinutes(30);
        r.setEstimatedTurnMinutes(turnMinutes);
        r.setShowTurnLimitNote(false);
        r.setMinAdvanceMinutes(30);
        r.setMaxAdvanceDays(30);
        r.setFreeCancelCutoffMinutes(120);
        r.setGracePeriodMinutes(graceMinutes);
        r.setConfirmationMode("AUTO");
        r.setDepositPolicy("NONE");
        r.setAvgRating(BigDecimal.ZERO);
        r.setReviewCount(0);
        r.setStatus("ACTIVE");
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        Restaurant saved = restaurantRepository.save(r);
        createdRestaurantIds.add(saved.getId());
        return saved;
    }

    private DiningTable createTable(
            Restaurant restaurant, String area, String code, int minParty, int capacity, boolean combinable
    ) {
        DiningTable t = new DiningTable();
        t.setRestaurant(restaurant);
        t.setAreaName(area);
        t.setTableCode(code);
        t.setMinPartySize(minParty);
        t.setCapacity(capacity);
        t.setIsCombinable(combinable);
        t.setPosX(10);
        t.setPosY(20);
        t.setIsActive(true);
        return tableRepository.save(t);
    }

    private void createOpeningShift(Restaurant restaurant, int dow, String name, LocalTime open, LocalTime close) {
        OpeningHour oh = new OpeningHour();
        oh.setRestaurant(restaurant);
        oh.setDayOfWeek(dow);
        oh.setShiftName(name);
        oh.setOpensAt(Time.valueOf(open));
        oh.setClosesAt(Time.valueOf(close));
        openingHourRepository.save(oh);
    }

    private User createUser(String fullName, int noShowCount30d, boolean forceDeposit) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        User u = new User();
        u.setFullName(fullName);
        u.setEmail("k3-ops-" + UUID.randomUUID().toString().substring(0, 10) + "@tablehub.local");
        u.setPasswordHash("hashed");
        u.setPhone("0900000000");
        u.setPlatformRole("USER");
        u.setStatus("ACTIVE");
        u.setNoShowCount30d(noShowCount30d);
        u.setForceDepositFlag(forceDeposit);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        User saved = userRepository.save(u);
        createdUserIds.add(saved.getId());
        return saved;
    }

    private void createMember(Restaurant restaurant, User user, String role, String status) {
        RestaurantMember m = new RestaurantMember();
        m.setRestaurant(restaurant);
        m.setUser(user);
        m.setMemberRole(role);
        m.setStatus(status);
        m.setCreatedAt(Date.from(FIXED_NOW_VN.toInstant()));
        memberRepository.save(m);
    }

    private WaitlistEntry createWaitlistEntry(
            Restaurant restaurant, User staff, String queueNum, String name, String phone, int guests, String status
    ) {
        WaitlistEntry w = new WaitlistEntry();
        w.setRestaurant(restaurant);
        w.setUser(staff);
        w.setQueueNumber(queueNum);
        w.setContactName(name);
        w.setContactPhone(phone);
        w.setGuestCount(guests);
        w.setStatus(status);
        w.setCreatedAt(Date.from(FIXED_NOW_VN.toInstant()));
        return waitlistRepository.save(w);
    }

    private Reservation createReservation(
            Restaurant restaurant,
            User customer,
            DiningTable table,
            String status,
            ZonedDateTime startVn,
            ZonedDateTime endVn
    ) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        Reservation r = new Reservation();
        r.setBookingCode("TH-OPS-" + UUID.randomUUID().toString().substring(0, 6));
        r.setQrToken(UUID.randomUUID().toString().replace("-", ""));
        r.setUser(customer);
        r.setRestaurant(restaurant);
        r.setSource("ONLINE");
        r.setContactName(customer.getFullName());
        r.setContactPhone(customer.getPhone());
        r.setGuestCount(2);
        r.setStartsAt(BookingTime.toDate(startVn));
        r.setEndsAt(BookingTime.toDate(endVn));
        r.setStatus(status);
        r.setDepositRequiredAmount(0L);
        r.setPreorderTotalEstimate(0L);
        if ("CHECKED_IN".equals(status)) {
            r.setCheckedInAt(BookingTime.toDate(startVn));
        }
        if ("PENDING_APPROVAL".equals(status)) {
            r.setApprovalExpiresAt(BookingTime.toDate(endVn));
        }
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        Reservation saved = reservationRepository.save(r);

        ReservationTable rt = new ReservationTable();
        rt.setRestaurantId(restaurant.getId());
        rt.setReservation(saved);
        rt.setDiningTable(table);
        reservationTableRepository.save(rt);
        return saved;
    }
}
