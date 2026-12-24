package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Decodes {@code SimpleUndo} entries backed by {@code BasicData_forUndo} or {@code ArtMeshTopology_forUndo}. */
final class BasicDataUndoDecoder {

    private static final String BASIC_ORIGINAL = "cubism.editor-history.semantic.basic-data.original";
    private static final String BASIC_LOCAL_NAME = "cubism.editor-history.semantic.basic-data.local-name";
    private static final String BASIC_VISIBLE = "cubism.editor-history.semantic.basic-data.visible";
    private static final String BASIC_LOCKED = "cubism.editor-history.semantic.basic-data.locked";
    private static final String BASIC_ART_MESH_CLASS = "cubism.editor-history.semantic.basic-data.art-mesh.class";
    private static final String BASIC_ART_MESH_CULLING = "cubism.editor-history.semantic.basic-data.art-mesh.culling";
    private static final String BASIC_ART_PATH_CLASS = "cubism.editor-history.semantic.basic-data.art-path.class";
    private static final String BASIC_WARP_CLASS = "cubism.editor-history.semantic.basic-data.warp.class";
    private static final String BASIC_WARP_COL = "cubism.editor-history.semantic.basic-data.warp.col";
    private static final String BASIC_WARP_ROW = "cubism.editor-history.semantic.basic-data.warp.row";
    private static final String BASIC_ROTATION_CLASS = "cubism.editor-history.semantic.basic-data.rotation.class";
    private static final String BASIC_PART_CLASS = "cubism.editor-history.semantic.basic-data.part.class";
    private static final String BASIC_GLUE_CLASS = "cubism.editor-history.semantic.basic-data.glue.class";

    private static final String LIVE_LOCAL_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String LIVE_VISIBLE = "cubism.editor-model.parameter-controllable-source.visible";
    private static final String LIVE_LOCKED = "cubism.editor-model.parameter-controllable-source.locked";
    private static final String LIVE_CULLING = "cubism.editor-model.art-mesh-source.culling";
    private static final String LIVE_WARP_COL = "cubism.editor-model.warp-source.col";
    private static final String LIVE_WARP_ROW = "cubism.editor-model.warp-source.row";

    private static final String TOPOLOGY_CLASS = "cubism.editor-history.semantic.art-mesh-topology.class";
    private static final String TOPOLOGY_ORIGINAL = "cubism.editor-history.semantic.art-mesh-topology.original";
    private static final String TOPOLOGY_POSITIONS = "cubism.editor-history.semantic.art-mesh-topology.positions";
    private static final String TOPOLOGY_INDICES = "cubism.editor-history.semantic.art-mesh-topology.indices";
    private static final String LIVE_MESH_POSITIONS = "cubism.editor-model.art-mesh-source.positions";
    private static final String LIVE_MESH_INDICES = "cubism.editor-model.art-mesh-source.indices";

    private static final String PROPERTY_NAME = "name";
    private static final String PROPERTY_VISIBLE = "visible";
    private static final String PROPERTY_LOCKED = "locked";
    private static final String PROPERTY_CULLING = "culling";
    private static final String PROPERTY_COL = "col";
    private static final String PROPERTY_ROW = "row";
    private static final String PROPERTY_MESH_TOPOLOGY = "meshTopology";

    private static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";
    private static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    private static final int COORDINATES_PER_VERTEX = 2;
    private static final int INDICES_PER_TRIANGLE = 3;

    private BasicDataUndoDecoder() {}

