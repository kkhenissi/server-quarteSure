package com.fdc.quartesure.quartesurebackend.restImpl;

import com.fdc.quartesure.quartesurebackend.rest.DashboardAnalyticsRest;
import com.fdc.quartesure.quartesurebackend.service.DashboardAnalyticsService;
import com.fdc.quartesure.quartesurebackend.wrapper.DashboardAnalyticsWrapper;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class DashboardAnalyticsRestImpl
        implements DashboardAnalyticsRest {

    private final DashboardAnalyticsService
            dashboardAnalyticsService;

    @Override
    public ResponseEntity<DashboardAnalyticsWrapper> getAnalytics(
            int days
    ) {

        if (days != 7 && days != 30 && days != 90) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Les périodes autorisées sont 7, 30 et 90 jours."
            );
        }

        return ResponseEntity.ok(
                dashboardAnalyticsService.getAnalytics(days)
        );
    }
}