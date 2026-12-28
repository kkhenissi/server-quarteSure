package com.fdc.quartesure.quartesurebackend.serviceImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAnalysis;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;

import com.fdc.quartesure.quartesurebackend.dao.TrackingAnalysisDao;
import com.fdc.quartesure.quartesurebackend.dao.TrackingRaceResultDao;

import com.fdc.quartesure.quartesurebackend.service.DashboardAnalyticsService;
import com.fdc.quartesure.quartesurebackend.service.TrackingConstants;

import com.fdc.quartesure.quartesurebackend.wrapper.DashboardAnalyticsWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.EnginePerformanceWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.RacePredictionWrapper;

import com.fdc.quartesure.quartesurebackend.POJO.TrackingAlert;
import com.fdc.quartesure.quartesurebackend.dao.TrackingAlertDao;
import com.fdc.quartesure.quartesurebackend.service.TrackingAlertEvaluationService;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingAlertEvaluationWrapper;
import com.fdc.quartesure.quartesurebackend.wrapper.TrackingPerformanceWrapper;
import java.math.BigDecimal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.ZoneId;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardAnalyticsServiceImpl
        implements DashboardAnalyticsService {

    private static final int TOP_SIZE = 5;

    private static final int SUCCESS_THRESHOLD = 3;

    private static final int HISTORY_LIMIT = 50;

    private static final ZoneId RACE_ZONE =
            ZoneId.of("Europe/Paris");

    /** Doit rester egal a tocard.speedTopN du front (tracking.models.ts). */
    private static final int TOCARD_SPEED_TOP_N = 4;
    /** Cote strictement superieure a 25 ; doit rester egal a tocard.minOdds du front. */
    private static final double TOCARD_MIN_ODDS = 25;
    /** Rang Speed Order + rang Prediction <= 3 ; doit rester egal a tocard.maxRankSum du front. */
    private static final int TOCARD_MAX_RANK_SUM = 0;
    /** Rang Prediction maximum exige (<=) ; doit rester egal a tocard.predictionRank du front. */
    private static final int TOCARD_PREDICTION_RANK = 5;
    /** Rang vectoriel maximum exige (<=) ; doit rester egal a tocard.vectorRank du front. */
    private static final int TOCARD_VECTOR_RANK = 4;
    /** Fiabilite statistique exigee (cumulative) : taux Top 4 du cheval, similarite moyenne, nombre de courses similaires. */
    private static final double TOCARD_MIN_TOP4_RATE = 0.45;
    private static final double TOCARD_MIN_AVG_SIMILARITY = 0.60;
    private static final int TOCARD_MIN_SIMILAR_RACES = 50;
    /** Rang Jockey maximum exige (<=, 0 = desactive) ; doit rester egal a tocard.jockeyTopN du front. */
    private static final int TOCARD_JOCKEY_TOP_N = 0;
    /** z-score jockey BRUT sans nettoyage minimum exige (>=) ; doit rester egal a tocard.jockeyMinZ du front. */
    private static final double TOCARD_JOCKEY_MIN_Z = 0.0;

    private final TrackingAnalysisDao trackingAnalysisDao;

    private final TrackingRaceResultDao trackingRaceResultDao;

    private final ObjectMapper objectMapper;

    private final TrackingAlertDao trackingAlertDao;

    /** Alertes « tocard » (Vector Intelligence), independantes du pipeline Tracking. */
    private final com.fdc.quartesure.quartesurebackend.dao.VectorTocardAlertDao vectorTocardAlertDao;

    private final TrackingAlertEvaluationService
            trackingAlertEvaluationService;

    @Override
    @Transactional(readOnly = true)
    public DashboardAnalyticsWrapper getAnalytics(int days) {

        validatePeriod(days);

        LocalDate endDate = LocalDate.now(RACE_ZONE);

        LocalDate startDate =
                endDate.minusDays(days - 1L);

        List<TrackingAnalysis> analyses =
                trackingAnalysisDao
                        .findByRaceDateBetweenAndConfigVersionOrderByAnalysedAtDesc(
                                startDate,
                                endDate,
                                TrackingConstants.CONFIG_VERSION
                        );

        List<TrackingRaceResult> officialResults =
                trackingRaceResultDao
                        .findByRaceDateBetweenAndResultStatus(
                                startDate,
                                endDate,
                                "OFFICIAL"
                        );

        Map<String, TrackingRaceResult> resultsByCourse =
                new HashMap<>();

        for (TrackingRaceResult result : officialResults) {

            resultsByCourse.put(
                    result.getCourseKey(),
                    result
            );
        }

        EnginePerformanceWrapper predictionEngine =
                new EnginePerformanceWrapper(
                        "Prediction Tracking",
                        "#2563eb",
                        0,
                        0
                );

        EnginePerformanceWrapper speedOnlyEngine =
                new EnginePerformanceWrapper(
                        "Speed Order Only",
                        "#8b5cf6",
                        0,
                        0
                );

        EnginePerformanceWrapper speedOrderEngine =
                new EnginePerformanceWrapper(
                        "Speed Order Tracking",
                        "#06b6d4",
                        0,
                        0
                );

        EnginePerformanceWrapper chevalPerfEngine =
                new EnginePerformanceWrapper(
                        "Cheval Perf Tracking",
                        "#f59e0b",
                        0,
                        0
                );

        List<RacePredictionWrapper> history =
                new ArrayList<>();

        Set<String> processedCourses =
                new HashSet<>();

        for (TrackingAnalysis analysis : analyses) {

            // T-15 uniquement pour comparer les moteurs.
            if (!"T15".equals(analysis.getPhase())) {
                continue;
            }

            TrackingRaceResult result =
                    resultsByCourse.get(
                            analysis.getCourseKey()
                    );

            // Exclusion des courses non officielles.
            if (result == null) {
                continue;
            }

            // Protection supplémentaire contre les doublons.
            if (!processedCourses.add(
                    analysis.getCourseKey()
            )) {
                continue;
            }

            try {

                JsonNode analysisJson =
                        objectMapper.readTree(
                                analysis.getAnalysisJson()
                        );

                JsonNode arrivalJson =
                        objectMapper.readTree(
                                result.getArrivalJson()
                        );

                List<Integer> arrival =
                        extractTopArrival(arrivalJson);

                if (arrival.size() < TOP_SIZE) {
                    continue;
                }

                List<Integer> prediction =
                        extractTopFive(
                                analysisJson.path(
                                        "predictionOrderOnly"
                                )
                        );

                List<Integer> speedOnly =
                        extractTopFive(
                                analysisJson.path(
                                        "speedOrderOnly"
                                )
                        );

                List<Integer> speedOrder =
                        extractTopFive(
                                analysisJson.path(
                                        "speedOrder"
                                )
                        );

                List<Integer> chevalPerf =
                        extractChevalPerf(
                                analysisJson.path("horses")
                        );

                evaluateEngine(
                        predictionEngine,
                        prediction,
                        arrival
                );

                evaluateEngine(
                        speedOnlyEngine,
                        speedOnly,
                        arrival
                );

                evaluateEngine(
                        speedOrderEngine,
                        speedOrder,
                        arrival
                );

                evaluateEngine(
                        chevalPerfEngine,
                        chevalPerf,
                        arrival
                );

                if (history.size() < HISTORY_LIMIT
                        && prediction.size() == TOP_SIZE) {

                    Map<Integer, BigDecimal> odds =
                            extractOdds(analysisJson.path("horses"));

                    history.add(new RacePredictionWrapper(
                            analysis.getReunion() + analysis.getCourse(),
                            analysis.getRaceDate().toString(),
                            prediction,
                            arrival,
                            odds
                    ));
                }

            } catch (Exception e) {

                log.warn(
                        "[DASHBOARD-ANALYTICS] Analyse ignorée {} : {}",
                        analysis.getCourseKey(),
                        e.getMessage()
                );
            }
        }

        DashboardAnalyticsWrapper response =
                new DashboardAnalyticsWrapper();

        response.setEngines(
                List.of(
                        predictionEngine,
                        speedOnlyEngine,
                        speedOrderEngine,
                        chevalPerfEngine
                )
        );

        response.setHistory(history);

        response.setTracking(
                calculateTrackingPerformance(
                        startDate,
                        endDate,
                        resultsByCourse
                )
        );

        log.info(
                "[DASHBOARD-ANALYTICS] Période={} jours, "
                        + "analyses={}, résultats officiels={}",
                days,
                analyses.size(),
                officialResults.size()
        );

        return response;
    }

    private void validatePeriod(int days) {

        if (days != 7 && days != 30 && days != 90) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Les périodes autorisées sont 7, 30 et 90 jours"
            );
        }
    }

    private List<Integer> extractTopFive(JsonNode ranking) {

        Set<Integer> numbers =
                new LinkedHashSet<>();

        if (!ranking.isArray()) {
            return new ArrayList<>();
        }

        for (JsonNode horse : ranking) {

            if (horse.isIntegralNumber()
                    && horse.canConvertToInt()
                    && horse.asInt() > 0) {

                numbers.add(horse.asInt());
            }

            if (numbers.size() == TOP_SIZE) {
                break;
            }
        }

        return new ArrayList<>(numbers);
    }

    private List<Integer> extractTopArrival(JsonNode arrival) {

        Set<Integer> numbers =
                new LinkedHashSet<>();

        if (!arrival.isArray()) {
            return new ArrayList<>();
        }

        for (JsonNode rank : arrival) {

            if (!rank.isArray() || rank.isEmpty()) {
                return new ArrayList<>();
            }

            for (JsonNode horse : rank) {

                if (!horse.isIntegralNumber()
                        || !horse.canConvertToInt()
                        || horse.asInt() <= 0) {

                    return new ArrayList<>();
                }

                if (!numbers.add(horse.asInt())) {
                    return new ArrayList<>();
                }
            }

            // Conservation des éventuels ex aequo
            // à la limite du Top 5.
            if (numbers.size() >= TOP_SIZE) {
                break;
            }
        }

        return new ArrayList<>(numbers);
    }

    private List<Integer> extractChevalPerf(JsonNode horses) {

        if (!horses.isArray()) {
            return new ArrayList<>();
        }

        List<JsonNode> rankedHorses =
                new ArrayList<>();

        for (JsonNode horse : horses) {

            JsonNode rank =
                    horse.path("ranks")
                            .path("chevalPerf");

            JsonNode number =
                    horse.path("numPmu");

            if (rank.isIntegralNumber()
                    && rank.canConvertToInt()
                    && rank.asInt() > 0
                    && number.isIntegralNumber()
                    && number.canConvertToInt()
                    && number.asInt() > 0) {

                rankedHorses.add(horse);
            }
        }

        rankedHorses.sort(
                Comparator
                        .comparingInt(
                                (JsonNode horse) ->
                                        horse.path("ranks")
                                                .path("chevalPerf")
                                                .asInt()
                        )
                        .thenComparingInt(
                                horse ->
                                        horse.path("numPmu")
                                                .asInt()
                        )
        );

        Set<Integer> numbers =
                new LinkedHashSet<>();

        for (JsonNode horse : rankedHorses) {

            numbers.add(
                    horse.path("numPmu").asInt()
            );

            if (numbers.size() == TOP_SIZE) {
                break;
            }
        }

        return new ArrayList<>(numbers);
    }

    private void evaluateEngine(
            EnginePerformanceWrapper engine,
            List<Integer> prediction,
            List<Integer> arrival
    ) {

        // Un classement incomplet n'est pas
        // considéré comme un échec.
        if (prediction.size() != TOP_SIZE
                || arrival.size() < TOP_SIZE) {

            return;
        }

        int common = countCommonHorses(
                prediction,
                arrival
        );

        engine.setRaces(
                engine.getRaces() + 1
        );

        if (common >= SUCCESS_THRESHOLD) {

            engine.setSuccesses(
                    engine.getSuccesses() + 1
            );
        }
    }

    private int countCommonHorses(
            List<Integer> prediction,
            List<Integer> arrival
    ) {

        Set<Integer> common =
                new HashSet<>(prediction);

        common.retainAll(
                new HashSet<>(arrival)
        );

        return common.size();
    }

    private List<TrackingPerformanceWrapper> calculateTrackingPerformance(
            LocalDate startDate,
            LocalDate endDate,
            Map<String, TrackingRaceResult> resultsByCourse
    ) {

        TrackingPerformanceWrapper candidate =
                new TrackingPerformanceWrapper(
                        "Candidate - T15", "#2563eb", 0, 0
                );

        TrackingPerformanceWrapper surprise =
                new TrackingPerformanceWrapper(
                        "Surprise - T15", "#f59e0b", 0, 0
                );

        TrackingPerformanceWrapper open =
                new TrackingPerformanceWrapper(
                        "Open - T15", "#8b5cf6", 0, 0
                );

        TrackingPerformanceWrapper dutching =
                new TrackingPerformanceWrapper(
                        "Dutching - T5", "#10b981", 0, 0
                );

        Map<String, TrackingPerformanceWrapper> performanceByType =
                Map.of(
                        "CANDIDATE", candidate,
                        "SURPRISE", surprise,
                        "OPEN", open,
                        "DUTCHING", dutching
                );

        List<TrackingAlert> alerts =
                trackingAlertDao.findAlertsByPeriod(
                        startDate,
                        endDate
                );

        Set<String> processedAlerts = new HashSet<>();

        for (TrackingAlert alert : alerts) {

            TrackingAnalysis analysis = alert.getAnalysis();

            if (analysis == null) {
                continue;
            }

            // Configuration commune à tous les utilisateurs.
            if (!TrackingConstants.CONFIG_VERSION.equals(
                    analysis.getConfigVersion()
            )) {
                continue;
            }

            String alertType = alert.getAlertType();

            TrackingPerformanceWrapper performance =
                    performanceByType.get(alertType);

            if (performance == null) {
                continue;
            }

            // Vérification de la phase de déclenchement.
            String expectedPhase =
                    "DUTCHING".equals(alertType)
                            ? "T5"
                            : "T15";

            if (!expectedPhase.equals(analysis.getPhase())) {
                continue;
            }

            // Protection supplémentaire contre les doublons.
            if (!processedAlerts.add(alert.getAlertKey())) {
                continue;
            }

            TrackingRaceResult result =
                    resultsByCourse.get(analysis.getCourseKey());

            if (result == null) {
                continue;
            }

            TrackingAlertEvaluationWrapper evaluation =
                    trackingAlertEvaluationService.evaluate(
                            alert,
                            result
                    );

            // Exclusion des alertes non évaluables
            // et des paris intégralement remboursés.
            if (!evaluation.isEvaluated()
                    || evaluation.isRefunded()) {
                continue;
            }

            performance.setTotal(
                    performance.getTotal() + 1
            );

            if (evaluation.isSuccess()) {

                performance.setSuccesses(
                        performance.getSuccesses() + 1
                );
            }

            log.info(
                    "[DASHBOARD-TRACKING] Course={}, "
                            + "type={}, success={}, "
                            + "stake={}, payout={}, profit={}",
                    analysis.getCourseKey(),
                    alertType,
                    evaluation.isSuccess(),
                    evaluation.getStake(),
                    evaluation.getPayout(),
                    evaluation.getProfit()
            );
        }

        // Alertes tocard : reussite = cheval dans les 4 premiers ; seules les alertes dont l'arrivee est connue comptent.
        TrackingPerformanceWrapper tocard =
                new TrackingPerformanceWrapper(
                        "Tocard - T20", "#ec4899", 0, 0
                );

        // Une erreur sur les alertes tocard (table absente, colonne manquante) ne doit jamais casser le dashboard.
        try {
        for (com.fdc.quartesure.quartesurebackend.POJO.VectorTocardAlert t
                : vectorTocardAlertDao.findByRaceDateBetween(startDate, endDate)) {

            if (t.getHit() == null) {
                continue;
            }

            // Regle reelle de l alerte tocard (les alertes de test sans filtre et les anciens seuils sont ecartes)
            if (t.getOdds() == null || t.getOdds() <= TOCARD_MIN_ODDS) {
                continue;
            }

            if (TOCARD_SPEED_TOP_N > 0 && (t.getSpeedRank() == null || t.getSpeedRank() > TOCARD_SPEED_TOP_N)) {
                continue;
            }

            if (t.getProbTop4() == null || t.getProbTop4() < TOCARD_MIN_TOP4_RATE
                    || t.getAverageSimilarity() == null || t.getAverageSimilarity() < TOCARD_MIN_AVG_SIMILARITY
                    || t.getSimilarRaces() == null || t.getSimilarRaces() < TOCARD_MIN_SIMILAR_RACES) {
                continue;
            }

            if (TOCARD_MAX_RANK_SUM > 0 && t.getSpeedRank() != null
                    && (t.getPredictionRank() == null || t.getSpeedRank() + t.getPredictionRank() > TOCARD_MAX_RANK_SUM)) {
                continue;
            }
            if (TOCARD_JOCKEY_TOP_N > 0 && (t.getJockeyRank() == null || t.getJockeyRank() > TOCARD_JOCKEY_TOP_N)) {
                continue;
            }

            if (t.getJockeyZ() == null || t.getJockeyZ() < TOCARD_JOCKEY_MIN_Z) {
                continue;
            }

            if (t.getVectorRank() == null || t.getVectorRank() > TOCARD_VECTOR_RANK) {
                continue;
            }

            if (t.getPredictionRank() == null || t.getPredictionRank() > TOCARD_PREDICTION_RANK) {
                continue;
            }


            tocard.setTotal(tocard.getTotal() + 1);

            if (Boolean.TRUE.equals(t.getHit())) {
                tocard.setSuccesses(tocard.getSuccesses() + 1);
            }
        }
        } catch (Exception e) {
            log.warn("[DASHBOARD-TRACKING] Alertes tocard ignorees : {}", e.getMessage());
            tocard.setTotal(0);
            tocard.setSuccesses(0);
        }

        return List.of(
                candidate,
                surprise,
                open,
                dutching,
                tocard
        );
    }

    private Map<Integer, BigDecimal> extractOdds(JsonNode horses) {

        Map<Integer, BigDecimal> odds = new LinkedHashMap<>();

        if (horses == null || !horses.isArray()) {
            return odds;
        }

        for (JsonNode horse : horses) {

            JsonNode numberNode = horse.path("numPmu");
            JsonNode oddsNode = horse.path("cote");

            if (!numberNode.isIntegralNumber()
                    || !numberNode.canConvertToInt()
                    || numberNode.asInt() <= 0
                    || !oddsNode.isNumber()) {
                continue;
            }

            BigDecimal cote = oddsNode.decimalValue();

            if (cote.signum() <= 0) {
                continue;
            }

            odds.putIfAbsent(numberNode.asInt(), cote);
        }

        return odds;
    }
}