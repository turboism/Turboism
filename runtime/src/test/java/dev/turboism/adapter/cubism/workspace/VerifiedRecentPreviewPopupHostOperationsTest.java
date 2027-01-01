package dev.turboism.adapter.cubism.workspace;

import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.panelResolver;
import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.projectChain;
import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.recentMenu;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.PanelHost;
import dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.ProjectHost;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class VerifiedRecentPreviewPopupHostOperationsTest {
    private static final byte[] PNG = java.util.Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    @Test
    void contributeInstallsMenuListenerAndItemHandlersOnTheVerifiedChain() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-popup", ".cmo3");
        final JMenu menu = recentMenu(recent);
        final ClassLoader loader = getClass().getClassLoader();
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        ProjectHost.setRoot(null);

        final VerifiedRecentPreviewPopupHostOperations popup =
                new VerifiedRecentPreviewPopupHostOperations(panelResolver("5.3.02", loader));
        final Registration first = popup.contribute(renderer("popup-renderer", PNG));
        final Registration second = popup.contribute(renderer("popup-renderer-2", PNG));
        try {
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(1, menu.getMenuListeners().length, "the Recent menu must carry one MenuListener");
            final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
            assertTrue(item.getMouseListeners().length >= 1, "items must track mouse hover");
            assertTrue(item.getChangeListeners().length >= 1, "items must track selection state");
            assertTrue(item.getActionListeners().length >= 1, "items must hide the popup on click");

            // A second contribution must not install a second listener chain.
            assertEquals(1, menu.getMenuListeners().length);
            assertEquals(2, popup.rendererCountForTest());
        } finally {
            second.close();
            first.close();
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    @Test
    void selectionChangeReconcilesAMenuBuiltAfterContribution() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-late", ".cmo3");
        final JMenu menu = recentMenu(recent);
        final AtomicBoolean rendered = new AtomicBoolean(false);
        PanelHost.setRoot(null);

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(summary -> {
            rendered.set(true);
            return Optional.of(new RecentPreviewContent(summary.id(), PanelView.text(summary.displayName())));
        });
        SwingUtilities.invokeAndWait(() -> {});

        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager()
                .setSelectedPath(new MenuElement[] {menu, menu.getPopupMenu(), item}));
        SwingUtilities.invokeAndWait(() -> {});

        assertTrue(rendered.get(), "the selected path must reconcile and render the late-built menu");
        assertTrue(item.getMouseListeners().length >= 1, "the late-built item must be bound");

        registration.close();
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
    }

    @Test
    void doesNotShowPopupForAnimationProjectItems() throws Exception {
        final Path animation = Files.createTempFile("recent-preview-animation", ".can3");
        final JMenu menu = recentMenu(animation);
        final AtomicBoolean rendered = new AtomicBoolean(false);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        ProjectHost.setRoot(null);

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(summary -> {
            rendered.set(true);
            return Optional.of(new RecentPreviewContent(summary.id(), PanelView.text(summary.displayName())));
        });
        try {
            final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
            SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager()
                    .setSelectedPath(new MenuElement[] {menu, menu.getPopupMenu(), item}));
            SwingUtilities.invokeAndWait(() -> {});
            assertFalse(rendered.get(), "animation projects must not invoke the hover popup renderer");
            assertNull(popup.activePopupForTest(), "animation projects must not open a floating popup");
        } finally {
            registration.close();
            SwingUtilities.invokeAndWait(
                    () -> MenuSelectionManager.defaultManager().clearSelectedPath());
            Files.deleteIfExists(animation);
        }
    }

    @Test
    void renderLocaleIsResolvedLazilyFromTheSuppliedSource() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger resolutions = new java.util.concurrent.atomic.AtomicInteger();
        final Path recent = Files.createTempFile("recent-preview-locale", ".cmo3");
        final JMenu menu = recentMenu(recent);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()),
                () -> {
                    resolutions.incrementAndGet();
                    return java.util.Locale.ENGLISH;
                },
                ignored -> {});
        assertEquals(0, resolutions.get(), "the render locale must not be resolved at construction");

        final Registration registration = popup.contribute(
                summary -> Optional.of(new RecentPreviewContent(summary.id(), PanelView.text(summary.displayName()))));
        final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager()
                .setSelectedPath(new MenuElement[] {menu, menu.getPopupMenu(), item}));
        SwingUtilities.invokeAndWait(() -> {});
        try {
            assertTrue(resolutions.get() > 0, "the popup render path must resolve the locale from the supplied source");
        } finally {
            registration.close();
            SwingUtilities.invokeAndWait(
                    () -> MenuSelectionManager.defaultManager().clearSelectedPath());
        }
    }

    @Test
    void selectionChangeRebindsAReplacedRecentMenu() throws Exception {
        final Path firstPath = Files.createTempFile("recent-preview-first", ".cmo3");
        final Path replacementPath = Files.createTempFile("recent-preview-replacement", ".cmo3");
        final JMenu first = recentMenu(firstPath);
        final JMenu replacement = recentMenu(replacementPath);
        final AtomicBoolean replacementRendered = new AtomicBoolean(false);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(first));

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(summary -> {
            replacementRendered.set(
                    summary.displayName().equals(replacementPath.getFileName().toString()));
            return Optional.of(new RecentPreviewContent(summary.id(), PanelView.text(summary.displayName())));
        });
        SwingUtilities.invokeAndWait(() -> {});
        final JMenuItem firstItem = (JMenuItem) first.getMenuComponents()[0];
        final int firstMouseListeners = firstItem.getMouseListeners().length;

        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(replacement));
        final JMenuItem replacementItem = (JMenuItem) replacement.getMenuComponents()[0];
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager()
                .setSelectedPath(new MenuElement[] {replacement, replacement.getPopupMenu(), replacementItem}));
        SwingUtilities.invokeAndWait(() -> {});

        assertTrue(replacementRendered.get(), "the replacement menu item must render");
        assertTrue(replacementItem.getMouseListeners().length >= 1, "replacement items must be bound");
        assertTrue(
                firstItem.getMouseListeners().length < firstMouseListeners,
                "listeners owned by the bridge must be removed from replaced items");

        registration.close();
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
    }

    @Test
    void closingLastRegistrationUnbindsTheCurrentMenu() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-close", ".cmo3");
        final JMenu menu = recentMenu(recent);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
        final java.util.Set<javax.swing.event.MenuListener> baseMenuListeners = identitySet(menu.getMenuListeners());
        final java.util.Set<java.awt.event.MouseListener> baseMouseListeners = identitySet(item.getMouseListeners());

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(renderer("popup-renderer", PNG));
        SwingUtilities.invokeAndWait(() -> assertTrue(
                popup.ownsBindingForTest(menu, item), "the bridge must own the current menu and item binding"));
        assertFalse(
                baseMenuListeners.containsAll(identitySet(menu.getMenuListeners())),
                "the bridge must add a menu listener");
        assertFalse(
                baseMouseListeners.containsAll(identitySet(item.getMouseListeners())),
                "the bridge must add an item mouse listener");

        registration.close();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(
                    popup.ownsBindingForTest(menu, item),
                    "closing the bridge must release the current menu and item binding");
            assertFalse(popup.trackingInstalledForTest(), "closing the bridge must release all EDT-owned tracking");
        });
        assertEquals(baseMenuListeners, identitySet(menu.getMenuListeners()));
        assertEquals(baseMouseListeners, identitySet(item.getMouseListeners()));
    }

    private static <T> java.util.Set<T> identitySet(final T[] values) {
        final java.util.Set<T> result = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Collections.addAll(result, values);
        return result;
    }

    @Test
    void contributionClosedBeforeEdtInstallationDoesNotLeakTracking() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-race", ".cmo3");
        final JMenu menu = recentMenu(recent);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(renderer("popup-renderer", PNG));
        registration.close();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(popup.trackingInstalledForTest(), "closing before installation must leave no bridge tracking");
        });

        assertEquals(0, popup.rendererCountForTest());
    }

    @Test
    void rendererReceivesOpaqueIdentityWithoutAbsolutePath() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-private", ".cmo3");
        final JMenu menu = recentMenu(recent);
        final java.util.concurrent.atomic.AtomicReference<dev.turboism.sdk.cubism.recentfile.RecentFileSummary>
                observed = new java.util.concurrent.atomic.AtomicReference<>();
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));

        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        final Registration registration = popup.contribute(summary -> {
            observed.set(summary);
            return Optional.of(new RecentPreviewContent(summary.id(), PanelView.text(summary.displayName())));
        });
        final JMenuItem item = (JMenuItem) menu.getMenuComponents()[0];
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager()
                .setSelectedPath(new MenuElement[] {menu, menu.getPopupMenu(), item}));
        SwingUtilities.invokeAndWait(() -> {});

        assertNotNull(observed.get());
        assertTrue(
                observed.get().path().isEmpty(),
                "popup contribution permission must not disclose an absolute recent-file path");
        registration.close();
        SwingUtilities.invokeAndWait(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
    }

    @Test
    void themedPanelRendersRendererContentIncludingImageNodes() {
        final PanelView view = PanelView.column(PanelView.image(PNG, "thumbnail"), PanelView.text("model.cmo3"));
        final JPanel panel = VerifiedRecentPreviewPopupHostOperations.themedPanel(view);
        assertNotNull(findNamed(panel, "panel-image"), "the Image node must render as an image label");
        assertTrue(findLabels(panel) >= 1, "text nodes must render as labels");
    }

    @Test
    void recycledPopupMatchesPanelPreferredHeight() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing a real popup requires a display");

        final JFrame frame = new JFrame();
        final JMenuItem item = new JMenuItem("model.cmo3");
        frame.getContentPane().add(item);
        SwingUtilities.invokeAndWait(() -> {
            frame.setSize(320, 240);
            frame.setLocation(40, 40);
            frame.setVisible(true);
        });
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JPanel warmup = VerifiedRecentPreviewPopupHostOperations.themedPanel(
                        PanelView.column(PanelView.text("warmup.cmo3"), PanelView.text("Loading preview...")));
                final Popup first = PopupFactory.getSharedInstance().getPopup(item, warmup, 500, 500);
                first.show();
                first.hide();

                final JPanel preview = VerifiedRecentPreviewPopupHostOperations.themedPanel(PanelView.column(
                        PanelView.scaledImage(PNG, "model.cmo3", 150, 150),
                        PanelView.text("long-model-preview-file-name.cmo3"),
                        PanelView.text("2026-10-22 13:38:58")));
                final java.awt.Dimension expected = preview.getPreferredSize();
                final Popup second = PopupFactory.getSharedInstance().getPopup(item, preview, 500, 500);
                second.show();
                try {
                    assertEquals(expected, preview.getSize());
                } finally {
                    second.hide();
                }
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void popupShowsOnHoverAndHidesOnLeaveAndClick() throws Exception {
        Assumptions.assumeFalse(
                GraphicsEnvironment.isHeadless(),
                "showing a real popup requires a display; covered by the real-host rerun");

        final Path recent = Files.createTempFile("recent-preview-popup", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final JFrame frame = new JFrame();
        final JMenu recentMenu = new JMenu("Recent Files");
        final JMenuItem item = new JMenuItem(recent.toString());
        item.setActionCommand(recent.toString());
        recentMenu.add(item);
        final JMenu fileMenu = new JMenu("File");
        fileMenu.add(recentMenu);
        final JMenuBar bar = new JMenuBar();
        bar.add(fileMenu);
        frame.setJMenuBar(bar);
        final JMenu menu = recentMenu; // the verified chain resolves this menu peer
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        ProjectHost.setRoot(projectChain(recent));

        final AtomicBoolean rendered = new AtomicBoolean(false);
        final VerifiedRecentPreviewPopupHostOperations popup =
                new VerifiedRecentPreviewPopupHostOperations(panelResolver("5.3.02", loader));
        final Registration registration = popup.contribute(summary -> {
            rendered.set(true);
            return Optional.of(new RecentPreviewContent(
                    summary.id(),
                    PanelView.column(PanelView.image(PNG, "thumb"), PanelView.text(summary.displayName()))));
        });
        SwingUtilities.invokeAndWait(() -> {});

        final java.util.concurrent.CountDownLatch frameShowing = new java.util.concurrent.CountDownLatch(1);
        final java.awt.event.HierarchyListener frameShowingListener = event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && frame.isShowing()) {
                frameShowing.countDown();
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            frame.addHierarchyListener(frameShowingListener);
            frame.setSize(600, 400);
            frame.setLocation(40, 40);
            frame.setVisible(true);
            if (frame.isShowing()) {
                frameShowing.countDown();
            }
        });
        try {
            java.awt.Toolkit.getDefaultToolkit().sync();
            assertTrue(
                    frameShowing.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "host frame must become showing before opening recent menu popup");
            SwingUtilities.invokeAndWait(() -> recentMenu.getPopupMenu().show(frame, 20, 20));
            java.awt.Toolkit.getDefaultToolkit().sync();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(item.isShowing(), "recent menu item must be showing before dispatching hover event");
                for (var listener : item.getMouseListeners()) {
                    listener.mouseEntered(new java.awt.event.MouseEvent(
                            item,
                            java.awt.event.MouseEvent.MOUSE_ENTERED,
                            System.currentTimeMillis(),
                            0,
                            1,
                            1,
                            0,
                            false));
                }
            });
            assertTrue(rendered.get(), "the renderer must be consulted for the hovered item");
            assertNotNull(popup.activePopupForTest(), "a popup must be showing after hover");

            SwingUtilities.invokeAndWait(() -> {
                for (var listener : item.getActionListeners()) {
                    listener.actionPerformed(
                            new java.awt.event.ActionEvent(item, java.awt.event.ActionEvent.ACTION_PERFORMED, "click"));
                }
            });
            assertNull(popup.activePopupForTest(), "clicking the item must hide the popup");

            popup.refresh();
            SwingUtilities.invokeAndWait(() -> {});
            assertNull(popup.activePopupForTest(), "refresh without an active popup must be a no-op");
        } finally {
            registration.close();
            SwingUtilities.invokeAndWait(() -> {
                recentMenu.getPopupMenu().setVisible(false);
                frame.removeHierarchyListener(frameShowingListener);
                frame.dispose();
            });
        }
    }

    @Test
    void captureSuppressionPreservesTheHoverTargetUntilTheLastRestore() throws Exception {
        try (final SuppressionFixture fixture = new SuppressionFixture()) {
            fixture.hover();
            assertNotNull(fixture.popup.activePopupForTest());
            SwingUtilities.invokeAndWait(() -> {
                fixture.popup.hide();
                fixture.popup.hide();
                fixture.popup.refresh();
            });
            assertNull(fixture.popup.activePopupForTest());
            SwingUtilities.invokeAndWait(fixture.popup::restore);
            assertNull(fixture.popup.activePopupForTest());
            SwingUtilities.invokeAndWait(fixture.popup::restore);
            assertNotNull(fixture.popup.activePopupForTest());
            fixture.ready.set(true);
            SwingUtilities.invokeAndWait(fixture.popup::refresh);
            assertTrue(((JLabel) fixture.contents.getComponent(0)).getText().contains("ready"));
        }
    }

    @Test
    void leavingTheItemDuringCapturePreventsPopupResurrection() throws Exception {
        try (final SuppressionFixture fixture = new SuppressionFixture()) {
            fixture.hover();
            SwingUtilities.invokeAndWait(() -> {
                fixture.popup.hide();
                fixture.item.setArmed(false);
                fixture.popup.restore();
                fixture.popup.refresh();
            });
            assertNull(fixture.popup.activePopupForTest());
            assertNull(fixture.popup.activePopupMenuForTest());
        }
    }

    @Test
    void changingTheHoveredItemDuringCaptureRestoresOnlyTheNewTarget() throws Exception {
        try (final SuppressionFixture fixture = new SuppressionFixture()) {
            final JMenuItem next = new JMenuItem();
            next.setActionCommand(fixture.recent.toString());
            SwingUtilities.invokeAndWait(() -> fixture.menu.add(next));
            SwingUtilities.invokeAndWait(() -> {});
            fixture.hover();
            SwingUtilities.invokeAndWait(() -> {
                fixture.popup.hide();
                fixture.item.setArmed(false);
                next.setArmed(true);
                fixture.popup.restore();
            });
            assertNotNull(fixture.popup.activePopupForTest());
            assertEquals(
                    next, fixture.popup.activePopupMenuForTest().getClientProperty("turboism.recentPreviewActiveItem"));
        }
    }

    @Test
    void disablingDuringCapturePreventsPopupResurrection() throws Exception {
        try (final SuppressionFixture fixture = new SuppressionFixture()) {
            fixture.hover();
            SwingUtilities.invokeAndWait(() -> {
                fixture.popup.hide();
                fixture.registration.close();
                fixture.popup.restore();
            });
            assertNull(fixture.popup.activePopupForTest());
            assertEquals(0, fixture.popup.rendererCountForTest());
        }
    }

    @Test
    void closingTheRegistrationRemovesTheRendererAndHidesThePopup() throws Exception {
        final Path recent = Files.createTempFile("recent-preview-popup", ".cmo3");
        final JMenu menu = recentMenu(recent);
        PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
        ProjectHost.setRoot(null);
        final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));

        final Registration registration = popup.contribute(renderer("popup-renderer", PNG));
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, popup.rendererCountForTest());
        registration.close();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(0, popup.rendererCountForTest());
    }

    private static final class SuppressionFixture implements AutoCloseable {
        private final PopupFactory originalFactory = PopupFactory.getSharedInstance();
        private final Path recent = Files.createTempFile("recent-preview-suppression", ".cmo3");
        private final JMenu menu = recentMenu(recent);
        private final JMenuItem item = (JMenuItem) menu.getMenuComponent(0);
        private final AtomicBoolean ready = new AtomicBoolean();
        private final VerifiedRecentPreviewPopupHostOperations popup = new VerifiedRecentPreviewPopupHostOperations(
                panelResolver("5.3.02", getClass().getClassLoader()));
        private final Registration registration;
        private Container contents;

        private SuppressionFixture() throws Exception {
            PanelHost.setRoot(RecentPreviewHostFixture.panelChain(menu));
            PopupFactory.setSharedInstance(new PopupFactory() {
                @Override
                public Popup getPopup(final Component owner, final Component content, final int left, final int top) {
                    contents = (Container) content;
                    return new Popup() {
                        @Override
                        public void show() {}

                        @Override
                        public void hide() {}
                    };
                }
            });
            registration = popup.contribute(summary -> Optional.of(
                    new RecentPreviewContent(summary.id(), PanelView.text(ready.get() ? "ready" : "loading"))));
            SwingUtilities.invokeAndWait(() -> {});
        }

        private void hover() throws Exception {
            SwingUtilities.invokeAndWait(() -> item.setArmed(true));
            assertNotNull(popup.activePopupForTest());
        }

        @Override
        public void close() throws Exception {
            try {
                registration.close();
                SwingUtilities.invokeAndWait(() -> {});
            } finally {
                PopupFactory.setSharedInstance(originalFactory);
                Files.deleteIfExists(recent);
            }
        }
    }

    @Test
    void isDarkModeDelegatesToTurboismThemeTokens() {
        final Object lafPanel = javax.swing.UIManager.getLookAndFeelDefaults().get("Panel.background");
        final Object previousPanel = javax.swing.UIManager.get("Panel.background");
        final Object restorePanel = java.util.Objects.equals(previousPanel, lafPanel) ? null : previousPanel;
        try {
            javax.swing.UIManager.put("Panel.background", new java.awt.Color(28, 30, 34));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode());

            javax.swing.UIManager.put("Panel.background", new java.awt.Color(246, 247, 249));
            assertFalse(VerifiedRecentPreviewPopupHostOperations.isDarkMode());

            javax.swing.UIManager.put("Panel.background", new java.awt.Color(127, 127, 127));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode());

            javax.swing.UIManager.put("Panel.background", new java.awt.Color(128, 128, 128));
            assertFalse(VerifiedRecentPreviewPopupHostOperations.isDarkMode());
        } finally {
            javax.swing.UIManager.put("Panel.background", restorePanel);
        }
    }

    @Test
    void isDarkModeFallsBackToLegacyDarkLookAndFeelNameHeuristic() {
        final Object lafPanel = javax.swing.UIManager.getLookAndFeelDefaults().get("Panel.background");
        final Object previousPanel = javax.swing.UIManager.get("Panel.background");
        final Object restorePanel = java.util.Objects.equals(previousPanel, lafPanel) ? null : previousPanel;
        try {
            javax.swing.UIManager.put("Panel.background", new java.awt.Color(246, 247, 249));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("ThirdParty Dark")));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("Darcula")));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("Darcular")));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("Moonlight")));
            assertTrue(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("Tokyo Night")));
            assertFalse(VerifiedRecentPreviewPopupHostOperations.isDarkMode(new NamedLookAndFeel("ThirdParty Light")));
            assertFalse(VerifiedRecentPreviewPopupHostOperations.isDarkMode(null));
        } finally {
            javax.swing.UIManager.put("Panel.background", restorePanel);
        }
    }

    private static final class NamedLookAndFeel extends javax.swing.LookAndFeel {
        private final String name;

        private NamedLookAndFeel(final String name) {
            this.name = name;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getID() {
            return name;
        }

        @Override
        public String getDescription() {
            return name;
        }

        @Override
        public boolean isNativeLookAndFeel() {
            return false;
        }

        @Override
        public boolean isSupportedLookAndFeel() {
            return true;
        }

        @Override
        public javax.swing.UIDefaults getDefaults() {
            return new javax.swing.UIDefaults();
        }
    }

    private static RecentPreviewRenderer renderer(final String text, final byte[] png) {
        return summary -> Optional.of(new RecentPreviewContent(
                summary.id(), PanelView.column(PanelView.image(png, "thumb"), PanelView.text(text))));
    }

    private static Component findNamed(final Container root, final String name) {
        if (name.equals(root.getName())) return root;
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested) {
                final Component found = findNamed(nested, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int findLabels(final Container root) {
        int count = root instanceof JLabel ? 1 : 0;
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested) {
                count += findLabels(nested);
            }
        }
        return count;
    }
}
