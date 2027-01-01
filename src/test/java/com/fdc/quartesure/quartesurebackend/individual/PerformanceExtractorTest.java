package com.fdc.quartesure.quartesurebackend.individual;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static org.assertj.core.api.Assertions.*;

class PerformanceExtractorTest {
    private final PerformanceExtractor extractor = new PerformanceExtractor();
    private static final String RACE = """
            {"raceDate":"2026-12-10","racecourseCode":"VIN","raceNumber":4,
             "discipline":"ATTELE","distance":2825,"racetime":"1'00\\"00",
             "trackCondition":{"label":"Très souple","measure":"4,3"},
             "startingMode":{"code":"A"},"fullConditions":"Recul de 25 m.",
             "raceRunParticipant":{"distanceCovered":2850,"runnerCalculatedWeight":59.5,
             "shoes":"D4","place":{"runnerRank":2},"distanceFromPrevious":"1 L 3/4",
             "timeRecord":"3'29\\"00","mileageReduction":"1'13\\"40",
             "lastOdds":[{"betType":"SG","lastOdd":2,"lastReferenceOdd":3},
                         {"betType":"ESG","lastOdd":4,"lastReferenceOdd":5}]}}
            """;

    static String document(String race) {
        return "{\"runner\":{\"racesRun\":[" + race + "]}}";
    }

