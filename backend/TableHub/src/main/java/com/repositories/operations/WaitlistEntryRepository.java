package com.repositories.operations;

import com.entities.WaitlistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

public interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, Long> {

    List<WaitlistEntry> findByRestaurantIdAndStatusInOrderByCreatedAtAsc(
        Long restaurantId,
        List<String> statuses
    );

    Optional<WaitlistEntry> findByIdAndRestaurantId(Long id, Long restaurantId);

    long countByRestaurantIdAndCreatedAtBetween(
        Long restaurantId,
        Date startOfDay,
        Date endOfDay
    );

    List<WaitlistEntry> findByRestaurantIdAndStatusAndGuestCountLessThanEqualOrderByCreatedAtAsc(
        Long restaurantId,
        String status,
        int maxCapacity
    );
}
