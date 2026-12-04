package com.repositories;

import com.entities.UserDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

public interface UserDeviceRepository extends JpaRepository<UserDevice, Long> {

    @Query("SELECT d FROM UserDevice d WHERE d.user.id = :userId")
    List<UserDevice> findAllByUserId(@Param("userId") Long userId);

    // A token belongs to one physical install: registering it again moves it to the current user.
    // Done in one statement so two parallel registrations of the same token cannot collide.
    @Modifying
    @Query(value = "INSERT INTO user_device (user_id, fcm_token, platform, last_active_at) "
        + "VALUES (:userId, :token, :platform, :now) "
        + "ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), platform = VALUES(platform), "
        + "last_active_at = VALUES(last_active_at)", nativeQuery = true)
    void upsert(@Param("userId") Long userId, @Param("token") String token,
                @Param("platform") String platform, @Param("now") Date now);

    @Modifying
    @Transactional
    @Query("DELETE FROM UserDevice d WHERE d.fcmToken = :token")
    int deleteByToken(@Param("token") String token);

    @Modifying
    @Transactional
    @Query("DELETE FROM UserDevice d WHERE d.user.id = :userId AND d.fcmToken = :token")
    int deleteByUserIdAndToken(@Param("userId") Long userId, @Param("token") String token);
}
