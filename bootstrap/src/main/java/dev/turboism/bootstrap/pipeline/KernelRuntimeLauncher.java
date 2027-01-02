package dev.turboism.bootstrap.pipeline;

import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.bootstrap.weave.PremainMirrorHookSlots;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.EditorCommandSliceRecords;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.compat.CubismHostCompatibilityResolver;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Resolves the located host's declared identity, extracts exactly the
 * verification records the admission resolution granted, and starts the
 * preview runtime with them.
 *
 * <p>The whole-artifact digest no longer decides the product version or
 * startup eligibility. A byte-identical reviewed artifact takes the exact
 * path; a declared-but-unreviewed artifact is admitted per slice by the
 * compatibility resolver and may degrade gracefully. Record extraction stays
 * fail-closed: a missing embedded record aborts the start.</p>
 */
public final class KernelRuntimeLauncher {

    private static final String CORE_ARTIFACT_FILE_NAME = "Live2DCubismCore.jar";
    private static final String STATE_DIR = "state";
    private static final String VERIFICATION_DIR = "verification";

    private static final String SLICE_PROJECT_WORKSPACE = "project-workspace";
    private static final String SLICE_EDITOR_MODEL = "editor-model";
    private static final String SLICE_CORE_MODEL_READ = "core-model-read";
    private static final String SLICE_UI_MAIN_TOOLBAR = "ui-main-toolbar";
    private static final String SLICE_UI_EMBEDDED_PANEL = "ui-embedded-panel";
    private static final String SLICE_UI_TOP_MENU = "ui-top-menu";
    private static final String SLICE_EDITOR_FILE_COMMANDS = "editor-file-commands";
    private static final String SLICE_UI_CONTROL_APPEARANCE = "ui-control-appearance";
    private static final String SLICE_INTEGRATION_EXTERNAL_APP = "integration-external-app";
    private static final String SLICE_UI_BOUNDING_BOX_OVERLAY = "ui-bounding-box-overlay";
    private static final String SLICE_UI_STATUS_BAR = "ui-status-bar";
    private static final String SLICE_CLIPMASK = "clipmask";
    private static final String SLICE_AUTOBACKUP = "autobackup";
    private static final String SLICE_PROTECTED_EXPORT = "protected-export";
    private static final String SLICE_EDITOR_COMMAND_MODELING = "editor-command-modeling";
    private static final String SLICE_EDITOR_COMMAND_ANIMATION = "editor-command-animation";
    private static final String SLICE_EDITOR_COMMAND_EXPORT = "editor-command-export";
    private static final String SLICE_EDITOR_COMMAND_EXTENDED = "editor-command-extended";

    private KernelRuntimeLauncher() {}

    /**
     * Host artifact resolution outcome handed to {@link #start}.
     *
     * <p>{@code profile} is always the host-declared version.
     * {@code fullRuntimeAdmission} describes exact artifact admission only;
     * compatible hosts prove each runtime or premain hook independently.</p>
     */
    public record ResolvedHost(
            HostClassLocator.LocatedHost host,
            CompatibilityResolution resolution,
            String profile,
            Path coreArtifact,
            boolean fullRuntimeAdmission) {
        /** @return whether the host was admitted by structural compatibility */
        boolean compatibilityAdmission() {
            return resolution.mode() == CompatibilityResolution.Mode.COMPATIBLE;
        }
    }

    /** Callback that creates and starts the kernel runtime instance. */
    @FunctionalInterface
    public interface KernelRuntimeStarter {
        /**
         * Starts the kernel runtime.
         *
         * @return the started kernel runtime
         * @throws Throwable when runtime startup fails
         */
        KernelRuntime start() throws Throwable;
    }

    /**
     * Awaits the Cubism host class and resolves declared identity plus slice
     * admission. Empty when the host was never observed; throws when the host
     * is present but its identity or base capability fails admission.
     *
     * @param instrumentation active JVM instrumentation instance
     * @param options parsed agent options
     * @return resolved host information, or empty when the host class was never observed
     * @throws Exception when host identity or base runtime admission fails
     */
    public static Optional<ResolvedHost> resolveHost(final Instrumentation instrumentation, final AgentOptions options)
            throws Exception {
        final Optional<HostClassLocator.LocatedHost> located =
                new HostClassLocator().await(instrumentation, options.hostClassName(), options.detectionTimeout());
        if (located.isEmpty()) {
            return Optional.empty();
        }
        final HostClassLocator.LocatedHost host = located.orElseThrow();
        final Path coreCandidate = host.artifact()
                .resolveSibling(CORE_ARTIFACT_FILE_NAME)
                .toAbsolutePath()
                .normalize();
        final Path coreArtifact = Files.isRegularFile(coreCandidate) ? coreCandidate : null;
        final CompatibilityResolution resolution =
                CubismHostCompatibilityResolver.resolve(host.artifact(), coreArtifact);
        switch (resolution.mode()) {
            case REJECTED ->
                throw new IOException("Cubism host identity rejected: "
                        + resolution.identityProbe().status() + " — " + resolution.detail());
            case COMPATIBLE, VERIFIED -> {
                if (!resolution.runtimeAdmitted()) {
                    throw new IOException("Cubism host " + resolution.declaredVersion()
                            + " admitted no base runtime capability: " + resolution.detail());
                }
            }
            default -> throw new IllegalStateException("unknown resolution mode");
        }
        return Optional.of(new ResolvedHost(
                host,
                resolution,
                resolution.declaredVersion(),
                coreArtifact,
                resolution.mode() == CompatibilityResolution.Mode.VERIFIED
                        && ReviewedHostArtifacts.admitsFullRuntime(resolution.declaredVersion())));
    }

