package dev.turboism.ui.toolbar;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.contribution.KeyedUiContributionStore;
import dev.turboism.ui.contribution.LocalizationBinding;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The runtime implementation of {@link MainToolbarRegistry} handed to one plugin.
 *
 * <p>Scoped to a single plugin id: every contribution it accepts is attributed to that plugin,
 * checked against {@link PermissionIds} through the {@link PermissionChecker}, and applied to the
 * host through the {@link RuntimeScheduler} rather than on the caller's thread.
 *
 * <p>Localization ownership is one-shot, and {@link LocalizationBinding} owns it: the first of
 * {@code bindLocalization} or {@code lockWithoutLocalization} wins and any later disagreeing call is
 * refused, so label keys cannot be resolved against a swapped-in bundle.
 */
public final class RuntimeMainToolbarRegistry implements MainToolbarRegistry {

    private static final String UI_TASK_TYPE = "ui.schedule";
    private static final String DEFAULT_CAPABILITY = "none";

    private final PermissionChecker permissionChecker;
    private final RuntimeScheduler scheduler;
    private final String pluginId;

    private final Optional<ToolbarVisibilitySink> visibilitySink;
    private final KeyedUiContributionStore<Object> contributionStore;
    private final LocalizationBinding localizationBinding = new LocalizationBinding();

    /**
     * Creates a new {@code RuntimeMainToolbarRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     */
    public RuntimeMainToolbarRegistry(
            final PermissionChecker permissionChecker, final RuntimeScheduler scheduler, final String pluginId) {
        this(
                permissionChecker,
                scheduler,
                pluginId,
                null,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimeMainToolbarRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param visibilitySink the visibility sink
     */
    public RuntimeMainToolbarRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final String pluginId,
            final ToolbarVisibilitySink visibilitySink) {
        this(
                permissionChecker,
                scheduler,
                pluginId,
                visibilitySink,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimeMainToolbarRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param visibilitySink the visibility sink
     * @param contributionAuthority the contribution authority
     */
    public RuntimeMainToolbarRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final String pluginId,
            final ToolbarVisibilitySink visibilitySink,
            final EditorUiContributionAuthority contributionAuthority) {
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.visibilitySink = Optional.ofNullable(visibilitySink);
        this.contributionStore = new KeyedUiContributionStore<>(
                this.pluginId,
                EditorUiFamily.MAIN_TOOLBAR,
                contributionAuthority,
                "main toolbar contribution authority is already in use",
                "main toolbar contribution registration is not bound");
    }

    /**
     * Rebinds the authority this registry routes contributions through, typically when a new
     * Editor UI host generation is installed.
     *
     * <p>Only safe while nothing is contributed: with contributions already registered, switching
     * to a different authority would strand them, so it is refused. Rebinding the same authority
     * is always allowed.
     *
     * @param authority the authority to route through
     * @throws NullPointerException if {@code authority} is {@code null}
     * @throws IllegalStateException if contributions exist and {@code authority} differs from the
     *     current one
     */
    public synchronized void bindContributionAuthority(final EditorUiContributionAuthority authority) {
        contributionStore.bindContributionAuthority(authority);
    }

    /**
     * Binds the localization context owned by this registry's contributing plugin.
     *
     * @param pluginLocalization the plugin localization
     */
    public synchronized void bindLocalization(final PluginLocalization pluginLocalization) {
        localizationBinding.bind(pluginLocalization);
    }

    /** Locks this registry to raw label keys when no localization service is available. */
    public synchronized void lockWithoutLocalization() {
        localizationBinding.lockWithoutLocalization();
    }

    @Override
    public Registration contribute(final MainToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        return contributeNormalized(
                Requirements.text(contribution.contributionId(), "contributionId"),
                contribution.order(),
                resolveLabel(contribution));
    }

    @Override
    public Registration contributeButton(final MainToolbarButtonContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        return contributeNormalized(
                Requirements.text(contribution.contributionId(), "contributionId"),
                contribution.order(),
                resolveButtonLabels(contribution));
    }

    private Registration contributeNormalized(final String id, final int order, final Object descriptor) {
        permissionChecker.check(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE, "ui.main-toolbar.contribute");
        return contributionStore.contribute(id, order, descriptor, () -> dispatchVisibilityUpdate(id));
    }

    boolean isRegistered(final String contributionId) {
        return contributionStore.containsKey(contributionId);
    }

    int registrationCount() {
        return contributionStore.size();
    }

    private MainToolbarContribution resolveLabel(final MainToolbarContribution contribution) {
        final PluginLocalization pluginLocalization = localizationBinding.lockForContribution();
        if (pluginLocalization == null) {
            return contribution;
        }
        return new MainToolbarContribution(
                contribution.contributionId(),
                contribution.actionId(),
                pluginLocalization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                contribution.iconResourcePath(),
                contribution.anchor(),
                contribution.order());
    }

    private MainToolbarButtonContribution resolveButtonLabels(final MainToolbarButtonContribution contribution) {
        final PluginLocalization pluginLocalization = localizationBinding.lockForContribution();
        if (pluginLocalization == null) {
            return contribution;
        }
        return new MainToolbarButtonContribution(
                contribution.contributionId(),
                contribution.actionId(),
                pluginLocalization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                pluginLocalization.text(Requirements.text(contribution.tooltipKey(), "tooltipKey")),
                contribution.icons(),
                contribution.placement(),
                contribution.order());
    }

    private void dispatchVisibilityUpdate(final String contributionId) {
        final List<MainToolbarContribution> snapshot = contributionStore.snapshotValues().stream()
                .map(RuntimeMainToolbarRegistry::legacyView)
                .toList();
        scheduler.dispatch(task(contributionId), () -> updateVisibility(snapshot));
    }

    private static MainToolbarContribution legacyView(final Object descriptor) {
        if (descriptor instanceof MainToolbarContribution contribution) {
            return contribution;
        }
        if (descriptor instanceof MainToolbarButtonContribution button) {
            return button.toLegacyContribution();
        }
        throw new IllegalStateException("Unsupported main toolbar contribution descriptor");
    }

    private void updateVisibility(final List<MainToolbarContribution> snapshot) {
        visibilitySink.ifPresent(sink -> sink.onMainToolbarVisibilityChanged(pluginId, snapshot));
    }

    private PluginTask task(final String contributionId) {
        return new PluginTask(
                UI_TASK_TYPE, pluginId, "main toolbar visibility for " + contributionId, DEFAULT_CAPABILITY);
    }
}
