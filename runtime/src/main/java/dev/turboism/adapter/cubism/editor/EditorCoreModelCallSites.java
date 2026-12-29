package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Model-level prebound handle intermediate base for {@link EditorCoreCallSites}. */
abstract class EditorCoreModelCallSites extends EditorCoreDocumentCallSites {

    private final VerifiedMethodCallSite modelParameterSet;
    private final VerifiedMethodCallSite modelingDocumentEditMode;
    private final VerifiedMethodCallSite modelingDocumentMarkDirty;
    private final VerifiedMethodCallSite modelingDocumentModelSource;
    private final VerifiedMethodCallSite morphTargetSetContainsParameter;
    private final VerifiedMethodCallSite motionSyncSetVerifiedSourcesForSdk;
    private final VerifiedMethodCallSite officialExportDisplayInfoFormat;
    private final VerifiedMethodCallSite officialExportExport;
    private final VerifiedMethodCallSite officialExportExportedModel;
    private final VerifiedMethodCallSite officialExportExporterSettings;
    private final VerifiedMethodCallSite officialExportMocBytes;
    private final VerifiedMethodCallSite officialExportModelJsonFormat;
    private final VerifiedMethodCallSite officialExportModelJsonSetDisplayInfo;
    private final VerifiedMethodCallSite officialExportModelJsonSetEffectGroups;
    private final VerifiedMethodCallSite officialExportModelJsonSetFormat;
    private final VerifiedMethodCallSite officialExportModelJsonSetMoc;
    private final VerifiedMethodCallSite officialExportModelJsonSetMotionSync;
    private final VerifiedMethodCallSite officialExportModelJsonSetPhysics;
    private final VerifiedMethodCallSite officialExportModelJsonSetUserData;
    private final VerifiedMethodCallSite officialExportModelJsonTextures;
    private final VerifiedMethodCallSite officialExportModelViewerSetting;
    private final VerifiedMethodCallSite officialExportMotionSyncJsonFormat;
    private final VerifiedMethodCallSite officialExportPhysicsJsonFormat;
    private final VerifiedMethodCallSite officialExportPhysicsSettingsSet;
    private final VerifiedMethodCallSite officialExportPhysicsVerifiedSet;
    private final VerifiedMethodCallSite officialExportSetExtendEdge;
    private final VerifiedMethodCallSite officialExportSetFormat;
    private final VerifiedMethodCallSite officialExportSetInvisibleAlias;
    private final VerifiedMethodCallSite officialExportSetInvisibleMesh;
    private final VerifiedMethodCallSite officialExportSetInvisiblePart;
    private final VerifiedMethodCallSite officialExportSetOriginX;
    private final VerifiedMethodCallSite officialExportSetOriginY;
    private final VerifiedMethodCallSite officialExportSetPixelsPerUnit;
    private final VerifiedMethodCallSite officialExportSetSketchPart;
    private final VerifiedMethodCallSite officialExportTextureImages;
    private final VerifiedMethodCallSite officialExportTrackCursorGuid;
    private final VerifiedMethodCallSite officialExportTrackCursorSettings;
    private final VerifiedMethodCallSite officialExportTrackCursorValue;
    private final VerifiedMethodCallSite officialExportTrackCursorWeight;
    private final VerifiedMethodCallSite officialExportUserDataJsonFormat;
    private final VerifiedMethodCallSite parameterControllableSourceExtensions;
    private final VerifiedMethodCallSite parameterControllableSourceGuid;
    private final VerifiedMethodCallSite parameterControllableSourceId;
    private final VerifiedMethodCallSite parameterControllableSourceLabelColor;
    private final VerifiedMethodCallSite parameterControllableSourceLocked;
    private final VerifiedMethodCallSite parameterControllableKeyformGrid;
    private final VerifiedMethodCallSite parameterControllableMorphTargetSet;
    private final VerifiedMethodCallSite parameterGroupChildren;
    private final VerifiedMethodCallSite parameterGroupId;
    private final VerifiedMethodCallSite parameterGroupLabelColor;
    private final VerifiedMethodCallSite parameterOperationRefresh;
    private final VerifiedMethodCallSite parameterOperationSetValue;
    private final VerifiedMethodCallSite parameterPaletteViewOperation;
    private final VerifiedMethodCallSite parameterPaletteView;
    private final VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue;
    private final VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition;
    private final VerifiedMethodCallSite parameterSetParameters;
    private final VerifiedMethodCallSite parameterSourceCombined;
    private final VerifiedMethodCallSite parameterSourceDecimalPlaces;
    private final VerifiedMethodCallSite parameterSourceDefault;
    private final VerifiedMethodCallSite parameterSourceDescription;
    private final VerifiedMethodCallSite parameterSourceGuid;
    private final VerifiedMethodCallSite parameterSourceInterpolationEpsilon;
    private final VerifiedMethodCallSite parameterSourceMaximum;
    private final VerifiedMethodCallSite parameterSourceMinimum;
    private final VerifiedMethodCallSite parameterSourceModelSource;
    private final VerifiedMethodCallSite parameterSourceMorphTarget;
    private final VerifiedMethodCallSite parameterSourceName;
    private final VerifiedMethodCallSite parameterSourceRepeat;
    private final VerifiedMethodCallSite parameterSourceSnapEpsilon;
    private final VerifiedMethodCallSite parameterId;
    private final VerifiedMethodCallSite parameterSource;
    private final VerifiedMethodCallSite parameterValue;
    private final VerifiedMethodCallSite partIdValue;
    private final VerifiedMethodCallSite partSourceId;
    private final VerifiedMethodCallSite partSourceLocalName;
    private final VerifiedMethodCallSite partSourceParent;
    private final VerifiedMethodCallSite partSourceUseOffscreen;
    private final VerifiedMethodCallSite physicsSettingsSourceSetGravity;
    private final VerifiedMethodCallSite physicsSettingsSourceSetSettingFps;
    private final VerifiedMethodCallSite physicsSettingsSourceSetSources;
    private final VerifiedMethodCallSite physicsSettingsSourceSetWind;
    private final VerifiedMethodCallSite physicsSettingsSourceId;
    private final VerifiedMethodCallSite physicsSettingsSourceInputs;
    private final VerifiedMethodCallSite physicsSettingsSourceName;
    private final VerifiedMethodCallSite physicsSettingsSourceOutputs;
    private final VerifiedMethodCallSite physicsSettingsSourceTotalAngle;
    private final VerifiedMethodCallSite physicsSettingsSourceVertices;
    private final VerifiedMethodCallSite pointX;
    private final VerifiedMethodCallSite pointY;
    private final VerifiedMethodCallSite projectChildren;
    private final VerifiedMethodCallSite resourceFileSrcFile;
    private final VerifiedMethodCallSite sceneSourceRootTrack;

