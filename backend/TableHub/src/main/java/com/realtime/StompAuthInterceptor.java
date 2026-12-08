package com.realtime;

import com.entities.User;
import com.repositories.UserRepository;
import com.security.JwtService;
import com.security.MemberRole;
import com.security.RestaurantSecurityGuard;
import io.jsonwebtoken.JwtException;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// CONNECT needs "Authorization: Bearer <access token>" as a STOMP header.
// SUBSCRIBE is limited to /user/queue/notifications and, for that restaurant's OWNER/STAFF, its board topic.
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final Pattern BOARD_TOPIC = Pattern.compile("^/topic/restaurants/(\\d+)/board$");
    private static final String USER_NOTIFICATIONS = "/user/queue/notifications";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final RestaurantSecurityGuard guard;

    public StompAuthInterceptor(JwtService jwtService, UserRepository userRepository,
                                RestaurantSecurityGuard guard) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.guard = guard;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            accessor.setUser(authenticate(accessor));
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            authorizeSubscription(accessor);
        } else if (StompCommand.SEND.equals(command)) {
            throw new MessagingException("Clients are not allowed to send messages");
        }
        return message;
    }

    private Principal authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new MessagingException("Missing bearer token");
        }
        try {
            Long userId = jwtService.parseUserId(header.substring(7).trim());
            User user = userRepository.findById(userId)
                .filter(u -> "ACTIVE".equalsIgnoreCase(u.getStatus()))
                .orElseThrow(() -> new MessagingException("Account is not active"));
            return new StompPrincipal(String.valueOf(user.getId()));
        } catch (JwtException | IllegalArgumentException e) {
            throw new MessagingException("Invalid or expired token");
        }
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        Principal principal = accessor.getUser();
        String destination = accessor.getDestination();
        if (principal == null || destination == null) {
            throw new MessagingException("Not authenticated");
        }
        if (USER_NOTIFICATIONS.equals(destination)) {
            return;
        }
        Matcher matcher = BOARD_TOPIC.matcher(destination);
        if (matcher.matches()) {
            Long userId = Long.valueOf(principal.getName());
            Long restaurantId = Long.valueOf(matcher.group(1));
            if (guard.hasRole(userId, restaurantId, MemberRole.STAFF)) {
                return;
            }
            throw new MessagingException("You do not have access to this restaurant board");
        }
        throw new MessagingException("Subscription to this destination is not allowed");
    }
}
