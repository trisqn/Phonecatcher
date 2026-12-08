package com.example.javaproject.report.repository;

import com.example.javaproject.entity.Report;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Standard persistence operations for submitted reports.
 */
public interface ReportRepository extends JpaRepository<Report, Long> {

    /**
     * Retrieves every report submitted by one account, with the relations needed for response mapping.
     *
     * @param reporterId account identifier
     * @return the account's reports, newest first; ties are broken by descending id
     */
    @EntityGraph(attributePaths = {"phoneNumber", "category"})
    List<Report> findAllByReporterIdOrderByCreatedAtDescIdDesc(Long reporterId);
}
