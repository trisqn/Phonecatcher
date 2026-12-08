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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Creates the service with repositories and a timestamp source.
     *
     * @param warningRepository persistent warning storage
     * @param configurationRepository warning threshold and expiration settings
     * @param phoneNumberRepository phone numbers to recalculate
     * @param categoryRepository category details used for warning titles
     * @param clock source of business-operation timestamps
     * @param transactionManager used to give each number of a bulk recalculation its own transaction
     * @param eventPublisher announces warnings that stopped being active
     */
    public WarningService(
            WarningRepository warningRepository,
            WarningConfigurationRepository configurationRepository,
            PhoneNumberRepository phoneNumberRepository,
            FraudCategoryRepository categoryRepository,
            Clock clock,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher eventPublisher
    ) {
        this.warningRepository = warningRepository;
        this.configurationRepository = configurationRepository;
        this.phoneNumberRepository = phoneNumberRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.eventPublisher = eventPublisher;
    }

    /**
     * Recalculates warning eligibility and dominant category for a phone number and applies the
     * resulting decision: create a warning, deactivate it, change its category or leave it as is.
     *
     * @param phoneNumberId phone-number identifier to recalculate
     */
    @Transactional
    public void recalculateForPhoneNumber(Long phoneNumberId) {
        recalculate(phoneNumberId, getThreshold());
    }

    /**
     * Recalculates every known phone number, for example after the threshold changed.
     *
     * <p>Not one long transaction: each number is recalculated in its own short transaction, so its
     * row lock is held only while that number is processed and report submission is not blocked for
     * the whole run. The threshold is read once. A number whose recalculation fails is logged and
     * skipped; its next report recalculates it again. When called inside an existing transaction,
     * the work joins that transaction instead.
     *
     * @return number of phone numbers whose recalculation failed
     */
    public int recalculateAllPhoneNumbers() {
        int threshold = getThreshold();
        List<Long> phoneNumberIds = phoneNumberRepository.findAllIds();
        int failed = 0;
        for (Long phoneNumberId : phoneNumberIds) {
            try {
                transactionTemplate.executeWithoutResult(status -> recalculate(phoneNumberId, threshold));
            } catch (RuntimeException exception) {
                failed++;
                logger.error("Warning recalculation failed: phoneNumberId={}", phoneNumberId, exception);
            }
        }
        logger.info(
                "Warning recalculation completed: phoneNumbers={}, failed={}, threshold={}",
                phoneNumberIds.size(),
                failed,
                threshold
        );
        return failed;
    }

    private void recalculate(Long phoneNumberId, int threshold) {
        phoneNumberRepository.findByIdForUpdate(phoneNumberId)
                .orElseThrow(() -> new IllegalStateException("Phone number no longer exists"));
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
            // Read only the id: an unlocked copy of the warning would make the locked read stale.
            Long phoneNumberId = warningRepository.findPhoneNumberIdById(warningId)
                    .orElseThrow(() -> new IllegalStateException("Warning no longer exists"));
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
                eventPublisher.publishEvent(new WarningDeactivatedEvent(warningId, lockedWarning.getStatus()));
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
        eventPublisher.publishEvent(new WarningDeactivatedEvent(warning.getId(), warning.getStatus()));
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
