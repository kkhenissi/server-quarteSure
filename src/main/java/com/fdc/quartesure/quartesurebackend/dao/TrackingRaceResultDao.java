package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import javax.persistence.LockModeType;
import java.util.Optional;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface TrackingRaceResultDao
        extends JpaRepository<TrackingRaceResult, String> {

    List<TrackingRaceResult> findByResultStatus(
            String resultStatus
    );

    List<TrackingRaceResult> findByResultStatusIn(
            List<String> statuses
    );

    List<TrackingRaceResult> findByRaceDateBetween(
            LocalDate startDate,
            LocalDate endDate
    );

    List<TrackingRaceResult> findByRaceDateBetweenAndResultStatus(
            LocalDate startDate,
            LocalDate endDate,
            String resultStatus
    );

    List<TrackingRaceResult> findByResultStatusInAndRaceDateLessThanEqual(
            List<String> statuses,
            LocalDate raceDate
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
    SELECT r FROM TrackingRaceResult r
    WHERE r.courseKey = :courseKey
    """)
    Optional<TrackingRaceResult> findByCourseKeyForUpdate(
            @Param("courseKey") String courseKey
    );

    @Query("""
        SELECT r FROM TrackingRaceResult r
        WHERE (
            r.resultStatus IN ('PENDING', 'PROVISIONAL')
            OR (
                r.resultStatus = 'OFFICIAL'
                AND r.reportsJson IS NULL
            )
        )
        AND EXISTS (
            SELECT a.id FROM TrackingAnalysis a
            WHERE a.courseKey = r.courseKey
            AND a.departMs <= :maxDepartMs
        )
        ORDER BY r.updatedAt ASC
        """)
    List<TrackingRaceResult> findResultsToRefresh(
            @Param("maxDepartMs") Long maxDepartMs,
            Pageable pageable
    );
}