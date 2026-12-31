package dev.turboism.plugin.skinningweighttools.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pure parsers and validators for Skinning Weight Workbench text fields.
 */
public final class SkinningInputParser {

    private static final int MAX_RANGE_EXPANSION = 100_000;

    private SkinningInputParser() {}

    /**
     * Parses an optional vertex index list supporting comma/whitespace separation and inclusive
     * ranges (e.g. {@code "0, 1, 4-8"}).
     *
     * @param raw user input string, may be blank or {@code null}
     * @return deduplicated ordered list of non-negative vertex indices
     * @throws IllegalArgumentException if any token is malformed, negative, or exceeds range bounds
     */
    public static List<Integer> parseVertexIndices(final String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        final Set<Integer> indices = new LinkedHashSet<>();
        final String[] tokens = raw.trim().split("[,;\\s]+");
        for (final String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            final int dash = token.indexOf('-');
            if (dash > 0) {
                final String startStr = token.substring(0, dash);
                final String endStr = token.substring(dash + 1);
                if (endStr.contains("-")) {
                    throw new IllegalArgumentException("Invalid vertex range token: " + token);
                }
                final int start = parseNonNegativeInt(startStr, token);
                final int end = parseNonNegativeInt(endStr, token);
                if (end < start) {
                    throw new IllegalArgumentException("Vertex range end must be >= start: " + token);
                }
                if ((long) end - start + 1L > MAX_RANGE_EXPANSION) {
                    throw new IllegalArgumentException("Vertex range is too large: " + token);
                }
                for (int i = start; i <= end; i++) {
                    indices.add(i);
                }
            } else {
                indices.add(parseNonNegativeInt(token, token));
            }
        }
        return List.copyOf(indices);
    }

    /**
     * Parses an optional explicit Glue mapping specification. Each non-blank entry must have the
     * form {@code sourceGlueId=targetGlueId} or {@code sourceGlueId -> targetGlueId}, separated by
     * newlines, commas, or semicolons.
     *
     * @param raw user input string, may be blank or {@code null}
     * @return ordered immutable map of source Glue ID to target Glue ID
     * @throws IllegalArgumentException if any entry is malformed or has a blank key/value
     */
    public static Map<String, String> parseGlueMapping(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        final Map<String, String> mapping = new LinkedHashMap<>();
        final String[] entries = raw.split("[\\r\\n,;]+");
        for (final String entry : entries) {
            final String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            final String separator;
            if (trimmed.contains("->")) {
                separator = "->";
            } else if (trimmed.contains("=")) {
                separator = "=";
            } else {
                throw new IllegalArgumentException("Expected 'sourceGlueId=targetGlueId': " + trimmed);
            }
            final int idx = trimmed.indexOf(separator);
            final String src = trimmed.substring(0, idx).trim();
            final String dst = trimmed.substring(idx + separator.length()).trim();
            if (src.isEmpty() || dst.isEmpty() || dst.contains("=") || dst.contains("->")) {
                throw new IllegalArgumentException("Invalid Glue mapping entry: " + trimmed);
            }
            mapping.put(src, dst);
        }
        return Map.copyOf(mapping);
    }

    /**
     * Parses an optional finite float value (such as {@code mirrorAxis}).
     *
     * @param raw user input string
     * @return parsed finite float, or empty when blank
     * @throws IllegalArgumentException if non-blank and not a finite float
     */
    public static Optional<Float> parseOptionalFiniteFloat(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        final float value;
        try {
            value = Float.parseFloat(raw.trim());
        } catch (final NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid float value: " + raw.trim(), ex);
        }
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("Float value must be finite: " + raw.trim());
        }
        return Optional.of(value);
    }

    /**
     * Parses a non-negative finite float value (such as {@code tolerance}).
     *
     * @param raw user input string
     * @param fieldName logical field name for error reporting
     * @return finite float {@code >= 0}
     * @throws IllegalArgumentException if blank, non-finite, or negative
     */
    public static float parseNonNegativeFloat(final String raw, final String fieldName) {
        final float value = parseOptionalFiniteFloat(raw)
                .orElseThrow(() -> new IllegalArgumentException(fieldName + " must not be blank"));
        if (value < 0.0F) {
            throw new IllegalArgumentException(fieldName + " must be >= 0: " + value);
        }
        return value;
    }

    /**
     * Parses a finite cutoff threshold in {@code [0, 1]}.
     *
     * @param raw user input string
     * @return finite float in {@code [0, 1]}
     * @throws IllegalArgumentException if blank, non-finite, or outside {@code [0, 1]}
     */
    public static float parseCutoff(final String raw) {
        final float value = parseOptionalFiniteFloat(raw)
                .orElseThrow(() -> new IllegalArgumentException("cutoff must not be blank"));
        if (value < 0.0F || value > 1.0F) {
            throw new IllegalArgumentException("cutoff must be within [0, 1]: " + value);
        }
        return value;
    }

    /**
     * Parses a positive integer {@code >= 1} (such as {@code maxInfluences}).
     *
     * @param raw user input string
     * @param fieldName logical field name for error reporting
     * @return positive integer
     * @throws IllegalArgumentException if blank, malformed, or {@code < 1}
     */
    public static int parsePositiveInt(final String raw, final String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        final int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (final NumberFormatException ex) {
            throw new IllegalArgumentException(fieldName + " must be an integer: " + raw.trim(), ex);
        }
        if (value < 1) {
            throw new IllegalArgumentException(fieldName + " must be >= 1: " + value);
        }
        return value;
    }

    /**
     * Parses a comma/newline/whitespace-separated list of non-blank IDs.
     *
     * @param raw user input string
     * @return deduplicated ordered list of IDs
     */
    public static List<String> parseIdList(final String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        final Set<String> ids = new LinkedHashSet<>();
        for (final String token : raw.split("[\\r\\n,;\\s]+")) {
            final String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                ids.add(trimmed);
            }
        }
        return new ArrayList<>(ids);
    }

    private static int parseNonNegativeInt(final String value, final String fullToken) {
        final int parsed;
        try {
            parsed = Integer.parseInt(value.trim());
        } catch (final NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid vertex index: " + fullToken, ex);
        }
        if (parsed < 0) {
            throw new IllegalArgumentException("Vertex index must be >= 0: " + fullToken);
        }
        return parsed;
    }
}
