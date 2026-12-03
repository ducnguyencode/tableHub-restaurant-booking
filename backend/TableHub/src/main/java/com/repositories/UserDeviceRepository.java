package com.repositories;

import com.entities.UserDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface UserDeviceRepository extends JpaRepository<UserDevice, Long> {

    Optional<UserDevice> findByFcmToken(String fcmToken);

    @Query("SELECT d FROM UserDevice d WHERE d.user.id = :userId")
    List<UserDevice> findAllByUserId(@Param("userId") Long userId);

    @Modifying
    @Transactional
    @Query("DELETE FROM UserDevice d WHERE d.fcmToken = :token")
    int deleteByToken(@Param("token") String token);

    @Modifying
    @Transactional
    @Query("DELETE FROM UserDevice d WHERE d.user.id = :userId AND d.fcmToken = :token")
    int deleteByUserIdAndToken(@Param("userId") Long userId, @Param("token") String token);
}
