package dev.turboism.adapter.cubism.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.concurrent.Await;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Component;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link SwingEditSessionDialogPrimitives} through {@link EditSessionDialogLock}
 * against real {@link JDialog}s — the production Swing timing that fake primitives cannot
 * reproduce.
 *
 * <p>The production session dispatch is EDT-confined (the official WS dispatcher runs on the
 * host UI thread), so a transient silent session opens and cancels inside one dispatch task.
 * The invisible modal's show is posted to the EDT and can therefore run after {@code
 * disengage} already disposed the dialog: an unguarded {@code setVisible(true)} resurrects a
 * disposed {@code APPLICATION_MODAL} shell that nothing ever releases. These tests drive that
 * exact ordering and scan {@link Window#getWindows()} for leftovers.</p>
 */
@SwingUiTest
final class SwingEditSessionDialogPrimitivesTest {

    /** Mirrors the leaked-dialog count observed on the 5.3.03 probe run. */
    private static final int TRANSIENT_SESSIONS = 15;

    private static final long AWAIT_TIMEOUT_MS = 10_000L;
    private static final String STATUS_DIALOG_TITLE = "Cubism Edit Session";

    @Test
    void transientSilentSessionsTerminatedInsideOneEdtTaskLeaveNoVisibleModal() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            for (int i = 0; i < TRANSIENT_SESSIONS; i++) {
                onEdt(() -> {
                    // One WS request is one dispatch task: the transient silent session
                    // engages and disengages before the modal's queued show can run.
                    final EditSessionDialogLock lock = new EditSessionDialogLock(
                            new SwingEditSessionDialogPrimitives(),
                            new EditSessionUiLockContext(Optional.of(owner), () -> {}));
                    lock.engage(true);
                    lock.disengage();
                });
            }
            // Drain: every show/hide runnable queued by the sessions above has now run.
            onEdt(() -> {});
            onEdt(() -> assertTrue(
                    visibleSessionDialogs().isEmpty(),
                    "visible session dialogs after transient sessions: " + visibleSessionDialogs()));
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void aModalShowingAcrossTasksDisposesOnDisengage() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final EditSessionDialogLock lock = new EditSessionDialogLock(
                    new SwingEditSessionDialogPrimitives(), new EditSessionUiLockContext(Optional.of(owner), () -> {}));
            onEdt(() -> lock.engage(true));
            // The queued APPLICATION_MODAL show blocks in a nested event pump; a scan
            // queued after it still runs inside that pump and observes the dialog while
            // it is showing — this proves the show is not over-suppressed.
            awaitTrue(() -> onEdt(() -> !visibleSessionDialogs().isEmpty()));
            onEdt(lock::disengage);
            onEdt(() -> {});
            onEdt(() -> assertTrue(
                    visibleSessionDialogs().isEmpty(),
                    "visible session dialogs after disengage: " + visibleSessionDialogs()));
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void aLateHideAfterDisposeDoesNotResurrectTheModal() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final EditSessionDialogPrimitives primitives = new SwingEditSessionDialogPrimitives();
            final EditSessionUiLockContext context = new EditSessionUiLockContext(Optional.of(owner), () -> {});
            final EditSessionDialogPrimitives.InvisibleModal modal = primitives.createInvisibleModal(context);
            onEdt(() -> {
                modal.hide();
                modal.dispose();
            });
            onEdt(() -> {});
            onEdt(() -> assertTrue(
                    visibleSessionDialogs().isEmpty(),
                    "visible session dialogs after hide+dispose: " + visibleSessionDialogs()));
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void statusDialogLocalizesTitleStatusAndCancelAcrossLocalesWithEnglishFallback() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        assertStatusDialogLocalization(
                Locale.ENGLISH, "Cubism Edit Session", "Edit session in progress...", "Cancel", "Cancelling...");
        assertStatusDialogLocalization(Locale.forLanguageTag("zh-Hans"), "Cubism 编辑会话", "正在执行编辑会话...", "取消", "正在取消...");
        assertStatusDialogLocalization(Locale.JAPANESE, "Cubism 編集セッション", "編集セッションを実行中...", "キャンセル", "キャンセル中...");
        assertStatusDialogLocalization(Locale.KOREAN, "Cubism 편집 세션", "편집 세션 진행 중...", "취소", "취소 중...");
        assertStatusDialogLocalization(
                Locale.forLanguageTag("zh-Hant"), "Cubism 編輯工作階段", "正在執行編輯工作階段...", "取消", "正在取消...");
        assertStatusDialogLocalization(
                Locale.forLanguageTag("zh-TW"), "Cubism 編輯工作階段", "正在執行編輯工作階段...", "取消", "正在取消...");
        assertStatusDialogLocalization(
                Locale.forLanguageTag("zh-HK"), "Cubism 編輯工作階段", "正在執行編輯工作階段...", "取消", "正在取消...");
        assertStatusDialogLocalization(
                Locale.forLanguageTag("zh-MO"), "Cubism 編輯工作階段", "正在執行編輯工作階段...", "取消", "正在取消...");
        assertStatusDialogLocalization(Locale.forLanguageTag("zh-CN"), "Cubism 编辑会话", "正在执行编辑会话...", "取消", "正在取消...");
        assertStatusDialogLocalization(
                Locale.forLanguageTag("xx-YY"),
                "Cubism Edit Session",
                "Edit session in progress...",
                "Cancel",
                "Cancelling...");
    }

    @Test
    void statusDialogAppliesPaddingNaturalWidthRightAlignedCancelButtonLogWrapAndProgressFeedback() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final SwingEditSessionDialogPrimitives primitives =
                    new SwingEditSessionDialogPrimitives(() -> Locale.ENGLISH);
            final EditSessionDialogPrimitives.StatusDialog status = onEdt(
                    () -> primitives.createStatusDialog(new EditSessionUiLockContext(Optional.of(owner), () -> {})));
            onEdt(status::show);
            try {
                onEdt(() -> {
                    final JDialog dialog = findShowingStatusDialog();
                    assertNotNull(dialog, "expected showing status dialog");
                    assertEquals(SwingEditSessionDialogPrimitives.STATUS_DIALOG_NAME, dialog.getName());
                    assertEquals(JDialog.DO_NOTHING_ON_CLOSE, dialog.getDefaultCloseOperation());

                    final JComponent content = assertInstanceOf(JComponent.class, dialog.getContentPane());
                    final Insets insets = content.getInsets();
                    assertEquals(new Insets(16, 18, 16, 18), insets);

                    final JTextArea logArea = findComponent(content, JTextArea.class);
                    assertNotNull(logArea, "expected log text area");
                    assertFalse(logArea.isEditable());
                    assertTrue(logArea.getLineWrap(), "log area must enable line wrap");
                    assertTrue(logArea.getWrapStyleWord(), "log area must enable word wrap");

                    status.log("first line");
                    status.log("second line with a long message");
                    assertEquals(
                            logArea.getDocument().getLength(),
                            logArea.getCaretPosition(),
                            "caret should follow latest appended log line");

                    final JProgressBar progressBar = findComponent(content, JProgressBar.class);
                    assertNotNull(progressBar, "expected progress bar");
                    assertTrue(progressBar.isStringPainted(), "progress bar must paint percentage string");
                    assertTrue(progressBar.isIndeterminate(), "progress bar must start indeterminate");

                    status.progress(0.42);
                    assertFalse(progressBar.isIndeterminate(), "progress bar should switch to determinate");
                    assertEquals(420, progressBar.getValue());
                    assertEquals("42%", progressBar.getString());

                    status.progress(Double.NaN);
                    assertEquals(0, progressBar.getValue());
                    assertEquals("0%", progressBar.getString());

                    status.progress(-0.25);
                    assertEquals(0, progressBar.getValue());
                    assertEquals("0%", progressBar.getString());

                    status.progress(1.75);
                    assertEquals(1000, progressBar.getValue());
                    assertEquals("100%", progressBar.getString());

                    final JButton cancelButton = findCancelButton(content);
                    assertNotNull(cancelButton, "expected cancel button");
                    assertEquals(SwingEditSessionDialogPrimitives.CANCEL_BUTTON_NAME, cancelButton.getName());
                    final JPanel footer = assertInstanceOf(JPanel.class, cancelButton.getParent());
                    final FlowLayout footerLayout = assertInstanceOf(FlowLayout.class, footer.getLayout());
                    assertEquals(FlowLayout.RIGHT, footerLayout.getAlignment());
                    assertTrue(
                            cancelButton.getWidth() < content.getWidth() - insets.left - insets.right,
                            "cancel button should keep natural width instead of stretching full width");
                });
            } finally {
                onEdt(status::dispose);
            }
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void cancelButtonGuardsPreShowPostDisposePreventsDuplicatesAndPreservesCancellingState() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final AtomicInteger cancelCount = new AtomicInteger();
            final SwingEditSessionDialogPrimitives primitives =
                    new SwingEditSessionDialogPrimitives(() -> Locale.ENGLISH);
            final EditSessionDialogPrimitives.StatusDialog status = onEdt(() -> primitives.createStatusDialog(
                    new EditSessionUiLockContext(Optional.of(owner), cancelCount::incrementAndGet)));

            // Synthetic click before show() must not fire cancelRequest or disable the button.
            onEdt(() -> {
                final JDialog dialog = findAnyStatusDialog();
                assertNotNull(dialog, "expected created status dialog");
                final JButton cancelButton = findCancelButton(dialog.getContentPane());
                assertNotNull(cancelButton);
                cancelButton.doClick();
                assertEquals(0, cancelCount.get(), "pre-show click must not raise cancelRequest");
                assertTrue(cancelButton.isEnabled(), "pre-show click must not disable cancel button");
            });

            onEdt(status::show);
            onEdt(() -> {
                final JDialog dialog = findShowingStatusDialog();
                assertNotNull(dialog, "expected showing status dialog");
                final JLabel statusLabel = findComponent(dialog.getContentPane(), JLabel.class);
                final JProgressBar progressBar = findComponent(dialog.getContentPane(), JProgressBar.class);
                final JButton cancelButton = findCancelButton(dialog.getContentPane());
                assertNotNull(statusLabel);
                assertNotNull(progressBar);
                assertNotNull(cancelButton);

                status.progress(0.6);
                assertFalse(progressBar.isIndeterminate());
                assertEquals("60%", progressBar.getString());

                cancelButton.doClick();
                assertEquals(1, cancelCount.get(), "first live click must raise cancelRequest once");
                assertFalse(cancelButton.isEnabled(), "cancel button must disable immediately");
                assertEquals("Cancelling...", cancelButton.getText());
                assertEquals("Cancelling...", statusLabel.getText());
                assertTrue(progressBar.isIndeterminate(), "progress bar must switch back to indeterminate on cancel");

                // Duplicate synthetic click and windowClosing must not re-fire cancelRequest.
                cancelButton.doClick();
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                assertEquals(1, cancelCount.get(), "duplicate cancel triggers must be ignored");

                // Late progress updates during rollback must preserve cancelling state.
                status.progress(0.85);
                assertFalse(cancelButton.isEnabled());
                assertEquals("Cancelling...", cancelButton.getText());
                assertEquals("Cancelling...", statusLabel.getText());
                assertTrue(progressBar.isIndeterminate());
            });

            onEdt(status::dispose);
            onEdt(() -> {
                final JDialog dialog = findAnyStatusDialog();
                if (dialog != null) {
                    final JButton cancelButton = findCancelButton(dialog.getContentPane());
                    if (cancelButton != null) {
                        cancelButton.doClick();
                    }
                }
                assertEquals(1, cancelCount.get(), "post-dispose click must not raise cancelRequest");
            });
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void windowClosingTriggersProtectedCancelPathOnce() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final AtomicInteger cancelCount = new AtomicInteger();
            final SwingEditSessionDialogPrimitives primitives =
                    new SwingEditSessionDialogPrimitives(() -> Locale.forLanguageTag("zh-Hans"));
            final EditSessionDialogPrimitives.StatusDialog status = onEdt(() -> primitives.createStatusDialog(
                    new EditSessionUiLockContext(Optional.of(owner), cancelCount::incrementAndGet)));
            onEdt(status::show);
            try {
                onEdt(() -> {
                    final JDialog dialog = findShowingStatusDialog();
                    assertNotNull(dialog);
                    final JButton cancelButton = findCancelButton(dialog.getContentPane());
                    final JLabel statusLabel = findComponent(dialog.getContentPane(), JLabel.class);
                    assertNotNull(cancelButton);
                    assertNotNull(statusLabel);

                    dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                    dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                    assertEquals(1, cancelCount.get(), "windowClosing must trigger cancelRequest exactly once");
                    assertFalse(cancelButton.isEnabled());
                    assertEquals("正在取消...", cancelButton.getText());
                    assertEquals("正在取消...", statusLabel.getText());
                });
            } finally {
                onEdt(status::dispose);
            }
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    @Test
    void cancelRequestFailureRestoresUiStateAndAllowsRetry() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display");
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final AtomicInteger attempts = new AtomicInteger();
            final Runnable flakyCancel = () -> {
                if (attempts.incrementAndGet() == 1) {
                    throw new IllegalStateException("transient cancel failure");
                }
            };
            final SwingEditSessionDialogPrimitives primitives =
                    new SwingEditSessionDialogPrimitives(() -> Locale.ENGLISH);
            final EditSessionDialogPrimitives.StatusDialog status = onEdt(
                    () -> primitives.createStatusDialog(new EditSessionUiLockContext(Optional.of(owner), flakyCancel)));
            onEdt(status::show);
            try {
                onEdt(() -> {
                    final JDialog dialog = findShowingStatusDialog();
                    assertNotNull(dialog);
                    final JLabel statusLabel = findComponent(dialog.getContentPane(), JLabel.class);
                    final JProgressBar progressBar = findComponent(dialog.getContentPane(), JProgressBar.class);
                    final JButton cancelButton = findCancelButton(dialog.getContentPane());
                    assertNotNull(statusLabel);
                    assertNotNull(progressBar);
                    assertNotNull(cancelButton);

                    status.progress(0.6);
                    assertFalse(progressBar.isIndeterminate());
                    assertEquals(600, progressBar.getValue());
                    assertEquals("60%", progressBar.getString());

                    assertThrows(IllegalStateException.class, cancelButton::doClick);
                    assertEquals(1, attempts.get());
                    assertTrue(cancelButton.isEnabled(), "cancel button must re-enable after failed cancelRequest");
                    assertEquals("Cancel", cancelButton.getText());
                    assertEquals("Edit session in progress...", statusLabel.getText());
                    assertFalse(progressBar.isIndeterminate(), "progress bar must restore determinate state");
                    assertEquals(600, progressBar.getValue());
                    assertEquals("60%", progressBar.getString());

                    // Progress updates must continue working after the rolled-back cancel attempt.
                    status.progress(0.75);
                    assertEquals(750, progressBar.getValue());
                    assertEquals("75%", progressBar.getString());

                    // Retrying cancel must succeed and transition into the cancelling state.
                    cancelButton.doClick();
                    assertEquals(2, attempts.get());
                    assertFalse(cancelButton.isEnabled());
                    assertEquals("Cancelling...", cancelButton.getText());
                    assertEquals("Cancelling...", statusLabel.getText());
                    assertTrue(progressBar.isIndeterminate());
                });
            } finally {
                onEdt(status::dispose);
            }
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    private static void assertStatusDialogLocalization(
            final Locale locale,
            final String expectedTitle,
            final String expectedRunning,
            final String expectedCancel,
            final String expectedCancelling) {
        final JFrame owner = new JFrame("owner");
        onEdt(() -> owner.setVisible(true));
        try {
            final SwingEditSessionDialogPrimitives primitives = new SwingEditSessionDialogPrimitives(() -> locale);
            final EditSessionDialogPrimitives.StatusDialog status = onEdt(
                    () -> primitives.createStatusDialog(new EditSessionUiLockContext(Optional.of(owner), () -> {})));
            onEdt(status::show);
            try {
                onEdt(() -> {
                    final JDialog dialog = findShowingStatusDialog();
                    assertNotNull(dialog, "expected showing status dialog for locale " + locale);
                    assertEquals(expectedTitle, dialog.getTitle());
                    final JLabel statusLabel = findComponent(dialog.getContentPane(), JLabel.class);
                    final JButton cancelButton = findCancelButton(dialog.getContentPane());
                    assertNotNull(statusLabel);
                    assertNotNull(cancelButton);
                    assertEquals(expectedRunning, statusLabel.getText());
                    assertEquals(expectedCancel, cancelButton.getText());

                    cancelButton.doClick();
                    assertEquals(expectedCancelling, cancelButton.getText());
                    assertEquals(expectedCancelling, statusLabel.getText());
                });
            } finally {
                onEdt(status::dispose);
            }
        } finally {
            onEdt(() -> {
                disposeSessionDialogs();
                owner.dispose();
            });
        }
    }

    /** Runs work on the EDT, rethrowing failures as test assertions. */
    private static void onEdt(final Runnable work) {
        try {
            SwingUtilities.invokeAndWait(work);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof AssertionError assertion) {
                throw assertion;
            }
            throw new AssertionError(cause);
        }
    }

    /** Runs work on the EDT and returns its result. */
    private static <T> T onEdt(final java.util.concurrent.Callable<T> work) {
        final java.util.concurrent.atomic.AtomicReference<T> result =
                new java.util.concurrent.atomic.AtomicReference<>();
        onEdt(() -> {
            try {
                result.set(work.call());
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        return result.get();
    }

    private static void awaitTrue(final java.util.function.Supplier<Boolean> condition) {
        Await.condition(
                "condition not met within " + AWAIT_TIMEOUT_MS + "ms",
                condition::get,
                java.time.Duration.ofMillis(AWAIT_TIMEOUT_MS));
        assertTrue(condition.get(), "condition not met within " + AWAIT_TIMEOUT_MS + "ms");
    }

    private static boolean isStatusDialog(final JDialog dialog) {
        return SwingEditSessionDialogPrimitives.STATUS_DIALOG_NAME.equals(dialog.getName())
                || STATUS_DIALOG_TITLE.equals(dialog.getTitle());
    }

    private static JDialog findShowingStatusDialog() {
        for (final Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isShowing() && isStatusDialog(dialog)) {
                return dialog;
            }
        }
        return null;
    }

    private static JDialog findAnyStatusDialog() {
        JDialog fallback = null;
        for (final Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && isStatusDialog(dialog)) {
                if (dialog.isShowing()) {
                    return dialog;
                }
                fallback = dialog;
            }
        }
        return fallback;
    }

    private static JButton findCancelButton(final Container root) {
        for (final Component component : root.getComponents()) {
            if (component instanceof JButton button
                    && SwingEditSessionDialogPrimitives.CANCEL_BUTTON_NAME.equals(button.getName())) {
                return button;
            }
            if (component instanceof Container child) {
                final JButton found = findCancelButton(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T extends Component> T findComponent(final Container root, final Class<T> type) {
        for (final Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container child) {
                final T found = findComponent(child, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** EDT-only scan: titles of showing dialogs this lock can produce. */
    private static List<String> visibleSessionDialogs() {
        final List<String> showing = new ArrayList<>();
        for (final Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog
                    && dialog.isShowing()
                    && (SwingEditSessionDialogPrimitives.INVISIBLE_MODAL_TITLE.equals(dialog.getTitle())
                            || isStatusDialog(dialog))) {
                showing.add(dialog.getTitle() + "@" + Integer.toHexString(System.identityHashCode(dialog)));
            }
        }
        return showing;
    }

    /** EDT-only cleanup: releases leftover session dialogs so a failed run cannot wedge. */
    private static void disposeSessionDialogs() {
        for (final Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog
                    && (SwingEditSessionDialogPrimitives.INVISIBLE_MODAL_TITLE.equals(dialog.getTitle())
                            || isStatusDialog(dialog))) {
                dialog.setVisible(false);
                dialog.dispose();
            }
        }
    }
}
