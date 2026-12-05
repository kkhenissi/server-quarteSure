package com.fdc.quartesure.quartesurebackend.scheduler;

import com.fdc.quartesure.quartesurebackend.service.TrackingRaceResultService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class TrackingRaceResultScheduler {

    private final TrackingRaceResultService trackingRaceResultService;

    @Scheduled(
            initialDelay = 30000,
            fixedDelay = 120000
    )
    public void refreshResults() {

        try {
            log.info("[TRACKING-RESULT] Début de la récupération des résultats");

            trackingRaceResultService.refreshPendingResults();

            log.info("[TRACKING-RESULT] Récupération terminée");

        } catch (Exception e) {
            log.error(
                    "[TRACKING-RESULT] Erreur pendant la récupération des résultats",
                    e
            );
        }
    }
}