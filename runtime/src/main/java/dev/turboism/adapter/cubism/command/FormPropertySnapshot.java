package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest.Property;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Full-fidelity immutable snapshot of a Cubism {@code ACForm} across vertex coordinates and all
 * non-vertex properties ({@code CRotationDeformerForm}, {@code ACDrawableForm},
 * {@code ACDeformerForm}, and {@code CGlueForm}).
 *
 * <p>All floating-point fields are stored as exact IEEE-754 bit patterns via
 * {@link Float#floatToIntBits(float)} so no-op detection and post-rollback readback verification
 * are exact and never silently skip non-vertex mutations or empty-point forms such as
 * {@code CGlueForm}.</p>
 */
record FormPropertySnapshot(
        List<FormPoint> points,
        RotationProperties rotation,
        DrawableProperties drawable,
        DeformerProperties deformer,
        GlueProperties glue) {

    /** Selectors required to capture a complete {@link FormPropertySnapshot}. */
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
            Aliases.EXTENDED_FLOAT_COLOR_GET_R,
            Aliases.EXTENDED_FLOAT_COLOR_GET_G,
            Aliases.EXTENDED_FLOAT_COLOR_GET_B,
            Aliases.EXTENDED_FLOAT_COLOR_GET_A);

    /** Additional selectors required to restore excluded properties when property filtering is active. */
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
            Aliases.EXTENDED_FLOAT_COLOR_SET_RGBA);

    record FormPoint(int xBits, int yBits) {}

    record ColorSnapshot(int rBits, int gBits, int bBits, int aBits) {}

    record RotationProperties(
            int originXBits, int originYBits, int angleBits, int scaleBits, boolean reflectX, boolean reflectY) {}

    record DrawableProperties(int drawOrder, int opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    record DeformerProperties(int opacityBits, ColorSnapshot multiplyColor, ColorSnapshot screenColor) {}

    record GlueProperties(int intensityBits) {}

    /**
     * Captures the complete property state of {@code form} using verified selectors.
     *
     * @param extended verified member resolver for the extended command slice
     * @param form non-null host {@code ACForm} instance
     * @return immutable snapshot of all point and non-vertex properties
     */
    static FormPropertySnapshot capture(final VerifiedMemberResolver extended, final Object form) {
        Objects.requireNonNull(extended, "extended");
        Objects.requireNonNull(form, "form");
        final List<FormPoint> points = readFormPoints(extended, form);
        final RotationProperties rotation = extended.isInstance(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_CLASS, form)
                ? new RotationProperties(
                        Float.floatToIntBits(
                                (Float) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_X, form)),
                        Float.floatToIntBits(
                                (Float) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_Y, form)),
                        Float.floatToIntBits(
                                (Float) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_ANGLE, form)),
                        Float.floatToIntBits(
                                (Float) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_GET_SCALE, form)),
                        (Boolean) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_X, form),
                        (Boolean) extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_Y, form))
                : null;
        final DrawableProperties drawable = extended.isInstance(Aliases.EXTENDED_DRAWABLE_FORM_CLASS, form)
                ? new DrawableProperties(
                        (Integer) extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_DRAW_ORDER, form),
                        Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_OPACITY, form)),
                        captureColor(
                                extended, extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_MULTIPLY_COLOR, form)),
                        captureColor(extended, extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_SCREEN_COLOR, form)))
                : null;
        final DeformerProperties deformer = extended.isInstance(Aliases.EXTENDED_DEFORMER_FORM_CLASS, form)
                ? new DeformerProperties(
                        Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_DEFORMER_FORM_GET_OPACITY, form)),
                        captureColor(
                                extended, extended.invoke(Aliases.EXTENDED_DEFORMER_FORM_GET_MULTIPLY_COLOR, form)),
                        captureColor(extended, extended.invoke(Aliases.EXTENDED_DEFORMER_FORM_GET_SCREEN_COLOR, form)))
                : null;
        final GlueProperties glue = extended.isInstance(Aliases.EXTENDED_GLUE_FORM_CLASS, form)
                ? new GlueProperties(
                        Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_GLUE_FORM_GET_INTENSITY, form)))
                : null;
        return new FormPropertySnapshot(points, rotation, drawable, deformer, glue);
    }

    /** Returns {@code true} if at least one point or typed form property was captured. */
    boolean hasAnyCapturedState() {
        return !points.isEmpty() || rotation != null || drawable != null || deformer != null || glue != null;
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
            final VerifiedMemberResolver extended, final Object form, final Set<Property> allowed) {
        if (allowed == null || allowed.isEmpty()) {
            return;
        }
        if (!allowed.contains(Property.POSITION)) {
            if (rotation != null) {
                extended.invoke(
                        Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_X,
                        form,
                        Float.intBitsToFloat(rotation.originXBits));
                extended.invoke(
                        Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_Y,
                        form,
                        Float.intBitsToFloat(rotation.originYBits));
            } else if (!points.isEmpty()) {
                restoreFormPoints(extended, form, points);
            }
        }
        if (rotation != null) {
            if (!allowed.contains(Property.ANGLE)) {
                extended.invoke(
                        Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_ANGLE,
                        form,
                        Float.intBitsToFloat(rotation.angleBits));
            }
            if (!allowed.contains(Property.SCALE)) {
                extended.invoke(
                        Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_SCALE,
                        form,
                        Float.intBitsToFloat(rotation.scaleBits));
            }
            if (!allowed.contains(Property.REFLECT_X)) {
                extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_X, form, rotation.reflectX);
            }
            if (!allowed.contains(Property.REFLECT_Y)) {
                extended.invoke(Aliases.EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_Y, form, rotation.reflectY);
            }
        }
        if (drawable != null) {
            if (!allowed.contains(Property.DRAW_ORDER)) {
                extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_SET_DRAW_ORDER, form, drawable.drawOrder);
            }
            if (!allowed.contains(Property.OPACITY)) {
                extended.invoke(
                        Aliases.EXTENDED_DRAWABLE_FORM_SET_OPACITY, form, Float.intBitsToFloat(drawable.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)) {
                restoreColor(
                        extended,
                        extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_MULTIPLY_COLOR, form),
                        drawable.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)) {
                restoreColor(
                        extended,
                        extended.invoke(Aliases.EXTENDED_DRAWABLE_FORM_GET_SCREEN_COLOR, form),
                        drawable.screenColor);
            }
        }
        if (deformer != null) {
            if (!allowed.contains(Property.OPACITY)) {
                extended.invoke(
                        Aliases.EXTENDED_DEFORMER_FORM_SET_OPACITY, form, Float.intBitsToFloat(deformer.opacityBits));
            }
            if (!allowed.contains(Property.MULTIPLY_COLOR)) {
                restoreColor(
                        extended,
                        extended.invoke(Aliases.EXTENDED_DEFORMER_FORM_GET_MULTIPLY_COLOR, form),
                        deformer.multiplyColor);
            }
            if (!allowed.contains(Property.SCREEN_COLOR)) {
                restoreColor(
                        extended,
                        extended.invoke(Aliases.EXTENDED_DEFORMER_FORM_GET_SCREEN_COLOR, form),
                        deformer.screenColor);
            }
        }
        if (glue != null && !allowed.contains(Property.GLUE_INTENSITY)) {
            extended.invoke(Aliases.EXTENDED_GLUE_FORM_SET_INTENSITY, form, Float.intBitsToFloat(glue.intensityBits));
        }
    }

    private static List<FormPoint> readFormPoints(final VerifiedMemberResolver extended, final Object form) {
        final Object rawPoints = extended.invoke(Aliases.EXTENDED_FORM_GET_ALL_POINT_REF, form);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return List.of();
        }
        final List<FormPoint> snapshot = new ArrayList<>(pointRefs.size());
        for (Object pointRef : pointRefs) {
            if (pointRef == null) {
                continue;
            }
            final Object pos = extended.invoke(Aliases.EXTENDED_POINT_REF_GET_POS, pointRef);
            if (pos == null) {
                continue;
            }
            final float x = (Float) extended.invoke(Aliases.EXTENDED_VECTOR2_GET_X, pos);
            final float y = (Float) extended.invoke(Aliases.EXTENDED_VECTOR2_GET_Y, pos);
            snapshot.add(new FormPoint(Float.floatToIntBits(x), Float.floatToIntBits(y)));
        }
        return List.copyOf(snapshot);
    }

    private static void restoreFormPoints(
            final VerifiedMemberResolver extended, final Object form, final List<FormPoint> expectedPoints) {
        final Object rawPoints = extended.invoke(Aliases.EXTENDED_FORM_GET_ALL_POINT_REF, form);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return;
        }
        int index = 0;
        for (Object pointRef : pointRefs) {
            if (pointRef == null || index >= expectedPoints.size()) {
                continue;
            }
            final FormPoint expected = expectedPoints.get(index++);
            final Object vec = extended.construct(
                    Aliases.EXTENDED_VECTOR2_CTOR,
                    Float.intBitsToFloat(expected.xBits),
                    Float.intBitsToFloat(expected.yBits));
            extended.invoke(Aliases.EXTENDED_POINT_REF_MOVE_TO_ON_LOCAL, pointRef, vec, 1.0f);
        }
    }

    private static ColorSnapshot captureColor(final VerifiedMemberResolver extended, final Object color) {
        if (color == null) {
            return null;
        }
        return new ColorSnapshot(
                Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_FLOAT_COLOR_GET_R, color)),
                Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_FLOAT_COLOR_GET_G, color)),
                Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_FLOAT_COLOR_GET_B, color)),
                Float.floatToIntBits((Float) extended.invoke(Aliases.EXTENDED_FLOAT_COLOR_GET_A, color)));
    }

    private static void restoreColor(
            final VerifiedMemberResolver extended, final Object color, final ColorSnapshot expected) {
        if (color == null || expected == null) {
            return;
        }
        extended.invoke(
                Aliases.EXTENDED_FLOAT_COLOR_SET_RGBA,
                color,
                Float.intBitsToFloat(expected.rBits),
                Float.intBitsToFloat(expected.gBits),
                Float.intBitsToFloat(expected.bBits),
                Float.intBitsToFloat(expected.aBits));
    }
}
