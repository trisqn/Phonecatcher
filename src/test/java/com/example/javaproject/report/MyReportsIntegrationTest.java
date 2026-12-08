package com.example.javaproject.report;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MyReportsIntegrationTest extends PostgresIntegrationTestBase {

    private static final LocalDate YESTERDAY = LocalDate.now(ZoneOffset.UTC).minusDays(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void returnsOnlyTheCallersReportsNewestFirstWithFullDetails() throws Exception {
        User caller = saveUser("caller");
        User otherUser = saveUser("other");
        String firstNumber = randomNumber();
        String secondNumber = randomNumber();

        long olderReportId = submitReport(caller, firstNumber, "POLICE", "First call");
        long otherUsersReportId = submitReport(otherUser, firstNumber, "POLICE", "Not mine");
        long newerReportId = submitReport(caller, secondNumber, "BANK_EMPLOYEE", null);

        String body = mockMvc.perform(get("/api/v1/reports/mine").with(as(caller)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn().getResponse().getContentAsString();

        JsonNode reports = objectMapper.readTree(body);
        assertThat(reports.get(0).path("id").asLong()).isEqualTo(newerReportId);
        assertThat(reports.get(1).path("id").asLong()).isEqualTo(olderReportId);
        assertThat(reports.valueStream().map(report -> report.path("id").asLong()))
                .doesNotContain(otherUsersReportId);

        JsonNode older = reports.get(1);
        assertThat(older.path("phoneNumber").asText()).isEqualTo(firstNumber);
        assertThat(older.path("categoryCode").asText()).isEqualTo("POLICE");
        assertThat(older.path("incidentDate").asText()).isEqualTo(YESTERDAY.toString());
        assertThat(older.path("communicationChannel").asText()).isEqualTo("PHONE_CALL");
        assertThat(older.path("description").asText()).isEqualTo("First call");
        assertThat(older.path("createdAt").isTextual()).isTrue();
        assertThat(reports.get(0).path("categoryCode").asText()).isEqualTo("BANK_EMPLOYEE");
    }

    @Test
    void responseDoesNotExposeReporterIdentity() throws Exception {
        User caller = saveUser("identity");
        submitReport(caller, randomNumber(), "POLICE", null);

        String body = mockMvc.perform(get("/api/v1/reports/mine").with(as(caller)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(caller.getEmail(), "reporter", "passwordHash");
    }

    @Test
    void userWithoutReportsGetsEmptyList() throws Exception {
        User caller = saveUser("empty");

        mockMvc.perform(get("/api/v1/reports/mine").with(as(caller)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void requestWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/reports/mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void validTokenForDeletedAccountIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/reports/mine")
                        .with(jwt().jwt(token -> token.subject("missing-" + UUID.randomUUID() + "@example.test"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    private long submitReport(User reporter, String phoneNumber, String categoryCode, String description)
            throws Exception {
        String descriptionJson = description == null ? "null" : "\"" + description + "\"";
        String body = mockMvc.perform(post("/api/v1/reports")
                        .with(as(reporter))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "phoneNumber": "%s",
                                  "categoryCode": "%s",
                                  "incidentDate": "%s",
                                  "communicationChannel": "PHONE_CALL",
                                  "description": %s
                                }
                                """.formatted(phoneNumber, categoryCode, YESTERDAY, descriptionJson)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("id").asLong();
    }

    private RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getEmail()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }

    private User saveUser(String prefix) {
        return userRepository.saveAndFlush(new User(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "hash",
                UserRole.USER
        ));
    }

    private static String randomNumber() {
        return "+372556" + ThreadLocalRandom.current().nextInt(10000, 100000);
    }
}
