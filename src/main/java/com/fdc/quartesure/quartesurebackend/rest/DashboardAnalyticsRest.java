package com.fdc.quartesure.quartesurebackend.rest;

import com.fdc.quartesure.quartesurebackend.wrapper.DashboardAnalyticsWrapper;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@RequestMapping("/dashboard")
public interface DashboardAnalyticsRest {

    @GetMapping("/analytics")
    ResponseEntity<DashboardAnalyticsWrapper> getAnalytics(
            @RequestParam(
                    name = "days",
                    defaultValue = "7"
            ) int days
    );
}