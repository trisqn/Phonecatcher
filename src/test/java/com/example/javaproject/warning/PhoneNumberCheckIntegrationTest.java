package com.example.javaproject.warning;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.support.TestDataFactory;
import com.example.javaproject.warning.repository.WarningRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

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
    private TestDataFactory testData;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WarningRepository warningRepository;

    @Test
    void numberWithActiveWarningReturnsWarningWithoutAuthentication() throws Exception {
        Warning warning = testData.activeWarning();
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
        Warning warning = testData.activeWarning();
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
        String number = TestDataFactory.randomNumber();

        mockMvc.perform(get(CHECK_PATH, number))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").value(number))
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void withdrawnWarningIsNotReturned() throws Exception {
        Warning warning = testData.activeWarning();
        warning.withdraw(Instant.now());
        warningRepository.saveAndFlush(warning);

        mockMvc.perform(get(CHECK_PATH, warning.getPhoneNumber().getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void numberWithOnlyOneReportHasNoWarning() throws Exception {
        PhoneNumber phoneNumber = testData.phoneNumber();
        testData.report(phoneNumber);
        testData.recalculate(phoneNumber);

        mockMvc.perform(get(CHECK_PATH, phoneNumber.getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warning").isEmpty());
    }

    @Test
    void responseDoesNotExposeReporterData() throws Exception {
        PhoneNumber phoneNumber = testData.phoneNumber();
        testData.report(testData.user(), phoneNumber, TestDataFactory.DEFAULT_CATEGORY, "Caller asked for my bank PIN");
        Warning warning = testData.activeWarning(phoneNumber);

        mockMvc.perform(get(CHECK_PATH, warning.getPhoneNumber().getNormalizedNumber()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("@example.test"))))
                .andExpect(content().string(not(containsString("description"))))
                .andExpect(content().string(not(containsString("bank PIN"))))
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

}
