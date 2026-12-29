package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites, class checks, and constructor handles for animation parameter groups
 * ({@code CMvParameter_Group}) and native frame-step ({@code attrFrameStep}) tracks.
 */
final class TimelineParameterGroupCallSites {

    final VerifiedMethodCallSite effectManagerEffects;
    final VerifiedClassCheck effectParameterClass;
    final VerifiedMethodCallSite effectParameterGroupList;
    final VerifiedClassCheck mvParameterGroupClass;
    final VerifiedMethodCallSite mvParameterGroupId;
    final VerifiedMethodCallSite mvParameterGroupGuid;
    final VerifiedMethodCallSite mvParameterGroupShyMode;
    final VerifiedMethodCallSite mvParameterGroupSetShyMode;
    final VerifiedMethodCallSite mvParameterGroupFreezeMode;
    final VerifiedMethodCallSite mvParameterGroupSetFreezeMode;
    final VerifiedMethodCallSite mvParameterGroupExpanded;
    final VerifiedMethodCallSite mvParameterGroupSetExpanded;
    final VerifiedMethodCallSite mvParameterGroupAttrFrameStep;
    final VerifiedMethodCallSite mvParameterGroupGetOrCreateFrameStepAttr;
    final VerifiedMethodCallSite mvParameterGroupSetFrameStepAttr;
    final VerifiedMethodCallSite mvParameterGroupDeleteFrameStepAttr;
    final VerifiedClassCheck effectVisualDefaultClass;
    final VerifiedMethodCallSite effectVisualDefaultAttrFrameStep;
    final VerifiedMethodCallSite effectVisualDefaultSetAttrFrameStep;
    final VerifiedClassCheck attrIClass;
    final VerifiedConstructorCallSite undoAddOrRemoveStepFrameCreate;

    TimelineParameterGroupCallSites(final VerifiedCallSiteBundle bundle) {
        this.effectManagerEffects = bundle.bindOptional("cubism.editor-model.effect-manager.effects");
        this.effectParameterClass = bundle.bindClassOptional("cubism.editor-model.effect-parameter.class");
        this.effectParameterGroupList =
                bundle.bindOptional("cubism.editor-model.effect-parameter.parameter-group-list");
        this.mvParameterGroupClass = bundle.bindClassOptional("cubism.editor-model.mv-parameter-group.class");
        this.mvParameterGroupId = bundle.bindOptional("cubism.editor-model.mv-parameter-group.id");
        this.mvParameterGroupGuid = bundle.bindOptional("cubism.editor-model.mv-parameter-group.guid");
        this.mvParameterGroupShyMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.shy-mode");
        this.mvParameterGroupSetShyMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-shy-mode");
        this.mvParameterGroupFreezeMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.freeze-mode");
        this.mvParameterGroupSetFreezeMode =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-freeze-mode");
        this.mvParameterGroupExpanded = bundle.bindOptional("cubism.editor-model.mv-parameter-group.expanded");
        this.mvParameterGroupSetExpanded = bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-expanded");
        this.mvParameterGroupAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.attr-frame-step");
        this.mvParameterGroupGetOrCreateFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr");
        this.mvParameterGroupSetFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-frame-step-attr");
        this.mvParameterGroupDeleteFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.delete-frame-step-attr");
        this.effectVisualDefaultClass = bundle.bindClassOptional("cubism.editor-model.effect-visual-default.class");
        this.effectVisualDefaultAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.effect-visual-default.attr-frame-step");
        this.effectVisualDefaultSetAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.effect-visual-default.set-attr-frame-step");
        this.attrIClass = bundle.bindClassOptional("cubism.editor-model.attr-i.class");
        this.undoAddOrRemoveStepFrameCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-or-remove-step-frame.create");
    }

    VerifiedMethodCallSite effectManagerEffects() {
        return EditorTimelineCallSites.require(effectManagerEffects, "cubism.editor-model.effect-manager.effects");
    }

    VerifiedClassCheck effectParameterClass() {
        return EditorTimelineCallSites.require(effectParameterClass, "cubism.editor-model.effect-parameter.class");
    }

    VerifiedMethodCallSite effectParameterGroupList() {
        return EditorTimelineCallSites.require(
                effectParameterGroupList, "cubism.editor-model.effect-parameter.parameter-group-list");
    }

    VerifiedClassCheck mvParameterGroupClass() {
        return EditorTimelineCallSites.require(mvParameterGroupClass, "cubism.editor-model.mv-parameter-group.class");
    }

    VerifiedMethodCallSite mvParameterGroupId() {
        return EditorTimelineCallSites.require(mvParameterGroupId, "cubism.editor-model.mv-parameter-group.id");
    }

    VerifiedMethodCallSite mvParameterGroupGuid() {
        return EditorTimelineCallSites.require(mvParameterGroupGuid, "cubism.editor-model.mv-parameter-group.guid");
    }

    VerifiedMethodCallSite mvParameterGroupShyMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupShyMode, "cubism.editor-model.mv-parameter-group.shy-mode");
    }

    VerifiedMethodCallSite mvParameterGroupSetShyMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetShyMode, "cubism.editor-model.mv-parameter-group.set-shy-mode");
    }

    VerifiedMethodCallSite mvParameterGroupFreezeMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupFreezeMode, "cubism.editor-model.mv-parameter-group.freeze-mode");
    }

    VerifiedMethodCallSite mvParameterGroupSetFreezeMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetFreezeMode, "cubism.editor-model.mv-parameter-group.set-freeze-mode");
    }

    VerifiedMethodCallSite mvParameterGroupExpanded() {
        return EditorTimelineCallSites.require(
                mvParameterGroupExpanded, "cubism.editor-model.mv-parameter-group.expanded");
    }

    VerifiedMethodCallSite mvParameterGroupSetExpanded() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetExpanded, "cubism.editor-model.mv-parameter-group.set-expanded");
    }

    VerifiedMethodCallSite mvParameterGroupAttrFrameStep() {
        return EditorTimelineCallSites.require(
                mvParameterGroupAttrFrameStep, "cubism.editor-model.mv-parameter-group.attr-frame-step");
    }

    VerifiedMethodCallSite mvParameterGroupGetOrCreateFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupGetOrCreateFrameStepAttr,
                "cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr");
    }

    VerifiedMethodCallSite mvParameterGroupSetFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetFrameStepAttr, "cubism.editor-model.mv-parameter-group.set-frame-step-attr");
    }

    VerifiedMethodCallSite mvParameterGroupDeleteFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupDeleteFrameStepAttr, "cubism.editor-model.mv-parameter-group.delete-frame-step-attr");
    }

    VerifiedClassCheck effectVisualDefaultClass() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultClass, "cubism.editor-model.effect-visual-default.class");
    }

    VerifiedMethodCallSite effectVisualDefaultAttrFrameStep() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultAttrFrameStep, "cubism.editor-model.effect-visual-default.attr-frame-step");
    }

    VerifiedMethodCallSite effectVisualDefaultSetAttrFrameStep() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultSetAttrFrameStep, "cubism.editor-model.effect-visual-default.set-attr-frame-step");
    }

    VerifiedClassCheck attrIClass() {
        return EditorTimelineCallSites.require(attrIClass, "cubism.editor-model.attr-i.class");
    }

    VerifiedConstructorCallSite undoAddOrRemoveStepFrameCreate() {
        return EditorTimelineCallSites.require(
                undoAddOrRemoveStepFrameCreate, "cubism.editor-model.undo-add-or-remove-step-frame.create");
    }
}
