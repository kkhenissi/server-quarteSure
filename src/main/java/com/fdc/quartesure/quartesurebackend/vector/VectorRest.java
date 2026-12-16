package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.PredictionResult;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

/** API Vector Intelligence (v1 : lecture et indexation, aucune ecriture dans les tables de tracking). */
@RestController
@RequestMapping("/vector")
@RequiredArgsConstructor
public class VectorRest {

    private final VectorService vectorService;

    /** Classement vectoriel d'une course deja analysee (T15 ou T5). */
    @GetMapping("/predict")
    public ResponseEntity<PredictionResult> predict(
            @RequestParam String courseKey,
            @RequestParam(defaultValue = "T5") String phase
    ) {
        PredictionResult r = vectorService.predict(courseKey, phase);
        return r == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(r);
    }

    /** Vectorise les analyses dont l'arrivee officielle est connue (idempotent). */
    @PostMapping("/reindex")
    public ResponseEntity<Map<String, Object>> reindex() {
        return ResponseEntity.ok(vectorService.reindex());
    }

    /** Backtest chronologique : Vector vs Speed Order vs SafeTurf Prediction vs favoris. */
    @GetMapping("/backtest")
    public ResponseEntity<Map<String, Object>> backtest(
            @RequestParam(defaultValue = "T5") String phase,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return ResponseEntity.ok(vectorService.backtest(phase, from, to));
    }
}
