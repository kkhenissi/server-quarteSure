package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAlert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface TrackingAlertDao
        extends JpaRepository<TrackingAlert, Long> {

    Optional<TrackingAlert> findByAlertKey(
            String alertKey
    );

    boolean existsByAlertKey(
            String alertKey
    );

    List<TrackingAlert> findByAnalysis_Id(
            Long analysisId
    );

    List<TrackingAlert> findByAnalysis_CourseKey(
            String courseKey
    );

    @Query("""
        SELECT a
        FROM TrackingAlert a
        JOIN FETCH a.analysis an
        WHERE an.raceDate BETWEEN :startDate AND :endDate
        ORDER BY a.alertAt DESC
        """)
    List<TrackingAlert> findAlertsByPeriod(
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    @Query("""
        SELECT a
        FROM TrackingAlert a
        JOIN FETCH a.analysis an
        WHERE an.raceDate BETWEEN :startDate AND :endDate
        AND a.alertType = :alertType
        AND an.configVersion = :configVersion
        ORDER BY a.alertAt DESC
        """)
    List<TrackingAlert> findAlertsByPeriodAndType(
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("alertType") String alertType,
            @Param("configVersion") String configVersion
    );
}