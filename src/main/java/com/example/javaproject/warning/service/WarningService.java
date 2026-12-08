package com.example.javaproject.warning.service;

import com.example.javaproject.entity.FraudCategory;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.entity.WarningConfiguration;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.category.repository.FraudCategoryRepository;
import com.example.javaproject.phonenumber.repository.PhoneNumberRepository;
import com.example.javaproject.warning.repository.WarningConfigurationRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

/**
 * Calculates warning eligibility, updates warning states, and expires inactive warnings.
 */
@Service
public class WarningService {

    private static final Logger logger = LoggerFactory.getLogger(WarningService.class);
    private static final EnumSet<WarningStatus> CLOSED_STATUSES =
            EnumSet.of(WarningStatus.EXPIRED, WarningStatus.WITHDRAWN, WarningStatus.THRESHOLD_NOT_MET);

    private final WarningRepository warningRepository;
    private final WarningConfigurationRepository configurationRepository;
    private final PhoneNumberRepository phoneNumberRepository;
    private final FraudCategoryRepository categoryRepository;
    private final Clock clock;
    private final WarningRules rules = new WarningRules();

    /**
     * Creates the service with repositories and a timestamp source.
     *
     * @param warningRepository persistent warning storage
     * @param configurationRepository warning threshold and expiration settings
     * @param phoneNumberRepository phone numbers to recalculate
     * @param categoryRepository category details used for warning titles
     * @param clock source of business-operation timestamps
     */
    public WarningService(
            WarningRepository warningRepository,
            WarningConfigurationRepository configurationRepository,
            PhoneNumberRepository phoneNumberRepository,
            FraudCategoryRepository categoryRepository,
            Clock clock
    ) {
        this.warningRepository = warningRepository;
        this.configurationRepository = configurationRepository;
        this.phoneNumberRepository = phoneNumberRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
    }

    /**
     * Recalculates warning eligibility and dominant category for a phone number and applies the
     * resulting decision: create a warning, deactivate it, change its category or leave it as is.
     *
     * @param phoneNumberId phone-number identifier to recalculate
     */
    @Transactional
    public void recalculateForPhoneNumber(Long phoneNumberId) {
        phoneNumberRepository.findByIdForUpdate(phoneNumberId)
                .orElseThrow(() -> new IllegalStateException("Phone number no longer exists"));
        int threshold = getThreshold();
        List<WarningRules.CategoryTally> tallies = loadTallies(phoneNumberId);
        Warning activeWarning = warningRepository
                .findFirstByPhoneNumberIdAndStatus(phoneNumberId, WarningStatus.ACTIVE)
                .orElse(null);
        Long activeCategoryId = activeWarning == null ? null : activeWarning.getDominantCategory().getId();

        switch (rules.evaluate(tallies, threshold, activeCategoryId)) {
            case WarningRules.Decision.NoWarning noWarning -> {
            }
            case WarningRules.Decision.KeepCategory keepCategory -> {
            }
            case WarningRules.Decision.Create create ->
                    createWarning(phoneNumberId, create.categoryId(), rules.totalReports(tallies));
            case WarningRules.Decision.DeactivateBelowThreshold deactivate ->
                    deactivateBelowThreshold(activeWarning, rules.totalReports(tallies), threshold, clock.instant());
            case WarningRules.Decision.ChangeCategory change -> changeCategory(activeWarning, change.categoryId());
        }
    }

    /**
     * Recalculates warning eligibility for all known phone numbers.
     */
    @Transactional
    public void recalculateAllPhoneNumbers() {
        for (Long phoneNumberId : phoneNumberRepository.findAllIds()) {
            recalculateForPhoneNumber(phoneNumberId);
        }
    }

