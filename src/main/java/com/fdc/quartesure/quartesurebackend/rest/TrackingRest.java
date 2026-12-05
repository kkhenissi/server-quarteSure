package com.fdc.quartesure.quartesurebackend.rest;

import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAnalysisWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingPersistenceResponseWrapper;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;

@RequestMapping("/tracking")
public interface TrackingRest {

    @PostMapping("/analysis")
    ResponseEntity<TrackingPersistenceResponseWrapper> saveAnalysis(
            @Valid @RequestBody TrackingAnalysisWrapper request
    );
}