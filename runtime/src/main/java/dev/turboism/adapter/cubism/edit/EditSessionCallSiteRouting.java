package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;

/** Prebound call-site routing for {@link VerifiedEditorEditSessionHost}. */
final class EditSessionCallSiteRouting {
    private static final EditorCallSiteScope<GeneratedEditSessionCallSites> CALL_SITE_SCOPE = new EditorCallSiteScope<>(
            GeneratedEditSessionCallSites::bind,
            GeneratedEditSessionCallSites::isClosed,
            GeneratedEditSessionCallSites::close);

    private EditSessionCallSiteRouting() {}

    static Object invoke(
            final VerifiedMemberResolver resolver, final String alias, final Object target, final Object... arguments) {
        return switch (alias) {
            case "cubism.editor-history.document.undo-manager" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::documentUndoManager, target, arguments);
            case "cubism.editor-history.manager.move-to" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::managerMoveTo, target, arguments);
            case "cubism.editor-history.manager.revert" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::managerRevert, target, arguments);
            case "cubism.editor-model.app-controller.complete-pack" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::appControllerCompletePack, target, arguments);
            case "cubism.editor-model.app-controller.main-frame" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::appControllerMainFrame, target, arguments);
            case "cubism.editor-model.app-controller.update-manager" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::appControllerUpdateManager, target, arguments);
            case "cubism.editor-model.art-mesh-source.alpha-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceAlphaComposition, target, arguments);
            case "cubism.editor-model.art-mesh-source.clip-guid-list" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceClipGuidList, target, arguments);
            case "cubism.editor-model.art-mesh-source.color-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceColorComposition, target, arguments);
            case "cubism.editor-model.art-mesh-source.culling" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artMeshSourceCulling, target, arguments);
            case "cubism.editor-model.art-mesh-source.guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artMeshSourceGuid, target, arguments);
            case "cubism.editor-model.art-mesh-source.inverted-mask" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceInvertedMask, target, arguments);
            case "cubism.editor-model.art-mesh-source.positions" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourcePositions, target, arguments);
            case "cubism.editor-model.art-mesh-source.set-alpha-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceSetAlphaComposition, target, arguments);
            case "cubism.editor-model.art-mesh-source.set-color-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceSetColorComposition, target, arguments);
            case "cubism.editor-model.art-mesh-source.set-culling" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceSetCulling, target, arguments);
            case "cubism.editor-model.art-mesh-source.set-invert-clipping-mask" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artMeshSourceSetInvertClippingMask, target, arguments);
            case "cubism.editor-model.art-mesh.current-keyform" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artMeshCurrentKeyform, target, arguments);
            case "cubism.editor-model.art-mesh.source" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artMeshSource, target, arguments);
            case "cubism.editor-model.art-path-form.positions" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artPathFormPositions, target, arguments);
            case "cubism.editor-model.art-path-source.brush-guid" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artPathSourceBrushGuid, target, arguments);
            case "cubism.editor-model.art-path-source.color-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artPathSourceColorComposition, target, arguments);
            case "cubism.editor-model.art-path-source.default-key-form" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artPathSourceDefaultKeyForm, target, arguments);
            case "cubism.editor-model.art-path-source.div-num" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artPathSourceDivNum, target, arguments);
            case "cubism.editor-model.art-path-source.line-algorithm" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artPathSourceLineAlgorithm, target, arguments);
            case "cubism.editor-model.art-path-source.line-alignment" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::artPathSourceLineAlignment, target, arguments);
            case "cubism.editor-model.art-path-source.user-data" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artPathSourceUserData, target, arguments);
            case "cubism.editor-model.art-path.current-keyform" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::artPathCurrentKeyform, target, arguments);
            case "cubism.editor-model.c-array-list.add" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::cArrayListAdd, target, arguments);
            case "cubism.editor-model.complete-pack.repaint-canvas" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::completePackRepaintCanvas, target, arguments);
            case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::completePackUpdateDeformerPalette, target, arguments);
            case "cubism.editor-model.complete-pack.update-parameter" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::completePackUpdateParameter, target, arguments);
            case "cubism.editor-model.complete-pack.update-part-palette" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::completePackUpdatePartPalette, target, arguments);
            case "cubism.editor-model.deformer-form.multiply-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::deformerFormMultiplyColor, target, arguments);
            case "cubism.editor-model.deformer-form.opacity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::deformerFormOpacity, target, arguments);
            case "cubism.editor-model.deformer-form.screen-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::deformerFormScreenColor, target, arguments);
            case "cubism.editor-model.deformer-form.set-opacity" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::deformerFormSetOpacity, target, arguments);
            case "cubism.editor-model.deformer-source.guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::deformerSourceGuid, target, arguments);
            case "cubism.editor-model.deformer-source.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::deformerSourceSetId, target, arguments);
            case "cubism.editor-model.deformer.current-keyform" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::deformerCurrentKeyform, target, arguments);
            case "cubism.editor-model.deformer.source" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::deformerSource, target, arguments);
            case "cubism.editor-model.drawable-form.draw-order" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::drawableFormDrawOrder, target, arguments);
            case "cubism.editor-model.drawable-form.multiply-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::drawableFormMultiplyColor, target, arguments);
            case "cubism.editor-model.drawable-form.opacity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::drawableFormOpacity, target, arguments);
            case "cubism.editor-model.drawable-form.screen-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::drawableFormScreenColor, target, arguments);
            case "cubism.editor-model.drawable-form.set-draw-order" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::drawableFormSetDrawOrder, target, arguments);
            case "cubism.editor-model.drawable-form.set-opacity" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::drawableFormSetOpacity, target, arguments);
            case "cubism.editor-model.drawable-source.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::drawableSourceSetId, target, arguments);
            case "cubism.editor-model.edit-mode.begin" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeBegin, target, arguments);
            case "cubism.editor-model.edit-mode.current-undo" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeCurrentUndo, target, arguments);
            case "cubism.editor-model.edit-mode.end" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeEnd, target, arguments);
            case "cubism.editor-model.float-color.alpha" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorAlpha, target, arguments);
            case "cubism.editor-model.float-color.blue" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorBlue, target, arguments);
            case "cubism.editor-model.float-color.green" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorGreen, target, arguments);
            case "cubism.editor-model.float-color.hex-rgb" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorHexRgb, target, arguments);
            case "cubism.editor-model.float-color.red" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorRed, target, arguments);
            case "cubism.editor-model.float-color.set-alpha" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorSetAlpha, target, arguments);
            case "cubism.editor-model.float-color.set-blue" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorSetBlue, target, arguments);
            case "cubism.editor-model.float-color.set-green" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorSetGreen, target, arguments);
            case "cubism.editor-model.float-color.set-red" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::floatColorSetRed, target, arguments);
            case "cubism.editor-model.form.set-guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::formSetGuid, target, arguments);
            case "cubism.editor-model.glue-form.intensity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::glueFormIntensity, target, arguments);
            case "cubism.editor-model.glue-form.set-intensity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::glueFormSetIntensity, target, arguments);
            case "cubism.editor-model.glue-source.local-name" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::glueSourceLocalName, target, arguments);
            case "cubism.editor-model.glue-source.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::glueSourceSetId, target, arguments);
            case "cubism.editor-model.glue-source.set-local-name" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::glueSourceSetLocalName, target, arguments);
            case "cubism.editor-model.glue.current-keyform" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::glueCurrentKeyform, target, arguments);
            case "cubism.editor-model.guid.value" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::guidValue, target, arguments);
            case "cubism.editor-model.id-list.add-all" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::idListAddAll, target, arguments);
            case "cubism.editor-model.id-list.clear" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::idListClear, target, arguments);
            case "cubism.editor-model.id-map.contains" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::idMapContains, target, arguments);
            case "cubism.editor-model.id.value" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::idValue, target, arguments);
            case "cubism.editor-model.keyform-binding.keys" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::keyformBindingKeys, target, arguments);
            case "cubism.editor-model.keyform-binding.parameter-guid" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformBindingParameterGuid, target, arguments);
            case "cubism.editor-model.keyform-binding.parameter-id" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformBindingParameterId, target, arguments);
            case "cubism.editor-model.keyform-grid-source.import-cubism21" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformGridSourceImportCubism21, target, arguments);
            case "cubism.editor-model.keyform-grid-source.set-initial-keyform" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformGridSourceSetInitialKeyform, target, arguments);
            case "cubism.editor-model.keyform-grid.add-key" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::keyformGridAddKey, target, arguments);
            case "cubism.editor-model.keyform-grid.bindings" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::keyformGridBindings, target, arguments);
            case "cubism.editor-model.keyform-grid.find-binding" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformGridFindBinding, target, arguments);
            case "cubism.editor-model.keyform-grid.rearrange-keys" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformGridRearrangeKeys, target, arguments);
            case "cubism.editor-model.keyform-grid.remove-all-key" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::keyformGridRemoveAllKey, target, arguments);
            case "cubism.editor-model.keyform-grid.remove-key" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::keyformGridRemoveKey, target, arguments);
            case "cubism.editor-model.label-color.color" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::labelColorColor, target, arguments);
            case "cubism.editor-model.label-color.customized-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::labelColorCustomizedColor, target, arguments);
            case "cubism.editor-model.label-color.label-type" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::labelColorLabelType, target, arguments);
            case "cubism.editor-model.label-color.set-color" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::labelColorSetColor, target, arguments);
            case "cubism.editor-model.label-color.set-label-type" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::labelColorSetLabelType, target, arguments);
            case "cubism.editor-model.main-frame.jframe" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::mainFrameJframe, target, arguments);
            case "cubism.editor-model.main-frame.main-window" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::mainFrameMainWindow, target, arguments);
            case "cubism.editor-model.main-frame.parameter-palette" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::mainFrameParameterPalette, target, arguments);
            case "cubism.editor-model.model-handler.add-source-undo" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelHandlerAddSourceUndo, target, arguments);
            case "cubism.editor-model.model-handler.id-map" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelHandlerIdMap, target, arguments);
            case "cubism.editor-model.model-handler.move-parameter" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelHandlerMoveParameter, target, arguments);
            case "cubism.editor-model.model-handler.remove-objects" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelHandlerRemoveObjects, target, arguments);
            case "cubism.editor-model.model-handler.remove-parameter" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelHandlerRemoveParameter, target, arguments);
            case "cubism.editor-model.model-source.all-art-meshes" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelSourceAllArtMeshes, target, arguments);
            case "cubism.editor-model.model-source.all-deformers" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelSourceAllDeformers, target, arguments);
            case "cubism.editor-model.model-source.all-glues" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceAllGlues, target, arguments);
            case "cubism.editor-model.model-source.all-objects" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceAllObjects, target, arguments);
            case "cubism.editor-model.model-source.handler" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceHandler, target, arguments);
            case "cubism.editor-model.model-source.parts" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceParts, target, arguments);
            case "cubism.editor-model.model-source.root-parameter-group" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelSourceRootParameterGroup, target, arguments);
            case "cubism.editor-model.model-source.root-part" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceRootPart, target, arguments);
            case "cubism.editor-model.model-source.update-instances" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelSourceUpdateInstances, target, arguments);
            case "cubism.editor-model.model.all-art-meshes" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelAllArtMeshes, target, arguments);
            case "cubism.editor-model.model.all-deformers" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelAllDeformers, target, arguments);
            case "cubism.editor-model.model.get-object" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelGetObject, target, arguments);
            case "cubism.editor-model.model.parameter-set" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelParameterSet, target, arguments);
            case "cubism.editor-model.model.parts" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelParts, target, arguments);
            case "cubism.editor-model.modeling-document.edit-mode" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelingDocumentEditMode, target, arguments);
            case "cubism.editor-model.modeling-document.mark-dirty" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::modelingDocumentMarkDirty, target, arguments);
            case "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableHandlerChangeTargetDeformerGuid,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableHandlerCreateUndoForAllEdit,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.extensions" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceExtensions,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.guid" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterControllableSourceGuid, target, arguments);
            case "cubism.editor-model.parameter-controllable-source.handler" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterControllableSourceHandler, target, arguments);
            case "cubism.editor-model.parameter-controllable-source.id" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterControllableSourceId, target, arguments);
            case "cubism.editor-model.parameter-controllable-source.label-color" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceLabelColor,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.local-name" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceLocalName,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.name-or-id-string" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceNameOrIdString,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.set-keyform-grid-source" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceSetKeyformGridSource,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.set-local-name" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceSetLocalName,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceSetTargetDeformerGuid,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.target-deformer-id" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceTargetDeformerId,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable-source.target-deformer-source" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableSourceTargetDeformerSource,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable.interpolated-form" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterControllableInterpolatedForm,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-controllable.keyform-grid" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterControllableKeyformGrid, target, arguments);
            case "cubism.editor-model.parameter-group-handler.add-group-child" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterGroupHandlerAddGroupChild, target, arguments);
            case "cubism.editor-model.parameter-group-handler.add-parameter-child" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterGroupHandlerAddParameterChild,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-group-handler.remove-descendant" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterGroupHandlerRemoveDescendant,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-group.children" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterGroupChildren, target, arguments);
            case "cubism.editor-model.parameter-group.guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupGuid, target, arguments);
            case "cubism.editor-model.parameter-group.handler" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupHandler, target, arguments);
            case "cubism.editor-model.parameter-group.id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupId, target, arguments);
            case "cubism.editor-model.parameter-group.label-color" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterGroupLabelColor, target, arguments);
            case "cubism.editor-model.parameter-group.name" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupName, target, arguments);
            case "cubism.editor-model.parameter-group.parent" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupParent, target, arguments);
            case "cubism.editor-model.parameter-group.remove" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupRemove, target, arguments);
            case "cubism.editor-model.parameter-group.set-folder-opened" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterGroupSetFolderOpened, target, arguments);
            case "cubism.editor-model.parameter-group.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupSetId, target, arguments);
            case "cubism.editor-model.parameter-group.set-name" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterGroupSetName, target, arguments);
            case "cubism.editor-model.parameter-operation.set-value" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterOperationSetValue, target, arguments);
            case "cubism.editor-model.parameter-palette-view.operation" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterPaletteViewOperation, target, arguments);
            case "cubism.editor-model.parameter-palette.view" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterPaletteView, target, arguments);
            case "cubism.editor-model.parameter-set.parameters" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSetParameters, target, arguments);
            case "cubism.editor-model.parameter-source.default" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceDefault, target, arguments);
            case "cubism.editor-model.parameter-source.guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSourceGuid, target, arguments);
            case "cubism.editor-model.parameter-source.id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSourceId, target, arguments);
            case "cubism.editor-model.parameter-source.maximum" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceMaximum, target, arguments);
            case "cubism.editor-model.parameter-source.minimum" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceMinimum, target, arguments);
            case "cubism.editor-model.parameter-source.morph-target" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceMorphTarget, target, arguments);
            case "cubism.editor-model.parameter-source.name" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSourceName, target, arguments);
            case "cubism.editor-model.parameter-source.repeat" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSourceRepeat, target, arguments);
            case "cubism.editor-model.parameter-source.set-default" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceSetDefault, target, arguments);
            case "cubism.editor-model.parameter-source.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSourceSetId, target, arguments);
            case "cubism.editor-model.parameter-source.set-maximum" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceSetMaximum, target, arguments);
            case "cubism.editor-model.parameter-source.set-minimum" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceSetMinimum, target, arguments);
            case "cubism.editor-model.parameter-source.set-name" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceSetName, target, arguments);
            case "cubism.editor-model.parameter-source.set-repeat" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterSourceSetRepeat, target, arguments);
            case "cubism.editor-model.parameter-validator.allow-repeat" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterValidatorAllowRepeat, target, arguments);
            case "cubism.editor-model.parameter-validator.default-change-affects-morph-target" ->
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedEditSessionCallSites::parameterValidatorDefaultChangeAffectsMorphTarget,
                        target,
                        arguments);
            case "cubism.editor-model.parameter-validator.keys-outside-range" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterValidatorKeysOutsideRange, target, arguments);
            case "cubism.editor-model.parameter-validator.valid-id" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::parameterValidatorValidId, target, arguments);
            case "cubism.editor-model.parameter.source" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterSource, target, arguments);
            case "cubism.editor-model.parameter.value" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::parameterValue, target, arguments);
            case "cubism.editor-model.part-form.draw-order" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partFormDrawOrder, target, arguments);
            case "cubism.editor-model.part-form.multiply-color" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partFormMultiplyColor, target, arguments);
            case "cubism.editor-model.part-form.opacity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partFormOpacity, target, arguments);
            case "cubism.editor-model.part-form.screen-color" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partFormScreenColor, target, arguments);
            case "cubism.editor-model.part-form.set-opacity" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partFormSetOpacity, target, arguments);
            case "cubism.editor-model.part-handler.add-part-child" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partHandlerAddPartChild, target, arguments);
            case "cubism.editor-model.part-id.value" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partIdValue, target, arguments);
            case "cubism.editor-model.part-source.alpha-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceAlphaComposition, target, arguments);
            case "cubism.editor-model.part-source.children" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceChildren, target, arguments);
            case "cubism.editor-model.part-source.clip-guid-list" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceClipGuidList, target, arguments);
            case "cubism.editor-model.part-source.color-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceColorComposition, target, arguments);
            case "cubism.editor-model.part-source.enable-draw-order-group" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceEnableDrawOrderGroup, target, arguments);
            case "cubism.editor-model.part-source.handler" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceHandler, target, arguments);
            case "cubism.editor-model.part-source.id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceId, target, arguments);
            case "cubism.editor-model.part-source.invert-clipping-mask" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceInvertClippingMask, target, arguments);
            case "cubism.editor-model.part-source.keyforms" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceKeyforms, target, arguments);
            case "cubism.editor-model.part-source.parent" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceParent, target, arguments);
            case "cubism.editor-model.part-source.set-alpha-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetAlphaComposition, target, arguments);
            case "cubism.editor-model.part-source.set-color-composition" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetColorComposition, target, arguments);
            case "cubism.editor-model.part-source.set-default-order" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetDefaultOrder, target, arguments);
            case "cubism.editor-model.part-source.set-enable-draw-order-group" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetEnableDrawOrderGroup, target, arguments);
            case "cubism.editor-model.part-source.set-guid" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceSetGuid, target, arguments);
            case "cubism.editor-model.part-source.set-id" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceSetId, target, arguments);
            case "cubism.editor-model.part-source.set-invert-clipping-mask" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetInvertClippingMask, target, arguments);
            case "cubism.editor-model.part-source.set-local-name" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetLocalName, target, arguments);
            case "cubism.editor-model.part-source.set-sketch" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceSetSketch, target, arguments);
            case "cubism.editor-model.part-source.set-use-offscreen" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceSetUseOffscreen, target, arguments);
            case "cubism.editor-model.part-source.sketch" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSourceSketch, target, arguments);
            case "cubism.editor-model.part-source.use-offscreen" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::partSourceUseOffscreen, target, arguments);
            case "cubism.editor-model.part.current-keyform" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partCurrentKeyform, target, arguments);
            case "cubism.editor-model.part.source" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::partSource, target, arguments);
            case "cubism.editor-model.rotation-form.angle" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormAngle, target, arguments);
            case "cubism.editor-model.rotation-form.origin-x" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormOriginX, target, arguments);
            case "cubism.editor-model.rotation-form.origin-y" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormOriginY, target, arguments);
            case "cubism.editor-model.rotation-form.scale" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormScale, target, arguments);
            case "cubism.editor-model.rotation-form.set-angle" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormSetAngle, target, arguments);
            case "cubism.editor-model.rotation-form.set-origin-x" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationFormSetOriginX, target, arguments);
            case "cubism.editor-model.rotation-form.set-origin-y" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationFormSetOriginY, target, arguments);
            case "cubism.editor-model.rotation-form.set-reflect-x" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationFormSetReflectX, target, arguments);
            case "cubism.editor-model.rotation-form.set-reflect-y" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationFormSetReflectY, target, arguments);
            case "cubism.editor-model.rotation-form.set-scale" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::rotationFormSetScale, target, arguments);
            case "cubism.editor-model.rotation-source.base-angle" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationSourceBaseAngle, target, arguments);
            case "cubism.editor-model.rotation-source.set-base-angle" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::rotationSourceSetBaseAngle, target, arguments);
            case "cubism.editor-model.undo.add" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::undoAdd, target, arguments);
            case "cubism.editor-model.undo.group-undo" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::undoGroupUndo, target, arguments);
            case "cubism.editor-model.update-manager.selection-guid-list" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::updateManagerSelectionGuidList, target, arguments);
            case "cubism.editor-model.update-manager.set-selection" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::updateManagerSetSelection, target, arguments);
            case "cubism.editor-model.warp-bezier-extension.bezier-col" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpBezierExtensionBezierCol, target, arguments);
            case "cubism.editor-model.warp-bezier-extension.bezier-row" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpBezierExtensionBezierRow, target, arguments);
            case "cubism.editor-model.warp-bezier-extension.edit-level" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpBezierExtensionEditLevel, target, arguments);
            case "cubism.editor-model.warp-bezier-extension.set-bezier-col" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpBezierExtensionSetBezierCol, target, arguments);
            case "cubism.editor-model.warp-bezier-extension.set-bezier-row" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpBezierExtensionSetBezierRow, target, arguments);
            case "cubism.editor-model.warp-form.positions" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpFormPositions, target, arguments);
            case "cubism.editor-model.warp-form.set-positions" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpFormSetPositions, target, arguments);
            case "cubism.editor-model.warp-source.col" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpSourceCol, target, arguments);
            case "cubism.editor-model.warp-source.row" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpSourceRow, target, arguments);
            case "cubism.editor-model.warp-source.set-col" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpSourceSetCol, target, arguments);
            case "cubism.editor-model.warp-source.set-quad-transform" ->
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedEditSessionCallSites::warpSourceSetQuadTransform, target, arguments);
            case "cubism.editor-model.warp-source.set-row" ->
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::warpSourceSetRow, target, arguments);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unregistered edit-session method alias: " + alias,
                        null);
        };
    }

    static Object invokeStatic(final VerifiedMemberResolver resolver, final String alias, final Object... arguments) {
        return switch (alias) {
            case "cubism.editor-model.app-controller.instance" ->
                CALL_SITE_SCOPE.callStatic(resolver, GeneratedEditSessionCallSites::appControllerInstance, arguments);
            case "cubism.editor-model.coord-type.canvas" ->
                CALL_SITE_SCOPE.callStatic(resolver, GeneratedEditSessionCallSites::coordTypeCanvas, arguments);
            case "cubism.editor-model.model-handler.create-free-id-default" ->
                CALL_SITE_SCOPE.callStatic(
                        resolver, GeneratedEditSessionCallSites::modelHandlerCreateFreeIdDefault, arguments);
            case "cubism.editor-model.model-source.verify" ->
                CALL_SITE_SCOPE.callStatic(resolver, GeneratedEditSessionCallSites::modelSourceVerify, arguments);
            case "cubism.editor-model.parameter-operation.validator" ->
                CALL_SITE_SCOPE.callStatic(
                        resolver, GeneratedEditSessionCallSites::parameterOperationValidator, arguments);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unregistered edit-session static method alias: " + alias,
                        null);
        };
    }

    static Object construct(final VerifiedMemberResolver resolver, final String alias, final Object... arguments) {
        return switch (alias) {
            case "cubism.editor-model.color.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::colorCreate, arguments);
            case "cubism.editor-model.deformer-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::deformerIdCreate, arguments);
            case "cubism.editor-model.drawable-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::drawableIdCreate, arguments);
            case "cubism.editor-model.form-guid.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::formGuidCreate, arguments);
            case "cubism.editor-model.glue-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::glueIdCreate, arguments);
            case "cubism.editor-model.keyform-grid-source.create" ->
                CALL_SITE_SCOPE.instantiate(
                        resolver, GeneratedEditSessionCallSites::keyformGridSourceCreate, arguments);
            case "cubism.editor-model.parameter-group-guid.create" ->
                CALL_SITE_SCOPE.instantiate(
                        resolver, GeneratedEditSessionCallSites::parameterGroupGuidCreate, arguments);
            case "cubism.editor-model.parameter-group-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::parameterGroupIdCreate, arguments);
            case "cubism.editor-model.parameter-group.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::parameterGroupCreate, arguments);
            case "cubism.editor-model.parameter-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::parameterIdCreate, arguments);
            case "cubism.editor-model.parameter-source.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::parameterSourceCreate, arguments);
            case "cubism.editor-model.part-form.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::partFormCreate, arguments);
            case "cubism.editor-model.part-guid.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::partGuidCreate, arguments);
            case "cubism.editor-model.part-id.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::partIdCreate, arguments);
            case "cubism.editor-model.part-source.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::partSourceCreate, arguments);
            case "cubism.editor-model.rotation-form.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::rotationFormCreate, arguments);
            case "cubism.editor-model.rotation-source.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::rotationSourceCreate, arguments);
            case "cubism.editor-model.simple-undo.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::simpleUndoCreate, arguments);
            case "cubism.editor-model.warp-form.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::warpFormCreate, arguments);
            case "cubism.editor-model.warp-source.create" ->
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedEditSessionCallSites::warpSourceCreate, arguments);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unregistered edit-session constructor alias: " + alias,
                        null);
        };
    }

    static Object readStaticField(final VerifiedMemberResolver resolver, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.label-color-type.custom" ->
                CALL_SITE_SCOPE.getStaticField(resolver, GeneratedEditSessionCallSites::labelColorTypeCustom);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unregistered edit-session static field alias: " + alias,
                        null);
        };
    }

    static boolean isInstance(final VerifiedMemberResolver resolver, final String alias, final Object value) {
        return switch (alias) {
            case "cubism.editor-model.art-mesh-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::artMeshSourceClass, value);
            case "cubism.editor-model.art-path-form.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::artPathFormClass, value);
            case "cubism.editor-model.art-path-point.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::artPathPointClass, value);
            case "cubism.editor-model.art-path-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::artPathSourceClass, value);
            case "cubism.editor-model.art-path.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::artPathClass, value);
            case "cubism.editor-model.deformer-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::deformerSourceClass, value);
            case "cubism.editor-model.glue-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::glueSourceClass, value);
            case "cubism.editor-model.label-color.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::labelColorClass, value);
            case "cubism.editor-model.parameter-controllable-handler.class" ->
                CALL_SITE_SCOPE.matchesType(
                        resolver, GeneratedEditSessionCallSites::parameterControllableHandlerClass, value);
            case "cubism.editor-model.parameter-group-handler.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::parameterGroupHandlerClass, value);
            case "cubism.editor-model.parameter-group.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::parameterGroupClass, value);
            case "cubism.editor-model.parameter-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::parameterSourceClass, value);
            case "cubism.editor-model.part-handler.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::partHandlerClass, value);
            case "cubism.editor-model.part-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::partSourceClass, value);
            case "cubism.editor-model.rotation-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::rotationSourceClass, value);
            case "cubism.editor-model.warp-bezier-extension.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::warpBezierExtensionClass, value);
            case "cubism.editor-model.warp-source.class" ->
                CALL_SITE_SCOPE.matchesType(resolver, GeneratedEditSessionCallSites::warpSourceClass, value);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unregistered edit-session class alias: " + alias,
                        null);
        };
    }
}
