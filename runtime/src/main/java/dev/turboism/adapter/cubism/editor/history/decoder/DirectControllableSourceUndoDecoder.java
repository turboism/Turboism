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

/**
 * Decodes {@code SimpleUndo} entries whose target and snapshots are direct
 * {@code ACParameterControllableSource} concrete instances (such as batch lock or visibility
 * toggles recorded by {@code CModelingDocument}).
 *
 * <p>Reuses {@link ModelTargetProjection#resolve(VerifiedMemberResolver, Object)} across all 7
 * concrete controllable source subtypes ({@code PART}, {@code ART_MESH}, {@code ART_PATH},
 * {@code ALIAS}, {@code WARP_DEFORMER}, {@code ROTATION_DEFORMER}, {@code GLUE}) and diffs
 * {@code name}, {@code visible}, and {@code locked} with the same field-level precision as
 * {@link BasicDataUndoDecoder}. Fails closed when required aliases are unauthorized and degrades to
 * {@link HistoryAction.DetailLevel#PARTIAL} when post-state is unavailable.</p>
 */
final class DirectControllableSourceUndoDecoder {

    private static final String LIVE_LOCAL_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String LIVE_VISIBLE = "cubism.editor-model.parameter-controllable-source.visible";
    private static final String LIVE_LOCKED = "cubism.editor-model.parameter-controllable-source.locked";

    private static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";
    private static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";

    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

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
        if (redo != null) {
            final Optional<HistoryTarget> resolvedRedo = resolveControllableTarget(resolver, redo);
            if (resolvedRedo.isEmpty()
                    || !historyTarget.type().equals(resolvedRedo.orElseThrow().type())) {
                return Optional.of(NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED));
            }
            post = redo;
        } else if (context.mayReadLiveTarget(entry)) {
            post = target;
        } else {
            return Optional.of(targetOnlyResult(historyTarget, label, context));
        }
        final HistoryDecoderCallSites handles = context.handles();
        final List<HistoryChange> changes = new ArrayList<>();
        compareString(changes, "name", handles.invoke(LIVE_LOCAL_NAME, undo), handles.invoke(LIVE_LOCAL_NAME, post));
        compareBoolean(changes, "visible", handles.invoke(LIVE_VISIBLE, undo), handles.invoke(LIVE_VISIBLE, post));
        compareBoolean(changes, "locked", handles.invoke(LIVE_LOCKED, undo), handles.invoke(LIVE_LOCKED, post));
        return Optional.of(finalizeDetail(historyTarget, label, changes, context));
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

    private static NativeHistoryDecodeResult targetOnlyResult(
            final HistoryTarget historyTarget, final String label, final NativeHistoryDecodeContext context) {
        if (historyTarget.id().isEmpty() && historyTarget.displayName().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.of(),
                Optional.empty(),
                Optional.of(DIAGNOSTIC_POST_UNAVAILABLE)));
    }

    private static NativeHistoryDecodeResult finalizeDetail(
            final HistoryTarget historyTarget,
            final String label,
            final List<HistoryChange> changes,
            final NativeHistoryDecodeContext context) {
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

    private static void compareString(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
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
                OBJECT_CONTEXT));
    }

    private static void compareBoolean(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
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
                OBJECT_CONTEXT));
    }
}
