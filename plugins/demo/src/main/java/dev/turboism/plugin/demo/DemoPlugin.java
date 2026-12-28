package dev.turboism.plugin.demo;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.CardWindowRequest;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.ProgressDialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiThemeTokens;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import java.util.List;

/**
 * Reference plugin exercising one contribution of each supported kind.
 *
 * <p>It exists to demonstrate and smoke-test the SDK surface, not to do anything useful: the action
 * it registers has an empty handler. Every registration made in {@code enable()} is enrolled in the
 * plugin's disposable scope, so disabling the plugin withdraws all of them without this class
 * tracking any handles itself.
 */
public class DemoPlugin implements TurboismPlugin {

    private static final String DECLARATIVE_UI_ACTION_ID = "demo.declarative_ui";
    private static final String DECLARATIVE_UI_LABEL_KEY = "demo.declarative_ui.label";
    private static final String PROGRESS_DIALOG_ID = "demo.progress";
    private static final String PROGRESS_DIALOG_TITLE = "Demo Progress";
    private static final String CARD_WINDOW_ID = "demo.card";
    private static final String CARD_WINDOW_TITLE = "Demo Guide";
    private static final String CARD_CLOSE_LABEL = "Close";
    private static final String CARD_BACK_LABEL = "Back";
    private static final String CARD_NEXT_LABEL = "Next";
    private static final String CARD_DONE_LABEL = "Done";
    private static final String CARD_WELCOME_HEADING = "Welcome";
    private static final String CARD_WELCOME_BODY = "Declarative card window";
    private static final int PROGRESS_COMPLETED_STEP = 1;
    private static final int PROGRESS_TOTAL_STEPS = 1;

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;

    @Override
    public void init(PluginContext context) throws Exception {
        this.context = context;
        this.logger = context.logger();
        this.localization = context.localization();
        logger.info("DemoPlugin initialized");
    }

    @Override
    public void enable() throws Exception {
        Registration actionReg = context.actions()
                .register(
                        "demo.hello",
                        ActionRegistry.Action.of(
                                "demo.hello", localization.text("demo.hello.label"), "Ctrl+Alt+D", ctx -> {}));
        context.disposableScope().register(actionReg);

        Registration menuReg = context.menus()
                .contribute(MenuRegistry.MenuContribution.of(localization.text("demo.menu"), "demo.hello", 100));
        context.disposableScope().register(menuReg);

        Registration mainToolbarReg = context.services()
                .require(MainToolbarRegistry.class)
                .contribute(new MainToolbarRegistry.MainToolbarContribution(
                        "demo.toolbar",
                        "demo.hello",
                        localization.text("demo.toolbar.label"),
                        "/demo/icon.png",
                        "end",
                        100));
        context.disposableScope().register(mainToolbarReg);

        Registration paletteToolbarReg = context.services()
                .require(PaletteToolbarRegistry.class)
                .contribute(new PaletteToolbarRegistry.PaletteToolbarContribution(
                        "demo.palette",
                        "demo.hello",
                        localization.text("demo.palette.label"),
                        "/demo/palette-icon.png",
                        "parameters",
                        "end",
                        100));
        context.disposableScope().register(paletteToolbarReg);

        Registration contextMenuReg = context.services()
                .require(ContextMenuRegistry.class)
                .contribute(new ContextMenuRegistry.ContextMenuContribution(
                        "demo.context.hello", localization.text("demo.context.hello"), null, "parameter", 5));
        context.disposableScope().register(contextMenuReg);

        Registration configReg = context.config().readScope("demo/config.json");
        context.disposableScope().register(configReg);

        context.services().find(UiHostCapabilityService.class).ifPresent(uiHost -> {
            Registration previewActionReg = context.actions()
                    .register(
                            DECLARATIVE_UI_ACTION_ID,
                            ActionRegistry.Action.of(
                                    DECLARATIVE_UI_ACTION_ID,
                                    localization.text(DECLARATIVE_UI_LABEL_KEY),
                                    ctx -> previewDeclarativeUiApis(uiHost)));
            context.disposableScope().register(previewActionReg);
        });

        context.eventBus().publish(new DemoEvent("DemoPlugin enabled"));

        logger.info("DemoPlugin enabled: 6 registrations enrolled in disposable scope");
    }

    /**
     * Logs a public demo event delivered through the plugin event bus.
     *
     * @param event demo event payload to log
     */
    @SubscribeEvent(thread = EventThreadAffinity.ASYNC)
    public void onDemoEvent(final DemoEvent event) {
        logger.info("DemoPlugin received event: " + event.message());
    }

    /**
     * Logs settled export lifecycle events delivered through the plugin event bus.
     *
     * @param event settled export lifecycle event
     */
    @SubscribeEvent(thread = EventThreadAffinity.ASYNC)
    public void onExportLifecycle(final ExportLifecycleEvent.After event) {
        logger.info("DemoPlugin observed export: " + event.descriptor().kind() + " succeeded=" + event.succeeded());
    }

    @Override
    public void disable() throws Exception {
        logger.info("DemoPlugin disabled");
    }

    @Override
    public void shutdown() throws Exception {
        logger.info("DemoPlugin shutdown");
    }

    /**
     * Opens the declarative progress dialog and card window using current host theme tokens.
     *
     * @param uiHost host UI capability service
     */
    void previewDeclarativeUiApis(final UiHostCapabilityService uiHost) {
        final UiThemeTokens tokens = uiHost.themeTokens();
        final ProgressDialogRequest progressRequest =
                new ProgressDialogRequest(PROGRESS_DIALOG_ID, PROGRESS_DIALOG_TITLE, tokens.surfaceBackground());
        try (ProgressDialogHandle handle = uiHost.openProgressDialog(progressRequest)) {
            handle.setProgress(PROGRESS_COMPLETED_STEP, PROGRESS_TOTAL_STEPS);
        }
        final CardWindowRequest cardRequest = new CardWindowRequest(
                CARD_WINDOW_ID,
                CARD_WINDOW_TITLE,
                new CardWindowRequest.NavigationLabels(
                        CARD_CLOSE_LABEL, CARD_BACK_LABEL, CARD_NEXT_LABEL, CARD_DONE_LABEL),
                List.of(CardWindowRequest.Page.plain(CARD_WELCOME_HEADING, List.of(CARD_WELCOME_BODY))));
        context.disposableScope().register(uiHost.openCardWindow(cardRequest));
    }

    /**
     * Demonstration event published on the bus when the plugin is enabled, and logged by the
     * plugin's own subscriber.
     *
     * @param message human-readable text describing why the event was published
     */
    public record DemoEvent(String message) implements EventBus.TurboismEvent {}
}
