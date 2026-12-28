package com.services.operations;

import com.dto.operations.ScheduleDtos;
import com.dto.operations.ScheduleDtos.*;
import com.entities.OpeningHour;
import com.entities.Restaurant;
import com.entities.SpecialSchedule;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.SpecialScheduleRepository;
import com.services.notification.NotificationService;
import com.services.operations.port.OperationsException;
import com.services.operations.port.ReservationImpactPort;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

@Service
public class ScheduleService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OpeningHourRepository openingHourRepository;
    private final SpecialScheduleRepository specialScheduleRepository;
    private final EntityManager entityManager;
    private final RestaurantAccessPort accessPort;
    private final ReservationImpactPort reservationImpactPort;
    private final NotificationService notifications;

    public ScheduleService(
        OpeningHourRepository openingHourRepository,
        SpecialScheduleRepository specialScheduleRepository,
        EntityManager entityManager,
        RestaurantAccessPort accessPort,
        ReservationImpactPort reservationImpactPort,
        NotificationService notifications
    ) {
        this.notifications = notifications;
        this.openingHourRepository = openingHourRepository;
        this.specialScheduleRepository = specialScheduleRepository;
        this.entityManager = entityManager;
        this.accessPort = accessPort;
        this.reservationImpactPort = reservationImpactPort;
    }

    @Transactional(readOnly = true)
    public List<OpeningHourResponse> listOpeningHours(Long restaurantId) {
        requireStaffOrOwner(restaurantId);
        return openingHourRepository.findByRestaurantIdOrderByDayOfWeekAscOpensAtAsc(restaurantId)
            .stream()
            .map(OpeningHourResponse::from)
            .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OpeningHourResponse addOpeningHour(Long restaurantId, UpsertOpeningHourRequest req) {
        requireOwner(restaurantId);
        accessPort.lockRestaurantForUpdate(restaurantId);
        if (!req.opensAt().isBefore(req.closesAt())) {
            throw new OperationsException(
                HttpStatus.BAD_REQUEST,
                "INVALID_SHIFT_TIME",
                "opensAt must be strictly before closesAt within the same day"
            );
        }

        List<OpeningHour> existingShifts = openingHourRepository
            .findByRestaurantIdAndDayOfWeekOrderByOpensAtAsc(restaurantId, req.dayOfWeek());

        for (OpeningHour shift : existingShifts) {
            LocalTime existingOpen = ScheduleDtos.toLocalTime(shift.getOpensAt());
            LocalTime existingClose = ScheduleDtos.toLocalTime(shift.getClosesAt());
            boolean overlaps = existingOpen.isBefore(req.closesAt()) && existingClose.isAfter(req.opensAt());
            if (overlaps) {
                throw new OperationsException(
                    HttpStatus.CONFLICT,
                    "OVERLAPPING_SHIFT",
                    "New shift (" + req.opensAt() + "-" + req.closesAt() + ") overlaps with existing shift " + shift.getShiftName()
                );
            }
        }

        OpeningHour entity = new OpeningHour();
        entity.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        entity.setDayOfWeek(req.dayOfWeek());
        entity.setShiftName(req.shiftName().trim());
        entity.setOpensAt(Time.valueOf(req.opensAt()));
        entity.setClosesAt(Time.valueOf(req.closesAt()));

        return OpeningHourResponse.from(openingHourRepository.save(entity));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteOpeningHour(Long restaurantId, Long shiftId) {
        requireOwner(restaurantId);
        accessPort.lockRestaurantForUpdate(restaurantId);

        OpeningHour shift = openingHourRepository.findByIdAndRestaurantId(shiftId, restaurantId)
            .orElseThrow(() -> new OperationsException(HttpStatus.NOT_FOUND, "SHIFT_NOT_FOUND", "Opening shift not found"));

        if (accessPort.isRestaurantActive(restaurantId) && openingHourRepository.countByRestaurantId(restaurantId) <= 1) {
            throw new OperationsException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "LAST_OPENING_SHIFT",
                "An ACTIVE restaurant must retain at least one opening shift"
            );
        }

        long impacted = reservationImpactPort.countFutureConfirmedOutsideShift(
            restaurantId,
            shift.getDayOfWeek(),
            ScheduleDtos.toLocalTime(shift.getOpensAt()),
            ScheduleDtos.toLocalTime(shift.getClosesAt())
        );
        if (impacted > 0) {
            throw new OperationsException(
                HttpStatus.CONFLICT,
                "SHIFT_HAS_FUTURE_RESERVATIONS",
                "Cannot delete shift because " + impacted + " upcoming reservation(s) fall within this time range"
            );
        }

        openingHourRepository.delete(shift);
    }

    @Transactional(readOnly = true)
    public List<SpecialScheduleResponse> listUpcomingSpecialSchedules(Long restaurantId) {
        requireStaffOrOwner(restaurantId);
        Date today = java.sql.Date.valueOf(LocalDate.now(VN_ZONE));
        return specialScheduleRepository
            .findByRestaurantIdAndSpecificDateGreaterThanEqualOrderBySpecificDateAsc(restaurantId, today)
            .stream()
            .map(SpecialScheduleResponse::from)
            .toList();
    }

    @Transactional
    public SpecialScheduleResponse upsertSpecialSchedule(Long restaurantId, UpsertSpecialScheduleRequest req) {
        requireOwner(restaurantId);

        if (!req.isClosed()) {
            if (req.opensAt() == null || req.closesAt() == null || !req.opensAt().isBefore(req.closesAt())) {
                throw new OperationsException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SPECIAL_HOURS",
                    "When open on a special date, opensAt must be strictly before closesAt"
                );
            }
        } else {
            // Guardrail E05: a sudden closure must deal with the bookings already made for that date
            List<ReservationImpactPort.ImpactedReservation> impacted =
                reservationImpactPort.listFutureActiveOnDate(restaurantId, req.specificDate());
            if (!impacted.isEmpty()) {
                if (!Boolean.TRUE.equals(req.cancelAffectedReservations())) {
                    throw new OperationsException(
                        HttpStatus.CONFLICT,
                        "DATE_HAS_FUTURE_RESERVATIONS",
                        "Date " + req.specificDate() + " has " + impacted.size()
                            + " upcoming reservation(s). Confirm cancelling them to close this date."
                    );
                }
                cancelForClosure(restaurantId, req.specificDate(), req.note(), impacted);
            }
        }

        Date sqlDate = java.sql.Date.valueOf(req.specificDate());
        SpecialSchedule entity = specialScheduleRepository
            .findByRestaurantIdAndSpecificDate(restaurantId, sqlDate)
            .orElseGet(SpecialSchedule::new);

        entity.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        entity.setSpecificDate(sqlDate);
        entity.setIsClosed(req.isClosed());
        entity.setOpensAt(req.isClosed() ? null : Time.valueOf(req.opensAt()));
        entity.setClosesAt(req.isClosed() ? null : Time.valueOf(req.closesAt()));
        entity.setForceDeposit(req.forceDeposit());
        entity.setDepositOverridePerGuest(req.depositOverridePerGuest());
        entity.setNote(req.note());

        return SpecialScheduleResponse.from(specialScheduleRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public ClosureImpactResponse previewClosure(Long restaurantId, LocalDate specificDate) {
        requireOwner(restaurantId);
        List<ReservationImpactPort.ImpactedReservation> impacted =
            reservationImpactPort.listFutureActiveOnDate(restaurantId, specificDate);
        long deposits = impacted.stream().mapToLong(ReservationImpactPort.ImpactedReservation::depositRequiredAmount).sum();
        return new ClosureImpactResponse(specificDate, impacted.size(), deposits, impacted);
    }

    // E05: cancel every booking of the closed day (full refund via the booking/finance modules) and apologise
    private void cancelForClosure(Long restaurantId, LocalDate date, String note,
                                  List<ReservationImpactPort.ImpactedReservation> impacted) {
        String restaurantName = entityManager.find(Restaurant.class, restaurantId).getName();
        String reason = "The restaurant is closed on " + date + (note == null || note.isBlank() ? "" : ": " + note.trim());
        if (reason.length() > 500) {
            reason = reason.substring(0, 500);
        }
        for (ReservationImpactPort.ImpactedReservation booking : impacted) {
            reservationImpactPort.cancelForClosure(restaurantId, booking.id(), reason);
            if (booking.customerId() != null) {
                notifications.notifyUser(booking.customerId(), "RESERVATION_CANCELLED_BY_RESTAURANT",
                    "Your booking " + booking.bookingCode() + " was cancelled",
                    "We are sorry: " + restaurantName + " is closed on " + date
                        + ". Your booking has been cancelled and any deposit will be refunded in full.",
                    restaurantId, booking.id());
            }
        }
    }

    private void requireOwner(Long restaurantId) {
        if (!accessPort.isUserOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only restaurant OWNER can perform this action");
        }
    }

    private void requireStaffOrOwner(Long restaurantId) {
        if (!accessPort.isUserStaffOrOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not a member of this restaurant");
        }
    }
}
