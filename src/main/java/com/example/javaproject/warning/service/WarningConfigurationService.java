package com.example.javaproject.warning.service;

import com.example.javaproject.entity.WarningConfiguration;
import com.example.javaproject.warning.repository.WarningConfigurationRepository;
import com.example.javaproject.warning.dto.WarningThresholdResponse;
import com.example.javaproject.warning.dto.WarningExpirationResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads and updates warning-generation configuration.
 */
@Service
public class WarningConfigurationService {

    private final WarningConfigurationRepository configurationRepository;
    private final WarningService warningService;
    private final TransactionTemplate transactionTemplate;

    /**
     * Creates the service with configuration storage and warning recalculation.
     *
     * @param configurationRepository persistent configuration storage
     * @param warningService warning recalculation and expiration operations
     * @param transactionManager used to commit a threshold change before numbers are recalculated
     */
    public WarningConfigurationService(
            WarningConfigurationRepository configurationRepository,
            WarningService warningService,
            PlatformTransactionManager transactionManager
    ) {
        this.configurationRepository = configurationRepository;
        this.warningService = warningService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Reads the current report threshold.
     *
     * @return threshold and configuration update time
     */
    @Transactional(readOnly = true)
    public WarningThresholdResponse getThreshold() {
        WarningConfiguration configuration = getConfiguration();
        return new WarningThresholdResponse(
                configuration.getReportThreshold(),
                configuration.getUpdatedAt()
        );
    }

    /**
     * Saves a valid report threshold and recalculates all known numbers when it changes.
     *
     * <p>Deliberately not one transaction: the new threshold is committed first, and only then are
     * the numbers recalculated, each in its own short transaction (see
     * {@link WarningService#recalculateAllPhoneNumbers()}). Committing first guarantees that every
     * recalculation sees the new threshold.
     *
     * @param reportThreshold minimum distinct reporter count, at least two
     * @return saved threshold and configuration update time
     * @throws IllegalArgumentException if the threshold is less than two
     */
    public WarningThresholdResponse updateThreshold(int reportThreshold) {
        if (reportThreshold < 2) {
            throw new IllegalArgumentException("Report threshold must be at least 2");
        }

        ThresholdUpdate update = transactionTemplate.execute(status -> {
            WarningConfiguration configuration = getConfiguration();
            boolean changed = configuration.getReportThreshold() != reportThreshold;
            if (changed) {
                configuration.setReportThreshold(reportThreshold);
                configurationRepository.saveAndFlush(configuration);
            }
            return new ThresholdUpdate(
                    new WarningThresholdResponse(configuration.getReportThreshold(), configuration.getUpdatedAt()),
                    changed
            );
        });
        if (update.changed()) {
            warningService.recalculateAllPhoneNumbers();
        }
        return update.response();
    }

    /**
     * Reads the current warning inactivity period.
     *
     * @return expiration days and configuration update time
     */
    @Transactional(readOnly = true)
    public WarningExpirationResponse getExpirationPeriod() {
        WarningConfiguration configuration = getConfiguration();
        return new WarningExpirationResponse(
                configuration.getExpirationDays(),
                configuration.getUpdatedAt()
        );
    }

    /**
     * Saves a valid expiration period and immediately reevaluates active warnings.
     *
     * @param expirationDays inactivity period from 1 through 3650 days
     * @return saved expiration period and configuration update time
     * @throws IllegalArgumentException if the period is outside the allowed range
     */
    @Transactional
    public WarningExpirationResponse updateExpirationPeriod(int expirationDays) {
        if (expirationDays < 1 || expirationDays > 3650) {
            throw new IllegalArgumentException("Expiration period must be between 1 and 3650 days");
        }

        WarningConfiguration configuration = getConfiguration();
        if (configuration.getExpirationDays() != expirationDays) {
            configuration.setExpirationDays(expirationDays);
            // Flush so that auditing sets updatedAt before it is returned.
            configurationRepository.saveAndFlush(configuration);
            warningService.expireInactiveWarnings();
        }
        return new WarningExpirationResponse(
                configuration.getExpirationDays(),
                configuration.getUpdatedAt()
        );
    }

    private record ThresholdUpdate(WarningThresholdResponse response, boolean changed) {
    }

    private WarningConfiguration getConfiguration() {
        return configurationRepository.findById(WarningConfiguration.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("Warning configuration has not been initialized"));
    }
}
