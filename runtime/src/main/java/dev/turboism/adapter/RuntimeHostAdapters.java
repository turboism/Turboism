package dev.turboism.adapter;

import dev.turboism.adapter.cubism.backup.AutoBackupAdapter;
import dev.turboism.adapter.cubism.backup.VerifiedAutoBackupHostOperations;
import dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter;
import dev.turboism.adapter.cubism.workspace.PreviewCaptureHostOperations;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.adapter.cubism.workspace.RecentFileAdapter;
import dev.turboism.adapter.cubism.workspace.RecentPreviewContributionAdapter;
import dev.turboism.adapter.cubism.workspace.RenderStatusAdapter;
import dev.turboism.adapter.cubism.workspace.ScreenshotCaptureAdapter;
import dev.turboism.adapter.cubism.workspace.VerifiedClipMaskHostOperations;
import dev.turboism.adapter.cubism.workspace.VerifiedProjectWorkspaceHostOperations;
import dev.turboism.adapter.cubism.workspace.VerifiedRecentFileListHostOperations;
import dev.turboism.adapter.cubism.workspace.VerifiedRecentPreviewPopupHostOperations;
import dev.turboism.adapter.ui.StatusToolbarAdapterImpl;
import dev.turboism.adapter.ui.ThemeStatusAdapter;
import dev.turboism.adapter.ui.ThemeStatusAdapterImpl;
import dev.turboism.adapter.ui.UiSurfaceAdapterImpl;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.mapping.verification.AutoBackupVerificationManifest;
import dev.turboism.mapping.verification.ClipMaskVerificationManifest;
import dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest;
import dev.turboism.mapping.verification.RecentPreviewVerificationManifest;
import dev.turboism.mapping.verification.StatusBarVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.ui.panel.RecentProjectBoardHostOperations;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Runtime composition-root bundle for behavior-driven host adapters.
 *
 * <p>The default is safe mode. A launcher/host integration may pass connected
 * adapters without changing plugin-facing SDK APIs.</p>
 *
 * @param themeStatus the theme status
 * @param renderStatus the render status
 * @param projectWorkspace the project workspace
 * @param clipMaskRead the clip mask read
 * @param statusToolbar the status toolbar
 * @param uiSurface the ui surface
 * @param recentFiles the recent files
 * @param screenshots the screenshots
 * @param recentPreviews the recent previews
 * @param autoBackup the auto backup
 * @param uiResources the ui resources
 */
