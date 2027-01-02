package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;

/** Prebound call-site routing helper for {@link BlendShapeHostSupport}. */
final class BlendShapeCallSiteRouting {

    private BlendShapeCallSiteRouting() {}

    static VerifiedFieldHandle extendedTypeHandle(
            final GeneratedEditorParameterCallSites handles, final ParameterInterpolation.Method method) {
        return switch (method) {
            case LINEAR -> handles.extendedTypeLinear();
            case ELLIPSE -> handles.extendedTypeEllipse();
            case SNS_CURVE -> handles.extendedTypeSnsCurve();
        };
    }

    static Object call(
            final GeneratedEditorParameterCallSites handles,
            final String alias,
            final Object receiver,
            final Object... args) {
        return (switch (alias) {
                    case "cubism.editor-history.semantic.form.guid" -> handles.formGuid();
                    case "cubism.editor-history.semantic.key-on-parameter.binding" -> handles.keyOnParameterBinding();
                    case "cubism.editor-history.semantic.key-on-parameter.value" -> handles.keyOnParameterValue();
                    case "cubism.editor-history.semantic.keyform-access-key.coordinates" ->
                        handles.keyformAccessKeyCoordinates();
                    case "cubism.editor-history.semantic.keyform-binding.parameter" ->
                        handles.keyformBindingParameter();
                    case "cubism.editor-history.semantic.keyform-grid.forms-for-guid" ->
                        handles.keyformGridFormsForGuid();
                    case "cubism.editor-history.semantic.keyform-on-grid.access-key" ->
                        handles.keyformOnGridAccessKey();
                    case "cubism.editor-model.alias-form.draw-order" -> handles.aliasFormDrawOrder();
                    case "cubism.editor-model.alias-form.multiply-color" -> handles.aliasFormMultiplyColor();
                    case "cubism.editor-model.alias-form.opacity" -> handles.aliasFormOpacity();
                    case "cubism.editor-model.alias-form.screen-color" -> handles.aliasFormScreenColor();
                    case "cubism.editor-model.alias-form.set-draw-order" -> handles.aliasFormSetDrawOrder();
                    case "cubism.editor-model.alias-form.set-opacity" -> handles.aliasFormSetOpacity();
                    case "cubism.editor-model.alias-source.keyforms" -> handles.aliasSourceKeyforms();
                    case "cubism.editor-model.app-controller.complete-pack" -> handles.appControllerCompletePack();
                    case "cubism.editor-model.app-controller.current-document" ->
                        handles.appControllerCurrentDocument();
                    case "cubism.editor-model.app-controller.main-frame" -> handles.appControllerMainFrame();
                    case "cubism.editor-model.art-mesh-form.positions" -> handles.artMeshFormPositions();
                    case "cubism.editor-model.art-mesh-form.set-positions" -> handles.artMeshFormSetPositions();
                    case "cubism.editor-model.art-mesh-source.guid" -> handles.artMeshSourceGuid();
                    case "cubism.editor-model.art-mesh-source.keyforms" -> handles.artMeshSourceKeyforms();
                    case "cubism.editor-model.art-path-form.positions" -> handles.artPathFormPositions();
                    case "cubism.editor-model.art-path-point.color" -> handles.artPathPointColor();
                    case "cubism.editor-model.art-path-point.corner" -> handles.artPathPointCorner();
                    case "cubism.editor-model.art-path-point.curve-position" -> handles.artPathPointCurvePosition();
                    case "cubism.editor-model.art-path-point.id" -> handles.artPathPointId();
                    case "cubism.editor-model.art-path-point.opacity" -> handles.artPathPointOpacity();
                    case "cubism.editor-model.art-path-point.set-corner" -> handles.artPathPointSetCorner();
                    case "cubism.editor-model.art-path-point.set-opacity" -> handles.artPathPointSetOpacity();
                    case "cubism.editor-model.art-path-point.set-width" -> handles.artPathPointSetWidth();
                    case "cubism.editor-model.art-path-point.width" -> handles.artPathPointWidth();
                    case "cubism.editor-model.art-path-source.keyforms" -> handles.artPathSourceKeyforms();
                    case "cubism.editor-model.complete-pack.repaint-canvas" -> handles.completePackRepaintCanvas();
                    case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                        handles.completePackUpdateDeformerPalette();
                    case "cubism.editor-model.complete-pack.update-parameter" -> handles.completePackUpdateParameter();
                    case "cubism.editor-model.complete-pack.update-part-palette" ->
                        handles.completePackUpdatePartPalette();
                    case "cubism.editor-model.deformer-form.multiply-color" -> handles.deformerFormMultiplyColor();
                    case "cubism.editor-model.deformer-form.opacity" -> handles.deformerFormOpacity();
                    case "cubism.editor-model.deformer-form.screen-color" -> handles.deformerFormScreenColor();
                    case "cubism.editor-model.deformer-form.set-opacity" -> handles.deformerFormSetOpacity();
                    case "cubism.editor-model.drawable-form.draw-order" -> handles.drawableFormDrawOrder();
                    case "cubism.editor-model.drawable-form.multiply-color" -> handles.drawableFormMultiplyColor();
                    case "cubism.editor-model.drawable-form.opacity" -> handles.drawableFormOpacity();
                    case "cubism.editor-model.drawable-form.screen-color" -> handles.drawableFormScreenColor();
                    case "cubism.editor-model.drawable-form.set-draw-order" -> handles.drawableFormSetDrawOrder();
                    case "cubism.editor-model.drawable-form.set-opacity" -> handles.drawableFormSetOpacity();
                    case "cubism.editor-model.extended-interpolation.enabled" -> handles.extendedInterpolationEnabled();
                    case "cubism.editor-model.extended-interpolation.forms" -> handles.extendedInterpolationForms();
                    case "cubism.editor-model.extended-interpolation.grid" -> handles.extendedInterpolationGrid();
                    case "cubism.editor-model.extended-interpolation.morph-forms" ->
                        handles.extendedInterpolationMorphForms();
                    case "cubism.editor-model.extended-interpolation.morph-set" ->
                        handles.extendedInterpolationMorphSet();
                    case "cubism.editor-model.extended-interpolation.owner" -> handles.extendedInterpolationOwner();
                    case "cubism.editor-model.extended-interpolation.setup-forms" ->
                        handles.extendedInterpolationSetupForms();
                    case "cubism.editor-model.extended-interpolation.update-forms" ->
                        handles.extendedInterpolationUpdateForms();
                    case "cubism.editor-model.extended-morph-set.bake" -> handles.extendedMorphSetBake();
                    case "cubism.editor-model.extended-morph-set.contains-illegal" ->
                        handles.extendedMorphSetContainsIllegal();
                    case "cubism.editor-model.extended-morph-set.enabled" -> handles.extendedMorphSetEnabled();
                    case "cubism.editor-model.extended-morph-set.extended-keys" ->
                        handles.extendedMorphSetExtendedKeys();
                    case "cubism.editor-model.extended-morph-set.needs-setup" -> handles.extendedMorphSetNeedsSetup();
                    case "cubism.editor-model.extended-morph-set.remove-setting" ->
                        handles.extendedMorphSetRemoveSetting();
                    case "cubism.editor-model.extended-morph-set.set-setting" -> handles.extendedMorphSetSetSetting();
                    case "cubism.editor-model.extended-morph-set.setting" -> handles.extendedMorphSetSetting();
                    case "cubism.editor-model.extended-morph-setting.illegal" -> handles.extendedMorphSettingIllegal();
                    case "cubism.editor-model.extended-morph-setting.insert-count" ->
                        handles.extendedMorphSettingInsertCount();
                    case "cubism.editor-model.extended-morph-setting.scale" -> handles.extendedMorphSettingScale();
                    case "cubism.editor-model.extended-morph-setting.type" -> handles.extendedMorphSettingType();
                    case "cubism.editor-model.float-color.alpha" -> handles.floatColorAlpha();
                    case "cubism.editor-model.float-color.blue" -> handles.floatColorBlue();
                    case "cubism.editor-model.float-color.green" -> handles.floatColorGreen();
                    case "cubism.editor-model.float-color.red" -> handles.floatColorRed();
                    case "cubism.editor-model.float-color.set-alpha" -> handles.floatColorSetAlpha();
                    case "cubism.editor-model.float-color.set-blue" -> handles.floatColorSetBlue();
                    case "cubism.editor-model.float-color.set-green" -> handles.floatColorSetGreen();
                    case "cubism.editor-model.float-color.set-red" -> handles.floatColorSetRed();
                    case "cubism.editor-model.form-guid.value" -> handles.formGuidValue();
                    case "cubism.editor-model.glue-form.intensity" -> handles.glueFormIntensity();
                    case "cubism.editor-model.glue-form.set-intensity" -> handles.glueFormSetIntensity();
                    case "cubism.editor-model.glue-source.keyforms" -> handles.glueSourceKeyforms();
                    case "cubism.editor-model.guid.value" -> handles.guidValue();
                    case "cubism.editor-model.id.value" -> handles.idValue();
                    case "cubism.editor-model.keyform-binding.extended-scale" -> handles.keyformBindingExtendedScale();
                    case "cubism.editor-model.keyform-binding.extended-type" -> handles.keyformBindingExtendedType();
                    case "cubism.editor-model.keyform-binding.illegal-extended" ->
                        handles.keyformBindingIllegalExtended();
                    case "cubism.editor-model.keyform-binding.insert-count" -> handles.keyformBindingInsertCount();
                    case "cubism.editor-model.keyform-binding.keys" -> handles.keyformBindingKeys();
                    case "cubism.editor-model.keyform-binding.legacy-type" -> handles.keyformBindingLegacyType();
                    case "cubism.editor-model.keyform-binding.parameter-guid" -> handles.keyformBindingParameterGuid();
                    case "cubism.editor-model.keyform-binding.parameter-id" -> handles.keyformBindingParameterId();
                    case "cubism.editor-model.keyform-binding.set-extended-scale" ->
                        handles.keyformBindingSetExtendedScale();
                    case "cubism.editor-model.keyform-binding.set-extended-type" ->
                        handles.keyformBindingSetExtendedType();
                    case "cubism.editor-model.keyform-binding.set-insert-count" ->
                        handles.keyformBindingSetInsertCount();
                    case "cubism.editor-model.keyform-grid-row.guid" -> handles.keyformGridRowGuid();
                    case "cubism.editor-model.keyform-grid.add-key" -> handles.keyformGridAddKey();
                    case "cubism.editor-model.keyform-grid.bindings" -> handles.keyformGridBindings();
                    case "cubism.editor-model.keyform-grid.change-parameter" -> handles.keyformGridChangeParameter();
                    case "cubism.editor-model.keyform-grid.contains-parameter" ->
                        handles.keyformGridContainsParameter();
                    case "cubism.editor-model.keyform-grid.find-binding" -> handles.keyformGridFindBinding();
                    case "cubism.editor-model.keyform-grid.keyforms-on-grid" -> handles.keyformGridKeyformsOnGrid();
                    case "cubism.editor-model.keyform-grid.rearrange-keys" -> handles.keyformGridRearrangeKeys();
                    case "cubism.editor-model.keyform-grid.remove-all-key" -> handles.keyformGridRemoveAllKey();
                    case "cubism.editor-model.keyform-grid.remove-key" -> handles.keyformGridRemoveKey();
                    case "cubism.editor-model.keyform-grid.reverse-parameter" -> handles.keyformGridReverseParameter();
                    case "cubism.editor-model.keyform-grid.rows" -> handles.keyformGridRows();
                    case "cubism.editor-model.keyform-on-grid.form-guid" -> handles.keyformOnGridFormGuid();
                    case "cubism.editor-model.main-frame.parameter-palette" -> handles.mainFrameParameterPalette();
                    case "cubism.editor-model.model-handler.move-parameter" -> handles.modelHandlerMoveParameter();
                    case "cubism.editor-model.model-handler.remove-parameter" -> handles.modelHandlerRemoveParameter();
                    case "cubism.editor-model.model-source.all-objects" -> handles.modelSourceAllObjects();
                    case "cubism.editor-model.model-source.handler" -> handles.modelSourceHandler();
                    case "cubism.editor-model.model-source.parameter-source-set" ->
                        handles.modelSourceParameterSourceSet();
                    case "cubism.editor-model.model-source.root-parameter-group" ->
                        handles.modelSourceRootParameterGroup();
                    case "cubism.editor-model.model-source.update-instances" -> handles.modelSourceUpdateInstances();
                    case "cubism.editor-model.model.parameter-set" -> handles.modelParameterSet();
                    case "cubism.editor-model.modeling-document.model-source" -> handles.modelingDocumentModelSource();
                    case "cubism.editor-model.morph-authoring-utils.create-key" ->
                        handles.morphAuthoringUtilsCreateKey();
                    case "cubism.editor-model.morph-constraints.entries" -> handles.morphConstraintsEntries();
                    case "cubism.editor-model.morph-target-edit-base-map.clear" ->
                        handles.morphTargetEditBaseMapClear();
                    case "cubism.editor-model.morph-target-edit-base-map.current-entries" ->
                        handles.morphTargetEditBaseMapCurrentEntries();
                    case "cubism.editor-model.morph-target-edit-base-map.setup" ->
                        handles.morphTargetEditBaseMapSetup();
                    case "cubism.editor-model.morph-target-edit-base-map.setup-exe" ->
                        handles.morphTargetEditBaseMapSetupExe();
                    case "cubism.editor-model.morph-target-set.can-add-key" -> handles.morphTargetSetCanAddKey();
                    case "cubism.editor-model.morph-target-set.constraints" -> handles.morphTargetSetConstraints();
                    case "cubism.editor-model.morph-target-set.contains-parameter" ->
                        handles.morphTargetSetContainsParameter();
                    case "cubism.editor-model.morph-target-set.morph-targets" -> handles.morphTargetSetMorphTargets();
                    case "cubism.editor-model.morph-target-set.remove" -> handles.morphTargetSetRemove();
                    case "cubism.editor-model.morph-target.change-parameter" -> handles.morphTargetChangeParameter();
                    case "cubism.editor-model.morph-target.key-value" -> handles.morphTargetKeyValue();
                    case "cubism.editor-model.morph-target.keyform-guid" -> handles.morphTargetKeyformGuid();
                    case "cubism.editor-model.morph-target.parameter-guid" -> handles.morphTargetParameterGuid();
                    case "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit" ->
                        handles.parameterControllableHandlerCreateUndoForAllEdit();
                    case "cubism.editor-model.parameter-controllable-source.extended-morph-set" ->
                        handles.parameterControllableSourceExtendedMorphSet();
                    case "cubism.editor-model.parameter-controllable-source.extensions" ->
                        handles.parameterControllableSourceExtensions();
                    case "cubism.editor-model.parameter-controllable-source.guid" ->
                        handles.parameterControllableSourceGuid();
                    case "cubism.editor-model.parameter-controllable-source.handler" ->
                        handles.parameterControllableSourceHandler();
                    case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                        handles.parameterControllableSourceLockedInHierarchy();
                    case "cubism.editor-model.parameter-controllable.keyform-grid" ->
                        handles.parameterControllableKeyformGrid();
                    case "cubism.editor-model.parameter-controllable.morph-target-set" ->
                        handles.parameterControllableMorphTargetSet();
                    case "cubism.editor-model.parameter-group-handler.add-group-child" ->
                        handles.parameterGroupHandlerAddGroupChild();
                    case "cubism.editor-model.parameter-group-handler.add-parameter-child" ->
                        handles.parameterGroupHandlerAddParameterChild();
                    case "cubism.editor-model.parameter-group-handler.remove-descendant" ->
                        handles.parameterGroupHandlerRemoveDescendant();
                    case "cubism.editor-model.parameter-group.add" -> handles.parameterGroupAdd();
                    case "cubism.editor-model.parameter-group.children" -> handles.parameterGroupChildren();
                    case "cubism.editor-model.parameter-group.description" -> handles.parameterGroupDescription();
                    case "cubism.editor-model.parameter-group.handler" -> handles.parameterGroupHandler();
                    case "cubism.editor-model.parameter-group.id" -> handles.parameterGroupId();
                    case "cubism.editor-model.parameter-group.name" -> handles.parameterGroupName();
                    case "cubism.editor-model.parameter-group.parent" -> handles.parameterGroupParent();
                    case "cubism.editor-model.parameter-group.remove" -> handles.parameterGroupRemove();
                    case "cubism.editor-model.parameter-group.set-description" ->
                        handles.parameterGroupSetDescription();
                    case "cubism.editor-model.parameter-group.set-folder-opened" ->
                        handles.parameterGroupSetFolderOpened();
                    case "cubism.editor-model.parameter-group.set-name" -> handles.parameterGroupSetName();
                    case "cubism.editor-model.parameter-helper.morph-target-eligible" ->
                        handles.parameterHelperMorphTargetEligible();
                    case "cubism.editor-model.parameter-operation.refresh" -> handles.parameterOperationRefresh();
                    case "cubism.editor-model.parameter-palette-view.operation" ->
                        handles.parameterPaletteViewOperation();
                    case "cubism.editor-model.parameter-palette.view" -> handles.parameterPaletteView();
                    case "cubism.editor-model.parameter-property-editor.rebuild-keep-value" ->
                        handles.parameterPropertyEditorRebuildKeepValue();
                    case "cubism.editor-model.parameter-property-editor.update-definition" ->
                        handles.parameterPropertyEditorUpdateDefinition();
                    case "cubism.editor-model.parameter-set.parameters" -> handles.parameterSetParameters();
                    case "cubism.editor-model.parameter-source-set.get" -> handles.parameterSourceSetGet();
                    case "cubism.editor-model.parameter-source-set.get-by-id" -> handles.parameterSourceSetGetById();
                    case "cubism.editor-model.parameter-source.combined" -> handles.parameterSourceCombined();
                    case "cubism.editor-model.parameter-source.decimal-places" ->
                        handles.parameterSourceDecimalPlaces();
                    case "cubism.editor-model.parameter-source.default" -> handles.parameterSourceDefault();
                    case "cubism.editor-model.parameter-source.description" -> handles.parameterSourceDescription();
                    case "cubism.editor-model.parameter-source.guid" -> handles.parameterSourceGuid();
                    case "cubism.editor-model.parameter-source.id" -> handles.parameterSourceId();
                    case "cubism.editor-model.parameter-source.maximum" -> handles.parameterSourceMaximum();
                    case "cubism.editor-model.parameter-source.minimum" -> handles.parameterSourceMinimum();
                    case "cubism.editor-model.parameter-source.model-source" -> handles.parameterSourceModelSource();
                    case "cubism.editor-model.parameter-source.morph-target" -> handles.parameterSourceMorphTarget();
                    case "cubism.editor-model.parameter-source.name" -> handles.parameterSourceName();
                    case "cubism.editor-model.parameter-source.param-type" -> handles.parameterSourceParamType();
                    case "cubism.editor-model.parameter-source.parent-group" -> handles.parameterSourceParentGroup();
                    case "cubism.editor-model.parameter-source.repeat" -> handles.parameterSourceRepeat();
                    case "cubism.editor-model.parameter-source.set-combined" -> handles.parameterSourceSetCombined();
                    case "cubism.editor-model.parameter-source.set-decimal-places" ->
                        handles.parameterSourceSetDecimalPlaces();
                    case "cubism.editor-model.parameter-source.set-description" ->
                        handles.parameterSourceSetDescription();
                    case "cubism.editor-model.parameter-source.set-repeat" -> handles.parameterSourceSetRepeat();
                    case "cubism.editor-model.parameter-source.snap-epsilon" -> handles.parameterSourceSnapEpsilon();
                    case "cubism.editor-model.parameter-validator.allow-repeat" ->
                        handles.parameterValidatorAllowRepeat();
                    case "cubism.editor-model.parameter-validator.keys-outside-range" ->
                        handles.parameterValidatorKeysOutsideRange();
                    case "cubism.editor-model.parameter-validator.reject-type-change" ->
                        handles.parameterValidatorRejectTypeChange();
                    case "cubism.editor-model.parameter-validator.supports-type" ->
                        handles.parameterValidatorSupportsType();
                    case "cubism.editor-model.parameter-validator.valid-id" -> handles.parameterValidatorValidId();
                    case "cubism.editor-model.parameter.source" -> handles.parameterSource();
                    case "cubism.editor-model.part-form.draw-order" -> handles.partFormDrawOrder();
                    case "cubism.editor-model.part-form.multiply-color" -> handles.partFormMultiplyColor();
                    case "cubism.editor-model.part-form.opacity" -> handles.partFormOpacity();
                    case "cubism.editor-model.part-form.screen-color" -> handles.partFormScreenColor();
                    case "cubism.editor-model.part-form.set-draw-order" -> handles.partFormSetDrawOrder();
                    case "cubism.editor-model.part-form.set-opacity" -> handles.partFormSetOpacity();
                    case "cubism.editor-model.part-source.keyforms" -> handles.partSourceKeyforms();
                    case "cubism.editor-model.rotation-form.angle" -> handles.rotationFormAngle();
                    case "cubism.editor-model.rotation-form.origin-x" -> handles.rotationFormOriginX();
                    case "cubism.editor-model.rotation-form.origin-y" -> handles.rotationFormOriginY();
                    case "cubism.editor-model.rotation-form.reflect-x" -> handles.rotationFormReflectX();
                    case "cubism.editor-model.rotation-form.reflect-y" -> handles.rotationFormReflectY();
                    case "cubism.editor-model.rotation-form.scale" -> handles.rotationFormScale();
                    case "cubism.editor-model.rotation-form.set-angle" -> handles.rotationFormSetAngle();
                    case "cubism.editor-model.rotation-form.set-origin-x" -> handles.rotationFormSetOriginX();
                    case "cubism.editor-model.rotation-form.set-origin-y" -> handles.rotationFormSetOriginY();
                    case "cubism.editor-model.rotation-form.set-reflect-x" -> handles.rotationFormSetReflectX();
                    case "cubism.editor-model.rotation-form.set-reflect-y" -> handles.rotationFormSetReflectY();
                    case "cubism.editor-model.rotation-form.set-scale" -> handles.rotationFormSetScale();
                    case "cubism.editor-model.rotation-source.keyforms" -> handles.rotationSourceKeyforms();
                    case "cubism.editor-model.spline-curve-point.point" -> handles.splineCurvePointPoint();
                    case "cubism.editor-model.spline-curve-point.set-point" -> handles.splineCurvePointSetPoint();
                    case "cubism.editor-model.undo.add" -> handles.undoAdd();
                    case "cubism.editor-model.undo.add-listener" -> handles.undoAddListener();
                    case "cubism.editor-model.undo.execute-undo" -> handles.undoExecuteUndo();
                    case "cubism.editor-model.vector.x" -> handles.vectorX();
                    case "cubism.editor-model.vector.y" -> handles.vectorY();
                    case "cubism.editor-model.warp-form.positions" -> handles.warpFormPositions();
                    case "cubism.editor-model.warp-form.set-positions" -> handles.warpFormSetPositions();
                    case "cubism.editor-model.warp-source.keyforms" -> handles.warpSourceKeyforms();
                    case "cubism.texture-atlas.group-undo.add" -> handles.textureAtlasGroupUndoAdd();
                    case "cubism.texture-atlas.undo.force-redo" -> handles.textureAtlasUndoForceRedo();
                    default -> throw new IllegalArgumentException("Unknown parameter method alias: " + alias);
                })
                .invoke(receiver, args);
    }
}
