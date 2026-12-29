package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} entries whose target and snapshots are direct
 * {@code ACParameterControllableSource} concrete instances (such as batch lock or visibility
 * toggles recorded by {@code CModelingDocument}).
 *
 * <p>Reuses {@link ModelTargetProjection#resolve(VerifiedMemberResolver, Object)} across all 7
 * concrete controllable source subtypes ({@code PART}, {@code ART_MESH}, {@code ART_PATH},
 * {@code ALIAS}, {@code WARP_DEFORMER}, {@code ROTATION_DEFORMER}, {@code GLUE}) and diffs
 * {@code id}, {@code name}, {@code visible}, and {@code locked} with the same field-level precision
 * as {@link BasicDataUndoDecoder}. Fails closed when required aliases are unauthorized and degrades
 * to {@link HistoryAction.DetailLevel#PARTIAL} when post-state is unavailable.</p>
 */
final class DirectControllableSourceUndoDecoder {

    private static final String LIVE_LOCAL_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String LIVE_VISIBLE = "cubism.editor-model.parameter-controllable-source.visible";
    private static final String LIVE_LOCKED = "cubism.editor-model.parameter-controllable-source.locked";

    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    private static final Set<String> CONTROLLABLE_TARGET_TYPES = Set.of(
            ModelTargetProjection.TYPE_PART,
            ModelTargetProjection.TYPE_ART_MESH,
            ModelTargetProjection.TYPE_ART_PATH,
            ModelTargetProjection.TYPE_ALIAS,
            ModelTargetProjection.TYPE_WARP_DEFORMER,
            ModelTargetProjection.TYPE_ROTATION_DEFORMER,
            ModelTargetProjection.TYPE_GLUE);

    private DirectControllableSourceUndoDecoder() {}

    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null || undo == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.DIRECT_CONTROLLABLE_SOURCE_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final Optional<HistoryTarget> resolvedTarget = resolveControllableTarget(resolver, target);
        if (resolvedTarget.isEmpty()) {
            return Optional.empty();
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final Optional<HistoryTarget> resolvedUndo = resolveControllableTarget(resolver, undo);
        if (resolvedUndo.isEmpty()
                || !historyTarget.type().equals(resolvedUndo.orElseThrow().type())) {
            return Optional.empty();
        }
        final Object post;
        final HistoryTarget postTarget;
        if (redo != null) {
            final Optional<HistoryTarget> resolvedRedo = resolveControllableTarget(resolver, redo);
            if (resolvedRedo.isEmpty()
                    || !historyTarget.type().equals(resolvedRedo.orElseThrow().type())) {
                return Optional.of(NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED));
            }
            post = redo;
            postTarget = resolvedRedo.orElseThrow();
        } else if (context.mayReadLiveTarget(entry)) {
            post = target;
            postTarget = historyTarget;
        } else {
            return Optional.of(BasicDataUndoDecoder.targetOnlyResult(historyTarget, label, context));
        }
        final HistoryDecoderCallSites handles = context.handles();
        final List<HistoryChange> changes = new ArrayList<>();
        BasicDataUndoDecoder.compareString(
                changes,
                "id",
                resolvedUndo.orElseThrow().id().orElse(null),
                postTarget.id().orElse(null));
        BasicDataUndoDecoder.compareString(
                changes,
                "name",
                handles.controllableSourceLocalName().invoke(undo),
                handles.controllableSourceLocalName().invoke(post));
        BasicDataUndoDecoder.compareBoolean(
                changes,
                "visible",
                handles.parameterControllableSourceVisible().invoke(undo),
                handles.parameterControllableSourceVisible().invoke(post));
        BasicDataUndoDecoder.compareBoolean(
                changes,
                "locked",
                handles.parameterControllableSourceLocked().invoke(undo),
                handles.parameterControllableSourceLocked().invoke(post));
        return Optional.of(BasicDataUndoDecoder.finalizeDetail(historyTarget, label, changes, context));
    }

    private static Optional<HistoryTarget> resolveControllableTarget(
            final VerifiedMemberResolver resolver, final Object candidate) {
        final Optional<HistoryTarget> resolved = ModelTargetProjection.resolve(resolver, candidate);
        if (resolved.isEmpty()
                || !CONTROLLABLE_TARGET_TYPES.contains(resolved.orElseThrow().type())) {
            return Optional.empty();
        }
        return resolved;
    }
}
