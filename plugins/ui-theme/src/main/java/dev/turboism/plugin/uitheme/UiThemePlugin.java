package dev.turboism.plugin.uitheme;

import dev.turboism.plugin.uitheme.service.BuiltinThemeAppearanceService;
import dev.turboism.plugin.uitheme.service.ThemeEditorService;
import dev.turboism.plugin.uitheme.service.ThemeManagerService;
import dev.turboism.plugin.uitheme.service.ThemePackageRepository;
import dev.turboism.plugin.uitheme.service.ThemePackageStatusService;
import dev.turboism.plugin.uitheme.service.ThemePackageTransferService;
import dev.turboism.plugin.uitheme.service.ThemeSelectionConfig;
import dev.turboism.plugin.uitheme.service.ThemeSelectionService;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.appearance.AppearanceRestoreResult;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Plugin entrypoint for UI theming: contributes the theme-package status check, the theme manager,
 * and the built-in theme apply action, and wires the services behind them.
 *
 * <p>All collaborators are constructed in {@code init} from the supplied {@link PluginContext} and
 * reach the host only through SDK surfaces — appearance, storage, user files, localization and the
 * UI host — so the plugin holds no direct Cubism reference of its own. Registrations made here are
 * released through the returned {@link Registration} handles when the plugin is disabled.</p>
 */
public final class UiThemePlugin implements TurboismPlugin {

    private static final String STATUS_ACTION_ID = "ui-theme.package.status.check";
    private static final String MANAGER_ACTION_ID = "ui-theme.manager.open";
    private static final String APPLY_BUILTIN_ACTION_ID = "ui-theme.appearance.apply-builtin";

    private PluginContext context;
    private PluginLogger logger;
    private ThemePackageStatusService themePackageStatusService;
    private ThemeManagerService themeManagerService;
    private BuiltinThemeAppearanceService builtinThemeAppearanceService;
    private ThemeEditorService themeEditorService;
    private boolean themeCacheInitialized;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.themePackageStatusService = new ThemePackageStatusService(
                () -> this.context.cubismRead().themeStatus(),
                this.context.services().require(UiHostCapabilityService.class),
                this.context.localization());
        this.builtinThemeAppearanceService = new BuiltinThemeAppearanceService(
                getClass().getClassLoader(),
                this.context.services().require(AppearanceService.class),
                this.context.services().require(UiHostCapabilityService.class),
                this.context.localization());
        final ThemeSelectionConfig selectionConfig = new ThemeSelectionConfig(this.context.config());
        selectionConfig.initialize().toCompletableFuture().join();
        final var selection =
                new ThemeSelectionService(this.context.services().require(AppearanceService.class), selectionConfig);
        final ThemePackageRepository repository = new ThemePackageRepository(this.context.storage());
        this.themeEditorService = new ThemeEditorService(
                this.context.services().require(UiHostCapabilityService.class),
                repository,
                selection,
                this.context.localization(),
                logger);
        this.themeManagerService = new ThemeManagerService(
                this.context.services().require(UiHostCapabilityService.class),
                builtinThemeAppearanceService,
                repository,
                new ThemePackageTransferService(this.context.userFiles()),
                selection,
                selectionConfig,
                logger,
                this.context.localization(),
                this.themeEditorService,
                ThemeManagerDialog::createView);
        this.themeEditorService.setBackToManager(this.themeManagerService::open);
        this.themeEditorService.setOnSaved(this.themeManagerService::refreshCache);
        logger.info("UiThemePlugin initialized");
    }

    @Override
    public void enable() {
        registerAction(
                STATUS_ACTION_ID,
                context.localization().text("action.statusCheck"),
                ignored -> themePackageStatusService.checkThemeStatus());
        themeCacheInitialized = false;
        registerAction(
                MANAGER_ACTION_ID, context.localization().text("action.themeManager"), ignored -> openThemeManager());
        registerAction(
                APPLY_BUILTIN_ACTION_ID,
                context.localization().text("action.applyBuiltin"),
                ignored -> builtinThemeAppearanceService.applyDefault());
        // The Turboism top-level menu keeps a single theme entry; all theme
        // workflows (apply/import/export/delete) live inside the manager window.
        registerMenu("Turboism/" + context.localization().text("menu.themeManager"), MANAGER_ACTION_ID, 40);
        themeManagerService.restorePersistedSelection();
        logger.info("UiThemePlugin enabled: unified theme manager and package actions enrolled in disposable scope");
    }

    private synchronized void openThemeManager() {
        if (!themeCacheInitialized) {
            // Listing every built-in and user package is only needed when the manager is opened.
            themeManagerService.refreshCache();
            themeCacheInitialized = true;
        }
        themeManagerService.open();
    }

    ThemeManagerService themeManagerService() {
        return themeManagerService;
    }

    @Override
    public void disable() {
        final AppearanceRestoreResult restored = context.services()
                .require(AppearanceService.class)
                .restoreOwnedAppearance()
                .toCompletableFuture()
                .join();
        if (restored.outcome() != AppearanceRestoreResult.Outcome.RESTORED
                && restored.outcome() != AppearanceRestoreResult.Outcome.NO_OWNED_OVERRIDE) {
            logger.warn("UiThemePlugin disable could not restore owned appearance: "
                    + restored.outcome().name().toLowerCase(Locale.ROOT));
        }
        logger.info("UiThemePlugin disabled");
    }

    @Override
    public void shutdown() {
        if (themeManagerService != null) {
            themeManagerService.shutdown();
        }
        logger.info("UiThemePlugin shutdown");
    }

    private void registerMenu(final String path, final String actionId, final int order) {
        final Registration registration = context.menus().contribute(new MenuRegistry.MenuContribution() {
            @Override
            public String menuPath() {
                return path;
            }

            @Override
            public String actionId() {
                return actionId;
            }

            @Override
            public int order() {
                return order;
            }
        });
        context.disposableScope().register(registration);
    }

    private void registerAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration = context.actions().register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return handler;
            }
        });
        context.disposableScope().register(registration);
    }
}
