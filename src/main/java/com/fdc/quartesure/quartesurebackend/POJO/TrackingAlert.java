package com.fdc.quartesure.quartesurebackend.POJO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Table(
        name = "tracking_alert",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_tracking_alert_key",
                        columnNames = "alert_key"
                )
        },
        indexes = {
                @Index(
                        name = "idx_tracking_alert_analysis",
                        columnList = "analysis_id"
                ),
                @Index(
                        name = "idx_tracking_alert_type",
                        columnList = "alert_type"
                )
        }
)
public class TrackingAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alert_key", nullable = false)
    private String alertKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analysis_id", nullable = false)
    private TrackingAnalysis analysis;

    @Column(name = "alert_type", nullable = false, length = 30)
    private String alertType;

    @Column(name = "horse_number")
    private Integer horseNumber;

    @Column(name = "minutes_before_start", nullable = false)
    private Integer minutesBeforeStart;

    @Column(name = "alert_at", nullable = false)
    private LocalDateTime alertAt;

    @Column(name = "alert_json",
            nullable = false,
            columnDefinition = "TEXT")
    private String alertJson;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(java.time.Clock.systemUTC());
        }
    }
}