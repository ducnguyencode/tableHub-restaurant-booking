package com.services.notification;

import java.util.Map;

public interface PushGateway {

    enum Result {
        SENT,
        INVALID_TOKEN,
        FAILED
    }

    Result send(String fcmToken, String title, String body, Map<String, String> data);
}
