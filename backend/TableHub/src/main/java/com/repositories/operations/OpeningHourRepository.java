package com.repositories.operations;

import com.entities.OpeningHour;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OpeningHourRepository extends JpaRepository<OpeningHour, Long> {

    List<OpeningHour> findByRestaurantIdOrderByDayOfWeekAscOpensAtAsc(Long restaurantId);

    List<OpeningHour> findByRestaurantIdAndDayOfWeekOrderByOpensAtAsc(Long restaurantId, int dayOfWeek);

    Optional<OpeningHour> findByIdAndRestaurantId(Long id, Long restaurantId);

    long countByRestaurantId(Long restaurantId);

    @Query("select count(h) > 0 from OpeningHour h where h.restaurant.id = :restaurantId and h.opensAt < h.closesAt")
    boolean hasValidOpeningShift(@Param("restaurantId") Long restaurantId);
}
