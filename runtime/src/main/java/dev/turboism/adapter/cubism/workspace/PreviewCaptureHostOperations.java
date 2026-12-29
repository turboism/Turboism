package dev.turboism.adapter.cubism.workspace;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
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
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_SHARED_DRAWABLE_GETTER = hostSymbol("sharedDrawable.getSharedDrawable");

    private static final String HOST_SHARED_DRAWABLE_PANEL_CLASS = hostSymbol("sharedDrawable.panelClass");

    private static final String HOST_SHARED_DRAWABLE_WRAPPER = hostSymbol("sharedDrawable.wrapper");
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
        final Object mainViewPanel = chainStep(
                chainStep(app, "getCompletePack", "getCompletePack"),
                "getMainViewPanel",
                "getCompletePack→getMainViewPanel");
        final Object canvasCtrl = chainStep(app, "getCanvasCtrl", "getCanvasCtrl");
        final Object mainFrame = chainStep(app, "getMainFrame", "getMainFrame");
        final Object raw = firstNonNull(new Object[] {mainViewPanel, canvasCtrl, mainFrame});
        if (raw == null) {
            diagnose("resolveCaptureComponent:chain all-null");
            return null;
        }
        final Component base = extractSwingComponent(raw);
        if (base == null) {
            diagnose("resolveCaptureComponent:not-swing class=" + className(raw));
            return null;
        }
        final Component best = findBestCaptureComponent(base);
        return best == null ? base : best;
    }

    /** One reflection step of the legacy capture chain; records null/exception class per step. */
    private static Object chainStep(final Object target, final String name, final String step) {
        if (target == null) {
            diagnose("resolveCaptureComponent:" + step + " skipped-target-null");
            return null;
        }
        try {
            final Object result =
                    HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(target.getClass(), name), target);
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
            final Class<?> drawableType = HostClassCache.load(loader, "com.jogamp.opengl.GLAutoDrawable", false);
            final Class<?> runnableType = HostClassCache.load(loader, "com.jogamp.opengl.GLRunnable", false);
            final Class<?> listenerType = HostClassCache.load(loader, "com.jogamp.opengl.GLEventListener", false);
            if (!drawableType.isInstance(drawable)) {
                diagnose("captureDrawable:not-auto-drawable class=" + className(drawable));
                onResult.accept(null);
                return;
            }
            final Method add = HostHandleBinder.publicMethod(drawableType, "addGLEventListener", listenerType);
            final Method remove = HostHandleBinder.publicMethod(drawableType, "removeGLEventListener", listenerType);
            final Method display = HostHandleBinder.publicMethod(drawableType, "display");
            final Method invoke = HostHandleBinder.publicMethod(drawableType, "invoke", boolean.class, runnableType);
            final AtomicReference<BufferedImage> image = new AtomicReference<>();
            final Object listener =
                    Proxy.newProxyInstance(loader, new Class<?>[] {listenerType}, (proxy, method, args) -> {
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
                    Proxy.newProxyInstance(loader, new Class<?>[] {runnableType}, (proxy, method, args) -> {
                        final String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == args[0];
                        if ("toString".equals(name)) return "turboism-render-" + System.identityHashCode(proxy);
                        if ("run".equals(name) && args != null && args.length == 1) {
                            drainGlErrors(drawable);
                            HostHandleBinder.invokeMethod(display, drawable);
                            return Boolean.TRUE;
                        }
                        return null;
                    });
            HostHandleBinder.invokeMethod(add, drawable, listener);
            new ReadbackAttempt(drawable, width, height, image, remove, display, invoke, renderPass, listener, onResult)
                    .attempt();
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
        private final int width;
        private final int height;
        private final AtomicReference<BufferedImage> image;
        private final Method remove;
        private final Method display;
        private final Method invoke;
        private final Object renderPass;
        private final Object listener;
        private final Consumer<BufferedImage> onResult;
        private int attemptsLeft = MAX_ATTEMPTS;

        private ReadbackAttempt(
                final Object drawable,
                final int width,
                final int height,
                final AtomicReference<BufferedImage> image,
                final Method remove,
                final Method display,
                final Method invoke,
                final Object renderPass,
                final Object listener,
                final Consumer<BufferedImage> onResult) {
            this.drawable = drawable;
            this.width = width;
            this.height = height;
            this.image = image;
            this.remove = remove;
            this.display = display;
            this.invoke = invoke;
            this.renderPass = renderPass;
            this.listener = listener;
            this.onResult = onResult;
        }

        private void attempt() {
            try {
                drainGlErrors(drawable);
                HostHandleBinder.invokeMethod(display, drawable);
            } catch (java.lang.reflect.InvocationTargetException ignored) {
                // the render pass reported an exception; the forced pass below still runs
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                finish(failure);
                return;
            }
            if (image.get() == null) {
                try {
                    HostHandleBinder.invokeMethod(invoke, drawable, true, renderPass);
                } catch (java.lang.reflect.InvocationTargetException ignored) {
                    // try the next attempt
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    finish(failure);
                    return;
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
                HostHandleBinder.invokeMethod(remove, drawable, listener);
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
                final String name = current.getClass().getName();
                if (HOST_SHARED_DRAWABLE_PANEL_CLASS.equals(name)) {
                    final java.lang.reflect.Field wrapper =
                            HostHandleBinder.declaredField(current.getClass(), HOST_SHARED_DRAWABLE_WRAPPER);
                    HostHandleBinder.open(wrapper);
                    final Object host = wrapper.get(current);
                    return HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(host.getClass(), HOST_SHARED_DRAWABLE_GETTER), host);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("sharedDrawable:" + failure.getClass().getName());
            return null;
        }
        return null;
    }

    private static void drainGlErrors(final Object gl, final Class<?> glType) {
        try {
            final Method glGetError = HostHandleBinder.publicMethod(glType, "glGetError");
            for (int guard = 0; guard < 16; guard++) {
                if ((Integer) HostHandleBinder.invokeMethod(glGetError, gl) == 0x0500) return;
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only; never fail the capture for drain issues
        }
    }

    private static void drainGlErrors(final Object drawable) {
        try {
            final ClassLoader loader = drawable.getClass().getClassLoader();
            final Class<?> glType = HostClassCache.load(loader, "com.jogamp.opengl.GL", false);
            final Object gl = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(drawable.getClass(), "getGL"), drawable);
            if (gl != null) drainGlErrors(gl, glType);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only
        }
    }

    /** FBO-aware manual GL readback: GL_BACK for the default framebuffer, GL_COLOR_ATTACHMENT0 for FBOs. */
    private static BufferedImage readJogl(final Object drawable, final int logicalWidth, final int logicalHeight) {
        try {
            // Swing bounds use logical units; JOGL surfaces use physical pixels (e.g. 150% DPI).
            // Reading logical bounds would capture only the lower-left portion of the canvas.
            final int width = drawable == null
                    ? 0
                    : (Integer) HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(drawable.getClass(), "getSurfaceWidth"), drawable);
            final int height = drawable == null
                    ? 0
                    : (Integer) HostHandleBinder.invokeMethod(
                            HostHandleBinder.publicMethod(drawable.getClass(), "getSurfaceHeight"), drawable);
            if (drawable == null || width <= 0 || height <= 0) {
                diagnose("readJogl:bad-size drawable-null=" + (drawable == null) + " size=" + width + "x" + height);
                return null;
            }
            final ClassLoader loader = drawable.getClass().getClassLoader();
            final Class<?> glType = HostClassCache.load(loader, "com.jogamp.opengl.GL", false);
            final Object gl = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(drawable.getClass(), "getGL"), drawable);
            if (gl == null) {
                diagnose("readJogl:getGL-null class=" + className(drawable));
                return null;
            }
            drainGlErrors(gl, glType);
            final int framebufferBinding = constant(glType, "GL_FRAMEBUFFER_BINDING", 0x8CA6);
            final int colorAttachment0 = constant(glType, "GL_COLOR_ATTACHMENT0", 0x8CE0);
            final int back = constant(glType, "GL_BACK", 0x0405);
            final int rgba = constant(glType, "GL_RGBA", 0x1908);
            final int unsignedByte = constant(glType, "GL_UNSIGNED_BYTE", 0x1401);
            final int[] binding = new int[1];
            final Method glGetIntegerv =
                    HostHandleBinder.publicMethod(glType, "glGetIntegerv", int.class, int[].class, int.class);
            HostHandleBinder.invokeMethod(glGetIntegerv, gl, framebufferBinding, binding, 0);
            final ByteBuffer pixels =
                    ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN);
            final Method glReadPixels = HostHandleBinder.publicMethod(
                    glType,
                    "glReadPixels",
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    java.nio.Buffer.class);
            if (binding[0] == 0) {
                final int[] previousReadBuffer = new int[1];
                HostHandleBinder.invokeMethod(
                        glGetIntegerv, gl, constant(glType, "GL_READ_BUFFER", 0x0C02), previousReadBuffer, 0);
                final Method glReadBuffer = readBufferMethod(glType, loader);
                try {
                    HostHandleBinder.invokeMethod(glReadBuffer, gl, back);
                    HostHandleBinder.invokeMethod(glReadPixels, gl, 0, 0, width, height, rgba, unsignedByte, pixels);
                } finally {
                    HostHandleBinder.invokeMethod(glReadBuffer, gl, previousReadBuffer[0]);
                }
            } else {
                // MSAA resolve: blit the bound (multisample) FBO into a fresh single-sample FBO, then read it
                final int framebuffer = constant(glType, "GL_FRAMEBUFFER", 0x8D40);
                final int readFb = constant(glType, "GL_READ_FRAMEBUFFER", 0x8CA8);
                final int drawFb = constant(glType, "GL_DRAW_FRAMEBUFFER", 0x8CA9);
                final int texture2d = constant(glType, "GL_TEXTURE_2D", 0x0DE1);
                final int rgba8 = constant(glType, "GL_RGBA8", 0x8058);
                final int colorBufferBit = constant(glType, "GL_COLOR_BUFFER_BIT", 0x4000);
                final int nearest = constant(glType, "GL_NEAREST", 0x2600);
                final int complete = constant(glType, "GL_FRAMEBUFFER_COMPLETE", 0x8CD5);
                final Method glGenFramebuffers =
                        HostHandleBinder.publicMethod(glType, "glGenFramebuffers", int.class, int[].class, int.class);
                final Method glBindFramebuffer =
                        HostHandleBinder.publicMethod(glType, "glBindFramebuffer", int.class, int.class);
                final Method glGenTextures =
                        HostHandleBinder.publicMethod(glType, "glGenTextures", int.class, int[].class, int.class);
                final Method glBindTexture =
                        HostHandleBinder.publicMethod(glType, "glBindTexture", int.class, int.class);
                final Method glTexImage2D = HostHandleBinder.publicMethod(
                        glType,
                        "glTexImage2D",
                        int.class,
                        int.class,
                        int.class,
                        int.class,
                        int.class,
                        int.class,
                        int.class,
                        int.class,
                        java.nio.Buffer.class);
                final Method glFramebufferTexture2D = HostHandleBinder.publicMethod(
                        glType, "glFramebufferTexture2D", int.class, int.class, int.class, int.class, int.class);
                final Method glBlitFramebuffer = HostHandleBinder.publicMethod(
                        HostClassCache.load(loader, "com.jogamp.opengl.GL2ES3", false),
                        "glBlitFramebuffer",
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
                final Method glCheckFramebufferStatus =
                        HostHandleBinder.publicMethod(glType, "glCheckFramebufferStatus", int.class);
                final Method glDeleteFramebuffers = HostHandleBinder.publicMethod(
                        glType, "glDeleteFramebuffers", int.class, int[].class, int.class);
                final Method glDeleteTextures =
                        HostHandleBinder.publicMethod(glType, "glDeleteTextures", int.class, int[].class, int.class);
                final int[] resolveFramebuffer = new int[1];
                final int[] resolveTexture = new int[1];
                final int[] previousReadFramebuffer = new int[1];
                final int[] previousTexture = new int[1];
                HostHandleBinder.invokeMethod(
                        glGetIntegerv,
                        gl,
                        constant(glType, "GL_READ_FRAMEBUFFER_BINDING", 0x8CAA),
                        previousReadFramebuffer,
                        0);
                HostHandleBinder.invokeMethod(
                        glGetIntegerv, gl, constant(glType, "GL_TEXTURE_BINDING_2D", 0x8069), previousTexture, 0);
                HostHandleBinder.invokeMethod(glGenFramebuffers, gl, 1, resolveFramebuffer, 0);
                HostHandleBinder.invokeMethod(glGenTextures, gl, 1, resolveTexture, 0);
                try {
                    HostHandleBinder.invokeMethod(glBindTexture, gl, texture2d, resolveTexture[0]);
                    HostHandleBinder.invokeMethod(
                            glTexImage2D,
                            gl,
                            texture2d,
                            0,
                            rgba8,
                            width,
                            height,
                            0,
                            rgba,
                            unsignedByte,
                            (java.nio.Buffer) null);
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, framebuffer, resolveFramebuffer[0]);
                    HostHandleBinder.invokeMethod(
                            glFramebufferTexture2D, gl, framebuffer, colorAttachment0, texture2d, resolveTexture[0], 0);
                    if ((Integer) HostHandleBinder.invokeMethod(glCheckFramebufferStatus, gl, framebuffer)
                            != complete) {
                        diagnose("readJogl:fbo-incomplete");
                        return null;
                    }
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, readFb, binding[0]);
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, drawFb, resolveFramebuffer[0]);
                    HostHandleBinder.invokeMethod(
                            glBlitFramebuffer, gl, 0, 0, width, height, 0, 0, width, height, colorBufferBit, nearest);
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, framebuffer, resolveFramebuffer[0]);
                    drainGlErrors(gl, glType);
                    HostHandleBinder.invokeMethod(readBufferMethod(glType, loader), gl, colorAttachment0);
                    HostHandleBinder.invokeMethod(glReadPixels, gl, 0, 0, width, height, rgba, unsignedByte, pixels);
                } finally {
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, drawFb, binding[0]);
                    HostHandleBinder.invokeMethod(glBindFramebuffer, gl, readFb, previousReadFramebuffer[0]);
                    HostHandleBinder.invokeMethod(glBindTexture, gl, texture2d, previousTexture[0]);
                    HostHandleBinder.invokeMethod(glDeleteTextures, gl, 1, resolveTexture, 0);
                    HostHandleBinder.invokeMethod(glDeleteFramebuffers, gl, 1, resolveFramebuffer, 0);
                }
            }
            drainGlErrors(gl, glType);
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

    private static Method readBufferMethod(final Class<?> glType, final ClassLoader loader) throws Exception {
        for (String name : new String[] {"com.jogamp.opengl.GL2ES3", "com.jogamp.opengl.GL2", "com.jogamp.opengl.GL"}) {
            try {
                final Class<?> type = HostClassCache.load(loader, name, false);
                return HostHandleBinder.publicMethod(type, "glReadBuffer", int.class);
            } catch (ClassNotFoundException | NoSuchMethodException ignored) {
                // try next interface
            }
        }
        throw new NoSuchMethodException("glReadBuffer unavailable in the host JOGL interfaces");
    }

    private static int constant(final Class<?> glType, final String name, final int fallback) {
        try {
            return HostHandleBinder.publicField(glType, name).getInt(null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return fallback;
        }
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
        invokeQuietly(entity, "setEnabled", Boolean.FALSE);
        invokeQuietly(entity, "setSkipDrawing_testImpl", Boolean.TRUE);
        final Object children = tryInvoke(entity, "getChildren");
        if (children instanceof Iterable<?> iterable) {
            for (Object child : iterable) {
                suppressEntityDrawingDeep(child);
            }
        }
    }

    private static void forceEntityVisibleDeep(final Object entity) {
        if (entity == null) return;
        invokeQuietly(entity, "setEnabled", Boolean.TRUE);
        invokeQuietly(entity, "setSkipDrawing_testImpl", Boolean.FALSE);
        final Object children = tryInvoke(entity, "getChildren");
        if (children instanceof Iterable<?> iterable) {
            for (Object child : iterable) {
                forceEntityVisibleDeep(child);
            }
        }
    }

    private static void invokeQuietly(final Object target, final String name, final Object value) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(target.getClass(), name, value.getClass()), target, value);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // diagnostics only
        }
    }

    private static Object tryInvoke(final Object target, final String name) {
        if (target == null) return null;
        try {
            return HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(target.getClass(), name), target);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Object firstNonNull(final Object[] values) {
        for (Object value : values) {
            if (value != null) return value;
        }
        return null;
    }

    private static Component extractSwingComponent(final Object raw) {
        if (raw instanceof Component component) return component;
        final Object jComponent = tryInvoke(raw, "getJComponent");
        if (jComponent instanceof Component component) return component;
        final Object jMenuItem = tryInvoke(raw, "getJMenuItem");
        if (jMenuItem instanceof Component component) return component;
        return null;
    }

    private static boolean samePath(final Path left, final Path right) {
        return RecentMenuChain.pathKey(left).equals(RecentMenuChain.pathKey(right));
    }
}
