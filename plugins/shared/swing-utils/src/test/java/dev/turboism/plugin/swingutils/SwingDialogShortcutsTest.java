package dev.turboism.plugin.swingutils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.ui.SwingUiTest;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class SwingDialogShortcutsTest {

    private static final KeyStroke ESCAPE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);

    @Test
    void installsEscapeActionOnRootPaneContainerAndRunsCallback() {
        final JRootPane rootPane = new JRootPane();
        final RootPaneContainer container = new StubRootPaneContainer(rootPane);
        final AtomicInteger calls = new AtomicInteger();

        SwingDialogShortcuts.installEscapeToDispose(container, calls::incrementAndGet);

        final Object actionKey =
                rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE);
        assertEquals(SwingDialogShortcuts.DEFAULT_ESCAPE_ACTION_KEY, actionKey);
        final Action action = rootPane.getActionMap().get(actionKey);
        assertNotNull(action);
        action.actionPerformed(new ActionEvent(rootPane, ActionEvent.ACTION_PERFORMED, "escape"));
        assertEquals(1, calls.get());
    }

    @Test
    void installsCustomActionKeyOnRootPaneContainer() {
        final JRootPane rootPane = new JRootPane();
        final RootPaneContainer container = new StubRootPaneContainer(rootPane);
        final AtomicInteger calls = new AtomicInteger();

        SwingDialogShortcuts.installEscapeToDispose(container, "custom-cancel", calls::incrementAndGet);

        assertEquals(
                "custom-cancel",
                rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE));
        rootPane.getActionMap()
                .get("custom-cancel")
                .actionPerformed(new ActionEvent(rootPane, ActionEvent.ACTION_PERFORMED, "custom-cancel"));
        assertEquals(1, calls.get());
    }

    @Test
    void installsEscapeKeyOnComponentWithRequestedCondition() {
        final JPanel panel = new JPanel();
        final AtomicInteger calls = new AtomicInteger();

        SwingDialogShortcuts.installEscapeKey(panel, JComponent.WHEN_FOCUSED, "escape", calls::incrementAndGet);

        assertEquals("escape", panel.getInputMap(JComponent.WHEN_FOCUSED).get(ESCAPE));
        panel.getActionMap()
                .get("escape")
                .actionPerformed(new ActionEvent(panel, ActionEvent.ACTION_PERFORMED, "escape"));
        assertEquals(1, calls.get());
    }

    @Test
    void rejectsNullOrBlankArguments() {
        final JRootPane rootPane = new JRootPane();
        final RootPaneContainer container = new StubRootPaneContainer(rootPane);
        assertThrows(NullPointerException.class, () -> SwingDialogShortcuts.installEscapeToDispose((JDialog) null));
        assertThrows(
                NullPointerException.class,
                () -> SwingDialogShortcuts.installEscapeToDispose(container, (Runnable) null));
        assertThrows(
                IllegalArgumentException.class,
                () -> SwingDialogShortcuts.installEscapeToDispose(container, "   ", () -> {}));
    }

    @Test
    void disposesJDialogWhenEscapeActionFires() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display");
        final JDialog dialog = new JDialog();
        try {
            SwingDialogShortcuts.installEscapeToDispose(dialog);
            dialog.pack();
            dialog.setVisible(true);
            assertTrue(dialog.isDisplayable());
            final Object key = dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(ESCAPE);
            dialog.getRootPane()
                    .getActionMap()
                    .get(key)
                    .actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, "escape"));
            assertFalse(dialog.isDisplayable());
        } finally {
            dialog.dispose();
        }
    }

    private static final class StubRootPaneContainer implements RootPaneContainer {
        private final JRootPane rootPane;

        private StubRootPaneContainer(final JRootPane rootPane) {
            this.rootPane = rootPane;
        }

        @Override
        public JRootPane getRootPane() {
            return rootPane;
        }

        @Override
        public void setContentPane(final java.awt.Container contentPane) {
            rootPane.setContentPane(contentPane);
        }

        @Override
        public java.awt.Container getContentPane() {
            return rootPane.getContentPane();
        }

        @Override
        public void setLayeredPane(final javax.swing.JLayeredPane layeredPane) {
            rootPane.setLayeredPane(layeredPane);
        }

        @Override
        public javax.swing.JLayeredPane getLayeredPane() {
            return rootPane.getLayeredPane();
        }

        @Override
        public void setGlassPane(final java.awt.Component glassPane) {
            rootPane.setGlassPane(glassPane);
        }

        @Override
        public java.awt.Component getGlassPane() {
            return rootPane.getGlassPane();
        }
    }
}
