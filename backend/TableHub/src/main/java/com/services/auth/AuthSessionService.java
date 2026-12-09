package com.services.auth;

import com.entities.RefreshToken;
import com.entities.User;
import com.repositories.RefreshTokenRepository;
import com.repositories.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthSessionService {
    public static final String ISSUER = "tablehub";
    private static final Duration ACCESS_AGE = Duration.ofMinutes(15);
    private static final Duration SESSION_AGE = Duration.ofDays(7);
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Identity(long userId, String platformRole) {}
    public record AccessSession(String accessToken, String platformRole, String fullName, String email) {
        @Override
        public String toString() {
            return "AccessSession[platformRole=" + platformRole + "]";
        }
    }
    public record IssuedSession(AccessSession access, String refreshToken, Duration cookieAge) {}

    private final UserRepository users;
    private final RefreshTokenRepository sessions;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwtEncoder;
    private final String dummyHash;

    public AuthSessionService(UserRepository users, RefreshTokenRepository sessions,
            PasswordEncoder passwords, JwtEncoder jwtEncoder) {
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.jwtEncoder = jwtEncoder;
        this.dummyHash = passwords.encode(newRefreshToken());
    }

    @Transactional
    public IssuedSession register(String name, String email, String password, String existingCookie) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The password exceeds 72 bytes.");
        }
        Instant now = Instant.now();
        Date createdAt = Date.from(now);
        var user = new User(name.strip(), email.strip().toLowerCase(Locale.ROOT), passwords.encode(password),
            "USER", "ACTIVE", 0, false, createdAt, createdAt);
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        return startSession(user, existingCookie, now);
    }

    @Transactional
    public IssuedSession login(String email, String password, String existingCookie) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) throw invalidCredentials();

        User user = users.findByEmail(email.strip()).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        boolean matches = passwords.matches(password, hash);
        if (!matches || user == null || !"ACTIVE".equals(user.getStatus())) throw invalidCredentials();

        return startSession(user, existingCookie, Instant.now());
    }

    private IssuedSession startSession(User user, String existingCookie, Instant now) {
        findByCookieForUpdate(existingCookie).ifPresent(token -> token.setRevoked(true));
        String rawToken = newRefreshToken();
        var token = sessions.save(new RefreshToken(user, digest(rawToken), false,
            Date.from(now.plus(SESSION_AGE)), Date.from(now)));
        return issue(token, rawToken, now);
    }

    @Transactional
    public IssuedSession refresh(String cookie) {
        Instant now = Instant.now();
        var token = findByCookieForUpdate(cookie).filter(candidate -> active(candidate, now))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Your session has ended."));
        String replacement = newRefreshToken();
        token.setTokenHash(digest(replacement));
        return issue(token, replacement, now);
    }

    @Transactional
    public void logout(String cookie) {
        findByCookieForUpdate(cookie).ifPresent(token -> token.setRevoked(true));
    }

    @Transactional(readOnly = true)
    public Identity authenticate(Jwt jwt) {
        long sessionId;
        try {
            sessionId = Long.parseLong(jwt.getClaimAsString("sid"));
        } catch (NumberFormatException ex) {
            throw new OAuth2AuthenticationException("invalid_token");
        }
        return sessions.findById(sessionId)
            .filter(token -> active(token, Instant.now()) && token.getUser().getId().toString().equals(jwt.getSubject()))
            .map(token -> new Identity(token.getUser().getId(), token.getUser().getPlatformRole()))
            .orElseThrow(() -> new OAuth2AuthenticationException("invalid_token"));
    }

    private IssuedSession issue(RefreshToken session, String cookie, Instant now) {
        User user = session.getUser();
        Instant expires = session.getExpiresAt().toInstant();
        Instant accessExpiry = now.plus(ACCESS_AGE);
        var claims = JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(user.getId().toString())
            .claim("sid", session.getId().toString())
            .issuedAt(now)
            .expiresAt(accessExpiry.isBefore(expires) ? accessExpiry : expires)
            .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String access = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedSession(new AccessSession(access, user.getPlatformRole(), user.getFullName(), user.getEmail()),
            cookie, Duration.between(now, expires));
    }

    private Optional<RefreshToken> findByCookieForUpdate(String cookie) {
        return cookie != null && cookie.matches("[A-Za-z0-9_-]{43}")
            ? sessions.findForUpdate(digest(cookie)) : Optional.empty();
    }

    private static boolean active(RefreshToken token, Instant now) {
        return !token.isRevoked() && token.getExpiresAt().toInstant().isAfter(now)
            && "ACTIVE".equals(token.getUser().getStatus());
    }

    private static String newRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password.");
    }
}
