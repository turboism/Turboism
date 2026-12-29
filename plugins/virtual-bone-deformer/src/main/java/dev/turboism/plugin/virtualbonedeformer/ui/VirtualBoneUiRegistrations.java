package dev.turboism.plugin.virtualbonedeformer.ui;

import dev.turboism.plugin.virtualbonedeformer.overlay.VirtualBoneCanvasOverlayCoordinator;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/** Registers canvas overlays, actions, and context menu contributions for Virtual Bone Deformer. */
public final class VirtualBoneUiRegistrations {

    private static final int MENU_PRIORITY_CREATE_RIG = 220;
    private static final int OVERLAY_PRIORITY = 100;
    private static final Set<ObjectKind> SUPPORTED_MENU_KINDS =
            Set.of(ObjectKind.ART_MESH, ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER);
    private static final List<Location> MENU_LOCATIONS =
            List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT);

    private VirtualBoneUiRegistrations() {}

    /**
     * Registers the canvas overlay, create-rig action, and context menu entries.
     *
     * @param context plugin context
     * @param logger plugin logger
     * @param i18n plugin localization
     * @param uiHost optional UI host capability service
     * @param canvasOverlay canvas overlay coordinator
     * @param overlayId canvas overlay identifier
     * @param createRigActionId create-rig action identifier
     * @param createHandler handler invoked when creating a new rig
     * @return list of created registrations
     */
    public static List<Registration> registerAll(
            final PluginContext context,
            final PluginLogger logger,
            final PluginLocalization i18n,
            final UiHostCapabilityService uiHost,
            final VirtualBoneCanvasOverlayCoordinator canvasOverlay,
            final String overlayId,
            final String createRigActionId,
            final Consumer<ActionRegistry.ActionContext> createHandler) {
        final List<Registration> registrations = new ArrayList<>();
        canvasOverlay.register(
                uiHost,
                overlayId,
                OVERLAY_PRIORITY,
                registrations,
                i18n.text(
                        "status.canvas_overlay_unavailable",
                        "Canvas overlay bridge is unavailable; tree and Inspector controls remain active."),
                logger);
        registrations.add(context.actions().register(createRigActionId, new ActionRegistry.Action() {
            @Override
            public String id() {
                return createRigActionId;
            }

            @Override
            public String label() {
                return i18n.text("action.create_rig");
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return createHandler;
            }
        }));
        context.services().find(ContextMenuRegistry.class).ifPresent(menus -> {
            for (final Location location : MENU_LOCATIONS) {
                try {
                    registrations.add(menus.contribute(new ContextMenuContribution(
                            "virtual-bone-deformer." + location.name().toLowerCase(Locale.ROOT) + ".create-rig",
                            createRigActionId,
                            i18n.text("action.create_rig"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_CREATE_RIG)));
                } catch (final UnsupportedOperationException ignored) {
                    // Host environment does not expose context menus.
                }
            }
        });
        return registrations;
    }
}
