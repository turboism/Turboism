package dev.turboism.plugin.mcp;

import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Shared wire primitives for the transactional MCP domains: state-token comparison, encoded-size
 * accounting, argument validation, and the tool-result envelope.
 *
 * <p>Every write domain compares the state token it issued against the token it reads back. The
 * comparison keys are the wire contract: a domain that compares a different set either reports a
 * false stale rejection or admits a write against a changed document.</p>
 */
final class McpDomainSupport {
    private static final String TARGETS = "targets";
    private static final String OBJECTS = "objects";

    static void addReadTargets(
            final Map<String, Object> output, final Map<String, Object> args, final List<Map<String, Object>> objects) {
        if (args.containsKey(TARGETS)) output.put(OBJECTS, List.copyOf(objects));
        else output.putAll(objects.iterator().next());
    }

    /**
     * State-token keys that identify the document, the model, and the history position a write was
     * planned against.
     */
    private static final List<String> SCOPE_KEYS =
            List.of("documentId", "modelId", "historyGeneration", "historyDocumentBinding", "historyManagerBinding");

    private McpDomainSupport() {}

    /**
     * Returns {@code true} when {@code a} and {@code b} agree on every {@link #SCOPE_KEYS} member.
     * A key absent from both tokens compares equal.
     */
    static boolean sameScope(final Map<String, Object> a, final Map<String, Object> b) {
        return SCOPE_KEYS.stream().allMatch(key -> Objects.equals(a.get(key), b.get(key)));
    }

