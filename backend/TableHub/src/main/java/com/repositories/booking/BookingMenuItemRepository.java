package com.repositories.booking;

import com.entities.MenuItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BookingMenuItemRepository extends JpaRepository<MenuItem, Long> {

    @Query("""
            SELECT m
            FROM MenuItem m
            JOIN FETCH m.menuCategory c
            WHERE m.restaurant.id = :restaurantId
              AND m.id IN :ids
            """)
    List<MenuItem> findByRestaurantIdAndIdInWithCategory(
            @Param("restaurantId") Long restaurantId,
            @Param("ids") List<Long> ids
    );
}
