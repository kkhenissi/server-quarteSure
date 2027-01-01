package com.fdc.quartesure.quartesurebackend.individual;

import java.util.Locale;
import java.util.regex.Pattern;

public final class StartingModeNormalizer {
    private static final Pattern AUTO = Pattern.compile("\\bauto[ -]?start\\b");
    private static final Pattern BACK = Pattern.compile(
            "\\brecul(?:er)?\\s+(?:de\\s+)?[1-9]\\d*\\s*m(?:ètres|etres|\\.)?\\b");

    public record Result(String mode, String source, boolean contradiction) {}

    public static Result normalize(String code, String conditions) {
        String text = conditions == null ? "" : conditions.toLowerCase(Locale.ROOT);
        boolean auto = AUTO.matcher(text).find();
        boolean back = BACK.matcher(text).find();
        boolean a = "A".equalsIgnoreCase(code);
        if (auto && back) return new Result("UNKNOWN", "CONDITIONS", true);
        if (back) return new Result("VOLTE", "CONDITIONS", a);
        if (auto) return new Result("AUTOSTART", "CONDITIONS", false);
        if (a) return new Result("AUTOSTART", "CODE", false);
        return new Result("UNKNOWN", code == null ? null : "CODE", false);
    }
}
