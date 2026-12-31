package dev.turboism.adapter.cubism.preview;

import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.plugin.Registration;
import java.awt.BorderLayout;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JComponent;
import javax.swing.JPanel;

/** Test-only bridge for exercising {@link RuntimePreviewSurfaceRegistry} deterministically across packages. */
public final class PreviewSurfaceRegistryTestSupport {

    private PreviewSurfaceRegistryTestSupport() {}

    /**
     * Creates a preview surface registry using the supplied focus predicate.
     *
     * @param focusProbe predicate deciding whether a registered preview component has focus
     * @return new preview surface registry instance
     */
    public static RuntimePreviewSurfaceRegistry withFocusProbe(final Predicate<JComponent> focusProbe) {
        return new RuntimePreviewSurfaceRegistry(focusProbe);
    }

    /**
     * Registers a broker-backed focus event listener on {@code registry}.
     *
     * @param registry preview surface registry
     * @param listener focus event consumer
     * @return registration closing the subscription
     */
    public static Registration subscribeFocusEvents(
            final RuntimePreviewSurfaceRegistry registry, final Consumer<PreviewFocusEvent> listener) {
        return registry.subscribeFocusEvents(listener);
    }

    /**
     * Re-evaluates focus state synchronously on the EDT for deterministic testing.
     *
     * @param registry preview surface registry
     */
    public static void notifyFocusStateChanged(final RuntimePreviewSurfaceRegistry registry) {
        registry.notifyFocusStateChanged();
    }

    /**
     * Creates a sized {@link JPanel} suitable for preview surface registration tests.
     *
     * @return new 640x480 JPanel
     */
    public static JPanel newSurface() {
        final JPanel panel = new JPanel(new BorderLayout());
        panel.setSize(640, 480);
        return panel;
    }

    /**
     * Wraps {@code surface} in a public host-panel stub compatible with {@link RuntimePreviewSurfaceRegistry#register}.
     *
     * @param surface backing Swing panel
     * @return host preview panel stub
     */
    public static Object stubPanel(final JPanel surface) {
        return new StubPreviewPanel(surface);
    }

    /** Public host preview panel stub for cross-package tests. */
    public static final class StubPreviewPanel {
        private final JPanel surface;

        private StubPreviewPanel(final JPanel surface) {
            this.surface = surface;
        }

        public JPanel getJComponent() {
            return surface;
        }

        public StubPreviewView getViewPanel() {
            return new StubPreviewView();
        }
    }

    /** Public JOGL view wrapper stub for cross-package tests. */
    public static final class StubPreviewView {
        public Object getRaw_glJPanel() {
            return new Object();
        }
    }

    /**
     * Opens a real {@link PreviewFramebufferCapture} session for cross-package tests.
     *
     * @param panel host preview panel stub
     * @return closeable capture handle
     * @throws Exception if binding or reader construction fails
     */
    public static CaptureHandle openCapture(final Object panel) throws Exception {
        final PreviewFramebufferCapture capture = PreviewFramebufferCapture.open(panel);
        return new CaptureHandle(capture);
    }

    /** @return cold-init count of {@link PreviewFramebufferCapture} JOGL bindings */
    public static long framebufferCaptureBindingInitCount() {
        return PreviewFramebufferCapture.bindingInitCount();
    }

    /** Test-only wrapper around package-private {@link PreviewFramebufferCapture}. */
    public static final class CaptureHandle implements AutoCloseable {
        private final PreviewFramebufferCapture delegate;

        private CaptureHandle(final PreviewFramebufferCapture delegate) {
            this.delegate = delegate;
        }

        public java.awt.image.BufferedImage capture() throws Exception {
            return delegate.capture();
        }

        public dev.turboism.sdk.cubism.preview.PreviewRawFrame captureRaw() throws Exception {
            return delegate.captureRaw();
        }

        @Override
        public void close() throws Exception {
            delegate.close();
        }
    }
}
