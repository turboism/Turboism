package dev.turboism.sdk.ui.window;

import java.awt.Dialog;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.net.URL;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.ImageIcon;
import javax.swing.JDialog;
import javax.swing.JFrame;

/**
 * Preview factory for plugin-owned JDK Swing windows.
 *
 * <p>This type is an exception to the SDK UI contract: unlike the semantic
 * host UI request types in {@code dev.turboism.sdk.ui} (for example
 * {@code DialogRequest} or {@code PanelView}) and unlike
 * {@code UiHostCapabilityService}, which must not expose Swing, AWT, Cubism
 * host widgets, native handles, or raw host objects, this factory is a
 * <em>plugin-owned</em> convenience: a plugin builds its own Swing window in
 * the host JVM anyway, and this factory only constructs plain JDK
 * {@link JDialog}/{@link JFrame} instances and applies the Turboism window
 * icon. It is <em>not</em> part of the {@code UiHostCapabilityService} host
 * contract, it does not expose any Cubism host type, and it does not render
 * host dialogs.
 *
 * <p>All methods are headless-safe in the fail-closed sense: factory methods
 * refuse to construct AWT windows when
 * {@link GraphicsEnvironment#isHeadless()} is {@code true} and return
 * {@code null} instead, and {@link #style(Window)} is a no-op for a
 * {@code null} window. The window icon is loaded from the SDK classpath and
 * cached lazily; a missing or corrupted resource degrades gracefully to
 * {@code null} without throwing.
 */
public final class TurboismWindowFactory {

    private static final String WINDOW_ICON_RESOURCE = "dev/turboism/sdk/ui/window/turboism-window-icon.png";

    private static volatile boolean windowIconResolved;
    private static volatile Image windowIcon;
    private static volatile Image windowIconOverride;

    private TurboismWindowFactory() {}

    /**
     * Installs a process-wide window icon override returned by
     * {@link #windowIcon()} and applied by {@link #style(Window)} instead of
     * the bundled default icon.
     *
     * <p>This seam exists for the host branding layer (the core plugin),
     * which owns the icon assets and the icon-mode setting: it installs the
     * image matching the main-toolbar button so every plugin-owned window
     * follows the same product icon. Passing {@code null} removes the
     * override and restores the bundled default.</p>
     *
     * @param icon the override image, or {@code null} to restore the default
     */
    public static void installWindowIcon(final Image icon) {
        windowIconOverride = icon;
    }

    /**
     * Returns the Turboism window icon loaded from the SDK classpath, or
     * {@code null} when the resource is missing or cannot be decoded.
     *
     * <p>The icon is loaded once and cached; a failed load is also cached so
     * repeated calls do not rescan the classpath. An icon installed through
     * {@link #installWindowIcon(Image)} takes precedence over the bundled
     * default.</p>
     *
     * @return the window icon image, or {@code null} when unavailable
     */
    public static Image windowIcon() {
        final Image override = windowIconOverride;
        if (override != null) {
            return override;
        }
        if (!windowIconResolved) {
            windowIcon = loadWindowIcon();
            windowIconResolved = true;
        }
        return windowIcon;
    }

    private static final String CUBISM_EDITOR_TITLE_MARKER = "Live2D Cubism Editor";

    /**
     * Resolves the best showing owner window for plugin modal dialogs and prompts,
     * preferring the showing Cubism Editor frame, then the active showing window's
     * root showing owner, then any showing frame or showing window.
     *
     * <p>Headless-safe: returns {@code null} when
     * {@link GraphicsEnvironment#isHeadless()} is {@code true}.</p>
     *
     * @return the resolved showing owner window, or {@code null} when headless or no showing window exists
     */
    public static Window editorOwner() {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        return selectEditorOwner(
                Frame.getFrames(),
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(),
                Window.getWindows(),
                Window::isShowing,
                Window::isActive,
                window -> window instanceof Frame,
                window -> window instanceof Frame frame ? frame.getTitle() : null,
                Window::getOwner);
    }

    /**
     * Package-private headless-safe selection seam used by {@link #editorOwner()} and unit tests.
     */
    static <W> W selectEditorOwner(
            final W[] frames,
            final W activeWindow,
            final W[] windows,
            final Predicate<W> isShowing,
            final Predicate<W> isActive,
            final Predicate<W> isFrame,
            final Function<W, String> titleOf,
            final Function<W, W> ownerOf) {
        if (frames != null) {
            for (W frame : frames) {
                if (frame != null && isShowing.test(frame)) {
                    final String title = titleOf.apply(frame);
                    if (title != null && title.contains(CUBISM_EDITOR_TITLE_MARKER)) {
                        return frame;
                    }
                }
            }
        }
        if (activeWindow != null && isShowing.test(activeWindow)) {
            return rootShowingOwner(activeWindow, isShowing, ownerOf);
        }
        if (windows != null) {
            for (W window : windows) {
                if (window != null && isShowing.test(window) && isActive.test(window)) {
                    return rootShowingOwner(window, isShowing, ownerOf);
                }
            }
            for (W window : windows) {
                if (window != null && isFrame.test(window) && isShowing.test(window)) {
                    return window;
                }
            }
            for (int index = windows.length - 1; index >= 0; index--) {
                final W window = windows[index];
                if (window != null && isShowing.test(window)) {
                    return window;
                }
            }
        }
        return null;
    }

