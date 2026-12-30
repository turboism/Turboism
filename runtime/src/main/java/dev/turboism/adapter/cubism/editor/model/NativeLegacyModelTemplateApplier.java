package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Coordinates native Model Template file application across Cubism 5.1+ and the Cubism 5.0
 * legacy apply engine without introducing cross-package dependencies.
 */
final class NativeLegacyModelTemplateApplier {

    private static final String LEGACY_DST_LABEL = "Dst";
    private static final String LEGACY_SRC_LABEL = "Src";
    private static final int LEGACY_DST_SIZE = 1500;
    private static final int LEGACY_SRC_SIZE = 1200;

    private NativeLegacyModelTemplateApplier() {}

    static ModelTemplateService.ApplyResult applyFile(
            final NativeModelTemplateBridge bridge, final String fileName, final File templateModelFile)
            throws ReflectiveOperationException {
        final String cubismVersion = bridge.cubismVersion();
        if (NativeLegacyModelTemplateResolver.usesLegacyEngine(cubismVersion)) {
            return applyFileLegacy(bridge, fileName, templateModelFile);
        }
        try {
            return bridge.applyModernFile(fileName, templateModelFile);
        } catch (ClassNotFoundException missingModernHost) {
            if (cubismVersion != null && !cubismVersion.isBlank()) {
                throw missingModernHost;
            }
            return applyFileLegacy(bridge, fileName, templateModelFile);
        }
    }

    private static ModelTemplateService.ApplyResult applyFileLegacy(
            final NativeModelTemplateBridge bridge, final String fileName, final File templateModelFile)
            throws ReflectiveOperationException {
        final LegacyHostContext ctx = legacyHostContext(bridge, bridge.hostLoader(), bridge.cubismVersion());
        if (!bridge.isAmbientScopeActive()
                && Boolean.TRUE.equals(
                        NativeModelTemplateBridge.call(ctx.mode(), NativeModelTemplateBridge.IS_EDITING))) {
            throw new IllegalStateException(NativeModelTemplateBridge.BUSY);
        }
        NativeModelTemplateBridge.ensureModelImageTextureMode(ctx.source());

        final NativeLegacyModelTemplateResolver.ResolvedLegacyTemplateApi api = ctx.api();
        final Object dstModel =
                HostHandleBinder.newInstance(api.modelCtor(), ctx.source(), null, LEGACY_DST_LABEL, LEGACY_DST_SIZE);
        final Object srcModel = NativeModelTemplateBridge.invoke(
                api.modelLoadMethod(), api.modelCompanion(), templateModelFile, LEGACY_SRC_LABEL, LEGACY_SRC_SIZE);
        final Object templateSource = NativeModelTemplateBridge.invoke(api.modelSourceGetter(), srcModel);
        final Object completePack = NativeModelTemplateBridge.call(ctx.app(), NativeModelTemplateBridge.COMPLETE_PACK);
        final Object session = HostHandleBinder.newInstance(api.sessionCtor(), completePack, ctx.document());
        NativeModelTemplateBridge.invoke(api.sessionSetDst(), session, dstModel);
        NativeModelTemplateBridge.invoke(api.sessionSetSrc(), session, srcModel);
        NativeModelTemplateBridge.invoke(api.sessionSetFile(), session, templateModelFile);
        NativeModelTemplateBridge.invoke(api.sessionInitPairing(), session);

        final List<ModelTemplateService.ArtMeshMapping> appliedMappings =
                readLegacyMappings(api, session, templateSource, ctx.source());

        return bridge.runApplyTransaction(
                fileName, ModelTemplateService.IdMergeMode.OVERWRITE, ctx.source(), appliedMappings, edit -> {
                    NativeModelTemplateBridge.invoke(api.applyEngineMethod(), api.applyEngineSingleton(), session);
                    final Object templateUndo = NativeModelTemplateBridge.invoke(api.sessionUndoGroup(), session);
                    if (templateUndo != null) {
                        NativeModelTemplateBridge.invoke(api.groupUndoPlusAssign(), edit, templateUndo);
                    }
                    return ctx.source();
                });
    }

    private static List<ModelTemplateService.ArtMeshMapping> readLegacyMappings(
            final NativeLegacyModelTemplateResolver.ResolvedLegacyTemplateApi api,
            final Object session,
            final Object templateSource,
            final Object targetSource)
            throws ReflectiveOperationException {
        final Map<Object, String> templateIdsByGuid = NativeModelTemplateBridge.idByGuid(
                NativeModelTemplateBridge.list(templateSource, NativeModelTemplateBridge.ALL_MESHES));
        final Map<Object, String> targetIdsByGuid = NativeModelTemplateBridge.idByGuid(
                NativeModelTemplateBridge.list(targetSource, NativeModelTemplateBridge.ALL_MESHES));
        final Map<?, ?> raw = (Map<?, ?>) NativeModelTemplateBridge.invoke(api.sessionPairMap(), session);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        final ArrayList<ModelTemplateService.ArtMeshMapping> result = new ArrayList<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            final String targetId = targetIdsByGuid.get(entry.getKey());
            final String templateId = templateIdsByGuid.get(entry.getValue());
            if (targetId != null && templateId != null) {
                result.add(new ModelTemplateService.ArtMeshMapping(templateId, targetId));
            }
        }
        return List.copyOf(result);
    }

    private static LegacyHostContext legacyHostContext(
            final NativeModelTemplateBridge bridge, final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        final NativeModelTemplateBridge.LoaderHandles handles = bridge.handles();
        final NativeLegacyModelTemplateResolver.ResolvedLegacyTemplateApi api =
                NativeLegacyModelTemplateResolver.resolveLegacy(loader, cubismVersion);
        final NativeModelTemplateBridge.ActiveHostView active = bridge.resolveActiveHostView(handles, false);
        return new LegacyHostContext(api, active.app(), active.document(), active.mode(), active.source());
    }

    static boolean postconditionSatisfied(
            final Set<String> deformersBefore,
            final Set<String> parametersBefore,
            final List<String> deformersAfter,
            final List<String> parametersAfter) {
        return deformersAfter != null
                && parametersAfter != null
                && deformersAfter.size() >= deformersBefore.size()
                && parametersAfter.size() >= parametersBefore.size();
    }

    static boolean templateChangesRestored(
            final Object source, final List<String> addedDeformers, final List<String> addedParameters) {
        try {
            if (addedDeformers != null && !addedDeformers.isEmpty()) {
                final Set<String> currentDeformers = new HashSet<>(NativeModelTemplateBridge.ids(
                        NativeModelTemplateBridge.list(source, NativeModelTemplateBridge.ALL_DEFORMERS)));
                for (String deformerId : addedDeformers) {
                    if (currentDeformers.contains(deformerId)) {
                        return false;
                    }
                }
            }
            if (addedParameters != null && !addedParameters.isEmpty()) {
                final Set<String> currentParameters = new HashSet<>(NativeModelTemplateBridge.ids(
                        NativeModelTemplateBridge.list(source, NativeModelTemplateBridge.ALL_PARAMETERS)));
                for (String parameterId : addedParameters) {
                    if (currentParameters.contains(parameterId)) {
                        return false;
                    }
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private record LegacyHostContext(
            NativeLegacyModelTemplateResolver.ResolvedLegacyTemplateApi api,
            Object app,
            Object document,
            Object mode,
            Object source) {}
}
