package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Part;

/**
 * Override-based lifecycle hooks for Cubism parts.
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.PartNameEvent},
 *     {@link dev.turboism.sdk.cubism.event.PartOpacityEvent},
 *     {@link dev.turboism.sdk.cubism.modeling.PartVisibilityEvent}, and
 *     {@link dev.turboism.sdk.cubism.modeling.PartLockEvent} via {@code EventBus} instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface PartHooks {

    /**
     * Runs before a part rename; the returned name is passed to the next hook and the final name
     * is sent to the native call.
     *
     * @param part the part
     * @param name the name
     * @return the before set part name
     */
    default String beforeSetPartName(final Part part, final String name) {
        return name;
    }

    /**
     * Runs only when the part name actually changed.
     *
     * @param part the part
     * @param oldName the old name
     * @param newName the new name
     */
    default void onPartNameChanged(final Part part, final String oldName, final String newName) {}

    /**
     * Runs after the rename completed with the name that was applied.
     *
     * @param part the part
     * @param name the name
     */
    default void afterSetPartName(final Part part, final String name) {}

    /**
     * Runs before a part opacity write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param part the part
     * @param opacity the opacity
     * @return the before set part opacity
     */
    default float beforeSetPartOpacity(final Part part, final float opacity) {
        return opacity;
    }

    /**
     * Runs only when the part opacity actually changed.
     *
     * @param part the part
     * @param oldOpacity the old opacity
     * @param newOpacity the new opacity
     */
    default void onPartOpacityChanged(final Part part, final float oldOpacity, final float newOpacity) {}

    /**
     * Runs after the opacity write completed with the value that was applied.
     *
     * @param part the part
     * @param opacity the opacity
     */
    default void afterSetPartOpacity(final Part part, final float opacity) {}

    /**
     * Runs before a part visibility write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param part the part
     * @param visible the visible
     * @return the before set part visible
     */
    default boolean beforeSetPartVisible(final Part part, final boolean visible) {
        return visible;
    }

    /**
     * Runs only when the part visibility actually changed.
     *
     * @param part the part
     * @param oldVisible the old visible
     * @param newVisible the new visible
     */
    default void onPartVisibilityChanged(final Part part, final boolean oldVisible, final boolean newVisible) {}

    /**
     * Runs after the visibility write completed with the value that was applied.
     *
     * @param part the part
     * @param visible the visible
     */
    default void afterSetPartVisible(final Part part, final boolean visible) {}

    /**
     * Runs before a part lock-state write; the returned value is passed to the next hook and the
     * final value is sent to the native call.
     *
     * @param part the part
     * @param locked the locked
     * @return the before set part locked
     */
    default boolean beforeSetPartLocked(final Part part, final boolean locked) {
        return locked;
    }

    /**
     * Runs only when the part lock-state actually changed.
     *
     * @param part the part
     * @param oldLocked the old locked
     * @param newLocked the new locked
     */
    default void onPartLockChanged(final Part part, final boolean oldLocked, final boolean newLocked) {}

    /**
     * Runs after the lock-state write completed with the value that was applied.
     *
     * @param part the part
     * @param locked the locked
     */
    default void afterSetPartLocked(final Part part, final boolean locked) {}
}
