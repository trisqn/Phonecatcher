package com.example.javaproject.config;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.Report;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.support.TestDataFactory;
import com.example.javaproject.warning.repository.WarningRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that entity creation and update timestamps come from the application {@link Clock}, the
 * same source services use for business timestamps such as {@code deactivatedAt}.
 */
@SpringBootTest
@Transactional
class AuditingTimestampsIntegrationTest extends PostgresIntegrationTestBase {

    private static final Instant CREATED = Instant.parse("2026-10-01T08:00:00Z");
    private static final Instant WITHDRAWN = Instant.parse("2026-10-15T12:30:00Z");
    private static final MutableClock CLOCK = new MutableClock();

    @TestBean
    private Clock clock;

    @Autowired
    private TestDataFactory testData;

    @Autowired
    private WarningRepository warningRepository;

    static Clock clock() {
        return CLOCK;
    }

    @BeforeEach
    void resetClock() {
        CLOCK.set(CREATED);
    }

    @Test
    void creationTimestampsComeFromTheApplicationClock() {
        User user = testData.user();
        PhoneNumber phoneNumber = testData.phoneNumber();
        Report report = testData.report(user, phoneNumber);

        assertThat(user.getCreatedAt()).isEqualTo(CREATED);
        assertThat(phoneNumber.getCreatedAt()).isEqualTo(CREATED);
        assertThat(report.getCreatedAt()).isEqualTo(CREATED);
    }

    @Test
    void warningUpdateTimeMatchesItsDeactivationTimeWhenWithdrawn() {
        Warning warning = testData.activeWarning();
        assertThat(warning.getCreatedAt()).isEqualTo(CREATED);
        assertThat(warning.getUpdatedAt()).isEqualTo(CREATED);
        assertThat(warning.getActivatedAt()).isEqualTo(CREATED);

        CLOCK.set(WITHDRAWN);
        warning.withdraw(CLOCK.instant());
        warningRepository.saveAndFlush(warning);

        assertThat(warning.getDeactivatedAt()).isEqualTo(WITHDRAWN);
        assertThat(warning.getUpdatedAt()).isEqualTo(WITHDRAWN);
        assertThat(warning.getCreatedAt()).isEqualTo(CREATED);
    }

    /** A clock the test can move forward, to tell creation and update timestamps apart. */
    static final class MutableClock extends Clock {

        private volatile Instant instant = CREATED;

        void set(Instant newInstant) {
            instant = newInstant;
        }

        @Override
        public Instant instant() {
            return instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
