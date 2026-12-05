package com.fdc.quartesure.quartesurebackend.serviceImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fdc.quartesure.quartesurebackend.POJO.TrackingRaceResult;
import com.fdc.quartesure.quartesurebackend.client.TrackingPmuClient;
import com.fdc.quartesure.quartesurebackend.dao.TrackingRaceResultDao;
import com.fdc.quartesure.quartesurebackend.service.TrackingRaceResultService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingRaceResultServiceImpl
        implements TrackingRaceResultService {

    private static final String PENDING = "PENDING";
    private static final String PROVISIONAL = "PROVISIONAL";
    private static final String OFFICIAL = "OFFICIAL";

    private static final int BATCH_SIZE = 30;

    private static final Pattern COURSE_KEY_PATTERN =
            Pattern.compile(
                    "^(\\d{8})-(R[1-9]\\d*)(C[1-9]\\d*)$"
            );

    private static final DateTimeFormatter PMU_DATE_FORMAT =
            DateTimeFormatter.ofPattern("ddMMyyyy");

    private final TrackingRaceResultDao trackingRaceResultDao;

    private final TrackingPmuClient trackingPmuClient;

    private final TrackingRaceResultWriter trackingRaceResultWriter;

    @Override
    public void refreshPendingResults() {

        long maxDepartMs = System.currentTimeMillis()
                - TimeUnit.MINUTES.toMillis(4);

        List<TrackingRaceResult> results =
                trackingRaceResultDao.findResultsToRefresh(
                        maxDepartMs,
                        PageRequest.of(0, BATCH_SIZE)
                );

        if (results.isEmpty()) {
            return;
        }

        log.info(
                "[TRACKING-RESULT] {} courses à vérifier",
                results.size()
        );

        Map<String, JsonNode> reunionCache =
                new HashMap<>();

        for (TrackingRaceResult result : results) {

            try {

                refreshResult(result, reunionCache);

            } catch (Exception e) {

                log.warn(
                        "[TRACKING-RESULT] Échec pour {} : {}",
                        result.getCourseKey(),
                        e.getMessage()
                );

            } finally {

                try {

                    trackingRaceResultWriter.saveResult(result);

                } catch (Exception e) {

                    log.error(
                            "[TRACKING-RESULT] Échec de persistance pour {}",
                            result.getCourseKey(),
                            e
                    );
                }
            }
        }
    }

    private void refreshResult(
            TrackingRaceResult result,
            Map<String, JsonNode> reunionCache
    ) throws Exception {

        Matcher matcher = COURSE_KEY_PATTERN.matcher(
                result.getCourseKey()
        );

        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "CourseKey invalide"
            );
        }

        String date = matcher.group(1);
        String reunion = matcher.group(2);
        String course = matcher.group(3);

        if (!date.equals(
                result.getRaceDate().format(PMU_DATE_FORMAT)
        )) {
            throw new IllegalArgumentException(
                    "Date de course incohérente"
            );
        }

        int numOrdre = Integer.parseInt(
                course.substring(1)
        );

        if (!OFFICIAL.equals(result.getResultStatus())) {

            String reunionKey = date + "-" + reunion;

            JsonNode reunionJson =
                    reunionCache.get(reunionKey);

            if (reunionJson == null) {

                reunionJson = trackingPmuClient.getReunion(
                        date,
                        reunion
                );

                reunionCache.put(
                        reunionKey,
                        reunionJson
                );
            }

            JsonNode courseJson = findCourse(
                    reunionJson,
                    numOrdre
            );

            if (courseJson == null) {
                return;
            }

            JsonNode arrival =
                    courseJson.path("ordreArrivee");

            String pmuStatus =
                    courseJson.path("statut").asText("");

            boolean definitive =
                    courseJson.path("arriveeDefinitive")
                            .asBoolean(false);

            if (!isValidArrival(arrival)) {
                return;
            }

            result.setArrivalJson(arrival.toString());

            if (definitive
                    && "ARRIVEE_DEFINITIVE_COMPLETE"
                    .equals(pmuStatus)) {

                result.setResultStatus(OFFICIAL);

                log.info(
                        "[TRACKING-RESULT] Arrivée officielle {} : {}",
                        result.getCourseKey(),
                        arrival
                );

            } else {

                result.setResultStatus(PROVISIONAL);
            }
        }

        if (OFFICIAL.equals(result.getResultStatus())
                && result.getReportsJson() == null) {

            refreshReports(
                    result,
                    date,
                    reunion,
                    course
            );
        }
    }

    private JsonNode findCourse(
            JsonNode reunionJson,
            int numOrdre
    ) {

        JsonNode courses = reunionJson.path("courses");

        if (!courses.isArray()) {
            return null;
        }

        for (JsonNode course : courses) {

            if (course.path("numOrdre").asInt(-1)
                    == numOrdre) {

                return course;
            }
        }

        return null;
    }

    private boolean isValidArrival(JsonNode arrival) {

        if (!arrival.isArray() || arrival.isEmpty()) {
            return false;
        }

        for (JsonNode rank : arrival) {

            if (!rank.isArray() || rank.isEmpty()) {
                return false;
            }

            for (JsonNode horse : rank) {

                if (!horse.isIntegralNumber()
                        || !horse.canConvertToInt()
                        || horse.asInt() <= 0) {

                    return false;
                }
            }
        }

        return true;
    }

    private void refreshReports(
            TrackingRaceResult result,
            String date,
            String reunion,
            String course
    ) {

        try {

            JsonNode reports =
                    trackingPmuClient.getRapportsDefinitifs(
                            date,
                            reunion,
                            course
                    );

            if (!isValidReports(reports)) {

                log.debug(
                        "[TRACKING-RESULT] Rapports incomplets pour {}",
                        result.getCourseKey()
                );

                return;
            }

            result.setReportsJson(reports.toString());

            log.info(
                    "[TRACKING-RESULT] Rapports définitifs enregistrés pour {}",
                    result.getCourseKey()
            );

        } catch (Exception e) {

            log.debug(
                    "[TRACKING-RESULT] Rapports indisponibles {} : {}",
                    result.getCourseKey(),
                    e.getMessage()
            );
        }
    }

    private boolean isValidReports(JsonNode reports) {

        if (reports == null
                || !reports.isArray()
                || reports.isEmpty()) {

            return false;
        }

        boolean hasValidReport = false;

        for (JsonNode bet : reports) {

            if (!bet.isObject()) {
                return false;
            }

            String typePari =
                    bet.path("typePari").asText("");

            if (typePari.isBlank()) {
                return false;
            }

            // Un pari remboursé est un résultat valide.
            if (bet.path("rembourse").asBoolean(false)) {

                hasValidReport = true;
                continue;
            }

            JsonNode rapports = bet.path("rapports");

            if (!rapports.isArray() || rapports.isEmpty()) {
                continue;
            }

            for (JsonNode rapport : rapports) {

                JsonNode combinaison =
                        rapport.path("combinaison");

                JsonNode dividende =
                        rapport.path("dividendePourUnEuro");

                if (!combinaison.isArray()
                        || combinaison.isEmpty()) {

                    continue;
                }

                if (!dividende.isIntegralNumber()
                        || dividende.asLong() < 0) {

                    continue;
                }

                hasValidReport = true;
            }
        }

        return hasValidReport;
    }
}