package com.repositories;

import com.entities.Restaurant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface RestaurantRepository extends JpaRepository<Restaurant, Long>, JpaSpecificationExecutor<Restaurant> {
    Optional<Restaurant> findByIdAndStatus(Long id, String status);
    Optional<Restaurant> findBySlugAndStatus(String slug, String status);
    boolean existsBySlugAndIdNot(String slug, long id);
    Page<Restaurant> findByStatusOrderByCreatedAtAscIdAsc(String status, Pageable pageable);

    @Query(value = "select * from restaurant where id = :id for update", nativeQuery = true)
    Optional<Restaurant> findForUpdate(@Param("id") long id);
}
