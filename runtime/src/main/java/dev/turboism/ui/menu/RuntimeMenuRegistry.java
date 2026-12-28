package dev.turboism.ui.menu;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.contribution.KeyedUiContributionStore;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Runtime implementation of {@link MenuRegistry}.
 * <p>
 * Contributions are keyed by their {@link MenuContribution#actionId() action id}.
 * Registering or unregistering a contribution dispatches a visibility update through
 * the {@link RuntimeScheduler} so the host UI thread is never blocked by registry work.
 * This class intentionally contains no Swing/AWT/host UI tree mutation logic.
 */
public final class RuntimeMenuRegistry implements MenuRegistry {

    private static final String UI_TASK_TYPE = "ui.schedule";
    private static final String DEFAULT_CAPABILITY = "none";

    private final BiConsumer<PluginTask, Runnable> dispatcher;
    private final String pluginId;
    private final PermissionChecker permissionChecker;
    private final KeyedUiContributionStore<MenuContribution> contributionStore;

    /**
     * Creates a new {@code RuntimeMenuRegistry} instance.
     *
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param permissionChecker the permission checker
     */
    public RuntimeMenuRegistry(
            final RuntimeScheduler scheduler, final String pluginId, final PermissionChecker permissionChecker) {
        this(
                scheduler::dispatch,
                pluginId,
                permissionChecker,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimeMenuRegistry} instance.
     *
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param permissionChecker the permission checker
     * @param contributionAuthority the contribution authority
     */
    public RuntimeMenuRegistry(
            final RuntimeScheduler scheduler,
            final String pluginId,
            final PermissionChecker permissionChecker,
            final EditorUiContributionAuthority contributionAuthority) {
        this(scheduler::dispatch, pluginId, permissionChecker, contributionAuthority);
    }

    RuntimeMenuRegistry(
            final BiConsumer<PluginTask, Runnable> dispatcher,
            final String pluginId,
            final PermissionChecker permissionChecker) {
        this(
                dispatcher,
                pluginId,
                permissionChecker,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    RuntimeMenuRegistry(
            final BiConsumer<PluginTask, Runnable> dispatcher,
            final String pluginId,
            final PermissionChecker permissionChecker,
            final EditorUiContributionAuthority contributionAuthority) {
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.contributionStore = new KeyedUiContributionStore<>(
                this.pluginId,
                EditorUiFamily.MENU,
                contributionAuthority,
                "menu contribution authority is already in use",
                "menu contribution registration is not bound");
    }

    /**
     * Swaps in the authority that owns this plugin's menu contributions. Permitted only while no
     * contributions are live, or when rebinding the same authority, so existing menu entries can never
     * be reassigned to a different owner.
     *
     * @param authority the editor UI contribution authority to bind
     * @throws NullPointerException when {@code authority} is null
     * @throws IllegalStateException when contributions are already registered under another authority
     */
    public synchronized void bindContributionAuthority(final EditorUiContributionAuthority authority) {
        contributionStore.bindContributionAuthority(authority);
    }

    @Override
    public Registration contribute(final MenuContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE, "menu.contribute");
        final String id = contribution.actionId();
        return contributionStore.contribute(
                id, contribution.order(), contribution, () -> dispatcher.accept(task(id), this::updateVisibility));
    }

    /**
     * Visibility updates do no work: host UI tree mutation belongs to platform-specific adapter
     * code outside this registry. The routing through the {@link RuntimeScheduler} is the tested
     * behaviour.
     */
    private void updateVisibility() {}

    boolean isRegistered(final String actionId) {
        return contributionStore.containsKey(actionId);
    }

    int registrationCount() {
        return contributionStore.size();
    }

    private PluginTask task(final String actionId) {
        return new PluginTask(UI_TASK_TYPE, pluginId, "menu visibility for " + actionId, DEFAULT_CAPABILITY);
    }
}
