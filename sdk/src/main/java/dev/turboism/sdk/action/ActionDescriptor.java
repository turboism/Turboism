package dev.turboism.sdk.action;

import java.util.Objects;
import java.util.Optional;

/**
 * One registered plugin action as exposed by {@link ActionCatalogService}.
 *
 * @param pluginId identity of the plugin that owns the action's registry
 * @param actionId framework-unique action id within the owning plugin's registry
 * @param label user-facing action label as supplied by the owning plugin; localization is
 *     the owning plugin's responsibility
 * @param defaultShortcut the action's declared default shortcut, or empty when unbound
 * @param scope invocation scope declaring whether this action is a global command or an
 *     internal panel widget callback
 */
public record ActionDescriptor(
        String pluginId, String actionId, String label, Optional<String> defaultShortcut, ActionScope scope) {

    /**
     * Creates a new {@code ActionDescriptor} instance.
     *
     * @param pluginId the plugin ID
     * @param actionId the action ID
     * @param label the label
     * @param defaultShortcut the default shortcut
     * @param scope the invocation scope
     */
    public ActionDescriptor {
        pluginId = requireText(pluginId, "pluginId");
        actionId = requireText(actionId, "actionId");
        label = requireText(label, "label");
        defaultShortcut = Objects.requireNonNull(defaultShortcut, "defaultShortcut");
        scope = Objects.requireNonNull(scope, "scope");
    }

    /**
     * Creates a new {@code ActionDescriptor} with the default {@link ActionScope#GLOBAL_COMMAND}
     * scope for backwards compatibility.
     *
     * @param pluginId the plugin ID
     * @param actionId the action ID
     * @param label the label
     * @param defaultShortcut the default shortcut
     */
    public ActionDescriptor(
            final String pluginId, final String actionId, final String label, final Optional<String> defaultShortcut) {
        this(pluginId, actionId, label, defaultShortcut, ActionScope.GLOBAL_COMMAND);
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