    EditorCoreModelCallSites(final VerifiedCallSiteBundle bundle) {
        super(bundle);
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.modelingDocumentEditMode = bundle.bindOptional("cubism.editor-model.modeling-document.edit-mode");
        this.modelingDocumentMarkDirty = bundle.bindOptional("cubism.editor-model.modeling-document.mark-dirty");
        this.modelingDocumentModelSource = bundle.bindOptional("cubism.editor-model.modeling-document.model-source");
        this.morphTargetSetContainsParameter =
                bundle.bindOptional("cubism.editor-model.morph-target-set.contains-parameter");
        this.motionSyncSetVerifiedSourcesForSdk =
                bundle.bindOptional("cubism.editor-model.motion-sync-set.verified-sources-for-sdk");
        this.officialExportDisplayInfoFormat =
                bundle.bindOptional("cubism.editor-model.official-export.display-info-format");
        this.officialExportExport = bundle.bindOptional("cubism.editor-model.official-export.export");
        this.officialExportExportedModel = bundle.bindOptional("cubism.editor-model.official-export.exported-model");
        this.officialExportExporterSettings =
                bundle.bindOptional("cubism.editor-model.official-export.exporter-settings");
        this.officialExportMocBytes = bundle.bindOptional("cubism.editor-model.official-export.moc-bytes");
        this.officialExportModelJsonFormat =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-format");
        this.officialExportModelJsonSetDisplayInfo =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-display-info");
        this.officialExportModelJsonSetEffectGroups =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-effect-groups");
        this.officialExportModelJsonSetFormat =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-format");
        this.officialExportModelJsonSetMoc =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-moc");
        this.officialExportModelJsonSetMotionSync =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-motion-sync");
        this.officialExportModelJsonSetPhysics =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-physics");
        this.officialExportModelJsonSetUserData =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-set-user-data");
        this.officialExportModelJsonTextures =
                bundle.bindOptional("cubism.editor-model.official-export.model-json-textures");
        this.officialExportModelViewerSetting =
                bundle.bindOptional("cubism.editor-model.official-export.model-viewer-setting");
        this.officialExportMotionSyncJsonFormat =
                bundle.bindOptional("cubism.editor-model.official-export.motion-sync-json-format");
        this.officialExportPhysicsJsonFormat =
                bundle.bindOptional("cubism.editor-model.official-export.physics-json-format");
        this.officialExportPhysicsSettingsSet =
                bundle.bindOptional("cubism.editor-model.official-export.physics-settings-set");
        this.officialExportPhysicsVerifiedSet =
                bundle.bindOptional("cubism.editor-model.official-export.physics-verified-set");
        this.officialExportSetExtendEdge = bundle.bindOptional("cubism.editor-model.official-export.set-extend-edge");
        this.officialExportSetFormat = bundle.bindOptional("cubism.editor-model.official-export.set-format");
        this.officialExportSetInvisibleAlias =
                bundle.bindOptional("cubism.editor-model.official-export.set-invisible-alias");
        this.officialExportSetInvisibleMesh =
                bundle.bindOptional("cubism.editor-model.official-export.set-invisible-mesh");
        this.officialExportSetInvisiblePart =
                bundle.bindOptional("cubism.editor-model.official-export.set-invisible-part");
        this.officialExportSetOriginX = bundle.bindOptional("cubism.editor-model.official-export.set-origin-x");
        this.officialExportSetOriginY = bundle.bindOptional("cubism.editor-model.official-export.set-origin-y");
        this.officialExportSetPixelsPerUnit =
                bundle.bindOptional("cubism.editor-model.official-export.set-pixels-per-unit");
        this.officialExportSetSketchPart = bundle.bindOptional("cubism.editor-model.official-export.set-sketch-part");
        this.officialExportTextureImages = bundle.bindOptional("cubism.editor-model.official-export.texture-images");
        this.officialExportTrackCursorGuid =
                bundle.bindOptional("cubism.editor-model.official-export.track-cursor-guid");
        this.officialExportTrackCursorSettings =
                bundle.bindOptional("cubism.editor-model.official-export.track-cursor-settings");
        this.officialExportTrackCursorValue =
                bundle.bindOptional("cubism.editor-model.official-export.track-cursor-value");
        this.officialExportTrackCursorWeight =
                bundle.bindOptional("cubism.editor-model.official-export.track-cursor-weight");
        this.officialExportUserDataJsonFormat =
                bundle.bindOptional("cubism.editor-model.official-export.user-data-json-format");
        this.parameterControllableSourceExtensions =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extensions");
        this.parameterControllableSourceGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.guid");
        this.parameterControllableSourceId =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id");
        this.parameterControllableSourceLabelColor =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.label-color");
        this.parameterControllableSourceLocked =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked");
        this.parameterControllableKeyformGrid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.keyform-grid");
        this.parameterControllableMorphTargetSet =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.morph-target-set");
        this.parameterGroupChildren = bundle.bindOptional("cubism.editor-model.parameter-group.children");
        this.parameterGroupId = bundle.bindOptional("cubism.editor-model.parameter-group.id");
        this.parameterGroupLabelColor = bundle.bindOptional("cubism.editor-model.parameter-group.label-color");
        this.parameterOperationRefresh = bundle.bindOptional("cubism.editor-model.parameter-operation.refresh");
        this.parameterOperationSetValue = bundle.bindOptional("cubism.editor-model.parameter-operation.set-value");
        this.parameterPaletteViewOperation =
                bundle.bindOptional("cubism.editor-model.parameter-palette-view.operation");
        this.parameterPaletteView = bundle.bindOptional("cubism.editor-model.parameter-palette.view");
        this.parameterPropertyEditorRebuildKeepValue =
                bundle.bindOptional("cubism.editor-model.parameter-property-editor.rebuild-keep-value");
        this.parameterPropertyEditorUpdateDefinition =
                bundle.bindOptional("cubism.editor-model.parameter-property-editor.update-definition");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterSourceCombined = bundle.bindOptional("cubism.editor-model.parameter-source.combined");
        this.parameterSourceDecimalPlaces = bundle.bindOptional("cubism.editor-model.parameter-source.decimal-places");
        this.parameterSourceDefault = bundle.bindOptional("cubism.editor-model.parameter-source.default");
        this.parameterSourceDescription = bundle.bindOptional("cubism.editor-model.parameter-source.description");
        this.parameterSourceGuid = bundle.bindOptional("cubism.editor-model.parameter-source.guid");
        this.parameterSourceInterpolationEpsilon =
                bundle.bindOptional("cubism.editor-model.parameter-source.interpolation-epsilon");
        this.parameterSourceMaximum = bundle.bindOptional("cubism.editor-model.parameter-source.maximum");
        this.parameterSourceMinimum = bundle.bindOptional("cubism.editor-model.parameter-source.minimum");
        this.parameterSourceModelSource = bundle.bindOptional("cubism.editor-model.parameter-source.model-source");
        this.parameterSourceMorphTarget = bundle.bindOptional("cubism.editor-model.parameter-source.morph-target");
        this.parameterSourceName = bundle.bindOptional("cubism.editor-model.parameter-source.name");
        this.parameterSourceRepeat = bundle.bindOptional("cubism.editor-model.parameter-source.repeat");
        this.parameterSourceSnapEpsilon = bundle.bindOptional("cubism.editor-model.parameter-source.snap-epsilon");
        this.parameterId = bundle.bindOptional("cubism.editor-model.parameter.id");
        this.parameterSource = bundle.bindOptional("cubism.editor-model.parameter.source");
        this.parameterValue = bundle.bindOptional("cubism.editor-model.parameter.value");
        this.partIdValue = bundle.bindOptional("cubism.editor-model.part-id.value");
        this.partSourceId = bundle.bindOptional("cubism.editor-model.part-source.id");
        this.partSourceLocalName = bundle.bindOptional("cubism.editor-model.part-source.local-name");
        this.partSourceParent = bundle.bindOptional("cubism.editor-model.part-source.parent");
        this.partSourceUseOffscreen = bundle.bindOptional("cubism.editor-model.part-source.use-offscreen");
        this.physicsSettingsSourceSetGravity =
                bundle.bindOptional("cubism.editor-model.physics-settings-source-set.gravity");
        this.physicsSettingsSourceSetSettingFps =
                bundle.bindOptional("cubism.editor-model.physics-settings-source-set.setting-fps");
        this.physicsSettingsSourceSetSources =
                bundle.bindOptional("cubism.editor-model.physics-settings-source-set.sources");
        this.physicsSettingsSourceSetWind = bundle.bindOptional("cubism.editor-model.physics-settings-source-set.wind");
        this.physicsSettingsSourceId = bundle.bindOptional("cubism.editor-model.physics-settings-source.id");
        this.physicsSettingsSourceInputs = bundle.bindOptional("cubism.editor-model.physics-settings-source.inputs");
        this.physicsSettingsSourceName = bundle.bindOptional("cubism.editor-model.physics-settings-source.name");
        this.physicsSettingsSourceOutputs = bundle.bindOptional("cubism.editor-model.physics-settings-source.outputs");
        this.physicsSettingsSourceTotalAngle =
                bundle.bindOptional("cubism.editor-model.physics-settings-source.total-angle");
        this.physicsSettingsSourceVertices =
                bundle.bindOptional("cubism.editor-model.physics-settings-source.vertices");
        this.pointX = bundle.bindOptional("cubism.editor-model.point.x");
        this.pointY = bundle.bindOptional("cubism.editor-model.point.y");
        this.projectChildren = bundle.bindOptional("cubism.editor-model.project.children");
        this.resourceFileSrcFile = bundle.bindOptional("cubism.editor-model.resource-file.src-file");
        this.sceneSourceRootTrack = bundle.bindOptional("cubism.editor-model.scene-source.root-track");
        registerMethod("cubism.editor-model.model.parameter-set", modelParameterSet);
        registerMethod("cubism.editor-model.modeling-document.edit-mode", modelingDocumentEditMode);
        registerMethod("cubism.editor-model.modeling-document.mark-dirty", modelingDocumentMarkDirty);
        registerMethod("cubism.editor-model.modeling-document.model-source", modelingDocumentModelSource);
        registerMethod("cubism.editor-model.morph-target-set.contains-parameter", morphTargetSetContainsParameter);
        registerMethod(
                "cubism.editor-model.motion-sync-set.verified-sources-for-sdk", motionSyncSetVerifiedSourcesForSdk);
        registerMethod("cubism.editor-model.official-export.display-info-format", officialExportDisplayInfoFormat);
        registerMethod("cubism.editor-model.official-export.export", officialExportExport);
        registerMethod("cubism.editor-model.official-export.exported-model", officialExportExportedModel);
        registerMethod("cubism.editor-model.official-export.exporter-settings", officialExportExporterSettings);
        registerMethod("cubism.editor-model.official-export.moc-bytes", officialExportMocBytes);
        registerMethod("cubism.editor-model.official-export.model-json-format", officialExportModelJsonFormat);
        registerMethod(
                "cubism.editor-model.official-export.model-json-set-display-info",
                officialExportModelJsonSetDisplayInfo);
        registerMethod(
                "cubism.editor-model.official-export.model-json-set-effect-groups",
                officialExportModelJsonSetEffectGroups);
        registerMethod("cubism.editor-model.official-export.model-json-set-format", officialExportModelJsonSetFormat);
        registerMethod("cubism.editor-model.official-export.model-json-set-moc", officialExportModelJsonSetMoc);
        registerMethod(
                "cubism.editor-model.official-export.model-json-set-motion-sync", officialExportModelJsonSetMotionSync);
        registerMethod("cubism.editor-model.official-export.model-json-set-physics", officialExportModelJsonSetPhysics);
        registerMethod(
                "cubism.editor-model.official-export.model-json-set-user-data", officialExportModelJsonSetUserData);
        registerMethod("cubism.editor-model.official-export.model-json-textures", officialExportModelJsonTextures);
        registerMethod("cubism.editor-model.official-export.model-viewer-setting", officialExportModelViewerSetting);
        registerMethod(
                "cubism.editor-model.official-export.motion-sync-json-format", officialExportMotionSyncJsonFormat);
        registerMethod("cubism.editor-model.official-export.physics-json-format", officialExportPhysicsJsonFormat);
        registerMethod("cubism.editor-model.official-export.physics-settings-set", officialExportPhysicsSettingsSet);
        registerMethod("cubism.editor-model.official-export.physics-verified-set", officialExportPhysicsVerifiedSet);
        registerMethod("cubism.editor-model.official-export.set-extend-edge", officialExportSetExtendEdge);
        registerMethod("cubism.editor-model.official-export.set-format", officialExportSetFormat);
        registerMethod("cubism.editor-model.official-export.set-invisible-alias", officialExportSetInvisibleAlias);
        registerMethod("cubism.editor-model.official-export.set-invisible-mesh", officialExportSetInvisibleMesh);
        registerMethod("cubism.editor-model.official-export.set-invisible-part", officialExportSetInvisiblePart);
        registerMethod("cubism.editor-model.official-export.set-origin-x", officialExportSetOriginX);
        registerMethod("cubism.editor-model.official-export.set-origin-y", officialExportSetOriginY);
        registerMethod("cubism.editor-model.official-export.set-pixels-per-unit", officialExportSetPixelsPerUnit);
        registerMethod("cubism.editor-model.official-export.set-sketch-part", officialExportSetSketchPart);
        registerMethod("cubism.editor-model.official-export.texture-images", officialExportTextureImages);
        registerMethod("cubism.editor-model.official-export.track-cursor-guid", officialExportTrackCursorGuid);
        registerMethod("cubism.editor-model.official-export.track-cursor-settings", officialExportTrackCursorSettings);
        registerMethod("cubism.editor-model.official-export.track-cursor-value", officialExportTrackCursorValue);
        registerMethod("cubism.editor-model.official-export.track-cursor-weight", officialExportTrackCursorWeight);
        registerMethod("cubism.editor-model.official-export.user-data-json-format", officialExportUserDataJsonFormat);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.extensions", parameterControllableSourceExtensions);
        registerMethod("cubism.editor-model.parameter-controllable-source.guid", parameterControllableSourceGuid);
        registerMethod("cubism.editor-model.parameter-controllable-source.id", parameterControllableSourceId);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.label-color", parameterControllableSourceLabelColor);
        registerMethod("cubism.editor-model.parameter-controllable-source.locked", parameterControllableSourceLocked);
        registerMethod("cubism.editor-model.parameter-controllable.keyform-grid", parameterControllableKeyformGrid);
        registerMethod(
                "cubism.editor-model.parameter-controllable.morph-target-set", parameterControllableMorphTargetSet);
        registerMethod("cubism.editor-model.parameter-group.children", parameterGroupChildren);
        registerMethod("cubism.editor-model.parameter-group.id", parameterGroupId);
        registerMethod("cubism.editor-model.parameter-group.label-color", parameterGroupLabelColor);
        registerMethod("cubism.editor-model.parameter-operation.refresh", parameterOperationRefresh);
        registerMethod("cubism.editor-model.parameter-operation.set-value", parameterOperationSetValue);
        registerMethod("cubism.editor-model.parameter-palette-view.operation", parameterPaletteViewOperation);
        registerMethod("cubism.editor-model.parameter-palette.view", parameterPaletteView);
        registerMethod(
                "cubism.editor-model.parameter-property-editor.rebuild-keep-value",
                parameterPropertyEditorRebuildKeepValue);
        registerMethod(
                "cubism.editor-model.parameter-property-editor.update-definition",
                parameterPropertyEditorUpdateDefinition);
        registerMethod("cubism.editor-model.parameter-set.parameters", parameterSetParameters);
        registerMethod("cubism.editor-model.parameter-source.combined", parameterSourceCombined);
        registerMethod("cubism.editor-model.parameter-source.decimal-places", parameterSourceDecimalPlaces);
        registerMethod("cubism.editor-model.parameter-source.default", parameterSourceDefault);
        registerMethod("cubism.editor-model.parameter-source.description", parameterSourceDescription);
        registerMethod("cubism.editor-model.parameter-source.guid", parameterSourceGuid);
        registerMethod(
                "cubism.editor-model.parameter-source.interpolation-epsilon", parameterSourceInterpolationEpsilon);
        registerMethod("cubism.editor-model.parameter-source.maximum", parameterSourceMaximum);
        registerMethod("cubism.editor-model.parameter-source.minimum", parameterSourceMinimum);
        registerMethod("cubism.editor-model.parameter-source.model-source", parameterSourceModelSource);
        registerMethod("cubism.editor-model.parameter-source.morph-target", parameterSourceMorphTarget);
        registerMethod("cubism.editor-model.parameter-source.name", parameterSourceName);
        registerMethod("cubism.editor-model.parameter-source.repeat", parameterSourceRepeat);
        registerMethod("cubism.editor-model.parameter-source.snap-epsilon", parameterSourceSnapEpsilon);
        registerMethod("cubism.editor-model.parameter.id", parameterId);
        registerMethod("cubism.editor-model.parameter.source", parameterSource);
        registerMethod("cubism.editor-model.parameter.value", parameterValue);
        registerMethod("cubism.editor-model.part-id.value", partIdValue);
        registerMethod("cubism.editor-model.part-source.id", partSourceId);
        registerMethod("cubism.editor-model.part-source.local-name", partSourceLocalName);
        registerMethod("cubism.editor-model.part-source.parent", partSourceParent);
        registerMethod("cubism.editor-model.part-source.use-offscreen", partSourceUseOffscreen);
        registerMethod("cubism.editor-model.physics-settings-source-set.gravity", physicsSettingsSourceSetGravity);
        registerMethod(
                "cubism.editor-model.physics-settings-source-set.setting-fps", physicsSettingsSourceSetSettingFps);
        registerMethod("cubism.editor-model.physics-settings-source-set.sources", physicsSettingsSourceSetSources);
        registerMethod("cubism.editor-model.physics-settings-source-set.wind", physicsSettingsSourceSetWind);
        registerMethod("cubism.editor-model.physics-settings-source.id", physicsSettingsSourceId);
        registerMethod("cubism.editor-model.physics-settings-source.inputs", physicsSettingsSourceInputs);
        registerMethod("cubism.editor-model.physics-settings-source.name", physicsSettingsSourceName);
        registerMethod("cubism.editor-model.physics-settings-source.outputs", physicsSettingsSourceOutputs);
        registerMethod("cubism.editor-model.physics-settings-source.total-angle", physicsSettingsSourceTotalAngle);
        registerMethod("cubism.editor-model.physics-settings-source.vertices", physicsSettingsSourceVertices);
        registerMethod("cubism.editor-model.point.x", pointX);
        registerMethod("cubism.editor-model.point.y", pointY);
        registerMethod("cubism.editor-model.project.children", projectChildren);
        registerMethod("cubism.editor-model.resource-file.src-file", resourceFileSrcFile);
        registerMethod("cubism.editor-model.scene-source.root-track", sceneSourceRootTrack);
    }

