package dev.turboism.plugin.acp.protocol;

import java.util.Locale;
import java.util.Map;

/** Maps runtime thinking-level identifiers to the short labels the composer menu shows. */
final class NativeThinkingLevels {
    private static final Map<String, String> LABELS = Map.of(
            "off", "Off",
            "minimal", "Minimal",
            "low", "Low",
            "medium", "Medium",
            "high", "High",
            "xhigh", "X-High",
            "max", "Max");

    private NativeThinkingLevels() {}

    /** Falls back to a capitalized identifier so a new runtime level needs no client change. */
    static String label(final String level) {
        final String key = level.strip().toLowerCase(Locale.ROOT);
        final String known = LABELS.get(key);
        if (known != null) return known;
        if (key.isEmpty()) return "";
        return Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }
}
