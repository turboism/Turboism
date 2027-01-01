package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.math.BigDecimal;
import java.util.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Domain-layer batch authoring scope and transaction helpers. */
public final class McpAuthoringBatchSupport {

    private McpAuthoringBatchSupport() {}

    /**
     * Resolves the active authoring context and rejects mismatched optional {@code documentId}/{@code modelId}.
     *
     * @param context the context supplier
     * @param args the tool arguments
     * @return the validated authoring context
     */
    public static McpStoredAuthoringDomain.Context requireAuthoringScope(
            final Supplier<McpStoredAuthoringDomain.Context> context, final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), McpDomainSupport.ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new McpDomainSupport.Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), McpDomainSupport.ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
        return current;
    }

    /**
     * Executes a batch of parsed operations in one Undo authoring transaction and formats the standard
     * batch result envelope.
     *
     * @param <T> the parsed operation type
     * @param cubism the Cubism facade
     * @param context the authoring context supplier
     * @param args the tool arguments
     * @param label the Undo transaction label
     * @param failurePrefix the failure message prefix
     * @param ops the parsed operations
     * @param applier the per-operation applier
     * @return the standard MCP write result envelope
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
                            ? McpDomainSupport.errorCode(
                                    innerFailure[0], tx.outcome().name())
                            : tx.outcome().name());
            final String detail = innerFailure[0] != null
                    ? "op[" + currentIndex[0] + "] "
                            + innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                    : tx.outcome().name();
            result.put("message", failurePrefix + " (" + tx.outcome().name() + "): " + detail);
        }
        return McpWriteResults.envelope(result);
    }

    static KeyformGrid keyformGrid(Object snapshot) {
        var grid = new KeyformGrid();
        if (snapshot instanceof ArtMeshAuthoringSnapshot mesh) {
            mesh.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            mesh.cells().forEach(c -> grid.cell(c.formGuid(), tupleMesh(c.coordinates())));
            mesh.morphKeys().forEach(m -> {
                grid.references.merge(m.formGuid(), 1, Integer::sum);
                grid.morphForms.add(m.formGuid());
            });
        } else if (snapshot instanceof ArtPathAuthoringSnapshot artPath) {
            artPath.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            artPath.cells().forEach(c -> grid.cell(c.formGuid(), tupleArtPath(c.coordinates())));
            artPath.morphKeys().forEach(m -> {
                grid.references.merge(m.formGuid(), 1, Integer::sum);
                grid.morphForms.add(m.formGuid());
            });
        } else if (snapshot instanceof WarpAuthoringSnapshot warp) {
            warp.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            warp.cells().forEach(c -> grid.cell(c.formGuid(), tupleWarp(c.coordinates())));
        } else if (snapshot instanceof RotationAuthoringSnapshot rotation) {
            rotation.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            rotation.cells().forEach(c -> grid.cell(c.formGuid(), tupleRotation(c.coordinates())));
        } else if (snapshot instanceof GlueAuthoringSnapshot glue) {
            glue.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            glue.cells().forEach(c -> grid.cell(c.formGuid(), tupleGlue(c.coordinates())));
        } else if (snapshot instanceof PartAuthoringSnapshot part) {
            part.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            part.cells().forEach(c -> grid.cell(c.formGuid(), tuplePart(c.coordinates())));
            part.morphKeys().forEach(m -> {
                grid.references.merge(m.formGuid(), 1, Integer::sum);
                grid.morphForms.add(m.formGuid());
            });
        } else if (snapshot instanceof AliasAuthoringSnapshot alias) {
            alias.axes().forEach(a -> grid.axis(a.parameterGuid(), a.defaultValue(), a.keys()));
            alias.cells().forEach(c -> grid.cell(c.formGuid(), tupleAlias(c.coordinates())));
            alias.morphKeys().forEach(m -> {
                grid.references.merge(m.formGuid(), 1, Integer::sum);
                grid.morphForms.add(m.formGuid());
            });
        } else throw new IllegalArgumentException("Unsupported stored snapshot");
        grid.validate();
        return grid;
    }

    /**
     * Snapshot rules only, not host/version/permission/transaction admission.
     *
     * @param snapshot snapshot
     * @return result of eligibility
     */
    static List<Map<String, Object>> keyformEligibility(Object snapshot) {
        List<String> forms;
        if (snapshot instanceof ArtMeshAuthoringSnapshot mesh)
            forms = mesh.forms().stream()
                    .map(ArtMeshAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof ArtPathAuthoringSnapshot artPath)
            forms = artPath.forms().stream()
                    .map(ArtPathAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof WarpAuthoringSnapshot warp)
            forms = warp.forms().stream()
                    .map(WarpAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof RotationAuthoringSnapshot rotation)
            forms = rotation.forms().stream()
                    .map(RotationAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof GlueAuthoringSnapshot glue)
            forms = glue.forms().stream()
                    .map(GlueAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof PartAuthoringSnapshot part)
            forms = part.forms().stream()
                    .map(PartAuthoringSnapshot.Form::formGuid)
                    .toList();
        else if (snapshot instanceof AliasAuthoringSnapshot alias)
            forms = alias.forms().stream()
                    .map(AliasAuthoringSnapshot.Form::formGuid)
                    .toList();
        else throw new IllegalArgumentException("Unsupported stored snapshot");
        KeyformGrid valid;
        String failure = null;
        try {
            valid = keyformGrid(snapshot);
        } catch (KeyformGridRejected rejected) {
            valid = null;
            failure = rejected.code;
        }
        final KeyformGrid grid = valid;
        final String problem = failure;
        return forms.stream()
                .map(guid -> {
                    String reason = grid == null ? problem : grid.rejection(guid);
                    return Map.<String, Object>of(
                            "kind",
                            "ordinary_write_eligibility",
                            "formGuid",
                            guid,
                            "snapshotEligible",
                            reason == null,
                            "reason",
                            reason == null ? "INDEPENDENT_NON_DEFAULT_ORDINARY" : reason,
                            "hostWriteAdmission",
                            "UNPROVEN");
                })
                .toList();
    }

    static final class KeyformGridRejected extends IllegalArgumentException {
        final String code;

        KeyformGridRejected(String code) {
            super(code);
            this.code = code;
        }
    }

    /** Exact declared defaults and independent cell references, never nearest/first-key inference. */
    static final class KeyformGrid {
        final Map<String, Float> defaults = new HashMap<>();
        final Map<Map<String, Float>, String> cells = new HashMap<>();
        final Map<String, Integer> references = new HashMap<>();
        final Set<String> edited = new HashSet<>();
        final Set<String> morphForms = new HashSet<>();
        String defaultForm;

        void axis(String guid, float defaultValue, List<Float> keys) {
            if (!keys.contains(defaultValue)
                    || new HashSet<>(keys).size() != keys.size()
                    || defaults.putIfAbsent(guid, defaultValue) != null)
                throw new KeyformGridRejected("MISSING_DEFAULT_KEY_OR_AMBIGUOUS_AXIS");
        }

        void cell(String guid, Map<String, Float> tuple) {
            if (cells.putIfAbsent(tuple, guid) != null) throw new KeyformGridRejected("DUPLICATE_CELL_TUPLE");
            references.merge(guid, 1, Integer::sum);
        }

        void validate() {
            defaultForm = cells.get(defaults);
            if (defaultForm == null) throw new KeyformGridRejected("MISSING_EXACT_DEFAULT_CELL");
            if (references.get(defaultForm) != 1) throw new KeyformGridRejected("SHARED_OR_MORPH_DEFAULT_FORM");
        }

        String rejection(String guid) {
            if (guid.equals(defaultForm)) return "DEFAULT_FORM";
            if (morphForms.contains(guid)) return "MORPH_REFERENCED_FORM";
            int referencesCount = references.getOrDefault(guid, 0);
            if (referencesCount == 0) return "NO_ORDINARY_CELL";
            if (referencesCount != 1) return "SHARED_FORM";
            return null;
        }

        String target(Map<String, Object> edit, Map<String, Float> coordinates) {
            String guid = keyformText(edit.get("formGuid"));
            if (!coordinates.keySet().equals(defaults.keySet())
                    || !guid.equals(cells.get(coordinates))
                    || rejection(guid) != null
                    || !edited.add(guid))
                throw new IllegalArgumentException(
                        "Incomplete, missing, shared, default, morph or duplicate form target");
            return guid;
        }
    }

    private static Map<String, Float> tupleMesh(List<ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tupleArtPath(List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tupleWarp(List<WarpAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tupleRotation(List<RotationAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tupleGlue(List<GlueAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tuplePart(List<PartAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    private static Map<String, Float> tupleAlias(List<AliasAuthoringSnapshot.Coordinate> coordinates) {
        var tuple = new HashMap<String, Float>();
        coordinates.forEach(c -> put(tuple, c.parameterGuid(), c.value()));
        return Map.copyOf(tuple);
    }

    static Map<String, Float> keyformCoordinates(Object raw) {
        var result = new LinkedHashMap<String, Float>();
        for (Object value : keyformList(raw, 64)) {
            var c = keyformFields(value, "parameterGuid", "value");
            put(result, keyformText(c.get("parameterGuid")), keyformKeyNumber(c.get("value")));
        }
        return Collections.unmodifiableMap(result);
    }

    private static void put(Map<String, Float> tuple, String guid, float value) {
        if (tuple.putIfAbsent(guid, value) != null) throw new IllegalArgumentException("Duplicate axis");
    }

    static List<Point2> keyformPoints(Object raw) {
        var result = new ArrayList<Point2>();
        for (Object value : keyformList(raw, McpKeyformWritePlan.MAX_POINTS)) {
            var p = keyformFields(value, "x", "y");
            result.add(new Point2(keyformNumber(p.get("x")), keyformNumber(p.get("y"))));
        }
        return List.copyOf(result);
    }

    static int keyformPointBudget(int previous, int count) {
        if (previous + count > McpKeyformWritePlan.MAX_POINTS)
            throw new IllegalArgumentException("Write point budget exceeded");
        return previous + count;
    }

    static List<?> keyformList(Object raw, int max) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > max)
            throw new IllegalArgumentException("Invalid or excessive list");
        return list;
    }

    static Map<String, Object> keyformFields(Object raw, String... fields) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(fields)))
            throw new IllegalArgumentException("Missing or unknown field");
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    static String keyformText(Object raw) {
        if (!(raw instanceof String value) || value.isBlank() || value.length() > 4096)
            throw new IllegalArgumentException("Invalid identity");
        return value;
    }

    static float keyformNumber(Object raw) {
        if (!(raw instanceof Number number)) throw new IllegalArgumentException("Expected numeric coordinate");
        float result = number.floatValue();
        if (!Float.isFinite(result)) throw new IllegalArgumentException("Nonfinite coordinate");
        return result;
    }

    static float keyformKeyNumber(Object raw) {
        float result = keyformNumber(raw);
        Number number = (Number) raw;
        // A distinct JSON tuple must not silently round onto another declared native float key.
        if (new BigDecimal(number.toString()).compareTo(new BigDecimal(Float.toString(result))) != 0)
            throw new IllegalArgumentException("Coordinate must round-trip through native float text");
        return result;
    }

    static boolean keyformBool(Object raw) {
        if (!(raw instanceof Boolean value)) throw new IllegalArgumentException("Expected boolean");
        return value;
    }
}
