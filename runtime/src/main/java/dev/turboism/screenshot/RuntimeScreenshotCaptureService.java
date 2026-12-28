package dev.turboism.screenshot;

import dev.turboism.adapter.cubism.workspace.ScreenshotCaptureAdapter;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Runtime {@link ScreenshotCaptureService}: permission-gated bounded preview capture.
 *
 * <p>Per-plugin instances created from a host session delegate to a shared
 * {@link SharedScreenshotCaptureEngine} without owning an encoder thread pool. Standalone
 * instances (used in unit tests or isolated contexts) own their engine and release its
 * {@code turboism-preview-encode} thread when {@link #close()} is called.</p>
 */
public final class RuntimeScreenshotCaptureService implements ScreenshotCaptureService, AutoCloseable {
    /** Permission. */
    public static final String PERMISSION = dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_VIEWPORT_READ;

    private final SharedScreenshotCaptureEngine engine;
    private final PermissionChecker permissionChecker;
    private final boolean ownsEngine;

    /**
     * Creates a standalone capture service without a native model render source.
     *
     * @param adapter the component capture pipeline
     * @param permissionChecker the caller's permission gate
     */
    public RuntimeScreenshotCaptureService(
            final ScreenshotCaptureAdapter adapter, final PermissionChecker permissionChecker) {
        this(adapter, permissionChecker, CubismModelAccess::unavailable, null);
    }

    /**
     * Creates a standalone capture service with a native model render source.
     *
     * @param adapter the component capture pipeline used when the native render is unavailable
     * @param permissionChecker the caller's permission gate
     * @param modelAccess resolves the session model access; it is a supplier because the verified
     *     session binds its model access after this service is composed
     */
    public RuntimeScreenshotCaptureService(
            final ScreenshotCaptureAdapter adapter,
            final PermissionChecker permissionChecker,
            final Supplier<CubismModelAccess> modelAccess) {
        this(adapter, permissionChecker, modelAccess, null);
    }

    /**
     * Creates a standalone capture service with a native model render source and active-file
     * target guard.
     *
     * @param adapter the component capture pipeline used when the native render is unavailable
     * @param permissionChecker the caller's permission gate
     * @param modelAccess resolves the session model access; it is a supplier because the verified
     *     session binds its model access after this service is composed
     * @param currentFileId supplies the active project's recent-file id, or {@code null} when no
     *     target guard is bound
     */
    public RuntimeScreenshotCaptureService(
            final ScreenshotCaptureAdapter adapter,
            final PermissionChecker permissionChecker,
            final Supplier<CubismModelAccess> modelAccess,
            final Supplier<Optional<RecentFileId>> currentFileId) {
        this(new SharedScreenshotCaptureEngine(adapter, modelAccess, currentFileId), permissionChecker, true);
    }

    /**
     * Creates a lightweight permission-gated facade delegating to a host-session-shared engine.
     *
     * @param sharedEngine the session-owned capture engine
     * @param permissionChecker the caller's permission gate
     */
    public RuntimeScreenshotCaptureService(
            final SharedScreenshotCaptureEngine sharedEngine, final PermissionChecker permissionChecker) {
        this(sharedEngine, permissionChecker, false);
    }

    private RuntimeScreenshotCaptureService(
            final SharedScreenshotCaptureEngine engine,
            final PermissionChecker permissionChecker,
            final boolean ownsEngine) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.ownsEngine = ownsEngine;
    }

    @Override
    public CompletionStage<ScreenshotCaptureResult> capture(final ScreenshotCaptureRequest request) {
        permissionChecker.check(PERMISSION, "cubism.screenshot.capture");
        return engine.capture(request);
    }

    @Override
    public boolean isAvailable() {
        return engine.isAvailable();
    }

    /**
     * Releases the owned encoder thread pool for standalone instances; no-op for facades backed by
     * a session-shared engine.
     */
    @Override
    public void close() {
        if (ownsEngine) {
            engine.close();
        }
    }
}
