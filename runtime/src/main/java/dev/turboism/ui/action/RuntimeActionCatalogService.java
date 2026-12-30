package dev.turboism.ui.action;

import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

/**
 * Plugin-facing view of the shared {@link RuntimeEditorUiActionRouter} catalog: enumerates
 * every registered action and routes invocation back through the router.
 *
 * <p>All operations are gated by {@code turboism.action.invoke} held by the catalog's
 * owner. Enumeration is a detached point-in-time snapshot and follows the router's
 * last-registry-per-owner semantics; invocation carries no UI or selection context and is
 * audited to the calling plugin's log before routing.</p>
 */
public final class RuntimeActionCatalogService implements ActionCatalogService {

    private static final Map<String, EditorCommand> COMMANDS_BY_ID = buildCommandsById();

    private final String callerPluginId;
    private final RuntimeEditorUiActionRouter actionRouter;
    private final CubismPermissionGate permissionGate;
    private final PluginLogger logger;
    private final KeybindingService keybindingService;
    private final BiPredicate<String, String> keybindingsOpener;
    private final DisposableScope disposableScope;
    private final PluginEventOwnerKey eventOwner;

    /**
     * Creates a new {@code RuntimeActionCatalogService} instance without keybinding synchronization.
     *
     * @param callerPluginId the caller plugin id
     * @param actionRouter the action router
     * @param permissionGate the permission gate
     * @param logger the logger
     */
    public RuntimeActionCatalogService(
            final String callerPluginId,
            final RuntimeEditorUiActionRouter actionRouter,
            final CubismPermissionGate permissionGate,
            final PluginLogger logger) {
        this(callerPluginId, actionRouter, permissionGate, logger, null, null, null, null);
    }

    /**
     * Creates a new {@code RuntimeActionCatalogService} instance backed by the runtime
     * {@link KeybindingService} and an optional controlled opener for the Keybindings window.
     *
     * @param callerPluginId the caller plugin id
     * @param actionRouter the action router
     * @param permissionGate the permission gate
     * @param logger the logger
     * @param keybindingService optional runtime keybinding authority
     * @param keybindingsOpener optional callback {@code (rowId, fallbackQuery) -> opened}
     */
    public RuntimeActionCatalogService(
            final String callerPluginId,
            final RuntimeEditorUiActionRouter actionRouter,
            final CubismPermissionGate permissionGate,
            final PluginLogger logger,
            final KeybindingService keybindingService,
            final BiPredicate<String, String> keybindingsOpener) {
        this(callerPluginId, actionRouter, permissionGate, logger, keybindingService, keybindingsOpener, null, null);
    }

    /**
     * Creates a new {@code RuntimeActionCatalogService} instance backed by the runtime
     * {@link KeybindingService}, an optional controlled opener for the Keybindings window, and
     * plugin lifecycle/event-ownership bindings for shortcut-change subscriptions.
     *
     * @param callerPluginId the caller plugin id
     * @param actionRouter the action router
     * @param permissionGate the permission gate
     * @param logger the logger
     * @param keybindingService optional runtime keybinding authority
     * @param keybindingsOpener optional callback {@code (rowId, fallbackQuery) -> opened}
     * @param disposableScope optional plugin disposable scope owning shortcut-change subscriptions
     * @param eventOwner optional plugin event owner key for broker-isolated shortcut notifications
     */
    public RuntimeActionCatalogService(
            final String callerPluginId,
            final RuntimeEditorUiActionRouter actionRouter,
            final CubismPermissionGate permissionGate,
            final PluginLogger logger,
            final KeybindingService keybindingService,
            final BiPredicate<String, String> keybindingsOpener,
            final DisposableScope disposableScope,
            final PluginEventOwnerKey eventOwner) {
        this.callerPluginId = Objects.requireNonNull(callerPluginId, "callerPluginId");
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
        this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.keybindingService = keybindingService;
        this.keybindingsOpener = keybindingsOpener;
        this.disposableScope = disposableScope;
        this.eventOwner = eventOwner;
    }

    @Override
    public List<ActionDescriptor> actions() {
        if (!permissionGate.hasPermission(PermissionIds.TURBOISM_ACTION_INVOKE)) {
            return List.of();
        }
        final List<ActionDescriptor> descriptors = new ArrayList<>();
        actionRouter.snapshot().forEach((pluginId, registries) -> {
            if (registries.isEmpty()) {
                return;
            }
            final ActionRegistry registry = registries.get(registries.size() - 1);
            if (!(registry instanceof RuntimeActionRegistry runtimeRegistry)) {
                return;
            }
            runtimeRegistry.snapshot().forEach((actionId, action) -> {
                final String label = labelOf(action, actionId);
                descriptors.add(
                        new ActionDescriptor(pluginId, actionId, label, action.defaultShortcut(), scopeOf(action)));
            });
        });
        return List.copyOf(descriptors);
    }

