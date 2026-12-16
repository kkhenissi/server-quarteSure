package com.fdc.quartesure.quartesurebackend.POJO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Course vectorisee. raceVector et horsesJson = donnees AVANT course ;
 * finishJson = arrivee officielle (etiquette uniquement, jamais dans un vecteur).
 */
@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Table(
        name = "vector_race_profile",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_vector_race_analysis_version",
                columnNames = {"analysis_id", "feature_version"}
        ),
        indexes = {
                @Index(name = "idx_vector_race_date", columnList = "race_date"),
                @Index(name = "idx_vector_race_phase_version", columnList = "phase,feature_version")
        }
)
public class VectorRaceProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "analysis_id", nullable = false)
    private Long analysisId;

    @Column(name = "course_key", nullable = false)
    private String courseKey;

    @Column(name = "race_date", nullable = false)
    private LocalDate raceDate;

    @Column(name = "phase", nullable = false, length = 10)
    private String phase;

    @Column(name = "feature_version", nullable = false, length = 50)
    private String featureVersion;

    @Column(name = "discipline")
    private String discipline;

    @Column(name = "distance")
    private Integer distance;

    @Column(name = "nb_partants", nullable = false)
    private Integer nbPartants;

    @Column(name = "race_vector", nullable = false, columnDefinition = "TEXT")
    private String raceVector;

    @Column(name = "horses_json", nullable = false, columnDefinition = "TEXT")
    private String horsesJson;

    @Column(name = "finish_json", columnDefinition = "TEXT")
    private String finishJson;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(java.time.Clock.systemUTC());
        }
    }
}
