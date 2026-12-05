package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface TrackingAnalysisDao
        extends JpaRepository<TrackingAnalysis, Long> {

    Optional<TrackingAnalysis>
    findByCourseKeyAndPhaseAndConfigVersion(
            String courseKey,
            String phase,
            String configVersion
    );

    List<TrackingAnalysis>
    findByCourseKeyOrderByAnalysedAtAsc(
            String courseKey
    );

    List<TrackingAnalysis>
    findByRaceDateBetweenOrderByAnalysedAtDesc(
            LocalDate startDate,
            LocalDate endDate
    );

    List<TrackingAnalysis>
    findByRaceDateBetweenAndConfigVersionOrderByAnalysedAtDesc(
            LocalDate startDate,
            LocalDate endDate,
            String configVersion
    );

    boolean existsByCourseKeyAndPhaseAndConfigVersion(
            String courseKey,
            String phase,
            String configVersion
    );
}