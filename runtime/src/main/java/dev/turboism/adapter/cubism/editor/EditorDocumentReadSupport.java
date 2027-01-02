package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verified read-only projections of Editor document families: physics settings,
 * animation file contents, and auto-Yure evaluations.
 *
 * <p>Every projection is generation-bound through the shared model guard and
 * fails closed unless the exact verified capability is authorized. Reads never
 * mutate host state.</p>
 */
/** Shared read and coercion helpers for {@link EditorDocumentReadAccess}. */
abstract class EditorDocumentReadSupport {

    VerifiedMemberResolver resolver;
    GeneratedEditorCoreCallSites coreCallSites;
    boolean ownsCoreCallSites;

    final GeneratedEditorCoreCallSites coreHandles() {
        return coreCallSites;
    }

    EditorModelGuard modelGuard;
    dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator authoringCoordinator;
    PhysicsAuthoringRuntime physicsAuthoringRuntime;
    volatile dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents();
    volatile AnimationResourceLifecycleEvents animationResourceLifecycleEvents = new AnimationResourceLifecycleEvents();
    volatile AnimationTimelineLifecycleEvents animationTimelineLifecycleEvents = new AnimationTimelineLifecycleEvents();
    volatile AnimationBakeLifecycleEvents animationBakeLifecycleEvents = new AnimationBakeLifecycleEvents();
    volatile AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents =
            new AnimationParameterGroupLifecycleEvents();
    volatile dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents
            parameterControllerLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents();

    Map<String, ParameterId> safeParametersByGuid(final Object model) {
        try {
            return parametersByGuid(model);
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
    }

    PhysicsSettingsSource physicsSource(final Object rawSource, final Map<String, ParameterId> paramByGuid) {
        requireInstance(
                "cubism.editor-model.physics-settings-source.class",
                rawSource,
                "Editor physics settings source is invalid.");
        final Object rawId = coreHandles().physicsSettingsSourceId().invoke(rawSource);
        final String id = text(coreHandles().idValue().invoke(rawId), "Editor physics settings source id");
        final String name = text(
                coreHandles().physicsSettingsSourceName().invoke(rawSource), "Editor physics settings source name");
        final float totalAngle = number(
                coreHandles().physicsSettingsSourceTotalAngle().invoke(rawSource),
                "Editor physics settings total angle");
        final int inputCount = list(
                        coreHandles().physicsSettingsSourceInputs().invoke(rawSource), "Editor physics inputs")
                .size();
        final int outputCount = list(
                        coreHandles().physicsSettingsSourceOutputs().invoke(rawSource), "Editor physics outputs")
                .size();
        final int vertexCount = list(
                        coreHandles().physicsSettingsSourceVertices().invoke(rawSource), "Editor physics vertices")
                .size();
        NativePhysicsBridge.PhysicsGroupDetails details;
        try {
            details = NativePhysicsBridge.readDetails(resolver, rawSource, paramByGuid);
        } catch (RuntimeException fallback) {
            details = null;
        }
        final NativePhysicsBridge.PhysicsGroupDetails resolved = details;
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean enabled() {
                return resolved == null || resolved.enabled();
            }

            @Override
            public float totalAngle() {
                return totalAngle;
            }

            @Override
            public int inputCount() {
                return inputCount;
            }

            @Override
            public int outputCount() {
                return outputCount;
            }

            @Override
            public int vertexCount() {
                return vertexCount;
            }

            @Override
            public float normalizationPositionMin() {
                return resolved == null ? -10.0F : resolved.normPosMin();
            }

            @Override
            public float normalizationPositionDefault() {
                return resolved == null ? 0.0F : resolved.normPosDefault();
            }

            @Override
            public float normalizationPositionMax() {
                return resolved == null ? 10.0F : resolved.normPosMax();
            }

            @Override
            public float normalizationAngleMin() {
                return resolved == null ? -10.0F : resolved.normAngleMin();
            }

            @Override
            public float normalizationAngleDefault() {
                return resolved == null ? 0.0F : resolved.normAngleDefault();
            }

            @Override
            public float normalizationAngleMax() {
                return resolved == null ? 10.0F : resolved.normAngleMax();
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return resolved == null ? List.of() : resolved.inputs();
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return resolved == null ? List.of() : resolved.outputs();
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return resolved == null ? List.of() : resolved.vertices();
            }
        };
    }

    Object extension(final Object deformerSource) {
        for (Object extension : list(
                coreHandles().parameterControllableSourceExtensions().invoke(deformerSource),
                "Editor deformer extensions")) {
            if (coreHandles().autoYureConfigExtensionClass().isInstance(extension)) {
                return extension;
            }
        }
        return null;
    }

    String deformerId(final Object deformerSource) {
        final Object rawId = coreHandles().parameterControllableSourceId().invoke(deformerSource);
        if (rawId == null) {
            throw unavailable("Editor auto-Yure deformer id is unavailable.");
        }
        return text(coreHandles().idValue().invoke(rawId), "Editor auto-Yure deformer id");
    }

