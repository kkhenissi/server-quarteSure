package com.fdc.quartesure.quartesurebackend.wrapper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class EnginePerformanceWrapper {

    private String name;
    private String color;
    private long races;
    private long successes;

}