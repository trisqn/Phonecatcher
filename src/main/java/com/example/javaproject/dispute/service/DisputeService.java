package com.example.javaproject.dispute.service;

import com.example.javaproject.warning.service.WarningNotFoundException;
import com.example.javaproject.warning.service.WarningNotActiveException;
import com.example.javaproject.warning.service.WarningDeactivatedEvent;
import com.example.javaproject.auth.service.AccountNotFoundException;
import com.example.javaproject.entity.Dispute;
import com.example.javaproject.entity.DisputeStatus;
import com.example.javaproject.entity.Warning;
import com.example.javaproject.entity.WarningStatus;
import com.example.javaproject.dispute.repository.DisputeRepository;
import com.example.javaproject.auth.repository.UserRepository;
import com.example.javaproject.warning.repository.WarningRepository;
import com.example.javaproject.dispute.dto.DisputeResponse;
import com.example.javaproject.dispute.dto.ReviewDisputeRequest;
import com.example.javaproject.dispute.service.InvalidDisputeDecisionException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;

/**
 * Implements dispute submission and moderator review workflows.
 */
@Service
public class DisputeService {

    private static final Logger logger = LoggerFactory.getLogger(DisputeService.class);
    private static final String OPEN_DISPUTE_INDEX = "ux_dispute_submitted_warning_submitter";