    /**
     * Runs {@code starter}; on failure the currently installed premain
     * transformer hooks are closed if they are still the given candidates.
     *
     * @param candidate installed premain mesh-mirror hook handle, or {@code null}
     * @param warpAltCandidate installed premain warp-alt-mirror hook handle, or {@code null}
     * @param starter runtime startup callback
     * @return the started kernel runtime
     * @throws Throwable when startup or cleanup fails
     */
    public static KernelRuntime startKernelRuntime(
            final AutoCloseable candidate, final AutoCloseable warpAltCandidate, final KernelRuntimeStarter starter)
            throws Throwable {
        try {
            return starter.start();
        } catch (Throwable failure) {
            // @containment-exempt: closePremainRuntimeHooks runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            try {
                closePremainRuntimeHooks(candidate, warpAltCandidate);
            } catch (Throwable cleanupFailure) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            FatalErrors.rethrowIfFatal(toThrow);
            throw toThrow;
        }
    }

    /**
     * Closes a duplicate kernel runtime and its associated premain hook candidates, ensuring hook
     * cleanup still executes if runtime shutdown throws.
     *
     * @param runtimeClose runnable that closes the duplicate runtime
     * @param candidate installed premain mesh-mirror hook handle, or {@code null}
     * @param warpAltCandidate installed premain warp-alt-mirror hook handle, or {@code null}
     */
    public static void closeDuplicateRuntimeAndHooks(
            final Runnable runtimeClose, final AutoCloseable candidate, final AutoCloseable warpAltCandidate) {
        try {
            runtimeClose.run();
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: closePremainRuntimeHooks runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            try {
                closePremainRuntimeHooks(candidate, warpAltCandidate);
            } catch (Throwable cleanupFailure) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }
        closePremainRuntimeHooks(candidate, warpAltCandidate);
    }

    /**
     * Closes both runtime-dependent premain hooks even when either cleanup fails.
     *
     * @param mesh installed premain mesh-mirror hook handle, or {@code null}
     * @param warp installed premain warp-alt-mirror hook handle, or {@code null}
     */
    public static void closePremainRuntimeHooks(final AutoCloseable mesh, final AutoCloseable warp) {
        Throwable failure = null;
        try {
            PremainMirrorHookSlots.closeCurrent(PremainMirrorHookSlots.WARP_ALT_MIRROR, warp);
        } catch (Throwable problem) {
            // @containment-exempt: all hooks closed despite failure before rethrow with fatal prioritized
            failure = FatalErrors.mergeForCleanup(failure, problem);
        }
        try {
            PremainMirrorHookSlots.closeCurrent(PremainMirrorHookSlots.MESH_MIRROR, mesh);
        } catch (Throwable problem) {
            // @containment-exempt: all hooks closed despite failure before rethrow with fatal prioritized
            failure = FatalErrors.mergeForCleanup(failure, problem);
        }
        if (failure != null) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("premain runtime-hook cleanup failed", failure);
        }
    }

    /**
     * Extracts the record set the resolution admitted and starts the preview
     * runtime. Slices the resolution rejected contribute no record, so the
     * runtime degrades exactly those capabilities.
     *
     * @param options parsed agent options
     * @param resolved resolved Cubism host details
     * @return the started kernel runtime
     * @throws Throwable when runtime startup fails
     */
    public static KernelRuntime start(final AgentOptions options, final ResolvedHost resolved) throws Throwable {
        return start(options, resolved, runtime -> {});
    }

    /**
     * Starts plugins only after the caller finishes binding the runtime-dependent hooks.
     *
     * @param options parsed agent options
     * @param resolved resolved Cubism host details
     * @param beforePlugins callback invoked before plugins load
     * @return the started kernel runtime
     * @throws Throwable when runtime startup fails
     */
    public static KernelRuntime start(
            final AgentOptions options,
            final ResolvedHost resolved,
            final java.util.function.Consumer<KernelRuntime> beforePlugins)
            throws Throwable {
        return start(options, resolved, beforePlugins, runtime -> {});
    }

    /**
     * Extracts admitted verification records and starts the kernel runtime with pre- and
     * post-plugin lifecycle callbacks.
     *
     * @param options parsed agent options
     * @param resolved resolved Cubism host details
     * @param beforePlugins callback invoked before plugins load
     * @param afterPlugins callback invoked after plugins load
     * @return the started kernel runtime
     * @throws Throwable when runtime startup fails
     */
    public static KernelRuntime start(
            final AgentOptions options,
            final ResolvedHost resolved,
            final java.util.function.Consumer<KernelRuntime> beforePlugins,
            final java.util.function.Consumer<KernelRuntime> afterPlugins)
            throws Throwable {
        final Path home = options.home();
        final CompatibilityResolution resolution = resolved.resolution();
        final EditorCommandSliceRecords editorCommandSliceRecords = EditorCommandSliceRecords.ofNullable(
                extractContract(home, resolution, SLICE_EDITOR_COMMAND_MODELING),
                extractContract(home, resolution, SLICE_EDITOR_COMMAND_ANIMATION),
                extractContract(home, resolution, SLICE_EDITOR_COMMAND_EXPORT),
                extractContract(home, resolution, SLICE_EDITOR_COMMAND_EXTENDED),
                extractContract(home, resolution, CompatibilityResolution.SHAPE_COPY_PASTE_SLICE),
                extractContract(home, resolution, CompatibilityResolution.CANVAS_OVERLAY_SLICE),
                extractContract(home, resolution, CompatibilityResolution.DEFORM_BRUSH_SLICE),
                extractContract(home, resolution, CompatibilityResolution.TEMP_SNAPSHOT_SLICE));
        return KernelRuntime.start(
                home,
                extractContract(home, resolution, SLICE_PROJECT_WORKSPACE),
                extractContract(home, resolution, SLICE_EDITOR_MODEL),
                extractContract(home, resolution, SLICE_CORE_MODEL_READ),
                extractContract(home, resolution, SLICE_UI_MAIN_TOOLBAR),
                extractContract(home, resolution, SLICE_UI_EMBEDDED_PANEL),
                extractContract(home, resolution, SLICE_UI_TOP_MENU),
                extractContract(home, resolution, SLICE_EDITOR_FILE_COMMANDS),
                // Palette filtering reads native member names from the control-appearance record.
                extractContract(home, resolution, SLICE_UI_CONTROL_APPEARANCE),
                // The typed external-application commands own the WebSocket selectors.
                extractContract(home, resolution, SLICE_INTEGRATION_EXTERNAL_APP),
                extractContract(home, resolution, SLICE_UI_BOUNDING_BOX_OVERLAY),
                Optional.ofNullable(extractContract(home, resolution, SLICE_UI_STATUS_BAR)),
                Optional.ofNullable(extractContract(home, resolution, SLICE_CLIPMASK)),
                extractContract(home, resolution, SLICE_AUTOBACKUP),
                // The protected-export record supplies the export-settings hook's chooser-redirect
                // seam; the bound slice contract decides whether this host carries it.
                Optional.ofNullable(extractContract(home, resolution, SLICE_PROTECTED_EXPORT)),
                resolved.host().artifact(),
                resolved.coreArtifact(),
                resolved.host().classLoader(),
                resolution,
                beforePlugins,
                afterPlugins,
                Optional.ofNullable(extractContract(home, resolution, CompatibilityResolution.WORKSPACE_CONTROL_SLICE)),
                options.safeMode(),
                editorCommandSliceRecords);
    }

    /**
     * Extracts the record bound to {@code sliceId} when admission granted one.
     * Slices without usable capabilities cannot supply startup evidence.
     * A missing record for a usable slice still blocks startup.
     */
    private static Path extractContract(final Path home, final CompatibilityResolution resolution, final String sliceId)
            throws IOException {
        final CompatibilityResolution.SliceResolution slice = resolution.slice(sliceId);
        return slice.contract()
                .filter(contract ->
                        !contract.compatible() || !contract.capabilities().isEmpty())
                .map(contract -> {
                    try {
                        return extract(home, contract.recordFileName());
                    } catch (IOException failure) {
                        throw new java.io.UncheckedIOException(failure);
                    }
                })
                .orElse(null);
    }

    private static Path extract(final Path home, final String fileName) throws IOException {
        return HookEnvironment.extractVerificationRecord(home.resolve(STATE_DIR).resolve(VERIFICATION_DIR), fileName);
    }
}
