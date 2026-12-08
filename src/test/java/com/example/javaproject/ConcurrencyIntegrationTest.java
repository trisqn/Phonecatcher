package com.example.javaproject;

import com.example.javaproject.category.dto.CreateCategoryRequest;
import com.example.javaproject.category.service.CategoryCodeAlreadyExistsException;
import com.example.javaproject.category.service.CategoryService;
import com.example.javaproject.dispute.dto.DisputeResponse;
import com.example.javaproject.dispute.dto.ReviewDisputeRequest;
import com.example.javaproject.dispute.service.DisputeAlreadyReviewedException;
import com.example.javaproject.dispute.service.DisputeService;
import com.example.javaproject.entity.CommunicationChannel;
import com.example.javaproject.entity.User;
import com.example.javaproject.entity.UserRole;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.report.dto.CreateReportRequest;
import com.example.javaproject.report.service.ReportService;
import com.example.javaproject.support.TestDataFactory;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sends the same request from several threads at the same moment and checks that the database
 * locks and constraints keep the data consistent and that every request gets a controlled answer.
 *
 * <p>Not {@code @Transactional}: the threads only see each other's committed data, so a test
 * rollback cannot be used. Every repetition works on its own random number, and the database
 * container is not shared with other test classes, so the committed rows do not affect other tests.
 * Repeated because a race does not show up on every run.
 */
@SpringBootTest
class ConcurrencyIntegrationTest extends PostgresIntegrationTestBase {

    private static final int THREADS = 4;

    @Autowired
    private TestDataFactory testData;

    @Autowired
    private ReportService reportService;

    @Autowired
    private DisputeService disputeService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @RepeatedTest(5)
    void simultaneousFirstReportsOfANewNumberAllSucceedAndCreateExactlyOneWarning() throws Exception {
        String number = TestDataFactory.randomNumber();
        List<User> reporters = IntStream.range(0, THREADS).mapToObj(i -> testData.user()).toList();

        List<Outcome> outcomes = runAtTheSameMoment(reporters.stream()
                .<Callable<Object>>map(reporter -> () -> reportService.createReport(reporter.getEmail(), report(number)))
                .toList());

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(countRows("SELECT count(*) FROM phone_number WHERE normalized_number = ?", number)).isEqualTo(1);
        assertThat(countRows("""
                SELECT count(*) FROM report r JOIN phone_number p ON p.id = r.phone_number_id
                WHERE p.normalized_number = ?""", number)).isEqualTo(THREADS);
        assertThat(countRows("""
                SELECT count(*) FROM warning w JOIN phone_number p ON p.id = w.phone_number_id
                WHERE p.normalized_number = ? AND w.status = 'ACTIVE'""", number)).isEqualTo(1);
    }

    @RepeatedTest(5)
    void simultaneousReviewsOfOneDisputeLetExactlyOneModeratorDecide() throws Exception {
        Warning warning = testData.activeWarning();
        DisputeResponse dispute = disputeService.submitDispute(
                warning.getId(), testData.user().getEmail(), "This is my business number.");
        List<String> decisions = List.of("ACCEPTED", "REJECTED", "ACCEPTED", "REJECTED");
        List<User> moderators = IntStream.range(0, THREADS).mapToObj(i -> testData.user(UserRole.MODERATOR)).toList();

        List<Outcome> outcomes = runAtTheSameMoment(IntStream.range(0, THREADS)
                .<Callable<Object>>mapToObj(i -> () -> disputeService.reviewDispute(
                        dispute.id(),
                        moderators.get(i).getEmail(),
                        new ReviewDisputeRequest(decisions.get(i), "Reviewed at the same time.")))
                .toList());

        List<DisputeResponse> decided = outcomes.stream()
                .filter(outcome -> outcome.error() == null)
                .map(outcome -> (DisputeResponse) outcome.result())
                .toList();
        assertThat(decided).hasSize(1);
        assertThat(outcomes.stream().filter(outcome -> outcome.error() != null))
                .hasSize(THREADS - 1)
                .allSatisfy(outcome -> assertThat(outcome.error()).isInstanceOf(DisputeAlreadyReviewedException.class));

        String winningDecision = decided.getFirst().status().name();
        String expectedWarningStatus = winningDecision.equals("ACCEPTED") ? "WITHDRAWN" : "ACTIVE";
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM dispute WHERE id = ?", String.class, dispute.id()))
                .isEqualTo(winningDecision);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM warning WHERE id = ?", String.class, warning.getId()))
                .isEqualTo(expectedWarningStatus);
    }

    @RepeatedTest(5)
    void simultaneousCreationOfOneCategoryCodeCreatesItOnceAndRejectsTheRestAsConflicts() throws Exception {
        String code = "CONCURRENT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        CreateCategoryRequest request = new CreateCategoryRequest(code, "Concurrent category", "Possible scam call");

        List<Outcome> outcomes = runAtTheSameMoment(IntStream.range(0, THREADS)
                .<Callable<Object>>mapToObj(i -> () -> categoryService.createCategory(request))
                .toList());

        assertThat(outcomes.stream().filter(outcome -> outcome.error() == null)).hasSize(1);
        assertThat(outcomes.stream().filter(outcome -> outcome.error() != null))
                .hasSize(THREADS - 1)
                .allSatisfy(outcome -> assertThat(outcome.error()).isInstanceOf(CategoryCodeAlreadyExistsException.class));
        assertThat(countRows("SELECT count(*) FROM fraud_category WHERE code = ?", code)).isEqualTo(1);
    }

    /**
     * Starts every task on its own thread and releases them together, so their transactions overlap.
     */
    private static List<Outcome> runAtTheSameMoment(List<Callable<Object>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                try {
                    outcomes.add(new Outcome(future.get(30, TimeUnit.SECONDS), null));
                } catch (ExecutionException exception) {
                    outcomes.add(new Outcome(null, exception.getCause()));
                }
            }
            return outcomes;
        } finally {
            executor.shutdownNow();
        }
    }

    private static CreateReportRequest report(String number) {
        return new CreateReportRequest(
                number,
                TestDataFactory.DEFAULT_CATEGORY,
                LocalDate.now(ZoneOffset.UTC).minusDays(1),
                null,
                CommunicationChannel.PHONE_CALL,
                null
        );
    }

    private long countRows(String sql, String value) {
        return jdbcTemplate.queryForObject(sql, Long.class, value);
    }

    private record Outcome(Object result, Throwable error) {
    }
}
