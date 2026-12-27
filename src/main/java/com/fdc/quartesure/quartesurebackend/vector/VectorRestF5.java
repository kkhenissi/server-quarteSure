package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.F5Params;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.F5Result;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.StartMode;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.Blk;

/**
 * API F5 experimentale, separee de /vector (F4 : contrats inchanges, moteur par defaut). Aucune ecriture dans les alertes LIVE ;
 * seul /enrich ecrit (lignes F5 de vector_race_profile), par petits lots explicites.
 */
@RestController
@RequestMapping("/vector/f5")
@RequiredArgsConstructor
public class VectorRestF5 {

    static final int MAX_ENRICH = 300;

    private final VectorServiceF5 service;

    static F5Params params(Double theta, Integer kMax, Integer kMin, Double covBlock, Double covGlobal, Double epsilon, String mode) {
        F5Params d = F5Params.defaults();
        int k = kMax == null ? d.kMax() : kMax;
        return new F5Params(
                theta == null ? d.theta() : Math.max(0.5, Math.min(0.999, theta)),
                k < 1 ? d.kMax() : Math.min(k, 50),
                kMin == null ? d.kMin() : Math.max(1, kMin),
                covBlock == null ? d.covBlock() : Math.max(0.5, Math.min(1, covBlock)),
                covGlobal == null ? d.covGlobal() : Math.max(0.5, Math.min(1, covGlobal)),
                epsilon == null ? d.epsilon() : Math.max(0.001, epsilon),
                "EXPERIMENTAL".equalsIgnoreCase(mode) ? StartMode.EXPERIMENTAL : StartMode.STRICT,
                Map.of());
    }

    /** Analyse a la demande : le front envoie le vectorInput F4 et les complements bruts (hors T-15 / T-5, aucune ecriture). */
    @PostMapping("/predict-live")
    public ResponseEntity<F5Result> predictLive(
            @RequestBody VectorF5Dto.LiveRequest req,
            @RequestParam(required = false) Double theta, @RequestParam(required = false) Integer kMax,
            @RequestParam(required = false) Integer kMin, @RequestParam(required = false) Double covBlock,
            @RequestParam(required = false) Double covGlobal, @RequestParam(required = false) Double epsilon,
            @RequestParam(defaultValue = "STRICT") String mode) {
        if (req == null || req.getCourseKey() == null || req.getRaceDate() == null || req.getVectorInput() == null) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(service.predictLive(req, params(theta, kMax, kMin, covBlock, covGlobal, epsilon, mode)));
    }

    /** Course deja enrichie en F5 (candidates strictement anterieures). */
    @GetMapping("/predict")
    public ResponseEntity<F5Result> predict(
            @RequestParam String courseKey,
            @RequestParam(required = false) Double theta, @RequestParam(required = false) Integer kMax,
            @RequestParam(required = false) Integer kMin, @RequestParam(required = false) Double covBlock,
            @RequestParam(required = false) Double covGlobal, @RequestParam(required = false) Double epsilon,
            @RequestParam(defaultValue = "STRICT") String mode) {
        F5Result r = service.predictStored(courseKey, params(theta, kMax, kMin, covBlock, covGlobal, epsilon, mode));
        return r == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(r);
    }

    /** Courses F4 avec arrivee, sans ligne F5, a enrichir (progressif, aucun traitement automatique). */
    @GetMapping("/enrich/pending")
    public ResponseEntity<List<String>> pending(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "false") boolean refresh,
            @RequestParam(defaultValue = "") String cursor) {
        return ResponseEntity.ok(refresh ? service.refreshList(from, to, cursor, limit) : service.pending(from, to, limit));
    }

    /** Enrichissement par petits lots : ecrit des lignes F5, idempotent, ne touche jamais F4. */
    @PostMapping("/enrich")
    public ResponseEntity<Map<String, Object>> enrich(@RequestBody VectorF5Dto.EnrichRequest req) {
        if (req == null || req.getItems() == null || req.getItems().isEmpty() || req.getItems().size() > MAX_ENRICH) {
            return ResponseEntity.badRequest().body(Map.of("error", "1 a " + MAX_ENRICH + " courses par appel"));
        }
        return ResponseEntity.ok(service.enrich(req.getItems(), req.isRefresh()));
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats() {
        return ResponseEntity.ok(service.stats());
    }

    /** Grille theta x Kmax sur la periode de calibration (70 % les plus anciens). */
    @GetMapping("/calibrate")
    public ResponseEntity<Map<String, Object>> calibrate(
            @RequestParam(defaultValue = "0.7") double trainShare,
            @RequestParam(defaultValue = "200") int maxTargets,
            @RequestParam(defaultValue = "STRICT") String mode) {
        return ResponseEntity.ok(service.calibrate(Math.max(0.5, Math.min(0.9, trainShare)), Math.min(maxTargets, 600),
                params(null, null, null, null, null, null, mode)));
    }

    /** Backtest comparatif CP / Speed Order / F4 / F5 / intersection / hasard (validation = 30 % les plus recents). */
    @GetMapping("/backtest")
    public ResponseEntity<Map<String, Object>> backtest(
            @RequestParam(defaultValue = "0.7") double trainShare,
            @RequestParam(defaultValue = "validation") String segment,
            @RequestParam(defaultValue = "200") int maxTargets,
            @RequestParam(required = false) Double theta, @RequestParam(required = false) Integer kMax,
            @RequestParam(required = false) Integer kMin, @RequestParam(required = false) Double covBlock,
            @RequestParam(required = false) Double covGlobal, @RequestParam(required = false) Double epsilon,
            @RequestParam(defaultValue = "STRICT") String mode, @RequestParam(defaultValue = "false") boolean experimentA) {
        F5Params p = params(theta, kMax, kMin, covBlock, covGlobal, epsilon, mode);
        if (experimentA) p = new F5Params(p.theta(), p.kMax(), p.kMin(), p.covBlock(), p.covGlobal(), p.epsilon(), p.startMode(), Map.of(Blk.S, 0.25, Blk.G, 0.50, Blk.R, 0.15, Blk.F, 0.10));
        return ResponseEntity.ok(service.backtest(Math.max(0.5, Math.min(0.9, trainShare)), segment, Math.min(maxTargets, 600),
                p));
    }
}
