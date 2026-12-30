package dev.turboism.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionIdentity;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.host.EditorUiFamily;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import org.junit.jupiter.api.Test;

final class HorizontalPanelStripRendererTest {

    @Test
    void rendersAndUpdatesChipButtonMenuButtonAndVariableLengthStripInPlace() {
        final List<DispatchedEvent> dispatched = new ArrayList<>();
        final BiConsumer<String, Optional<UiActionEvent>> dispatcher =
                (actionId, event) -> dispatched.add(new DispatchedEvent(actionId, event));

        final HorizontalStripView initial = new HorizontalStripView(List.of(
                new HorizontalStripView.ChipButton(
                        "chip.root",
                        "Root",
                        new UiIconRef(CubismIcon.ROTATION_DEFORMER),
                        "Select Root",
                        "ROTATION_DEFORMER:D_Root",
                        "action.select",
                        "action.focus",
                        false,
                        true),
                new HorizontalStripView.MenuButton(
                        "menu.root",
                        "\u203A",
                        null,
                        "Children",
                        List.of(
                                new HorizontalStripView.MenuItem(
                                        "WARP_DEFORMER:D_Head",
                                        "Head",
                                        new UiIconRef(CubismIcon.WARP_DEFORMER),
                                        true,
                                        true),
                                new HorizontalStripView.MenuItem(
                                        "ART_MESH:M_Eye", "Eye", new UiIconRef(CubismIcon.ART_MESH), false, true)),
                        "action.select",
                        true)));

        final JComponent rendered =
                SwingHorizontalStripRenderer.render(initial, dispatcher, (icon, disabled) -> Optional.empty(), null);
        // Strip inserts a horizontal strut between adjacent items: [chip, strut, menuBtn]
        assertEquals(3, rendered.getComponentCount());

        // Primary click dispatches action.select
        final JButton chip = assertInstanceOf(JButton.class, rendered.getComponent(0));
        chip.doClick();
        assertEquals(1, dispatched.size());
        assertEquals("action.select", dispatched.get(0).actionId());
        assertEquals(
                UiActionEvent.selection("chip.root", "ROTATION_DEFORMER:D_Root"),
                dispatched.get(0).event().orElseThrow());

        // Shift+click dispatches secondary action.focus
        chip.getActionListeners()[0].actionPerformed(
                new ActionEvent(chip, ActionEvent.ACTION_PERFORMED, "shift", ActionEvent.SHIFT_MASK));
        assertEquals(2, dispatched.size());
        assertEquals("action.focus", dispatched.get(1).actionId());

        // Right-click also dispatches secondary action.focus
        final MouseEvent rightClick = new MouseEvent(
                chip, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 4, 4, 1, false, MouseEvent.BUTTON3);
        for (final var ml : chip.getMouseListeners()) {
            ml.mousePressed(rightClick);
        }
        assertEquals(3, dispatched.size());
        assertEquals("action.focus", dispatched.get(2).actionId());

        // MenuButton popup carries configured items (index 2 after horizontal strut)
        final JButton menuBtn = assertInstanceOf(JButton.class, rendered.getComponent(2));
        final JPopupMenu popup = assertInstanceOf(JPopupMenu.class, menuBtn.getClientProperty("turboism.menuPopup"));
        assertEquals(2, popup.getComponentCount());
        final JMenuItem eyeItem = assertInstanceOf(JMenuItem.class, popup.getComponent(1));
        eyeItem.doClick();
        assertEquals(4, dispatched.size());
        assertEquals("action.select", dispatched.get(3).actionId());
        assertEquals(
                UiActionEvent.selection("menu.root", "ART_MESH:M_Eye"),
                dispatched.get(3).event().orElseThrow());

        // Variable-length update mutates the same outer container in place (2 -> 3 items)
        final HorizontalStripView expanded = new HorizontalStripView(List.of(
                new HorizontalStripView.ChipButton(
                        "chip.root",
                        "Root Renamed",
                        new UiIconRef(CubismIcon.ROTATION_DEFORMER),
                        "Select Root Renamed",
                        "ROTATION_DEFORMER:D_Root",
                        "action.select",
                        "action.focus",
                        false,
                        true),
                HorizontalStripView.Text.of("\u203A", true),
                new HorizontalStripView.ChipButton(
                        "chip.leaf",
                        "Eye",
                        new UiIconRef(CubismIcon.ART_MESH),
                        "Select Eye",
                        "ART_MESH:M_Eye",
                        "action.select",
                        "action.focus",
                        true,
                        true)));
        final JComponent updated = SwingHorizontalStripRenderer.update(
                rendered, expanded, dispatcher, (icon, disabled) -> Optional.empty(), null);
        assertSame(rendered, updated);
        // 3 items + 2 struts = 5 components
        assertEquals(5, rendered.getComponentCount());
        assertSame(chip, rendered.getComponent(0));
        assertEquals("Root Renamed", chip.getText());
    }

