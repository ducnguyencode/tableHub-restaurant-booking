package com.repositories.booking;

import com.entities.DiningTable;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BookingDiningTableRepository extends JpaRepository<DiningTable, Long> {

    List<DiningTable> findByRestaurantIdOrderByAreaNameAscTableCodeAsc(Long restaurantId);

    List<DiningTable> findByRestaurantIdAndIsActiveTrueOrderByCapacityAscIdAsc(Long restaurantId);

    @Query("""
            SELECT t FROM DiningTable t
            WHERE t.restaurant.id = :restaurantId
              AND t.isActive = true
              AND t.minPartySize <= :guestCount
              AND t.capacity >= :guestCount
            ORDER BY t.capacity ASC, t.id ASC
            """)
    List<DiningTable> findSingleTableCandidates(
            @Param("restaurantId") Long restaurantId,
            @Param("guestCount") int guestCount
    );

    // Plain FOR UPDATE works identically on both MySQL 8 and MariaDB 11.4+.
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = """
                    SELECT * FROM dining_table
                    WHERE id = :id
                      AND restaurant_id = :restaurantId
                      AND is_active = 1
                    FOR UPDATE
                    """,
            nativeQuery = true
    )
    Optional<DiningTable> findActiveByIdAndRestaurantIdForUpdate(
            @Param("id") Long id,
            @Param("restaurantId") Long restaurantId
    );

    // Strictly ORDER BY id ASC before locking to eliminate deadlocks on multi-table allocations (E09).
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = """
                    SELECT * FROM dining_table
                    WHERE restaurant_id = :restaurantId
                      AND id IN (:tableIds)
                      AND is_active = 1
                    ORDER BY id ASC
                    FOR UPDATE
                    """,
            nativeQuery = true
    )
    List<DiningTable> findActiveByRestaurantIdAndIdInForUpdateOrderByIdAsc(
            @Param("restaurantId") Long restaurantId,
            @Param("tableIds") List<Long> tableIds
    );

    // Locks both old and new tables in strictly ascending ID order during reassignment (E09),
    // even if a previously assigned table was later deactivated.
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(
            value = """
                    SELECT * FROM dining_table
                    WHERE restaurant_id = :restaurantId
                      AND id IN (:tableIds)
                    ORDER BY id ASC
                    FOR UPDATE
                    """,
            nativeQuery = true
    )
    List<DiningTable> findByRestaurantIdAndIdInForUpdateOrderByIdAsc(
            @Param("restaurantId") Long restaurantId,
            @Param("tableIds") List<Long> tableIds
    );
}
