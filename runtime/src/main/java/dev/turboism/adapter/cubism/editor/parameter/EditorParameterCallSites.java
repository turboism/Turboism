package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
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

    private final EditorDynamicCallSiteTable table;

    private EditorParameterCallSites(final EditorDynamicCallSiteTable table) {
        this.table = table;
    }

    /**
     * Opens a new parameter call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site table
     */
    public static EditorParameterCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorParameterCallSites(
                new EditorDynamicCallSiteTable(resolver, EditorParameterCallSites.class.getName()));
    }

    boolean isClosed() {
        return table.isClosed();
    }

    int boundHandleCount() {
        return table.boundHandleCount();
    }

    @Override
    public void close() {
        table.close();
    }

    VerifiedFieldHandle extendedTypeHandle(final ParameterInterpolation.Method method) {
        return switch (method) {
            case LINEAR -> extendedTypeLinear();
            case ELLIPSE -> extendedTypeEllipse();
            case SNS_CURVE -> extendedTypeSnsCurve();
        };
    }

    VerifiedClassCheck extendedInterpolationClass() {
        return table.requireClassCheck("cubism.editor-model.extended-interpolation.class");
    }

    VerifiedClassCheck modelHandlerClass() {
        return table.requireClassCheck("cubism.editor-model.model-handler.class");
    }

    VerifiedClassCheck morphTargetSetClass() {
        return table.requireClassCheck("cubism.editor-model.morph-target-set.class");
    }

    VerifiedClassCheck morphTargetClass() {
        return table.requireClassCheck("cubism.editor-model.morph-target.class");
    }

    VerifiedClassCheck parameterControllableClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-controllable.class");
    }

    VerifiedClassCheck parameterGroupHandlerClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-group-handler.class");
    }

    VerifiedClassCheck parameterGroupClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-group.class");
    }

    VerifiedClassCheck parameterSetClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-set.class");
    }

    VerifiedClassCheck parameterSourceSetClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-source-set.class");
    }

    VerifiedClassCheck parameterSourceClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-source.class");
    }

    VerifiedClassCheck parameterClass() {
        return table.requireClassCheck("cubism.editor-model.parameter.class");
    }

    VerifiedConstructorCallSite newExtendedInterpolationCreate() {
        return table.requireConstructor("cubism.editor-model.extended-interpolation.create");
    }

    VerifiedConstructorCallSite newGroupUndoCreate() {
        return table.requireConstructor("cubism.editor-model.group-undo.create");
    }

    VerifiedConstructorCallSite newParameterGroupGuidCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-group-guid.create");
    }

    VerifiedConstructorCallSite newParameterGroupIdCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-group-id.create");
    }

    VerifiedConstructorCallSite newParameterGroupCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-group.create");
    }

    VerifiedConstructorCallSite newParameterIdCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-id.create");
    }

    VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-refresh-callback.create");
    }

    VerifiedConstructorCallSite newParameterSourceCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-source.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return table.requireConstructor("cubism.editor-model.simple-undo.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-extension.create");
    }

    VerifiedMethodCallSite formGuid() {
        return table.requireMethod("cubism.editor-history.semantic.form.guid");
    }

    VerifiedMethodCallSite keyOnParameterBinding() {
        return table.requireMethod("cubism.editor-history.semantic.key-on-parameter.binding");
    }

    VerifiedMethodCallSite keyOnParameterValue() {
        return table.requireMethod("cubism.editor-history.semantic.key-on-parameter.value");
    }

    VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    VerifiedMethodCallSite keyformOnGridAccessKey() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return table.requireMethod("cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return table.requireMethod("cubism.editor-model.app-controller.main-frame");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.keyforms");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return table.requireMethod("cubism.editor-model.art-path-form.positions");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return table.requireMethod("cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.art-path-source.keyforms");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite extendedInterpolationEnabled() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.enabled");
    }

    VerifiedMethodCallSite extendedInterpolationForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.forms");
    }

    VerifiedMethodCallSite extendedInterpolationGrid() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.grid");
    }

    VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.morph-forms");
    }

    VerifiedMethodCallSite extendedInterpolationMorphSet() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.morph-set");
    }

    VerifiedMethodCallSite extendedInterpolationOwner() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.owner");
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.setup-forms");
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.update-forms");
    }

    VerifiedMethodCallSite extendedMorphSetBake() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.bake");
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.contains-illegal");
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.enabled");
    }

    VerifiedMethodCallSite extendedMorphSetExtendedKeys() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.extended-keys");
    }

    VerifiedMethodCallSite extendedMorphSetNeedsSetup() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.needs-setup");
    }

    VerifiedMethodCallSite extendedMorphSetRemoveSetting() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.remove-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetSetting() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.set-setting");
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.setting");
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.illegal");
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.insert-count");
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.scale");
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.type");
    }

    VerifiedMethodCallSite formGuidValue() {
        return table.requireMethod("cubism.editor-model.form-guid.value");
    }

    VerifiedMethodCallSite guidValue() {
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return table.requireMethod("cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite keyformBindingExtendedScale() {
        return table.requireMethod("cubism.editor-model.keyform-binding.extended-scale");
    }

    VerifiedMethodCallSite keyformBindingExtendedType() {
        return table.requireMethod("cubism.editor-model.keyform-binding.extended-type");
    }

    VerifiedMethodCallSite keyformBindingIllegalExtended() {
        return table.requireMethod("cubism.editor-model.keyform-binding.illegal-extended");
    }

    VerifiedMethodCallSite keyformBindingInsertCount() {
        return table.requireMethod("cubism.editor-model.keyform-binding.insert-count");
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return table.requireMethod("cubism.editor-model.keyform-binding.keys");
    }

    VerifiedMethodCallSite keyformBindingLegacyType() {
        return table.requireMethod("cubism.editor-model.keyform-binding.legacy-type");
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-guid");
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-id");
    }

    VerifiedMethodCallSite keyformBindingSetExtendedScale() {
        return table.requireMethod("cubism.editor-model.keyform-binding.set-extended-scale");
    }

    VerifiedMethodCallSite keyformBindingSetExtendedType() {
        return table.requireMethod("cubism.editor-model.keyform-binding.set-extended-type");
    }

    VerifiedMethodCallSite keyformBindingSetInsertCount() {
        return table.requireMethod("cubism.editor-model.keyform-binding.set-insert-count");
    }

    VerifiedMethodCallSite keyformGridRowGuid() {
        return table.requireMethod("cubism.editor-model.keyform-grid-row.guid");
    }

    VerifiedMethodCallSite keyformGridAddKey() {
        return table.requireMethod("cubism.editor-model.keyform-grid.add-key");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return table.requireMethod("cubism.editor-model.keyform-grid.bindings");
    }

    VerifiedMethodCallSite keyformGridChangeParameter() {
        return table.requireMethod("cubism.editor-model.keyform-grid.change-parameter");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return table.requireMethod("cubism.editor-model.keyform-grid.contains-parameter");
    }

    VerifiedMethodCallSite keyformGridFindBinding() {
        return table.requireMethod("cubism.editor-model.keyform-grid.find-binding");
    }

    VerifiedMethodCallSite keyformGridKeyformsOnGrid() {
        return table.requireMethod("cubism.editor-model.keyform-grid.keyforms-on-grid");
    }

    VerifiedMethodCallSite keyformGridRearrangeKeys() {
        return table.requireMethod("cubism.editor-model.keyform-grid.rearrange-keys");
    }

    VerifiedMethodCallSite keyformGridRemoveAllKey() {
        return table.requireMethod("cubism.editor-model.keyform-grid.remove-all-key");
    }

    VerifiedMethodCallSite keyformGridRemoveKey() {
        return table.requireMethod("cubism.editor-model.keyform-grid.remove-key");
    }

    VerifiedMethodCallSite keyformGridReverseParameter() {
        return table.requireMethod("cubism.editor-model.keyform-grid.reverse-parameter");
    }

    VerifiedMethodCallSite keyformGridRows() {
        return table.requireMethod("cubism.editor-model.keyform-grid.rows");
    }

    VerifiedMethodCallSite keyformOnGridFormGuid() {
        return table.requireMethod("cubism.editor-model.keyform-on-grid.form-guid");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return table.requireMethod("cubism.editor-model.main-frame.parameter-palette");
    }

    VerifiedMethodCallSite modelHandlerMoveParameter() {
        return table.requireMethod("cubism.editor-model.model-handler.move-parameter");
    }

    VerifiedMethodCallSite modelHandlerRemoveParameter() {
        return table.requireMethod("cubism.editor-model.model-handler.remove-parameter");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return table.requireMethod("cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return table.requireMethod("cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.parameter-source-set");
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return table.requireMethod("cubism.editor-model.model-source.root-parameter-group");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return table.requireMethod("cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return table.requireMethod("cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return table.requireMethod("cubism.editor-model.morph-target-set.contains-parameter");
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return table.requireMethod("cubism.editor-model.morph-target-set.morph-targets");
    }

    VerifiedMethodCallSite morphTargetChangeParameter() {
        return table.requireMethod("cubism.editor-model.morph-target.change-parameter");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return table.requireMethod("cubism.editor-model.morph-target.key-value");
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.keyform-guid");
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.parameter-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite parameterControllableSourceExtendedMorphSet() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extended-morph-set");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterGroupHandlerAddGroupChild() {
        return table.requireMethod("cubism.editor-model.parameter-group-handler.add-group-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerAddParameterChild() {
        return table.requireMethod("cubism.editor-model.parameter-group-handler.add-parameter-child");
    }

    VerifiedMethodCallSite parameterGroupHandlerRemoveDescendant() {
        return table.requireMethod("cubism.editor-model.parameter-group-handler.remove-descendant");
    }

    VerifiedMethodCallSite parameterGroupAdd() {
        return table.requireMethod("cubism.editor-model.parameter-group.add");
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return table.requireMethod("cubism.editor-model.parameter-group.children");
    }

    VerifiedMethodCallSite parameterGroupDescription() {
        return table.requireMethod("cubism.editor-model.parameter-group.description");
    }

    VerifiedMethodCallSite parameterGroupHandler() {
        return table.requireMethod("cubism.editor-model.parameter-group.handler");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return table.requireMethod("cubism.editor-model.parameter-group.id");
    }

    VerifiedMethodCallSite parameterGroupName() {
        return table.requireMethod("cubism.editor-model.parameter-group.name");
    }

    VerifiedMethodCallSite parameterGroupParent() {
        return table.requireMethod("cubism.editor-model.parameter-group.parent");
    }

    VerifiedMethodCallSite parameterGroupRemove() {
        return table.requireMethod("cubism.editor-model.parameter-group.remove");
    }

    VerifiedMethodCallSite parameterGroupSetDescription() {
        return table.requireMethod("cubism.editor-model.parameter-group.set-description");
    }

    VerifiedMethodCallSite parameterGroupSetFolderOpened() {
        return table.requireMethod("cubism.editor-model.parameter-group.set-folder-opened");
    }

    VerifiedMethodCallSite parameterGroupSetName() {
        return table.requireMethod("cubism.editor-model.parameter-group.set-name");
    }

    VerifiedMethodCallSite parameterHelperMorphTargetEligible() {
        return table.requireMethod("cubism.editor-model.parameter-helper.morph-target-eligible");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return table.requireMethod("cubism.editor-model.parameter-operation.refresh");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return table.requireMethod("cubism.editor-model.parameter-palette-view.operation");
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return table.requireMethod("cubism.editor-model.parameter-palette.view");
    }

    VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.rebuild-keep-value");
    }

    VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.update-definition");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return table.requireMethod("cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterSourceSetGet() {
        return table.requireMethod("cubism.editor-model.parameter-source-set.get");
    }

    VerifiedMethodCallSite parameterSourceSetGetById() {
        return table.requireMethod("cubism.editor-model.parameter-source-set.get-by-id");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return table.requireMethod("cubism.editor-model.parameter-source.combined");
    }

    VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return table.requireMethod("cubism.editor-model.parameter-source.decimal-places");
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return table.requireMethod("cubism.editor-model.parameter-source.default");
    }

    VerifiedMethodCallSite parameterSourceDescription() {
        return table.requireMethod("cubism.editor-model.parameter-source.description");
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-source.guid");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return table.requireMethod("cubism.editor-model.parameter-source.maximum");
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return table.requireMethod("cubism.editor-model.parameter-source.minimum");
    }

    VerifiedMethodCallSite parameterSourceModelSource() {
        return table.requireMethod("cubism.editor-model.parameter-source.model-source");
    }

    VerifiedMethodCallSite parameterSourceMorphTarget() {
        return table.requireMethod("cubism.editor-model.parameter-source.morph-target");
    }

    VerifiedMethodCallSite parameterSourceName() {
        return table.requireMethod("cubism.editor-model.parameter-source.name");
    }

    VerifiedMethodCallSite parameterSourceParamType() {
        return table.requireMethod("cubism.editor-model.parameter-source.param-type");
    }

    VerifiedMethodCallSite parameterSourceParentGroup() {
        return table.requireMethod("cubism.editor-model.parameter-source.parent-group");
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return table.requireMethod("cubism.editor-model.parameter-source.repeat");
    }

    VerifiedMethodCallSite parameterSourceSetCombined() {
        return table.requireMethod("cubism.editor-model.parameter-source.set-combined");
    }

    VerifiedMethodCallSite parameterSourceSetDecimalPlaces() {
        return table.requireMethod("cubism.editor-model.parameter-source.set-decimal-places");
    }

    VerifiedMethodCallSite parameterSourceSetDescription() {
        return table.requireMethod("cubism.editor-model.parameter-source.set-description");
    }

    VerifiedMethodCallSite parameterSourceSetRepeat() {
        return table.requireMethod("cubism.editor-model.parameter-source.set-repeat");
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return table.requireMethod("cubism.editor-model.parameter-source.snap-epsilon");
    }

    VerifiedMethodCallSite parameterValidatorAllowRepeat() {
        return table.requireMethod("cubism.editor-model.parameter-validator.allow-repeat");
    }

    VerifiedMethodCallSite parameterValidatorDefaultChangeAffectsMorphTarget() {
        return table.requireMethod("cubism.editor-model.parameter-validator.default-change-affects-morph-target");
    }

    VerifiedMethodCallSite parameterValidatorKeysOutsideRange() {
        return table.requireMethod("cubism.editor-model.parameter-validator.keys-outside-range");
    }

    VerifiedMethodCallSite parameterValidatorRejectTypeChange() {
        return table.requireMethod("cubism.editor-model.parameter-validator.reject-type-change");
    }

    VerifiedMethodCallSite parameterValidatorSupportsType() {
        return table.requireMethod("cubism.editor-model.parameter-validator.supports-type");
    }

    VerifiedMethodCallSite parameterValidatorValidId() {
        return table.requireMethod("cubism.editor-model.parameter-validator.valid-id");
    }

    VerifiedMethodCallSite parameterSource() {
        return table.requireMethod("cubism.editor-model.parameter.source");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return table.requireMethod("cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return table.requireMethod("cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.rotation-source.keyforms");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return table.requireMethod("cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return table.requireMethod("cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite vectorX() {
        return table.requireMethod("cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return table.requireMethod("cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.positions");
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.warp-source.keyforms");
    }

    VerifiedMethodCallSite textureAtlasGroupUndoAdd() {
        return table.requireMethod("cubism.texture-atlas.group-undo.add");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return table.requireMethod("cubism.texture-atlas.undo.force-redo");
    }

    VerifiedFieldHandle extendedTypeEllipse() {
        return table.requireStaticField("cubism.editor-model.extended-type.ellipse");
    }

    VerifiedFieldHandle extendedTypeLinear() {
        return table.requireStaticField("cubism.editor-model.extended-type.linear");
    }

    VerifiedFieldHandle extendedTypeSnsCurve() {
        return table.requireStaticField("cubism.editor-model.extended-type.sns-curve");
    }

    VerifiedFieldHandle morphTargetUtilsInstance() {
        return table.requireStaticField("cubism.editor-model.morph-target-utils.instance");
    }

    VerifiedFieldHandle parameterHelperInstance() {
        return table.requireStaticField("cubism.editor-model.parameter-helper.instance");
    }

    VerifiedFieldHandle parameterSourceTypeMorphTarget() {
        return table.requireStaticField("cubism.editor-model.parameter-source.type-morph-target");
    }

    VerifiedFieldHandle parameterSourceTypeNormal() {
        return table.requireStaticField("cubism.editor-model.parameter-source.type-normal");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelHandlerCreateFreeIdDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-model.model-handler.create-free-id-default");
    }

    VerifiedMethodCallSite parameterOperationPropertyEditorStatic() {
        return table.requireStaticMethod("cubism.editor-model.parameter-operation.property-editor");
    }

    VerifiedMethodCallSite parameterOperationValidatorStatic() {
        return table.requireStaticMethod("cubism.editor-model.parameter-operation.validator");
    }

    VerifiedConstructorCallSite newVectorCreate() {
        return table.requireConstructor("cubism.editor-model.vector.create");
    }

    VerifiedFieldHandle morphAuthoringUtilsInstance() {
        return table.requireStaticField("cubism.editor-model.morph-authoring-utils.instance");
    }

    VerifiedMethodCallSite keyformBindingParameter() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-binding.parameter");
    }

    VerifiedMethodCallSite keyformGridFormsForGuid() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    VerifiedMethodCallSite aliasFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.alias-form.draw-order");
    }

    VerifiedMethodCallSite aliasFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.alias-form.multiply-color");
    }

    VerifiedMethodCallSite aliasFormOpacity() {
        return table.requireMethod("cubism.editor-model.alias-form.opacity");
    }

    VerifiedMethodCallSite aliasFormScreenColor() {
        return table.requireMethod("cubism.editor-model.alias-form.screen-color");
    }

    VerifiedMethodCallSite aliasFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.alias-form.set-draw-order");
    }

    VerifiedMethodCallSite aliasFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.alias-form.set-opacity");
    }

    VerifiedMethodCallSite aliasSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.alias-source.keyforms");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return table.requireMethod("cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointId() {
        return table.requireMethod("cubism.editor-model.art-path-point.id");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return table.requireMethod("cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return table.requireMethod("cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorRed() {
        return table.requireMethod("cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return table.requireMethod("cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return table.requireMethod("cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return table.requireMethod("cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.intensity");
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.set-intensity");
    }

    VerifiedMethodCallSite glueSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.glue-source.keyforms");
    }

    VerifiedMethodCallSite morphAuthoringUtilsCreateKey() {
        return table.requireMethod("cubism.editor-model.morph-authoring-utils.create-key");
    }

    VerifiedMethodCallSite morphConstraintsEntries() {
        return table.requireMethod("cubism.editor-model.morph-constraints.entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapClear() {
        return table.requireMethod("cubism.editor-model.morph-target-edit-base-map.clear");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapCurrentEntries() {
        return table.requireMethod("cubism.editor-model.morph-target-edit-base-map.current-entries");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetup() {
        return table.requireMethod("cubism.editor-model.morph-target-edit-base-map.setup");
    }

    VerifiedMethodCallSite morphTargetEditBaseMapSetupExe() {
        return table.requireMethod("cubism.editor-model.morph-target-edit-base-map.setup-exe");
    }

    VerifiedMethodCallSite morphTargetSetCanAddKey() {
        return table.requireMethod("cubism.editor-model.morph-target-set.can-add-key");
    }

    VerifiedMethodCallSite morphTargetSetConstraints() {
        return table.requireMethod("cubism.editor-model.morph-target-set.constraints");
    }

    VerifiedMethodCallSite morphTargetSetRemove() {
        return table.requireMethod("cubism.editor-model.morph-target-set.remove");
    }

    VerifiedMethodCallSite morphTargetEditBaseParameterMap() {
        return table.requireMethod("cubism.editor-model.morph-target.edit-base-parameter-map");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite partFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.draw-order");
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.part-form.multiply-color");
    }

    VerifiedMethodCallSite partFormOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.opacity");
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return table.requireMethod("cubism.editor-model.part-form.screen-color");
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.set-draw-order");
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.set-opacity");
    }

    VerifiedMethodCallSite partSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.part-source.keyforms");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.set-positions");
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
