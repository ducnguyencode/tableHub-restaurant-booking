package com.repositories.booking;

import com.entities.Promotion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BookingPromotionRepository extends JpaRepository<Promotion, Long> {

    List<Promotion> findByRestaurantIdAndIsActiveTrue(Long restaurantId);

    Optional<Promotion> findByIdAndRestaurantId(Long id, Long restaurantId);
}
