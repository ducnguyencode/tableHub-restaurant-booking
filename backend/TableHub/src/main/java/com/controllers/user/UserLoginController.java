package com.controllers.user;

import com.services.auth.AuthSessionService;
import com.services.auth.AuthSessionService.AccessSession;
import com.services.auth.AuthSessionService.IssuedSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(UserLoginController.AUTH_PATH)
public class UserLoginController {
    static final String AUTH_PATH = "/api/v1/auth";
    private static final String REFRESH_COOKIE = "tablehub_refresh";
    private final AuthSessionService sessions;

    public UserLoginController(AuthSessionService sessions) {
        this.sessions = sessions;
    }

    public record LoginRequest(@NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(max = 72) String password) {
        @Override
        public String toString() {
            return "LoginRequest[credentials redacted]";
        }
    }

    public record RegistrationRequest(@NotBlank @Size(max = 150) String fullName,
            @NotBlank @Email @Size(max = 255) String email, @NotBlank @Size(min = 8, max = 72) String password) {
        @Override
        public String toString() {
            return "RegistrationRequest[credentials redacted]";
        }
    }

    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccessSession> register(@Valid @RequestBody RegistrationRequest account,
            @CookieValue(name = REFRESH_COOKIE, required = false) String existingCookie, HttpServletRequest request) {
        var issued = sessions.register(account.fullName(), account.email(), account.password(), existingCookie);
        return signedIn(issued, request, HttpStatus.CREATED);
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccessSession> login(@Valid @RequestBody LoginRequest credentials,
            @CookieValue(name = REFRESH_COOKIE, required = false) String existingCookie, HttpServletRequest request) {
        return signedIn(sessions.login(credentials.email(), credentials.password(), existingCookie), request, HttpStatus.OK);
    }

    @PostMapping(path = "/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccessSession> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshCookie, HttpServletRequest request) {
        return signedIn(sessions.refresh(refreshCookie), request, HttpStatus.OK);
    }

    @PostMapping(path = "/logout", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshCookie, HttpServletRequest request) {
        sessions.logout(refreshCookie);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
            .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO, request)).build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail respondToAuthError(ResponseStatusException error) {
        return error.getBody();
    }

    private ResponseEntity<AccessSession> signedIn(IssuedSession issued, HttpServletRequest request, HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.SET_COOKIE, cookie(issued.refreshToken(), issued.cookieAge(), request))
            .body(issued.access());
    }

    private String cookie(String token, Duration age, HttpServletRequest request) {
        String host = request.getServerName();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
            || "::1".equals(host) || "[::1]".equals(host);
        return ResponseCookie.from(REFRESH_COOKIE, token).path(AUTH_PATH).maxAge(age)
            .httpOnly(true).secure(request.isSecure() || !loopback).sameSite("Strict").build().toString();
    }
}
