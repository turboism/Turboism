package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/** Decodes verified {@code KeyformUtils.KeyFormGridUndo} entries for parameter keyform edits. */
final class KeyFormGridUndoDecoder implements NativeHistoryDecoder {

    private static final String CLASS_ALIAS = "cubism.editor-history.semantic.keyform-grid-undo.class";
    private static final String PROPERTY_KEYFORMS = "keyforms";
    private static final String PROPERTY_KEYFORM_BINDINGS = "keyformBindings";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    private static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                CLASS_ALIAS,
                EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES,
                this,
                WriterFootprint.writer(KeyFormGridUndoDecoder::collectWriterTargets));
    }

    private static void collectWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        final Object target = keyformGridUndoTarget(handles).invoke(entry);
        final Object keyformsList =
                target == null ? null : controllableSourceKeyforms(handles).invoke(target);
        if (target == null || !(keyformsList instanceof List<?>)) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(target, WriterFootprint.TargetScope.KEYFORM_GRID);
        collector.recordKeyformGridKeyformsList(keyformsList);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(resolver, handles -> handles.isExactClass(CLASS_ALIAS, entry));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        final Object rawTarget = keyformGridUndoTarget(handles).invoke(entry);
        final Optional<HistoryTarget> target = ModelTargetProjection.resolve(resolver, rawTarget);
        if (target.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final Optional<String> beforeKeyforms =
                listSize(keyformGridUndoBefore(handles).invoke(entry));
        final Optional<String> beforeBindings =
                bindingsSize(handles, keyformGridUndoBeforeGrid(handles).invoke(entry));

        // KeyFormGridUndo initializes afterKeyformCopies as an empty list and afterKeyformGridCopy
        // as null until the first undo() calls endEdit(). Only a non-null afterKeyformGridCopy
        // proves that the post-state snapshot has been populated.
        final Object rawAfterGrid = keyformGridUndoAfterGrid(handles).invoke(entry);
        final Optional<String> afterKeyforms;
        final Optional<String> afterBindings;
        if (rawAfterGrid != null) {
            afterKeyforms = listSize(keyformGridUndoAfter(handles).invoke(entry));
            afterBindings = bindingsSize(handles, rawAfterGrid);
        } else if (context.mayReadLiveTarget(entry)) {
            afterKeyforms = listSize(controllableSourceKeyforms(handles).invoke(rawTarget));
            afterBindings = bindingsSize(handles, handles.keyformGrid().invoke(rawTarget));
        } else {
            afterKeyforms = Optional.empty();
            afterBindings = Optional.empty();
        }

        final boolean full = beforeKeyforms.isPresent()
                && afterKeyforms.isPresent()
                && beforeBindings.isPresent()
                && afterBindings.isPresent();
        final HistoryEditContext editContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryChange keyformsChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(PROPERTY_KEYFORMS),
                beforeKeyforms,
                afterKeyforms,
                editContext);
        final List<HistoryChange> changes = beforeBindings.isPresent() || afterBindings.isPresent()
                ? List.of(
                        keyformsChange,
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of(PROPERTY_KEYFORM_BINDINGS),
                                beforeBindings,
                                afterBindings,
                                editContext))
                : List.of(keyformsChange);
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target.orElseThrow()),
                changes,
                Optional.empty(),
                full ? Optional.empty() : Optional.of(DIAGNOSTIC_POST_UNAVAILABLE)));
    }

    private static Optional<String> listSize(final Object rawList) {
        return rawList instanceof List<?> list ? Optional.of(Integer.toString(list.size())) : Optional.empty();
    }

    private static Optional<String> bindingsSize(final HistoryDecoderCallSites handles, final Object rawGrid) {
        if (rawGrid == null) {
            return Optional.empty();
        }
        return listSize(handles.keyformGridBindings().invoke(rawGrid));
    }

    static VerifiedMethodCallSite keyformGridUndoTarget(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.target");
    }

    static VerifiedMethodCallSite controllableSourceKeyforms(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-model.parameter-controllable.keyforms");
    }

    private static VerifiedMethodCallSite keyformGridUndoBefore(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.before");
    }

    private static VerifiedMethodCallSite keyformGridUndoAfter(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.after");
    }

    private static VerifiedMethodCallSite keyformGridUndoBeforeGrid(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.before-grid");
    }

    private static VerifiedMethodCallSite keyformGridUndoAfterGrid(final HistoryDecoderCallSites handles) {
        return handles.methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.after-grid");
    }
}
