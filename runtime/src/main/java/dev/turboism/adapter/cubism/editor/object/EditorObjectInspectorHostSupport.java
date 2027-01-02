package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDeformerInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueInspectorSelectorContract;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.Color;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Read-only inspector snapshot projection and validation helpers for {@link EditorObjectInspectorAccess}. */
/** Host brush, undo, and authorization helpers for {@link EditorObjectInspectorAccess}. */
abstract class EditorObjectInspectorHostSupport {

    static final String CHANGE_TARGET_ACTION = "Turboism: Change Deformer Target";

    /** Envelope refresh shared by the Inspector writes: both palettes, the canvas and dirty state. */
    static final Set<EditorRefreshRequirement> INSPECTOR_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    /** Envelope refresh for default ArtPath brush setting writes. */
    static final Set<EditorRefreshRequirement> DEFAULT_BRUSH_REFRESH = Set.of(
            EditorRefreshRequirement.INSPECTOR, EditorRefreshRequirement.CANVAS, EditorRefreshRequirement.MARK_DIRTY);

    VerifiedMemberResolver resolver;
    volatile GeneratedEditorObjectCallSites callSites;
    boolean ownsCallSites = true;

    GeneratedEditorObjectCallSites handles() {
        GeneratedEditorObjectCallSites current = callSites;
        if (current != null && !current.isClosed()) {
            return current;
        }
        synchronized (this) {
            current = callSites;
            if (current == null || current.isClosed()) {
                current = GeneratedEditorObjectCallSites.bind(resolver);
                callSites = current;
                ownsCallSites = true;
            }
            return current;
        }
    }

    void closeCallSites() {
        final GeneratedEditorObjectCallSites current = callSites;
        callSites = null;
        if (ownsCallSites && current != null) {
            current.close();
        }
    }

    EditorCurrentGuard currentGuard;

    EditorObjectReadCore core;

    EditorAuthoringTransactionCoordinator authoringCoordinator;

    Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;

    EditorAuthoringWriter authoringWriter;

    EditorObjectHierarchyEditAccess hierarchyEditAccess;

