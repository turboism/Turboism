package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.mesh.SelectionMode;

/** SDK-only ordinary modeling tool. Callbacks run on the EDT without runtime locks held. */
@CubismEditor
public interface ModelingTool {
    /**
     * Plugin-local identity.
     *
     * @return the ID
     */
    String id();
    /**
     * User-visible tool label.
     *
     * @return the label
     */
    String label();
    /**
     * Normal icon's normalized plugin resource path.
     *
     * @return the icon resource path
     */
    String iconResourcePath();
    /**
     * Pressed icon; defaults to normal.
     *
     * @return the active icon resource path
     */
    default String activeIconResourcePath() {
        return iconResourcePath();
    }
    /**
     * Hover icon; defaults to normal.
     *
     * @return the roll over icon resource path
     */
    default String rollOverIconResourcePath() {
        return iconResourcePath();
    }
    /**
     * Selected icon; defaults to normal.
     *
     * @return the selected icon resource path
     */
    default String selectedIconResourcePath() {
        return iconResourcePath();
    }
    /**
     * Disabled icon; defaults to normal.
     *
     * @return the disabled icon resource path
     */
    default String disabledIconResourcePath() {
        return iconResourcePath();
    }
    /**
     * Disabled selected icon; defaults to normal.
     *
     * @return the disabled selected icon resource path
     */
    default String disabledSelectedIconResourcePath() {
        return iconResourcePath();
    }
    /**
     * Deterministic ordering key.
     *
     * @return the order
     */
    default int order() {
        return 0;
    }
    /**
     * Resolves the next stroke mode once, at primary press. The default is additive; modifier
     * precedence belongs to the contributing tool. Null also retains the additive default.
     *
     * @param shiftDown the shift down
     * @param controlDown the control down
     * @param altDown the alt down
     * @return the stroke selection mode
     */
    default SelectionMode strokeSelectionMode(boolean shiftDown, boolean controlDown, boolean altDown) {
        return SelectionMode.ADD;
    }
    /**
     * Activates with services that become invalid when this exact activation ends.
     *
     * @param context the context
     */
    void activate(ModelingToolContext context);
    /** Called after all activation-owned handles have been closed. */
    default void deactivate() {}
}
