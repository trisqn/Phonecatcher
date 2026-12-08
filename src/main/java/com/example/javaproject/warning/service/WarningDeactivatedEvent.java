package com.example.javaproject.warning.service;

import com.example.javaproject.entity.WarningStatus;

/**
 * Published when an active warning stops being active: withdrawn after an accepted dispute, expired,
 * or deactivated below the report threshold. Listeners run synchronously in the same transaction, so
 * their changes commit or roll back together with the warning's.
 *
 * <p>Lets other modules react without the warning module depending on them; the dispute module uses
 * it to close disputes that are still open for the warning.
 *
 * @param warningId identifier of the deactivated warning
 * @param newStatus the warning's new inactive status
 */
public record WarningDeactivatedEvent(Long warningId, WarningStatus newStatus) {
}
