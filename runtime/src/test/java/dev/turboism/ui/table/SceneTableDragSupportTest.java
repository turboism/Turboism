package dev.turboism.ui.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

final class SceneTableDragSupportTest {

    @Test
    void resolvesDropRowsInsideAndOutsideTable() {
        final JTable table = table();
        assertEquals(0, SceneTableDragSupport.resolveDropRow(table, new Point(5, 5)));
        assertEquals(0, SceneTableDragSupport.resolveDropRow(table, new Point(5, -5)));
        assertEquals(2, SceneTableDragSupport.resolveDropRow(table, new Point(5, table.getHeight() + 5)));
    }

    @Test
    void capturesWholeRowAndTracksOverlayTarget() {
        final JTable table = table();
        assertNotNull(SceneTableDragSupport.getRowBounds(table, 1));
        assertNotNull(SceneTableDragSupport.captureRowImage(table, 1));

        final SceneTableDragSupport.DragOverlay overlay = new SceneTableDragSupport.DragOverlay(table);
        overlay.startDrag(0, new Point(5, 5));
        final int draggedY = table.getRowHeight() * 2 + 5;
        overlay.updateDrag(new Point(5, draggedY));
        assertEquals(2, overlay.targetRow());
        assertEquals(
                draggedY - 5,
                overlay.currentGhostY(),
                "updateDrag must synchronize ghost Y immediately without timer easing");
        assertFalse(overlay.contains(5, 5));
        overlay.finish();

        for (final java.lang.reflect.Field field : SceneTableDragSupport.DragOverlay.class.getDeclaredFields()) {
            assertFalse(
                    javax.swing.Timer.class.isAssignableFrom(field.getType()),
                    "DragOverlay must not hold a javax.swing.Timer field: " + field.getName());
        }
    }

    @Test
    void resolvesLightAndDarkDragOverlayColorsFromActiveTablePolarity() {
        final SceneTableDragSupport.DragOverlay.OverlayColors light =
                SceneTableDragSupport.DragOverlay.resolveColors(false);
        final SceneTableDragSupport.DragOverlay.OverlayColors dark =
                SceneTableDragSupport.DragOverlay.resolveColors(true);

        assertFalse(TurboismThemeTokens.isDark(light.sourceFill()));
        assertFalse(TurboismThemeTokens.isDark(light.ghostFill()));
        assertTrue(TurboismThemeTokens.isDark(dark.sourceFill()));
        assertTrue(TurboismThemeTokens.isDark(dark.ghostFill()));

        final JTable table = table();
        final SceneTableDragSupport.DragOverlay overlay = new SceneTableDragSupport.DragOverlay(table);
        overlay.setSize(240, table.getHeight());

        table.setBackground(new Color(0xFFFFFF));
        assertEquals(light, overlay.resolveColors());

        table.setBackground(new Color(0x202020));
        assertEquals(dark, overlay.resolveColors());

        overlay.startDrag(0, new Point(5, 5));
        overlay.updateDrag(new Point(5, table.getRowHeight() * 2 + 5));
        final BufferedImage buffer = new BufferedImage(240, table.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = buffer.createGraphics();
        try {
            overlay.paint(g);
        } finally {
            g.dispose();
        }
        overlay.finish();
    }

    private static JTable table() {
        final JTable table = new JTable(new DefaultTableModel(
                new Object[][] {{"a", "1"}, {"b", "2"}, {"c", "3"}}, new Object[] {"Name", "Duration"}));
        table.setSize(240, table.getRowHeight() * 3);
        return table;
    }
}
