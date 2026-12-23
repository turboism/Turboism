package dev.turboism.plugin.demo;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.event.EventBus;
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

        context.eventBus().publish(new DemoEvent("DemoPlugin enabled"));

        logger.info("DemoPlugin enabled: 6 registrations enrolled in disposable scope");
    }

    /** Logs a public demo event delivered through the plugin event bus. */
    @SubscribeEvent
    public void onDemoEvent(final DemoEvent event) {
        logger.info("DemoPlugin received event: " + event.message());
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
     * Exercises the declarative progress, theme-token, and card-window APIs on a supplied UI host.
     *
     * @param uiHost host UI capability service
     */
    void previewDeclarativeUiApis(final UiHostCapabilityService uiHost) {
        final UiThemeTokens tokens = uiHost.themeTokens();
        final ProgressDialogRequest progressRequest =
                new ProgressDialogRequest("demo.progress", "Demo Progress", tokens.surfaceBackground());
        try (ProgressDialogHandle handle = uiHost.openProgressDialog(progressRequest)) {
            handle.setProgress(1, 1);
        }
        final CardWindowRequest cardRequest = new CardWindowRequest(
                "demo.card",
                "Demo Guide",
                new CardWindowRequest.NavigationLabels("Close", "Back", "Next", "Done"),
                List.of(CardWindowRequest.Page.plain("Welcome", List.of("Declarative card window"))));
        try (Registration card = uiHost.openCardWindow(cardRequest)) {
            // Closed immediately in reference preview.
        }
    }

    /**
     * Demonstration event published on the bus when the plugin is enabled, and logged by the
     * plugin's own subscriber.
     *
     * @param message human-readable text describing why the event was published
     */
    public record DemoEvent(String message) implements EventBus.TurboismEvent {}
}
