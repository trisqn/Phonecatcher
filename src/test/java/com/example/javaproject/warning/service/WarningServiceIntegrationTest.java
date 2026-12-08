package com.example.javaproject.warning.service;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.support.TestDataFactory;
import com.example.javaproject.warning.repository.WarningRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WarningServiceIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private TestDataFactory testData;

    @Autowired
    private WarningService warningService;

    @Autowired
    private WarningConfigurationService configurationService;

    @Autowired
    private WarningRepository warningRepository;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @WithMockUser(roles = "USER")
    void thresholdSettingsAreForbiddenForRegularUsers() throws Exception {
        mockMvc.perform(get("/api/v1/admin/warning-threshold"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminsCanReadCurrentThreshold() throws Exception {
        mockMvc.perform(get("/api/v1/admin/warning-threshold"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "USER")
    void expirationSettingsAreForbiddenForRegularUsers() throws Exception {
        mockMvc.perform(get("/api/v1/admin/warning-threshold/expiration"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminsCanReadExpirationPeriod() throws Exception {
        mockMvc.perform(get("/api/v1/admin/warning-threshold/expiration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expirationDays").value(60));
    }

    @Test
    void activeWarningsArePublicAndDoNotExposeReportDetails() throws Exception {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512347");
        User firstReporter = testData.user();
        User secondReporter = testData.user();
        testData.report(firstReporter, phoneNumber, "POLICE");
        testData.report(secondReporter, phoneNumber, "POLICE", "private report description");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        mockMvc.perform(get("/api/v1/warnings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].phoneNumber").value("+37255512347"))
                .andExpect(jsonPath("$[0].categoryCode").value("POLICE"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].reporter").doesNotExist())
                .andExpect(jsonPath("$[0].description").doesNotExist());
    }

    @Test
    void warningSyncIsPublic() throws Exception {
        mockMvc.perform(get("/api/v1/sync/warnings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.syncTime").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "USER")
    void firstWarningSyncReturnsOnlyActiveWarningsAndServerSyncTime() throws Exception {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512348");
        testData.report(testData.user(), phoneNumber, "POLICE");
        testData.report(testData.user(), phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        mockMvc.perform(get("/api/v1/sync/warnings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].phoneNumber")
                        .value(org.hamcrest.Matchers.hasItem("+37255512348")))
                .andExpect(jsonPath("$.items[?(@.phoneNumber == '+37255512348')].status")
                        .value(org.hamcrest.Matchers.contains("ACTIVE")))
                .andExpect(jsonPath("$.syncTime").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "USER")
    void incrementalSyncReturnsUpdatedInactiveWarnings() throws Exception {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512349");
        testData.report(testData.user(), phoneNumber, "POLICE");
        testData.report(testData.user(), phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        var warning = testData.activeWarningOf(phoneNumber);
        warning.markThresholdNotMet(Instant.now());
        warningRepository.saveAndFlush(warning);

        mockMvc.perform(get("/api/v1/sync/warnings").param("updatedAfter", Instant.EPOCH.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id")
                        .value(org.hamcrest.Matchers.hasItem(warning.getId().intValue())))
                .andExpect(jsonPath("$.items[*].status")
                        .value(org.hamcrest.Matchers.hasItem("THRESHOLD_NOT_MET")))
                .andExpect(jsonPath("$.syncTime").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "USER")
    void incrementalSyncRejectsFutureCursor() throws Exception {
        mockMvc.perform(get("/api/v1/sync/warnings")
                        .param("updatedAfter", Instant.now().plusSeconds(3600).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SYNC_TIME"));
    }

    @Test
    void createsWarningOnlyForDistinctUsersAndAppliesNewThresholdToActiveWarnings() {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512345");
        User firstReporter = testData.user();
        User secondReporter = testData.user();

        testData.report(firstReporter, phoneNumber, "POLICE");
        testData.report(firstReporter, phoneNumber, "BANK_EMPLOYEE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.ACTIVE
        )).isEmpty();

        testData.report(secondReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        var warning = testData.activeWarningOf(phoneNumber);
        assertThat(warning.getDominantCategory().getCode()).isEqualTo("BANK_EMPLOYEE");

        configurationService.updateThreshold(3);
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.THRESHOLD_NOT_MET
        )).isPresent();

        User thirdReporter = testData.user();
        testData.report(thirdReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.ACTIVE
        )).isEmpty();

        User fourthReporter = testData.user();
        testData.report(fourthReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.ACTIVE
        )).isEmpty();

        User fifthReporter = testData.user();
        testData.report(fifthReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.ACTIVE
        )).isPresent();
    }

    @Test
    void changesDominantCategoryOnlyWhenAnotherCategoryHasStrictlyMoreReports() {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512346");
        User firstBankReporter = testData.user();
        User secondBankReporter = testData.user();
        testData.report(firstBankReporter, phoneNumber, "BANK_EMPLOYEE");
        testData.report(secondBankReporter, phoneNumber, "BANK_EMPLOYEE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        User firstPoliceReporter = testData.user();
        testData.report(firstPoliceReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        var warning = testData.activeWarningOf(phoneNumber);
        assertThat(warning.getDominantCategory().getCode()).isEqualTo("BANK_EMPLOYEE");

        User secondPoliceReporter = testData.user();
        testData.report(secondPoliceReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        assertThat(warning.getDominantCategory().getCode()).isEqualTo("BANK_EMPLOYEE");

        User thirdPoliceReporter = testData.user();
        testData.report(thirdPoliceReporter, phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        assertThat(warning.getDominantCategory().getCode()).isEqualTo("POLICE");
    }

    @Test
    void shorteningExpirationPeriodImmediatelyExpiresInactiveWarnings() {
        PhoneNumber phoneNumber = testData.phoneNumber("+37255512350");
        testData.report(testData.user(), phoneNumber, "POLICE");
        testData.report(testData.user(), phoneNumber, "POLICE");
        warningService.recalculateForPhoneNumber(phoneNumber.getId());

        jdbcTemplate.update(
                "UPDATE report SET created_at = ? WHERE phone_number_id = ?",
                Timestamp.from(Instant.now().minusSeconds(3 * 24 * 60 * 60L)),
                phoneNumber.getId()
        );

        configurationService.updateExpirationPeriod(1);

        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.EXPIRED
        )).isPresent();
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.ACTIVE
        )).isEmpty();

        configurationService.updateExpirationPeriod(3650);
        assertThat(warningRepository.findFirstByPhoneNumberIdAndStatus(
                phoneNumber.getId(),
                WarningStatus.EXPIRED
        )).isPresent();
    }

}
