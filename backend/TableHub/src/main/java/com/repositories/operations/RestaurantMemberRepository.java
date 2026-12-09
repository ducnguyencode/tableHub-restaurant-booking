package com.repositories.operations;

import com.entities.RestaurantMember;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RestaurantMemberRepository extends JpaRepository<RestaurantMember, Long> {

    List<RestaurantMember> findByRestaurantIdOrderByMemberRoleAscCreatedAtAsc(Long restaurantId);

    Optional<RestaurantMember> findByRestaurantIdAndUserId(Long restaurantId, Long userId);

    Optional<RestaurantMember> findByIdAndRestaurantId(Long id, Long restaurantId);

    boolean existsByRestaurantIdAndMemberRoleAndStatusAndUserStatus(
        Long restaurantId, String role, String membershipStatus, String accountStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM RestaurantMember m WHERE m.restaurant.id = :restaurantId AND m.status = 'ACTIVE'")
    List<RestaurantMember> findActiveMembersForUpdate(@Param("restaurantId") Long restaurantId);
}
