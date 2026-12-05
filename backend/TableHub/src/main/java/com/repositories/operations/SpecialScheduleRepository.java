package com.repositories.operations;

import com.entities.SpecialSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

public interface SpecialScheduleRepository extends JpaRepository<SpecialSchedule, Long> {

    List<SpecialSchedule> findByRestaurantIdAndSpecificDateGreaterThanEqualOrderBySpecificDateAsc(
        Long restaurantId,
        Date fromDate
    );

    Optional<SpecialSchedule> findByRestaurantIdAndSpecificDate(Long restaurantId, Date specificDate);

    Optional<SpecialSchedule> findByIdAndRestaurantId(Long id, Long restaurantId);
}
