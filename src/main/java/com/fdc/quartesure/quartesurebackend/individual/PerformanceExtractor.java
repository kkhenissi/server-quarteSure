package com.fdc.quartesure.quartesurebackend.individual;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Component
public class PerformanceExtractor {
    private final BigDecimal tolerance;

    PerformanceExtractor() {
        this(new BigDecimal("0.05"));
    }

    @Autowired
    public PerformanceExtractor(@Value("${individual.speed-relative-tolerance:0.05}") BigDecimal tolerance) {
        if (tolerance.signum() < 0) throw new IllegalArgumentException("Negative speed tolerance");
        this.tolerance = tolerance;
    }

    private final ObjectReader reader = new ObjectMapper().reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    public List<ChevalPerformance> extract(String id, String json) {
        JsonNode races;
        try {
            races = reader.readTree(json).path("runner").path("racesRun");
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON", e);
        }
        if (!races.isArray()) throw new IllegalArgumentException("Missing runner.racesRun array");
        Map<String, List<ChevalPerformance>> result = new LinkedHashMap<>();
        for (var race : races) {
            var p = parse(id, race);
            result.computeIfAbsent(p.getCourseId(), key -> new ArrayList<>()).add(p);
        }
        return result.values().stream().map(PerformanceDuplicates::resolve).toList();
    }

    private ChevalPerformance parse(String id, JsonNode r) {
        JsonNode a = r.path("raceRunParticipant");
        String code = text(r, "racecourseCode");
        Integer number = integer(r, "raceNumber");
        String date = text(r, "raceDate");
        if (!a.isObject() || code == null || number == null || number <= 0 || date == null)
            throw new IllegalArgumentException("Incomplete race key or raceRunParticipant");
        var p = new ChevalPerformance();
        p.setChevalId(id);
        p.setRaceDate(date(date));
        p.setRacecourseCode(code);
        p.setRaceNumber(number);
        p.setCourseId(p.getRaceDate() + ":" + code + ":" + number);
        var sg = odds(a.path("lastOdds"), "SG");
        var esg = odds(a.path("lastOdds"), "ESG");
        p.setRacecourse(text(r, "racecourse"));
        p.setRaceName(text(r, "raceName"));
        p.setDiscipline(text(r, "discipline"));
        p.setRaceCategory(text(r, "raceCategory"));
        p.setRaceType(text(r, "raceType"));
        p.setFullConditions(text(r, "fullConditions"));
        p.setTurn(text(r, "turn"));
        p.setRacetime(text(r, "racetime"));
        p.setTrackLabel(text(r.path("trackCondition"), "label"));
        p.setStartingCode(text(r.path("startingMode"), "code"));
        p.setHorseName(text(a, "horseName"));
        p.setArrivalStatus(text(a.path("place"), "arrivalStatus"));
        p.setTimeRecord(text(a, "timeRecord"));
        p.setMileageReduction(text(a, "mileageReduction"));
        p.setDistanceFromPrevious(text(a, "distanceFromPrevious"));
        p.setShoes(text(a, "shoes"));
        p.setBlinker(text(a, "blinker"));
        p.setRiderName(text(a, "riderName"));
        p.setTrainerName(text(a, "trainerName"));
        p.setTrainerOpinion(text(a, "trainerOpinion"));
        p.setDistance(integer(r, "distance"));
        p.setRunnersCount(integer(r, "runnersCount"));
        p.setRunnerNumber(integer(a, "runnerNumber"));
        p.setRunnerRank(integer(a.path("place"), "runnerRank"));
        p.setDistanceCovered(integer(a, "distanceCovered"));
        p.setRailPosition(integer(a, "railPosition"));
        p.setEarningsTotalPool(decimal(r, "earningsTotalPool"));
        p.setTrackMeasure(decimal(r.path("trackCondition"), "measure"));
        p.setRunnerCalculatedWeight(decimal(a, "runnerCalculatedWeight"));
        p.setWeightFromConditions(decimal(a, "weightFromConditions"));
        p.setHandicapValue(decimal(a, "handicapValue"));
        p.setSgLastOdd(decimal(sg, "lastOdd"));
        p.setSgLastReferenceOdd(decimal(sg, "lastReferenceOdd"));
        p.setEsgLastOdd(decimal(esg, "lastOdd"));
        p.setEsgLastReferenceOdd(decimal(esg, "lastReferenceOdd"));
        p.setTrackNormalized(PerformanceNormalizer.label(p.getTrackLabel()));
        p.setGapLengths(PerformanceNormalizer.lengths(p.getDistanceFromPrevious()));
        var start = StartingModeNormalizer.normalize(p.getStartingCode(), p.getFullConditions());
        p.setStartingMode(start.mode());
        p.setStartingSource(start.source());
        p.setStartingContradiction(start.contradiction());
        PerformanceNormalizer.normalizeTiming(p, tolerance);
        return p;
    }

    private static LocalDate date(String value) {
        if (value.matches("\\d{10}|\\d{13}")) {
            long epoch = Long.parseLong(value);
            return (value.length() == 10 ? Instant.ofEpochSecond(epoch) : Instant.ofEpochMilli(epoch))
                    .atZone(ZoneId.of("Europe/Paris")).toLocalDate();
        }
        if (value.matches("\\d{8}")) return LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE);
        if (value.contains("T")) return LocalDate.parse(value, DateTimeFormatter.ISO_DATE_TIME);
        return LocalDate.parse(value);
    }

    private static JsonNode odds(JsonNode odds, String code) {
        if (odds.has(code)) return odds.path(code);
        for (var odd : odds) {
            for (String key : List.of("betShortCode", "betType", "type", "code", "betTypeCode")) {
                if (code.equals(text(odd, key)) || code.equals(text(odd.path(key), "code"))) return odd;
            }
        }
        return com.fasterxml.jackson.databind.node.MissingNode.getInstance();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNull() || value.isMissingNode()) return null;
        String s = value.isContainerNode() ? value.toString() : value.asText().strip();
        return s.isBlank() ? null : s;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.path(field);
        // DecimalNode.asText() can render 60.0 as 6E+1. Keep numeric tokens numeric.
        if (value.isNumber()) return value.decimalValue();
        if (!value.isTextual()) return null;
        try {
            return new BigDecimal(value.textValue().strip().replace(',', '.'));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static Integer integer(JsonNode node, String field) {
        BigDecimal value = decimal(node, field);
        try {
            return value == null ? null : value.intValueExact();
        } catch (ArithmeticException invalid) {
            return null;
        }
    }
}
