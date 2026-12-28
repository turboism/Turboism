package dev.turboism.pluginmanagement.install;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Coordinates single-flight interactive and multi-path plugin installations on a serial worker lane.
 */
public final class PluginInstallOrchestrator {
    private final PackageChooser packageChooser;
    private final ExecutorService installExecutor;
    private final AtomicBoolean active;
    private final BooleanSupplier recoveryRequired;
    private final Function<Optional<Path>, OperationResult> stageAction;
    private final AtomicReference<InstallRequest> currentInstall = new AtomicReference<>();

    /**
     * Creates an install orchestrator bound to a package chooser, serial executor, and staging callback.
     *
     * @param packageChooser async package chooser
     * @param installExecutor serial worker executor
     * @param active lifecycle active flag shared with the owning service
     * @param recoveryRequired supplier indicating whether pending journal recovery blocks mutations
     * @param stageAction callback that validates and stages/hot-applies a single selected package path
     */
    public PluginInstallOrchestrator(
            final PackageChooser packageChooser,
            final ExecutorService installExecutor,
            final AtomicBoolean active,
            final BooleanSupplier recoveryRequired,
            final Function<Optional<Path>, OperationResult> stageAction) {
        this.packageChooser = Objects.requireNonNull(packageChooser, "packageChooser");
        this.installExecutor = Objects.requireNonNull(installExecutor, "installExecutor");
        this.active = Objects.requireNonNull(active, "active");
        this.recoveryRequired = Objects.requireNonNull(recoveryRequired, "recoveryRequired");
        this.stageAction = Objects.requireNonNull(stageAction, "stageAction");
    }

