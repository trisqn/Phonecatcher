package com.example.javaproject.warning.service;

import com.example.javaproject.entity.FraudCategory;
import com.example.javaproject.entity.PhoneNumber;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.entity.WarningConfiguration;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.category.repository.FraudCategoryRepository;
import com.example.javaproject.phonenumber.repository.PhoneNumberRepository;
import com.example.javaproject.warning.repository.WarningConfigurationRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks that {@link WarningService} applies the decisions of {@link WarningRules} to the warning.
 * The rules themselves are covered by {@link WarningRulesTest}.
 */
class WarningServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");
    private static final long PHONE_NUMBER_ID = 5L;

    private WarningRepository warningRepository;
    private FraudCategoryRepository categoryRepository;
    private WarningService warningService;
    private PhoneNumberRepository phoneNumberRepository;
    private PlatformTransactionManager transactionManager;
    private ApplicationEventPublisher eventPublisher;
    private WarningConfigurationRepository configurationRepository;
    private PhoneNumber phoneNumber;
    private FraudCategory police;
    private FraudCategory bank;

    @BeforeEach
    void setUp() {
        warningRepository = mock(WarningRepository.class);
        categoryRepository = mock(FraudCategoryRepository.class);
        phoneNumberRepository = mock(PhoneNumberRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        configurationRepository = mock(WarningConfigurationRepository.class);

        phoneNumber = withId(new PhoneNumber("+37251234567"), PHONE_NUMBER_ID);
        police = withId(new FraudCategory("POLICE", "Politseitöötaja", "Politseinikuna esinev petis"), 1L);
        bank = withId(new FraudCategory("BANK_EMPLOYEE", "Pangatöötaja", "Pangatöötajana esinev petis"), 2L);

        WarningConfiguration configuration = mock(WarningConfiguration.class);
        when(configuration.getReportThreshold()).thenReturn(2);
        when(configuration.getExpirationDays()).thenReturn(60);
        when(configurationRepository.findById(WarningConfiguration.SINGLETON_ID)).thenReturn(Optional.of(configuration));
        when(phoneNumberRepository.findByIdForUpdate(PHONE_NUMBER_ID)).thenReturn(Optional.of(phoneNumber));
        when(phoneNumberRepository.findById(PHONE_NUMBER_ID)).thenReturn(Optional.of(phoneNumber));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(police));
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(bank));
        when(warningRepository.findFirstByPhoneNumberIdAndStatusInOrderByDeactivatedAtDesc(anyLong(), any()))
                .thenReturn(Optional.empty());
        when(warningRepository.save(any(Warning.class))).thenAnswer(invocation -> invocation.getArgument(0));

        warningService = new WarningService(
                warningRepository,
                configurationRepository,
                phoneNumberRepository,
                categoryRepository,
                Clock.fixed(NOW, ZoneOffset.UTC),
                transactionManager,
                eventPublisher
        );
    }

    @Test
    void reachingThresholdSavesActiveWarningWithDominantCategoryTitle() {
        givenNoActiveWarning();
        givenCounts(count(1L, 2, NOW));

        warningService.recalculateForPhoneNumber(PHONE_NUMBER_ID);

        var saved = ArgumentCaptor.forClass(Warning.class);
        verify(warningRepository).save(saved.capture());
        assertThat(saved.getValue().getPhoneNumber()).isSameAs(phoneNumber);
        assertThat(saved.getValue().getDominantCategory()).isSameAs(police);
        assertThat(saved.getValue().getTitle()).isEqualTo("Politseinikuna esinev petis");
        assertThat(saved.getValue().getStatus()).isEqualTo(WarningStatus.ACTIVE);
    }

    @Test
    void belowThresholdWithoutActiveWarningSavesNothing() {
        givenNoActiveWarning();
        givenCounts(count(1L, 1, NOW));

        warningService.recalculateForPhoneNumber(PHONE_NUMBER_ID);

        verify(warningRepository, never()).save(any());
    }

    @Test
    void activeWarningFallingBelowThresholdIsMarkedThresholdNotMet() {
        Warning active = givenActiveWarning(police);
        givenCounts(count(1L, 1, NOW));

        warningService.recalculateForPhoneNumber(PHONE_NUMBER_ID);

        assertThat(active.getStatus()).isEqualTo(WarningStatus.THRESHOLD_NOT_MET);
        assertThat(active.getDeactivatedAt()).isEqualTo(NOW);
    }

    @Test
    void strictlyDominantNewCategoryUpdatesCategoryAndTitle() {
        Warning active = givenActiveWarning(police);
        givenCounts(count(1L, 1, NOW), count(2L, 2, NOW));

        warningService.recalculateForPhoneNumber(PHONE_NUMBER_ID);

        assertThat(active.getDominantCategory()).isSameAs(bank);
        assertThat(active.getTitle()).isEqualTo("Pangatöötajana esinev petis");
        assertThat(active.getStatus()).isEqualTo(WarningStatus.ACTIVE);
    }

    @Test
    void tiedCategoryLeavesWarningUnchanged() {
        Warning active = givenActiveWarning(police);
        givenCounts(count(1L, 1, NOW), count(2L, 1, NOW.minusSeconds(60)));

        warningService.recalculateForPhoneNumber(PHONE_NUMBER_ID);

        assertThat(active.getDominantCategory()).isSameAs(police);
        verify(warningRepository, never()).save(any());
    }

    @Test
    void expirationJobExpiresWarningWithoutRecentReportsAndCountsIt() {
        Warning active = givenActiveWarningForExpirationJob();
        givenCounts(count(1L, 2, NOW.minus(Duration.ofDays(61))));

        int changed = warningService.expireInactiveWarnings();

        assertThat(changed).isEqualTo(1);
        assertThat(active.getStatus()).isEqualTo(WarningStatus.EXPIRED);
        assertThat(active.getDeactivatedAt()).isEqualTo(NOW);
        verify(eventPublisher).publishEvent(new WarningDeactivatedEvent(active.getId(), WarningStatus.EXPIRED));
    }

    @Test
    void expirationJobKeepsWarningWithRecentReport() {
        Warning active = givenActiveWarningForExpirationJob();
        givenCounts(count(1L, 2, NOW.minus(Duration.ofDays(59))));

        int changed = warningService.expireInactiveWarnings();

        assertThat(changed).isZero();
        assertThat(active.getStatus()).isEqualTo(WarningStatus.ACTIVE);
        verify(eventPublisher, never()).publishEvent(any(WarningDeactivatedEvent.class));
    }

    @Test
    void expirationJobDeactivatesWarningBelowThresholdInsteadOfExpiringIt() {
        Warning active = givenActiveWarningForExpirationJob();
        givenCounts(count(1L, 1, NOW.minus(Duration.ofDays(90))));

        int changed = warningService.expireInactiveWarnings();

        assertThat(changed).isEqualTo(1);
        assertThat(active.getStatus()).isEqualTo(WarningStatus.THRESHOLD_NOT_MET);
        verify(eventPublisher).publishEvent(new WarningDeactivatedEvent(active.getId(), WarningStatus.THRESHOLD_NOT_MET));
    }

    @Test
    void bulkRecalculationGivesEveryPhoneNumberItsOwnTransaction() {
        when(phoneNumberRepository.findAllIds()).thenReturn(List.of(PHONE_NUMBER_ID, 6L, 7L));
        for (long id : new long[] {6L, 7L}) {
            when(phoneNumberRepository.findByIdForUpdate(id)).thenReturn(Optional.of(phoneNumber));
        }
        givenNoActiveWarning();
        when(warningRepository.findCurrentReportCounts(anyLong(), any())).thenReturn(List.of());

        int failed = warningService.recalculateAllPhoneNumbers();

        assertThat(failed).isZero();
        verify(transactionManager, times(3)).getTransaction(any());
        verify(transactionManager, times(3)).commit(any());
    }

    @Test
    void bulkRecalculationSkipsAFailingNumberAndContinuesWithTheRest() {
        when(phoneNumberRepository.findAllIds()).thenReturn(List.of(6L, PHONE_NUMBER_ID));
        when(phoneNumberRepository.findByIdForUpdate(6L)).thenReturn(Optional.empty());
        givenNoActiveWarning();
        givenCounts(count(1L, 2, NOW));

        int failed = warningService.recalculateAllPhoneNumbers();

        assertThat(failed).isEqualTo(1);
        verify(transactionManager).rollback(any());
        verify(transactionManager).commit(any());
        verify(warningRepository).save(any(Warning.class));
    }

    @Test
    void bulkRecalculationReadsThresholdOnceForAllNumbers() {
        when(phoneNumberRepository.findAllIds()).thenReturn(List.of(PHONE_NUMBER_ID, PHONE_NUMBER_ID, PHONE_NUMBER_ID));
        givenNoActiveWarning();
        when(warningRepository.findCurrentReportCounts(anyLong(), any())).thenReturn(List.of());

        warningService.recalculateAllPhoneNumbers();

        verify(configurationRepository, times(1)).findById(WarningConfiguration.SINGLETON_ID);
    }

    private void givenNoActiveWarning() {
        when(warningRepository.findFirstByPhoneNumberIdAndStatus(PHONE_NUMBER_ID, WarningStatus.ACTIVE))
                .thenReturn(Optional.empty());
    }

    private Warning givenActiveWarning(FraudCategory category) {
        Warning warning = withId(new Warning(phoneNumber, category, category.getWarningTitle(), NOW), 100L);
        when(warningRepository.findFirstByPhoneNumberIdAndStatus(PHONE_NUMBER_ID, WarningStatus.ACTIVE))
                .thenReturn(Optional.of(warning));
        return warning;
    }

    private Warning givenActiveWarningForExpirationJob() {
        Warning warning = givenActiveWarning(police);
        when(warningRepository.findIdsByStatus(WarningStatus.ACTIVE)).thenReturn(List.of(100L));
        when(warningRepository.findPhoneNumberIdById(100L)).thenReturn(Optional.of(PHONE_NUMBER_ID));
        when(warningRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(warning));
        return warning;
    }

    private void givenCounts(WarningRepository.CategoryReportCount... counts) {
        when(warningRepository.findCurrentReportCounts(eq(PHONE_NUMBER_ID), any())).thenReturn(List.of(counts));
    }

    private static WarningRepository.CategoryReportCount count(long categoryId, long reportCount, Instant at) {
        return new WarningRepository.CategoryReportCount() {
            public Long getCategoryId() { return categoryId; }
            public Long getReportCount() { return reportCount; }
            public Instant getFirstReportAt() { return at; }
            public Long getFirstReportId() { return categoryId * 10; }
            public Instant getLatestReportAt() { return at; }
        };
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
