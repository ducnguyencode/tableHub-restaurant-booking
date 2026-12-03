package com.services.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

// Placeholder until the Firebase sender is added: only logs. Replace it with an FCM implementation of PushGateway.
@Component
public class LoggingPushGateway implements PushGateway {

    private static final Logger log = LoggerFactory.getLogger(LoggingPushGateway.class);

    @Override
    public Result send(String fcmToken, String title, String body, Map<String, String> data) {
        String tail = fcmToken.length() <= 6 ? fcmToken : fcmToken.substring(fcmToken.length() - 6);
        log.info("[push stub] token ...{}: {} - {}", tail, title, body);
        return Result.SENT;
    }
}
