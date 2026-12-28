package dev.turboism.ui.filter;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.contribution.KeyedUiContributionStore;
import dev.turboism.ui.contribution.LocalizationBinding;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Per-plugin registry for palette tab filter-box contributions.
 *
 * <p>Localization ownership is one-shot, and {@link LocalizationBinding} owns it, so a placeholder key
 * the host already resolved stays pinned to the context that resolved it.</p>
 */
public final class RuntimePaletteFilterRegistry implements PaletteFilterRegistry {

    private static final String UI_TASK_TYPE = "ui.schedule";
    private static final String DEFAULT_CAPABILITY = "none";

    private final PermissionChecker permissionChecker;
    private final RuntimeScheduler scheduler;
    private final String pluginId;
    private Optional<PaletteFilterVisibilitySink> visibilitySink;
    private final KeyedUiContributionStore<PaletteFilterContribution> contributionStore;
    private final LocalizationBinding localizationBinding = new LocalizationBinding();

    /**
     * Creates a new {@code RuntimePaletteFilterRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     */
    public RuntimePaletteFilterRegistry(
            final PermissionChecker permissionChecker, final RuntimeScheduler scheduler, final String pluginId) {
        this(
                permissionChecker,
                scheduler,
                pluginId,
                null,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimePaletteFilterRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param visibilitySink the visibility sink
     */
    public RuntimePaletteFilterRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final String pluginId,
            final PaletteFilterVisibilitySink visibilitySink) {
        this(
                permissionChecker,
                scheduler,
                pluginId,
                visibilitySink,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimePaletteFilterRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     * @param visibilitySink the visibility sink
     * @param contributionAuthority the contribution authority
     */
    public RuntimePaletteFilterRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final String pluginId,
            final PaletteFilterVisibilitySink visibilitySink,
            final EditorUiContributionAuthority contributionAuthority) {
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.visibilitySink = Optional.ofNullable(visibilitySink);
        this.contributionStore = new KeyedUiContributionStore<>(
                this.pluginId,
                EditorUiFamily.PALETTE_FILTER,
                contributionAuthority,
                "palette filter contribution authority is already in use",
                "palette filter contribution registration is not bound");
    }

    /**
     * Replaces the authority that this registry routes host UI contributions through.
     *
     * <p>Rebinding is only permitted while no contribution is live; rebinding to the authority
     * already in use is always allowed and is a no-op. This prevents an in-flight contribution from
     * being orphaned under an authority that no longer owns it.
     *
     * @param authority the authority to route contributions through
     * @throws IllegalStateException if contributions exist and {@code authority} differs from the
     *         current one
     * @throws NullPointerException if {@code authority} is {@code null}
     */
    public synchronized void bindContributionAuthority(final EditorUiContributionAuthority authority) {
        contributionStore.bindContributionAuthority(authority);
    }

    /**
     * Binds the session-level palette filter host that owns real host attachment.
     *
     * @param sink the sink
     */
    public synchronized void bindVisibilitySink(final PaletteFilterVisibilitySink sink) {
        Objects.requireNonNull(sink, "sink");
        if (visibilitySink.isPresent()) {
            throw new IllegalStateException("palette filter visibility sink is already bound");
        }
        visibilitySink = Optional.of(sink);
    }

    /**
     * Binds the localization context owned by this registry's contributing plugin.
     *
     * @param pluginLocalization the plugin localization
     */
    public synchronized void bindLocalization(final PluginLocalization pluginLocalization) {
        localizationBinding.bind(pluginLocalization);
    }

    /** Locks this registry to raw placeholder keys when no localization service is available. */
    public synchronized void lockWithoutLocalization() {
        localizationBinding.lockWithoutLocalization();
    }

    @Override
    public Registration contribute(final PaletteFilterContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE, "ui.palette-filter.contribute");
        final String id = Requirements.text(contribution.contributionId(), "contributionId");
        Requirements.text(contribution.paletteId(), "paletteId");
        final PaletteFilterContribution resolved = resolvePlaceholder(contribution);
        return contributionStore.contribute(id, resolved.order(), resolved, () -> dispatchVisibilityUpdate(resolved));
    }

    boolean isRegistered(final String contributionId) {
        return contributionStore.containsKey(contributionId);
    }

    int registrationCount() {
        return contributionStore.size();
    }

    private PaletteFilterContribution resolvePlaceholder(final PaletteFilterContribution contribution) {
        final PluginLocalization pluginLocalization = localizationBinding.lockForContribution();
        if (pluginLocalization == null) {
            return contribution;
        }
        return new PaletteFilterContribution(
                contribution.contributionId(),
                contribution.paletteId(),
                pluginLocalization.text(Requirements.text(contribution.placeholderKey(), "placeholderKey")),
                contribution.order());
    }

    private void dispatchVisibilityUpdate(final PaletteFilterContribution contribution) {
        final List<PaletteFilterContribution> snapshot = contributionStore.snapshotValues();
        scheduler.dispatch(task(contribution), () -> updateVisibility(snapshot));
    }

    private void updateVisibility(final List<PaletteFilterContribution> snapshot) {
        visibilitySink.ifPresent(sink -> sink.onPaletteFilterVisibilityChanged(pluginId, snapshot));
    }

    private PluginTask task(final PaletteFilterContribution contribution) {
        return new PluginTask(
                UI_TASK_TYPE,
                pluginId,
                "palette filter visibility for " + contribution.paletteId() + ":" + contribution.contributionId(),
                DEFAULT_CAPABILITY);
    }
}
