package com.services.device;

import com.dto.me.RegisterDeviceRequest;
import com.repositories.UserDeviceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

@Service
public class UserDeviceService {

    private final UserDeviceRepository devices;

    public UserDeviceService(UserDeviceRepository devices) {
        this.devices = devices;
    }

    @Transactional
    public void register(Long userId, RegisterDeviceRequest request) {
        devices.upsert(userId, request.fcmToken(), request.platform(), new Date());
    }

    @Transactional
    public void unregister(Long userId, String fcmToken) {
        devices.deleteByUserIdAndToken(userId, fcmToken);
    }
}
