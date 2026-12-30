package dev.turboism.adapter.cubism.workspace;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.RecentPreviewAliases;
import dev.turboism.mapping.verification.RecentPreviewVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/**
 * Preview capture pipeline ported from the legacy {@code CubismPreviewCaptureService}/
 * {@code CubismRecentPreviewManager}: legacy component chain
 * (getCompletePack→getMainViewPanel / getCanvasCtrl / getMainFrame), component scoring,
 * overlay suppression, three-tier capture (offscreen paint → JOGL drawable readback →
 * Robot on-screen fallback), margin cropping, bounded scaling, capture debounce, and the
 * current-project match guard. Everything runs on the EDT and completes the returned
 * stage; failures never escape the caller's thread.
 *
 * <p>The {@code getCompletePack}/... chain and the JOGL readback are reflection-by-name
 * against the host UI classes reached through the verified app-controller root; every
 * failure fails closed to the next tier or to an exceptional completion.</p>
 */
public final class PreviewCaptureHostOperations implements ScreenshotCaptureAdapter.HostOperations {
    /** Declarative host-binding table backing workspace chain and JOGL readback handles. */
    private static final String PREVIEW_CAPTURE_TABLE = "preview-capture";

    private static final AtomicLong DRAWABLE_BINDING_INITS = new AtomicLong();
    private static final AtomicLong GL_BINDING_INITS = new AtomicLong();

    private static final ClassValue<DrawableBindings> DRAWABLE_BINDINGS = new ClassValue<>() {
        @Override
        protected DrawableBindings computeValue(final Class<?> type) {
            DRAWABLE_BINDING_INITS.incrementAndGet();
            return DrawableBindings.bind(type);
        }
    };

    private static final ClassValue<GlReadbackBindings> GL_READBACK_BINDINGS = new ClassValue<>() {
        @Override
        protected GlReadbackBindings computeValue(final Class<?> type) {
            GL_BINDING_INITS.incrementAndGet();
            return GlReadbackBindings.bind(type);
        }
    };

    private static final ClassValue<HostTypeBindings> HOST_TYPE_BINDINGS = new ClassValue<>() {
        @Override
        protected HostTypeBindings computeValue(final Class<?> type) {
            return HostTypeBindings.bind(type);
        }
    };

    /** Longest allowed debounce window; mirrors the legacy RECENT_PREVIEW_CAPTURE_DEBOUNCE_MS. */
    static final long CAPTURE_DEBOUNCE_MS = 2500L;

    /**
     * Solidity health-check thresholds: a tier result with fewer distinct sampled
     * colors than {@link #MIN_DISTINCT_COLORS} over a dense grid, or whose sampled
     * luminance variance stays below {@link #MAX_LUMINANCE_VARIANCE}, is treated as
     * a failed tier (e.g. a GL readback returning a solid clear-color buffer) and the
     * pipeline falls through to the next tier. See {@link #isSolidContent(BufferedImage)}.
     */
    static final int MIN_DISTINCT_COLORS = 2;

    static final double MAX_LUMINANCE_VARIANCE = 25.0;

    /** Upper bound on the dense-grid samples used by the solidity check. */
    static final int MAX_SOLIDITY_SAMPLES = 100_000;

    /** Hides/restores the runtime's own recent-preview popup around a capture. */
    public interface PopupSuppression {
        /** Hides the popup so it is not painted into the captured image. */
        void hide();

        /** Restores the popup after the capture attempt, including failed attempts. */
        void restore();
    }

    private final VerifiedMemberResolver panelResolver;
    private final VerifiedRecentFileListHostOperations files;
    private final PopupSuppression popupSuppression;

    /**
     * Fail-closed diagnostic sink; every capture failure branch reports a short reason.
     * Static because the capture tiers are static; a single host instance owns the
     * process. The caller injects the sink; the default is a no-op.
     */
    private static volatile Consumer<String> diagnostics = reason -> {};

    /**
     * Daemon executor for pixel post-processing (solidity, crop, scale, PNG encode) so the EDT
     * never blocks on it. Captures are debounced upstream; a single thread is sufficient.
     */
    private static final ExecutorService POST_PROCESS_EXECUTOR =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-capture-postprocess"));

    private final Object debounceGate = new Object();
    private RecentFileId debouncedId;
    private long debouncedAtMillis;
    private ScreenshotImage debouncedImage;

    /**
     * Creates a new {@code PreviewCaptureHostOperations} instance.
     *
     * @param panelResolver the panel resolver
     * @param files the files
     * @param popupSuppression the popup suppression
     * @param diagnosticsSink the diagnostics sink
     */
    public PreviewCaptureHostOperations(
            final VerifiedMemberResolver panelResolver,
            final VerifiedRecentFileListHostOperations files,
            final PopupSuppression popupSuppression,
            final Consumer<String> diagnosticsSink) {
        this.panelResolver = Objects.requireNonNull(panelResolver, "panelResolver");
        this.files = Objects.requireNonNull(files, "files");
        this.popupSuppression = Objects.requireNonNull(popupSuppression, "popupSuppression");
        PreviewCaptureHostOperations.diagnostics = Objects.requireNonNull(diagnosticsSink, "diagnosticsSink");
        RecentPreviewVerificationManifest.requireAuthorized(files.projectResolver(), panelResolver);
        RecentMenuChain.PANEL_ALIASES.forEach(panelResolver::verifiedSelector);
    }

    /**
     * Default no-op diagnostics sink (tests).
     *
     * @param panelResolver the panel resolver
     * @param files the files
     * @param popupSuppression the popup suppression
     */
    public PreviewCaptureHostOperations(
            final VerifiedMemberResolver panelResolver,
            final VerifiedRecentFileListHostOperations files,
            final PopupSuppression popupSuppression) {
        this(panelResolver, files, popupSuppression, reason -> {});
    }

    private static void diagnose(final String reason) {
        try {
            diagnostics.accept("capture-diag:" + reason);
        } catch (RuntimeException ignored) {
            // Diagnostics must not prevent capture futures from settling.
        }
    }

    private ScreenshotCaptureTargetUnavailableException targetUnavailable(final ScreenshotCaptureRequest request) {
        final Path current = RecentMenuChain.currentProjectPath(files.projectResolver());
        final Path expected = files.pathFor(request.id());
        if (current == null
                || (expected != null && !samePath(expected, current))
                || (expected == null
                        && !VerifiedRecentFileListHostOperations.idFor(current).equals(request.id()))) {
            diagnose("captureNow:target-guard current-null=" + (current == null) + " expected-null="
                    + (expected == null));
            return new ScreenshotCaptureTargetUnavailableException();
        }
        return null;
    }

    private static String className(final Object value) {
        return value == null ? "null" : value.getClass().getName();
    }

    @Override
    public CompletionStage<ScreenshotCaptureResult> capture(final ScreenshotCaptureRequest request) {
        Objects.requireNonNull(request, "request");
        final CompletableFuture<ScreenshotCaptureResult> result = new CompletableFuture<>();
        final Runnable capture = () -> {
            try {
                captureNow(request, result);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (!(failure instanceof ScreenshotCaptureTargetUnavailableException)) {
                    diagnose("capture:failed " + failure.getClass().getName());
                }
                result.completeExceptionally(failure);
            }
        };
        EdtDispatch.post("preview capture", capture);
        return result;
    }

