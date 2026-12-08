package com.example.javaproject.warning.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Business rules that decide a phone number's warning state from its counted reports.
 *
 * <p>The rules are pure: they take per-category tallies of counted reports and return a decision,
 * without touching the database, transactions or the clock. Which reports count (each reporter's
 * latest report after the previous warning's deactivation) is decided by the repository query that
 * produces the tallies; {@link WarningService} loads them, applies the decision and logs it.
 */
public final class WarningRules {

    /**
     * Comparator under which the dominant category is the maximum: the most counted reports wins; on
     * a tie, the category whose counted reports started earliest wins, then the lowest report id.
     */
    private static final Comparator<CategoryTally> DOMINANCE = Comparator
            .comparingLong(CategoryTally::reportCount)
            .thenComparing(CategoryTally::firstReportAt, Comparator.reverseOrder())
            .thenComparing(CategoryTally::firstReportId, Comparator.reverseOrder());

    /**
     * Creates the rules.
     */
    public WarningRules() {
    }

    /**
     * Decides what should happen to a phone number's warning after its reports changed.
     *
     * @param tallies counted reports per category; empty if the number has none
     * @param threshold minimum number of distinct reporters required for a warning
     * @param activeCategoryId dominant category of the number's ACTIVE warning, or {@code null} if it has none
     * @return the decision to apply
     */
    public Decision evaluate(List<CategoryTally> tallies, int threshold, Long activeCategoryId) {
        boolean thresholdMet = meetsThreshold(tallies, threshold);
        if (activeCategoryId == null) {
            return thresholdMet ? new Decision.Create(dominantCategory(tallies)) : new Decision.NoWarning();
        }
        if (!thresholdMet) {
            return new Decision.DeactivateBelowThreshold();
        }
        CategoryTally dominant = tallies.stream().max(DOMINANCE).orElseThrow();
        long activeCategoryCount = tallies.stream()
                .filter(tally -> tally.categoryId().equals(activeCategoryId))
                .mapToLong(CategoryTally::reportCount)
                .findFirst()
                .orElse(0);
        // A tie keeps the current category so that warnings do not flip back and forth.
        return dominant.reportCount() > activeCategoryCount
                ? new Decision.ChangeCategory(dominant.categoryId())
                : new Decision.KeepCategory();
    }

    /**
     * Checks whether the counted reports reach the threshold.
     *
     * @param tallies counted reports per category
     * @param threshold minimum number of distinct reporters required for a warning
     * @return {@code true} if the total number of counted reports is at least the threshold
     */
    public boolean meetsThreshold(List<CategoryTally> tallies, int threshold) {
        return totalReports(tallies) >= threshold;
    }

    /**
     * Counts all counted reports across categories. Each reporter contributes at most one.
     *
     * @param tallies counted reports per category
     * @return total number of counted reports
     */
    public long totalReports(List<CategoryTally> tallies) {
        return tallies.stream().mapToLong(CategoryTally::reportCount).sum();
    }

    /**
     * Checks whether an active warning has gone without a new counted report for the whole
     * expiration period. A report exactly on the cutoff instant no longer keeps the warning alive.
     *
     * @param tallies counted reports per category; must not be empty
     * @param now current instant
     * @param expirationDays inactivity period in days
     * @return {@code true} if the latest counted report is at or before {@code now - expirationDays}
     * @throws IllegalArgumentException if there are no counted reports
     */
    public boolean isExpired(List<CategoryTally> tallies, Instant now, int expirationDays) {
        Instant latestReportAt = tallies.stream()
                .map(CategoryTally::latestReportAt)
                .max(Comparator.naturalOrder())
                .orElseThrow(() -> new IllegalArgumentException("Cannot evaluate expiration without reports"));
        return !latestReportAt.isAfter(now.minus(Duration.ofDays(expirationDays)));
    }

    private static Long dominantCategory(List<CategoryTally> tallies) {
        return tallies.stream().max(DOMINANCE).orElseThrow().categoryId();
    }

    /**
     * Counted reports of one category for one phone number.
     *
     * @param categoryId category identifier
     * @param reportCount number of distinct reporters whose latest report is in this category
     * @param firstReportAt creation time of the earliest counted report in this category
     * @param firstReportId identifier of the earliest counted report, for deterministic tie-breaking
     * @param latestReportAt creation time of the latest counted report in this category
     */
    public record CategoryTally(
            Long categoryId,
            long reportCount,
            Instant firstReportAt,
            Long firstReportId,
            Instant latestReportAt
    ) {
    }

    /**
     * Outcome of {@link #evaluate}.
     */
    public sealed interface Decision {

        /** The number has no active warning and does not reach the threshold. */
        record NoWarning() implements Decision {
        }

        /**
         * The number reaches the threshold and gets a new warning.
         *
         * @param categoryId dominant category of the new warning
         */
        record Create(Long categoryId) implements Decision {
        }

        /** The active warning no longer reaches the threshold. */
        record DeactivateBelowThreshold() implements Decision {
        }

        /** The active warning stays as it is. */
        record KeepCategory() implements Decision {
        }

        /**
         * Another category has strictly more counted reports than the active warning's category.
         *
         * @param categoryId new dominant category
         */
        record ChangeCategory(Long categoryId) implements Decision {
        }
    }
}
