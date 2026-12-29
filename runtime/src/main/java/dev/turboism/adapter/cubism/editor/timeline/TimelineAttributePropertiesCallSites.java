package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites, field handles, and class checks for animation attribute property
 * reads and writes ({@code ICMvAttr} freeze/shy/adaptType and {@code CMvAttrF} repeat/readOnly).
 */
final class TimelineAttributePropertiesCallSites {

    private final VerifiedMethodCallSite attrFreezeMode;
    private final VerifiedMethodCallSite attrShyMode;
    private final VerifiedMethodCallSite attrSetShyMode;
    private final VerifiedMethodCallSite attrAdaptType;
    private final VerifiedMethodCallSite attrSetAdaptType;
    private final VerifiedClassCheck attrAdaptTypeClass;
    private final VerifiedFieldHandle attrAdaptTypeUndefined;
    private final VerifiedFieldHandle attrAdaptTypeAbsolute;
    private final VerifiedFieldHandle attrAdaptTypeRelative;
    private final VerifiedMethodCallSite attrFSetReadOnly;
    private final VerifiedMethodCallSite attrFRepeat;
    private final VerifiedMethodCallSite attrFSetRepeat;
    private final VerifiedMethodCallSite attrFRepeatMin;
    private final VerifiedMethodCallSite attrFSetRepeatMin;
    private final VerifiedMethodCallSite attrFRepeatMax;
    private final VerifiedMethodCallSite attrFSetRepeatMax;

    TimelineAttributePropertiesCallSites(final VerifiedCallSiteBundle bundle) {
        this.attrFreezeMode = bundle.bindOptional("cubism.editor-model.attr.freeze-mode");
        this.attrShyMode = bundle.bindOptional("cubism.editor-model.attr.shy-mode");
        this.attrSetShyMode = bundle.bindOptional("cubism.editor-model.attr.set-shy-mode");
        this.attrAdaptType = bundle.bindOptional("cubism.editor-model.attr.adapt-type");
        this.attrSetAdaptType = bundle.bindOptional("cubism.editor-model.attr.set-adapt-type");
        this.attrAdaptTypeClass = bundle.bindClassOptional("cubism.editor-model.attr-adapt-type.class");
        this.attrAdaptTypeUndefined = bundle.bindStaticFieldOptional("cubism.editor-model.attr-adapt-type.undefined");
        this.attrAdaptTypeAbsolute = bundle.bindStaticFieldOptional("cubism.editor-model.attr-adapt-type.absolute");
        this.attrAdaptTypeRelative = bundle.bindStaticFieldOptional("cubism.editor-model.attr-adapt-type.relative");
        this.attrFSetReadOnly = bundle.bindOptional("cubism.editor-model.attr-f.set-read-only");
        this.attrFRepeat = bundle.bindOptional("cubism.editor-model.attr-f.repeat");
        this.attrFSetRepeat = bundle.bindOptional("cubism.editor-model.attr-f.set-repeat");
        this.attrFRepeatMin = bundle.bindOptional("cubism.editor-model.attr-f.repeat-min");
        this.attrFSetRepeatMin = bundle.bindOptional("cubism.editor-model.attr-f.set-repeat-min");
        this.attrFRepeatMax = bundle.bindOptional("cubism.editor-model.attr-f.repeat-max");
        this.attrFSetRepeatMax = bundle.bindOptional("cubism.editor-model.attr-f.set-repeat-max");
    }

    VerifiedMethodCallSite attrFreezeMode() {
        return EditorTimelineCallSites.require(attrFreezeMode, "cubism.editor-model.attr.freeze-mode");
    }

    VerifiedMethodCallSite attrShyMode() {
        return EditorTimelineCallSites.require(attrShyMode, "cubism.editor-model.attr.shy-mode");
    }

    VerifiedMethodCallSite attrSetShyMode() {
        return EditorTimelineCallSites.require(attrSetShyMode, "cubism.editor-model.attr.set-shy-mode");
    }

    VerifiedMethodCallSite attrAdaptType() {
        return EditorTimelineCallSites.require(attrAdaptType, "cubism.editor-model.attr.adapt-type");
    }

    VerifiedMethodCallSite attrSetAdaptType() {
        return EditorTimelineCallSites.require(attrSetAdaptType, "cubism.editor-model.attr.set-adapt-type");
    }

    VerifiedClassCheck attrAdaptTypeClass() {
        return EditorTimelineCallSites.require(attrAdaptTypeClass, "cubism.editor-model.attr-adapt-type.class");
    }

    VerifiedFieldHandle attrAdaptTypeUndefined() {
        return EditorTimelineCallSites.require(attrAdaptTypeUndefined, "cubism.editor-model.attr-adapt-type.undefined");
    }

    VerifiedFieldHandle attrAdaptTypeAbsolute() {
        return EditorTimelineCallSites.require(attrAdaptTypeAbsolute, "cubism.editor-model.attr-adapt-type.absolute");
    }

    VerifiedFieldHandle attrAdaptTypeRelative() {
        return EditorTimelineCallSites.require(attrAdaptTypeRelative, "cubism.editor-model.attr-adapt-type.relative");
    }

    VerifiedMethodCallSite attrFSetReadOnly() {
        return EditorTimelineCallSites.require(attrFSetReadOnly, "cubism.editor-model.attr-f.set-read-only");
    }

    VerifiedMethodCallSite attrFRepeat() {
        return EditorTimelineCallSites.require(attrFRepeat, "cubism.editor-model.attr-f.repeat");
    }

    VerifiedMethodCallSite attrFSetRepeat() {
        return EditorTimelineCallSites.require(attrFSetRepeat, "cubism.editor-model.attr-f.set-repeat");
    }

    VerifiedMethodCallSite attrFRepeatMin() {
        return EditorTimelineCallSites.require(attrFRepeatMin, "cubism.editor-model.attr-f.repeat-min");
    }

    VerifiedMethodCallSite attrFSetRepeatMin() {
        return EditorTimelineCallSites.require(attrFSetRepeatMin, "cubism.editor-model.attr-f.set-repeat-min");
    }

    VerifiedMethodCallSite attrFRepeatMax() {
        return EditorTimelineCallSites.require(attrFRepeatMax, "cubism.editor-model.attr-f.repeat-max");
    }

    VerifiedMethodCallSite attrFSetRepeatMax() {
        return EditorTimelineCallSites.require(attrFSetRepeatMax, "cubism.editor-model.attr-f.set-repeat-max");
    }
}
