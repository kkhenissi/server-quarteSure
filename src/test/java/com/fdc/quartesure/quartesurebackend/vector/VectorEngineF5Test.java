package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fdc.quartesure.quartesurebackend.vector.VectorFeatureExtractorF5.Extra;
import com.fdc.quartesure.quartesurebackend.vector.VectorFeatureExtractorF5.RawHorse;
import com.fdc.quartesure.quartesurebackend.vector.VectorModelsF5.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class VectorEngineF5Test {

    private static final ObjectMapper M = new ObjectMapper();

    /** Entree F5 stockee : n partants, CP i = rang Speed i (sauf hors statistique), vitesse decroissante, poids croissants. */
    private static ObjectNode f5(String discipline, int n, int horsStatIdx, int numOffset, String startMode, Double distance) {
        ObjectNode f4 = M.createObjectNode();
        f4.put("discipline", discipline);
        f4.put("nbPartants", n);
        f4.put("horsStat", horsStatIdx > 0 ? 1 : 0);
        f4.put("hasCorde", false);
        f4.put("hasWeight", true);
        f4.put("perfInformative", true);
        ArrayNode hs = f4.putArray("horses");
        Map<Integer, RawHorse> raw = new HashMap<>();
        int rank = 0;
        for (int i = 1; i <= n; i++) {
            ObjectNode h = hs.addObject();
            h.put("numPmu", i + numOffset);
            h.put("perfRank", i);
            if (i != horsStatIdx) {
                rank++;
                h.put("speedRank", rank);
                h.put("speed", 16.0 - 0.1 * rank);
            }
            h.put("weight", 54 + i);
            raw.put(i + numOffset, new RawHorse(i % 2 == 0 ? "D4" : "DA", distance == null ? 2700.0 : distance + (i % 3) * 25));
        }
        return VectorFeatureExtractorF5.buildStoredInput(M, f4, new Extra(distance, startMode, startMode == null ? null : "TEST", raw));
    }

    private static F5Race race(String key, String date, ObjectNode in) {
        F5Extraction ex = VectorFeatureExtractorF5.extract(key, LocalDate.parse(date), in, 0.8);
        assertNotNull(ex.race(), ex.rejectedReason());
        return ex.race();
    }

    /** Arrivee historique : index CP donnes dans l'ordre d'arrivee. */
    private static F5Hist hist(String key, String date, ObjectNode in, int... cpOrder) {
        F5Race r = race(key, date, in);
        Map<Integer, Integer> finish = new LinkedHashMap<>();
        for (int i = 0; i < cpOrder.length; i++) {
            finish.put(r.nums()[cpOrder[i] - 1], i + 1);
        }
        return new F5Hist(r, finish);
    }

    @Test
    void oneHorsStatKeepsItsCpIndexAndIsNotInvented() {
        F5Race r = race("A", "2026-01-10", f5("PLAT", 9, 4, 0, null, 2000.0));
        assertEquals(9, r.n());
        assertTrue(r.horsStatIdx()[3]);
        assertTrue(Double.isNaN(r.num().get(Blk.S)[3]) && Double.isNaN(r.num().get(Blk.G)[3]));
        assertFalse(Double.isNaN(r.num().get(Blk.W)[3])); // ses autres caracteristiques restent renseignees
    }

    @Test
    void rejectsTwoHorsStatAndBrokenCpIndex() {
        ObjectNode two = f5("PLAT", 9, 4, 0, null, 2000.0);
        two.put("horsStat", 2);
        assertNotNull(VectorFeatureExtractorF5.extract("B", LocalDate.parse("2026-01-10"), two, 0.8).rejectedReason());
        ObjectNode broken = f5("PLAT", 9, 0, 0, null, 2000.0);
        ((ObjectNode) broken.path("horses").get(2)).put("cp", 1); // doublon
        assertTrue(VectorFeatureExtractorF5.extract("C", LocalDate.parse("2026-01-10"), broken, 0.8).rejectedReason().contains("consecutifs"));
    }

    @Test
    void speedGapIsRelativeToTheLeader() {
        F5Race r = race("A", "2026-01-10", f5("PLAT", 8, 0, 0, null, 2000.0));
        assertEquals(0.0, r.num().get(Blk.G)[0], 1e-12);
        // leader = CP1 (vitesse 15,9) : CP2 = 15,8 -> -0,1/15,9
        assertEquals(-0.1 / 15.9, r.num().get(Blk.G)[1], 1e-9);
    }

    @Test
    void reculNeedsTheOfficialDistance() {
        F5Race sans = race("A", "2026-01-10", f5("ATTELE", 8, 0, 0, "AUTOSTART", null));
        assertTrue(Double.isNaN(sans.num().get(Blk.R)[0])); // jamais devine a partir du plus petit handicap
        assertFalse(sans.active().contains(Blk.R));
        F5Race avec = race("B", "2026-01-10", f5("ATTELE", 8, 0, 0, "AUTOSTART", 2700.0));
        assertEquals(25.0, avec.num().get(Blk.R)[0], 1e-9); // cp 1 : 2700 + (1 % 3) * 25
        assertTrue(avec.active().contains(Blk.R));
    }

    @Test
    void identicalRaceIsSimilarAndConvergenceFollowsNeighbours() {
        List<F5Hist> pool = new ArrayList<>();
        int[][] arrivals = {{5, 2, 1, 7}, {5, 1, 3, 2}, {2, 5, 1, 4}, {1, 3, 5, 2}, {5, 2, 4, 1}};
        for (int i = 0; i < arrivals.length; i++) {
            pool.add(hist("H" + i, "2025-0" + (i + 1) + "-10", f5("PLAT", 9, 0, 0, null, 2000.0), arrivals[i]));
        }
        F5Race t = race("T", "2026-01-10", f5("PLAT", 9, 0, 100, null, 2000.0)); // numeros PMU differents : sans effet
        F5Result r = VectorEngineF5.predict(t, pool, F5Params.defaults(), null, Map.of());
        assertEquals("OK", r.status(), r.reason());
        assertEquals(5, r.retained());
        assertEquals(1.0, r.minSimilarity(), 1e-9);
        assertEquals(105, r.ranking().get(0).numPmu()); // CP5 : cinq Top 4, trois victoires
        assertEquals(5, r.ranking().get(0).top4Count());
        assertEquals(3, r.ranking().get(0).wins());
        assertEquals(4, r.top4().size());
    }

    @Test
    void abstainsBelowMinimumNeighboursAndNeverRelaxes() {
        List<F5Hist> pool = List.of(
                hist("H1", "2025-01-10", f5("PLAT", 9, 0, 0, null, 2000.0), 1, 2, 3, 4),
                hist("H2", "2025-02-10", f5("PLAT", 9, 0, 0, null, 2000.0), 2, 1, 3, 4));
        F5Result r = VectorEngineF5.predict(race("T", "2026-01-10", f5("PLAT", 9, 0, 0, null, 2000.0)), pool, F5Params.defaults(), null, Map.of());
        assertEquals("ABSTENTION", r.status());
        assertTrue(r.top4().isEmpty());
    }

    @Test
    void strictStartModeNeedsKnownAndEqualModeExperimentalDoesNot() {
        List<F5Hist> pool = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            pool.add(hist("H" + i, "2025-0" + (i + 1) + "-10", f5("ATTELE", 9, 0, 0, "AUTOSTART", 2700.0), 3, 1, 2, 4));
        }
        F5Race inconnu = race("T", "2026-01-10", f5("ATTELE", 9, 0, 0, null, 2700.0));
        F5Params strict = F5Params.defaults();
        assertEquals("NON_VECTORISABLE", VectorEngineF5.predict(inconnu, pool, strict, null, Map.of()).status());
        F5Params exp = new F5Params(strict.theta(), strict.kMax(), strict.kMin(), strict.covBlock(), strict.covGlobal(), strict.epsilon(), StartMode.EXPERIMENTAL, Map.of());
        assertEquals("OK", VectorEngineF5.predict(inconnu, pool, exp, null, Map.of()).status());
        // mode connu mais different : ecarte en strict
        F5Race volte = race("V", "2026-01-10", f5("ATTELE", 9, 0, 0, "VOLTE", 2700.0));
        F5Result r = VectorEngineF5.predict(volte, pool, strict, null, Map.of());
        assertEquals("ABSTENTION", r.status());
        assertEquals(0, r.funnel().get("modeDepartOk"));
    }

    @Test
    void zeroScaleFallsBackToDefaultAndOnlyEarlierRacesCount() {
        List<F5Hist> corpus = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            corpus.add(hist("H" + i, "2025-0" + (i + 1) + "-10", f5("PLAT", 9, 0, 0, null, 2000.0), 1, 2, 3, 4));
        }
        F5Scales sc = VectorServiceF5.computeScales(corpus, 1.0); // echantillon trop petit / echelle nulle
        assertTrue(sc.source().values().stream().allMatch(s -> s.startsWith("DEFAUT")));
        // une course posterieure ou du meme jour n'est jamais candidate
        F5Hist later = hist("L", "2026-03-10", f5("PLAT", 9, 0, 0, null, 2000.0), 1, 2, 3, 4);
        F5Race t = race("T", "2026-01-10", f5("PLAT", 9, 0, 0, null, 2000.0));
        var rk = VectorEngineF5.rank(t, List.of(later), F5Params.defaults(), sc, 0.0);
        assertEquals(0, rk.funnel().get("memeFamille"));
    }
}
