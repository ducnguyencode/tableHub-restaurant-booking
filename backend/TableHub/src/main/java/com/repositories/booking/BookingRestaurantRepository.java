package com.repositories.booking;

import com.entities.Restaurant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingRestaurantRepository extends JpaRepository<Restaurant, Long> {
}
