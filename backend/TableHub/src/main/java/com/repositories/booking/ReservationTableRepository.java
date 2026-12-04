package com.repositories.booking;

import com.entities.ReservationTable;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
