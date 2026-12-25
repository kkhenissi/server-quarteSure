package com.fdc.quartesure.quartesurebackend.POJO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Alerte « tocard » (Vector Intelligence) : une ligne par cheval alerte. */
@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Table(
        name = "vector_tocard_alert",
        indexes = @Index(name = "idx_vector_tocard_date", columnList = "race_date")
)
public class VectorTocardAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alert_key", nullable = false, unique = true)
    private String alertKey;

    @Column(name = "course_key", nullable = false)
    private String courseKey;

    @Column(name = "race_date", nullable = false)
    private LocalDate raceDate;

    /** LIVE ou TEST */
    @Column(name = "origin", length = 10, columnDefinition = "VARCHAR(10) DEFAULT 'LIVE'")
    private String origin = "LIVE";

    @Column(name = "hippodrome")
    private String hippodrome;

    @Column(name = "discipline")
    private String discipline;

    @Column(name = "horse_number", nullable = false)
    private Integer horseNumber;

    @Column(name = "horse_name")
    private String horseName;

    @Column(name = "odds", nullable = false)
    private Double odds;

    @Column(name = "vector_rank", nullable = false)
    private Integer vectorRank;

    @Column(name = "speed_rank")
    private Integer speedRank;

    @Column(name = "prediction_rank")
    private Integer predictionRank;

    @Column(name = "jockey_rank")
    private Integer jockeyRank;

    @Column(name = "jockey_z")
    private Double jockeyZ;

    @Column(name = "votes")
    private Integer votes;

    @Column(name = "nb_partants")
    private Integer nbPartants;

    @Column(name = "score")
    private Double score;

    @Column(name = "p_top1")
    private Double probTop1;

    @Column(name = "p_top3")
    private Double probTop3;

    @Column(name = "p_top4")
    private Double probTop4;

    @Column(name = "similar_races")
    private Integer similarRaces;

    @Column(name = "average_similarity")
    private Double averageSimilarity;

    @Column(name = "minutes_before")
    private Integer minutesBefore;

    @Column(name = "alert_at")
    private Long alertAt;

    /** Arrivee officielle [[3],[7],...] ; null tant qu'elle n'est pas connue. */
    @Column(name = "result_json", columnDefinition = "TEXT")
    private String resultJson;

    /** Le cheval est dans les 4 premiers ; null tant que l'arrivee n'est pas connue. */
    @Column(name = "hit")
    private Boolean hit;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(java.time.Clock.systemUTC());
        }
    }
}
