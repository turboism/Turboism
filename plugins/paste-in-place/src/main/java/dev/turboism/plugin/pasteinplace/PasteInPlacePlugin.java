package dev.turboism.plugin.pasteinplace;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.plugin.pasteinplace.service.InPlacePasteService;
import dev.turboism.plugin.pasteinplace.service.NativeCopyPasteInterceptor;
import dev.turboism.plugin.pasteinplace.ui.PasteToTargetsDialog;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.SwingUtilities;

/**
 * Registers the in-place paste action and its object context-menu entries.
 *
 * <p>Every registration is enrolled in the plugin's disposable scope, so disabling the plugin
 * withdraws the action and all menu entries without local bookkeeping.
 */
public final class PasteInPlacePlugin implements TurboismPlugin {

    private static final String ACTION_ID = "paste-in-place.duplicate";
    private static final String TARGETS_ACTION_ID = "paste-in-place.paste-to-targets";
    private static final int MENU_PRIORITY = 60;
    private static final int TARGETS_MENU_PRIORITY = 61;
    private static final Set<ObjectKind> MENU_KINDS =
            EnumSet.of(ObjectKind.PART, ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER, ObjectKind.ART_MESH);

    private PluginContext context;
    private PluginLocalization i18n;
    private PluginLogger logger;
    private InPlacePasteService service;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.i18n = context.localization();
        this.logger = context.logger();
        this.service = new InPlacePasteService(
                context, i18n, logger, InPlacePasteService.hostNotifier(context), PasteToTargetsDialog::prompt);
    }

    @Override
    public void enable() {
        final Registration action = context.actions()
                .register(
                        ACTION_ID,
                        ActionRegistry.Action.of(
                                ACTION_ID,
                                i18n.text("action.pasteInPlace.label"),
                                null,
                                invocation -> invocation.contextMenuSelection().ifPresent(service::run)));
        context.disposableScope().register(action);

        final Registration targetsAction = context.actions()
                .register(
                        TARGETS_ACTION_ID,
                        ActionRegistry.Action.of(
                                TARGETS_ACTION_ID,
                                i18n.text("action.pasteToTargets.label"),
                                null,
                                invocation -> invocation
                                        .contextMenuSelection()
                                        .ifPresent(selection -> SwingUtilities.invokeLater(
                                                () -> service.openPasteToTargets(selection)))));
        context.disposableScope().register(targetsAction);

        final ContextMenuRegistry menus = context.services().require(ContextMenuRegistry.class);
        for (final Location location : List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT)) {
            final Set<ObjectKind> supportedKinds = supportedKindsFor(location);
            if (supportedKinds.isEmpty()) {
                continue;
            }
            final Registration contribution = menus.contribute(new ContextMenuContribution(
                    "paste-in-place." + location.name().toLowerCase(Locale.ROOT) + ".duplicate",
                    ACTION_ID,
                    i18n.text("menu.pasteInPlace"),
                    null,
                    location,
                    supportedKinds,
                    MENU_PRIORITY,
                    selection -> !selection.items().isEmpty()));
            context.disposableScope().register(contribution);

            final Registration targetsContribution = menus.contribute(new ContextMenuContribution(
                    "paste-in-place." + location.name().toLowerCase(Locale.ROOT) + ".paste-to-targets",
                    TARGETS_ACTION_ID,
                    i18n.text("menu.pasteToTargets"),
                    null,
                    location,
                    supportedKinds,
                    TARGETS_MENU_PRIORITY,
                    selection -> !selection.items().isEmpty()));
            context.disposableScope().register(targetsContribution);
        }
        final NativeCopyPasteInterceptor interceptor =
                new NativeCopyPasteInterceptor(service, context.eventBus(), logger);
        context.disposableScope().register(interceptor);
        interceptor.attach();
        logger.info("Paste in Place enabled");
    }

    /** Intersects the plugin's target kinds with the host kinds allowed at {@code location}. */
    static Set<ObjectKind> supportedKindsFor(final Location location) {
        final EnumSet<ObjectKind> supported = EnumSet.copyOf(MENU_KINDS);
        supported.retainAll(location.supportedKinds());
        return Set.copyOf(supported);
    }
}
