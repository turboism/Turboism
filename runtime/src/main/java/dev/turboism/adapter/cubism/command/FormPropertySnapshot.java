package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest.Property;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Full-fidelity immutable snapshot of a Cubism {@code ACForm} across vertex coordinates and all
 * non-vertex properties ({@code CRotationDeformerForm}, {@code ACDrawableForm},
 * {@code ACDeformerForm}, {@code CGlueForm}, {@code CPartForm}, and {@code CAliasForm}).
 *
 * <p>All floating-point fields are stored as exact IEEE-754 bit patterns via
 * {@link Float#floatToIntBits(float)} so no-op detection and post-rollback readback verification
 * are exact and never silently skip non-vertex mutations or empty-point forms such as
 * {@code CGlueForm}, {@code CPartForm}, and {@code CAliasForm}.</p>
 */
record FormPropertySnapshot(
        List<FormPoint> points,
        RotationProperties rotation,
        DrawableProperties drawable,
        DeformerProperties deformer,
        GlueProperties glue,
        PartProperties part,
        AliasProperties alias) {

    static final String EXTENDED_PART_FORM_CLASS = "cubism.editor-command.extended.part-form.class";
    static final String EXTENDED_PART_FORM_GET_DRAW_ORDER = "cubism.editor-command.extended.part-form.get-draw-order";
    static final String EXTENDED_PART_FORM_SET_DRAW_ORDER = "cubism.editor-command.extended.part-form.set-draw-order";
    static final String EXTENDED_PART_FORM_GET_OPACITY = "cubism.editor-command.extended.part-form.get-opacity";
    static final String EXTENDED_PART_FORM_SET_OPACITY = "cubism.editor-command.extended.part-form.set-opacity";
    static final String EXTENDED_PART_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.extended.part-form.get-multiply-color";
    static final String EXTENDED_PART_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.extended.part-form.get-screen-color";
    static final String EXTENDED_ALIAS_FORM_CLASS = "cubism.editor-command.extended.alias-form.class";
    static final String EXTENDED_ALIAS_FORM_GET_DRAW_ORDER = "cubism.editor-command.extended.alias-form.get-draw-order";
    static final String EXTENDED_ALIAS_FORM_SET_DRAW_ORDER = "cubism.editor-command.extended.alias-form.set-draw-order";
    static final String EXTENDED_ALIAS_FORM_GET_OPACITY = "cubism.editor-command.extended.alias-form.get-opacity";
    static final String EXTENDED_ALIAS_FORM_SET_OPACITY = "cubism.editor-command.extended.alias-form.set-opacity";
    static final String EXTENDED_ALIAS_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.extended.alias-form.get-multiply-color";
    static final String EXTENDED_ALIAS_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.extended.alias-form.get-screen-color";

    /** Baseline selectors required across all versions to capture a {@link FormPropertySnapshot}. */
    static final Set<String> SNAPSHOT_ALIASES = Set.of(
            Aliases.EXTENDED_FORM_GET_ALL_POINT_REF,
            Aliases.EXTENDED_POINT_REF_GET_POS,
            Aliases.EXTENDED_VECTOR2_GET_X,
            Aliases.EXTENDED_VECTOR2_GET_Y,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_CLASS,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_X,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_Y,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ANGLE,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_SCALE,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_X,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_Y,
            Aliases.EXTENDED_DRAWABLE_FORM_CLASS,
            Aliases.EXTENDED_DRAWABLE_FORM_GET_DRAW_ORDER,
            Aliases.EXTENDED_DRAWABLE_FORM_GET_OPACITY,
            Aliases.EXTENDED_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
            Aliases.EXTENDED_DRAWABLE_FORM_GET_SCREEN_COLOR,
            Aliases.EXTENDED_DEFORMER_FORM_CLASS,
            Aliases.EXTENDED_DEFORMER_FORM_GET_OPACITY,
            Aliases.EXTENDED_DEFORMER_FORM_GET_MULTIPLY_COLOR,
            Aliases.EXTENDED_DEFORMER_FORM_GET_SCREEN_COLOR,
            Aliases.EXTENDED_GLUE_FORM_CLASS,
            Aliases.EXTENDED_GLUE_FORM_GET_INTENSITY,
            EXTENDED_PART_FORM_CLASS,
            EXTENDED_PART_FORM_GET_DRAW_ORDER,
            Aliases.EXTENDED_FLOAT_COLOR_GET_R,
            Aliases.EXTENDED_FLOAT_COLOR_GET_G,
            Aliases.EXTENDED_FLOAT_COLOR_GET_B,
            Aliases.EXTENDED_FLOAT_COLOR_GET_A);

    /** Version-gated (Cubism 5.3.00+) selectors required to capture CPartForm offscreen and CAliasForm properties. */
    static final Set<String> SNAPSHOT_V53_ALIASES = Set.of(
            EXTENDED_PART_FORM_GET_OPACITY,
            EXTENDED_PART_FORM_GET_MULTIPLY_COLOR,
            EXTENDED_PART_FORM_GET_SCREEN_COLOR,
            EXTENDED_ALIAS_FORM_CLASS,
            EXTENDED_ALIAS_FORM_GET_DRAW_ORDER,
            EXTENDED_ALIAS_FORM_GET_OPACITY,
            EXTENDED_ALIAS_FORM_GET_MULTIPLY_COLOR,
            EXTENDED_ALIAS_FORM_GET_SCREEN_COLOR);

    /** Additional baseline selectors required to restore excluded properties when property filtering is active. */
    static final Set<String> RESTORE_ALIASES = Set.of(
            Aliases.EXTENDED_POINT_REF_MOVE_TO_ON_LOCAL,
            Aliases.EXTENDED_VECTOR2_CTOR,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_X,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_Y,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ANGLE,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_SCALE,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_X,
            Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_Y,
            Aliases.EXTENDED_DRAWABLE_FORM_SET_DRAW_ORDER,
            Aliases.EXTENDED_DRAWABLE_FORM_SET_OPACITY,
            Aliases.EXTENDED_DEFORMER_FORM_SET_OPACITY,
            Aliases.EXTENDED_GLUE_FORM_SET_INTENSITY,
            EXTENDED_PART_FORM_SET_DRAW_ORDER,
            Aliases.EXTENDED_FLOAT_COLOR_SET_RGBA);

    /** Version-gated (Cubism 5.3.00+) selectors required to restore excluded CPartForm offscreen and CAliasForm properties. */
    static final Set<String> RESTORE_V53_ALIASES =
            Set.of(EXTENDED_PART_FORM_SET_OPACITY, EXTENDED_ALIAS_FORM_SET_DRAW_ORDER, EXTENDED_ALIAS_FORM_SET_OPACITY);

    record FormPoint(int xBits, int yBits) {}

    record ColorSnapshot(int rBits, int gBits, int bBits, int aBits) {}

    record RotationProperties(
            int originXBits, int originYBits, int angleBits, int scaleBits, boolean reflectX, boolean reflectY) {}

    record DrawableProperties(int drawOrder, int opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    record DeformerProperties(int opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    record GlueProperties(int intensityBits) {}

    record PartProperties(int drawOrder, Integer opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    record AliasProperties(int drawOrder, int opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    /**
     * Captures the complete property state of {@code form} using verified selectors.
     *
     * @param extended verified member resolver for the extended command slice
     * @param form non-null host {@code ACForm} instance
     * @return immutable snapshot of all point and non-vertex properties
     */
    static FormPropertySnapshot capture(final GeneratedCommandExtendedCallSites extended, final Object form) {
        Objects.requireNonNull(extended, "extended");
        Objects.requireNonNull(form, "form");
        final List<FormPoint> points = readFormPoints(extended, form);
        final RotationProperties rotation =
                extended.extendedRotationDeformerFormClass().isInstance(form)
                        ? new RotationProperties(
                                Float.floatToIntBits((Float) extended.extendedRotationDeformerFormGetOriginX()
                                        .invoke(form)),
                                Float.floatToIntBits((Float) extended.extendedRotationDeformerFormGetOriginY()
                                        .invoke(form)),
                                Float.floatToIntBits((Float) extended.extendedRotationDeformerFormGetAngle()
                                        .invoke(form)),
                                Float.floatToIntBits((Float) extended.extendedRotationDeformerFormGetScale()
                                        .invoke(form)),
                                (Boolean) extended.extendedRotationDeformerFormIsReflectX()
                                        .invoke(form),
                                (Boolean) extended.extendedRotationDeformerFormIsReflectY()
                                        .invoke(form))
                        : null;
        final DrawableProperties drawable = extended.extendedDrawableFormClass().isInstance(form)
                ? new DrawableProperties(
                        (Integer) extended.extendedDrawableFormGetDrawOrder().invoke(form),
                        Float.floatToIntBits((Float)
                                extended.extendedDrawableFormGetOpacity().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedDrawableFormGetMultiplyColor().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedDrawableFormGetScreenColor().invoke(form)))
                : null;
        final DeformerProperties deformer = extended.extendedDeformerFormClass().isInstance(form)
                ? new DeformerProperties(
                        Float.floatToIntBits((Float)
                                extended.extendedDeformerFormGetOpacity().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedDeformerFormGetMultiplyColor().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedDeformerFormGetScreenColor().invoke(form)))
                : null;
        final GlueProperties glue = extended.extendedGlueFormClass().isInstance(form)
                ? new GlueProperties(Float.floatToIntBits(
                        (Float) extended.extendedGlueFormGetIntensity().invoke(form)))
                : null;
        final PartProperties part = extended.extendedPartFormClass().isInstance(form)
                ? new PartProperties(
                        (Integer) extended.extendedPartFormGetDrawOrder().invoke(form),
                        extended.hasExtendedPartFormGetOpacity()
                                ? Float.floatToIntBits((Float)
                                        extended.extendedPartFormGetOpacity().invoke(form))
                                : null,
                        extended.hasExtendedPartFormGetMultiplyColor()
                                ? captureColor(
                                        extended,
                                        extended.extendedPartFormGetMultiplyColor()
                                                .invoke(form))
                                : null,
                        extended.hasExtendedPartFormGetScreenColor()
                                ? captureColor(
                                        extended,
                                        extended.extendedPartFormGetScreenColor()
                                                .invoke(form))
                                : null)
                : null;
        final AliasProperties alias = extended.hasExtendedAliasFormClass()
                        && extended.extendedAliasFormClass().isInstance(form)
                ? new AliasProperties(
                        (Integer) extended.extendedAliasFormGetDrawOrder().invoke(form),
                        Float.floatToIntBits(
                                (Float) extended.extendedAliasFormGetOpacity().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedAliasFormGetMultiplyColor().invoke(form)),
                        captureColor(
                                extended,
                                extended.extendedAliasFormGetScreenColor().invoke(form)))
                : null;
        return new FormPropertySnapshot(points, rotation, drawable, deformer, glue, part, alias);
    }

    /** Returns {@code true} if at least one point or typed form property was captured. */
    boolean hasAnyCapturedState() {
        return !points.isEmpty()
                || rotation != null
                || drawable != null
                || deformer != null
                || glue != null
                || part != null
                || alias != null;
    }

    /**
     * Compares this snapshot against {@code other} restricted to the requested {@code allowed}
     * properties. When {@code allowed} is empty, all properties are compared.
     *
     * @param other comparison snapshot
     * @param allowed property filter set (empty means all properties)
     * @return {@code true} when every included property matches bit-for-bit
     */
    boolean matchesForProperties(final FormPropertySnapshot other, final Set<Property> allowed) {
        if (other == null) {
            return false;
        }
        if (allowed == null || allowed.isEmpty()) {
            return equals(other);
        }
        if (allowed.contains(Property.POSITION)) {
            if (!points.equals(other.points)) {
                return false;
            }
            if ((rotation == null) != (other.rotation == null)) {
                return false;
            }
            if (rotation != null
                    && (rotation.originXBits != other.rotation.originXBits
                            || rotation.originYBits != other.rotation.originYBits)) {
                return false;
            }
        }
        if (rotation != null || other.rotation != null) {
            if (rotation == null || other.rotation == null) {
                return false;
            }
            if (allowed.contains(Property.ANGLE) && rotation.angleBits != other.rotation.angleBits) {
                return false;
            }
            if (allowed.contains(Property.SCALE) && rotation.scaleBits != other.rotation.scaleBits) {
                return false;
            }
            if (allowed.contains(Property.REFLECT_X) && rotation.reflectX != other.rotation.reflectX) {
                return false;
            }
            if (allowed.contains(Property.REFLECT_Y) && rotation.reflectY != other.rotation.reflectY) {
                return false;
            }
        }
        if (drawable != null || other.drawable != null) {
            if (drawable == null || other.drawable == null) {
                return false;
            }
            if (allowed.contains(Property.DRAW_ORDER) && drawable.drawOrder != other.drawable.drawOrder) {
                return false;
            }
            if (allowed.contains(Property.OPACITY) && drawable.opacityBits != other.drawable.opacityBits) {
                return false;
            }
            if (allowed.contains(Property.MULTIPLY_COLOR)
                    && !Objects.equals(drawable.multiplyColor, other.drawable.multiplyColor)) {
                return false;
            }
            if (allowed.contains(Property.SCREEN_COLOR)
                    && !Objects.equals(drawable.screenColor, other.drawable.screenColor)) {
                return false;
            }
        }
        if (deformer != null || other.deformer != null) {
            if (deformer == null || other.deformer == null) {
                return false;
            }
            if (allowed.contains(Property.OPACITY) && deformer.opacityBits != other.deformer.opacityBits) {
                return false;
            }
            if (allowed.contains(Property.MULTIPLY_COLOR)
                    && !Objects.equals(deformer.multiplyColor, other.deformer.multiplyColor)) {
                return false;
            }
            if (allowed.contains(Property.SCREEN_COLOR)
                    && !Objects.equals(deformer.screenColor, other.deformer.screenColor)) {
                return false;
            }
        }
        if (glue != null || other.glue != null) {
            if (glue == null || other.glue == null) {
                return false;
            }
            if (allowed.contains(Property.GLUE_INTENSITY) && glue.intensityBits != other.glue.intensityBits) {
                return false;
            }
        }
        if (part != null || other.part != null) {
            if (part == null || other.part == null) {
                return false;
            }
            if (allowed.contains(Property.DRAW_ORDER) && part.drawOrder != other.part.drawOrder) {
                return false;
            }
            if (allowed.contains(Property.OPACITY) && !Objects.equals(part.opacityBits, other.part.opacityBits)) {
                return false;
            }
            if (allowed.contains(Property.MULTIPLY_COLOR)
                    && !Objects.equals(part.multiplyColor, other.part.multiplyColor)) {
                return false;
            }
            if (allowed.contains(Property.SCREEN_COLOR) && !Objects.equals(part.screenColor, other.part.screenColor)) {
                return false;
            }
        }
        if (alias != null || other.alias != null) {
            if (alias == null || other.alias == null) {
                return false;
            }
            if (allowed.contains(Property.DRAW_ORDER) && alias.drawOrder != other.alias.drawOrder) {
                return false;
            }
            if (allowed.contains(Property.OPACITY) && alias.opacityBits != other.alias.opacityBits) {
                return false;
            }
            if (allowed.contains(Property.MULTIPLY_COLOR)
                    && !Objects.equals(alias.multiplyColor, other.alias.multiplyColor)) {
                return false;
            }
            if (allowed.contains(Property.SCREEN_COLOR)
                    && !Objects.equals(alias.screenColor, other.alias.screenColor)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Restores every property NOT listed in {@code allowed} back to the values recorded in this
     * snapshot.
     *
     * @param extended verified member resolver for the extended command slice
     * @param form host {@code ACForm} instance that was just blended
     * @param allowed non-empty set of properties permitted to change
     */
    void restoreExcludedProperties(
            final GeneratedCommandExtendedCallSites extended, final Object form, final Set<Property> allowed) {
        if (allowed == null || allowed.isEmpty()) {
            return;
        }
        if (!allowed.contains(Property.POSITION)) {
            if (rotation != null) {
                extended.extendedRotationDeformerFormSetOriginX()
                        .invoke(form, Float.intBitsToFloat(rotation.originXBits));
                extended.extendedRotationDeformerFormSetOriginY()
                        .invoke(form, Float.intBitsToFloat(rotation.originYBits));
            } else if (!points.isEmpty()) {
                restoreFormPoints(extended, form, points);
            }
        }
        if (rotation != null) {
            if (!allowed.contains(Property.ANGLE)) {
                extended.extendedRotationDeformerFormSetAngle().invoke(form, Float.intBitsToFloat(rotation.angleBits));
            }
            if (!allowed.contains(Property.SCALE)) {
                extended.extendedRotationDeformerFormSetScale().invoke(form, Float.intBitsToFloat(rotation.scaleBits));
            }
            if (!allowed.contains(Property.REFLECT_X)) {
                extended.extendedRotationDeformerFormSetReflectX().invoke(form, rotation.reflectX);
            }
            if (!allowed.contains(Property.REFLECT_Y)) {
                extended.extendedRotationDeformerFormSetReflectY().invoke(form, rotation.reflectY);
            }
        }
        if (drawable != null) {
            if (!allowed.contains(Property.DRAW_ORDER)) {
                extended.extendedDrawableFormSetDrawOrder().invoke(form, drawable.drawOrder);
            }
            if (!allowed.contains(Property.OPACITY)) {
                extended.extendedDrawableFormSetOpacity().invoke(form, Float.intBitsToFloat(drawable.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)) {
                restoreColor(
                        extended,
                        extended.extendedDrawableFormGetMultiplyColor().invoke(form),
                        drawable.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)) {
                restoreColor(
                        extended, extended.extendedDrawableFormGetScreenColor().invoke(form), drawable.screenColor);
            }
        }
        if (deformer != null) {
            if (!allowed.contains(Property.OPACITY)) {
                extended.extendedDeformerFormSetOpacity().invoke(form, Float.intBitsToFloat(deformer.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)) {
                restoreColor(
                        extended,
                        extended.extendedDeformerFormGetMultiplyColor().invoke(form),
                        deformer.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)) {
                restoreColor(
                        extended, extended.extendedDeformerFormGetScreenColor().invoke(form), deformer.screenColor);
            }
        }
        if (glue != null && !allowed.contains(Property.GLUE_INTENSITY)) {
            extended.extendedGlueFormSetIntensity().invoke(form, Float.intBitsToFloat(glue.intensityBits));
        }
        if (part != null) {
            if (!allowed.contains(Property.DRAW_ORDER)) {
                extended.extendedPartFormSetDrawOrder().invoke(form, part.drawOrder);
            }
            if (!allowed.contains(Property.OPACITY)
                    && part.opacityBits != null
                    && extended.hasExtendedPartFormSetOpacity()) {
                extended.extendedPartFormSetOpacity().invoke(form, Float.intBitsToFloat(part.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)
                    && part.multiplyColor != null
                    && extended.hasExtendedPartFormGetMultiplyColor()) {
                restoreColor(
                        extended, extended.extendedPartFormGetMultiplyColor().invoke(form), part.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)
                    && part.screenColor != null
                    && extended.hasExtendedPartFormGetScreenColor()) {
                restoreColor(extended, extended.extendedPartFormGetScreenColor().invoke(form), part.screenColor);
            }
        }
        if (alias != null) {
            if (!allowed.contains(Property.DRAW_ORDER)) {
                extended.extendedAliasFormSetDrawOrder().invoke(form, alias.drawOrder);
            }
            if (!allowed.contains(Property.OPACITY)) {
                extended.extendedAliasFormSetOpacity().invoke(form, Float.intBitsToFloat(alias.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)) {
                restoreColor(
                        extended, extended.extendedAliasFormGetMultiplyColor().invoke(form), alias.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)) {
                restoreColor(
                        extended, extended.extendedAliasFormGetScreenColor().invoke(form), alias.screenColor);
            }
        }
    }

    private static List<FormPoint> readFormPoints(final GeneratedCommandExtendedCallSites extended, final Object form) {
        final Object rawPoints = extended.extendedFormGetAllPointRef().invoke(form);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return List.of();
        }
        final List<FormPoint> snapshot = new ArrayList<>(pointRefs.size());
        for (Object pointRef : pointRefs) {
            if (pointRef == null) {
                continue;
            }
            final Object pos = extended.extendedPointRefGetPos().invoke(pointRef);
            if (pos == null) {
                continue;
            }
            final float x = (Float) extended.extendedVector2GetX().invoke(pos);
            final float y = (Float) extended.extendedVector2GetY().invoke(pos);
            snapshot.add(new FormPoint(Float.floatToIntBits(x), Float.floatToIntBits(y)));
        }
        return List.copyOf(snapshot);
    }

    private static void restoreFormPoints(
            final GeneratedCommandExtendedCallSites extended, final Object form, final List<FormPoint> expectedPoints) {
        final Object rawPoints = extended.extendedFormGetAllPointRef().invoke(form);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return;
        }
        int index = 0;
        for (Object pointRef : pointRefs) {
            if (pointRef == null || index >= expectedPoints.size()) {
                continue;
            }
            final FormPoint expected = expectedPoints.get(index++);
            final Object vec = extended.extendedVector2Ctor()
                    .construct(Float.intBitsToFloat(expected.xBits), Float.intBitsToFloat(expected.yBits));
            extended.extendedPointRefMoveToOnLocal().invoke(pointRef, vec, 1.0f);
        }
    }

    private static ColorSnapshot captureColor(final GeneratedCommandExtendedCallSites extended, final Object color) {
        if (color == null) {
            return null;
        }
        return new ColorSnapshot(
                Float.floatToIntBits((Float) extended.extendedFloatColorGetR().invoke(color)),
                Float.floatToIntBits((Float) extended.extendedFloatColorGetG().invoke(color)),
                Float.floatToIntBits((Float) extended.extendedFloatColorGetB().invoke(color)),
                Float.floatToIntBits((Float) extended.extendedFloatColorGetA().invoke(color)));
    }

    private static void restoreColor(
            final GeneratedCommandExtendedCallSites extended, final Object color, final ColorSnapshot expected) {
        if (color == null || expected == null) {
            return;
        }
        extended.extendedFloatColorSetRgba()
                .invoke(
                        color,
                        Float.intBitsToFloat(expected.rBits),
                        Float.intBitsToFloat(expected.gBits),
                        Float.intBitsToFloat(expected.bBits),
                        Float.intBitsToFloat(expected.aBits));
    }
}
