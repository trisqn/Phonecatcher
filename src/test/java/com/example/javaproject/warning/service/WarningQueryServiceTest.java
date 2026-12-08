package com.example.javaproject.warning.service;

import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.phonenumber.service.InvalidPhoneNumberException;
import com.example.javaproject.phonenumber.service.PhoneNumberNormalizer;
import com.example.javaproject.warning.repository.WarningRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WarningQueryServiceTest {

    private WarningRepository warningRepository;
    private WarningQueryService warningQueryService;

    @BeforeEach
    void setUp() {
        warningRepository = mock(WarningRepository.class);
        warningQueryService = new WarningQueryService(
                warningRepository,
                new PhoneNumberNormalizer(),
                Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void checkLooksUpOnlyActiveWarningOfNormalizedNumber() {
        when(warningRepository.findByPhoneNumberNormalizedNumberAndStatus("+37251234567", WarningStatus.ACTIVE))
                .thenReturn(Optional.empty());

        var result = warningQueryService.checkPhoneNumber("+372 5123 4567");

        assertThat(result.phoneNumber()).isEqualTo("+37251234567");
        assertThat(result.warning()).isNull();
        verify(warningRepository).findByPhoneNumberNormalizedNumberAndStatus("+37251234567", WarningStatus.ACTIVE);
    }

    @Test
    void invalidNumberIsRejectedBeforeAnyLookup() {
        assertThatThrownBy(() -> warningQueryService.checkPhoneNumber("5123 4567"))
                .isInstanceOf(InvalidPhoneNumberException.class);

        verify(warningRepository, never()).findByPhoneNumberNormalizedNumberAndStatus(any(), any());
    }
}
