package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;

/** Test-only factory for constructing package-private permission-checked wrappers. */
public final class PermissionCheckedTestWrappers {

    private PermissionCheckedTestWrappers() {}

    public static AnimationAttribute wrapAnimationAttribute(
            final PermissionCheckedFacadeSupport facade, final AnimationAttribute delegate) {
        return new PermissionCheckedAnimationAttribute(facade, delegate);
    }

    public static ArtPath wrapArtPath(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final ArtPath delegate) {
        return new PermissionCheckedArtPath(facade, wrapperOwner, delegate);
    }

    public static Deformer wrapDeformer(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final Deformer delegate) {
        return new PermissionCheckedDeformer(facade, wrapperOwner, delegate);
    }

    public static WarpDeformer wrapWarpDeformer(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final WarpDeformer delegate) {
        return new PermissionCheckedWarpDeformer(facade, wrapperOwner, delegate);
    }

    public static RotationDeformer wrapRotationDeformer(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final RotationDeformer delegate) {
        return new PermissionCheckedRotationDeformer(facade, wrapperOwner, delegate);
    }

    public static Drawable wrapDrawable(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final Drawable delegate) {
        return new PermissionCheckedDrawable(facade, wrapperOwner, delegate);
    }

    public static Part wrapPart(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final Part delegate) {
        return new PermissionCheckedPart(facade, wrapperOwner, delegate);
    }

    public static Parameter wrapParameter(final PermissionCheckedFacadeSupport facade, final Parameter delegate) {
        return new PermissionCheckedParameter(facade, delegate);
    }

    public static ParameterGroup wrapParameterGroup(
            final PermissionCheckedFacadeSupport facade, final ParameterGroup delegate) {
        return new PermissionCheckedParameterGroup(facade, delegate);
    }
}
