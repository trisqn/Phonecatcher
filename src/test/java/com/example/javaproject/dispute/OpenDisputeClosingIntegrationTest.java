package com.example.javaproject.dispute;

import com.example.javaproject.PostgresIntegrationTestBase;
import com.example.javaproject.dispute.dto.DisputeResponse;
import com.example.javaproject.dispute.dto.ReviewDisputeRequest;
import com.example.javaproject.dispute.repository.DisputeRepository;
import com.example.javaproject.dispute.service.DisputeService;
import com.example.javaproject.entity.Dispute;
import com.example.javaproject.entity.DisputeStatus;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.support.TestDataFactory;
import com.example.javaproject.warning.service.WarningConfigurationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Once a warning stops being active, disputes still awaiting review have nothing left to decide and
 * are closed automatically, whichever way the warning was deactivated.
 */
@SpringBootTest
@Transactional
class OpenDisputeClosingIntegrationTest extends PostgresIntegrationTestBase {

    @Autowired
    private TestDataFactory testData;

    @Autowired
    private DisputeService disputeService;

    @Autowired
    private DisputeRepository disputeRepository;

    @Autowired
    private WarningConfigurationService configurationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void acceptingOneDisputeClosesTheOtherOpenDisputesOfTheSameWarning() {
        Warning warning = testData.activeWarning();
        DisputeResponse accepted = submitDispute(warning);
        DisputeResponse otherOpen = submitDispute(warning);

        review(accepted, "ACCEPTED");

        Dispute closed = disputeRepository.findById(otherOpen.id()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(DisputeStatus.CLOSED);
        assertThat(closed.getReviewer()).isNull();
        assertThat(closed.getReviewedAt()).isNotNull();
        assertThat(closed.getReviewComment()).isEqualTo("Closed automatically: the warning is no longer active.");
        assertThat(disputeService.getDisputesByStatus(DisputeStatus.SUBMITTED))
                .extracting(DisputeResponse::id)
                .doesNotContain(otherOpen.id());
        assertThat(disputeService.getDisputesByStatus(DisputeStatus.CLOSED))
                .extracting(DisputeResponse::id)
                .contains(otherOpen.id());
        assertThat(disputeRepository.findById(accepted.id()).orElseThrow().getStatus())
                .isEqualTo(DisputeStatus.ACCEPTED);
    }

    @Test
    void rejectingADisputeLeavesTheOtherOpenDisputesOpen() {
        Warning warning = testData.activeWarning();
        DisputeResponse rejected = submitDispute(warning);
        DisputeResponse otherOpen = submitDispute(warning);

        review(rejected, "REJECTED");

        assertThat(disputeRepository.findById(otherOpen.id()).orElseThrow().getStatus())
                .isEqualTo(DisputeStatus.SUBMITTED);
    }

    @Test
    void expiringAWarningClosesItsOpenDisputes() {
        Warning warning = testData.activeWarning();
        DisputeResponse open = submitDispute(warning);
        jdbcTemplate.update(
                "UPDATE report SET created_at = ? WHERE phone_number_id = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(3))),
                warning.getPhoneNumber().getId()
        );

        configurationService.updateExpirationPeriod(1);

        assertThat(disputeRepository.findById(open.id()).orElseThrow().getStatus())
                .isEqualTo(DisputeStatus.CLOSED);
    }

    @Test
    void warningFallingBelowARaisedThresholdClosesItsOpenDisputes() {
        Warning warning = testData.activeWarning();
        DisputeResponse open = submitDispute(warning);

        configurationService.updateThreshold(3);

        assertThat(disputeRepository.findById(open.id()).orElseThrow().getStatus())
                .isEqualTo(DisputeStatus.CLOSED);
    }

    private DisputeResponse submitDispute(Warning warning) {
        return disputeService.submitDispute(warning.getId(), testData.user().getEmail(), "This is my number.");
    }

    private void review(DisputeResponse dispute, String decision) {
        disputeService.reviewDispute(
                dispute.id(),
                testData.user(UserRole.MODERATOR).getEmail(),
                new ReviewDisputeRequest(decision, "Reviewed in test.")
        );
    }
}
