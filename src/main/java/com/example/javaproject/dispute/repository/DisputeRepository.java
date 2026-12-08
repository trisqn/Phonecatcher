package com.example.javaproject.dispute.repository;

import com.example.javaproject.entity.Dispute;
import com.example.javaproject.entity.DisputeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;

import java.util.List;

/**
 * Persistence operations for disputes, including locked moderation reads.
 */
public interface DisputeRepository extends JpaRepository<Dispute, Long> {

    /**
     * Checks for an open dispute from a user for a particular warning.
     *
     * @param warningId warning identifier
     * @param submitterId user identifier
     * @param status dispute state to check
     * @return whether a matching dispute exists
     */
    boolean existsByWarningIdAndSubmitterIdAndStatus(
            Long warningId,
            Long submitterId,
            DisputeStatus status
    );

    /**
     * Retrieves disputes in a given state with relations needed for response mapping.
     *
     * @param status dispute state to retrieve
     * @return matching disputes ordered by submission time
     */
    @EntityGraph(attributePaths = {"warning", "warning.phoneNumber", "submitter"})
    List<Dispute> findAllByStatusOrderBySubmittedAtAsc(DisputeStatus status);

    /**
     * Retrieves reviewed disputes in a given state with relations needed for response mapping.
     *
     * @param status review outcome to retrieve
     * @return matching disputes, most recently reviewed first; ties are broken by descending id
     */
    @EntityGraph(attributePaths = {"warning", "warning.phoneNumber", "submitter", "reviewer"})
    List<Dispute> findAllByStatusOrderByReviewedAtDescIdDesc(DisputeStatus status);

    /**
     * Retrieves every dispute submitted by one account with relations needed for response mapping.
     *
     * @param submitterId account identifier
     * @return the account's disputes, newest first; ties are broken by descending id
     */
    @EntityGraph(attributePaths = {"warning", "warning.phoneNumber", "submitter", "reviewer"})
    List<Dispute> findAllBySubmitterIdOrderBySubmittedAtDescIdDesc(Long submitterId);

    /**
     * Finds a warning's disputes in one status, for example those still awaiting review.
     *
     * @param warningId warning identifier
     * @param status dispute status
     * @return matching disputes
     */
    List<Dispute> findAllByWarningIdAndStatus(Long warningId, DisputeStatus status);
}
