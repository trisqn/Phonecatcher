package com.example.javaproject.dispute.service;

import com.example.javaproject.entity.DisputeStatus;
import com.example.javaproject.auth.service.AccountNotFoundException;
import com.example.javaproject.dispute.repository.DisputeRepository;
import com.example.javaproject.auth.repository.UserRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DisputeServiceTest {

    private DisputeRepository disputeRepository;
    private UserRepository userRepository;
    private DisputeService disputeService;

    @BeforeEach
    void setUp() {
        disputeRepository = mock(DisputeRepository.class);
        userRepository = mock(UserRepository.class);
        disputeService = new DisputeService(
                disputeRepository,
                mock(WarningRepository.class),
                userRepository,
                Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC),
                mock(ApplicationEventPublisher.class)
        );
    }

    @Test
    void submittedDisputesAreListedAsQueueOldestFirst() {
        when(disputeRepository.findAllByStatusOrderBySubmittedAtAsc(DisputeStatus.SUBMITTED)).thenReturn(List.of());

        assertThat(disputeService.getDisputesByStatus(DisputeStatus.SUBMITTED)).isEmpty();

        verify(disputeRepository).findAllByStatusOrderBySubmittedAtAsc(DisputeStatus.SUBMITTED);
        verify(disputeRepository, never()).findAllByStatusOrderByReviewedAtDescIdDesc(any());
    }

    @ParameterizedTest
    @EnumSource(value = DisputeStatus.class, names = {"ACCEPTED", "REJECTED"})
    void reviewedDisputesAreListedAsHistoryMostRecentlyReviewedFirst(DisputeStatus status) {
        when(disputeRepository.findAllByStatusOrderByReviewedAtDescIdDesc(status)).thenReturn(List.of());

        assertThat(disputeService.getDisputesByStatus(status)).isEmpty();

        verify(disputeRepository).findAllByStatusOrderByReviewedAtDescIdDesc(status);
        verify(disputeRepository, never()).findAllByStatusOrderBySubmittedAtAsc(any());
    }

    @Test
    void listingOwnDisputesForMissingAccountFails() {
        when(userRepository.findByEmailIgnoreCase("gone@example.test")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> disputeService.getDisputesOf("gone@example.test"))
                .isInstanceOf(AccountNotFoundException.class);

        verify(disputeRepository, never()).findAllBySubmitterIdOrderBySubmittedAtDescIdDesc(any());
    }
}
