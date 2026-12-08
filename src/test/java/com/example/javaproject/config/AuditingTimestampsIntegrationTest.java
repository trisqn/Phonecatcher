package com.example.javaproject.config;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.auth.repository.UserRepository;
import com.example.javaproject.category.repository.FraudCategoryRepository;
import com.example.javaproject.entity.CommunicationChannel;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.Report;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.phonenumber.repository.PhoneNumberRepository;
import com.example.javaproject.report.repository.ReportRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import com.example.javaproject.warning.service.WarningService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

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
    private UserRepository userRepository;

    @Autowired
    private PhoneNumberRepository phoneNumberRepository;

    @Autowired
    private FraudCategoryRepository categoryRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private WarningRepository warningRepository;

    @Autowired
    private WarningService warningService;

    static Clock clock() {
        return CLOCK;
    }

    @BeforeEach
    void resetClock() {
        CLOCK.set(CREATED);
    }

    @Test
    void creationTimestampsComeFromTheApplicationClock() {
        User user = saveUser();
        PhoneNumber phoneNumber = phoneNumberRepository.saveAndFlush(new PhoneNumber("+37255800001"));
        Report report = saveReport(user, phoneNumber);

        assertThat(user.getCreatedAt()).isEqualTo(CREATED);
        assertThat(phoneNumber.getCreatedAt()).isEqualTo(CREATED);
        assertThat(report.getCreatedAt()).isEqualTo(CREATED);
    }

    @Test
    void warningUpdateTimeMatchesItsDeactivationTimeWhenWithdrawn() {
        Warning warning = createActiveWarning("+37255800002");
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

    private Warning createActiveWarning(String number) {
        PhoneNumber phoneNumber = phoneNumberRepository.saveAndFlush(new PhoneNumber(number));
        saveReport(saveUser(), phoneNumber);
        saveReport(saveUser(), phoneNumber);
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        warningRepository.flush();
        return warningRepository
                .findFirstByPhoneNumberIdAndStatus(phoneNumber.getId(), WarningStatus.ACTIVE)
                .orElseThrow();
    }

    private User saveUser() {
        return userRepository.saveAndFlush(new User(
                "auditing-" + UUID.randomUUID() + "@example.test", "hash", UserRole.USER));
    }

    private Report saveReport(User reporter, PhoneNumber phoneNumber) {
        return reportRepository.saveAndFlush(new Report(
                reporter,
                phoneNumber,
                categoryRepository.findByCode("POLICE").orElseThrow(),
                LocalDate.of(2026, 9, 30),
                null,
                CommunicationChannel.PHONE_CALL,
                null
        ));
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
