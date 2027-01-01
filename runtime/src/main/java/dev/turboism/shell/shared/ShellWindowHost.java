package dev.turboism.shell.shared;

import dev.turboism.core.net.HttpLinks;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.UIDefaults;
import javax.swing.UIManager;

/**
 * Coordinates lifecycle, theming fallbacks, and teardown for runtime-owned shell windows.
 *
 * <p>Plugins never receive Swing objects through this host.</p>
 */
public final class ShellWindowHost implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(ShellWindowHost.class.getName());
    private static final int FORM_OUTER_PADDING = 16;
    private static final int FORM_CELL_INSET = 6;
    private static final String EDITOR_PANE_UI_KEY = "EditorPaneUI";
    private static final String BASIC_EDITOR_PANE_UI = "javax.swing.plaf.basic.BasicEditorPaneUI";
    private static final String PANEL_UI_KEY = "PanelUI";
    private static final String BASIC_PANEL_UI = "javax.swing.plaf.basic.BasicPanelUI";
    private static final String BUTTON_UI_KEY = "ButtonUI";
    private static final String BASIC_BUTTON_UI = "javax.swing.plaf.basic.BasicButtonUI";
    private static final String LABEL_UI_KEY = "LabelUI";
    private static final String BASIC_LABEL_UI = "javax.swing.plaf.basic.BasicLabelUI";
    private static final String TABBED_PANE_UI_KEY = "TabbedPaneUI";
    private static final String BASIC_TABBED_PANE_UI = "javax.swing.plaf.basic.BasicTabbedPaneUI";
    private static final String SCROLL_PANE_UI_KEY = "ScrollPaneUI";
    private static final String BASIC_SCROLL_PANE_UI = "javax.swing.plaf.basic.BasicScrollPaneUI";
    private static final String TEXT_AREA_UI_KEY = "TextAreaUI";
    private static final String BASIC_TEXT_AREA_UI = "javax.swing.plaf.basic.BasicTextAreaUI";
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object hookLock = new Object();
    private final List<Runnable> syncCloseHooks = new ArrayList<>();
    private final List<Runnable> edtCloseHooks = new ArrayList<>();
    /**
     * Reports whether teardown has started.
     *
     * @return the result
     */
    public boolean isClosed() {
        return closed.get();
    }
    /**
     * Registers cleanup that runs synchronously on the calling thread during teardown.
     *
     * <p>Use this for timers and executors that must stop even when the EDT is blocked.</p>
     * @param hook the hook
     */
    public void onCloseSync(final Runnable hook) {
        Objects.requireNonNull(hook, "hook");
        final boolean runNow;
        synchronized (hookLock) {
            runNow = closed.get();
            if (!runNow) {
                syncCloseHooks.add(hook);
            }
        }
        if (runNow) {
            runCleanupHookSafely("sync", hook);
        }
    }
    /**
     * Registers cleanup that runs on the Swing EDT during teardown.
     *
     * @param hook the hook
     */
    public void onCloseEdt(final Runnable hook) {
        Objects.requireNonNull(hook, "hook");
        final boolean runNow;
        synchronized (hookLock) {
            runNow = closed.get();
            if (!runNow) {
                edtCloseHooks.add(hook);
            }
        }
        if (runNow) {
            CoreDialogs.onEdt(() -> runCleanupHookSafely("edt", hook));
        }
    }
    /**
     * Allocates a managed dialog slot whose dialog disposes automatically on teardown.
     *
     * @return the result
     */
    public DialogSlot dialogSlot() {
        final DialogSlot slot = new DialogSlot();
        onCloseEdt(slot::disposeNow);
        return slot;
    }
    /**
     * Allocates a managed window slot for a custom shell window wrapper.
     *
     * @param <T> the managed window wrapper type
     * @param disposeAction the dispose action
     * @return the result
     */
    public <T> WindowSlot<T> windowSlot(final Consumer<T> disposeAction) {
        Objects.requireNonNull(disposeAction, "disposeAction");
        final WindowSlot<T> slot = new WindowSlot<>(disposeAction);
        onCloseEdt(slot::disposeNow);
        return slot;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final List<Runnable> syncHooks;
        final List<Runnable> edtHooks;
        synchronized (hookLock) {
            syncHooks = List.copyOf(syncCloseHooks);
            edtHooks = List.copyOf(edtCloseHooks);
            syncCloseHooks.clear();
            edtCloseHooks.clear();
        }
        Throwable fatalFailure = null;
        for (Runnable hook : syncHooks) {
            fatalFailure = runCleanupHookMergingFatal("sync", hook, fatalFailure);
        }
        if (!edtHooks.isEmpty()) {
            try {
                CoreDialogs.onEdt(() -> {
                    Throwable edtFatal = null;
                    for (Runnable hook : edtHooks) {
                        edtFatal = runCleanupHookMergingFatal("edt", hook, edtFatal);
                    }
                    if (edtFatal != null) {
                        throw FatalErrors.propagate(edtFatal);
                    }
                });
            } catch (final Throwable failure) {
                // @containment-exempt: merge fatal EDT scheduling failure with any sync hook fatal failure
                if (FatalErrors.isFatal(failure)) {
                    fatalFailure = FatalErrors.mergeForCleanup(fatalFailure, failure);
                } else {
                    if (failure instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    LOG.log(System.Logger.Level.WARNING, "ShellWindowHost failed to schedule EDT close hooks", failure);
                }
            }
        }
        if (fatalFailure != null) {
            throw FatalErrors.propagate(fatalFailure);
        }
    }

    private static void runCleanupHookSafely(final String kind, final Runnable hook) {
        try {
            hook.run();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            LOG.log(System.Logger.Level.WARNING, "ShellWindowHost " + kind + " close hook failed", failure);
        }
    }

    private static Throwable runCleanupHookMergingFatal(
            final String kind, final Runnable hook, final Throwable accumulatedFatal) {
        try {
            hook.run();
            return accumulatedFatal;
        } catch (final Throwable failure) {
            // @containment-exempt: defer fatal error via FatalErrors.mergeForCleanup until all cleanup hooks run
            if (FatalErrors.isFatal(failure)) {
                return FatalErrors.mergeForCleanup(accumulatedFatal, failure);
            }
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.log(System.Logger.Level.WARNING, "ShellWindowHost " + kind + " close hook failed", failure);
            return accumulatedFatal;
        }
    }
    /**
     * Registers JDK Basic UI fallbacks when the host look-and-feel omits component UI classes.
     *
     * <p>Checks {@code get()} before writing so an active look-and-feel stays untouched.</p>
     */
    public static void ensureSwingUis() {
        final UIDefaults defaults = UIManager.getDefaults();
        putFallbackUi(defaults, EDITOR_PANE_UI_KEY, BASIC_EDITOR_PANE_UI);
        putFallbackUi(defaults, PANEL_UI_KEY, BASIC_PANEL_UI);
        putFallbackUi(defaults, BUTTON_UI_KEY, BASIC_BUTTON_UI);
        putFallbackUi(defaults, LABEL_UI_KEY, BASIC_LABEL_UI);
        putFallbackUi(defaults, TABBED_PANE_UI_KEY, BASIC_TABBED_PANE_UI);
        putFallbackUi(defaults, SCROLL_PANE_UI_KEY, BASIC_SCROLL_PANE_UI);
        putFallbackUi(defaults, TEXT_AREA_UI_KEY, BASIC_TEXT_AREA_UI);
    }

    private static void putFallbackUi(final UIDefaults defaults, final String key, final String fallbackClass) {
        if (defaults.get(key) == null) {
            defaults.put(key, fallbackClass);
        }
    }
    /**
     * Validates whether a URI string is an allowed HTTP or HTTPS link.
     *
     * @param value the value
     * @return the result
     */
    public static boolean httpLinkAllowed(final String value) {
        return HttpLinks.isAllowed(value);
    }
    /**
     * Opens an allowed HTTP or HTTPS link in the system browser.
     *
     * @param value the value
     * @return the result
     */
    public static boolean openHttpLink(final String value) {
        try {
            if (!httpLinkAllowed(value)
                    || !Desktop.isDesktopSupported()
                    || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                return false;
            }
            Desktop.getDesktop().browse(URI.create(value));
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
    /**
     * Creates a padded two-column GridBag form container.
     *
     * @return the result
     */
    public static JPanel createFormPanel() {
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(
                FORM_OUTER_PADDING, FORM_OUTER_PADDING, FORM_OUTER_PADDING, FORM_OUTER_PADDING));
        return panel;
    }
    /**
     * Computes the next unused GridBag row index in a form panel.
     *
     * @param panel the panel
     * @return the result
     */
    public static int nextFormRow(final JPanel panel) {
        if (!(panel.getLayout() instanceof GridBagLayout layout)) {
            return panel.getComponentCount();
        }
        int row = 0;
        for (Component component : panel.getComponents()) {
            row = Math.max(row, layout.getConstraints(component).gridy + 1);
        }
        return row;
    }
    /**
     * Adds a full-width section panel to a form.
     *
     * @param panel the panel
     * @param row the row
     * @param section the section
     */
    public static void addFormSection(final JPanel panel, final int row, final JPanel section) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET);
        panel.add(section, constraints);
    }
    /**
     * Adds a label-and-control pair to a form row.
     *
     * @param panel the panel
     * @param row the row
     * @param left the left
     * @param right the right
     */
    public static void addFormRow(final JPanel panel, final int row, final Component left, final Component right) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.insets = new Insets(FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(left, constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(right, constraints);
    }
    /**
     * Adds a label, primary control, and trailing action (such as an inline reset button) to a form row.
     *
     * @param panel the panel
     * @param row the row
     * @param left the left
     * @param right the right
     * @param trailing the trailing
     */
    public static void addFormRow(
            final JPanel panel, final int row, final Component left, final Component right, final Component trailing) {
        if (trailing == null) {
            addFormRow(panel, row, left, right);
            return;
        }
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.insets = new Insets(FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET, FORM_CELL_INSET);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridx = 0;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(left, constraints);
        constraints.gridx = 1;
        constraints.gridwidth = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(right, constraints);
        constraints.gridx = 2;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        constraints.anchor = GridBagConstraints.EAST;
        panel.add(trailing, constraints);
    }
    /**
     * Appends vertical glue so form rows stay pinned to the top of scrollable panes.
     *
     * @param panel the panel
     */
    public static void finishForm(final JPanel panel) {
        if (!(panel.getLayout() instanceof GridBagLayout layout)) {
            return;
        }
        int row = 0;
        for (Component component : panel.getComponents()) {
            row = Math.max(row, layout.getConstraints(component).gridy + 1);
        }
        final GridBagConstraints filler = new GridBagConstraints();
        filler.gridx = 0;
        filler.gridy = row;
        filler.gridwidth = 3;
        filler.weightx = 1;
        filler.weighty = 1;
        filler.fill = GridBagConstraints.BOTH;
        filler.anchor = GridBagConstraints.NORTHWEST;
        panel.add(Box.createGlue(), filler);
    }
    /** Manages one Swing dialog with create, reuse, replace, focus, and teardown semantics. */
    public final class DialogSlot {
        private JDialog dialog;
        /**
         * Returns the active dialog instance, or {@code null} when absent.
         *
         * @return the result
         */
        public JDialog current() {
            return dialog;
        }
        /**
         * Creates the dialog once on the EDT, then shows and focuses it on every call.
         *
         * @param factory the factory
         */
        public void openOrFocus(final Supplier<JDialog> factory) {
            openOrFocus(factory, null);
        }
        /**
         * Creates the dialog once on the EDT, runs {@code beforeShow}, and focuses it.
         *
         * @param factory the factory
         * @param beforeShow the before show
         */
        public void openOrFocus(final Supplier<JDialog> factory, final Runnable beforeShow) {
            Objects.requireNonNull(factory, "factory");
            CoreDialogs.onEdt(() -> {
                if (closed.get()) {
                    return;
                }
                if (dialog == null) {
                    dialog = factory.get();
                }
                if (beforeShow != null) {
                    beforeShow.run();
                }
                CoreDialogs.show(dialog);
            });
        }
        /**
         * Disposes any previous dialog on the EDT, creates a fresh one, and shows it.
         *
         * @param factory the factory
         */
        public void replaceAndShow(final Supplier<JDialog> factory) {
            Objects.requireNonNull(factory, "factory");
            CoreDialogs.onEdt(() -> {
                if (closed.get()) {
                    return;
                }
                replaceNow(factory.get());
            });
        }
        /**
         * Replaces the active dialog on the current EDT turn and shows it.
         *
         * @param replacement the replacement
         */
        public void replaceNow(final JDialog replacement) {
            if (closed.get()) {
                if (replacement != null) {
                    replacement.dispose();
                }
                return;
            }
            if (dialog != null) {
                dialog.dispose();
            }
            dialog = replacement;
            CoreDialogs.show(dialog);
        }
        /** Disposes and clears the active dialog on the EDT. */
        public void disposeNow() {
            final JDialog current = dialog;
            dialog = null;
            if (current != null) {
                current.dispose();
            }
        }
        /**
         * Clears the active dialog reference if it still points to {@code expected}.
         *
         * @param expected the expected
         */
        public void clearIfCurrent(final JDialog expected) {
            if (expected != null && dialog == expected) {
                dialog = null;
            }
        }
    }
    /** Manages one custom shell window wrapper with reuse, replace, and teardown semantics. */
    public final class WindowSlot<T> {
        private final Consumer<T> disposeAction;
        private T window;

        private WindowSlot(final Consumer<T> disposeAction) {
            this.disposeAction = disposeAction;
        }
        /**
         * Returns the active window instance, or {@code null} before creation or after teardown.
         *
         * @return the result
         */
        public T current() {
            return window;
        }
        /**
         * Creates the window once on the EDT and shows it.
         *
         * @param factory the factory
         * @param showAction the show action
         */
        public void openOrFocus(final Supplier<T> factory, final Consumer<T> showAction) {
            Objects.requireNonNull(factory, "factory");
            Objects.requireNonNull(showAction, "showAction");
            CoreDialogs.onEdt(() -> {
                if (closed.get()) {
                    return;
                }
                if (window == null) {
                    window = factory.get();
                }
                if (window != null) {
                    showAction.accept(window);
                }
            });
        }
        /**
         * Disposes any previous window on the EDT, creates a fresh one, and shows it.
         *
         * @param factory the factory
         * @param showAction the show action
         */
        public void replaceAndShow(final Supplier<T> factory, final Consumer<T> showAction) {
            Objects.requireNonNull(factory, "factory");
            Objects.requireNonNull(showAction, "showAction");
            CoreDialogs.onEdt(() -> {
                if (closed.get()) {
                    return;
                }
                if (window != null) {
                    disposeAction.accept(window);
                }
                window = factory.get();
                if (window != null) {
                    showAction.accept(window);
                }
            });
        }
        /** Disposes and clears the active window on the EDT. */
        public void disposeNow() {
            final T current = window;
            window = null;
            if (current != null) {
                disposeAction.accept(current);
            }
        }
    }
}
