package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
    private static final String TARGET_ALIAS = "cubism.editor-history.semantic.keyform-grid-undo.target";
    private static final String BEFORE_ALIAS = "cubism.editor-history.semantic.keyform-grid-undo.before";
    private static final String AFTER_ALIAS = "cubism.editor-history.semantic.keyform-grid-undo.after";
    private static final String PROPERTY_KEYFORMS = "keyforms";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    private static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(CLASS_ALIAS, EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES, this);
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
        final Object rawTarget = handles.keyformGridUndoTarget().invoke(entry);
        final Optional<HistoryTarget> target = ModelTargetProjection.resolve(resolver, rawTarget);
        if (target.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final Object rawBefore = handles.keyformGridUndoBefore().invoke(entry);
        final Object rawAfter = handles.keyformGridUndoAfter().invoke(entry);
        final Optional<String> before =
                rawBefore instanceof List<?> list ? Optional.of(Integer.toString(list.size())) : Optional.empty();
        final Optional<String> after =
                rawAfter instanceof List<?> list ? Optional.of(Integer.toString(list.size())) : Optional.empty();
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(PROPERTY_KEYFORMS),
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target.orElseThrow()),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of(DIAGNOSTIC_POST_UNAVAILABLE)));
    }
}
