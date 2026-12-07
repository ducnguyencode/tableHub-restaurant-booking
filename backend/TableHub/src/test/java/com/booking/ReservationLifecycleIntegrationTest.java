package com.booking;

import com.dto.booking.BookingDtos.CancelReservationRequest;
import com.dto.booking.BookingDtos.CancelReservationResponse;
import com.dto.booking.BookingDtos.CreateReservationRequest;
import com.dto.booking.BookingDtos.PreorderItemRequest;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.BookingDtos.UpdateReservationRequest;
import com.dto.booking.LiveBoardDtos.QrCheckInRequest;
import com.entities.DiningTable;
import com.entities.MenuCategory;
import com.entities.MenuItem;
import com.entities.OpeningHour;
import com.entities.Reservation;
import com.entities.ReservationStatusHistory;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.User;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingMenuItemRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.repositories.booking.ReservationTableRepository;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.RestaurantMemberRepository;
import com.services.booking.BookingTime;
import com.services.booking.OnlineBookingService;
import com.services.booking.ReservationLifecycleService;
import com.services.booking.ReservationOperationsService;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import jakarta.persistence.EntityManager;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Time;
import java.time.Clock;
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
        "tablehub.scheduling.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=15"
})
class ReservationLifecycleIntegrationTest {

    // Fixed VN clock: 2026-12-06 16:00:00+07:00 (Sunday, dayOfWeek = 7).
    private static final ZonedDateTime FIXED_NOW_VN =
            ZonedDateTime.of(2026, 12, 6, 16, 0, 0, 0, BookingTime.VN_ZONE);

    private static final ThreadLocal<Long> CURRENT_TEST_USER = new ThreadLocal<>();

    @TestConfiguration
    static class LifecycleTestConfig {
        @Bean
        @Primary
        Clock fixedLifecycleClock() {
            return Clock.fixed(FIXED_NOW_VN.toInstant(), BookingTime.VN_ZONE);
        }