    private final DisputeRepository disputeRepository;
    private final WarningRepository warningRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Creates the service with its repositories and clock.
     *
     * @param disputeRepository persistent dispute storage
     * @param warningRepository persistent warning storage
     * @param userRepository persistent account storage
     * @param clock source of timestamps for dispute operations
     * @param eventPublisher announces warnings withdrawn by an accepted dispute
     */
    public DisputeService(
            DisputeRepository disputeRepository,
            WarningRepository warningRepository,
            UserRepository userRepository,
            Clock clock,
            ApplicationEventPublisher eventPublisher
    ) {
        this.disputeRepository = disputeRepository;
        this.warningRepository = warningRepository;
        this.userRepository = userRepository;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Submits a dispute for an active warning.
     *
     * @param warningId warning being disputed
     * @param submitterEmail authenticated submitter's email
     * @param reason plain-text explanation
     * @return persisted dispute
     * @throws WarningNotFoundException if the warning does not exist
     * @throws WarningNotActiveException if the warning is not active
     * @throws DuplicateOpenDisputeException if this user already has an open dispute for the warning
     * @throws AccountNotFoundException if the authenticated account no longer exists
     */
    @Transactional
    public DisputeResponse submitDispute(Long warningId, String submitterEmail, String reason) {
        var warning = warningRepository.findByIdForUpdate(warningId)
                .orElseThrow(() -> new WarningNotFoundException(warningId));
        if (warning.getStatus() != WarningStatus.ACTIVE) {
            throw new WarningNotActiveException();
        }

        var submitter = userRepository.findByEmailIgnoreCase(submitterEmail)
                .orElseThrow(AccountNotFoundException::new);
        if (disputeRepository.existsByWarningIdAndSubmitterIdAndStatus(
                warningId,
                submitter.getId(),
                DisputeStatus.SUBMITTED
        )) {
            throw new DuplicateOpenDisputeException();
        }

        Dispute dispute = new Dispute(warning, submitter, reason.trim());
        try {
            disputeRepository.saveAndFlush(dispute);
        } catch (DataIntegrityViolationException exception) {
            if (isOpenDisputeConflict(exception)) {
                throw new DuplicateOpenDisputeException();
            }
            throw exception;
        }
        logger.info(
                "Dispute submitted: disputeId={}, warningId={}, submitterId={}",
                dispute.getId(),
                warningId,
                submitter.getId()
        );
        return toResponse(dispute);
    }

    /**
     * Retrieves disputes in one state for moderators. Submitted disputes form a work queue and are
     * returned oldest first; reviewed disputes form a history and are returned most recently reviewed
     * first.
     *
     * @param status dispute state to list
     * @return matching disputes in the order described above
     */
    @Transactional(readOnly = true)
    public List<DisputeResponse> getDisputesByStatus(DisputeStatus status) {
        List<Dispute> disputes = status == DisputeStatus.SUBMITTED
                ? disputeRepository.findAllByStatusOrderBySubmittedAtAsc(status)
                : disputeRepository.findAllByStatusOrderByReviewedAtDescIdDesc(status);
        return disputes.stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Lists the disputes submitted by the authenticated account, including review outcomes.
     * Disputes of other accounts are never included.
     *
     * @param submitterEmail email of the authenticated account
     * @return the account's disputes, newest first; empty if it has none
     * @throws AccountNotFoundException if the authenticated account no longer exists
     */
    @Transactional(readOnly = true)
    public List<DisputeResponse> getDisputesOf(String submitterEmail) {
        var submitter = userRepository.findByEmailIgnoreCase(submitterEmail)
                .orElseThrow(AccountNotFoundException::new);
        return disputeRepository.findAllBySubmitterIdOrderBySubmittedAtDescIdDesc(submitter.getId()).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Reviews a submitted dispute and withdraws its warning if accepted.
     *
     * @param disputeId dispute being reviewed
     * @param reviewerEmail authenticated reviewer email
     * @param request decision and review comment
     * @return reviewed dispute
     * @throws DisputeNotFoundException if the dispute does not exist
     * @throws DisputeAlreadyReviewedException if a decision has already been recorded
     * @throws AccountNotFoundException if the authenticated reviewer account no longer exists
     */
    @Transactional
    public DisputeResponse reviewDispute(
            Long disputeId,
            String reviewerEmail,
            ReviewDisputeRequest request
    ) {
        Dispute dispute = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new DisputeNotFoundException(disputeId));
        if (dispute.getStatus() != DisputeStatus.SUBMITTED) {
            throw new DisputeAlreadyReviewedException();
        }

        var reviewer = userRepository.findByEmailIgnoreCase(reviewerEmail)
                .orElseThrow(AccountNotFoundException::new);
        DisputeStatus decision;
        try {
            decision = DisputeStatus.valueOf(request.decision());
        } catch (IllegalArgumentException exception) {
            throw new InvalidDisputeDecisionException();
        }

        Warning warning = dispute.getWarning();
        if (decision == DisputeStatus.ACCEPTED && warning.getStatus() != WarningStatus.ACTIVE) {
            throw new WarningNotActiveException();
        }

        dispute.review(reviewer, decision, request.reviewComment().trim(), clock.instant());
        // Optimistic locking: flushing now checks the dispute's version. If another moderator
        // decided it after it was read above, the update matches no row and this review fails.
        try {
            disputeRepository.saveAndFlush(dispute);
        } catch (ObjectOptimisticLockingFailureException exception) {
            logger.warn("Concurrent dispute review rejected: disputeId={}, reviewerId={}", disputeId, reviewer.getId());
            throw new DisputeAlreadyReviewedException();
        }
        if (decision == DisputeStatus.ACCEPTED) {
            warning.withdraw(clock.instant());
            eventPublisher.publishEvent(new WarningDeactivatedEvent(warning.getId(), warning.getStatus()));
        }
        logger.info(
                "Dispute reviewed: disputeId={}, warningId={}, reviewerId={}, decision={}",
                disputeId,
                warning.getId(),
                reviewer.getId(),
                decision
        );
        return toResponse(dispute);
    }

    private DisputeResponse toResponse(Dispute dispute) {
        return new DisputeResponse(
                dispute.getId(),
                dispute.getWarning().getId(),
                dispute.getWarning().getPhoneNumber().getNormalizedNumber(),
                dispute.getSubmitter().getId(),
                dispute.getReason(),
                dispute.getStatus(),
                dispute.getReviewer() == null ? null : dispute.getReviewer().getId(),
                dispute.getReviewComment(),
                dispute.getSubmittedAt(),
                dispute.getReviewedAt()
        );
    }

    private boolean isOpenDisputeConflict(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraintViolation
                    && OPEN_DISPUTE_INDEX.equals(constraintViolation.getConstraintName())) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
