package com.security;

import com.entities.User;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    private static final String SECRET = "0123456789-0123456789-0123456789-ab";

    private static User userWithId(long id) {
        Date now = new Date();
        User user = new User("Test User", "test@example.com", "hash", "USER", "ACTIVE", 0, false, now, now);
        user.setId(id);
        return user;
    }

    @Test
    void roundTripReturnsUserId() {
        JwtService jwt = new JwtService(SECRET, 15);
        assertEquals(42L, jwt.parseUserId(jwt.generateAccessToken(userWithId(42L))));
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        String token = new JwtService(SECRET, 15).generateAccessToken(userWithId(1L));
        JwtService other = new JwtService("zzzzzzzzzz-zzzzzzzzzz-zzzzzzzzzz-zz", 15);
        assertThrows(JwtException.class, () -> other.parseUserId(token));
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService jwt = new JwtService(SECRET, -1);
        String token = jwt.generateAccessToken(userWithId(1L));
        assertThrows(JwtException.class, () -> jwt.parseUserId(token));
    }

    @Test
    void shortSecretIsRejected() {
        assertThrows(IllegalStateException.class, () -> new JwtService("short", 15));
    }
}
