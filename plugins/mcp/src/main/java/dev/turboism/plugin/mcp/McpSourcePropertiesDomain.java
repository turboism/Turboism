package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.function.Supplier;

/** Direct batched source-property and appearance reads and writes in one Undo transaction. */
final class McpSourcePropertiesDomain {
    static final String READ = "turboism.authoring.properties.read";
    static final String WRITE = "turboism.authoring.properties.write";
    static final String RESULT = "turboism.authoring.properties.result";

    private static final int MAX_TARGETS = 64;
    private static final int ID_LIMIT = 4096;
    private static final int MIN_DRAW_ORDER = 0;
    private static final int MAX_DRAW_ORDER = 1000;
    private static final float MIN_OPACITY = 0.0F;
    private static final float MAX_OPACITY = 1.0F;
    private static final Set<String> KINDS = Set.of("art_mesh", "warp_deformer", "rotation_deformer");

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpSourcePropertiesDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final McpAuthoringSnapshotStore ignoredSnapshots,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpSourcePropertiesSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpSourcePropertiesSchemas.writeDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "source_properties_batch",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batched source property and appearance edits for ArtMeshes and Deformers in one Undo transaction."))),
                        execution,
                        this::write)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            final List<TargetRef> targets = resolveReadTargets(args);
            final List<Map<String, Object>> objects = new ArrayList<>(targets.size());
            for (TargetRef ref : targets) {
                objects.add(Map.of(
                        "kind", ref.kind(),
                        "objectId", ref.objectId(),
                        "properties", readProperties(current.model(), ref.kind(), ref.objectId())));
            }
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("state", current.binding());
            if (objects.size() == 1 && !args.containsKey("targets")) {
                out.put("properties", objects.get(0).get("properties"));
            }
            out.put("objects", List.copyOf(objects));
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> write(final Map<String, Object> args) {
        try {
            scope(args);
            if (!(args.get("targets") instanceof List<?> rawTargets)
                    || rawTargets.isEmpty()
                    || rawTargets.size() > MAX_TARGETS) {
                throw new IllegalArgumentException("targets must contain 1.." + MAX_TARGETS + " items");
            }
            final List<WriteItem> items = new ArrayList<>(rawTargets.size());
            for (Object raw : rawTargets) {
                if (!(raw instanceof Map<?, ?> map)) throw new IllegalArgumentException("target must be an object");
                final String kind = kind(map.get("kind"));
                final String objectId = McpDomainSupport.text(map.get("objectId"), ID_LIMIT);
                if (!(map.get("properties") instanceof Map<?, ?> rawProps) || rawProps.isEmpty()) {
                    throw new IllegalArgumentException("properties must be a non-empty object");
                }
                @SuppressWarnings("unchecked")
                final Map<String, Object> props = (Map<String, Object>) rawProps;
                items.add(new WriteItem(kind, objectId, props));
            }
            final int[] applied = new int[1];
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = cubism.authoringTransactions()
                    .execute(AuthoringTransactionOptions.of("MCP source properties"), () -> {
                        try {
                            final CubismModel model = scope(args).model();
                            for (WriteItem item : items) {
                                applyProperties(model, item);
                                applied[0]++;
                            }
                            return Boolean.TRUE;
                        } catch (RuntimeException ex) {
                            innerFailure[0] = ex;
                            throw ex;
                        }
                    });
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", tx.successful());
            out.put("appliedCount", applied[0]);
            out.put("transactionOutcome", tx.outcome().name());
            out.put("state", context.get().binding());
            if (!tx.successful()) {
                out.put("error", tx.outcome().name());
                final String detail = innerFailure[0] != null
                        ? innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                        : tx.outcome().name();
                out.put(
                        "message",
                        "Property write did not commit (" + tx.outcome().name() + "): " + detail);
            }
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private static Map<String, Object> readProperties(final CubismModel model, final String kind, final String id) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        if ("art_mesh".equals(kind)) {
            final Drawable d = model.drawables().find(new ArtMeshId(id));
            out.put("visible", safeCall(d::visible, true));
            out.put("locked", safeCall(d::locked, false));
            out.put("culling", safeCall(d::culling, false));
            out.put("opacity", (double) safeCall(d::getOpacity, 1.0F));
            out.put("drawOrder", safeDrawOrder(d));
            out.put("invertedMask", safeCall(d::invertedMask, false));
            final String blendMode = safeCall(() -> d.blendMode().name(), null);
            if (blendMode != null) {
                out.put("blendMode", blendMode);
            }
            safeColor(d::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
            safeColor(d::screenColor).ifPresent(c -> out.put("screenColor", c));
            return Collections.unmodifiableMap(out);
        }
        final Deformer d = model.deformers().find(new DeformerId(id));
        if ("warp_deformer".equals(kind) ? !(d instanceof WarpDeformer) : !(d instanceof RotationDeformer)) {
            throw new IllegalArgumentException("Deformer kind mismatch for " + id);
        }
        out.put("visible", safeCall(d::visible, true));
        out.put("locked", safeCall(d::locked, false));
        out.put("opacity", (double) safeCall(d::getOpacity, 1.0F));
        safeColor(d::multiplyColor).ifPresent(c -> out.put("multiplyColor", c));
        safeColor(d::screenColor).ifPresent(c -> out.put("screenColor", c));
        return Collections.unmodifiableMap(out);
    }

    /** Reads drawable drawOrder with a stored-keyform fallback when Core evaluated data is unavailable. */
    private static int safeDrawOrder(final Drawable drawable) {
        try {
            return drawable.drawOrder();
        } catch (RuntimeException ignored) {
            try {
                final var forms = drawable.authoringSnapshot().forms();
                return forms.isEmpty() ? 0 : forms.get(0).drawOrder();
            } catch (RuntimeException unavailable) {
                return 0;
            }
        }
    }

    private static void applyProperties(final CubismModel model, final WriteItem item) {
        if ("art_mesh".equals(item.kind())) {
            final Drawable d = model.drawables().find(new ArtMeshId(item.objectId()));
            for (Map.Entry<String, Object> entry : item.properties().entrySet()) {
                switch (entry.getKey()) {
                    case "visible" -> d.setVisible(requireBool(entry.getValue(), "visible"));
                    case "locked" -> d.setLocked(requireBool(entry.getValue(), "locked"));
                    case "culling" -> d.setCulling(requireBool(entry.getValue(), "culling"));
                    case "opacity" -> d.setOpacity(requireOpacity(entry.getValue()));
                    case "drawOrder" -> d.setDrawOrder(requireDrawOrder(entry.getValue()));
                    case "invertedMask" -> d.setInvertedMask(requireBool(entry.getValue(), "invertedMask"));
                    case "colorComposition" ->
                        d.setColorComposition(ColorComposition.valueOf(McpDomainSupport.text(entry.getValue(), 64)));
                    case "multiplyColor" -> d.setMultiplyColor(parseColor(entry.getValue()));
                    case "screenColor" -> d.setScreenColor(parseColor(entry.getValue()));
                    default -> throw new IllegalArgumentException("Unsupported ArtMesh property: " + entry.getKey());
                }
            }
            return;
        }
        final Deformer d = model.deformers().find(new DeformerId(item.objectId()));
        if ("warp_deformer".equals(item.kind()) ? !(d instanceof WarpDeformer) : !(d instanceof RotationDeformer)) {
            throw new IllegalArgumentException("Deformer kind mismatch for " + item.objectId());
        }
        for (Map.Entry<String, Object> entry : item.properties().entrySet()) {
            switch (entry.getKey()) {
                case "visible" -> d.setVisible(requireBool(entry.getValue(), "visible"));
                case "locked" -> d.setLocked(requireBool(entry.getValue(), "locked"));
                case "opacity" -> d.setOpacity(requireOpacity(entry.getValue()));
                case "multiplyColor" -> d.setMultiplyColor(parseColor(entry.getValue()));
                case "screenColor" -> d.setScreenColor(parseColor(entry.getValue()));
                default -> throw new IllegalArgumentException("Unsupported Deformer property: " + entry.getKey());
            }
        }
    }

    private static List<TargetRef> resolveReadTargets(final Map<String, Object> args) {
        if (args.get("targets") instanceof List<?> rawList) {
            if (rawList.isEmpty() || rawList.size() > MAX_TARGETS) {
                throw new IllegalArgumentException("targets must contain 1.." + MAX_TARGETS + " items");
            }
            final List<TargetRef> result = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("target must be an object");
                result.add(new TargetRef(kind(m.get("kind")), McpDomainSupport.text(m.get("objectId"), ID_LIMIT)));
            }
            return result;
        }
        if (args.containsKey("kind") && args.containsKey("objectId")) {
            return List.of(
                    new TargetRef(kind(args.get("kind")), McpDomainSupport.text(args.get("objectId"), ID_LIMIT)));
        }
        throw new IllegalArgumentException("Specify either (kind + objectId) or targets");
    }

    private McpStoredAuthoringDomain.Context scope(final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new Stale();
        }
        return current;
    }

    private static <T> T safeCall(final Supplier<T> getter, final T fallback) {
        try {
            return getter.get();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static Optional<Map<String, Object>> safeColor(final Supplier<Color> getter) {
        try {
            final Color c = getter.get();
            if (c == null) return Optional.empty();
            return Optional.of(Map.of(
                    "red", (double) c.red(),
                    "green", (double) c.green(),
                    "blue", (double) c.blue(),
                    "alpha", (double) c.alpha()));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static boolean requireBool(final Object value, final String field) {
        if (!(value instanceof Boolean b)) throw new IllegalArgumentException(field + " must be a boolean");
        return b;
    }

    private static float requireOpacity(final Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("opacity must be a number");
        final float v = n.floatValue();
        if (!Float.isFinite(v) || v < MIN_OPACITY || v > MAX_OPACITY) {
            throw new IllegalArgumentException("opacity must be within [0, 1]");
        }
        return v;
    }

    private static int requireDrawOrder(final Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("drawOrder must be an integer");
        final int v = n.intValue();
        if (v < MIN_DRAW_ORDER || v > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
        }
        return v;
    }

    private static Color parseColor(final Object value) {
        if (!(value instanceof Map<?, ?> m)) throw new IllegalArgumentException("Color must be an object");
        return new Color(
                finiteFloat(m.get("red"), "red"),
                finiteFloat(m.get("green"), "green"),
                finiteFloat(m.get("blue"), "blue"),
                finiteFloat(m.get("alpha"), "alpha"));
    }

    private static float finiteFloat(final Object raw, final String field) {
        if (!(raw instanceof Number n) || !Float.isFinite(n.floatValue())) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        return n.floatValue();
    }

    private static String kind(final Object raw) {
        final String k = McpDomainSupport.text(raw, 32);
        if (!KINDS.contains(k)) throw new IllegalArgumentException("Unsupported kind: " + k);
        return k;
    }

    void dropSession(final String session) {
        // Stateless batch domain holds no per-session buffers.
    }

    private static Map<String, Object> errorEnvelope(final RuntimeException e) {
        final String code = e instanceof Stale || e instanceof McpStoredAuthoringDomain.Stale
                ? "STALE_STATE"
                : e instanceof McpStoredAuthoringDomain.NoModel
                        ? "NO_ACTIVE_MODEL"
                        : e instanceof NoSuchElementException
                                ? "NOT_FOUND"
                                : e instanceof SecurityException
                                                || e instanceof dev.turboism.sdk.permission.CubismPermissionException
                                        ? "PERMISSION_DENIED"
                                        : e instanceof UnsupportedOperationException
                                                ? "UNAVAILABLE"
                                                : e instanceof IllegalArgumentException
                                                        ? "INVALID_ARGUMENT"
                                                        : "WRITE_FAILED";
        final String message = e.getMessage() == null ? code : e.getMessage();
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }

    private record TargetRef(String kind, String objectId) {}

    private record WriteItem(String kind, String objectId, Map<String, Object> properties) {}

    private static final class Stale extends IllegalStateException {}
}
