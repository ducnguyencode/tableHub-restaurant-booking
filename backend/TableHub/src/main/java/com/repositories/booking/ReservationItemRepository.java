package com.repositories.booking;

import com.entities.ReservationItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReservationItemRepository extends JpaRepository<ReservationItem, Long> {

    List<ReservationItem> findByReservationIdOrderByIdAsc(Long reservationId);
}
