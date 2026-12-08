package com.example.javaproject.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import jakarta.persistence.Table;
import lombok.Getter;

import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * Singleton database configuration for report thresholds and warning expiration.
 */
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "warning_configuration")
@Getter
public class WarningConfiguration {

    /** Primary key used for the single configuration row. */
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id;

    @Column(name = "report_threshold", nullable = false)
    private int reportThreshold;

    @Column(name = "expiration_days", nullable = false)
    private int expirationDays;

    @Column(name = "updated_at", nullable = false)
    @LastModifiedDate
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    /**
     * Creates an empty configuration for JPA entity materialization.
     */
    protected WarningConfiguration() {
    }

    /**
     * Changes the report threshold. The update time is recorded by auditing when the change is flushed.
     *
     * @param reportThreshold minimum distinct reporter count
     */
    public void setReportThreshold(int reportThreshold) {
        this.reportThreshold = reportThreshold;
    }

    /**
     * Changes the warning inactivity period. The update time is recorded by auditing when the change is flushed.
     *
     * @param expirationDays number of days before an inactive warning expires
     */
    public void setExpirationDays(int expirationDays) {
        this.expirationDays = expirationDays;
    }
}
