package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.reflect.Array;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Projects {@code SimpleUndo} payloads targeting Mesh Editor structures ({@code GEditableMesh2},
 * {@code StrokeMeshExecutor$EditMeshMemory}, and {@code StrokeData}) into bounded
 * {@code EDITABLE_MESH} / {@code meshGeometry} semantic history details.
 *
 * <p>Fails closed when {@link EditorHistorySemanticSelectorContract#MESH_EDITOR_DOMAIN_REQUIRED_ALIASES}
 * are not authorized on the active Cubism host. Never invokes {@link Object#toString()} on
 * untrusted host objects.</p>
 */
final class MeshEditorUndoDecoder {

    private static final String TARGET_TYPE = "EDITABLE_MESH";
    private static final String PROPERTY = "meshGeometry";
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private static final String EDITABLE_MESH_CLASS = "cubism.editor-model.editable-mesh.class";
    private static final String EDITABLE_MESH_GUID = "cubism.editor-model.editable-mesh.mesh-guid";
    private static final String EDITABLE_MESH_POINT_COUNT = "cubism.editor-model.editable-mesh.point-count";
    private static final String EDITABLE_MESH_POINTS = "cubism.editor-model.editable-mesh.points";
    private static final String EDITABLE_MESH_EDGES = "cubism.editor-model.editable-mesh.edges";
    private static final String EDITABLE_MESH_USE_DELAUNAY = "cubism.editor-model.editable-mesh.use-delaunay";

    private static final String STROKE_MESH_MEMORY_CLASS = "cubism.editor-model.stroke-mesh-memory.class";
    private static final String STROKE_MESH_MEMORY_TARGET_MESHES =
            "cubism.editor-model.stroke-mesh-memory.target-meshes";

    private static final String STROKE_DATA_CLASS = "cubism.editor-model.stroke-data.class";
    private static final String STROKE_DATA_STROKED_PATHS = "cubism.editor-model.stroke-data.stroked-paths";
    private static final String STROKE_DATA_MERGED_PATH = "cubism.editor-model.stroke-data.merged-path";
    private static final String STROKE_DATA_WEIGHT_INFO = "cubism.editor-model.stroke-data.weight-info";

    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private enum MeshPayloadKind {
        EDITABLE_MESH,
        STROKE_MESH_MEMORY,
        STROKE_DATA
    }

    private MeshEditorUndoDecoder() {}

    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.MESH_EDITOR_DOMAIN_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final MeshPayloadKind kind = classify(resolver, target);
        if (kind == null) {
            return Optional.empty();
        }
        final String boundedLabel = context.boundedLabel(label);
        final HistoryTarget projectedTarget = projectTarget(resolver, target, kind);
        final Object afterSnapshot;
        if (redo != null) {
            afterSnapshot = redo;
        } else if (context.mayReadLiveTarget(entry)) {
            afterSnapshot = target;
        } else {
            return Optional.of(NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                    boundedLabel,
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(projectedTarget),
                    List.of(),
                    Optional.empty(),
                    Optional.of(POST_STATE_UNAVAILABLE))));
        }
        final Optional<String> beforeSummary = summarize(resolver, undo, kind);
        final Optional<String> afterSummary = summarize(resolver, afterSnapshot, kind);
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return Optional.of(NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                boundedLabel,
                HistoryOrigin.hostUnattributed(),
                projectedTarget,
                PROPERTY,
                beforeSummary,
                afterSummary,
                editContext)));
    }

    private static MeshPayloadKind classify(final VerifiedMemberResolver resolver, final Object value) {
        if (resolver.isExactInstance(EDITABLE_MESH_CLASS, value)) {
            return MeshPayloadKind.EDITABLE_MESH;
        }
        if (resolver.isExactInstance(STROKE_MESH_MEMORY_CLASS, value)) {
            return MeshPayloadKind.STROKE_MESH_MEMORY;
        }
        if (resolver.isExactInstance(STROKE_DATA_CLASS, value)) {
            return MeshPayloadKind.STROKE_DATA;
        }
        return null;
    }

    private static HistoryTarget projectTarget(
            final VerifiedMemberResolver resolver, final Object target, final MeshPayloadKind kind) {
        return switch (kind) {
            case EDITABLE_MESH -> {
                String id = "";
                try {
                    final Object rawGuid = resolver.invoke(EDITABLE_MESH_GUID, target);
                    if (rawGuid != null) {
                        id = ModelTargetProjection.semanticString(resolver.invoke(GUID_VALUE, rawGuid));
                    }
                } catch (RuntimeException unavailable) {
                    id = "";
                }
                yield new HistoryTarget(
                        TARGET_TYPE, Optional.of(id.isEmpty() ? "editable-mesh" : id), Optional.empty());
            }
            case STROKE_MESH_MEMORY ->
                new HistoryTarget(TARGET_TYPE, Optional.of("stroke-mesh-memory"), Optional.empty());
            case STROKE_DATA -> new HistoryTarget(TARGET_TYPE, Optional.of("stroke-data"), Optional.empty());
        };
    }

    private static Optional<String> summarize(
            final VerifiedMemberResolver resolver, final Object snapshot, final MeshPayloadKind kind) {
        if (snapshot == null || classify(resolver, snapshot) != kind) {
            return Optional.empty();
        }
        final StringBuilder out = new StringBuilder();
        switch (kind) {
            case EDITABLE_MESH -> {
                appendSafe(out, "pointCount", invokeQuiet(resolver, EDITABLE_MESH_POINT_COUNT, snapshot));
                appendSafe(out, "points", invokeQuiet(resolver, EDITABLE_MESH_POINTS, snapshot));
                appendSafe(out, "edges", invokeQuiet(resolver, EDITABLE_MESH_EDGES, snapshot));
                appendSafe(out, "delaunay", invokeQuiet(resolver, EDITABLE_MESH_USE_DELAUNAY, snapshot));
            }
            case STROKE_MESH_MEMORY ->
                appendSafe(out, "targetMeshes", invokeQuiet(resolver, STROKE_MESH_MEMORY_TARGET_MESHES, snapshot));
            case STROKE_DATA -> {
                appendSafe(out, "strokedPaths", invokeQuiet(resolver, STROKE_DATA_STROKED_PATHS, snapshot));
                appendPresence(out, "mergedPath", invokeQuiet(resolver, STROKE_DATA_MERGED_PATH, snapshot));
                appendPresence(out, "weightInfo", invokeQuiet(resolver, STROKE_DATA_WEIGHT_INFO, snapshot));
            }
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(out.toString());
    }

    private static Object invokeQuiet(final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (!resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return resolver.invoke(alias, target);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void appendPresence(final StringBuilder out, final String label, final Object raw) {
        appendField(out, label, Boolean.toString(raw != null));
    }

    private static void appendSafe(final StringBuilder out, final String label, final Object raw) {
        final String formatted = formatSafe(raw);
        if (formatted != null) {
            appendField(out, label, formatted);
        }
    }

    private static void appendField(final StringBuilder out, final String label, final String value) {
        final String part = label + "=" + value;
        if (!out.isEmpty()) {
            if (out.length() + 2 + part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
                return;
            }
            out.append(", ");
        } else if (part.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            out.append(part, 0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
            return;
        }
        out.append(part);
    }

    private static String formatSafe(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean bool) {
            return Boolean.toString(bool);
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return Long.toString(((Number) raw).longValue());
        }
        if (raw instanceof Float number) {
            return Float.isFinite(number) ? Float.toString(number) : null;
        }
        if (raw instanceof Double number) {
            return Double.isFinite(number) ? Double.toString(number) : null;
        }
        if (raw instanceof Collection<?> collection) {
            return "size=" + collection.size();
        }
        if (raw instanceof Map<?, ?> map) {
            return "size=" + map.size();
        }
        if (raw.getClass().isArray()) {
            return "len=" + Array.getLength(raw);
        }
        return null;
    }
}
