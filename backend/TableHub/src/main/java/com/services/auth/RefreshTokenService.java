package com.services.auth;

import com.common.ApiException;
import com.entities.RefreshToken;
import com.entities.User;
import com.repositories.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository repository;
    private final long ttlDays;

    public RefreshTokenService(RefreshTokenRepository repository,
                               @Value("${app.jwt.refresh-ttl-days}") long ttlDays) {
        this.repository = repository;
        this.ttlDays = ttlDays;
    }

    @Transactional
    public String issue(User user, String deviceInfo) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Date now = new Date();
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(hash(raw));
        token.setDeviceInfo(deviceInfo);
        token.setRevoked(false);
        token.setCreatedAt(now);
        token.setExpiresAt(new Date(now.getTime() + Duration.ofDays(ttlDays).toMillis()));
        repository.save(token);
        return raw;
    }

    // noRollbackFor: the revocation on reuse has to survive the exception
    @Transactional(noRollbackFor = ApiException.class)
    public User consume(String rawToken) {
        RefreshToken token = repository.findByTokenHashForUpdate(hash(rawToken))
            .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Invalid refresh token"));
        if (token.isRevoked()) {
            // an old token coming back means it leaked, so kill every session of this user
            log.warn("Revoked refresh token reused for user {}; revoking all sessions", token.getUser().getId());
            repository.revokeAllActiveByUserId(token.getUser().getId());
            throw ApiException.unauthorized("REFRESH_TOKEN_REUSED", "Refresh token is no longer valid");
        }
        if (!token.getExpiresAt().after(new Date())) {
            throw ApiException.unauthorized("REFRESH_TOKEN_EXPIRED", "Refresh token has expired");
        }
        token.setRevoked(true);
        return token.getUser();
    }

    @Transactional
    public Optional<Long> revoke(String rawToken) {
        return repository.findByTokenHashForUpdate(hash(rawToken)).map(token -> {
            token.setRevoked(true);
            return token.getUser().getId();
        });
    }

    @Transactional
    public int revokeAllForUser(Long userId) {
        return repository.revokeAllActiveByUserId(userId);
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void purgeExpired() {
        int removed = repository.deleteExpiredBefore(new Date(System.currentTimeMillis() - Duration.ofDays(7).toMillis()));
        if (removed > 0) {
            log.info("Purged {} expired refresh tokens", removed);
        }
    }

    public static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
