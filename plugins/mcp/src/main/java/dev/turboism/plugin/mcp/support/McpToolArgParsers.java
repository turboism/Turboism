package dev.turboism.plugin.mcp.support;

import java.util.Map;

/**
 * Shared trimmed-string and scalar argument parsers for MCP tool implementations.
 *
 * <p>Blank strings are treated as absent ({@code null}) so optional trimmed fields share consistent
 * validation and {@link IllegalArgumentException} error messages without altering
 * {@link McpDomainSupport}'s non-trimming contracts.
 */
public final class McpToolArgParsers {

    private McpToolArgParsers() {}

    /**
     * Handles required trimmed text.
     *
     * @param args the args
     * @param key the key
     * @param maxLength the max length
     * @return the result
     */
    public static String requiredTrimmedText(final Map<String, Object> args, final String key, final int maxLength) {
        final String value = optionalTrimmedText(args, key, maxLength);
        if (value == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    /**
     * Handles optional trimmed text.
     *
     * @param args the args
     * @param key the key
     * @param maxLength the max length
     * @return the result
     */
    public static String optionalTrimmedText(final Map<String, Object> args, final String key, final int maxLength) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + maxLength);
        }
        return trimmed;
    }

    /**
     * Handles optional boolean.
     *
     * @param args the args
     * @param key the key
     * @param fallback the fallback
     * @return the result
     */
    public static boolean optionalBoolean(final Map<String, Object> args, final String key, final boolean fallback) {
        final Boolean value = optionalNullableBoolean(args, key);
        return value == null ? fallback : value.booleanValue();
    }

    /**
     * Handles optional nullable boolean.
     *
     * @param args the args
     * @param key the key
     * @return the result
     */
    public static Boolean optionalNullableBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(key + " must be a boolean");
    }

    /**
     * Handles optional non negative int.
     *
     * @param args the args
     * @param key the key
     * @param max the max
     * @return the result
     */
    public static Integer optionalNonNegativeInt(final Map<String, Object> args, final String key, final int max) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final int value = number.intValue();
        if (value < 0 || value > max) {
            throw new IllegalArgumentException(key + " must be between 0 and " + max);
        }
        return value;
    }

    /**
     * Handles optional float.
     *
     * @param args the args
     * @param key the key
     * @return the result
     */
    public static Float optionalFloat(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be finite");
        }
        return value;
    }
}