    Map<String, ParameterId> parametersByGuid(final Object model) {
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Object parameterSet = coreHandles().modelParameterSet().invoke(model);
        if (parameterSet == null) {
            throw unavailable("Editor parameter set is unavailable.");
        }
        for (Object parameter :
                list(coreHandles().parameterSetParameters().invoke(parameterSet), "Editor parameters")) {
            requireInstance("cubism.editor-model.parameter.class", parameter, "Editor parameter is invalid.");
            final Object parameterSource = coreHandles().parameterSource().invoke(parameter);
            if (parameterSource == null) {
                throw unavailable("Editor parameter source is unavailable.");
            }
            final String guid =
                    guidValue(coreHandles().parameterSourceGuid().invoke(parameterSource), "Editor parameter GUID");
            final Object rawId = coreHandles().parameterId().invoke(parameter);
            final String id = text(coreHandles().idValue().invoke(rawId), "Editor parameter id");
            if (byGuid.put(guid, new ParameterId(id)) != null) {
                throw unavailable("Editor parameter GUIDs are not unique: " + guid);
            }
        }
        return Map.copyOf(byGuid);
    }

    AutoYureConfig yureConfig(final Object rawConfig) {
        final Object left = coreHandles().autoYureConfigLeft().invoke(rawConfig);
        final Object right = coreHandles().autoYureConfigRight().invoke(rawConfig);
        final boolean sync =
                flag(coreHandles().autoYureConfigSyncLeftRight().invoke(rawConfig), "Editor auto-Yure sync flag");
        final YureRootDirection root =
                rootDirection(coreHandles().autoYureConfigRootDirection().invoke(rawConfig));
        final boolean flip = flag(coreHandles().autoYureConfigFlip().invoke(rawConfig), "Editor auto-Yure flip flag");
        final YureDeformConfig leftConfig = yureDeform(left);
        final YureDeformConfig rightConfig = yureDeform(right);
        return new AutoYureConfig() {
            @Override
            public YureDeformConfig left() {
                return leftConfig;
            }

            @Override
            public YureDeformConfig right() {
                return rightConfig;
            }

            @Override
            public boolean syncLeftRight() {
                return sync;
            }

            @Override
            public YureRootDirection rootDirection() {
                return root;
            }

            @Override
            public boolean isFlip() {
                return flip;
            }
        };
    }

    YureDeformConfig yureDeform(final Object rawConfig) {
        requireInstance(
                "cubism.editor-model.yure-deform-config.class",
                rawConfig,
                "Editor auto-Yure deformation config is invalid.");
        final float scalePercentX = number(
                coreHandles().yureDeformConfigScalePercentX().invoke(rawConfig), "Editor auto-Yure scale percent X");
        final float scalePercentY = number(
                coreHandles().yureDeformConfigScalePercentY().invoke(rawConfig), "Editor auto-Yure scale percent Y");
        final float expandScale =
                number(coreHandles().yureDeformConfigExpandScale().invoke(rawConfig), "Editor auto-Yure expand scale");
        final double decayLevel = doubleValue(
                coreHandles().yureDeformConfigDecayLevel().invoke(rawConfig), "Editor auto-Yure decay level");
        return new YureDeformConfig() {
            @Override
            public float scalePercentX() {
                return scalePercentX;
            }

            @Override
            public float scalePercentY() {
                return scalePercentY;
            }

            @Override
            public float expandScale() {
                return expandScale;
            }

            @Override
            public double decayLevel() {
                return decayLevel;
            }
        };
    }

