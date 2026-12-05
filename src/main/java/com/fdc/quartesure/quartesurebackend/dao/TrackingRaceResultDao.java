package com.fdc.quartesure.quartesurebackend.dao;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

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

    List<TrackingRaceResult>
    findByRaceDateBetween(
            LocalDate startDate,
            LocalDate endDate
    );

    List<TrackingRaceResult>
    findByRaceDateBetweenAndResultStatus(
            LocalDate startDate,
            LocalDate endDate,
            String resultStatus
    );

    List<TrackingRaceResult>
    findByResultStatusInAndRaceDateLessThanEqual(
            List<String> statuses,
            LocalDate raceDate
    );
}