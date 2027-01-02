package dev.turboism.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.ui.SwingUiTest;
import java.awt.BorderLayout;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@SwingUiTest
final class RightDockPanelTest {

    @TempDir
    Path tempDir;

    @Test
    void expandAndCollapseConvergeImmediatelyWithSingleParentLayoutUpdate() throws Exception {
        final AtomicInteger parentRevalidates = new AtomicInteger();
        final AtomicInteger triggerRuns = new AtomicInteger();
        final List<Boolean> modeChanges = new ArrayList<>();
        final JFrame[] frameHolder = new JFrame[1];

        SwingUtilities.invokeAndWait(() -> {
            final RightDockPanel dock = RightDockPanel.forLayoutFileForTest(tempDir.resolve("dock-layout.json"));
            dock.setModeChangeHandler(modeChanges::add);
            dock.registerTab(new RightDockPanel.TabEntry(
                    "tab.inspector", "Inspector", new JButton("I"), triggerRuns::incrementAndGet));

            final JPanel host = new JPanel(new BorderLayout()) {
                @Override
                public void revalidate() {
                    super.revalidate();
                    parentRevalidates.incrementAndGet();
                }
            };
            host.add(dock, BorderLayout.EAST);

            if (!GraphicsEnvironment.isHeadless()) {
                final JFrame frame = new JFrame("RightDockPanelTest");
                frame.setContentPane(host);
                frame.setSize(800, 400);
                frame.setVisible(true);
                frameHolder[0] = frame;
            }

            try {
                assertFalse(dock.isExpanded());
                assertEquals(RightDockPanel.STRIP_WIDTH, dock.getPreferredSize().width);

                parentRevalidates.set(0);
                dock.expand();
                assertTrue(dock.isExpanded());
                assertEquals(RightDockPanel.DEFAULT_EXPANDED_WIDTH, dock.getPreferredSize().width);
                assertEquals(1, parentRevalidates.get(), "expand must trigger a single parent layout update");
                assertEquals(List.of(true), modeChanges);

                dock.mountContent(new JLabel("Mounted"));
                parentRevalidates.set(0);
                triggerRuns.set(0);
                dock.collapse();
                assertFalse(dock.isExpanded());
                assertEquals(RightDockPanel.STRIP_WIDTH, dock.getPreferredSize().width);
                assertEquals(1, parentRevalidates.get(), "collapse must trigger a single parent layout update");
                assertEquals(1, triggerRuns.get(), "collapse must run active tab trigger once");
                assertEquals(List.of(true, false), modeChanges);
            } finally {
                if (frameHolder[0] != null) {
                    frameHolder[0].dispose();
                }
            }
        });
    }

    @Test
    void declaresNoSwingTimerFields() {
        for (final Field field : RightDockPanel.class.getDeclaredFields()) {
            assertFalse(
                    Timer.class.isAssignableFrom(field.getType()),
                    "RightDockPanel must not hold a javax.swing.Timer field: " + field.getName());
        }
    }
}
