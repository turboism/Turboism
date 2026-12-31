package dev.turboism.adapter.cubism.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.preview.PreviewFrameSourceClosedException;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * The preview frame capability is generic: it resolves the focused preview, reads the framebuffer on
 * its own thread and renders a plugin-owned strip without ever handing the host panel to the plugin.
 */
class RuntimePreviewFrameServiceTest {

    private static final String CAPABILITY = "cubism.preview.capture";

    @Test
    void noRegisteredPreviewResolvesNothing() {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());

            assertTrue(service.focused().isEmpty());
            assertTrue(service.isAvailable());
        }
    }

    @Test
    void focusedPreviewResolvesOneSourceThatIsReusedUntilThePreviewChanges() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<JPanel> focused =
                new java.util.concurrent.atomic.AtomicReference<>();
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> component == focused.get())) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            final JPanel surface = surface();
            focused.set(surface);
            registry.register(new Panel(surface));
            flushEdt();

            final PreviewFrameSource first = service.focused().orElseThrow();
            assertEquals(first.surfaceId(), service.focused().orElseThrow().surfaceId(), "same preview, same id");
            assertSame(first, service.focused().orElseThrow(), "the resolved source is cached per surface");

            final JPanel reopened = surface();
            focused.set(reopened);
            registry.register(new Panel(reopened));
            flushEdt();
            final PreviewFrameSource second = service.focused().orElseThrow();
            assertNotEquals(first.surfaceId(), second.surfaceId(), "a rebuilt preview is a new surface");
        }
    }

    @Test
    void aPreviewKeepsResolvingWhenItsWindowLosesFocusWhileItStaysOnScreen() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<JPanel> focused =
                new java.util.concurrent.atomic.AtomicReference<>();
        final AtomicBoolean onScreen = new AtomicBoolean(true);
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> component == focused.get())) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            final JPanel surface = onScreenSurface(onScreen);
            focused.set(surface);
            registry.register(new Panel(surface));
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();
            final Registration strip = source.attachControls(PanelView.text("Record"), (actionId, event) -> {});
            assertNotNull(north(surface), "the strip is attached while the preview has focus");

            focused.set(null); // the operator clicked another window or another application

            assertSame(source, service.focused().orElseThrow(), "a focus change keeps the preview the strip is on");
            assertNotNull(north(surface), "the strip is not withdrawn by a focus change");

            onScreen.set(false); // the Physics Settings window closed

            assertTrue(service.focused().isEmpty(), "a preview that left the screen stops resolving");
            strip.close();
        }
    }

    @Test
    void resolvingASourceRequiresTheViewportReadPermission() {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final PermissionChecker denyAll = (permissionId, operation) -> {
                throw new CubismPermissionException(permissionId + " not granted for " + operation);
            };
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, denyAll, new DisposableScope());

            assertThrows(CubismPermissionException.class, service::focused);
        }
    }

    @Test
    void captureNeverReadsTheFramebufferOnTheCallingThread() throws Exception {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            final Panel panel = new Panel(liveSurface());
            registry.register(panel);
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();

            final CompletableFuture<dev.turboism.sdk.cubism.preview.PreviewFrame> stage =
                    source.capture().toCompletableFuture();
            final ExecutionException failure =
                    assertThrows(ExecutionException.class, () -> stage.get(30, TimeUnit.SECONDS));

            assertNotNull(failure.getCause(), "the readback failure reaches the stage, not the caller");
            assertEquals(
                    "turboism-preview-readback",
                    panel.readbackThread,
                    "the framebuffer is read on the registry's own thread");
            assertNotEquals(Thread.currentThread().getName(), panel.readbackThread);
        }
    }

    @Test
    void aClosedSourceFailsTheStageWithTheTypedStaleFailure() throws Exception {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true);
                var scope = new DisposableScope()) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scope);
            registry.register(new Panel(surface()));
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();

            source.close();

            final CompletableFuture<dev.turboism.sdk.cubism.preview.PreviewFrame> stage =
                    source.capture().toCompletableFuture();
            final ExecutionException failure =
                    assertThrows(ExecutionException.class, () -> stage.get(30, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof PreviewFrameSourceClosedException);
            assertThrows(
                    PreviewFrameSourceClosedException.class,
                    () -> source.attachControls(PanelView.text("x"), (actionId, event) -> {}));
        }
    }

    @Test
    void closingThePluginScopeFencesTheResolvedSource() throws Exception {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final DisposableScope scope = new DisposableScope();
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scope);
            registry.register(new Panel(surface()));
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();

            scope.close();

            final CompletableFuture<dev.turboism.sdk.cubism.preview.PreviewFrame> stage =
                    source.capture().toCompletableFuture();
            final ExecutionException failure =
                    assertThrows(ExecutionException.class, () -> stage.get(30, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof PreviewFrameSourceClosedException);
            assertTrue(service.focused().isEmpty(), "a fenced scope resolves nothing");
        }
    }

    @Test
    void theControlStripReplacesTheHostChromeAndIsRestoredWhenItIsWithdrawn() throws Exception {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            final JPanel surface = surface();
            final JLabel nativeControls = new JLabel("Native preview controls");
            surface.removeAll();
            surface.add(nativeControls, BorderLayout.NORTH);
            registry.register(new Panel(surface));
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();

            final List<String> actions = new ArrayList<>();
            final Registration strip = source.attachControls(
                    PanelView.row(PanelView.button("record", "Record", "record"), PanelView.text("Recording 3")),
                    (actionId, event) -> actions.add(actionId));

            final JPanel wrapper = (JPanel) north(surface);
            assertNotNull(wrapper);
            assertTrue(wrapper.getComponentCount() > 0, "the plugin strip is rendered into the preview");
            assertEquals(
                    nativeControls, center(wrapper), "the host's own preview chrome stays reachable below the strip");

            strip.close();
            flushEdt();

            assertSame(nativeControls, north(surface), "withdrawing the strip restores the host chrome in place");
        }
    }

    @Test
    void focusSubscriptionEmitsInitialStateAndSubsequentTransitionsUntilClosed() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<JPanel> focused =
                new java.util.concurrent.atomic.AtomicReference<>();
        final AtomicBoolean onScreen = new AtomicBoolean(true);
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> component == focused.get())) {
            final DisposableScope scope = new DisposableScope();
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scope);
            final List<PreviewFocusEvent> events = new ArrayList<>();

            final Registration registration = service.subscribeFocusChanges(events::add);
            assertEquals(1, events.size(), "initial cleared state is delivered immediately");
            assertEquals(PreviewFocusEvent.Kind.CLEARED, events.get(0).kind());

            final JPanel firstSurface = onScreenSurface(onScreen);
            focused.set(firstSurface);
            registry.register(new Panel(firstSurface));
            flushEdt();

            assertEquals(2, events.size(), "registering a focused preview emits FOCUSED");
            assertEquals(PreviewFocusEvent.Kind.FOCUSED, events.get(1).kind());
            final PreviewFrameSource firstSource = events.get(1).source().orElseThrow();

            // Duplicate notification for the same focused source must be suppressed.
            registry.notifyFocusStateChanged();
            assertEquals(2, events.size(), "unchanged focused source does not emit duplicate event");

            focused.set(null);
            onScreen.set(false);
            registry.notifyFocusStateChanged();
            assertEquals(3, events.size(), "hiding the preview emits CLEARED");
            assertEquals(PreviewFocusEvent.Kind.CLEARED, events.get(2).kind());
            assertTrue(events.get(2).source().isEmpty());

            registration.close();
            onScreen.set(true);
            final JPanel secondSurface = onScreenSurface(onScreen);
            focused.set(secondSurface);
            registry.register(new Panel(secondSurface));
            flushEdt();
            assertEquals(3, events.size(), "closed subscription receives no further focus events");
            assertNotNull(firstSource.surfaceId());
        }
    }

    @Test
    void focusSubscriptionRequiresViewportReadPermission() {
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true)) {
            final PermissionChecker denyAll = (permissionId, operation) -> {
                throw new CubismPermissionException(permissionId + " not granted for " + operation);
            };
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, denyAll, new DisposableScope());

            assertThrows(CubismPermissionException.class, () -> service.subscribeFocusChanges(event -> {}));
        }
    }

    @Test
    void theServiceIsNotAvailableWithoutTheDeclaredCapability() {
        final PluginDescriptor without = descriptor(List.of());
        final PluginDescriptor with = descriptor(List.of(CAPABILITY));

        assertFalse(RuntimePreviewFrameService.declaredBy(without));
        assertTrue(RuntimePreviewFrameService.declaredBy(with));
        assertEquals(
                PermissionIds.TURBOISM_UI_VIEWPORT_READ,
                RuntimePreviewFrameService.PERMISSION,
                "the capability is gated on the viewport-read permission");
        assertFalse(PreviewFrameService.unavailable().isAvailable());
    }

    private static PluginDescriptor descriptor(final List<String> capabilities) {
        return (PluginDescriptor) Proxy.newProxyInstance(
                PluginDescriptor.class.getClassLoader(),
                new Class<?>[] {PluginDescriptor.class},
                (proxy, method, arguments) -> "capabilities".equals(method.getName()) ? capabilities : null);
    }

    private static JPanel surface() {
        final JPanel surface = new JPanel(new BorderLayout());
        surface.setSize(640, 480);
        return surface;
    }

    /**
     * A surface that reports itself displayable without a window peer, modelling the live host
     * preview the readback path is allowed to read.
     */
    private static JPanel liveSurface() {
        final JPanel surface = new JPanel(new BorderLayout()) {
            @Override
            public boolean isDisplayable() {
                return true;
            }
        };
        surface.setSize(640, 480);
        return surface;
    }

    /**
     * A surface that reports itself displayable and showing without a window peer, so the focus rule
     * and the on-screen rule are exercisable headlessly.
     *
     * @param showing whether the surface is currently on screen
     */
    private static JPanel onScreenSurface(final AtomicBoolean showing) {
        final JPanel surface = new JPanel(new BorderLayout()) {
            @Override
            public boolean isDisplayable() {
                return true;
            }

            @Override
            public boolean isShowing() {
                return showing.get();
            }
        };
        surface.setSize(640, 480);
        return surface;
    }

    private static Component north(final JPanel panel) {
        return ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.NORTH);
    }

    private static Component center(final JPanel panel) {
        return ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    }

    private static JButton button(final Component component, final String label) {
        if (component instanceof JButton candidate && label.equals(candidate.getText())) return candidate;
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                final JButton found = buttonOrNull(child, label);
                if (found != null) return found;
            }
        }
        throw new AssertionError("missing button " + label);
    }

    private static JButton buttonOrNull(final Component component, final String label) {
        if (component instanceof JButton candidate && label.equals(candidate.getText())) return candidate;
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                final JButton found = buttonOrNull(child, label);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    void previewFocusEventsBridgeToEventBusWithRetainedReplayAndListenerCompatibility() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final java.util.concurrent.atomic.AtomicReference<JPanel> focused =
                new java.util.concurrent.atomic.AtomicReference<>();
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> component == focused.get())) {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            registry.attachEventBroker(broker);

            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("preview-bus-observer");
            final List<PreviewFocusEvent> busEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch focusedBusLatch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(observer.key(), PreviewFocusEvent.class, event -> {
                busEvents.add(event);
                if (event.kind() == PreviewFocusEvent.Kind.FOCUSED) {
                    focusedBusLatch.countDown();
                }
            });
            observer.activate();

            final RuntimePreviewFrameService legacyService =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            final List<PreviewFocusEvent> legacyEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch focusedLegacyLatch = new java.util.concurrent.CountDownLatch(1);
            final Registration legacyReg = legacyService.subscribeFocusChanges(event -> {
                legacyEvents.add(event);
                if (event.kind() == PreviewFocusEvent.Kind.FOCUSED) {
                    focusedLegacyLatch.countDown();
                }
            });

            final JPanel surface = surface();
            focused.set(surface);
            registry.register(new Panel(surface));
            flushEdt();

            assertTrue(focusedBusLatch.await(1, TimeUnit.SECONDS));
            assertTrue(focusedLegacyLatch.await(1, TimeUnit.SECONDS));
            assertEquals(
                    1,
                    busEvents.stream()
                            .filter(e -> e.kind() == PreviewFocusEvent.Kind.FOCUSED)
                            .count());
            assertEquals(
                    1,
                    legacyEvents.stream()
                            .filter(e -> e.kind() == PreviewFocusEvent.Kind.FOCUSED)
                            .count());

            final dev.turboism.core.event.RuntimeEventBroker.Owner lateOwner = broker.admit("preview-bus-late");
            final java.util.concurrent.CountDownLatch lateLatch = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicReference<PreviewFocusEvent> lateEvent =
                    new java.util.concurrent.atomic.AtomicReference<>();
            broker.subscribe(lateOwner.key(), PreviewFocusEvent.class, event -> {
                lateEvent.set(event);
                lateLatch.countDown();
            });
            lateOwner.activate();

            assertTrue(lateLatch.await(1, TimeUnit.SECONDS));
            assertEquals(PreviewFocusEvent.Kind.FOCUSED, lateEvent.get().kind());
            assertTrue(lateEvent.get().source().isPresent());

            legacyReg.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void focusSubscriptionIsolatesPluginOwnersAttributesFailuresAndMigratesAcrossBrokers() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final List<dev.turboism.core.event.RuntimeEventBroker.SubscriberFailure> failures =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, failures::add);
        final dev.turboism.core.event.RuntimeEventBroker.Owner ownerA = broker.admit("preview-plugin-a");
        final dev.turboism.core.event.RuntimeEventBroker.Owner ownerB = broker.admit("preview-plugin-b");
        ownerA.activate();
        ownerB.activate();

        final AtomicReference<JPanel> focused = new AtomicReference<>();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        try (var registry = new RuntimePreviewSurfaceRegistry(component -> component == focused.get())) {
            final RuntimePreviewFrameService serviceA =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scopeA, ownerA.key());
            final RuntimePreviewFrameService serviceB =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scopeB, ownerB.key());

            final AtomicInteger pluginAFocusedCalls = new AtomicInteger();
            final List<PreviewFocusEvent> pluginBEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            final CountDownLatch pluginBFirstFocused = new CountDownLatch(1);
            final CountDownLatch pluginBSecondFocused = new CountDownLatch(1);

            // Subscribe BEFORE attachEventBroker to verify broker migration preserves exact owner keys + operationId.
            serviceA.subscribeFocusChanges(event -> {
                if (event.kind() == PreviewFocusEvent.Kind.FOCUSED) {
                    pluginAFocusedCalls.incrementAndGet();
                    throw new RuntimeException("plugin-a focus listener failure");
                }
            });
            serviceB.subscribeFocusChanges(event -> {
                pluginBEvents.add(event);
                if (event.kind() == PreviewFocusEvent.Kind.FOCUSED) {
                    final long focusedCount = pluginBEvents.stream()
                            .filter(e -> e.kind() == PreviewFocusEvent.Kind.FOCUSED)
                            .count();
                    if (focusedCount == 1) {
                        pluginBFirstFocused.countDown();
                    } else if (focusedCount == 2) {
                        pluginBSecondFocused.countDown();
                    }
                }
            });

            registry.attachEventBroker(broker);

            final JPanel surface1 = surface();
            focused.set(surface1);
            registry.register(new Panel(surface1));
            flushEdt();

            assertTrue(
                    pluginBFirstFocused.await(2, TimeUnit.SECONDS),
                    "plugin B must receive FOCUSED event even when plugin A throws");
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(1, pluginAFocusedCalls.get());
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> ownerA.key().equals(f.owner())
                                    && RuntimePreviewSurfaceRegistry.FOCUS_OPERATION_ID.equals(f.operationId())),
                    "focus failure must be attributed to ownerA with exact operationId");

            // Closing scopeA and retiring ownerA stops delivery to plugin A while plugin B keeps receiving events.
            scopeA.close();
            ownerA.beginClosing();
            final JPanel surface2 = surface();
            focused.set(surface2);
            registry.register(new Panel(surface2));
            flushEdt();

            assertTrue(pluginBSecondFocused.await(2, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(1, pluginAFocusedCalls.get(), "retired/closed plugin A must not receive further focus events");
        } finally {
            scopeA.close();
            scopeB.close();
            scheduler.shutdown();
        }
    }

    @Test
    void continuousCapturesReuseSingleReaderAndDisposeOnDrawableSwitchDisplayabilityLossAndClose() throws Exception {
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger disposes = new AtomicInteger();
        final AtomicInteger rawReads = new AtomicInteger();
        final AtomicReference<CountDownLatch> disposeLatch = new AtomicReference<>(new CountDownLatch(1));

        final RuntimePreviewSurfaceRegistry.CaptureSessionFactory factory =
                (panel, wrapper, drawable) -> new RuntimePreviewSurfaceRegistry.CaptureSession() {
                    private final AtomicBoolean closed = new AtomicBoolean();

                    {
                        opens.incrementAndGet();
                    }

                    @Override
                    public Object drawable() {
                        return drawable;
                    }

                    @Override
                    public BufferedImage capture() {
                        return new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
                    }

                    @Override
                    public PreviewRawFrame captureRaw() {
                        rawReads.incrementAndGet();
                        return new PreviewRawFrame(2, 2, PreviewRawFrame.PixelFormat.RGB, new byte[2 * 2 * 3]);
                    }

                    @Override
                    public void close() {
                        if (closed.compareAndSet(false, true)) {
                            disposes.incrementAndGet();
                            disposeLatch.get().countDown();
                        }
                    }
                };

        final AtomicBoolean displayable = new AtomicBoolean(true);
        final JPanel surface = new JPanel(new BorderLayout()) {
            @Override
            public boolean isDisplayable() {
                return displayable.get();
            }
        };
        surface.setSize(320, 240);
        final MutableDrawablePanel panel = new MutableDrawablePanel(surface, new Object());

        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true, factory)) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), new DisposableScope());
            registry.register(panel);
            flushEdt();
            final PreviewFrameSource source = service.focused().orElseThrow();

            // 1. Multiple consecutive raw captures reuse the exact same reader (1 open, 0 disposes).
            for (int i = 0; i < 4; i++) {
                final PreviewRawFrame frame =
                        source.captureRaw().toCompletableFuture().get(10, TimeUnit.SECONDS);
                assertEquals(2, frame.width());
                assertEquals(2, frame.height());
            }
            assertEquals(1, opens.get(), "consecutive frames on same surface must reuse one reader");
            assertEquals(0, disposes.get(), "reader must stay open across consecutive frames");
            assertEquals(4, rawReads.get());

            // 2. Switching the underlying GLAutoDrawable immediately disposes the old reader and opens a new one.
            panel.setDrawable(new Object());
            final PreviewRawFrame afterSwitch =
                    source.captureRaw().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(2, afterSwitch.width());
            assertEquals(2, opens.get(), "new GLAutoDrawable must open a new reader");
            assertEquals(1, disposes.get(), "switching GLAutoDrawable must immediately dispose the old reader");

            // 3. Swing HierarchyEvent (DISPLAYABILITY_CHANGED -> false) triggers event-driven disposal.
            final CountDownLatch hierarchyDispose = new CountDownLatch(1);
            disposeLatch.set(hierarchyDispose);
            displayable.set(false);
            SwingUtilities.invokeAndWait(() -> {
                final HierarchyEvent event = new HierarchyEvent(
                        surface,
                        HierarchyEvent.HIERARCHY_CHANGED,
                        surface,
                        null,
                        HierarchyEvent.DISPLAYABILITY_CHANGED);
                for (HierarchyListener listener : surface.getHierarchyListeners()) {
                    listener.hierarchyChanged(event);
                }
            });
            assertTrue(
                    hierarchyDispose.await(5, TimeUnit.SECONDS),
                    "non-displayable HierarchyEvent must dispose cached reader immediately");
            assertEquals(2, disposes.get());

            final ExecutionException closedFailure = assertThrows(
                    ExecutionException.class,
                    () -> source.captureRaw().toCompletableFuture().get(5, TimeUnit.SECONDS));
            assertTrue(closedFailure.getCause() instanceof PreviewFrameSourceClosedException);

            // 4. Re-enabling displayability and closing registry disposes active reader on registry.close().
            displayable.set(true);
            source.captureRaw().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(3, opens.get());
            assertEquals(2, disposes.get());
        }
        assertEquals(3, disposes.get(), "registry.close() must dispose every active reader");
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    /** Host preview panel stub whose GLAutoDrawable reference can be swapped deterministically. */
    static final class MutableDrawablePanel {
        private final JPanel surface;
        private volatile Object drawable;

        private MutableDrawablePanel(final JPanel surface, final Object drawable) {
            this.surface = surface;
            this.drawable = drawable;
        }

        void setDrawable(final Object next) {
            this.drawable = next;
        }

        public JPanel getJComponent() {
            return surface;
        }

        public Object getViewPanel() {
            final Object current = drawable;
            return new Object() {
                public Object getRaw_glJPanel() {
                    return current;
                }
            };
        }
    }

    /** A host preview panel: the registry only ever asks it for its component and its GL view. */
    static final class Panel {

        private final JPanel surface;
        private volatile String readbackThread;

        private Panel(final JPanel surface) {
            this.surface = surface;
        }

        public JPanel getJComponent() {
            return surface;
        }

        public View getViewPanel() {
            readbackThread = Thread.currentThread().getName();
            return new View();
        }
    }

    @Test
    void encodePreviewFramePngUsesFastPathAndFallsBackForUnsupportedTypes() throws Exception {
        final BufferedImage argb = new BufferedImage(8, 6, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 8; x++) {
                argb.setRGB(x, y, ((0x30 * (y + 1)) << 24) | (x * 25 << 16) | (y * 35 << 8) | 0xA5);
            }
        }
        final byte[] previewBytes = RuntimePreviewSurfaceRegistry.encodePreviewFramePng(argb);
        final byte[] fastBytes =
                dev.turboism.adapter.cubism.optimization.FastPngEncoder.encodeLosslessIfSupported(argb);
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                fastBytes, previewBytes, "supported preview frames should encode via FastPngEncoder");

        // Unsupported image type (TYPE_BYTE_GRAY) must fall back to ImageIO without losing pixels.
        final BufferedImage gray = new BufferedImage(6, 5, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 6; x++) {
                final int v = (x * 30 + y * 20) & 0xFF;
                gray.setRGB(x, y, (0xFF << 24) | (v << 16) | (v << 8) | v);
            }
        }
        final byte[] fallbackBytes = RuntimePreviewSurfaceRegistry.encodePreviewFramePng(gray);
        final BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(fallbackBytes));
        assertNotNull(decoded);
        assertEquals(6, decoded.getWidth());
        assertEquals(5, decoded.getHeight());
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 6; x++) {
                assertEquals(gray.getRGB(x, y), decoded.getRGB(x, y));
            }
        }
    }

    /** The JOGL view wrapper; the registry stops at class resolution, which has no GL profile. */
    static final class View {
        public Object getRaw_glJPanel() {
            return new Object();
        }
    }
}
