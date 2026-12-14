package dev.turboism.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class PaletteFlyoutHostTest {

    @Test
    void sharedFlyoutReusesDialogAndRestoresBorrowedPalettesWithLiveFilterState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");

        final JFrame[] ownerHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Test Owner");
                ownerHolder[0] = owner;
                owner.setSize(400, 300);
                final JButton anchorA = new JButton("A");
                final JButton anchorB = new JButton("B");
                final JPanel dockBoxA = new JPanel(new BorderLayout());
                final JPanel dockBoxB = new JPanel(new BorderLayout());

                final JPanel deformerContent = new JPanel(new BorderLayout());
                final JTextField filterBox = new JTextField("initial");
                deformerContent.add(filterBox, BorderLayout.NORTH);
                dockBoxA.add(deformerContent, BorderLayout.CENTER);

                final JPanel partsContent = new JPanel(new BorderLayout());
                dockBoxB.add(partsContent, BorderLayout.CENTER);

                final JPanel root = new JPanel(new BorderLayout());
                root.add(anchorA, BorderLayout.NORTH);
                root.add(anchorB, BorderLayout.SOUTH);
                root.add(dockBoxA, BorderLayout.WEST);
                root.add(dockBoxB, BorderLayout.EAST);
                owner.setContentPane(root);
                owner.setVisible(true);

                final VerticalToolbarFlyout.SharedHost sharedHost = new VerticalToolbarFlyout.SharedHost();
                try {
                    final AtomicInteger releasedA = new AtomicInteger();
                    final Object tokenA = sharedHost.show(
                            new FlyoutAnchor(anchorA, true),
                            "Deformer",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            releasedA::incrementAndGet);
                    final JDialog firstDialog = sharedHost.dialogForTest();
                    assertNotNull(firstDialog);
                    assertTrue(sharedHost.isActive(tokenA));

                    final Object tokenB = sharedHost.show(
                            new FlyoutAnchor(anchorB, true),
                            "Parts",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            null);
                    assertSame(firstDialog, sharedHost.dialogForTest(), "flyout dialog must be reused");
                    assertEquals(1, releasedA.get(), "previous occupant must be released on switch");
                    assertTrue(sharedHost.isActive(tokenB));
                    sharedHost.close(tokenB);
                } finally {
                    sharedHost.dispose();
                }

                final VerifiedEmbeddedPanelHostOperations ops = new VerifiedEmbeddedPanelHostOperations(
                        DockTreeTraversalTest.resolver(), dev.turboism.ui.action.EditorUiActionRouter.unavailable());
                final Registration first =
                        ops.mountBorrowedPalette(new FlyoutAnchor(anchorA, true), "Deformer", deformerContent);
                assertFalse(deformerContent.getParent() == dockBoxA, "content should be borrowed into flyout");
                filterBox.setText("eye");

                final Registration second =
                        ops.mountBorrowedPalette(new FlyoutAnchor(anchorB, true), "Parts", partsContent);
                assertSame(dockBoxA, deformerContent.getParent(), "switching tabs must restore previous palette");
                assertEquals("eye", filterBox.getText(), "filter box state must stay synchronized");
                assertFalse(partsContent.getParent() == dockBoxB, "second palette should now be in flyout");

                // Simulate Cubism reclaiming the palette when the user clicks its native dock tab.
                dockBoxB.add(partsContent, BorderLayout.CENTER);
                assertSame(dockBoxB, partsContent.getParent());

                // Verify CardLayout dock with sibling Log tab never reveals Log while Deformer is borrowed.
                final CardLayout cardLayout = new CardLayout();
                final JPanel cardDock = new JPanel(cardLayout);
                final JPanel cardDeformer = new JPanel();
                final JPanel cardLog = new JPanel();
                cardDock.add(cardDeformer, "deformer");
                cardDock.add(cardLog, "log");
                cardLayout.show(cardDock, "deformer");
                root.add(cardDock, BorderLayout.CENTER);
                root.revalidate();

                final Registration cardBorrow = ops.mountBorrowedPalette(
                        new FlyoutAnchor(anchorA, true),
                        "Deformer",
                        cardDeformer,
                        "deformer",
                        () -> cardLayout.show(cardDock, "deformer"));
                assertFalse(cardLog.isVisible(), "sibling Log card must not bleed into Deformer tab");
                cardBorrow.close();
                assertSame(cardDock, cardDeformer.getParent(), "Deformer card must return to CardLayout dock");
                assertTrue(cardDeformer.isVisible(), "Deformer card must be visible after restore");
                assertFalse(cardLog.isVisible(), "sibling Log card must stay hidden after restore");

                // Switching to Log and back to Deformer by its original card key must continue to work.
                cardLayout.show(cardDock, "log");
                assertTrue(cardLog.isVisible());
                assertFalse(cardDeformer.isVisible());
                cardLayout.show(cardDock, "deformer");
                assertTrue(cardDeformer.isVisible(), "original CardLayout key must remain bound after restore");
                assertFalse(cardLog.isVisible());

                second.close();
                first.close();
                ops.invalidateHost();

                // Verify expanded multi-tab dock mode hides icon strip, switches tabs, and restores on collapse.
                final dev.turboism.ui.toolbar.RightDockPanel rightDock = new dev.turboism.ui.toolbar.RightDockPanel();
                final JPanel dockedAnchorA = new JPanel();
                final JPanel dockedAnchorB = new JPanel();
                rightDock.stripSlots().add(dockedAnchorA);
                rightDock.stripSlots().add(dockedAnchorB);
                rightDock.registerTab(new dev.turboism.ui.toolbar.RightDockPanel.TabEntry(
                        "tab.a", "Deformer", dockedAnchorA, () -> {}));
                rightDock.registerTab(
                        new dev.turboism.ui.toolbar.RightDockPanel.TabEntry("tab.b", "Parts", dockedAnchorB, () -> {}));
                assertEquals(2, rightDock.tabCount());
                root.add(rightDock, BorderLayout.EAST);
                root.revalidate();

                final VerticalToolbarFlyout.SharedHost dockHost = new VerticalToolbarFlyout.SharedHost();
                try {
                    final JPanel inlineA = new JPanel();
                    final JPanel inlineB = new JPanel();
                    final AtomicInteger dockReleasedA = new AtomicInteger();
                    final AtomicInteger dockReleasedB = new AtomicInteger();
                    final Object floatingToken = dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            inlineA,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedA::incrementAndGet);
                    assertFalse(rightDock.isExpanded());
                    assertTrue(dockHost.dialogForTest().isVisible());

                    // Expanding transfers the active floating panel into the docked multi-tab pane.
                    rightDock.expand();
                    assertTrue(rightDock.isExpanded());
                    assertTrue(rightDock.hasMountedContent());
                    assertFalse(dockHost.dialogForTest().isVisible());
                    assertEquals(0, dockReleasedA.get(), "expanding must preserve active panel without releasing");
                    assertTrue(dockHost.isActive(floatingToken));

                    // Switching while expanded replaces docked content without opening a floating dialog.
                    final Object expandedTokenB = dockHost.show(
                            new FlyoutAnchor(dockedAnchorB, true),
                            "Parts",
                            inlineB,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedB::incrementAndGet);
                    assertEquals(1, dockReleasedA.get(), "switching while expanded must release previous panel");
                    assertTrue(dockHost.isActive(expandedTokenB));
                    assertTrue(rightDock.hasMountedContent());
                    assertFalse(dockHost.dialogForTest().isVisible());

                    // Collapsing releases the docked panel and restores icon-strip mode.
                    rightDock.collapse();
                    assertFalse(rightDock.isExpanded());
                    assertFalse(rightDock.hasMountedContent());
                    assertEquals(1, dockReleasedB.get(), "collapsing must release docked panel");
                } finally {
                    dockHost.dispose();
                }
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }
}
