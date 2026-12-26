package com.fdc.quartesure.quartesurebackend.vector;

import com.fdc.quartesure.quartesurebackend.vector.VectorModels.Family;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Objets du moteur F5 (purs, sans dependance Spring). F5 est independant de F4 : aucune classe F4 n'est modifiee. */
public final class VectorModelsF5 {

    private VectorModelsF5() {
    }

    public static final String FEATURE_VERSION = "F5";

    /** Blocs de caracteristiques : rang Speed, ecart de vitesse, rang poids, corde, recul, ferrure. */
    public enum Blk { S, G, W, C, R, F }

    /** STRICT : attele compare uniquement a des courses de meme mode de depart connu. EXPERIMENTAL : pas de filtre sur le mode. */
    public enum StartMode { STRICT, EXPERIMENTAL }

    /**
     * Course F5 : une ligne par index Cheval Perf (0 = CP1). NaN / null = valeur manquante ; un cheval hors statistique
     * a S et G a NaN (jamais un rang invente) et {@code horsStatIdx} vrai.
     */
    public record F5Race(
            String courseKey,
            LocalDate raceDate,
            Family family,
            int n,
            int horsStat,
            String startMode,
            String startModeSource,
            int[] nums,
            boolean[] horsStatIdx,
            EnumMap<Blk, double[]> num,
            String[] ferrure,
            Set<Blk> active,
            List<Integer> speedTop,
            Map<String, String> notes
    ) {
    }

    public record F5Extraction(F5Race race, String rejectedReason) {
    }

    /** Course historique F5 + arrivee (numPmu -> place, ex aequo = meilleure place du groupe). */
    public record F5Hist(F5Race race, Map<Integer, Integer> finish) {
    }

    /** Parametres de recherche (tous configurables, aucun n'est abaisse automatiquement). */
    public record F5Params(
            double theta,
            int kMax,
            int kMin,
            double covBlock,
            double covGlobal,
            double epsilon,
            StartMode startMode,
            Map<Blk, Double> weightOverride
    ) {
        public static F5Params defaults() {
            return new F5Params(0.88, 10, 3, 0.80, 0.85, 0.05, StartMode.STRICT, Map.of());
        }

        public F5Params with(double theta, int kMax) {
            return new F5Params(theta, kMax, kMin, covBlock, covGlobal, epsilon, startMode, weightOverride);
        }
    }

    /** Echelles P90 par famille et bloc ; source = CALIBRATION ou DEFAUT (echelle nulle / echantillon insuffisant). */
    public record F5Scales(Map<String, Double> sigma, Map<String, String> source, int calibrationRaces, LocalDate calibrationUntil) {
    }

    public record F5Horse(int numPmu, int cp, double score, int top4Count, int top3Count, int wins) {
    }

    public record F5Neighbour(String courseKey, LocalDate raceDate, double similarity, double coverage,
                              Map<String, Double> blocks, List<Integer> top4Cp,
                              Map<String, List<Object>> vector) {
    }

    /**
     * status : OK | ABSTENTION | NON_VECTORISABLE. {@code funnel} chiffre chaque filtre (candidates, meme famille,
     * mode de depart, hors statistique, couverture, similarite) pour expliquer une abstention.
     */
    public record F5Result(
            String courseKey,
            String status,
            String reason,
            String startModeConfig,
            String startMode,
            Map<String, Integer> funnel,
            int retained,
            double avgSimilarity,
            double minSimilarity,
            double avgCoverage,
            List<String> activeBlocks,
            List<F5Horse> ranking,
            List<Integer> top4,
            List<F5Neighbour> neighbours,
            Map<String, String> temporal,
            /** Vecteur de la course analysee, une valeur par index CP (null = manquante / hors statistique) */
            Map<String, List<Object>> vector
    ) {
    }
}
