package dev.turboism.plugin.virtualbonedeformer.overlay;

import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates the interactive host canvas overlay surface and pointer/cancel drag lifecycle for
 * virtual bone rigs, with fail-closed fallback when the native canvas overlay bridge is unavailable.
 */
public final class VirtualBoneCanvasOverlayCoordinator {

    /**
     * Callback boundary connecting the canvas overlay coordinator to plugin rig state without
     * coupling {@code overlay} back to the root plugin package.
     */
    public interface Host {
        /**
         * Returns whether the plugin is currently enabled.
         *
         * @return {@code true} when enabled
         */
        boolean isEnabled();

        /**
         * Resolves the target model GUID for interactive overlay events.
         *
         * @return the target model GUID, if available
         */
        Optional<String> resolveTargetModelGuid();

        /**
         * Ensures and returns the current overlay scene for {@code modelGuid}.
         *
         * @param modelGuid model GUID
         * @return current overlay scene, or {@code null} when unavailable
         */
        BoneOverlayScene ensureOverlayUpToDate(String modelGuid);

        /**
         * Returns the mutable rig map for {@code modelGuid}, or {@code null} if unloaded.
         *
         * @param modelGuid model GUID
         * @return rig map keyed by rig ID, or {@code null}
         */
        Map<String, VirtualBoneRig> rigsForModel(String modelGuid);

        /**
         * Returns live parameter values for {@code modelGuid}.
         *
         * @param modelGuid model GUID
         * @return parameter values keyed by parameter ID
         */
        Map<String, Double> liveParameterValues(String modelGuid);

        /**
         * Marks {@code rig} dirty in the overlay cache after an interactive drag update.
         *
         * @param rig updated rig
         */
        void markRigDirty(VirtualBoneRig rig);

        /**
         * Commits and persists {@code rig} when a drag completes.
         *
         * @param rig updated rig
         */
        void commitRig(VirtualBoneRig rig);

        /**
         * Restores tree views after a cancelled drag reverts {@code modelGuid} to its initial rig.
         *
         * @param modelGuid model GUID
         */
        void syncTrees(String modelGuid);

        /**
         * Emits a user-facing status notification when falling back from interactive overlay mode.
         *
         * @param level notification level
         * @param message localized message text
         */
        void notifyStatus(String level, String message);
    }

    private record ActiveBoneDrag(
            String modelGuid, BoneOverlayScene.ManipulationHandle handle, VirtualBoneRig initialRig) {}

    private final Host host;
    private volatile CanvasOverlaySurface overlaySurface;
    private volatile boolean canvasOverlayReady;
    private volatile ActiveBoneDrag activeBoneDrag;

