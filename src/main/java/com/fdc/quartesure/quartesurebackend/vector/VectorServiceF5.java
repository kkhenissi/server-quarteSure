package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdc.quartesure.quartesurebackend.POJO.CurrentCourseStringFormat;
import com.fdc.quartesure.quartesurebackend.POJO.VectorRaceProfile;
import com.fdc.quartesure.quartesurebackend.dao.CurrentCourseStringFormatDao;
import com.fdc.quartesure.quartesurebackend.dao.VectorRaceProfileDao;
import com.fdc.quartesure.quartesurebackend.vector.VectorFeatureExtractorF5.Extra;
import com.fdc.quartesure.quartesurebackend.vector.VectorFeatureExtractorF5.RawHorse;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Family;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.HistoricalRace;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.PredictionResult;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * Service F5, independant de F4 : ecrit uniquement des lignes feature_version = F5 (jamais F4), jamais dans les alertes LIVE.
 * Enrichissement ciblee, progressif et idempotent (aucun batch automatique).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VectorServiceF5 {

    private static final String PHASE = "HIST";
    private static final String F4 = VectorFeatureExtractor.FEATURE_VERSION;
    private static final double[] GRID_THETA = {0.80, 0.85, 0.90, 0.93};
    private static final int[] GRID_K = {5, 10, 20};

    private final VectorRaceProfileDao profileDao;
    private final CurrentCourseStringFormatDao courseDao;
    private final ObjectMapper mapper;

    private volatile F5Scales cachedScales;
    private volatile long cachedScalesCount = -1;

    /** Fiabilite temporelle de chaque caracteristique (a afficher : ne pas presenter comme etablie ce qui ne l'est pas). */
    static Map<String, String> temporal() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("speedOrder / ecart de vitesse", "ANTERIEUR : performances strictement anterieures a la date de la course");
        m.put("poids, corde", "DECLARE avant le depart");
        m.put("ferrure (deferre)", "NON ETABLI : peut changer jusqu'au depart, instantane stocke = valeur definitive possible");
        m.put("recul (handicapDistance)", "DECLARE ; exige la distance officielle de la course, sinon manquant");
        m.put("mode de depart", "HEURISTIQUE sur le texte du programme : a valider, jamais deduit d'une absence");
        m.put("Cheval Perf (gains / courses)", "A VERIFIER : instant d'enregistrement de l'instantane des gains non etabli");
        return m;
    }

    // ------------------------------------------------------------------
    // Enrichissement (course F4 + donnees brutes -> ligne F5)
    // ------------------------------------------------------------------

    public List<String> pending(LocalDate from, LocalDate to, int limit) {
        return profileDao.findPendingF5CourseKeys(from, to, Math.max(1, Math.min(limit, 500)));
    }

    /** Reconstruction : cursor = "AAAA-MM-JJ|courseKey" de la derniere course traitee (vide = depart). */
    public List<String> refreshList(LocalDate from, LocalDate to, String cursor, int limit) {
        LocalDate cd = LocalDate.of(1900, 1, 1);
        String ck = "";
        if (cursor != null && cursor.contains("|")) {
            cd = LocalDate.parse(cursor.substring(0, cursor.indexOf('|')));
            ck = cursor.substring(cursor.indexOf('|') + 1);
        }
        return profileDao.findF5RefreshCourseKeys(from, to, cd, ck, Math.max(1, Math.min(limit, 500)));
    }

    @Transactional
    public Map<String, Object> enrich(List<VectorF5Dto.EnrichItem> items, boolean refresh) {
        int created = 0, updated = 0, unchanged = 0, rawMissing = 0, withStartMode = 0, withRecul = 0;
        Map<String, Integer> rejected = new TreeMap<>();
        for (VectorF5Dto.EnrichItem it : items) {
            String key = it.getCourseKey();
            if (key == null || key.isBlank()) {
                rejected.merge("courseKey manquant", 1, Integer::sum);
                continue;
            }
            Optional<VectorRaceProfile> old = profileDao.findByCourseKeyAndPhaseAndFeatureVersion(key, PHASE, VectorModelsF5.FEATURE_VERSION);
            if (old.isPresent() && !refresh) {
                unchanged++;
                continue;
            }
            VectorRaceProfile f4 = null;
            for (String ph : List.of("HIST", "T15", "T5")) { // priorite de la representation F4 : HIST > T15 > T5
                Optional<VectorRaceProfile> p = profileDao.findByCourseKeyAndPhaseAndFeatureVersion(key, ph, F4);
                if (p.isPresent() && p.get().getFinishJson() != null) {
                    f4 = p.get();
                    break;
                }
            }
            if (f4 == null) {
                rejected.merge("course F4 absente ou sans arrivee", 1, Integer::sum);
                continue;
            }
            try {
                JsonNode raw = rawContent(key);
                if (raw == null) {
                    rawMissing++;
                }
                String startMode = it.getStartMode();
                String startModeSource = it.getStartModeSource();
                if (startMode == null && old.isPresent() && old.get().getInputJson() != null) {
                    // reconstruction : un programme indisponible ne doit pas effacer un mode de depart deja enregistre
                    JsonNode prev = mapper.readTree(old.get().getInputJson());
                    if (prev.path("startMode").isTextual()) {
                        startMode = prev.path("startMode").asText();
                        startModeSource = prev.path("startModeSource").asText("");
                    }
                }
                Extra extra = buildExtra(raw, it.getDistance(), startMode, startModeSource);
                var stored = VectorFeatureExtractorF5.buildStoredInput(mapper, mapper.readTree(f4.getInputJson()), extra);
                F5Extraction ex = VectorFeatureExtractorF5.extract(key, f4.getRaceDate(), stored, F5Params.defaults().covBlock());
                if (ex.race() == null) {
                    rejected.merge(ex.rejectedReason(), 1, Integer::sum);
                    continue;
                }
                String json = mapper.writeValueAsString(stored);
                VectorRaceProfile p = old.orElseGet(VectorRaceProfile::new);
                if (old.isPresent() && json.equals(p.getInputJson()) && f4.getFinishJson().equals(p.getFinishJson())) {
                    unchanged++;
                    continue;
                }
                p.setSource("HISTORICAL");
                p.setCourseKey(key);
                p.setRaceDate(f4.getRaceDate());
                p.setPhase(PHASE);
                p.setFeatureVersion(VectorModelsF5.FEATURE_VERSION);
                p.setDiscipline(f4.getDiscipline());
                p.setNbPartants(f4.getNbPartants());
                p.setRaceVector("F5"); // colonne obligatoire ; F5 n'a pas de vecteur plat, tout est dans input_json
                p.setInputJson(json);
                p.setFinishJson(f4.getFinishJson());
                profileDao.save(p);
                if (old.isPresent()) {
                    updated++;
                } else {
                    created++;
                }
                if (ex.race().startMode() != null) {
                    withStartMode++;
                }
                if (stored.path("reculStatus").asText().equals("OK")) {
                    withRecul++;
                }
            } catch (Exception e) {
                rejected.merge("erreur : " + e.getMessage(), 1, Integer::sum);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", created);
        out.put("updated", updated);
        out.put("unchanged", unchanged);
        out.put("rawMissing", rawMissing);
        out.put("withStartMode", withStartMode);
        out.put("withReculReference", withRecul);
        out.put("rejected", rejected);
        out.put("totalF5", profileDao.countByFeatureVersion(VectorModelsF5.FEATURE_VERSION));
        invalidateScales();
        return out;
    }

    static String courseId(String courseKey) {
        return courseKey.replaceFirst("^(\\d{8}-R\\d+)(C\\d+)$", "$1-$2");
    }

    private JsonNode rawContent(String courseKey) {
        try {
            Optional<CurrentCourseStringFormat> c = courseDao.findById(courseId(courseKey));
            return c.isPresent() && c.get().getContent() != null ? mapper.readTree(c.get().getContent()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Ferrure et handicapDistance des partants + distance officielle (programme en priorite, sinon contenu brut). */
    private Extra buildExtra(JsonNode raw, Double distance, String startMode, String startModeSource) {
        Map<Integer, RawHorse> horses = new HashMap<>();
        Double dist = distance;
        if (raw != null) {
            for (JsonNode p : raw.path("participants")) {
                if (!"PARTANT".equals(p.path("statut").asText()) || !p.path("numPmu").canConvertToInt()) {
                    continue;
                }
                horses.put(p.path("numPmu").asInt(), new RawHorse(
                        p.path("deferre").isTextual() ? p.path("deferre").asText() : null, numeric(p.path("handicapDistance"))));
            }
            if (dist == null) {
                dist = numeric(raw.path("distance"));
                if (dist == null) {
                    dist = numeric(raw.path("course").path("distance"));
                }
            }
        }
        return new Extra(dist, startMode, startModeSource, horses);
    }

    private static Double numeric(JsonNode n) {
        if (n.isNumber()) {
            return n.asDouble();
        }
        if (n.isTextual() && n.asText().matches("\\d+(\\.\\d+)?")) {
            return Double.parseDouble(n.asText());
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Prediction
    // ------------------------------------------------------------------

    /** Course analysee a la demande : le front envoie le vectorInput F4 et les complements bruts (aucune ecriture). */
    public F5Result predictLive(VectorF5Dto.LiveRequest req, F5Params p) {
        Map<Integer, RawHorse> horses = new HashMap<>();
        VectorF5Dto.ExtraDto ex = req.getExtra();
        if (ex != null && ex.getHorses() != null) {
            for (VectorF5Dto.RawHorse h : ex.getHorses()) {
                if (h.getNumPmu() != null) {
                    horses.put(h.getNumPmu(), new RawHorse(h.getDeferre(), h.getHandicapDistance()));
                }
            }
        }
        Extra extra = ex == null ? Extra.none() : new Extra(ex.getDistance(), ex.getStartMode(), ex.getStartModeSource(), horses);
        var stored = VectorFeatureExtractorF5.buildStoredInput(mapper, req.getVectorInput(), extra);
        stored.put("discipline", req.getDiscipline() != null ? req.getDiscipline() : stored.path("discipline").asText());
        return predictFrom(req.getCourseKey(), req.getRaceDate(), stored, p);
    }

    /** Course deja enrichie en F5 : candidates strictement anterieures. */
    public F5Result predictStored(String courseKey, F5Params p) {
        Optional<VectorRaceProfile> row = profileDao.findByCourseKeyAndPhaseAndFeatureVersion(courseKey, PHASE, VectorModelsF5.FEATURE_VERSION);
        if (row.isEmpty()) {
            return null;
        }
        try {
            return predictFrom(courseKey, row.get().getRaceDate(), mapper.readTree(row.get().getInputJson()), p);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private F5Result predictFrom(String courseKey, LocalDate date, JsonNode f5Input, F5Params p) {
        F5Extraction ex = VectorFeatureExtractorF5.extract(courseKey, date, f5Input, p.covBlock());
        if (ex.race() == null) {
            return new F5Result(courseKey, "NON_VECTORISABLE", ex.rejectedReason(), p.startMode().name(), null,
                    Map.of(), 0, 0, 0, 0, List.of(), List.of(), List.of(), List.of(), temporal(), Map.of());
        }
        F5Race t = ex.race();
        List<F5Hist> pool = new ArrayList<>();
        for (VectorRaceProfile r : profileDao
                .findByFeatureVersionAndNbPartantsAndDisciplineAndRaceDateLessThanAndFinishJsonIsNotNull(
                        VectorModelsF5.FEATURE_VERSION, t.n(), f5Input.path("discipline").asText(), date)) {
            F5Hist h = parseHist(r, p);
            if (h != null) {
                pool.add(h);
            }
        }
        return VectorEngineF5.predict(t, pool, p, scales(), temporal());
    }

    private F5Hist parseHist(VectorRaceProfile r, F5Params p) {
        try {
            F5Extraction ex = VectorFeatureExtractorF5.extract(r.getCourseKey(), r.getRaceDate(), mapper.readTree(r.getInputJson()), p.covBlock());
            if (ex.race() == null) {
                return null;
            }
            Map<Integer, Integer> finish = mapper.readValue(r.getFinishJson(), new TypeReference<>() {
            });
            return new F5Hist(ex.race(), finish);
        } catch (Exception e) {
            log.warn("[F5] profil {} illisible : {}", r.getId(), e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Corpus, echelles P90 (calibration), stats
    // ------------------------------------------------------------------

    private List<F5Hist> loadCorpus(F5Params p) {
        List<F5Hist> out = new ArrayList<>();
        for (VectorRaceProfile r : profileDao.findByFeatureVersionAndFinishJsonIsNotNullOrderByRaceDateAsc(VectorModelsF5.FEATURE_VERSION)) {
            F5Hist h = parseHist(r, p);
            if (h != null) {
                out.add(h);
            }
        }
        return out;
    }

    private void invalidateScales() {
        cachedScalesCount = -1;
    }

    /** Echelles figees : calculees sur les 70 % les plus anciens du corpus F5 (jamais sur la validation). */
    F5Scales scales() {
        long count = profileDao.countByFeatureVersion(VectorModelsF5.FEATURE_VERSION);
        F5Scales s = cachedScales;
        if (s == null || count != cachedScalesCount) {
            s = computeScales(loadCorpus(F5Params.defaults()), 0.7);
            cachedScales = s;
            cachedScalesCount = count;
        }
        return s;
    }

    static F5Scales computeScales(List<F5Hist> sorted, double trainShare) {
        int cut = (int) Math.floor(sorted.size() * trainShare);
        List<F5Hist> train = sorted.subList(0, cut);
        Map<String, List<F5Hist>> groups = new HashMap<>();
        for (F5Hist h : train) {
            groups.computeIfAbsent(h.race().family() + "|" + h.race().n(), k -> new ArrayList<>()).add(h);
        }
        Map<String, List<Double>> diffs = new HashMap<>();
        for (List<F5Hist> g : groups.values()) {
            int sz = g.size();
            if (sz < 2) {
                continue;
            }
            for (int j = 0; j < Math.min(sz, 80); j++) {
                int k = (j * 7 + 3) % sz;
                if (k == j) {
                    continue;
                }
                F5Race a = g.get(j).race(), b = g.get(k).race();
                for (Blk blk : Blk.values()) {
                    if (blk == Blk.F) {
                        continue;
                    }
                    List<Double> l = diffs.computeIfAbsent(VectorEngineF5.key(a.family(), blk), x -> new ArrayList<>());
                    for (int i = 0; i < a.n(); i++) {
                        double x = a.num().get(blk)[i], y = b.num().get(blk)[i];
                        if (!Double.isNaN(x) && !Double.isNaN(y)) {
                            l.add(Math.abs(x - y));
                        }
                    }
                }
            }
        }
        Map<String, Double> sigma = new TreeMap<>();
        Map<String, String> source = new TreeMap<>();
        for (Map.Entry<String, List<Double>> e : diffs.entrySet()) {
            List<Double> l = e.getValue();
            Blk blk = Blk.valueOf(e.getKey().substring(e.getKey().indexOf('|') + 1));
            if (l.size() < 50) {
                sigma.put(e.getKey(), VectorEngineF5.defaultSigma(blk));
                source.put(e.getKey(), "DEFAUT (echantillon insuffisant : " + l.size() + ")");
                continue;
            }
            Collections.sort(l);
            double p90 = l.get((int) Math.floor(0.9 * (l.size() - 1)));
            if (!(p90 > 1e-9)) {
                sigma.put(e.getKey(), VectorEngineF5.defaultSigma(blk));
                source.put(e.getKey(), "DEFAUT (echelle nulle)");
            } else {
                sigma.put(e.getKey(), p90);
                source.put(e.getKey(), "CALIBRATION");
            }
        }
        LocalDate until = cut == 0 ? null : train.get(cut - 1).race().raceDate();
        return new F5Scales(sigma, source, cut, until);
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("featureVersion", VectorModelsF5.FEATURE_VERSION);
        out.put("f5", profileDao.countByFeatureVersion(VectorModelsF5.FEATURE_VERSION));
        out.put("f4", profileDao.countByFeatureVersion(F4));
        out.put("avecModeDepart", profileDao.countByFeatureVersionAndInputJsonContaining(VectorModelsF5.FEATURE_VERSION, "\"startMode\":\""));
        out.put("avecDistanceReference", profileDao.countByFeatureVersionAndInputJsonContaining(VectorModelsF5.FEATURE_VERSION, "\"reculStatus\":\"OK\""));
        out.put("temporel", temporal());
        return out;
    }

    // ------------------------------------------------------------------
    // Calibration (70 % les plus anciens) et backtest comparatif
    // ------------------------------------------------------------------

    private static Map<String, List<F5Hist>> index(List<F5Hist> corpus) {
        Map<String, List<F5Hist>> m = new HashMap<>();
        for (F5Hist h : corpus) {
            m.computeIfAbsent(h.race().family() + "|" + h.race().n(), k -> new ArrayList<>()).add(h);
        }
        return m;
    }

    private static <T> List<T> sample(List<T> l, int max) {
        if (l.size() <= max) {
            return l;
        }
        List<T> out = new ArrayList<>();
        double step = l.size() / (double) max;
        for (int i = 0; i < max; i++) {
            out.add(l.get((int) (i * step)));
        }
        return out;
    }

    /** Grille theta x Kmax sur la periode de calibration uniquement ; ne retient rien (les parametres sont fournis au backtest). */
    public Map<String, Object> calibrate(double trainShare, int maxTargets, F5Params base) {
        List<F5Hist> corpus = loadCorpus(base);
        F5Scales sc = computeScales(corpus, trainShare);
        int cut = (int) Math.floor(corpus.size() * trainShare);
        List<F5Hist> targets = sample(corpus.subList(0, cut), Math.max(10, maxTargets));
        Map<String, List<F5Hist>> idx = index(corpus);

        int cells = GRID_THETA.length * GRID_K.length;
        int[] predicted = new int[cells], winner = new int[cells];
        double[] hits = new double[cells];
        int usable = 0;
        for (F5Hist t : targets) {
            Truth tr = truth(t);
            if (tr == null) {
                continue;
            }
            usable++;
            List<F5Hist> pool = idx.getOrDefault(t.race().family() + "|" + t.race().n(), List.of());
            var rk = VectorEngineF5.rank(t.race(), pool, base, sc, GRID_THETA[0]);
            int c = 0;
            for (double th : GRID_THETA) {
                for (int k : GRID_K) {
                    F5Result r = VectorEngineF5.converge(t.race(), rk, base.with(th, k), Map.of());
                    if ("OK".equals(r.status())) {
                        predicted[c]++;
                        if (r.top4().contains(tr.winner)) {
                            winner[c]++;
                        }
                        hits[c] += r.top4().stream().filter(tr.real4::contains).count();
                    }
                    c++;
                }
            }
        }
        List<Map<String, Object>> grid = new ArrayList<>();
        Map<String, Object> best = null;
        int c = 0;
        for (double th : GRID_THETA) {
            for (int k : GRID_K) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("theta", th);
                row.put("kMax", k);
                row.put("predicted", predicted[c]);
                row.put("predictionRate", usable == 0 ? null : round(predicted[c] / (double) usable));
                row.put("winnerInTop4Rate", predicted[c] == 0 ? null : round(winner[c] / (double) predicted[c]));
                row.put("avgTop4Correct", predicted[c] == 0 ? null : round(hits[c] / predicted[c]));
                grid.add(row);
                // retenu : meilleur nombre moyen de chevaux corrects, avec au moins 15 % de courses predites
                if (predicted[c] > 0 && predicted[c] / (double) Math.max(1, usable) >= 0.15
                        && (best == null || (double) row.get("avgTop4Correct") > (double) best.get("avgTop4Correct"))) {
                    best = row;
                }
                c++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("trainShare", trainShare);
        out.put("corpus", corpus.size());
        out.put("calibrationRaces", cut);
        out.put("calibrationUntil", sc.calibrationUntil());
        out.put("targets", usable);
        out.put("scales", sc.sigma());
        out.put("scalesSource", sc.source());
        out.put("grid", grid);
        out.put("recommended", best);
        out.put("note", "Calibration sur la periode la plus ancienne uniquement ; figer ces parametres avant le backtest de validation.");
        return out;
    }

    private record Truth(Integer winner, Set<Integer> top3, Set<Integer> real4) {
    }

    private static Truth truth(F5Hist t) {
        Integer winner = null;
        int winners = 0;
        Set<Integer> top3 = new HashSet<>(), real4 = new HashSet<>();
        for (Map.Entry<Integer, Integer> e : t.finish().entrySet()) {
            if (e.getValue() == 1) {
                winner = e.getKey();
                winners++;
            }
            if (e.getValue() <= 3) {
                top3.add(e.getKey());
            }
            if (e.getValue() <= 4) {
                real4.add(e.getKey());
            }
        }
        return winners == 1 && real4.size() >= 4 ? new Truth(winner, top3, real4) : null;
    }

    private static final class Acc {
        int predicted, winnerIn, top3All;
        double hits, rWinner, rTop3, rHits, size;

        void add(List<Integer> sel, int n, Truth tr) {
            int k = sel.size();
            if (k == 0) {
                return;
            }
            predicted++;
            size += k;
            if (sel.contains(tr.winner)) {
                winnerIn++;
            }
            if (sel.containsAll(tr.top3)) {
                top3All++;
            }
            hits += sel.stream().filter(tr.real4::contains).count();
            rWinner += k / (double) n;
            rTop3 += k >= 3 ? (k / (double) n) * ((k - 1) / (double) (n - 1)) * ((k - 2) / (double) (n - 2)) : 0;
            rHits += k * 4.0 / n;
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("predicted", predicted);
            if (predicted > 0) {
                m.put("avgSelectionSize", round(size / predicted));
                m.put("winnerInSelectionRate", round(winnerIn / (double) predicted));
                m.put("top3AllInSelectionRate", round(top3All / (double) predicted));
                m.put("avgTop4Correct", round(hits / predicted));
                m.put("randomWinnerRate", round(rWinner / predicted));
                m.put("randomTop3AllRate", round(rTop3 / predicted));
                m.put("randomAvgTop4Correct", round(rHits / predicted));
            }
            return m;
        }
    }

    private static final class Group {
        int admissible, f5Predicted, f4Predicted, commonRaces;
        final Map<String, Acc> all = new LinkedHashMap<>(), common = new LinkedHashMap<>();

        Acc all(String k) {
            return all.computeIfAbsent(k, x -> new Acc());
        }

        Acc common(String k) {
            return common.computeIfAbsent(k, x -> new Acc());
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("admissible", admissible);
            m.put("f5Predicted", f5Predicted);
            m.put("f4Predicted", f4Predicted);
            m.put("f5PredictionRate", admissible == 0 ? null : round(f5Predicted / (double) admissible));
            Map<String, Object> a = new LinkedHashMap<>();
            all.forEach((k, v) -> a.put(k, v.json()));
            m.put("allPredicted", a);
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("races", commonRaces);
            common.forEach((k, v) -> c.put(k, v.json()));
            m.put("common", c);
            return m;
        }
    }

    /**
     * Backtest comparatif sur les memes courses et les memes arrivees : Cheval Perf, Speed Order, F4, F5, intersection F4/F5,
     * avec la reference aleatoire exacte (aucune cote). Les echelles viennent des 70 % anciens ; segment = validation (30 %)
     * ou calibration. Une abstention n'est jamais comptee comme une reussite (voir admissible / predicted).
     */
    public Map<String, Object> backtest(double trainShare, String segment, int maxTargets, F5Params p) {
        List<F5Hist> corpus = loadCorpus(p);
        F5Scales sc = computeScales(corpus, trainShare);
        int cut = (int) Math.floor(corpus.size() * trainShare);
        boolean validation = !"calibration".equalsIgnoreCase(segment);
        List<F5Hist> targets = sample(validation ? corpus.subList(cut, corpus.size()) : corpus.subList(0, cut), Math.max(10, maxTargets));
        Map<String, List<F5Hist>> idx = index(corpus);

        // F4 : meme corpus et meme moteur que son backtest (passe strictement anterieure par date), sans rien modifier
        List<HistoricalRace> f4 = loadF4Corpus();
        Map<String, Integer> f4Pos = new HashMap<>();
        for (int i = 0; i < f4.size(); i++) {
            f4Pos.put(f4.get(i).race().courseKey(), i);
        }

        Map<String, Group> groups = new TreeMap<>();
        Map<String, Integer> abstentions = new TreeMap<>();
        int unusable = 0, usable = 0;
        for (F5Hist t : targets) {
            Truth tr = truth(t);
            if (tr == null) {
                unusable++;
                continue;
            }
            usable++;
            F5Race race = t.race();
            List<F5Hist> pool = idx.getOrDefault(race.family() + "|" + race.n(), List.of());
            F5Result r5 = VectorEngineF5.predict(race, pool, p, sc, Map.of());
            List<Integer> pick5 = "OK".equals(r5.status()) ? r5.top4() : null;
            if (pick5 == null) {
                abstentions.merge(r5.status() + " : " + (r5.reason() == null ? "" : r5.reason().replaceAll("\\d+", "n")), 1, Integer::sum);
            }
            List<Integer> pick4 = null;
            Integer pos = f4Pos.get(race.courseKey());
            if (pos != null) {
                HistoricalRace target = f4.get(pos);
                PredictionResult pr = VectorEngine.predict(target.race(), f4.subList(0, firstIndexOnOrAfter(f4, race.raceDate())));
                if (pr.eligible() && pr.ranking().size() >= 4) {
                    pick4 = pr.ranking().stream().limit(4).map(VectorModels.HorsePrediction::numPmu).toList();
                }
            }
            List<Integer> cp = Arrays.stream(race.nums()).limit(4).boxed().toList();
            List<Integer> speed = race.speedTop().size() == 4 ? race.speedTop() : null;
            List<Integer> inter = pick4 != null && pick5 != null ? pick4.stream().filter(pick5::contains).toList() : null;

            List<String> keys = new ArrayList<>(List.of("ALL", "family:" + race.family(), "n:" + race.n()));
            if (race.family() == Family.TROT_ATTELE) {
                keys.add("start:" + (race.startMode() == null ? "INCONNU" : race.startMode()));
            }
            for (String k : keys) {
                Group g = groups.computeIfAbsent(k, x -> new Group());
                g.admissible++;
                g.all("chevalPerf").add(cp, race.n(), tr);
                if (speed != null) {
                    g.all("speedOrder").add(speed, race.n(), tr);
                }
                if (pick4 != null) {
                    g.f4Predicted++;
                    g.all("f4").add(pick4, race.n(), tr);
                }
                if (pick5 != null) {
                    g.f5Predicted++;
                    g.all("f5").add(pick5, race.n(), tr);
                }
                if (pick4 != null && pick5 != null && speed != null) {
                    g.commonRaces++;
                    g.common("chevalPerf").add(cp, race.n(), tr);
                    g.common("speedOrder").add(speed, race.n(), tr);
                    g.common("f4").add(pick4, race.n(), tr);
                    g.common("f5").add(pick5, race.n(), tr);
                    g.common("intersectionF4F5").add(inter, race.n(), tr);
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("featureVersion", VectorModelsF5.FEATURE_VERSION);
        out.put("segment", validation ? "validation" : "calibration");
        out.put("trainShare", trainShare);
        out.put("corpusF5", corpus.size());
        out.put("calibrationRaces", cut);
        out.put("calibrationUntil", sc.calibrationUntil());
        out.put("params", Map.of("theta", p.theta(), "kMax", p.kMax(), "kMin", p.kMin(), "covBlock", p.covBlock(),
                "covGlobal", p.covGlobal(), "epsilon", p.epsilon(), "startMode", p.startMode().name()));
        out.put("targetsSampled", targets.size());
        out.put("usableTargets", usable);
        out.put("unusableTargets", unusable);
        out.put("abstentions", abstentions);
        Map<String, Object> g = new LinkedHashMap<>();
        groups.forEach((k, v) -> g.put(k, v.json()));
        out.put("groups", g);
        out.put("note", "Courses a plus d'un cheval hors statistique : absentes du corpus (non mesurables ici). "
                + "Reference aleatoire exacte ; abstention = non predite, jamais reussie ; comparer sur 'common'. "
                + "Cote jamais utilisee. Mode de depart '" + p.startMode() + "'."
                + (validation ? "" : " ATTENTION : segment de calibration (en echantillon)."));
        return out;
    }

    /** Corpus F4 sans modification de F4 : meme deduplication (T5 > T15 > HIST) que VectorService. */
    private List<HistoricalRace> loadF4Corpus() {
        Map<String, VectorRaceProfile> best = new HashMap<>();
        for (VectorRaceProfile r : profileDao.findByFeatureVersionAndFinishJsonIsNotNullOrderByRaceDateAsc(F4)) {
            best.merge(r.getCourseKey(), r, (a, b) -> prio(b.getPhase()) > prio(a.getPhase()) ? b : a);
        }
        List<VectorRaceProfile> rows = new ArrayList<>(best.values());
        rows.sort(Comparator.comparing(VectorRaceProfile::getRaceDate));
        List<HistoricalRace> out = new ArrayList<>();
        for (VectorRaceProfile r : rows) {
            try {
                VectorModels.Extraction ex = VectorFeatureExtractor.extract(r.getCourseKey(), r.getRaceDate(), mapper.readTree(r.getInputJson()));
                if (ex.race() != null) {
                    out.add(new HistoricalRace(ex.race(), mapper.readValue(r.getFinishJson(), new TypeReference<Map<Integer, Integer>>() {
                    })));
                }
            } catch (Exception e) {
                log.warn("[F5] profil F4 {} illisible : {}", r.getId(), e.getMessage());
            }
        }
        return out;
    }

    private static int prio(String phase) {
        return switch (phase) {
            case "T5" -> 3;
            case "T15" -> 2;
            default -> 1;
        };
    }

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

    private static double round(double x) {
        return Math.round(x * 10000.0) / 10000.0;
    }
}
