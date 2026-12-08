package com.example.javaproject.dispute.service;

import com.example.javaproject.dispute.repository.DisputeRepository;
import com.example.javaproject.entity.Dispute;
import com.example.javaproject.entity.DisputeStatus;
import com.example.javaproject.warning.service.WarningDeactivatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Closes disputes that are still awaiting review once their warning is no longer active: a dispute
 * can only change an active warning, so a moderator has nothing left to decide. Without this, such
 * disputes would stay in the review queue indefinitely.
 */
@Component
public class OpenDisputeCloser {

    static final String CLOSING_REASON = "Closed automatically: the warning is no longer active.";

    private static final Logger logger = LoggerFactory.getLogger(OpenDisputeCloser.class);

    private final DisputeRepository disputeRepository;
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param disputeRepository dispute storage
     * @param clock source of the closing time
     */
    public OpenDisputeCloser(DisputeRepository disputeRepository, Clock clock) {
        this.disputeRepository = disputeRepository;
        this.clock = clock;
    }

    /**
     * Closes the deactivated warning's disputes that are still awaiting review. Runs in the
     * transaction that deactivated the warning.
     *
     * @param event the deactivated warning
     */
    @EventListener
    public void closeOpenDisputes(WarningDeactivatedEvent event) {
        List<Dispute> openDisputes =
                disputeRepository.findAllByWarningIdAndStatus(event.warningId(), DisputeStatus.SUBMITTED);
        if (openDisputes.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        openDisputes.forEach(dispute -> dispute.close(CLOSING_REASON, now));
        logger.info(
                "Open disputes closed: warningId={}, warningStatus={}, closedDisputes={}",
                event.warningId(),
                event.newStatus(),
                openDisputes.size()
        );
    }
}
