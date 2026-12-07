package com.repositories.booking;

import com.entities.User;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BookingUserRepository extends JpaRepository<User, Long> {

    // Plain FOR UPDATE (without MySQL-only "OF alias") works identically on both MySQL 8 and MariaDB 11.4+.
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query(value = "SELECT * FROM `user` WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<User> findByIdForUpdate(@Param("id") Long id);
}
