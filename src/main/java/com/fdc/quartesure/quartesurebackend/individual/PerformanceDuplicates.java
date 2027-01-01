package com.fdc.quartesure.quartesurebackend.individual;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;

final class PerformanceDuplicates {
    // Only observed fields count. Derived indicators must not inflate completeness.
    private static final Map<String, Function<ChevalPerformance, Object>> FIELDS = Map.ofEntries(
            Map.entry("racecourse", ChevalPerformance::getRacecourse),
            Map.entry("raceName", ChevalPerformance::getRaceName),
            Map.entry("discipline", ChevalPerformance::getDiscipline),
            Map.entry("raceCategory", ChevalPerformance::getRaceCategory),
            Map.entry("raceType", ChevalPerformance::getRaceType),
            Map.entry("fullConditions", ChevalPerformance::getFullConditions),
            Map.entry("turn", ChevalPerformance::getTurn),
            Map.entry("racetime", ChevalPerformance::getRacetime),
            Map.entry("trackLabel", ChevalPerformance::getTrackLabel),
            Map.entry("startingCode", ChevalPerformance::getStartingCode),
            Map.entry("horseName", ChevalPerformance::getHorseName),
            Map.entry("arrivalStatus", ChevalPerformance::getArrivalStatus),
            Map.entry("timeRecord", ChevalPerformance::getTimeRecord),
            Map.entry("mileageReduction", ChevalPerformance::getMileageReduction),
            Map.entry("distanceFromPrevious", ChevalPerformance::getDistanceFromPrevious),
            Map.entry("shoes", ChevalPerformance::getShoes),
            Map.entry("blinker", ChevalPerformance::getBlinker),
            Map.entry("riderName", ChevalPerformance::getRiderName),
            Map.entry("trainerName", ChevalPerformance::getTrainerName),
            Map.entry("trainerOpinion", ChevalPerformance::getTrainerOpinion),
            Map.entry("distance", ChevalPerformance::getDistance),
            Map.entry("runnersCount", ChevalPerformance::getRunnersCount),
            Map.entry("runnerNumber", ChevalPerformance::getRunnerNumber),
            Map.entry("runnerRank", ChevalPerformance::getRunnerRank),
            Map.entry("distanceCovered", ChevalPerformance::getDistanceCovered),
            Map.entry("railPosition", ChevalPerformance::getRailPosition),
            Map.entry("earningsTotalPool", ChevalPerformance::getEarningsTotalPool),
            Map.entry("trackMeasure", ChevalPerformance::getTrackMeasure),
            Map.entry("runnerCalculatedWeight", ChevalPerformance::getRunnerCalculatedWeight),
            Map.entry("weightFromConditions", ChevalPerformance::getWeightFromConditions),
            Map.entry("handicapValue", ChevalPerformance::getHandicapValue),
            Map.entry("sgLastOdd", ChevalPerformance::getSgLastOdd),
            Map.entry("sgLastReferenceOdd", ChevalPerformance::getSgLastReferenceOdd),
            Map.entry("esgLastOdd", ChevalPerformance::getEsgLastOdd),
            Map.entry("esgLastReferenceOdd", ChevalPerformance::getEsgLastReferenceOdd));

    static ChevalPerformance resolve(List<ChevalPerformance> rows) {
        if (rows.size() == 1) return rows.get(0);
        Set<String> conflicts = new TreeSet<>();
        Map<String, Object> seen = new HashMap<>();
        ChevalPerformance best = null;
        int score = -1;
        String tie = "";
        for (var row : rows) {
            var values = new TreeMap<String, String>();
            FIELDS.forEach((name, getter) -> {
                Object value = getter.apply(row);
                if (value == null) return;
                values.put(name, value.toString());
                Object comparable = value instanceof BigDecimal n ? n.stripTrailingZeros() : value;
                Object previous = seen.putIfAbsent(name, comparable);
                if (previous != null && !previous.equals(comparable)) conflicts.add(name);
            });
            // Length prefixes avoid ambiguous ties when a label contains separators.
            var key = new StringBuilder();
            values.forEach((name, value) -> key.append(name).append(':').append(value.length()).append(':').append(value));
            String candidate = key.toString();
            if (values.size() > score || (values.size() == score && candidate.compareTo(tie) < 0)) {
                best = row;
                score = values.size();
                tie = candidate;
            }
        }
        if (!conflicts.isEmpty()) best.setDuplicateConflicts(String.join(",", conflicts));
        return best;
    }
}