    /**
     * Async capture pipeline (EDT): guards, debounce and tier capture run on the EDT; only the
     * JOGL readback retry may defer to a later EDT event (invokeLater), and the pixel
     * post-processing (solidity check, crop, scale, PNG encode) runs on a background executor so
     * the EDT never blocks on it. The future completes with the same value/exception/diagnostic
     * semantics as the legacy synchronous pipeline.
     */
    private void captureNow(
            final ScreenshotCaptureRequest request, final CompletableFuture<ScreenshotCaptureResult> result)
            throws Exception {
        final ScreenshotCaptureTargetUnavailableException unavailable = targetUnavailable(request);
        if (unavailable != null) throw unavailable;
        final ScreenshotImage cached = debounced(request);
        if (cached != null) {
            result.complete(new ScreenshotCaptureResult(request.id(), cached));
            return;
        }
        final Component root = captureRoot();
        final Component target = resolveCaptureComponent();
        if (target == null && root == null) {
            diagnose("captureNow:no-surface target-null=" + (target == null) + " root-null=" + (root == null));
            throw new IllegalStateException("Cubism preview capture surface is unavailable");
        }
        final List<Object> suppressed = suppressOverlays(root);
        popupSuppression.hide();
        captureComponentImage(
                target,
                fromTarget -> {
                    if (fromTarget == null && root != null) {
                        captureComponentImage(
                                root,
                                fromRoot -> settleCapture(request, result, root, target, suppressed, fromRoot),
                                failure -> failCapture(result, suppressed, failure));
                    } else {
                        settleCapture(request, result, root, target, suppressed, fromTarget);
                    }
                },
                failure -> failCapture(result, suppressed, failure));
    }

    /** EDT continuation after the tier chain: restore overlays, then complete or post-process. */
    private void settleCapture(
            final ScreenshotCaptureRequest request,
            final CompletableFuture<ScreenshotCaptureResult> result,
            final Component root,
            final Component target,
            final List<Object> suppressed,
            final CapturedImage captured) {
        restoreOverlays(suppressed);
        popupSuppression.restore();
        if (captured == null) {
            diagnose("captureNow:all-tiers-null target=" + className(target) + " root=" + className(root));
            final IllegalStateException failure =
                    new IllegalStateException("Cubism preview capture surface is unavailable");
            diagnose("capture:failed " + failure.getClass().getName());
            result.completeExceptionally(failure);
            return;
        }
        final ScreenshotCaptureTargetUnavailableException unavailable = targetUnavailable(request);
        if (unavailable != null) {
            result.completeExceptionally(unavailable);
            return;
        }
        postProcess(request, result, root, target, captured.image(), captured.tier());
    }

    /** Failure continuation (EDT): restore overlays and fail the capture future as the sync path did. */
    private void failCapture(
            final CompletableFuture<ScreenshotCaptureResult> result,
            final List<Object> suppressed,
            final Throwable failure) {
        restoreOverlays(suppressed);
        popupSuppression.restore();
        diagnose("capture:failed " + failure.getClass().getName());
        result.completeExceptionally(failure);
    }

    /**
     * Pixel post-processing off the EDT: solidity diagnostic, crop, scale, PNG encode, debounce
     * memo and future completion all run on a dedicated daemon executor. The image buffer is a
     * completed readback owned solely by this call, so no Swing/GL state is touched here.
     */
    private void postProcess(
            final ScreenshotCaptureRequest request,
            final CompletableFuture<ScreenshotCaptureResult> result,
            final Component root,
            final Component target,
            final BufferedImage captured,
            final String tier) {
        POST_PROCESS_EXECUTOR.execute(() -> {
            try {
                if (isSolidContent(captured)) {
                    // Every tier produced a solid/empty buffer; keep the best result — an empty
                    // scene is a legitimate capture — but record the health line.
                    diagnose("captureNow:solid-content tier=" + tier + " size=" + captured.getWidth() + "x"
                            + captured.getHeight());
                }
                final Rectangle detectedPage = detectPageBounds(captured);
                final BufferedImage pageCropped =
                        detectedPage == null ? null : cropToImageBounds(captured, detectedPage);
                final BufferedImage prepared = pageCropped != null ? pageCropped : cropMargins(captured);
                final BufferedImage scaled = scale(prepared, request.maxWidth(), request.maxHeight());
                diagnose("captureNow:ok root=" + className(root)
                        + " target=" + className(target)
                        + " tier=" + tier
                        + " crop=" + (pageCropped != null ? "page" : "margin")
                        + " pre-scale=" + captured.getWidth() + "x" + captured.getHeight()
                        + " cropped=" + prepared.getWidth() + "x" + prepared.getHeight()
                        + " png=" + scaled.getWidth() + "x" + scaled.getHeight());
                final ByteArrayOutputStream png = new ByteArrayOutputStream();
                if (!ImageIO.write(scaled, "png", png)) {
                    diagnose("captureNow:png-writer-unavailable");
                    throw new IllegalStateException("PNG writer is unavailable");
                }
                final ScreenshotImage image =
                        new ScreenshotImage(scaled.getWidth(), scaled.getHeight(), png.toByteArray());
                rememberDebounced(request.id(), image);
                result.complete(new ScreenshotCaptureResult(request.id(), image));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                diagnose("capture:failed " + failure.getClass().getName());
                result.completeExceptionally(failure);
            }
        });
    }

    /** One-entry debounce cache: identical requests within the legacy window reuse the last image. */
    private ScreenshotImage debounced(final ScreenshotCaptureRequest request) {
        synchronized (debounceGate) {
            if (debouncedId == null || !debouncedId.equals(request.id())) return null;
            if (System.currentTimeMillis() - debouncedAtMillis >= CAPTURE_DEBOUNCE_MS) return null;
            if (debouncedImage.width() > request.maxWidth() || debouncedImage.height() > request.maxHeight()) {
                return null;
            }
            return debouncedImage;
        }
    }

    private void rememberDebounced(final RecentFileId id, final ScreenshotImage image) {
        synchronized (debounceGate) {
            debouncedId = id;
            debouncedAtMillis = System.currentTimeMillis();
            debouncedImage = image;
        }
    }

    /**
     * Legacy capture component chain over the verified app-controller root:
     * getCompletePack→getMainViewPanel, getCanvasCtrl, getMainFrame (first non-null),
     * then component scoring; the chain result is used directly when scoring finds
     * nothing better. Null when the chain yields no Swing component (window-root
     * fallback is applied by the caller).
     */
    static Component resolveCaptureComponent(final VerifiedMemberResolver panelResolver) {
        final Object app = panelResolver.invokeStatic(RecentPreviewAliases.UI_PANEL_APP_CONTROLLER_INSTANCE);
        final Object completePack = invokeChainStep(
                app, app == null ? null : HOST_TYPE_BINDINGS.get(app.getClass()).appGetCompletePack, "getCompletePack");
        final Object mainViewPanel = invokeChainStep(
                completePack,
                completePack == null
                        ? null
                        : HOST_TYPE_BINDINGS.get(completePack.getClass()).completePackGetMainViewPanel,
                "getCompletePack→getMainViewPanel");
        if (mainViewPanel == null) {
            diagnose("resolveCaptureComponent:chain all-null");
            return null;
        }
        final Component base = extractSwingComponent(mainViewPanel);
        if (base == null) {
            diagnose("resolveCaptureComponent:not-swing class=" + className(mainViewPanel));
            return null;
        }
        final Component best = findBestCaptureComponent(base);
        return best == null ? base : best;
    }

    /** One prebound step of the capture chain; records null/exception class per step. */
    private static Object invokeChainStep(final Object target, final MethodHandle accessor, final String step) {
        if (target == null) {
            diagnose("resolveCaptureComponent:" + step + " skipped-target-null");
            return null;
        }
        if (accessor == null) {
            diagnose("resolveCaptureComponent:" + step + " missing-binding");
            return null;
        }
        try {
            final Object result = accessor.invokeExact(target);
            if (result == null) {
                diagnose("resolveCaptureComponent:" + step + "→null");
            }
            return result;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose(
                    "resolveCaptureComponent:" + step + " " + failure.getClass().getName());
            return null;
        }
    }

    /** Largest visible, displayable, non-dialog Window; null when none qualifies (fail closed). */
    static Window selectCaptureWindow(final Window[] windows) {
        Window target = null;
        long largestArea = -1L;
        for (final Window window : windows) {
            if (window instanceof Dialog || !window.isDisplayable() || !window.isVisible()) continue;
            final long area = (long) window.getWidth() * window.getHeight();
            if (area > largestArea) {
                target = window;
                largestArea = area;
            }
        }
        return target;
    }

