package com.fdc.quartesure.quartesurebackend.vector;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Objets du moteur vectoriel (purs, sans dependance Spring). */
public final class VectorModels {

    private VectorModels() {
    }

    /** Un cheval vectorise. Aucune donnee d'arrivee dans {@code vector}. */
    public record HorseVector(int numPmu, double[] vector, Double cote) {
    }

    /** Une course vectorisee (etat connu avant le depart). */
    public record RaceVector(
            String courseKey,
            LocalDate raceDate,
            String discipline,
            int distance,
            int nbPartants,
            double[] raceVector,
            List<HorseVector> horses,
            List<Integer> speedOrderOnly,
            List<Integer> predictionOrderOnly
    ) {
    }

    /** Course historique + etiquettes (numPmu -> place d'arrivee ; absent = hors arrivee connue). */
    public record HistoricalRace(RaceVector race, Map<Integer, Integer> finish) {
    }

    /** Resultat de la recherche pour un cheval. */
    public record HorsePrediction(
            int numPmu,
            double score,
            double pTop1,
            double pTop3,
            double pTop5,
            double neighbours
    ) {
    }

    public record SimilarRace(String courseKey, LocalDate raceDate, double similarity) {
    }

    public record PredictionResult(
            String courseKey,
            int similarRaces,
            int profilesAnalysed,
            double averageSimilarity,
            List<HorsePrediction> ranking,
            List<SimilarRace> topSimilarRaces
    ) {
    }
}
