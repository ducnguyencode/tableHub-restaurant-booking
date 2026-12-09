package com.repositories;

import com.dto.me.MembershipView;
import com.entities.RestaurantMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RestaurantMembershipRepository extends JpaRepository<RestaurantMember, Long> {

    @Query("SELECT m.memberRole FROM RestaurantMember m "
        + "WHERE m.restaurant.id = :restaurantId AND m.user.id = :userId AND m.status = 'ACTIVE'")
    Optional<String> findActiveRole(@Param("restaurantId") Long restaurantId, @Param("userId") Long userId);

    @Query("SELECT new com.dto.me.MembershipView(m.restaurant.id, m.memberRole) FROM RestaurantMember m "
        + "WHERE m.user.id = :userId AND m.status = 'ACTIVE' ORDER BY m.restaurant.id")
    List<MembershipView> findActiveMemberships(@Param("userId") Long userId);
}
