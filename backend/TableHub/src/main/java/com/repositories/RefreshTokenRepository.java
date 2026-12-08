package com.repositories;

import com.entities.RefreshToken;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    @Query(value = "select * from refresh_token where token_hash = :hash for update", nativeQuery = true)
    Optional<RefreshToken> findForUpdate(@Param("hash") String hash);
}
