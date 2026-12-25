package dev.turboism.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RightDockPanelTest {

    @TempDir
    Path tempDir;

    @Test
    void declaresNoTimerFields() {
        for (final Field field : RightDockPanel.class.getDeclaredFields()) {
            assertFalse(
                    javax.swing.Timer.class.isAssignableFrom(field.getType())
                            || java.util.Timer.class.isAssignableFrom(field.getType()),
                    "RightDockPanel must not retain any Timer field: " + field.getName());
        }
    }

    @Test
    void expandAndCollapseConvergeImmediatelyWithSingleParentRevalidate() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        final Path layoutFile = tempDir.resolve("right-dock-layout.properties");
        final AtomicInteger parentRevalidates = new AtomicInteger();
        final List<Boolean> modeEvents = new ArrayList<>();
        final AtomicInteger tabTriggers = new AtomicInteger();

        final JFrame[] frameHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final RightDockPanel dock = RightDockPanel.forLayoutFileForTest(layoutFile);
                dock.setModeChangeHandler(modeEvents::add);
                final JButton anchor = new JButton("P");
                dock.registerTab(
                        new RightDockPanel.TabEntry("tab.parts", "Parts", anchor, tabTriggers::incrementAndGet));

                final JPanel parent = new JPanel(new BorderLayout()) {
                    @Override
                    public void revalidate() {
                        parentRevalidates.incrementAndGet();
                        super.revalidate();
                    }
                };
                parent.add(new JLabel("canvas"), BorderLayout.CENTER);
                parent.add(dock, BorderLayout.EAST);

                final JFrame frame = new JFrame("RightDockPanelTest");
                frame.setContentPane(parent);
                frame.setSize(640, 400);
                frame.setVisible(true);
                frameHolder[0] = frame;

                assertFalse(dock.isExpanded());
                assertEquals(RightDockPanel.STRIP_WIDTH, dock.getPreferredSize().width);

                parentRevalidates.set(0);
                dock.expand();
                assertTrue(dock.isExpanded());
                assertEquals(RightDockPanel.DEFAULT_EXPANDED_WIDTH, dock.getPreferredSize().width);
                assertEquals(
                        1,
                        parentRevalidates.get(),
                        "Expanding the dock must trigger a single parent revalidate, not a multi-frame animation loop");
                assertEquals(List.of(true), modeEvents);

                dock.mountContent(new JLabel("Parts content"));
                parentRevalidates.set(0);
                dock.collapse();
                assertFalse(dock.isExpanded());
                assertEquals(RightDockPanel.STRIP_WIDTH, dock.getPreferredSize().width);
                assertEquals(
                        1,
                        parentRevalidates.get(),
                        "Collapsing the dock must trigger a single parent revalidate, not a multi-frame animation loop");
                assertEquals(List.of(true, false), modeEvents);
            });
        } finally {
            if (frameHolder[0] != null) {
                SwingUtilities.invokeAndWait(frameHolder[0]::dispose);
            }
        }
    }
}
