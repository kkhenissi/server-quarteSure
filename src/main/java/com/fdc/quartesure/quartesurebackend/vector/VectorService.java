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

import com.fdc.quartesure.quartesurebackend.POJO.VectorTocardAlert;
import java.time.LocalDate;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class VectorService {

    private static final String VERSION = VectorFeatureExtractor.FEATURE_VERSION;
    static final String SRC_TRACKING = "TRACKING";
    static final String SRC_HISTORICAL = "HISTORICAL";
    static final String PHASE_HISTORICAL = "HIST";
    /** Au moins ce nombre de courses passees pour qu'un backtest soit significatif. */
    static final int MIN_PAST_RACES = 30;

    private final TrackingAnalysisDao analysisDao;
    private final TrackingRaceResultDao resultDao;
    private final VectorRaceProfileDao profileDao;
    private final com.fdc.quartesure.quartesurebackend.dao.CurrentCourseStringFormatDao courseDao;
    private final com.fdc.quartesure.quartesurebackend.dao.VectorTocardAlertDao tocardDao;
    private final ObjectMapper mapper;

    // ------------------------------------------------------------------
    // Indexation des analyses du Tracking Engine (arrivee officielle connue)
    // ------------------------------------------------------------------

    /** Vectorise les analyses dont l'arrivee officielle est connue. Idempotent. */
    @Transactional
    public Map<String, Object> reindex() {
        int created = 0, updated = 0, skipped = 0;
        Map<String, Integer> rejected = new TreeMap<>();

        for (TrackingRaceResult result : resultDao.findByResultStatus("OFFICIAL")) {
            Map<Integer, Integer> finish = parseFinish(result.getArrivalJson());
            if (finish.isEmpty()) {
                rejected.merge("arrivee invalide", 1, Integer::sum);
                continue;
            }
            // derniere analyse de chaque phase
            Map<String, TrackingAnalysis> latest = new HashMap<>();
            for (TrackingAnalysis a : analysisDao.findByCourseKeyOrderByAnalysedAtAsc(result.getCourseKey())) {
                latest.put(a.getPhase(), a);
            }
            for (TrackingAnalysis a : latest.values()) {
                Extraction ex = extractFromAnalysis(a);
                if (ex.race() == null) {
                    rejected.merge(ex.rejectedReason(), 1, Integer::sum);
                    continue;
                }
                JsonNode input = vectorInputOf(a);
                String r = upsert(SRC_TRACKING, a.getId(), a.getCourseKey(), a.getRaceDate(), a.getPhase(),
                        a.getDiscipline(), ex.race(), input, finish);
                if ("created".equals(r)) {
                    created++;
                } else if ("updated".equals(r)) {
                    updated++;
                } else {
                    skipped++;
                }
            }
        }
        log.info("[VECTOR] reindex : {} crees, {} mis a jour, {} inchanges, rejets {}", created, updated, skipped, rejected);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("featureVersion", VERSION);
        out.put("created", created);
        out.put("updated", updated);
        out.put("unchanged", skipped);
        out.put("rejected", rejected);
        out.put("total", profileDao.countByFeatureVersion(VERSION));
        return out;
    }

    // ------------------------------------------------------------------
    // Ingestion de l'historique (batch de rejeu)
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> ingest(List<VectorIngestRequest> races) {
        int created = 0, updated = 0, unchanged = 0;
        Map<String, Integer> rejected = new TreeMap<>();

        for (VectorIngestRequest r : races) {
            if (r.getCourseKey() == null || r.getRaceDate() == null) {
                rejected.merge("courseKey ou raceDate manquant", 1, Integer::sum);
                continue;
            }
            Map<Integer, Integer> finish = VectorFeatureExtractor.parseFinish(r.getArrival());
            if (finish.isEmpty()) {
                rejected.merge("arrivee invalide", 1, Integer::sum);
                continue;
            }
            Extraction ex = VectorFeatureExtractor.extract(r.getCourseKey(), r.getRaceDate(), r.getVectorInput());
            if (ex.race() == null) {
                rejected.merge(ex.rejectedReason(), 1, Integer::sum);
                continue;
            }
            String res = upsert(SRC_HISTORICAL, null, r.getCourseKey(), r.getRaceDate(), PHASE_HISTORICAL,
                    r.getDiscipline(), ex.race(), r.getVectorInput(), finish);
            switch (res) {
                case "created" -> created++;
                case "updated" -> updated++;
                default -> unchanged++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", created);
        out.put("updated", updated);
        out.put("unchanged", unchanged);
        out.put("rejected", rejected);
        out.put("totalHistorical", profileDao.countByFeatureVersionAndSource(VERSION, SRC_HISTORICAL));
        return out;
    }

    // ------------------------------------------------------------------
    // Alertes tocard
    // ------------------------------------------------------------------

    /** Rang maximal de l arrivee pour considerer le tocard comme reussi. */
    static final int TOCARD_HIT_RANK = 4;

    /** Enregistre (ou met a jour) une alerte tocard ; l arrivee, si fournie, fixe le resultat. Idempotent. */
    @Transactional
    public Map<String, Object> saveTocard(VectorTocardRequest r) {
        String key = r.getCourseKey() + "#" + r.getHorseNumber() + "#tocard";
        VectorTocardAlert a = tocardDao.findByAlertKey(key).orElseGet(VectorTocardAlert::new);
        boolean created = a.getId() == null;
        if (created) {
            a.setAlertKey(key);
            a.setOrigin("TEST".equals(r.getOrigin()) ? "TEST" : "LIVE");
            a.setCourseKey(r.getCourseKey());
            a.setRaceDate(r.getRaceDate());
            a.setHippodrome(r.getHippodrome());
            a.setDiscipline(r.getDiscipline());
            a.setHorseNumber(r.getHorseNumber());
            a.setHorseName(r.getHorseName());
            a.setOdds(r.getOdds());
            a.setVectorRank(r.getVectorRank());
            a.setSpeedRank(r.getSpeedRank());
            a.setPredictionRank(r.getPredictionRank());
            a.setJockeyRank(r.getJockeyRank());
            a.setJockeyZ(r.getJockeyZ());
            a.setVotes(r.getVotes());
            a.setNbPartants(r.getNbPartants());
            a.setScore(r.getScore());
            a.setProbTop1(r.getProbTop1());
            a.setProbTop3(r.getProbTop3());
            a.setProbTop4(r.getProbTop4());
            a.setSimilarRaces(r.getSimilarRaces());
            a.setAverageSimilarity(r.getAverageSimilarity());
            a.setMinutesBefore(r.getMinutesBefore());
            a.setAlertAt(r.getAlertAt());
        }
        if (!created && r.getJockeyZ() != null) {
            a.setJockeyZ(r.getJockeyZ()); // un nouveau test remplace le z enregistre (formule brute)
        }
        Map<Integer, Integer> finish = VectorFeatureExtractor.parseFinish(r.getArrival());
        if (!finish.isEmpty()) {
            Integer place = finish.get(r.getHorseNumber());
            a.setHit(place != null && place <= TOCARD_HIT_RANK);
            try {
                a.setResultJson(mapper.writeValueAsString(r.getArrival()));
            } catch (Exception e) {
                a.setResultJson(null);
            }
        }
        tocardDao.save(a);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("alertKey", key);
        out.put("created", created);
        out.put("hit", a.getHit());
        return out;
    }

    // ------------------------------------------------------------------
    // Statistiques de la memoire
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("featureVersion", VERSION);
        out.put("total", profileDao.countByFeatureVersion(VERSION));
        out.put("historical", profileDao.countByFeatureVersionAndSource(VERSION, SRC_HISTORICAL));
        out.put("tracking", profileDao.countByFeatureVersionAndSource(VERSION, SRC_TRACKING));
        return out;
    }

    // ------------------------------------------------------------------
    // Courses a rejouer par le batch
    // ------------------------------------------------------------------

    /** Prochaines courses stockees (>= 12 partants) non encore vectorisees, apres le curseur. */
    /** Mode « Reparer F4 » : profils HIST a vitesse >= 1 (cf. VectorRaceProfileDao.findF4RepairCourseIds). */
    public List<String> repairCourses(LocalDate from, LocalDate to, String cursor, int limit) {
        return profileDao.findF4RepairCourseIds(from, to, cursor == null ? "" : cursor, limit);
    }

    public List<String> pendingCourses(LocalDate from, LocalDate to, String cursor, int limit, boolean rebuild) {
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.BASIC_ISO_DATE;
        if (rebuild) {
            return courseDao.findVectorCourseIdsForRebuild(f.format(from), f.format(to), cursor == null ? "" : cursor,
                    VectorFeatureExtractor.MIN_PARTANTS, limit);
        }
        return courseDao.findPendingVectorCourseIds(f.format(from), f.format(to), cursor == null ? "" : cursor, VERSION,
                VectorFeatureExtractor.MIN_PARTANTS, limit);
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
        Extraction ex = extractFromAnalysis(a);
        if (ex.race() == null) {
            return new PredictionResult(courseKey, false, ex.rejectedReason(), 0, 0, List.of(), List.of());
        }
        RaceVector target = ex.race();
        // Anti-fuite : uniquement les courses strictement anterieures a la course analysee.
        List<HistoricalRace> corpus = new ArrayList<>();
        for (HistoricalRace h : loadCorpus()) {
            if (h.race().raceDate().isBefore(target.raceDate())) {
                corpus.add(h);
            }
        }
        return VectorEngine.predict(target, corpus);
    }

    // ------------------------------------------------------------------
    // Prediction a la demande (independante de T-15 / T-5)
    // ------------------------------------------------------------------

    /**
     * Recherche de similarite pour une course dont le front a calcule le vectorInput a la demande.
     * Anti-fuite : uniquement les courses strictement anterieures a raceDate.
     */
    @Transactional(readOnly = true)
    public PredictionResult predictFromInput(String courseKey, LocalDate raceDate, JsonNode vectorInput) {
        Extraction ex = VectorFeatureExtractor.extract(courseKey, raceDate, vectorInput);
        if (ex.race() == null) {
            return new PredictionResult(courseKey, false, ex.rejectedReason(), 0, 0, List.of(), List.of());
        }
        List<HistoricalRace> corpus = new ArrayList<>();
        for (HistoricalRace h : loadCorpus()) {
            if (h.race().raceDate().isBefore(raceDate)) {
                corpus.add(h);
            }
        }
        return VectorEngine.predict(ex.race(), corpus);
    }

    // ------------------------------------------------------------------
    // Backtest chronologique
    // ------------------------------------------------------------------

    /**
     * Rejoue des courses de [from, to] avec uniquement les courses anterieures, puis compare la selection
     * Top 4 de chaque moteur a l'arrivee officielle. {@code limit} courses au maximum, reparties
     * regulierement dans la plage (le calcul est quadratique).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> backtest(LocalDate from, LocalDate to, int limit) {
        return backtest(from, to, limit, VectorEngine.NEIGHBOURS);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> backtest(LocalDate from, LocalDate to, int limit, int neighbours) {
        List<HistoricalRace> all = loadCorpus(); // trie par date croissante
        String[] methods = {"vector", "vectorScore", "speedOrder", "safeTurfPrediction", "chevalPerf"};

        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            LocalDate d = all.get(i).race().raceDate();
            if (!d.isBefore(from) && !d.isAfter(to) && firstIndexOnOrAfter(all, d) >= MIN_PAST_RACES) {
                candidates.add(i);
            }
        }
        int step = Math.max(1, (int) Math.ceil(candidates.size() / (double) Math.max(1, limit)));

        int[] winnerIn4 = new int[methods.length];
        double[] hits = new double[methods.length];
        int races = 0;

        for (int c = 0; c < candidates.size(); c += step) {
            HistoricalRace test = all.get(candidates.get(c));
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
            List<HistoricalRace> past = all.subList(0, firstIndexOnOrAfter(all, test.race().raceDate()));

            List<List<Integer>> picks = new ArrayList<>();
            List<HorsePrediction> ranked = VectorEngine.predict(test.race(), past, neighbours).ranking();
            picks.add(ranked.stream()
                    .map(HorsePrediction::numPmu).limit(4).toList());
            // ancien classement (score de probabilites lissees) conserve pour comparer les deux lectures
            picks.add(ranked.stream().sorted(Comparator.comparingDouble(HorsePrediction::score).reversed())
                    .map(HorsePrediction::numPmu).limit(4).toList());
            picks.add(first4(test.race().speedTop()));
            picks.add(first4(test.race().predictionTop()));
            picks.add(java.util.stream.IntStream.range(0, 4).map(i -> test.race().slotNums()[i]).boxed().toList());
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
        out.put("from", from);
        out.put("to", to);
        out.put("corpusSize", all.size());
        out.put("racesTested", races);
        for (int i = 0; i < methods.length; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("winnerInTop4Rate", races == 0 ? null : round(winnerIn4[i] / (double) races));
            m.put("avgArrivalTop4InSelection", races == 0 ? null : round(hits[i] / races));
            out.put(methods[i], m);
        }
        out.put("note", "Indicatif : n'a de sens qu'avec assez de courses ; le moteur vectoriel n'est retenu "
                + "que s'il bat les autres de facon durable.");
        return out;
    }

    // ------------------------------------------------------------------

    private static int firstIndexOnOrAfter(List<HistoricalRace> sorted, LocalDate d) {
        int lo = 0, hi = sorted.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted.get(mid).race().raceDate().isBefore(d)) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private static List<Integer> first4(List<Integer> l) {
        return l.size() <= 4 ? l : l.subList(0, 4);
    }

    /** Corpus trie par date ; une seule ligne par course (T5 > T15 > HIST). */
    private List<HistoricalRace> loadCorpus() {
        Map<String, VectorRaceProfile> best = new HashMap<>();
        for (VectorRaceProfile p : profileDao.findByFeatureVersionAndFinishJsonIsNotNullOrderByRaceDateAsc(VERSION)) {
            best.merge(p.getCourseKey(), p, (a, b) -> priority(b.getPhase()) > priority(a.getPhase()) ? b : a);
        }
        List<VectorRaceProfile> rows = new ArrayList<>(best.values());
        rows.sort(Comparator.comparing(VectorRaceProfile::getRaceDate));

        List<HistoricalRace> out = new ArrayList<>();
        for (VectorRaceProfile p : rows) {
            try {
                Extraction ex = VectorFeatureExtractor.extract(p.getCourseKey(), p.getRaceDate(),
                        mapper.readTree(p.getInputJson()));
                if (ex.race() != null) {
                    Map<Integer, Integer> finish = mapper.readValue(p.getFinishJson(), new TypeReference<>() {
                    });
                    out.add(new HistoricalRace(ex.race(), finish));
                }
            } catch (Exception e) {
                log.warn("[VECTOR] profil {} illisible : {}", p.getId(), e.getMessage());
            }
        }
        return out;
    }

    private static int priority(String phase) {
        return switch (phase) {
            case "T5" -> 3;
            case "T15" -> 2;
            default -> 1;
        };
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

    private JsonNode vectorInputOf(TrackingAnalysis a) {
        try {
            return mapper.readTree(a.getAnalysisJson()).path("vectorInput");
        } catch (Exception e) {
            log.warn("[VECTOR] analyse {} illisible : {}", a.getId(), e.getMessage());
            return null;
        }
    }

    private Extraction extractFromAnalysis(TrackingAnalysis a) {
        return VectorFeatureExtractor.extract(a.getCourseKey(), a.getRaceDate(), vectorInputOf(a));
    }

    private Map<Integer, Integer> parseFinish(String arrivalJson) {
        try {
            return arrivalJson == null ? Map.of()
                    : VectorFeatureExtractor.parseFinish(mapper.readTree(arrivalJson));
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** Cree ou met a jour la ligne (course, phase, version). Retourne created / updated / unchanged. */
    private String upsert(
            String source, Long analysisId, String courseKey, LocalDate raceDate, String phase,
            String discipline, RaceVector rv, JsonNode input, Map<Integer, Integer> finish
    ) {
        try {
            String vec = VectorFeatureExtractor.encode(rv.vector());
            String inputJson = mapper.writeValueAsString(input);
            String finishJson = mapper.writeValueAsString(finish);

            Optional<VectorRaceProfile> existing =
                    profileDao.findByCourseKeyAndPhaseAndFeatureVersion(courseKey, phase, VERSION);
            VectorRaceProfile p = existing.orElseGet(VectorRaceProfile::new);
            boolean unchanged = existing.isPresent()
                    && vec.equals(p.getRaceVector()) && finishJson.equals(p.getFinishJson())
                    && inputJson.equals(p.getInputJson()); // une reconstruction doit aussi remplacer des entrees corrigees
            if (unchanged) {
                return "unchanged";
            }
            p.setSource(source);
            p.setAnalysisId(analysisId);
            p.setCourseKey(courseKey);
            p.setRaceDate(raceDate);
            p.setPhase(phase);
            p.setFeatureVersion(VERSION);
            p.setDiscipline(discipline);
            p.setNbPartants(rv.nbPartants());
            p.setRaceVector(vec);
            p.setInputJson(inputJson);
            p.setFinishJson(finishJson);
            profileDao.save(p);
            return existing.isPresent() ? "updated" : "created";
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static double round(double x) {
        return Math.round(x * 1000.0) / 1000.0;
    }
}
