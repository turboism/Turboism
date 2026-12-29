package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Edit mode, undo lifecycle, complete-pack, selection, template, and parameter-controller call sites for {@link EditorTimelineCallSites}.
 */
final class TimelineEditLifecycleCallSites {

    final VerifiedMethodCallSite sceneHandlerBasicUndo;
    final VerifiedMethodCallSite sceneDocumentCurrentEditMode;
    final VerifiedMethodCallSite sceneDocumentCompletePack;
    final VerifiedMethodCallSite editModeBaseBegin;
    final VerifiedMethodCallSite undoAdd;
    final VerifiedMethodCallSite completePackUpdateProject;
    final VerifiedMethodCallSite completePackRepaintCanvas;
    final VerifiedMethodCallSite undoAddListener;
    final VerifiedMethodCallSite sceneDocumentUpdateModified;
    final VerifiedMethodCallSite undoGroupUndo;
    final VerifiedMethodCallSite editModeBaseEnd;
    final VerifiedFieldHandle animationTemplateDataStart;
    final VerifiedFieldHandle animationTemplateDataEnd;
    final VerifiedFieldHandle animationTemplateDataRows;
    final VerifiedMethodCallSite selectedAttrRowInfoAttrId;
    final VerifiedMethodCallSite selectedAttrRowInfoKeyframes;
    final VerifiedMethodCallSite selectedAttrRowInfoValues;
    final VerifiedMethodCallSite selectedAttrRowInfoPoints;
    final VerifiedMethodCallSite selectedAttrRowInfoTypes;
    final VerifiedMethodCallSite selectedAttrRowInfoBezierHandles;
    final VerifiedMethodCallSite selectedAttrRowInfoRangeMin;
    final VerifiedMethodCallSite selectedAttrRowInfoRangeMax;
    final VerifiedMethodCallSite selectedAttrRowInfoOrderNumber;
    final VerifiedMethodCallSite modelParameterSet;
    final VerifiedMethodCallSite parameterSetParameters;
    final VerifiedMethodCallSite parameterId;
    final VerifiedMethodCallSite parameterValue;
    final VerifiedMethodCallSite sceneDocumentViewContexts;
    final VerifiedClassCheck selectedAttrRowInfoClass;
    final VerifiedClassCheck animationTemplateDataClass;
    final VerifiedClassCheck paramCtrlTrackProviderClass;
    final VerifiedMethodCallSite paramCtrlTrackProviderAllTracks;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect;
    final VerifiedClassCheck paramCtrlGroupEffectClass;
    final VerifiedMethodCallSite paramCtrlGroupEffectName;
    final VerifiedFieldHandle paramCtrlGroupEffectBlendAttrIdPrefix;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupSet;
    final VerifiedClassCheck paramCtrlGroupSetClass;
    final VerifiedMethodCallSite paramCtrlGroupSetGroups;
    final VerifiedMethodCallSite paramCtrlGroupHeadGuid;
    final VerifiedMethodCallSite paramCtrlGroupEffectGroupList;
    final VerifiedClassCheck mvParamCtrlGroupClass;
    final VerifiedFieldHandle mvParamCtrlGroupHeadGuid;
    final VerifiedFieldHandle mvParamCtrlGroupExpanded;
    final VerifiedMethodCallSite paramCtrlGroupMarkers;
    final VerifiedMethodCallSite paramCtrlMarkerGuid;
    final VerifiedMethodCallSite paramCtrlGroupEffectFindBlendAttr;
    final VerifiedMethodCallSite tempMotionSyncMapTempoInfoListUndo;
    final VerifiedMethodCallSite tempMotionSyncMapLoadSources;
    final VerifiedMethodCallSite tempMotionSyncMapIsTemporary;
    final VerifiedMethodCallSite tempMotionSyncMapResetSourceListAndUpdateTargetId;
    final VerifiedMethodCallSite tempMotionSyncMapRemoveAllTemporarySources;
    final VerifiedConstructorCallSite simpleUndoCreate;
    final VerifiedConstructorCallSite sceneHandlerCreate;

