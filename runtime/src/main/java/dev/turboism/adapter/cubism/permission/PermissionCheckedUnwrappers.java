package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;

/** Package-private unwrappers validating ownership of permission-checked model handles. */
final class PermissionCheckedUnwrappers {

    private PermissionCheckedUnwrappers() {}

    static Part unwrapPart(final Object expectedOwner, final Part value) {
        if (value == null) return null;
        if (!(value instanceof PermissionCheckedPart checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Part belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    static AnimationAttribute unwrapAnimationAttribute(final Object expectedOwner, final AnimationAttribute value) {
        if (!(value instanceof PermissionCheckedAnimationAttribute checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Animation attribute belongs to another Cubism facade");
        }
        return checked.delegate;
    }

    static Drawable unwrapDrawable(final Drawable value) {
        if (!(value instanceof PermissionCheckedDrawable checked)) {
            throw new IllegalArgumentException("Drawable belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    static Deformer unwrapDeformer(final Object expectedOwner, final Deformer value) {
        if (value instanceof PermissionCheckedWarpDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.warp;
        }
        if (value instanceof PermissionCheckedRotationDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.rotation;
        }
        if (value instanceof PermissionCheckedDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.delegate;
        }
        throw new IllegalArgumentException("Deformer belongs to another Cubism facade or model generation");
    }
}