    @Override
    public void invoke(final String pluginId, final String actionId) {
        permissionGate.require(PermissionIds.TURBOISM_ACTION_INVOKE, "action-catalog.invoke");
        final ActionRegistry.Action target = findAction(pluginId, actionId);
        if (target != null && scopeOf(target) == ActionScope.INTERNAL_WIDGET) {
            logger.warn("action-catalog: refused direct invocation of internal widget action "
                    + pluginId
                    + "/"
                    + actionId
                    + " by "
                    + callerPluginId);
            throw new IllegalArgumentException(
                    "Action '" + pluginId + "/" + actionId + "' is an internal panel widget callback");
        }
        logger.info("action-catalog: " + callerPluginId + " invoked " + pluginId + "/" + actionId);
        actionRouter.invoke(pluginId, actionId);
    }

    @Override
    public ShortcutSnapshot shortcuts() {
        if (keybindingService == null || !permissionGate.hasPermission(PermissionIds.TURBOISM_ACTION_INVOKE)) {
            return ShortcutSnapshot.EMPTY;
        }
        final Map<String, ShortcutInfo> actionShortcuts = new LinkedHashMap<>();
        final Map<EditorCommand, ShortcutInfo> commandShortcuts = new EnumMap<>(EditorCommand.class);
        for (final KeybindingService.Row row : keybindingService.snapshot()) {
            final Optional<String> effective =
                    row.disabled() || row.effectiveStroke().isBlank()
                            ? Optional.empty()
                            : Optional.of(row.effectiveStroke());
            final ShortcutInfo info = new ShortcutInfo(effective, row.disabled(), Optional.of(row.id()));
            if (row.scope() == KeybindingService.Scope.PLUGIN) {
                if (!row.pluginId().isBlank() && !row.actionId().isBlank()) {
                    actionShortcuts.put(ShortcutSnapshot.actionKey(row.pluginId(), row.actionId()), info);
                }
            } else if (row.scope() == KeybindingService.Scope.NATIVE
                    && !row.editorCommandId().isBlank()) {
                final EditorCommand command = COMMANDS_BY_ID.get(row.editorCommandId());
                if (command != null) {
                    commandShortcuts.putIfAbsent(command, info);
                }
            }
        }
        return new ShortcutSnapshot(actionShortcuts, commandShortcuts);
    }

    private static Map<String, EditorCommand> buildCommandsById() {
        final Map<String, EditorCommand> map = new LinkedHashMap<>();
        for (final EditorCommand command : EditorCommand.values()) {
            map.put(command.id(), command);
        }
        return Map.copyOf(map);
    }

    @Override
    public Registration subscribeShortcutChanges(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        if (keybindingService == null
                || !permissionGate.hasPermission(PermissionIds.TURBOISM_ACTION_INVOKE)
                || (disposableScope != null && disposableScope.isSealed())) {
            return () -> {};
        }
        final Registration underlying;
        if (eventOwner != null && keybindingService instanceof OwnedKeybindingListenerSource ownedSource) {
            try {
                underlying = ownedSource.listen(eventOwner, listener);
            } catch (IllegalStateException retired) {
                if (disposableScope != null && disposableScope.isSealed()) {
                    return () -> {};
                }
                throw retired;
            }
        } else {
            underlying = keybindingService.listen(listener);
        }
        if (disposableScope == null) {
            return underlying;
        }
        final AtomicBoolean closed = new AtomicBoolean();
        final Registration idempotent = () -> {
            if (closed.compareAndSet(false, true)) {
                underlying.close();
            }
        };
        final Registration adopted;
        try {
            adopted = disposableScope.register(idempotent);
        } catch (RuntimeException fenced) {
            idempotent.close();
            return () -> {};
        }
        return () -> {
            idempotent.close();
            adopted.close();
        };
    }

    @Override
    public boolean openKeybindings(final String keybindingRowId, final String fallbackQuery) {
        if (keybindingsOpener == null || !permissionGate.hasPermission(PermissionIds.TURBOISM_ACTION_INVOKE)) {
            return false;
        }
        return keybindingsOpener.test(keybindingRowId, fallbackQuery);
    }

    private ActionRegistry.Action findAction(final String pluginId, final String actionId) {
        if (pluginId == null || pluginId.isBlank() || actionId == null || actionId.isBlank()) {
            return null;
        }
        final List<ActionRegistry> registries = actionRouter.snapshot().get(pluginId);
        if (registries == null || registries.isEmpty()) {
            return null;
        }
        final ActionRegistry registry = registries.get(registries.size() - 1);
        if (!(registry instanceof RuntimeActionRegistry runtimeRegistry)) {
            return null;
        }
        return runtimeRegistry.snapshot().get(actionId);
    }

    /**
     * Resolves {@code action}'s invocation scope, defaulting defensively to
     * {@link ActionScope#GLOBAL_COMMAND} if the action returns {@code null} or throws.
     *
     * @param action the registered action
     * @return the effective action scope
     */
    public static ActionScope scopeOf(final ActionRegistry.Action action) {
        try {
            final ActionScope scope = action.scope();
            return scope == null ? ActionScope.GLOBAL_COMMAND : scope;
        } catch (RuntimeException failure) {
            return ActionScope.GLOBAL_COMMAND;
        }
    }

    private static String labelOf(final ActionRegistry.Action action, final String actionId) {
        try {
            final String label = action.label();
            return label == null || label.isBlank() ? actionId : label;
        } catch (RuntimeException failure) {
            return actionId;
        }
    }
}
