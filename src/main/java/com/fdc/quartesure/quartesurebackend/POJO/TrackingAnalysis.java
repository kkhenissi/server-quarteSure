package com.fdc.quartesure.quartesurebackend.POJO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Table(
        name = "tracking_analysis",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_tracking_analysis_course_phase_config",
                        columnNames = {
                                "course_key",
                                "phase",
                                "config_version"
                        }
                )
        },
        indexes = {
                @Index(
                        name = "idx_tracking_analysis_date",
                        columnList = "race_date"
                )
        }
)
public class TrackingAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "course_key", nullable = false)
    private String courseKey;

    @Column(name = "race_date", nullable = false)
    private LocalDate raceDate;

    @Column(name = "hippodrome")
    private String hippodrome;

    @Column(name = "reunion")
    private String reunion;

    @Column(name = "course")
    private String course;

    @Column(name = "discipline")
    private String discipline;

    @Column(name = "distance")
    private Integer distance;

    @Column(name = "depart_ms", nullable = false)
    private Long departMs;

    @Column(name = "phase", nullable = false, length = 10)
    private String phase;

    @Column(name = "analysed_at", nullable = false)
    private LocalDateTime analysedAt;

    @Column(name = "config_version", nullable = false)
    private String configVersion;

    @Column(name = "analysis_json",
            nullable = false,
            columnDefinition = "TEXT")
    private String analysisJson;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(java.time.Clock.systemUTC());
        }
    }
}