public record RuntimeHostAdapters(
        ThemeStatusAdapter themeStatus,
        RenderStatusAdapter renderStatus,
        ProjectWorkspaceAdapter projectWorkspace,
        ClipMaskReadAdapter clipMaskRead,
        StatusToolbarAdapter statusToolbar,
        UiSurfaceAdapter uiSurface,
        RecentFileAdapter recentFiles,
        ScreenshotCaptureAdapter screenshots,
        RecentPreviewContributionAdapter recentPreviews,
        AutoBackupAdapter autoBackup,
        UiResourceService uiResources) {

    /**
     * Creates a new {@code RuntimeHostAdapters} instance.
     *
     * @param themeStatus the theme status
     * @param renderStatus the render status
     * @param projectWorkspace the project workspace
     * @param clipMaskRead the clip mask read
     * @param statusToolbar the status toolbar
     * @param uiSurface the ui surface
     * @param recentFiles the recent files
     * @param screenshots the screenshots
     * @param recentPreviews the recent previews
     * @param autoBackup the auto backup
     * @param uiResources the ui resources
     */
    public RuntimeHostAdapters {
        themeStatus = Objects.requireNonNull(themeStatus, "themeStatus");
        renderStatus = Objects.requireNonNull(renderStatus, "renderStatus");
        projectWorkspace = Objects.requireNonNull(projectWorkspace, "projectWorkspace");
        clipMaskRead = Objects.requireNonNull(clipMaskRead, "clipMaskRead");
        statusToolbar = Objects.requireNonNull(statusToolbar, "statusToolbar");
        uiSurface = Objects.requireNonNull(uiSurface, "uiSurface");
        recentFiles = Objects.requireNonNull(recentFiles, "recentFiles");
        screenshots = Objects.requireNonNull(screenshots, "screenshots");
        recentPreviews = Objects.requireNonNull(recentPreviews, "recentPreviews");
        autoBackup = Objects.requireNonNull(autoBackup, "autoBackup");
        uiResources = Objects.requireNonNull(uiResources, "uiResources");
    }

    /**
     * Compatibility constructor: the UI resource provider stays in fail-closed safe mode.
     *
     * @param themeStatus the theme status
     * @param renderStatus the render status
     * @param projectWorkspace the project workspace
     * @param clipMaskRead the clip mask read
     * @param statusToolbar the status toolbar
     * @param uiSurface the ui surface
     * @param recentFiles the recent files
     * @param screenshots the screenshots
     * @param recentPreviews the recent previews
     * @param autoBackup the auto backup
     */
    public RuntimeHostAdapters(
            final ThemeStatusAdapter themeStatus,
            final RenderStatusAdapter renderStatus,
            final ProjectWorkspaceAdapter projectWorkspace,
            final ClipMaskReadAdapter clipMaskRead,
            final StatusToolbarAdapter statusToolbar,
            final UiSurfaceAdapter uiSurface,
            final RecentFileAdapter recentFiles,
            final ScreenshotCaptureAdapter screenshots,
            final RecentPreviewContributionAdapter recentPreviews,
            final AutoBackupAdapter autoBackup) {
        this(
                themeStatus,
                renderStatus,
                projectWorkspace,
                clipMaskRead,
                statusToolbar,
                uiSurface,
                recentFiles,
                screenshots,
                recentPreviews,
                autoBackup,
                UiResourceService.unavailable());
    }

    /**
     * Compatibility constructor: recent-preview slots stay in safe mode.
     *
     * @param themeStatus the theme status
     * @param renderStatus the render status
     * @param projectWorkspace the project workspace
     * @param clipMaskRead the clip mask read
     * @param statusToolbar the status toolbar
     * @param uiSurface the ui surface
     */
    public RuntimeHostAdapters(
            final ThemeStatusAdapter themeStatus,
            final RenderStatusAdapter renderStatus,
            final ProjectWorkspaceAdapter projectWorkspace,
            final ClipMaskReadAdapter clipMaskRead,
            final StatusToolbarAdapter statusToolbar,
            final UiSurfaceAdapter uiSurface) {
        this(
                themeStatus,
                renderStatus,
                projectWorkspace,
                clipMaskRead,
                statusToolbar,
                uiSurface,
                RecentFileAdapter.safeMode(),
                ScreenshotCaptureAdapter.safeMode(),
                RecentPreviewContributionAdapter.safeMode(),
                AutoBackupAdapter.safeMode());
    }

    /**
     * The fail-closed bundle used when no host verification evidence is available: every adapter is in
     * safe mode, so nothing reflects into the Editor and all reads report unavailable.
     *
     * @return a bundle in which no adapter is connected to the host
     */
    public static RuntimeHostAdapters safeMode() {
        return new RuntimeHostAdapters(
                ThemeStatusAdapterImpl.safeMode(),
                RenderStatusAdapter.Impl.safeMode(),
                ProjectWorkspaceAdapter.Impl.safeMode(),
                ClipMaskReadAdapter.Impl.safeMode(),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                RecentFileAdapter.safeMode(),
                ScreenshotCaptureAdapter.safeMode(),
                RecentPreviewContributionAdapter.safeMode(),
                AutoBackupAdapter.safeMode());
    }

    /**
     * Connects only the statically verified project/workspace slice.
     * Other adapters remain in safe mode until they receive their own evidence.
     */
    static RuntimeHostAdapters withVerifiedProjectWorkspace(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        if (!ProjectWorkspaceVerificationManifest.authorizes(resolver)) {
            throw new IllegalArgumentException(
                    "resolver does not authorize the complete project/workspace adapter slice");
        }
        return new RuntimeHostAdapters(
                ThemeStatusAdapterImpl.safeMode(),
                RenderStatusAdapter.Impl.safeMode(),
                ProjectWorkspaceAdapter.Impl.connected(
                        new VerifiedProjectWorkspaceHostOperations(resolver, resolver.cubismVersion())),
                ClipMaskReadAdapter.Impl.safeMode(),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                RecentFileAdapter.safeMode(),
                ScreenshotCaptureAdapter.safeMode(),
                RecentPreviewContributionAdapter.safeMode(),
                AutoBackupAdapter.safeMode());
    }

    /**
     * Connects only the statically verified clip-mask slice.
     * Other adapters remain in safe mode until they receive their own evidence.
     */
    static RuntimeHostAdapters withVerifiedClipMask(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final boolean authorized = resolver.authorizes(
                        ClipMaskVerificationManifest.ADAPTER_SLICE_ID,
                        ClipMaskVerificationManifest.CAPABILITY_IDS,
                        ClipMaskVerificationManifest.REQUIRED_ALIASES)
                || resolver.authorizes(
                        ClipMaskVerificationManifest.ADAPTER_SLICE_ID,
                        ClipMaskVerificationManifest.CAPABILITY_IDS,
                        ClipMaskVerificationManifest.cubism53PlusAliases());
        if (!ClipMaskVerificationManifest.reviewedCubismVersions().contains(resolver.admittedCubismVersion())
                || !authorized) {
            throw new IllegalArgumentException("resolver does not authorize the complete clip-mask adapter slice");
        }
        return new RuntimeHostAdapters(
                ThemeStatusAdapterImpl.safeMode(),
                RenderStatusAdapter.Impl.safeMode(),
                ProjectWorkspaceAdapter.Impl.safeMode(),
                ClipMaskReadAdapter.Impl.connected(
                        new VerifiedClipMaskHostOperations(resolver, resolver.cubismVersion())),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                RecentFileAdapter.safeMode(),
                ScreenshotCaptureAdapter.safeMode(),
                RecentPreviewContributionAdapter.safeMode(),
                AutoBackupAdapter.safeMode());
    }

    /** Atomically combines independently verified read-only slices into one adapter bundle. */
    static RuntimeHostAdapters withVerifiedProjectWorkspaceAndClipMask(
            final VerifiedMemberResolver projectWorkspaceResolver, final VerifiedMemberResolver clipMaskResolver) {
        final RuntimeHostAdapters project = withVerifiedProjectWorkspace(projectWorkspaceResolver);
        final RuntimeHostAdapters clip = withVerifiedClipMask(clipMaskResolver);
        return new RuntimeHostAdapters(
                project.themeStatus(),
                project.renderStatus(),
                project.projectWorkspace(),
                clip.clipMaskRead(),
                project.statusToolbar(),
                project.uiSurface(),
                project.recentFiles(),
                project.screenshots(),
                project.recentPreviews(),
                project.autoBackup());
    }

    /**
     * Replaces only the status-toolbar slot of an existing bundle with the
     * verified native status slice (any reviewed exact Cubism 5 artifact); every
     * other adapter is preserved.
     */
    static RuntimeHostAdapters withVerifiedStatusBar(
            final RuntimeHostAdapters base, final VerifiedMemberResolver statusBarResolver) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(statusBarResolver, "statusBarResolver");
        final String resolverVersion = statusBarResolver.admittedCubismVersion();
        if (!StatusBarVerificationManifest.reviewedCubismVersions().contains(resolverVersion)
                || !statusBarResolver.authorizes(
                        StatusBarVerificationManifest.ADAPTER_SLICE_ID,
                        StatusBarVerificationManifest.CAPABILITY_IDS,
                        StatusBarVerificationManifest.REQUIRED_ALIASES)) {
            throw new IllegalArgumentException("resolver does not authorize the complete status-bar adapter slice");
        }
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                StatusToolbarAdapterImpl.connectedVerifiedCx(statusBarResolver),
                base.uiSurface(),
                base.recentFiles(),
                base.screenshots(),
                base.recentPreviews(),
                base.autoBackup(),
                base.uiResources());
    }

    /**
     * Connects only the verified recent-files preview slice: menu list, bounded
     * capture, and the hover popup bridge. The popup bridge self-suppresses around
     * captures. Every other adapter is preserved.
     *
     * @param base the base
     * @param projectResolver the project resolver
     * @param panelResolver the panel resolver
     * @return the updated instance with verified recent preview
     */
    public static RuntimeHostAdapters withVerifiedRecentPreview(
            final RuntimeHostAdapters base,
            final VerifiedMemberResolver projectResolver,
            final VerifiedMemberResolver panelResolver) {
        return withVerifiedRecentPreview(
                base, projectResolver, panelResolver, dev.turboism.i18n.CubismHostLocale::resolve);
    }

    /**
     * Connects the verified recent-preview slice with the caller's resolved effective locale.
     *
     * @param base the base
     * @param projectResolver the project resolver
     * @param panelResolver the panel resolver
     * @param locale the locale
     * @return the updated instance with verified recent preview
     */
    public static RuntimeHostAdapters withVerifiedRecentPreview(
            final RuntimeHostAdapters base,
            final VerifiedMemberResolver projectResolver,
            final VerifiedMemberResolver panelResolver,
            final java.util.Locale locale) {
        return withVerifiedRecentPreview(base, projectResolver, panelResolver, locale, ignored -> {});
    }

    /**
     * Connects the verified recent-preview slice with the caller's effective-locale source.
     *
     * @param base the base
     * @param projectResolver the project resolver
     * @param panelResolver the panel resolver
     * @param locale the locale
     * @return the updated instance with verified recent preview
     */
    public static RuntimeHostAdapters withVerifiedRecentPreview(
            final RuntimeHostAdapters base,
            final VerifiedMemberResolver projectResolver,
            final VerifiedMemberResolver panelResolver,
            final java.util.function.Supplier<java.util.Locale> locale) {
        return withVerifiedRecentPreview(base, projectResolver, panelResolver, locale, ignored -> {});
    }

    /**
     * Connects the recent-preview slice and routes sanitized host diagnostics to the runtime sink.
     *
     * @param base the base
     * @param projectResolver the project resolver
     * @param panelResolver the panel resolver
     * @param locale the locale
     * @param diagnostics the diagnostics
     * @return the updated instance with verified recent preview
     */
    public static RuntimeHostAdapters withVerifiedRecentPreview(
            final RuntimeHostAdapters base,
            final VerifiedMemberResolver projectResolver,
            final VerifiedMemberResolver panelResolver,
            final java.util.Locale locale,
            final Consumer<String> diagnostics) {
        return withVerifiedRecentPreview(base, projectResolver, panelResolver, fixedLocale(locale), diagnostics);
    }

    /**
     * Connects the recent-preview slice and routes sanitized host diagnostics to the runtime sink.
     *
     * @param locale resolves the effective locale at render time, so a locale settled after this
     *     bundle's composition is honored
     * @param base the base
     * @param projectResolver the project resolver
     * @param panelResolver the panel resolver
     * @param diagnostics the diagnostics
     * @return the updated instance with verified recent preview
     */
    public static RuntimeHostAdapters withVerifiedRecentPreview(
            final RuntimeHostAdapters base,
            final VerifiedMemberResolver projectResolver,
            final VerifiedMemberResolver panelResolver,
            final java.util.function.Supplier<java.util.Locale> locale,
            final Consumer<String> diagnostics) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(diagnostics, "diagnostics");
        RecentPreviewVerificationManifest.requireAuthorized(projectResolver, panelResolver);
        final VerifiedRecentFileListHostOperations files =
                new VerifiedRecentFileListHostOperations(projectResolver, panelResolver, diagnostics);
        final VerifiedRecentPreviewPopupHostOperations popup =
                new VerifiedRecentPreviewPopupHostOperations(panelResolver, locale, diagnostics);
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                base.statusToolbar(),
                base.uiSurface(),
                RecentFileAdapter.connected(files),
                ScreenshotCaptureAdapter.connected(
                        new PreviewCaptureHostOperations(panelResolver, files, popup, diagnostics)),
                RecentPreviewContributionAdapter.connected(popup),
                base.autoBackup(),
                base.uiResources());
    }

    /**
     * Adds the verified viewport-board surface to the UI adapter while preserving every other
     * adapter. The board host installs directly over the native GL viewport and never enters
     * the dock palette provider, so it is available during early plugin enable.
     *
     * @param base the adapter bundle to extend
     * @param boardHost the verified viewport board host
     * @return a bundle whose UI surface also serves recent-project boards
     */
    public static RuntimeHostAdapters withRecentProjectBoard(
            final RuntimeHostAdapters base, final RecentProjectBoardHostOperations boardHost) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(boardHost, "boardHost");
        final UiSurfaceAdapter surface = new UiSurfaceAdapter() {
            @Override
            public AdapterResult<Registration> openDialog(final DialogRequest request) {
                return base.uiSurface().openDialog(request);
            }

            @Override
            public AdapterResult<Boolean> confirmDialog(final DialogRequest request) {
                return base.uiSurface().confirmDialog(request);
            }

            @Override
            public AdapterResult<Optional<String>> requestFile(final FileChooserRequest request) {
                return base.uiSurface().requestFile(request);
            }

            @Override
            public AdapterResult<Registration> contributeRecentProjectBoard(
                    final String pluginId, final EmbeddedPanelContribution contribution) {
                return AdapterResult.available(boardHost.install(pluginId, contribution));
            }

            @Override
            public AdapterResult<Boolean> createNewAnimationProject() {
                return AdapterResult.available(boardHost.createNewAnimation());
            }

            @Override
            public AdapterResult<java.util.List<dev.turboism.sdk.ui.PaletteTabInfo>> listPaletteTabs() {
                return base.uiSurface().listPaletteTabs();
            }

            @Override
            public AdapterResult<Registration> openPaletteFlyout(
                    final String pluginId, final dev.turboism.sdk.ui.PaletteFlyoutRequest request) {
                return base.uiSurface().openPaletteFlyout(pluginId, request);
            }

            @Override
            public AdapterResult<dev.turboism.sdk.ui.ProgressDialogHandle> openProgressDialog(
                    final dev.turboism.sdk.ui.ProgressDialogRequest request) {
                return base.uiSurface().openProgressDialog(request);
            }

            @Override
            public AdapterResult<Registration> openCardWindow(final dev.turboism.sdk.ui.CardWindowRequest request) {
                return base.uiSurface().openCardWindow(request);
            }
        };
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                base.statusToolbar(),
                surface,
                base.recentFiles(),
                base.screenshots(),
                base.recentPreviews(),
                base.autoBackup(),
                base.uiResources());
    }

    /**
     * Wraps {@code base} so {@link UiSurfaceAdapter#listPaletteTabs()} and
     * {@link UiSurfaceAdapter#openPaletteFlyout} delegate to {@code panelOperations}.
     *
     * @param base the base
     * @param panelOperations the panel operations
     * @return the updated instance with palette flyout
     */
    public static RuntimeHostAdapters withPaletteFlyout(
            final RuntimeHostAdapters base,
            final dev.turboism.ui.panel.VerifiedEmbeddedPanelHostOperations panelOperations) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(panelOperations, "panelOperations");
        final UiSurfaceAdapter surface = new UiSurfaceAdapter() {
            @Override
            public AdapterResult<Registration> openDialog(final DialogRequest request) {
                return base.uiSurface().openDialog(request);
            }

            @Override
            public AdapterResult<Boolean> confirmDialog(final DialogRequest request) {
                return base.uiSurface().confirmDialog(request);
            }

            @Override
            public AdapterResult<Optional<String>> requestFile(final FileChooserRequest request) {
                return base.uiSurface().requestFile(request);
            }

            @Override
            public AdapterResult<Registration> contributeRecentProjectBoard(
                    final String pluginId, final EmbeddedPanelContribution contribution) {
                return base.uiSurface().contributeRecentProjectBoard(pluginId, contribution);
            }

            @Override
            public AdapterResult<Boolean> createNewAnimationProject() {
                return base.uiSurface().createNewAnimationProject();
            }

            @Override
            public AdapterResult<java.util.List<dev.turboism.sdk.ui.PaletteTabInfo>> listPaletteTabs() {
                return AdapterResult.available(panelOperations.listPaletteTabs());
            }

            @Override
            public AdapterResult<Registration> openPaletteFlyout(
                    final String pluginId, final dev.turboism.sdk.ui.PaletteFlyoutRequest request) {
                return AdapterResult.available(panelOperations.openPaletteFlyout(pluginId, request));
            }

            @Override
            public AdapterResult<dev.turboism.sdk.ui.ProgressDialogHandle> openProgressDialog(
                    final dev.turboism.sdk.ui.ProgressDialogRequest request) {
                return base.uiSurface().openProgressDialog(request);
            }

            @Override
            public AdapterResult<Registration> openCardWindow(final dev.turboism.sdk.ui.CardWindowRequest request) {
                return base.uiSurface().openCardWindow(request);
            }
        };
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                base.statusToolbar(),
                surface,
                base.recentFiles(),
                base.screenshots(),
                base.recentPreviews(),
                base.autoBackup(),
                base.uiResources());
    }

    private static java.util.function.Supplier<java.util.Locale> fixedLocale(final java.util.Locale locale) {
        final java.util.Locale required = Objects.requireNonNull(locale, "locale");
        return () -> required;
    }

    /**
     * Connects only the verified auto-backup slice: the native auto-backup manager
     * settings/trigger surface for the exact resolved Cubism version. Every other
     * adapter is preserved.
     *
     * @param base the base
     * @param autoBackupResolver the auto backup resolver
     * @return the updated instance with verified auto backup
     */
    public static RuntimeHostAdapters withVerifiedAutoBackup(
            final RuntimeHostAdapters base, final VerifiedMemberResolver autoBackupResolver) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(autoBackupResolver, "autoBackupResolver");
        if (!autoBackupResolver.authorizes(
                AutoBackupVerificationManifest.ADAPTER_SLICE_ID,
                AutoBackupVerificationManifest.CAPABILITY_IDS,
                AutoBackupVerificationManifest.REQUIRED_ALIASES)) {
            throw new IllegalArgumentException("resolver does not authorize the complete auto-backup adapter slice");
        }
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                base.statusToolbar(),
                base.uiSurface(),
                base.recentFiles(),
                base.screenshots(),
                base.recentPreviews(),
                AutoBackupAdapter.connected(new VerifiedAutoBackupHostOperations(autoBackupResolver)),
                base.uiResources());
    }

    /**
     * Adds one stable, non-closeable SDK view owned by an explicitly composed host-binding resource
     * owner without preloading or changing any other adapter slot. The caller retains close ownership
     * of the {@code RuntimeUiResourceService} owner, not this SDK view.
     *
     * @param base the base
     * @param uiResources the ui resources
     * @return the updated instance with ui resources
     */
    public static RuntimeHostAdapters withUiResources(
            final RuntimeHostAdapters base, final UiResourceService uiResources) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(uiResources, "uiResources");
        return new RuntimeHostAdapters(
                base.themeStatus(),
                base.renderStatus(),
                base.projectWorkspace(),
                base.clipMaskRead(),
                base.statusToolbar(),
                base.uiSurface(),
                base.recentFiles(),
                base.screenshots(),
                base.recentPreviews(),
                base.autoBackup(),
                uiResources);
    }
}
