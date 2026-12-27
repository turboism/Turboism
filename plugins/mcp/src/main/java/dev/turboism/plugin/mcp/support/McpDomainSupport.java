package dev.turboism.plugin.mcp.support;

import dev.turboism.plugin.mcp.domain.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.McpTransactionDomain;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Shared wire primitives for the transactional MCP domains: state-token comparison, encoded-size
 * accounting, argument validation, and the tool-result envelope.
 *
 * <p>Every write domain compares the state token it issued against the token it reads back. The
 * comparison keys are the wire contract: a domain that compares a different set either reports a
 * false stale rejection or admits a write against a changed document.</p>
 */
public final class McpDomainSupport {
    private static final String TARGETS = "targets";
    private static final String OBJECTS = "objects";
    private static final int ID_LIMIT = 4096;
    private static final String ART_MESH = "art_mesh";
    private static final String ART_PATH = "art_path";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String GLUE = "glue";
    private static final String PART = "part";
    private static final String ALIAS = "alias";

    /**
     * Handles add read targets.
     *
     * @param output the output
     * @param args the args
     * @param objects the objects
     */
    public static void addReadTargets(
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
     * @param a the a
     * @param b the b
     * @return the result
     */
    public static boolean sameScope(final Map<String, Object> a, final Map<String, Object> b) {
        return SCOPE_KEYS.stream().allMatch(key -> Objects.equals(a.get(key), b.get(key)));
    }

    /**
     * Returns the UTF-8 length of the strict JSON encoding of {@code value}.
     *
     * @param value the value
     * @return the result
     */
    public static int bytes(final Map<String, ?> value) {
        return Json.stringify(value).getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Returns {@code raw} as a string of at most {@code max} characters.
     *
     * <p>Rejects non-strings, blank text, over-long text, and any ISO control character. Callers rely
     * on this rejection to keep identifiers printable and bounded on the wire.</p>
     *
     * @throws IllegalArgumentException when {@code raw} violates any of those bounds
     * @param raw the raw
     * @param max the max
     * @return the result
     */
    public static String text(final Object raw, final int max) {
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
     * @param raw the raw
     * @return the result
     */
    public static double number(final Object raw) {
        if (!(raw instanceof Number value) || !Double.isFinite(value.doubleValue()))
            throw new IllegalArgumentException();
        return value.doubleValue();
    }

    /**
     * Returns {@code raw} as an exact 32-bit integer.
     *
     * @throws IllegalArgumentException when {@code raw} is not a number, or when its value is not an
     *     exact {@code int}
     * @param raw the raw
     * @return the result
     */
    public static int integer(final Object raw) {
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
     * @param output the output
     * @return the result
     */
    public static Map<String, Object> envelope(final Map<String, Object> output) {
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
     * @param failure the failure
     * @param fallback the fallback
     * @return the result
     */
    public static String errorCode(final RuntimeException failure, final String fallback) {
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

    /**
     * Validates that {@code raw} is a JSON object whose keys all belong to {@code allowedKeys}.
     *
     * @param raw the raw
     * @param label the label
     * @param allowedKeys the allowed keys
     * @return the result
     */
    public static Map<String, Object> requireObject(
            final Object raw, final String label, final Set<String> allowedKeys) {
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

    /**
     * Returns a required non-blank string up to 256 characters from {@code map}.
     *
     * @param map the map
     * @param key the key
     * @return the result
     */
    public static String requiredText(final Map<String, Object> map, final String key) {
        return requiredText(map, key, 256);
    }

    /**
     * Returns a required non-blank string up to {@code maxLength} characters from {@code map}.
     *
     * @param map the map
     * @param key the key
     * @param maxLength the max length
     * @return the result
     */
    public static String requiredText(final Map<String, Object> map, final String key, final int maxLength) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(key + " must be a non-blank string up to " + maxLength + " chars");
        }
        return value;
    }

    /**
     * Returns an optional non-blank string up to 256 characters from {@code map}, or {@code null} when absent.
     *
     * @param map the map
     * @param key the key
     * @return the result
     */
    public static String optionalText(final Map<String, Object> map, final String key) {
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

    /**
     * Returns a required finite {@code float} from {@code map} with an owner-prefixed error message.
     *
     * @param map the map
     * @param key the key
     * @param owner the owner
     * @return the result
     */
    public static float requiredFiniteFloat(final Map<String, Object> map, final String key, final String owner) {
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

    /**
     * Returns a required finite {@code double} from {@code map} with an owner-prefixed error message.
     *
     * @param map the map
     * @param key the key
     * @param owner the owner
     * @return the result
     */
    public static double requiredFiniteDouble(final Map<String, Object> map, final String key, final String owner) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(owner + "." + key + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(owner + "." + key + " must be finite");
        }
        return value;
    }

    /**
     * Resolves either a single {@code (kind, objectId)} target or a bounded {@code targets} list.
     *
     * @param args the args
     * @param maxTargets the max targets
     * @return the result
     */
    public static List<ParameterBindingTarget> resolveReadTargets(
            final Map<String, Object> args, final int maxTargets) {
        if (args.get(TARGETS) instanceof List<?> rawList) {
            if (rawList.isEmpty() || rawList.size() > maxTargets) {
                throw new IllegalArgumentException("targets must contain 1.." + maxTargets + " entries");
            }
            final List<ParameterBindingTarget> result = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> map)) throw new IllegalArgumentException("target must be an object");
                result.add(targetOf(map));
            }
            return result;
        }
        if (args.containsKey("kind") && args.containsKey("objectId")) {
            return List.of(targetOf(args));
        }
        throw new IllegalArgumentException("Specify either (kind + objectId) or targets");
    }

    /**
     * Parses a {@link ParameterBindingTarget} from a map containing {@code kind} and {@code objectId}.
     *
     * @param map the map
     * @return the result
     */
    public static ParameterBindingTarget targetOf(final Map<?, ?> map) {
        final String id = text(map.get("objectId"), ID_LIMIT);
        return switch (text(map.get("kind"), ID_LIMIT)) {
            case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case ART_PATH -> ParameterBindingTarget.artPath(new ArtPathId(id));
            case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            case GLUE -> ParameterBindingTarget.glue(new GlueId(id));
            case PART -> ParameterBindingTarget.part(new PartId(id));
            case ALIAS -> ParameterBindingTarget.alias(new AliasId(id));
            default -> throw new IllegalArgumentException("Unsupported kind: " + map.get("kind"));
        };
    }

    /**
     * Returns the MCP wire kind name for {@code type}.
     *
     * @param type the type
     * @return the result
     */
    public static String kindName(final ParameterBindingTargetType type) {
        return switch (type) {
            case ART_MESH -> ART_MESH;
            case ART_PATH -> ART_PATH;
            case WARP_DEFORMER -> WARP_DEFORMER;
            case ROTATION_DEFORMER -> ROTATION_DEFORMER;
            case GLUE -> GLUE;
            case PART -> PART;
            case ALIAS -> ALIAS;
        };
    }

    /**
     * Resolves the active authoring context and rejects mismatched optional {@code documentId}/{@code modelId}.
     *
     * @param context the context
     * @param args the args
     * @return the result
     */
    public static McpStoredAuthoringDomain.Context requireAuthoringScope(
            final Supplier<McpStoredAuthoringDomain.Context> context, final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !text(args.get("documentId"), ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new Stale();
        }
        if (args.containsKey("modelId")
                && !text(args.get("modelId"), ID_LIMIT).equals(current.binding().get("modelId"))) {
            throw new Stale();
        }
        return current;
    }

    /**
     * Wraps a preflight/runtime failure using {@link #errorCode(RuntimeException, String)} with {@code PREFLIGHT_FAILED}.
     *
     * @param failure the failure
     * @return the result
     */
    public static Map<String, Object> preflightFailureEnvelope(final RuntimeException failure) {
        final String code = errorCode(failure, "PREFLIGHT_FAILED");
        final String message = failure.getMessage() == null ? code : failure.getMessage();
        return McpWriteResults.envelope(Map.of("ok", false, "error", code, "message", message));
    }

    /**
     * Validates and extracts a bounded non-empty {@code operations} list of JSON object maps.
     *
     * @param args the args
     * @param maxOperations the max operations
     * @return the result
     */
    public static List<Map<String, Object>> requireBatchOperations(
            final Map<String, Object> args, final int maxOperations) {
        if (!(args.get("operations") instanceof List<?> rawOps) || rawOps.isEmpty() || rawOps.size() > maxOperations) {
            throw new IllegalArgumentException("operations must contain 1.." + maxOperations + " items");
        }
        final List<Map<String, Object>> ops = new ArrayList<>(rawOps.size());
        for (Object item : rawOps) {
            if (!(item instanceof Map<?, ?> raw)) {
                throw new IllegalArgumentException("Each operation must be an object");
            }
            // Validated MCP operation JSON objects always have String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> op = (Map<String, Object>) raw;
            ops.add(op);
        }
        return ops;
    }

    /**
     * Executes a batch of parsed operations in one Undo authoring transaction and formats the standard
     * batch result envelope.
     * @param <T> the parsed operation type
     * @param cubism the cubism
     * @param context the context
     * @param args the args
     * @param label the label
     * @param failurePrefix the failure prefix
     * @param ops the ops
     * @param applier the applier
     * @return the result
     */
    public static <T> Map<String, Object> executeBatchAuthoringTransaction(
            final CubismFacade cubism,
            final Supplier<McpStoredAuthoringDomain.Context> context,
            final Map<String, Object> args,
            final String label,
            final String failurePrefix,
            final List<T> ops,
            final BiConsumer<CubismModel, T> applier) {
        final int[] appliedCount = new int[1];
        final int[] currentIndex = new int[] {-1};
        final RuntimeException[] innerFailure = new RuntimeException[1];
        final var tx = McpTransactionDomain.executeOrJoin(
                cubism.authoringTransactions(), AuthoringTransactionOptions.of(label), () -> {
                    try {
                        final CubismModel model =
                                requireAuthoringScope(context, args).model();
                        for (int idx = 0; idx < ops.size(); idx++) {
                            currentIndex[0] = idx;
                            applier.accept(model, ops.get(idx));
                            appliedCount[0]++;
                        }
                        return Boolean.TRUE;
                    } catch (RuntimeException ex) {
                        innerFailure[0] = ex;
                        throw ex;
                    }
                });
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("ok", tx.successful());
        result.put("appliedCount", appliedCount[0]);
        result.put("transactionOutcome", tx.outcome().name());
        result.put("state", context.get().binding());
        if (!tx.successful()) {
            result.put(
                    "error",
                    innerFailure[0] != null
                            ? errorCode(innerFailure[0], tx.outcome().name())
                            : tx.outcome().name());
            final String detail = innerFailure[0] != null
                    ? "op[" + currentIndex[0] + "] "
                            + innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                    : tx.outcome().name();
            result.put("message", failurePrefix + " (" + tx.outcome().name() + "): " + detail);
        }
        return McpWriteResults.envelope(result);
    }

    /**
     * Returns an optional {@code boolean} from {@code map}, falling back to {@code fallback} when absent or null.
     *
     * @param map the map
     * @param key the key
     * @param fallback the fallback
     * @return the result
     */
    public static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        final Object raw = map.get(key);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    /**
     * Returns the failure message when non-blank, otherwise {@code fallback}.
     *
     * @param failure the failure
     * @param fallback the fallback
     * @return the result
     */
    public static String messageOf(final RuntimeException failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    /**
     * Wraps a Wave 1 authoring error payload in {@link McpWriteResults#envelope(Map)}.
     *
     * @param code the code
     * @param message the message
     * @return the result
     */
    public static Map<String, Object> wave1Error(final String code, final String message) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code, "message", message));
    }

    /**
     * Maps Wave 1 authoring domain exceptions to wire error envelopes using {@code UNAVAILABLE} and
     * {@code WRITE_FAILED} codes and domain-specific fallback messages.
     * @param failure the failure
     * @param notFoundFallback the not found fallback
     * @param unavailableFallback the unavailable fallback
     * @param invalidArgumentFallback the invalid argument fallback
     * @param writeFailedFallback the write failed fallback
     * @return the result
     */
    public static Map<String, Object> wave1Error(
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

    /**
     * Wraps an error payload using {@link McpWriteResults#toolResult(Map, boolean)}.
     *
     * @param code the code
     * @param message the message
     * @return the result
     */
    public static Map<String, Object> unsupportedError(final String code, final String message) {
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
     * @param failure the failure
     * @return the result
     */
    public static Map<String, Object> unsupportedError(final RuntimeException failure) {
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
    public static final class Stale extends IllegalStateException {
        /** Creates a new {@code Stale} instance. */
        public Stale() {}

        /**
         * Creates a new {@code Stale} instance.
         *
         * @param message the message
         */
        public Stale(final String message) {
            super(message);
        }
    }

    /** Signals that an MCP payload, entry, or work budget was exceeded. */
    public static final class Budget extends IllegalArgumentException {
        /** Creates a new {@code Budget} instance. */
        public Budget() {}

        /**
         * Creates a new {@code Budget} instance.
         *
         * @param message the message
         */
        public Budget(final String message) {
            super(message);
        }
    }
}
