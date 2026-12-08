package com.repositories;

import com.entities.Restaurant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface RestaurantRepository extends JpaRepository<Restaurant, Long>, JpaSpecificationExecutor<Restaurant> {
    Optional<Restaurant> findByIdAndStatus(Long id, String status);
    Optional<Restaurant> findBySlugAndStatus(String slug, String status);
    boolean existsBySlugAndIdNot(String slug, long id);
}
