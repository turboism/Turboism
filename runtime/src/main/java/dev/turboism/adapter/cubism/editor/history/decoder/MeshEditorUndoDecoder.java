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
 * Decodes manual and brush mesh-editor {@code SimpleUndo} snapshots ({@code GEditableMesh2},
 * {@code StrokeMeshExecutor$EditMeshMemory}, and {@code StrokeData}) into bounded
 * {@code EDITABLE_MESH / meshTopology} history details.
 *
 * <p>Gated strictly on {@link EditorHistorySemanticSelectorContract#MESH_EDITOR_DOMAIN_REQUIRED_ALIASES}
 * and bounded by {@link NativeHistoryDecodeContext#MAX_NODES} and
 * {@link NativeHistoryDecodeContext#MAX_STRING_LENGTH}. Never invokes {@link Object#toString()} on
 * untrusted host objects.</p>
 */
final class MeshEditorUndoDecoder {

    private static final String TARGET_TYPE = "EDITABLE_MESH";
    private static final String PROPERTY = "meshTopology";
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private static final String EDITABLE_MESH_CLASS = "cubism.editor-model.editable-mesh.class";
    private static final String EDITABLE_MESH_GUID = "cubism.editor-model.editable-mesh.mesh-guid";
    private static final String EDITABLE_MESH_POINT_COUNT = "cubism.editor-model.editable-mesh.point-count";
    private static final String EDITABLE_MESH_POINTS = "cubism.editor-model.editable-mesh.points";
    private static final String EDITABLE_MESH_EDGES = "cubism.editor-model.editable-mesh.edges";
    private static final String EDITABLE_MESH_USE_DELAUNAY = "cubism.editor-model.editable-mesh.use-delaunay";

    private static final String EDIT_MESH_MEMORY_CLASS = "cubism.editor-model.stroke-edit-mesh-memory.class";
    private static final String EDIT_MESH_MEMORY_TARGET_MESHES =
            "cubism.editor-model.stroke-edit-mesh-memory.target-meshes";

    private static final String STROKE_DATA_CLASS = "cubism.editor-model.stroke-data.class";
    private static final String STROKE_DATA_STROKED_PATHS = "cubism.editor-model.stroke-data.stroked-paths";
    private static final String STROKE_DATA_MERGED_PATH = "cubism.editor-model.stroke-data.merged-path";
    private static final String STROKE_DATA_WEIGHT_INFO = "cubism.editor-model.stroke-data.weight-info";

    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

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
        final String boundedLabel = context.boundedLabel(label);
        if (resolver.isExactInstance(EDITABLE_MESH_CLASS, target)) {
            return Optional.of(decodeEditableMesh(entry, boundedLabel, target, undo, redo, context));
        }
        if (resolver.isExactInstance(EDIT_MESH_MEMORY_CLASS, target)) {
            return Optional.of(decodeEditMeshMemory(entry, boundedLabel, target, undo, redo, context));
        }
        if (resolver.isExactInstance(STROKE_DATA_CLASS, target)) {
            return Optional.of(decodeStrokeData(entry, boundedLabel, target, undo, redo, context));
        }
        return Optional.empty();
    }

    private static NativeHistoryDecodeResult decodeEditableMesh(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryTarget projected = projectEditableMeshTarget(resolver, target);
        final Object afterSnapshot = resolveAfterSnapshot(entry, target, redo, context);
        if (afterSnapshot == null) {
            return partialWithoutPostState(label, projected);
        }
        final Optional<String> before = summarizeEditableMesh(resolver, undo);
        final Optional<String> after = summarizeEditableMesh(resolver, afterSnapshot);
        return decodedTopology(label, projected, before, after);
    }

    private static NativeHistoryDecodeResult decodeEditMeshMemory(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryTarget projected = projectEditMeshMemoryTarget(resolver, target);
        final Object afterSnapshot = resolveAfterSnapshot(entry, target, redo, context);
        if (afterSnapshot == null) {
            return partialWithoutPostState(label, projected);
        }
        final Optional<String> before = summarizeEditMeshMemory(resolver, undo);
        final Optional<String> after = summarizeEditMeshMemory(resolver, afterSnapshot);
        return decodedTopology(label, projected, before, after);
    }

    private static NativeHistoryDecodeResult decodeStrokeData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryTarget projected =
                new HistoryTarget(TARGET_TYPE, Optional.of("mesh-stroke-data"), Optional.empty());
        final Object afterSnapshot = resolveAfterSnapshot(entry, target, redo, context);
        if (afterSnapshot == null) {
            return partialWithoutPostState(label, projected);
        }
        final Optional<String> before = summarizeStrokeData(resolver, undo);
        final Optional<String> after = summarizeStrokeData(resolver, afterSnapshot);
        return decodedTopology(label, projected, before, after);
    }

    private static Object resolveAfterSnapshot(
            final Object entry, final Object target, final Object redo, final NativeHistoryDecodeContext context) {
        if (redo != null) {
            return redo;
        }
        return context.mayReadLiveTarget(entry) ? target : null;
    }

    private static HistoryTarget projectEditableMeshTarget(final VerifiedMemberResolver resolver, final Object mesh) {
        final String guid = editableMeshGuid(resolver, mesh);
        return new HistoryTarget(TARGET_TYPE, Optional.of(guid.isEmpty() ? "editable-mesh" : guid), Optional.empty());
    }

    private static HistoryTarget projectEditMeshMemoryTarget(
            final VerifiedMemberResolver resolver, final Object memory) {
        final Object rawMeshes = safeInvoke(resolver, EDIT_MESH_MEMORY_TARGET_MESHES, memory);
        if (rawMeshes instanceof Collection<?> meshes && meshes.size() == 1) {
            final Object single = meshes.iterator().next();
            if (single != null && resolver.isExactInstance(EDITABLE_MESH_CLASS, single)) {
                final String guid = editableMeshGuid(resolver, single);
                if (!guid.isEmpty()) {
                    return new HistoryTarget(TARGET_TYPE, Optional.of(guid), Optional.empty());
                }
            }
        }
        return new HistoryTarget(TARGET_TYPE, Optional.of("editable-mesh-stroke"), Optional.empty());
    }

    private static String editableMeshGuid(final VerifiedMemberResolver resolver, final Object mesh) {
        final Object rawGuid = safeInvoke(resolver, EDITABLE_MESH_GUID, mesh);
        if (rawGuid == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(safeInvoke(resolver, GUID_VALUE, rawGuid));
    }

    private static Optional<String> summarizeEditableMesh(
            final VerifiedMemberResolver resolver, final Object snapshot) {
        if (snapshot == null || !resolver.isExactInstance(EDITABLE_MESH_CLASS, snapshot)) {
            return Optional.empty();
        }
        final StringBuilder out = new StringBuilder();
        final int points = editableMeshPointCount(resolver, snapshot);
        if (points >= 0) {
            appendPart(out, "points=" + points);
        }
        final int edges = sizeOf(safeInvoke(resolver, EDITABLE_MESH_EDGES, snapshot));
        if (edges >= 0) {
            appendPart(out, "edges=" + edges);
        }
        final Object delaunay = safeInvoke(resolver, EDITABLE_MESH_USE_DELAUNAY, snapshot);
        if (delaunay instanceof Boolean flag) {
            appendPart(out, "delaunay=" + flag);
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(bound(out.toString()));
    }

    private static Optional<String> summarizeEditMeshMemory(
            final VerifiedMemberResolver resolver, final Object snapshot) {
        if (snapshot == null || !resolver.isExactInstance(EDIT_MESH_MEMORY_CLASS, snapshot)) {
            return Optional.empty();
        }
        final Object rawMeshes = safeInvoke(resolver, EDIT_MESH_MEMORY_TARGET_MESHES, snapshot);
        if (!(rawMeshes instanceof Collection<?> meshes)) {
            return Optional.empty();
        }
        int sampled = 0;
        long totalPoints = 0;
        long totalEdges = 0;
        for (final Object mesh : meshes) {
            if (sampled >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            sampled++;
            if (mesh == null || !resolver.isExactInstance(EDITABLE_MESH_CLASS, mesh)) {
                continue;
            }
            final int points = editableMeshPointCount(resolver, mesh);
            if (points >= 0) {
                totalPoints += points;
            }
            final int edges = sizeOf(safeInvoke(resolver, EDITABLE_MESH_EDGES, mesh));
            if (edges >= 0) {
                totalEdges += edges;
            }
        }
        final StringBuilder out = new StringBuilder();
        appendPart(out, "meshes=" + meshes.size());
        if (sampled < meshes.size()) {
            appendPart(out, "sampled=" + sampled);
        }
        appendPart(out, "points=" + totalPoints);
        appendPart(out, "edges=" + totalEdges);
        return Optional.of(bound(out.toString()));
    }

    private static Optional<String> summarizeStrokeData(final VerifiedMemberResolver resolver, final Object snapshot) {
        if (snapshot == null || !resolver.isExactInstance(STROKE_DATA_CLASS, snapshot)) {
            return Optional.empty();
        }
        final StringBuilder out = new StringBuilder();
        final int paths = sizeOf(safeInvoke(resolver, STROKE_DATA_STROKED_PATHS, snapshot));
        if (paths >= 0) {
            appendPart(out, "paths=" + paths);
        }
        final Object merged = safeInvoke(resolver, STROKE_DATA_MERGED_PATH, snapshot);
        final int mergedSize = sizeOf(merged);
        if (mergedSize >= 0) {
            appendPart(out, "merged=" + mergedSize);
        } else {
            appendPart(out, "merged=" + (merged != null ? "present" : "none"));
        }
        final Object weights = safeInvoke(resolver, STROKE_DATA_WEIGHT_INFO, snapshot);
        final int weightSize = sizeOf(weights);
        if (weightSize >= 0) {
            appendPart(out, "weights=" + weightSize);
        } else {
            appendPart(out, "weights=" + (weights != null ? "present" : "none"));
        }
        return out.isEmpty() ? Optional.empty() : Optional.of(bound(out.toString()));
    }

    private static int editableMeshPointCount(final VerifiedMemberResolver resolver, final Object mesh) {
        final Object rawCount = safeInvoke(resolver, EDITABLE_MESH_POINT_COUNT, mesh);
        if (rawCount instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        return sizeOf(safeInvoke(resolver, EDITABLE_MESH_POINTS, mesh));
    }

    private static int sizeOf(final Object value) {
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value != null && value.getClass().isArray()) {
            return Array.getLength(value);
        }
        return -1;
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return resolver.invoke(alias, receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void appendPart(final StringBuilder out, final String part) {
        if (!out.isEmpty()) {
            out.append(", ");
        }
        out.append(part);
    }

    private static String bound(final String text) {
        if (text.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            return text;
        }
        return text.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
    }

    private static NativeHistoryDecodeResult decodedTopology(
            final String label,
            final HistoryTarget target,
            final Optional<String> before,
            final Optional<String> after) {
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label, HistoryOrigin.hostUnattributed(), target, PROPERTY, before, after, editContext));
    }

    private static NativeHistoryDecodeResult partialWithoutPostState(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }
}