    static Component findBestCaptureComponent(final Component root) {
        if (root == null || !root.isShowing() || root.getWidth() <= 0 || root.getHeight() <= 0) return null;
        Component best = preferred(root) ? root : null;
        long score = score(best);
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                final Component nested = findBestCaptureComponent(child);
                final long nestedScore = score(nested);
                if (nestedScore > score) {
                    best = nested;
                    score = nestedScore;
                }
            }
        }
        return best;
    }

    private static boolean preferred(final Component component) {
        if (component == null || !component.isShowing() || component.getWidth() < 180 || component.getHeight() < 120) {
            return false;
        }
        final String signature = signature(component);
        if (signature.contains("menu")
                || signature.contains("toolbar")
                || signature.contains("scrollbar")
                || signature.contains("splitpane")) {
            return false;
        }
        return signature.contains("glcanvas")
                || signature.contains("gljpanel")
                || signature.contains("jogamp")
                || signature.contains("canvas")
                || signature.contains("mainview")
                || signature.contains("viewpanel")
                || signature.contains("scene")
                || signature.contains("viewport")
                || dark(component);
    }

    private static long score(final Component component) {
        if (!preferred(component)) return 0;
        long score = (long) component.getWidth() * component.getHeight();
        final String signature = signature(component);
        if (signature.contains("glcanvas") || signature.contains("gljpanel") || signature.contains("jogamp")) {
            score += 5_000_000L;
        }
        if (signature.contains("canvas") || signature.contains("viewport")) {
            score += 2_500_000L;
        }
        if (dark(component)) {
            score += 1_500_000L;
        }
        if (component instanceof Container container) {
            score -= Math.min(container.getComponentCount(), 200) * 10_000L;
        }
        return score;
    }

    private static String signature(final Component component) {
        return (component.getClass().getName() + " " + Objects.toString(component.getName(), ""))
                .toLowerCase(Locale.ROOT);
    }

    private static boolean dark(final Component component) {
        final java.awt.Color color = component.getBackground();
        final int brightness = color == null ? -1 : color.getRed() + color.getGreen() + color.getBlue();
        return brightness >= 70 && brightness <= 430;
    }

    /**
     * Legacy three-tier capture: JOGL drawable readback → offscreen Swing paint →
     * Robot on-screen fallback. Null on any failure (fail closed); the returned
     * {@link CapturedImage} records which tier produced the image.
     */
    /**
     * Legacy three-tier capture: JOGL drawable readback (async, invokeLater retries) → offscreen
     * Swing paint → Robot on-screen fallback. The result (or null) is delivered to {@code onImage}
     * on the EDT; only the robot-failure-without-alternative case reports through {@code onFailure}.
     * The tier-fallthrough solidity checks stay on the EDT: they decide which tier wins and the
     * sample count is bounded by {@link #MAX_SOLIDITY_SAMPLES} (kept from the legacy pipeline).
     */
    static void captureComponentImage(
            final Component component, final Consumer<CapturedImage> onImage, final Consumer<Throwable> onFailure) {
        if (component == null || !component.isShowing() || component.getWidth() <= 0 || component.getHeight() <= 0) {
            diagnose("captureComponentImage:not-capturable class=" + className(component)
                    + " showing=" + (component != null && component.isShowing())
                    + " size=" + (component == null ? 0 : component.getWidth())
                    + "x" + (component == null ? 0 : component.getHeight()));
            onImage.accept(null);
            return;
        }
        // JOGL readback and offscreen paint need no active window; only the Robot tier does,
        // and captureOnScreen already enforces its own active/focused check. A Window
        // component is its own ancestor (getWindowAncestor returns null for a top-level Window).
        final Window ancestor =
                component instanceof Window window ? window : SwingUtilities.getWindowAncestor(component);
        if (ancestor == null || !ancestor.isShowing()) {
            diagnose("captureComponentImage:ancestor-unavailable class=" + className(component)
                    + " ancestor-null=" + (ancestor == null)
                    + " ancestor-showing=" + (ancestor != null && ancestor.isShowing()));
            onImage.accept(null);
            return;
        }
        final String signature = signature(component);
        final boolean glSurface =
                signature.contains("glcanvas") || signature.contains("gljpanel") || signature.contains("jogamp");
        if (glSurface) {
            captureJogl(component, jogl -> {
                if (jogl != null && !isSolidContent(jogl)) {
                    onImage.accept(new CapturedImage(jogl, "jogl"));
                    return;
                }
                diagnose("captureComponentImage:tier-jogl=" + (jogl == null ? "failed" : "solid") + " class="
                        + className(component));
                paintAndRobotTier(component, jogl, onImage, onFailure);
            });
        } else {
            diagnose("captureComponentImage:tier-jogl=skipped class=" + className(component));
            paintAndRobotTier(component, null, onImage, onFailure);
        }
    }

    /** Paint then Robot tiers, run synchronously on the EDT after the JOGL tier is exhausted. */
    private static void paintAndRobotTier(
            final Component component,
            final BufferedImage jogl,
            final Consumer<CapturedImage> onImage,
            final Consumer<Throwable> onFailure) {
        final BufferedImage painted = paintToImage(component);
        if (painted != null && !isSolidContent(painted)) {
            onImage.accept(new CapturedImage(painted, "paint"));
            return;
        }
        diagnose("captureComponentImage:tier-paint=" + (painted == null ? "failed" : "solid") + " class="
                + className(component));
        try {
            final BufferedImage robot = captureOnScreen(component);
            if (robot != null && !isSolidContent(robot)) {
                onImage.accept(new CapturedImage(robot, "robot"));
                return;
            }
            if (robot != null) {
                diagnose("captureComponentImage:tier-robot=solid class=" + className(component));
            }
            // Every tier produced a solid/empty buffer: still return the best (first
            // non-null) result; the caller records a captureNow:solid-content line.
            if (jogl != null) onImage.accept(new CapturedImage(jogl, "jogl"));
            else if (painted != null) onImage.accept(new CapturedImage(painted, "paint"));
            else onImage.accept(robot == null ? null : new CapturedImage(robot, "robot"));
        } catch (Exception robotFailure) {
            diagnose("captureComponentImage:tier-robot "
                    + robotFailure.getClass().getName() + " class=" + className(component));
            if (jogl != null) onImage.accept(new CapturedImage(jogl, "jogl"));
            else if (painted != null) onImage.accept(new CapturedImage(painted, "paint"));
            else onFailure.accept(robotFailure);
        }
    }

    /**
     * Health check for one tier result: an effectively solid or empty buffer (fewer
     * distinct sampled colors than {@link #MIN_DISTINCT_COLORS} over a dense grid, or
     * all sampled pixels within a small luminance variance) marks the tier as failed
     * so the pipeline falls through to the next tier. Blank images stay valid at the
     * end of the pipeline (an empty scene is a legitimate capture); the caller only
     * records the solid-content diagnostic. Null and zero-size images are solid.
     */
    static boolean isSolidContent(final BufferedImage image) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) return true;
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int stride = Math.max(1, (int) Math.ceil(Math.sqrt((double) width * height / MAX_SOLIDITY_SAMPLES)));
        final java.util.HashSet<Integer> colors = new java.util.HashSet<>();
        long count = 0;
        double mean = 0;
        for (int y = 0; y < height; y += stride) {
            for (int x = 0; x < width; x += stride) {
                final int argb = image.getRGB(x, y);
                colors.add(argb);
                mean += luminance(argb);
                count++;
            }
        }
        if (colors.size() < MIN_DISTINCT_COLORS) return true;
        mean /= count;
        double variance = 0;
        for (int y = 0; y < height; y += stride) {
            for (int x = 0; x < width; x += stride) {
                final double delta = luminance(image.getRGB(x, y)) - mean;
                variance += delta * delta;
            }
        }
        return variance / count < MAX_LUMINANCE_VARIANCE;
    }

    private static double luminance(final int argb) {
        return 0.299 * ((argb >> 16) & 0xFF) + 0.587 * ((argb >> 8) & 0xFF) + 0.114 * (argb & 0xFF);
    }

    /** Captured image plus the tier that produced it ({@code jogl|paint|robot}). */
    record CapturedImage(BufferedImage image, String tier) {}

    private static BufferedImage paintToImage(final Component component) {
        if (!(component instanceof Container container)) return null;
        final BufferedImage image =
                new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, image.getWidth(), image.getHeight());
            container.printAll(graphics);
            return image;
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("paintToImage:" + failure.getClass().getName());
            return null;
        } finally {
            graphics.dispose();
        }
    }

    /** Robot on-screen fallback: requires an active and focused window ancestor. */
    static BufferedImage captureOnScreen(final Component component) throws Exception {
        final Window ancestor = SwingUtilities.getWindowAncestor(component);
        if (ancestor != null && (!ancestor.isActive() || !ancestor.isFocused())) {
            diagnose("captureOnScreen:window-not-active-focused class=" + className(component) + " active="
                    + ancestor.isActive() + " focused=" + ancestor.isFocused());
            return null;
        }
        final Point location = component.getLocationOnScreen();
        final Rectangle bounds = new Rectangle(location.x, location.y, component.getWidth(), component.getHeight());
        final java.awt.GraphicsConfiguration configuration = component.getGraphicsConfiguration();
        final java.awt.GraphicsDevice device = configuration == null
                ? java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                : configuration.getDevice();
        return new Robot(device).createScreenCapture(bounds);
    }

    /**
     * JOGL GL readback inside the drawable context. One attempt per EDT event: when the readback
     * is still empty the next attempt is scheduled with {@link SwingUtilities#invokeLater} instead
     * of sleeping on the EDT, keeping the legacy up-to-{@link #READBACK_ATTEMPTS} retry semantics.
     * The result (or null on any reflection/GL failure, fail closed) is delivered to
     * {@code onResult} on the EDT.
     */
    private static void captureDrawable(
            final Object drawable, final int width, final int height, final Consumer<BufferedImage> onResult) {
        try {
            final ClassLoader loader = drawable.getClass().getClassLoader();
            final DrawableBindings bindings = DRAWABLE_BINDINGS.get(drawable.getClass());
            if (!bindings.isAutoDrawable(drawable)) {
                diagnose("captureDrawable:not-auto-drawable class=" + className(drawable));
                onResult.accept(null);
                return;
            }
            final AtomicReference<BufferedImage> image = new AtomicReference<>();
            final Object listener =
                    Proxy.newProxyInstance(loader, new Class<?>[] {bindings.listenerType}, (proxy, method, args) -> {
                        final String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == args[0];
                        if ("toString".equals(name)) return "turboism-capture-" + System.identityHashCode(proxy);
                        if ("display".equals(name) && args != null && args.length == 1) {
                            image.set(readJogl(args[0], width, height));
                        }
                        return null;
                    });
            final Object renderPass =
                    Proxy.newProxyInstance(loader, new Class<?>[] {bindings.runnableType}, (proxy, method, args) -> {
                        final String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == args[0];
                        if ("toString".equals(name)) return "turboism-render-" + System.identityHashCode(proxy);
                        if ("run".equals(name) && args != null && args.length == 1) {
                            drainGlErrors(drawable);
                            bindings.display.invokeExact(drawable);
                            return Boolean.TRUE;
                        }
                        return null;
                    });
            bindings.addGLEventListener.invokeExact(drawable, listener);
            new ReadbackAttempt(drawable, image, bindings, renderPass, listener, onResult).attempt();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("captureDrawable:" + failure.getClass().getName());
            onResult.accept(null);
        }
    }

    /**
     * One readback attempt per run; failures schedule the next attempt with invokeLater. Runs
     * entirely on the EDT (the listener/readback are host-restricted to the render thread).
     */
    private static final class ReadbackAttempt {
        private static final int MAX_ATTEMPTS = 3;

        private final Object drawable;
        private final AtomicReference<BufferedImage> image;
        private final DrawableBindings bindings;
        private final Object renderPass;
        private final Object listener;
        private final Consumer<BufferedImage> onResult;
        private int attemptsLeft = MAX_ATTEMPTS;

        private ReadbackAttempt(
                final Object drawable,
                final AtomicReference<BufferedImage> image,
                final DrawableBindings bindings,
                final Object renderPass,
                final Object listener,
                final Consumer<BufferedImage> onResult) {
            this.drawable = drawable;
            this.image = image;
            this.bindings = bindings;
            this.renderPass = renderPass;
            this.listener = listener;
            this.onResult = onResult;
        }

        private void attempt() {
            try {
                drainGlErrors(drawable);
                bindings.display.invokeExact(drawable);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                // the render pass reported an exception; the forced pass below still runs
            }
            if (image.get() == null) {
                try {
                    final boolean ignored = (boolean) bindings.invoke.invokeExact(drawable, true, renderPass);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    // try the next attempt
                }
            }
            if (image.get() != null) {
                finish(null);
                return;
            }
            if (--attemptsLeft > 0) {
                // No sleep on the EDT: the next attempt runs on a later event-dispatch cycle.
                SwingUtilities.invokeLater(this::attempt);
            } else {
                diagnose("captureDrawable:readback-null-after-3 class=" + className(drawable));
                finish(null);
            }
        }

        private void finish(final Throwable failure) {
            try {
                final Object ignored = bindings.removeGLEventListener.invokeExact(drawable, listener);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // listener removal is best-effort
            }
            if (failure != null) {
                diagnose("captureDrawable:" + failure.getClass().getName());
            }
            onResult.accept(image.get());
        }
    }

    /** JOGL tier: shared drawable first, then the component itself; result delivered on the EDT. */
    private static void captureJogl(final Component component, final Consumer<BufferedImage> onResult) {
        try {
            final Object shared = sharedDrawable(component);
            if (shared != null) {
                captureDrawable(shared, component.getWidth(), component.getHeight(), image -> {
                    if (image != null) {
                        onResult.accept(image);
                    } else {
                        captureDrawable(component, component.getWidth(), component.getHeight(), onResult);
                    }
                });
            } else {
                captureDrawable(component, component.getWidth(), component.getHeight(), onResult);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("captureJogl:" + failure.getClass().getName());
            onResult.accept(null);
        }
    }

    private static Object sharedDrawable(final Component component) {
        try {
            for (Component current = component; current != null; current = current.getParent()) {
                final HostTypeBindings panelBindings = HOST_TYPE_BINDINGS.get(current.getClass());
                if (panelBindings.sharedDrawableWrapperField != null) {
                    final Object host = panelBindings.sharedDrawableWrapperField.invokeExact((Object) current);
                    if (host == null) {
                        return null;
                    }
                    final MethodHandle sharedGetter = HOST_TYPE_BINDINGS.get(host.getClass()).wrapperGetSharedDrawable;
                    return sharedGetter == null ? null : sharedGetter.invokeExact(host);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("sharedDrawable:" + failure.getClass().getName());
            return null;
        }
        return null;
    }

    private static void drainGlErrors(final Object gl, final GlReadbackBindings glBindings) {
        if (gl == null || glBindings.glGetError == null) {
            return;
        }
        try {
            for (int guard = 0; guard < 16; guard++) {
                if ((int) glBindings.glGetError.invokeExact(gl) == 0) return;
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only; never fail the capture for drain issues
        }
    }

    private static void drainGlErrors(final Object drawable) {
        if (drawable == null) {
            return;
        }
        try {
            final DrawableBindings drawableBindings = DRAWABLE_BINDINGS.get(drawable.getClass());
            if (drawableBindings.getGL == null) {
                return;
            }
            final Object gl = drawableBindings.getGL.invokeExact(drawable);
            if (gl != null) {
                drainGlErrors(gl, GL_READBACK_BINDINGS.get(gl.getClass()));
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only
        }
    }

    /** FBO-aware manual GL readback: GL_BACK for the default framebuffer, GL_COLOR_ATTACHMENT0 for FBOs. */
    private static BufferedImage readJogl(final Object drawable, final int logicalWidth, final int logicalHeight) {
        try {
            if (drawable == null) {
                diagnose("readJogl:bad-size drawable-null=true size=0x0");
                return null;
            }
            final DrawableBindings drawableBindings = DRAWABLE_BINDINGS.get(drawable.getClass());
            if (drawableBindings.getSurfaceWidth == null
                    || drawableBindings.getSurfaceHeight == null
                    || drawableBindings.getGL == null) {
                diagnose("readJogl:missing-drawable-bindings class=" + className(drawable));
                return null;
            }
            // Swing bounds use logical units; JOGL surfaces use physical pixels (e.g. 150% DPI).
            // Reading logical bounds would capture only the lower-left portion of the canvas.
            final int width = (int) drawableBindings.getSurfaceWidth.invokeExact(drawable);
            final int height = (int) drawableBindings.getSurfaceHeight.invokeExact(drawable);
            if (width <= 0 || height <= 0) {
                diagnose("readJogl:bad-size drawable-null=false size=" + width + "x" + height);
                return null;
            }
            final Object gl = drawableBindings.getGL.invokeExact(drawable);
            if (gl == null) {
                diagnose("readJogl:getGL-null class=" + className(drawable));
                return null;
            }
            final GlReadbackBindings glBindings = GL_READBACK_BINDINGS.get(gl.getClass());
            if (!glBindings.supportsDefaultReadback()) {
                diagnose("readJogl:missing-gl-bindings class=" + className(gl));
                return null;
            }
            drainGlErrors(gl, glBindings);
            final int[] binding = new int[1];
            glBindings.glGetIntegerv.invokeExact(gl, glBindings.glFramebufferBinding, binding, 0);
            final ByteBuffer pixels =
                    ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN);
            if (binding[0] == 0) {
                final int[] previousReadBuffer = new int[1];
                glBindings.glGetIntegerv.invokeExact(gl, glBindings.glReadBufferConst, previousReadBuffer, 0);
                try {
                    glBindings.glReadBuffer.invokeExact(gl, glBindings.glBack);
                    glBindings.glReadPixels.invokeExact(
                            gl, 0, 0, width, height, glBindings.glRgba, glBindings.glUnsignedByte, (Buffer) pixels);
                } finally {
                    glBindings.glReadBuffer.invokeExact(gl, previousReadBuffer[0]);
                }
            } else {
                if (!glBindings.supportsFboResolve()) {
                    diagnose("readJogl:missing-fbo-bindings class=" + className(gl));
                    return null;
                }
                // MSAA resolve: blit the bound (multisample) FBO into a fresh single-sample FBO, then read it
                final int[] resolveFramebuffer = new int[1];
                final int[] resolveTexture = new int[1];
                final int[] previousReadFramebuffer = new int[1];
                final int[] previousTexture = new int[1];
                glBindings.glGetIntegerv.invokeExact(
                        gl, glBindings.glReadFramebufferBinding, previousReadFramebuffer, 0);
                glBindings.glGetIntegerv.invokeExact(gl, glBindings.glTextureBinding2d, previousTexture, 0);
                glBindings.glGenFramebuffers.invokeExact(gl, 1, resolveFramebuffer, 0);
                glBindings.glGenTextures.invokeExact(gl, 1, resolveTexture, 0);
                try {
                    glBindings.glBindTexture.invokeExact(gl, glBindings.glTexture2d, resolveTexture[0]);
                    glBindings.glTexImage2D.invokeExact(
                            gl,
                            glBindings.glTexture2d,
                            0,
                            glBindings.glRgba8,
                            width,
                            height,
                            0,
                            glBindings.glRgba,
                            glBindings.glUnsignedByte,
                            (Buffer) null);
                    glBindings.glBindFramebuffer.invokeExact(gl, glBindings.glFramebuffer, resolveFramebuffer[0]);
                    glBindings.glFramebufferTexture2D.invokeExact(
                            gl,
                            glBindings.glFramebuffer,
                            glBindings.glColorAttachment0,
                            glBindings.glTexture2d,
                            resolveTexture[0],
                            0);
                    if ((int) glBindings.glCheckFramebufferStatus.invokeExact(gl, glBindings.glFramebuffer)
                            != glBindings.glFramebufferComplete) {
                        diagnose("readJogl:fbo-incomplete");
                        return null;
                    }
                    glBindings.glBindFramebuffer.invokeExact(gl, glBindings.glReadFramebuffer, binding[0]);
                    glBindings.glBindFramebuffer.invokeExact(gl, glBindings.glDrawFramebuffer, resolveFramebuffer[0]);
                    glBindings.glBlitFramebuffer.invokeExact(
                            gl,
                            0,
                            0,
                            width,
                            height,
                            0,
                            0,
                            width,
                            height,
                            glBindings.glColorBufferBit,
                            glBindings.glNearest);
                    glBindings.glBindFramebuffer.invokeExact(gl, glBindings.glFramebuffer, resolveFramebuffer[0]);
                    drainGlErrors(gl, glBindings);
                    glBindings.glReadBuffer.invokeExact(gl, glBindings.glColorAttachment0);
                    glBindings.glReadPixels.invokeExact(
                            gl, 0, 0, width, height, glBindings.glRgba, glBindings.glUnsignedByte, (Buffer) pixels);
                } finally {
                    glBindings.glBindFramebuffer.invokeExact(gl, glBindings.glDrawFramebuffer, binding[0]);
                    glBindings.glBindFramebuffer.invokeExact(
                            gl, glBindings.glReadFramebuffer, previousReadFramebuffer[0]);
                    glBindings.glBindTexture.invokeExact(gl, glBindings.glTexture2d, previousTexture[0]);
                    glBindings.glDeleteTextures.invokeExact(gl, 1, resolveTexture, 0);
                    glBindings.glDeleteFramebuffers.invokeExact(gl, 1, resolveFramebuffer, 0);
                }
            }
            drainGlErrors(gl, glBindings);
            final int[] argb = new int[width * height];
            final java.nio.IntBuffer view = pixels.asIntBuffer();
            for (int i = 0; i < argb.length; i++) {
                final int v = view.get(i);
                argb[i] = 0xFF000000 | (v & 0xFF) << 16 | (v & 0xFF00) | (v >> 16) & 0xFF;
            }
            final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                image.setRGB(0, y, width, 1, argb, (height - 1 - y) * width, width);
            }
            return image;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("readJogl:" + failure.getClass().getName());
            return null;
        }
    }

    /** Cold-init count of per-class GL readback bindings (for unit tests). */
    static long glBindingInitCount() {
        return GL_BINDING_INITS.get();
    }

    /** Cold-init count of per-class JOGL drawable bindings (for unit tests). */
    static long drawableBindingInitCount() {
        return DRAWABLE_BINDING_INITS.get();
    }

    static BufferedImage cropMargins(final BufferedImage image) {
        final int marginX = Math.max(0, image.getWidth() / 40);
        final int marginY = Math.max(0, image.getHeight() / 40);
        final int width = Math.max(1, image.getWidth() - marginX * 2);
        final int height = Math.max(1, image.getHeight() - marginY * 2);
        if (width == image.getWidth() && height == image.getHeight()) return image;
        return copyOf(image.getSubimage(marginX, marginY, width, height));
    }

    /**
     * Detects the Cubism canvas page inside a captured viewport from its light, low-chroma
     * background. The editor renders the page as a large near-white rectangle; the surrounding
     * off-canvas area is a darker theme colour and the viewport toolbars are dark strips. The
     * row projection finds the page's vertical span, then the horizontal bounds come from the
     * light pixels inside that span. This keeps the full page even when the model splits its
     * background into separate left/right strips. Returns null when no plausible page-sized
     * region is present.
     */
    static Rectangle detectPageBounds(final BufferedImage image) {
        if (image == null || image.getWidth() < 8 || image.getHeight() < 8) return null;
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] rows = new int[height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (isPageBackground(image.getRGB(x, y))) rows[y]++;
            }
        }
        final int maxGap = Math.max(1, Math.min(width, height) / 100);
        final int[] rowRun = longestRun(rows, Math.max(3, (int) Math.ceil(width * 0.05)), maxGap);
        if (rowRun == null) return null;
        int left = width;
        int right = -1;
        for (int y = rowRun[0]; y <= rowRun[1]; y++) {
            for (int x = 0; x < width; x++) {
                if (!isPageBackground(image.getRGB(x, y))) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        if (right < left) return null;
        final int pageWidth = right - left + 1;
        final int pageHeight = rowRun[1] - rowRun[0] + 1;
        if (pageWidth < 8 || pageHeight < 8) return null;
        if ((long) pageWidth * pageHeight < (long) width * height / 100L) return null;
        return new Rectangle(left, rowRun[0], pageWidth, pageHeight);
    }

    /** Near-white, low-chroma pixels make up the editor page and its transparency checkerboard. */
    private static boolean isPageBackground(final int argb) {
        final int red = (argb >> 16) & 0xFF;
        final int green = (argb >> 8) & 0xFF;
        final int blue = argb & 0xFF;
        if (red < 200 || green < 200 || blue < 200) return false;
        final int maximum = Math.max(red, Math.max(green, blue));
        final int minimum = Math.min(red, Math.min(green, blue));
        return maximum - minimum <= 12;
    }

    /**
     * Longest run of indices whose count reaches {@code minCount}; short gaps up to
     * {@code maxGap} are bridged so a row crossing the page does not split it.
     * Returns {@code {start, end}} inclusive, or null when no run qualifies.
     */
    private static int[] longestRun(final int[] counts, final int minCount, final int maxGap) {
        int bestStart = -1;
        int bestEnd = -1;
        long bestScore = -1;
        int start = -1;
        int last = -1;
        for (int index = 0; index <= counts.length; index++) {
            final boolean active = index < counts.length && counts[index] >= minCount;
            if (active) {
                if (start < 0) start = index;
                last = index;
                continue;
            }
            if (start < 0) continue;
            if (index < counts.length && index - last <= maxGap) continue;
            final long score = score(counts, start, last);
            if (score > bestScore) {
                bestScore = score;
                bestStart = start;
                bestEnd = last;
            }
            start = -1;
            last = -1;
        }
        return bestStart < 0 ? null : new int[] {bestStart, bestEnd};
    }

    private static long score(final int[] counts, final int start, final int end) {
        long sum = 0;
        for (int index = start; index <= end; index++) sum += counts[index];
        return (long) (end - start + 1) * 1_000_000L + sum;
    }

    static BufferedImage cropToImageBounds(final BufferedImage image, final Rectangle requested) {
        if (image == null || requested == null) return null;
        final Rectangle crop = requested.intersection(new Rectangle(0, 0, image.getWidth(), image.getHeight()));
        if (crop.width < 8 || crop.height < 8) return null;
        if (crop.x == 0 && crop.y == 0 && crop.width == image.getWidth() && crop.height == image.getHeight()) {
            return image;
        }
        return copyOf(image.getSubimage(crop.x, crop.y, crop.width, crop.height));
    }

    private static BufferedImage copyOf(final BufferedImage source) {
        final BufferedImage copy =
                new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }

    static BufferedImage scale(final BufferedImage image, final int maxWidth, final int maxHeight) {
        final double ratio =
                Math.min(1d, Math.min((double) maxWidth / image.getWidth(), (double) maxHeight / image.getHeight()));
        final int width = Math.max(1, (int) Math.round(image.getWidth() * ratio));
        final int height = Math.max(1, (int) Math.round(image.getHeight() * ratio));
        if (width == image.getWidth() && height == image.getHeight()) return image;
        final BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private Component captureRoot() {
        final Object window = RecentMenuChain.resolveWindow(panelResolver);
        return window == null ? null : selectCaptureWindow(Window.getWindows());
    }

    private Component resolveCaptureComponent() {
        try {
            return resolveCaptureComponent(panelResolver);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Legacy overlay suppression semantics: bounding-box-like overlay components in the
     * capture root are made invisible (setEnabled(false) + setSkipDrawing_testImpl(true),
     * recursively) and returned for restoration. Never fails the capture.
     */
    private static List<Object> suppressOverlays(final Component root) {
        final List<Object> suppressed = new ArrayList<>();
        if (root instanceof Container container) {
            collectOverlays(container, suppressed);
        }
        for (Object overlay : suppressed) {
            suppressEntityDrawingDeep(overlay);
        }
        return suppressed;
    }

    private static void collectOverlays(final Container container, final List<Object> suppressed) {
        for (Component child : container.getComponents()) {
            final String signature = signature(child);
            if (signature.contains("overlay") || signature.contains("boundingbox")) {
                suppressed.add(child);
            }
            if (child instanceof Container nested) {
                collectOverlays(nested, suppressed);
            }
        }
    }

    private static void restoreOverlays(final List<Object> suppressed) {
        for (Object overlay : suppressed) {
            forceEntityVisibleDeep(overlay);
        }
    }

    private static void suppressEntityDrawingDeep(final Object entity) {
        if (entity == null) return;
        final HostTypeBindings bindings = HOST_TYPE_BINDINGS.get(entity.getClass());
        invokeBoolQuietly(bindings.entitySetEnabled, entity, false);
        invokeBoolQuietly(bindings.entitySetSkipDrawing, entity, true);
        final Object children = invokeObjectQuietly(bindings.entityGetChildren, entity);
        if (children instanceof Iterable<?> iterable) {
            for (Object child : iterable) {
                suppressEntityDrawingDeep(child);
            }
        }
    }

    private static void forceEntityVisibleDeep(final Object entity) {
        if (entity == null) return;
        final HostTypeBindings bindings = HOST_TYPE_BINDINGS.get(entity.getClass());
        invokeBoolQuietly(bindings.entitySetEnabled, entity, true);
        invokeBoolQuietly(bindings.entitySetSkipDrawing, entity, false);
        final Object children = invokeObjectQuietly(bindings.entityGetChildren, entity);
        if (children instanceof Iterable<?> iterable) {
            for (Object child : iterable) {
                forceEntityVisibleDeep(child);
            }
        }
    }

    private static void invokeBoolQuietly(final MethodHandle handle, final Object target, final boolean value) {
        if (handle == null) return;
        try {
            handle.invokeExact(target, value);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only
        }
    }

    private static Object invokeObjectQuietly(final MethodHandle handle, final Object target) {
        if (handle == null || target == null) return null;
        try {
            return handle.invokeExact(target);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Component extractSwingComponent(final Object raw) {
        if (raw instanceof Component component) return component;
        final HostTypeBindings bindings = HOST_TYPE_BINDINGS.get(raw.getClass());
        final Object jComponent = invokeObjectQuietly(bindings.widgetGetJComponent, raw);
        if (jComponent instanceof Component component) return component;
        final Object jMenuItem = invokeObjectQuietly(bindings.menuItemGetJMenuItem, raw);
        if (jMenuItem instanceof Component component) return component;
        return null;
    }

    private static boolean samePath(final Path left, final Path right) {
        return RecentMenuChain.pathKey(left).equals(RecentMenuChain.pathKey(right));
    }

    private static MethodHandle safeOptionalVirtual(
            final HostTableHandleBinder binder, final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return owner == null
                    ? binder.optionalVirtual(bindingId, shape)
                    : binder.optionalVirtual(owner, bindingId, shape);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle safeOptionalGetter(
            final HostTableHandleBinder binder, final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return owner == null
                    ? binder.optionalGetter(bindingId, shape)
                    : binder.optionalGetter(owner, bindingId, shape);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static final class DrawableBindings {
        private static final DrawableBindings EMPTY =
                new DrawableBindings(null, null, null, null, null, null, null, null, null, null);
        private static final MethodType VOID_OBJECT_OBJECT =
                MethodType.methodType(void.class, Object.class, Object.class);
        private static final MethodType OBJECT_OBJECT_OBJECT =
                MethodType.methodType(Object.class, Object.class, Object.class);
        private static final MethodType VOID_OBJECT = MethodType.methodType(void.class, Object.class);
        private static final MethodType BOOL_OBJECT_BOOL_OBJECT =
                MethodType.methodType(boolean.class, Object.class, boolean.class, Object.class);
        private static final MethodType OBJECT_OBJECT = MethodType.methodType(Object.class, Object.class);
        private static final MethodType INT_OBJECT = MethodType.methodType(int.class, Object.class);

        private final Class<?> drawableType;
        private final Class<?> runnableType;
        private final Class<?> listenerType;
        private final MethodHandle addGLEventListener;
        private final MethodHandle removeGLEventListener;
        private final MethodHandle display;
        private final MethodHandle invoke;
        private final MethodHandle getGL;
        private final MethodHandle getSurfaceWidth;
        private final MethodHandle getSurfaceHeight;

        private DrawableBindings(
                final Class<?> drawableType,
                final Class<?> runnableType,
                final Class<?> listenerType,
                final MethodHandle addGLEventListener,
                final MethodHandle removeGLEventListener,
                final MethodHandle display,
                final MethodHandle invoke,
                final MethodHandle getGL,
                final MethodHandle getSurfaceWidth,
                final MethodHandle getSurfaceHeight) {
            this.drawableType = drawableType;
            this.runnableType = runnableType;
            this.listenerType = listenerType;
            this.addGLEventListener = addGLEventListener;
            this.removeGLEventListener = removeGLEventListener;
            this.display = display;
            this.invoke = invoke;
            this.getGL = getGL;
            this.getSurfaceWidth = getSurfaceWidth;
            this.getSurfaceHeight = getSurfaceHeight;
        }

        private boolean isAutoDrawable(final Object drawable) {
            return drawableType != null
                    && runnableType != null
                    && listenerType != null
                    && addGLEventListener != null
                    && removeGLEventListener != null
                    && display != null
                    && invoke != null
                    && drawableType.isInstance(drawable);
        }

        private static DrawableBindings bind(final Class<?> drawableClass) {
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, drawableClass.getClassLoader());
                final Class<?> drawableType = binder.optionalClass("glAutoDrawable");
                final Class<?> runnableType = binder.optionalClass("glRunnable");
                final Class<?> listenerType = binder.optionalClass("glEventListener");
                return new DrawableBindings(
                        drawableType,
                        runnableType,
                        listenerType,
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(
                                        binder, drawableType, "drawableAddGLEventListener", VOID_OBJECT_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(
                                        binder, drawableType, "drawableRemoveGLEventListener", OBJECT_OBJECT_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(binder, drawableType, "drawableDisplay", VOID_OBJECT),
                        drawableType == null
                                ? null
                                : safeOptionalVirtual(binder, drawableType, "drawableInvoke", BOOL_OBJECT_BOOL_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetGl", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetSurfaceWidth", INT_OBJECT),
                        safeOptionalVirtual(binder, drawableClass, "drawableGetSurfaceHeight", INT_OBJECT));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return EMPTY;
            }
        }
    }

    private static final class GlReadbackBindings {
        private static final MethodType INT_NOARG = MethodType.methodType(int.class);
        private static final MethodType INT_OBJECT = MethodType.methodType(int.class, Object.class);
        private static final MethodType VOID_OBJECT_INT = MethodType.methodType(void.class, Object.class, int.class);
        private static final MethodType INT_OBJECT_INT = MethodType.methodType(int.class, Object.class, int.class);
        private static final MethodType VOID_OBJECT_INT_INT =
                MethodType.methodType(void.class, Object.class, int.class, int.class);
        private static final MethodType VOID_OBJECT_INT_INTARRAY_INT =
                MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class);
        private static final MethodType VOID_OBJECT_6INT_BUFFER = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                Buffer.class);
        private static final MethodType VOID_OBJECT_8INT_BUFFER = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                Buffer.class);
        private static final MethodType VOID_OBJECT_5INT =
                MethodType.methodType(void.class, Object.class, int.class, int.class, int.class, int.class, int.class);
        private static final MethodType VOID_OBJECT_10INT = MethodType.methodType(
                void.class,
                Object.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class);

        private final MethodHandle glGetError;
        private final MethodHandle glGetIntegerv;
        private final MethodHandle glReadPixels;
        private final MethodHandle glReadBuffer;
        private final MethodHandle glGenFramebuffers;
        private final MethodHandle glBindFramebuffer;
        private final MethodHandle glGenTextures;
        private final MethodHandle glBindTexture;
        private final MethodHandle glTexImage2D;
        private final MethodHandle glFramebufferTexture2D;
        private final MethodHandle glBlitFramebuffer;
        private final MethodHandle glCheckFramebufferStatus;
        private final MethodHandle glDeleteFramebuffers;
        private final MethodHandle glDeleteTextures;

        private final int glFramebufferBinding;
        private final int glColorAttachment0;
        private final int glBack;
        private final int glRgba;
        private final int glUnsignedByte;
        private final int glReadBufferConst;
        private final int glFramebuffer;
        private final int glReadFramebuffer;
        private final int glDrawFramebuffer;
        private final int glTexture2d;
        private final int glRgba8;
        private final int glColorBufferBit;
        private final int glNearest;
        private final int glFramebufferComplete;
        private final int glReadFramebufferBinding;
        private final int glTextureBinding2d;

        private GlReadbackBindings(
                final MethodHandle glGetError,
                final MethodHandle glGetIntegerv,
                final MethodHandle glReadPixels,
                final MethodHandle glReadBuffer,
                final MethodHandle glGenFramebuffers,
                final MethodHandle glBindFramebuffer,
                final MethodHandle glGenTextures,
                final MethodHandle glBindTexture,
                final MethodHandle glTexImage2D,
                final MethodHandle glFramebufferTexture2D,
                final MethodHandle glBlitFramebuffer,
                final MethodHandle glCheckFramebufferStatus,
                final MethodHandle glDeleteFramebuffers,
                final MethodHandle glDeleteTextures,
                final int glFramebufferBinding,
                final int glColorAttachment0,
                final int glBack,
                final int glRgba,
                final int glUnsignedByte,
                final int glReadBufferConst,
                final int glFramebuffer,
                final int glReadFramebuffer,
                final int glDrawFramebuffer,
                final int glTexture2d,
                final int glRgba8,
                final int glColorBufferBit,
                final int glNearest,
                final int glFramebufferComplete,
                final int glReadFramebufferBinding,
                final int glTextureBinding2d) {
            this.glGetError = glGetError;
            this.glGetIntegerv = glGetIntegerv;
            this.glReadPixels = glReadPixels;
            this.glReadBuffer = glReadBuffer;
            this.glGenFramebuffers = glGenFramebuffers;
            this.glBindFramebuffer = glBindFramebuffer;
            this.glGenTextures = glGenTextures;
            this.glBindTexture = glBindTexture;
            this.glTexImage2D = glTexImage2D;
            this.glFramebufferTexture2D = glFramebufferTexture2D;
            this.glBlitFramebuffer = glBlitFramebuffer;
            this.glCheckFramebufferStatus = glCheckFramebufferStatus;
            this.glDeleteFramebuffers = glDeleteFramebuffers;
            this.glDeleteTextures = glDeleteTextures;
            this.glFramebufferBinding = glFramebufferBinding;
            this.glColorAttachment0 = glColorAttachment0;
            this.glBack = glBack;
            this.glRgba = glRgba;
            this.glUnsignedByte = glUnsignedByte;
            this.glReadBufferConst = glReadBufferConst;
            this.glFramebuffer = glFramebuffer;
            this.glReadFramebuffer = glReadFramebuffer;
            this.glDrawFramebuffer = glDrawFramebuffer;
            this.glTexture2d = glTexture2d;
            this.glRgba8 = glRgba8;
            this.glColorBufferBit = glColorBufferBit;
            this.glNearest = glNearest;
            this.glFramebufferComplete = glFramebufferComplete;
            this.glReadFramebufferBinding = glReadFramebufferBinding;
            this.glTextureBinding2d = glTextureBinding2d;
        }

        private boolean supportsDefaultReadback() {
            return glGetIntegerv != null && glReadPixels != null && glReadBuffer != null;
        }

        private boolean supportsFboResolve() {
            return glGenFramebuffers != null
                    && glBindFramebuffer != null
                    && glGenTextures != null
                    && glBindTexture != null
                    && glTexImage2D != null
                    && glFramebufferTexture2D != null
                    && glBlitFramebuffer != null
                    && glCheckFramebufferStatus != null
                    && glDeleteFramebuffers != null
                    && glDeleteTextures != null;
        }

        private static GlReadbackBindings bind(final Class<?> glClass) {
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, glClass.getClassLoader());
            final MethodHandle readBuffer = firstNonNullHandle(
                    safeOptionalVirtual(binder, null, "gl2es3ReadBuffer", VOID_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "gl2ReadBuffer", VOID_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "glReadBuffer", VOID_OBJECT_INT));
            return new GlReadbackBindings(
                    safeOptionalVirtual(binder, null, "glGetError", INT_OBJECT),
                    safeOptionalVirtual(binder, null, "glGetIntegerv", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glReadPixels", VOID_OBJECT_6INT_BUFFER),
                    readBuffer,
                    safeOptionalVirtual(binder, null, "glGenFramebuffers", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glBindFramebuffer", VOID_OBJECT_INT_INT),
                    safeOptionalVirtual(binder, null, "glGenTextures", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glBindTexture", VOID_OBJECT_INT_INT),
                    safeOptionalVirtual(binder, null, "glTexImage2D", VOID_OBJECT_8INT_BUFFER),
                    safeOptionalVirtual(binder, null, "glFramebufferTexture2D", VOID_OBJECT_5INT),
                    safeOptionalVirtual(binder, null, "glBlitFramebuffer", VOID_OBJECT_10INT),
                    safeOptionalVirtual(binder, null, "glCheckFramebufferStatus", INT_OBJECT_INT),
                    safeOptionalVirtual(binder, null, "glDeleteFramebuffers", VOID_OBJECT_INT_INTARRAY_INT),
                    safeOptionalVirtual(binder, null, "glDeleteTextures", VOID_OBJECT_INT_INTARRAY_INT),
                    resolveConstant(binder, "constFramebufferBinding", 0x8CA6),
                    resolveConstant(binder, "constColorAttachment0", 0x8CE0),
                    resolveConstant(binder, "constBack", 0x0405),
                    resolveConstant(binder, "constRgba", 0x1908),
                    resolveConstant(binder, "constUnsignedByte", 0x1401),
                    resolveConstant(binder, "constReadBuffer", 0x0C02),
                    resolveConstant(binder, "constFramebuffer", 0x8D40),
                    resolveConstant(binder, "constReadFramebuffer", 0x8CA8),
                    resolveConstant(binder, "constDrawFramebuffer", 0x8CA9),
                    resolveConstant(binder, "constTexture2d", 0x0DE1),
                    resolveConstant(binder, "constRgba8", 0x8058),
                    resolveConstant(binder, "constColorBufferBit", 0x4000),
                    resolveConstant(binder, "constNearest", 0x2600),
                    resolveConstant(binder, "constFramebufferComplete", 0x8CD5),
                    resolveConstant(binder, "constReadFramebufferBinding", 0x8CAA),
                    resolveConstant(binder, "constTextureBinding2d", 0x8069));
        }

        private static MethodHandle firstNonNullHandle(
                final MethodHandle first, final MethodHandle second, final MethodHandle third) {
            if (first != null) return first;
            if (second != null) return second;
            return third;
        }

        private static int resolveConstant(
                final HostTableHandleBinder binder, final String bindingId, final int fallback) {
            final MethodHandle getter = safeOptionalGetter(binder, null, bindingId, INT_NOARG);
            if (getter == null) {
                return fallback;
            }
            try {
                return (int) getter.invokeExact();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return fallback;
            }
        }
    }

    private static final class HostTypeBindings {
        private static final HostTypeBindings EMPTY =
                new HostTypeBindings(null, null, null, null, null, null, null, null, null);
        private static final MethodType OBJECT_OBJECT = MethodType.methodType(Object.class, Object.class);
        private static final MethodType VOID_OBJECT_BOOL =
                MethodType.methodType(void.class, Object.class, boolean.class);

        private final MethodHandle appGetCompletePack;
        private final MethodHandle completePackGetMainViewPanel;
        private final MethodHandle sharedDrawableWrapperField;
        private final MethodHandle wrapperGetSharedDrawable;
        private final MethodHandle entitySetEnabled;
        private final MethodHandle entitySetSkipDrawing;
        private final MethodHandle entityGetChildren;
        private final MethodHandle widgetGetJComponent;
        private final MethodHandle menuItemGetJMenuItem;

        private HostTypeBindings(
                final MethodHandle appGetCompletePack,
                final MethodHandle completePackGetMainViewPanel,
                final MethodHandle sharedDrawableWrapperField,
                final MethodHandle wrapperGetSharedDrawable,
                final MethodHandle entitySetEnabled,
                final MethodHandle entitySetSkipDrawing,
                final MethodHandle entityGetChildren,
                final MethodHandle widgetGetJComponent,
                final MethodHandle menuItemGetJMenuItem) {
            this.appGetCompletePack = appGetCompletePack;
            this.completePackGetMainViewPanel = completePackGetMainViewPanel;
            this.sharedDrawableWrapperField = sharedDrawableWrapperField;
            this.wrapperGetSharedDrawable = wrapperGetSharedDrawable;
            this.entitySetEnabled = entitySetEnabled;
            this.entitySetSkipDrawing = entitySetSkipDrawing;
            this.entityGetChildren = entityGetChildren;
            this.widgetGetJComponent = widgetGetJComponent;
            this.menuItemGetJMenuItem = menuItemGetJMenuItem;
        }

        private static HostTypeBindings bind(final Class<?> type) {
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(PREVIEW_CAPTURE_TABLE, type.getClassLoader());
                final Class<?> sharedPanelClass = binder.optionalClass("sharedDrawablePanel");
                final MethodHandle sharedWrapperField = sharedPanelClass != null && sharedPanelClass == type
                        ? safeOptionalGetter(binder, type, "sharedDrawableWrapperField", OBJECT_OBJECT)
                        : null;
                return new HostTypeBindings(
                        safeOptionalVirtual(binder, type, "appGetCompletePack", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "completePackGetMainViewPanel", OBJECT_OBJECT),
                        sharedWrapperField,
                        safeOptionalVirtual(binder, type, "wrapperGetSharedDrawable", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "entitySetEnabled", VOID_OBJECT_BOOL),
                        safeOptionalVirtual(binder, type, "entitySetSkipDrawing", VOID_OBJECT_BOOL),
                        safeOptionalVirtual(binder, type, "entityGetChildren", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "widgetGetJComponent", OBJECT_OBJECT),
                        safeOptionalVirtual(binder, type, "menuItemGetJMenuItem", OBJECT_OBJECT));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return EMPTY;
            }
        }
    }
}
