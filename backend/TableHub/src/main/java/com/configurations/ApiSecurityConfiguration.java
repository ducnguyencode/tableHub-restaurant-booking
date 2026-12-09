package com.configurations;

import com.services.auth.AuthSessionService;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class ApiSecurityConfiguration {
    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, AuthSessionService sessions) throws Exception {
        // Protected routes use bearer tokens. Cookie-based auth routes accept only JSON and use SameSite=Strict.
        return http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(requests -> requests
                .requestMatchers("/api/v1/admin", "/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/reservations", "/api/v1/reservations/**",
                    "/api/v1/me/reservations", "/api/v1/me/reservations/**").hasRole("USER")
                .requestMatchers("/api/v1/me").authenticated()
                .anyRequest().permitAll())
            .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                var identity = sessions.authenticate(token);
                return new JwtAuthenticationToken(token,
                    List.of(new SimpleGrantedAuthority("ROLE_" + identity.platformRole())),
                    Long.toString(identity.userId()));
            })))
            .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecretKey authSigningKey(@Value("${TABLEHUB_AUTH_SECRET:}") String configuredSecret) {
        byte[] bytes = configuredSecret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0) {
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        }
        if (bytes.length < 32) {
            throw new IllegalArgumentException("TABLEHUB_AUTH_SECRET must be at least 32 bytes.");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder authJwtEncoder(SecretKey authSigningKey) {
        return NimbusJwtEncoder.withSecretKey(authSigningKey).algorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    JwtDecoder authJwtDecoder(SecretKey authSigningKey) {
        var decoder = NimbusJwtDecoder.withSecretKey(authSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(AuthSessionService.ISSUER));
        return decoder;
    }
}
