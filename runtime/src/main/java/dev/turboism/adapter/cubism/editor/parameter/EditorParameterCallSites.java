package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;

/**
 * Package-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.parameter}.
 *
 * <p>Prebinds verified method, constructor, field, and class-check handles once at construction
 * inside a {@link VerifiedCallSiteBundle}, releasing all bound handles when {@link #close()} is
 * called.</p>
 */
public final class EditorParameterCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private final VerifiedCallSiteBundle bundle;
    private final VerifiedClassCheck extendedInterpolationClass;
    private final VerifiedClassCheck modelHandlerClass;
    private final VerifiedClassCheck morphTargetSetClass;
    private final VerifiedClassCheck morphTargetClass;
    private final VerifiedClassCheck parameterControllableClass;
    private final VerifiedClassCheck parameterGroupHandlerClass;
    private final VerifiedClassCheck parameterGroupClass;
    private final VerifiedClassCheck parameterSetClass;
    private final VerifiedClassCheck parameterSourceSetClass;
    private final VerifiedClassCheck parameterSourceClass;
    private final VerifiedClassCheck parameterClass;
    private final VerifiedConstructorCallSite newExtendedInterpolationCreate;
    private final VerifiedConstructorCallSite newGroupUndoCreate;
    private final VerifiedConstructorCallSite newParameterGroupGuidCreate;
    private final VerifiedConstructorCallSite newParameterGroupIdCreate;
    private final VerifiedConstructorCallSite newParameterGroupCreate;
    private final VerifiedConstructorCallSite newParameterIdCreate;
    private final VerifiedConstructorCallSite newParameterRefreshCallbackCreate;
    private final VerifiedConstructorCallSite newParameterSourceCreate;
    private final VerifiedConstructorCallSite newSimpleUndoCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate;
    private final VerifiedMethodCallSite formGuid;
    private final VerifiedMethodCallSite keyOnParameterBinding;
    private final VerifiedMethodCallSite keyOnParameterValue;
    private final VerifiedMethodCallSite keyformAccessKeyCoordinates;
    private final VerifiedMethodCallSite keyformOnGridAccessKey;
    private final VerifiedMethodCallSite appControllerCompletePack;
    private final VerifiedMethodCallSite appControllerCurrentDocument;
    private final VerifiedMethodCallSite appControllerMainFrame;
    private final VerifiedMethodCallSite artMeshFormPositions;
    private final VerifiedMethodCallSite artMeshSourceGuid;
    private final VerifiedMethodCallSite artMeshSourceKeyforms;
    private final VerifiedMethodCallSite artPathFormPositions;
    private final VerifiedMethodCallSite artPathPointCurvePosition;
    private final VerifiedMethodCallSite artPathSourceKeyforms;
    private final VerifiedMethodCallSite completePackRepaintCanvas;
    private final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    private final VerifiedMethodCallSite completePackUpdateParameter;
    private final VerifiedMethodCallSite completePackUpdatePartPalette;
    private final VerifiedMethodCallSite deformerFormOpacity;
    private final VerifiedMethodCallSite drawableFormDrawOrder;
    private final VerifiedMethodCallSite drawableFormOpacity;
    private final VerifiedMethodCallSite extendedInterpolationEnabled;
    private final VerifiedMethodCallSite extendedInterpolationForms;
    private final VerifiedMethodCallSite extendedInterpolationGrid;
    private final VerifiedMethodCallSite extendedInterpolationMorphForms;
    private final VerifiedMethodCallSite extendedInterpolationMorphSet;
    private final VerifiedMethodCallSite extendedInterpolationOwner;
    private final VerifiedMethodCallSite extendedInterpolationSetupForms;
    private final VerifiedMethodCallSite extendedInterpolationUpdateForms;
    private final VerifiedMethodCallSite extendedMorphSetBake;
    private final VerifiedMethodCallSite extendedMorphSetContainsIllegal;
    private final VerifiedMethodCallSite extendedMorphSetEnabled;
    private final VerifiedMethodCallSite extendedMorphSetExtendedKeys;
    private final VerifiedMethodCallSite extendedMorphSetNeedsSetup;
    private final VerifiedMethodCallSite extendedMorphSetRemoveSetting;
    private final VerifiedMethodCallSite extendedMorphSetSetSetting;
    private final VerifiedMethodCallSite extendedMorphSetSetting;
    private final VerifiedMethodCallSite extendedMorphSettingIllegal;
    private final VerifiedMethodCallSite extendedMorphSettingInsertCount;
    private final VerifiedMethodCallSite extendedMorphSettingScale;
    private final VerifiedMethodCallSite extendedMorphSettingType;
    private final VerifiedMethodCallSite formGuidValue;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite idValue;
    private final VerifiedMethodCallSite keyformBindingExtendedScale;
    private final VerifiedMethodCallSite keyformBindingExtendedType;
    private final VerifiedMethodCallSite keyformBindingIllegalExtended;
    private final VerifiedMethodCallSite keyformBindingInsertCount;
    private final VerifiedMethodCallSite keyformBindingKeys;
    private final VerifiedMethodCallSite keyformBindingLegacyType;
    private final VerifiedMethodCallSite keyformBindingParameterGuid;
    private final VerifiedMethodCallSite keyformBindingParameterId;
    private final VerifiedMethodCallSite keyformBindingSetExtendedScale;
    private final VerifiedMethodCallSite keyformBindingSetExtendedType;
    private final VerifiedMethodCallSite keyformBindingSetInsertCount;
    private final VerifiedMethodCallSite keyformGridRowGuid;
    private final VerifiedMethodCallSite keyformGridAddKey;
    private final VerifiedMethodCallSite keyformGridBindings;
    private final VerifiedMethodCallSite keyformGridChangeParameter;
    private final VerifiedMethodCallSite keyformGridContainsParameter;
    private final VerifiedMethodCallSite keyformGridFindBinding;
    private final VerifiedMethodCallSite keyformGridKeyformsOnGrid;
    private final VerifiedMethodCallSite keyformGridRearrangeKeys;
    private final VerifiedMethodCallSite keyformGridRemoveAllKey;
    private final VerifiedMethodCallSite keyformGridRemoveKey;
    private final VerifiedMethodCallSite keyformGridReverseParameter;
    private final VerifiedMethodCallSite keyformGridRows;
    private final VerifiedMethodCallSite keyformOnGridFormGuid;
    private final VerifiedMethodCallSite mainFrameParameterPalette;
    private final VerifiedMethodCallSite modelHandlerMoveParameter;
    private final VerifiedMethodCallSite modelHandlerRemoveParameter;
    private final VerifiedMethodCallSite modelSourceAllObjects;
    private final VerifiedMethodCallSite modelSourceHandler;
    private final VerifiedMethodCallSite modelSourceParameterSourceSet;
    private final VerifiedMethodCallSite modelSourceRootParameterGroup;
    private final VerifiedMethodCallSite modelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelParameterSet;
    private final VerifiedMethodCallSite modelingDocumentModelSource;
    private final VerifiedMethodCallSite morphTargetSetContainsParameter;
    private final VerifiedMethodCallSite morphTargetSetMorphTargets;
    private final VerifiedMethodCallSite morphTargetChangeParameter;
    private final VerifiedMethodCallSite morphTargetKeyValue;
    private final VerifiedMethodCallSite morphTargetKeyformGuid;
    private final VerifiedMethodCallSite morphTargetParameterGuid;
    private final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit;
    private final VerifiedMethodCallSite parameterControllableSourceExtendedMorphSet;
    private final VerifiedMethodCallSite parameterControllableSourceExtensions;
    private final VerifiedMethodCallSite parameterControllableSourceHandler;
    private final VerifiedMethodCallSite parameterControllableKeyformGrid;
    private final VerifiedMethodCallSite parameterControllableMorphTargetSet;
    private final VerifiedMethodCallSite parameterGroupHandlerAddGroupChild;
    private final VerifiedMethodCallSite parameterGroupHandlerAddParameterChild;
    private final VerifiedMethodCallSite parameterGroupHandlerRemoveDescendant;
    private final VerifiedMethodCallSite parameterGroupAdd;
    private final VerifiedMethodCallSite parameterGroupChildren;
    private final VerifiedMethodCallSite parameterGroupDescription;
    private final VerifiedMethodCallSite parameterGroupHandler;
    private final VerifiedMethodCallSite parameterGroupId;
    private final VerifiedMethodCallSite parameterGroupName;
    private final VerifiedMethodCallSite parameterGroupParent;
    private final VerifiedMethodCallSite parameterGroupRemove;
    private final VerifiedMethodCallSite parameterGroupSetDescription;
    private final VerifiedMethodCallSite parameterGroupSetFolderOpened;
    private final VerifiedMethodCallSite parameterGroupSetName;
    private final VerifiedMethodCallSite parameterHelperMorphTargetEligible;
    private final VerifiedMethodCallSite parameterOperationRefresh;
    private final VerifiedMethodCallSite parameterPaletteViewOperation;
    private final VerifiedMethodCallSite parameterPaletteView;
    private final VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue;
    private final VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition;
    private final VerifiedMethodCallSite parameterSetParameters;
    private final VerifiedMethodCallSite parameterSourceSetGet;
    private final VerifiedMethodCallSite parameterSourceSetGetById;
    private final VerifiedMethodCallSite parameterSourceCombined;
    private final VerifiedMethodCallSite parameterSourceDecimalPlaces;
    private final VerifiedMethodCallSite parameterSourceDefault;
    private final VerifiedMethodCallSite parameterSourceDescription;
    private final VerifiedMethodCallSite parameterSourceGuid;
    private final VerifiedMethodCallSite parameterSourceId;
    private final VerifiedMethodCallSite parameterSourceMaximum;
    private final VerifiedMethodCallSite parameterSourceMinimum;
    private final VerifiedMethodCallSite parameterSourceModelSource;
    private final VerifiedMethodCallSite parameterSourceMorphTarget;
    private final VerifiedMethodCallSite parameterSourceName;
    private final VerifiedMethodCallSite parameterSourceParamType;
    private final VerifiedMethodCallSite parameterSourceParentGroup;
    private final VerifiedMethodCallSite parameterSourceRepeat;
    private final VerifiedMethodCallSite parameterSourceSetCombined;
    private final VerifiedMethodCallSite parameterSourceSetDecimalPlaces;
    private final VerifiedMethodCallSite parameterSourceSetDescription;
    private final VerifiedMethodCallSite parameterSourceSetRepeat;
    private final VerifiedMethodCallSite parameterSourceSnapEpsilon;
    private final VerifiedMethodCallSite parameterValidatorAllowRepeat;
    private final VerifiedMethodCallSite parameterValidatorDefaultChangeAffectsMorphTarget;
    private final VerifiedMethodCallSite parameterValidatorKeysOutsideRange;
    private final VerifiedMethodCallSite parameterValidatorRejectTypeChange;
    private final VerifiedMethodCallSite parameterValidatorSupportsType;
    private final VerifiedMethodCallSite parameterValidatorValidId;
    private final VerifiedMethodCallSite parameterSource;
    private final VerifiedMethodCallSite rotationFormAngle;
    private final VerifiedMethodCallSite rotationFormOriginX;
    private final VerifiedMethodCallSite rotationFormOriginY;
    private final VerifiedMethodCallSite rotationFormReflectX;
    private final VerifiedMethodCallSite rotationFormReflectY;
    private final VerifiedMethodCallSite rotationFormScale;
    private final VerifiedMethodCallSite rotationSourceKeyforms;
    private final VerifiedMethodCallSite splineCurvePointPoint;
    private final VerifiedMethodCallSite undoAdd;
    private final VerifiedMethodCallSite undoAddListener;
    private final VerifiedMethodCallSite undoExecuteUndo;
    private final VerifiedMethodCallSite vectorX;
    private final VerifiedMethodCallSite vectorY;
    private final VerifiedMethodCallSite warpFormPositions;
    private final VerifiedMethodCallSite warpSourceKeyforms;
    private final VerifiedMethodCallSite textureAtlasGroupUndoAdd;
    private final VerifiedMethodCallSite textureAtlasUndoForceRedo;
    private final VerifiedFieldHandle extendedTypeEllipse;
    private final VerifiedFieldHandle extendedTypeLinear;
    private final VerifiedFieldHandle extendedTypeSnsCurve;
    private final VerifiedFieldHandle morphTargetUtilsInstance;
    private final VerifiedFieldHandle parameterHelperInstance;
    private final VerifiedFieldHandle parameterSourceTypeMorphTarget;
    private final VerifiedFieldHandle parameterSourceTypeNormal;
    private final VerifiedMethodCallSite appControllerInstanceStatic;
    private final VerifiedMethodCallSite modelHandlerCreateFreeIdDefaultStatic;
    private final VerifiedMethodCallSite parameterOperationPropertyEditorStatic;
    private final VerifiedMethodCallSite parameterOperationValidatorStatic;

    private final VerifiedConstructorCallSite newVectorCreate;
    private final VerifiedFieldHandle morphAuthoringUtilsInstance;
    private final VerifiedMethodCallSite keyformBindingParameter;
    private final VerifiedMethodCallSite keyformGridFormsForGuid;
    private final VerifiedMethodCallSite aliasFormDrawOrder;
    private final VerifiedMethodCallSite aliasFormMultiplyColor;
    private final VerifiedMethodCallSite aliasFormOpacity;
    private final VerifiedMethodCallSite aliasFormScreenColor;
    private final VerifiedMethodCallSite aliasFormSetDrawOrder;
    private final VerifiedMethodCallSite aliasFormSetOpacity;
    private final VerifiedMethodCallSite aliasSourceKeyforms;
    private final VerifiedMethodCallSite artMeshFormSetPositions;
    private final VerifiedMethodCallSite artPathPointColor;
    private final VerifiedMethodCallSite artPathPointCorner;
    private final VerifiedMethodCallSite artPathPointId;
    private final VerifiedMethodCallSite artPathPointOpacity;
    private final VerifiedMethodCallSite artPathPointSetCorner;
    private final VerifiedMethodCallSite artPathPointSetOpacity;
    private final VerifiedMethodCallSite artPathPointSetWidth;
    private final VerifiedMethodCallSite artPathPointWidth;
    private final VerifiedMethodCallSite deformerFormMultiplyColor;
    private final VerifiedMethodCallSite deformerFormScreenColor;
    private final VerifiedMethodCallSite deformerFormSetOpacity;
    private final VerifiedMethodCallSite drawableFormMultiplyColor;
    private final VerifiedMethodCallSite drawableFormScreenColor;
    private final VerifiedMethodCallSite drawableFormSetDrawOrder;
    private final VerifiedMethodCallSite drawableFormSetOpacity;
    private final VerifiedMethodCallSite floatColorAlpha;
    private final VerifiedMethodCallSite floatColorBlue;
    private final VerifiedMethodCallSite floatColorGreen;
    private final VerifiedMethodCallSite floatColorRed;
    private final VerifiedMethodCallSite floatColorSetAlpha;
    private final VerifiedMethodCallSite floatColorSetBlue;
    private final VerifiedMethodCallSite floatColorSetGreen;
    private final VerifiedMethodCallSite floatColorSetRed;
    private final VerifiedMethodCallSite glueFormIntensity;
    private final VerifiedMethodCallSite glueFormSetIntensity;
    private final VerifiedMethodCallSite glueSourceKeyforms;
    private final VerifiedMethodCallSite morphAuthoringUtilsCreateKey;
    private final VerifiedMethodCallSite morphConstraintsEntries;
    private final VerifiedMethodCallSite morphTargetEditBaseMapClear;
    private final VerifiedMethodCallSite morphTargetEditBaseMapCurrentEntries;
    private final VerifiedMethodCallSite morphTargetEditBaseMapSetup;
    private final VerifiedMethodCallSite morphTargetEditBaseMapSetupExe;
    private final VerifiedMethodCallSite morphTargetSetCanAddKey;
    private final VerifiedMethodCallSite morphTargetSetConstraints;
    private final VerifiedMethodCallSite morphTargetSetRemove;
    private final VerifiedMethodCallSite morphTargetEditBaseParameterMap;
    private final VerifiedMethodCallSite parameterControllableSourceGuid;
    private final VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy;
    private final VerifiedMethodCallSite partFormDrawOrder;
    private final VerifiedMethodCallSite partFormMultiplyColor;
    private final VerifiedMethodCallSite partFormOpacity;
    private final VerifiedMethodCallSite partFormScreenColor;
    private final VerifiedMethodCallSite partFormSetDrawOrder;
    private final VerifiedMethodCallSite partFormSetOpacity;
    private final VerifiedMethodCallSite partSourceKeyforms;
    private final VerifiedMethodCallSite rotationFormSetAngle;
    private final VerifiedMethodCallSite rotationFormSetOriginX;
    private final VerifiedMethodCallSite rotationFormSetOriginY;
    private final VerifiedMethodCallSite rotationFormSetReflectX;
    private final VerifiedMethodCallSite rotationFormSetReflectY;
    private final VerifiedMethodCallSite rotationFormSetScale;
    private final VerifiedMethodCallSite splineCurvePointSetPoint;
    private final VerifiedMethodCallSite warpFormSetPositions;

    private EditorParameterCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.extendedInterpolationClass = bundle.bindClassOptional("cubism.editor-model.extended-interpolation.class");
        this.modelHandlerClass = bundle.bindClassOptional("cubism.editor-model.model-handler.class");
        this.morphTargetSetClass = bundle.bindClassOptional("cubism.editor-model.morph-target-set.class");
        this.morphTargetClass = bundle.bindClassOptional("cubism.editor-model.morph-target.class");
        this.parameterControllableClass = bundle.bindClassOptional("cubism.editor-model.parameter-controllable.class");
        this.parameterGroupHandlerClass = bundle.bindClassOptional("cubism.editor-model.parameter-group-handler.class");
        this.parameterGroupClass = bundle.bindClassOptional("cubism.editor-model.parameter-group.class");
        this.parameterSetClass = bundle.bindClassOptional("cubism.editor-model.parameter-set.class");
        this.parameterSourceSetClass = bundle.bindClassOptional("cubism.editor-model.parameter-source-set.class");
        this.parameterSourceClass = bundle.bindClassOptional("cubism.editor-model.parameter-source.class");
        this.parameterClass = bundle.bindClassOptional("cubism.editor-model.parameter.class");
        this.newExtendedInterpolationCreate =
                bundle.bindConstructorOptional("cubism.editor-model.extended-interpolation.create");
        this.newGroupUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.group-undo.create");
        this.newParameterGroupGuidCreate =
                bundle.bindConstructorOptional("cubism.editor-model.parameter-group-guid.create");
        this.newParameterGroupIdCreate =
                bundle.bindConstructorOptional("cubism.editor-model.parameter-group-id.create");
        this.newParameterGroupCreate = bundle.bindConstructorOptional("cubism.editor-model.parameter-group.create");
        this.newParameterIdCreate = bundle.bindConstructorOptional("cubism.editor-model.parameter-id.create");
        this.newParameterRefreshCallbackCreate =
                bundle.bindConstructorOptional("cubism.editor-model.parameter-refresh-callback.create");
        this.newParameterSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.parameter-source.create");
        this.newSimpleUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.simple-undo.create");
        this.newUndoAddRemoveExtensionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-extension.create");
        this.formGuid = bundle.bindOptional("cubism.editor-history.semantic.form.guid");
        this.keyOnParameterBinding = bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.binding");
        this.keyOnParameterValue = bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.value");
        this.keyformAccessKeyCoordinates =
                bundle.bindOptional("cubism.editor-history.semantic.keyform-access-key.coordinates");
        this.keyformOnGridAccessKey = bundle.bindOptional("cubism.editor-history.semantic.keyform-on-grid.access-key");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.appControllerMainFrame = bundle.bindOptional("cubism.editor-model.app-controller.main-frame");
        this.artMeshFormPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.positions");
        this.artMeshSourceGuid = bundle.bindOptional("cubism.editor-model.art-mesh-source.guid");
        this.artMeshSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-mesh-source.keyforms");
        this.artPathFormPositions = bundle.bindOptional("cubism.editor-model.art-path-form.positions");
        this.artPathPointCurvePosition = bundle.bindOptional("cubism.editor-model.art-path-point.curve-position");
        this.artPathSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-path-source.keyforms");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.completePackUpdateParameter = bundle.bindOptional("cubism.editor-model.complete-pack.update-parameter");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.deformerFormOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.opacity");
        this.drawableFormDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.draw-order");
        this.drawableFormOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.opacity");
        this.extendedInterpolationEnabled = bundle.bindOptional("cubism.editor-model.extended-interpolation.enabled");
        this.extendedInterpolationForms = bundle.bindOptional("cubism.editor-model.extended-interpolation.forms");
        this.extendedInterpolationGrid = bundle.bindOptional("cubism.editor-model.extended-interpolation.grid");
        this.extendedInterpolationMorphForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.morph-forms");
        this.extendedInterpolationMorphSet =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.morph-set");
        this.extendedInterpolationOwner = bundle.bindOptional("cubism.editor-model.extended-interpolation.owner");
        this.extendedInterpolationSetupForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.setup-forms");
        this.extendedInterpolationUpdateForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.update-forms");
        this.extendedMorphSetBake = bundle.bindOptional("cubism.editor-model.extended-morph-set.bake");
        this.extendedMorphSetContainsIllegal =
                bundle.bindOptional("cubism.editor-model.extended-morph-set.contains-illegal");
        this.extendedMorphSetEnabled = bundle.bindOptional("cubism.editor-model.extended-morph-set.enabled");
        this.extendedMorphSetExtendedKeys = bundle.bindOptional("cubism.editor-model.extended-morph-set.extended-keys");
        this.extendedMorphSetNeedsSetup = bundle.bindOptional("cubism.editor-model.extended-morph-set.needs-setup");
        this.extendedMorphSetRemoveSetting =
                bundle.bindOptional("cubism.editor-model.extended-morph-set.remove-setting");
        this.extendedMorphSetSetSetting = bundle.bindOptional("cubism.editor-model.extended-morph-set.set-setting");
        this.extendedMorphSetSetting = bundle.bindOptional("cubism.editor-model.extended-morph-set.setting");
        this.extendedMorphSettingIllegal = bundle.bindOptional("cubism.editor-model.extended-morph-setting.illegal");
        this.extendedMorphSettingInsertCount =
                bundle.bindOptional("cubism.editor-model.extended-morph-setting.insert-count");
        this.extendedMorphSettingScale = bundle.bindOptional("cubism.editor-model.extended-morph-setting.scale");
        this.extendedMorphSettingType = bundle.bindOptional("cubism.editor-model.extended-morph-setting.type");
        this.formGuidValue = bundle.bindOptional("cubism.editor-model.form-guid.value");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.keyformBindingExtendedScale = bundle.bindOptional("cubism.editor-model.keyform-binding.extended-scale");
        this.keyformBindingExtendedType = bundle.bindOptional("cubism.editor-model.keyform-binding.extended-type");
        this.keyformBindingIllegalExtended =
                bundle.bindOptional("cubism.editor-model.keyform-binding.illegal-extended");
        this.keyformBindingInsertCount = bundle.bindOptional("cubism.editor-model.keyform-binding.insert-count");
        this.keyformBindingKeys = bundle.bindOptional("cubism.editor-model.keyform-binding.keys");
        this.keyformBindingLegacyType = bundle.bindOptional("cubism.editor-model.keyform-binding.legacy-type");
        this.keyformBindingParameterGuid = bundle.bindOptional("cubism.editor-model.keyform-binding.parameter-guid");
        this.keyformBindingParameterId = bundle.bindOptional("cubism.editor-model.keyform-binding.parameter-id");
        this.keyformBindingSetExtendedScale =
                bundle.bindOptional("cubism.editor-model.keyform-binding.set-extended-scale");
        this.keyformBindingSetExtendedType =
                bundle.bindOptional("cubism.editor-model.keyform-binding.set-extended-type");
        this.keyformBindingSetInsertCount = bundle.bindOptional("cubism.editor-model.keyform-binding.set-insert-count");
        this.keyformGridRowGuid = bundle.bindOptional("cubism.editor-model.keyform-grid-row.guid");
        this.keyformGridAddKey = bundle.bindOptional("cubism.editor-model.keyform-grid.add-key");
        this.keyformGridBindings = bundle.bindOptional("cubism.editor-model.keyform-grid.bindings");
        this.keyformGridChangeParameter = bundle.bindOptional("cubism.editor-model.keyform-grid.change-parameter");
        this.keyformGridContainsParameter = bundle.bindOptional("cubism.editor-model.keyform-grid.contains-parameter");
        this.keyformGridFindBinding = bundle.bindOptional("cubism.editor-model.keyform-grid.find-binding");
        this.keyformGridKeyformsOnGrid = bundle.bindOptional("cubism.editor-model.keyform-grid.keyforms-on-grid");
        this.keyformGridRearrangeKeys = bundle.bindOptional("cubism.editor-model.keyform-grid.rearrange-keys");
        this.keyformGridRemoveAllKey = bundle.bindOptional("cubism.editor-model.keyform-grid.remove-all-key");
        this.keyformGridRemoveKey = bundle.bindOptional("cubism.editor-model.keyform-grid.remove-key");
        this.keyformGridReverseParameter = bundle.bindOptional("cubism.editor-model.keyform-grid.reverse-parameter");
        this.keyformGridRows = bundle.bindOptional("cubism.editor-model.keyform-grid.rows");
        this.keyformOnGridFormGuid = bundle.bindOptional("cubism.editor-model.keyform-on-grid.form-guid");
        this.mainFrameParameterPalette = bundle.bindOptional("cubism.editor-model.main-frame.parameter-palette");
        this.modelHandlerMoveParameter = bundle.bindOptional("cubism.editor-model.model-handler.move-parameter");
        this.modelHandlerRemoveParameter = bundle.bindOptional("cubism.editor-model.model-handler.remove-parameter");
        this.modelSourceAllObjects = bundle.bindOptional("cubism.editor-model.model-source.all-objects");
        this.modelSourceHandler = bundle.bindOptional("cubism.editor-model.model-source.handler");
        this.modelSourceParameterSourceSet =
                bundle.bindOptional("cubism.editor-model.model-source.parameter-source-set");
        this.modelSourceRootParameterGroup =
                bundle.bindOptional("cubism.editor-model.model-source.root-parameter-group");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.modelingDocumentModelSource = bundle.bindOptional("cubism.editor-model.modeling-document.model-source");
        this.morphTargetSetContainsParameter =
                bundle.bindOptional("cubism.editor-model.morph-target-set.contains-parameter");
        this.morphTargetSetMorphTargets = bundle.bindOptional("cubism.editor-model.morph-target-set.morph-targets");
        this.morphTargetChangeParameter = bundle.bindOptional("cubism.editor-model.morph-target.change-parameter");
        this.morphTargetKeyValue = bundle.bindOptional("cubism.editor-model.morph-target.key-value");
        this.morphTargetKeyformGuid = bundle.bindOptional("cubism.editor-model.morph-target.keyform-guid");
        this.morphTargetParameterGuid = bundle.bindOptional("cubism.editor-model.morph-target.parameter-guid");
        this.parameterControllableHandlerCreateUndoForAllEdit =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
        this.parameterControllableSourceExtendedMorphSet =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extended-morph-set");
        this.parameterControllableSourceExtensions =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extensions");
        this.parameterControllableSourceHandler =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.handler");
        this.parameterControllableKeyformGrid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.keyform-grid");
        this.parameterControllableMorphTargetSet =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.morph-target-set");
        this.parameterGroupHandlerAddGroupChild =
                bundle.bindOptional("cubism.editor-model.parameter-group-handler.add-group-child");
        this.parameterGroupHandlerAddParameterChild =
                bundle.bindOptional("cubism.editor-model.parameter-group-handler.add-parameter-child");
        this.parameterGroupHandlerRemoveDescendant =
                bundle.bindOptional("cubism.editor-model.parameter-group-handler.remove-descendant");
        this.parameterGroupAdd = bundle.bindOptional("cubism.editor-model.parameter-group.add");
        this.parameterGroupChildren = bundle.bindOptional("cubism.editor-model.parameter-group.children");
        this.parameterGroupDescription = bundle.bindOptional("cubism.editor-model.parameter-group.description");
        this.parameterGroupHandler = bundle.bindOptional("cubism.editor-model.parameter-group.handler");
        this.parameterGroupId = bundle.bindOptional("cubism.editor-model.parameter-group.id");
        this.parameterGroupName = bundle.bindOptional("cubism.editor-model.parameter-group.name");
        this.parameterGroupParent = bundle.bindOptional("cubism.editor-model.parameter-group.parent");
        this.parameterGroupRemove = bundle.bindOptional("cubism.editor-model.parameter-group.remove");
        this.parameterGroupSetDescription = bundle.bindOptional("cubism.editor-model.parameter-group.set-description");
        this.parameterGroupSetFolderOpened =
                bundle.bindOptional("cubism.editor-model.parameter-group.set-folder-opened");
        this.parameterGroupSetName = bundle.bindOptional("cubism.editor-model.parameter-group.set-name");
        this.parameterHelperMorphTargetEligible =
                bundle.bindOptional("cubism.editor-model.parameter-helper.morph-target-eligible");
        this.parameterOperationRefresh = bundle.bindOptional("cubism.editor-model.parameter-operation.refresh");
        this.parameterPaletteViewOperation =
                bundle.bindOptional("cubism.editor-model.parameter-palette-view.operation");
        this.parameterPaletteView = bundle.bindOptional("cubism.editor-model.parameter-palette.view");
        this.parameterPropertyEditorRebuildKeepValue =
                bundle.bindOptional("cubism.editor-model.parameter-property-editor.rebuild-keep-value");
        this.parameterPropertyEditorUpdateDefinition =
                bundle.bindOptional("cubism.editor-model.parameter-property-editor.update-definition");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterSourceSetGet = bundle.bindOptional("cubism.editor-model.parameter-source-set.get");
        this.parameterSourceSetGetById = bundle.bindOptional("cubism.editor-model.parameter-source-set.get-by-id");
        this.parameterSourceCombined = bundle.bindOptional("cubism.editor-model.parameter-source.combined");
        this.parameterSourceDecimalPlaces = bundle.bindOptional("cubism.editor-model.parameter-source.decimal-places");
        this.parameterSourceDefault = bundle.bindOptional("cubism.editor-model.parameter-source.default");
        this.parameterSourceDescription = bundle.bindOptional("cubism.editor-model.parameter-source.description");
        this.parameterSourceGuid = bundle.bindOptional("cubism.editor-model.parameter-source.guid");
        this.parameterSourceId = bundle.bindOptional("cubism.editor-model.parameter-source.id");
        this.parameterSourceMaximum = bundle.bindOptional("cubism.editor-model.parameter-source.maximum");
        this.parameterSourceMinimum = bundle.bindOptional("cubism.editor-model.parameter-source.minimum");
        this.parameterSourceModelSource = bundle.bindOptional("cubism.editor-model.parameter-source.model-source");
        this.parameterSourceMorphTarget = bundle.bindOptional("cubism.editor-model.parameter-source.morph-target");
        this.parameterSourceName = bundle.bindOptional("cubism.editor-model.parameter-source.name");
        this.parameterSourceParamType = bundle.bindOptional("cubism.editor-model.parameter-source.param-type");
        this.parameterSourceParentGroup = bundle.bindOptional("cubism.editor-model.parameter-source.parent-group");
        this.parameterSourceRepeat = bundle.bindOptional("cubism.editor-model.parameter-source.repeat");
        this.parameterSourceSetCombined = bundle.bindOptional("cubism.editor-model.parameter-source.set-combined");
        this.parameterSourceSetDecimalPlaces =
                bundle.bindOptional("cubism.editor-model.parameter-source.set-decimal-places");
        this.parameterSourceSetDescription =
                bundle.bindOptional("cubism.editor-model.parameter-source.set-description");
        this.parameterSourceSetRepeat = bundle.bindOptional("cubism.editor-model.parameter-source.set-repeat");
        this.parameterSourceSnapEpsilon = bundle.bindOptional("cubism.editor-model.parameter-source.snap-epsilon");
        this.parameterValidatorAllowRepeat =
                bundle.bindOptional("cubism.editor-model.parameter-validator.allow-repeat");
        this.parameterValidatorDefaultChangeAffectsMorphTarget =
                bundle.bindOptional("cubism.editor-model.parameter-validator.default-change-affects-morph-target");
        this.parameterValidatorKeysOutsideRange =
                bundle.bindOptional("cubism.editor-model.parameter-validator.keys-outside-range");
        this.parameterValidatorRejectTypeChange =
                bundle.bindOptional("cubism.editor-model.parameter-validator.reject-type-change");
        this.parameterValidatorSupportsType =
                bundle.bindOptional("cubism.editor-model.parameter-validator.supports-type");
        this.parameterValidatorValidId = bundle.bindOptional("cubism.editor-model.parameter-validator.valid-id");
        this.parameterSource = bundle.bindOptional("cubism.editor-model.parameter.source");
        this.rotationFormAngle = bundle.bindOptional("cubism.editor-model.rotation-form.angle");
        this.rotationFormOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.origin-x");
        this.rotationFormOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.origin-y");
        this.rotationFormReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-x");
        this.rotationFormReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-y");
        this.rotationFormScale = bundle.bindOptional("cubism.editor-model.rotation-form.scale");
        this.rotationSourceKeyforms = bundle.bindOptional("cubism.editor-model.rotation-source.keyforms");
        this.splineCurvePointPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.point");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.undoExecuteUndo = bundle.bindOptional("cubism.editor-model.undo.execute-undo");
        this.vectorX = bundle.bindOptional("cubism.editor-model.vector.x");
        this.vectorY = bundle.bindOptional("cubism.editor-model.vector.y");
        this.warpFormPositions = bundle.bindOptional("cubism.editor-model.warp-form.positions");
        this.warpSourceKeyforms = bundle.bindOptional("cubism.editor-model.warp-source.keyforms");
        this.textureAtlasGroupUndoAdd = bundle.bindOptional("cubism.texture-atlas.group-undo.add");
        this.textureAtlasUndoForceRedo = bundle.bindOptional("cubism.texture-atlas.undo.force-redo");
        this.extendedTypeEllipse = bundle.bindStaticFieldOptional("cubism.editor-model.extended-type.ellipse");
        this.extendedTypeLinear = bundle.bindStaticFieldOptional("cubism.editor-model.extended-type.linear");
        this.extendedTypeSnsCurve = bundle.bindStaticFieldOptional("cubism.editor-model.extended-type.sns-curve");
        this.morphTargetUtilsInstance =
                bundle.bindStaticFieldOptional("cubism.editor-model.morph-target-utils.instance");
        this.parameterHelperInstance = bundle.bindStaticFieldOptional("cubism.editor-model.parameter-helper.instance");
        this.parameterSourceTypeMorphTarget =
                bundle.bindStaticFieldOptional("cubism.editor-model.parameter-source.type-morph-target");
        this.parameterSourceTypeNormal =
                bundle.bindStaticFieldOptional("cubism.editor-model.parameter-source.type-normal");
        this.appControllerInstanceStatic = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.modelHandlerCreateFreeIdDefaultStatic =
                bundle.bindStaticOptional("cubism.editor-model.model-handler.create-free-id-default");
        this.parameterOperationPropertyEditorStatic =
                bundle.bindStaticOptional("cubism.editor-model.parameter-operation.property-editor");
        this.parameterOperationValidatorStatic =
                bundle.bindStaticOptional("cubism.editor-model.parameter-operation.validator");
        this.newVectorCreate = bundle.bindConstructorOptional("cubism.editor-model.vector.create");
        this.morphAuthoringUtilsInstance =
                bundle.bindStaticFieldOptional("cubism.editor-model.morph-authoring-utils.instance");
        this.keyformBindingParameter = bundle.bindOptional("cubism.editor-history.semantic.keyform-binding.parameter");
        this.keyformGridFormsForGuid =
                bundle.bindOptional("cubism.editor-history.semantic.keyform-grid.forms-for-guid");
        this.aliasFormDrawOrder = bundle.bindOptional("cubism.editor-model.alias-form.draw-order");
        this.aliasFormMultiplyColor = bundle.bindOptional("cubism.editor-model.alias-form.multiply-color");
        this.aliasFormOpacity = bundle.bindOptional("cubism.editor-model.alias-form.opacity");
        this.aliasFormScreenColor = bundle.bindOptional("cubism.editor-model.alias-form.screen-color");
        this.aliasFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.alias-form.set-draw-order");
        this.aliasFormSetOpacity = bundle.bindOptional("cubism.editor-model.alias-form.set-opacity");
        this.aliasSourceKeyforms = bundle.bindOptional("cubism.editor-model.alias-source.keyforms");
        this.artMeshFormSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.set-positions");
        this.artPathPointColor = bundle.bindOptional("cubism.editor-model.art-path-point.color");
        this.artPathPointCorner = bundle.bindOptional("cubism.editor-model.art-path-point.corner");
        this.artPathPointId = bundle.bindOptional("cubism.editor-model.art-path-point.id");
        this.artPathPointOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.opacity");
        this.artPathPointSetCorner = bundle.bindOptional("cubism.editor-model.art-path-point.set-corner");
        this.artPathPointSetOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.set-opacity");
        this.artPathPointSetWidth = bundle.bindOptional("cubism.editor-model.art-path-point.set-width");
        this.artPathPointWidth = bundle.bindOptional("cubism.editor-model.art-path-point.width");
        this.deformerFormMultiplyColor = bundle.bindOptional("cubism.editor-model.deformer-form.multiply-color");
        this.deformerFormScreenColor = bundle.bindOptional("cubism.editor-model.deformer-form.screen-color");
        this.deformerFormSetOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.set-opacity");
        this.drawableFormMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.multiply-color");
        this.drawableFormScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.screen-color");
        this.drawableFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.set-draw-order");
        this.drawableFormSetOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.set-opacity");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.glueFormIntensity = bundle.bindOptional("cubism.editor-model.glue-form.intensity");
        this.glueFormSetIntensity = bundle.bindOptional("cubism.editor-model.glue-form.set-intensity");
        this.glueSourceKeyforms = bundle.bindOptional("cubism.editor-model.glue-source.keyforms");
        this.morphAuthoringUtilsCreateKey = bundle.bindOptional("cubism.editor-model.morph-authoring-utils.create-key");
        this.morphConstraintsEntries = bundle.bindOptional("cubism.editor-model.morph-constraints.entries");
        this.morphTargetEditBaseMapClear = bundle.bindOptional("cubism.editor-model.morph-target-edit-base-map.clear");
        this.morphTargetEditBaseMapCurrentEntries =
                bundle.bindOptional("cubism.editor-model.morph-target-edit-base-map.current-entries");
        this.morphTargetEditBaseMapSetup = bundle.bindOptional("cubism.editor-model.morph-target-edit-base-map.setup");
        this.morphTargetEditBaseMapSetupExe =
                bundle.bindOptional("cubism.editor-model.morph-target-edit-base-map.setup-exe");
        this.morphTargetSetCanAddKey = bundle.bindOptional("cubism.editor-model.morph-target-set.can-add-key");
        this.morphTargetSetConstraints = bundle.bindOptional("cubism.editor-model.morph-target-set.constraints");
        this.morphTargetSetRemove = bundle.bindOptional("cubism.editor-model.morph-target-set.remove");
        this.morphTargetEditBaseParameterMap =
                bundle.bindOptional("cubism.editor-model.morph-target.edit-base-parameter-map");
        this.parameterControllableSourceGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.guid");
        this.parameterControllableSourceLockedInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
        this.partFormDrawOrder = bundle.bindOptional("cubism.editor-model.part-form.draw-order");
        this.partFormMultiplyColor = bundle.bindOptional("cubism.editor-model.part-form.multiply-color");
        this.partFormOpacity = bundle.bindOptional("cubism.editor-model.part-form.opacity");
        this.partFormScreenColor = bundle.bindOptional("cubism.editor-model.part-form.screen-color");
        this.partFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.part-form.set-draw-order");
        this.partFormSetOpacity = bundle.bindOptional("cubism.editor-model.part-form.set-opacity");
        this.partSourceKeyforms = bundle.bindOptional("cubism.editor-model.part-source.keyforms");
        this.rotationFormSetAngle = bundle.bindOptional("cubism.editor-model.rotation-form.set-angle");
        this.rotationFormSetOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-x");
        this.rotationFormSetOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-y");
        this.rotationFormSetReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-x");
        this.rotationFormSetReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-y");
        this.rotationFormSetScale = bundle.bindOptional("cubism.editor-model.rotation-form.set-scale");
        this.splineCurvePointSetPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.set-point");
        this.warpFormSetPositions = bundle.bindOptional("cubism.editor-model.warp-form.set-positions");
    }

    /**
     * Opens a new resolver-scoped parameter call-site table.
     *
     * @param resolver verified member resolver
     * @return opened call-site table owned by the caller
     */
    public static EditorParameterCallSites open(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, EditorParameterCallSites::new);
    }

    boolean isClosed() {
        return bundle.isClosed();
    }

    @Override
    public void close() {
        bundle.close();
    }

    VerifiedFieldHandle extendedTypeHandle(final ParameterInterpolation.Method method) {
        return switch (method) {
            case LINEAR -> extendedTypeLinear();
            case ELLIPSE -> extendedTypeEllipse();
            case SNS_CURVE -> extendedTypeSnsCurve();
        };
    }

    VerifiedClassCheck extendedInterpolationClass() {
        return require(extendedInterpolationClass, "cubism.editor-model.extended-interpolation.class");
    }

    VerifiedClassCheck modelHandlerClass() {
        return require(modelHandlerClass, "cubism.editor-model.model-handler.class");
    }

    VerifiedClassCheck morphTargetSetClass() {
        return require(morphTargetSetClass, "cubism.editor-model.morph-target-set.class");
    }

    VerifiedClassCheck morphTargetClass() {
        return require(morphTargetClass, "cubism.editor-model.morph-target.class");
    }

    VerifiedClassCheck parameterControllableClass() {
        return require(parameterControllableClass, "cubism.editor-model.parameter-controllable.class");
    }

    VerifiedClassCheck parameterGroupHandlerClass() {
        return require(parameterGroupHandlerClass, "cubism.editor-model.parameter-group-handler.class");
    }

    VerifiedClassCheck parameterGroupClass() {
        return require(parameterGroupClass, "cubism.editor-model.parameter-group.class");
    }

    VerifiedClassCheck parameterSetClass() {
        return require(parameterSetClass, "cubism.editor-model.parameter-set.class");
    }

    VerifiedClassCheck parameterSourceSetClass() {
        return require(parameterSourceSetClass, "cubism.editor-model.parameter-source-set.class");
    }

    VerifiedClassCheck parameterSourceClass() {
        return require(parameterSourceClass, "cubism.editor-model.parameter-source.class");
    }

    VerifiedClassCheck parameterClass() {
        return require(parameterClass, "cubism.editor-model.parameter.class");
    }

    VerifiedConstructorCallSite newExtendedInterpolationCreate() {
        return require(newExtendedInterpolationCreate, "cubism.editor-model.extended-interpolation.create");
    }

    VerifiedConstructorCallSite newGroupUndoCreate() {
        return require(newGroupUndoCreate, "cubism.editor-model.group-undo.create");
    }

    VerifiedConstructorCallSite newParameterGroupGuidCreate() {
        return require(newParameterGroupGuidCreate, "cubism.editor-model.parameter-group-guid.create");
    }

    VerifiedConstructorCallSite newParameterGroupIdCreate() {
        return require(newParameterGroupIdCreate, "cubism.editor-model.parameter-group-id.create");
    }

    VerifiedConstructorCallSite newParameterGroupCreate() {
        return require(newParameterGroupCreate, "cubism.editor-model.parameter-group.create");
    }

    VerifiedConstructorCallSite newParameterIdCreate() {
        return require(newParameterIdCreate, "cubism.editor-model.parameter-id.create");
    }

    VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return require(newParameterRefreshCallbackCreate, "cubism.editor-model.parameter-refresh-callback.create");
    }

    VerifiedConstructorCallSite newParameterSourceCreate() {
        return require(newParameterSourceCreate, "cubism.editor-model.parameter-source.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return require(newSimpleUndoCreate, "cubism.editor-model.simple-undo.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate() {
        return require(newUndoAddRemoveExtensionCreate, "cubism.editor-model.undo-add-remove-extension.create");
    }

    VerifiedMethodCallSite formGuid() {
        return require(formGuid, "cubism.editor-history.semantic.form.guid");
    }

    VerifiedMethodCallSite keyOnParameterBinding() {
        return require(keyOnParameterBinding, "cubism.editor-history.semantic.key-on-parameter.binding");
    }

    VerifiedMethodCallSite keyOnParameterValue() {
        return require(keyOnParameterValue, "cubism.editor-history.semantic.key-on-parameter.value");
    }

    VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return require(keyformAccessKeyCoordinates, "cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    VerifiedMethodCallSite keyformOnGridAccessKey() {
        return require(keyformOnGridAccessKey, "cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return require(appControllerMainFrame, "cubism.editor-model.app-controller.main-frame");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return require(artMeshSourceGuid, "cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return require(artMeshSourceKeyforms, "cubism.editor-model.art-mesh-source.keyforms");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return require(artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathSourceKeyforms() {
        return require(artPathSourceKeyforms, "cubism.editor-model.art-path-source.keyforms");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return require(completePackUpdateParameter, "cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite extendedInterpolationEnabled() {
        return require(extendedInterpolationEnabled, "cubism.editor-model.extended-interpolation.enabled");
    }

    VerifiedMethodCallSite extendedInterpolationForms() {
        return require(extendedInterpolationForms, "cubism.editor-model.extended-interpolation.forms");
    }

    VerifiedMethodCallSite extendedInterpolationGrid() {
        return require(extendedInterpolationGrid, "cubism.editor-model.extended-interpolation.grid");
    }

    VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return require(extendedInterpolationMorphForms, "cubism.editor-model.extended-interpolation.morph-forms");
    }

    VerifiedMethodCallSite extendedInterpolationMorphSet() {
        return require(extendedInterpolationMorphSet, "cubism.editor-model.extended-interpolation.morph-set");
    }

    VerifiedMethodCallSite extendedInterpolationOwner() {
        return require(extendedInterpolationOwner, "cubism.editor-model.extended-interpolation.owner");
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return require(extendedInterpolationSetupForms, "cubism.editor-model.extended-interpolation.setup-forms");
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return require(extendedInterpolationUpdateForms, "cubism.editor-model.extended-interpolation.update-forms");
    }

    VerifiedMethodCallSite extendedMorphSetBake() {
        return require(extendedMorphSetBake, "cubism.editor-model.extended-morph-set.bake");
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return require(extendedMorphSetContainsIllegal, "cubism.editor-model.extended-morph-set.contains-illegal");
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return require(extendedMorphSetEnabled, "cubism.editor-model.extended-morph-set.enabled");
    }

    VerifiedMethodCallSite extendedMorphSetExtendedKeys() {
        return require(extendedMorphSetExtendedKeys, "cubism.editor-model.extended-morph-set.extended-keys");
    }

    VerifiedMethodCallSite extendedMorphSetNeedsSetup() {
        return require(extendedMorphSetNeedsSetup, "cubism.editor-model.extended-morph-set.needs-setup");
    }

    VerifiedMethodCallSite extendedMorphSetRemoveSetting() {
        return require(extendedMorphSetRemoveSetting, "cubism.editor-model.extended-morph-set.remove-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetSetting() {
        return require(extendedMorphSetSetSetting, "cubism.editor-model.extended-morph-set.set-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return require(extendedMorphSetSetting, "cubism.editor-model.extended-morph-set.setting");
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return require(extendedMorphSettingIllegal, "cubism.editor-model.extended-morph-setting.illegal");
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return require(extendedMorphSettingInsertCount, "cubism.editor-model.extended-morph-setting.insert-count");
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return require(extendedMorphSettingScale, "cubism.editor-model.extended-morph-setting.scale");
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return require(extendedMorphSettingType, "cubism.editor-model.extended-morph-setting.type");
    }

    VerifiedMethodCallSite formGuidValue() {
        return require(formGuidValue, "cubism.editor-model.form-guid.value");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite keyformBindingExtendedScale() {
        return require(keyformBindingExtendedScale, "cubism.editor-model.keyform-binding.extended-scale");
    }

    VerifiedMethodCallSite keyformBindingExtendedType() {
        return require(keyformBindingExtendedType, "cubism.editor-model.keyform-binding.extended-type");
    }

    VerifiedMethodCallSite keyformBindingIllegalExtended() {
        return require(keyformBindingIllegalExtended, "cubism.editor-model.keyform-binding.illegal-extended");
    }

    VerifiedMethodCallSite keyformBindingInsertCount() {
        return require(keyformBindingInsertCount, "cubism.editor-model.keyform-binding.insert-count");
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return require(keyformBindingKeys, "cubism.editor-model.keyform-binding.keys");
    }

    VerifiedMethodCallSite keyformBindingLegacyType() {
        return require(keyformBindingLegacyType, "cubism.editor-model.keyform-binding.legacy-type");
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return require(keyformBindingParameterGuid, "cubism.editor-model.keyform-binding.parameter-guid");
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return require(keyformBindingParameterId, "cubism.editor-model.keyform-binding.parameter-id");
    }

    VerifiedMethodCallSite keyformBindingSetExtendedScale() {
        return require(keyformBindingSetExtendedScale, "cubism.editor-model.keyform-binding.set-extended-scale");
    }

    VerifiedMethodCallSite keyformBindingSetExtendedType() {
        return require(keyformBindingSetExtendedType, "cubism.editor-model.keyform-binding.set-extended-type");
    }

    VerifiedMethodCallSite keyformBindingSetInsertCount() {
        return require(keyformBindingSetInsertCount, "cubism.editor-model.keyform-binding.set-insert-count");
    }

    VerifiedMethodCallSite keyformGridRowGuid() {
        return require(keyformGridRowGuid, "cubism.editor-model.keyform-grid-row.guid");
    }

    VerifiedMethodCallSite keyformGridAddKey() {
        return require(keyformGridAddKey, "cubism.editor-model.keyform-grid.add-key");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return require(keyformGridBindings, "cubism.editor-model.keyform-grid.bindings");
    }

    VerifiedMethodCallSite keyformGridChangeParameter() {
        return require(keyformGridChangeParameter, "cubism.editor-model.keyform-grid.change-parameter");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return require(keyformGridContainsParameter, "cubism.editor-model.keyform-grid.contains-parameter");
    }

    VerifiedMethodCallSite keyformGridFindBinding() {
        return require(keyformGridFindBinding, "cubism.editor-model.keyform-grid.find-binding");
    }

    VerifiedMethodCallSite keyformGridKeyformsOnGrid() {
        return require(keyformGridKeyformsOnGrid, "cubism.editor-model.keyform-grid.keyforms-on-grid");
    }

    VerifiedMethodCallSite keyformGridRearrangeKeys() {
        return require(keyformGridRearrangeKeys, "cubism.editor-model.keyform-grid.rearrange-keys");
    }

    VerifiedMethodCallSite keyformGridRemoveAllKey() {
        return require(keyformGridRemoveAllKey, "cubism.editor-model.keyform-grid.remove-all-key");
    }

    VerifiedMethodCallSite keyformGridRemoveKey() {
        return require(keyformGridRemoveKey, "cubism.editor-model.keyform-grid.remove-key");
    }

    VerifiedMethodCallSite keyformGridReverseParameter() {
        return require(keyformGridReverseParameter, "cubism.editor-model.keyform-grid.reverse-parameter");
    }

    VerifiedMethodCallSite keyformGridRows() {
        return require(keyformGridRows, "cubism.editor-model.keyform-grid.rows");
    }

    VerifiedMethodCallSite keyformOnGridFormGuid() {
        return require(keyformOnGridFormGuid, "cubism.editor-model.keyform-on-grid.form-guid");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return require(mainFrameParameterPalette, "cubism.editor-model.main-frame.parameter-palette");
    }

    VerifiedMethodCallSite modelHandlerMoveParameter() {
        return require(modelHandlerMoveParameter, "cubism.editor-model.model-handler.move-parameter");
    }

    VerifiedMethodCallSite modelHandlerRemoveParameter() {
        return require(modelHandlerRemoveParameter, "cubism.editor-model.model-handler.remove-parameter");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return require(modelSourceAllObjects, "cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return require(modelSourceHandler, "cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return require(modelSourceParameterSourceSet, "cubism.editor-model.model-source.parameter-source-set");
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return require(modelSourceRootParameterGroup, "cubism.editor-model.model-source.root-parameter-group");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return require(modelParameterSet, "cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return require(modelingDocumentModelSource, "cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return require(morphTargetSetContainsParameter, "cubism.editor-model.morph-target-set.contains-parameter");
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return require(morphTargetSetMorphTargets, "cubism.editor-model.morph-target-set.morph-targets");
    }

    VerifiedMethodCallSite morphTargetChangeParameter() {
        return require(morphTargetChangeParameter, "cubism.editor-model.morph-target.change-parameter");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return require(morphTargetKeyValue, "cubism.editor-model.morph-target.key-value");
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return require(morphTargetKeyformGuid, "cubism.editor-model.morph-target.keyform-guid");
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return require(morphTargetParameterGuid, "cubism.editor-model.morph-target.parameter-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return require(
                parameterControllableHandlerCreateUndoForAllEdit,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite parameterControllableSourceExtendedMorphSet() {
        return require(
                parameterControllableSourceExtendedMorphSet,
                "cubism.editor-model.parameter-controllable-source.extended-morph-set");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return require(
                parameterControllableSourceExtensions, "cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return require(parameterControllableSourceHandler, "cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return require(parameterControllableKeyformGrid, "cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return require(
                parameterControllableMorphTargetSet, "cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterGroupHandlerAddGroupChild() {
        return require(
                parameterGroupHandlerAddGroupChild, "cubism.editor-model.parameter-group-handler.add-group-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerAddParameterChild() {
        return require(
                parameterGroupHandlerAddParameterChild,
                "cubism.editor-model.parameter-group-handler.add-parameter-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerRemoveDescendant() {
        return require(
                parameterGroupHandlerRemoveDescendant, "cubism.editor-model.parameter-group-handler.remove-descendant");
    }

    VerifiedMethodCallSite parameterGroupAdd() {
        return require(parameterGroupAdd, "cubism.editor-model.parameter-group.add");
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return require(parameterGroupChildren, "cubism.editor-model.parameter-group.children");
    }

    VerifiedMethodCallSite parameterGroupDescription() {
        return require(parameterGroupDescription, "cubism.editor-model.parameter-group.description");
    }

    VerifiedMethodCallSite parameterGroupHandler() {
        return require(parameterGroupHandler, "cubism.editor-model.parameter-group.handler");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return require(parameterGroupId, "cubism.editor-model.parameter-group.id");
    }

    VerifiedMethodCallSite parameterGroupName() {
        return require(parameterGroupName, "cubism.editor-model.parameter-group.name");
    }

    VerifiedMethodCallSite parameterGroupParent() {
        return require(parameterGroupParent, "cubism.editor-model.parameter-group.parent");
    }

    VerifiedMethodCallSite parameterGroupRemove() {
        return require(parameterGroupRemove, "cubism.editor-model.parameter-group.remove");
    }

    VerifiedMethodCallSite parameterGroupSetDescription() {
        return require(parameterGroupSetDescription, "cubism.editor-model.parameter-group.set-description");
    }

    VerifiedMethodCallSite parameterGroupSetFolderOpened() {
        return require(parameterGroupSetFolderOpened, "cubism.editor-model.parameter-group.set-folder-opened");
    }

    VerifiedMethodCallSite parameterGroupSetName() {
        return require(parameterGroupSetName, "cubism.editor-model.parameter-group.set-name");
    }

    VerifiedMethodCallSite parameterHelperMorphTargetEligible() {
        return require(
                parameterHelperMorphTargetEligible, "cubism.editor-model.parameter-helper.morph-target-eligible");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return require(parameterOperationRefresh, "cubism.editor-model.parameter-operation.refresh");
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

    VerifiedMethodCallSite parameterSourceSetGet() {
        return require(parameterSourceSetGet, "cubism.editor-model.parameter-source-set.get");
    }

    VerifiedMethodCallSite parameterSourceSetGetById() {
        return require(parameterSourceSetGetById, "cubism.editor-model.parameter-source-set.get-by-id");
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

    VerifiedMethodCallSite parameterSourceId() {
        return require(parameterSourceId, "cubism.editor-model.parameter-source.id");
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

    VerifiedMethodCallSite parameterSourceParamType() {
        return require(parameterSourceParamType, "cubism.editor-model.parameter-source.param-type");
    }

    VerifiedMethodCallSite parameterSourceParentGroup() {
        return require(parameterSourceParentGroup, "cubism.editor-model.parameter-source.parent-group");
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return require(parameterSourceRepeat, "cubism.editor-model.parameter-source.repeat");
    }

    VerifiedMethodCallSite parameterSourceSetCombined() {
        return require(parameterSourceSetCombined, "cubism.editor-model.parameter-source.set-combined");
    }

    VerifiedMethodCallSite parameterSourceSetDecimalPlaces() {
        return require(parameterSourceSetDecimalPlaces, "cubism.editor-model.parameter-source.set-decimal-places");
    }

    VerifiedMethodCallSite parameterSourceSetDescription() {
        return require(parameterSourceSetDescription, "cubism.editor-model.parameter-source.set-description");
    }

    VerifiedMethodCallSite parameterSourceSetRepeat() {
        return require(parameterSourceSetRepeat, "cubism.editor-model.parameter-source.set-repeat");
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return require(parameterSourceSnapEpsilon, "cubism.editor-model.parameter-source.snap-epsilon");
    }

    VerifiedMethodCallSite parameterValidatorAllowRepeat() {
        return require(parameterValidatorAllowRepeat, "cubism.editor-model.parameter-validator.allow-repeat");
    }

    VerifiedMethodCallSite parameterValidatorDefaultChangeAffectsMorphTarget() {
        return require(
                parameterValidatorDefaultChangeAffectsMorphTarget,
                "cubism.editor-model.parameter-validator.default-change-affects-morph-target");
    }

    VerifiedMethodCallSite parameterValidatorKeysOutsideRange() {
        return require(
                parameterValidatorKeysOutsideRange, "cubism.editor-model.parameter-validator.keys-outside-range");
    }

    VerifiedMethodCallSite parameterValidatorRejectTypeChange() {
        return require(
                parameterValidatorRejectTypeChange, "cubism.editor-model.parameter-validator.reject-type-change");
    }

    VerifiedMethodCallSite parameterValidatorSupportsType() {
        return require(parameterValidatorSupportsType, "cubism.editor-model.parameter-validator.supports-type");
    }

    VerifiedMethodCallSite parameterValidatorValidId() {
        return require(parameterValidatorValidId, "cubism.editor-model.parameter-validator.valid-id");
    }

    VerifiedMethodCallSite parameterSource() {
        return require(parameterSource, "cubism.editor-model.parameter.source");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return require(rotationFormAngle, "cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return require(rotationFormOriginX, "cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return require(rotationFormOriginY, "cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return require(rotationFormReflectX, "cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return require(rotationFormReflectY, "cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return require(rotationFormScale, "cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationSourceKeyforms() {
        return require(rotationSourceKeyforms, "cubism.editor-model.rotation-source.keyforms");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return require(undoExecuteUndo, "cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite vectorX() {
        return require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return require(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return require(warpFormPositions, "cubism.editor-model.warp-form.positions");
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return require(warpSourceKeyforms, "cubism.editor-model.warp-source.keyforms");
    }

    VerifiedMethodCallSite textureAtlasGroupUndoAdd() {
        return require(textureAtlasGroupUndoAdd, "cubism.texture-atlas.group-undo.add");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return require(textureAtlasUndoForceRedo, "cubism.texture-atlas.undo.force-redo");
    }

    VerifiedFieldHandle extendedTypeEllipse() {
        return require(extendedTypeEllipse, "cubism.editor-model.extended-type.ellipse");
    }

    VerifiedFieldHandle extendedTypeLinear() {
        return require(extendedTypeLinear, "cubism.editor-model.extended-type.linear");
    }

    VerifiedFieldHandle extendedTypeSnsCurve() {
        return require(extendedTypeSnsCurve, "cubism.editor-model.extended-type.sns-curve");
    }

    VerifiedFieldHandle morphTargetUtilsInstance() {
        return require(morphTargetUtilsInstance, "cubism.editor-model.morph-target-utils.instance");
    }

    VerifiedFieldHandle parameterHelperInstance() {
        return require(parameterHelperInstance, "cubism.editor-model.parameter-helper.instance");
    }

    VerifiedFieldHandle parameterSourceTypeMorphTarget() {
        return require(parameterSourceTypeMorphTarget, "cubism.editor-model.parameter-source.type-morph-target");
    }

    VerifiedFieldHandle parameterSourceTypeNormal() {
        return require(parameterSourceTypeNormal, "cubism.editor-model.parameter-source.type-normal");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return require(appControllerInstanceStatic, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelHandlerCreateFreeIdDefaultStatic() {
        return require(
                modelHandlerCreateFreeIdDefaultStatic, "cubism.editor-model.model-handler.create-free-id-default");
    }

    VerifiedMethodCallSite parameterOperationPropertyEditorStatic() {
        return require(
                parameterOperationPropertyEditorStatic, "cubism.editor-model.parameter-operation.property-editor");
    }

    VerifiedMethodCallSite parameterOperationValidatorStatic() {
        return require(parameterOperationValidatorStatic, "cubism.editor-model.parameter-operation.validator");
    }

    VerifiedConstructorCallSite newVectorCreate() {
        return require(newVectorCreate, "cubism.editor-model.vector.create");
    }

    VerifiedFieldHandle morphAuthoringUtilsInstance() {
        return require(morphAuthoringUtilsInstance, "cubism.editor-model.morph-authoring-utils.instance");
    }

    VerifiedMethodCallSite keyformBindingParameter() {
        return require(keyformBindingParameter, "cubism.editor-history.semantic.keyform-binding.parameter");
    }

    VerifiedMethodCallSite keyformGridFormsForGuid() {
        return require(keyformGridFormsForGuid, "cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    VerifiedMethodCallSite aliasFormDrawOrder() {
        return require(aliasFormDrawOrder, "cubism.editor-model.alias-form.draw-order");
    }

    VerifiedMethodCallSite aliasFormMultiplyColor() {
        return require(aliasFormMultiplyColor, "cubism.editor-model.alias-form.multiply-color");
    }

    VerifiedMethodCallSite aliasFormOpacity() {
        return require(aliasFormOpacity, "cubism.editor-model.alias-form.opacity");
    }

    VerifiedMethodCallSite aliasFormScreenColor() {
        return require(aliasFormScreenColor, "cubism.editor-model.alias-form.screen-color");
    }

    VerifiedMethodCallSite aliasFormSetDrawOrder() {
        return require(aliasFormSetDrawOrder, "cubism.editor-model.alias-form.set-draw-order");
    }

    VerifiedMethodCallSite aliasFormSetOpacity() {
        return require(aliasFormSetOpacity, "cubism.editor-model.alias-form.set-opacity");
    }

    VerifiedMethodCallSite aliasSourceKeyforms() {
        return require(aliasSourceKeyforms, "cubism.editor-model.alias-source.keyforms");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return require(artMeshFormSetPositions, "cubism.editor-model.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return require(artPathPointCorner, "cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointId() {
        return require(artPathPointId, "cubism.editor-model.art-path-point.id");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return require(artPathPointOpacity, "cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return require(artPathPointSetCorner, "cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return require(artPathPointSetOpacity, "cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return require(artPathPointSetWidth, "cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return require(artPathPointWidth, "cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return require(deformerFormMultiplyColor, "cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return require(deformerFormScreenColor, "cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return require(deformerFormSetOpacity, "cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return require(drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return require(drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return require(drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorRed() {
        return require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return require(glueFormIntensity, "cubism.editor-model.glue-form.intensity");
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return require(glueFormSetIntensity, "cubism.editor-model.glue-form.set-intensity");
    }

    VerifiedMethodCallSite glueSourceKeyforms() {
        return require(glueSourceKeyforms, "cubism.editor-model.glue-source.keyforms");
    }

    VerifiedMethodCallSite morphAuthoringUtilsCreateKey() {
        return require(morphAuthoringUtilsCreateKey, "cubism.editor-model.morph-authoring-utils.create-key");
    }

    VerifiedMethodCallSite morphConstraintsEntries() {
        return require(morphConstraintsEntries, "cubism.editor-model.morph-constraints.entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapClear() {
        return require(morphTargetEditBaseMapClear, "cubism.editor-model.morph-target-edit-base-map.clear");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapCurrentEntries() {
        return require(
                morphTargetEditBaseMapCurrentEntries, "cubism.editor-model.morph-target-edit-base-map.current-entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetup() {
        return require(morphTargetEditBaseMapSetup, "cubism.editor-model.morph-target-edit-base-map.setup");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetupExe() {
        return require(morphTargetEditBaseMapSetupExe, "cubism.editor-model.morph-target-edit-base-map.setup-exe");
    }

    VerifiedMethodCallSite morphTargetSetCanAddKey() {
        return require(morphTargetSetCanAddKey, "cubism.editor-model.morph-target-set.can-add-key");
    }

    VerifiedMethodCallSite morphTargetSetConstraints() {
        return require(morphTargetSetConstraints, "cubism.editor-model.morph-target-set.constraints");
    }

    VerifiedMethodCallSite morphTargetSetRemove() {
        return require(morphTargetSetRemove, "cubism.editor-model.morph-target-set.remove");
    }

    VerifiedMethodCallSite morphTargetEditBaseParameterMap() {
        return require(morphTargetEditBaseParameterMap, "cubism.editor-model.morph-target.edit-base-parameter-map");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return require(parameterControllableSourceGuid, "cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return require(
                parameterControllableSourceLockedInHierarchy,
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite partFormDrawOrder() {
        return require(partFormDrawOrder, "cubism.editor-model.part-form.draw-order");
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return require(partFormMultiplyColor, "cubism.editor-model.part-form.multiply-color");
    }

    VerifiedMethodCallSite partFormOpacity() {
        return require(partFormOpacity, "cubism.editor-model.part-form.opacity");
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return require(partFormScreenColor, "cubism.editor-model.part-form.screen-color");
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return require(partFormSetDrawOrder, "cubism.editor-model.part-form.set-draw-order");
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return require(partFormSetOpacity, "cubism.editor-model.part-form.set-opacity");
    }

    VerifiedMethodCallSite partSourceKeyforms() {
        return require(partSourceKeyforms, "cubism.editor-model.part-source.keyforms");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return require(rotationFormSetAngle, "cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return require(rotationFormSetOriginX, "cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return require(rotationFormSetOriginY, "cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return require(rotationFormSetReflectX, "cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return require(rotationFormSetReflectY, "cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return require(rotationFormSetScale, "cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return require(splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return require(warpFormSetPositions, "cubism.editor-model.warp-form.set-positions");
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return switch (alias) {
            case "cubism.editor-history.semantic.form.guid" -> formGuid();
            case "cubism.editor-history.semantic.key-on-parameter.binding" -> keyOnParameterBinding();
            case "cubism.editor-history.semantic.key-on-parameter.value" -> keyOnParameterValue();
            case "cubism.editor-history.semantic.keyform-access-key.coordinates" -> keyformAccessKeyCoordinates();
            case "cubism.editor-history.semantic.keyform-binding.parameter" -> keyformBindingParameter();
            case "cubism.editor-history.semantic.keyform-grid.forms-for-guid" -> keyformGridFormsForGuid();
            case "cubism.editor-history.semantic.keyform-on-grid.access-key" -> keyformOnGridAccessKey();
            case "cubism.editor-model.alias-form.draw-order" -> aliasFormDrawOrder();
            case "cubism.editor-model.alias-form.multiply-color" -> aliasFormMultiplyColor();
            case "cubism.editor-model.alias-form.opacity" -> aliasFormOpacity();
            case "cubism.editor-model.alias-form.screen-color" -> aliasFormScreenColor();
            case "cubism.editor-model.alias-form.set-draw-order" -> aliasFormSetDrawOrder();
            case "cubism.editor-model.alias-form.set-opacity" -> aliasFormSetOpacity();
            case "cubism.editor-model.alias-source.keyforms" -> aliasSourceKeyforms();
            case "cubism.editor-model.app-controller.complete-pack" -> appControllerCompletePack();
            case "cubism.editor-model.art-mesh-form.positions" -> artMeshFormPositions();
            case "cubism.editor-model.art-mesh-form.set-positions" -> artMeshFormSetPositions();
            case "cubism.editor-model.art-mesh-source.keyforms" -> artMeshSourceKeyforms();
            case "cubism.editor-model.art-path-form.positions" -> artPathFormPositions();
            case "cubism.editor-model.art-path-point.color" -> artPathPointColor();
            case "cubism.editor-model.art-path-point.corner" -> artPathPointCorner();
            case "cubism.editor-model.art-path-point.curve-position" -> artPathPointCurvePosition();
            case "cubism.editor-model.art-path-point.id" -> artPathPointId();
            case "cubism.editor-model.art-path-point.opacity" -> artPathPointOpacity();
            case "cubism.editor-model.art-path-point.set-corner" -> artPathPointSetCorner();
            case "cubism.editor-model.art-path-point.set-opacity" -> artPathPointSetOpacity();
            case "cubism.editor-model.art-path-point.set-width" -> artPathPointSetWidth();
            case "cubism.editor-model.art-path-point.width" -> artPathPointWidth();
            case "cubism.editor-model.art-path-source.keyforms" -> artPathSourceKeyforms();
            case "cubism.editor-model.complete-pack.repaint-canvas" -> completePackRepaintCanvas();
            case "cubism.editor-model.complete-pack.update-deformer-palette" -> completePackUpdateDeformerPalette();
            case "cubism.editor-model.complete-pack.update-part-palette" -> completePackUpdatePartPalette();
            case "cubism.editor-model.deformer-form.multiply-color" -> deformerFormMultiplyColor();
            case "cubism.editor-model.deformer-form.opacity" -> deformerFormOpacity();
            case "cubism.editor-model.deformer-form.screen-color" -> deformerFormScreenColor();
            case "cubism.editor-model.deformer-form.set-opacity" -> deformerFormSetOpacity();
            case "cubism.editor-model.drawable-form.draw-order" -> drawableFormDrawOrder();
            case "cubism.editor-model.drawable-form.multiply-color" -> drawableFormMultiplyColor();
            case "cubism.editor-model.drawable-form.opacity" -> drawableFormOpacity();
            case "cubism.editor-model.drawable-form.screen-color" -> drawableFormScreenColor();
            case "cubism.editor-model.drawable-form.set-draw-order" -> drawableFormSetDrawOrder();
            case "cubism.editor-model.drawable-form.set-opacity" -> drawableFormSetOpacity();
            case "cubism.editor-model.float-color.alpha" -> floatColorAlpha();
            case "cubism.editor-model.float-color.blue" -> floatColorBlue();
            case "cubism.editor-model.float-color.green" -> floatColorGreen();
            case "cubism.editor-model.float-color.red" -> floatColorRed();
            case "cubism.editor-model.float-color.set-alpha" -> floatColorSetAlpha();
            case "cubism.editor-model.float-color.set-blue" -> floatColorSetBlue();
            case "cubism.editor-model.float-color.set-green" -> floatColorSetGreen();
            case "cubism.editor-model.float-color.set-red" -> floatColorSetRed();
            case "cubism.editor-model.form-guid.value" -> formGuidValue();
            case "cubism.editor-model.glue-form.intensity" -> glueFormIntensity();
            case "cubism.editor-model.glue-form.set-intensity" -> glueFormSetIntensity();
            case "cubism.editor-model.glue-source.keyforms" -> glueSourceKeyforms();
            case "cubism.editor-model.guid.value" -> guidValue();
            case "cubism.editor-model.id.value" -> idValue();
            case "cubism.editor-model.keyform-grid.bindings" -> keyformGridBindings();
            case "cubism.editor-model.model-source.update-instances" -> modelSourceUpdateInstances();
            case "cubism.editor-model.model.parameter-set" -> modelParameterSet();
            case "cubism.editor-model.morph-authoring-utils.create-key" -> morphAuthoringUtilsCreateKey();
            case "cubism.editor-model.morph-constraints.entries" -> morphConstraintsEntries();
            case "cubism.editor-model.morph-target-edit-base-map.clear" -> morphTargetEditBaseMapClear();
            case "cubism.editor-model.morph-target-edit-base-map.current-entries" ->
                morphTargetEditBaseMapCurrentEntries();
            case "cubism.editor-model.morph-target-edit-base-map.setup" -> morphTargetEditBaseMapSetup();
            case "cubism.editor-model.morph-target-edit-base-map.setup-exe" -> morphTargetEditBaseMapSetupExe();
            case "cubism.editor-model.morph-target-set.can-add-key" -> morphTargetSetCanAddKey();
            case "cubism.editor-model.morph-target-set.constraints" -> morphTargetSetConstraints();
            case "cubism.editor-model.morph-target-set.morph-targets" -> morphTargetSetMorphTargets();
            case "cubism.editor-model.morph-target-set.remove" -> morphTargetSetRemove();
            case "cubism.editor-model.morph-target.change-parameter" -> morphTargetChangeParameter();
            case "cubism.editor-model.morph-target.edit-base-parameter-map" -> morphTargetEditBaseParameterMap();
            case "cubism.editor-model.morph-target.key-value" -> morphTargetKeyValue();
            case "cubism.editor-model.morph-target.keyform-guid" -> morphTargetKeyformGuid();
            case "cubism.editor-model.morph-target.parameter-guid" -> morphTargetParameterGuid();
            case "cubism.editor-model.parameter-controllable-source.extended-morph-set" ->
                parameterControllableSourceExtendedMorphSet();
            case "cubism.editor-model.parameter-controllable-source.guid" -> parameterControllableSourceGuid();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.parameter-controllable.keyform-grid" -> parameterControllableKeyformGrid();
            case "cubism.editor-model.parameter-controllable.morph-target-set" -> parameterControllableMorphTargetSet();
            case "cubism.editor-model.parameter-set.parameters" -> parameterSetParameters();
            case "cubism.editor-model.parameter-source.default" -> parameterSourceDefault();
            case "cubism.editor-model.parameter-source.guid" -> parameterSourceGuid();
            case "cubism.editor-model.parameter-source.id" -> parameterSourceId();
            case "cubism.editor-model.parameter-source.maximum" -> parameterSourceMaximum();
            case "cubism.editor-model.parameter-source.minimum" -> parameterSourceMinimum();
            case "cubism.editor-model.parameter-source.morph-target" -> parameterSourceMorphTarget();
            case "cubism.editor-model.parameter-source.repeat" -> parameterSourceRepeat();
            case "cubism.editor-model.parameter-source.snap-epsilon" -> parameterSourceSnapEpsilon();
            case "cubism.editor-model.parameter.source" -> parameterSource();
            case "cubism.editor-model.part-form.draw-order" -> partFormDrawOrder();
            case "cubism.editor-model.part-form.multiply-color" -> partFormMultiplyColor();
            case "cubism.editor-model.part-form.opacity" -> partFormOpacity();
            case "cubism.editor-model.part-form.screen-color" -> partFormScreenColor();
            case "cubism.editor-model.part-form.set-draw-order" -> partFormSetDrawOrder();
            case "cubism.editor-model.part-form.set-opacity" -> partFormSetOpacity();
            case "cubism.editor-model.part-source.keyforms" -> partSourceKeyforms();
            case "cubism.editor-model.rotation-form.angle" -> rotationFormAngle();
            case "cubism.editor-model.rotation-form.origin-x" -> rotationFormOriginX();
            case "cubism.editor-model.rotation-form.origin-y" -> rotationFormOriginY();
            case "cubism.editor-model.rotation-form.reflect-x" -> rotationFormReflectX();
            case "cubism.editor-model.rotation-form.reflect-y" -> rotationFormReflectY();
            case "cubism.editor-model.rotation-form.scale" -> rotationFormScale();
            case "cubism.editor-model.rotation-form.set-angle" -> rotationFormSetAngle();
            case "cubism.editor-model.rotation-form.set-origin-x" -> rotationFormSetOriginX();
            case "cubism.editor-model.rotation-form.set-origin-y" -> rotationFormSetOriginY();
            case "cubism.editor-model.rotation-form.set-reflect-x" -> rotationFormSetReflectX();
            case "cubism.editor-model.rotation-form.set-reflect-y" -> rotationFormSetReflectY();
            case "cubism.editor-model.rotation-form.set-scale" -> rotationFormSetScale();
            case "cubism.editor-model.rotation-source.keyforms" -> rotationSourceKeyforms();
            case "cubism.editor-model.spline-curve-point.point" -> splineCurvePointPoint();
            case "cubism.editor-model.spline-curve-point.set-point" -> splineCurvePointSetPoint();
            case "cubism.editor-model.vector.x" -> vectorX();
            case "cubism.editor-model.vector.y" -> vectorY();
            case "cubism.editor-model.warp-form.positions" -> warpFormPositions();
            case "cubism.editor-model.warp-form.set-positions" -> warpFormSetPositions();
            case "cubism.editor-model.warp-source.keyforms" -> warpSourceKeyforms();
            default ->
                throw new VerifiedAccessException(
                        alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        };
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        }
        return handle;
    }
}
