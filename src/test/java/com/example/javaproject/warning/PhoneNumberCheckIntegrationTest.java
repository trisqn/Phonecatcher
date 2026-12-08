package com.example.javaproject.warning;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.entity.CommunicationChannel;
import com.example.javaproject.entity.FraudCategory;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.Report;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.category.repository.FraudCategoryRepository;
import com.example.javaproject.phonenumber.repository.PhoneNumberRepository;
import com.example.javaproject.report.repository.ReportRepository;
import com.example.javaproject.auth.repository.UserRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import com.example.javaproject.warning.service.WarningService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PhoneNumberCheckIntegrationTest extends PostgresIntegrationTestBase {

    private static final String CHECK_PATH = "/api/v1/phone-numbers/{phoneNumber}/warning";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WarningService warningService;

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

    @Test
    void numberWithActiveWarningReturnsWarningWithoutAuthentication() throws Exception {
        Warning warning = createActiveWarning();
        String number = warning.getPhoneNumber().getNormalizedNumber();

        mockMvc.perform(get(CHECK_PATH, number))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").value(number))
                .andExpect(jsonPath("$.warning.id").value(warning.getId()))
                .andExpect(jsonPath("$.warning.phoneNumber").value(number))
                .andExpect(jsonPath("$.warning.status").value("ACTIVE"))
                .andExpect(jsonPath("$.warning.categoryCode").value("POLICE"))
                .andExpect(jsonPath("$.warning.title").value(warning.getTitle()));
    }

    @Test
    void formattedInputIsNormalizedBeforeLookup() throws Exception {
        Warning warning = createActiveWarning();
        String number = warning.getPhoneNumber().getNormalizedNumber();
        String withSpaces = number.substring(0, 4) + " " + number.substring(4, 8) + " " + number.substring(8);
        String withDashes = number.substring(0, 4) + "-" + number.substring(4, 8) + "-" + number.substring(8);

        for (String input : new String[] {withSpaces, withDashes}) {
            mockMvc.perform(get(CHECK_PATH, input))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.phoneNumber").value(number))
                    .andExpect(jsonPath("$.warning.id").value(warning.getId()));
        }
    }

    @Test
    void neverReportedNumberReturnsNullWarning() throws Exception {
        String number = randomNumber();

        mockMvc.perform(get(CHECK_PATH, number))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").value(number))
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void withdrawnWarningIsNotReturned() throws Exception {
        Warning warning = createActiveWarning();
        warning.withdraw(Instant.now());
        warningRepository.saveAndFlush(warning);

        mockMvc.perform(get(CHECK_PATH, warning.getPhoneNumber().getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void numberWithOnlyOneReportHasNoWarning() throws Exception {
        PhoneNumber phoneNumber = phoneNumberRepository.saveAndFlush(new PhoneNumber(randomNumber()));
        saveReport(phoneNumber);
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        mockMvc.perform(get(CHECK_PATH, phoneNumber.getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void responseDoesNotExposeReporterData() throws Exception {
        Warning warning = createActiveWarning();

        mockMvc.perform(get(CHECK_PATH, warning.getPhoneNumber().getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("@example.test"))))
                .andExpect(content().string(not(containsString("description"))))
                .andExpect(content().string(not(containsString("reporter"))));
    }

    @Test
    void numberWithoutInternationalCallingCodeIsRejected() throws Exception {
        mockMvc.perform(get(CHECK_PATH, "55512345"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PHONE_NUMBER"));
    }

    @Test
    void invalidNumberIsRejected() throws Exception {
        mockMvc.perform(get(CHECK_PATH, "+999123"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PHONE_NUMBER"));
    }

    private Warning createActiveWarning() {
        PhoneNumber phoneNumber = phoneNumberRepository.saveAndFlush(new PhoneNumber(randomNumber()));
        saveReport(phoneNumber);
        saveReport(phoneNumber);
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        return warningRepository.findFirstByPhoneNumberIdAndStatus(phoneNumber.getId(), WarningStatus.ACTIVE)
                .orElseThrow();
    }

    private void saveReport(PhoneNumber phoneNumber) {
        FraudCategory category = categoryRepository.findByCode("POLICE").orElseThrow();
        User reporter = userRepository.saveAndFlush(new User(
                "reporter-" + UUID.randomUUID() + "@example.test", "hash", UserRole.USER));
        reportRepository.saveAndFlush(new Report(
                reporter,
                phoneNumber,
                category,
                LocalDate.now().minusDays(1),
                null,
                CommunicationChannel.PHONE_CALL,
                "Caller asked for my bank PIN"
        ));
    }

    private static String randomNumber() {
        return "+372558" + ThreadLocalRandom.current().nextInt(10000, 100000);
    }
}
