package dev.turboism.ui.panel;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Plugin-facing {@link HostViewPanel}: the permission-gated, generation-scoped view of the
 * host-session-owned {@link RuntimeHostViewPanelRegistry}.
 *
 * <p>Two invariants live here rather than in the registry, because they are per plugin: attaching
 * demands {@link PermissionIds#TURBOISM_UI_PANEL_CONTRIBUTE}, and every handle is adopted into the
 * plugin's {@link DisposableScope} so the generation fence closes the panel instead of leaving a
 * retired plugin's content on the host view. A late {@link HostViewPanelHandle#setContent} after
 * that fence is dropped silently by the closed handle.</p>
 */
public final class PluginScopedHostViewPanel implements HostViewPanel {

    /** Operation identity reported by the permission gate for an attachment request. */
    public static final String ATTACH_OPERATION = "ui.host-view-panel.contribute";

    private static final BiConsumer<String, Optional<UiActionEvent>> NOOP_ACTION = (actionId, event) -> {};

    private final RuntimeHostViewPanelRegistry registry;
    private final PermissionChecker permissionChecker;
    private final DisposableScope scope;
    private final BiConsumer<String, Optional<UiActionEvent>> actionHandler;

    /**
     * @param registry the host-session-owned anchor registry, never {@code null}
     * @param permissionChecker the plugin's checker, never {@code null}
     * @param scope the plugin's disposable scope that owns the attached handles, never {@code null}
     */
    public PluginScopedHostViewPanel(
            final RuntimeHostViewPanelRegistry registry,
            final PermissionChecker permissionChecker,
            final DisposableScope scope) {
        this(registry, permissionChecker, scope, NOOP_ACTION);
    }

    /**
     * Creates a permission-gated, generation-scoped host view panel view that routes control
     * actions through {@code actionHandler}.
     *
     * @param registry the host-session-owned anchor registry, never {@code null}
     * @param permissionChecker the plugin's checker, never {@code null}
     * @param scope the plugin's disposable scope that owns the attached handles, never {@code null}
     * @param actionHandler sink invoked when a rendered control fires an action, never {@code null}
     */
    public PluginScopedHostViewPanel(
            final RuntimeHostViewPanelRegistry registry,
            final PermissionChecker permissionChecker,
            final DisposableScope scope,
            final BiConsumer<String, Optional<UiActionEvent>> actionHandler) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.actionHandler = Objects.requireNonNull(actionHandler, "actionHandler");
    }

    @Override
    public HostViewPanelHandle attach(final String anchor, final PanelView content, final int order) {
        permissionChecker.check(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE, ATTACH_OPERATION);
        final HostViewPanelHandle handle = registry.attach(anchor, content, order, actionHandler);
        try {
            scope.register(handle);
        } catch (RuntimeException fenced) {
            // The plugin generation is already fenced: close the freshly attached panel rather
            // than leaving content on a host view no live generation owns.
            handle.close();
            throw fenced;
        }
        return handle;
    }

    @Override
    public boolean isAvailable() {
        return registry.isAvailable() && !scope.isSealed();
    }
}
