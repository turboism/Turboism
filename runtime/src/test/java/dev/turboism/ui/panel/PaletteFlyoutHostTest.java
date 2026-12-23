package dev.turboism.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void sharedFlyoutSupportsConcurrentFloatingWindowsAndSinglePaneExpandedDock() throws Exception {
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
                    final JDialog firstDialog = sharedHost.dialogForTest(tokenA);
                    assertNotNull(firstDialog);
                    assertTrue(sharedHost.isActive(tokenA));
                    assertEquals(1, sharedHost.openFloatingCountForTest());

                    final Object tokenB = sharedHost.show(
                            new FlyoutAnchor(anchorB, true),
                            "Parts",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            null);
                    final JDialog secondDialog = sharedHost.dialogForTest(tokenB);
                    assertNotNull(secondDialog);
                    assertNotSame(firstDialog, secondDialog, "collapsed flyouts must open independent dialogs");
                    assertEquals(0, releasedA.get(), "opening a second floating flyout must not close the first");
                    assertEquals(2, sharedHost.openFloatingCountForTest());
                    assertTrue(sharedHost.isActive(tokenA));
                    assertTrue(sharedHost.isActive(tokenB));

                    sharedHost.close(tokenA);
                    assertEquals(1, releasedA.get());
                    assertFalse(sharedHost.isActive(tokenA));
                    assertNull(sharedHost.dialogForTest(tokenA));
                    assertTrue(sharedHost.isActive(tokenB));
                    assertEquals(1, sharedHost.openFloatingCountForTest());
                    sharedHost.close(tokenB);
                    assertEquals(0, sharedHost.openFloatingCountForTest());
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
                assertFalse(deformerContent.getParent() == dockBoxA, "first palette must stay open alongside second");
                assertFalse(partsContent.getParent() == dockBoxB, "second palette should also be in its own flyout");

                first.close();
                assertSame(dockBoxA, deformerContent.getParent(), "closing first flyout must restore its palette");
                assertEquals("eye", filterBox.getText(), "filter box state must stay synchronized");
                assertFalse(partsContent.getParent() == dockBoxB, "second palette must remain open");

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
                dockedAnchorA.setPreferredSize(new java.awt.Dimension(28, 28));
                dockedAnchorA.setMaximumSize(new java.awt.Dimension(28, 28));
                dockedAnchorB.setPreferredSize(new java.awt.Dimension(28, 28));
                dockedAnchorB.setMaximumSize(new java.awt.Dimension(28, 28));
                final java.awt.Dimension gapSize =
                        new java.awt.Dimension(0, dev.turboism.ui.toolbar.RightDockPanel.DEFAULT_BUTTON_GAP);
                final javax.swing.Box.Filler spacerA = new javax.swing.Box.Filler(gapSize, gapSize, gapSize);
                final javax.swing.Box.Filler spacerB = new javax.swing.Box.Filler(gapSize, gapSize, gapSize);
                dockedAnchorA.putClientProperty(dev.turboism.ui.toolbar.RightDockPanel.ANCHOR_SPACER_PROPERTY, spacerA);
                dockedAnchorB.putClientProperty(dev.turboism.ui.toolbar.RightDockPanel.ANCHOR_SPACER_PROPERTY, spacerB);
                rightDock.stripSlots().add(dockedAnchorA);
                rightDock.stripSlots().add(spacerA);
                rightDock.stripSlots().add(dockedAnchorB);
                rightDock.stripSlots().add(spacerB);
                rightDock.registerTab(new dev.turboism.ui.toolbar.RightDockPanel.TabEntry(
                        "tab.a", "Deformer", dockedAnchorA, () -> {}));
                rightDock.registerTab(
                        new dev.turboism.ui.toolbar.RightDockPanel.TabEntry("tab.b", "Parts", dockedAnchorB, () -> {}));
                assertEquals(2, rightDock.tabCount());
                owner.setSize(600, 700);
                root.add(rightDock, BorderLayout.EAST);
                owner.validate();
                rightDock.layoutIconStripNow();

                final VerticalToolbarFlyout.SharedHost dockHost = new VerticalToolbarFlyout.SharedHost();
                try {
                    final JPanel inlineA = new JPanel();
                    final JPanel inlineB = new JPanel();
                    final JPanel inlineC = new JPanel();
                    final AtomicInteger dockReleasedA = new AtomicInteger();
                    final AtomicInteger dockReleasedB = new AtomicInteger();
                    final AtomicInteger dockReleasedC = new AtomicInteger();
                    final Object floatingTokenA = dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            inlineA,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedA::incrementAndGet);
                    final Object floatingTokenB = dockHost.show(
                            new FlyoutAnchor(dockedAnchorB, true),
                            "Parts",
                            inlineB,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedB::incrementAndGet);
                    assertFalse(rightDock.isExpanded());
                    assertEquals(2, dockHost.openFloatingCountForTest());
                    final JDialog dockDialogA = dockHost.dialogForTest(floatingTokenA);
                    final JDialog dockDialogB = dockHost.dialogForTest(floatingTokenB);
                    assertTrue(dockDialogA.isVisible());
                    assertTrue(dockDialogB.isVisible());
                    assertTrue(
                            dockDialogB.getY() >= dockDialogA.getY() + dockDialogA.getHeight(),
                            "stacked floating flyouts must not overlap vertically");
                    assertTrue(
                            dockedAnchorB.getLocationOnScreen().y >= dockDialogA.getY() + dockDialogA.getHeight(),
                            "lower icon button must shift below the upper open flyout");

                    // Expanding promotes the most recent floating panel into the dock and closes others.
                    rightDock.expand();
                    assertTrue(rightDock.isExpanded());
                    assertTrue(rightDock.hasMountedContent());
                    assertEquals(0, dockHost.openFloatingCountForTest());
                    assertEquals(1, dockReleasedA.get(), "expanding must release non-promoted floating panels");
                    assertEquals(0, dockReleasedB.get(), "expanding must preserve promoted panel without releasing");
                    assertTrue(dockHost.isActive(floatingTokenB));

                    // Switching while expanded replaces docked content without opening a floating dialog.
                    final Object expandedTokenC = dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            inlineC,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedC::incrementAndGet);
                    assertEquals(1, dockReleasedB.get(), "switching while expanded must release previous panel");
                    assertTrue(dockHost.isActive(expandedTokenC));
                    assertTrue(rightDock.hasMountedContent());
                    assertEquals(0, dockHost.openFloatingCountForTest());

                    // Collapsing releases the docked panel and restores icon-strip mode.
                    rightDock.collapse();
                    assertFalse(rightDock.isExpanded());
                    assertFalse(rightDock.hasMountedContent());
                    assertEquals(1, dockReleasedC.get(), "collapsing must release docked panel");

                    // Dismissing when no project is open closes all floating flyouts and collapses expanded dock.
                    final AtomicInteger dismissReleasedA = new AtomicInteger();
                    final AtomicInteger dismissReleasedB = new AtomicInteger();
                    dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dismissReleasedA::incrementAndGet);
                    dockHost.show(
                            new FlyoutAnchor(dockedAnchorB, true),
                            "Parts",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dismissReleasedB::incrementAndGet);
                    assertEquals(2, dockHost.openFloatingCountForTest());
                    rightDock.dismissAndCollapse();
                    assertEquals(0, dockHost.openFloatingCountForTest());
                    assertEquals(1, dismissReleasedA.get());
                    assertEquals(1, dismissReleasedB.get());

                    final AtomicInteger dismissExpandedReleased = new AtomicInteger();
                    rightDock.expand();
                    dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dismissExpandedReleased::incrementAndGet);
                    assertTrue(rightDock.isExpanded());
                    assertTrue(rightDock.hasMountedContent());
                    rightDock.dismissAndCollapse();
                    assertFalse(rightDock.isExpanded());
                    assertFalse(rightDock.hasMountedContent());
                    assertEquals(1, dismissExpandedReleased.get());

                    // Multi-group expanded mode stacks each group independently so two groups stay open simultaneously.
                    final String groupTwo = "palette.flyout.group.2";
                    final JPanel dockedAnchorGroupTwo = new JPanel();
                    rightDock.stripSlots().add(dockedAnchorGroupTwo);
                    rightDock.registerTab(new dev.turboism.ui.toolbar.RightDockPanel.TabEntry(
                            "tab.g2", "Parameter", dockedAnchorGroupTwo, () -> {}, groupTwo));
                    assertEquals(2, rightDock.groupCount());
                    rightDock.expand();
                    final AtomicInteger groupOneReleased = new AtomicInteger();
                    final AtomicInteger groupTwoReleased = new AtomicInteger();
                    final Object groupOneToken = dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            groupOneReleased::incrementAndGet);
                    final Object groupTwoToken = dockHost.show(
                            new FlyoutAnchor(dockedAnchorGroupTwo, true),
                            "Parameter",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            groupTwoReleased::incrementAndGet);
                    assertTrue(rightDock.hasMountedContent(dev.turboism.ui.toolbar.RightDockPanel.DEFAULT_GROUP_ID));
                    assertTrue(rightDock.hasMountedContent(groupTwo));
                    assertTrue(dockHost.isActive(groupOneToken));
                    assertTrue(dockHost.isActive(groupTwoToken));
                    assertEquals(0, groupOneReleased.get(), "mounting Group 2 must not release Group 1");
                    assertEquals(0, groupTwoReleased.get());

                    // Switching within Group 1 replaces only Group 1 and keeps Group 2 mounted.
                    dockHost.show(
                            new FlyoutAnchor(dockedAnchorB, true),
                            "Parts",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            null);
                    assertEquals(1, groupOneReleased.get());
                    assertEquals(0, groupTwoReleased.get(), "switching Group 1 must not release Group 2");
                    assertTrue(rightDock.hasMountedContent(groupTwo));

                    rightDock.dismissAndCollapse();
                    assertFalse(rightDock.isExpanded());
                    assertFalse(rightDock.hasMountedContent());
                    assertEquals(1, groupTwoReleased.get());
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

    @Test
    void floatingFlyoutPersistsPositionAndSizeAcrossCloseAndReopen(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir) throws Exception {
        final java.nio.file.Path storeFile = tempDir.resolve("flyout-bounds.properties");
        final FlyoutBoundsStore store = FlyoutBoundsStore.forFile(storeFile);
        final java.awt.Rectangle saved = new java.awt.Rectangle(140, 120, 410, 520);
        store.write("palette.deformer", saved);
        assertEquals(java.util.Optional.of(saved), store.read("palette.deformer"));
        assertTrue(store.read("palette.unknown").isEmpty());

        // Verify persisted expanded dock width and group split ratio restore on a fresh RightDockPanel.
        final java.nio.file.Path dockLayoutFile = tempDir.resolve("right-dock-layout.properties");
        java.nio.file.Files.writeString(dockLayoutFile, "dock.expandedWidth=460\ndock.split.default=0.3500\n");
        final dev.turboism.ui.toolbar.RightDockPanel restoredDock =
                dev.turboism.ui.toolbar.RightDockPanel.forLayoutFileForTest(dockLayoutFile);
        assertEquals(460, restoredDock.expandedWidth());

        // Verify dragging/moving a tab between groups updates group count, auto-removes empty groups, and persists.
        final JPanel tabAnchor1 = new JPanel();
        final JPanel tabAnchor2 = new JPanel();
        restoredDock.registerTab(
                new dev.turboism.ui.toolbar.RightDockPanel.TabEntry("strip.tab1", "Deformer", tabAnchor1, () -> {}));
        restoredDock.registerTab(
                new dev.turboism.ui.toolbar.RightDockPanel.TabEntry("strip.tab2", "Parameter", tabAnchor2, () -> {}));
        assertEquals(1, restoredDock.groupCount());
        restoredDock.moveTabToGroup("strip.tab2", "palette.flyout.group.2");
        assertEquals(2, restoredDock.groupCount());
        assertEquals(
                "palette.flyout.group.2",
                dev.turboism.ui.toolbar.RightDockPanel.forLayoutFileForTest(dockLayoutFile)
                        .resolvePersistedGroupId(
                                "strip.tab2", dev.turboism.ui.toolbar.RightDockPanel.DEFAULT_GROUP_ID));
        restoredDock.moveTabToGroup("strip.tab2", dev.turboism.ui.toolbar.RightDockPanel.DEFAULT_GROUP_ID);
        assertEquals(1, restoredDock.groupCount());

        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");
        final JFrame[] ownerHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Bounds Test Owner");
                ownerHolder[0] = owner;
                owner.setSize(400, 300);
                final JButton anchor = new JButton("Deformer");
                anchor.setName("palette.deformer");
                owner.getContentPane().add(anchor);
                owner.setVisible(true);

                final VerticalToolbarFlyout.SharedHost host = new VerticalToolbarFlyout.SharedHost(store);
                try {
                    final JPanel content = new JPanel(new BorderLayout());
                    final JPanel header = new JPanel();
                    header.putClientProperty(VerticalToolbarFlyout.FLYOUT_HEADER_PROPERTY, Boolean.TRUE);
                    content.add(header, BorderLayout.NORTH);

                    // Opening reads previously persisted bounds before displaying the dialog.
                    final Object firstToken = host.show(
                            new FlyoutAnchor(anchor, true),
                            "Deformer",
                            content,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            null);
                    final JDialog firstDialog = host.dialogForTest(firstToken);
                    assertNotNull(firstDialog);
                    assertEquals(410, firstDialog.getWidth());
                    assertEquals(520, firstDialog.getHeight());

                    // Simulate dragging the header and releasing to persist the new location.
                    final int dragDeltaX = 40;
                    final int dragDeltaY = 30;
                    final java.awt.Rectangle beforeDrag = firstDialog.getBounds();
                    final java.awt.Rectangle expectedMovedBounds = new java.awt.Rectangle(
                            beforeDrag.x + dragDeltaX, beforeDrag.y + dragDeltaY, beforeDrag.width, beforeDrag.height);
                    final java.awt.Point headerOnScreen = header.getLocationOnScreen();
                    final long now = System.currentTimeMillis();
                    header.dispatchEvent(new java.awt.event.MouseEvent(
                            header,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            now,
                            0,
                            10,
                            10,
                            headerOnScreen.x + 10,
                            headerOnScreen.y + 10,
                            1,
                            false,
                            java.awt.event.MouseEvent.BUTTON1));
                    header.dispatchEvent(new java.awt.event.MouseEvent(
                            header,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            now + 10,
                            0,
                            10 + dragDeltaX,
                            10 + dragDeltaY,
                            headerOnScreen.x + 10 + dragDeltaX,
                            headerOnScreen.y + 10 + dragDeltaY,
                            0,
                            false,
                            java.awt.event.MouseEvent.BUTTON1));
                    header.dispatchEvent(new java.awt.event.MouseEvent(
                            header,
                            java.awt.event.MouseEvent.MOUSE_RELEASED,
                            now + 20,
                            0,
                            10 + dragDeltaX,
                            10 + dragDeltaY,
                            headerOnScreen.x + 10 + dragDeltaX,
                            headerOnScreen.y + 10 + dragDeltaY,
                            1,
                            false,
                            java.awt.event.MouseEvent.BUTTON1));

                    assertEquals(java.util.Optional.of(expectedMovedBounds), store.read("palette.deformer"));

                    // Closing and reopening restores the newly persisted bounds.
                    host.close(firstToken);
                    final Object reopenedToken = host.show(
                            new FlyoutAnchor(anchor, true),
                            "Deformer",
                            new JPanel(),
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            null);
                    final JDialog reopenedDialog = host.dialogForTest(reopenedToken);
                    assertNotNull(reopenedDialog);
                    assertEquals(expectedMovedBounds, reopenedDialog.getBounds());
                    host.close(reopenedToken);
                } finally {
                    host.dispose();
                }
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }
}
