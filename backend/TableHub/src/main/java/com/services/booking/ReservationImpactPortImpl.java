package com.services.booking;

import com.entities.Reservation;
import com.entities.ReservationTable;
import com.dto.booking.LiveBoardDtos.ReasonRequest;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationTableRepository;
import com.services.operations.port.ReservationImpactPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;

/**
 * Production K3 implementation of K4's ReservationImpactPort (rules E05 and E27).
 * Replaces the fallback stub in OperationsDefaultPortsConfig automatically.
 */
@Service
public class ReservationImpactPortImpl implements ReservationImpactPort {

    private final ReservationRepository reservationRepository;
    private final ReservationTableRepository reservationTableRepository;
    private final Clock clock;
    private final ReservationOperationsService operationsService;

    public ReservationImpactPortImpl(
            ReservationRepository reservationRepository,
            ReservationTableRepository reservationTableRepository,
            Clock clock,
            ReservationOperationsService operationsService
    ) {
        this.reservationRepository = reservationRepository;
        this.reservationTableRepository = reservationTableRepository;
        this.clock = clock;
        this.operationsService = operationsService;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveCheckedInOnTable(Long restaurantId, Long tableId) {
        return reservationRepository.existsCheckedInOnTable(restaurantId, tableId);
    }

    @Override
    @Transactional(readOnly = true)
    public long countFutureConfirmedConflictingTable(
            Long restaurantId,
            Long tableId,
            int newCapacity,
            boolean willDisable
    ) {
        Date now = Date.from(clock.instant());
        List<Reservation> upcoming = reservationRepository
                .findFutureActiveReservationsOnTable(restaurantId, tableId, now);

        if (willDisable) {
            return upcoming.size();
        }

        long impacted = 0;
        for (Reservation reservation : upcoming) {
            List<ReservationTable> assigned =
                    reservationTableRepository.findByReservationIdWithTable(reservation.getId());
            int adjustedTotalCapacity = 0;
            for (ReservationTable rt : assigned) {
                if (rt.getDiningTable().getId().equals(tableId)) {
                    adjustedTotalCapacity += newCapacity;
                } else {
                    adjustedTotalCapacity += rt.getDiningTable().getCapacity();
                }
            }
            if (adjustedTotalCapacity < reservation.getGuestCount()) {
                impacted++;
            }
        }
        return impacted;
    }

    @Override
    @Transactional(readOnly = true)
    public long countFutureConfirmedOutsideShift(
            Long restaurantId,
            int dayOfWeek,
            LocalTime shiftOpensAt,
            LocalTime shiftClosesAt
    ) {
        Date now = Date.from(clock.instant());
        List<Reservation> upcoming = reservationRepository
                .findFutureActiveReservationsByRestaurant(restaurantId, now);

        long impacted = 0;
        for (Reservation reservation : upcoming) {
            ZonedDateTime startVn = BookingTime.toVnZonedDateTime(reservation.getStartsAt());
            ZonedDateTime endVn = BookingTime.toVnZonedDateTime(reservation.getEndsAt());
            if (startVn.getDayOfWeek().getValue() != dayOfWeek) {
                continue;
            }
            LocalTime startTime = startVn.toLocalTime();
            LocalTime endTime = endVn.toLocalTime();
            boolean overlapsShift = startTime.isBefore(shiftClosesAt) && endTime.isAfter(shiftOpensAt);
            if (overlapsShift) {
                impacted++;
            }
        }
        return impacted;
    }

    @Override
    @Transactional(readOnly = true)
    public long countFutureConfirmedOnDate(Long restaurantId, LocalDate specificDate) {
        Date now = Date.from(clock.instant());
        List<Reservation> upcoming = reservationRepository
                .findFutureActiveReservationsByRestaurant(restaurantId, now);

        return upcoming.stream()
                .filter(r -> BookingTime.toVnZonedDateTime(r.getStartsAt()).toLocalDate().equals(specificDate))
                .count();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ImpactedReservation> listFutureActiveOnDate(Long restaurantId, LocalDate specificDate) {
        Date now = Date.from(clock.instant());
        return reservationRepository.findFutureActiveReservationsByRestaurant(restaurantId, now).stream()
                .filter(r -> BookingTime.toVnZonedDateTime(r.getStartsAt()).toLocalDate().equals(specificDate))
                .map(r -> new ImpactedReservation(
                        r.getId(),
                        r.getBookingCode(),
                        r.getContactName(),
                        r.getGuestCount(),
                        BookingTime.toVnOffsetDateTime(r.getStartsAt()),
                        r.getStatus(),
                        r.getDepositRequiredAmount(),
                        r.getUser() != null ? r.getUser().getId() : null
                ))
                .toList();
    }

    // E05: same path as a manual cancel at the counter (history, board event, full refund request)
    @Override
    public void cancelForClosure(Long restaurantId, Long reservationId, String reason) {
        operationsService.cancelByRestaurant(restaurantId, reservationId, new ReasonRequest(reason));
    }
}
