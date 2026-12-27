package dev.turboism.adapter.cubism.editor.object;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
        resolver.invoke(
                "cubism.editor-model.art-path-default-brush-setting.set-width",
                nativeSetting,
                Float.valueOf(target.width()));
        resolver.invoke(
                "cubism.editor-model.art-path-default-brush-setting.set-opacity",
                nativeSetting,
                Float.valueOf(target.opacity()));
        final Color c = target.color();
        final Object hostColor = resolver.construct(
                "cubism.editor-model.color.create",
                Float.valueOf(c.red()),
                Float.valueOf(c.green()),
                Float.valueOf(c.blue()),
                Float.valueOf(c.alpha()));
        resolver.invoke("cubism.editor-model.art-path-default-brush-setting.set-color", nativeSetting, hostColor);
        final Object hostGuid = target.brushGuid()
                .map(guid -> resolver.construct("cubism.editor-model.art-path-brush-guid.create", guid))
                .orElse(null);
        resolver.invoke("cubism.editor-model.art-path-default-brush-setting.set-brush-guid", nativeSetting, hostGuid);
    }

    void admitBrushSettingUndo(
            final Object edit, final Object modelSource, final Object setting, final String action, final Object app) {
        final Object undo = resolver.construct("cubism.editor-model.simple-undo.create", action, setting, null);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE), "Editor ArtPath Brush");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
    }

    Object requireBrushSetting(final Object modelSource) {
        final Object setting =
                resolver.invoke("cubism.editor-model.model-source.art-path-brushes-setting", modelSource);
        if (setting == null || !resolver.isInstance("cubism.editor-model.art-path-brush-setting.class", setting)) {
            throw unavailable("Editor ArtPath brush setting is unavailable.");
        }
        return setting;
    }

    Optional<Object> findNativeBrushByGuid(final Object setting, final String brushGuid) {
        final Object rawBrushes = resolver.invoke("cubism.editor-model.art-path-brush-setting.brushes", setting);
        if (rawBrushes == null) {
            return Optional.empty();
        }
        for (final Object brush : list(rawBrushes, "Editor ArtPath brush catalog")) {
            final Object guidObj = resolver.invoke("cubism.editor-model.art-path-brush.guid", brush);
            if (guidObj != null) {
                final String value =
                        string(resolver.invoke("cubism.editor-model.guid.value", guidObj), "Editor ArtPath brush GUID");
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
            spec.name().ifPresent(name -> resolver.invoke("cubism.editor-model.art-path-brush.set-name", brush, name));
            spec.id().ifPresent(id -> {
                final Object nativeId = resolver.construct("cubism.editor-model.art-path-brush-id.create", id);
                resolver.invoke("cubism.editor-model.art-path-brush.set-id", brush, nativeId);
            });
        }
        spec.drawingCurveType().ifPresent(curveType -> {
            final Object hostCurve = hostEnumValue(
                    "cubism.editor-model.art-path-drawing-curve-type.values", "ArtPath drawing curve type", curveType);
            resolver.invoke("cubism.editor-model.art-path-brush.set-drawing-curve-type", brush, hostCurve);
        });
        spec.widthCoefficient()
                .ifPresent(width -> resolver.invoke(
                        "cubism.editor-model.art-path-brush.set-width-coefficient", brush, Float.valueOf(width)));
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
        Object nativeSprite = resolver.invoke("cubism.editor-model.art-path-brush.sprite-data", brush);
        if (nativeSprite == null) {
            nativeSprite = resolver.construct("cubism.editor-model.art-path-sprite-data.create");
            resolver.invoke("cubism.editor-model.art-path-brush.set-sprite-data", brush, nativeSprite);
        }
        if (nativeSprite == null
                || !resolver.isInstance("cubism.editor-model.art-path-sprite-data.class", nativeSprite)) {
            throw unavailable("Editor ArtPath brush SpriteData is unavailable.");
        }
        resolver.invoke(
                "cubism.editor-model.art-path-sprite-data.set-density",
                nativeSprite,
                Float.valueOf(spriteData.density()));
        final int[] atlasSize = new int[spriteData.atlasSizeInfo().size()];
        for (int index = 0; index < atlasSize.length; index++) {
            atlasSize[index] = spriteData.atlasSizeInfo().get(index);
        }
        resolver.invoke("cubism.editor-model.art-path-sprite-data.set-atlas-size-info", nativeSprite, atlasSize);
        final float[] atlasUv = new float[spriteData.atlasUvInfo().size()];
        for (int index = 0; index < atlasUv.length; index++) {
            atlasUv[index] = spriteData.atlasUvInfo().get(index);
        }
        resolver.invoke("cubism.editor-model.art-path-sprite-data.set-atlas-uv-info", nativeSprite, atlasUv);
        resolver.invoke(
                "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification",
                nativeSprite,
                Float.valueOf(spriteData.useTextureMagnification()));
    }

    void applyBrushTextureUvData(final Object brush, final ArtPathBrushPreset.TextureUvData uv) {
        final Object nativeUv = resolver.invoke("cubism.editor-model.art-path-brush.texture-uv-data", brush);
        if (nativeUv == null || !resolver.isInstance("cubism.editor-model.art-path-texture-uv-data.class", nativeUv)) {
            throw unavailable("Editor ArtPath brush TextureUvData is unavailable.");
        }
        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.set-up", nativeUv, Float.valueOf(uv.up()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-up-inter", nativeUv, Float.valueOf(uv.upInter()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-center", nativeUv, Float.valueOf(uv.center()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-down-inter", nativeUv, Float.valueOf(uv.downInter()));
        resolver.invoke("cubism.editor-model.art-path-texture-uv-data.set-down", nativeUv, Float.valueOf(uv.down()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-in-start", nativeUv, Float.valueOf(uv.inStart()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-start",
                nativeUv,
                Float.valueOf(uv.repeatStart()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-end", nativeUv, Float.valueOf(uv.repeatEnd()));
        resolver.invoke(
                "cubism.editor-model.art-path-texture-uv-data.set-out-end", nativeUv, Float.valueOf(uv.outEnd()));
    }

    void applyBrushFixWidthData(final Object brush, final ArtPathBrushPreset.FixWidthData fw) {
        final Object nativeFw = resolver.invoke("cubism.editor-model.art-path-brush.fix-width-data", brush);
        if (nativeFw == null || !resolver.isInstance("cubism.editor-model.art-path-fix-width-data.class", nativeFw)) {
            throw unavailable("Editor ArtPath brush FixWidthData is unavailable.");
        }
        resolver.invoke(
                "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width",
                nativeFw,
                Float.valueOf(fw.upFixedWidth()));
        resolver.invoke(
                "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width",
                nativeFw,
                Float.valueOf(fw.downFixedWidth()));
    }

    void clearBrushTextureInput(final Object brush) {
        final Object current = resolver.invoke("cubism.editor-model.art-path-brush.current-texture-input", brush);
        resolver.invoke("cubism.editor-model.art-path-brush.set-current-texture-input", brush, new Object[] {null});
        if (current != null) {
            resolver.invoke("cubism.editor-model.art-path-brush.remove-texture-input", brush, current);
        }
    }

    void applyBrushTextureInput(
            final Object modelSource, final Object brush, final ArtPathBrushPreset.TextureInput input) {
        final Object textureManager = resolver.invoke("cubism.editor-model.model-source.texture-manager", modelSource);
        if (textureManager == null) {
            throw unavailable("Editor texture manager is unavailable.");
        }
        final Object nativeInput;
        if (ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE.equals(input.kind())) {
            final Object rawImages =
                    resolver.invoke("cubism.editor-model.texture-manager.all-model-images", textureManager);
            Object foundImage = null;
            for (final Object image : list(rawImages, "Editor model images")) {
                final Object guidObj = resolver.invoke("cubism.editor-model.model-image.guid", image);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(
                                        resolver.invoke("cubism.editor-model.guid.value", guidObj),
                                        "ModelImage GUID"))) {
                    foundImage = image;
                    break;
                }
            }
            if (foundImage == null) {
                throw new NoSuchElementException("Model image is absent: " + input.resourceGuid());
            }
            nativeInput = resolver.construct("cubism.editor-model.texture-input-model-image.create", brush, foundImage);
        } else {
            final Object rawAtlases =
                    resolver.invoke("cubism.editor-model.texture-manager.texture-atlases", textureManager);
            Object foundAtlas = null;
            for (final Object atlas : list(rawAtlases, "Editor texture atlases")) {
                final Object guidObj = resolver.invoke("cubism.editor-model.texture-atlas.guid", atlas);
                if (guidObj != null
                        && input.resourceGuid()
                                .equals(string(
                                        resolver.invoke("cubism.editor-model.guid.value", guidObj),
                                        "TextureAtlas GUID"))) {
                    foundAtlas = atlas;
                    break;
                }
            }
            if (foundAtlas == null) {
                throw new NoSuchElementException("Texture atlas is absent: " + input.resourceGuid());
            }
            nativeInput = resolver.construct(
                    "cubism.editor-model.texture-input-texture-atlas-region.create", brush, foundAtlas);
        }
        resolver.invoke("cubism.editor-model.art-path-brush.add-texture-input", brush, nativeInput);
        resolver.invoke("cubism.editor-model.art-path-brush.set-current-texture-input", brush, nativeInput);
    }

    Object hostEnumValue(final String valuesAlias, final String label, final String name) {
        final Object values = resolver.invokeStatic(valuesAlias);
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
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.art-path-source.create-undo-for-basic-settings", objectSource, action);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE), "Editor ArtPath");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    void admitInspectorUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Object app) {
        final Object handler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit", handler, action);
        EditorAuthoringWrite.requireUndoAccepted(
                resolver.invoke("cubism.editor-model.undo.add", edit, objectUndo, Boolean.TRUE), "Editor Inspector");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refreshBoth(app);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", objectUndo, listener);
    }

    void refreshBoth(final Object app) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke("cubism.editor-model.complete-pack.update-part-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.update-deformer-palette", completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    void verifyModel(final Object modelSource) {
        resolver.invokeStatic(
                "cubism.editor-model.model-source.verify", modelSource, Boolean.TRUE, null, Integer.valueOf(2), null);
    }

    Object glueForm(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
        core.currentGlue(identity, modelSource, model, ref);
        final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", ref.source());
        final Object instance = resolver.invoke("cubism.editor-model.model.get-object", model, idObject);
        if (instance == null) throw unavailable("Editor Glue instance is unavailable.");
        final Object form = resolver.invoke("cubism.editor-model.glue.current-keyform", instance);
        if (form == null) throw unavailable("Editor Glue current keyform is unavailable.");
        return form;
    }

    boolean targetIsDescendantOf(final Object ownSource, final Object targetSource) {
        Object cursor = targetSource;
        int guard = 0;
        while (cursor != null) {
            if (cursor == ownSource) return true;
            cursor =
                    resolver.invoke("cubism.editor-model.parameter-controllable-source.target-deformer-source", cursor);
            if (++guard > 4096) {
                throw new IllegalStateException("Deformer ancestor chain is cyclic.");
            }
        }
        return false;
    }

    Object rootDeformerGuid() {
        final Object companion = resolver.readStaticField("cubism.editor-model.deformer-guid.companion");
        return resolver.invoke("cubism.editor-model.deformer-guid.root", companion);
    }

    boolean sameColor(final Object hostColor, final Color requested) {
        return number(resolver.invoke("cubism.editor-model.float-color.red", hostColor), "color red") == requested.red()
                && number(resolver.invoke("cubism.editor-model.float-color.green", hostColor), "color green")
                        == requested.green()
                && number(resolver.invoke("cubism.editor-model.float-color.blue", hostColor), "color blue")
                        == requested.blue()
                && number(resolver.invoke("cubism.editor-model.float-color.alpha", hostColor), "color alpha")
                        == requested.alpha();
    }

    static void requireColorChannels(final Color color) {
        for (float channel : new float[] {color.red(), color.green(), color.blue(), color.alpha()}) {
            if (channel < 0.0F || channel > 1.0F) {
                throw new IllegalArgumentException("color channels must be within [0,1]");
            }
        }
    }

    void requireColorSupportVersion(final Object modelSource) {
        final Object version = resolver.invoke("cubism.editor-model.model-source.target-version", modelSource);
        final Object number = resolver.invoke("cubism.editor-model.target-version.number", version);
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
            final List<?> values =
                    list(resolver.invoke(collectionAlias, modelSource), "Editor object source collection");
            for (Object value : values) {
                final Object idObject = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", value);
                final String idText =
                        text(resolver.invoke("cubism.editor-model.id.value", idObject), "Editor object ID");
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