    /**
     * Expires inactive warnings and deactivates warnings that no longer meet the threshold.
     *
     * @return number of warnings whose status changed
     */
    @Transactional
    public int expireInactiveWarnings() {
        Instant now = clock.instant();
        int expirationDays = getExpirationDays();
        int threshold = getThreshold();
        int updatedWarnings = 0;

        for (Long warningId : warningRepository.findIdsByStatus(WarningStatus.ACTIVE)) {
            Warning warning = warningRepository.findById(warningId)
                    .orElseThrow(() -> new IllegalStateException("Warning no longer exists"));
            Long phoneNumberId = warning.getPhoneNumber().getId();
            phoneNumberRepository.findByIdForUpdate(phoneNumberId)
                    .orElseThrow(() -> new IllegalStateException("Phone number no longer exists"));
            Warning lockedWarning = warningRepository.findByIdForUpdate(warningId)
                    .orElseThrow(() -> new IllegalStateException("Warning no longer exists"));
            if (lockedWarning.getStatus() != WarningStatus.ACTIVE) {
                continue;
            }

            List<WarningRules.CategoryTally> tallies = loadTallies(phoneNumberId);
            if (!rules.meetsThreshold(tallies, threshold)) {
                deactivateBelowThreshold(lockedWarning, rules.totalReports(tallies), threshold, now);
                updatedWarnings++;
            } else if (rules.isExpired(tallies, now, expirationDays)) {
                lockedWarning.expire(now);
                updatedWarnings++;
                logger.info(
                        "Warning expired: warningId={}, phoneNumberId={}, expirationDays={}",
                        warningId,
                        phoneNumberId,
                        expirationDays
                );
            }
        }
        return updatedWarnings;
    }

    private List<WarningRules.CategoryTally> loadTallies(Long phoneNumberId) {
        return warningRepository.findCurrentReportCounts(phoneNumberId, latestDeactivation(phoneNumberId)).stream()
                .map(count -> new WarningRules.CategoryTally(
                        count.getCategoryId(),
                        count.getReportCount(),
                        count.getFirstReportAt(),
                        count.getFirstReportId(),
                        count.getLatestReportAt()
                ))
                .toList();
    }

    private void createWarning(Long phoneNumberId, Long categoryId, long reportCount) {
        FraudCategory dominantCategory = findCategory(categoryId);
        var phoneNumber = phoneNumberRepository.findById(phoneNumberId)
                .orElseThrow(() -> new IllegalStateException("Phone number no longer exists"));
        Warning warning = warningRepository.save(new Warning(
                phoneNumber,
                dominantCategory,
                dominantCategory.getWarningTitle(),
                clock.instant()
        ));
        logger.info(
                "Warning created: warningId={}, phoneNumberId={}, categoryId={}, reportCount={}",
                warning.getId(),
                phoneNumberId,
                dominantCategory.getId(),
                reportCount
        );
    }

    private void deactivateBelowThreshold(Warning warning, long reportCount, int threshold, Instant now) {
        warning.markThresholdNotMet(now);
        logger.info(
                "Warning deactivated because it no longer meets threshold: warningId={}, phoneNumberId={}, reportCount={}, threshold={}",
                warning.getId(),
                warning.getPhoneNumber().getId(),
                reportCount,
                threshold
        );
    }

    private void changeCategory(Warning warning, Long categoryId) {
        FraudCategory category = findCategory(categoryId);
        Long previousCategoryId = warning.getDominantCategory().getId();
        warning.updateDominantCategory(category);
        logger.info(
                "Warning dominant category changed: warningId={}, previousCategoryId={}, categoryId={}",
                warning.getId(),
                previousCategoryId,
                category.getId()
        );
    }

    private FraudCategory findCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalStateException("Report category no longer exists"));
    }

    private int getThreshold() {
        return getConfiguration().getReportThreshold();
    }

    private int getExpirationDays() {
        return getConfiguration().getExpirationDays();
    }

    private WarningConfiguration getConfiguration() {
        return configurationRepository.findById(WarningConfiguration.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("Warning configuration has not been initialized"));
    }

    private Instant latestDeactivation(Long phoneNumberId) {
        return warningRepository.findFirstByPhoneNumberIdAndStatusInOrderByDeactivatedAtDesc(
                        phoneNumberId,
                        CLOSED_STATUSES
                )
                .map(Warning::getDeactivatedAt)
                .orElse(null);
    }
}
