package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class DashboardAnalyticsWrapper {

    private List<EnginePerformanceWrapper> engines =
            new ArrayList<>();

    private List<TrackingPerformanceWrapper> tracking =
            new ArrayList<>();

    private List<RacePredictionWrapper> history =
            new ArrayList<>();

}