    private static <W> W rootShowingOwner(final W window, final Predicate<W> isShowing, final Function<W, W> ownerOf) {
        W current = window;
        W parent = ownerOf.apply(current);
        while (parent != null && parent != current && isShowing.test(parent)) {
            current = parent;
            parent = ownerOf.apply(current);
        }
        return current;
    }

    /**
     * Creates a plugin-owned modeless or modal {@link JDialog} with the
     * Turboism window icon applied.
     *
     * <p>When {@code modal} is {@code true} and {@code owner} is {@code null},
     * the owner is resolved automatically through {@link #editorOwner()} so
     * modal dialogs remain parented to the Cubism Editor window. For modeless
     * dialogs with a {@code null} owner, an ownerless top-level dialog is
     * constructed.</p>
     *
     * @param owner the dialog owner, or {@code null} (auto-resolved for modal dialogs)
     * @param title the dialog title
     * @param modal whether the dialog blocks its owner
     * @return the constructed dialog, or {@code null} in a headless JVM
     */
    public static JDialog dialog(final Window owner, final String title, final boolean modal) {
        return dialog(owner, title, modal, false);
    }

    /**
     * Creates a plugin-owned modeless or modal {@link JDialog} with optional application-modal
     * exclusion so tool windows remain interactive alongside application-modal host dialogs.
     *
     * @param owner the dialog owner, or {@code null} (auto-resolved for modal dialogs)
     * @param title the dialog title
     * @param modal whether the dialog blocks its owner
     * @param applicationExclude {@code true} to apply {@link Dialog.ModalExclusionType#APPLICATION_EXCLUDE}
     * @return the constructed dialog, or {@code null} in a headless JVM
     */
    public static JDialog dialog(
            final Window owner, final String title, final boolean modal, final boolean applicationExclude) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        final Window resolvedOwner = (owner == null && modal) ? editorOwner() : owner;
        final JDialog dialog;
        if (resolvedOwner instanceof Frame) {
            dialog = new JDialog((Frame) resolvedOwner, title, modal);
        } else if (resolvedOwner instanceof Dialog) {
            dialog = new JDialog((Dialog) resolvedOwner, title, modal);
        } else if (resolvedOwner != null) {
            dialog = new JDialog(
                    resolvedOwner, title, modal ? Dialog.ModalityType.APPLICATION_MODAL : Dialog.ModalityType.MODELESS);
        } else {
            dialog = new JDialog((Frame) null, title, modal);
        }
        style(dialog);
        applyModalExclusion(dialog, applicationExclude);
        return dialog;
    }

    /**
     * Creates a plugin-owned {@link JFrame} with the Turboism window icon
     * applied.
     *
     * @param title the frame title
     * @return the constructed frame, or {@code null} in a headless JVM
     */
    public static JFrame frame(final String title) {
        return frame(title, false);
    }

    /**
     * Creates a plugin-owned {@link JFrame} with optional application-modal exclusion so tool
     * windows remain interactive alongside application-modal host dialogs.
     *
     * @param title the frame title
     * @param applicationExclude {@code true} to apply {@link Dialog.ModalExclusionType#APPLICATION_EXCLUDE}
     * @return the constructed frame, or {@code null} in a headless JVM
     */
    public static JFrame frame(final String title, final boolean applicationExclude) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        final JFrame frame = new JFrame(title);
        style(frame);
        applyModalExclusion(frame, applicationExclude);
        return frame;
    }

    /**
     * Configures application-modal exclusion on an existing window so it remains interactive
     * alongside application-modal host dialogs such as Cubism's Physics Simulator.
     *
     * @param window the window to configure, or {@code null}
     * @param applicationExclude {@code true} for {@link Dialog.ModalExclusionType#APPLICATION_EXCLUDE},
     *     {@code false} for {@link Dialog.ModalExclusionType#NO_EXCLUDE}
     */
    public static void applyModalExclusion(final Window window, final boolean applicationExclude) {
        if (window == null) {
            return;
        }
        final Dialog.ModalExclusionType exclusionType = applicationExclude
                ? Dialog.ModalExclusionType.APPLICATION_EXCLUDE
                : Dialog.ModalExclusionType.NO_EXCLUDE;
        try {
            window.setModalExclusionType(exclusionType);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            // Host or toolkit restrictions must not break plugin window creation.
        }
    }

    /**
     * Applies the Turboism window icon to an already constructed window.
     *
     * <p>A {@code null} window is a no-op, and any failure during styling is
     * swallowed so styling never throws to the caller.</p>
     *
     * @param window the window to style, or {@code null}
     */
    public static void style(final Window window) {
        if (window == null) {
            return;
        }
        final Image icon = windowIcon();
        if (icon == null) {
            return;
        }
        try {
            window.setIconImage(icon);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            // graceful degradation: an undecorated or hostile window must not
            // break construction because icon styling failed
        }
    }

    private static Image loadWindowIcon() {
        return loadWindowIcon(WINDOW_ICON_RESOURCE);
    }

    /**
     * Package-private seam for headless-safe tests: loads the icon from an
     * arbitrary classpath resource and degrades to {@code null} when the
     * resource is missing or cannot be decoded. Never throws.
     */
    static Image loadWindowIcon(final String resource) {
        try {
            if (resource == null) {
                return null;
            }
            // The packaged agent loads this class through Boot-Class-Path (a null classloader).
            final URL url = TurboismWindowFactory.class.getResource("/" + resource);
            if (url == null) {
                return null;
            }
            final ImageIcon icon = new ImageIcon(url);
            return icon.getIconWidth() > 0 && icon.getIconHeight() > 0 ? icon.getImage() : null;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
