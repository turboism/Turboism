package dev.turboism.kernel.context;

import dev.turboism.adapter.cubism.NativeLabelColorAuthoring;
import dev.turboism.adapter.cubism.edit.RuntimeEditSessionProvider;
import dev.turboism.adapter.cubism.edit.RuntimeEditSessionService;
import dev.turboism.adapter.cubism.editor.RuntimeDeformPathProvider;
import dev.turboism.adapter.cubism.editor.RuntimeModelTemplateProvider;
import dev.turboism.adapter.cubism.editor.RuntimeSkinningProvider;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.adapter.cubism.guide.RuntimeModelGuideImageProvider;
import dev.turboism.adapter.cubism.onionskin.RuntimeOnionSkinProvider;
import dev.turboism.adapter.cubism.warp.RuntimeWarpMirrorProvider;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.edit.EditSessionService;
import dev.turboism.sdk.cubism.guide.ModelGuideImageService;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.onionskin.OnionSkinService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.DisposableScope;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Resolves optional editor capabilities exposed by a {@link CubismModelAccess} implementation,
 * keeping provider downcasts separate from {@link DefaultCubismServicesFactory} facade assembly.
 */
final class ModelAccessCapabilityResolver {

    private ModelAccessCapabilityResolver() {}

    /**
     * Resolved capability services for one plugin scope, defaulting to unavailable sentinels when
     * the backing {@link CubismModelAccess} does not implement the corresponding provider seam.
     */
    record ResolvedCapabilities(
            AuthoringTransactionService authoringTransactions,
            EditSessionService editSessions,
            WarpMirrorService warpMirror,
            SkinningService skinningService,
            ModelTemplateService modelTemplateService,
            DeformPathService deformPathService,
            OnionSkinService onionSkinService,
            ModelGuideImageService modelGuideImageService,
            NativeLabelColorAuthoring labelColorAuthoring) {}

    static ResolvedCapabilities resolve(
            final CubismModelAccess modelAccess,
            final String pluginId,
            final DisposableScope disposableScope,
            final Supplier<Optional<DocumentId>> activeDocumentId) {
        Objects.requireNonNull(modelAccess, "modelAccess");
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(disposableScope, "disposableScope");
        Objects.requireNonNull(activeDocumentId, "activeDocumentId");

        final AuthoringTransactionService authoringTransactions =
                modelAccess instanceof RuntimeAuthoringTransactionProvider provider
                        ? provider.authoringTransactions(pluginId)
                        : AuthoringTransactionService.unavailable();
        final EditSessionService editSessions = modelAccess instanceof RuntimeEditSessionProvider provider
                ? provider.editSessions(pluginId, activeDocumentId)
                : EditSessionService.unavailable();
        if (editSessions instanceof RuntimeEditSessionService runtimeService) {
            disposableScope.register(runtimeService::shutdown);
        }
        final WarpMirrorService warpMirror = modelAccess instanceof RuntimeWarpMirrorProvider mirrorProvider
                ? mirrorProvider.warpMirrorService(pluginId)
                : WarpMirrorService.unavailable();
        final SkinningService skinningService = modelAccess instanceof RuntimeSkinningProvider skinningProvider
                ? skinningProvider.skinningService()
                : SkinningService.unavailable();
        final ModelTemplateService modelTemplateService =
                modelAccess instanceof RuntimeModelTemplateProvider templateProvider
                        ? templateProvider.modelTemplateService()
                        : ModelTemplateService.unavailable();
        final DeformPathService deformPathService = modelAccess instanceof RuntimeDeformPathProvider deformPathProvider
                ? deformPathProvider.deformPathService()
                : DeformPathService.unavailable();
        final OnionSkinService onionSkinService = modelAccess instanceof RuntimeOnionSkinProvider onionSkinProvider
                ? onionSkinProvider.onionSkinService()
                : OnionSkinService.unavailable();
        final ModelGuideImageService modelGuideImageService =
                modelAccess instanceof RuntimeModelGuideImageProvider guideProvider
                        ? guideProvider.modelGuideImageService()
                        : ModelGuideImageService.unavailable();
        final NativeLabelColorAuthoring labelColorAuthoring = modelAccess instanceof NativeLabelColorAuthoring authoring
                ? authoring
                : NativeLabelColorAuthoring.unavailable();

        return new ResolvedCapabilities(
                authoringTransactions,
                editSessions,
                warpMirror,
                skinningService,
                modelTemplateService,
                deformPathService,
                onionSkinService,
                modelGuideImageService,
                labelColorAuthoring);
    }
}
