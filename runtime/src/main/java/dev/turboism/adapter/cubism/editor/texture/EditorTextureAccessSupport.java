package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Package-private stateless helpers shared across the Cubism Editor texture access classes.
 */
final class EditorTextureAccessSupport {
    private static final CallSiteScope<GeneratedEditorTextureCallSites> SCOPE = new CallSiteScope<>(
            GeneratedEditorTextureCallSites::bind,
            GeneratedEditorTextureCallSites::isClosed,
            GeneratedEditorTextureCallSites::close);

    static <T> T withHandles(
            final VerifiedMemberResolver resolver, final Function<GeneratedEditorTextureCallSites, T> action) {
        return SCOPE.withHandles(resolver, action);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorTextureCallSites handles,
            final Function<GeneratedEditorTextureCallSites, T> action) {
        return SCOPE.runWithScope(resolver, handles, action);
    }

    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";

    private EditorTextureAccessSupport() {}

    static void vetoOrThrow(
            final TextureAtlasLifecycleEvents lifecycleEvents,
            final TextureAtlasLifecycleEvent.Operation operation,
            final String label) {
        if (lifecycleEvents == null) {
            return;
        }
        final Optional<String> vetoReason = lifecycleEvents.veto(operation, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    static <T> T runVetoedLifecycle(
            final TextureAtlasLifecycleEvents lifecycleEvents,
            final TextureAtlasLifecycleEvent.Operation operation,
            final String label,
            final Supplier<T> action) {
        vetoOrThrow(lifecycleEvents, operation, label);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.before(operation, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final T result = action.get();
                        if (lifecycleEvents != null) {
                            lifecycleEvents.on(operation);
                        }
                        succeeded = true;
                        return result;
                    } finally {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.after(operation, succeeded, Optional.empty());
                        }
                    }
                },
                ignored -> true);
    }

    static void vetoOrThrow(
            final ModelImageLifecycleEvents lifecycleEvents,
            final ModelImageLifecycleEvents.Context context,
            final String label) {
        if (lifecycleEvents == null) {
            return;
        }
        final Optional<String> vetoReason = lifecycleEvents.veto(context);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    static <T> T runVetoedLifecycle(
            final ModelImageLifecycleEvents lifecycleEvents,
            final ModelImageLifecycleEvents.Context context,
            final String label,
            final Supplier<T> action) {
        vetoOrThrow(lifecycleEvents, context, label);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.before(context);
                    }
                    boolean succeeded = false;
                    try {
                        final T result = action.get();
                        if (lifecycleEvents != null) {
                            lifecycleEvents.on(context);
                        }
                        succeeded = true;
                        return result;
                    } finally {
                        if (lifecycleEvents != null) {
                            lifecycleEvents.after(context, succeeded);
                        }
                    }
                },
                ignored -> true);
    }

    static void runVetoedConfirmedLifecycle(
            final ModelImageLifecycleEvents lifecycleEvents,
            final ModelImageLifecycleEvents.Context context,
            final String label,
            final Runnable action) {
        vetoOrThrow(lifecycleEvents, context, label);
        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            if (lifecycleEvents != null) {
                lifecycleEvents.before(context);
            }
            boolean succeeded = false;
            try {
                action.run();
                if (lifecycleEvents != null) {
                    lifecycleEvents.on(context);
                }
                succeeded = true;
            } finally {
                if (lifecycleEvents != null) {
                    lifecycleEvents.after(context, succeeded);
                }
            }
        });
    }

    static void registerAppliedUndo(
            final GeneratedEditorTextureCallSites callSites, final Object edit, final Object undoable) {
        try {
            final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
            if (!Boolean.TRUE.equals(accepted)) {
                throw new IllegalStateException("Cubism rejected the texture Undo entry.");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: nested revert runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            try {
                callSites.textureUndoUndo().invoke(undoable);
            } catch (RuntimeException | Error compensation) {
                // @containment-exempt: compensation failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, compensation);
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorTextureCallSites callSites,
            final Object undoable,
            final Object source,
            final Object app) {
        attachFullRefreshListener(resolver, callSites, undoable, source, app, null);
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorTextureCallSites callSites,
            final Object undoable,
            final Object source,
            final Object app,
            final Object modelImageToReset) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            if (modelImageToReset != null) {
                callSites.modelImageReset().invoke(modelImageToReset);
            }
            callSites.modelSourceUpdateInstances().invoke(source);
            final Object completePack = callSites.appControllerCompletePack().invoke(app);
            callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
            callSites.completePackUpdateProject().invoke(completePack);
            callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            return null;
        });
        callSites.undoAddListener().invoke(undoable, listener);
    }

    static void attachFullRefreshListener(
            final VerifiedMemberResolver resolver,
            final Object undoable,
            final Object source,
            final Object app,
            final Object modelImageToReset) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            EditorTextureAccessSupport.withHandles(resolver, callSites -> {
                if (modelImageToReset != null) {
                    callSites.modelImageReset().invoke(modelImageToReset);
                }
                callSites.modelSourceUpdateInstances().invoke(source);
                final Object completePack =
                        callSites.appControllerCompletePack().invoke(app);
                callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
                callSites.completePackUpdateProject().invoke(completePack);
                callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                return null;
            });
            return null;
        });
        EditorTextureAccessSupport.withHandles(resolver, callSites -> {
            callSites.undoAddListener().invoke(undoable, listener);
            return null;
        });
    }

    static Object textureManager(final GeneratedEditorTextureCallSites callSites, final Object source) {
        final Object manager = callSites.modelSourceTextureManager().invoke(source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    static Object textureManager(final VerifiedMemberResolver resolver, final Object source) {
        return EditorTextureAccessSupport.withHandles(resolver, callSites -> textureManager(callSites, source));
    }

    static Object handler(final GeneratedEditorTextureCallSites callSites, final Object source) {
        final Object handler = callSites.textureManagerHandler().invoke(textureManager(callSites, source));
        if (handler == null) {
            throw new IllegalStateException("Editor texture handler is unavailable.");
        }
        return handler;
    }

    static List<?> list(
            final GeneratedEditorTextureCallSites callSites,
            final String alias,
            final Object target,
            final String label) {
        final Object raw = (switch (alias) {
                    case "cubism.editor-command.canvas.edit-mode" -> callSites.editorCommandCanvasEditMode();
                    case "cubism.editor-command.canvas.is-editing" -> callSites.editorCommandCanvasIsEditing();
                    case "cubism.editor-model.app-controller.complete-pack" -> callSites.appControllerCompletePack();
                    case "cubism.editor-model.app-controller.current-document" ->
                        callSites.appControllerCurrentDocument();
                    case "cubism.editor-model.art-mesh-source.set-texture" -> callSites.artMeshSourceSetTexture();
                    case "cubism.editor-model.art-mesh-source.set-texture-state" ->
                        callSites.artMeshSourceSetTextureState();
                    case "cubism.editor-model.art-mesh-source.set-uvs" -> callSites.artMeshSourceSetUvs();
                    case "cubism.editor-model.art-mesh-source.texture" -> callSites.artMeshSourceTexture();
                    case "cubism.editor-model.art-mesh-source.texture-input-extension" ->
                        callSites.artMeshSourceTextureInputExtension();
                    case "cubism.editor-model.art-mesh-source.texture-state" -> callSites.artMeshSourceTextureState();
                    case "cubism.editor-model.art-mesh-source.uvs" -> callSites.artMeshSourceUvs();
                    case "cubism.editor-model.art-mesh.source" -> callSites.artMeshSource();
                    case "cubism.editor-model.blend.psd-value" -> callSites.blendPsdValue();
                    case "cubism.editor-model.cached-image-param.default" -> callSites.cachedImageParamDefault();
                    case "cubism.editor-model.cached-image.texture" -> callSites.cachedImageTexture();
                    case "cubism.editor-model.complete-pack.repaint-canvas" -> callSites.completePackRepaintCanvas();
                    case "cubism.editor-model.complete-pack.update-part-palette" ->
                        callSites.completePackUpdatePartPalette();
                    case "cubism.editor-model.complete-pack.update-project" -> callSites.completePackUpdateProject();
                    case "cubism.editor-model.editable-mesh-extension.locked" ->
                        callSites.editableMeshExtensionLocked();
                    case "cubism.editor-model.editable-mesh-extension.owner" -> callSites.editableMeshExtensionOwner();
                    case "cubism.editor-model.filter-instance.set-input" -> callSites.filterInstanceSetInput();
                    case "cubism.editor-model.filter-set.add-filter" -> callSites.filterSetAddFilter();
                    case "cubism.editor-model.filter-set.connect-env-output" -> callSites.filterSetConnectEnvOutput();
                    case "cubism.editor-model.filter-set.verify" -> callSites.filterSetVerify();
                    case "cubism.editor-model.filter-value.id" -> callSites.filterValueId();
                    case "cubism.editor-model.guid.value" -> callSites.guidValue();
                    case "cubism.editor-model.id.value" -> callSites.idValue();
                    case "cubism.editor-model.image-resource.height" -> callSites.imageResourceHeight();
                    case "cubism.editor-model.image-resource.image" -> callSites.imageResourceImage();
                    case "cubism.editor-model.image-resource.width" -> callSites.imageResourceWidth();
                    case "cubism.editor-model.layer-entry.blend" -> callSites.layerEntryBlend();
                    case "cubism.editor-model.layer-entry.clipping" -> callSites.layerEntryClipping();
                    case "cubism.editor-model.layer-entry.guid" -> callSites.layerEntryGuid();
                    case "cubism.editor-model.layer-entry.name" -> callSites.layerEntryName();
                    case "cubism.editor-model.layer-entry.opacity" -> callSites.layerEntryOpacity();
                    case "cubism.editor-model.layer-entry.transparency-shapes" ->
                        callSites.layerEntryTransparencyShapes();
                    case "cubism.editor-model.layer-entry.visible" -> callSites.layerEntryVisible();
                    case "cubism.editor-model.layer-group.children" -> callSites.layerGroupChildren();
                    case "cubism.editor-model.layer-group.layer-identifier" -> callSites.layerGroupLayerIdentifier();
                    case "cubism.editor-model.layer-identifier.id" -> callSites.layerIdentifierId();
                    case "cubism.editor-model.layer-input-data.affine" -> callSites.layerInputDataAffine();
                    case "cubism.editor-model.layer-input-data.clipping-on-texture-px" ->
                        callSites.layerInputDataClippingOnTexturePx();
                    case "cubism.editor-model.layer-input-data.layer" -> callSites.layerInputDataLayer();
                    case "cubism.editor-model.layer-selector-map.get" -> callSites.layerSelectorMapGet();
                    case "cubism.editor-model.layer-selector-map.image-to-layer-input" ->
                        callSites.layerSelectorMapImageToLayerInput();
                    case "cubism.editor-model.layer.bounds" -> callSites.layerBounds();
                    case "cubism.editor-model.layer.layer-identifier" -> callSites.layerLayerIdentifier();
                    case "cubism.editor-model.layered-image-wrapper.image" -> callSites.layeredImageWrapperImage();
                    case "cubism.editor-model.layered-image-wrapper.import-time" ->
                        callSites.layeredImageWrapperImportTime();
                    case "cubism.editor-model.layered-image-wrapper.modified-time" ->
                        callSites.layeredImageWrapperModifiedTime();
                    case "cubism.editor-model.layered-image-wrapper.replaced" ->
                        callSites.layeredImageWrapperReplaced();
                    case "cubism.editor-model.layered-image.children" -> callSites.layeredImageChildren();
                    case "cubism.editor-model.layered-image.guid" -> callSites.layeredImageGuid();
                    case "cubism.editor-model.layered-image.height" -> callSites.layeredImageHeight();
                    case "cubism.editor-model.layered-image.name" -> callSites.layeredImageName();
                    case "cubism.editor-model.layered-image.psd-doc" -> callSites.layeredImagePsdDoc();
                    case "cubism.editor-model.layered-image.psd-file" -> callSites.layeredImagePsdFile();
                    case "cubism.editor-model.layered-image.save-psd" -> callSites.layeredImageSavePsd();
                    case "cubism.editor-model.layered-image.width" -> callSites.layeredImageWidth();
                    case "cubism.editor-model.model-image-filter-env.current-image-guid" ->
                        callSites.modelImageFilterEnvCurrentImageGuid();
                    case "cubism.editor-model.model-image-filter-env.has-current-image-guid" ->
                        callSites.modelImageFilterEnvHasCurrentImageGuid();
                    case "cubism.editor-model.model-image-filter-env.has-layer-input-data" ->
                        callSites.modelImageFilterEnvHasLayerInputData();
                    case "cubism.editor-model.model-image-filter-env.layer-input-data" ->
                        callSites.modelImageFilterEnvLayerInputData();
                    case "cubism.editor-model.model-image-filter-env.output-image" ->
                        callSites.modelImageFilterEnvOutputImage();
                    case "cubism.editor-model.model-image-filter-env.output-transform" ->
                        callSites.modelImageFilterEnvOutputTransform();
                    case "cubism.editor-model.model-image-filter-env.set-current-image-guid" ->
                        callSites.modelImageFilterEnvSetCurrentImageGuid();
                    case "cubism.editor-model.model-image-group.add-linked-layered-image" ->
                        callSites.modelImageGroupAddLinkedLayeredImage();
                    case "cubism.editor-model.model-image-group.group-name" -> callSites.modelImageGroupGroupName();
                    case "cubism.editor-model.model-image-group.linked-raw-image-guids" ->
                        callSites.modelImageGroupLinkedRawImageGuids();
                    case "cubism.editor-model.model-image-group.memo" -> callSites.modelImageGroupMemo();
                    case "cubism.editor-model.model-image-group.model-images" -> callSites.modelImageGroupModelImages();
                    case "cubism.editor-model.model-image.current-layer-input-data" ->
                        callSites.modelImageCurrentLayerInputData();
                    case "cubism.editor-model.model-image.guid" -> callSites.modelImageGuid();
                    case "cubism.editor-model.model-image.height" -> callSites.modelImageHeight();
                    case "cubism.editor-model.model-image.input-filter" -> callSites.modelImageInputFilter();
                    case "cubism.editor-model.model-image.input-filter-env" -> callSites.modelImageInputFilterEnv();
                    case "cubism.editor-model.model-image.linked-raw-image-guids" ->
                        callSites.modelImageLinkedRawImageGuids();
                    case "cubism.editor-model.model-image.memo" -> callSites.modelImageMemo();
                    case "cubism.editor-model.model-image.name" -> callSites.modelImageName();
                    case "cubism.editor-model.model-image.reset" -> callSites.modelImageReset();
                    case "cubism.editor-model.model-image.set-memo" -> callSites.modelImageSetMemo();
                    case "cubism.editor-model.model-image.width" -> callSites.modelImageWidth();
                    case "cubism.editor-model.model-source.all-art-meshes" -> callSites.modelSourceAllArtMeshes();
                    case "cubism.editor-model.model-source.current-instance" -> callSites.modelSourceCurrentInstance();
                    case "cubism.editor-model.model-source.guid" -> callSites.modelSourceGuid();
                    case "cubism.editor-model.model-source.texture-manager" -> callSites.modelSourceTextureManager();
                    case "cubism.editor-model.model-source.update-instances" -> callSites.modelSourceUpdateInstances();
                    case "cubism.editor-model.model.all-art-meshes" -> callSites.modelAllArtMeshes();
                    case "cubism.editor-model.modeling-document.model-source" ->
                        callSites.modelingDocumentModelSource();
                    case "cubism.editor-model.parameter-controllable-source.all-parent-deformers" ->
                        callSites.parameterControllableSourceAllParentDeformers();
                    case "cubism.editor-model.parameter-controllable-source.extensions" ->
                        callSites.parameterControllableSourceExtensions();
                    case "cubism.editor-model.parameter-controllable-source.id" ->
                        callSites.parameterControllableSourceId();
                    case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                        callSites.parameterControllableSourceLockedInHierarchy();
                    case "cubism.editor-model.psd-blend.key" -> callSites.psdBlendKey();
                    case "cubism.editor-model.psd-document.parse-file" -> callSites.psdDocumentParseFile();
                    case "cubism.editor-model.psd-import-process.replace" -> callSites.psdImportProcessReplace();
                    case "cubism.editor-model.rect.height" -> callSites.rectHeight();
                    case "cubism.editor-model.rect.width" -> callSites.rectWidth();
                    case "cubism.editor-model.rect.x" -> callSites.rectX();
                    case "cubism.editor-model.rect.y" -> callSites.rectY();
                    case "cubism.editor-model.texture-atlas-guid" -> callSites.textureAtlasGuid();
                    case "cubism.editor-model.texture-atlas.atlas-version" -> callSites.textureAtlasAtlasVersion();
                    case "cubism.editor-model.texture-atlas.cached-atlas-image" ->
                        callSites.textureAtlasCachedAtlasImage();
                    case "cubism.editor-model.texture-atlas.guid" -> callSites.textureAtlasGuid_method();
                    case "cubism.editor-model.texture-atlas.height" -> callSites.textureAtlasHeight();
                    case "cubism.editor-model.texture-atlas.lock-cached-atlas-image" ->
                        callSites.textureAtlasLockCachedAtlasImage();
                    case "cubism.editor-model.texture-atlas.model-images" -> callSites.textureAtlasModelImages();
                    case "cubism.editor-model.texture-atlas.name" -> callSites.textureAtlasName();
                    case "cubism.editor-model.texture-atlas.width" -> callSites.textureAtlasWidth();
                    case "cubism.editor-model.texture-handler.add-model-image-group" ->
                        callSites.textureHandlerAddModelImageGroup();
                    case "cubism.editor-model.texture-handler.add-texture-atlas" ->
                        callSites.textureHandlerAddTextureAtlas();
                    case "cubism.editor-model.texture-handler.generate-raw-images-from-atlas" ->
                        callSites.textureHandlerGenerateRawImagesFromAtlas();
                    case "cubism.editor-model.texture-handler.remove-model-image" ->
                        callSites.textureHandlerRemoveModelImage();
                    case "cubism.editor-model.texture-handler.remove-raw-image" ->
                        callSites.textureHandlerRemoveRawImage();
                    case "cubism.editor-model.texture-handler.remove-texture-atlas" ->
                        callSites.textureHandlerRemoveTextureAtlas();
                    case "cubism.editor-model.texture-input-extension.add-input" ->
                        callSites.textureInputExtensionAddInput();
                    case "cubism.editor-model.texture-input-extension.current-input" ->
                        callSites.textureInputExtensionCurrentInput();
                    case "cubism.editor-model.texture-input-extension.current-texture-input-data" ->
                        callSites.textureInputExtensionCurrentTextureInputData();
                    case "cubism.editor-model.texture-input-extension.inputs" ->
                        callSites.textureInputExtensionInputs();
                    case "cubism.editor-model.texture-input-extension.model-image-input" ->
                        callSites.textureInputExtensionModelImageInput();
                    case "cubism.editor-model.texture-input-extension.remove-input" ->
                        callSites.textureInputExtensionRemoveInput();
                    case "cubism.editor-model.texture-input-extension.set-current-input" ->
                        callSites.textureInputExtensionSetCurrentInput();
                    case "cubism.editor-model.texture-input-extension.texture-atlas-input" ->
                        callSites.textureInputExtensionTextureAtlasInput();
                    case "cubism.editor-model.texture-input-extension.texture-inputs" ->
                        callSites.textureInputExtensionTextureInputs();
                    case "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs" ->
                        callSites.textureInputExtensionUpdateArtMeshSourceUvs();
                    case "cubism.editor-model.texture-input-model-image.cached-image" ->
                        callSites.textureInputModelImageCachedImage();
                    case "cubism.editor-model.texture-input-model-image.model-image" ->
                        callSites.textureInputModelImageModelImage();
                    case "cubism.editor-model.texture-input-model-image.model-image-guid" ->
                        callSites.textureInputModelImageModelImageGuid();
                    case "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid" ->
                        callSites.textureInputTextureAtlasRegionTextureAtlasGuid();
                    case "cubism.editor-model.texture-input.cached-image" -> callSites.textureInputCachedImage();
                    case "cubism.editor-model.texture-manager.all-model-images" ->
                        callSites.textureManagerAllModelImages();
                    case "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups" ->
                        callSites.textureManagerArtMeshUsableModelImageGroups();
                    case "cubism.editor-model.texture-manager.change-input-to-atlas" ->
                        callSites.textureManagerChangeInputToAtlas();
                    case "cubism.editor-model.texture-manager.change-input-to-model-image" ->
                        callSites.textureManagerChangeInputToModelImage();
                    case "cubism.editor-model.texture-manager.handler" -> callSites.textureManagerHandler();
                    case "cubism.editor-model.texture-manager.is-model-image-mode" ->
                        callSites.textureManagerIsModelImageMode();
                    case "cubism.editor-model.texture-manager.model-image-groups" ->
                        callSites.textureManagerModelImageGroups();
                    case "cubism.editor-model.texture-manager.preview-reduction-ratio" ->
                        callSites.textureManagerPreviewReductionRatio();
                    case "cubism.editor-model.texture-manager.raw-images" -> callSites.textureManagerRawImages();
                    case "cubism.editor-model.texture-manager.set-preview-reduction-ratio" ->
                        callSites.textureManagerSetPreviewReductionRatio();
                    case "cubism.editor-model.texture-manager.texture-atlases" ->
                        callSites.textureManagerTextureAtlases();
                    case "cubism.editor-model.texture-undo.force-redo" -> callSites.textureUndoForceRedo();
                    case "cubism.editor-model.texture-undo.undo" -> callSites.textureUndoUndo();
                    case "cubism.editor-model.undo.add" -> callSites.undoAdd();
                    case "cubism.editor-model.undo.add-listener" -> callSites.undoAddListener();
                    case "cubism.editor-model.undo.execute-undo" -> callSites.undoExecuteUndo();
                    case "cubism.editor-model.undo.group-undo" -> callSites.undoGroupUndo();
                    case "cubism.editor-model.uu-undo.local-simple-create" -> callSites.uuUndoLocalSimpleCreate();
                    case "cubism.texture-atlas.affine.translate" -> callSites.textureAtlasAffineTranslate();
                    case "cubism.texture-atlas.atlas.entries" -> callSites.textureAtlasAtlasEntries();
                    case "cubism.texture-atlas.entry.image" -> callSites.textureAtlasEntryImage();
                    case "cubism.texture-atlas.entry.transform" -> callSites.textureAtlasEntryTransform();
                    case "cubism.texture-atlas.image.guid" -> callSites.textureAtlasImageGuid();
                    case "cubism.texture-atlas.texture-input-relink.rebuild" ->
                        callSites.textureAtlasTextureInputRelinkRebuild();
                    case "cubism.texture-atlas.texture-manager.change-input-to-atlas" ->
                        callSites.textureAtlasTextureManagerChangeInputToAtlas();
                    case "cubism.texture-atlas.texture-manager.reinit-input" ->
                        callSites.textureAtlasTextureManagerReinitInput();
                    case "cubism.texture-atlas.undo.force-redo" -> callSites.textureAtlasUndoForceRedo();
                    default -> throw new IllegalArgumentException("Unknown texture list alias: " + alias);
                })
                .invoke(target);
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        return values;
    }

    static List<?> list(final Object value, final String label) {
        if (value == null || !(value instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        final List<Object> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    static String guidValue(final GeneratedEditorTextureCallSites callSites, final Object guid, final String label) {
        final Object raw = callSites.guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    static String guidValue(final VerifiedMemberResolver resolver, final Object guid, final String label) {
        if (guid == null) {
            throw new IllegalStateException("Editor " + label + " GUID is unavailable.");
        }
        return EditorTextureAccessSupport.withHandles(resolver, callSites -> guidValue(callSites, guid, label));
    }

    static int dimension(
            final GeneratedEditorTextureCallSites callSites,
            final Object image,
            final String alias,
            final String label) {
        final Object raw = (switch (alias) {
                    case "cubism.editor-command.canvas.edit-mode" -> callSites.editorCommandCanvasEditMode();
                    case "cubism.editor-command.canvas.is-editing" -> callSites.editorCommandCanvasIsEditing();
                    case "cubism.editor-model.app-controller.complete-pack" -> callSites.appControllerCompletePack();
                    case "cubism.editor-model.app-controller.current-document" ->
                        callSites.appControllerCurrentDocument();
                    case "cubism.editor-model.art-mesh-source.set-texture" -> callSites.artMeshSourceSetTexture();
                    case "cubism.editor-model.art-mesh-source.set-texture-state" ->
                        callSites.artMeshSourceSetTextureState();
                    case "cubism.editor-model.art-mesh-source.set-uvs" -> callSites.artMeshSourceSetUvs();
                    case "cubism.editor-model.art-mesh-source.texture" -> callSites.artMeshSourceTexture();
                    case "cubism.editor-model.art-mesh-source.texture-input-extension" ->
                        callSites.artMeshSourceTextureInputExtension();
                    case "cubism.editor-model.art-mesh-source.texture-state" -> callSites.artMeshSourceTextureState();
                    case "cubism.editor-model.art-mesh-source.uvs" -> callSites.artMeshSourceUvs();
                    case "cubism.editor-model.art-mesh.source" -> callSites.artMeshSource();
                    case "cubism.editor-model.blend.psd-value" -> callSites.blendPsdValue();
                    case "cubism.editor-model.cached-image-param.default" -> callSites.cachedImageParamDefault();
                    case "cubism.editor-model.cached-image.texture" -> callSites.cachedImageTexture();
                    case "cubism.editor-model.complete-pack.repaint-canvas" -> callSites.completePackRepaintCanvas();
                    case "cubism.editor-model.complete-pack.update-part-palette" ->
                        callSites.completePackUpdatePartPalette();
                    case "cubism.editor-model.complete-pack.update-project" -> callSites.completePackUpdateProject();
                    case "cubism.editor-model.editable-mesh-extension.locked" ->
                        callSites.editableMeshExtensionLocked();
                    case "cubism.editor-model.editable-mesh-extension.owner" -> callSites.editableMeshExtensionOwner();
                    case "cubism.editor-model.filter-instance.set-input" -> callSites.filterInstanceSetInput();
                    case "cubism.editor-model.filter-set.add-filter" -> callSites.filterSetAddFilter();
                    case "cubism.editor-model.filter-set.connect-env-output" -> callSites.filterSetConnectEnvOutput();
                    case "cubism.editor-model.filter-set.verify" -> callSites.filterSetVerify();
                    case "cubism.editor-model.filter-value.id" -> callSites.filterValueId();
                    case "cubism.editor-model.guid.value" -> callSites.guidValue();
                    case "cubism.editor-model.id.value" -> callSites.idValue();
                    case "cubism.editor-model.image-resource.height" -> callSites.imageResourceHeight();
                    case "cubism.editor-model.image-resource.image" -> callSites.imageResourceImage();
                    case "cubism.editor-model.image-resource.width" -> callSites.imageResourceWidth();
                    case "cubism.editor-model.layer-entry.blend" -> callSites.layerEntryBlend();
                    case "cubism.editor-model.layer-entry.clipping" -> callSites.layerEntryClipping();
                    case "cubism.editor-model.layer-entry.guid" -> callSites.layerEntryGuid();
                    case "cubism.editor-model.layer-entry.name" -> callSites.layerEntryName();
                    case "cubism.editor-model.layer-entry.opacity" -> callSites.layerEntryOpacity();
                    case "cubism.editor-model.layer-entry.transparency-shapes" ->
                        callSites.layerEntryTransparencyShapes();
                    case "cubism.editor-model.layer-entry.visible" -> callSites.layerEntryVisible();
                    case "cubism.editor-model.layer-group.children" -> callSites.layerGroupChildren();
                    case "cubism.editor-model.layer-group.layer-identifier" -> callSites.layerGroupLayerIdentifier();
                    case "cubism.editor-model.layer-identifier.id" -> callSites.layerIdentifierId();
                    case "cubism.editor-model.layer-input-data.affine" -> callSites.layerInputDataAffine();
                    case "cubism.editor-model.layer-input-data.clipping-on-texture-px" ->
                        callSites.layerInputDataClippingOnTexturePx();
                    case "cubism.editor-model.layer-input-data.layer" -> callSites.layerInputDataLayer();
                    case "cubism.editor-model.layer-selector-map.get" -> callSites.layerSelectorMapGet();
                    case "cubism.editor-model.layer-selector-map.image-to-layer-input" ->
                        callSites.layerSelectorMapImageToLayerInput();
                    case "cubism.editor-model.layer.bounds" -> callSites.layerBounds();
                    case "cubism.editor-model.layer.layer-identifier" -> callSites.layerLayerIdentifier();
                    case "cubism.editor-model.layered-image-wrapper.image" -> callSites.layeredImageWrapperImage();
                    case "cubism.editor-model.layered-image-wrapper.import-time" ->
                        callSites.layeredImageWrapperImportTime();
                    case "cubism.editor-model.layered-image-wrapper.modified-time" ->
                        callSites.layeredImageWrapperModifiedTime();
                    case "cubism.editor-model.layered-image-wrapper.replaced" ->
                        callSites.layeredImageWrapperReplaced();
                    case "cubism.editor-model.layered-image.children" -> callSites.layeredImageChildren();
                    case "cubism.editor-model.layered-image.guid" -> callSites.layeredImageGuid();
                    case "cubism.editor-model.layered-image.height" -> callSites.layeredImageHeight();
                    case "cubism.editor-model.layered-image.name" -> callSites.layeredImageName();
                    case "cubism.editor-model.layered-image.psd-doc" -> callSites.layeredImagePsdDoc();
                    case "cubism.editor-model.layered-image.psd-file" -> callSites.layeredImagePsdFile();
                    case "cubism.editor-model.layered-image.save-psd" -> callSites.layeredImageSavePsd();
                    case "cubism.editor-model.layered-image.width" -> callSites.layeredImageWidth();
                    case "cubism.editor-model.model-image-filter-env.current-image-guid" ->
                        callSites.modelImageFilterEnvCurrentImageGuid();
                    case "cubism.editor-model.model-image-filter-env.has-current-image-guid" ->
                        callSites.modelImageFilterEnvHasCurrentImageGuid();
                    case "cubism.editor-model.model-image-filter-env.has-layer-input-data" ->
                        callSites.modelImageFilterEnvHasLayerInputData();
                    case "cubism.editor-model.model-image-filter-env.layer-input-data" ->
                        callSites.modelImageFilterEnvLayerInputData();
                    case "cubism.editor-model.model-image-filter-env.output-image" ->
                        callSites.modelImageFilterEnvOutputImage();
                    case "cubism.editor-model.model-image-filter-env.output-transform" ->
                        callSites.modelImageFilterEnvOutputTransform();
                    case "cubism.editor-model.model-image-filter-env.set-current-image-guid" ->
                        callSites.modelImageFilterEnvSetCurrentImageGuid();
                    case "cubism.editor-model.model-image-group.add-linked-layered-image" ->
                        callSites.modelImageGroupAddLinkedLayeredImage();
                    case "cubism.editor-model.model-image-group.group-name" -> callSites.modelImageGroupGroupName();
                    case "cubism.editor-model.model-image-group.linked-raw-image-guids" ->
                        callSites.modelImageGroupLinkedRawImageGuids();
                    case "cubism.editor-model.model-image-group.memo" -> callSites.modelImageGroupMemo();
                    case "cubism.editor-model.model-image-group.model-images" -> callSites.modelImageGroupModelImages();
                    case "cubism.editor-model.model-image.current-layer-input-data" ->
                        callSites.modelImageCurrentLayerInputData();
                    case "cubism.editor-model.model-image.guid" -> callSites.modelImageGuid();
                    case "cubism.editor-model.model-image.height" -> callSites.modelImageHeight();
                    case "cubism.editor-model.model-image.input-filter" -> callSites.modelImageInputFilter();
                    case "cubism.editor-model.model-image.input-filter-env" -> callSites.modelImageInputFilterEnv();
                    case "cubism.editor-model.model-image.linked-raw-image-guids" ->
                        callSites.modelImageLinkedRawImageGuids();
                    case "cubism.editor-model.model-image.memo" -> callSites.modelImageMemo();
                    case "cubism.editor-model.model-image.name" -> callSites.modelImageName();
                    case "cubism.editor-model.model-image.reset" -> callSites.modelImageReset();
                    case "cubism.editor-model.model-image.set-memo" -> callSites.modelImageSetMemo();
                    case "cubism.editor-model.model-image.width" -> callSites.modelImageWidth();
                    case "cubism.editor-model.model-source.all-art-meshes" -> callSites.modelSourceAllArtMeshes();
                    case "cubism.editor-model.model-source.current-instance" -> callSites.modelSourceCurrentInstance();
                    case "cubism.editor-model.model-source.guid" -> callSites.modelSourceGuid();
                    case "cubism.editor-model.model-source.texture-manager" -> callSites.modelSourceTextureManager();
                    case "cubism.editor-model.model-source.update-instances" -> callSites.modelSourceUpdateInstances();
                    case "cubism.editor-model.model.all-art-meshes" -> callSites.modelAllArtMeshes();
                    case "cubism.editor-model.modeling-document.model-source" ->
                        callSites.modelingDocumentModelSource();
                    case "cubism.editor-model.parameter-controllable-source.all-parent-deformers" ->
                        callSites.parameterControllableSourceAllParentDeformers();
                    case "cubism.editor-model.parameter-controllable-source.extensions" ->
                        callSites.parameterControllableSourceExtensions();
                    case "cubism.editor-model.parameter-controllable-source.id" ->
                        callSites.parameterControllableSourceId();
                    case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                        callSites.parameterControllableSourceLockedInHierarchy();
                    case "cubism.editor-model.psd-blend.key" -> callSites.psdBlendKey();
                    case "cubism.editor-model.psd-document.parse-file" -> callSites.psdDocumentParseFile();
                    case "cubism.editor-model.psd-import-process.replace" -> callSites.psdImportProcessReplace();
                    case "cubism.editor-model.rect.height" -> callSites.rectHeight();
                    case "cubism.editor-model.rect.width" -> callSites.rectWidth();
                    case "cubism.editor-model.rect.x" -> callSites.rectX();
                    case "cubism.editor-model.rect.y" -> callSites.rectY();
                    case "cubism.editor-model.texture-atlas-guid" -> callSites.textureAtlasGuid();
                    case "cubism.editor-model.texture-atlas.atlas-version" -> callSites.textureAtlasAtlasVersion();
                    case "cubism.editor-model.texture-atlas.cached-atlas-image" ->
                        callSites.textureAtlasCachedAtlasImage();
                    case "cubism.editor-model.texture-atlas.guid" -> callSites.textureAtlasGuid_method();
                    case "cubism.editor-model.texture-atlas.height" -> callSites.textureAtlasHeight();
                    case "cubism.editor-model.texture-atlas.lock-cached-atlas-image" ->
                        callSites.textureAtlasLockCachedAtlasImage();
                    case "cubism.editor-model.texture-atlas.model-images" -> callSites.textureAtlasModelImages();
                    case "cubism.editor-model.texture-atlas.name" -> callSites.textureAtlasName();
                    case "cubism.editor-model.texture-atlas.width" -> callSites.textureAtlasWidth();
                    case "cubism.editor-model.texture-handler.add-model-image-group" ->
                        callSites.textureHandlerAddModelImageGroup();
                    case "cubism.editor-model.texture-handler.add-texture-atlas" ->
                        callSites.textureHandlerAddTextureAtlas();
                    case "cubism.editor-model.texture-handler.generate-raw-images-from-atlas" ->
                        callSites.textureHandlerGenerateRawImagesFromAtlas();
                    case "cubism.editor-model.texture-handler.remove-model-image" ->
                        callSites.textureHandlerRemoveModelImage();
                    case "cubism.editor-model.texture-handler.remove-raw-image" ->
                        callSites.textureHandlerRemoveRawImage();
                    case "cubism.editor-model.texture-handler.remove-texture-atlas" ->
                        callSites.textureHandlerRemoveTextureAtlas();
                    case "cubism.editor-model.texture-input-extension.add-input" ->
                        callSites.textureInputExtensionAddInput();
                    case "cubism.editor-model.texture-input-extension.current-input" ->
                        callSites.textureInputExtensionCurrentInput();
                    case "cubism.editor-model.texture-input-extension.current-texture-input-data" ->
                        callSites.textureInputExtensionCurrentTextureInputData();
                    case "cubism.editor-model.texture-input-extension.inputs" ->
                        callSites.textureInputExtensionInputs();
                    case "cubism.editor-model.texture-input-extension.model-image-input" ->
                        callSites.textureInputExtensionModelImageInput();
                    case "cubism.editor-model.texture-input-extension.remove-input" ->
                        callSites.textureInputExtensionRemoveInput();
                    case "cubism.editor-model.texture-input-extension.set-current-input" ->
                        callSites.textureInputExtensionSetCurrentInput();
                    case "cubism.editor-model.texture-input-extension.texture-atlas-input" ->
                        callSites.textureInputExtensionTextureAtlasInput();
                    case "cubism.editor-model.texture-input-extension.texture-inputs" ->
                        callSites.textureInputExtensionTextureInputs();
                    case "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs" ->
                        callSites.textureInputExtensionUpdateArtMeshSourceUvs();
                    case "cubism.editor-model.texture-input-model-image.cached-image" ->
                        callSites.textureInputModelImageCachedImage();
                    case "cubism.editor-model.texture-input-model-image.model-image" ->
                        callSites.textureInputModelImageModelImage();
                    case "cubism.editor-model.texture-input-model-image.model-image-guid" ->
                        callSites.textureInputModelImageModelImageGuid();
                    case "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid" ->
                        callSites.textureInputTextureAtlasRegionTextureAtlasGuid();
                    case "cubism.editor-model.texture-input.cached-image" -> callSites.textureInputCachedImage();
                    case "cubism.editor-model.texture-manager.all-model-images" ->
                        callSites.textureManagerAllModelImages();
                    case "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups" ->
                        callSites.textureManagerArtMeshUsableModelImageGroups();
                    case "cubism.editor-model.texture-manager.change-input-to-atlas" ->
                        callSites.textureManagerChangeInputToAtlas();
                    case "cubism.editor-model.texture-manager.change-input-to-model-image" ->
                        callSites.textureManagerChangeInputToModelImage();
                    case "cubism.editor-model.texture-manager.handler" -> callSites.textureManagerHandler();
                    case "cubism.editor-model.texture-manager.is-model-image-mode" ->
                        callSites.textureManagerIsModelImageMode();
                    case "cubism.editor-model.texture-manager.model-image-groups" ->
                        callSites.textureManagerModelImageGroups();
                    case "cubism.editor-model.texture-manager.preview-reduction-ratio" ->
                        callSites.textureManagerPreviewReductionRatio();
                    case "cubism.editor-model.texture-manager.raw-images" -> callSites.textureManagerRawImages();
                    case "cubism.editor-model.texture-manager.set-preview-reduction-ratio" ->
                        callSites.textureManagerSetPreviewReductionRatio();
                    case "cubism.editor-model.texture-manager.texture-atlases" ->
                        callSites.textureManagerTextureAtlases();
                    case "cubism.editor-model.texture-undo.force-redo" -> callSites.textureUndoForceRedo();
                    case "cubism.editor-model.texture-undo.undo" -> callSites.textureUndoUndo();
                    case "cubism.editor-model.undo.add" -> callSites.undoAdd();
                    case "cubism.editor-model.undo.add-listener" -> callSites.undoAddListener();
                    case "cubism.editor-model.undo.execute-undo" -> callSites.undoExecuteUndo();
                    case "cubism.editor-model.undo.group-undo" -> callSites.undoGroupUndo();
                    case "cubism.editor-model.uu-undo.local-simple-create" -> callSites.uuUndoLocalSimpleCreate();
                    case "cubism.texture-atlas.affine.translate" -> callSites.textureAtlasAffineTranslate();
                    case "cubism.texture-atlas.atlas.entries" -> callSites.textureAtlasAtlasEntries();
                    case "cubism.texture-atlas.entry.image" -> callSites.textureAtlasEntryImage();
                    case "cubism.texture-atlas.entry.transform" -> callSites.textureAtlasEntryTransform();
                    case "cubism.texture-atlas.image.guid" -> callSites.textureAtlasImageGuid();
                    case "cubism.texture-atlas.texture-input-relink.rebuild" ->
                        callSites.textureAtlasTextureInputRelinkRebuild();
                    case "cubism.texture-atlas.texture-manager.change-input-to-atlas" ->
                        callSites.textureAtlasTextureManagerChangeInputToAtlas();
                    case "cubism.texture-atlas.texture-manager.reinit-input" ->
                        callSites.textureAtlasTextureManagerReinitInput();
                    case "cubism.texture-atlas.undo.force-redo" -> callSites.textureAtlasUndoForceRedo();
                    default -> throw new IllegalArgumentException("Unknown texture dimension alias: " + alias);
                })
                .invoke(image);
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException("Editor " + label + " dimension is invalid.");
        }
        return value;
    }

    static int dimension(final Object value, final String label) {
        if (!(value instanceof Integer number) || number < 0) {
            throw new IllegalStateException("Editor " + label + " is invalid.");
        }
        return number;
    }

    static Object findModelImage(
            final GeneratedEditorTextureCallSites callSites, final Object source, final ModelImageId id) {
        for (final Object image : list(
                callSites,
                "cubism.editor-model.texture-manager.all-model-images",
                textureManager(callSites, source),
                "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (guidValue(callSites, guid, "model image").equals(id.value())) {
                return image;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    static Object findModelImage(final VerifiedMemberResolver resolver, final Object manager, final ModelImageId id) {
        return EditorTextureAccessSupport.withHandles(resolver, callSites -> {
            for (final Object image :
                    list(callSites.textureManagerAllModelImages().invoke(manager), "model image")) {
                if (!callSites.modelImageClass().isInstance(image)) {
                    throw new IllegalStateException("model image has an invalid verified host type.");
                }
                final Object guid = callSites.modelImageGuid().invoke(image);
                if (id.value().equals(guidValue(resolver, guid, "model image"))) {
                    return image;
                }
            }
            throw new NoSuchElementException("Cubism model image is absent: " + id.value());
        });
    }

    static Object findModelImageGuid(
            final GeneratedEditorTextureCallSites callSites, final Object source, final ModelImageId id) {
        for (final Object image : list(
                callSites,
                "cubism.editor-model.texture-manager.all-model-images",
                textureManager(callSites, source),
                "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (guidValue(callSites, guid, "model image").equals(id.value())) {
                return guid;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    record SimpleModelImageEntry(ModelImageId id, String name, int width, int height, String memo)
            implements ModelImageEntry {}

    static VerifiedClassCheck classCheck(final GeneratedEditorTextureCallSites callSites, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.app-controller.class" -> callSites.appControllerClass();
            case "cubism.editor-model.art-mesh.class" -> callSites.artMeshClass();
            case "cubism.editor-model.art-mesh-source.class" -> callSites.artMeshSourceClass();
            case "cubism.editor-model.blend.class" -> callSites.blendClass();
            case "cubism.editor-model.editable-mesh-extension.class" -> callSites.editableMeshExtensionClass();
            case "cubism.editor-model.layer.class" -> callSites.layerClass();
            case "cubism.editor-model.layer-entry.class" -> callSites.layerEntryClass();
            case "cubism.editor-model.layer-group.class" -> callSites.layerGroupClass();
            case "cubism.editor-model.layer-identifier.class" -> callSites.layerIdentifierClass();
            case "cubism.editor-model.layer-input-data.class" -> callSites.layerInputDataClass();
            case "cubism.editor-model.layer-selector-map.class" -> callSites.layerSelectorMapClass();
            case "cubism.editor-model.layered-image.class" -> callSites.layeredImageClass();
            case "cubism.editor-model.model-image.class" -> callSites.modelImageClass();
            case "cubism.editor-model.model-image-filter-env.class" -> callSites.modelImageFilterEnvClass();
            case "cubism.editor-model.model-image-group.class" -> callSites.modelImageGroupClass();
            case "cubism.editor-model.modeling-document.class" -> callSites.modelingDocumentClass();
            case "cubism.editor-model.psd-blend.class" -> callSites.psdBlendClass();
            case "cubism.editor-model.psd-document.class" -> callSites.psdDocumentClass();
            case "cubism.editor-model.psd-import-process.class" -> callSites.psdImportProcessClass();
            case "cubism.editor-model.rect.class" -> callSites.rectClass();
            case "cubism.editor-model.texture-atlas.class" -> callSites.textureAtlasClass();
            case "cubism.texture-atlas.entry.class" -> callSites.textureAtlasEntryClass();
            case "cubism.editor-model.texture-input-extension.class" -> callSites.textureInputExtensionClass();
            case "cubism.editor-model.texture-input-model-image.class" -> callSites.textureInputModelImageClass();
            case "cubism.editor-model.texture-input-texture-atlas-region.class" ->
                callSites.textureInputTextureAtlasRegionClass();
            case "cubism.editor-model.undo-listener.class" -> callSites.undoListenerClass();
            default -> throw new IllegalArgumentException("Unknown texture class alias: " + alias);
        };
    }

    static dev.turboism.adapter.cubism.editor.texture.input.TextureInputSnapshotIndex.HostOps
            textureInputSnapshotHostOps(final GeneratedEditorTextureCallSites callSites) {
        return new dev.turboism.adapter.cubism.editor.texture.input.TextureInputSnapshotIndex.HostOps() {
            @Override
            public List<?> allArtMeshes(final Object src) {
                return list(callSites, "cubism.editor-model.model-source.all-art-meshes", src, "art mesh");
            }

            @Override
            public boolean isArtMeshSource(final Object value) {
                return callSites.artMeshSourceClass().isInstance(value);
            }

            @Override
            public Object artMeshIdText(final Object meshSource) {
                return callSites
                        .idValue()
                        .invoke(callSites.parameterControllableSourceId().invoke(meshSource));
            }

            @Override
            public Object artMeshTextureInputExtension(final Object meshSource) {
                return callSites.artMeshSourceTextureInputExtension().invoke(meshSource);
            }

            @Override
            public Object extensionCurrentInput(final Object extension) {
                return callSites.textureInputExtensionCurrentInput().invoke(extension);
            }

            @Override
            public boolean isModelImageInput(final Object currentInput) {
                return callSites.textureInputModelImageClass().isInstance(currentInput);
            }

            @Override
            public Object modelImageFromInput(final Object currentInput) {
                return callSites.textureInputModelImageModelImage().invoke(currentInput);
            }

            @Override
            public boolean isModelImage(final Object value) {
                return callSites.modelImageClass().isInstance(value);
            }

            @Override
            public String modelImageGuid(final Object modelImage) {
                return guidValue(callSites, callSites.modelImageGuid().invoke(modelImage), "model image");
            }

            @Override
            public boolean isTextureAtlasRegionInput(final Object currentInput) {
                return callSites.textureInputTextureAtlasRegionClass().isInstance(currentInput);
            }

            @Override
            public String textureAtlasRegionGuid(final Object currentInput) {
                return guidValue(callSites, callSites.textureAtlasGuid().invoke(currentInput), "texture atlas region");
            }

            @Override
            public Object textureManager(final Object src) {
                return EditorTextureAccessSupport.textureManager(callSites, src);
            }

            @Override
            public List<?> allModelImages(final Object manager) {
                return list(callSites, "cubism.editor-model.texture-manager.all-model-images", manager, "model image");
            }

            @Override
            public List<?> textureAtlases(final Object manager) {
                return list(callSites, "cubism.editor-model.texture-manager.texture-atlases", manager, "texture atlas");
            }

            @Override
            public boolean isTextureAtlas(final Object value) {
                return callSites.textureAtlasClass().isInstance(value);
            }

            @Override
            public String textureAtlasGuid(final Object atlas) {
                return guidValue(callSites, callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas");
            }
        };
    }
}
