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
        name = "tracking_race_result",
        indexes = {
                @Index(
                        name = "idx_tracking_result_date",
                        columnList = "race_date"
                ),
                @Index(
                        name = "idx_tracking_result_status",
                        columnList = "result_status"
                )
        }
)
public class TrackingRaceResult {

    @Id
    @Column(name = "course_key", nullable = false)
    private String courseKey;

    @Column(name = "race_date", nullable = false)
    private LocalDate raceDate;

    @Column(name = "arrival_json", columnDefinition = "TEXT")
    private String arrivalJson;

    @Column(name = "reports_json", columnDefinition = "TEXT")
    private String reportsJson;

    @Column(name = "result_status", nullable = false, length = 30)
    private String resultStatus = "PENDING";

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        LocalDateTime now =
                LocalDateTime.now(java.time.Clock.systemUTC());

        if (createdAt == null) {
            createdAt = now;
        }

        updatedAt = now;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt =
                LocalDateTime.now(java.time.Clock.systemUTC());
    }
}