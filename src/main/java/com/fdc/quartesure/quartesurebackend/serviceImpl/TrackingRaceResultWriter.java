package com.fdc.quartesure.quartesurebackend.serviceImpl;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import com.fdc.quartesure.quartesurebackend.dao.TrackingRaceResultDao;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class TrackingRaceResultWriter {

    private final TrackingRaceResultDao trackingRaceResultDao;

    @Transactional
    public void saveResult(TrackingRaceResult incoming) {

        TrackingRaceResult current =
                trackingRaceResultDao.findByCourseKeyForUpdate(
                        incoming.getCourseKey()
                ).orElseThrow();

        boolean currentOfficial =
                "OFFICIAL".equals(current.getResultStatus());

        boolean incomingOfficial =
                "OFFICIAL".equals(incoming.getResultStatus());

        boolean currentCancelled =
                "CANCELLED".equals(current.getResultStatus());

        if (!currentCancelled) {

            if (incomingOfficial
                    || (!currentOfficial
                    && "PROVISIONAL".equals(
                    incoming.getResultStatus()))) {

                if (incoming.getArrivalJson() != null) {

                    current.setArrivalJson(
                            incoming.getArrivalJson()
                    );

                    current.setResultStatus(
                            incoming.getResultStatus()
                    );
                }
            }

            if (incomingOfficial
                    && incoming.getReportsJson() != null) {

                current.setReportsJson(
                        incoming.getReportsJson()
                );
            }
        }

        current.setUpdatedAt(
                LocalDateTime.now(Clock.systemUTC())
        );

        trackingRaceResultDao.save(current);
    }
}