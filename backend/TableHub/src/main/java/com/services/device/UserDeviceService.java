package com.services.device;

import com.dto.me.RegisterDeviceRequest;
import com.entities.User;
import com.entities.UserDevice;
import com.repositories.UserDeviceRepository;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

@Service
public class UserDeviceService {

    private final UserDeviceRepository devices;
    private final EntityManager entityManager;

    public UserDeviceService(UserDeviceRepository devices, EntityManager entityManager) {
        this.devices = devices;
        this.entityManager = entityManager;
    }

    @Transactional
    public void register(Long userId, RegisterDeviceRequest request) {
        User user = entityManager.getReference(User.class, userId);
        devices.findByFcmToken(request.fcmToken()).ifPresentOrElse(
            existing -> {
                existing.setUser(user);
                existing.setPlatform(request.platform());
                existing.setLastActiveAt(new Date());
            },
            () -> {
                UserDevice device = new UserDevice();
                device.setUser(user);
                device.setFcmToken(request.fcmToken());
                device.setPlatform(request.platform());
                device.setLastActiveAt(new Date());
                try {
                    devices.saveAndFlush(device);
                } catch (DataIntegrityViolationException raceLost) {
                }
            });
    }

    @Transactional
    public void unregister(Long userId, String fcmToken) {
        devices.deleteByUserIdAndToken(userId, fcmToken);
    }
}
