package com.example.javaproject.warning.service;

import com.example.javaproject.entity.WarningConfiguration;
import com.example.javaproject.warning.repository.WarningConfigurationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WarningConfigurationServiceTest {

    private static final Instant UPDATED_AT = Instant.parse("2026-11-25T10:00:00Z");

    private WarningConfigurationRepository configurationRepository;
    private WarningService warningService;
    private PlatformTransactionManager transactionManager;
    private WarningConfiguration configuration;
    private WarningConfigurationService configurationService;

    @BeforeEach
    void setUp() {
        configurationRepository = mock(WarningConfigurationRepository.class);
        warningService = mock(WarningService.class);
        transactionManager = mock(PlatformTransactionManager.class);
        configuration = mock(WarningConfiguration.class);
        when(configurationRepository.findById(WarningConfiguration.SINGLETON_ID)).thenReturn(Optional.of(configuration));
        when(configuration.getReportThreshold()).thenReturn(2);
        when(configuration.getUpdatedAt()).thenReturn(UPDATED_AT);
        configurationService = new WarningConfigurationService(configurationRepository, warningService, transactionManager);
    }

    @Test
    void newThresholdIsCommittedBeforeAnyNumberIsRecalculated() {
        configurationService.updateThreshold(3);

        InOrder order = inOrder(configuration, configurationRepository, transactionManager, warningService);
        order.verify(configuration).setReportThreshold(3);
        order.verify(configurationRepository).saveAndFlush(configuration);
        order.verify(transactionManager).commit(any());
        order.verify(warningService).recalculateAllPhoneNumbers();
    }

    @Test
    void unchangedThresholdDoesNotRecalculate() {
        configurationService.updateThreshold(2);

        verify(configuration, never()).setReportThreshold(2);
        verify(warningService, never()).recalculateAllPhoneNumbers();
    }

    @Test
    void responseCarriesTheAuditedUpdateTime() {
        assertThat(configurationService.updateThreshold(3).updatedAt()).isEqualTo(UPDATED_AT);
    }

    @Test
    void thresholdBelowTwoIsRejectedWithoutTouchingStorage() {
        assertThatThrownBy(() -> configurationService.updateThreshold(1))
                .isInstanceOf(IllegalArgumentException.class);

        verify(transactionManager, never()).getTransaction(any());
        verify(warningService, never()).recalculateAllPhoneNumbers();
    }
}
