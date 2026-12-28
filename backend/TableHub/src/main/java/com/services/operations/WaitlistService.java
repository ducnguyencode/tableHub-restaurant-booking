package com.services.operations;

import com.dto.operations.WaitlistDtos.*;
import com.entities.Reservation;
import com.entities.Restaurant;
import com.entities.User;
import com.entities.WaitlistEntry;
import com.repositories.operations.WaitlistEntryRepository;
import com.services.operations.port.OperationsException;
import com.services.booking.port.RealtimeBoardEventPort;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

@Service
public class WaitlistService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final WaitlistEntryRepository waitlistRepository;
    private final EntityManager entityManager;
    private final RestaurantAccessPort accessPort;
    private final RealtimeBoardEventPort boardEvents;

    public WaitlistService(
        WaitlistEntryRepository waitlistRepository,
        EntityManager entityManager,
        RestaurantAccessPort accessPort,
        RealtimeBoardEventPort boardEvents
    ) {
        this.waitlistRepository = waitlistRepository;
        this.entityManager = entityManager;
        this.accessPort = accessPort;
        this.boardEvents = boardEvents;
    }

    @Transactional(readOnly = true)
    public List<WaitlistResponse> listActiveQueue(Long restaurantId) {
        requireStaffOrOwner(restaurantId);
        return waitlistRepository
            .findByRestaurantIdAndStatusInOrderByCreatedAtAsc(restaurantId, List.of("WAITING", "CALLED"))
            .stream()
            .map(WaitlistResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<WaitlistResponse> suggestCandidatesForFreedCapacity(Long restaurantId, int freedCapacity) {
        requireStaffOrOwner(restaurantId);
        return waitlistRepository
            .findByRestaurantIdAndStatusAndGuestCountLessThanEqualOrderByCreatedAtAsc(
                restaurantId, "WAITING", freedCapacity
            )
            .stream()
            .map(WaitlistResponse::from)
            .toList();
    }

    @Transactional
    public WaitlistResponse addToWaitlist(Long restaurantId, CreateWaitlistRequest req) {
        Long staffId = accessPort.getCurrentUserId();
        if (!accessPort.isUserStaffOrOwner(restaurantId, staffId)) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not a member of this restaurant");
        }

        LocalDate today = LocalDate.now(VN_ZONE);
        Date startOfDay = Date.from(today.atStartOfDay(VN_ZONE).toInstant());
        Date endOfDay = Date.from(today.plusDays(1).atStartOfDay(VN_ZONE).toInstant());
        long todayCount = waitlistRepository.countByRestaurantIdAndCreatedAtBetween(restaurantId, startOfDay, endOfDay);

        WaitlistEntry entry = new WaitlistEntry();
        entry.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        entry.setUser(entityManager.getReference(User.class, staffId));
        entry.setQueueNumber(String.format("Q%03d", todayCount + 1));
        entry.setContactName(req.contactName().trim());
        entry.setContactPhone(req.contactPhone().trim());
        entry.setGuestCount(req.guestCount());
        entry.setStatus("WAITING");
        entry.setNote(req.note());
        entry.setCreatedAt(new Date());

        WaitlistEntry saved = waitlistRepository.save(entry);
        boardEvents.publishBoardUpdated(restaurantId, "WAITLIST_ADDED", null);
        return WaitlistResponse.from(saved);
    }

    @Transactional
    public WaitlistResponse callGuest(Long restaurantId, Long entryId) {
        requireStaffOrOwner(restaurantId);
        WaitlistEntry entry = getEntryOrThrow(restaurantId, entryId);
        if (!"WAITING".equalsIgnoreCase(entry.getStatus())) {
            throw new OperationsException(HttpStatus.CONFLICT, "INVALID_WAITLIST_STATUS", "Only WAITING entries can be called");
        }
        entry.setStatus("CALLED");
        entry.setCalledAt(new Date());
        WaitlistEntry saved = waitlistRepository.save(entry);
        boardEvents.publishBoardUpdated(restaurantId, "WAITLIST_CALLED", null);
        return WaitlistResponse.from(saved);
    }

    @Transactional
    public WaitlistResponse markSeated(Long restaurantId, Long entryId, SeatWaitlistRequest req) {
        requireStaffOrOwner(restaurantId);
        WaitlistEntry entry = getEntryOrThrow(restaurantId, entryId);
        if (!"WAITING".equalsIgnoreCase(entry.getStatus()) && !"CALLED".equalsIgnoreCase(entry.getStatus())) {
            throw new OperationsException(HttpStatus.CONFLICT, "INVALID_WAITLIST_STATUS", "Waitlist entry is no longer active");
        }
        // the reservation must exist and belong to the same restaurant (no cross-restaurant linking)
        Reservation reservation = entityManager.find(Reservation.class, req.seatedReservationId());
        if (reservation == null || !restaurantId.equals(reservation.getRestaurant().getId())) {
            throw new OperationsException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                "Reservation not found in this restaurant");
        }
        entry.setStatus("SEATED");
        entry.setReservation(reservation);
        entry.setSeatedAt(new Date());
        WaitlistEntry saved = waitlistRepository.save(entry);
        boardEvents.publishBoardUpdated(restaurantId, "WAITLIST_SEATED", reservation.getId());
        return WaitlistResponse.from(saved);
    }

    @Transactional
    public WaitlistResponse skipGuest(Long restaurantId, Long entryId) {
        requireStaffOrOwner(restaurantId);
        WaitlistEntry entry = getEntryOrThrow(restaurantId, entryId);
        if (!"WAITING".equalsIgnoreCase(entry.getStatus()) && !"CALLED".equalsIgnoreCase(entry.getStatus())) {
            throw new OperationsException(HttpStatus.CONFLICT, "INVALID_WAITLIST_STATUS", "Cannot skip entry in current status");
        }
        entry.setStatus("SKIPPED");
        WaitlistEntry saved = waitlistRepository.save(entry);
        boardEvents.publishBoardUpdated(restaurantId, "WAITLIST_SKIPPED", null);
        return WaitlistResponse.from(saved);
    }

    private WaitlistEntry getEntryOrThrow(Long restaurantId, Long entryId) {
        return waitlistRepository.findByIdAndRestaurantId(entryId, restaurantId)
            .orElseThrow(() -> new OperationsException(HttpStatus.NOT_FOUND, "WAITLIST_NOT_FOUND", "Waitlist entry not found"));
    }

    private void requireStaffOrOwner(Long restaurantId) {
        if (!accessPort.isUserStaffOrOwner(restaurantId, accessPort.getCurrentUserId())) {
            throw new OperationsException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not a member of this restaurant");
        }
    }
}
