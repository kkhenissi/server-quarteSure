package com.fdc.quartesure.quartesurebackend.individual;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.persistence.Column;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PmuRealSamplesTest {
    private final PerformanceExtractor extractor = new PerformanceExtractor();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Integer> counts = new TreeMap<>();
    private final Map<String, Integer> coverage = new TreeMap<>();
    private final Map<String, Set<List<Object>>> races = new TreeMap<>();
    private final Map<String, Integer> read = new TreeMap<>(), rejected = new TreeMap<>(), extracted = new TreeMap<>();
    private final List<String> problems = new ArrayList<>();

    private void count(String key) {
        counts.merge(key, 1, Integer::sum);
    }

    static Path sampleFile() {
        Path path = Path.of(System.getProperty("safeturf.pmu.sample",
                "src/test/resources/individual/pmu-real-samples.tsv"));
        Assumptions.assumeFalse(Files.notExists(path), "Échantillon PMU local absent");
        return path;
    }

    @Test
    void auditSample() throws Exception {
        var ids = new HashSet<String>();
        try (var in = Files.newBufferedReader(sampleFile(), StandardCharsets.UTF_8)) {
            String header = in.readLine().replace("\"", "").replace("\uFEFF", "");
            String delimiter = header.contains("\t") ? "\t" : ",";
            assertTrue(Set.of("id", "cheval_id").contains(header.split(delimiter)[0]));
            String line;
            while ((line = in.readLine()) != null) {
                // Two columns, one physical line per history. Only split at the first separator.
                int cut = line.indexOf(delimiter);
                String id = unquote(line.substring(0, cut));
                assertTrue(ids.add(id));
                auditHistory(id, unquote(line.substring(cut + 1)));
            }
        }
        int total = extracted.values().stream().mapToInt(Integer::intValue).sum();
        var report = new StringBuilder("# Validation PMU\n\n");
        report.append("|Discipline|Lues|Extraites|Rejetées|Doublons retirés|\n|---|---:|---:|---:|---:|\n");
        read.forEach((d, n) -> {
            int ok = extracted.getOrDefault(d, 0), bad = rejected.getOrDefault(d, 0);
            report.append("|%s|%d|%d|%d|%d|%n".formatted(d, n, ok, bad, n - ok - bad));
        });
        report.append("\n## Contrôles\n\n");
        counts.forEach((k, v) -> report.append("- ").append(k).append(" — ").append(v).append('\n'));
        report.append("\nIdentifiants distincts — ").append(races.size()).append('\n');
        races.forEach((k,v) -> {
            if (v.size() > 1) report.append("\nCollision possible — ").append(k).append('\n');
        });
        report.append("\n## Renseignement des colonnes\n\n|Colonne|Non NULL|Taux|\n|---|---:|---:|\n");
        coverage.forEach((k,v) -> report.append(String.format(Locale.FRANCE, "|\u0060%s\u0060|%d|%.1f %%|%n", k, v, 100.0*v/total)));
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/pmu-validation.md"), report);
        assertEquals(12, ids.size());
        assertEquals(Map.of("PLAT",83,"ATTELE",75,"MONTE",18,"CROSS",33,"HAIE",66,"STEEPLECHASE",77), read);
        assertEquals(56, coverage.size());
        assertEquals(read, extracted);
        Map.of("runner_calculated_weight", 274, "weight_from_conditions", 74, "handicap_value", 184,
                "sg_last_odd", 273, "sg_last_reference_odd", 281,
                "esg_last_odd", 277, "esg_last_reference_odd", 277)
                .forEach((column, expected) -> assertEquals(expected, coverage.get(column), column));
        assertTrue(problems.isEmpty(), problems.toString());
    }

    private static String unquote(String s) {
        return s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length()-1).replace("\"\"", "\"") : s;
    }

    private void auditHistory(String id, String json) throws Exception {
        var source = mapper.readTree(json).path("runner").path("racesRun");
        assertTrue(source.isArray());
        var valid = mapper.createArrayNode();
        Map<String, JsonNode> originals = new HashMap<>();
        for (var raw : source) {
            String d = raw.path("discipline").asText();
            read.merge(d, 1, Integer::sum);
            ChevalPerformance p;
            try {
                p = extractor.extract(id, "{\"runner\":{\"racesRun\":[" + raw + "]}}").get(0);
            } catch (IllegalArgumentException | java.time.DateTimeException e) {
                rejected.merge(d, 1, Integer::sum);
                continue;
            }
            valid.add(raw);
            assertNull(originals.put(p.getCourseId(), raw), p.getCourseId());
            var signatures = races.computeIfAbsent(p.getCourseId(), k -> new HashSet<>());
            if (!signatures.isEmpty()) count("Course répétée " + p.getCourseId());
            signatures.add(Arrays.asList(p.getRaceName(), p.getRacecourse(), d, p.getDistance()));
        }
        if (valid.size() != source.size()) {
            count("Historique bloqué, contrôle des lignes valides isolées");
            json = "{\"runner\":{\"racesRun\":" + valid + "}}";
        }
        for (var p : extractor.extract(id, json)) {
            var raw = originals.remove(p.getCourseId());
            assertNotNull(raw, p.getCourseId());
            compare(raw.path("raceRunParticipant"), p);
            checkNumber(raw, "earningsTotalPool", p.getEarningsTotalPool());
            checkNumber(raw.path("trackCondition"), "measure", p.getTrackMeasure());
            extracted.merge(p.getDiscipline(), 1, Integer::sum);
            for (var f : ChevalPerformance.class.getDeclaredFields()) {
                var column = f.getAnnotation(Column.class);
                if (column == null) continue;
                f.setAccessible(true);
                coverage.merge(column.name(), f.get(p) == null ? 0 : 1, Integer::sum);
            }
            inspect(p);
        }
    }

    private void compare(JsonNode a, ChevalPerformance p) {
        checkNumber(a, "runnerCalculatedWeight", p.getRunnerCalculatedWeight());
        checkNumber(a, "weightFromConditions", p.getWeightFromConditions());
        checkNumber(a, "handicapValue", p.getHandicapValue());
        checkNumber(a, "railPosition", p.getRailPosition());
        if (!Objects.equals(a.path("shoes").asText(null), p.getShoes())) problems.add("shoes");
        var markets = new HashMap<String, JsonNode>();
        for (var odds : a.path("lastOdds")) {
            markets.put(odds.path("betShortCode").asText(), odds);
            if (odds.hasNonNull("lastReferenceOdd") && odds.get("lastReferenceOdd").asDouble() == 0)
                count("Référence nulle (0) " + odds.path("betShortCode").asText());
            for (var key : List.of("lastOdd", "lastReferenceOdd")) {
                if (odds.hasNonNull(key)) count("Source " + odds.path("betShortCode").asText() + " " + key);
            }
        }
        var sg = markets.getOrDefault("SG", mapper.missingNode());
        var esg = markets.getOrDefault("ESG", mapper.missingNode());
        checkNumber(sg, "lastOdd", p.getSgLastOdd());
        checkNumber(sg, "lastReferenceOdd", p.getSgLastReferenceOdd());
        checkNumber(esg, "lastOdd", p.getEsgLastOdd());
        checkNumber(esg, "lastReferenceOdd", p.getEsgLastReferenceOdd());
        if (!Objects.equals(a.path("timeRecord").asText(null), p.getTimeRecord())) problems.add("timeRecord");
        if (!Objects.equals(PerformanceNormalizer.seconds(a.path("timeRecord").asText(null)), p.getTimeSeconds()))
            problems.add("chrono individuel différent");
        if (p.getRunnerRank() != null && p.getRunnerRank() > 1) {
            count("Battu");
            if (p.getTimeRecord() == null) {
                if (p.getRacetime() != null) count("Battu avec racetime seul");
                if (p.getTimeSeconds() != null || p.getIndividualSpeedMps() != null) problems.add("chrono absent");
            } else {
                count("Battu avec chrono individuel");
                var winner = PerformanceNormalizer.seconds(p.getRacetime());
                if (winner != null && p.getTimeSeconds() != null) {
                    int cmp = p.getTimeSeconds().compareTo(winner);
                    count("Chrono battu " + (cmp == 0 ? "égal" : cmp < 0 ? "inférieur" : "supérieur"));
                    if (cmp < 0 && winner.subtract(p.getTimeSeconds()).compareTo(BigDecimal.ONE) >= 0)
                        count("Avance au moins 1 seconde");
                }
            }
        }
    }

    private void checkNumber(JsonNode a, String field, Number actual) {
        if (!a.hasNonNull(field)) {
            count("Absent " + field);
            if (actual != null) problems.add(field + " absent converti");
        } else {
            var expected = new BigDecimal(a.get(field).asText().replace(',', '.'));
            assertNotNull(actual, field + " perdu");
            assertEquals(0, expected.compareTo(new BigDecimal(actual.toString())), field);
        }
    }

    private void inspect(ChevalPerformance p) {
        String d = p.getDiscipline();
        count("Statut " + p.getArrivalStatus());
        if ("PLACE".equals(p.getArrivalStatus()) && p.getRunnerRank() == null) count("PLACE sans rang " + d);
        if (p.getDistanceFromPrevious() != null && p.getGapLengths() == null) count("Écart " + p.getDistanceFromPrevious());
        if (p.getShoes() != null) count("Ferrure " + p.getShoes());
        if (p.getRailPosition() != null && p.getRunnersCount() != null && p.getRailPosition() > p.getRunnersCount())
            count("Corde supérieure aux partants " + d);
        if (p.getTrackNormalized() != null) count("Terrain " + p.getTrackNormalized());
        if (p.getSetbackMeters() != null) count("Recul " + p.getSetbackMeters());
        if (Boolean.TRUE.equals(p.getSetbackSuspicious())) count("Recul suspect " + p.getCourseId());
        if (p.getStartingContradiction()) count("Départ contradictoire " + p.getCourseId());
        count("Départ " + p.getStartingMode());
        if (p.getStartingCode() != null) count("Code " + p.getStartingCode() + " vers " + p.getStartingMode());
        if (p.getTimeRecord() != null && p.getTimeSeconds() == null) count("Chrono non reconnu");
        if (p.getMileageReduction() != null && p.getMileageSeconds() == null) count("Réduction non reconnue");
        if (p.getSpeedMps() == null && (p.getMileageSpeedMps() != null || p.getIndividualSpeedMps() != null)) {
            count("Exclusion " + p.getCourseId() + " (" + d + "), distance " + p.getDistance()
                    + ", parcourue " + p.getDistanceCovered() + ", vitesse km " + p.getMileageSpeedMps()
                    + ", individuelle " + p.getIndividualSpeedMps());
        }
        if (p.getSpeedRelativeGap() != null) count("Deux vitesses " + d);
        if (Boolean.TRUE.equals(p.getSpeedConflict())) count("Conflit vitesse " + d);
        if (p.getSpeedMps() != null) count("Vitesse " + p.getSpeedSource());
        else if (p.getMileageSpeedMps() != null || p.getIndividualSpeedMps() != null) count("Vitesse écartée " + d);
        else count("Vitesse non calculable " + d);
        for (var speed : Arrays.asList(p.getMileageSpeedMps(), p.getIndividualSpeedMps())) {
            if (speed != null && (speed.doubleValue() < 5 || speed.doubleValue() > 25)) count("Hors plage " + d);
        }
    }
}
