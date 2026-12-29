package dev.turboism.keybinding;

import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.ui.action.RuntimeActionCatalogService;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Enumerates globally invocable plugin actions from {@link RuntimeEditorUiActionRouter} into
 * {@link KeybindingTable.PluginRow} entries, skipping {@link ActionScope#INTERNAL_WIDGET}
 * callbacks so panel-internal widgets never enter the keybinding table or claim shortcut slots.
 */
final class KeybindingPluginActionScanner {

    /** Plugin rows plus the live runtime registries seen during enumeration. */
    record PluginScan(Map<String, KeybindingTable.PluginRow> rows, Set<RuntimeActionRegistry> registries) {}

    private KeybindingPluginActionScanner() {}

    static PluginScan scan(
            final RuntimeEditorUiActionRouter actionRouter,
            final Function<String, String> pluginNames,
            final Consumer<String> diagnostic,
            final Consumer<RuntimeActionRegistry> onLiveRegistry) {
        final Map<String, KeybindingTable.PluginRow> rows = new TreeMap<>();
        final Set<RuntimeActionRegistry> live = new HashSet<>();
        actionRouter.snapshot().forEach((pluginId, registries) -> {
            if (registries.isEmpty()) {
                return;
            }
            final ActionRegistry registry = registries.get(registries.size() - 1);
            if (!(registry instanceof RuntimeActionRegistry runtime)) {
                return;
            }
            live.add(runtime);
            onLiveRegistry.accept(runtime);
            runtime.snapshot().forEach((actionId, action) -> {
                if (RuntimeActionCatalogService.scopeOf(action) != ActionScope.GLOBAL_COMMAND) {
                    return;
                }
                final String key = KeybindingTable.pluginRowKey(pluginId, actionId);
                rows.put(
                        key,
                        new KeybindingTable.PluginRow(
                                key,
                                pluginId,
                                actionId,
                                pluginNames.apply(pluginId),
                                action.label(),
                                declaredStroke(action, diagnostic)));
            });
        });
        return new PluginScan(rows, live);
    }

    private static String declaredStroke(final ActionRegistry.Action action, final Consumer<String> diagnostic) {
        try {
            return action.defaultShortcut().map(KeyStrokeCodec::display).orElse("");
        } catch (RuntimeException invalid) {
            diagnostic.accept("keybindings: invalid declared default shortcut on action " + action.id());
            return "";
        }
    }
}
