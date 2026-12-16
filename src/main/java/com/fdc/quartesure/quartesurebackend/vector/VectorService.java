package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingAnalysis;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import com.fdc.quartesure.quartesurebackend.POJO.VectorRaceProfile;
import com.fdc.quartesure.quartesurebackend.dao.TrackingAnalysisDao;
import com.fdc.quartesure.quartesurebackend.dao.TrackingRaceResultDao;
import com.fdc.quartesure.quartesurebackend.dao.VectorRaceProfileDao;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class VectorService {

    private static final String VERSION = VectorFeatureExtractor.FEATURE_VERSION;

    private final TrackingAnalysisDao analysisDao;
    private final TrackingRaceResultDao resultDao;
    private final VectorRaceProfileDao profileDao;
    private final ObjectMapper mapper;

    // ------------------------------------------------------------------
    // Indexation : analyses + arrivees officielles -> memoire vectorielle
    // ------------------------------------------------------------------

    /** Vectorise toutes les analyses dont l'arrivee officielle est connue. Idempotent. */
    @Transactional
    public Map<String, Object> reindex() {
        int created = 0, skipped = 0, invalid = 0;

        for (TrackingRaceResult result : resultDao.findByResultStatus("OFFICIAL")) {
            Map<Integer, Integer> finish = parseFinish(result.getArrivalJson());
            if (finish.isEmpty()) {
                invalid++;
                continue;
            }
            for (TrackingAnalysis a : analysisDao.findByCourseKeyOrderByAnalysedAtAsc(result.getCourseKey())) {
                if (profileDao.findByAnalysisIdAndFeatureVersion(a.getId(), VERSION).isPresent()) {
                    skipped++;
                    continue;
                }
                RaceVector rv = toRaceVector(a);
                if (rv == null) {
                    invalid++;
                    continue;
                }
                profileDao.save(toEntity(a, rv, finish));
                created++;
            }
        }
        log.info("[VECTOR] reindex : {} crees, {} deja presents, {} ignores", created, skipped, invalid);
        return Map.of("featureVersion", VERSION, "created", created, "skipped", skipped,
                "invalid", invalid, "total", profileDao.countByFeatureVersion(VERSION));
    }

    // ------------------------------------------------------------------
    // Prediction
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PredictionResult predict(String courseKey, String phase) {
        TrackingAnalysis a = latestAnalysis(courseKey, phase);
        if (a == null) {
            return null;
        }
        RaceVector target = toRaceVector(a);
        if (target == null) {
            return null;
        }
        // Anti-fuite : uniquement les courses strictement anterieures a la course analysee.
        List<HistoricalRace> corpus = new ArrayList<>();
        for (HistoricalRace h : loadCorpus(phase)) {
            if (h.race().raceDate().isBefore(target.raceDate())) {
                corpus.add(h);
            }
        }
        return VectorEngine.predict(target, corpus);
    }

    // ------------------------------------------------------------------
    // Backtest chronologique
    // ------------------------------------------------------------------

    /**
     * Rejoue chaque course de [from, to] avec uniquement les courses anterieures, puis compare
     * la selection Top 4 de chaque moteur a l'arrivee officielle.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> backtest(String phase, LocalDate from, LocalDate to) {
        List<HistoricalRace> all = loadCorpus(phase);
        String[] methods = {"vector", "speedOrder", "safeTurfPrediction", "favorisCotes"};
        int[] winnerIn4 = new int[methods.length];
        double[] hits = new double[methods.length];
        int races = 0;

        for (HistoricalRace test : all) {
            LocalDate d = test.race().raceDate();
            if (d.isBefore(from) || d.isAfter(to)) {
                continue;
            }
            List<HistoricalRace> past = new ArrayList<>();
            for (HistoricalRace h : all) {
                if (h.race().raceDate().isBefore(d)) {
                    past.add(h);
                }
            }
            if (past.size() < 20) {
                continue; // memoire insuffisante : pas de test significatif
            }

            Map<Integer, Integer> fin = test.finish();
            Integer winner = fin.entrySet().stream().filter(e -> e.getValue() == 1)
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            Set<Integer> real4 = new HashSet<>();
            fin.forEach((k, v) -> {
                if (v <= 4) {
                    real4.add(k);
                }
            });
            if (winner == null || real4.size() < 4) {
                continue;
            }

            List<List<Integer>> picks = new ArrayList<>();
            PredictionResult pr = VectorEngine.predict(test.race(), past);
            picks.add(pr.ranking().stream().map(HorsePrediction::numPmu).limit(4).toList());
            picks.add(top4(test.race().speedOrderOnly()));
            picks.add(top4(test.race().predictionOrderOnly()));
            picks.add(test.race().horses().stream().filter(h -> h.cote() != null)
                    .sorted(Comparator.comparingDouble(HorseVector::cote))
                    .map(HorseVector::numPmu).limit(4).toList());

            if (picks.stream().anyMatch(p -> p.size() < 4)) {
                continue; // comparaison equitable : memes courses pour tous les moteurs
            }
            races++;
            for (int i = 0; i < methods.length; i++) {
                if (picks.get(i).contains(winner)) {
                    winnerIn4[i]++;
                }
                hits[i] += picks.get(i).stream().filter(real4::contains).count();
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("featureVersion", VERSION);
        out.put("phase", phase);
        out.put("from", from);
        out.put("to", to);
        out.put("racesTested", races);
        for (int i = 0; i < methods.length; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("winnerInTop4Rate", races == 0 ? null : round(winnerIn4[i] / (double) races));
            m.put("avgArrivalTop4InSelection", races == 0 ? null : round(hits[i] / races));
            out.put(methods[i], m);
        }
        out.put("note", "Resultats indicatifs : n'a de sens qu'avec un nombre de courses suffisant ; "
                + "le moteur vectoriel n'est retenu que s'il bat les autres de facon durable.");
        return out;
    }

    // ------------------------------------------------------------------

    private List<Integer> top4(List<Integer> l) {
        return l.size() <= 4 ? l : l.subList(0, 4);
    }

    private List<HistoricalRace> loadCorpus(String phase) {
        List<HistoricalRace> out = new ArrayList<>();
        for (VectorRaceProfile p : profileDao
                .findByPhaseAndFeatureVersionAndFinishJsonIsNotNullOrderByRaceDateAsc(phase, VERSION)) {
            try {
                out.add(fromEntity(p));
            } catch (Exception e) {
                log.warn("[VECTOR] profil {} illisible : {}", p.getId(), e.getMessage());
            }
        }
        return out;
    }

    private TrackingAnalysis latestAnalysis(String courseKey, String phase) {
        TrackingAnalysis best = null;
        for (TrackingAnalysis a : analysisDao.findByCourseKeyOrderByAnalysedAtAsc(courseKey)) {
            if (phase.equals(a.getPhase())) {
                best = a;
            }
        }
        return best;
    }

    private RaceVector toRaceVector(TrackingAnalysis a) {
        try {
            JsonNode analysis = mapper.readTree(a.getAnalysisJson());
            return VectorFeatureExtractor.extract(
                    a.getCourseKey(), a.getRaceDate(), a.getDiscipline(), a.getDistance(), analysis);
        } catch (Exception e) {
            log.warn("[VECTOR] analyse {} illisible : {}", a.getId(), e.getMessage());
            return null;
        }
    }

    private Map<Integer, Integer> parseFinish(String arrivalJson) {
        try {
            return arrivalJson == null ? Map.of()
                    : VectorFeatureExtractor.parseFinish(mapper.readTree(arrivalJson));
        } catch (Exception e) {
            return Map.of();
        }
    }

    private VectorRaceProfile toEntity(TrackingAnalysis a, RaceVector rv, Map<Integer, Integer> finish) {
        try {
            List<Map<String, Object>> horses = new ArrayList<>();
            for (HorseVector h : rv.horses()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("n", h.numPmu());
                m.put("c", h.cote());
                m.put("v", VectorFeatureExtractor.encode(h.vector()));
                horses.add(m);
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("horses", horses);
            meta.put("speedOnly", rv.speedOrderOnly());
            meta.put("predOnly", rv.predictionOrderOnly());

            VectorRaceProfile p = new VectorRaceProfile();
            p.setAnalysisId(a.getId());
            p.setCourseKey(a.getCourseKey());
            p.setRaceDate(a.getRaceDate());
            p.setPhase(a.getPhase());
            p.setFeatureVersion(VERSION);
            p.setDiscipline(a.getDiscipline());
            p.setDistance(a.getDistance());
            p.setNbPartants(rv.nbPartants());
            p.setRaceVector(VectorFeatureExtractor.encode(rv.raceVector()));
            p.setHorsesJson(mapper.writeValueAsString(meta));
            p.setFinishJson(mapper.writeValueAsString(finish));
            return p;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HistoricalRace fromEntity(VectorRaceProfile p) throws Exception {
        JsonNode meta = mapper.readTree(p.getHorsesJson());
        List<HorseVector> horses = new ArrayList<>();
        for (JsonNode h : meta.path("horses")) {
            Double cote = h.path("c").isNumber() ? h.path("c").asDouble() : null;
            horses.add(new HorseVector(h.path("n").asInt(),
                    VectorFeatureExtractor.decode(h.path("v").asText()), cote));
        }
        List<Integer> speedOnly = mapper.convertValue(meta.path("speedOnly"), new TypeReference<>() {
        });
        List<Integer> predOnly = mapper.convertValue(meta.path("predOnly"), new TypeReference<>() {
        });
        Map<Integer, Integer> finish = mapper.readValue(p.getFinishJson(), new TypeReference<>() {
        });
        RaceVector rv = new RaceVector(p.getCourseKey(), p.getRaceDate(), p.getDiscipline(),
                p.getDistance() == null ? 0 : p.getDistance(), p.getNbPartants(),
                VectorFeatureExtractor.decode(p.getRaceVector()), horses, speedOnly, predOnly);
        return new HistoricalRace(rv, finish);
    }

    private static double round(double x) {
        return Math.round(x * 1000.0) / 1000.0;
    }
}
