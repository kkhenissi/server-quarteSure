package com.fdc.quartesure.quartesurebackend.vector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fdc.quartesure.quartesurebackend.vector.VectorModels.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class VectorEngineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Course synthetique de n partants. Le cheval de rang Speed 1 est le cheval de la case (rang Perf) {@code leaderPerf}.
     * Les numeros PMU sont decales de {@code numOffset} : ils ne doivent jamais influencer le vecteur.
     */
    private static ObjectNode vectorInput(int n, int leaderPerf, int horsStat, int numOffset, boolean perfInformative) {
        ObjectNode in = MAPPER.createObjectNode();
        in.put("version", "F2");
        in.put("operator", ">=");
        in.put("nbPartants", n);
        in.put("horsStat", horsStat);
        in.put("hasCorde", false);
        in.put("hasWeight", true);
        in.put("discipline", "PLAT");
        in.put("perfInformative", perfInformative);
        ArrayNode horses = in.putArray("horses");
        for (int perf = 1; perf <= n; perf++) {
            // rang Speed : le leader est 1er, les autres suivent l'ordre Perf
            int speedRank = perf == leaderPerf ? 1 : (perf < leaderPerf ? perf + 1 : perf);
            ObjectNode h = horses.addObject();
            h.put("numPmu", perf + numOffset);
            h.put("perfRank", perf);
            h.put("speedRank", speedRank);
            h.put("predictionRank", speedRank);
            h.put("speed", 60.0 - 0.5 * (speedRank - 1) - (speedRank == 1 ? 0 : 1.5));
            h.put("weight", 55.0 + perf % 4);
            h.put("jockeyRank", perf);
        }
        return in;
    }

    private static RaceVector race(String key, LocalDate d, ObjectNode in) {
        Extraction ex = VectorFeatureExtractor.extract(key, d, in);
        assertNotNull(ex.race(), ex.rejectedReason());
        return ex.race();
    }

    @Test
    void reglesDEligibilite() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        assertNotNull(VectorFeatureExtractor.extract("A", d, vectorInput(12, 3, 0, 0, true)).race());
        assertNotNull(VectorFeatureExtractor.extract("A", d, vectorInput(16, 3, 1, 0, true)).race());
        assertNull(VectorFeatureExtractor.extract("A", d, vectorInput(7, 3, 0, 0, true)).race());
        assertNull(VectorFeatureExtractor.extract("A", d, vectorInput(14, 3, 2, 0, true)).race());
        assertNull(VectorFeatureExtractor.extract("A", d, vectorInput(14, 3, 0, 0, false)).race());
        assertNull(VectorFeatureExtractor.extract("A", d, MAPPER.createObjectNode()).race());
    }

    @Test
    void uneCourseAnalyseeDeMoinsDe12PartantsRemplitSeulementSesCases() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        ObjectNode in = vectorInput(9, 3, 0, 0, true);
        assertNull(VectorFeatureExtractor.extract("A", d, vectorInput(7, 3, 0, 0, true)).race());
        RaceVector r = VectorFeatureExtractor.extract("A", d, in).race();
        assertNotNull(r);
        assertEquals(VectorFeatureExtractor.DIM, r.vector().length);
        assertEquals(-1, r.slotNums()[9]);
        assertTrue(Double.isNaN(r.vector()[VectorFeatureExtractor.idx(0, 10)]));
        assertFalse(Double.isNaN(r.vector()[VectorFeatureExtractor.idx(0, 8)]));
        // la recherche fonctionne et ne classe que les 9 cases reelles
        List<HistoricalRace> corpus = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            RaceVector h = race("H" + i, LocalDate.of(2025, 1, 1 + i), vectorInput(14, 3, 0, 100 * i, true));
            Map<Integer, Integer> fin = new LinkedHashMap<>();
            for (int s = 0; s < 12; s++) {
                fin.put(h.slotNums()[s], s + 1);
            }
            corpus.add(new HistoricalRace(h, fin));
        }
        PredictionResult p = VectorEngine.predict(r, corpus);
        assertTrue(p.eligible());
        assertEquals(9, p.ranking().size());
    }

    @Test
    void leNumeroPmuNEntrePasDansLeVecteur() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        RaceVector a = race("A", d, vectorInput(14, 4, 0, 0, true));
        RaceVector b = race("B", d, vectorInput(14, 4, 0, 40, true));
        assertArrayEquals(a.vector(), b.vector(), 1e-12);
        assertNotEquals(a.slotNums()[0], b.slotNums()[0]);
    }

    @Test
    void leVecteurAUneTailleFixeIndependanteDuNombreDePartants() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        assertEquals(VectorFeatureExtractor.DIM, race("A", d, vectorInput(12, 2, 0, 0, true)).vector().length);
        assertEquals(VectorFeatureExtractor.DIM, race("B", d, vectorInput(20, 2, 0, 0, true)).vector().length);
    }

    @Test
    void leRangComplementaireEstConserveApresSelectionDuTop12() {
        // 16 partants : un cheval du Top 12 Perf classe 14e en Speed garde l'indice du classement complet (13/15)
        ObjectNode in = vectorInput(16, 1, 0, 0, true);
        ((ObjectNode) in.path("horses").get(5)).put("speedRank", 14); // case 6
        RaceVector r = race("A", LocalDate.now(), in);
        assertEquals(13.0 / 15.0, r.vector()[VectorFeatureExtractor.idx(0, 5)], 1e-9);
    }

    @Test
    void uneDonneeManquanteEstNaNEtPasZero() {
        ObjectNode in = vectorInput(14, 1, 1, 0, true);
        ObjectNode h = (ObjectNode) in.path("horses").get(2); // case 3 hors statistique
        h.remove("speed");
        h.remove("speedRank");
        h.remove("predictionRank");
        RaceVector r = race("A", LocalDate.now(), in);
        assertTrue(Double.isNaN(r.vector()[VectorFeatureExtractor.idx(0, 2)]));
        assertTrue(Double.isNaN(r.vector()[VectorFeatureExtractor.idx(2, 2)]));
        assertFalse(Double.isNaN(r.vector()[VectorFeatureExtractor.idx(2, 3)]));
    }

    @Test
    void lesEcartsDeVitesseDistinguentCourseSerreeEtDispersee() {
        ObjectNode tight = vectorInput(14, 1, 0, 0, true);
        ObjectNode spread = vectorInput(14, 1, 0, 0, true);
        // meme classement, mais le 2e est tres detache dans "spread"
        for (int i = 0; i < 14; i++) {
            ObjectNode a = (ObjectNode) tight.path("horses").get(i);
            ObjectNode b = (ObjectNode) spread.path("horses").get(i);
            int rank = a.path("speedRank").asInt();
            a.put("speed", 60.0 - 0.1 * (rank - 1));
            b.put("speed", rank == 1 ? 60.0 : 60.0 - 3.0 - 0.5 * (rank - 2));
        }
        double[] vt = race("T", LocalDate.now(), tight).vector();
        double[] vs = race("S", LocalDate.now(), spread).vector();
        // indices identiques, ecarts differents
        assertEquals(vt[VectorFeatureExtractor.idx(0, 3)], vs[VectorFeatureExtractor.idx(0, 3)], 1e-12);
        assertNotEquals(vt[VectorFeatureExtractor.idx(2, 1)], vs[VectorFeatureExtractor.idx(2, 1)], 1e-3);
        assertTrue(VectorEngine.similarity(vt, vs) < 1.0);
        assertEquals(1.0, VectorEngine.similarity(vt, vt), 1e-9);
    }

    @Test
    void leNombreDePartantsEstUnIndiceDeSimilarite() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        RaceVector a = race("A", d, vectorInput(12, 3, 0, 0, true));
        RaceVector same = race("B", d, vectorInput(12, 3, 0, 0, true));
        RaceVector bigger = race("C", d, vectorInput(18, 3, 0, 0, true));
        double sSame = VectorEngine.similarity(a.vector(), same.vector());
        double sBigger = VectorEngine.similarity(a.vector(), bigger.vector());
        assertTrue(sSame > sBigger, "a configuration egale, un lot de taille differente est moins similaire");
        assertEquals(0.0, a.vector()[VectorFeatureExtractor.SIZE_IDX] - (12 - 8) / 12.0, 1e-9);
    }

    @Test
    void lAtteleLeMonteEtLeGalopNeSeComparentJamais() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        ObjectNode monte = vectorInput(14, 3, 0, 0, true);
        monte.put("discipline", "MONTE");
        ObjectNode haie = vectorInput(14, 3, 0, 0, true);
        haie.put("discipline", "HAIE");
        ObjectNode inconnue = vectorInput(14, 3, 0, 0, true);
        inconnue.put("discipline", "AUTRE");
        RaceVector m = race("M", LocalDate.of(2026, 6, 1), monte);
        RaceVector h = race("H", d, haie);
        assertEquals(Family.TROT_MONTE, m.family());
        assertEquals(Family.HAIE, h.family());
        assertEquals(0, VectorEngine.predict(m, List.of(new HistoricalRace(h, Map.of(1, 1)))).similarRaces());
        assertNull(VectorFeatureExtractor.extract("X", d, inconnue).race());
    }

    @Test
    void lesVotesComptentLesCasesDesQuatrePremiersDesCoursesSimilaires() {
        RaceVector target = race("T", LocalDate.of(2026, 6, 1), vectorInput(14, 3, 0, 0, true));
        List<HistoricalRace> corpus = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            RaceVector h = race("H" + i, LocalDate.of(2025, 1, 1 + i), vectorInput(14, 3, 0, 100 * (i + 1), true));
            Map<Integer, Integer> fin = new LinkedHashMap<>();
            // arrivee : cases 7, 2, 5 puis un cheval hors Top 12 (ignore), puis le reste
            fin.put(h.slotNums()[6], 1);
            fin.put(h.slotNums()[1], 2);
            fin.put(h.slotNums()[4], 3);
            fin.put(9999, 4);
            fin.put(h.slotNums()[0], 5);
            corpus.add(new HistoricalRace(h, fin));
        }
        PredictionResult p = VectorEngine.predict(target, corpus);
        assertEquals(List.of(7, 2, 5), p.topSimilarRaces().get(0).top4Slots());
        Map<Integer, Integer> votes = new HashMap<>();
        p.ranking().forEach(h -> votes.put(h.slot(), h.votes()));
        assertEquals(6, votes.get(7));
        assertEquals(6, votes.get(2));
        assertEquals(6, votes.get(5));
        assertEquals(0, votes.get(1));
        assertEquals(Set.of(7, 2, 5), new HashSet<>(p.ranking().subList(0, 3).stream().map(HorsePrediction::slot).toList()));
    }

    @Test
    void lesPoidsDuNoyauSontNormalises() {
        double s = 0;
        for (double w : VectorEngine.W2) {
            s += w;
        }
        assertEquals(1.0, s, 1e-9);
    }

    @Test
    void leProfilHistoriquementGagnantEstClasseEnTete() {
        // historique : le cheval de rang Speed 1 gagne toujours ; il occupe des cases Perf variees
        List<HistoricalRace> corpus = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            int leaderPerf = 1 + (i % 6);
            RaceVector r = race("H" + i, LocalDate.of(2026, 1, 1).plusDays(i), vectorInput(14, leaderPerf, 0, 0, true));
            Map<Integer, Integer> fin = new HashMap<>();
            fin.put(leaderPerf, 1);
            int place = 2;
            for (int p = 1; p <= 14; p++) {
                if (p != leaderPerf) {
                    fin.put(p, place++);
                }
            }
            corpus.add(new HistoricalRace(r, fin));
        }
        RaceVector target = race("T", LocalDate.of(2026, 6, 1), vectorInput(14, 4, 0, 100, true));

        PredictionResult res = VectorEngine.predict(target, corpus);

        assertTrue(res.eligible());
        assertEquals(12, res.ranking().size());
        // la case 4 porte le leader de vitesse : c'est elle qui a la plus forte frequence de victoire
        HorsePrediction bestWinner = res.ranking().stream()
                .max(Comparator.comparingDouble(HorsePrediction::pTop1)).orElseThrow();
        assertEquals(4, bestWinner.slot());
        assertEquals(104, bestWinner.numPmu());
        // et ce cheval figure dans le Top 4 du classement
        assertTrue(res.ranking().subList(0, 4).stream().anyMatch(h -> h.slot() == 4));
    }

    @Test
    void lesFamillesDeCoursesNeSeMelangentPas() {
        ObjectNode trot = vectorInput(14, 3, 0, 0, true);
        trot.put("hasWeight", false);
        trot.put("discipline", "ATTELE");
        RaceVector t = race("T", LocalDate.of(2026, 6, 1), trot);
        RaceVector g = race("G", LocalDate.of(2026, 1, 1), vectorInput(14, 3, 0, 0, true));
        assertEquals(Family.TROT_ATTELE, t.family());
        assertEquals(Family.PLAT, g.family());

        PredictionResult res = VectorEngine.predict(t, List.of(new HistoricalRace(g, Map.of(1, 1))));
        assertEquals(0, res.similarRaces());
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
    void encodeDecodeConserveLesValeursManquantes() {
        double[] v = {0.1, Double.NaN, 1.0};
        double[] back = VectorFeatureExtractor.decode(VectorFeatureExtractor.encode(v));
        assertEquals(0.1, back[0], 1e-5);
        assertTrue(Double.isNaN(back[1]));
        assertEquals(1.0, back[2], 1e-5);
    }
}
