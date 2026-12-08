package com.example.javaproject.dispute;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.dispute.dto.DisputeResponse;
import com.example.javaproject.dispute.dto.ReviewDisputeRequest;
import com.example.javaproject.dispute.service.DisputeService;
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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DisputeListingIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DisputeService disputeService;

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

    // ----- GET /api/v1/disputes/mine -----

    @Test
    void myDisputesReturnsOnlyCallersDisputesNewestFirstWithReviewOutcome() throws Exception {
        User caller = saveUser("caller", UserRole.USER);
        User otherUser = saveUser("other", UserRole.USER);
        User moderator = saveUser("moderator", UserRole.MODERATOR);
        Warning firstWarning = createActiveWarning();
        Warning secondWarning = createActiveWarning();

        DisputeResponse olderDispute = submit(firstWarning, caller, "First reason.");
        DisputeResponse otherUsersDispute = submit(firstWarning, otherUser, "Someone else.");
        DisputeResponse newerDispute = submit(secondWarning, caller, "Second reason.");
        disputeService.reviewDispute(olderDispute.id(), moderator.getEmail(),
                new ReviewDisputeRequest("REJECTED", "The warning is still valid."));

        JsonNode disputes = getJson("/api/v1/disputes/mine", caller);

        assertThat(ids(disputes)).containsExactly(newerDispute.id(), olderDispute.id());
        assertThat(ids(disputes)).doesNotContain(otherUsersDispute.id());

        JsonNode pending = disputes.get(0);
        assertThat(pending.path("status").asText()).isEqualTo("SUBMITTED");
        assertThat(pending.path("warningId").asLong()).isEqualTo(secondWarning.getId());
        assertThat(pending.path("reason").asText()).isEqualTo("Second reason.");
        assertThat(pending.path("reviewComment").isNull()).isTrue();
        assertThat(pending.path("reviewedAt").isNull()).isTrue();

        JsonNode reviewed = disputes.get(1);
        assertThat(reviewed.path("status").asText()).isEqualTo("REJECTED");
        assertThat(reviewed.path("phoneNumber").asText())
                .isEqualTo(firstWarning.getPhoneNumber().getNormalizedNumber());
        assertThat(reviewed.path("reviewComment").asText()).isEqualTo("The warning is still valid.");
        assertThat(reviewed.path("reviewedAt").isTextual()).isTrue();
    }

    @Test
    void myDisputesIsEmptyForUserWithoutDisputes() throws Exception {
        User caller = saveUser("no-disputes", UserRole.USER);

        mockMvc.perform(get("/api/v1/disputes/mine").with(as(caller)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void myDisputesWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/disputes/mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void myDisputesForDeletedAccountIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/disputes/mine")
                        .with(jwt().jwt(token -> token.subject("missing-" + UUID.randomUUID() + "@example.test"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    // ----- GET /api/v1/moderation/disputes?status= -----

    @Test
    void moderationListWithoutStatusStillReturnsOnlySubmittedQueueOldestFirst() throws Exception {
        Fixture fixture = createReviewedAndPendingDisputes();

        List<Long> queue = ids(getJson("/api/v1/moderation/disputes", fixture.moderator()));

        assertThat(queue).containsSubsequence(fixture.olderPending().id(), fixture.newerPending().id());
        assertThat(queue).doesNotContain(
                fixture.firstAccepted().id(), fixture.secondAccepted().id(), fixture.rejected().id());
    }

    @Test
    void moderationHistoryReturnsAcceptedDisputesMostRecentlyReviewedFirst() throws Exception {
        Fixture fixture = createReviewedAndPendingDisputes();

        JsonNode accepted = getJson("/api/v1/moderation/disputes?status=ACCEPTED", fixture.moderator());

        assertThat(ids(accepted)).containsSubsequence(fixture.secondAccepted().id(), fixture.firstAccepted().id());
        assertThat(ids(accepted)).doesNotContain(
                fixture.rejected().id(), fixture.olderPending().id(), fixture.newerPending().id());
        assertThat(accepted.valueStream()).allMatch(dispute -> "ACCEPTED".equals(dispute.path("status").asText())
                && dispute.path("reviewerId").asLong() == fixture.moderator().getId()
                && dispute.path("reviewComment").isTextual());
    }

    @Test
    void moderationHistoryReturnsRejectedDisputes() throws Exception {
        Fixture fixture = createReviewedAndPendingDisputes();

        JsonNode rejected = getJson("/api/v1/moderation/disputes?status=REJECTED", fixture.moderator());

        assertThat(ids(rejected)).contains(fixture.rejected().id());
        assertThat(ids(rejected)).doesNotContain(fixture.firstAccepted().id(), fixture.olderPending().id());
        assertThat(rejected.valueStream()).allMatch(dispute -> "REJECTED".equals(dispute.path("status").asText()));
    }

    @Test
    void administratorCanReadModerationHistory() throws Exception {
        User admin = saveUser("admin", UserRole.ADMIN);

        mockMvc.perform(get("/api/v1/moderation/disputes").param("status", "ACCEPTED").with(as(admin)))
                .andExpect(status().isOk());
    }

    @Test
    void unknownStatusIsRejectedAsInvalidParameter() throws Exception {
        User moderator = saveUser("bad-status", UserRole.MODERATOR);

        mockMvc.perform(get("/api/v1/moderation/disputes").param("status", "PENDING").with(as(moderator)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void regularUserCannotReadModerationHistory() throws Exception {
        User user = saveUser("not-moderator", UserRole.USER);

        mockMvc.perform(get("/api/v1/moderation/disputes").param("status", "ACCEPTED").with(as(user)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void moderationHistoryWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/moderation/disputes").param("status", "REJECTED"))
                .andExpect(status().isUnauthorized());
    }

    // ----- helpers -----

    private Fixture createReviewedAndPendingDisputes() {
        User submitter = saveUser("submitter", UserRole.USER);
        User moderator = saveUser("reviewer", UserRole.MODERATOR);

        DisputeResponse firstAccepted = submit(createActiveWarning(), submitter, "Accept me first.");
        DisputeResponse secondAccepted = submit(createActiveWarning(), submitter, "Accept me second.");
        DisputeResponse rejected = submit(createActiveWarning(), submitter, "Reject me.");
        DisputeResponse olderPending = submit(createActiveWarning(), submitter, "Pending one.");
        DisputeResponse newerPending = submit(createActiveWarning(), submitter, "Pending two.");

        review(firstAccepted, moderator, "ACCEPTED");
        review(secondAccepted, moderator, "ACCEPTED");
        review(rejected, moderator, "REJECTED");
        return new Fixture(moderator, firstAccepted, secondAccepted, rejected, olderPending, newerPending);
    }

    private record Fixture(
            User moderator,
            DisputeResponse firstAccepted,
            DisputeResponse secondAccepted,
            DisputeResponse rejected,
            DisputeResponse olderPending,
            DisputeResponse newerPending
    ) {
    }

    private DisputeResponse submit(Warning warning, User submitter, String reason) {
        return disputeService.submitDispute(warning.getId(), submitter.getEmail(), reason);
    }

    private void review(DisputeResponse dispute, User moderator, String decision) {
        disputeService.reviewDispute(dispute.id(), moderator.getEmail(),
                new ReviewDisputeRequest(decision, "Reviewed in test."));
    }

    private JsonNode getJson(String path, User user) throws Exception {
        String body = mockMvc.perform(get(path).with(as(user)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private static List<Long> ids(JsonNode disputes) {
        return disputes.valueStream().map(dispute -> dispute.path("id").asLong()).toList();
    }

    private RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getEmail()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }

    private Warning createActiveWarning() {
        String number = "+3725" + ThreadLocalRandom.current().nextInt(1_000_000, 10_000_000);
        PhoneNumber phoneNumber = phoneNumberRepository.saveAndFlush(new PhoneNumber(number));
        FraudCategory category = categoryRepository.findByCode("POLICE").orElseThrow();
        for (int i = 0; i < 2; i++) {
            reportRepository.saveAndFlush(new Report(
                    saveUser("reporter", UserRole.USER),
                    phoneNumber,
                    category,
                    LocalDate.now().minusDays(1),
                    null,
                    CommunicationChannel.PHONE_CALL,
                    null
            ));
        }
        warningService.recalculateForPhoneNumber(phoneNumber.getId());
        return warningRepository.findFirstByPhoneNumberIdAndStatus(phoneNumber.getId(), WarningStatus.ACTIVE)
                .orElseThrow();
    }

    private User saveUser(String prefix, UserRole role) {
        return userRepository.saveAndFlush(new User(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "hash",
                role
        ));
    }
}
