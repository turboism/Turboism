package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;

/**
 * Override-based lifecycle hooks for ArtMesh authoring writes.
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.DrawableOpacityEvent},
 *     {@link dev.turboism.sdk.cubism.event.DrawableVisibilityEvent},
 *     {@link dev.turboism.sdk.cubism.event.DrawableLockEvent}, and
 *     {@link dev.turboism.sdk.cubism.event.DrawableGeometryEvent} via {@code EventBus} instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface DrawableHooks {
    /**
     * Runs before an ArtMesh opacity write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param drawable the drawable
     * @param opacity the opacity
     * @return the before set drawable opacity
     */
    default float beforeSetDrawableOpacity(final Drawable drawable, final float opacity) {
        return opacity;
    }
    /**
     * Runs only when the ArtMesh opacity actually changed.
     *
     * @param drawable the drawable
     * @param oldOpacity the old opacity
     * @param newOpacity the new opacity
     */
    default void onDrawableOpacityChanged(final Drawable drawable, final float oldOpacity, final float newOpacity) {}
    /**
     * Runs after the opacity write completed with the value that was applied.
     *
     * @param drawable the drawable
     * @param opacity the opacity
     */
    default void afterSetDrawableOpacity(final Drawable drawable, final float opacity) {}

    /**
     * Runs before an ArtMesh visibility write; the returned value is passed to the next hook and
     * the final value is sent to the native call.
     *
     * @param drawable the drawable
     * @param visible the visible
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean beforeSetDrawableVisible(final Drawable drawable, final boolean visible) {
        return visible;
    }
    /**
     * Runs only when the ArtMesh visibility actually changed.
     *
     * @param drawable the drawable
     * @param oldVisible the old visible
     * @param newVisible the new visible
     */
    default void onDrawableVisibilityChanged(
            final Drawable drawable, final boolean oldVisible, final boolean newVisible) {}
    /**
     * Runs after the visibility write completed with the value that was applied.
     *
     * @param drawable the drawable
     * @param visible the visible
     */
    default void afterSetDrawableVisible(final Drawable drawable, final boolean visible) {}

    /**
     * Runs before an ArtMesh lock write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param drawable the drawable
     * @param locked the locked
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean beforeSetDrawableLocked(final Drawable drawable, final boolean locked) {
        return locked;
    }
    /**
     * Runs only when the ArtMesh lock state actually changed.
     *
     * @param drawable the drawable
     * @param oldLocked the old locked
     * @param newLocked the new locked
     */
    default void onDrawableLockChanged(final Drawable drawable, final boolean oldLocked, final boolean newLocked) {}
    /**
     * Runs after the lock write completed with the value that was applied.
     *
     * @param drawable the drawable
     * @param locked the locked
     */
    default void afterSetDrawableLocked(final Drawable drawable, final boolean locked) {}

    /**
     * Runs before an ArtMesh geometry replacement; the returned geometry is passed to the next
     * hook and the final geometry is committed as one Editor operation.
     *
     * @param drawable the drawable
     * @param geometry the geometry
     * @return the before replace drawable geometry
     */
    default ArtMeshGeometry beforeReplaceDrawableGeometry(final Drawable drawable, final ArtMeshGeometry geometry) {
        return geometry;
    }
    /**
     * Runs only when the ArtMesh geometry actually changed.
     *
     * @param drawable the drawable
     * @param oldGeometry the old geometry
     * @param newGeometry the new geometry
     */
    default void onDrawableGeometryChanged(
            final Drawable drawable, final ArtMeshGeometry oldGeometry, final ArtMeshGeometry newGeometry) {}
    /**
     * Runs after the geometry replacement completed with the geometry that was applied.
     *
     * @param drawable the drawable
     * @param geometry the geometry
     */
    default void afterReplaceDrawableGeometry(final Drawable drawable, final ArtMeshGeometry geometry) {}
}
