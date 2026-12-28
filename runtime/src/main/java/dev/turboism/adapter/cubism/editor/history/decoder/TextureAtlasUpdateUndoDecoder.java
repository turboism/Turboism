package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/** Decodes verified {@code TAE_DataModel$Undo_atlasUpdate} entries for texture atlas edits. */
final class TextureAtlasUpdateUndoDecoder implements NativeHistoryDecoder {

    private static final String CLASS_ALIAS = "cubism.editor-history.semantic.atlas-update.class";
    private static final String BEFORE_ALIAS = "cubism.editor-history.semantic.atlas-update.before";
    private static final String AFTER_ALIAS = "cubism.editor-history.semantic.atlas-update.after";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(CLASS_ALIAS, EditorHistorySemanticSelectorContract.ATLAS_UPDATE_REQUIRED_ALIASES, this);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.ATLAS_UPDATE_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isExactInstance(CLASS_ALIAS, entry));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final HistoryDecoderCallSites handles = context.handles();
        final Optional<String> before = listSize(handles.invoke(BEFORE_ALIAS, entry));
        final Optional<String> after = listSize(handles.invoke(AFTER_ALIAS, entry));
        final HistoryTarget target = new HistoryTarget("TEXTURE_ATLAS", Optional.empty(), Optional.empty());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                context.boundedLabel(label),
                HistoryOrigin.hostUnattributed(),
                target,
                "atlasLayout",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static Optional<String> listSize(final Object raw) {
        return raw instanceof List<?> list ? Optional.of(Integer.toString(list.size())) : Optional.empty();
    }
}
