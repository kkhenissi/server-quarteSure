package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.*;

import java.util.*;

/**
 * Recherche de profils similaires et classement des chevaux.
 * Moteur pur : le corpus est fourni par l'appelant, deja restreint aux courses
 * anterieures a la course analysee (aucune fuite temporelle possible ici).
 */
public final class VectorEngine {

    /** Nombre de courses similaires retenues. */
    public static final int SIMILAR_RACES = 60;
    /** Nombre maximal de profils chevaux voisins retenus par cheval. */
    public static final int NEIGHBOURS = 150;
    /** Poids du prior (voisins fictifs a la frequence theorique) : evite les scores extremes sur peu de donnees. */
    static final double PRIOR_WEIGHT = 15;

    private VectorEngine() {
    }

    /** Similarite (0..1] = 1 / (1 + distance euclidienne ponderee). */
    static double similarity(double[] a, double[] b, double[] w) {
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            double d = (a[i] - b[i]) * w[i];
            s += d * d;
        }
        return 1.0 / (1.0 + Math.sqrt(s));
    }

    private record Scored(HistoricalRace race, double sim) {
    }

    public static PredictionResult predict(RaceVector target, List<HistoricalRace> corpus) {
        // 1) courses les plus proches
        List<Scored> scored = new ArrayList<>();
        for (HistoricalRace h : corpus) {
            if (h.race().courseKey().equals(target.courseKey()) || h.finish().isEmpty()) {
                continue;
            }
            scored.add(new Scored(h, similarity(target.raceVector(), h.race().raceVector(),
                    VectorFeatureExtractor.RACE_WEIGHTS)));
        }
        scored.sort((x, y) -> Double.compare(y.sim(), x.sim()));
        List<Scored> similar = scored.subList(0, Math.min(SIMILAR_RACES, scored.size()));

        double avgSim = similar.stream().mapToDouble(Scored::sim).average().orElse(0);
        List<SimilarRace> top = new ArrayList<>();
        int profiles = 0;
        for (int i = 0; i < similar.size(); i++) {
            Scored s = similar.get(i);
            profiles += s.race().race().horses().size();
            if (i < 10) {
                top.add(new SimilarRace(s.race().race().courseKey(), s.race().race().raceDate(), round(s.sim())));
            }
        }

        // 2) pour chaque cheval cible, voisins parmi les profils de ces courses
        double n = target.nbPartants();
        List<HorsePrediction> ranking = new ArrayList<>();
        for (HorseVector horse : target.horses()) {
            List<double[]> nb = new ArrayList<>(); // {poids, top1, top3, top5}
            for (Scored s : similar) {
                for (HorseVector hh : s.race().race().horses()) {
                    Integer pos = s.race().finish().get(hh.numPmu());
                    int p = pos == null ? 99 : pos;
                    double w = s.sim() * similarity(horse.vector(), hh.vector(),
                            VectorFeatureExtractor.HORSE_WEIGHTS);
                    nb.add(new double[]{w, p <= 1 ? 1 : 0, p <= 3 ? 1 : 0, p <= 5 ? 1 : 0});
                }
            }
            nb.sort((x, y) -> Double.compare(y[0], x[0]));
            List<double[]> used = nb.subList(0, Math.min(NEIGHBOURS, nb.size()));

            double sw = 0, s1 = 0, s3 = 0, s5 = 0;
            for (double[] u : used) {
                sw += u[0];
                s1 += u[0] * u[1];
                s3 += u[0] * u[2];
                s5 += u[0] * u[3];
            }
            // lissage vers la frequence theorique d'une course de n partants
            double wt = sw + PRIOR_WEIGHT;
            double p1 = (s1 + PRIOR_WEIGHT * Math.min(1, 1 / n)) / wt;
            double p3 = (s3 + PRIOR_WEIGHT * Math.min(1, 3 / n)) / wt;
            double p5 = (s5 + PRIOR_WEIGHT * Math.min(1, 5 / n)) / wt;
            double score = 100 * (0.3 * p1 + 0.4 * p3 + 0.3 * p5);
            ranking.add(new HorsePrediction(horse.numPmu(), round(score), round(p1), round(p3), round(p5), used.size()));
        }
        ranking.sort((a, b) -> Double.compare(b.score(), a.score()));

        return new PredictionResult(target.courseKey(), similar.size(), profiles,
                round(avgSim), ranking, top);
    }

    private static double round(double x) {
        return Math.round(x * 1000.0) / 1000.0;
    }
}
