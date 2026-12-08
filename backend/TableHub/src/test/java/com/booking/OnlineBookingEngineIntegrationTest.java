package com.booking;

import com.dto.booking.BookingDtos.AvailabilityResponse;
import com.dto.booking.BookingDtos.CreateReservationRequest;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.BookingDtos.SlotAvailability;
import com.entities.DiningTable;
import com.entities.OpeningHour;
import com.entities.Promotion;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.SpecialSchedule;
import com.entities.User;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingPromotionRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.repositories.booking.ReservationTableRepository;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.SpecialScheduleRepository;
import com.services.booking.AvailabilityService;
import com.services.booking.BookingTime;
import com.services.booking.OnlineBookingService;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import com.services.operations.port.ReservationImpactPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
        "spring.datasource.hikari.maximum-pool-size=25"
})
class OnlineBookingEngineIntegrationTest {

    private static final ThreadLocal<Long> CURRENT_TEST_USER = new ThreadLocal<>();

    @TestConfiguration
    static class TestActorConfig {
        @Bean
        @Primary
        BookingActorPort threadLocalBookingActorPort() {
            return new BookingActorPort() {
                @Override
                public Long getCurrentUserId() {
                    Long id = CURRENT_TEST_USER.get();
                    if (id == null) {
                        throw new IllegalStateException("Test user ID not bound on current thread");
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
    private AvailabilityService availabilityService;

    @Autowired
    private OnlineBookingService onlineBookingService;

    @Autowired
    private ReservationImpactPort reservationImpactPort;

    @Autowired
    private BookingRestaurantRepository restaurantRepository;

    @Autowired
    private BookingUserRepository userRepository;

    @Autowired
    private BookingDiningTableRepository tableRepository;

    @Autowired
    private BookingPromotionRepository promotionRepository;

    @Autowired
    private OpeningHourRepository openingHourRepository;

    @Autowired
    private SpecialScheduleRepository specialScheduleRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationTableRepository reservationTableRepository;

    @Autowired
    private ReservationStatusHistoryRepository historyRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    private final List<Long> createdRestaurantIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    private LocalDate tomorrowVn;
    private int tomorrowDow;

    @BeforeEach
    void setUpDates() {
        tomorrowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE).toLocalDate().plusDays(1);
        tomorrowDow = tomorrowVn.getDayOfWeek().getValue();
    }

    @AfterEach
    void cleanUpTestData() {
        CURRENT_TEST_USER.remove();
        for (Long restaurantId : createdRestaurantIds) {
            jdbcTemplate.update(
                    "DELETE h FROM reservation_status_history h "
                            + "JOIN reservation r ON h.reservation_id = r.id WHERE r.restaurant_id = ?",
                    restaurantId
            );
            jdbcTemplate.update("DELETE FROM reservation_table WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM reservation WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM promotion WHERE restaurant_id = ?", restaurantId);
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
    void concurrency20ThreadsCompetingForLastTableAllowsExactlyOneSuccess_E08() throws Exception {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        createOpeningShift(restaurant, tomorrowDow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));
        createTable(restaurant, "Main Hall", "T01", 1, 4, false);

        int threadCount = 20;
        List<User> customers = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            customers.add(createCustomer("Race Guest " + i, 0, false));
        }

        OffsetDateTime targetStart = ZonedDateTime.of(tomorrowVn, LocalTime.of(19, 0), BookingTime.VN_ZONE)
                .toOffsetDateTime();

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());
        List<List<OffsetDateTime>> receivedSuggestions = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            final User customer = customers.get(i);
            final int idx = i;
            futures.add(pool.submit(() -> {
                CURRENT_TEST_USER.set(customer.getId());
                try {
                    readyLatch.countDown();
                    startGate.await(10, TimeUnit.SECONDS);

                    CreateReservationRequest req = new CreateReservationRequest(
                            restaurant.getId(),
                            targetStart,
                            2,
                            "Guest " + idx,
                            "0901000" + String.format("%03d", idx),
                            null,
                            "Concurrency test E08"
                    );
                    ReservationResponse response = onlineBookingService.createOnlineReservation(req);
                    assertThat(response.status()).isEqualTo("CONFIRMED");
                    assertThat(response.qrToken()).isNotBlank();
                    assertThat(response.assignedTables()).hasSize(1);
                    successCount.incrementAndGet();
                } catch (BookingException ex) {
                    if (ex.getStatus() == HttpStatus.CONFLICT && "NO_TABLE_AVAILABLE".equals(ex.getErrorCode())) {
                        conflictCount.incrementAndGet();
                        receivedSuggestions.add(ex.getSuggestedSlots());
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    CURRENT_TEST_USER.remove();
                }
            }));
        }

        assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();

        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(threadCount - 1);
        assertThat(receivedSuggestions).allSatisfy(suggestions -> assertThat(suggestions).isNotEmpty());

        Integer persistedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservation WHERE restaurant_id = ?",
                Integer.class,
                restaurant.getId()
        );
        assertThat(persistedCount).isEqualTo(1);
    }

    @Test
    void enforcesTemporalAndShiftGuardrails_E01_E02_E03_E04_E05_E07() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        createOpeningShift(restaurant, tomorrowDow, "Lunch", LocalTime.of(10, 30), LocalTime.of(14, 0));
        createOpeningShift(restaurant, tomorrowDow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));
        createTable(restaurant, "Floor 1", "A01", 1, 4, false);