    /** Returns the UTF-8 length of the strict JSON encoding of {@code value}. */
    static int bytes(final Map<String, ?> value) {
        return Json.stringify(value).getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Returns {@code raw} as a string of at most {@code max} characters.
     *
     * <p>Rejects non-strings, blank text, over-long text, and any ISO control character. Callers rely
     * on this rejection to keep identifiers printable and bounded on the wire.</p>
     *
     * @throws IllegalArgumentException when {@code raw} violates any of those bounds
     */
    static String text(final Object raw, final int max) {
        if (!(raw instanceof String s)
                || s.isBlank()
                || s.length() > max
                || s.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return s;
    }

    /**
     * Returns {@code raw} as a finite double.
     *
     * @throws IllegalArgumentException when {@code raw} is not a finite number
     */
    static double number(final Object raw) {
        if (!(raw instanceof Number value) || !Double.isFinite(value.doubleValue()))
            throw new IllegalArgumentException();
        return value.doubleValue();
    }

    /**
     * Returns {@code raw} as an exact 32-bit integer.
     *
     * @throws IllegalArgumentException when {@code raw} is not a number, or when its value is not an
     *     exact {@code int}
     */
    static int integer(final Object raw) {
        if (!(raw instanceof Number number)) throw new IllegalArgumentException();
        try {
            return new BigDecimal(number.toString()).intValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    /**
     * Wraps {@code output} as an MCP tool result whose error flag follows the {@code ok} member.
     *
     * <p>Member order stays fixed so the encoded envelope is stable across runs.</p>
     */
    static Map<String, Object> envelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return McpSchemas.immutableMap(
                McpSchemas.entry(
                        "content",
                        List.of(McpSchemas.immutableMap(
                                McpSchemas.entry("type", "text"), McpSchemas.entry("text", Json.stringify(safe))))),
                McpSchemas.entry("structuredContent", safe),
                McpSchemas.entry("isError", !Boolean.TRUE.equals(safe.get("ok"))));
    }

    /**
     * Maps standard MCP domain runtime exceptions to wire error codes, evaluating shared stale and
     * budget exceptions before {@link IllegalArgumentException} and {@link IllegalStateException}.
     */
    static String errorCode(final RuntimeException failure, final String fallback) {
        if (failure instanceof Stale) return "STALE_STATE";
        if (failure instanceof Budget) return "BUDGET_EXCEEDED";
        if (failure instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return fallback;
    }

    /** Validates that {@code raw} is a JSON object whose keys all belong to {@code allowedKeys}. */
    static Map<String, Object> requireObject(final Object raw, final String label, final Set<String> allowedKeys) {
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !allowedKeys.contains(key)) {
                throw new IllegalArgumentException("Unknown field in " + label + ": " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    /** Returns a required non-blank string up to 256 characters from {@code map}. */
    static String requiredText(final Map<String, Object> map, final String key) {
        return requiredText(map, key, 256);
    }

    /** Returns a required non-blank string up to {@code maxLength} characters from {@code map}. */
    static String requiredText(final Map<String, Object> map, final String key, final int maxLength) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(key + " must be a non-blank string up to " + maxLength + " chars");
        }
        return value;
    }

    /** Returns an optional non-blank string up to 256 characters from {@code map}, or {@code null} when absent. */
    static String optionalText(final Map<String, Object> map, final String key) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        return requiredText(map, key);
    }

    /** Returns a required non-negative integer value as {@code long} from {@code map}. */
    static long requiredLong(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final double asDouble = number.doubleValue();
        if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || number.longValue() < 0L) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return number.longValue();
    }

    /** Returns a required finite {@code float} from {@code map} with an owner-prefixed error message. */
    static float requiredFiniteFloat(final Map<String, Object> map, final String key, final String owner) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(owner + "." + key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(owner + "." + key + " must be finite");
        }
        return value;
    }

    /** Returns an optional {@code boolean} from {@code map}, falling back to {@code fallback} when absent or null. */
    static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        final Object raw = map.get(key);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    /** Returns the failure message when non-blank, otherwise {@code fallback}. */
    static String messageOf(final RuntimeException failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    /** Wraps a Wave 1 authoring error payload in {@link McpWriteResults#envelope(Map)}. */
    static Map<String, Object> wave1Error(final String code, final String message) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code, "message", message));
    }

    /**
     * Maps Wave 1 authoring domain exceptions to wire error envelopes using {@code UNAVAILABLE} and
     * {@code WRITE_FAILED} codes and domain-specific fallback messages.
     */
    static Map<String, Object> wave1Error(
            final RuntimeException failure,
            final String notFoundFallback,
            final String unavailableFallback,
            final String invalidArgumentFallback,
            final String writeFailedFallback) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) {
            return wave1Error("NO_ACTIVE_MODEL", "No active model document");
        }
        if (failure instanceof Stale) {
            return wave1Error("STALE_STATE", "Document, model, or history state changed; rediscover.");
        }
        if (failure instanceof NoSuchElementException) {
            return wave1Error("NOT_FOUND", messageOf(failure, notFoundFallback));
        }
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException) {
            return wave1Error("PERMISSION_DENIED", "Model read/write permission is required");
        }
        if (failure instanceof UnsupportedOperationException) {
            return wave1Error("UNAVAILABLE", messageOf(failure, unavailableFallback));
        }
        if (failure instanceof IllegalArgumentException) {
            return wave1Error("INVALID_ARGUMENT", messageOf(failure, invalidArgumentFallback));
        }
        return wave1Error("WRITE_FAILED", messageOf(failure, writeFailedFallback));
    }

    /** Wraps an error payload using {@link McpWriteResults#toolResult(Map, boolean)}. */
    static Map<String, Object> unsupportedError(final String code, final String message) {
        return McpWriteResults.toolResult(
                McpSchemas.linked(
                        McpSchemas.entry("ok", false),
                        McpSchemas.entry("error", code),
                        McpSchemas.entry("message", message)),
                true);
    }

    /**
     * Maps Wave 1 authoring exceptions for MotionSync and EffectParameterGroups using
     * {@code UNSUPPORTED} and {@code FAILED} codes.
     */
    static Map<String, Object> unsupportedError(final RuntimeException failure) {
        final String code;
        if (failure instanceof CubismPermissionException) {
            code = "PERMISSION_DENIED";
        } else if (failure instanceof UnsupportedOperationException) {
            code = "UNSUPPORTED";
        } else if (failure instanceof NoSuchElementException) {
            code = "NOT_FOUND";
        } else if (failure instanceof IllegalArgumentException) {
            code = "INVALID_ARGUMENT";
        } else {
            code = "FAILED";
        }
        return unsupportedError(code, McpJsonSupport.safeMessage(failure));
    }

    /** Signals that a document, model, history revision, or retained snapshot changed. */
    static final class Stale extends IllegalStateException {
        Stale() {}

        Stale(final String message) {
            super(message);
        }
    }

    /** Signals that an MCP payload, entry, or work budget was exceeded. */
    static final class Budget extends IllegalArgumentException {
        Budget() {}

        Budget(final String message) {
            super(message);
        }
    }
}
