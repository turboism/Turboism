package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Coordinates background agent harness detection and active Cubism model target SDK synchronization. */
final class AcpAgentDetectionCoordinator {

    /**
     * Backstop only: detection normally finishes in seconds per installed CLI. A first connect
     * without a persisted agent must not wait forever on a wedged harness executable.
     */
    private static final Duration DETECTION_WAIT_TIMEOUT = Duration.ofSeconds(60);

    private final AcpChatController controller;

    AcpAgentDetectionCoordinator(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void detectAgents() {
        if (controller.closed.get()) return;
        // An explicit Refresh re-probes even during a sweep. The pending flags coalesce a burst
        // of clicks into one extra sweep instead of queueing one sweep per click. The refresh flag
        // is published first so a sweep that consumes the request cannot miss it.
        controller.detectionRefresh.set(true);
        controller.detectionRequested.set(true);
        startDetection();
    }

    void detectAgentsIfNeeded() {
        if (controller.detectionCompleted.get()) return;
        startDetection();
    }

    /**
     * Starts one catalog probe sweep on the detection worker instead of the serial lifecycle
     * lane. Discovery spawns external processes, so running it inline delayed every user action
     * queued behind it. A caller that arrives during a sweep joins that sweep.
     */
    private CompletableFuture<Boolean> startDetection() {
        final CompletableFuture<Boolean> pass = new CompletableFuture<>();
        if (controller.closed.get() || !controller.detectionPass.compareAndSet(null, pass)) {
            final CompletableFuture<Boolean> running = controller.detectionPass.get();
            return running != null ? running : CompletableFuture.completedFuture(false);
        }
        try {
            controller.detection.execute(() -> runDetectionPass(pass));
        } catch (RejectedExecutionException ignored) {
            controller.detectionPass.compareAndSet(pass, null);
            pass.complete(false);
        }
        return pass;
    }

    /** Runs sweeps until no Refresh is pending, so the reported results reflect the last request. */
    private void runDetectionPass(final CompletableFuture<Boolean> pass) {
        try {
            while (!controller.closed.get() && sweepRequested()) {
                publishDetection(controller.detectionRefresh.getAndSet(false));
            }
        } catch (RuntimeException failure) {
            controller.context.logger().warn("Turboism ACP harness detection failed safely");
        } finally {
            controller.detectionPass.compareAndSet(pass, null);
            pass.complete(true);
            // A Refresh that arrived after the loop check saw this pass active; start the follow-up.
            if (!controller.closed.get() && controller.detectionRequested.get()) startDetection();
        }
    }

    /** The first sweep of a controller runs without a Refresh, so an unset flag still counts. */
    private boolean sweepRequested() {
        return controller.detectionRequested.getAndSet(false) || !controller.detectionCompleted.get();
    }

    /**
     * Probes the catalog and publishes the result. Only a user Refresh drops the probe cache;
     * a background sweep reuses it so opening a window costs no new harness processes.
     */
    private void publishDetection(final boolean refresh) {
        if (refresh) AgentAvailability.invalidate();
        final List<AgentProfile> profiles = AgentCatalog.profiles();
        final Map<String, AgentAvailability.Detection> results = AgentAvailability.discoverAll(
                profiles, detail -> controller.context.logger().info("Harness detection: " + detail));
        final Map<String, String> detected = new LinkedHashMap<>();
        AgentProfile firstAvailable = null;
        for (AgentProfile profile : profiles) {
            final AgentAvailability.Detection result =
                    results.getOrDefault(profile.id(), AgentAvailability.NOT_INSTALLED);
            if (result.available() && result.executable() != null) {
                detected.put(profile.id(), result.executable().toString());
                if (firstAvailable == null) {
                    firstAvailable = profile;
                }
            } else {
                detected.put(profile.id(), "");
            }
        }
        controller.detectionCompleted.set(true);
        if (firstAvailable != null) {
            final String selectedId = firstAvailable.id();
            if (inferAgent(selectedId)) {
                controller.context.logger().info("ACP auto-detection: selected available agent '" + selectedId + "'");
                controller.ui(() -> controller.view.showAgentSelected(selectedId));
            }
        }
        controller.ui(() -> {
            controller.view.showDetectionResults(results);
            controller.view.showDetectedAgents(detected);
        });
    }

    /**
     * Applies the detected agent only while the selection is still automatic.
     *
     * <p>Detection runs off the lifecycle lane, so every guard is re-read here: a persisted id, an
     * in-flight settings write, or a user edit on the window all outrank the probe result.</p>
     */
    private boolean inferAgent(final String agentId) {
        if (controller.closed.get()
                || controller.settings.hasPersistedAgentId()
                || controller.pendingSettings.get() != null) {
            return false;
        }
        if (controller.view.isUserSelectionDirty()) return false;
        return controller.settings.applyInferredAgentId(agentId);
    }

    /** Blocks the serial lane only until the first detection resolves the inferred agent. */
    void awaitDetectionBeforeConnect() {
        if (controller.detectionCompleted.get()) return;
        final CompletableFuture<Boolean> pass = startDetection();
        try {
            pass.get(DETECTION_WAIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException | ExecutionException failure) {
            controller.context.logger().warn("Turboism ACP harness detection did not finish before connecting");
        }
    }

    /** Releases the detection worker and unblocks any connect that still waits on a sweep. */
    void stopDetection() {
        final CompletableFuture<Boolean> running = controller.detectionPass.getAndSet(null);
        controller.detectionRequested.set(false);
        controller.detectionRefresh.set(false);
        controller.detection.shutdownNow();
        if (running != null) running.complete(false);
    }

    AcpTargetSdk targetSdk() {
        synchronized (controller.targetSdkLock) {
            if (controller.targetSdkEditorBound) {
                return controller.editorTargetSdk != null ? controller.editorTargetSdk : AcpTargetSdk.AUTO;
            }
        }
        return controller.settings.targetSdk();
    }

    List<AcpTargetSdk> targetSdkChoices() {
        synchronized (controller.targetSdkLock) {
            return controller.targetSdkChoices;
        }
    }

    void syncTargetSdkFromEditor() {
        if (controller.closed.get()) return;
        final CubismModelAccess modelAccess = controller.context.cubism().model();
        if (modelAccess == null || !modelAccess.isAvailable()) {
            clearSupportedTargetSdkChoicesCache();
            publishTargetSdkState(false, null, AcpChatController.DEFAULT_TARGET_SDK_CHOICES, false);
            return;
        }
        try {
            final CubismModel active = modelAccess.active();
            final AcpTargetSdk current = active.targetVersion()
                    .map(AcpTargetSdk::fromModelTargetVersion)
                    .orElse(AcpTargetSdk.AUTO);
            final List<AcpTargetSdk> choices = resolveSupportedTargetSdkChoices(modelAccess, active);
            publishTargetSdkState(true, current, choices, false);
        } catch (IllegalStateException noActiveModel) {
            publishTargetSdkState(false, null, AcpChatController.DEFAULT_TARGET_SDK_CHOICES, false);
        } catch (UnsupportedOperationException | CubismPermissionException unavailable) {
            clearSupportedTargetSdkChoicesCache();
            if (!controller.targetSdkHostUnsupportedLogged) {
                controller.targetSdkHostUnsupportedLogged = true;
                controller
                        .context
                        .logger()
                        .warn("Turboism ACP target SDK sync is unavailable on this Cubism host: "
                                + unavailable.getClass().getSimpleName()
                                + " ("
                                + unavailable.getMessage()
                                + ")");
            }
            publishTargetSdkState(false, null, AcpChatController.DEFAULT_TARGET_SDK_CHOICES, false);
        } catch (RuntimeException transientFailure) {
            // Keep the last confirmed state during transient host transitions; the next event or focus hook retries.
        }
    }

    void setTargetSdk(final AcpTargetSdk sdk) {
        final AcpTargetSdk next = Objects.requireNonNull(sdk, "sdk");
        final CubismModelAccess modelAccess = controller.context.cubism().model();
        if (modelAccess != null && modelAccess.isAvailable()) {
            final Optional<ModelTargetVersion> hostVersion = next.toModelTargetVersion();
            if (hostVersion.isPresent()) {
                try {
                    final CubismModel active = modelAccess.active();
                    active.setTargetVersion(hostVersion.orElseThrow());
                    final List<AcpTargetSdk> choices = resolveSupportedTargetSdkChoices(modelAccess, active);
                    controller.settings.writeTargetSdk(next);
                    publishTargetSdkState(true, next, choices, true);
                    return;
                } catch (IllegalStateException noActiveModel) {
                    controller.settings.writeTargetSdk(next);
                    publishTargetSdkState(false, null, AcpChatController.DEFAULT_TARGET_SDK_CHOICES, true);
                    return;
                } catch (IllegalArgumentException | UnsupportedOperationException | CubismPermissionException failure) {
                    controller
                            .context
                            .logger()
                            .warn("Turboism ACP could not apply target SDK to Cubism Editor: "
                                    + failure.getClass().getSimpleName()
                                    + " ("
                                    + failure.getMessage()
                                    + ")");
                    syncTargetSdkFromEditor();
                    final AcpTargetSdk confirmed = targetSdk();
                    final List<AcpTargetSdk> confirmedChoices = targetSdkChoices();
                    controller.ui(() -> controller.view.showTargetSdk(confirmed, confirmedChoices));
                    return;
                }
            }
            if (isTargetSdkEditorBound()) {
                syncTargetSdkFromEditor();
                final AcpTargetSdk confirmed = targetSdk();
                final List<AcpTargetSdk> confirmedChoices = targetSdkChoices();
                controller.ui(() -> controller.view.showTargetSdk(confirmed, confirmedChoices));
                return;
            }
        } else {
            clearSupportedTargetSdkChoicesCache();
        }
        controller.settings.writeTargetSdk(next);
        publishTargetSdkState(false, null, AcpChatController.DEFAULT_TARGET_SDK_CHOICES, true);
    }

    private boolean isTargetSdkEditorBound() {
        synchronized (controller.targetSdkLock) {
            return controller.targetSdkEditorBound;
        }
    }

    private List<AcpTargetSdk> resolveSupportedTargetSdkChoices(
            final CubismModelAccess modelAccess, final CubismModel active) {
        synchronized (controller.targetSdkLock) {
            if (controller.cachedSupportedTargetSdkModelAccess == modelAccess
                    && controller.cachedSupportedTargetSdkChoices != null) {
                return controller.cachedSupportedTargetSdkChoices;
            }
        }
        final List<AcpTargetSdk> mapped = AcpTargetSdk.fromSupportedVersions(active.supportedTargetVersions());
        final List<AcpTargetSdk> resolved = mapped.isEmpty() ? AcpChatController.DEFAULT_TARGET_SDK_CHOICES : mapped;
        synchronized (controller.targetSdkLock) {
            if (!controller.closed.get()) {
                controller.cachedSupportedTargetSdkModelAccess = modelAccess;
                controller.cachedSupportedTargetSdkChoices = resolved;
            }
        }
        return resolved;
    }

    void clearSupportedTargetSdkChoicesCache() {
        synchronized (controller.targetSdkLock) {
            controller.cachedSupportedTargetSdkModelAccess = null;
            controller.cachedSupportedTargetSdkChoices = null;
        }
    }

    private void publishTargetSdkState(
            final boolean editorBound,
            final AcpTargetSdk observedEditorSdk,
            final List<AcpTargetSdk> availableChoices,
            final boolean forceViewUpdate) {
        final AcpTargetSdk effective;
        final List<AcpTargetSdk> choices = availableChoices == null || availableChoices.isEmpty()
                ? AcpChatController.DEFAULT_TARGET_SDK_CHOICES
                : availableChoices;
        final boolean shouldNotify;
        synchronized (controller.targetSdkLock) {
            controller.targetSdkEditorBound = editorBound;
            controller.editorTargetSdk = editorBound ? observedEditorSdk : null;
            controller.targetSdkChoices = choices;
            effective = editorBound
                    ? (observedEditorSdk != null ? observedEditorSdk : AcpTargetSdk.AUTO)
                    : controller.settings.targetSdk();
            shouldNotify = forceViewUpdate
                    || controller.lastPublishedTargetSdk != effective
                    || !Objects.equals(controller.lastPublishedTargetSdkChoices, choices);
            if (shouldNotify) {
                controller.lastPublishedTargetSdk = effective;
                controller.lastPublishedTargetSdkChoices = choices;
            }
        }
        if (shouldNotify) {
            controller.ui(() -> controller.view.showTargetSdk(effective, choices));
        }
    }
}
