package com.fdc.quartesure.quartesurebackend.vector;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Objets du moteur vectoriel F2 (purs, sans dependance Spring). */
public final class VectorModels {

    private VectorModels() {
    }

    /** Familles de courses comparables entre elles : une famille par discipline (+ corde au plat < 1900 m). Filtre dur, jamais melangees. */
    public enum Family {
        TROT_ATTELE, TROT_MONTE, PLAT_CORDE, PLAT, HAIE, STEEPLECHASE, CROSS
    }

    /**
     * Une course vectorisee (etat connu avant le depart, aucune donnee d'arrivee).
     *
     * @param vector       6 blocs x 12 cases (ordre Cheval Perf) ; NaN = donnee manquante
     * @param slotNums     numPmu du cheval de chaque case (jamais utilise dans la similarite)
     * @param speedTop     numPmu classes par Speed Order >= (tous les partants avec statistique)
     * @param predictionTop numPmu classes par SafeTurf Prediction >=
     */
    public record RaceVector(
            String courseKey,
            LocalDate raceDate,
            Family family,
            int nbPartants,
            int horsStat,
            double[] vector,
            int[] slotNums,
            List<Integer> speedTop,
            List<Integer> predictionTop
    ) {
    }

    /** Resultat de l'extraction : soit une course, soit la raison du rejet. */
    public record Extraction(RaceVector race, String rejectedReason) {
    }

    /** Course historique + arrivee (numPmu -> place ; les chevaux non places sont absents). */
    public record HistoricalRace(RaceVector race, Map<Integer, Integer> finish) {
    }

    /** Resultat pour la case (le cheval) {@code slot}. */
    public record HorsePrediction(
            int numPmu,
            int slot,
            double score,
            double pTop1,
            double pTop3,
            double pTop4,
            /** Nombre de courses similaires ou cette case (rang Cheval Perf) a fini dans les 4 premiers */
            int votes,
            /** Memes votes ponderes par la similarite de chaque course */
            double weightedVotes
    ) {
    }

    /** top4Slots : cases (rangs Cheval Perf, 1 = premier) des 4 premiers de l arrivee de cette course. */
    public record SimilarRace(String courseKey, LocalDate raceDate, double similarity, List<Integer> top4Slots) {
    }

    public record PredictionResult(
            String courseKey,
            boolean eligible,
            String reason,
            int similarRaces,
            double averageSimilarity,
            List<HorsePrediction> ranking,
            List<SimilarRace> topSimilarRaces
    ) {
    }
}
