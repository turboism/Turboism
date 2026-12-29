package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.HashMap;
import java.util.Map;

/** Document-level prebound handle base for {@link EditorCoreCallSites}. */
abstract class EditorCoreDocumentCallSites implements AutoCloseable {

    protected final VerifiedCallSiteBundle bundle;
    private final Map<String, VerifiedMethodCallSite> methodsByAlias = new HashMap<>();
    private final Map<String, VerifiedFieldHandle> fieldsByAlias = new HashMap<>();
    private final Map<String, VerifiedClassCheck> classesByAlias = new HashMap<>();
    private final VerifiedMethodCallSite animationFileContentAnimation;
    private final VerifiedMethodCallSite animationCurrentScene;
    private final VerifiedMethodCallSite animationName;
    private final VerifiedMethodCallSite animationScenes;
    private final VerifiedMethodCallSite appControllerArtPathEnableCheck;
    private final VerifiedMethodCallSite appControllerCompletePack;
    private final VerifiedMethodCallSite appControllerCurrentDocument;
    private final VerifiedMethodCallSite appControllerCurrentProject;
    private final VerifiedMethodCallSite appControllerCurrentView;
    private final VerifiedMethodCallSite appControllerEditLevel;
    private final VerifiedMethodCallSite appControllerInstance;
    private final VerifiedMethodCallSite appControllerMainFrame;
    private final VerifiedMethodCallSite appControllerSetEditLevel;
    private final VerifiedMethodCallSite appControllerUpdateManager;
    private final VerifiedMethodCallSite artMeshSourceClipGuidList;
    private final VerifiedMethodCallSite artMeshSourceColorComposition;
    private final VerifiedMethodCallSite artMeshSourceGuid;
    private final VerifiedMethodCallSite artMeshSourceIndices;
    private final VerifiedMethodCallSite artMeshSourcePositions;
    private final VerifiedMethodCallSite artMeshSourceTexture;
    private final VerifiedMethodCallSite artMeshSourceTextureInputExtension;
    private final VerifiedMethodCallSite artMeshSourceUserData;
    private final VerifiedMethodCallSite artMeshSource;
    private final VerifiedMethodCallSite autoYureConfigExtensionParamToConfigMap;
    private final VerifiedMethodCallSite autoYureConfigRootDirectionBottom;
    private final VerifiedMethodCallSite autoYureConfigRootDirectionLeft;
    private final VerifiedMethodCallSite autoYureConfigRootDirectionRight;
    private final VerifiedMethodCallSite autoYureConfigRootDirectionTop;
    private final VerifiedMethodCallSite autoYureConfigFlip;
    private final VerifiedMethodCallSite autoYureConfigLeft;
    private final VerifiedMethodCallSite autoYureConfigRight;
    private final VerifiedMethodCallSite autoYureConfigRootDirection;
    private final VerifiedMethodCallSite autoYureConfigSyncLeftRight;
    private final VerifiedMethodCallSite colorAlpha;
    private final VerifiedMethodCallSite colorBlue;
    private final VerifiedMethodCallSite colorGreen;
    private final VerifiedMethodCallSite colorRed;
    private final VerifiedMethodCallSite completePackRepaintCanvas;
    private final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    private final VerifiedMethodCallSite completePackUpdateInspector;
    private final VerifiedMethodCallSite completePackUpdateParameter;
    private final VerifiedMethodCallSite completePackUpdatePartPalette;
    private final VerifiedMethodCallSite drawableFormDrawOrder;
    private final VerifiedMethodCallSite drawableFormOpacity;
    private final VerifiedMethodCallSite editModeBegin;
    private final VerifiedMethodCallSite editModeEnd;
    private final VerifiedMethodCallSite fileContentFile;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite modelSourceParameterSourceSet;
    private final VerifiedMethodCallSite parameterControllableSourceNameOrIdString;
    private final VerifiedMethodCallSite parameterSourceSetGet;
    private final VerifiedMethodCallSite parameterSourceId;
    private final VerifiedMethodCallSite idValue;
    private final VerifiedMethodCallSite imageCanvasHeight;
    private final VerifiedMethodCallSite imageCanvasWidth;
    private final VerifiedMethodCallSite imageResourceHeight;
    private final VerifiedMethodCallSite imageResourceImage;
    private final VerifiedMethodCallSite imageResourceWidth;
    private final VerifiedMethodCallSite keyformGridContainsParameter;
    private final VerifiedMethodCallSite labelColorColor;
    private final VerifiedMethodCallSite labelColorCustomizedColor;
    private final VerifiedMethodCallSite labelColorLabelType;
    private final VerifiedMethodCallSite labelColorSetColor;
    private final VerifiedMethodCallSite labelColorSetLabelType;
    private final VerifiedMethodCallSite mainFrameParameterPalette;
    private final VerifiedMethodCallSite mainFrameViewContextChanged;
    private final VerifiedMethodCallSite modelImageGuidEmpty;
    private final VerifiedMethodCallSite modelInfoEffectParameterGroups;
    private final VerifiedMethodCallSite modelInfoOrigin;
    private final VerifiedMethodCallSite modelInfoPixelsPerUnit;
    private final VerifiedMethodCallSite modelInstanceRenderType;
    private final VerifiedMethodCallSite modelSourceAllArtMeshes;
    private final VerifiedMethodCallSite modelSourceAllDeformers;
    private final VerifiedMethodCallSite modelSourceAllObjects;
    private final VerifiedMethodCallSite modelSourceCanvas;
    private final VerifiedMethodCallSite modelSourceCurrentInstance;
    private final VerifiedMethodCallSite modelSourceGetRenderedImage;
    private final VerifiedMethodCallSite modelSourceGuid;
    private final VerifiedMethodCallSite modelSourceModelEditing;
    private final VerifiedMethodCallSite modelSourceModelInfo;
    private final VerifiedMethodCallSite modelSourceModelInstances;
    private final VerifiedMethodCallSite modelSourceMotionSyncSettingSourceSet;
    private final VerifiedMethodCallSite modelSourceName;
    private final VerifiedMethodCallSite modelSourceParts;
    private final VerifiedMethodCallSite modelSourcePhysicsSettingsSourceSet;
    private final VerifiedMethodCallSite modelSourceRootParameterGroup;
    private final VerifiedMethodCallSite modelSourceSetName;
    private final VerifiedMethodCallSite modelSourceSetTargetVersion;
    private final VerifiedMethodCallSite modelSourceTargetVersion;
    private final VerifiedMethodCallSite modelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelAllArtMeshes;
    private final VerifiedMethodCallSite modelAllDeformers;

    EditorCoreDocumentCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.animationFileContentAnimation =
                bundle.bindOptional("cubism.editor-model.animation-file-content.animation");
        this.animationCurrentScene = bundle.bindOptional("cubism.editor-model.animation.current-scene");
        this.animationName = bundle.bindOptional("cubism.editor-model.animation.name");
        this.animationScenes = bundle.bindOptional("cubism.editor-model.animation.scenes");
        this.appControllerArtPathEnableCheck =
                bundle.bindOptional("cubism.editor-model.app-controller.art-path-enable-check");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.appControllerCurrentProject = bundle.bindOptional("cubism.editor-model.app-controller.current-project");
        this.appControllerCurrentView = bundle.bindOptional("cubism.editor-model.app-controller.current-view");
        this.appControllerEditLevel = bundle.bindOptional("cubism.editor-model.app-controller.edit-level");
        this.appControllerInstance = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.appControllerMainFrame = bundle.bindOptional("cubism.editor-model.app-controller.main-frame");
        this.appControllerSetEditLevel = bundle.bindOptional("cubism.editor-model.app-controller.set-edit-level");
        this.appControllerUpdateManager = bundle.bindOptional("cubism.editor-model.app-controller.update-manager");
        this.artMeshSourceClipGuidList = bundle.bindOptional("cubism.editor-model.art-mesh-source.clip-guid-list");
        this.artMeshSourceColorComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.color-composition");
        this.artMeshSourceGuid = bundle.bindOptional("cubism.editor-model.art-mesh-source.guid");
        this.artMeshSourceIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.indices");
        this.artMeshSourcePositions = bundle.bindOptional("cubism.editor-model.art-mesh-source.positions");
        this.artMeshSourceTexture = bundle.bindOptional("cubism.editor-model.art-mesh-source.texture");
        this.artMeshSourceTextureInputExtension =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.texture-input-extension");
        this.artMeshSourceUserData = bundle.bindOptional("cubism.editor-model.art-mesh-source.user-data");
        this.artMeshSource = bundle.bindOptional("cubism.editor-model.art-mesh.source");
        this.autoYureConfigExtensionParamToConfigMap =
                bundle.bindOptional("cubism.editor-model.auto-yure-config-extension.param-to-config-map");
        this.autoYureConfigRootDirectionBottom =
                bundle.bindOptional("cubism.editor-model.auto-yure-config-root-direction.bottom");
        this.autoYureConfigRootDirectionLeft =
                bundle.bindOptional("cubism.editor-model.auto-yure-config-root-direction.left");
        this.autoYureConfigRootDirectionRight =
                bundle.bindOptional("cubism.editor-model.auto-yure-config-root-direction.right");
        this.autoYureConfigRootDirectionTop =
                bundle.bindOptional("cubism.editor-model.auto-yure-config-root-direction.top");
        this.autoYureConfigFlip = bundle.bindOptional("cubism.editor-model.auto-yure-config.flip");
        this.autoYureConfigLeft = bundle.bindOptional("cubism.editor-model.auto-yure-config.left");
        this.autoYureConfigRight = bundle.bindOptional("cubism.editor-model.auto-yure-config.right");
        this.autoYureConfigRootDirection = bundle.bindOptional("cubism.editor-model.auto-yure-config.root-direction");
        this.autoYureConfigSyncLeftRight = bundle.bindOptional("cubism.editor-model.auto-yure-config.sync-left-right");
        this.colorAlpha = bundle.bindOptional("cubism.editor-model.color.alpha");
        this.colorBlue = bundle.bindOptional("cubism.editor-model.color.blue");
        this.colorGreen = bundle.bindOptional("cubism.editor-model.color.green");
        this.colorRed = bundle.bindOptional("cubism.editor-model.color.red");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.completePackUpdateInspector = bundle.bindOptional("cubism.editor-model.complete-pack.update-inspector");
        this.completePackUpdateParameter = bundle.bindOptional("cubism.editor-model.complete-pack.update-parameter");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.drawableFormDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.draw-order");
        this.drawableFormOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.opacity");
        this.editModeBegin = bundle.bindOptional("cubism.editor-model.edit-mode.begin");
        this.editModeEnd = bundle.bindOptional("cubism.editor-model.edit-mode.end");
        this.fileContentFile = bundle.bindOptional("cubism.editor-model.file-content.file");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.modelSourceParameterSourceSet =
                bundle.bindOptional("cubism.editor-model.model-source.parameter-source-set");
        this.parameterControllableSourceNameOrIdString =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.name-or-id-string");
        this.parameterSourceSetGet = bundle.bindOptional("cubism.editor-model.parameter-source-set.get");
        this.parameterSourceId = bundle.bindOptional("cubism.editor-model.parameter-source.id");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.imageCanvasHeight = bundle.bindOptional("cubism.editor-model.image-canvas.height");
        this.imageCanvasWidth = bundle.bindOptional("cubism.editor-model.image-canvas.width");
        this.imageResourceHeight = bundle.bindOptional("cubism.editor-model.image-resource.height");
        this.imageResourceImage = bundle.bindOptional("cubism.editor-model.image-resource.image");
        this.imageResourceWidth = bundle.bindOptional("cubism.editor-model.image-resource.width");
        this.keyformGridContainsParameter = bundle.bindOptional("cubism.editor-model.keyform-grid.contains-parameter");
        this.labelColorColor = bundle.bindOptional("cubism.editor-model.label-color.color");
        this.labelColorCustomizedColor = bundle.bindOptional("cubism.editor-model.label-color.customized-color");
        this.labelColorLabelType = bundle.bindOptional("cubism.editor-model.label-color.label-type");
        this.labelColorSetColor = bundle.bindOptional("cubism.editor-model.label-color.set-color");
        this.labelColorSetLabelType = bundle.bindOptional("cubism.editor-model.label-color.set-label-type");
        this.mainFrameParameterPalette = bundle.bindOptional("cubism.editor-model.main-frame.parameter-palette");
        this.mainFrameViewContextChanged = bundle.bindOptional("cubism.editor-model.main-frame.view-context-changed");
        this.modelImageGuidEmpty = bundle.bindStaticOptional("cubism.editor-model.model-image-guid.empty");
        this.modelInfoEffectParameterGroups =
                bundle.bindOptional("cubism.editor-model.model-info.effect-parameter-groups");
        this.modelInfoOrigin = bundle.bindOptional("cubism.editor-model.model-info.origin");
        this.modelInfoPixelsPerUnit = bundle.bindOptional("cubism.editor-model.model-info.pixels-per-unit");
        this.modelInstanceRenderType = bundle.bindOptional("cubism.editor-model.model-instance.render-type");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceAllDeformers = bundle.bindOptional("cubism.editor-model.model-source.all-deformers");
        this.modelSourceAllObjects = bundle.bindOptional("cubism.editor-model.model-source.all-objects");
        this.modelSourceCanvas = bundle.bindOptional("cubism.editor-model.model-source.canvas");
        this.modelSourceCurrentInstance = bundle.bindOptional("cubism.editor-model.model-source.current-instance");
        this.modelSourceGetRenderedImage = bundle.bindOptional("cubism.editor-model.model-source.get-rendered-image");
        this.modelSourceGuid = bundle.bindOptional("cubism.editor-model.model-source.guid");
        this.modelSourceModelEditing = bundle.bindOptional("cubism.editor-model.model-source.model-editing");
        this.modelSourceModelInfo = bundle.bindOptional("cubism.editor-model.model-source.model-info");
        this.modelSourceModelInstances = bundle.bindOptional("cubism.editor-model.model-source.model-instances");
        this.modelSourceMotionSyncSettingSourceSet =
                bundle.bindOptional("cubism.editor-model.model-source.motion-sync-setting-source-set");
        this.modelSourceName = bundle.bindOptional("cubism.editor-model.model-source.name");
        this.modelSourceParts = bundle.bindOptional("cubism.editor-model.model-source.parts");
        this.modelSourcePhysicsSettingsSourceSet =
                bundle.bindOptional("cubism.editor-model.model-source.physics-settings-source-set");
        this.modelSourceRootParameterGroup =
                bundle.bindOptional("cubism.editor-model.model-source.root-parameter-group");
        this.modelSourceSetName = bundle.bindOptional("cubism.editor-model.model-source.set-name");
        this.modelSourceSetTargetVersion = bundle.bindOptional("cubism.editor-model.model-source.set-target-version");
        this.modelSourceTargetVersion = bundle.bindOptional("cubism.editor-model.model-source.target-version");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.modelAllArtMeshes = bundle.bindOptional("cubism.editor-model.model.all-art-meshes");
        this.modelAllDeformers = bundle.bindOptional("cubism.editor-model.model.all-deformers");
        registerMethod("cubism.editor-model.animation-file-content.animation", animationFileContentAnimation);
        registerMethod("cubism.editor-model.animation.current-scene", animationCurrentScene);
        registerMethod("cubism.editor-model.animation.name", animationName);
        registerMethod("cubism.editor-model.animation.scenes", animationScenes);
        registerMethod("cubism.editor-model.app-controller.art-path-enable-check", appControllerArtPathEnableCheck);
        registerMethod("cubism.editor-model.app-controller.complete-pack", appControllerCompletePack);
        registerMethod("cubism.editor-model.app-controller.current-document", appControllerCurrentDocument);
        registerMethod("cubism.editor-model.app-controller.current-project", appControllerCurrentProject);
        registerMethod("cubism.editor-model.app-controller.current-view", appControllerCurrentView);
        registerMethod("cubism.editor-model.app-controller.edit-level", appControllerEditLevel);
        registerMethod("cubism.editor-model.app-controller.instance", appControllerInstance);
        registerMethod("cubism.editor-model.app-controller.main-frame", appControllerMainFrame);
        registerMethod("cubism.editor-model.app-controller.set-edit-level", appControllerSetEditLevel);
        registerMethod("cubism.editor-model.app-controller.update-manager", appControllerUpdateManager);
        registerMethod("cubism.editor-model.art-mesh-source.clip-guid-list", artMeshSourceClipGuidList);
        registerMethod("cubism.editor-model.art-mesh-source.color-composition", artMeshSourceColorComposition);
        registerMethod("cubism.editor-model.art-mesh-source.guid", artMeshSourceGuid);
        registerMethod("cubism.editor-model.art-mesh-source.indices", artMeshSourceIndices);
        registerMethod("cubism.editor-model.art-mesh-source.positions", artMeshSourcePositions);
        registerMethod("cubism.editor-model.art-mesh-source.texture", artMeshSourceTexture);
        registerMethod(
                "cubism.editor-model.art-mesh-source.texture-input-extension", artMeshSourceTextureInputExtension);
        registerMethod("cubism.editor-model.art-mesh-source.user-data", artMeshSourceUserData);
        registerMethod("cubism.editor-model.art-mesh.source", artMeshSource);
        registerMethod(
                "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                autoYureConfigExtensionParamToConfigMap);
        registerMethod("cubism.editor-model.auto-yure-config-root-direction.bottom", autoYureConfigRootDirectionBottom);
        registerMethod("cubism.editor-model.auto-yure-config-root-direction.left", autoYureConfigRootDirectionLeft);
        registerMethod("cubism.editor-model.auto-yure-config-root-direction.right", autoYureConfigRootDirectionRight);
        registerMethod("cubism.editor-model.auto-yure-config-root-direction.top", autoYureConfigRootDirectionTop);
        registerMethod("cubism.editor-model.auto-yure-config.flip", autoYureConfigFlip);
        registerMethod("cubism.editor-model.auto-yure-config.left", autoYureConfigLeft);
        registerMethod("cubism.editor-model.auto-yure-config.right", autoYureConfigRight);
        registerMethod("cubism.editor-model.auto-yure-config.root-direction", autoYureConfigRootDirection);
        registerMethod("cubism.editor-model.auto-yure-config.sync-left-right", autoYureConfigSyncLeftRight);
        registerMethod("cubism.editor-model.color.alpha", colorAlpha);
        registerMethod("cubism.editor-model.color.blue", colorBlue);
        registerMethod("cubism.editor-model.color.green", colorGreen);
        registerMethod("cubism.editor-model.color.red", colorRed);
        registerMethod("cubism.editor-model.complete-pack.repaint-canvas", completePackRepaintCanvas);
        registerMethod("cubism.editor-model.complete-pack.update-deformer-palette", completePackUpdateDeformerPalette);
        registerMethod("cubism.editor-model.complete-pack.update-inspector", completePackUpdateInspector);
        registerMethod("cubism.editor-model.complete-pack.update-parameter", completePackUpdateParameter);
        registerMethod("cubism.editor-model.complete-pack.update-part-palette", completePackUpdatePartPalette);
        registerMethod("cubism.editor-model.drawable-form.draw-order", drawableFormDrawOrder);
        registerMethod("cubism.editor-model.drawable-form.opacity", drawableFormOpacity);
        registerMethod("cubism.editor-model.edit-mode.begin", editModeBegin);
        registerMethod("cubism.editor-model.edit-mode.end", editModeEnd);
        registerMethod("cubism.editor-model.file-content.file", fileContentFile);
        registerMethod("cubism.editor-model.guid.value", guidValue);
        registerMethod("cubism.editor-model.model-source.parameter-source-set", modelSourceParameterSourceSet);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.name-or-id-string",
                parameterControllableSourceNameOrIdString);
        registerMethod("cubism.editor-model.parameter-source-set.get", parameterSourceSetGet);
        registerMethod("cubism.editor-model.parameter-source.id", parameterSourceId);
        registerMethod("cubism.editor-model.id.value", idValue);
        registerMethod("cubism.editor-model.image-canvas.height", imageCanvasHeight);
        registerMethod("cubism.editor-model.image-canvas.width", imageCanvasWidth);
        registerMethod("cubism.editor-model.image-resource.height", imageResourceHeight);
        registerMethod("cubism.editor-model.image-resource.image", imageResourceImage);
        registerMethod("cubism.editor-model.image-resource.width", imageResourceWidth);
        registerMethod("cubism.editor-model.keyform-grid.contains-parameter", keyformGridContainsParameter);
        registerMethod("cubism.editor-model.label-color.color", labelColorColor);
        registerMethod("cubism.editor-model.label-color.customized-color", labelColorCustomizedColor);
        registerMethod("cubism.editor-model.label-color.label-type", labelColorLabelType);
        registerMethod("cubism.editor-model.label-color.set-color", labelColorSetColor);
        registerMethod("cubism.editor-model.label-color.set-label-type", labelColorSetLabelType);
        registerMethod("cubism.editor-model.main-frame.parameter-palette", mainFrameParameterPalette);
        registerMethod("cubism.editor-model.main-frame.view-context-changed", mainFrameViewContextChanged);
        registerMethod("cubism.editor-model.model-image-guid.empty", modelImageGuidEmpty);
        registerMethod("cubism.editor-model.model-info.effect-parameter-groups", modelInfoEffectParameterGroups);
        registerMethod("cubism.editor-model.model-info.origin", modelInfoOrigin);
        registerMethod("cubism.editor-model.model-info.pixels-per-unit", modelInfoPixelsPerUnit);
        registerMethod("cubism.editor-model.model-instance.render-type", modelInstanceRenderType);
        registerMethod("cubism.editor-model.model-source.all-art-meshes", modelSourceAllArtMeshes);
        registerMethod("cubism.editor-model.model-source.all-deformers", modelSourceAllDeformers);
        registerMethod("cubism.editor-model.model-source.all-objects", modelSourceAllObjects);
        registerMethod("cubism.editor-model.model-source.canvas", modelSourceCanvas);
        registerMethod("cubism.editor-model.model-source.current-instance", modelSourceCurrentInstance);
        registerMethod("cubism.editor-model.model-source.get-rendered-image", modelSourceGetRenderedImage);
        registerMethod("cubism.editor-model.model-source.guid", modelSourceGuid);
        registerMethod("cubism.editor-model.model-source.model-editing", modelSourceModelEditing);
        registerMethod("cubism.editor-model.model-source.model-info", modelSourceModelInfo);
        registerMethod("cubism.editor-model.model-source.model-instances", modelSourceModelInstances);
        registerMethod(
                "cubism.editor-model.model-source.motion-sync-setting-source-set",
                modelSourceMotionSyncSettingSourceSet);
        registerMethod("cubism.editor-model.model-source.name", modelSourceName);
        registerMethod("cubism.editor-model.model-source.parts", modelSourceParts);
        registerMethod(
                "cubism.editor-model.model-source.physics-settings-source-set", modelSourcePhysicsSettingsSourceSet);
        registerMethod("cubism.editor-model.model-source.root-parameter-group", modelSourceRootParameterGroup);
        registerMethod("cubism.editor-model.model-source.set-name", modelSourceSetName);
        registerMethod("cubism.editor-model.model-source.set-target-version", modelSourceSetTargetVersion);
        registerMethod("cubism.editor-model.model-source.target-version", modelSourceTargetVersion);
        registerMethod("cubism.editor-model.model-source.update-instances", modelSourceUpdateInstances);
        registerMethod("cubism.editor-model.model.all-art-meshes", modelAllArtMeshes);
        registerMethod("cubism.editor-model.model.all-deformers", modelAllDeformers);
    }

    VerifiedMethodCallSite animationFileContentAnimation() {
        return require(animationFileContentAnimation, "cubism.editor-model.animation-file-content.animation");
    }

    VerifiedMethodCallSite animationCurrentScene() {
        return require(animationCurrentScene, "cubism.editor-model.animation.current-scene");
    }

    VerifiedMethodCallSite animationName() {
        return require(animationName, "cubism.editor-model.animation.name");
    }

    VerifiedMethodCallSite animationScenes() {
        return require(animationScenes, "cubism.editor-model.animation.scenes");
    }

    VerifiedMethodCallSite appControllerArtPathEnableCheck() {
        return require(appControllerArtPathEnableCheck, "cubism.editor-model.app-controller.art-path-enable-check");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite appControllerCurrentProject() {
        return require(appControllerCurrentProject, "cubism.editor-model.app-controller.current-project");
    }

    VerifiedMethodCallSite appControllerCurrentView() {
        return require(appControllerCurrentView, "cubism.editor-model.app-controller.current-view");
    }

    VerifiedMethodCallSite appControllerEditLevel() {
        return require(appControllerEditLevel, "cubism.editor-model.app-controller.edit-level");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return require(appControllerInstance, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return require(appControllerMainFrame, "cubism.editor-model.app-controller.main-frame");
    }

    VerifiedMethodCallSite appControllerSetEditLevel() {
        return require(appControllerSetEditLevel, "cubism.editor-model.app-controller.set-edit-level");
    }

    VerifiedMethodCallSite appControllerUpdateManager() {
        return require(appControllerUpdateManager, "cubism.editor-model.app-controller.update-manager");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return require(artMeshSourceClipGuidList, "cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return require(artMeshSourceColorComposition, "cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return require(artMeshSourceGuid, "cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return require(artMeshSourceIndices, "cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourcePositions() {
        return require(artMeshSourcePositions, "cubism.editor-model.art-mesh-source.positions");
    }

    VerifiedMethodCallSite artMeshSourceTexture() {
        return require(artMeshSourceTexture, "cubism.editor-model.art-mesh-source.texture");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return require(
                artMeshSourceTextureInputExtension, "cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    VerifiedMethodCallSite artMeshSourceUserData() {
        return require(artMeshSourceUserData, "cubism.editor-model.art-mesh-source.user-data");
    }

    VerifiedMethodCallSite artMeshSource() {
        return require(artMeshSource, "cubism.editor-model.art-mesh.source");
    }

    VerifiedMethodCallSite autoYureConfigExtensionParamToConfigMap() {
        return require(
                autoYureConfigExtensionParamToConfigMap,
                "cubism.editor-model.auto-yure-config-extension.param-to-config-map");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionBottom() {
        return require(autoYureConfigRootDirectionBottom, "cubism.editor-model.auto-yure-config-root-direction.bottom");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionLeft() {
        return require(autoYureConfigRootDirectionLeft, "cubism.editor-model.auto-yure-config-root-direction.left");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionRight() {
        return require(autoYureConfigRootDirectionRight, "cubism.editor-model.auto-yure-config-root-direction.right");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionTop() {
        return require(autoYureConfigRootDirectionTop, "cubism.editor-model.auto-yure-config-root-direction.top");
    }

    VerifiedMethodCallSite autoYureConfigFlip() {
        return require(autoYureConfigFlip, "cubism.editor-model.auto-yure-config.flip");
    }

    VerifiedMethodCallSite autoYureConfigLeft() {
        return require(autoYureConfigLeft, "cubism.editor-model.auto-yure-config.left");
    }

    VerifiedMethodCallSite autoYureConfigRight() {
        return require(autoYureConfigRight, "cubism.editor-model.auto-yure-config.right");
    }

    VerifiedMethodCallSite autoYureConfigRootDirection() {
        return require(autoYureConfigRootDirection, "cubism.editor-model.auto-yure-config.root-direction");
    }

    VerifiedMethodCallSite autoYureConfigSyncLeftRight() {
        return require(autoYureConfigSyncLeftRight, "cubism.editor-model.auto-yure-config.sync-left-right");
    }

    VerifiedMethodCallSite colorAlpha() {
        return require(colorAlpha, "cubism.editor-model.color.alpha");
    }

    VerifiedMethodCallSite colorBlue() {
        return require(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorGreen() {
        return require(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorRed() {
        return require(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return require(completePackUpdateInspector, "cubism.editor-model.complete-pack.update-inspector");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return require(completePackUpdateParameter, "cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite editModeBegin() {
        return require(editModeBegin, "cubism.editor-model.edit-mode.begin");
    }

    VerifiedMethodCallSite editModeEnd() {
        return require(editModeEnd, "cubism.editor-model.edit-mode.end");
    }

    VerifiedMethodCallSite fileContentFile() {
        return require(fileContentFile, "cubism.editor-model.file-content.file");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return require(modelSourceParameterSourceSet, "cubism.editor-model.model-source.parameter-source-set");
    }

    VerifiedMethodCallSite parameterControllableSourceNameOrIdString() {
        return require(
                parameterControllableSourceNameOrIdString,
                "cubism.editor-model.parameter-controllable-source.name-or-id-string");
    }

    VerifiedMethodCallSite parameterSourceSetGet() {
        return require(parameterSourceSetGet, "cubism.editor-model.parameter-source-set.get");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return require(parameterSourceId, "cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite imageCanvasHeight() {
        return require(imageCanvasHeight, "cubism.editor-model.image-canvas.height");
    }

    VerifiedMethodCallSite imageCanvasWidth() {
        return require(imageCanvasWidth, "cubism.editor-model.image-canvas.width");
    }

    VerifiedMethodCallSite imageResourceHeight() {
        return require(imageResourceHeight, "cubism.editor-model.image-resource.height");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return require(imageResourceImage, "cubism.editor-model.image-resource.image");
    }

    VerifiedMethodCallSite imageResourceWidth() {
        return require(imageResourceWidth, "cubism.editor-model.image-resource.width");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return require(keyformGridContainsParameter, "cubism.editor-model.keyform-grid.contains-parameter");
    }

    VerifiedMethodCallSite labelColorColor() {
        return require(labelColorColor, "cubism.editor-model.label-color.color");
    }

    VerifiedMethodCallSite labelColorCustomizedColor() {
        return require(labelColorCustomizedColor, "cubism.editor-model.label-color.customized-color");
    }

    VerifiedMethodCallSite labelColorLabelType() {
        return require(labelColorLabelType, "cubism.editor-model.label-color.label-type");
    }

    VerifiedMethodCallSite labelColorSetColor() {
        return require(labelColorSetColor, "cubism.editor-model.label-color.set-color");
    }

    VerifiedMethodCallSite labelColorSetLabelType() {
        return require(labelColorSetLabelType, "cubism.editor-model.label-color.set-label-type");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return require(mainFrameParameterPalette, "cubism.editor-model.main-frame.parameter-palette");
    }

    VerifiedMethodCallSite mainFrameViewContextChanged() {
        return require(mainFrameViewContextChanged, "cubism.editor-model.main-frame.view-context-changed");
    }

    VerifiedMethodCallSite modelImageGuidEmpty() {
        return require(modelImageGuidEmpty, "cubism.editor-model.model-image-guid.empty");
    }

    VerifiedMethodCallSite modelInfoEffectParameterGroups() {
        return require(modelInfoEffectParameterGroups, "cubism.editor-model.model-info.effect-parameter-groups");
    }

    VerifiedMethodCallSite modelInfoOrigin() {
        return require(modelInfoOrigin, "cubism.editor-model.model-info.origin");
    }

    VerifiedMethodCallSite modelInfoPixelsPerUnit() {
        return require(modelInfoPixelsPerUnit, "cubism.editor-model.model-info.pixels-per-unit");
    }

    VerifiedMethodCallSite modelInstanceRenderType() {
        return require(modelInstanceRenderType, "cubism.editor-model.model-instance.render-type");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return require(modelSourceAllArtMeshes, "cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return require(modelSourceAllDeformers, "cubism.editor-model.model-source.all-deformers");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return require(modelSourceAllObjects, "cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceCanvas() {
        return require(modelSourceCanvas, "cubism.editor-model.model-source.canvas");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return require(modelSourceCurrentInstance, "cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceGetRenderedImage() {
        return require(modelSourceGetRenderedImage, "cubism.editor-model.model-source.get-rendered-image");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return require(modelSourceGuid, "cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite modelSourceModelEditing() {
        return require(modelSourceModelEditing, "cubism.editor-model.model-source.model-editing");
    }

    VerifiedMethodCallSite modelSourceModelInfo() {
        return require(modelSourceModelInfo, "cubism.editor-model.model-source.model-info");
    }

    VerifiedMethodCallSite modelSourceModelInstances() {
        return require(modelSourceModelInstances, "cubism.editor-model.model-source.model-instances");
    }

    VerifiedMethodCallSite modelSourceMotionSyncSettingSourceSet() {
        return require(
                modelSourceMotionSyncSettingSourceSet,
                "cubism.editor-model.model-source.motion-sync-setting-source-set");
    }

    VerifiedMethodCallSite modelSourceName() {
        return require(modelSourceName, "cubism.editor-model.model-source.name");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return require(modelSourceParts, "cubism.editor-model.model-source.parts");
    }

    VerifiedMethodCallSite modelSourcePhysicsSettingsSourceSet() {
        return require(
                modelSourcePhysicsSettingsSourceSet, "cubism.editor-model.model-source.physics-settings-source-set");
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return require(modelSourceRootParameterGroup, "cubism.editor-model.model-source.root-parameter-group");
    }

    VerifiedMethodCallSite modelSourceSetName() {
        return require(modelSourceSetName, "cubism.editor-model.model-source.set-name");
    }

    VerifiedMethodCallSite modelSourceSetTargetVersion() {
        return require(modelSourceSetTargetVersion, "cubism.editor-model.model-source.set-target-version");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return require(modelSourceTargetVersion, "cubism.editor-model.model-source.target-version");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return require(modelAllArtMeshes, "cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelAllDeformers() {
        return require(modelAllDeformers, "cubism.editor-model.model.all-deformers");
    }

    @Override
    public void close() {
        bundle.close();
    }

    static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return handle;
    }

    void registerMethod(final String alias, final VerifiedMethodCallSite handle) {
        if (handle != null) {
            methodsByAlias.put(alias, handle);
        }
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return require(methodsByAlias.get(alias), alias);
    }

    void registerField(final String alias, final VerifiedFieldHandle handle) {
        if (handle != null) {
            fieldsByAlias.put(alias, handle);
        }
    }

    VerifiedFieldHandle fieldByAlias(final String alias) {
        return require(fieldsByAlias.get(alias), alias);
    }

    void registerClass(final String alias, final VerifiedClassCheck handle) {
        if (handle != null) {
            classesByAlias.put(alias, handle);
        }
    }

    VerifiedClassCheck classByAlias(final String alias) {
        return require(classesByAlias.get(alias), alias);
    }
}