        @Bean
        @Primary
        BookingActorPort threadLocalLifecycleActorPort() {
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
    private OnlineBookingService onlineBookingService;

    @Autowired
    private ReservationOperationsService operationsService;

    @Autowired
    private ReservationLifecycleService lifecycleService;

    @Autowired
    private BookingRestaurantRepository restaurantRepository;

    @Autowired
    private BookingUserRepository userRepository;

    @Autowired
    private BookingDiningTableRepository tableRepository;

    @Autowired
    private BookingMenuItemRepository menuItemRepository;

    @Autowired
    private OpeningHourRepository openingHourRepository;

    @Autowired
    private RestaurantMemberRepository memberRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationTableRepository reservationTableRepository;

    @Autowired
    private ReservationStatusHistoryRepository historyRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdRestaurantIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpTestData() {
        CURRENT_TEST_USER.remove();
        for (Long restaurantId : createdRestaurantIds) {
            jdbcTemplate.update(
                    "DELETE h FROM reservation_status_history h "
                            + "JOIN reservation r ON h.reservation_id = r.id WHERE r.restaurant_id = ?",
                    restaurantId
            );
            jdbcTemplate.update(
                    "DELETE ri FROM reservation_item ri "
                            + "JOIN reservation r ON ri.reservation_id = r.id WHERE r.restaurant_id = ?",
                    restaurantId
            );
            jdbcTemplate.update("DELETE FROM reservation_table WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM reservation WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM menu_item WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM menu_category WHERE restaurant_id = ?", restaurantId);
            jdbcTemplate.update("DELETE FROM restaurant_member WHERE restaurant_id = ?", restaurantId);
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
    void preorderSnapshotsPriceAgainstLaterMenuUpdateAndEnforcesPreorderPercentDeposit_E25() {
        int dow = FIXED_NOW_VN.getDayOfWeek().getValue();
        Restaurant restaurant = createActiveRestaurant("AUTO", "PREORDER_ONLY", "PREORDER_PERCENT", 30L);
        createOpeningShift(restaurant, dow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));
        createTable(restaurant, "Main", "T1", 1, 4, false);
        createTable(restaurant, "Main", "T2", 1, 4, false);

        MenuCategory category = createCategory(restaurant, "Signature Grill", true);
        MenuItem wagyu = createMenuItem(restaurant, category, "Wagyu Beef", 100_000L, true, "AVAILABLE");
        MenuItem soldOut = createMenuItem(restaurant, category, "Sold Out Crab", 200_000L, true, "OUT_OF_STOCK");
        MenuItem dineInOnly = createMenuItem(restaurant, category, "Live Sashimi", 300_000L, false, "AVAILABLE");

        User customer = createUser("Foodie", 0, false);
        CURRENT_TEST_USER.set(customer.getId());

        ZonedDateTime slot19 = FIXED_NOW_VN.withHour(19).withMinute(0);

        // Out-of-stock & non-preorderable items must be rejected.
        assertThatThrownBy(() -> onlineBookingService.createOnlineReservation(new CreateReservationRequest(
                restaurant.getId(), slot19.toOffsetDateTime(), 2, "Foodie", "0901111222", null, null,
                List.of(new PreorderItemRequest(soldOut.getId(), 1, null))
        )))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("MENU_ITEM_UNAVAILABLE");

        assertThatThrownBy(() -> onlineBookingService.createOnlineReservation(new CreateReservationRequest(
                restaurant.getId(), slot19.toOffsetDateTime(), 2, "Foodie", "0901111222", null, null,
                List.of(new PreorderItemRequest(dineInOnly.getId(), 1, null))
        )))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("MENU_ITEM_NOT_PREORDERABLE");

        // Pre-order 2x Wagyu Beef (100k each = 200k) -> PREORDER_ONLY + 30% deposit = 60,000 VND.
        ReservationResponse created = onlineBookingService.createOnlineReservation(new CreateReservationRequest(
                restaurant.getId(), slot19.toOffsetDateTime(), 2, "Foodie", "0901111222", null, "Medium rare",
                List.of(new PreorderItemRequest(wagyu.getId(), 2, "Medium rare"))
        ));
        assertThat(created.status()).isEqualTo("PENDING_PAYMENT");
        assertThat(created.preorderTotalEstimate()).isEqualTo(200_000L);
        assertThat(created.depositRequiredAmount()).isEqualTo(60_000L);
        assertThat(created.preorderItems()).hasSize(1);
        assertThat(created.preorderItems().get(0).unitPriceSnapshot()).isEqualTo(100_000L);

        // E25: Restaurant raises price from 100k to 150k and renames the dish.
        wagyu.setName("Wagyu Beef Premium");
        wagyu.setPrice(150_000L);
        menuItemRepository.save(wagyu);

        // Historical reservation MUST retain exact 100k snapshot and original item name.
        ReservationResponse reloaded = onlineBookingService.getMyReservation(created.id());
        assertThat(reloaded.preorderItems()).hasSize(1);
        assertThat(reloaded.preorderItems().get(0).itemNameSnapshot()).isEqualTo("Wagyu Beef");
        assertThat(reloaded.preorderItems().get(0).unitPriceSnapshot()).isEqualTo(100_000L);
        assertThat(reloaded.preorderItems().get(0).lineTotal()).isEqualTo(200_000L);

        // Booking WITHOUT pre-order at a PREORDER_ONLY restaurant requires 0 deposit and auto-confirms!
        User customer2 = createUser("No Preorder Guest", 0, false);
        CURRENT_TEST_USER.set(customer2.getId());
        ReservationResponse tableOnly = onlineBookingService.createOnlineReservation(new CreateReservationRequest(
                restaurant.getId(), slot19.toOffsetDateTime(), 2, "Table Only", "0903333444", null, null
        ));
        assertThat(tableOnly.status()).isEqualTo("CONFIRMED");
        assertThat(tableOnly.depositRequiredAmount()).isEqualTo(0L);
    }

    @Test
    void customerModifiesReservationBeforeCutoffWithReallocationAndBlockedAfterCutoff() {
        int dow = FIXED_NOW_VN.getDayOfWeek().getValue();
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", null, null);
        createOpeningShift(restaurant, dow, "Dinner", LocalTime.of(17, 0), LocalTime.of(22, 0));
        DiningTable smallTable = createTable(restaurant, "Main", "S2", 1, 2, false);
        DiningTable largerTable = createTable(restaurant, "Main", "M4", 2, 4, false);

        User customer = createUser("Modifier", 0, false);
        CURRENT_TEST_USER.set(customer.getId());

        // Book at 19:00 (3h away > 120m cutoff) for 2 guests -> gets S2.
        ZonedDateTime slot19 = FIXED_NOW_VN.withHour(19).withMinute(0);
        ReservationResponse created = onlineBookingService.createOnlineReservation(new CreateReservationRequest(
                restaurant.getId(), slot19.toOffsetDateTime(), 2, "Modifier", "0905555111", null, null
        ));
        assertThat(created.assignedTables()).extracting("tableId").containsExactly(smallTable.getId());

        // Modify to 4 guests at 19:30 -> automatically reallocates from S2 to M4!
        ZonedDateTime slot1930 = FIXED_NOW_VN.withHour(19).withMinute(30);
        ReservationResponse modified = onlineBookingService.updateMyReservation(
                created.id(),
                new UpdateReservationRequest(slot1930.toOffsetDateTime(), 4, null, null, null, null, "4 friends now")
        );
        assertThat(modified.guestCount()).isEqualTo(4);
        assertThat(modified.startsAt().getHour()).isEqualTo(19);
        assertThat(modified.startsAt().getMinute()).isEqualTo(30);
        assertThat(modified.assignedTables()).extracting("tableId").containsExactly(largerTable.getId());

        // Create a reservation starting at 17:00 (only 60m away < 120m cutoff) -> modification must be blocked.
        Reservation nearRes = createPersistedReservation(
                restaurant, customer, smallTable, "CONFIRMED", 0L,
                FIXED_NOW_VN.plusHours(1), FIXED_NOW_VN.plusHours(2).plusMinutes(30), null
        );
        assertThatThrownBy(() -> onlineBookingService.updateMyReservation(
                nearRes.getId(),
                new UpdateReservationRequest(FIXED_NOW_VN.withHour(20).toOffsetDateTime(), null, null, null, null, null, null)
        ))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("MODIFICATION_CUTOFF_PASSED");
    }

    @Test
    void customerCancellationEnforcesCutoffRefundVsForfeitAndQrCheckInRace_E18_E19() throws Exception {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", null, null);
        DiningTable t1 = createTable(restaurant, "Main", "T1", 1, 4, false);
        DiningTable t2 = createTable(restaurant, "Main", "T2", 1, 4, false);
        DiningTable t3 = createTable(restaurant, "Main", "T3", 1, 4, false);

        User customer = createUser("Canceller", 0, false);
        User staff = createUser("Door Staff", 0, false);
        createMember(restaurant, staff, "STAFF", "ACTIVE");

        // 1. Free cancellation (> 120m before startsAt) with paid deposit -> REFUND_PENDING.
        Reservation farPaid = createPersistedReservation(
                restaurant, customer, t1, "CONFIRMED", 200_000L,
                FIXED_NOW_VN.plusHours(3), FIXED_NOW_VN.plusHours(4).plusMinutes(30), null
        );
        CURRENT_TEST_USER.set(customer.getId());
        CancelReservationResponse freeCancel = onlineBookingService.cancelMyReservation(
                farPaid.getId(), new CancelReservationRequest("Change of plan", false));
        assertThat(freeCancel.freeCancellation()).isTrue();
        assertThat(freeCancel.depositOutcome()).isEqualTo("REFUND_PENDING");
        assertThat(freeCancel.reservation().status()).isEqualTo("CANCELLED");

        // 2. E18 Late cancellation (< 120m before startsAt) with paid deposit requires explicit forfeit confirmation.
        Reservation latePaid = createPersistedReservation(
                restaurant, customer, t2, "CONFIRMED", 200_000L,
                FIXED_NOW_VN.plusMinutes(30), FIXED_NOW_VN.plusMinutes(120), null
        );
        assertThatThrownBy(() -> onlineBookingService.cancelMyReservation(
                latePaid.getId(), new CancelReservationRequest("Stuck in traffic", false)))
                .isInstanceOf(BookingException.class)
                .extracting("errorCode")
                .isEqualTo("LATE_CANCEL_FORFEIT_CONFIRMATION_REQUIRED");

        CancelReservationResponse forfeited = onlineBookingService.cancelMyReservation(
                latePaid.getId(), new CancelReservationRequest("Stuck in traffic", true));
        assertThat(forfeited.freeCancellation()).isFalse();
        assertThat(forfeited.depositOutcome()).isEqualTo("FORFEITED");
        assertThat(forfeited.reservation().status()).isEqualTo("CANCELLED");

        // 3. E19 Race condition: Customer cancels on App right as Staff scans QR Check-in at door.
        Reservation raceRes = createPersistedReservation(
                restaurant, customer, t3, "CONFIRMED", 0L,
                FIXED_NOW_VN.plusMinutes(15), FIXED_NOW_VN.plusMinutes(105), null
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        Future<?> customerCancelFuture = pool.submit(() -> {
            CURRENT_TEST_USER.set(customer.getId());
            try {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                onlineBookingService.cancelMyReservation(
                        raceRes.getId(), new CancelReservationRequest("App cancel", true));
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

        Future<?> doorQrCheckInFuture = pool.submit(() -> {
            CURRENT_TEST_USER.set(staff.getId());
            try {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                operationsService.checkInByQr(restaurant.getId(), new QrCheckInRequest(raceRes.getQrToken()));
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
        customerCancelFuture.get(15, TimeUnit.SECONDS);
        doorQrCheckInFuture.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(unexpected).isEmpty();
        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
    }

    @Test
    void cronJobsExpirePendingPaymentsAndAutoMarkNoShowWithSystemHistory_E13_E21() {
        Restaurant restaurant = createActiveRestaurant("AUTO", "NONE", null, null);
        DiningTable t1 = createTable(restaurant, "Main", "C1", 1, 4, false);
        DiningTable t2 = createTable(restaurant, "Main", "C2", 1, 4, false);
        DiningTable t3 = createTable(restaurant, "Main", "C3", 1, 4, false);
        DiningTable t4 = createTable(restaurant, "Main", "C4", 1, 4, false);

        User customer = createUser("Cron Guest", 2, false);

        // E13: 1 expired PENDING_PAYMENT (expires_at = now - 1m) and 1 still-valid PENDING_PAYMENT (now + 10m).
        Reservation expiredHold = createPersistedReservation(
                restaurant, customer, t1, "PENDING_PAYMENT", 100_000L,
                FIXED_NOW_VN.plusHours(2), FIXED_NOW_VN.plusHours(3).plusMinutes(30),
                FIXED_NOW_VN.minusMinutes(1)
        );
        Reservation validHold = createPersistedReservation(
                restaurant, customer, t2, "PENDING_PAYMENT", 100_000L,
                FIXED_NOW_VN.plusHours(2), FIXED_NOW_VN.plusHours(3).plusMinutes(30),
                FIXED_NOW_VN.plusMinutes(10)
        );

        int expiredCount = lifecycleService.expirePendingPaymentReservations();
        assertThat(expiredCount).isGreaterThanOrEqualTo(1);

        assertThat(reservationRepository.findById(expiredHold.getId()).orElseThrow().getStatus())
                .isEqualTo("EXPIRED");
        assertThat(reservationRepository.findById(validHold.getId()).orElseThrow().getStatus())
                .isEqualTo("PENDING_PAYMENT");

        List<ReservationStatusHistory> expiredHist =
                historyRepository.findByReservationIdOrderByChangedAtAsc(expiredHold.getId());
        assertThat(expiredHist).hasSize(1);
        assertThat(expiredHist.get(0).getActorType()).isEqualTo("SYSTEM");
        assertThat(expiredHist.get(0).getToStatus()).isEqualTo("EXPIRED");

        // E21 + E12: 1 CONFIRMED overdue by 46m (>= 45m) -> auto NO_SHOW; 1 CONFIRMED overdue by 30m (< 45m) stays CONFIRMED.
        Reservation overdue46m = createPersistedReservation(
                restaurant, customer, t3, "CONFIRMED", 0L,
                FIXED_NOW_VN.minusMinutes(46), FIXED_NOW_VN.plusMinutes(44), null
        );
        Reservation recent30m = createPersistedReservation(
                restaurant, customer, t4, "CONFIRMED", 0L,
                FIXED_NOW_VN.minusMinutes(30), FIXED_NOW_VN.plusMinutes(60), null
        );

        int noShowCount = lifecycleService.autoMarkOverdueConfirmedAsNoShow();
        assertThat(noShowCount).isGreaterThanOrEqualTo(1);

        assertThat(reservationRepository.findById(overdue46m.getId()).orElseThrow().getStatus())
                .isEqualTo("NO_SHOW");
        assertThat(reservationRepository.findById(recent30m.getId()).orElseThrow().getStatus())
                .isEqualTo("CONFIRMED");

        List<ReservationStatusHistory> noShowHist =
                historyRepository.findByReservationIdOrderByChangedAtAsc(overdue46m.getId());
        assertThat(noShowHist).hasSize(1);
        assertThat(noShowHist.get(0).getActorType()).isEqualTo("SYSTEM");
        assertThat(noShowHist.get(0).getToStatus()).isEqualTo("NO_SHOW");

        // E12: Customer incremented from 2 -> 3 no-shows and auto-flagged force_deposit_flag = true!
        User reloadedCustomer = userRepository.findById(customer.getId()).orElseThrow();
        assertThat(reloadedCustomer.getNoShowCount30d()).isEqualTo(3);
        assertThat(reloadedCustomer.isForceDepositFlag()).isTrue();
    }

    private Restaurant createActiveRestaurant(
            String confirmMode, String depositPolicy, String depositAmountType, Long depositValue
    ) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        Restaurant r = new Restaurant();
        r.setName("Lifecycle Bistro " + UUID.randomUUID().toString().substring(0, 6));
        r.setSlug("lifecycle-bistro-" + UUID.randomUUID().toString().substring(0, 8));
        r.setAddress("99 Pasteur, District 1");
        r.setDistrict("District 1");
        r.setCity("Ho Chi Minh City");
        r.setSlotStepMinutes(30);
        r.setEstimatedTurnMinutes(90);
        r.setShowTurnLimitNote(false);
        r.setMinAdvanceMinutes(30);
        r.setMaxAdvanceDays(30);
        r.setFreeCancelCutoffMinutes(120);
        r.setGracePeriodMinutes(15);
        r.setConfirmationMode(confirmMode);
        r.setDepositPolicy(depositPolicy);
        r.setDepositAmountType(depositAmountType);
        r.setDepositValue(depositValue);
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
        t.setPosX(0);
        t.setPosY(0);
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

    private MenuCategory createCategory(Restaurant restaurant, String name, boolean active) {
        return transactionTemplate.execute(status -> {
            MenuCategory cat = new MenuCategory();
            cat.setRestaurant(restaurant);
            cat.setName(name);
            cat.setSortOrder(1);
            cat.setIsActive(active);
            entityManager.persist(cat);
            entityManager.flush();
            return cat;
        });
    }

    private MenuItem createMenuItem(
            Restaurant restaurant, MenuCategory category, String name, long price, boolean preorderable, String status
    ) {
        MenuItem item = new MenuItem();
        item.setRestaurant(restaurant);
        item.setMenuCategory(category);
        item.setName(name);
        item.setPrice(price);
        item.setIsSignature(true);
        item.setIsAvailablePreorder(preorderable);
        item.setStatus(status);
        item.setCreatedAt(Date.from(FIXED_NOW_VN.toInstant()));
        return menuItemRepository.save(item);
    }

    private User createUser(String fullName, int noShowCount30d, boolean forceDeposit) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        User u = new User();
        u.setFullName(fullName);
        u.setEmail("k3-p3-" + UUID.randomUUID().toString().substring(0, 10) + "@tablehub.local");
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

    private Reservation createPersistedReservation(
            Restaurant restaurant,
            User customer,
            DiningTable table,
            String status,
            long depositAmount,
            ZonedDateTime startVn,
            ZonedDateTime endVn,
            ZonedDateTime paymentExpiresVn
    ) {
        Date now = Date.from(FIXED_NOW_VN.toInstant());
        Reservation r = new Reservation();
        r.setBookingCode("TH-LC-" + UUID.randomUUID().toString().substring(0, 6));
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
        r.setDepositRequiredAmount(depositAmount);
        r.setPaymentExpiresAt(paymentExpiresVn != null ? BookingTime.toDate(paymentExpiresVn) : null);
        r.setPreorderTotalEstimate(0L);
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
