package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TrackingPerformanceWrapper {

    private String label;
    private String color;
    private long total;
    private long successes;

}