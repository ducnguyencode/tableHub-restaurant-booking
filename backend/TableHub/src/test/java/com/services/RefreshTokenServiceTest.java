package com.services;

import com.common.ApiException;
import com.entities.RefreshToken;
import com.entities.User;
import com.repositories.RefreshTokenRepository;
import com.services.auth.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenServiceTest {

    private RefreshTokenRepository repository;
    private RefreshTokenService service;
    private User user;

    @BeforeEach
    void setUp() {
        repository = mock(RefreshTokenRepository.class);
        service = new RefreshTokenService(repository, 30);
        Date now = new Date();
        user = new User("Test User", "test@example.com", "hash", "USER", "ACTIVE", 0, false, now, now);
        user.setId(7L);
    }

    private record Issued(String raw, RefreshToken stored) {
    }

    private Issued issue() {
        String raw = service.issue(user, "test device");
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(captor.capture());
        return new Issued(raw, captor.getValue());
    }

    @Test
    void onlyTheHashIsStored() {
        Issued issued = issue();
        assertNotEquals(issued.raw(), issued.stored().getTokenHash());
        assertEquals(RefreshTokenService.hash(issued.raw()), issued.stored().getTokenHash());
        assertFalse(issued.stored().isRevoked());
    }

    @Test
    void consumeRevokesTheTokenAndReturnsTheUser() {
        Issued issued = issue();
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash(issued.raw())))
            .thenReturn(Optional.of(issued.stored()));

        assertSame(user, service.consume(issued.raw()));
        assertTrue(issued.stored().isRevoked());
    }

    @Test
    void reusingARevokedTokenRevokesAllSessions() {
        Issued issued = issue();
        issued.stored().setRevoked(true);
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash(issued.raw())))
            .thenReturn(Optional.of(issued.stored()));

        assertThrows(ApiException.class, () -> service.consume(issued.raw()));
        verify(repository).revokeAllActiveByUserId(7L);
    }

    @Test
    void unknownTokenIsRejected() {
        when(repository.findByTokenHashForUpdate("anything")).thenReturn(Optional.empty());
        assertThrows(ApiException.class, () -> service.consume("does-not-exist"));
    }

    @Test
    void expiredTokenIsRejectedAndLeftAlone() {
        RefreshToken expired = new RefreshToken();
        expired.setUser(user);
        expired.setTokenHash(RefreshTokenService.hash("old"));
        expired.setRevoked(false);
        expired.setExpiresAt(new Date(System.currentTimeMillis() - 60_000));
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("old")))
            .thenReturn(Optional.of(expired));

        assertThrows(ApiException.class, () -> service.consume("old"));
        assertFalse(expired.isRevoked());
    }
}
