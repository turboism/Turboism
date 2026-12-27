package dev.turboism.plugin.mcp.support;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * Shared string and scalar argument parsers for MCP tool implementations.
 *
 * <p>Optional extractors treat both missing keys and explicit {@code null} values uniformly as
 * absent, returning the caller's fallback, {@code null}, or {@link Optional#empty()}. Invalid
 * types, non-finite floating-point numbers, fractional or out-of-range integers, and out-of-bounds
 * values always throw {@link IllegalArgumentException} with the parameter key name in the message.
 *
 * <p>Trimmed-text helpers ({@link #requiredTrimmedText} and {@link #optionalTrimmedText}) treat
 * blank strings as absent, while non-trimming helpers ({@link #requiredNonBlankString},
 * {@link #requiredBoundedString}, {@link #optionalBoundedString}, {@link #optionalRawString})
 * preserve exact input characters without altering {@link McpDomainSupport}'s wire-level contracts.
 */
public final class McpToolArgParsers {

    private McpToolArgParsers() {}

    /**
     * Extracts a required trimmed non-blank string with no explicit maximum length.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the trimmed non-empty string
     */
    public static String requiredTrimmedText(final Map<?, ?> args, final String key) {
        return requiredTrimmedText(args, key, Integer.MAX_VALUE);
    }

    /**
     * Extracts a required trimmed non-blank string bounded by {@code maxLength}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param maxLength the maximum allowed trimmed length
     * @return the trimmed non-empty string
     */
    public static String requiredTrimmedText(final Map<?, ?> args, final String key, final int maxLength) {
        final String value = optionalTrimmedText(args, key, maxLength);
        if (value == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    /**
     * Extracts an optional trimmed string bounded by {@code maxLength}, returning {@code null} when
     * the key is missing, {@code null}, or blank.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param maxLength the maximum allowed trimmed length
     * @return the trimmed non-empty string, or {@code null} if absent or blank
     */
    public static String optionalTrimmedText(final Map<?, ?> args, final String key, final int maxLength) {
        final Object raw = getRaw(args, key);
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
     * Extracts a required non-blank string without trimming whitespace.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the raw non-blank string
     */
    public static String requiredNonBlankString(final Map<?, ?> args, final String key) {
        final Object raw = getRaw(args, key);
        if (raw == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-blank string");
        }
        return text;
    }

    /**
     * Extracts a required non-blank string whose length is within {@code [min, max]}, without
     * trimming whitespace.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param min the minimum allowed length
     * @param max the maximum allowed length
     * @return the raw non-blank string
     */
    public static String requiredBoundedString(final Map<?, ?> args, final String key, final int min, final int max) {
        final String text = requiredNonBlankString(args, key);
        if (text.length() < min || text.length() > max) {
            throw new IllegalArgumentException(key + " length must be between " + min + " and " + max);
        }
        return text;
    }

    /**
     * Extracts an optional non-blank string whose length is within {@code [min, max]}, without
     * trimming whitespace.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param min the minimum allowed length
     * @param max the maximum allowed length
     * @return an {@link Optional} containing the raw string, or empty if missing or {@code null}
     */
    public static Optional<String> optionalBoundedString(
            final Map<?, ?> args, final String key, final int min, final int max) {
        if (getRaw(args, key) == null) {
            return Optional.empty();
        }
        return Optional.of(requiredBoundedString(args, key, min, max));
    }

    /**
     * Extracts an optional raw (untrimmed) string bounded by {@code maxLength}, returning
     * {@code null} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param maxLength the maximum allowed length
     * @return the raw string, or {@code null} if missing or {@code null}
     */
    public static String optionalRawString(final Map<?, ?> args, final String key, final int maxLength) {
        final Object raw = getRaw(args, key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        if (text.length() > maxLength) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + maxLength);
        }
        return text;
    }

    /**
     * Extracts an optional raw (untrimmed) string bounded by {@code maxLength}, returning
     * {@code fallback} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param maxLength the maximum allowed length
     * @param fallback the value to return when missing or {@code null}
     * @return the raw string or {@code fallback}
     */
    public static String optionalRawString(
            final Map<?, ?> args, final String key, final int maxLength, final String fallback) {
        final String value = optionalRawString(args, key, maxLength);
        return value == null ? fallback : value;
    }

    /**
     * Extracts a required boolean value.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the boolean value
     */
    public static boolean requiredBoolean(final Map<?, ?> args, final String key) {
        final Boolean value = optionalNullableBoolean(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value.booleanValue();
    }

    /**
     * Extracts an optional boolean value, returning {@code fallback} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param fallback the fallback value
     * @return the boolean value or {@code fallback}
     */
    public static boolean optionalBoolean(final Map<?, ?> args, final String key, final boolean fallback) {
        final Boolean value = optionalNullableBoolean(args, key);
        return value == null ? fallback : value.booleanValue();
    }

    /**
     * Extracts an optional nullable boolean value, returning {@code null} when missing or
     * {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the boolean value or {@code null}
     */
    public static Boolean optionalNullableBoolean(final Map<?, ?> args, final String key) {
        final Object raw = getRaw(args, key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(key + " must be a boolean");
    }

    /**
     * Extracts a required exact 32-bit integer value.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the exact integer value
     */
    public static int requiredInt(final Map<?, ?> args, final String key) {
        final Integer value = optionalNullableInt(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return value.intValue();
    }

    /**
     * Extracts a required exact 32-bit integer value within {@code [min, max]}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param min the minimum allowed value (inclusive)
     * @param max the maximum allowed value (inclusive)
     * @return the exact integer value
     */
    public static int requiredInt(final Map<?, ?> args, final String key, final int min, final int max) {
        final int value = requiredInt(args, key);
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * Extracts an optional exact 32-bit integer value, returning {@code fallback} when missing or
     * {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param fallback the fallback value
     * @return the exact integer value or {@code fallback}
     */
    public static int optionalInt(final Map<?, ?> args, final String key, final int fallback) {
        final Integer value = optionalNullableInt(args, key);
        return value == null ? fallback : value.intValue();
    }

    /**
     * Extracts an optional exact 32-bit integer value within {@code [min, max]}, returning
     * {@code fallback} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param fallback the fallback value
     * @param min the minimum allowed value (inclusive)
     * @param max the maximum allowed value (inclusive)
     * @return the exact integer value or {@code fallback}
     */
    public static int optionalInt(
            final Map<?, ?> args, final String key, final int fallback, final int min, final int max) {
        final Integer value = optionalNullableInt(args, key);
        if (value == null) {
            return fallback;
        }
        final int parsed = value.intValue();
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return parsed;
    }

    /**
     * Extracts an optional nullable exact 32-bit integer value, returning {@code null} when missing
     * or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the exact integer value or {@code null}
     */
    public static Integer optionalNullableInt(final Map<?, ?> args, final String key) {
        final Object raw = getRaw(args, key);
        if (raw == null) {
            return null;
        }
        return exactInt(raw, key);
    }

    /**
     * Extracts an optional non-negative exact 32-bit integer value within {@code [0, max]},
     * returning {@code null} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param max the maximum allowed value (inclusive)
     * @return the integer value or {@code null}
     */
    public static Integer optionalNonNegativeInt(final Map<?, ?> args, final String key, final int max) {
        final Integer value = optionalNullableInt(args, key);
        if (value == null) {
            return null;
        }
        final int parsed = value.intValue();
        if (parsed < 0 || parsed > max) {
            throw new IllegalArgumentException(key + " must be between 0 and " + max);
        }
        return parsed;
    }

    /**
     * Extracts a required finite float value.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the finite float value
     */
    public static float requiredFloat(final Map<?, ?> args, final String key) {
        final Float value = optionalFloat(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        return value.floatValue();
    }

    /**
     * Extracts a required finite float value within {@code [min, max]}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param min the minimum allowed value (inclusive)
     * @param max the maximum allowed value (inclusive)
     * @return the finite float value
     */
    public static float requiredFloat(final Map<?, ?> args, final String key, final float min, final float max) {
        final float value = requiredFloat(args, key);
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * Extracts an optional finite float value, returning {@code null} when missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the finite float value or {@code null}
     */
    public static Float optionalFloat(final Map<?, ?> args, final String key) {
        final Object raw = getRaw(args, key);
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

    /**
     * Extracts an optional finite float value wrapped in {@link Optional}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return an {@link Optional} containing the finite float value, or empty if missing or
     *     {@code null}
     */
    public static Optional<Float> optionalFloatValue(final Map<?, ?> args, final String key) {
        return Optional.ofNullable(optionalFloat(args, key));
    }

    /**
     * Extracts a required finite double value.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the finite double value
     */
    public static double requiredDouble(final Map<?, ?> args, final String key) {
        final Double value = optionalNullableDouble(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value.doubleValue();
    }

    /**
     * Extracts an optional finite double value, returning {@code fallback} when missing or
     * {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param fallback the fallback value
     * @return the finite double value or {@code fallback}
     */
    public static double optionalDouble(final Map<?, ?> args, final String key, final double fallback) {
        final Double value = optionalNullableDouble(args, key);
        return value == null ? fallback : value.doubleValue();
    }

    /**
     * Extracts an optional nullable finite double value, returning {@code null} when missing or
     * {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @return the finite double value or {@code null}
     */
    public static Double optionalNullableDouble(final Map<?, ?> args, final String key) {
        final Object raw = getRaw(args, key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be finite");
        }
        return value;
    }

    /**
     * Extracts an optional non-negative finite double value, returning {@code fallback} when
     * missing or {@code null}.
     *
     * @param args the argument map (may be {@code null})
     * @param key the parameter key
     * @param fallback the fallback value
     * @return the non-negative finite double value or {@code fallback}
     */
    public static double optionalNonNegativeDouble(final Map<?, ?> args, final String key, final double fallback) {
        final Double value = optionalNullableDouble(args, key);
        if (value == null) {
            return fallback;
        }
        if (value.doubleValue() < 0.0) {
            throw new IllegalArgumentException(key + " must be non-negative");
        }
        return value.doubleValue();
    }

    private static Object getRaw(final Map<?, ?> args, final String key) {
        return args == null ? null : args.get(key);
    }

    private static int exactInt(final Object raw, final String key) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer) {
            return number.intValue();
        }
        if (raw instanceof Long longValue) {
            final long v = longValue.longValue();
            if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(key + " must be an integer");
            }
            return (int) v;
        }
        try {
            return new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
    }
}
