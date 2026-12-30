package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;

/**
 * Lazily bound call sites, field handles, constructors, and class checks for
 * Cubism Editor parameter operations.
 */
public final class EditorParameterCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private final EditorSharedModelCallSites shared;

    private EditorParameterCallSites(final VerifiedMemberResolver resolver) {
        this.shared = EditorSharedModelCallSites.open(resolver, EditorParameterCallSites.class.getName());
    }

    /**
     * Opens a new parameter call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site table
     */
    public static EditorParameterCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorParameterCallSites(resolver);
    }

    boolean isClosed() {
        return shared.isClosed();
    }

    int boundHandleCount() {
        return shared.boundHandleCount();
    }

    @Override
    public void close() {
        shared.close();
    }

    VerifiedFieldHandle extendedTypeHandle(final ParameterInterpolation.Method method) {
        return switch (method) {
            case LINEAR -> extendedTypeLinear();
            case ELLIPSE -> extendedTypeEllipse();
            case SNS_CURVE -> extendedTypeSnsCurve();
        };
    }

    VerifiedClassCheck extendedInterpolationClass() {
        return shared.table().requireClassCheck("cubism.editor-model.extended-interpolation.class");
    }

    VerifiedClassCheck modelHandlerClass() {
        return shared.table().requireClassCheck("cubism.editor-model.model-handler.class");
    }

    VerifiedClassCheck morphTargetSetClass() {
        return shared.table().requireClassCheck("cubism.editor-model.morph-target-set.class");
    }

    VerifiedClassCheck morphTargetClass() {
        return shared.table().requireClassCheck("cubism.editor-model.morph-target.class");
    }

    VerifiedClassCheck parameterControllableClass() {
        return shared.parameterControllableClass();
    }

    VerifiedClassCheck parameterGroupHandlerClass() {
        return shared.table().requireClassCheck("cubism.editor-model.parameter-group-handler.class");
    }

    VerifiedClassCheck parameterGroupClass() {
        return shared.parameterGroupClass();
    }

    VerifiedClassCheck parameterSetClass() {
        return shared.parameterSetClass();
    }

    VerifiedClassCheck parameterSourceSetClass() {
        return shared.table().requireClassCheck("cubism.editor-model.parameter-source-set.class");
    }

    VerifiedClassCheck parameterSourceClass() {
        return shared.table().requireClassCheck("cubism.editor-model.parameter-source.class");
    }

    VerifiedClassCheck parameterClass() {
        return shared.parameterClass();
    }

    VerifiedConstructorCallSite newExtendedInterpolationCreate() {
        return shared.table().requireConstructor("cubism.editor-model.extended-interpolation.create");
    }

    VerifiedConstructorCallSite newGroupUndoCreate() {
        return shared.table().requireConstructor("cubism.editor-model.group-undo.create");
    }

    VerifiedConstructorCallSite newParameterGroupGuidCreate() {
        return shared.table().requireConstructor("cubism.editor-model.parameter-group-guid.create");
    }

    VerifiedConstructorCallSite newParameterGroupIdCreate() {
        return shared.table().requireConstructor("cubism.editor-model.parameter-group-id.create");
    }

    VerifiedConstructorCallSite newParameterGroupCreate() {
        return shared.table().requireConstructor("cubism.editor-model.parameter-group.create");
    }

    VerifiedConstructorCallSite newParameterIdCreate() {
        return shared.table().requireConstructor("cubism.editor-model.parameter-id.create");
    }

    VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return shared.newParameterRefreshCallbackCreate();
    }

    VerifiedConstructorCallSite newParameterSourceCreate() {
        return shared.table().requireConstructor("cubism.editor-model.parameter-source.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return shared.newSimpleUndoCreate();
    }

    VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate() {
        return shared.table().requireConstructor("cubism.editor-model.undo-add-remove-extension.create");
    }

    VerifiedMethodCallSite formGuid() {
        return shared.table().requireMethod("cubism.editor-history.semantic.form.guid");
    }

    VerifiedMethodCallSite keyOnParameterBinding() {
        return shared.table().requireMethod("cubism.editor-history.semantic.key-on-parameter.binding");
    }

    VerifiedMethodCallSite keyOnParameterValue() {
        return shared.table().requireMethod("cubism.editor-history.semantic.key-on-parameter.value");
    }

    VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return shared.table().requireMethod("cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    VerifiedMethodCallSite keyformOnGridAccessKey() {
        return shared.table().requireMethod("cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return shared.appControllerCompletePack();
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return shared.appControllerCurrentDocument();
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return shared.appControllerMainFrame();
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return shared.artMeshFormPositions();
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return shared.artMeshSourceGuid();
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.art-mesh-source.keyforms");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return shared.artPathFormPositions();
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return shared.artPathPointCurvePosition();
    }

    VerifiedMethodCallSite artPathSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.art-path-source.keyforms");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return shared.completePackRepaintCanvas();
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return shared.completePackUpdateDeformerPalette();
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return shared.completePackUpdateParameter();
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return shared.completePackUpdatePartPalette();
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return shared.deformerFormOpacity();
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return shared.drawableFormDrawOrder();
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return shared.drawableFormOpacity();
    }

    VerifiedMethodCallSite extendedInterpolationEnabled() {
        return shared.table().requireMethod("cubism.editor-model.extended-interpolation.enabled");
    }

    VerifiedMethodCallSite extendedInterpolationForms() {
        return shared.table().requireMethod("cubism.editor-model.extended-interpolation.forms");
    }

    VerifiedMethodCallSite extendedInterpolationGrid() {
        return shared.table().requireMethod("cubism.editor-model.extended-interpolation.grid");
    }

    VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return shared.extendedInterpolationMorphForms();
    }

    VerifiedMethodCallSite extendedInterpolationMorphSet() {
        return shared.table().requireMethod("cubism.editor-model.extended-interpolation.morph-set");
    }

    VerifiedMethodCallSite extendedInterpolationOwner() {
        return shared.table().requireMethod("cubism.editor-model.extended-interpolation.owner");
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return shared.extendedInterpolationSetupForms();
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return shared.extendedInterpolationUpdateForms();
    }

    VerifiedMethodCallSite extendedMorphSetBake() {
        return shared.table().requireMethod("cubism.editor-model.extended-morph-set.bake");
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return shared.extendedMorphSetContainsIllegal();
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return shared.extendedMorphSetEnabled();
    }

    VerifiedMethodCallSite extendedMorphSetExtendedKeys() {
        return shared.table().requireMethod("cubism.editor-model.extended-morph-set.extended-keys");
    }

    VerifiedMethodCallSite extendedMorphSetNeedsSetup() {
        return shared.table().requireMethod("cubism.editor-model.extended-morph-set.needs-setup");
    }

    VerifiedMethodCallSite extendedMorphSetRemoveSetting() {
        return shared.table().requireMethod("cubism.editor-model.extended-morph-set.remove-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetSetting() {
        return shared.table().requireMethod("cubism.editor-model.extended-morph-set.set-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return shared.extendedMorphSetSetting();
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return shared.extendedMorphSettingIllegal();
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return shared.extendedMorphSettingInsertCount();
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return shared.extendedMorphSettingScale();
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return shared.extendedMorphSettingType();
    }

    VerifiedMethodCallSite formGuidValue() {
        return shared.formGuidValue();
    }

    VerifiedMethodCallSite guidValue() {
        return shared.guidValue();
    }

    VerifiedMethodCallSite idValue() {
        return shared.idValue();
    }

    VerifiedMethodCallSite keyformBindingExtendedScale() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.extended-scale");
    }

    VerifiedMethodCallSite keyformBindingExtendedType() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.extended-type");
    }

    VerifiedMethodCallSite keyformBindingIllegalExtended() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.illegal-extended");
    }

    VerifiedMethodCallSite keyformBindingInsertCount() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.insert-count");
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return shared.keyformBindingKeys();
    }

    VerifiedMethodCallSite keyformBindingLegacyType() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.legacy-type");
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return shared.keyformBindingParameterGuid();
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return shared.keyformBindingParameterId();
    }

    VerifiedMethodCallSite keyformBindingSetExtendedScale() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.set-extended-scale");
    }

    VerifiedMethodCallSite keyformBindingSetExtendedType() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.set-extended-type");
    }

    VerifiedMethodCallSite keyformBindingSetInsertCount() {
        return shared.table().requireMethod("cubism.editor-model.keyform-binding.set-insert-count");
    }

    VerifiedMethodCallSite keyformGridRowGuid() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid-row.guid");
    }

    VerifiedMethodCallSite keyformGridAddKey() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.add-key");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return shared.keyformGridBindings();
    }

    VerifiedMethodCallSite keyformGridChangeParameter() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.change-parameter");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return shared.keyformGridContainsParameter();
    }

    VerifiedMethodCallSite keyformGridFindBinding() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.find-binding");
    }

    VerifiedMethodCallSite keyformGridKeyformsOnGrid() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.keyforms-on-grid");
    }

    VerifiedMethodCallSite keyformGridRearrangeKeys() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.rearrange-keys");
    }

    VerifiedMethodCallSite keyformGridRemoveAllKey() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.remove-all-key");
    }

    VerifiedMethodCallSite keyformGridRemoveKey() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.remove-key");
    }

    VerifiedMethodCallSite keyformGridReverseParameter() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.reverse-parameter");
    }

    VerifiedMethodCallSite keyformGridRows() {
        return shared.table().requireMethod("cubism.editor-model.keyform-grid.rows");
    }

    VerifiedMethodCallSite keyformOnGridFormGuid() {
        return shared.table().requireMethod("cubism.editor-model.keyform-on-grid.form-guid");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return shared.mainFrameParameterPalette();
    }

    VerifiedMethodCallSite modelHandlerMoveParameter() {
        return shared.table().requireMethod("cubism.editor-model.model-handler.move-parameter");
    }

    VerifiedMethodCallSite modelHandlerRemoveParameter() {
        return shared.table().requireMethod("cubism.editor-model.model-handler.remove-parameter");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return shared.modelSourceAllObjects();
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return shared.table().requireMethod("cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return shared.modelSourceParameterSourceSet();
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return shared.modelSourceRootParameterGroup();
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return shared.modelSourceUpdateInstances();
    }

    VerifiedMethodCallSite modelParameterSet() {
        return shared.modelParameterSet();
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return shared.modelingDocumentModelSource();
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return shared.morphTargetSetContainsParameter();
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return shared.morphTargetSetMorphTargets();
    }

    VerifiedMethodCallSite morphTargetChangeParameter() {
        return shared.table().requireMethod("cubism.editor-model.morph-target.change-parameter");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return shared.morphTargetKeyValue();
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return shared.morphTargetKeyformGuid();
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return shared.morphTargetParameterGuid();
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return shared.parameterControllableHandlerCreateUndoForAllEdit();
    }

    VerifiedMethodCallSite parameterControllableSourceExtendedMorphSet() {
        return shared.table().requireMethod("cubism.editor-model.parameter-controllable-source.extended-morph-set");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return shared.parameterControllableSourceExtensions();
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return shared.parameterControllableSourceHandler();
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return shared.parameterControllableKeyformGrid();
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return shared.parameterControllableMorphTargetSet();
    }

    VerifiedMethodCallSite parameterGroupHandlerAddGroupChild() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group-handler.add-group-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerAddParameterChild() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group-handler.add-parameter-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerRemoveDescendant() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group-handler.remove-descendant");
    }

    VerifiedMethodCallSite parameterGroupAdd() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.add");
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return shared.parameterGroupChildren();
    }

    VerifiedMethodCallSite parameterGroupDescription() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.description");
    }

    VerifiedMethodCallSite parameterGroupHandler() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.handler");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return shared.parameterGroupId();
    }

    VerifiedMethodCallSite parameterGroupName() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.name");
    }

    VerifiedMethodCallSite parameterGroupParent() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.parent");
    }

    VerifiedMethodCallSite parameterGroupRemove() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.remove");
    }

    VerifiedMethodCallSite parameterGroupSetDescription() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.set-description");
    }

    VerifiedMethodCallSite parameterGroupSetFolderOpened() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.set-folder-opened");
    }

    VerifiedMethodCallSite parameterGroupSetName() {
        return shared.table().requireMethod("cubism.editor-model.parameter-group.set-name");
    }

    VerifiedMethodCallSite parameterHelperMorphTargetEligible() {
        return shared.table().requireMethod("cubism.editor-model.parameter-helper.morph-target-eligible");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return shared.parameterOperationRefresh();
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return shared.parameterPaletteViewOperation();
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return shared.parameterPaletteView();
    }

    VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return shared.parameterPropertyEditorRebuildKeepValue();
    }

    VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return shared.parameterPropertyEditorUpdateDefinition();
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return shared.parameterSetParameters();
    }

    VerifiedMethodCallSite parameterSourceSetGet() {
        return shared.parameterSourceSetGet();
    }

    VerifiedMethodCallSite parameterSourceSetGetById() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source-set.get-by-id");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return shared.parameterSourceCombined();
    }

    VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return shared.parameterSourceDecimalPlaces();
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return shared.parameterSourceDefault();
    }

    VerifiedMethodCallSite parameterSourceDescription() {
        return shared.parameterSourceDescription();
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return shared.parameterSourceGuid();
    }

    VerifiedMethodCallSite parameterSourceId() {
        return shared.parameterSourceId();
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return shared.parameterSourceMaximum();
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return shared.parameterSourceMinimum();
    }

    VerifiedMethodCallSite parameterSourceModelSource() {
        return shared.parameterSourceModelSource();
    }

    VerifiedMethodCallSite parameterSourceMorphTarget() {
        return shared.parameterSourceMorphTarget();
    }

    VerifiedMethodCallSite parameterSourceName() {
        return shared.parameterSourceName();
    }

    VerifiedMethodCallSite parameterSourceParamType() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.param-type");
    }

    VerifiedMethodCallSite parameterSourceParentGroup() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.parent-group");
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return shared.parameterSourceRepeat();
    }

    VerifiedMethodCallSite parameterSourceSetCombined() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.set-combined");
    }

    VerifiedMethodCallSite parameterSourceSetDecimalPlaces() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.set-decimal-places");
    }

    VerifiedMethodCallSite parameterSourceSetDescription() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.set-description");
    }

    VerifiedMethodCallSite parameterSourceSetRepeat() {
        return shared.table().requireMethod("cubism.editor-model.parameter-source.set-repeat");
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return shared.parameterSourceSnapEpsilon();
    }

    VerifiedMethodCallSite parameterValidatorAllowRepeat() {
        return shared.table().requireMethod("cubism.editor-model.parameter-validator.allow-repeat");
    }

    VerifiedMethodCallSite parameterValidatorDefaultChangeAffectsMorphTarget() {
        return shared.table()
                .requireMethod("cubism.editor-model.parameter-validator.default-change-affects-morph-target");
    }

    VerifiedMethodCallSite parameterValidatorKeysOutsideRange() {
        return shared.table().requireMethod("cubism.editor-model.parameter-validator.keys-outside-range");
    }

    VerifiedMethodCallSite parameterValidatorRejectTypeChange() {
        return shared.table().requireMethod("cubism.editor-model.parameter-validator.reject-type-change");
    }

    VerifiedMethodCallSite parameterValidatorSupportsType() {
        return shared.table().requireMethod("cubism.editor-model.parameter-validator.supports-type");
    }

    VerifiedMethodCallSite parameterValidatorValidId() {
        return shared.table().requireMethod("cubism.editor-model.parameter-validator.valid-id");
    }

    VerifiedMethodCallSite parameterSource() {
        return shared.parameterSource();
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return shared.rotationFormAngle();
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return shared.rotationFormOriginX();
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return shared.rotationFormOriginY();
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return shared.rotationFormReflectX();
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return shared.rotationFormReflectY();
    }

    VerifiedMethodCallSite rotationFormScale() {
        return shared.rotationFormScale();
    }

    VerifiedMethodCallSite rotationSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.rotation-source.keyforms");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return shared.splineCurvePointPoint();
    }

    VerifiedMethodCallSite undoAdd() {
        return shared.undoAdd();
    }

    VerifiedMethodCallSite undoAddListener() {
        return shared.undoAddListener();
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return shared.undoExecuteUndo();
    }

    VerifiedMethodCallSite vectorX() {
        return shared.vectorX();
    }

    VerifiedMethodCallSite vectorY() {
        return shared.vectorY();
    }

    VerifiedMethodCallSite warpFormPositions() {
        return shared.warpFormPositions();
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.warp-source.keyforms");
    }

    VerifiedMethodCallSite textureAtlasGroupUndoAdd() {
        return shared.table().requireMethod("cubism.texture-atlas.group-undo.add");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return shared.table().requireMethod("cubism.texture-atlas.undo.force-redo");
    }

    VerifiedFieldHandle extendedTypeEllipse() {
        return shared.table().requireStaticField("cubism.editor-model.extended-type.ellipse");
    }

    VerifiedFieldHandle extendedTypeLinear() {
        return shared.table().requireStaticField("cubism.editor-model.extended-type.linear");
    }

    VerifiedFieldHandle extendedTypeSnsCurve() {
        return shared.table().requireStaticField("cubism.editor-model.extended-type.sns-curve");
    }

    VerifiedFieldHandle morphTargetUtilsInstance() {
        return shared.table().requireStaticField("cubism.editor-model.morph-target-utils.instance");
    }

    VerifiedFieldHandle parameterHelperInstance() {
        return shared.table().requireStaticField("cubism.editor-model.parameter-helper.instance");
    }

    VerifiedFieldHandle parameterSourceTypeMorphTarget() {
        return shared.table().requireStaticField("cubism.editor-model.parameter-source.type-morph-target");
    }

    VerifiedFieldHandle parameterSourceTypeNormal() {
        return shared.table().requireStaticField("cubism.editor-model.parameter-source.type-normal");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return shared.appControllerInstanceStatic();
    }

    VerifiedMethodCallSite modelHandlerCreateFreeIdDefaultStatic() {
        return shared.table().requireStaticMethod("cubism.editor-model.model-handler.create-free-id-default");
    }

    VerifiedMethodCallSite parameterOperationPropertyEditorStatic() {
        return shared.table().requireStaticMethod("cubism.editor-model.parameter-operation.property-editor");
    }

    VerifiedMethodCallSite parameterOperationValidatorStatic() {
        return shared.table().requireStaticMethod("cubism.editor-model.parameter-operation.validator");
    }

    VerifiedConstructorCallSite newVectorCreate() {
        return shared.table().requireConstructor("cubism.editor-model.vector.create");
    }

    VerifiedFieldHandle morphAuthoringUtilsInstance() {
        return shared.table().requireStaticField("cubism.editor-model.morph-authoring-utils.instance");
    }

    VerifiedMethodCallSite keyformBindingParameter() {
        return shared.table().requireMethod("cubism.editor-history.semantic.keyform-binding.parameter");
    }

    VerifiedMethodCallSite keyformGridFormsForGuid() {
        return shared.table().requireMethod("cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    VerifiedMethodCallSite aliasFormDrawOrder() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.draw-order");
    }

    VerifiedMethodCallSite aliasFormMultiplyColor() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.multiply-color");
    }

    VerifiedMethodCallSite aliasFormOpacity() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.opacity");
    }

    VerifiedMethodCallSite aliasFormScreenColor() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.screen-color");
    }

    VerifiedMethodCallSite aliasFormSetDrawOrder() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.set-draw-order");
    }

    VerifiedMethodCallSite aliasFormSetOpacity() {
        return shared.table().requireMethod("cubism.editor-model.alias-form.set-opacity");
    }

    VerifiedMethodCallSite aliasSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.alias-source.keyforms");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return shared.table().requireMethod("cubism.editor-model.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return shared.artPathPointColor();
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return shared.artPathPointCorner();
    }

    VerifiedMethodCallSite artPathPointId() {
        return shared.artPathPointId();
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return shared.artPathPointOpacity();
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return shared.artPathPointSetCorner();
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return shared.artPathPointSetOpacity();
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return shared.artPathPointSetWidth();
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return shared.artPathPointWidth();
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return shared.deformerFormMultiplyColor();
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return shared.deformerFormScreenColor();
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return shared.deformerFormSetOpacity();
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return shared.drawableFormMultiplyColor();
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return shared.drawableFormScreenColor();
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return shared.drawableFormSetDrawOrder();
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return shared.drawableFormSetOpacity();
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return shared.floatColorAlpha();
    }

    VerifiedMethodCallSite floatColorBlue() {
        return shared.floatColorBlue();
    }

    VerifiedMethodCallSite floatColorGreen() {
        return shared.floatColorGreen();
    }

    VerifiedMethodCallSite floatColorRed() {
        return shared.floatColorRed();
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return shared.floatColorSetAlpha();
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return shared.floatColorSetBlue();
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return shared.floatColorSetGreen();
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return shared.floatColorSetRed();
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return shared.glueFormIntensity();
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return shared.glueFormSetIntensity();
    }

    VerifiedMethodCallSite glueSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.glue-source.keyforms");
    }

    VerifiedMethodCallSite morphAuthoringUtilsCreateKey() {
        return shared.table().requireMethod("cubism.editor-model.morph-authoring-utils.create-key");
    }

    VerifiedMethodCallSite morphConstraintsEntries() {
        return shared.table().requireMethod("cubism.editor-model.morph-constraints.entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapClear() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-edit-base-map.clear");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapCurrentEntries() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-edit-base-map.current-entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetup() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-edit-base-map.setup");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetupExe() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-edit-base-map.setup-exe");
    }

    VerifiedMethodCallSite morphTargetSetCanAddKey() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-set.can-add-key");
    }

    VerifiedMethodCallSite morphTargetSetConstraints() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-set.constraints");
    }

    VerifiedMethodCallSite morphTargetSetRemove() {
        return shared.table().requireMethod("cubism.editor-model.morph-target-set.remove");
    }

    VerifiedMethodCallSite morphTargetEditBaseParameterMap() {
        return shared.table().requireMethod("cubism.editor-model.morph-target.edit-base-parameter-map");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return shared.parameterControllableSourceGuid();
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return shared.parameterControllableSourceLockedInHierarchy();
    }

    VerifiedMethodCallSite partFormDrawOrder() {
        return shared.partFormDrawOrder();
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return shared.partFormMultiplyColor();
    }

    VerifiedMethodCallSite partFormOpacity() {
        return shared.partFormOpacity();
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return shared.partFormScreenColor();
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return shared.partFormSetDrawOrder();
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return shared.partFormSetOpacity();
    }

    VerifiedMethodCallSite partSourceKeyforms() {
        return shared.table().requireMethod("cubism.editor-model.part-source.keyforms");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return shared.table().requireMethod("cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return shared.splineCurvePointSetPoint();
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return shared.table().requireMethod("cubism.editor-model.warp-form.set-positions");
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
}