        User customer = createCustomer("Guardrail Customer", 0, false);
        CURRENT_TEST_USER.set(customer.getId());

        // E01: Past / too-soon reservation (< NOW + 30m)
        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        OffsetDateTime pastSlot = nowVn.minusHours(1).withMinute(0).withSecond(0).withNano(0).toOffsetDateTime();
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), pastSlot, 2, "Alice", "0901111222", null, null),
                "BOOKING_TOO_SOON"
        );

        // E02: Misaligned minute/second (18:07:23)
        OffsetDateTime misaligned = ZonedDateTime.of(tomorrowVn, LocalTime.of(18, 7, 23), BookingTime.VN_ZONE)
                .toOffsetDateTime();
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), misaligned, 2, "Alice", "0901111222", null, null),
                "INVALID_SLOT_ALIGNMENT"
        );

        // E03: Beyond max_advance_days (30 days)
        OffsetDateTime tooFar = ZonedDateTime.of(tomorrowVn.plusDays(40), LocalTime.of(18, 0), BookingTime.VN_ZONE)
                .toOffsetDateTime();
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), tooFar, 2, "Alice", "0901111222", null, null),
                "BOOKING_TOO_FAR_IN_ADVANCE"
        );

        // E04: 13:30 + 90m = 15:00 crosses the 14:00-17:00 break
        OffsetDateTime crossesBreak = ZonedDateTime.of(tomorrowVn, LocalTime.of(13, 30), BookingTime.VN_ZONE)
                .toOffsetDateTime();
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), crossesBreak, 2, "Alice", "0901111222", null, null),
                "OUTSIDE_OPENING_SHIFT"
        );

        // E07: UTC timestamp 12:00Z == 19:00+07:00 succeeds inside Dinner shift
        OffsetDateTime utcFor1900Vn = ZonedDateTime.of(tomorrowVn, LocalTime.of(19, 0), BookingTime.VN_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toOffsetDateTime();
        ReservationResponse created = onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(restaurant.getId(), utcFor1900Vn, 2, "Alice", "0901111222", null, null)
        );
        assertThat(created.status()).isEqualTo("CONFIRMED");
        assertThat(created.startsAt().getHour()).isEqualTo(19);
        assertThat(created.startsAt().getOffset()).isEqualTo(ZoneOffset.ofHours(7));

        // E05: Holiday closure via special_schedule blocks both availability and booking
        LocalDate closedDate = tomorrowVn.plusDays(2);
        createSpecialSchedule(restaurant, closedDate, true, false, null, "Tet Holiday");
        AvailabilityResponse closedAvail = availabilityService.getAvailability(restaurant.getId(), closedDate, 2);
        assertThat(closedAvail.isClosed()).isTrue();
        assertThat(closedAvail.slots()).isEmpty();

        OffsetDateTime closedSlot = ZonedDateTime.of(closedDate, LocalTime.of(19, 0), BookingTime.VN_ZONE)
                .toOffsetDateTime();
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), closedSlot, 2, "Alice", "0901111222", null, null),
                "RESTAURANT_CLOSED_ON_DATE"
        );
    }

    @Test
    void enforcesMinPartySizeOptimalFitAndCombinableTables_E10() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        createOpeningShift(restaurant, tomorrowDow, "All Day", LocalTime.of(10, 0), LocalTime.of(22, 0));

        // VIP table requires min 6 guests; 2 combinable 4-seat tables in Main Hall
        createTable(restaurant, "VIP Room", "VIP01", 6, 12, false);
        DiningTable c1 = createTable(restaurant, "Main Hall", "M01", 2, 4, true);
        DiningTable c2 = createTable(restaurant, "Main Hall", "M02", 2, 4, true);

        User soloGuest = createCustomer("Solo Guest", 0, false);
        CURRENT_TEST_USER.set(soloGuest.getId());

        OffsetDateTime slot18 = ZonedDateTime.of(tomorrowVn, LocalTime.of(18, 0), BookingTime.VN_ZONE)
                .toOffsetDateTime();

        // E10: 1 guest cannot take VIP01 (min 6) nor M01/M02 (min 2)
        assertBookingError(
                new CreateReservationRequest(restaurant.getId(), slot18, 1, "Solo", "0902222333", null, null),
                "NO_TABLE_AVAILABLE"
        );

        // Large party of 8 combines M01 + M02 in the same area (Main Hall) when VIP01 is not needed/smaller
        // Note: VIP01 fits 8 as single table (6 <= 8 <= 12), so test party of 7 gets VIP01 first,
        // then another party of 8 at the same slot gets combined M01 + M02!
        User group1 = createCustomer("Group 7", 0, false);
        CURRENT_TEST_USER.set(group1.getId());
        ReservationResponse vipBooking = onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(restaurant.getId(), slot18, 7, "Group 7", "0903333444", null, null)
        );
        assertThat(vipBooking.assignedTables()).extracting("tableCode").containsExactly("VIP01");

        User group2 = createCustomer("Group 8", 0, false);
        CURRENT_TEST_USER.set(group2.getId());
        ReservationResponse combinedBooking = onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(restaurant.getId(), slot18, 8, "Group 8", "0904444555", null, null)
        );
        assertThat(combinedBooking.assignedTables())
                .extracting("tableId")
                .containsExactly(Math.min(c1.getId(), c2.getId()), Math.max(c1.getId(), c2.getId()));
    }

    @Test
    void enforcesCustomerAntiSpamLimitAndOverlapAndNoShowForcedDeposit_E11_E12_E22() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        for (int dow = 1; dow <= 7; dow++) {
            createOpeningShift(restaurant, dow, "All Day", LocalTime.of(10, 0), LocalTime.of(22, 0));
        }
        createTable(restaurant, "Main", "T1", 1, 4, false);
        createTable(restaurant, "Main", "T2", 1, 4, false);

        // E11: Overlap and max 3 active upcoming reservations per customer
        User spammer = createCustomer("Spam Customer", 0, false);
        CURRENT_TEST_USER.set(spammer.getId());

        OffsetDateTime day1At18 = ZonedDateTime.of(tomorrowVn, LocalTime.of(18, 0), BookingTime.VN_ZONE)
                .toOffsetDateTime();
        onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(restaurant.getId(), day1At18, 2, "Spam", "0905555111", null, null)
        );

        // Overlapping at 18:30 on same day must fail even though T2 is free
        assertBookingError(
                new CreateReservationRequest(
                        restaurant.getId(), day1At18.plusMinutes(30), 2, "Spam", "0905555111", null, null),
                "OVERLAPPING_CUSTOMER_RESERVATION"
        );

        // Non-overlapping 2nd & 3rd bookings succeed
        onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(
                        restaurant.getId(), day1At18.plusDays(1), 2, "Spam", "0905555111", null, null)
        );
        onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(
                        restaurant.getId(), day1At18.plusDays(2), 2, "Spam", "0905555111", null, null)
        );

        // 4th upcoming booking must be blocked
        assertBookingError(
                new CreateReservationRequest(
                        restaurant.getId(), day1At18.plusDays(3), 2, "Spam", "0905555111", null, null),
                "MAX_ACTIVE_RESERVATIONS_REACHED"
        );

        // E12 + E22: Repeat no-show customer (>= 3 in 30d) is forced into PENDING_PAYMENT with deposit > 0
        // and qrToken stays hidden until CONFIRMED.
        User repeatNoShow = createCustomer("NoShow Customer", 3, false);
        CURRENT_TEST_USER.set(repeatNoShow.getId());

        ReservationResponse forcedDepositRes = onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(
                        restaurant.getId(), day1At18.plusDays(4), 3, "Repeat", "0906666222", null, null)
        );
        assertThat(forcedDepositRes.status()).isEqualTo("PENDING_PAYMENT");
        assertThat(forcedDepositRes.depositRequiredAmount()).isGreaterThan(0L);
        assertThat(forcedDepositRes.paymentExpiresAt()).isNotNull();
        assertThat(forcedDepositRes.qrToken()).isNull(); // E22: hidden until CONFIRMED

        User reloaded = userRepository.findById(repeatNoShow.getId()).orElseThrow();
        assertThat(reloaded.isForceDepositFlag()).isTrue();
    }

    @Test
    void availabilityRespectsExpiredPendingPaymentOverstayAndPromotions_E13_E16_E27() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        LocalDate todayVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE).toLocalDate();
        createOpeningShift(restaurant, todayVn.getDayOfWeek().getValue(), "All Day",
                LocalTime.of(0, 0), LocalTime.of(23, 30));
        createOpeningShift(restaurant, tomorrowDow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));

        DiningTable onlyTable = createTable(restaurant, "Main", "S01", 1, 4, false);
        User customer = createCustomer("Avail Customer", 0, false);

        // Promotion active for Dinner 18:00-20:00 for >= 2 guests
        Promotion dinnerPromo = new Promotion();
        dinnerPromo.setRestaurant(restaurant);
        dinnerPromo.setTitle("Dinner 15% Off");
        dinnerPromo.setPromoType("DISCOUNT_PERCENT");
        dinnerPromo.setDiscountValue(15L);
        dinnerPromo.setApplicableDays(String.valueOf(tomorrowDow));
        dinnerPromo.setStartTime(Time.valueOf(LocalTime.of(18, 0)));
        dinnerPromo.setEndTime(Time.valueOf(LocalTime.of(20, 0)));
        dinnerPromo.setMinGuests(2);
        dinnerPromo.setValidFrom(java.sql.Date.valueOf(tomorrowVn.minusDays(1)));
        dinnerPromo.setValidUntil(java.sql.Date.valueOf(tomorrowVn.plusDays(1)));
        dinnerPromo.setIsActive(true);
        promotionRepository.save(dinnerPromo);

        // E13: Expired PENDING_PAYMENT at 19:00 tomorrow does NOT block 19:00
        Date now = Date.from(clock.instant());
        ZonedDateTime tomorrow19 = ZonedDateTime.of(tomorrowVn, LocalTime.of(19, 0), BookingTime.VN_ZONE);
        Reservation expiredPending = new Reservation();
        expiredPending.setBookingCode("TH-EXP-" + UUID.randomUUID().toString().substring(0, 6));
        expiredPending.setQrToken(UUID.randomUUID().toString());
        expiredPending.setUser(customer);
        expiredPending.setRestaurant(restaurant);
        expiredPending.setSource("ONLINE");
        expiredPending.setContactName("Expired");
        expiredPending.setContactPhone("0907777888");
        expiredPending.setGuestCount(2);
        expiredPending.setStartsAt(BookingTime.toDate(tomorrow19));
        expiredPending.setEndsAt(BookingTime.toDate(tomorrow19.plusMinutes(90)));
        expiredPending.setStatus("PENDING_PAYMENT");
        expiredPending.setDepositRequiredAmount(100_000L);
        expiredPending.setPaymentExpiresAt(Date.from(clock.instant().minusSeconds(60))); // Already expired!
        expiredPending.setPreorderTotalEstimate(0L);
        expiredPending.setCreatedAt(now);
        expiredPending.setUpdatedAt(now);
        expiredPending = reservationRepository.save(expiredPending);

        ReservationTable rt = new ReservationTable();
        rt.setRestaurantId(restaurant.getId());
        rt.setReservation(expiredPending);
        rt.setDiningTable(onlyTable);
        reservationTableRepository.save(rt);

        CURRENT_TEST_USER.set(customer.getId());
        AvailabilityResponse avail = availabilityService.getAvailability(restaurant.getId(), tomorrowVn, 2);
        SlotAvailability slot19 = avail.slots().stream()
                .filter(s -> s.startsAt().getHour() == 19 && s.startsAt().getMinute() == 0)
                .findFirst()
                .orElseThrow();
        assertThat(slot19.available()).isTrue();
        assertThat(slot19.applicablePromotions()).extracting("title").containsExactly("Dinner 15% Off");

        // Book 19:00 now -> verify K4 ReservationImpactPortImpl detects it for E05 & E27
        onlineBookingService.createOnlineReservation(
                new CreateReservationRequest(
                        restaurant.getId(),
                        tomorrow19.toOffsetDateTime(),
                        4,
                        "Booked",
                        "0908888999",
                        dinnerPromo.getId(),
                        null
                )
        );
        assertThat(reservationImpactPort.countFutureConfirmedOnDate(restaurant.getId(), tomorrowVn)).isEqualTo(1);
        assertThat(reservationImpactPort.countFutureConfirmedConflictingTable(
                restaurant.getId(), onlyTable.getId(), 2, false)).isEqualTo(1);
        assertThat(reservationImpactPort.countFutureConfirmedConflictingTable(
                restaurant.getId(), onlyTable.getId(), 4, false)).isEqualTo(0);
        assertThat(reservationImpactPort.countFutureConfirmedOutsideShift(
                restaurant.getId(), tomorrowDow, LocalTime.of(17, 0), LocalTime.of(22, 0))).isEqualTo(1);
    }

    @Test
    void overstayCheckedInReservationBlocksNextSlotUntilNowPlus15Minutes_E16() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", 30, 90);
        DiningTable table = createTable(restaurant, "Main", "OV01", 1, 4, false);
        User customer = createCustomer("Overstay Guest", 0, false);

        Date now = Date.from(clock.instant());
        Date nowPlus15 = Date.from(clock.instant().plusSeconds(15 * 60L));
        // Checked-in guest's original ends_at was 10 minutes ago, but they have NOT completed yet (overstay!).
        Date pastStart = Date.from(clock.instant().minusSeconds(100 * 60L));
        Date pastEnd = Date.from(clock.instant().minusSeconds(10 * 60L));

        Reservation checkedIn = new Reservation();
        checkedIn.setBookingCode("TH-OVS-" + UUID.randomUUID().toString().substring(0, 6));
        checkedIn.setQrToken(UUID.randomUUID().toString());
        checkedIn.setUser(customer);
        checkedIn.setRestaurant(restaurant);
        checkedIn.setSource("ONLINE");
        checkedIn.setContactName("Overstay");
        checkedIn.setContactPhone("0909999000");
        checkedIn.setGuestCount(2);
        checkedIn.setStartsAt(pastStart);
        checkedIn.setEndsAt(pastEnd);
        checkedIn.setStatus("CHECKED_IN");
        checkedIn.setDepositRequiredAmount(0L);
        checkedIn.setPreorderTotalEstimate(0L);
        checkedIn.setCheckedInAt(pastStart);
        checkedIn.setCreatedAt(pastStart);
        checkedIn.setUpdatedAt(now);
        checkedIn = reservationRepository.save(checkedIn);

        ReservationTable rt = new ReservationTable();
        rt.setRestaurantId(restaurant.getId());
        rt.setReservation(checkedIn);
        rt.setDiningTable(table);
        reservationTableRepository.save(rt);

        // Request starting in 5 minutes (< now + 15m) MUST conflict due to overstay buffer.
        Date reqStartSoon = Date.from(clock.instant().plusSeconds(5 * 60L));
        Date reqEndSoon = Date.from(clock.instant().plusSeconds(95 * 60L));
        boolean conflictWithinBuffer = reservationRepository.existsActiveConflictForTables(
                restaurant.getId(), List.of(table.getId()), reqStartSoon, reqEndSoon, now, nowPlus15);
        assertThat(conflictWithinBuffer).isTrue();
        assertThat(reservationImpactPort.hasActiveCheckedInOnTable(restaurant.getId(), table.getId())).isTrue();

        // Request starting in 20 minutes (> now + 15m) MUST be free.
        Date reqStartLater = Date.from(clock.instant().plusSeconds(20 * 60L));
        Date reqEndLater = Date.from(clock.instant().plusSeconds(110 * 60L));
        boolean conflictAfterBuffer = reservationRepository.existsActiveConflictForTables(
                restaurant.getId(), List.of(table.getId()), reqStartLater, reqEndLater, now, nowPlus15);
        assertThat(conflictAfterBuffer).isFalse();
    }

    private void assertBookingError(CreateReservationRequest request, String expectedErrorCode) {
        assertThatThrownBy(() -> onlineBookingService.createOnlineReservation(request))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo(expectedErrorCode);
    }

    private Restaurant createActiveRestaurant(
            String confirmationMode,
            String depositPolicy,
            int slotStepMinutes,
            int turnMinutes
    ) {
        Date now = Date.from(clock.instant());
        Restaurant r = new Restaurant();
        r.setName("Test Bistro " + UUID.randomUUID().toString().substring(0, 6));
        r.setSlug("test-bistro-" + UUID.randomUUID().toString().substring(0, 8));
        r.setAddress("123 Nguyen Hue, District 1");
        r.setDistrict("District 1");
        r.setCity("Ho Chi Minh City");
        r.setSlotStepMinutes(slotStepMinutes);
        r.setEstimatedTurnMinutes(turnMinutes);
        r.setShowTurnLimitNote(false);
        r.setMinAdvanceMinutes(30);
        r.setMaxAdvanceDays(30);
        r.setFreeCancelCutoffMinutes(120);
        r.setGracePeriodMinutes(15);
        r.setConfirmationMode(confirmationMode);
        r.setDepositPolicy(depositPolicy);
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
            Restaurant restaurant,
            String area,
            String code,
            int minParty,
            int capacity,
            boolean combinable
    ) {
        DiningTable table = new DiningTable();
        table.setRestaurant(restaurant);
        table.setAreaName(area);
        table.setTableCode(code);
        table.setMinPartySize(minParty);
        table.setCapacity(capacity);
        table.setIsCombinable(combinable);
        table.setPosX(0);
        table.setPosY(0);
        table.setIsActive(true);
        return tableRepository.save(table);
    }

    private void createOpeningShift(
            Restaurant restaurant,
            int dayOfWeek,
            String shiftName,
            LocalTime opensAt,
            LocalTime closesAt
    ) {
        OpeningHour oh = new OpeningHour();
        oh.setRestaurant(restaurant);
        oh.setDayOfWeek(dayOfWeek);
        oh.setShiftName(shiftName);
        oh.setOpensAt(Time.valueOf(opensAt));
        oh.setClosesAt(Time.valueOf(closesAt));
        openingHourRepository.save(oh);
    }

    private void createSpecialSchedule(
            Restaurant restaurant,
            LocalDate date,
            boolean isClosed,
            boolean forceDeposit,
            Long overridePerGuest,
            String note
    ) {
        SpecialSchedule ss = new SpecialSchedule();
        ss.setRestaurant(restaurant);
        ss.setSpecificDate(java.sql.Date.valueOf(date));
        ss.setIsClosed(isClosed);
        ss.setForceDeposit(forceDeposit);
        ss.setDepositOverridePerGuest(overridePerGuest);
        ss.setNote(note);
        specialScheduleRepository.save(ss);
    }

    private User createCustomer(String fullName, int noShowCount30d, boolean forceDeposit) {
        Date now = Date.from(clock.instant());
        User u = new User();
        u.setFullName(fullName);
        u.setEmail("k3-test-" + UUID.randomUUID().toString().substring(0, 10) + "@tablehub.local");
        u.setPasswordHash("hashed-password-placeholder");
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
}
