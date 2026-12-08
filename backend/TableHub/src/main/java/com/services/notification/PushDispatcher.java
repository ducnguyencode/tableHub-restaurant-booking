package com.services.notification;

import com.entities.UserDevice;
import com.repositories.UserDeviceRepository;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class PushDispatcher {

    private final UserDeviceRepository devices;
    private final PushGateway gateway;

    public PushDispatcher(UserDeviceRepository devices, PushGateway gateway) {
        this.devices = devices;
        this.gateway = gateway;
    }

    @Async
    public void dispatch(Long userId, String title, String body, Map<String, String> data) {
        for (UserDevice device : devices.findAllByUserId(userId)) {
            PushGateway.Result result = gateway.send(device.getFcmToken(), title, body, data);
            if (result == PushGateway.Result.INVALID_TOKEN) {
                devices.deleteByToken(device.getFcmToken());
            }
        }
    }
}
