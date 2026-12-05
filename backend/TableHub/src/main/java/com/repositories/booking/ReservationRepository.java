package com.repositories.booking;

import com.entities.Reservation;
import com.entities.ReservationTable;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Date;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    // Plain FOR UPDATE prevents race conditions between concurrent state transitions (E19)
    // and works identically on both MySQL 8 and MariaDB 11.4+.
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = "SELECT * FROM reservation WHERE id = :id FOR UPDATE",
            nativeQuery = true
    )
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = "SELECT * FROM reservation WHERE id = :id AND customer_id = :customerId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Reservation> findByIdAndCustomerIdForUpdate(
            @Param("id") Long id,
            @Param("customerId") Long customerId
    );

    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = "SELECT * FROM reservation WHERE id = :id AND restaurant_id = :restaurantId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Reservation> findByIdAndRestaurantIdForUpdate(
            @Param("id") Long id,
            @Param("restaurantId") Long restaurantId
    );

    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = "SELECT * FROM reservation WHERE qr_token = :qrToken AND restaurant_id = :restaurantId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Reservation> findByQrTokenAndRestaurantIdForUpdate(
            @Param("qrToken") String qrToken,
            @Param("restaurantId") Long restaurantId
    );

    @Query("""
            SELECT COUNT(rt.id) > 0
            FROM ReservationTable rt
            JOIN rt.reservation r
            WHERE rt.restaurantId = :restaurantId
              AND rt.diningTable.id IN :tableIds
              AND r.id <> :excludeReservationId
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :reqEnd
              AND (
                  (r.status = 'CHECKED_IN' AND (r.endsAt > :reqStart OR :nowPlus15 > :reqStart))
                  OR (r.status <> 'CHECKED_IN' AND r.endsAt > :reqStart)
              )
            """)
    boolean existsActiveConflictForTablesExcludingReservation(
            @Param("restaurantId") Long restaurantId,
            @Param("tableIds") List<Long> tableIds,
            @Param("excludeReservationId") Long excludeReservationId,
            @Param("reqStart") Date reqStart,
            @Param("reqEnd") Date reqEnd,
            @Param("now") Date now,
            @Param("nowPlus15") Date nowPlus15
    );

    @Query("""
            SELECT DISTINCT r
            FROM ReservationTable rt
            JOIN rt.reservation r
            WHERE rt.restaurantId = :restaurantId
              AND rt.diningTable.id IN :tableIds
              AND r.id <> :excludeReservationId
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :newEnd
              AND r.endsAt > :currentStart
            ORDER BY r.startsAt ASC
            """)
    List<Reservation> findConflictingReservationsForExtension(
            @Param("restaurantId") Long restaurantId,
            @Param("tableIds") List<Long> tableIds,
            @Param("excludeReservationId") Long excludeReservationId,
            @Param("currentStart") Date currentStart,
            @Param("newEnd") Date newEnd,
            @Param("now") Date now
    );

    @Query("""
            SELECT r
            FROM Reservation r
            WHERE r.restaurant.id = :restaurantId
              AND (
                  (r.startsAt < :dayEnd AND r.endsAt > :dayStart)
                  OR (:includeActiveCheckedIn = true AND r.status = 'CHECKED_IN')
              )
            ORDER BY r.startsAt ASC, r.id ASC
            """)
    List<Reservation> findLiveBoardReservations(
            @Param("restaurantId") Long restaurantId,
            @Param("dayStart") Date dayStart,
            @Param("dayEnd") Date dayEnd,
            @Param("includeActiveCheckedIn") boolean includeActiveCheckedIn
    );

    @Query("""
            SELECT COUNT(rt.id) > 0
            FROM ReservationTable rt
            JOIN rt.reservation r
            WHERE rt.restaurantId = :restaurantId
              AND rt.diningTable.id IN :tableIds
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :reqEnd
              AND (
                  (r.status = 'CHECKED_IN' AND (r.endsAt > :reqStart OR :nowPlus15 > :reqStart))
                  OR (r.status <> 'CHECKED_IN' AND r.endsAt > :reqStart)
              )
            """)
    boolean existsActiveConflictForTables(
            @Param("restaurantId") Long restaurantId,
            @Param("tableIds") List<Long> tableIds,
            @Param("reqStart") Date reqStart,
            @Param("reqEnd") Date reqEnd,
            @Param("now") Date now,
            @Param("nowPlus15") Date nowPlus15
    );

    @Query("""
            SELECT rt
            FROM ReservationTable rt
            JOIN FETCH rt.reservation r
            JOIN FETCH rt.diningTable t
            WHERE rt.restaurantId = :restaurantId
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :windowEnd
              AND (
                  (r.status = 'CHECKED_IN' AND (r.endsAt > :windowStart OR :nowPlus15 > :windowStart))
                  OR (r.status <> 'CHECKED_IN' AND r.endsAt > :windowStart)
              )
            """)
    List<ReservationTable> findActiveAllocationsInWindow(
            @Param("restaurantId") Long restaurantId,
            @Param("windowStart") Date windowStart,
            @Param("windowEnd") Date windowEnd,
            @Param("now") Date now,
            @Param("nowPlus15") Date nowPlus15
    );

    @Query("""
            SELECT COUNT(r.id)
            FROM Reservation r
            WHERE r.user.id = :customerId
              AND r.endsAt > :now
              AND (
                  r.status IN ('CONFIRMED', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
            """)
    long countActiveUpcomingByCustomerId(
            @Param("customerId") Long customerId,
            @Param("now") Date now
    );

    @Query("""
            SELECT COUNT(r.id) > 0
            FROM Reservation r
            WHERE r.user.id = :customerId
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :reqEnd
              AND r.endsAt > :reqStart
            """)
    boolean existsOverlappingActiveByCustomerId(
            @Param("customerId") Long customerId,
            @Param("reqStart") Date reqStart,
            @Param("reqEnd") Date reqEnd,
            @Param("now") Date now
    );

    @Query("""
            SELECT COUNT(r.id) > 0
            FROM Reservation r
            WHERE r.user.id = :customerId
              AND r.id <> :excludeReservationId
              AND (
                  r.status IN ('CONFIRMED', 'CHECKED_IN', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
              AND r.startsAt < :reqEnd
              AND r.endsAt > :reqStart
            """)
    boolean existsOverlappingActiveByCustomerIdExcludingReservation(
            @Param("customerId") Long customerId,
            @Param("excludeReservationId") Long excludeReservationId,
            @Param("reqStart") Date reqStart,
            @Param("reqEnd") Date reqEnd,
            @Param("now") Date now
    );

    @Query("""
            SELECT r.id
            FROM Reservation r
            WHERE r.status = 'PENDING_PAYMENT'
              AND r.paymentExpiresAt IS NOT NULL
              AND r.paymentExpiresAt <= :now
            ORDER BY r.paymentExpiresAt ASC
            """)
    List<Long> findExpiredPendingPaymentIds(@Param("now") Date now);

    @Query("""
            SELECT r.id
            FROM Reservation r
            WHERE r.status = 'CONFIRMED'
              AND r.startsAt <= :cutoffStartsAt
            ORDER BY r.startsAt ASC
            """)
    List<Long> findOverdueConfirmedForAutoNoShowIds(@Param("cutoffStartsAt") Date cutoffStartsAt);

    @Query("""
            SELECT r
            FROM Reservation r
            JOIN FETCH r.restaurant
            WHERE r.user.id = :customerId
            ORDER BY r.startsAt DESC
            """)
    List<Reservation> findByCustomerIdWithRestaurantOrderByStartsAtDesc(@Param("customerId") Long customerId);

    @Query("""
            SELECT r
            FROM Reservation r
            JOIN FETCH r.restaurant
            WHERE r.id = :id
              AND r.user.id = :customerId
            """)
    Optional<Reservation> findByIdAndCustomerIdWithRestaurant(
            @Param("id") Long id,
            @Param("customerId") Long customerId
    );

    @Query("""
            SELECT COUNT(rt.id) > 0
            FROM ReservationTable rt
            JOIN rt.reservation r
            WHERE rt.restaurantId = :restaurantId
              AND rt.diningTable.id = :tableId
              AND r.status = 'CHECKED_IN'
            """)
    boolean existsCheckedInOnTable(
            @Param("restaurantId") Long restaurantId,
            @Param("tableId") Long tableId
    );

    @Query("""
            SELECT DISTINCT r
            FROM ReservationTable rt
            JOIN rt.reservation r
            WHERE rt.restaurantId = :restaurantId
              AND rt.diningTable.id = :tableId
              AND r.endsAt > :now
              AND (
                  r.status IN ('CONFIRMED', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
            """)
    List<Reservation> findFutureActiveReservationsOnTable(
            @Param("restaurantId") Long restaurantId,
            @Param("tableId") Long tableId,
            @Param("now") Date now
    );

    @Query("""
            SELECT r
            FROM Reservation r
            WHERE r.restaurant.id = :restaurantId
              AND r.endsAt > :now
              AND (
                  r.status IN ('CONFIRMED', 'PENDING_APPROVAL')
                  OR (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt > :now)
              )
            """)
    List<Reservation> findFutureActiveReservationsByRestaurant(
            @Param("restaurantId") Long restaurantId,
            @Param("now") Date now
    );
}