    VerifiedMethodCallSite modelParameterSet() {
        return require(modelParameterSet, "cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentEditMode() {
        return require(modelingDocumentEditMode, "cubism.editor-model.modeling-document.edit-mode");
    }

    VerifiedMethodCallSite modelingDocumentMarkDirty() {
        return require(modelingDocumentMarkDirty, "cubism.editor-model.modeling-document.mark-dirty");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return require(modelingDocumentModelSource, "cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return require(morphTargetSetContainsParameter, "cubism.editor-model.morph-target-set.contains-parameter");
    }

    VerifiedMethodCallSite motionSyncSetVerifiedSourcesForSdk() {
        return require(
                motionSyncSetVerifiedSourcesForSdk, "cubism.editor-model.motion-sync-set.verified-sources-for-sdk");
    }

    VerifiedMethodCallSite officialExportDisplayInfoFormat() {
        return require(officialExportDisplayInfoFormat, "cubism.editor-model.official-export.display-info-format");
    }

    VerifiedMethodCallSite officialExportExport() {
        return require(officialExportExport, "cubism.editor-model.official-export.export");
    }

    VerifiedMethodCallSite officialExportExportedModel() {
        return require(officialExportExportedModel, "cubism.editor-model.official-export.exported-model");
    }

    VerifiedMethodCallSite officialExportExporterSettings() {
        return require(officialExportExporterSettings, "cubism.editor-model.official-export.exporter-settings");
    }

    VerifiedMethodCallSite officialExportMocBytes() {
        return require(officialExportMocBytes, "cubism.editor-model.official-export.moc-bytes");
    }

    VerifiedMethodCallSite officialExportModelJsonFormat() {
        return require(officialExportModelJsonFormat, "cubism.editor-model.official-export.model-json-format");
    }

    VerifiedMethodCallSite officialExportModelJsonSetDisplayInfo() {
        return require(
                officialExportModelJsonSetDisplayInfo,
                "cubism.editor-model.official-export.model-json-set-display-info");
    }

    VerifiedMethodCallSite officialExportModelJsonSetEffectGroups() {
        return require(
                officialExportModelJsonSetEffectGroups,
                "cubism.editor-model.official-export.model-json-set-effect-groups");
    }

    VerifiedMethodCallSite officialExportModelJsonSetFormat() {
        return require(officialExportModelJsonSetFormat, "cubism.editor-model.official-export.model-json-set-format");
    }

    VerifiedMethodCallSite officialExportModelJsonSetMoc() {
        return require(officialExportModelJsonSetMoc, "cubism.editor-model.official-export.model-json-set-moc");
    }

    VerifiedMethodCallSite officialExportModelJsonSetMotionSync() {
        return require(
                officialExportModelJsonSetMotionSync, "cubism.editor-model.official-export.model-json-set-motion-sync");
    }

    VerifiedMethodCallSite officialExportModelJsonSetPhysics() {
        return require(officialExportModelJsonSetPhysics, "cubism.editor-model.official-export.model-json-set-physics");
    }

    VerifiedMethodCallSite officialExportModelJsonSetUserData() {
        return require(
                officialExportModelJsonSetUserData, "cubism.editor-model.official-export.model-json-set-user-data");
    }

    VerifiedMethodCallSite officialExportModelJsonTextures() {
        return require(officialExportModelJsonTextures, "cubism.editor-model.official-export.model-json-textures");
    }

    VerifiedMethodCallSite officialExportModelViewerSetting() {
        return require(officialExportModelViewerSetting, "cubism.editor-model.official-export.model-viewer-setting");
    }

    VerifiedMethodCallSite officialExportMotionSyncJsonFormat() {
        return require(
                officialExportMotionSyncJsonFormat, "cubism.editor-model.official-export.motion-sync-json-format");
    }

    VerifiedMethodCallSite officialExportPhysicsJsonFormat() {
        return require(officialExportPhysicsJsonFormat, "cubism.editor-model.official-export.physics-json-format");
    }

    VerifiedMethodCallSite officialExportPhysicsSettingsSet() {
        return require(officialExportPhysicsSettingsSet, "cubism.editor-model.official-export.physics-settings-set");
    }

    VerifiedMethodCallSite officialExportPhysicsVerifiedSet() {
        return require(officialExportPhysicsVerifiedSet, "cubism.editor-model.official-export.physics-verified-set");
    }

    VerifiedMethodCallSite officialExportSetExtendEdge() {
        return require(officialExportSetExtendEdge, "cubism.editor-model.official-export.set-extend-edge");
    }

    VerifiedMethodCallSite officialExportSetFormat() {
        return require(officialExportSetFormat, "cubism.editor-model.official-export.set-format");
    }

    VerifiedMethodCallSite officialExportSetInvisibleAlias() {
        return require(officialExportSetInvisibleAlias, "cubism.editor-model.official-export.set-invisible-alias");
    }

    VerifiedMethodCallSite officialExportSetInvisibleMesh() {
        return require(officialExportSetInvisibleMesh, "cubism.editor-model.official-export.set-invisible-mesh");
    }

    VerifiedMethodCallSite officialExportSetInvisiblePart() {
        return require(officialExportSetInvisiblePart, "cubism.editor-model.official-export.set-invisible-part");
    }

    VerifiedMethodCallSite officialExportSetOriginX() {
        return require(officialExportSetOriginX, "cubism.editor-model.official-export.set-origin-x");
    }

    VerifiedMethodCallSite officialExportSetOriginY() {
        return require(officialExportSetOriginY, "cubism.editor-model.official-export.set-origin-y");
    }

    VerifiedMethodCallSite officialExportSetPixelsPerUnit() {
        return require(officialExportSetPixelsPerUnit, "cubism.editor-model.official-export.set-pixels-per-unit");
    }

    VerifiedMethodCallSite officialExportSetSketchPart() {
        return require(officialExportSetSketchPart, "cubism.editor-model.official-export.set-sketch-part");
    }

    VerifiedMethodCallSite officialExportTextureImages() {
        return require(officialExportTextureImages, "cubism.editor-model.official-export.texture-images");
    }

    VerifiedMethodCallSite officialExportTrackCursorGuid() {
        return require(officialExportTrackCursorGuid, "cubism.editor-model.official-export.track-cursor-guid");
    }

    VerifiedMethodCallSite officialExportTrackCursorSettings() {
        return require(officialExportTrackCursorSettings, "cubism.editor-model.official-export.track-cursor-settings");
    }

    VerifiedMethodCallSite officialExportTrackCursorValue() {
        return require(officialExportTrackCursorValue, "cubism.editor-model.official-export.track-cursor-value");
    }

    VerifiedMethodCallSite officialExportTrackCursorWeight() {
        return require(officialExportTrackCursorWeight, "cubism.editor-model.official-export.track-cursor-weight");
    }

    VerifiedMethodCallSite officialExportUserDataJsonFormat() {
        return require(officialExportUserDataJsonFormat, "cubism.editor-model.official-export.user-data-json-format");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return require(
                parameterControllableSourceExtensions, "cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return require(parameterControllableSourceGuid, "cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return require(parameterControllableSourceId, "cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLabelColor() {
        return require(
                parameterControllableSourceLabelColor, "cubism.editor-model.parameter-controllable-source.label-color");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return require(parameterControllableSourceLocked, "cubism.editor-model.parameter-controllable-source.locked");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return require(parameterControllableKeyformGrid, "cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return require(
                parameterControllableMorphTargetSet, "cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return require(parameterGroupChildren, "cubism.editor-model.parameter-group.children");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return require(parameterGroupId, "cubism.editor-model.parameter-group.id");
    }

    VerifiedMethodCallSite parameterGroupLabelColor() {
        return require(parameterGroupLabelColor, "cubism.editor-model.parameter-group.label-color");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return require(parameterOperationRefresh, "cubism.editor-model.parameter-operation.refresh");
    }

    VerifiedMethodCallSite parameterOperationSetValue() {
        return require(parameterOperationSetValue, "cubism.editor-model.parameter-operation.set-value");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return require(parameterPaletteViewOperation, "cubism.editor-model.parameter-palette-view.operation");
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return require(parameterPaletteView, "cubism.editor-model.parameter-palette.view");
    }

    VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return require(
                parameterPropertyEditorRebuildKeepValue,
                "cubism.editor-model.parameter-property-editor.rebuild-keep-value");
    }

    VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return require(
                parameterPropertyEditorUpdateDefinition,
                "cubism.editor-model.parameter-property-editor.update-definition");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return require(parameterSetParameters, "cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return require(parameterSourceCombined, "cubism.editor-model.parameter-source.combined");
    }

    VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return require(parameterSourceDecimalPlaces, "cubism.editor-model.parameter-source.decimal-places");
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return require(parameterSourceDefault, "cubism.editor-model.parameter-source.default");
    }

    VerifiedMethodCallSite parameterSourceDescription() {
        return require(parameterSourceDescription, "cubism.editor-model.parameter-source.description");
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return require(parameterSourceGuid, "cubism.editor-model.parameter-source.guid");
    }

    VerifiedMethodCallSite parameterSourceInterpolationEpsilon() {
        return require(
                parameterSourceInterpolationEpsilon, "cubism.editor-model.parameter-source.interpolation-epsilon");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return require(parameterSourceMaximum, "cubism.editor-model.parameter-source.maximum");
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return require(parameterSourceMinimum, "cubism.editor-model.parameter-source.minimum");
    }

    VerifiedMethodCallSite parameterSourceModelSource() {
        return require(parameterSourceModelSource, "cubism.editor-model.parameter-source.model-source");
    }

    VerifiedMethodCallSite parameterSourceMorphTarget() {
        return require(parameterSourceMorphTarget, "cubism.editor-model.parameter-source.morph-target");
    }

    VerifiedMethodCallSite parameterSourceName() {
        return require(parameterSourceName, "cubism.editor-model.parameter-source.name");
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return require(parameterSourceRepeat, "cubism.editor-model.parameter-source.repeat");
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return require(parameterSourceSnapEpsilon, "cubism.editor-model.parameter-source.snap-epsilon");
    }

    VerifiedMethodCallSite parameterId() {
        return require(parameterId, "cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite parameterSource() {
        return require(parameterSource, "cubism.editor-model.parameter.source");
    }

    VerifiedMethodCallSite parameterValue() {
        return require(parameterValue, "cubism.editor-model.parameter.value");
    }

    VerifiedMethodCallSite partIdValue() {
        return require(partIdValue, "cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceId() {
        return require(partSourceId, "cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite partSourceLocalName() {
        return require(partSourceLocalName, "cubism.editor-model.part-source.local-name");
    }

    VerifiedMethodCallSite partSourceParent() {
        return require(partSourceParent, "cubism.editor-model.part-source.parent");
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return require(partSourceUseOffscreen, "cubism.editor-model.part-source.use-offscreen");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetGravity() {
        return require(physicsSettingsSourceSetGravity, "cubism.editor-model.physics-settings-source-set.gravity");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetSettingFps() {
        return require(
                physicsSettingsSourceSetSettingFps, "cubism.editor-model.physics-settings-source-set.setting-fps");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetSources() {
        return require(physicsSettingsSourceSetSources, "cubism.editor-model.physics-settings-source-set.sources");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetWind() {
        return require(physicsSettingsSourceSetWind, "cubism.editor-model.physics-settings-source-set.wind");
    }

    VerifiedMethodCallSite physicsSettingsSourceId() {
        return require(physicsSettingsSourceId, "cubism.editor-model.physics-settings-source.id");
    }

    VerifiedMethodCallSite physicsSettingsSourceInputs() {
        return require(physicsSettingsSourceInputs, "cubism.editor-model.physics-settings-source.inputs");
    }

    VerifiedMethodCallSite physicsSettingsSourceName() {
        return require(physicsSettingsSourceName, "cubism.editor-model.physics-settings-source.name");
    }

    VerifiedMethodCallSite physicsSettingsSourceOutputs() {
        return require(physicsSettingsSourceOutputs, "cubism.editor-model.physics-settings-source.outputs");
    }

    VerifiedMethodCallSite physicsSettingsSourceTotalAngle() {
        return require(physicsSettingsSourceTotalAngle, "cubism.editor-model.physics-settings-source.total-angle");
    }

    VerifiedMethodCallSite physicsSettingsSourceVertices() {
        return require(physicsSettingsSourceVertices, "cubism.editor-model.physics-settings-source.vertices");
    }

    VerifiedMethodCallSite pointX() {
        return require(pointX, "cubism.editor-model.point.x");
    }

    VerifiedMethodCallSite pointY() {
        return require(pointY, "cubism.editor-model.point.y");
    }

    VerifiedMethodCallSite projectChildren() {
        return require(projectChildren, "cubism.editor-model.project.children");
    }

    VerifiedMethodCallSite resourceFileSrcFile() {
        return require(resourceFileSrcFile, "cubism.editor-model.resource-file.src-file");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return require(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }
}
