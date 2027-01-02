package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/** Decodes verified {@code TAE_DataModel$Undo_atlasUpdate} entries for texture atlas edits. */
final class TextureAtlasUpdateUndoDecoder implements NativeHistoryDecoder {

    private static final String CLASS_ALIAS = "cubism.editor-history.semantic.atlas-update.class";
    private static final String MODEL_SOURCE_ALIAS = "cubism.editor-history.semantic.atlas-update.model-source";
    private static final String TEXTURE_MANAGER_ALIAS = "cubism.editor-model.model-source.texture-manager";
    private static final String TEXTURE_ATLASES_ALIAS = "cubism.editor-model.texture-manager.texture-atlases";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                CLASS_ALIAS,
                EditorHistorySemanticSelectorContract.ATLAS_UPDATE_REQUIRED_ALIASES,
                this,
                WriterFootprint.writer(TextureAtlasUpdateUndoDecoder::collectWriterTargets));
    }

    private static void collectWriterTargets(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object entry,
            final WriterFootprint.TargetCollector collector) {
        if (!resolver.hasAlias(MODEL_SOURCE_ALIAS)
                || !resolver.hasAlias(TEXTURE_MANAGER_ALIAS)
                || !resolver.hasAlias(TEXTURE_ATLASES_ALIAS)) {
            collector.abortScan();
            return;
        }
        final Object modelSource = handles.structure().atlasUpdateModelSource().invoke(entry);
        if (modelSource == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(modelSource, WriterFootprint.TargetScope.TEXTURE_ATLAS);
        final Object textureManager =
                handles.structure().modelSourceTextureManager().invoke(modelSource);
        if (textureManager == null) {
            collector.abortScan();
            return;
        }
        final Object textureAtlases =
                handles.structure().textureManagerTextureAtlases().invoke(textureManager);
        if (textureAtlases == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(textureManager, WriterFootprint.TargetScope.DEFAULT);
        collector.recordTarget(textureAtlases, WriterFootprint.TargetScope.DEFAULT);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.ATLAS_UPDATE_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(CLASS_ALIAS, entry));
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final HistoryDecoderRuntime handles = context.handles();
        final Optional<String> before =
                listSize(handles.structure().atlasUpdateBefore().invoke(entry));
        final Optional<String> after =
                listSize(handles.structure().atlasUpdateAfter().invoke(entry));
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
