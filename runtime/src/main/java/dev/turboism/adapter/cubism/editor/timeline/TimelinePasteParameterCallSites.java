package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites for attribute range inspection and Live2D parameter attribute
 * auto-creation during Bezier keyframe pasting.
 */
final class TimelinePasteParameterCallSites {

    final VerifiedMethodCallSite attrFRangeMin;
    final VerifiedMethodCallSite attrFRangeMax;
    final VerifiedClassCheck effectParameterClass;
    final VerifiedMethodCallSite effectParameterAddAttr;
    final VerifiedMethodCallSite effectParameterAttrByParamId;
    final VerifiedMethodCallSite modelSourceParameterSourceSet;
    final VerifiedMethodCallSite parameterSourceSetGetById;
    final VerifiedMethodCallSite parameterSourceMinimum;
    final VerifiedMethodCallSite parameterSourceMaximum;
    final VerifiedMethodCallSite effectManagerEffects;
    final VerifiedConstructorCallSite parameterIdCreate;

    TimelinePasteParameterCallSites(final VerifiedCallSiteBundle bundle) {
        this.attrFRangeMin = bundle.bindOptional("cubism.editor-model.attr-f.range-min");
        this.attrFRangeMax = bundle.bindOptional("cubism.editor-model.attr-f.range-max");
        this.effectParameterClass = bundle.bindClassOptional("cubism.editor-model.effect-parameter.class");
        this.effectParameterAddAttr = bundle.bindOptional("cubism.editor-model.effect-parameter.add-attr");
        this.effectParameterAttrByParamId =
                bundle.bindOptional("cubism.editor-model.effect-parameter.attr-by-param-id");
        this.modelSourceParameterSourceSet =
                bundle.bindOptional("cubism.editor-model.model-source.parameter-source-set");
        this.parameterSourceSetGetById = bundle.bindOptional("cubism.editor-model.parameter-source-set.get-by-id");
        this.parameterSourceMinimum = bundle.bindOptional("cubism.editor-model.parameter-source.minimum");
        this.parameterSourceMaximum = bundle.bindOptional("cubism.editor-model.parameter-source.maximum");
        this.effectManagerEffects = bundle.bindOptional("cubism.editor-model.effect-manager.effects");
        this.parameterIdCreate = bundle.bindConstructorOptional("cubism.editor-model.parameter-id.create");
    }

    VerifiedConstructorCallSite parameterIdCreate() {
        return EditorTimelineCallSites.require(parameterIdCreate, "cubism.editor-model.parameter-id.create");
    }

    VerifiedClassCheck effectParameterClass() {
        return EditorTimelineCallSites.require(effectParameterClass, "cubism.editor-model.effect-parameter.class");
    }

    VerifiedMethodCallSite effectParameterAddAttr() {
        return EditorTimelineCallSites.require(effectParameterAddAttr, "cubism.editor-model.effect-parameter.add-attr");
    }

    VerifiedMethodCallSite effectParameterAttrByParamId() {
        return EditorTimelineCallSites.require(
                effectParameterAttrByParamId, "cubism.editor-model.effect-parameter.attr-by-param-id");
    }

    VerifiedMethodCallSite effectManagerEffects() {
        return EditorTimelineCallSites.require(effectManagerEffects, "cubism.editor-model.effect-manager.effects");
    }
}