    private ChevalPerformance row(String race) {
        return extractor.extract("horse", document(race)).get(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTELE","MONTE","PLAT","HAIE","STEEPLECHASE","CROSS"})
    void disciplines(String discipline) {
        var p = row(RACE.replace("ATTELE", discipline));
        assertThat(p.getDiscipline()).isEqualTo(discipline);
        assertThat(p.getCourseId()).isEqualTo("2026-12-10:VIN:4");
        assertThat(p.getChevalId()).isEqualTo("horse");
        assertThat(p.getSetbackMeters()).isEqualTo(discipline.equals("ATTELE") || discipline.equals("MONTE") ? 25 : null);
        assertThat(p.getRunnerCalculatedWeight()).isEqualByComparingTo("59.5");
        assertThat(p.getTrackMeasure()).isEqualByComparingTo("4.3");
        assertThat(p.getTrackNormalized()).isEqualTo("TRES SOUPLE");
        assertThat(p.getStartingContradiction()).isTrue();
        assertThat(p.getShoes()).isEqualTo("D4");
        assertThat(p.getTimeSeconds()).isEqualByComparingTo("209");
        assertThat(p.getMileageSeconds()).isEqualByComparingTo("73.40");
        assertThat(p.getSpeedMps()).isEqualByComparingTo("13.623978");
        assertThat(p.getSpeedSource()).isEqualTo("MILEAGE_REDUCTION");
        assertThat(p.getSgLastOdd()).isEqualByComparingTo("2");
        assertThat(p.getSgLastReferenceOdd()).isEqualByComparingTo("3");
        assertThat(p.getEsgLastOdd()).isEqualByComparingTo("4");
        assertThat(p.getEsgLastReferenceOdd()).isEqualByComparingTo("5");
    }

    @Test
    void fallbackAndInvalidData() {
        var p = row(RACE.replace("mileageReduction", "missing").replace("1 L 3/4","Tête"));
        assertThat(p.getSpeedSource()).isEqualTo("TIME_RECORD");
        assertThat(p.getSpeedMps()).isEqualByComparingTo("13.636364");
        assertThat(p.getDistanceFromPrevious()).isEqualTo("Tête");
        assertThat(p.getGapLengths()).isNull();
        assertThat(p.getTrainerOpinion()).isNull();
        assertThat(row(RACE.replace("2850","0").replace("2825","0")).getSpeedMps()).isNull();
        assertThat(row(RACE.replace("2850","2800")).getSpeedMps()).isNull();
        assertThat(row(RACE.replace("3'29","2'29")).getSpeedMps()).isNull();
        assertThat(row(RACE.replace("1'13","0'03")).getSpeedMps()).isNull();
        assertThat(row(RACE.replace("timeRecord","other").replace("mileageReduction","missing")).getSpeedMps()).isNull();
        assertThat(PerformanceNormalizer.seconds("0'00\"00")).isNull();
        assertThat(PerformanceNormalizer.seconds("1'60\"00")).isNull();
        assertThat(PerformanceNormalizer.label("PSF")).isNotEqualTo(PerformanceNormalizer.label("Gazon"));
        assertThat(extractor.extract("x", document(RACE + "," + RACE))).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"1 L 3/4,1.75","3/4 L,0.75","3 L 1/2,3.5"})
    void lengths(String raw, String expected) {
        assertThat(PerformanceNormalizer.lengths(raw)).isEqualByComparingTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"E,Autostart,AUTOSTART,false",",Recul de 25 mètres,VOLTE,false",
            "A,,AUTOSTART,false","A,Recul de 25 m,VOLTE,true",
            "A,Autostart recul de 50 m,UNKNOWN,true","E,,UNKNOWN,false",",,UNKNOWN,false"})
    void start(String code, String conditions, String mode, boolean conflict) {
        var result = StartingModeNormalizer.normalize(code, conditions);
        assertThat(result.mode()).isEqualTo(mode);
        assertThat(result.contradiction()).isEqualTo(conflict);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{","null","{}","{\"runner\":{\"racesRun\":{}}}","{\"runner\":{\"racesRun\":[{}]}}"})
    void invalid(String json) {
        assertThatThrownBy(() -> extractor.extract("x", json)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"2845,20,false", "2865,40,false", "2950,125,true", "2800,,true", "0,,true"})
    void foreignAndSuspiciousSetbacks(int covered, Integer expected, boolean suspicious) {
        var p = row(RACE.replace("2850", String.valueOf(covered)));
        assertThat(p.getDistanceCovered()).isEqualTo(covered);
        assertThat(p.getSetbackMeters()).isEqualTo(expected);
        assertThat(p.getSetbackSuspicious()).isEqualTo(suspicious);
    }

    @Test
    void configurableGapPreservesBothMeasurements() {
        String race = RACE.replace("3'29", "3'10");
        var p = row(race);
        assertThat(p.getMileageSpeedMps()).isEqualByComparingTo("13.623978");
        assertThat(p.getIndividualSpeedMps()).isEqualByComparingTo("15");
        assertThat(p.getSpeedRelativeGap().doubleValue()).isCloseTo(0.101, within(0.000001));
        assertThat(p.getSpeedConflict()).isTrue();
        assertThat(p.getSpeedMps()).isNull();
        var relaxed = new PerformanceExtractor(new java.math.BigDecimal("0.11"))
                .extract("horse", document(race)).get(0);
        assertThat(relaxed.getSpeedConflict()).isFalse();
        assertThat(relaxed.getSpeedMps()).isEqualTo(p.getMileageSpeedMps());
        assertThat(relaxed.getSpeedRelativeGap()).isEqualTo(p.getSpeedRelativeGap());
        var single = row(RACE.replace("timeRecord", "missing"));
        assertThat(single.getSpeedRelativeGap()).isNull();
        assertThat(single.getSpeedConflict()).isNull();
    }

    @Test
    void duplicatesPreserveRichestAndReportDisagreementRegardlessOfOrder() {
        String different = RACE.replace("\"runnerRank\":2", "\"runnerRank\":5");
        String sparse = different.replace("shoes", "missing");
        for (String pair : java.util.List.of(RACE + "," + sparse, sparse + "," + RACE)) {
            var p = row(pair);
            assertThat(p.getShoes()).isEqualTo("D4");
            assertThat(p.getRunnerRank()).isEqualTo(2);
            assertThat(p.getDuplicateConflicts()).isEqualTo("runnerRank");
        }
        assertThat(row(RACE + "," + different).getRunnerRank())
                .isEqualTo(row(different + "," + RACE).getRunnerRank());
        assertThat(row(RACE + "," + RACE).getDuplicateConflicts()).isNull();
    }

    @Test
    void jacksonScientificRenderingDoesNotDropWeights() throws Exception {
        var number = new ObjectMapper().reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree("60.0");
        assertThat(number.asText()).isEqualTo("6E+1");
        assertThat(row(RACE.replace("59.5", "60.0")).getRunnerCalculatedWeight()).isEqualByComparingTo("60");
        assertThat(row(RACE.replace("59.5", "7e1")).getRunnerCalculatedWeight()).isEqualByComparingTo("70");
        assertThat(row(RACE.replace("59.5", "\"6E+1\"")).getRunnerCalculatedWeight()).isEqualByComparingTo("60");
        assertThat(row(RACE.replace("59.5", "\"5,95e1\"")).getRunnerCalculatedWeight()).isEqualByComparingTo("59.5");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "false", "\"\"", "\"abc\"", "\"6E+\"", "\"1,2.3\""})
    void invalidWeightRemainsNull(String raw) {
        assertThat(row(RACE.replace("59.5", raw)).getRunnerCalculatedWeight()).isNull();
    }

    @Test
    void shortCodeKeepsZeroAndMissingOddsSeparate() {
        var p = row(RACE.replace("betType", "betShortCode")
                .replace("\"lastOdd\":2,\"lastReferenceOdd\":3", "\"lastReferenceOdd\":0")
                .replace("\"lastOdd\":4,\"lastReferenceOdd\":5", "\"lastOdd\":0.0"));
        assertThat(p.getSgLastOdd()).isNull();
        assertThat(p.getSgLastReferenceOdd()).isEqualByComparingTo("0");
        assertThat(p.getEsgLastOdd()).isEqualByComparingTo("0");
        assertThat(p.getEsgLastReferenceOdd()).isNull();
    }
}
