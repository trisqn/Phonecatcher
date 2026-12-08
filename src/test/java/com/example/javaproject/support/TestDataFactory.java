package com.example.javaproject.support;

import com.example.javaproject.auth.repository.UserRepository;
import com.example.javaproject.category.repository.FraudCategoryRepository;
import com.example.javaproject.entity.CommunicationChannel;
import com.example.javaproject.entity.FraudCategory;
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

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Object Mother for integration tests: saves valid domain objects with sensible defaults, so a test
 * spells out only the details that matter to it. Users get unique e-mails and numbers are random
 * valid Estonian mobile numbers, so tests do not collide with each other's data.
 *
 * <p>Registered in every integration-test context by {@code PostgresIntegrationTestBase}.
 */
public class TestDataFactory {

    /** Category used when a test does not care which one a report has. */
    public static final String DEFAULT_CATEGORY = "POLICE";

    private final UserRepository userRepository;
    private final PhoneNumberRepository phoneNumberRepository;
    private final FraudCategoryRepository categoryRepository;
    private final ReportRepository reportRepository;
    private final WarningRepository warningRepository;
    private final WarningService warningService;
    private final Clock clock;

    public TestDataFactory(
            UserRepository userRepository,
            PhoneNumberRepository phoneNumberRepository,
            FraudCategoryRepository categoryRepository,
            ReportRepository reportRepository,
            WarningRepository warningRepository,
            WarningService warningService,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.phoneNumberRepository = phoneNumberRepository;
        this.categoryRepository = categoryRepository;
        this.reportRepository = reportRepository;
        this.warningRepository = warningRepository;
        this.warningService = warningService;
        this.clock = clock;
    }

    public User user() {
        return user(UserRole.USER);
    }

    public User user(UserRole role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.test";
        return userRepository.saveAndFlush(new User(email, "hash", role));
    }

    public PhoneNumber phoneNumber() {
        return phoneNumber(randomNumber());
    }

    public PhoneNumber phoneNumber(String normalizedNumber) {
        return phoneNumberRepository.saveAndFlush(new PhoneNumber(normalizedNumber));
    }

    public FraudCategory category(String code) {
        return categoryRepository.findByCode(code).orElseThrow();
    }

    /** Saves a report from a new reporter in the default category. */
    public Report report(PhoneNumber phoneNumber) {
        return report(user(), phoneNumber, DEFAULT_CATEGORY);
    }

    public Report report(User reporter, PhoneNumber phoneNumber) {
        return report(reporter, phoneNumber, DEFAULT_CATEGORY);
    }

    public Report report(User reporter, PhoneNumber phoneNumber, String categoryCode) {
        return report(reporter, phoneNumber, categoryCode, null);
    }

    /** Saves a report of a phone call that happened yesterday by the application clock. */
    public Report report(User reporter, PhoneNumber phoneNumber, String categoryCode, String description) {
        return reportRepository.saveAndFlush(new Report(
                reporter,
                phoneNumber,
                category(categoryCode),
                LocalDate.now(clock).minusDays(1),
                null,
                CommunicationChannel.PHONE_CALL,
                description
        ));
    }

    /** Creates an active warning on a new random number. */
    public Warning activeWarning() {
        return activeWarning(phoneNumber());
    }

    /**
     * Creates an active warning by reporting the number from two different users, which meets the
     * default threshold, and letting the warning service create the warning.
     */
    public Warning activeWarning(PhoneNumber phoneNumber) {
        report(phoneNumber);
        report(phoneNumber);
        recalculate(phoneNumber);
        return activeWarningOf(phoneNumber);
    }

    /** Runs the warning recalculation that report submission triggers in the application. */
    public void recalculate(PhoneNumber phoneNumber) {
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        warningRepository.flush();
    }

    public Warning activeWarningOf(PhoneNumber phoneNumber) {
        return warningRepository.findFirstByPhoneNumberIdAndStatus(phoneNumber.getId(), WarningStatus.ACTIVE)
                .orElseThrow(() -> new AssertionError("Expected an active warning for " + phoneNumber.getNormalizedNumber()));
    }

    /** A random valid Estonian mobile number in E.164 form, not saved. */
    public static String randomNumber() {
        return "+3725" + ThreadLocalRandom.current().nextInt(1_000_000, 10_000_000);
    }
}
