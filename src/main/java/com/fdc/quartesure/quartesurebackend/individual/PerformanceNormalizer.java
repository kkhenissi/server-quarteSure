package com.fdc.quartesure.quartesurebackend.individual;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class PerformanceNormalizer {
    private static final Pattern TIME = Pattern.compile("(\\d{1,3})['’′]([0-5]\\d)[\"”″](\\d{2})");
    private static final Pattern GAP = Pattern.compile("(?:(\\d+(?:[.,]\\d+)?)\\s*L(?:\\s*(\\d+)/(\\d+))?|(\\d+)/(\\d+)\\s*L)");

    static BigDecimal seconds(String raw) {
        if (raw == null) return null;
        var m = TIME.matcher(raw.strip());
        if (!m.matches()) return null;
        int hundredths = Integer.parseInt(m.group(1)) * 6000
                + Integer.parseInt(m.group(2)) * 100 + Integer.parseInt(m.group(3));
        return hundredths == 0 ? null : BigDecimal.valueOf(hundredths, 2);
    }

    static BigDecimal lengths(String raw) {
        if (raw == null) return null;
        var m = GAP.matcher(raw.strip());
        if (!m.matches()) return null;
        BigDecimal base = m.group(1) == null ? BigDecimal.ZERO : new BigDecimal(m.group(1).replace(',', '.'));
        int i = m.group(1) == null ? 4 : 2;
        if (m.group(i) == null) return base;
        var denominator = new BigDecimal(m.group(i + 1));
        if (denominator.signum() == 0) return null;
        return base.add(new BigDecimal(m.group(i)).divide(denominator, 8, RoundingMode.HALF_UP));
    }

    static String label(String raw) {
        if (raw == null) return null;
        return Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    static void normalizeTiming(ChevalPerformance p, BigDecimal tolerance) {
        var time = seconds(p.getTimeRecord());
        var km = seconds(p.getMileageReduction());
        p.setTimeSeconds(time);
        p.setMileageSeconds(km);
        Integer covered = p.getDistanceCovered();
        Integer distance = p.getDistance();
        boolean invalidDistance = (covered != null && covered <= 0) || (distance != null && distance <= 0);
        String discipline = label(p.getDiscipline());
        boolean trot = "ATTELE".equals(discipline) || "MONTE".equals(discipline)
                || "TROT_ATTELE".equals(discipline) || "TROT_MONTE".equals(discipline);
        if (covered != null && distance != null && trot) {
            boolean negative = covered < distance;
            boolean suspicious = invalidDistance || negative || covered - distance > 100;
            p.setSetbackSuspicious(suspicious);
            if (!invalidDistance && !negative) p.setSetbackMeters(covered - distance);
        }
        BigDecimal primary = speed(1000, km);
        BigDecimal other = speed(covered, time);
        p.setMileageSpeedMps(primary);
        p.setIndividualSpeedMps(other);
        if (primary != null && other != null) {
            BigDecimal difference = primary.subtract(other).abs();
            p.setSpeedRelativeGap(difference.divide(primary, 10, RoundingMode.HALF_UP));
            p.setSpeedConflict(difference.compareTo(primary.multiply(tolerance)) > 0);
        }
        // Guardrails apply only to the selected speed, never to the observations.
        if (invalidDistance || Boolean.TRUE.equals(p.getSetbackSuspicious())
                || Boolean.TRUE.equals(p.getSpeedConflict()) || implausible(primary) || implausible(other)) return;
        if (primary != null || other != null) {
            p.setSpeedMps(primary != null ? primary : other);
            p.setSpeedSource(primary != null ? "MILEAGE_REDUCTION" : "TIME_RECORD");
        }
    }

    private static boolean implausible(BigDecimal speed) {
        return speed != null && (speed.doubleValue() < 5 || speed.doubleValue() > 25);
    }

    private static BigDecimal speed(Integer meters, BigDecimal seconds) {
        if (meters == null || meters <= 0 || seconds == null) return null;
        return BigDecimal.valueOf(meters).divide(seconds, 6, RoundingMode.HALF_UP);
    }
}
