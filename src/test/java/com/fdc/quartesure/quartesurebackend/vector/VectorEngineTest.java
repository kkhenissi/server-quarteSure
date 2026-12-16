package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class VectorEngineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Course de 6 partants : le cheval {@code strong} est premier de tous les classements. */
    private static JsonNode analysis(int strong) throws Exception {
        StringBuilder horses = new StringBuilder();
        for (int i = 1; i <= 6; i++) {
            int rank = i == strong ? 1 : (i < strong ? i + 1 : i);
            if (i > 1) {
                horses.append(',');
            }
            horses.append(String.format(
                    "{\"numPmu\":%d,\"cote\":%s,\"ranks\":{\"speedOrder\":%d,\"chevalPerf\":%d,\"jockeyRang\":%d,\"handicapPoids\":%d}}",
                    i, 2.0 + rank * 3, rank, rank, rank, rank));
        }
        return MAPPER.readTree("{\"nbPartants\":6,\"horses\":[" + horses + "],"
                + "\"speedOrderOnly\":[" + strong + "],\"predictionOrderOnly\":[" + strong + "]}");
    }

    private static HistoricalRace history(String key, int day, int strong) throws Exception {
        RaceVector rv = VectorFeatureExtractor.extract(key, LocalDate.of(2026, 1, day),
                "ATTELE", 2700, analysis(strong));
        // le cheval fort gagne systematiquement
        Map<Integer, Integer> finish = new HashMap<>();
        int place = 2;
        finish.put(strong, 1);
        for (int i = 1; i <= 6; i++) {
            if (i != strong) {
                finish.put(i, place++);
            }
        }
        return new HistoricalRace(rv, finish);
    }

    @Test
    void numeroDuChevalNEstPasUneCaracteristique() throws Exception {
        RaceVector a = VectorFeatureExtractor.extract("A", LocalDate.now(), "ATTELE", 2700, analysis(3));
        // le cheval fort est le n°3 ici ; son vecteur doit etre identique a celui du n°5 d'une autre course
        RaceVector b = VectorFeatureExtractor.extract("B", LocalDate.now(), "ATTELE", 2700, analysis(5));
        double[] va = a.horses().stream().filter(h -> h.numPmu() == 3).findFirst().orElseThrow().vector();
        double[] vb = b.horses().stream().filter(h -> h.numPmu() == 5).findFirst().orElseThrow().vector();
        assertArrayEquals(va, vb, 1e-9);
    }

    @Test
    void leProfilFortEstClasseEnTete() throws Exception {
        List<HistoricalRace> corpus = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            corpus.add(history("H" + i, 1 + i % 28, 1 + i % 6));
        }
        RaceVector target = VectorFeatureExtractor.extract("T", LocalDate.of(2026, 3, 1),
                "ATTELE", 2700, analysis(4));

        PredictionResult r = VectorEngine.predict(target, corpus);

        assertEquals(4, r.ranking().get(0).numPmu());
        assertTrue(r.ranking().get(0).pTop1() > r.ranking().get(5).pTop1());
    }

    @Test
    void parseFinishGereLesExAequoEtLesFormatsInvalides() throws Exception {
        Map<Integer, Integer> m = VectorFeatureExtractor.parseFinish(MAPPER.readTree("[[3],[7,1],[5]]"));
        assertEquals(1, m.get(3));
        assertEquals(2, m.get(7));
        assertEquals(2, m.get(1));
        assertEquals(4, m.get(5));
        assertTrue(VectorFeatureExtractor.parseFinish(MAPPER.readTree("[[3],[3]]")).isEmpty());
        assertTrue(VectorFeatureExtractor.parseFinish(MAPPER.readTree("{}")).isEmpty());
    }

    @Test
    void encodeDecodeEstStable() {
        double[] v = {0.1, 0.5, 1.0};
        assertArrayEquals(v, VectorFeatureExtractor.decode(VectorFeatureExtractor.encode(v)), 1e-5);
    }
}
