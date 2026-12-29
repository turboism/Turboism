package dev.turboism.sdk.action;

/**
 * Declares the invocation surface of a registered plugin {@link ActionRegistry.Action}.
 *
 * <p>Global entry points such as the Command Palette and Keybinding settings surface only
 * {@link #GLOBAL_COMMAND} actions. Panel-internal widget callbacks that require a
 * {@link UiActionEvent} from a host-rendered {@link dev.turboism.sdk.ui.PanelView} declare
 * {@link #INTERNAL_WIDGET} so they remain routable from their panel without polluting global
 * command lists or keybinding tables.</p>
 */
public enum ActionScope {
    /**
     * Independently invocable user command surfaced in global entry points such as the Command
     * Palette and Keybinding settings.
     */
    GLOBAL_COMMAND,

    /**
     * Internal panel widget callback driven by a panel-originated {@link UiActionEvent}; excluded
     * from global command lists, keybinding tables, and direct contextless catalog invocation.
     */
    INTERNAL_WIDGET
}