    @Test
    void providerReconcilesHorizontalPanelInPlaceWithoutReattaching() {
        final AtomicInteger attachCount = new AtomicInteger();
        final AtomicInteger updateCount = new AtomicInteger();
        final List<Boolean> visibilityHistory = new ArrayList<>();

        final HorizontalToolbarHostOperations fakeHost = new HorizontalToolbarHostOperations() {
            @Override
            public Registration attach(
                    final HorizontalToolbarContributionDescriptor descriptor, final Consumer<String> actionInvoker) {
                throw new AssertionError("Expected event-aware attach overload");
            }

            @Override
            public Registration attach(
                    final HorizontalToolbarContributionDescriptor descriptor,
                    final BiConsumer<String, Optional<UiActionEvent>> actionInvoker) {
                attachCount.incrementAndGet();
                visibilityHistory.add(descriptor.panelContribution().visible());
                return new UpdatableRegistration() {
                    @Override
                    public boolean update(final HorizontalToolbarContributionDescriptor next) {
                        updateCount.incrementAndGet();
                        visibilityHistory.add(next.panelContribution().visible());
                        return true;
                    }

                    @Override
                    public void close() {}
                };
            }
        };

        final EditorUiProviderAdmission admission = EditorUiProviderAdmission.admitted(
                EditorUiFamily.HORIZONTAL_TOOLBAR,
                1L,
                new EditorUiProviderAdmission.VerificationEvidence(
                        "5.3.05", 1024L, "0".repeat(64), "test.horizontal.panel"));
        final EditorUiActionRouter router = (pluginId, actionId) -> {};
        final HorizontalToolbarContributionProvider provider =
                new HorizontalToolbarContributionProvider(admission, fakeHost, router);
        assertTrue(provider.supportsIncrementalReconcile());

        final EditorUiContributionIdentity id =
                new EditorUiContributionIdentity("plugin.test", EditorUiFamily.HORIZONTAL_TOOLBAR, "strip.1");
        final HorizontalPanelContribution first = new HorizontalPanelContribution(
                "strip.1",
                new HorizontalStripView(List.of(HorizontalStripView.Text.of("A", false))),
                HorizontalToolbarContribution.HorizontalSide.TOP,
                true);
        final Registration session = provider.apply(1L, List.of(new EditorUiContribution<>(id, 0, first)));
        assertEquals(1, attachCount.get());
        assertEquals(0, updateCount.get());

        final HorizontalPanelContribution second = new HorizontalPanelContribution(
                "strip.1",
                new HorizontalStripView(
                        List.of(HorizontalStripView.Text.of("A", false), HorizontalStripView.Text.of("B", false))),
                HorizontalToolbarContribution.HorizontalSide.TOP,
                false);
        final Registration reconciled =
                provider.reconcile(1L, List.of(new EditorUiContribution<>(id, 0, second)), session);
        assertSame(session, reconciled);
        assertEquals(1, attachCount.get());
        assertEquals(1, updateCount.get());
        assertEquals(List.of(true, false), visibilityHistory);
        reconciled.close();
    }