    /** Decodes a {@code SimpleUndo} payload if it matches a verified basic-data or topology snapshot. */
    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        if (NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.ART_MESH_TOPOLOGY_REQUIRED_ALIASES)
                && undo != null
                && resolver.isExactInstance(TOPOLOGY_CLASS, undo)
                && target != null
                && resolver.isExactInstance(TOPOLOGY_CLASS, target)) {
            return Optional.of(decodeTopology(entry, label, target, undo, redo, context));
        }
        if (NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.BASIC_DATA_REQUIRED_ALIASES)
                && undo != null
                && target != null) {
            final BasicFamily family = BasicFamily.of(resolver, undo);
            if (family != null && resolver.isExactInstance(family.classAlias, target)) {
                return Optional.of(decodeBasicData(entry, label, target, undo, redo, family, context));
            }
        }
        return Optional.empty();
    }

    private static NativeHistoryDecodeResult decodeBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final BasicFamily family,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = resolver.invoke(BASIC_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = ModelTargetProjection.resolveTyped(resolver, source, family.targetType);
        final boolean useLivePost;
        if (redo != null) {
            if (!resolver.isExactInstance(family.classAlias, redo)) {
                return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
            }
            useLivePost = false;
        } else if (context.mayReadLiveTarget(entry)) {
            useLivePost = true;
        } else {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        final Object postHolder = useLivePost ? source : redo;
        final List<HistoryChange> changes = new ArrayList<>();
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        compareString(
                changes,
                PROPERTY_NAME,
                resolver.invoke(BASIC_LOCAL_NAME, undo),
                resolver.invoke(useLivePost ? LIVE_LOCAL_NAME : BASIC_LOCAL_NAME, postHolder),
                editContext);
        compareBoolean(
                changes,
                PROPERTY_VISIBLE,
                resolver.invoke(BASIC_VISIBLE, undo),
                resolver.invoke(useLivePost ? LIVE_VISIBLE : BASIC_VISIBLE, postHolder),
                editContext);
        compareBoolean(
                changes,
                PROPERTY_LOCKED,
                resolver.invoke(BASIC_LOCKED, undo),
                resolver.invoke(useLivePost ? LIVE_LOCKED : BASIC_LOCKED, postHolder),
                editContext);
        if (family == BasicFamily.ART_MESH) {
            compareBoolean(
                    changes,
                    PROPERTY_CULLING,
                    resolver.invoke(BASIC_ART_MESH_CULLING, undo),
                    resolver.invoke(useLivePost ? LIVE_CULLING : BASIC_ART_MESH_CULLING, postHolder),
                    editContext);
        } else if (family == BasicFamily.WARP_DEFORMER) {
            compareInteger(
                    changes,
                    PROPERTY_COL,
                    resolver.invoke(BASIC_WARP_COL, undo),
                    resolver.invoke(useLivePost ? LIVE_WARP_COL : BASIC_WARP_COL, postHolder),
                    editContext);
            compareInteger(
                    changes,
                    PROPERTY_ROW,
                    resolver.invoke(BASIC_WARP_ROW, undo),
                    resolver.invoke(useLivePost ? LIVE_WARP_ROW : BASIC_WARP_ROW, postHolder),
                    editContext);
        }
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final boolean hasId = historyTarget.id().isPresent();
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                hasId ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.copyOf(changes),
                Optional.empty(),
                hasId ? Optional.empty() : Optional.of(DIAGNOSTIC_TARGET_UNRESOLVED)));
    }

    private static NativeHistoryDecodeResult decodeTopology(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = resolver.invoke(TOPOLOGY_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget =
                ModelTargetProjection.resolveTyped(resolver, source, ModelTargetProjection.TYPE_ART_MESH);
        final boolean useLivePost;
        if (redo != null) {
            if (!resolver.isExactInstance(TOPOLOGY_CLASS, redo)) {
                return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
            }
            useLivePost = false;
        } else if (context.mayReadLiveTarget(entry)) {
            useLivePost = true;
        } else {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        final Object postHolder = useLivePost ? source : redo;
        final Object beforePos = resolver.invoke(TOPOLOGY_POSITIONS, undo);
        final Object beforeIdx = resolver.invoke(TOPOLOGY_INDICES, undo);
        final Object afterPos = resolver.invoke(useLivePost ? LIVE_MESH_POSITIONS : TOPOLOGY_POSITIONS, postHolder);
        final Object afterIdx = resolver.invoke(useLivePost ? LIVE_MESH_INDICES : TOPOLOGY_INDICES, postHolder);
        if (!(beforePos instanceof float[] bPos)
                || !(beforeIdx instanceof int[] bIdx)
                || !(afterPos instanceof float[] aPos)
                || !(afterIdx instanceof int[] aIdx)) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (java.util.Arrays.equals(bPos, aPos) && java.util.Arrays.equals(bIdx, aIdx)) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final String beforeSummary = topologySummary(bPos.length, bIdx.length);
        final String afterSummary = topologySummary(aPos.length, aIdx.length);
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(PROPERTY_MESH_TOPOLOGY),
                Optional.of(beforeSummary),
                Optional.of(afterSummary),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        final boolean hasId = historyTarget.id().isPresent();
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                hasId ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.of(change),
                Optional.empty(),
                hasId ? Optional.empty() : Optional.of(DIAGNOSTIC_TARGET_UNRESOLVED)));
    }

    private static String topologySummary(final int positionFloats, final int indexCount) {
        return "vertices=" + (positionFloats / COORDINATES_PER_VERTEX) + ";triangles="
                + (indexCount / INDICES_PER_TRIANGLE);
    }

    private static void compareString(
            final List<HistoryChange> changes,
            final String property,
            final Object beforeRaw,
            final Object afterRaw,
            final HistoryEditContext context) {
        final String before = ModelTargetProjection.semanticString(beforeRaw);
        final String after = ModelTargetProjection.semanticString(afterRaw);
        if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                context));
    }

    private static void compareBoolean(
            final List<HistoryChange> changes,
            final String property,
            final Object beforeRaw,
            final Object afterRaw,
            final HistoryEditContext context) {
        if (!(beforeRaw instanceof Boolean left) || !(afterRaw instanceof Boolean right)) {
            return;
        }
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(Boolean.toString(left)),
                Optional.of(Boolean.toString(right)),
                context));
    }

    private static void compareInteger(
            final List<HistoryChange> changes,
            final String property,
            final Object beforeRaw,
            final Object afterRaw,
            final HistoryEditContext context) {
        if (!(beforeRaw instanceof Integer left) || !(afterRaw instanceof Integer right)) {
            return;
        }
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(Integer.toString(left)),
                Optional.of(Integer.toString(right)),
                context));
    }

    private enum BasicFamily {
        ART_MESH(BASIC_ART_MESH_CLASS, ModelTargetProjection.TYPE_ART_MESH, Set.of()),
        ART_PATH(
                BASIC_ART_PATH_CLASS,
                ModelTargetProjection.TYPE_ART_PATH,
                EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES),
        WARP_DEFORMER(BASIC_WARP_CLASS, ModelTargetProjection.TYPE_WARP_DEFORMER, Set.of()),
        ROTATION_DEFORMER(BASIC_ROTATION_CLASS, ModelTargetProjection.TYPE_ROTATION_DEFORMER, Set.of()),
        PART(BASIC_PART_CLASS, ModelTargetProjection.TYPE_PART, Set.of()),
        GLUE(BASIC_GLUE_CLASS, ModelTargetProjection.TYPE_GLUE, Set.of());

        private final String classAlias;
        private final String targetType;
        private final Set<String> extraRequiredAliases;

        BasicFamily(final String classAlias, final String targetType, final Set<String> extraRequiredAliases) {
            this.classAlias = classAlias;
            this.targetType = targetType;
            this.extraRequiredAliases = extraRequiredAliases;
        }

        static BasicFamily of(final VerifiedMemberResolver resolver, final Object value) {
            for (final BasicFamily family : values()) {
                if ((family.extraRequiredAliases.isEmpty()
                                || NativeHistoryDecoderRegistry.authorized(resolver, family.extraRequiredAliases))
                        && resolver.isExactInstance(family.classAlias, value)) {
                    return family;
                }
            }
            return null;
        }
    }
}