    TimelineEditLifecycleCallSites(final VerifiedCallSiteBundle bundle) {
        this.sceneHandlerBasicUndo = bundle.bindOptional("cubism.editor-model.scene-handler.basic-undo");
        this.sceneDocumentCurrentEditMode = bundle.bindOptional("cubism.editor-model.scene-document.current-edit-mode");
        this.sceneDocumentCompletePack = bundle.bindOptional("cubism.editor-model.scene-document.complete-pack");
        this.editModeBaseBegin = bundle.bindOptional(EditorTimelineAccessCore.EDIT_MODE_BASE_BEGIN);
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.completePackUpdateProject = bundle.bindOptional("cubism.editor-model.complete-pack.update-project");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.sceneDocumentUpdateModified = bundle.bindOptional("cubism.editor-model.scene-document.update-modified");
        this.undoGroupUndo = bundle.bindOptional("cubism.editor-model.undo.group-undo");
        this.editModeBaseEnd = bundle.bindOptional("cubism.editor-model.edit-mode-base.end");
        this.animationTemplateDataStart = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.start");
        this.animationTemplateDataEnd = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.end");
        this.animationTemplateDataRows = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.rows");
        this.selectedAttrRowInfoAttrId = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.attr-id");
        this.selectedAttrRowInfoKeyframes = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.keyframes");
        this.selectedAttrRowInfoValues = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.values");
        this.selectedAttrRowInfoPoints = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.points");
        this.selectedAttrRowInfoTypes = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.types");
        this.selectedAttrRowInfoBezierHandles =
                bundle.bindOptional("cubism.editor-model.selected-attr-row-info.bezier-handles");
        this.selectedAttrRowInfoRangeMin = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.range-min");
        this.selectedAttrRowInfoRangeMax = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.range-max");
        this.selectedAttrRowInfoOrderNumber =
                bundle.bindOptional("cubism.editor-model.selected-attr-row-info.order-number");
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterId = bundle.bindOptional("cubism.editor-model.parameter.id");
        this.parameterValue = bundle.bindOptional("cubism.editor-model.parameter.value");
        this.sceneDocumentViewContexts = bundle.bindOptional("cubism.editor-model.scene-document.view-contexts");
        this.selectedAttrRowInfoClass = bundle.bindClassOptional("cubism.editor-model.selected-attr-row-info.class");
        this.animationTemplateDataClass = bundle.bindClassOptional("cubism.editor-model.animation-template-data.class");
        this.paramCtrlTrackProviderClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-track-provider.class");
        this.paramCtrlTrackProviderAllTracks =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-provider.all-tracks");
        this.paramCtrlTrackSourceGroupEffect =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-effect");
        this.paramCtrlGroupEffectClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-group-effect.class");
        this.paramCtrlGroupEffectName = bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.name");
        this.paramCtrlGroupEffectBlendAttrIdPrefix =
                bundle.bindStaticFieldOptional("cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix");
        this.paramCtrlTrackSourceGroupSet =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-set");
        this.paramCtrlGroupSetClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-group-set.class");
        this.paramCtrlGroupSetGroups = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.groups");
        this.paramCtrlGroupHeadGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-group.head-guid");
        this.paramCtrlGroupEffectGroupList =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.group-list");
        this.mvParamCtrlGroupClass = bundle.bindClassOptional("cubism.editor-model.mv-param-ctrl-group.class");
        this.mvParamCtrlGroupHeadGuid = bundle.bindFieldOptional("cubism.editor-model.mv-param-ctrl-group.head-guid");
        this.mvParamCtrlGroupExpanded = bundle.bindFieldOptional("cubism.editor-model.mv-param-ctrl-group.expanded");
        this.paramCtrlGroupMarkers = bundle.bindOptional("cubism.editor-model.param-ctrl-group.markers");
        this.paramCtrlMarkerGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.guid");
        this.paramCtrlGroupEffectFindBlendAttr =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.find-blend-attr");
        this.tempMotionSyncMapTempoInfoListUndo =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo");
        this.tempMotionSyncMapLoadSources =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.load-sources");
        this.tempMotionSyncMapIsTemporary =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.is-temporary");
        this.tempMotionSyncMapResetSourceListAndUpdateTargetId =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id");
        this.tempMotionSyncMapRemoveAllTemporarySources =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources");
        this.simpleUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.simple-undo.create");
        this.sceneHandlerCreate = bundle.bindConstructorOptional("cubism.editor-model.scene-handler.create");
    }

    VerifiedConstructorCallSite simpleUndoCreate() {
        return EditorTimelineCallSites.require(simpleUndoCreate, "cubism.editor-model.simple-undo.create");
    }

    VerifiedConstructorCallSite sceneHandlerCreate() {
        return EditorTimelineCallSites.require(sceneHandlerCreate, "cubism.editor-model.scene-handler.create");
    }