    YureRootDirection rootDirection(final Object rawDirection) {
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.top")) {
            return YureRootDirection.TOP;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.right")) {
            return YureRootDirection.RIGHT;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.bottom")) {
            return YureRootDirection.BOTTOM;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.left")) {
            return YureRootDirection.LEFT;
        }
        throw unavailable("Editor auto-Yure root direction is invalid.");
    }

    boolean sameInstance(final Object value, final String fieldAlias) {
        return value != null
                && value
                        == (switch (fieldAlias) {
                                    case "cubism.editor-model.auto-yure-config-root-direction.bottom" ->
                                        coreHandles().autoYureConfigRootDirectionBottomField();
                                    case "cubism.editor-model.auto-yure-config-root-direction.left" ->
                                        coreHandles().autoYureConfigRootDirectionLeftField();
                                    case "cubism.editor-model.auto-yure-config-root-direction.right" ->
                                        coreHandles().autoYureConfigRootDirectionRightField();
                                    case "cubism.editor-model.auto-yure-config-root-direction.top" ->
                                        coreHandles().autoYureConfigRootDirectionTopField();
                                    case "cubism.editor-model.label-color-type.blue" ->
                                        coreHandles().labelColorTypeBlueField();
                                    case "cubism.editor-model.label-color-type.custom" ->
                                        coreHandles().labelColorTypeCustomField();
                                    case "cubism.editor-model.label-color-type.gray" ->
                                        coreHandles().labelColorTypeGrayField();
                                    case "cubism.editor-model.label-color-type.green" ->
                                        coreHandles().labelColorTypeGreenField();
                                    case "cubism.editor-model.label-color-type.orange" ->
                                        coreHandles().labelColorTypeOrangeField();
                                    case "cubism.editor-model.label-color-type.purple" ->
                                        coreHandles().labelColorTypePurpleField();
                                    case "cubism.editor-model.label-color-type.red" ->
                                        coreHandles().labelColorTypeRedField();
                                    case "cubism.editor-model.label-color-type.undefined" ->
                                        coreHandles().labelColorTypeUndefinedField();
                                    case "cubism.editor-model.label-color-type.yellow" ->
                                        coreHandles().labelColorTypeYellowField();
                                    case "cubism.editor-model.official-export.export-type-nizima" ->
                                        coreHandles().officialExportExportTypeNizimaField();
                                    case "cubism.editor-model.official-export.export-type-sdk" ->
                                        coreHandles().officialExportExportTypeSdkField();
                                    case "cubism.editor-model.official-export.format-300" ->
                                        coreHandles().officialExportFormat300Field();
                                    case "cubism.editor-model.official-export.format-330" ->
                                        coreHandles().officialExportFormat330Field();
                                    case "cubism.editor-model.official-export.format-400" ->
                                        coreHandles().officialExportFormat400Field();
                                    case "cubism.editor-model.official-export.format-420" ->
                                        coreHandles().officialExportFormat420Field();
                                    case "cubism.editor-model.official-export.format-500" ->
                                        coreHandles().officialExportFormat500Field();
                                    case "cubism.editor-model.official-export.format-530" ->
                                        coreHandles().officialExportFormat530Field();
                                    case "cubism.editor-model.official-export.model-json-format-v3" ->
                                        coreHandles().officialExportModelJsonFormatV3Field();
                                    case "cubism.editor-model.official-export.motion-sync-json-instance" ->
                                        coreHandles().officialExportMotionSyncJsonInstanceField();
                                    case "cubism.editor-model.render-type.art-path" ->
                                        coreHandles().renderTypeArtPathField();
                                    case "cubism.editor-model.render-type.art-path-illegal" ->
                                        coreHandles().renderTypeArtPathIllegalField();
                                    case "cubism.editor-model.render-type.normal" ->
                                        coreHandles().renderTypeNormalField();
                                    case "cubism.editor-model.render-type.onion-skin-for-modeling" ->
                                        coreHandles().renderTypeOnionSkinForModelingField();
                                    case "cubism.editor-model.render-type.psd-export" ->
                                        coreHandles().renderTypePsdExportField();
                                    default ->
                                        throw new IllegalArgumentException("Unknown core field alias: " + fieldAlias);
                                })
                                .readStatic();
    }

    String sceneName(final Object sceneSource) {
        requireInstance("cubism.editor-model.scene-source.class", sceneSource, "Editor animation scene is invalid.");
        return text(coreHandles().sceneSourceSceneName().invoke(sceneSource), "Editor animation scene name");
    }

    /**
     * Returns true when the animation contains at least one Live2D-model track
     * whose linked model source is {@code source} (identity, or guid equality as
     * a fallback for separately resolved instances of the same file).
     */
    boolean linksModel(
            final Object animation, final Object source, final String modelGuid, final java.io.File modelFile) {
        for (Object sceneSource : list(coreHandles().animationScenes().invoke(animation), "Editor animation scenes")) {
            final Object rootTrack = coreHandles().sceneSourceRootTrack().invoke(sceneSource);
            if (rootTrack != null && trackTreeLinksModel(rootTrack, source, modelGuid, modelFile, 0)) {
                return true;
            }
        }
        return false;
    }

    boolean trackTreeLinksModel(
            final Object trackSource,
            final Object source,
            final String modelGuid,
            final java.io.File modelFile,
            final int depth) {
        if (depth > 64 || trackSource == null) {
            return false;
        }
        if (coreHandles().trackModelClass().isInstance(trackSource)) {
            final Object linked = coreHandles().trackModelModel().invoke(trackSource);
            if (linked == source) {
                return true;
            }
            // A track's resource resolves its CModelSource lazily through the
            // linked .cmo3 file, so a live editor holds a different source
            // instance (and instance guid) than the open modeling document.
            // The durable link is the resource's source file path.
            final Object resourceRef = coreHandles().trackModelResourceRef().invoke(trackSource);
            final java.io.File linkedFile = resourceRef == null
                    ? null
                    : normalizedFile(coreHandles().resourceFileSrcFile().invoke(resourceRef));
            if (linkedFile != null && linkedFile.equals(modelFile)) {
                return true;
            }
            if (linked != null
                    && modelGuid != null
                    && coreHandles().modelSourceClass().isInstance(linked)) {
                final Object linkedGuid = coreHandles().modelSourceGuid().invoke(linked);
                if (linkedGuid != null
                        && modelGuid.equals(coreHandles().guidValue().invoke(linkedGuid))) {
                    return true;
                }
            }
        }
        if (!coreHandles().trackGroupClass().isInstance(trackSource)) {
            return false;
        }
        for (Object child :
                list(coreHandles().trackGroupChildren().invoke(trackSource), "Editor animation track children")) {
            if (trackTreeLinksModel(child, source, modelGuid, modelFile, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    static java.io.File normalizedFile(final Object file) {
        if (!(file instanceof java.io.File candidate)) {
            return null;
        }
        try {
            return candidate.getCanonicalFile();
        } catch (java.io.IOException failure) {
            return candidate.getAbsoluteFile().toPath().normalize().toFile();
        }
    }

    float vectorComponent(final Object vector, final String alias, final String label) {
        requireInstance("cubism.editor-model.vector2.class", vector, "Editor vector is invalid.");
        return number(
                (switch (alias) {
                            case "cubism.editor-model.animation-file-content.animation" ->
                                coreHandles().animationFileContentAnimation();
                            case "cubism.editor-model.animation.current-scene" ->
                                coreHandles().animationCurrentScene();
                            case "cubism.editor-model.animation.name" ->
                                coreHandles().animationName();
                            case "cubism.editor-model.animation.scenes" ->
                                coreHandles().animationScenes();
                            case "cubism.editor-model.app-controller.art-path-enable-check" ->
                                coreHandles().appControllerArtPathEnableCheck();
                            case "cubism.editor-model.app-controller.complete-pack" ->
                                coreHandles().appControllerCompletePack();
                            case "cubism.editor-model.app-controller.current-document" ->
                                coreHandles().appControllerCurrentDocument();
                            case "cubism.editor-model.app-controller.current-project" ->
                                coreHandles().appControllerCurrentProject();
                            case "cubism.editor-model.app-controller.current-view" ->
                                coreHandles().appControllerCurrentView();
                            case "cubism.editor-model.app-controller.edit-level" ->
                                coreHandles().appControllerEditLevel();
                            case "cubism.editor-model.app-controller.main-frame" ->
                                coreHandles().appControllerMainFrame();
                            case "cubism.editor-model.app-controller.set-edit-level" ->
                                coreHandles().appControllerSetEditLevel();
                            case "cubism.editor-model.app-controller.update-manager" ->
                                coreHandles().appControllerUpdateManager();
                            case "cubism.editor-model.art-mesh-source.clip-guid-list" ->
                                coreHandles().artMeshSourceClipGuidList();
                            case "cubism.editor-model.art-mesh-source.color-composition" ->
                                coreHandles().artMeshSourceColorComposition();
                            case "cubism.editor-model.art-mesh-source.guid" ->
                                coreHandles().artMeshSourceGuid();
                            case "cubism.editor-model.art-mesh-source.indices" ->
                                coreHandles().artMeshSourceIndices();
                            case "cubism.editor-model.art-mesh-source.positions" ->
                                coreHandles().artMeshSourcePositions();
                            case "cubism.editor-model.art-mesh-source.texture" ->
                                coreHandles().artMeshSourceTexture();
                            case "cubism.editor-model.art-mesh-source.texture-input-extension" ->
                                coreHandles().artMeshSourceTextureInputExtension();
                            case "cubism.editor-model.art-mesh-source.user-data" ->
                                coreHandles().artMeshSourceUserData();
                            case "cubism.editor-model.art-mesh.source" ->
                                coreHandles().artMeshSource();
                            case "cubism.editor-model.auto-yure-config-extension.param-to-config-map" ->
                                coreHandles().autoYureConfigExtensionParamToConfigMap();
                            case "cubism.editor-model.auto-yure-config.flip" ->
                                coreHandles().autoYureConfigFlip();
                            case "cubism.editor-model.auto-yure-config.left" ->
                                coreHandles().autoYureConfigLeft();
                            case "cubism.editor-model.auto-yure-config.right" ->
                                coreHandles().autoYureConfigRight();
                            case "cubism.editor-model.auto-yure-config.root-direction" ->
                                coreHandles().autoYureConfigRootDirection();
                            case "cubism.editor-model.auto-yure-config.sync-left-right" ->
                                coreHandles().autoYureConfigSyncLeftRight();
                            case "cubism.editor-model.color.alpha" ->
                                coreHandles().colorAlpha();
                            case "cubism.editor-model.color.blue" ->
                                coreHandles().colorBlue();
                            case "cubism.editor-model.color.green" ->
                                coreHandles().colorGreen();
                            case "cubism.editor-model.color.red" ->
                                coreHandles().colorRed();
                            case "cubism.editor-model.complete-pack.repaint-canvas" ->
                                coreHandles().completePackRepaintCanvas();
                            case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                                coreHandles().completePackUpdateDeformerPalette();
                            case "cubism.editor-model.complete-pack.update-inspector" ->
                                coreHandles().completePackUpdateInspector();
                            case "cubism.editor-model.complete-pack.update-parameter" ->
                                coreHandles().completePackUpdateParameter();
                            case "cubism.editor-model.complete-pack.update-part-palette" ->
                                coreHandles().completePackUpdatePartPalette();
                            case "cubism.editor-model.drawable-form.draw-order" ->
                                coreHandles().drawableFormDrawOrder();
                            case "cubism.editor-model.drawable-form.opacity" ->
                                coreHandles().drawableFormOpacity();
                            case "cubism.editor-model.edit-mode.begin" ->
                                coreHandles().editModeBegin();
                            case "cubism.editor-model.edit-mode.end" ->
                                coreHandles().editModeEnd();
                            case "cubism.editor-model.file-content.file" ->
                                coreHandles().fileContentFile();
                            case "cubism.editor-model.guid.value" ->
                                coreHandles().guidValue();
                            case "cubism.editor-model.id.value" -> coreHandles().idValue();
                            case "cubism.editor-model.image-canvas.height" ->
                                coreHandles().imageCanvasHeight();
                            case "cubism.editor-model.image-canvas.width" ->
                                coreHandles().imageCanvasWidth();
                            case "cubism.editor-model.image-resource.height" ->
                                coreHandles().imageResourceHeight();
                            case "cubism.editor-model.image-resource.image" ->
                                coreHandles().imageResourceImage();
                            case "cubism.editor-model.image-resource.width" ->
                                coreHandles().imageResourceWidth();
                            case "cubism.editor-model.keyform-grid.contains-parameter" ->
                                coreHandles().keyformGridContainsParameter();
                            case "cubism.editor-model.label-color.color" ->
                                coreHandles().labelColorColor();
                            case "cubism.editor-model.label-color.customized-color" ->
                                coreHandles().labelColorCustomizedColor();
                            case "cubism.editor-model.label-color.label-type" ->
                                coreHandles().labelColorLabelType();
                            case "cubism.editor-model.label-color.set-color" ->
                                coreHandles().labelColorSetColor();
                            case "cubism.editor-model.label-color.set-label-type" ->
                                coreHandles().labelColorSetLabelType();
                            case "cubism.editor-model.main-frame.parameter-palette" ->
                                coreHandles().mainFrameParameterPalette();
                            case "cubism.editor-model.main-frame.view-context-changed" ->
                                coreHandles().mainFrameViewContextChanged();
                            case "cubism.editor-model.model-info.effect-parameter-groups" ->
                                coreHandles().modelInfoEffectParameterGroups();
                            case "cubism.editor-model.model-info.origin" ->
                                coreHandles().modelInfoOrigin();
                            case "cubism.editor-model.model-info.pixels-per-unit" ->
                                coreHandles().modelInfoPixelsPerUnit();
                            case "cubism.editor-model.model-instance.render-type" ->
                                coreHandles().modelInstanceRenderType();
                            case "cubism.editor-model.model-source.all-art-meshes" ->
                                coreHandles().modelSourceAllArtMeshes();
                            case "cubism.editor-model.model-source.all-deformers" ->
                                coreHandles().modelSourceAllDeformers();
                            case "cubism.editor-model.model-source.all-objects" ->
                                coreHandles().modelSourceAllObjects();
                            case "cubism.editor-model.model-source.canvas" ->
                                coreHandles().modelSourceCanvas();
                            case "cubism.editor-model.model-source.current-instance" ->
                                coreHandles().modelSourceCurrentInstance();
                            case "cubism.editor-model.model-source.get-rendered-image" ->
                                coreHandles().modelSourceGetRenderedImage();
                            case "cubism.editor-model.model-source.guid" ->
                                coreHandles().modelSourceGuid();
                            case "cubism.editor-model.model-source.model-editing" ->
                                coreHandles().modelSourceModelEditing();
                            case "cubism.editor-model.model-source.model-info" ->
                                coreHandles().modelSourceModelInfo();
                            case "cubism.editor-model.model-source.model-instances" ->
                                coreHandles().modelSourceModelInstances();
                            case "cubism.editor-model.model-source.motion-sync-setting-source-set" ->
                                coreHandles().modelSourceMotionSyncSettingSourceSet();
                            case "cubism.editor-model.model-source.name" ->
                                coreHandles().modelSourceName();
                            case "cubism.editor-model.model-source.parameter-source-set" ->
                                coreHandles().modelSourceParameterSourceSet();
                            case "cubism.editor-model.model-source.parts" ->
                                coreHandles().modelSourceParts();
                            case "cubism.editor-model.model-source.physics-settings-source-set" ->
                                coreHandles().modelSourcePhysicsSettingsSourceSet();
                            case "cubism.editor-model.model-source.root-parameter-group" ->
                                coreHandles().modelSourceRootParameterGroup();
                            case "cubism.editor-model.model-source.set-name" ->
                                coreHandles().modelSourceSetName();
                            case "cubism.editor-model.model-source.set-target-version" ->
                                coreHandles().modelSourceSetTargetVersion();
                            case "cubism.editor-model.model-source.target-version" ->
                                coreHandles().modelSourceTargetVersion();
                            case "cubism.editor-model.model-source.update-instances" ->
                                coreHandles().modelSourceUpdateInstances();
                            case "cubism.editor-model.model.all-art-meshes" ->
                                coreHandles().modelAllArtMeshes();
                            case "cubism.editor-model.model.all-deformers" ->
                                coreHandles().modelAllDeformers();
                            case "cubism.editor-model.model.parameter-set" ->
                                coreHandles().modelParameterSet();
                            case "cubism.editor-model.modeling-document.edit-mode" ->
                                coreHandles().modelingDocumentEditMode();
                            case "cubism.editor-model.modeling-document.mark-dirty" ->
                                coreHandles().modelingDocumentMarkDirty();
                            case "cubism.editor-model.modeling-document.model-source" ->
                                coreHandles().modelingDocumentModelSource();
                            case "cubism.editor-model.morph-target-set.contains-parameter" ->
                                coreHandles().morphTargetSetContainsParameter();
                            case "cubism.editor-model.motion-sync-set.verified-sources-for-sdk" ->
                                coreHandles().motionSyncSetVerifiedSourcesForSdk();
                            case "cubism.editor-model.official-export.display-info-format" ->
                                coreHandles().officialExportDisplayInfoFormat();
                            case "cubism.editor-model.official-export.export" ->
                                coreHandles().officialExportExport();
                            case "cubism.editor-model.official-export.exporter-settings" ->
                                coreHandles().officialExportExporterSettings();
                            case "cubism.editor-model.official-export.moc-bytes" ->
                                coreHandles().officialExportMocBytes();
                            case "cubism.editor-model.official-export.model-json-format" ->
                                coreHandles().officialExportModelJsonFormat();
                            case "cubism.editor-model.official-export.model-json-set-display-info" ->
                                coreHandles().officialExportModelJsonSetDisplayInfo();
                            case "cubism.editor-model.official-export.model-json-set-effect-groups" ->
                                coreHandles().officialExportModelJsonSetEffectGroups();
                            case "cubism.editor-model.official-export.model-json-set-format" ->
                                coreHandles().officialExportModelJsonSetFormat();
                            case "cubism.editor-model.official-export.model-json-set-moc" ->
                                coreHandles().officialExportModelJsonSetMoc();
                            case "cubism.editor-model.official-export.model-json-set-motion-sync" ->
                                coreHandles().officialExportModelJsonSetMotionSync();
                            case "cubism.editor-model.official-export.model-json-set-physics" ->
                                coreHandles().officialExportModelJsonSetPhysics();
                            case "cubism.editor-model.official-export.model-json-set-user-data" ->
                                coreHandles().officialExportModelJsonSetUserData();
                            case "cubism.editor-model.official-export.model-json-textures" ->
                                coreHandles().officialExportModelJsonTextures();
                            case "cubism.editor-model.official-export.model-viewer-setting" ->
                                coreHandles().officialExportModelViewerSetting();
                            case "cubism.editor-model.official-export.motion-sync-json-format" ->
                                coreHandles().officialExportMotionSyncJsonFormat();
                            case "cubism.editor-model.official-export.physics-json-format" ->
                                coreHandles().officialExportPhysicsJsonFormat();
                            case "cubism.editor-model.official-export.physics-settings-set" ->
                                coreHandles().officialExportPhysicsSettingsSet();
                            case "cubism.editor-model.official-export.physics-verified-set" ->
                                coreHandles().officialExportPhysicsVerifiedSet();
                            case "cubism.editor-model.official-export.set-extend-edge" ->
                                coreHandles().officialExportSetExtendEdge();
                            case "cubism.editor-model.official-export.set-format" ->
                                coreHandles().officialExportSetFormat();
                            case "cubism.editor-model.official-export.set-invisible-alias" ->
                                coreHandles().officialExportSetInvisibleAlias();
                            case "cubism.editor-model.official-export.set-invisible-mesh" ->
                                coreHandles().officialExportSetInvisibleMesh();
                            case "cubism.editor-model.official-export.set-invisible-part" ->
                                coreHandles().officialExportSetInvisiblePart();
                            case "cubism.editor-model.official-export.set-origin-x" ->
                                coreHandles().officialExportSetOriginX();
                            case "cubism.editor-model.official-export.set-origin-y" ->
                                coreHandles().officialExportSetOriginY();
                            case "cubism.editor-model.official-export.set-pixels-per-unit" ->
                                coreHandles().officialExportSetPixelsPerUnit();
                            case "cubism.editor-model.official-export.set-sketch-part" ->
                                coreHandles().officialExportSetSketchPart();
                            case "cubism.editor-model.official-export.texture-images" ->
                                coreHandles().officialExportTextureImages();
                            case "cubism.editor-model.official-export.track-cursor-guid" ->
                                coreHandles().officialExportTrackCursorGuid();
                            case "cubism.editor-model.official-export.track-cursor-settings" ->
                                coreHandles().officialExportTrackCursorSettings();
                            case "cubism.editor-model.official-export.track-cursor-value" ->
                                coreHandles().officialExportTrackCursorValue();
                            case "cubism.editor-model.official-export.track-cursor-weight" ->
                                coreHandles().officialExportTrackCursorWeight();
                            case "cubism.editor-model.official-export.user-data-json-format" ->
                                coreHandles().officialExportUserDataJsonFormat();
                            case "cubism.editor-model.parameter-controllable-source.extensions" ->
                                coreHandles().parameterControllableSourceExtensions();
                            case "cubism.editor-model.parameter-controllable-source.guid" ->
                                coreHandles().parameterControllableSourceGuid();
                            case "cubism.editor-model.parameter-controllable-source.id" ->
                                coreHandles().parameterControllableSourceId();
                            case "cubism.editor-model.parameter-controllable-source.label-color" ->
                                coreHandles().parameterControllableSourceLabelColor();
                            case "cubism.editor-model.parameter-controllable-source.locked" ->
                                coreHandles().parameterControllableSourceLocked();
                            case "cubism.editor-model.parameter-controllable-source.name-or-id-string" ->
                                coreHandles().parameterControllableSourceNameOrIdString();
                            case "cubism.editor-model.parameter-controllable.keyform-grid" ->
                                coreHandles().parameterControllableKeyformGrid();
                            case "cubism.editor-model.parameter-controllable.morph-target-set" ->
                                coreHandles().parameterControllableMorphTargetSet();
                            case "cubism.editor-model.parameter-group.children" ->
                                coreHandles().parameterGroupChildren();
                            case "cubism.editor-model.parameter-group.id" ->
                                coreHandles().parameterGroupId();
                            case "cubism.editor-model.parameter-group.label-color" ->
                                coreHandles().parameterGroupLabelColor();
                            case "cubism.editor-model.parameter-operation.refresh" ->
                                coreHandles().parameterOperationRefresh();
                            case "cubism.editor-model.parameter-operation.set-value" ->
                                coreHandles().parameterOperationSetValue();
                            case "cubism.editor-model.parameter-palette-view.operation" ->
                                coreHandles().parameterPaletteViewOperation();
                            case "cubism.editor-model.parameter-palette.view" ->
                                coreHandles().parameterPaletteView();
                            case "cubism.editor-model.parameter-property-editor.rebuild-keep-value" ->
                                coreHandles().parameterPropertyEditorRebuildKeepValue();
                            case "cubism.editor-model.parameter-property-editor.update-definition" ->
                                coreHandles().parameterPropertyEditorUpdateDefinition();
                            case "cubism.editor-model.parameter-set.parameters" ->
                                coreHandles().parameterSetParameters();
                            case "cubism.editor-model.parameter-source-set.get" ->
                                coreHandles().parameterSourceSetGet();
                            case "cubism.editor-model.parameter-source.combined" ->
                                coreHandles().parameterSourceCombined();
                            case "cubism.editor-model.parameter-source.decimal-places" ->
                                coreHandles().parameterSourceDecimalPlaces();
                            case "cubism.editor-model.parameter-source.default" ->
                                coreHandles().parameterSourceDefault();
                            case "cubism.editor-model.parameter-source.description" ->
                                coreHandles().parameterSourceDescription();
                            case "cubism.editor-model.parameter-source.guid" ->
                                coreHandles().parameterSourceGuid();
                            case "cubism.editor-model.parameter-source.id" ->
                                coreHandles().parameterSourceId();
                            case "cubism.editor-model.parameter-source.interpolation-epsilon" ->
                                coreHandles().parameterSourceInterpolationEpsilon();
                            case "cubism.editor-model.parameter-source.maximum" ->
                                coreHandles().parameterSourceMaximum();
                            case "cubism.editor-model.parameter-source.minimum" ->
                                coreHandles().parameterSourceMinimum();
                            case "cubism.editor-model.parameter-source.model-source" ->
                                coreHandles().parameterSourceModelSource();
                            case "cubism.editor-model.parameter-source.morph-target" ->
                                coreHandles().parameterSourceMorphTarget();
                            case "cubism.editor-model.parameter-source.name" ->
                                coreHandles().parameterSourceName();
                            case "cubism.editor-model.parameter-source.repeat" ->
                                coreHandles().parameterSourceRepeat();
                            case "cubism.editor-model.parameter-source.snap-epsilon" ->
                                coreHandles().parameterSourceSnapEpsilon();
                            case "cubism.editor-model.parameter.id" ->
                                coreHandles().parameterId();
                            case "cubism.editor-model.parameter.source" ->
                                coreHandles().parameterSource();
                            case "cubism.editor-model.parameter.value" ->
                                coreHandles().parameterValue();
                            case "cubism.editor-model.part-id.value" ->
                                coreHandles().partIdValue();
                            case "cubism.editor-model.part-source.id" ->
                                coreHandles().partSourceId();
                            case "cubism.editor-model.part-source.local-name" ->
                                coreHandles().partSourceLocalName();
                            case "cubism.editor-model.part-source.parent" ->
                                coreHandles().partSourceParent();
                            case "cubism.editor-model.part-source.use-offscreen" ->
                                coreHandles().partSourceUseOffscreen();
                            case "cubism.editor-model.physics-settings-source-set.gravity" ->
                                coreHandles().physicsSettingsSourceSetGravity();
                            case "cubism.editor-model.physics-settings-source-set.setting-fps" ->
                                coreHandles().physicsSettingsSourceSetSettingFps();
                            case "cubism.editor-model.physics-settings-source-set.sources" ->
                                coreHandles().physicsSettingsSourceSetSources();
                            case "cubism.editor-model.physics-settings-source-set.wind" ->
                                coreHandles().physicsSettingsSourceSetWind();
                            case "cubism.editor-model.physics-settings-source.id" ->
                                coreHandles().physicsSettingsSourceId();
                            case "cubism.editor-model.physics-settings-source.inputs" ->
                                coreHandles().physicsSettingsSourceInputs();
                            case "cubism.editor-model.physics-settings-source.name" ->
                                coreHandles().physicsSettingsSourceName();
                            case "cubism.editor-model.physics-settings-source.outputs" ->
                                coreHandles().physicsSettingsSourceOutputs();
                            case "cubism.editor-model.physics-settings-source.total-angle" ->
                                coreHandles().physicsSettingsSourceTotalAngle();
                            case "cubism.editor-model.physics-settings-source.vertices" ->
                                coreHandles().physicsSettingsSourceVertices();
                            case "cubism.editor-model.point.x" -> coreHandles().pointX();
                            case "cubism.editor-model.point.y" -> coreHandles().pointY();
                            case "cubism.editor-model.project.children" ->
                                coreHandles().projectChildren();
                            case "cubism.editor-model.resource-file.src-file" ->
                                coreHandles().resourceFileSrcFile();
                            case "cubism.editor-model.scene-source.root-track" ->
                                coreHandles().sceneSourceRootTrack();
                            case "cubism.editor-model.scene-source.scene-name" ->
                                coreHandles().sceneSourceSceneName();
                            case "cubism.editor-model.target-version.number" ->
                                coreHandles().targetVersionNumber();
                            case "cubism.editor-model.texture-input-extension.current-input" ->
                                coreHandles().textureInputExtensionCurrentInput();
                            case "cubism.editor-model.texture-input-model-image.model-image-guid" ->
                                coreHandles().textureInputModelImageModelImageGuid();
                            case "cubism.editor-model.texture.guid" ->
                                coreHandles().textureGuid();
                            case "cubism.editor-model.track-group.children" ->
                                coreHandles().trackGroupChildren();
                            case "cubism.editor-model.track-model.model" ->
                                coreHandles().trackModelModel();
                            case "cubism.editor-model.track-model.resource-ref" ->
                                coreHandles().trackModelResourceRef();
                            case "cubism.editor-model.undo.add" -> coreHandles().undoAdd();
                            case "cubism.editor-model.undo.add-listener" ->
                                coreHandles().undoAddListener();
                            case "cubism.editor-model.update-manager.selection-guid-list" ->
                                coreHandles().updateManagerSelectionGuidList();
                            case "cubism.editor-model.vector2.x" ->
                                coreHandles().vector2X();
                            case "cubism.editor-model.vector2.y" ->
                                coreHandles().vector2Y();
                            case "cubism.editor-model.writable-image.create-reduced" ->
                                coreHandles().writableImageCreateReduced();
                            case "cubism.editor-model.writable-image.flush" ->
                                coreHandles().writableImageFlush();
                            case "cubism.editor-model.writable-image.j-buffered-image" ->
                                coreHandles().writableImageJBufferedImage();
                            case "cubism.editor-model.yure-deform-config.decay-level" ->
                                coreHandles().yureDeformConfigDecayLevel();
                            case "cubism.editor-model.yure-deform-config.expand-scale" ->
                                coreHandles().yureDeformConfigExpandScale();
                            case "cubism.editor-model.yure-deform-config.scale-percent-x" ->
                                coreHandles().yureDeformConfigScalePercentX();
                            case "cubism.editor-model.yure-deform-config.scale-percent-y" ->
                                coreHandles().yureDeformConfigScalePercentY();
                            case "cubism.texture-atlas.model-source.texture-manager" ->
                                coreHandles().modelSourceTextureManager();
                            case "cubism.texture-atlas.texture-manager.atlases" ->
                                coreHandles().textureManagerAtlases();
                            default -> throw new IllegalArgumentException("Unknown core method alias: " + alias);
                        })
                        .invoke(vector),
                label);
    }

    String guidValue(final Object rawGuid, final String label) {
        if (rawGuid == null) {
            throw unavailable(label + " is unavailable.");
        }
        return text(coreHandles().guidValue().invoke(rawGuid), label);
    }

    static List<?> list(final Object value, final String label) {
        return EditorAuthoringCoercions.copyList(value, () -> unavailable(label + " is unavailable."));
    }

    void requireInstance(final String classAlias, final Object value, final String message) {
        if (!(switch (classAlias) {
                    case "cubism.editor-model.animation-file-content.class" ->
                        coreHandles().animationFileContentClass();
                    case "cubism.editor-model.animation.class" -> coreHandles().animationClass();
                    case "cubism.editor-model.art-mesh-source.class" ->
                        coreHandles().artMeshSourceClass();
                    case "cubism.editor-model.auto-yure-config-extension.class" ->
                        coreHandles().autoYureConfigExtensionClass();
                    case "cubism.editor-model.auto-yure-config.class" ->
                        coreHandles().autoYureConfigClass();
                    case "cubism.editor-model.color.class" -> coreHandles().colorClass();
                    case "cubism.editor-model.deformer-source.class" ->
                        coreHandles().deformerSourceClass();
                    case "cubism.editor-model.image-canvas.class" ->
                        coreHandles().imageCanvasClass();
                    case "cubism.editor-model.label-color.class" ->
                        coreHandles().labelColorClass();
                    case "cubism.editor-model.model-info.class" -> coreHandles().modelInfoClass();
                    case "cubism.editor-model.model-instance.class" ->
                        coreHandles().modelInstanceClass();
                    case "cubism.editor-model.model-source.class" ->
                        coreHandles().modelSourceClass();
                    case "cubism.editor-model.model.class" -> coreHandles().modelClass();
                    case "cubism.editor-model.modeling-document.class" ->
                        coreHandles().modelingDocumentClass();
                    case "cubism.editor-model.parameter-controllable.class" ->
                        coreHandles().parameterControllableClass();
                    case "cubism.editor-model.parameter-group.class" ->
                        coreHandles().parameterGroupClass();
                    case "cubism.editor-model.parameter-set.class" ->
                        coreHandles().parameterSetClass();
                    case "cubism.editor-model.parameter.class" -> coreHandles().parameterClass();
                    case "cubism.editor-model.part-source.class" ->
                        coreHandles().partSourceClass();
                    case "cubism.editor-model.physics-settings-source-set.class" ->
                        coreHandles().physicsSettingsSourceSetClass();
                    case "cubism.editor-model.physics-settings-source.class" ->
                        coreHandles().physicsSettingsSourceClass();
                    case "cubism.editor-model.point.class" -> coreHandles().pointClass();
                    case "cubism.editor-model.project.class" -> coreHandles().projectClass();
                    case "cubism.editor-model.scene-source.class" ->
                        coreHandles().sceneSourceClass();
                    case "cubism.editor-model.texture-input-extension.class" ->
                        coreHandles().textureInputExtensionClass();
                    case "cubism.editor-model.texture-input-model-image.class" ->
                        coreHandles().textureInputModelImageClass();
                    case "cubism.editor-model.track-group.class" ->
                        coreHandles().trackGroupClass();
                    case "cubism.editor-model.track-model.class" ->
                        coreHandles().trackModelClass();
                    case "cubism.editor-model.vector2.class" -> coreHandles().vector2Class();
                    case "cubism.editor-model.warp-source.class" ->
                        coreHandles().warpSourceClass();
                    case "cubism.editor-model.writable-image.class" ->
                        coreHandles().writableImageClass();
                    case "cubism.editor-model.yure-deform-config.class" ->
                        coreHandles().yureDeformConfigClass();
                    default -> throw new IllegalArgumentException("Unknown core class alias: " + classAlias);
                })
                .isInstance(value)) {
            throw unavailable(message);
        }
    }

    void requireAuthorization(
            final String sliceId, final String capabilityId, final java.util.Set<String> aliases, final String label) {
        if (!resolver.authorizesFeature(sliceId, capabilityId, aliases)) {
            throw new UnsupportedOperationException(label + " is unavailable without exact verified host evidence.");
        }
    }

    static String text(final Object value, final String label) {
        return EditorAuthoringCoercions.requireText(value, () -> unavailable(label + " is invalid."));
    }

    static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    static float number(final Object value, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(value, () -> unavailable(label + " is invalid."));
    }

    static double doubleValue(final Object value, final String label) {
        if (!(value instanceof Double result) || !Double.isFinite(result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    record SimpleAutoYureBinding(DeformerId deformerId, ParameterId parameterId, AutoYureConfig config)
            implements AutoYureBinding {}
}
