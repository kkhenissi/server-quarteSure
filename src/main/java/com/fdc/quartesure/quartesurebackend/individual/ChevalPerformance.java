package com.fdc.quartesure.quartesurebackend.individual;

import lombok.*;
import javax.persistence.*;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "cheval_performance", indexes = {
    @Index(name = "cp_horse_date", columnList = "cheval_id,race_date"),
    @Index(name = "cp_course", columnList = "course_id,cheval_id"),
    @Index(name = "cp_discipline_date", columnList = "discipline,race_date"),
    @Index(name = "cp_date", columnList = "race_date")
})
@IdClass(ChevalPerformance.Key.class)
@Getter
@Setter
public class ChevalPerformance {
    @Data
    public static class Key implements Serializable {
        private String chevalId;
        private String courseId;
    }

    @Id
    @Column(name = "cheval_id", columnDefinition = "text")
    private String chevalId;
    @Id
    @Column(name = "course_id", columnDefinition = "text")
    private String courseId;
    @Column(name = "racecourse_code", columnDefinition = "text")
    private String racecourseCode;
    @Column(name = "racecourse", columnDefinition = "text")
    private String racecourse;
    @Column(name = "race_name", columnDefinition = "text")
    private String raceName;
    @Column(name = "discipline", columnDefinition = "text")
    private String discipline;
    @Column(name = "race_category", columnDefinition = "text")
    private String raceCategory;
    @Column(name = "race_type", columnDefinition = "text")
    private String raceType;
    @Column(name = "full_conditions", columnDefinition = "text")
    private String fullConditions;
    @Column(name = "turn", columnDefinition = "text")
    private String turn;
    @Column(name = "racetime", columnDefinition = "text")
    private String racetime;
    @Column(name = "track_label", columnDefinition = "text")
    private String trackLabel;
    @Column(name = "track_normalized", columnDefinition = "text")
    private String trackNormalized;
    @Column(name = "starting_code", columnDefinition = "text")
    private String startingCode;
    @Column(name = "starting_mode", columnDefinition = "text")
    private String startingMode;
    @Column(name = "starting_source", columnDefinition = "text")
    private String startingSource;
    @Column(name = "horse_name", columnDefinition = "text")
    private String horseName;
    @Column(name = "arrival_status", columnDefinition = "text")
    private String arrivalStatus;
    @Column(name = "time_record", columnDefinition = "text")
    private String timeRecord;
    @Column(name = "mileage_reduction", columnDefinition = "text")
    private String mileageReduction;
    @Column(name = "speed_source", columnDefinition = "text")
    private String speedSource;
    @Column(name = "distance_from_previous", columnDefinition = "text")
    private String distanceFromPrevious;
    @Column(name = "shoes", columnDefinition = "text")
    private String shoes;
    @Column(name = "blinker", columnDefinition = "text")
    private String blinker;
    @Column(name = "rider_name", columnDefinition = "text")
    private String riderName;
    @Column(name = "trainer_name", columnDefinition = "text")
    private String trainerName;
    @Column(name = "trainer_opinion", columnDefinition = "text")
    private String trainerOpinion;
    @Column(name = "race_date", columnDefinition = "date")
    private LocalDate raceDate;
    @Column(name = "race_number", columnDefinition = "integer")
    private Integer raceNumber;
    @Column(name = "distance", columnDefinition = "integer")
    private Integer distance;
    @Column(name = "runners_count", columnDefinition = "integer")
    private Integer runnersCount;
    @Column(name = "runner_number", columnDefinition = "integer")
    private Integer runnerNumber;
    @Column(name = "runner_rank", columnDefinition = "integer")
    private Integer runnerRank;
    @Column(name = "distance_covered", columnDefinition = "integer")
    private Integer distanceCovered;
    @Column(name = "rail_position", columnDefinition = "integer")
    private Integer railPosition;
    @Column(name = "setback_meters", columnDefinition = "integer")
    private Integer setbackMeters;
    @Column(name = "earnings_total_pool", columnDefinition = "numeric")
    private BigDecimal earningsTotalPool;
    @Column(name = "track_measure", columnDefinition = "numeric")
    private BigDecimal trackMeasure;
    @Column(name = "runner_calculated_weight", columnDefinition = "numeric")
    private BigDecimal runnerCalculatedWeight;
    @Column(name = "weight_from_conditions", columnDefinition = "numeric")
    private BigDecimal weightFromConditions;
    @Column(name = "handicap_value", columnDefinition = "numeric")
    private BigDecimal handicapValue;
    @Column(name = "time_seconds", columnDefinition = "numeric")
    private BigDecimal timeSeconds;
    @Column(name = "mileage_seconds", columnDefinition = "numeric")
    private BigDecimal mileageSeconds;
    @Column(name = "speed_mps", columnDefinition = "numeric")
    private BigDecimal speedMps;
    @Column(name = "setback_suspicious", columnDefinition = "boolean")
    private Boolean setbackSuspicious;
    @Column(name = "mileage_speed_mps", columnDefinition = "numeric")
    private BigDecimal mileageSpeedMps;
    @Column(name = "individual_speed_mps", columnDefinition = "numeric")
    private BigDecimal individualSpeedMps;
    @Column(name = "speed_relative_gap", columnDefinition = "numeric")
    private BigDecimal speedRelativeGap;
    @Column(name = "speed_conflict", columnDefinition = "boolean")
    private Boolean speedConflict;
    @Column(name = "duplicate_conflicts", columnDefinition = "text")
    private String duplicateConflicts;
    @Column(name = "gap_lengths", columnDefinition = "numeric")
    private BigDecimal gapLengths;
    @Column(name = "sg_last_odd", columnDefinition = "numeric")
    private BigDecimal sgLastOdd;
    @Column(name = "sg_last_reference_odd", columnDefinition = "numeric")
    private BigDecimal sgLastReferenceOdd;
    @Column(name = "esg_last_odd", columnDefinition = "numeric")
    private BigDecimal esgLastOdd;
    @Column(name = "esg_last_reference_odd", columnDefinition = "numeric")
    private BigDecimal esgLastReferenceOdd;
    @Column(name = "starting_contradiction", columnDefinition = "boolean")
    private Boolean startingContradiction;
}
