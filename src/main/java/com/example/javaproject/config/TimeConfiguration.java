package com.example.javaproject.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.time.Clock;
import java.util.Optional;

/**
 * Single source of time for the application. Services read business timestamps from the
 * {@link Clock}, and entity creation and update timestamps ({@code @CreatedDate},
 * {@code @LastModifiedDate}) are filled by Spring Data JPA auditing from the same clock.
 *
 * <p>Kept in its own configuration class so that web-layer test slices, which have no JPA, do not
 * enable auditing.
 */
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing(dateTimeProviderRef = "auditingDateTimeProvider")
public class TimeConfiguration {

    /**
     * Creates the configuration.
     */
    public TimeConfiguration() {
    }

    /**
     * Provides the UTC system clock used by services.
     *
     * @return the application clock
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Supplies entity auditing timestamps from the application clock.
     *
     * @param clock the application clock
     * @return the auditing time source
     */
    @Bean
    DateTimeProvider auditingDateTimeProvider(Clock clock) {
        return () -> Optional.of(clock.instant());
    }
}