    /**
     * Initiates an interactive plugin installation via the configured {@link PackageChooser}.
     *
     * @param completion callback receiving the terminal operation result
     */
    public void requestInstall(final Consumer<OperationResult> completion) {
        final Consumer<OperationResult> requested = Objects.requireNonNull(completion, "completion");
        if (!active.get()) {
            requested.accept(cancelledInstall());
            return;
        }
        if (recoveryRequired.getAsBoolean()) {
            requested.accept(pendingRecoveryRequired());
            return;
        }
        final InstallRequest request = new InstallRequest(requested, currentInstall);
        if (!currentInstall.compareAndSet(null, request)) {
            requested.accept(OperationResult.rejected(
                    "PLUGIN_INSTALL_BUSY", "Another plugin installation is already in progress."));
            return;
        }
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            packageChooser.choose(selection -> selected(selection, request));
        } catch (RuntimeException failure) {
            request.settle(cancelledInstall());
        }
    }

    /**
     * Initiates sequential installation of one or more local {@code .jar}/{@code .zip} package paths.
     *
     * @param packagePaths local plugin package paths
     * @param completion callback receiving the terminal operation result
     */
    public void requestInstallPaths(final List<Path> packagePaths, final Consumer<OperationResult> completion) {
        final Consumer<OperationResult> requested = Objects.requireNonNull(completion, "completion");
        if (!active.get()) {
            requested.accept(cancelledInstall());
            return;
        }
        if (recoveryRequired.getAsBoolean()) {
            requested.accept(pendingRecoveryRequired());
            return;
        }
        if (packagePaths == null || packagePaths.isEmpty()) {
            requested.accept(cancelledInstall());
            return;
        }
        final List<Path> paths = new ArrayList<>(packagePaths.size());
        for (final Path candidate : packagePaths) {
            if (!isSupportedLocalPackagePath(candidate)) {
                requested.accept(OperationResult.rejected(
                        "PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", "Only .jar and .zip plugin packages are supported."));
                return;
            }
            paths.add(candidate);
        }
        final InstallRequest request = new InstallRequest(requested, currentInstall);
        if (!currentInstall.compareAndSet(null, request)) {
            requested.accept(OperationResult.rejected(
                    "PLUGIN_INSTALL_BUSY", "Another plugin installation is already in progress."));
            return;
        }
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            installExecutor.execute(() -> {
                if (!active.get()) {
                    request.settle(cancelledInstall());
                    return;
                }
                OperationResult result;
                try {
                    result = installPathsSequentially(paths);
                } catch (RuntimeException failure) {
                    result = failedInstall();
                }
                request.settle(result);
            });
        } catch (RejectedExecutionException closed) {
            request.settle(active.get() ? failedInstall() : cancelledInstall());
        }
    }

    /**
     * Returns whether {@code path} points to a non-directory {@code .jar} or {@code .zip} file.
     *
     * @param path candidate package path
     * @return {@code true} when supported
     */
    public static boolean isSupportedLocalPackagePath(final Path path) {
        if (path == null) {
            return false;
        }
        if (Files.isDirectory(path)) {
            return false;
        }
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return false;
        }
        final String lower = fileName.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".zip");
    }

    /**
     * Closes the package chooser, settles any in-flight request as cancelled, and awaits executor shutdown.
     *
     * @param existingFailure prior close failure to attach suppressed exceptions to, or {@code null}
     * @return accumulated close failure, or {@code null}
     */
    public RuntimeException close(final RuntimeException existingFailure) {
        RuntimeException closeFailure = existingFailure;
        try {
            packageChooser.close();
        } catch (RuntimeException failure) {
            if (closeFailure == null) {
                closeFailure = failure;
            } else {
                closeFailure.addSuppressed(failure);
            }
        }
        final InstallRequest request = currentInstall.get();
        if (request != null) {
            try {
                request.settle(cancelledInstall());
            } catch (RuntimeException failure) {
                if (closeFailure == null) {
                    closeFailure = failure;
                } else {
                    closeFailure.addSuppressed(failure);
                }
            }
        }
        installExecutor.shutdownNow();
        try {
            if (!installExecutor.awaitTermination(5L, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Plugin installation did not quiesce before core scope close");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while closing plugin installation", interrupted);
        }
        return closeFailure;
    }

    private OperationResult installPathsSequentially(final List<Path> paths) {
        if (paths.size() == 1) {
            return stageAction.apply(Optional.of(paths.get(0)));
        }
        int hotApplied = 0;
        int stagedPending = 0;
        int failed = 0;
        OperationResult firstFailure = null;
        for (final Path path : paths) {
            if (!active.get()) {
                return cancelledInstall();
            }
            final OperationResult single = stageAction.apply(Optional.of(path));
            if (single.accepted()) {
                if ("PLUGIN_HOT_APPLIED".equals(single.code())) {
                    hotApplied++;
                } else {
                    stagedPending++;
                }
            } else {
                failed++;
                if (firstFailure == null) {
                    firstFailure = single;
                }
            }
        }
        final int succeeded = hotApplied + stagedPending;
        if (failed == 0) {
            if (stagedPending == 0) {
                return OperationResult.accepted(
                        "PLUGIN_HOT_APPLIED",
                        "Installed and enabled " + hotApplied + " plugin package(s) immediately.");
            }
            return OperationResult.accepted(
                    "PLUGIN_INSTALL_PENDING",
                    "Installed " + succeeded + " plugin package(s); restart Cubism to apply pending changes.");
        }
        if (succeeded == 0 && firstFailure != null) {
            return firstFailure;
        }
        return OperationResult.rejected(
                "PLUGIN_BATCH_PARTIAL_FAILED",
                "Installed " + succeeded + " of " + paths.size() + " plugin package(s); " + failed + " failed.");
    }

    private void selected(final Optional<Path> selection, final InstallRequest request) {
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        final Optional<Path> selected = selection == null ? Optional.empty() : selection;
        if (selected.isEmpty()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            installExecutor.execute(() -> {
                if (!active.get()) {
                    request.settle(cancelledInstall());
                    return;
                }
                OperationResult result;
                try {
                    result = stageAction.apply(selected);
                } catch (RuntimeException failure) {
                    result = failedInstall();
                }
                request.settle(result);
            });
        } catch (RejectedExecutionException closed) {
            request.settle(active.get() ? failedInstall() : cancelledInstall());
        }
    }

    /**
     * Returns the standard cancelled-install rejection result.
     *
     * @return rejected operation result for a cancelled install
     */
    public static OperationResult cancelledInstall() {
        return OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Plugin installation was cancelled.");
    }

    /**
     * Returns the standard failed-install rejection result.
     *
     * @return rejected operation result for a failed install
     */
    public static OperationResult failedInstall() {
        return OperationResult.rejected("PLUGIN_INSTALL_FAILED", "Plugin package was rejected safely.");
    }

    /**
     * Returns the standard pending-recovery-required rejection result.
     *
     * @return rejected operation result when pending journal recovery is required
     */
    public static OperationResult pendingRecoveryRequired() {
        return OperationResult.rejected(
                "PLUGIN_PENDING_RECOVERY_REQUIRED",
                "Plugin changes are blocked until the pending operations journal is recovered.");
    }
}
