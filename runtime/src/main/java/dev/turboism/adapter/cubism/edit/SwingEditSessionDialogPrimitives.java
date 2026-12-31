package dev.turboism.adapter.cubism.edit;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * Swing implementation of the session-UI primitives, used by the production {@link
 * SwingEditSessionUiLockFactory}. Pure JDK Swing — no reflective host access; the main window
 * handle arrives pre-resolved through verified aliases inside {@link
 * EditSessionUiLockContext#mainWindow()}.
 */
public final class SwingEditSessionDialogPrimitives implements EditSessionDialogPrimitives {

    /** Stable window identity for the visible status dialog, used by host probes and tests. */
    public static final String STATUS_DIALOG_NAME = "turboism.edit-session.status";

    /** Stable component identity for the status dialog's cancel button. */
    public static final String CANCEL_BUTTON_NAME = "turboism.edit-session.cancel";

    /** Official invisible-dialog title. */
    static final String INVISIBLE_MODAL_TITLE = "Invisible Modal Dialog";
    /** Official invisible-dialog dimensions. */
    static final int INVISIBLE_MODAL_WIDTH = 300;

    static final int INVISIBLE_MODAL_HEIGHT = 200;

    private static final String BUNDLE_NAME = "dev.turboism.adapter.cubism.edit.messages";
    private static final String KEY_TITLE = "edit-session.status.title";
    private static final String KEY_RUNNING = "edit-session.status.running";
    private static final String KEY_CANCEL = "edit-session.status.cancel";
    private static final String KEY_CANCELLING = "edit-session.status.cancelling";
    private static final String KEY_PROGRESS = "edit-session.status.progress";

    private static final String FALLBACK_TITLE = "Cubism Edit Session";
    private static final String FALLBACK_RUNNING = "Edit session in progress...";
    private static final String FALLBACK_CANCEL = "Cancel";
    private static final String FALLBACK_CANCELLING = "Cancelling...";
    private static final String FALLBACK_PROGRESS = "{0}%";

    private static final int PROGRESS_MAX = 1000;
    private static final Locale ZH_HANT = Locale.forLanguageTag("zh-Hant");
    private static final ResourceBundle.Control NO_LOCALE_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private final Supplier<Locale> localeSupplier;

    /** Creates primitives using the JVM's default display locale. */
    public SwingEditSessionDialogPrimitives() {
        this(() -> Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * Creates primitives resolving localized dialog strings from {@code localeSupplier}.
     *
     * @param localeSupplier supplies the locale used to resolve dialog message bundles
     */
    public SwingEditSessionDialogPrimitives(final Supplier<Locale> localeSupplier) {
        this.localeSupplier = Objects.requireNonNull(localeSupplier, "localeSupplier");
    }

    @Override
    public InvisibleModal createInvisibleModal(final EditSessionUiLockContext context) {
        final JDialog dialog = new JDialog(ownerFrame(context), INVISIBLE_MODAL_TITLE);
        dialog.setModalityType(Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setUndecorated(true);
        // The official interceptor is transparent. A display without per-window
        // translucency cannot honor setOpacity — a zero-size undecorated shell holds the
        // same modal input block there instead of failing session admission.
        if (translucencySupported()) {
            dialog.setOpacity(0.0f);
            dialog.setSize(INVISIBLE_MODAL_WIDTH, INVISIBLE_MODAL_HEIGHT);
        } else {
            dialog.setSize(0, 0);
        }
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        final AtomicBoolean released = new AtomicBoolean();
        return new InvisibleModal() {
            @Override
            public void show() {
                // The official call site blocks its own handler on the modal's nested event
                // loop for the pulse duration; posting the show instead keeps the session's
                // dispatch task free while the invisible dialog still intercepts host input.
                EdtDispatch.postDeferred("swing-edit-session-dialog-primitives", () -> {
                    // A session admitted and terminated inside one dispatch task (the
                    // official WS dispatcher runs on the host UI thread, so a transient
                    // silent read opens and cancels before this queued show runs) reaches
                    // dispose() first. setVisible(true) on a disposed dialog re-creates
                    // its peer and leaves an ownerless APPLICATION_MODAL shell showing
                    // forever — the late show must be dropped.
                    if (released.get()) {
                        return;
                    }
                    dialog.setLocationRelativeTo(ownerWindow(context));
                    dialog.setVisible(true);
                });
            }

            @Override
            public void hide() {
                EdtDispatch.postDeferred("swing-edit-session-dialog-primitives", () -> {
                    if (!released.get()) {
                        dialog.setVisible(false);
                    }
                });
            }

            @Override
            public void dispose() {
                // The latch lands before the dialog is touched, so a show or hide already
                // queued behind this release can never resurrect the disposed dialog.
                released.set(true);
                dialog.setVisible(false);
                dialog.dispose();
            }
        };
    }

    @Override
    public StatusDialog createStatusDialog(final EditSessionUiLockContext context) {
        final Messages messages = Messages.load(localeSupplier.get());
        final JDialog dialog = new JDialog(ownerFrame(context), messages.title());
        TurboismWindowFactory.style(dialog);
        dialog.setName(STATUS_DIALOG_NAME);

        final JLabel statusLabel = new JLabel(messages.running());
        final JProgressBar progressBar = new JProgressBar(0, PROGRESS_MAX);
        progressBar.setStringPainted(true);
        progressBar.setIndeterminate(true);
        progressBar.setString("");

        final JTextArea logArea = new JTextArea(10, 40);
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);

        final JButton cancelButton = new JButton(messages.cancel());
        cancelButton.setName(CANCEL_BUTTON_NAME);
        final AtomicBoolean cancelRequested = new AtomicBoolean();
        final Runnable triggerCancel = () -> {
            // A disposed or never-shown dialog can still receive synthetic clicks
            // (Window.getWindows() lists disposed shells until GC); only a live
            // dialog may raise the session's cancel request, and only once.
            if (!dialog.isShowing() || !cancelRequested.compareAndSet(false, true)) {
                return;
            }
            final String previousButtonText = cancelButton.getText();
            final String previousStatusText = statusLabel.getText();
            final boolean previousIndeterminate = progressBar.isIndeterminate();
            final int previousProgressValue = progressBar.getValue();
            final String previousProgressString = progressBar.getString();
            cancelButton.setEnabled(false);
            cancelButton.setText(messages.cancelling());
            statusLabel.setText(messages.cancelling());
            progressBar.setIndeterminate(true);
            progressBar.setString(messages.cancelling());
            try {
                context.cancelRequest().run();
            } catch (RuntimeException | Error failure) {
                cancelRequested.set(false);
                cancelButton.setEnabled(true);
                cancelButton.setText(previousButtonText);
                statusLabel.setText(previousStatusText);
                progressBar.setIndeterminate(previousIndeterminate);
                progressBar.setValue(previousProgressValue);
                progressBar.setString(previousProgressString);
                throw failure;
            }
        };
        cancelButton.addActionListener(event -> triggerCancel.run());
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                if (cancelButton.isEnabled()) {
                    triggerCancel.run();
                }
            }
        });

        final JPanel header = new JPanel(new BorderLayout(0, 8));
        header.add(statusLabel, BorderLayout.NORTH);
        header.add(progressBar, BorderLayout.SOUTH);

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footer.add(cancelButton);

        final JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(header, BorderLayout.NORTH);
        content.add(new JScrollPane(logArea), BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.pack();
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        return new StatusDialog() {
            @Override
            public void show() {
                dialog.setLocationRelativeTo(ownerWindow(context));
                dialog.setVisible(true);
            }

            @Override
            public void log(final String message) {
                logArea.append(Objects.requireNonNullElse(message, "") + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            }

            @Override
            public void progress(final double value) {
                if (cancelRequested.get()) {
                    return;
                }
                final double clamped = clampProgress(value);
                progressBar.setIndeterminate(false);
                progressBar.setValue((int) Math.round(clamped * PROGRESS_MAX));
                final int percent = (int) Math.round(clamped * 100.0);
                progressBar.setString(messages.progress(percent));
            }

            @Override
            public void dispose() {
                dialog.setVisible(false);
                dialog.dispose();
            }
        };
    }

    @Override
    public TimerHandle timer(final int delayMs, final Runnable action) {
        Objects.requireNonNull(action, "action");
        final AtomicBoolean cancelled = new AtomicBoolean();
        final CompletableFuture<Void> deadline = CompletableFuture.runAsync(
                () -> {
                    if (cancelled.get()) {
                        return;
                    }
                    EdtDispatch.postDeferred("swing-edit-session-dialog-primitives", () -> {
                        if (!cancelled.get()) {
                            action.run();
                        }
                    });
                },
                CompletableFuture.delayedExecutor(Math.max(0, delayMs), TimeUnit.MILLISECONDS));
        return () -> {
            cancelled.set(true);
            deadline.cancel(false);
        };
    }

    @Override
    public void setWindowEnabled(final Object window, final boolean enabled) {
        if (window instanceof Window swingWindow) {
            swingWindow.setEnabled(enabled);
        }
    }

    static double clampProgress(final double value) {
        if (Double.isNaN(value) || value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    private static boolean translucencySupported() {
        try {
            return !GraphicsEnvironment.isHeadless()
                    && GraphicsEnvironment.getLocalGraphicsEnvironment()
                            .getDefaultScreenDevice()
                            .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Frame ownerFrame(final EditSessionUiLockContext context) {
        final Object window = context.mainWindow().orElse(null);
        return window instanceof Frame frame ? frame : null;
    }

    private static Window ownerWindow(final EditSessionUiLockContext context) {
        final Object window = context.mainWindow().orElse(null);
        return window instanceof Window swingWindow ? swingWindow : null;
    }

    private static final class Messages {
        private final ResourceBundle bundle;

        private Messages(final ResourceBundle bundle) {
            this.bundle = bundle;
        }

        private static Messages load(final Locale locale) {
            try {
                return new Messages(ResourceBundle.getBundle(BUNDLE_NAME, normalizeLocale(locale), NO_LOCALE_FALLBACK));
            } catch (MissingResourceException unavailable) {
                return new Messages(null);
            }
        }

        private static Locale normalizeLocale(final Locale locale) {
            final Locale resolved = Objects.requireNonNullElse(locale, Locale.ENGLISH);
            if ("zh".equals(resolved.getLanguage()) && resolved.getScript().isBlank()) {
                return switch (resolved.getCountry()) {
                    case "TW", "HK", "MO" -> ZH_HANT;
                    default -> resolved;
                };
            }
            return resolved;
        }

        private String title() {
            return text(KEY_TITLE, FALLBACK_TITLE);
        }

        private String running() {
            return text(KEY_RUNNING, FALLBACK_RUNNING);
        }

        private String cancel() {
            return text(KEY_CANCEL, FALLBACK_CANCEL);
        }

        private String cancelling() {
            return text(KEY_CANCELLING, FALLBACK_CANCELLING);
        }

        private String progress(final int percent) {
            final String pattern = text(KEY_PROGRESS, FALLBACK_PROGRESS);
            try {
                return MessageFormat.format(pattern, percent);
            } catch (IllegalArgumentException invalidPattern) {
                return percent + "%";
            }
        }

        private String text(final String key, final String fallback) {
            if (bundle == null || !bundle.containsKey(key)) {
                return fallback;
            }
            try {
                final String value = bundle.getString(key);
                return (value == null || value.isBlank()) ? fallback : value;
            } catch (MissingResourceException absent) {
                return fallback;
            }
        }
    }

    /** Marker kept so static analysis sees this class is Swing-only, not a reflective shim. */
    static {
        Objects.requireNonNull(SwingUtilities.class);
    }
}
