package dev.turboism.adapter.cubism.editor.timeline.attribute;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.AnimationAttribute;

/**
 * Prebound host call sites, field handles, and class checks for animation attribute property
 * reads and writes ({@code ICMvAttr} freeze/shy/adaptType and {@code CMvAttrF} repeat/readOnly).
 */
public final class TimelineAttributePropertiesCallSites {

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

    /**
     * Binds all animation attribute property call sites, field handles, and class checks from the
     * given bundle.
     *
     * @param bundle verified call-site bundle
     */
    public TimelineAttributePropertiesCallSites(final VerifiedCallSiteBundle bundle) {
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

    /**
     * Returns the prebound {@code ICMvAttr.isFreezeMode()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFreezeMode() {
        return require(attrFreezeMode, "cubism.editor-model.attr.freeze-mode");
    }

    /**
     * Returns the prebound {@code ICMvAttr.isShyMode()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrShyMode() {
        return require(attrShyMode, "cubism.editor-model.attr.shy-mode");
    }

    /**
     * Returns the prebound {@code ICMvAttr.setShyMode(boolean)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrSetShyMode() {
        return require(attrSetShyMode, "cubism.editor-model.attr.set-shy-mode");
    }

    /**
     * Returns the prebound {@code ICMvAttr.getAdaptType()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrAdaptType() {
        return require(attrAdaptType, "cubism.editor-model.attr.adapt-type");
    }

    /**
     * Returns the prebound {@code ICMvAttr.setAdaptType(AdaptType)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrSetAdaptType() {
        return require(attrSetAdaptType, "cubism.editor-model.attr.set-adapt-type");
    }

    /**
     * Returns the prebound {@code ICMvAttr$AdaptType} class check.
     *
     * @return prebound class check
     */
    public VerifiedClassCheck attrAdaptTypeClass() {
        return require(attrAdaptTypeClass, "cubism.editor-model.attr-adapt-type.class");
    }

    /**
     * Returns the prebound {@code ICMvAttr$AdaptType.Undefined} static field handle.
     *
     * @return prebound static field handle
     */
    public VerifiedFieldHandle attrAdaptTypeUndefined() {
        return require(attrAdaptTypeUndefined, "cubism.editor-model.attr-adapt-type.undefined");
    }

    /**
     * Returns the prebound {@code ICMvAttr$AdaptType.Absolute} static field handle.
     *
     * @return prebound static field handle
     */
    public VerifiedFieldHandle attrAdaptTypeAbsolute() {
        return require(attrAdaptTypeAbsolute, "cubism.editor-model.attr-adapt-type.absolute");
    }

    /**
     * Returns the prebound {@code ICMvAttr$AdaptType.Relative} static field handle.
     *
     * @return prebound static field handle
     */
    public VerifiedFieldHandle attrAdaptTypeRelative() {
        return require(attrAdaptTypeRelative, "cubism.editor-model.attr-adapt-type.relative");
    }

    /**
     * Resolves the prebound static field handle for the given SDK adaptation mode.
     *
     * @param adaptType SDK adaptation mode
     * @return matching prebound host enum constant handle
     */
    public VerifiedFieldHandle adaptTypeHandle(final AnimationAttribute.AdaptType adaptType) {
        return switch (adaptType) {
            case UNDEFINED -> attrAdaptTypeUndefined();
            case ABSOLUTE -> attrAdaptTypeAbsolute();
            case RELATIVE -> attrAdaptTypeRelative();
        };
    }

    /**
     * Returns the prebound {@code CMvAttrF.setReadOnly(boolean)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFSetReadOnly() {
        return require(attrFSetReadOnly, "cubism.editor-model.attr-f.set-read-only");
    }

    /**
     * Returns the prebound {@code CMvAttrF.isRepeat()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFRepeat() {
        return require(attrFRepeat, "cubism.editor-model.attr-f.repeat");
    }

    /**
     * Returns the prebound {@code CMvAttrF.setRepeat(boolean)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFSetRepeat() {
        return require(attrFSetRepeat, "cubism.editor-model.attr-f.set-repeat");
    }

    /**
     * Returns the prebound {@code CMvAttrF.getRepeatMin()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFRepeatMin() {
        return require(attrFRepeatMin, "cubism.editor-model.attr-f.repeat-min");
    }

    /**
     * Returns the prebound {@code CMvAttrF.setRepeatMin(double)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFSetRepeatMin() {
        return require(attrFSetRepeatMin, "cubism.editor-model.attr-f.set-repeat-min");
    }

    /**
     * Returns the prebound {@code CMvAttrF.getRepeatMax()} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFRepeatMax() {
        return require(attrFRepeatMax, "cubism.editor-model.attr-f.repeat-max");
    }

    /**
     * Returns the prebound {@code CMvAttrF.setRepeatMax(double)} call site.
     *
     * @return prebound method call site
     */
    public VerifiedMethodCallSite attrFSetRepeatMax() {
        return require(attrFSetRepeatMax, "cubism.editor-model.attr-f.set-repeat-max");
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return handle;
    }
}
