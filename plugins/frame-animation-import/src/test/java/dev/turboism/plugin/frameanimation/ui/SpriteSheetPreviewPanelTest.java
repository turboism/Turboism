package dev.turboism.plugin.frameanimation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.border.LineBorder;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.Test;

final class SpriteSheetPreviewPanelTest {

    @Test
    void resolvesPairedLightAndDarkPreviewColorsWithExpectedPolarity() {
        final SpriteSheetPreviewPanel.PreviewColors light = SpriteSheetPreviewPanel.resolveColors(false);
        final SpriteSheetPreviewPanel.PreviewColors dark = SpriteSheetPreviewPanel.resolveColors(true);

        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), light.canvasBackground());
        assertEquals(TurboismThemeTokens.borderColor(false), light.panelBorder());
        assertEquals(TurboismThemeTokens.textMuted(false), light.emptyText());
        assertEquals(TurboismThemeTokens.borderColor(false), light.imageFrameBorder());

        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(true), dark.canvasBackground());
        assertEquals(TurboismThemeTokens.borderColor(true), dark.panelBorder());
        assertEquals(TurboismThemeTokens.textMuted(true), dark.emptyText());
        assertEquals(TurboismThemeTokens.borderColor(true), dark.imageFrameBorder());

        assertFalse(TurboismThemeTokens.isDark(light.canvasBackground()));
        assertTrue(TurboismThemeTokens.isDark(light.emptyText()));

        assertTrue(TurboismThemeTokens.isDark(dark.canvasBackground()));
        assertFalse(TurboismThemeTokens.isDark(dark.emptyText()));
    }

    @Test
    void updatesColorsOnLiveLookAndFeelChangeAndCleansUpListener() throws Exception {
        final LookAndFeel previous = UIManager.getLookAndFeel();
        final int baselineListeners = UIManager.getPropertyChangeListeners().length;
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    UIManager.setLookAndFeel(themedLookAndFeel("SpriteLight", new Color(0xFFFFFF)));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            final SpriteSheetPreviewPanel[] holder = new SpriteSheetPreviewPanel[1];
            SwingUtilities.invokeAndWait(() -> {
                final SpriteSheetPreviewPanel panel = new SpriteSheetPreviewPanel();
                panel.setSize(340, 240);
                panel.addNotify();
                holder[0] = panel;
                assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), panel.getBackground());
                assertEquals(
                        TurboismThemeTokens.borderColor(false),
                        assertInstanceOf(LineBorder.class, panel.getBorder()).getLineColor());

                // Paint empty state in light mode
                paintToImage(panel);
            });

            // Switch live Look and Feel to dark without recreating the panel
            SwingUtilities.invokeAndWait(() -> {
                try {
                    UIManager.setLookAndFeel(themedLookAndFeel("SpriteDark", new Color(0x202020)));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            SwingUtilities.invokeAndWait(() -> {
                final SpriteSheetPreviewPanel panel = holder[0];
                assertEquals(TurboismThemeTokens.surfaceSubtleBackground(true), panel.getBackground());
                assertEquals(
                        TurboismThemeTokens.borderColor(true),
                        assertInstanceOf(LineBorder.class, panel.getBorder()).getLineColor());
                paintToImage(panel);

                // Switch back via updateUI as well
                try {
                    UIManager.setLookAndFeel(themedLookAndFeel("SpriteLight2", new Color(0xFFFFFF)));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                panel.updateUI();
                assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), panel.getBackground());

                panel.removeNotify();
            });

            assertEquals(baselineListeners, UIManager.getPropertyChangeListeners().length);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    if (previous != null) {
                        UIManager.setLookAndFeel(previous);
                    }
                } catch (Exception ignored) {
                    // Best-effort restore
                }
            });
        }
    }

    @Test
    void loadingStateRendersWithoutExceptionAndPreservesExistingImage() {
        final SpriteSheetPreviewPanel panel = new SpriteSheetPreviewPanel();
        final BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        panel.setSize(340, 240);
        panel.update(img, dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig.of(2, 2));

        assertFalse(panel.isLoadingForTest());
        panel.setLoading(true);
        assertTrue(panel.isLoadingForTest());
        paintToImage(panel);

        panel.setLoading(false);
        assertFalse(panel.isLoadingForTest());
        paintToImage(panel);
    }

    private static void paintToImage(final SpriteSheetPreviewPanel panel) {
        final BufferedImage buffer = new BufferedImage(340, 240, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = buffer.createGraphics();
        try {
            panel.paint(g);
        } finally {
            g.dispose();
        }
    }

    private static LookAndFeel themedLookAndFeel(final String id, final Color panelBackground) {
        return new MetalLookAndFeel() {
            @Override
            public String getID() {
                return id;
            }

            @Override
            public String getName() {
                return id;
            }

            @Override
            protected void initComponentDefaults(final UIDefaults table) {
                super.initComponentDefaults(table);
                table.put("Panel.background", new ColorUIResource(panelBackground));
            }
        };
    }
}
