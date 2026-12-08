package com.example.javaproject.dispute.service;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.dispute.dto.ReviewDisputeRequest;
import com.example.javaproject.dispute.repository.DisputeRepository;
import com.example.javaproject.entity.DisputeStatus;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.support.TestDataFactory;
import com.example.javaproject.warning.repository.WarningRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static com.example.javaproject.support.TestAuthentication.asDeletedAccount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DisputeServiceIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private TestDataFactory testData;

    @Autowired
    private DisputeService disputeService;

    @Autowired
    private WarningRepository warningRepository;

    @Autowired
    private DisputeRepository disputeRepository;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void acceptsDisputeAndWithdrawsItsActiveWarning() {
        var warning = testData.activeWarning(testData.phoneNumber("+37255599991"));
        User submitter = testData.user(UserRole.USER);
        User moderator = testData.user(UserRole.MODERATOR);

        var submitted = disputeService.submitDispute(
                warning.getId(),
                submitter.getEmail(),
                "I believe this warning concerns a legitimate call."
        );
        var reviewed = disputeService.reviewDispute(
                submitted.id(),
                moderator.getEmail(),
                new ReviewDisputeRequest("ACCEPTED", "Evidence supports the dispute.")
        );

        assertThat(reviewed.status()).isEqualTo(DisputeStatus.ACCEPTED);
        assertThat(reviewed.reviewerId()).isEqualTo(moderator.getId());
        assertThat(reviewed.reviewComment()).isEqualTo("Evidence supports the dispute.");
        assertThat(reviewed.reviewedAt()).isNotNull();
        assertThat(warningRepository.findById(warning.getId()).orElseThrow().getStatus())
                .isEqualTo(WarningStatus.WITHDRAWN);
    }

    @Test
    void rejectedDisputeKeepsWarningActiveAndCannotBeReviewedAgain() {
        var warning = testData.activeWarning(testData.phoneNumber("+37255599992"));
        User submitter = testData.user(UserRole.USER);
        User moderator = testData.user(UserRole.MODERATOR);

        var submitted = disputeService.submitDispute(warning.getId(), submitter.getEmail(), "Please review.");
        var reviewed = disputeService.reviewDispute(
                submitted.id(),
                moderator.getEmail(),
                new ReviewDisputeRequest("REJECTED", "The report threshold remains valid.")
        );

        assertThat(reviewed.status()).isEqualTo(DisputeStatus.REJECTED);
        assertThat(warningRepository.findById(warning.getId()).orElseThrow().getStatus())
                .isEqualTo(WarningStatus.ACTIVE);
        assertThatThrownBy(() -> disputeService.reviewDispute(
                submitted.id(),
                moderator.getEmail(),
                new ReviewDisputeRequest("ACCEPTED", "Second decision.")
        )).isInstanceOf(DisputeAlreadyReviewedException.class);
    }

    @Test
    void userCannotHaveTwoSubmittedDisputesForOneWarning() {
        var warning = testData.activeWarning(testData.phoneNumber("+37255599993"));
        User submitter = testData.user(UserRole.USER);
        disputeService.submitDispute(warning.getId(), submitter.getEmail(), "First reason.");

        assertThatThrownBy(() -> disputeService.submitDispute(
                warning.getId(),
                submitter.getEmail(),
                "Another reason."
        )).isInstanceOf(DuplicateOpenDisputeException.class);
        assertThat(disputeRepository.findAllByStatusOrderBySubmittedAtAsc(DisputeStatus.SUBMITTED))
                .hasSize(1);
    }

    @Test
    void regularUserCannotAccessModerationQueue() throws Exception {
        mockMvc.perform(get("/api/v1/moderation/disputes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "USER")
    void moderatorQueueIsForbiddenForRegularUser() throws Exception {
        mockMvc.perform(get("/api/v1/moderation/disputes"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "MODERATOR")
    void moderatorCanReadSubmittedDisputes() throws Exception {
        mockMvc.perform(get("/api/v1/moderation/disputes"))
                .andExpect(status().isOk());
    }

    @Test
    void submittingDisputeWithTokenOfDeletedAccountIsUnauthorizedAndCreatesNothing() throws Exception {
        var warning = testData.activeWarning(testData.phoneNumber("+37255599994"));
        long disputesBefore = disputeRepository.count();

        mockMvc.perform(post("/api/v1/warnings/{warningId}/disputes", warning.getId())
                        .with(asDeletedAccount("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"This is my business number.\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));

        assertThat(disputeRepository.count()).isEqualTo(disputesBefore);
    }

    @Test
    void reviewingDisputeWithTokenOfDeletedModeratorIsUnauthorizedAndChangesNothing() throws Exception {
        var warning = testData.activeWarning(testData.phoneNumber("+37255599995"));
        User submitter = testData.user(UserRole.USER);
        var submitted = disputeService.submitDispute(warning.getId(), submitter.getEmail(), "Please review.");

        mockMvc.perform(put("/api/v1/moderation/disputes/{disputeId}", submitted.id())
                        .with(asDeletedAccount("MODERATOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\": \"ACCEPTED\", \"reviewComment\": \"Looks valid.\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));

        assertThat(disputeRepository.findById(submitted.id()).orElseThrow().getStatus())
                .isEqualTo(DisputeStatus.SUBMITTED);
        assertThat(warningRepository.findById(warning.getId()).orElseThrow().getStatus())
                .isEqualTo(WarningStatus.ACTIVE);
    }

}