    /**
     * Creates a new {@code VirtualBoneCanvasOverlayCoordinator}.
     *
     * @param host callback host for rig state and scene updates
     */
    public VirtualBoneCanvasOverlayCoordinator(final Host host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Returns whether a live {@link CanvasOverlaySurface} is currently attached.
     *
     * @return {@code true} when interactive canvas overlay rendering and pointer dispatch are ready
     */
    public boolean isReady() {
        return canvasOverlayReady;
    }

    /**
     * Returns whether an active {@link CanvasOverlaySurface} is open.
     *
     * @return {@code true} when a surface is attached
     */
    public boolean hasSurface() {
        return overlaySurface != null;
    }

    /**
     * Registers either an interactive {@link CanvasOverlaySurface} or a passive fallback overlay
     * contribution with the host UI service.
     *
     * @param uiHost host UI capability service (may be {@code null})
     * @param overlayId stable overlay contribution ID
     * @param priority overlay Z-priority
     * @param registrations plugin registration list for lifecycle cleanup
     * @param unavailableMessage localized fallback status message
     * @param logger plugin logger
     */
    public void register(
            final UiHostCapabilityService uiHost,
            final String overlayId,
            final int priority,
            final List<Registration> registrations,
            final String unavailableMessage,
            final PluginLogger logger) {
        if (uiHost == null || !uiHost.isAvailable()) {
            canvasOverlayReady = false;
            return;
        }
        final OverlayContribution contribution = new OverlayContribution(overlayId, "canvas", priority);
        try {
            final CanvasOverlayCapabilityStatus capabilities = uiHost.canvasOverlayCapabilities();
            if (capabilities != null && capabilities.isReady()) {
                final CanvasOverlaySurface surface = uiHost.openCanvasOverlay(contribution);
                surface.setPointerListener(new BoneCanvasPointerListener());
                this.overlaySurface = surface;
                this.canvasOverlayReady = true;
                registrations.add(surface);
                return;
            }
        } catch (final UnsupportedOperationException | IllegalStateException ex) {
            this.overlaySurface = null;
            this.canvasOverlayReady = false;
            logger.info("Interactive canvas overlay surface unavailable; falling back: " + ex.getMessage());
        }
        this.canvasOverlayReady = false;
        try {
            registrations.add(uiHost.contributeOverlay(contribution));
            host.notifyStatus("INFO", unavailableMessage);
        } catch (final UnsupportedOperationException ignored) {
            logger.info("Canvas overlay host surface is unavailable in this environment");
        }
    }

    /**
     * Publishes the current overlay scene for {@code modelGuid} to the attached surface, if any.
     *
     * @param modelGuid model GUID
     * @param logger plugin logger
     */
    public void publishScene(final String modelGuid, final PluginLogger logger) {
        final CanvasOverlaySurface surface = this.overlaySurface;
        if (surface == null) {
            return;
        }
        final BoneOverlayScene scene = host.ensureOverlayUpToDate(modelGuid);
        try {
            surface.setScene(scene == null ? CanvasOverlayScene.EMPTY : scene.toCanvasOverlayScene());
        } catch (final RuntimeException failure) {
            logger.warn("Failed to publish virtual bone overlay scene: " + failure.getMessage());
        }
    }

    /**
     * Clears any active drag associated with {@code modelGuid} and publishes the updated scene.
     *
     * @param modelGuid unloaded model GUID
     * @param logger plugin logger
     */
    public void onModelUnloaded(final String modelGuid, final PluginLogger logger) {
        final ActiveBoneDrag drag = activeBoneDrag;
        if (drag != null && modelGuid.equals(drag.modelGuid())) {
            activeBoneDrag = null;
        }
        publishScene(modelGuid, logger);
    }

    /** Resets all coordinator state during plugin shutdown. */
    public void reset() {
        activeBoneDrag = null;
        overlaySurface = null;
        canvasOverlayReady = false;
    }

    private final class BoneCanvasPointerListener implements CanvasOverlayPointerListener {

        @Override
        public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
            if (!host.isEnabled() || event.button() != CanvasPointerButton.PRIMARY) {
                return CanvasPointerDisposition.IGNORED;
            }
            final Optional<String> modelGuidOpt = host.resolveTargetModelGuid();
            if (modelGuidOpt.isEmpty()) {
                return CanvasPointerDisposition.IGNORED;
            }
            final String modelGuid = modelGuidOpt.get();
            final BoneOverlayScene scene = host.ensureOverlayUpToDate(modelGuid);
            if (scene == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final Optional<BoneOverlayScene.ManipulationHandle> hit = BoneOverlayInteractionController.hitTest(
                    scene, event.canvasPosition().x(), event.canvasPosition().y());
            if (hit.isEmpty()) {
                return CanvasPointerDisposition.IGNORED;
            }
            final BoneOverlayScene.ManipulationHandle handle = hit.get();
            final Map<String, VirtualBoneRig> modelMap = host.rigsForModel(modelGuid);
            if (modelMap == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final VirtualBoneRig rig = modelMap.get(handle.rigId());
            if (rig == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            activeBoneDrag = new ActiveBoneDrag(modelGuid, handle, rig);
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (!host.isEnabled() || drag == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final Map<String, VirtualBoneRig> modelMap = host.rigsForModel(drag.modelGuid());
            if (modelMap == null) {
                activeBoneDrag = null;
                return CanvasPointerDisposition.IGNORED;
            }
            final VirtualBoneRig currentRig = modelMap.get(drag.handle().rigId());
            if (currentRig == null) {
                activeBoneDrag = null;
                return CanvasPointerDisposition.IGNORED;
            }
            final RigPoseState pose =
                    RigEvaluator.evaluateKinematic(currentRig, host.liveParameterValues(drag.modelGuid()));
            final VirtualBoneRig updated = BoneOverlayInteractionController.applyHandleDrag(
                    currentRig,
                    pose,
                    drag.handle(),
                    event.canvasPosition().x(),
                    event.canvasPosition().y());
            modelMap.put(updated.rigId(), updated);
            host.markRigDirty(updated);
            final CanvasOverlaySurface surface = overlaySurface;
            if (surface != null) {
                final BoneOverlayScene scene = host.ensureOverlayUpToDate(drag.modelGuid());
                surface.setScene(scene == null ? CanvasOverlayScene.EMPTY : scene.toCanvasOverlayScene());
            }
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (!host.isEnabled() || drag == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            activeBoneDrag = null;
            final Map<String, VirtualBoneRig> modelMap = host.rigsForModel(drag.modelGuid());
            if (modelMap == null) {
                return CanvasPointerDisposition.CONSUMED;
            }
            final VirtualBoneRig currentRig = modelMap.get(drag.handle().rigId());
            if (currentRig == null) {
                return CanvasPointerDisposition.CONSUMED;
            }
            final RigPoseState pose =
                    RigEvaluator.evaluateKinematic(currentRig, host.liveParameterValues(drag.modelGuid()));
            final VirtualBoneRig updated = BoneOverlayInteractionController.applyHandleDrag(
                    currentRig,
                    pose,
                    drag.handle(),
                    event.canvasPosition().x(),
                    event.canvasPosition().y());
            host.commitRig(updated);
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public boolean onDragCancel() {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (drag == null) {
                return false;
            }
            activeBoneDrag = null;
            final Map<String, VirtualBoneRig> modelMap = host.rigsForModel(drag.modelGuid());
            if (modelMap != null) {
                modelMap.put(drag.initialRig().rigId(), drag.initialRig());
                host.markRigDirty(drag.initialRig());
                host.syncTrees(drag.modelGuid());
                final CanvasOverlaySurface surface = overlaySurface;
                if (surface != null) {
                    final BoneOverlayScene scene = host.ensureOverlayUpToDate(drag.modelGuid());
                    surface.setScene(scene == null ? CanvasOverlayScene.EMPTY : scene.toCanvasOverlayScene());
                }
            }
            return true;
        }
    }
}
