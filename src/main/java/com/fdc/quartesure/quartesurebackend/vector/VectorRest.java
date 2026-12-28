package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.PredictionResult;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** API Vector Intelligence F2 (aucune ecriture dans les tables de tracking). */
@RestController
@RequestMapping("/vector")
@RequiredArgsConstructor
public class VectorRest {

    static final int MAX_INGEST = 500;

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

    /** Similarite a la demande : le front envoie le vectorInput calcule pour une course quelconque (hors T-15 / T-5). */
    @PostMapping("/predict-live")
    public ResponseEntity<PredictionResult> predictLive(@RequestBody VectorIngestRequest req) {
        if (req == null || req.getCourseKey() == null || req.getRaceDate() == null) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(vectorService.predictFromInput(req.getCourseKey(), req.getRaceDate(), req.getVectorInput()));
    }

    /** Vectorise les analyses du Tracking dont l'arrivee officielle est connue (idempotent). */
    @PostMapping("/reindex")
    public ResponseEntity<Map<String, Object>> reindex() {
        return ResponseEntity.ok(vectorService.reindex());
    }

    /** Ingestion par lots de courses historiques calculees par le batch de rejeu. */
    @PostMapping("/ingest")
    public ResponseEntity<Map<String, Object>> ingest(@RequestBody List<VectorIngestRequest> races) {
        if (races == null || races.size() > MAX_INGEST) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "1 a " + MAX_INGEST + " courses par appel"));
        }
        return ResponseEntity.ok(vectorService.ingest(races));
    }

    /** Enregistre une alerte tocard du Tracking (et, plus tard, son resultat). Idempotent. */
    @PostMapping("/tocard")
    public ResponseEntity<Map<String, Object>> tocard(@RequestBody VectorTocardRequest req) {
        if (req == null || req.getCourseKey() == null || req.getRaceDate() == null
                || req.getHorseNumber() == null || req.getHorseNumber() <= 0
                || req.getOdds() == null || req.getOdds() <= 0 || req.getVectorRank() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "alerte tocard incomplete"));
        }
        return ResponseEntity.ok(vectorService.saveTocard(req));
    }

    /** Taille de la memoire vectorielle (total, historique, tracking). */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats() {
        return ResponseEntity.ok(vectorService.stats());
    }

    /** Courses stockees a rejouer (>= 12 partants, pas encore vectorisees). cursor = AAAAMMJJ+id de la derniere traitee. */
    @GetMapping("/batch/pending")
    public ResponseEntity<List<String>> pending(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "") String cursor,
            @RequestParam(defaultValue = "200") int limit,
            @RequestParam(defaultValue = "false") boolean rebuild,
            @RequestParam(defaultValue = "false") boolean repair
    ) {
        if (repair) {
            return ResponseEntity.ok(vectorService.repairCourses(from, to, cursor, Math.min(Math.max(limit, 1), 1000)));
        }
        return ResponseEntity.ok(vectorService.pendingCourses(from, to, cursor, Math.min(Math.max(limit, 1), 1000), rebuild));
    }

    /** Backtest chronologique : Vector vs Speed Order vs SafeTurf Prediction vs Cheval Perf. */
    @GetMapping("/backtest")
    public ResponseEntity<Map<String, Object>> backtest(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "300") int limit,
            @RequestParam(defaultValue = "100") int neighbours
    ) {
        return ResponseEntity.ok(vectorService.backtest(from, to, Math.min(Math.max(limit, 1), 2000), Math.min(Math.max(neighbours, 1), 100)));
    }
}
