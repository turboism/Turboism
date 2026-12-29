package dev.turboism.sdk.action;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Enumerates and invokes actions registered by plugins through {@link ActionRegistry}.
 *
 * <p>The catalog is a detached point-in-time view of every plugin's action registry,
 * keyed by owning plugin id. Both enumeration and invocation require the caller to hold
 * {@code turboism.action.invoke}; without it enumeration returns an empty list and
 * invocation is refused. Handlers always run on the owning plugin's scheduler.</p>
 */
public interface ActionCatalogService {

    /**
     * Effective shortcut metadata for a single plugin action or host {@link EditorCommand}.
     *
     * @param effectiveShortcut canonical effective shortcut text when bound and enabled, or empty
     *     when unbound or disabled
     * @param disabled {@code true} when the user explicitly disabled this row in the keybinding
     *     table
     * @param keybindingRowId stable row identifier in the runtime keybinding table, or empty if no
     *     backing row exists
     */
    record ShortcutInfo(Optional<String> effectiveShortcut, boolean disabled, Optional<String> keybindingRowId) {

        /**
         * Creates a new {@code ShortcutInfo} instance.
         *
         * @param effectiveShortcut effective shortcut text or empty
         * @param disabled whether the binding is explicitly disabled
         * @param keybindingRowId backing keybinding row identifier or empty
         */
        public ShortcutInfo {
            effectiveShortcut = effectiveShortcut == null
                    ? Optional.empty()
                    : effectiveShortcut.map(String::trim).filter(text -> !text.isEmpty());
            keybindingRowId = keybindingRowId == null
                    ? Optional.empty()
                    : keybindingRowId.map(String::trim).filter(text -> !text.isEmpty());
        }
    }

    /**
     * Detached point-in-time snapshot of effective shortcuts from the runtime keybinding authority.
     *
     * @param actionShortcuts map from {@code pluginId + "\0" + actionId} (see {@link #actionKey})
     *     to effective shortcut info
     * @param commandShortcuts map from {@link EditorCommand} to effective shortcut info for host
     *     commands present in the native shortcut catalog
     */
    record ShortcutSnapshot(
            Map<String, ShortcutInfo> actionShortcuts, Map<EditorCommand, ShortcutInfo> commandShortcuts) {

        /** Empty shortcut snapshot with no plugin action or host command entries. */
        public static final ShortcutSnapshot EMPTY = new ShortcutSnapshot(Map.of(), Map.of());

        /**
         * Creates a new {@code ShortcutSnapshot} instance.
         *
         * @param actionShortcuts action shortcut lookup map
         * @param commandShortcuts host command shortcut lookup map
         */
        public ShortcutSnapshot {
            actionShortcuts = actionShortcuts == null ? Map.of() : Map.copyOf(actionShortcuts);
            commandShortcuts = commandShortcuts == null ? Map.of() : Map.copyOf(commandShortcuts);
        }

        /**
         * Builds the canonical lookup key for {@link #actionShortcuts()}.
         *
         * @param pluginId owning plugin id
         * @param actionId action id within the plugin
         * @return composite key
         */
        public static String actionKey(final String pluginId, final String actionId) {
            return Objects.requireNonNull(pluginId, "pluginId") + '\0' + Objects.requireNonNull(actionId, "actionId");
        }

        /**
         * Returns the shortcut metadata for the given plugin action, if present in the snapshot.
         *
         * @param pluginId owning plugin id
         * @param actionId action id within the plugin
         * @return shortcut metadata if present
         */
        public Optional<ShortcutInfo> forAction(final String pluginId, final String actionId) {
            if (pluginId == null || actionId == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(actionShortcuts.get(actionKey(pluginId, actionId)));
        }

        /**
         * Returns the shortcut metadata for the given host {@link EditorCommand}, if present in
         * the snapshot.
         *
         * @param command host editor command
         * @return shortcut metadata if present
         */
        public Optional<ShortcutInfo> forCommand(final EditorCommand command) {
            return command == null ? Optional.empty() : Optional.ofNullable(commandShortcuts.get(command));
        }
    }

    /**
     * Returns a detached snapshot of every registered action, in registration order.
     *
     * @return the registered action descriptors; empty when nothing is registered or the
     *     caller lacks {@code turboism.action.invoke}
     */
    List<ActionDescriptor> actions();

    /**
     * Routes {@code actionId} on {@code pluginId}'s registry to its handler.
     *
     * <p>A missing plugin or action id is a silent no-op, matching the runtime action
     * router's semantics. Invocation carries no UI or selection context.</p>
     *
     * @param pluginId owner of the action's registry
     * @param actionId the action to invoke
     * @throws dev.turboism.sdk.permission.CubismPermissionException when the caller lacks
     *     {@code turboism.action.invoke}
     * @throws IllegalArgumentException when the target action is scoped to
     *     {@link ActionScope#INTERNAL_WIDGET} and cannot be invoked without a panel UI event
     */
    void invoke(String pluginId, String actionId);

    /**
     * Returns a detached point-in-time snapshot of effective keyboard shortcuts from the runtime
     * keybinding authority for plugin actions and mapped host {@link EditorCommand}s.
     *
     * @return the effective shortcut snapshot; {@link ShortcutSnapshot#EMPTY} when unavailable or
     *     when the caller lacks {@code turboism.action.invoke}
     */
    default ShortcutSnapshot shortcuts() {
        return ShortcutSnapshot.EMPTY;
    }

    /**
     * Registers a read-only listener notified whenever effective keyboard shortcuts change.
     *
     * <p>Listeners are invoked without polling whenever bindings are modified, disabled, reset,
     * imported, or when action/native catalogs update. Callers should unregister via the returned
     * {@link Registration} when no longer needed.</p>
     *
     * @param listener callback to invoke on shortcut changes
     * @return registration handle that unsubscribes when closed; no-op when unavailable or when
     *     the caller lacks {@code turboism.action.invoke}
     */
    default Registration subscribeShortcutChanges(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }

    /**
     * Requests the host shell to open the Keybindings window focused on a specific row or fallback
     * filter query.
     *
     * @param keybindingRowId optional stable row identifier from
     *     {@link ShortcutInfo#keybindingRowId()}, or {@code null}/blank when no exact row is known
     * @param fallbackQuery optional command or action label used to pre-filter the Keybindings
     *     window when {@code keybindingRowId} is absent or not found
     * @return {@code true} if the Keybindings window open request was dispatched, {@code false} if
     *     unavailable or if the caller lacks {@code turboism.action.invoke}
     */
    default boolean openKeybindings(final String keybindingRowId, final String fallbackQuery) {
        return false;
    }

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed service that enumerates and invokes nothing.
     *
     * @return the unavailable
     */
    static ActionCatalogService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements ActionCatalogService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<ActionDescriptor> actions() {
            return List.of();
        }

        @Override
        public void invoke(final String pluginId, final String actionId) {}
    }
}