    void requireArtPathDefaultBrushWriteAuthorization() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                        EditorArtPathDefaultBrushSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath default brush writes require exact verified Cubism 5.0+ host evidence.");
        }
    }

    void applyDefaultBrushSettingNative(final Object nativeSetting, final ArtPathDefaultBrushSetting target) {
        handles().artPathDefaultBrushSettingSetWidth().invoke(nativeSetting, Float.valueOf(target.width()));
        handles().artPathDefaultBrushSettingSetOpacity().invoke(nativeSetting, Float.valueOf(target.opacity()));
        final Color c = target.color();
        final Object hostColor = handles()
                .newColorCreate()
                .construct(
                        Float.valueOf(c.red()),
                        Float.valueOf(c.green()),
                        Float.valueOf(c.blue()),
                        Float.valueOf(c.alpha()));
        handles().artPathDefaultBrushSettingSetColor().invoke(nativeSetting, hostColor);
        final Object hostGuid = target.brushGuid()
                .map(guid -> handles().newArtPathBrushGuidCreate().construct(guid))
                .orElse(null);
        handles().artPathDefaultBrushSettingSetBrushGuid().invoke(nativeSetting, hostGuid);
    }

    void admitBrushSettingUndo(
            final Object edit, final Object modelSource, final Object setting, final String action, final Object app) {
        final Object undo = handles().newSimpleUndoCreate().construct(action, setting, null);
        EditorAuthoringWrite.requireUndoAccepted(
                handles().undoAdd().invoke(edit, undo, Boolean.TRUE), "Editor ArtPath Brush");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refreshBoth(app);
            return null;
        });
        handles().undoAddListener().invoke(undo, listener);
    }

    Object requireBrushSetting(final Object modelSource) {
        final Object setting = handles().modelSourceArtPathBrushesSetting().invoke(modelSource);
        if (setting == null || !handles().artPathBrushSettingClass().isInstance(setting)) {
            throw unavailable("Editor ArtPath brush setting is unavailable.");
        }
        return setting;
    }

    Optional<Object> findNativeBrushByGuid(final Object setting, final String brushGuid) {
        final Object rawBrushes = handles().artPathBrushSettingBrushes().invoke(setting);
        if (rawBrushes == null) {
            return Optional.empty();
        }
        for (final Object brush : list(rawBrushes, "Editor ArtPath brush catalog")) {
            final Object guidObj = handles().artPathBrushGuid().invoke(brush);
            if (guidObj != null) {
                final String value = string(handles().guidValue().invoke(guidObj), "Editor ArtPath brush GUID");
                if (brushGuid.equals(value)) {
                    return Optional.of(brush);
                }
            }
        }
        return Optional.empty();
    }

    Optional<ArtPathBrushPreset> findBrushPresetByGuid(final Object modelSource, final String brushGuid) {
        return core.artPathBrushes(modelSource).stream()
                .filter(preset -> brushGuid.equals(preset.guid()))
                .findFirst();
    }

    void applyBrushSpec(
            final Object modelSource, final Object brush, final ArtPathBrushSpec spec, final boolean applyIdentity) {
        if (applyIdentity) {
            spec.name().ifPresent(name -> handles().artPathBrushSetName().invoke(brush, name));
            spec.id().ifPresent(id -> {
                final Object nativeId = handles().newArtPathBrushIdCreate().construct(id);
                handles().artPathBrushSetId().invoke(brush, nativeId);
            });
        }
        spec.drawingCurveType().ifPresent(curveType -> {
            final Object hostCurve = hostEnumValue(
                    "cubism.editor-model.art-path-drawing-curve-type.values", "ArtPath drawing curve type", curveType);
            handles().artPathBrushSetDrawingCurveType().invoke(brush, hostCurve);
        });
        spec.widthCoefficient()
                .ifPresent(width -> handles().artPathBrushSetWidthCoefficient().invoke(brush, Float.valueOf(width)));
        spec.textureUvData().ifPresent(uv -> applyBrushTextureUvData(brush, uv));
        spec.fixWidthData().ifPresent(fw -> applyBrushFixWidthData(brush, fw));
        if (spec.clearTextureInput()) {
            clearBrushTextureInput(brush);
        } else if (spec.textureInput().isPresent()) {
            applyBrushTextureInput(modelSource, brush, spec.textureInput().orElseThrow());
        }
        spec.spriteData().ifPresent(spriteData -> applyBrushSpriteData(brush, spriteData));
    }

    void applyBrushSpriteData(final Object brush, final ArtPathBrushPreset.SpriteData spriteData) {
        Object nativeSprite = handles().artPathBrushSpriteData().invoke(brush);
        if (nativeSprite == null) {
            nativeSprite = handles().newArtPathSpriteDataCreate().construct();
            handles().artPathBrushSetSpriteData().invoke(brush, nativeSprite);
        }
        if (nativeSprite == null || !handles().artPathSpriteDataClass().isInstance(nativeSprite)) {
            throw unavailable("Editor ArtPath brush SpriteData is unavailable.");
        }
        handles().artPathSpriteDataSetDensity().invoke(nativeSprite, Float.valueOf(spriteData.density()));
        final int[] atlasSize = new int[spriteData.atlasSizeInfo().size()];
        for (int index = 0; index < atlasSize.length; index++) {
            atlasSize[index] = spriteData.atlasSizeInfo().get(index);
        }
        handles().artPathSpriteDataSetAtlasSizeInfo().invoke(nativeSprite, atlasSize);
        final float[] atlasUv = new float[spriteData.atlasUvInfo().size()];
        for (int index = 0; index < atlasUv.length; index++) {
            atlasUv[index] = spriteData.atlasUvInfo().get(index);
        }
        handles().artPathSpriteDataSetAtlasUvInfo().invoke(nativeSprite, atlasUv);
        handles()
                .artPathSpriteDataSetUseTextureMagnification()
                .invoke(nativeSprite, Float.valueOf(spriteData.useTextureMagnification()));
    }

    void applyBrushTextureUvData(final Object brush, final ArtPathBrushPreset.TextureUvData uv) {
        final Object nativeUv = handles().artPathBrushTextureUvData().invoke(brush);
        if (nativeUv == null || !handles().artPathTextureUvDataClass().isInstance(nativeUv)) {
            throw unavailable("Editor ArtPath brush TextureUvData is unavailable.");
        }
        handles().artPathTextureUvDataSetUp().invoke(nativeUv, Float.valueOf(uv.up()));
        handles().artPathTextureUvDataSetUpInter().invoke(nativeUv, Float.valueOf(uv.upInter()));
        handles().artPathTextureUvDataSetCenter().invoke(nativeUv, Float.valueOf(uv.center()));
        handles().artPathTextureUvDataSetDownInter().invoke(nativeUv, Float.valueOf(uv.downInter()));
        handles().artPathTextureUvDataSetDown().invoke(nativeUv, Float.valueOf(uv.down()));
        handles().artPathTextureUvDataSetInStart().invoke(nativeUv, Float.valueOf(uv.inStart()));
        handles().artPathTextureUvDataSetRepeatStart().invoke(nativeUv, Float.valueOf(uv.repeatStart()));
        handles().artPathTextureUvDataSetRepeatEnd().invoke(nativeUv, Float.valueOf(uv.repeatEnd()));
        handles().artPathTextureUvDataSetOutEnd().invoke(nativeUv, Float.valueOf(uv.outEnd()));
    }

    void applyBrushFixWidthData(final Object brush, final ArtPathBrushPreset.FixWidthData fw) {
        final Object nativeFw = handles().artPathBrushFixWidthData().invoke(brush);
        if (nativeFw == null || !handles().artPathFixWidthDataClass().isInstance(nativeFw)) {
            throw unavailable("Editor ArtPath brush FixWidthData is unavailable.");
        }
        handles().artPathFixWidthDataSetUpFixedWidth().invoke(nativeFw, Float.valueOf(fw.upFixedWidth()));
        handles().artPathFixWidthDataSetDownFixedWidth().invoke(nativeFw, Float.valueOf(fw.downFixedWidth()));
    }

    void clearBrushTextureInput(final Object brush) {
        final Object current = handles().artPathBrushCurrentTextureInput().invoke(brush);
        handles().artPathBrushSetCurrentTextureInput().invoke(brush, new Object[] {null});
        if (current != null) {
            handles().artPathBrushRemoveTextureInput().invoke(brush, current);
        }
    }

    void applyBrushTextureInput(
            final Object modelSource, final Object brush, final ArtPathBrushPreset.TextureInput input) {
        final Object textureManager = handles().modelSourceTextureManager().invoke(modelSource);
        if (textureManager == null) {
            throw unavailable("Editor texture manager is unavailable.");
        }
        final Object nativeInput;
        if (ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE.equals(input.kind())) {
            final Object rawImages = handles().textureManagerAllModelImages().invoke(textureManager);
            Object foundImage = null;
            for (final Object image : list(rawImages, "Editor model images")) {
                final Object guidObj = handles().modelImageGuid().invoke(image);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(handles().guidValue().invoke(guidObj), "ModelImage GUID"))) {
                    foundImage = image;
                    break;
                }
            }
            if (foundImage == null) {
                throw new NoSuchElementException("Model image is absent: " + input.resourceGuid());
            }
            nativeInput = handles().newTextureInputModelImageCreate().construct(brush, foundImage);
        } else {
            final Object rawAtlases = handles().textureManagerTextureAtlases().invoke(textureManager);
            Object foundAtlas = null;
            for (final Object atlas : list(rawAtlases, "Editor texture atlases")) {
                final Object guidObj = handles().textureAtlasGuid().invoke(atlas);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(handles().guidValue().invoke(guidObj), "TextureAtlas GUID"))) {
                    foundAtlas = atlas;
                    break;
                }
            }
            if (foundAtlas == null) {
                throw new NoSuchElementException("Texture atlas is absent: " + input.resourceGuid());
            }
            nativeInput = handles().newTextureInputTextureAtlasRegionCreate().construct(brush, foundAtlas);
        }
        handles().artPathBrushAddTextureInput().invoke(brush, nativeInput);
        handles().artPathBrushSetCurrentTextureInput().invoke(brush, nativeInput);
    }

    Object hostEnumValue(final String valuesAlias, final String label, final String name) {
        final Object values =
                EditorObjectCallSiteRouting.staticMethod(handles(), valuesAlias).invokeStatic();
        if (!(values instanceof Object[] hostValues)) {
            throw unavailable("Editor " + label + " host values are unavailable.");
        }
        for (final Object hostValue : hostValues) {
            if (hostValue instanceof Enum<?> mode && name.equals(mode.name())) {
                return hostValue;
            }
        }
        throw new IllegalArgumentException(label + " " + name + " is not supported by this Cubism host.");
    }

    void requireArtPathBrushWriteAuthorization() {
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw unavailable("Exact-version ArtPath custom brush editing is unavailable.");
        }
    }

    static String requireNonBlankGuid(final String brushGuid) {
        final String trimmed = Objects.requireNonNull(brushGuid, "brushGuid").trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("brushGuid must not be blank");
        }
        return trimmed;
    }

    void writeInspector(
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        writeInspector(modelSource, objectSource, action, false, mutation, verifyApplied);
    }

    void admitArtPathBasicSettingsUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Object app) {
        final Object objectUndo =
                handles().artPathSourceCreateUndoForBasicSettings().invoke(objectSource, action);
        EditorAuthoringWrite.requireUndoAccepted(
                handles().undoAdd().invoke(edit, objectUndo, Boolean.TRUE), "Editor ArtPath");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refreshBoth(app);
            return null;
        });
        handles().undoAddListener().invoke(objectUndo, listener);
    }

    void admitInspectorUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Object app) {
        final Object handler = handles().parameterControllableSourceHandler().invoke(objectSource);
        if (!handles().parameterControllableHandlerClass().isInstance(handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo =
                handles().parameterControllableHandlerCreateUndoForAllEdit().invoke(handler, action);
        EditorAuthoringWrite.requireUndoAccepted(
                handles().undoAdd().invoke(edit, objectUndo, Boolean.TRUE), "Editor Inspector");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            handles().modelSourceUpdateInstances().invoke(modelSource);
            refreshBoth(app);
            return null;
        });
        handles().undoAddListener().invoke(objectUndo, listener);
    }

    void refreshBoth(final Object app) {
        final Object completePack = handles().appControllerCompletePack().invoke(app);
        handles().completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
        handles().completePackUpdateDeformerPalette().invoke(completePack, Boolean.TRUE);
        handles().completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    void verifyModel(final Object modelSource) {
        handles().modelSourceVerifyStatic().invokeStatic(modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    Object glueForm(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        core.currentGlue(identity, modelSource, model, ref);
        final Object idObject = handles().parameterControllableSourceId().invoke(ref.source());
        final Object instance = handles().modelGetObject().invoke(model, idObject);
        if (instance == null) throw unavailable("Editor Glue instance is unavailable.");
        final Object form = handles().glueCurrentKeyform().invoke(instance);
        if (form == null) throw unavailable("Editor Glue current keyform is unavailable.");
        return form;
    }

    boolean targetIsDescendantOf(final Object ownSource, final Object targetSource) {
        Object cursor = targetSource;
        int guard = 0;
        while (cursor != null) {
            if (cursor == ownSource) return true;
            cursor = handles().parameterControllableSourceTargetDeformerSource().invoke(cursor);
            if (++guard > 4096) {
                throw new IllegalStateException("Deformer ancestor chain is cyclic.");
            }
        }
        return false;
    }

    Object rootDeformerGuid() {
        final Object companion = handles().deformerGuidCompanionStaticField().readStatic();
        return handles().deformerGuidRoot().invoke(companion);
    }

    boolean sameColor(final Object hostColor, final Color requested) {
        return number(handles().floatColorRed().invoke(hostColor), "color red") == requested.red()
                && number(handles().floatColorGreen().invoke(hostColor), "color green") == requested.green()
                && number(handles().floatColorBlue().invoke(hostColor), "color blue") == requested.blue()
                && number(handles().floatColorAlpha().invoke(hostColor), "color alpha") == requested.alpha();
    }

    static void requireColorChannels(final Color color) {
        for (float channel : new float[] {color.red(), color.green(), color.blue(), color.alpha()}) {
            if (channel < 0.0F || channel > 1.0F) {
                throw new IllegalArgumentException("color channels must be within [0,1]");
            }
        }
    }

    void requireColorSupportVersion(final Object modelSource) {
        final Object version = handles().modelSourceTargetVersion().invoke(modelSource);
        final Object number = handles().targetVersionNumber().invoke(version);
        if (!(number instanceof Integer value) || value < InspectorIdRules.CUBISM_42_TARGET_VERSION) {
            throw new IllegalStateException(
                    "Deformer colors require a Cubism 4.2+ model target version (CUB3-3264/3265).");
        }
    }

    boolean duplicateObjectId(
            final String identity, final Object modelSource, final Object model, final String candidate) {
        currentGuard.requireCurrent(identity, model);
        final java.util.ArrayList<String> collections = new java.util.ArrayList<>(List.of(
                "cubism.editor-model.model-source.parts",
                "cubism.editor-model.model-source.all-deformers",
                "cubism.editor-model.model-source.all-glues",
                "cubism.editor-model.model-source.all-art-meshes"));
        if (resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.READ_ALIASES)) {
            collections.add("cubism.editor-model.model-source.all-art-paths");
        }
        for (String collectionAlias : collections) {
            final List<?> values = list(
                    EditorObjectCallSiteRouting.method(handles(), collectionAlias)
                            .invoke(modelSource),
                    "Editor object source collection");
            for (Object value : values) {
                final Object idObject =
                        handles().parameterControllableSourceId().invoke(value);
                final String idText = text(handles().idValue().invoke(idObject), "Editor object ID");
                if (idText.equals(candidate)) return true;
            }
        }
        return false;
    }

    void requireDeformerInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorDeformerInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorDeformerInspectorSelectorContract.CAPABILITY_ID,
                EditorDeformerInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Deformer Inspector writes require exact verified host evidence.");
        }
    }

    void requireGlueInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorGlueInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueInspectorSelectorContract.CAPABILITY_ID,
                EditorGlueInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Glue Inspector writes require exact verified host evidence.");
        }
    }

    void requireArtPathInspectorAuthorization() {
        if (!resolver.authorizesFeature(
                EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathSelectorContract.CAPABILITY_ID,
                EditorArtPathSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath Inspector writes require exact verified Cubism 5.0+ host evidence.");
        }
    }

    void requireArtPathAuthoringAuthorization() {
        requireArtPathInspectorAuthorization();
        if (!resolver.authorizesFeature(
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath authoring writes require exact verified Cubism 5.0+ host evidence.");
        }
    }

    abstract void writeInspector(
            Object modelSource,
            Object objectSource,
            String action,
            boolean artPathBasicSettings,
            Runnable mutation,
            BooleanSupplier verifyApplied);
}
