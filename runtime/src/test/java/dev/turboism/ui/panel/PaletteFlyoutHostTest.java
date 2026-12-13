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
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }
}
