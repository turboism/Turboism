package dev.turboism.adapter.cubism.preview;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.preview.PreviewCaptureOptions;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.preview.PreviewFrameSourceClosedException;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.panel.SwingPanelViewRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Host-session-owned registry of the native preview surfaces whose framebuffer the runtime can read
 * and onto which a plugin may place its own control strip.
 *
 * <p>One registry instance outlives host generations. The physics-editor hook hands it every
 * preview panel it constructs; the registry keeps weak references so a rebuilt preview stays
 * collectable, resolves which of them the operator works with, reads the framebuffer on its own
 * single thread and renders the strip a plugin attached. A plugin never sees the host panel: it
 * receives a {@link RuntimePreviewFrameService} source that routes back here.</p>
 *
 * <p>Threading: registration, focus resolution and strip rendering happen on the host event
 * dispatch thread only; {@link #capture(Surface)} never reads back on the calling thread. Readbacks
 * are serialised on one thread, so two plugins recording at once cannot interleave OpenGL context
 * handoffs.</p>
 */
public final class RuntimePreviewSurfaceRegistry implements AutoCloseable {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.preview-surface-registry";
    static final String FOCUS_OPERATION_ID = "cubism.preview.focus.observe";

    private record FocusListenerBinding(
            long id,
            PluginEventOwnerKey owner,
            String operationId,
            Consumer<PreviewFocusEvent> listener,
            Registration registration) {}

    private final Object lock = new Object();
    private final List<Entry> entries = new ArrayList<>();
    private final List<FocusListenerBinding> focusListenerBindings = new ArrayList<>();
    private final Map<String, CaptureSession> activeCaptures = new HashMap<>();
    private final ExecutorService readback =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-preview-readback"));
    private final Predicate<JComponent> focusProbe;
    private final CaptureSessionFactory captureFactory;
    /**
     * The preview that held focus last, or {@code null} while none did. A focus change keeps
     * resolving it while it stays on screen, so clicking another window never withdraws a strip.
     * The reference is weak because a closed preview must stay collectable. Event dispatch thread
     * only.
     */
    private WeakReference<JComponent> lastFocused = new WeakReference<>(null);

    private volatile String lastNotifiedSurfaceId;
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private boolean customBrokerAttached;
    private long nextFocusListenerId;
    private boolean closed;

    /** Creates a registry whose focus probe is the host window's focus state. */
    public RuntimePreviewSurfaceRegistry() {
        this(RuntimePreviewSurfaceRegistry::isFocusedOnHost);
    }

    /**
     * @param focusProbe the predicate deciding whether a registered preview has focus; test seams
     *     replace the host window probe so the focus rule stays exercisable without a live host
     */
    RuntimePreviewSurfaceRegistry(final Predicate<JComponent> focusProbe) {
        this(focusProbe, new CaptureSessionFactory() {
            @Override
            public CaptureSession open(final Object panel, final Object wrapper, final Object drawable)
                    throws Exception {
                return new PreviewFramebufferCapture(wrapper, drawable, true);
            }

            @Override
            public CaptureSession open(
                    final Object panel, final Object wrapper, final Object drawable, final boolean includeAlpha)
                    throws Exception {
                return new PreviewFramebufferCapture(wrapper, drawable, includeAlpha);
            }
        });
    }

    RuntimePreviewSurfaceRegistry(final Predicate<JComponent> focusProbe, final CaptureSessionFactory captureFactory) {
        this.focusProbe = Objects.requireNonNull(focusProbe, "focusProbe");
        this.captureFactory = Objects.requireNonNull(captureFactory, "captureFactory");
    }

    /**
     * Attaches the session event broker so {@link PreviewFocusEvent} transitions are published on
     * the unified {@code EventBus} with retained replay for late subscribers.
     *
     * @param broker session event broker to attach, never {@code null}
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (customBrokerAttached && eventBroker != value) {
                throw new IllegalStateException("Preview surface registry already belongs to another broker.");
            }
            if (customBrokerAttached && eventBroker == value) {
                return;
            }
            eventBroker = value;
            internalOwner = value.pluginOwner(INTERNAL_OWNER_ID);
            customBrokerAttached = true;
            if (closed) {
                return;
            }
            final List<FocusListenerBinding> existing = List.copyOf(focusListenerBindings);
            focusListenerBindings.clear();
            for (FocusListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                focusListenerBindings.add(bindFocusListenerLocked(
                        binding.id(), binding.owner(), binding.operationId(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
        EdtDispatch.runEventually("preview focus event seed", () -> {
            if (isClosed()) {
                return;
            }
            final Optional<Surface> current = focusOnEdt();
            publishFocusEvent(current);
        });
    }

    /**
     * Registers one constructed host preview panel.
     *
     * <p>Called from whatever host thread built the panel: the reference is taken on the host event
     * dispatch thread, and a panel registered twice is recorded once.</p>
     *
     * @param previewPanel the host preview panel, never {@code null}
     */
    public void register(final Object previewPanel) {
        Objects.requireNonNull(previewPanel, "previewPanel");
        EdtDispatch.post("preview surface register", () -> registerOnEdt(previewPanel));
    }

    /**
     * Returns the preview surface the operator is working with.
     *
     * @return the focused surface, or the surface that held focus last while it stays on screen;
     *     empty when no preview is open
     */
    public Optional<Surface> focused() {
        return EdtDispatch.call("preview surface focus probe", this::focusOnEdt);
    }

    /**
     * Subscribes to {@link PreviewFocusEvent} notifications published through the attached
     * {@link RuntimeEventBroker}.
     *
     * @param listener callback invoked when a focus event is published, never {@code null}
     * @return registration removing the subscription when closed
     */
    Registration subscribeFocusEvents(final Consumer<PreviewFocusEvent> listener) {
        return subscribeFocusEventsInternal(null, listener);
    }

    Registration subscribeFocusEvents(final PluginEventOwnerKey owner, final Consumer<PreviewFocusEvent> listener) {
        return subscribeFocusEventsInternal(Objects.requireNonNull(owner, "owner"), listener);
    }

    private Registration subscribeFocusEventsInternal(
            final PluginEventOwnerKey owner, final Consumer<PreviewFocusEvent> listener) {
        final Consumer<PreviewFocusEvent> target = Objects.requireNonNull(listener, "listener");
        final String operationId = owner != null ? FOCUS_OPERATION_ID : null;
        final long id;
        synchronized (lock) {
            if (closed) {
                return () -> {};
            }
            id = ++nextFocusListenerId;
            focusListenerBindings.add(bindFocusListenerLocked(id, owner, operationId, target));
        }
        return () -> removeFocusListener(id);
    }

    private FocusListenerBinding bindFocusListenerLocked(
            final long id,
            final PluginEventOwnerKey owner,
            final String operationId,
            final Consumer<PreviewFocusEvent> listener) {
        final Registration registration;
        if (owner == null) {
            registration = eventBroker.subscribeInternal(
                    internalOwner, PreviewFocusEvent.class, EventPriority.NORMAL, listener);
        } else if (eventBroker.isSynchronousOnly()) {
            Registration bound;
            try {
                bound = eventBroker.subscribeInternal(
                        owner, PreviewFocusEvent.class, EventPriority.NORMAL, operationId, listener);
            } catch (IllegalStateException unknownOnFallback) {
                bound = eventBroker.subscribeInternal(
                        eventBroker.pluginOwner(owner.pluginId()),
                        PreviewFocusEvent.class,
                        EventPriority.NORMAL,
                        operationId,
                        listener);
            }
            registration = bound;
        } else {
            registration = eventBroker.subscribeInternal(
                    owner, PreviewFocusEvent.class, EventPriority.NORMAL, operationId, listener);
        }
        return new FocusListenerBinding(id, owner, operationId, listener, registration);
    }

    private void removeFocusListener(final long id) {
        Registration toClose = null;
        synchronized (lock) {
            for (int i = 0; i < focusListenerBindings.size(); i++) {
                if (focusListenerBindings.get(i).id() == id) {
                    toClose = focusListenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    /**
     * Re-evaluates the focused preview surface and notifies listeners if it changed.
     * Package-private so tests using synthetic focus probes can trigger focus transitions
     * deterministically without real AWT window focus.
     */
    void notifyFocusStateChanged() {
        EdtDispatch.call("preview surface focus notify", () -> {
            evaluateFocusChangeOnEdt();
            return null;
        });
    }

    /**
     * Reads one PNG-encoded frame of {@code surface} on the registry's readback thread using
     * default capture options.
     *
     * @param surface the surface to read, never {@code null}
     * @return a stage completing with the frame, or failing when the surface went away
     */
    public CompletionStage<PreviewFrame> capture(final Surface surface) {
        return capture(surface, PreviewCaptureOptions.defaults());
    }

    /**
     * Reads one frame of {@code surface} on the registry's readback thread using {@code options}.
     *
     * @param surface the surface to read, never {@code null}
     * @param options capture options controlling framebuffer readback, never {@code null}
     * @return a stage completing with the frame, or failing when the surface went away
     */
    public CompletionStage<PreviewFrame> capture(final Surface surface, final PreviewCaptureOptions options) {
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(options, "options");
        final CompletableFuture<PreviewFrame> result = new CompletableFuture<>();
        if (isClosed()) {
            result.completeExceptionally(new PreviewFrameSourceClosedException());
            return result;
        }
        try {
            readback.execute(() -> {
                try {
                    result.complete(readFrame(surface, options));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    result.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException fenced) {
            // close() shut the readback thread down between the check and the submission.
            result.completeExceptionally(new PreviewFrameSourceClosedException());
        }
        return result;
    }

    /**
     * Reads one raw uncompressed frame of {@code surface} on the registry's readback thread,
     * reusing the surface's GL readback buffer across frames.
     *
     * @param surface the surface to read, never {@code null}
     * @return a stage completing with the raw pixel frame, or failing when the surface went away
     */
    public CompletionStage<PreviewRawFrame> captureRaw(final Surface surface) {
        Objects.requireNonNull(surface, "surface");
        final CompletableFuture<PreviewRawFrame> result = new CompletableFuture<>();
        if (isClosed()) {
            result.completeExceptionally(new PreviewFrameSourceClosedException());
            return result;
        }
        try {
            readback.execute(() -> {
                try {
                    result.complete(readRawFrame(surface));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    result.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException fenced) {
            result.completeExceptionally(new PreviewFrameSourceClosedException());
        }
        return result;
    }

    /**
     * Places a plugin-owned control strip on {@code surface}, replacing any strip already there.
     *
     * @param surface the surface to attach to, never {@code null}
     * @param content the strip content the runtime renders, never {@code null}
     * @param actionIds sink receiving the action id of a control the plugin attached and, for a
     *     value-carrying control, the value it emitted
     * @return the registration that removes the strip when the plugin is done with it
     */
    public Registration attachControls(
            final Surface surface,
            final PanelView content,
            final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(actionIds, "actionIds");
        if (isClosed()) throw new PreviewFrameSourceClosedException();
        EdtDispatch.call("preview controls attach", () -> {
            attachOnEdt(surface, content, actionIds);
            return null;
        });
        return () -> EdtDispatch.runEventually("preview controls detach", () -> detachOnEdt(surface));
    }

    /**
     * Replaces the content of the strip {@code surface} is showing.
     *
     * @param surface the surface whose strip to update, never {@code null}
     * @param content the new strip content, never {@code null}
     */
    public void updateControls(final Surface surface, final PanelView content) {
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(content, "content");
        if (isClosed()) return;
        EdtDispatch.runEventually("preview controls update", () -> updateOnEdt(surface, content));
    }

    /** @return {@code true} while this registry accepts registrations and readbacks */
    public boolean isAvailable() {
        return !isClosed();
    }

    @Override
    public void close() {
        final List<Surface> stale = new ArrayList<>();
        final List<Registration> focusRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            closed = true;
            for (Entry entry : entries) {
                final Surface surface = entry.liveSurface();
                if (surface != null) stale.add(surface);
            }
            entries.clear();
            for (FocusListenerBinding binding : focusListenerBindings) {
                focusRegistrations.add(binding.registration());
            }
            focusListenerBindings.clear();
        }
        EdtDispatch.runEventually("preview surfaces detach", () -> stale.forEach(this::detachOnEdt));
        final boolean hadFocused = lastNotifiedSurfaceId != null;
        lastNotifiedSurfaceId = null;
        if (hadFocused) {
            publishFocusEvent(Optional.empty());
        }
        focusRegistrations.forEach(Registration::close);
        try {
            readback.execute(this::disposeAllCapturesOnReadback);
        } catch (RejectedExecutionException ignored) {
            // Already shutting down.
        }
        readback.shutdown();
        try {
            if (!readback.awaitTermination(2, TimeUnit.SECONDS)) {
                readback.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            readback.shutdownNow();
        }
    }

    private boolean isClosed() {
        synchronized (lock) {
            return closed;
        }
    }

    private void registerOnEdt(final Object previewPanel) {
        if (isClosed()) return;
        try {
            final Object component = PreviewFramebufferCapture.invoke(previewPanel, "getJComponent");
            if (!(component instanceof JComponent surface) || !(surface.getLayout() instanceof BorderLayout)) {
                return;
            }
            synchronized (lock) {
                for (Iterator<Entry> iterator = entries.iterator(); iterator.hasNext(); ) {
                    final Entry entry = iterator.next();
                    final JComponent registered = entry.liveView();
                    if (registered == null) iterator.remove();
                    else if (registered == surface) return;
                }
                entries.add(new Entry(new WeakReference<>(previewPanel), new WeakReference<>(surface)));
            }
            installLifecycleObserversOnEdt(surface);
            evaluateFocusChangeOnEdt();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "preview-capture", "Preview surface could not be registered", failure);
        }
    }

    private Optional<Surface> focusOnEdt() {
        if (isClosed()) return Optional.empty();
        final List<Surface> candidates = new ArrayList<>();
        synchronized (lock) {
            for (Iterator<Entry> iterator = entries.iterator(); iterator.hasNext(); ) {
                final Entry entry = iterator.next();
                final Surface surface = entry.liveSurface();
                if (surface == null) iterator.remove();
                else candidates.add(surface);
            }
        }
        for (Surface surface : candidates) {
            if (focusProbe.test(surface.component())) {
                lastFocused = new WeakReference<>(surface.component());
                return Optional.of(surface);
            }
        }
        // No window holds focus: the operator clicked another window or another application. Keep
        // resolving the preview they were using while it stays on screen. Withdrawing it would
        // remove a plugin's strip, re-lay-out the preview and interrupt a running capture.
        final JComponent remembered = lastFocused.get();
        if (remembered == null || !remembered.isDisplayable() || !remembered.isShowing()) {
            return Optional.empty();
        }
        for (Surface surface : candidates) {
            if (surface.component() == remembered) return Optional.of(surface);
        }
        return Optional.empty();
    }

    private void installLifecycleObserversOnEdt(final JComponent surface) {
        final String surfaceId = surfaceIdOf(surface);
        final AtomicReference<WeakReference<Window>> boundWindow = new AtomicReference<>(new WeakReference<>(null));
        final WindowAdapter windowListener = new WindowAdapter() {
            @Override
            public void windowGainedFocus(final WindowEvent event) {
                evaluateFocusChangeOnEdt();
            }

            @Override
            public void windowLostFocus(final WindowEvent event) {
                evaluateFocusChangeOnEdt();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                disposeSurfaceCaptureAsync(surfaceId);
                evaluateFocusChangeOnEdt();
            }

            @Override
            public void windowClosing(final WindowEvent event) {
                disposeSurfaceCaptureAsync(surfaceId);
                evaluateFocusChangeOnEdt();
            }
        };
        final Runnable rebindWindow = () -> {
            final Window current = SwingUtilities.getWindowAncestor(surface);
            final Window previous = boundWindow.get().get();
            if (previous == current) {
                return;
            }
            if (previous != null) {
                previous.removeWindowFocusListener(windowListener);
                previous.removeWindowListener(windowListener);
            }
            boundWindow.set(new WeakReference<>(current));
            if (current != null) {
                current.addWindowFocusListener(windowListener);
                current.addWindowListener(windowListener);
            } else if (!surface.isDisplayable()) {
                disposeSurfaceCaptureAsync(surfaceId);
            }
        };
        rebindWindow.run();
        surface.addHierarchyListener(event -> {
            final long flags = event.getChangeFlags();
            if ((flags & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0L && !surface.isDisplayable()) {
                disposeSurfaceCaptureAsync(surfaceId);
            }
            if ((flags
                            & (HierarchyEvent.DISPLAYABILITY_CHANGED
                                    | HierarchyEvent.SHOWING_CHANGED
                                    | HierarchyEvent.PARENT_CHANGED))
                    != 0L) {
                rebindWindow.run();
                evaluateFocusChangeOnEdt();
            }
        });
    }

    private void evaluateFocusChangeOnEdt() {
        final Optional<Surface> focused = focusOnEdt();
        final String nextId = focused.map(Surface::surfaceId).orElse(null);
        if (Objects.equals(lastNotifiedSurfaceId, nextId)) {
            return;
        }
        lastNotifiedSurfaceId = nextId;
        publishFocusEvent(focused);
    }

    private void publishFocusEvent(final Optional<Surface> focused) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        final PreviewFocusEvent event = focused.isPresent()
                ? PreviewFocusEvent.focused(new RegistryPreviewFrameSource(focused.get()))
                : PreviewFocusEvent.cleared();
        try {
            broker.publishRuntimeRetained(event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private final class RegistryPreviewFrameSource implements PreviewFrameSource {

        private final Surface surface;

        private RegistryPreviewFrameSource(final Surface surface) {
            this.surface = surface;
        }

        @Override
        public String surfaceId() {
            return surface.surfaceId();
        }

        @Override
        public int width() {
            return Math.max(1, surface.component().getWidth());
        }

        @Override
        public int height() {
            return Math.max(1, surface.component().getHeight());
        }

        @Override
        public CompletionStage<PreviewFrame> capture() {
            return capture(PreviewCaptureOptions.defaults());
        }

        @Override
        public CompletionStage<PreviewFrame> capture(final PreviewCaptureOptions options) {
            Objects.requireNonNull(options, "options");
            if (isClosed() || !surface.component().isDisplayable()) {
                final CompletableFuture<PreviewFrame> fenced = new CompletableFuture<>();
                fenced.completeExceptionally(new PreviewFrameSourceClosedException());
                return fenced;
            }
            return RuntimePreviewSurfaceRegistry.this.capture(surface, options);
        }

        @Override
        public CompletionStage<PreviewRawFrame> captureRaw() {
            if (isClosed() || !surface.component().isDisplayable()) {
                final CompletableFuture<PreviewRawFrame> fenced = new CompletableFuture<>();
                fenced.completeExceptionally(new PreviewFrameSourceClosedException());
                return fenced;
            }
            return RuntimePreviewSurfaceRegistry.this.captureRaw(surface);
        }

        @Override
        public Registration attachControls(
                final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
            if (isClosed()) throw new PreviewFrameSourceClosedException();
            return RuntimePreviewSurfaceRegistry.this.attachControls(surface, content, actionIds);
        }

        @Override
        public void updateControls(final PanelView content) {
            if (isClosed()) return;
            RuntimePreviewSurfaceRegistry.this.updateControls(surface, content);
        }

        @Override
        public void close() {
            // Shared registry-scoped handle: lifecycle is owned by the registry itself.
        }
    }

    /** The host focus rule: a displayable, showing preview inside the focused window. */
    private static boolean isFocusedOnHost(final JComponent component) {
        if (!component.isDisplayable() || !component.isShowing()) return false;
        final Window window = SwingUtilities.getWindowAncestor(component);
        return window != null && window.isFocused();
    }

    private void attachOnEdt(
            final Surface surface,
            final PanelView content,
            final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
        final JComponent component = surface.component();
        if (!(component.getLayout() instanceof BorderLayout layout)) return;
        final Strip existing = stripOf(component);
        if (existing != null) {
            existing.replace(content, actionIds);
            return;
        }
        final JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        final Component original = layout.getLayoutComponent(BorderLayout.NORTH);
        if (original != null) wrapper.add(original, BorderLayout.CENTER);
        final Strip strip = new Strip(component, wrapper, original, content, actionIds);
        component.putClientProperty(Strip.MARKER, strip);
        strip.render();
        component.add(wrapper, BorderLayout.NORTH);
        component.revalidate();
        component.repaint();
    }

    private void updateOnEdt(final Surface surface, final PanelView content) {
        final Strip strip = stripOf(surface.component());
        if (strip != null) strip.replace(content, strip.actions);
    }

    private void detachOnEdt(final Surface surface) {
        final JComponent component = surface.component();
        final Strip strip = stripOf(component);
        if (strip == null) return;
        component.putClientProperty(Strip.MARKER, null);
        strip.dispose();
        component.revalidate();
        component.repaint();
    }

    private static Strip stripOf(final JComponent component) {
        return component.getClientProperty(Strip.MARKER) instanceof Strip strip ? strip : null;
    }

    private PreviewFrame readFrame(final Surface surface, final PreviewCaptureOptions options) throws Exception {
        final BufferedImage image = readBufferedImage(surface, options.includeAlpha());
        return new PreviewFrame(image.getWidth(), image.getHeight(), encodePreviewFramePng(image));
    }

    static byte[] encodePreviewFramePng(final BufferedImage image) throws IOException {
        final byte[] fast = FastPngEncoder.encodeLosslessIfSupported(image);
        if (fast != null) {
            return fast;
        }
        final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", encoded)) {
            throw new IllegalStateException("PNG encoder unavailable");
        }
        return encoded.toByteArray();
    }

    private PreviewRawFrame readRawFrame(final Surface surface) throws Exception {
        if (isClosed() || !surface.component().isDisplayable()) {
            disposeCaptureOnReadback(surface.surfaceId());
            throw new PreviewFrameSourceClosedException();
        }
        final CaptureSession session = acquireCaptureOnReadback(surface, true);
        try {
            return session.captureRaw();
        } catch (Throwable failure) {
            disposeCaptureOnReadback(surface.surfaceId());
            FatalErrors.rethrowIfFatal(failure);
            throw failure;
        }
    }

    private BufferedImage readBufferedImage(final Surface surface, final boolean includeAlpha) throws Exception {
        if (isClosed() || !surface.component().isDisplayable()) {
            disposeCaptureOnReadback(surface.surfaceId());
            throw new PreviewFrameSourceClosedException();
        }
        final CaptureSession session = acquireCaptureOnReadback(surface, includeAlpha);
        try {
            return session.capture();
        } catch (Throwable failure) {
            disposeCaptureOnReadback(surface.surfaceId());
            FatalErrors.rethrowIfFatal(failure);
            throw failure;
        }
    }

    private CaptureSession acquireCaptureOnReadback(final Surface surface, final boolean includeAlpha)
            throws Exception {
        final Object wrapper = PreviewFramebufferCapture.resolveViewPanel(surface.panel());
        final Object drawable = PreviewFramebufferCapture.resolveDrawable(wrapper);
        final String surfaceId = surface.surfaceId();
        CaptureSession session = activeCaptures.get(surfaceId);
        if (session != null && (session.drawable() != drawable || session.includesAlpha() != includeAlpha)) {
            activeCaptures.remove(surfaceId);
            closeCaptureQuietly(session);
            session = null;
        }
        if (session == null) {
            session = captureFactory.open(surface.panel(), wrapper, drawable, includeAlpha);
            activeCaptures.put(surfaceId, session);
        }
        return session;
    }

    private void disposeSurfaceCaptureAsync(final String surfaceId) {
        if (isClosed()) {
            return;
        }
        try {
            readback.execute(() -> disposeCaptureOnReadback(surfaceId));
        } catch (RejectedExecutionException ignored) {
            // Registry closed concurrently; close() drains all active captures.
        }
    }

    private void disposeCaptureOnReadback(final String surfaceId) {
        final CaptureSession stale = activeCaptures.remove(surfaceId);
        if (stale != null) {
            closeCaptureQuietly(stale);
        }
    }

    private void disposeAllCapturesOnReadback() {
        if (activeCaptures.isEmpty()) {
            return;
        }
        final List<CaptureSession> sessions = new ArrayList<>(activeCaptures.values());
        activeCaptures.clear();
        for (CaptureSession session : sessions) {
            closeCaptureQuietly(session);
        }
    }

    private static void closeCaptureQuietly(final CaptureSession session) {
        try {
            session.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "preview-capture", "Preview framebuffer reader disposal failed", failure);
        }
    }

    private static String surfaceIdOf(final JComponent component) {
        return "cubism.preview." + Integer.toHexString(System.identityHashCode(component));
    }

    /** Reusable GL framebuffer capture session bound to one preview surface and drawable. */
    interface CaptureSession extends AutoCloseable {
        Object drawable();

        default boolean includesAlpha() {
            return true;
        }

        BufferedImage capture() throws Exception;

        PreviewRawFrame captureRaw() throws Exception;

        @Override
        void close() throws Exception;
    }

    /** Factory creating one {@link CaptureSession} for a preview panel's current drawable. */
    @FunctionalInterface
    interface CaptureSessionFactory {
        CaptureSession open(Object panel, Object wrapper, Object drawable) throws Exception;

        default CaptureSession open(
                final Object panel, final Object wrapper, final Object drawable, final boolean includeAlpha)
                throws Exception {
            return open(panel, wrapper, drawable);
        }
    }

    /**
     * One live preview surface: the host panel the readback drives and the component it renders in.
     *
     * @param surfaceId the stable identity reported to a plugin, never {@code null}
     * @param panel the host preview panel the framebuffer readback needs, never {@code null}
     * @param component the host preview component the strip is rendered into, never {@code null}
     */
    public record Surface(String surfaceId, Object panel, JComponent component) {

        /**
         * Creates a new {@code Surface} instance.
         *
         * @param surfaceId the surface id
         * @param panel the panel
         * @param component the component
         */
        public Surface {
            Objects.requireNonNull(surfaceId, "surfaceId");
            Objects.requireNonNull(panel, "panel");
            Objects.requireNonNull(component, "component");
        }
    }

    /** One registered host preview, held weakly so a rebuilt preview stays collectable. */
    private record Entry(WeakReference<Object> panel, WeakReference<JComponent> view) {

        private JComponent liveView() {
            return view.get();
        }

        private Surface liveSurface() {
            final Object host = panel.get();
            final JComponent component = view.get();
            if (host == null || component == null) return null;
            return new Surface(surfaceIdOf(component), host, component);
        }
    }

    /** One plugin-owned control strip: the wrapper this registry installed and the content it shows. */
    private static final class Strip {

        private static final String MARKER = "turboism.preview.controls";

        private final JComponent surface;
        private final JPanel wrapper;
        private final Component original;
        private final String surfaceId;
        private JComponent rendered;
        private PanelView content;
        private BiConsumer<String, Optional<UiActionEvent>> actions;

        private Strip(
                final JComponent surface,
                final JPanel wrapper,
                final Component original,
                final PanelView content,
                final BiConsumer<String, Optional<UiActionEvent>> actions) {
            this.surface = surface;
            this.wrapper = wrapper;
            this.original = original;
            this.surfaceId = "cubism.preview." + Integer.toHexString(System.identityHashCode(surface));
            this.content = content;
            this.actions = actions;
        }

        private void replace(final PanelView next, final BiConsumer<String, Optional<UiActionEvent>> nextActions) {
            content = next;
            actions = nextActions;
            render();
            wrapper.revalidate();
            wrapper.repaint();
        }

        private void render() {
            final JComponent previous = rendered;
            if (previous != null) wrapper.remove(previous);
            rendered = SwingPanelViewRenderer.render(content, this::dispatch);
            wrapper.add(rendered, BorderLayout.NORTH);
        }

        private void dispatch(final String actionId, final Optional<UiActionEvent> event) {
            final BiConsumer<String, Optional<UiActionEvent>> sink = actions;
            if (sink == null) return;
            try {
                sink.accept(actionId, event);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(surfaceId, "Preview control action failed", failure);
            }
        }

        private void dispose() {
            wrapper.removeAll();
            surface.remove(wrapper);
            if (original != null) surface.add(original, BorderLayout.NORTH);
            rendered = null;
            content = null;
            actions = null;
        }
    }
}
