package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/** Decodes verified native selection-only undo entries without poisoning sibling model edits. */
final class SelectionUndoDecoder implements NativeHistoryDecoder {

    static final String SELECTION_ONLY_DIAGNOSTIC = "history.detail.selection-only";

    private static final String SELECTION_CLASS_ALIAS = "cubism.editor-history.semantic.selection.class";
    private static final String PRE_SELECTION_ALIAS = "cubism.editor-history.semantic.entry.pre-selection";
    private static final String POST_SELECTION_ALIAS = "cubism.editor-history.semantic.entry.post-selection";
    private static final String TARGET_DOCUMENT = "DOCUMENT";
    private static final String PROPERTY_SELECTION = "selection";
    private static final String DEGRADATION_SELECTION_STATE_UNAVAILABLE = "history.detail.selection-state-unavailable";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                SELECTION_CLASS_ALIAS,
                EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES,
                this,
                WriterFootprint.knownLeaf());
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver, handles -> handles.isExactClass(SELECTION_CLASS_ALIAS, entry));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        // Inside a group, a SelectionUndo is bookkeeping alongside model edits and must not degrade them.
        if (depth > 0) {
            return NativeHistoryDecodeResult.noChange(SELECTION_ONLY_DIAGNOSTIC);
        }
        return NativeHistoryDecodeResult.decoded(
                buildSelectionDetail(context.resolver(), entry, context.boundedLabel(label), Optional.empty()));
    }

    /** Builds a structured document-selection detail from an entry's pre/post selection lists. */
    static HistoryEntryDetail buildSelectionDetail(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Optional<HistoryGroup> group) {
        final var selection = NativeSelectionProjection.decode(resolver, entry, label);
        if (selection.isPresent()) {
            return selection.orElseThrow();
        }
        final Optional<String> before =
                selectionCount(resolver, handles -> handles.selection().entryPreSelection(), entry);
        final Optional<String> after =
                selectionCount(resolver, handles -> handles.selection().entryPostSelection(), entry);
        final boolean complete = before.isPresent()
                && after.isPresent()
                && group.map(value -> !value.truncated()
                                && value.children().stream()
                                        .allMatch(child -> child.detailLevel() == HistoryAction.DetailLevel.FULL))
                        .orElse(true);
        final HistoryTarget target = new HistoryTarget(TARGET_DOCUMENT, Optional.empty(), Optional.empty());
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(PROPERTY_SELECTION),
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
        return new HistoryEntryDetail(
                label,
                complete ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                group,
                complete ? Optional.empty() : Optional.of(DEGRADATION_SELECTION_STATE_UNAVAILABLE));
    }

    private static Optional<String> selectionCount(
            final VerifiedMemberResolver resolver,
            final java.util.function.Function<
                            HistoryDecoderRuntime, dev.turboism.mapping.verification.VerifiedMethodCallSite>
                    methodSelector,
            final Object entry) {
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        try {
            final Object raw = HistoryDecoderRuntime.withHandles(
                    resolver, handles -> methodSelector.apply(handles).invoke(entry));
            if (raw instanceof List<?> list) {
                return Optional.of(Integer.toString(list.size()));
            }
            return Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