    @Test
    void rendersBreadcrumbStripScreenshotWhenRequested() throws Exception {
        final String outPath =
                System.getProperty("canvasBreadcrumbBar.screenshot", System.getenv("CANVAS_BREADCRUMB_BAR_SCREENSHOT"));
        if (outPath == null || outPath.isBlank()) {
            return;
        }
        final BiConsumer<String, Optional<UiActionEvent>> noop = (id, ev) -> {};
        final BiFunction<UiIconRef, Boolean, Optional<Icon>> sampleIcons = (ref, disabled) -> {
            final Color color =
                    switch (ref.icon()) {
                        case ROTATION_DEFORMER -> new Color(0x4FC3F7);
                        case WARP_DEFORMER -> new Color(0x81C784);
                        case ART_MESH -> new Color(0xFFB74D);
                        default -> new Color(0xB0BEC5);
                    };
            return Optional.of(new Icon() {
                @Override
                public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
                    final Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(color);
                    if (ref.icon() == CubismIcon.ROTATION_DEFORMER) {
                        g2.drawOval(x + 2, y + 2, 10, 10);
                        g2.fillOval(x + 5, y + 5, 4, 4);
                    } else if (ref.icon() == CubismIcon.WARP_DEFORMER) {
                        g2.drawRect(x + 2, y + 2, 10, 10);
                        g2.drawLine(x + 7, y + 2, x + 7, y + 12);
                        g2.drawLine(x + 2, y + 7, x + 12, y + 7);
                    } else {
                        g2.drawPolygon(new int[] {x + 7, x + 12, x + 2}, new int[] {y + 2, y + 12, y + 12}, 3);
                    }
                    g2.dispose();
                }

                @Override
                public int getIconWidth() {
                    return 14;
                }

                @Override
                public int getIconHeight() {
                    return 14;
                }
            });
        };

        final HorizontalStripView standardBar = new HorizontalStripView(List.of(
                new HorizontalStripView.ChipButton(
                        "n0",
                        "Root Rig",
                        new UiIconRef(CubismIcon.ROTATION_DEFORMER),
                        "",
                        "R:D0",
                        "sel",
                        "foc",
                        false,
                        true),
                new HorizontalStripView.MenuButton(
                        "m0",
                        "\u203A",
                        null,
                        "",
                        List.of(new HorizontalStripView.MenuItem(
                                "W:D1", "Head Warp", new UiIconRef(CubismIcon.WARP_DEFORMER), true, true)),
                        "sel",
                        true),
                new HorizontalStripView.ChipButton(
                        "n1",
                        "Head Warp",
                        new UiIconRef(CubismIcon.WARP_DEFORMER),
                        "",
                        "W:D1",
                        "sel",
                        "foc",
                        false,
                        true),
                new HorizontalStripView.MenuButton(
                        "m1",
                        "\u203A",
                        null,
                        "",
                        List.of(new HorizontalStripView.MenuItem(
                                "A:M1", "Front Hair", new UiIconRef(CubismIcon.ART_MESH), true, true)),
                        "sel",
                        true),
                new HorizontalStripView.ChipButton(
                        "n2", "Front Hair", new UiIconRef(CubismIcon.ART_MESH), "", "A:M1", "sel", "foc", true, true)));

        final HorizontalStripView collapsedBar = new HorizontalStripView(List.of(
                new HorizontalStripView.ChipButton(
                        "c0",
                        "Root Rig",
                        new UiIconRef(CubismIcon.ROTATION_DEFORMER),
                        "",
                        "R:D0",
                        "sel",
                        "foc",
                        false,
                        true),
                new HorizontalStripView.MenuButton(
                        "cm0",
                        "\u203A",
                        null,
                        "",
                        List.of(new HorizontalStripView.MenuItem(
                                "W:D1", "Torso", new UiIconRef(CubismIcon.WARP_DEFORMER), true, true)),
                        "sel",
                        true),
                new HorizontalStripView.MenuButton(
                        "collapsed",
                        "...",
                        null,
                        "",
                        List.of(
                                new HorizontalStripView.MenuItem(
                                        "W:D1", "Torso", new UiIconRef(CubismIcon.WARP_DEFORMER), false, true),
                                new HorizontalStripView.MenuItem(
                                        "R:D2", "Neck", new UiIconRef(CubismIcon.ROTATION_DEFORMER), false, true),
                                new HorizontalStripView.MenuItem(
                                        "W:D3", "Head", new UiIconRef(CubismIcon.WARP_DEFORMER), false, true)),
                        "sel",
                        true),
                HorizontalStripView.Text.of("\u203A", true),
                new HorizontalStripView.ChipButton(
                        "c1",
                        "Eye Group",
                        new UiIconRef(CubismIcon.WARP_DEFORMER),
                        "",
                        "W:D4",
                        "sel",
                        "foc",
                        false,
                        true),
                new HorizontalStripView.MenuButton(
                        "cm1",
                        "\u203A",
                        null,
                        "",
                        List.of(new HorizontalStripView.MenuItem(
                                "A:M2", "Left Iris", new UiIconRef(CubismIcon.ART_MESH), true, true)),
                        "sel",
                        true),
                new HorizontalStripView.ChipButton(
                        "c2", "Left Iris", new UiIconRef(CubismIcon.ART_MESH), "", "A:M2", "sel", "foc", true, true),
                new HorizontalStripView.Text(" +3", true, 0.92f)));

