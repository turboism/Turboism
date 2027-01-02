package dev.turboism.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.ui.host.SharedViewStateAdapter;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class PaletteFlyoutHostTest {

    private static final int OWNER_X = 20;
    private static final int OWNER_Y = 20;
    private static final int EXPANDED_OWNER_WIDTH = 600;
    private static final int EXPANDED_OWNER_HEIGHT = 700;
    private static final int MIN_RIGHT_DOCK_HEIGHT = 500;
    private static final long GEOMETRY_SETTLE_TIMEOUT_MILLIS = 2_000L;
    private static final long GEOMETRY_POLL_INTERVAL_MILLIS = 20L;
    private static final int GEOMETRY_STABLE_CHECKS = 3;

    @Test
    void sharedFlyoutSupportsConcurrentFloatingWindowsAndSinglePaneExpandedDock() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");

        final JFrame[] ownerHolder = new JFrame[1];
        final dev.turboism.ui.toolbar.RightDockPanel[] rightDockHolder = new dev.turboism.ui.toolbar.RightDockPanel[1];
        final JPanel[] dockedAnchorAHolder = new JPanel[1];
        final JPanel[] dockedAnchorBHolder = new JPanel[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Test Owner");
                ownerHolder[0] = owner;
                // Positions and sizes owner before mapping so Openbox settles full height before flyout stacking.
                owner.setLocation(OWNER_X, OWNER_Y);
                owner.setSize(EXPANDED_OWNER_WIDTH, EXPANDED_OWNER_HEIGHT);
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
                owner.setLocation(OWNER_X, OWNER_Y);
                owner.setSize(EXPANDED_OWNER_WIDTH, EXPANDED_OWNER_HEIGHT);
                root.add(rightDock, BorderLayout.EAST);
                owner.validate();
                rightDock.layoutIconStripNow();
                rightDockHolder[0] = rightDock;
                dockedAnchorAHolder[0] = dockedAnchorA;
                dockedAnchorBHolder[0] = dockedAnchorB;
            });

            awaitRightDockGeometry(ownerHolder[0], rightDockHolder[0]);

            final VerticalToolbarFlyout.SharedHost[] dockHostHolder = new VerticalToolbarFlyout.SharedHost[1];
            final Object[] floatingTokenAHolder = new Object[1];
            final Object[] floatingTokenBHolder = new Object[1];
            final JDialog[] dockDialogAHolder = new JDialog[1];
            final JDialog[] dockDialogBHolder = new JDialog[1];
            final AtomicInteger dockReleasedA = new AtomicInteger();
            final AtomicInteger dockReleasedB = new AtomicInteger();
            final AtomicInteger dockReleasedC = new AtomicInteger();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final dev.turboism.ui.toolbar.RightDockPanel rightDock = rightDockHolder[0];
                    final JPanel dockedAnchorA = dockedAnchorAHolder[0];
                    final JPanel dockedAnchorB = dockedAnchorBHolder[0];
                    rightDock.layoutIconStripNow();

                    final VerticalToolbarFlyout.SharedHost dockHost = new VerticalToolbarFlyout.SharedHost();
                    dockHostHolder[0] = dockHost;
                    final JPanel inlineA = new JPanel();
                    final Object floatingTokenA = dockHost.show(
                            new FlyoutAnchor(dockedAnchorA, true),
                            "Deformer",
                            inlineA,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedA::incrementAndGet);
                    floatingTokenAHolder[0] = floatingTokenA;
                    dockDialogAHolder[0] = dockHost.dialogForTest(floatingTokenA);
                });

                // Waits for Openbox to finish delivering dialogA's initial Map/ConfigureNotify before dialogB resizes
                // it during relayout.
                awaitDialogGeometrySettled(dockDialogAHolder[0]);

                SwingUtilities.invokeAndWait(() -> {
                    final JPanel dockedAnchorB = dockedAnchorBHolder[0];
                    final VerticalToolbarFlyout.SharedHost dockHost = dockHostHolder[0];
                    final JPanel inlineB = new JPanel();
                    final Object floatingTokenB = dockHost.show(
                            new FlyoutAnchor(dockedAnchorB, true),
                            "Parts",
                            inlineB,
                            VerticalToolbarFlyout.PALETTE_SIZE,
                            dockReleasedB::incrementAndGet);
                    floatingTokenBHolder[0] = floatingTokenB;
                    dockDialogBHolder[0] = dockHost.dialogForTest(floatingTokenB);
                });

                awaitStackedFlyoutGeometry(dockDialogAHolder[0], dockDialogBHolder[0], dockedAnchorBHolder[0]);

                SwingUtilities.invokeAndWait(() -> {
                    final dev.turboism.ui.toolbar.RightDockPanel rightDock = rightDockHolder[0];
                    final JPanel dockedAnchorA = dockedAnchorAHolder[0];
                    final JPanel dockedAnchorB = dockedAnchorBHolder[0];
                    final VerticalToolbarFlyout.SharedHost dockHost = dockHostHolder[0];
                    final Object floatingTokenB = floatingTokenBHolder[0];
                    final JDialog dockDialogA = dockDialogAHolder[0];
                    final JDialog dockDialogB = dockDialogBHolder[0];
                    final JPanel inlineC = new JPanel();
                    assertFalse(rightDock.isExpanded());
                    assertEquals(2, dockHost.openFloatingCountForTest());
                    assertTrue(dockDialogA.isVisible());
                    assertTrue(dockDialogB.isVisible());
                    final java.awt.Rectangle boundsA = dockDialogA.getBounds();
                    final java.awt.Rectangle boundsB = dockDialogB.getBounds();
                    final Point anchorBLoc = dockedAnchorB.getLocationOnScreen();
                    assertTrue(
                            boundsB.y >= boundsA.y + boundsA.height,
                            () -> "stacked floating flyouts must not overlap vertically: A="
                                    + boundsA
                                    + ", B="
                                    + boundsB
                                    + ", dockHeight="
                                    + rightDock.getHeight()
                                    + ", owner="
                                    + ownerHolder[0].getBounds());
                    assertTrue(
                            anchorBLoc.y >= boundsA.y + boundsA.height,
                            () -> "lower icon button must shift below the upper open flyout: anchorB="
                                    + anchorBLoc
                                    + ", A="
                                    + boundsA
                                    + ", dockHeight="
                                    + rightDock.getHeight());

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
                });
            } finally {
                if (dockHostHolder[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dockHostHolder[0].dispose());
                }
            }
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void nativeParameterPaletteIsDistinguishedFromCustomTabs() {
        assertTrue(VerifiedEmbeddedPanelHostOperations.isNativeParameterPalette("com.live2d.Param"));
        assertFalse(VerifiedEmbeddedPanelHostOperations.isNativeParameterPalette("turboism:demo:Param"));
        assertFalse(VerifiedEmbeddedPanelHostOperations.isNativeParameterPalette("com.live2d.Deformer"));
        assertEquals(
                dev.turboism.sdk.ui.PaletteTabInfo.Kind.PARTS,
                VerifiedEmbeddedPanelHostOperations.paletteKind("com.live2d.Parts"));
        assertEquals(
                dev.turboism.sdk.ui.PaletteTabInfo.Kind.DEFORMER,
                VerifiedEmbeddedPanelHostOperations.paletteKind("com.live2d.Deformer"));
        assertEquals(
                dev.turboism.sdk.ui.PaletteTabInfo.Kind.CUSTOM,
                VerifiedEmbeddedPanelHostOperations.paletteKind("turboism:demo:Panel"));
    }

    @Test
    void nativePaletteFlyoutMountsSharedPortalAndRestoresDockOnClose() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");
        final JFrame[] ownerHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Shared Portal Flyout Owner");
                ownerHolder[0] = owner;
                owner.setSize(500, 400);
                final JButton anchor = new JButton("Parameter");
                final JPanel dockBox = new JPanel(new BorderLayout());
                final JPanel nativePalette = new JPanel(new BorderLayout());
                dockBox.add(nativePalette, BorderLayout.CENTER);
                final JPanel root = new JPanel(new BorderLayout());
                root.add(anchor, BorderLayout.NORTH);
                root.add(dockBox, BorderLayout.CENTER);
                owner.setContentPane(root);
                owner.setVisible(true);

                final VerifiedEmbeddedPanelHostOperations ops = new VerifiedEmbeddedPanelHostOperations(
                        DockTreeTraversalTest.resolver(), dev.turboism.ui.action.EditorUiActionRouter.unavailable());
                final Registration sharedReg = ops.mountNativePaletteOrBorrow(
                        new FlyoutAnchor(anchor, true),
                        "Parameter",
                        PaletteTabInfo.Kind.PARAMETER,
                        nativePalette,
                        () -> new VerifiedEmbeddedPanelHostOperations.BorrowFallback("com.live2d.Param", null));
                assertNotSame(dockBox, nativePalette.getParent(), "portal hosts the live palette across both views");
                assertTrue(
                        dockBox.getComponentCount() == 1
                                && dockBox.getComponent(0) instanceof SharedComponentPortal.SharedComponentView dockView
                                && dockView.underlyingTarget() == nativePalette,
                        "dock container must host a SharedComponentView bound to the live native palette");
                sharedReg.close();
                assertSame(dockBox, nativePalette.getParent(), "closing shared flyout must restore native widget");
                ops.invalidateHost();
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void sharedComponentPortalCoexistsMirrorsTransfersOwnershipAndHandlesConcurrency() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");

        final JFrame[] ownerHolder = new JFrame[1];
        try {
            final AtomicReference<SharedComponentPortal> portalRef = new AtomicReference<>();
            final AtomicReference<SharedComponentPortal.SharedComponentView> flyoutViewRef = new AtomicReference<>();
            final AtomicReference<JPanel> dockCardHolder = new AtomicReference<>();
            final AtomicReference<JPanel> targetHolder = new AtomicReference<>();
            final AtomicReference<CardLayout> cardLayoutHolder = new AtomicReference<>();
            final AtomicInteger buttonClicks = new AtomicInteger();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Shared Portal Test");
                ownerHolder[0] = owner;
                owner.setSize(520, 320);

                final CardLayout cardLayout = new CardLayout();
                cardLayoutHolder.set(cardLayout);
                final JPanel dockCard = new JPanel(cardLayout);
                dockCardHolder.set(dockCard);

                final JPanel target = new JPanel(new BorderLayout());
                target.setBackground(new java.awt.Color(0x22, 0x88, 0xCC));
                target.setOpaque(true);
                final JButton actionButton = new JButton("Toggle Link");
                actionButton.setBackground(new java.awt.Color(0xCC, 0x44, 0x22));
                actionButton.setOpaque(true);
                actionButton.addActionListener(ignored -> buttonClicks.incrementAndGet());
                target.add(actionButton, BorderLayout.CENTER);
                targetHolder.set(target);

                final JPanel siblingTab = new JPanel();
                dockCard.add(target, "param.tab");
                dockCard.add(siblingTab, "log.tab");
                cardLayout.show(dockCard, "param.tab");

                final JPanel flyoutHost = new JPanel(new BorderLayout());
                final JPanel root = new JPanel(new java.awt.GridLayout(1, 2));
                root.add(dockCard);
                root.add(flyoutHost);
                owner.setContentPane(root);
                owner.setVisible(true);
                owner.validate();

                final SharedComponentPortal portal = SharedComponentPortal.attach(target, "param.tab", null, null);
                portalRef.set(portal);
                final SharedComponentPortal.SharedComponentView dockView = portal.dockView();
                assertNotNull(dockView);
                assertSame(dockCard, dockView.getParent(), "dock view must replace target inside CardLayout");
                assertTrue(dockView.isVisible());
                assertFalse(siblingTab.isVisible());

                final SharedComponentPortal.SharedComponentView flyoutView = portal.openSecondaryView();
                flyoutViewRef.set(flyoutView);
                flyoutHost.add(flyoutView, BorderLayout.CENTER);
                owner.validate();

                assertSame(target, dockView.underlyingTarget());
                assertSame(target, flyoutView.underlyingTarget());
                assertSame(flyoutView, portal.activeView(), "new secondary view becomes active owner");
                assertSame(flyoutView, target.getParent());
                assertTrue(dockView.isVisible(), "dock view remains visible alongside flyout");

                // Passive dock view paints live target pixels while flyout owns target.
                final java.awt.image.BufferedImage snapshot = new java.awt.image.BufferedImage(
                        Math.max(1, dockView.getWidth()),
                        Math.max(1, dockView.getHeight()),
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);
                final java.awt.Graphics2D g2 = snapshot.createGraphics();
                try {
                    dockView.paint(g2);
                } finally {
                    g2.dispose();
                }
                final int centerRgb = snapshot.getRGB(snapshot.getWidth() / 2, snapshot.getHeight() / 2);
                assertNotSame(0, centerRgb);

                // Hovering with a mouse button held down must not steal ownership mid-drag.
                dockView.dispatchEvent(new java.awt.event.MouseEvent(
                        dockView,
                        java.awt.event.MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        10,
                        10,
                        0,
                        false));
                assertSame(flyoutView, portal.activeView(), "drag-hover must not steal active ownership");

                // Clicking passive dock view transfers ownership and delivers the first click without swallowing.
                final int clickX = dockView.getWidth() / 2;
                final int clickY = dockView.getHeight() / 2;
                dockView.dispatchEvent(new java.awt.event.MouseEvent(
                        dockView,
                        java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        clickX,
                        clickY,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                dockView.dispatchEvent(new java.awt.event.MouseEvent(
                        dockView,
                        java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        clickX,
                        clickY,
                        1,
                        false,
                        java.awt.event.MouseEvent.BUTTON1));
                assertSame(dockView, portal.activeView(), "click on passive dock view must transfer ownership");
                assertSame(dockView, target.getParent());
                assertEquals(1, buttonClicks.get(), "first click on passive view must reach internal button");
            });

            // Concurrent off-EDT close calls must not deadlock or fail.
            final Thread closerA = new Thread(() -> portalRef.get().closeSecondaryView(flyoutViewRef.get()));
            final Thread closerB = new Thread(() -> portalRef.get().restoreAndClose());
            closerA.start();
            closerB.start();
            closerA.join(5_000L);
            closerB.join(5_000L);

            SwingUtilities.invokeAndWait(() -> {
                assertTrue(portalRef.get().isClosed());
                assertSame(dockCardHolder.get(), targetHolder.get().getParent());
                assertTrue(targetHolder.get().isVisible());
                cardLayoutHolder.get().show(dockCardHolder.get(), "log.tab");
                assertFalse(targetHolder.get().isVisible());
                cardLayoutHolder.get().show(dockCardHolder.get(), "param.tab");
                assertTrue(targetHolder.get().isVisible(), "original CardLayout key must stay bound after restore");
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void sharedComponentPortalKeepsViewSizesIndependentAndScrollSyncOptional() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");

        final JFrame[] ownerHolder = new JFrame[1];
        try {
            final AtomicReference<SharedComponentPortal> portalRef = new AtomicReference<>();
            final AtomicReference<SharedComponentPortal.SharedComponentView> dockViewRef = new AtomicReference<>();
            final AtomicReference<SharedComponentPortal.SharedComponentView> flyoutViewRef = new AtomicReference<>();
            final AtomicReference<JScrollPane> scrollRef = new AtomicReference<>();
            final List<Integer> layoutWidths = new CopyOnWriteArrayList<>();
            final List<Integer> scrollOffsets = new CopyOnWriteArrayList<>();
            final List<String> viewStatesApplied = new CopyOnWriteArrayList<>();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame("Shared Portal Size and Scroll");
                ownerHolder[0] = frame;
                frame.setSize(700, 320);

                final JPanel dockHost = new JPanel(new BorderLayout());
                dockHost.setPreferredSize(new Dimension(220, 280));
                final JPanel flyoutHost = new JPanel(new BorderLayout());
                final JPanel root = new JPanel(new BorderLayout());
                root.add(dockHost, BorderLayout.WEST);
                root.add(flyoutHost, BorderLayout.CENTER);
                frame.setContentPane(root);

                final JScrollPane scroll = new JScrollPane();
                scroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
                scrollRef.set(scroll);
                final ScrollProbePanel content = new ScrollProbePanel(scroll, layoutWidths, scrollOffsets);
                scroll.setViewportView(content);

                final JPanel target = new JPanel(new BorderLayout());
                target.putClientProperty("filter", "dock");
                target.add(scroll, BorderLayout.CENTER);
                dockHost.add(target, BorderLayout.CENTER);

                frame.setVisible(true);
                frame.validate();

                final SharedViewStateAdapter filterAdapter = new SharedViewStateAdapter() {
                    @Override
                    public Object captureViewState(final JComponent component) {
                        return component.getClientProperty("filter");
                    }

                    @Override
                    public void applyViewState(final JComponent component, final Object state) {
                        viewStatesApplied.add(String.valueOf(state));
                        component.putClientProperty("filter", state);
                    }
                };
                final SharedComponentPortal portal =
                        SharedComponentPortal.attach(target, null, null, null, false, filterAdapter);
                portalRef.set(portal);
                final SharedComponentPortal.SharedComponentView dockView = portal.dockView();
                dockViewRef.set(dockView);
                final SharedComponentPortal.SharedComponentView flyoutView = portal.openSecondaryView(false, null);
                flyoutViewRef.set(flyoutView);
                flyoutHost.add(flyoutView, BorderLayout.CENTER);
                frame.validate();

                layoutWidths.clear();
                paintToImage(flyoutView);
                final int flyoutContentWidth = layoutWidths.stream().reduce(0, Math::max);
                layoutWidths.clear();
                paintToImage(dockView);
                final int dockContentWidth = layoutWidths.stream().reduce(0, Math::max);
                assertTrue(flyoutContentWidth > dockContentWidth + 40, "each view must lay out at its own width");
                assertEquals(flyoutView.getWidth(), target.getWidth(), "passive painting must restore target width");

                // Independent scroll positions when synchronization is disabled.
                scroll.getViewport().setViewPosition(new Point(0, 120));
                scrollOffsets.clear();
                paintToImage(dockView);
                assertEquals(List.of(0), scrollOffsets, "passive dock must paint its own scroll position");
                assertEquals(120, scroll.getViewport().getViewPosition().y, "active scroll must be restored");

                portal.activate(dockView);
                assertEquals(0, scroll.getViewport().getViewPosition().y, "dock keeps its own scroll state");
                scroll.getViewport().setViewPosition(new Point(0, 60));
                portal.activate(flyoutView);
                assertEquals(120, scroll.getViewport().getViewPosition().y, "flyout keeps its own scroll state");

                scroll.getViewport().setViewPosition(new Point(0, 150));
                scrollOffsets.clear();
                paintToImage(dockView);
                assertEquals(List.of(60), scrollOffsets, "passive dock keeps independent scroll offset");
                assertEquals(
                        150, scroll.getViewport().getViewPosition().y, "active scroll restored after mirror paint");

                // Enabling scroll synchronization shares the live position across views.
                portal.setScrollSyncPosition(true);
                portal.activate(dockView);
                assertEquals(150, scroll.getViewport().getViewPosition().y, "sync keeps live scroll position");
                scroll.getViewport().setViewPosition(new Point(0, 200));
                scrollOffsets.clear();
                paintToImage(flyoutView);
                assertEquals(List.of(200), scrollOffsets, "passive flyout mirrors shared scroll position");
                assertEquals(200, scroll.getViewport().getViewPosition().y);

                // Per-view filter content stays isolated while passive views render their own state.
                portal.setScrollSyncPosition(false);
                portal.activate(flyoutView);
                target.putClientProperty("filter", "flyout");
                viewStatesApplied.clear();
                paintToImage(dockView);
                assertEquals(List.of("dock", "flyout"), viewStatesApplied);
                assertEquals("flyout", target.getClientProperty("filter"));
                target.putClientProperty("filter", "flyout-typed");
                portal.activate(dockView);
                assertEquals("dock", target.getClientProperty("filter"));
                target.putClientProperty("filter", "dock-typed");
                portal.activate(flyoutView);
                assertEquals("flyout-typed", target.getClientProperty("filter"));

                portal.restoreAndClose();
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void sharedComponentPortalIsolatesSelectionSilentlyValidatesNestedScrollPanesAndClosesAdapter() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires Swing windowing");

        final JFrame[] ownerHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame("Shared Portal Selection and Cleanup");
                ownerHolder[0] = frame;
                frame.setSize(640, 320);

                final JPanel dockHost = new JPanel(new BorderLayout());
                dockHost.setPreferredSize(new Dimension(280, 280));
                final JPanel flyoutHost = new JPanel(new BorderLayout());
                final JPanel root = new JPanel(new BorderLayout());
                root.add(dockHost, BorderLayout.WEST);
                root.add(flyoutHost, BorderLayout.CENTER);
                frame.setContentPane(root);

                final List<Integer> observedPaintedSelection = new CopyOnWriteArrayList<>();
                final AtomicInteger selectionEvents = new AtomicInteger();
                final javax.swing.JList<String> list = new javax.swing.JList<>(new String[] {"A", "B", "C"}) {
                    @Override
                    protected void paintComponent(final java.awt.Graphics graphics) {
                        observedPaintedSelection.add(getSelectedIndex());
                        super.paintComponent(graphics);
                    }
                };
                list.setSelectedIndex(0);
                list.addListSelectionListener(event -> selectionEvents.incrementAndGet());

                final JPanel rowA = new JPanel();
                rowA.setPreferredSize(new Dimension(120, 24));
                final JPanel rowB = new JPanel();
                rowB.setPreferredSize(new Dimension(120, 24));
                final JPanel rowsPanel = new JPanel();
                rowsPanel.setLayout(new javax.swing.BoxLayout(rowsPanel, javax.swing.BoxLayout.Y_AXIS));
                rowsPanel.add(rowA);
                rowsPanel.add(rowB);
                final List<Boolean> scrollValidDuringPaint = new CopyOnWriteArrayList<>();
                final JScrollPane nestedScroll = new JScrollPane(rowsPanel) {
                    @Override
                    public void paint(final java.awt.Graphics graphics) {
                        scrollValidDuringPaint.add(isValid());
                        super.paint(graphics);
                    }
                };

                final JPanel target = new JPanel(new BorderLayout());
                target.add(list, BorderLayout.WEST);
                target.add(nestedScroll, BorderLayout.CENTER);
                dockHost.add(target, BorderLayout.CENTER);
                frame.setVisible(true);
                frame.validate();

                final AtomicInteger adapterClosed = new AtomicInteger();
                final AtomicReference<String> currentFilter = new AtomicReference<>("");
                final SharedViewStateAdapter adapter = new SharedViewStateAdapter() {
                    @Override
                    public Object captureViewState(final JComponent component) {
                        return currentFilter.get();
                    }

                    @Override
                    public void applyViewState(final JComponent component, final Object state) {
                        final String keyword = String.valueOf(state);
                        currentFilter.set(keyword);
                        rowB.setVisible(keyword.isEmpty());
                        rowsPanel.revalidate();
                    }

                    @Override
                    public void closeViewStateAdapter(final JComponent component) {
                        adapterClosed.incrementAndGet();
                    }
                };

                final SharedComponentPortal portal =
                        SharedComponentPortal.attach(target, null, null, null, false, false, adapter);
                final SharedComponentPortal.SharedComponentView dockView = portal.dockView();
                final SharedComponentPortal.SharedComponentView flyoutView =
                        portal.openSecondaryView(false, false, null);
                flyoutHost.add(flyoutView, BorderLayout.CENTER);
                frame.validate();

                // Select index 2 in flyout while dock keeps index 0; passive mirror paints index 0 silently.
                list.setSelectedIndex(2);
                currentFilter.set("only-a");
                rowB.setVisible(false);
                rowsPanel.revalidate();
                selectionEvents.set(0);
                observedPaintedSelection.clear();
                scrollValidDuringPaint.clear();
                paintToImage(dockView);
                assertEquals(List.of(0), observedPaintedSelection, "passive dock must paint its own selection");
                assertEquals(2, list.getSelectedIndex(), "live flyout selection must be restored");
                assertEquals(0, selectionEvents.get(), "passive mirror paint must not fire selection listeners");
                assertEquals(
                        List.of(Boolean.TRUE),
                        scrollValidDuringPaint,
                        "nested JScrollPane validate root must be validated before passive mirror paint");

                // Enabling syncSelection shares live selection across views.
                portal.setSyncSelection(true);
                observedPaintedSelection.clear();
                paintToImage(dockView);
                assertEquals(List.of(2), observedPaintedSelection, "synced selection must mirror live index");

                portal.restoreAndClose();
                assertEquals(1, adapterClosed.get(), "closing portal must release view-state adapter once");
                assertEquals("", currentFilter.get(), "closing portal must restore dock view state");
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void sharedComponentPortalIsolatesTreeAndFolderExpansionAndUsesSnapshotForNonTransientAdapter() throws Exception {
        final JFrame[] ownerHolder = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = new JFrame();
                ownerHolder[0] = frame;
                frame.setLayout(new BorderLayout());
                frame.setSize(640, 320);

                final JPanel dockHost = new JPanel(new BorderLayout());
                dockHost.setPreferredSize(new Dimension(320, 320));
                final JPanel flyoutHost = new JPanel(new BorderLayout());
                flyoutHost.setPreferredSize(new Dimension(320, 320));
                frame.add(dockHost, BorderLayout.WEST);
                frame.add(flyoutHost, BorderLayout.EAST);

                final javax.swing.tree.DefaultMutableTreeNode rootNode =
                        new javax.swing.tree.DefaultMutableTreeNode("Root");
                final javax.swing.tree.DefaultMutableTreeNode groupA =
                        new javax.swing.tree.DefaultMutableTreeNode("GroupA");
                groupA.add(new javax.swing.tree.DefaultMutableTreeNode("LeafA"));
                rootNode.add(groupA);
                final javax.swing.tree.TreePath groupAPath =
                        new javax.swing.tree.TreePath(new Object[] {rootNode, groupA});
                final List<Boolean> observedTreeExpanded = new CopyOnWriteArrayList<>();
                final List<Integer> observedTreeRows = new CopyOnWriteArrayList<>();
                final AtomicInteger expansionEvents = new AtomicInteger();
                final javax.swing.JTree tree = new javax.swing.JTree(new javax.swing.tree.DefaultTreeModel(rootNode)) {
                    @Override
                    public void paint(final java.awt.Graphics graphics) {
                        observedTreeExpanded.add(isExpanded(groupAPath));
                        observedTreeRows.add(getRowCount());
                        super.paint(graphics);
                    }
                };
                tree.setRootVisible(false);
                tree.setShowsRootHandles(true);
                tree.collapsePath(groupAPath);
                assertEquals(1, tree.getRowCount(), "collapsed root-hidden tree must start with 1 visible row");
                tree.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener() {
                    @Override
                    public void treeExpanded(final javax.swing.event.TreeExpansionEvent event) {
                        expansionEvents.incrementAndGet();
                    }

                    @Override
                    public void treeCollapsed(final javax.swing.event.TreeExpansionEvent event) {
                        expansionEvents.incrementAndGet();
                    }
                });

                final javax.swing.Icon closedIcon = new javax.swing.ImageIcon();
                final javax.swing.Icon openIcon = new javax.swing.ImageIcon();
                final javax.swing.border.Border closedBorder = javax.swing.BorderFactory.createEmptyBorder(1, 1, 1, 1);
                final javax.swing.border.Border openBorder = javax.swing.BorderFactory.createEmptyBorder(2, 2, 2, 2);
                final javax.swing.JButton folderBtn = new javax.swing.JButton(closedIcon);
                final JPanel folderHeader = new JPanel(new BorderLayout());
                folderHeader.add(folderBtn, BorderLayout.WEST);
                final List<Boolean> observedFolderVisible = new CopyOnWriteArrayList<>();
                final JPanel folderBody = new JPanel();
                folderBody.setVisible(false);
                final JPanel foldingPane = new JPanel(new BorderLayout()) {
                    @Override
                    public void paint(final java.awt.Graphics graphics) {
                        observedFolderVisible.add(folderBody.isVisible());
                        super.paint(graphics);
                    }
                };
                foldingPane.putClientProperty(SharedComponentExpansionState.FOLDING_PANE_MARKER_PROPERTY, Boolean.TRUE);
                foldingPane.setBorder(closedBorder);
                foldingPane.add(folderHeader, BorderLayout.NORTH);
                foldingPane.add(folderBody, BorderLayout.CENTER);

                final JPanel target = new JPanel(new BorderLayout());
                target.add(tree, BorderLayout.CENTER);
                target.add(foldingPane, BorderLayout.SOUTH);
                dockHost.add(target, BorderLayout.CENTER);
                frame.setVisible(true);
                frame.validate();

                final AtomicReference<String> nativeSearch = new AtomicReference<>("");
                final AtomicInteger transientApplyCalls = new AtomicInteger();
                final SharedViewStateAdapter nonTransientAdapter = new SharedViewStateAdapter() {
                    @Override
                    public boolean supportsTransientMirror() {
                        return false;
                    }

                    @Override
                    public Object captureViewState(final JComponent component) {
                        return nativeSearch.get();
                    }

                    @Override
                    public void applyViewState(final JComponent component, final Object state) {
                        nativeSearch.set(String.valueOf(state));
                    }

                    @Override
                    public void applyTransientViewState(final JComponent component, final Object state) {
                        transientApplyCalls.incrementAndGet();
                    }
                };

                final SharedComponentPortal portal = SharedComponentPortal.attach(
                        target, null, null, null, false, false, false, nonTransientAdapter);
                final SharedComponentPortal.SharedComponentView dockView = portal.dockView();
                final SharedComponentPortal.SharedComponentView flyoutView =
                        portal.openSecondaryView(false, false, false, null);
                flyoutHost.add(flyoutView, BorderLayout.CENTER);
                frame.validate();

                // Expand tree & folder in flyout while dock stays collapsed (same nativeSearch => live mirror).
                tree.expandPath(groupAPath);
                folderBody.setVisible(true);
                foldingPane.setBorder(openBorder);
                folderBtn.setIcon(openIcon);
                expansionEvents.set(0);
                observedTreeExpanded.clear();
                observedTreeRows.clear();
                observedFolderVisible.clear();
                paintToImage(dockView);
                assertEquals(List.of(Boolean.FALSE), observedTreeExpanded, "dock mirror must keep tree collapsed");
                assertEquals(
                        List.of(1),
                        observedTreeRows,
                        "dock mirror must update BasicTreeUI row layout to 1 collapsed row");
                assertEquals(List.of(Boolean.FALSE), observedFolderVisible, "dock mirror must keep folder collapsed");
                assertTrue(tree.isExpanded(groupAPath), "flyout must keep tree expanded after dock mirror paint");
                assertEquals(2, tree.getRowCount(), "flyout must keep 2 expanded rows after dock mirror paint");
                assertTrue(folderBody.isVisible(), "flyout must keep folder expanded after dock mirror paint");
                assertSame(openIcon, folderBtn.getIcon(), "flyout folder icon must be restored");
                assertEquals(0, expansionEvents.get(), "passive mirror paint must not fire tree expansion listeners");

                // Enabling syncExpandState shares expansion across both views.
                portal.setSyncExpandState(true);
                observedTreeExpanded.clear();
                observedTreeRows.clear();
                observedFolderVisible.clear();
                paintToImage(dockView);
                assertEquals(
                        List.of(Boolean.TRUE), observedTreeExpanded, "synced expand state must mirror expanded tree");
                assertEquals(List.of(2), observedTreeRows, "synced expand state must mirror 2 expanded rows");
                assertEquals(
                        List.of(Boolean.TRUE),
                        observedFolderVisible,
                        "synced expand state must mirror expanded folder");

                // When native search diverges on a non-transient adapter, dock paints its cached snapshot without
                // rebuilding.
                portal.setSyncExpandState(false);
                nativeSearch.set("eye");
                observedTreeExpanded.clear();
                transientApplyCalls.set(0);
                paintToImage(dockView);
                assertEquals(
                        0, transientApplyCalls.get(), "non-transient adapter must never run transient apply on paint");
                assertTrue(
                        observedTreeExpanded.isEmpty(),
                        "divergent non-transient passive view must paint cached snapshot without touching live target");

                portal.restoreAndClose();
                assertFalse(tree.isExpanded(groupAPath), "closing portal must restore dock collapsed tree state");
                assertFalse(folderBody.isVisible(), "closing portal must restore dock collapsed folder state");
                assertSame(closedIcon, folderBtn.getIcon(), "closing portal must restore dock folder icon");
                assertEquals("", nativeSearch.get(), "closing portal must restore dock native search state");
            });
        } finally {
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    @Test
    void sharedComponentViewFreezesCursorAcrossTransientTargetRelayout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JPanel dockHost = new JPanel(new BorderLayout());
            final JPanel flyoutHost = new JPanel(new BorderLayout());
            final JButton rightAction = new JButton("×");
            rightAction.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            final JPanel target = new JPanel(null) {
                @Override
                public void doLayout() {
                    rightAction.setBounds(Math.max(0, getWidth() - 30), 0, 30, getHeight());
                }
            };
            target.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
            target.add(rightAction);
            dockHost.add(target, BorderLayout.CENTER);
            dockHost.setSize(320, 40);
            dockHost.doLayout();

            final SharedComponentPortal portal = SharedComponentPortal.attach(target, null, null, null);
            final SharedComponentPortal.SharedComponentView flyoutView = portal.openSecondaryView();
            flyoutHost.add(flyoutView, BorderLayout.CENTER);
            flyoutHost.setSize(180, 40);
            flyoutHost.doLayout();
            flyoutView.doLayout();
            target.doLayout();

            final int hoverX = 165;
            final int hoverY = 20;
            assertEquals(
                    java.awt.Cursor.HAND_CURSOR,
                    SwingUtilities.getDeepestComponentAt(flyoutView, hoverX, hoverY)
                            .getCursor()
                            .getType(),
                    "live hit-test over right action must report hand cursor");

            assertTrue(flyoutView.freezeCursorAt(hoverX, hoverY));
            try {
                // Simulate passive mirror relayout widening target so rightAction moves away from hoverX.
                target.setBounds(0, 0, 320, 40);
                target.doLayout();
                assertEquals(
                        java.awt.Cursor.HAND_CURSOR,
                        SwingUtilities.getDeepestComponentAt(flyoutView, hoverX, hoverY)
                                .getCursor()
                                .getType(),
                        "cursor shield must preserve hand cursor during transient mirror relayout");
            } finally {
                target.setBounds(0, 0, 180, 40);
                target.doLayout();
                flyoutView.unfreezeCursor();
            }

            assertSame(
                    rightAction,
                    SwingUtilities.getDeepestComponentAt(flyoutView, hoverX, hoverY),
                    "unfreezing cursor shield must restore live component hit-testing");
            portal.restoreAndClose();
        });
    }

    private static void paintToImage(final JComponent component) {
        final BufferedImage image = new BufferedImage(
                Math.max(1, component.getWidth()), Math.max(1, component.getHeight()), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            component.paint(graphics);
        } finally {
            graphics.dispose();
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
        final VerticalToolbarFlyout.SharedHost[] hostHolder = new VerticalToolbarFlyout.SharedHost[1];
        final JButton[] anchorHolder = new JButton[1];
        final JPanel[] headerHolder = new JPanel[1];
        final Object[] firstTokenHolder = new Object[1];
        final JDialog[] firstDialogHolder = new JDialog[1];
        final java.awt.Rectangle[] expectedMovedBoundsHolder = new java.awt.Rectangle[1];
        final Object[] reopenedTokenHolder = new Object[1];
        final JDialog[] reopenedDialogHolder = new JDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Bounds Test Owner");
                ownerHolder[0] = owner;
                owner.setSize(400, 300);
                final JButton anchor = new JButton("Deformer");
                anchor.setName("palette.deformer");
                anchorHolder[0] = anchor;
                owner.getContentPane().add(anchor);
                owner.setVisible(true);

                final VerticalToolbarFlyout.SharedHost host = new VerticalToolbarFlyout.SharedHost(store);
                hostHolder[0] = host;
                final JPanel content = new JPanel(new BorderLayout());
                final JPanel header = new JPanel();
                header.putClientProperty(VerticalToolbarFlyout.FLYOUT_HEADER_PROPERTY, Boolean.TRUE);
                content.add(header, BorderLayout.NORTH);
                headerHolder[0] = header;

                // Opening reads previously persisted bounds before displaying the dialog.
                final Object firstToken = host.show(
                        new FlyoutAnchor(anchor, true), "Deformer", content, VerticalToolbarFlyout.PALETTE_SIZE, null);
                firstTokenHolder[0] = firstToken;
                final JDialog firstDialog = host.dialogForTest(firstToken);
                assertNotNull(firstDialog);
                firstDialogHolder[0] = firstDialog;
            });

            awaitDialogGeometrySettled(firstDialogHolder[0]);

            SwingUtilities.invokeAndWait(() -> {
                final VerticalToolbarFlyout.SharedHost host = hostHolder[0];
                final JButton anchor = anchorHolder[0];
                final JPanel header = headerHolder[0];
                final JDialog firstDialog = firstDialogHolder[0];
                assertEquals(410, firstDialog.getWidth());
                assertEquals(520, firstDialog.getHeight());

                // Simulate dragging the header and releasing to persist the new location.
                final int dragDeltaX = 40;
                final int dragDeltaY = 30;
                final java.awt.Rectangle beforeDrag = firstDialog.getBounds();
                final java.awt.Rectangle expectedMovedBounds = new java.awt.Rectangle(
                        beforeDrag.x + dragDeltaX, beforeDrag.y + dragDeltaY, beforeDrag.width, beforeDrag.height);
                expectedMovedBoundsHolder[0] = expectedMovedBounds;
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
                host.close(firstTokenHolder[0]);
                final Object reopenedToken = host.show(
                        new FlyoutAnchor(anchor, true),
                        "Deformer",
                        new JPanel(),
                        VerticalToolbarFlyout.PALETTE_SIZE,
                        null);
                reopenedTokenHolder[0] = reopenedToken;
                final JDialog reopenedDialog = host.dialogForTest(reopenedToken);
                assertNotNull(reopenedDialog);
                reopenedDialogHolder[0] = reopenedDialog;
            });

            awaitDialogGeometrySettled(reopenedDialogHolder[0]);

            SwingUtilities.invokeAndWait(() -> {
                assertEquals(expectedMovedBoundsHolder[0], reopenedDialogHolder[0].getBounds());
                hostHolder[0].close(reopenedTokenHolder[0]);
            });
        } finally {
            if (hostHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> hostHolder[0].dispose());
            }
            if (ownerHolder[0] != null) {
                SwingUtilities.invokeAndWait(() -> ownerHolder[0].dispose());
            }
        }
    }

    private static void awaitRightDockGeometry(
            final JFrame owner, final dev.turboism.ui.toolbar.RightDockPanel rightDock) throws Exception {
        final long deadlineNanos = System.nanoTime() + GEOMETRY_SETTLE_TIMEOUT_MILLIS * 1_000_000L;
        java.awt.Rectangle previousOwnerBounds = null;
        java.awt.Rectangle previousDockScreenBounds = null;
        int stableChecks = 0;
        while (System.nanoTime() < deadlineNanos) {
            Toolkit.getDefaultToolkit().sync();
            final java.awt.Rectangle[] snapshot = new java.awt.Rectangle[2];
            SwingUtilities.invokeAndWait(() -> {
                owner.validate();
                if (rightDock.isShowing() && rightDock.getHeight() >= MIN_RIGHT_DOCK_HEIGHT) {
                    final Point dockOnScreen = rightDock.getLocationOnScreen();
                    snapshot[0] = owner.getBounds();
                    snapshot[1] = new java.awt.Rectangle(
                            dockOnScreen.x, dockOnScreen.y, rightDock.getWidth(), rightDock.getHeight());
                }
            });
            if (snapshot[0] != null
                    && snapshot[0].equals(previousOwnerBounds)
                    && snapshot[1].equals(previousDockScreenBounds)) {
                stableChecks++;
                if (stableChecks >= GEOMETRY_STABLE_CHECKS) {
                    return;
                }
            } else {
                previousOwnerBounds = snapshot[0];
                previousDockScreenBounds = snapshot[1];
                stableChecks = 0;
            }
            Thread.sleep(GEOMETRY_POLL_INTERVAL_MILLIS);
        }
    }

    private static void awaitDialogGeometrySettled(final JDialog dialog) throws Exception {
        final long deadlineNanos = System.nanoTime() + GEOMETRY_SETTLE_TIMEOUT_MILLIS * 1_000_000L;
        java.awt.Rectangle previousBounds = null;
        int stableChecks = 0;
        while (System.nanoTime() < deadlineNanos) {
            Toolkit.getDefaultToolkit().sync();
            final java.awt.Rectangle[] currentBounds = new java.awt.Rectangle[1];
            SwingUtilities.invokeAndWait(() -> {
                if (dialog.isShowing() && dialog.getWidth() > 0 && dialog.getHeight() > 0) {
                    currentBounds[0] = dialog.getBounds();
                }
            });
            if (currentBounds[0] != null && currentBounds[0].equals(previousBounds)) {
                stableChecks++;
                if (stableChecks >= GEOMETRY_STABLE_CHECKS) {
                    return;
                }
            } else {
                previousBounds = currentBounds[0];
                stableChecks = 0;
            }
            Thread.sleep(GEOMETRY_POLL_INTERVAL_MILLIS);
        }
    }

    private static void awaitStackedFlyoutGeometry(
            final JDialog upperDialog, final JDialog lowerDialog, final JComponent lowerAnchor) throws Exception {
        final long deadlineNanos = System.nanoTime() + GEOMETRY_SETTLE_TIMEOUT_MILLIS * 1_000_000L;
        java.awt.Rectangle previousUpper = null;
        java.awt.Rectangle previousLower = null;
        int stableChecks = 0;
        while (System.nanoTime() < deadlineNanos) {
            Toolkit.getDefaultToolkit().sync();
            final java.awt.Rectangle[] bounds = new java.awt.Rectangle[2];
            final boolean[] valid = new boolean[1];
            SwingUtilities.invokeAndWait(() -> {
                final java.awt.Rectangle upper = upperDialog.getBounds();
                final java.awt.Rectangle lower = lowerDialog.getBounds();
                final int upperBottom = upper.y + upper.height;
                valid[0] = upperDialog.isVisible()
                        && lowerDialog.isVisible()
                        && lower.y >= upperBottom
                        && lowerAnchor.isShowing()
                        && lowerAnchor.getLocationOnScreen().y >= upperBottom;
                bounds[0] = upper;
                bounds[1] = lower;
            });
            if (valid[0] && bounds[0].equals(previousUpper) && bounds[1].equals(previousLower)) {
                stableChecks++;
                if (stableChecks >= GEOMETRY_STABLE_CHECKS) {
                    return;
                }
            } else {
                previousUpper = valid[0] ? bounds[0] : null;
                previousLower = valid[0] ? bounds[1] : null;
                stableChecks = 0;
            }
            Thread.sleep(GEOMETRY_POLL_INTERVAL_MILLIS);
        }
    }

    private static final class ScrollProbePanel extends JPanel implements javax.swing.Scrollable {
        private final JScrollPane scroll;
        private final List<Integer> widths;
        private final List<Integer> offsets;

        ScrollProbePanel(final JScrollPane scroll, final List<Integer> widths, final List<Integer> offsets) {
            super(new BorderLayout());
            this.scroll = scroll;
            this.widths = widths;
            this.offsets = offsets;
        }

        @Override
        protected void paintComponent(final java.awt.Graphics graphics) {
            widths.add(getWidth());
            offsets.add(scroll.getViewport().getViewPosition().y);
            super.paintComponent(graphics);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 800);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(
                final java.awt.Rectangle visibleRect, final int orientation, final int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(
                final java.awt.Rectangle visibleRect, final int orientation, final int direction) {
            return 80;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
