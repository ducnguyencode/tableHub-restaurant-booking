package com.services.booking;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring Scheduling for automated booking lifecycle jobs (E13 & E21).
 * Can be disabled in deterministic tests via tablehub.scheduling.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "tablehub.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class BookingSchedulingConfig {
}