        final JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBackground(new Color(0x2B2B2B));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        root.add(previewCard("1. Standard Deformer Path (3 levels, top canvas strip)", standardBar, noop, sampleIcons));
        root.add(Box.createVerticalStrut(14));
        root.add(previewCard(
                "2. Deep Path Collapsed (>4 levels -> [root] > [...] > [parent] > [selected] +3)",
                collapsedBar,
                noop,
                sampleIcons));

        root.setSize(new Dimension(820, 260));
        layoutRecursively(root);

        final BufferedImage img = new BufferedImage(820, 260, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = img.createGraphics();
        root.paint(g2);
        g2.dispose();
        final File out = new File(outPath);
        if (out.getParentFile() != null) {
            out.getParentFile().mkdirs();
        }
        ImageIO.write(img, "png", out);
        assertTrue(out.exists() && out.length() > 0);
    }

    private static JPanel previewCard(
            final String title,
            final HorizontalStripView stripView,
            final BiConsumer<String, Optional<UiActionEvent>> noop,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> icons) {
        final JPanel card = new JPanel(new BorderLayout(0, 6));
        card.setOpaque(false);
        final JLabel header = new JLabel(title);
        header.setForeground(new Color(0xCFD8DC));
        header.setFont(header.getFont().deriveFont(Font.BOLD, 12f));
        card.add(header, BorderLayout.NORTH);

        final JPanel canvasMock = new JPanel(new BorderLayout());
        canvasMock.setBackground(new Color(0x363636));
        canvasMock.setBorder(BorderFactory.createLineBorder(new Color(0x4F4F4F)));

        final JPanel stripHost = new JPanel(new BorderLayout());
        stripHost.setBackground(new Color(0x3C3F41));
        stripHost.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0x525252)));
        final JComponent rendered = SwingHorizontalStripRenderer.render(stripView, noop, icons, null);
        applyDarkColors(rendered);
        stripHost.add(rendered, BorderLayout.WEST);

        final JLabel canvasPlaceholder = new JLabel("OpenGL Modeling Canvas Viewport", JLabel.CENTER);
        canvasPlaceholder.setForeground(new Color(0x78909C));
        canvasPlaceholder.setPreferredSize(new Dimension(780, 44));

        canvasMock.add(stripHost, BorderLayout.NORTH);
        canvasMock.add(canvasPlaceholder, BorderLayout.CENTER);
        card.add(canvasMock, BorderLayout.CENTER);
        return card;
    }

    private static void applyDarkColors(final Component comp) {
        if (comp instanceof JComponent jc) {
            jc.setForeground(new Color(0xE0E0E0));
            if (jc instanceof JButton) {
                jc.setBackground(new Color(0x4C5052));
            }
            for (final Component child : jc.getComponents()) {
                applyDarkColors(child);
            }
        }
    }

    private static void layoutRecursively(final Component comp) {
        comp.doLayout();
        if (comp instanceof java.awt.Container container) {
            for (final Component child : container.getComponents()) {
                layoutRecursively(child);
            }
        }
    }

    private record DispatchedEvent(String actionId, Optional<UiActionEvent> event) {}
}
