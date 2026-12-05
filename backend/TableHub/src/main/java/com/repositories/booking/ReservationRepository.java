package com.repositories.booking;

import com.entities.Reservation;
import com.entities.ReservationTable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Date;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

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
