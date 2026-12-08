package com.example.javaproject.warning.service;

import com.example.javaproject.warning.service.WarningRules.CategoryTally;
import com.example.javaproject.warning.service.WarningRules.Decision;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WarningRulesTest {

    private static final long POLICE = 1L;
    private static final long BANK = 2L;
    private static final long COURIER = 3L;
    private static final int THRESHOLD = 2;
    private static final Instant T0 = Instant.parse("2026-11-01T10:00:00Z");

    private final WarningRules rules = new WarningRules();

    @Nested
    class NumberWithoutActiveWarning {

        @Test
        void numberWithoutReportsGetsNoWarning() {
            assertThat(rules.evaluate(List.of(), THRESHOLD, null)).isEqualTo(new Decision.NoWarning());
        }

        @Test
        void singleReporterDoesNotMeetTwoReporterThreshold() {
            var tallies = List.of(tally(POLICE, 1, T0, 10));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isEqualTo(new Decision.NoWarning());
        }

        @Test
        void twoReportersInSameCategoryCreateWarningInThatCategory() {
            var tallies = List.of(tally(POLICE, 2, T0, 10));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isEqualTo(new Decision.Create(POLICE));
        }

        @Test
        void twoReportersInDifferentCategoriesStillMeetThreshold() {
            var tallies = List.of(tally(POLICE, 1, T0, 10), tally(BANK, 1, T0.plusSeconds(60), 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isInstanceOf(Decision.Create.class);
        }

        @Test
        void categoryWithMostReportsBecomesDominantEvenIfItStartedLater() {
            var tallies = List.of(tally(POLICE, 1, T0, 10), tally(BANK, 2, T0.plusSeconds(60), 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isEqualTo(new Decision.Create(BANK));
        }

        @Test
        void tieIsWonByCategoryWhoseCountedReportsStartedEarliest() {
            var tallies = List.of(tally(BANK, 1, T0.plusSeconds(60), 10), tally(POLICE, 1, T0, 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isEqualTo(new Decision.Create(POLICE));
        }

        @Test
        void tieWithSameStartTimeIsWonByLowestReportId() {
            var tallies = List.of(tally(BANK, 1, T0, 12), tally(POLICE, 1, T0, 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, null)).isEqualTo(new Decision.Create(POLICE));
        }

        @Test
        void tieBreakDoesNotDependOnInputOrder() {
            var early = tally(POLICE, 1, T0, 10);
            var late = tally(BANK, 1, T0.plusSeconds(60), 11);

            assertThat(rules.evaluate(List.of(early, late), THRESHOLD, null))
                    .isEqualTo(rules.evaluate(List.of(late, early), THRESHOLD, null));
        }

        @Test
        void higherConfiguredThresholdRequiresMoreReporters() {
            var twoReporters = List.of(tally(POLICE, 2, T0, 10));
            var threeReporters = List.of(tally(POLICE, 3, T0, 10));

            assertThat(rules.evaluate(twoReporters, 3, null)).isEqualTo(new Decision.NoWarning());
            assertThat(rules.evaluate(threeReporters, 3, null)).isEqualTo(new Decision.Create(POLICE));
        }
    }

    @Nested
    class NumberWithActiveWarning {

        @Test
        void warningBelowThresholdIsDeactivated() {
            var tallies = List.of(tally(POLICE, 1, T0, 10));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE))
                    .isEqualTo(new Decision.DeactivateBelowThreshold());
        }

        @Test
        void warningWithoutAnyCountedReportsIsDeactivated() {
            assertThat(rules.evaluate(List.of(), THRESHOLD, POLICE))
                    .isEqualTo(new Decision.DeactivateBelowThreshold());
        }

        @Test
        void currentCategoryIsKeptWhileItIsStillDominant() {
            var tallies = List.of(tally(POLICE, 3, T0, 10), tally(BANK, 1, T0, 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE)).isEqualTo(new Decision.KeepCategory());
        }

        @Test
        void tieKeepsCurrentCategoryEvenIfOtherCategoryStartedEarlier() {
            var tallies = List.of(tally(BANK, 2, T0, 10), tally(POLICE, 2, T0.plusSeconds(60), 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE)).isEqualTo(new Decision.KeepCategory());
        }

        @Test
        void categoryChangesWhenAnotherHasStrictlyMoreReports() {
            var tallies = List.of(tally(POLICE, 2, T0, 10), tally(BANK, 3, T0.plusSeconds(60), 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE)).isEqualTo(new Decision.ChangeCategory(BANK));
        }

        @Test
        void categoryChangesWhenCurrentCategoryHasNoCountedReportsLeft() {
            var tallies = List.of(tally(BANK, 2, T0, 10));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE)).isEqualTo(new Decision.ChangeCategory(BANK));
        }

        @Test
        void changedCategoryIsChosenByTieBreakWhenSeveralOthersAreEqual() {
            var tallies = List.of(tally(COURIER, 1, T0.plusSeconds(60), 12), tally(BANK, 1, T0, 11));

            assertThat(rules.evaluate(tallies, THRESHOLD, POLICE)).isEqualTo(new Decision.ChangeCategory(BANK));
        }
    }

    @Nested
    class Threshold {

        @Test
        void totalCountsReportersAcrossAllCategories() {
            var tallies = List.of(tally(POLICE, 2, T0, 10), tally(BANK, 3, T0, 11));

            assertThat(rules.totalReports(tallies)).isEqualTo(5);
        }

        @Test
        void exactlyThresholdIsEnoughAndOneLessIsNot() {
            assertThat(rules.meetsThreshold(List.of(tally(POLICE, 2, T0, 10)), 2)).isTrue();
            assertThat(rules.meetsThreshold(List.of(tally(POLICE, 1, T0, 10)), 2)).isFalse();
        }
    }

    @Nested
    class Expiration {

        private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
        private static final int SIXTY_DAYS = 60;
        private static final Instant CUTOFF = NOW.minus(Duration.ofDays(SIXTY_DAYS));

        @Test
        void latestReportExactlyOnCutoffIsExpired() {
            assertThat(rules.isExpired(List.of(latestAt(CUTOFF)), NOW, SIXTY_DAYS)).isTrue();
        }

        @Test
        void latestReportJustAfterCutoffIsNotExpired() {
            assertThat(rules.isExpired(List.of(latestAt(CUTOFF.plusMillis(1))), NOW, SIXTY_DAYS)).isFalse();
        }

        @Test
        void latestReportBeforeCutoffIsExpired() {
            assertThat(rules.isExpired(List.of(latestAt(CUTOFF.minus(Duration.ofDays(1)))), NOW, SIXTY_DAYS))
                    .isTrue();
        }

        @Test
        void latestReportAcrossAllCategoriesDecides() {
            var tallies = List.of(
                    latestAt(CUTOFF.minus(Duration.ofDays(30))),
                    new CategoryTally(BANK, 1, T0, 11L, NOW.minus(Duration.ofDays(1)))
            );

            assertThat(rules.isExpired(tallies, NOW, SIXTY_DAYS)).isFalse();
        }

        @Test
        void shorterPeriodMovesTheCutoff() {
            var reportedTenDaysAgo = List.of(latestAt(NOW.minus(Duration.ofDays(10))));

            assertThat(rules.isExpired(reportedTenDaysAgo, NOW, SIXTY_DAYS)).isFalse();
            assertThat(rules.isExpired(reportedTenDaysAgo, NOW, 7)).isTrue();
        }

        @Test
        void expirationCannotBeEvaluatedWithoutReports() {
            assertThatThrownBy(() -> rules.isExpired(List.of(), NOW, SIXTY_DAYS))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        private static CategoryTally latestAt(Instant latestReportAt) {
            return new CategoryTally(POLICE, 2, T0, 10L, latestReportAt);
        }
    }

    private static CategoryTally tally(long categoryId, long count, Instant firstReportAt, long firstReportId) {
        return new CategoryTally(categoryId, count, firstReportAt, firstReportId, firstReportAt);
    }
}
