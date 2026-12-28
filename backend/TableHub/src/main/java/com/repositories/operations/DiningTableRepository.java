package com.repositories.operations;

import com.entities.DiningTable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {

    List<DiningTable> findByRestaurantIdOrderByAreaNameAscTableCodeAsc(Long restaurantId);

    Optional<DiningTable> findByIdAndRestaurantId(Long id, Long restaurantId);

    boolean existsByRestaurantIdAndTableCodeIgnoreCase(Long restaurantId, String tableCode);

    long countByRestaurantIdAndIsActiveTrue(Long restaurantId);

    @Query(value = "select * from dining_table where id = :id and restaurant_id = :restaurantId for update", nativeQuery = true)
    Optional<DiningTable> findByIdAndRestaurantIdForUpdate(
        @Param("id") Long id,
        @Param("restaurantId") Long restaurantId
    );
}
