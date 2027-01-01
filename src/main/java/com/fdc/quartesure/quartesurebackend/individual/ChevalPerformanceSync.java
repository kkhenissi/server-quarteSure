package com.fdc.quartesure.quartesurebackend.individual;

import lombok.Getter;
import javax.persistence.*;
import java.time.Instant;

@Entity
@Getter
@Table(name = "cheval_performance_sync")
public class ChevalPerformanceSync {
    @Id
    @Column(name = "cheval_id", columnDefinition = "text")
    private String chevalId;
    @Column(length = 64)
    private String contentHash;
    @Column(name = "normalization_version", length = 32)
    private String normalizationVersion;
    private Instant lastSuccess;
    @Column(columnDefinition = "text")
    private String lastError;
    private Instant lastAttempt;
}
