package com.fdc.quartesure.quartesurebackend.restImpl;

import com.fdc.quartesure.quartesurebackend.rest.TrackingRest;
import com.fdc.quartesure.quartesurebackend.service.TrackingService;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAnalysisWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingPersistenceResponseWrapper;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class TrackingRestImpl implements TrackingRest {

    private final TrackingService trackingService;

    @Override
    public ResponseEntity<TrackingPersistenceResponseWrapper> saveAnalysis(
            TrackingAnalysisWrapper request
    ) {

        TrackingPersistenceResponseWrapper response =
                trackingService.saveAnalysis(request);

        if (response.isCreated()) {

            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(response);
        }

        return ResponseEntity.ok(response);
    }
}