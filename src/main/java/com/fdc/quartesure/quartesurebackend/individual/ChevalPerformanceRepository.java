package com.fdc.quartesure.quartesurebackend.individual;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSourceUtils;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class ChevalPerformanceRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private static final String UPSERT = """
            INSERT INTO cheval_performance (

                cheval_id, course_id, racecourse_code, racecourse,
                race_name, discipline, race_category, race_type,
                full_conditions, turn, racetime, track_label,
                track_normalized, starting_code, starting_mode, starting_source,
                horse_name, arrival_status, time_record, mileage_reduction,
                speed_source, distance_from_previous, shoes, blinker,
                rider_name, trainer_name, trainer_opinion, race_date,
                race_number, distance, runners_count, runner_number,
                runner_rank, distance_covered, rail_position, setback_meters,
                earnings_total_pool, track_measure, runner_calculated_weight, weight_from_conditions,
                handicap_value, time_seconds, mileage_seconds, speed_mps,
                setback_suspicious, mileage_speed_mps, individual_speed_mps, speed_relative_gap, speed_conflict, duplicate_conflicts,
                gap_lengths, sg_last_odd, sg_last_reference_odd, esg_last_odd,
                esg_last_reference_odd, starting_contradiction
            ) VALUES (
                :chevalId, :courseId, :racecourseCode, :racecourse,
                :raceName, :discipline, :raceCategory, :raceType,
                :fullConditions, :turn, :racetime, :trackLabel,
                :trackNormalized, :startingCode, :startingMode, :startingSource,
                :horseName, :arrivalStatus, :timeRecord, :mileageReduction,
                :speedSource, :distanceFromPrevious, :shoes, :blinker,
                :riderName, :trainerName, :trainerOpinion, :raceDate,
                :raceNumber, :distance, :runnersCount, :runnerNumber,
                :runnerRank, :distanceCovered, :railPosition, :setbackMeters,
                :earningsTotalPool, :trackMeasure, :runnerCalculatedWeight, :weightFromConditions,
                :handicapValue, :timeSeconds, :mileageSeconds, :speedMps,
                :setbackSuspicious, :mileageSpeedMps, :individualSpeedMps, :speedRelativeGap, :speedConflict, :duplicateConflicts,
                :gapLengths, :sgLastOdd, :sgLastReferenceOdd, :esgLastOdd,
                :esgLastReferenceOdd, :startingContradiction
            ) ON CONFLICT (cheval_id, course_id) DO UPDATE SET
                racecourse_code = excluded.racecourse_code,
                racecourse = excluded.racecourse,
                race_name = excluded.race_name,
                discipline = excluded.discipline,
                race_category = excluded.race_category,
                race_type = excluded.race_type,
                full_conditions = excluded.full_conditions,
                turn = excluded.turn,
                racetime = excluded.racetime,
                track_label = excluded.track_label,
                track_normalized = excluded.track_normalized,
                starting_code = excluded.starting_code,
                starting_mode = excluded.starting_mode,
                starting_source = excluded.starting_source,
                horse_name = excluded.horse_name,
                arrival_status = excluded.arrival_status,
                time_record = excluded.time_record,
                mileage_reduction = excluded.mileage_reduction,
                speed_source = excluded.speed_source,
                distance_from_previous = excluded.distance_from_previous,
                shoes = excluded.shoes,
                blinker = excluded.blinker,
                rider_name = excluded.rider_name,
                trainer_name = excluded.trainer_name,
                trainer_opinion = excluded.trainer_opinion,
                race_date = excluded.race_date,
                race_number = excluded.race_number,
                distance = excluded.distance,
                runners_count = excluded.runners_count,
                runner_number = excluded.runner_number,
                runner_rank = excluded.runner_rank,
                distance_covered = excluded.distance_covered,
                rail_position = excluded.rail_position,
                setback_meters = excluded.setback_meters,
                earnings_total_pool = excluded.earnings_total_pool,
                track_measure = excluded.track_measure,
                runner_calculated_weight = excluded.runner_calculated_weight,
                weight_from_conditions = excluded.weight_from_conditions,
                handicap_value = excluded.handicap_value,
                time_seconds = excluded.time_seconds,
                mileage_seconds = excluded.mileage_seconds,
                setback_suspicious = excluded.setback_suspicious,
                mileage_speed_mps = excluded.mileage_speed_mps,
                individual_speed_mps = excluded.individual_speed_mps,
                speed_relative_gap = excluded.speed_relative_gap,
                speed_conflict = excluded.speed_conflict,
                duplicate_conflicts = excluded.duplicate_conflicts,
                speed_mps = excluded.speed_mps,
                gap_lengths = excluded.gap_lengths,
                sg_last_odd = excluded.sg_last_odd,
                sg_last_reference_odd = excluded.sg_last_reference_odd,
                esg_last_odd = excluded.esg_last_odd,
                esg_last_reference_odd = excluded.esg_last_reference_odd,
                starting_contradiction = excluded.starting_contradiction
            """;

    public void upsert(List<ChevalPerformance> rows) {
        for (int i = 0; i < rows.size(); i += 100) {
            var batch = rows.subList(i, Math.min(i + 100, rows.size()));
            jdbc.batchUpdate(UPSERT, SqlParameterSourceUtils.createBatch(batch));
        }
    }
}
