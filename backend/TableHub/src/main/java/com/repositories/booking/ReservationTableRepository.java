package com.repositories.booking;

import com.entities.ReservationTable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReservationTableRepository extends JpaRepository<ReservationTable, Long> {

    @Query("""
            SELECT rt
            FROM ReservationTable rt
            JOIN FETCH rt.diningTable t
            WHERE rt.reservation.id = :reservationId
            ORDER BY t.id ASC
            """)
    List<ReservationTable> findByReservationIdWithTable(@Param("reservationId") Long reservationId);

    @Query("""
            SELECT rt
            FROM ReservationTable rt
            JOIN FETCH rt.diningTable t
            WHERE rt.reservation.id IN :reservationIds
            ORDER BY rt.reservation.id ASC, t.id ASC
            """)
    List<ReservationTable> findByReservationIdInWithTable(@Param("reservationIds") List<Long> reservationIds);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ReservationTable rt WHERE rt.reservation.id = :reservationId")
    void deleteAllByReservationId(@Param("reservationId") Long reservationId);
}