    VerifiedMethodCallSite sceneHandlerBasicUndo() {
        return EditorTimelineCallSites.require(sceneHandlerBasicUndo, "cubism.editor-model.scene-handler.basic-undo");
    }

    VerifiedMethodCallSite sceneDocumentCurrentEditMode() {
        return EditorTimelineCallSites.require(
                sceneDocumentCurrentEditMode, "cubism.editor-model.scene-document.current-edit-mode");
    }

    VerifiedMethodCallSite sceneDocumentCompletePack() {
        return EditorTimelineCallSites.require(
                sceneDocumentCompletePack, "cubism.editor-model.scene-document.complete-pack");
    }

    VerifiedMethodCallSite editModeBaseBegin() {
        return EditorTimelineCallSites.require(editModeBaseBegin, EditorTimelineAccessCore.EDIT_MODE_BASE_BEGIN);
    }

    VerifiedMethodCallSite undoAdd() {
        return EditorTimelineCallSites.require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite completePackUpdateProject() {
        return EditorTimelineCallSites.require(
                completePackUpdateProject, "cubism.editor-model.complete-pack.update-project");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return EditorTimelineCallSites.require(
                completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite undoAddListener() {
        return EditorTimelineCallSites.require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite sceneDocumentUpdateModified() {
        return EditorTimelineCallSites.require(
                sceneDocumentUpdateModified, "cubism.editor-model.scene-document.update-modified");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return EditorTimelineCallSites.require(undoGroupUndo, "cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite editModeBaseEnd() {
        return EditorTimelineCallSites.require(editModeBaseEnd, "cubism.editor-model.edit-mode-base.end");
    }

    VerifiedFieldHandle animationTemplateDataStart() {
        return EditorTimelineCallSites.require(
                animationTemplateDataStart, "cubism.editor-model.animation-template-data.start");
    }

    VerifiedFieldHandle animationTemplateDataEnd() {
        return EditorTimelineCallSites.require(
                animationTemplateDataEnd, "cubism.editor-model.animation-template-data.end");
    }

    VerifiedFieldHandle animationTemplateDataRows() {
        return EditorTimelineCallSites.require(
                animationTemplateDataRows, "cubism.editor-model.animation-template-data.rows");
    }

    VerifiedMethodCallSite selectedAttrRowInfoAttrId() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoAttrId, "cubism.editor-model.selected-attr-row-info.attr-id");
    }

    VerifiedMethodCallSite selectedAttrRowInfoKeyframes() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoKeyframes, "cubism.editor-model.selected-attr-row-info.keyframes");
    }

    VerifiedMethodCallSite selectedAttrRowInfoValues() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoValues, "cubism.editor-model.selected-attr-row-info.values");
    }

    VerifiedMethodCallSite selectedAttrRowInfoPoints() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoPoints, "cubism.editor-model.selected-attr-row-info.points");
    }

    VerifiedMethodCallSite selectedAttrRowInfoTypes() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoTypes, "cubism.editor-model.selected-attr-row-info.types");
    }

    VerifiedMethodCallSite selectedAttrRowInfoBezierHandles() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoBezierHandles, "cubism.editor-model.selected-attr-row-info.bezier-handles");
    }

    VerifiedMethodCallSite selectedAttrRowInfoRangeMin() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoRangeMin, "cubism.editor-model.selected-attr-row-info.range-min");
    }

    VerifiedMethodCallSite selectedAttrRowInfoRangeMax() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoRangeMax, "cubism.editor-model.selected-attr-row-info.range-max");
    }

    VerifiedMethodCallSite selectedAttrRowInfoOrderNumber() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoOrderNumber, "cubism.editor-model.selected-attr-row-info.order-number");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return EditorTimelineCallSites.require(modelParameterSet, "cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return EditorTimelineCallSites.require(parameterSetParameters, "cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterId() {
        return EditorTimelineCallSites.require(parameterId, "cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite parameterValue() {
        return EditorTimelineCallSites.require(parameterValue, "cubism.editor-model.parameter.value");
    }

    VerifiedMethodCallSite sceneDocumentViewContexts() {
        return EditorTimelineCallSites.require(
                sceneDocumentViewContexts, "cubism.editor-model.scene-document.view-contexts");
    }

    VerifiedClassCheck selectedAttrRowInfoClass() {
        return EditorTimelineCallSites.require(
                selectedAttrRowInfoClass, "cubism.editor-model.selected-attr-row-info.class");
    }

    VerifiedClassCheck animationTemplateDataClass() {
        return EditorTimelineCallSites.require(
                animationTemplateDataClass, "cubism.editor-model.animation-template-data.class");
    }

    VerifiedClassCheck paramCtrlTrackProviderClass() {
        return EditorTimelineCallSites.require(
                paramCtrlTrackProviderClass, "cubism.editor-model.param-ctrl-track-provider.class");
    }

    VerifiedMethodCallSite paramCtrlTrackProviderAllTracks() {
        return EditorTimelineCallSites.require(
                paramCtrlTrackProviderAllTracks, "cubism.editor-model.param-ctrl-track-provider.all-tracks");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect() {
        return EditorTimelineCallSites.require(
                paramCtrlTrackSourceGroupEffect, "cubism.editor-model.param-ctrl-track-source.group-effect");
    }

    VerifiedClassCheck paramCtrlGroupEffectClass() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupEffectClass, "cubism.editor-model.param-ctrl-group-effect.class");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectName() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupEffectName, "cubism.editor-model.param-ctrl-group-effect.name");
    }

    VerifiedFieldHandle paramCtrlGroupEffectBlendAttrIdPrefix() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupEffectBlendAttrIdPrefix,
                "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupSet() {
        return EditorTimelineCallSites.require(
                paramCtrlTrackSourceGroupSet, "cubism.editor-model.param-ctrl-track-source.group-set");
    }

    VerifiedClassCheck paramCtrlGroupSetClass() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupSetClass, "cubism.editor-model.param-ctrl-group-set.class");
    }

    VerifiedMethodCallSite paramCtrlGroupSetGroups() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupSetGroups, "cubism.editor-model.param-ctrl-group-set.groups");
    }

    VerifiedMethodCallSite paramCtrlGroupHeadGuid() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupHeadGuid, "cubism.editor-model.param-ctrl-group.head-guid");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectGroupList() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupEffectGroupList, "cubism.editor-model.param-ctrl-group-effect.group-list");
    }

    VerifiedClassCheck mvParamCtrlGroupClass() {
        return EditorTimelineCallSites.require(mvParamCtrlGroupClass, "cubism.editor-model.mv-param-ctrl-group.class");
    }

    VerifiedFieldHandle mvParamCtrlGroupHeadGuid() {
        return EditorTimelineCallSites.require(
                mvParamCtrlGroupHeadGuid, "cubism.editor-model.mv-param-ctrl-group.head-guid");
    }

    VerifiedFieldHandle mvParamCtrlGroupExpanded() {
        return EditorTimelineCallSites.require(
                mvParamCtrlGroupExpanded, "cubism.editor-model.mv-param-ctrl-group.expanded");
    }

    VerifiedMethodCallSite paramCtrlGroupMarkers() {
        return EditorTimelineCallSites.require(paramCtrlGroupMarkers, "cubism.editor-model.param-ctrl-group.markers");
    }

    VerifiedMethodCallSite paramCtrlMarkerGuid() {
        return EditorTimelineCallSites.require(paramCtrlMarkerGuid, "cubism.editor-model.param-ctrl-marker.guid");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectFindBlendAttr() {
        return EditorTimelineCallSites.require(
                paramCtrlGroupEffectFindBlendAttr, "cubism.editor-model.param-ctrl-group-effect.find-blend-attr");
    }

    VerifiedMethodCallSite tempMotionSyncMapTempoInfoListUndo() {
        return EditorTimelineCallSites.require(
                tempMotionSyncMapTempoInfoListUndo, "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo");
    }

    VerifiedMethodCallSite tempMotionSyncMapLoadSources() {
        return EditorTimelineCallSites.require(
                tempMotionSyncMapLoadSources, "cubism.editor-model.temp-motion-sync-map.load-sources");
    }

    VerifiedMethodCallSite tempMotionSyncMapIsTemporary() {
        return EditorTimelineCallSites.require(
                tempMotionSyncMapIsTemporary, "cubism.editor-model.temp-motion-sync-map.is-temporary");
    }

    VerifiedMethodCallSite tempMotionSyncMapResetSourceListAndUpdateTargetId() {
        return EditorTimelineCallSites.require(
                tempMotionSyncMapResetSourceListAndUpdateTargetId,
                "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id");
    }

    VerifiedMethodCallSite tempMotionSyncMapRemoveAllTemporarySources() {
        return EditorTimelineCallSites.require(
                tempMotionSyncMapRemoveAllTemporarySources,
                "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources");
    }
}
