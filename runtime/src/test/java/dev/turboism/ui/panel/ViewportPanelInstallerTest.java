package dev.turboism.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.toolbar.ProjectFileCompletionSource;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Focused tests for {@link ViewportPanelInstaller} event-driven synchronization without global AWT listeners. */
class ViewportPanelInstallerTest {

    @Test
    void unrelatedSwingMutationsNeverPollDocumentOpenWhileLifecycleEventsAndResizeSyncOverlay() throws Exception {
        final JFrame frame = new JFrame("ViewportOverlayTest");
        final JFrame otherFrame = new JFrame("UnrelatedWindow");
        final JPanel viewport = new JPanel();
        final JPanel sidebar = new JPanel();
        final AtomicBoolean documentOpen = new AtomicBoolean(false);
        final AtomicInteger documentOpenReads = new AtomicInteger();
        final FakeCompletionSource completionSource = new FakeCompletionSource();
        final EmbeddedPanelContributionDescriptor descriptor = new EmbeddedPanelContributionDescriptor(
                "plugin.board", "board.recent", "Recent", "viewport", 0, PanelView.text("Recent Projects"), false);
        final AtomicReference<EmbeddedPanelHostOperations.PanelHandle> handleRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                viewport.setPreferredSize(new Dimension(400, 300));
                sidebar.setPreferredSize(new Dimension(160, 300));
                frame.getContentPane().setLayout(new BorderLayout());
                frame.getContentPane().add(viewport, BorderLayout.CENTER);
                frame.getContentPane().add(sidebar, BorderLayout.WEST);
                frame.setSize(640, 420);
                frame.setVisible(true);

                otherFrame.setSize(200, 150);
                otherFrame.setVisible(true);
            });
            flushEdt();

            SwingUtilities.invokeAndWait(() -> handleRef.set(ViewportPanelInstaller.install(
                    frame,
                    viewport,
                    frame.getRootPane().getLayeredPane(),
                    descriptor,
                    () -> {
                        documentOpenReads.incrementAndGet();
                        return documentOpen.get();
                    },
                    ignored -> new JLabel("Board"),
                    completionSource)));
            flushEdt();
            flushEdt();

            final Component overlay = findNamedChild(frame.getRootPane().getLayeredPane(), "board.recent");
            dev.turboism.test.concurrent.Await.condition(
                    "overlay must be visible with non-zero bounds before baseline",
                    () -> {
                        try {
                            flushEdt();
                        } catch (Exception ignored) {
                            // keep waiting
                        }
                        return overlay != null && overlay.isVisible() && overlay.getWidth() > 0;
                    },
                    java.time.Duration.ofSeconds(5));
            flushEdt();
            // Waits for X11 window-manager map/focus events to settle before snapshotting baseline reads.
            int stableReads = documentOpenReads.get();
            for (int attempt = 0; attempt < 10; attempt++) {
                java.awt.Toolkit.getDefaultToolkit().sync();
                flushEdt();
                Thread.sleep(50L);
                java.awt.Toolkit.getDefaultToolkit().sync();
                flushEdt();
                final int currentReads = documentOpenReads.get();
                if (currentReads == stableReads && attempt >= 1) {
                    break;
                }
                stableReads = currentReads;
            }
            assertEquals(1, completionSource.listenerCount(), "installer must register one completion listener");

            final int baselineReads = documentOpenReads.get();

            // Unrelated Swing container mutations in the same frame and in another window
            // must NOT invoke documentOpen.getAsBoolean().
            SwingUtilities.invokeAndWait(() -> {
                for (int i = 0; i < 20; i++) {
                    final JPanel row = new JPanel();
                    row.add(new JButton("item-" + i));
                    sidebar.add(row);
                    sidebar.remove(row);
                }
                otherFrame.getContentPane().add(new JLabel("other-window-mutation"));
                otherFrame.validate();
            });
            flushEdt();
            flushEdt();

            assertEquals(
                    baselineReads,
                    documentOpenReads.get(),
                    "unrelated Swing container mutations must not invoke documentOpen");

            // SAVE event does not change whether a document is open and must be ignored.
            completionSource.fire(ProjectFileOperationType.SAVE);
            flushEdt();
            assertEquals(baselineReads, documentOpenReads.get(), "SAVE must not trigger redundant documentOpen check");

            // OPEN event hides the overlay.
            documentOpen.set(true);
            completionSource.fire(ProjectFileOperationType.OPEN);
            flushEdt();
            flushEdt();
            assertFalse(overlay.isVisible(), "overlay must hide when a document opens");
            assertTrue(documentOpenReads.get() > baselineReads, "OPEN must trigger documentOpen re-sync");

            // CLOSE event restores overlay visibility.
            final int readsAfterOpen = documentOpenReads.get();
            documentOpen.set(false);
            completionSource.fire(ProjectFileOperationType.CLOSE);
            flushEdt();
            flushEdt();
            assertTrue(overlay.isVisible(), "overlay must show again when the document closes");
            assertTrue(documentOpenReads.get() > readsAfterOpen, "CLOSE must trigger documentOpen re-sync");

            // Resizing the frame updates overlay bounds via OverlayLayoutBinding.
            final int widthBeforeResize = overlay.getWidth();
            SwingUtilities.invokeAndWait(() -> {
                frame.setSize(900, 560);
                frame.validate();
            });
            flushEdt();
            flushEdt();
            assertTrue(
                    overlay.getWidth() > widthBeforeResize,
                    "overlay bounds must track viewport resize via OverlayLayoutBinding");

            // Closing the handle removes the overlay and unregisters the completion listener.
            SwingUtilities.invokeAndWait(() -> handleRef.get().close());
            flushEdt();
            assertEquals(0, completionSource.listenerCount(), "close must unregister completion listener");
            assertEquals(
                    null,
                    findNamedChild(frame.getRootPane().getLayeredPane(), "board.recent"),
                    "close must remove overlay from layered pane");
        } finally {
            final EmbeddedPanelHostOperations.PanelHandle handle = handleRef.get();
            if (handle != null) {
                SwingUtilities.invokeAndWait(handle::close);
            }
            SwingUtilities.invokeAndWait(() -> {
                otherFrame.dispose();
                frame.dispose();
            });
            flushEdt();
        }
    }

    private static Component findNamedChild(final JLayeredPane layeredPane, final String name) {
        for (final Component child : layeredPane.getComponents()) {
            if (name.equals(child.getName())) {
                return child;
            }
        }
        return null;
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static final class FakeCompletionSource implements ProjectFileCompletionSource {
        private final List<Consumer<ProjectFileOperationResult>> listeners = new CopyOnWriteArrayList<>();

        @Override
        public void registerCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
            listeners.add(listener);
        }

        @Override
        public void unregisterCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
            listeners.remove(listener);
        }

        int listenerCount() {
            return listeners.size();
        }

        void fire(final ProjectFileOperationType type) {
            final ProjectFileOperation op = new ProjectFileOperation(
                    ProjectContentKind.MODEL, type, Optional.empty(), "Test", Optional.empty());
            final ProjectFileOperationResult result =
                    new ProjectFileOperationResult(op, Optional.empty(), true, Optional.empty());
            for (final Consumer<ProjectFileOperationResult> listener : listeners) {
                listener.accept(result);
            }
        }
    }
}
