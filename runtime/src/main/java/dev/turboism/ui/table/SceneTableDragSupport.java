package dev.turboism.ui.table;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Runtime-private Scene row drag visuals ported from the validated legacy implementation. */
final class SceneTableDragSupport {

    private SceneTableDragSupport() {}

    static Rectangle getRowBounds(final JTable table, final int rowIndex) {
        if (table == null || rowIndex < 0 || rowIndex >= table.getRowCount() || table.getColumnCount() <= 0) {
            return null;
        }
        return table.getCellRect(rowIndex, 0, true)
                .union(table.getCellRect(rowIndex, table.getColumnCount() - 1, true));
    }

    static int resolveDropRow(final JTable table, final Point point) {
        if (table == null || table.getRowCount() <= 0) return -1;
        final int row = table.rowAtPoint(point);
        if (row >= 0) return row;
        return point.y < 0 ? 0 : table.getRowCount() - 1;
    }

    static BufferedImage captureRowImage(final JTable table, final int rowIndex) {
        final Rectangle bounds = getRowBounds(table, rowIndex);
        if (table == null || bounds == null || bounds.width <= 0 || bounds.height <= 0) return null;
        final BufferedImage image = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(table.getBackground());
            graphics.fillRect(0, 0, bounds.width, bounds.height);
            graphics.translate(-bounds.x, -bounds.y);
            graphics.setClip(bounds.x, bounds.y, bounds.width, bounds.height);
            table.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    static final class DragOverlay extends JPanel {
        private static final float EASING = 0.35f;
        private static final float SNAP_THRESHOLD = 0.5f;
        private static final int FRAME_INTERVAL_MILLIS = 16;
        private static final int ROW_CORNER_ARC = 10;
        private static final int GHOST_CORNER_ARC = 12;
        private static final int TARGET_INSET = 3;
        private static final int TARGET_FILL_INSET_SPAN = 6;
        private static final int TARGET_STROKE_INSET_SPAN = 7;
        private static final int SHADOW_OFFSET_X = 4;
        private static final int SHADOW_OFFSET_Y = 5;
        private static final int BORDER_INSET = 1;
        private static final int SOURCE_FILL_ALPHA = 235;
        private static final int TARGET_FILL_ALPHA = 70;
        private static final int TARGET_BORDER_ALPHA = 180;
        private static final int GHOST_SHADOW_ALPHA_LIGHT = 28;
        private static final int GHOST_SHADOW_ALPHA_DARK = 96;
        private static final int GHOST_FILL_ALPHA = 245;
        private static final int GHOST_BORDER_ALPHA_LIGHT = 140;
        private static final int GHOST_BORDER_ALPHA_DARK = 180;

        record OverlayColors(
                Color sourceFill,
                Color sourceBorder,
                Color targetFill,
                Color targetBorder,
                Color ghostShadow,
                Color ghostFill,
                Color ghostBorder) {}

        static OverlayColors resolveColors(final boolean dark) {
            final Color targetAccent = TurboismThemeTokens.infoBanner(dark).border();
            final Color border = TurboismThemeTokens.borderColor(dark);
            return new OverlayColors(
                    withAlpha(TurboismThemeTokens.surfaceSubtleBackground(dark), SOURCE_FILL_ALPHA),
                    border,
                    withAlpha(targetAccent, TARGET_FILL_ALPHA),
                    withAlpha(targetAccent, TARGET_BORDER_ALPHA),
                    new Color(0, 0, 0, dark ? GHOST_SHADOW_ALPHA_DARK : GHOST_SHADOW_ALPHA_LIGHT),
                    withAlpha(TurboismThemeTokens.surfaceBackground(dark), GHOST_FILL_ALPHA),
                    withAlpha(border, dark ? GHOST_BORDER_ALPHA_DARK : GHOST_BORDER_ALPHA_LIGHT));
        }

        private static Color withAlpha(final Color base, final int alpha) {
            return new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha);
        }

        OverlayColors resolveColors() {
            return resolveColors(TurboismThemeTokens.isDark(table));
        }

        private final JTable table;
        // ast-grep-ignore: no-repeating-swing-timer (smooth drag-and-drop row reorder animation timer)
        private final Timer timer = new Timer(FRAME_INTERVAL_MILLIS, ignored -> animateStep());
        private BufferedImage ghostImage;
        private boolean active;
        private int sourceRow = -1;
        private int targetRow = -1;
        private float currentGhostY;
        private float targetGhostY;
        private int pointerOffsetY;

        DragOverlay(final JTable table) {
            this.table = table;
            setOpaque(false);
            setFocusable(false);
            setVisible(false);
        }

        @Override
        public boolean contains(final int x, final int y) {
            return false;
        }

        void attach() {
            final JRootPane root = SwingUtilities.getRootPane(table);
            final JLayeredPane layered = root == null ? null : root.getLayeredPane();
            if (layered == null) return;
            if (getParent() != layered) {
                if (getParent() != null) getParent().remove(this);
                layered.add(this, JLayeredPane.DRAG_LAYER);
            }
            setBounds(0, 0, layered.getWidth(), layered.getHeight());
        }

        void startDrag(final int row, final Point pressPoint) {
            final BufferedImage image = captureRowImage(table, row);
            final Rectangle rowBounds = getRowBounds(table, row);
            if (image == null || rowBounds == null) return;
            attach();
            final Rectangle overlayBounds = convert(rowBounds);
            ghostImage = image;
            sourceRow = row;
            targetRow = row;
            pointerOffsetY = Math.max(0, Math.min(pressPoint.y - rowBounds.y, rowBounds.height));
            currentGhostY = overlayBounds.y;
            targetGhostY = overlayBounds.y;
            active = true;
            setVisible(true);
            table.clearSelection();
            if (!timer.isRunning()) timer.start();
            repaint();
        }

        void updateDrag(final Point point) {
            if (!active) return;
            attach();
            final Point overlayPoint = SwingUtilities.convertPoint(table, point, this);
            targetGhostY = overlayPoint.y - pointerOffsetY;
            targetRow = resolveDropRow(table, point);
            if (!timer.isRunning()) timer.start();
            repaint();
        }

        int targetRow() {
            return targetRow;
        }

        void finish() {
            active = false;
            sourceRow = -1;
            targetRow = -1;
            ghostImage = null;
            setVisible(false);
            timer.stop();
            repaint();
        }

        void detach() {
            finish();
            if (getParent() != null) {
                getParent().remove(this);
            }
        }

        private void animateStep() {
            if (!active) {
                timer.stop();
                return;
            }
            currentGhostY += (targetGhostY - currentGhostY) * EASING;
            if (Math.abs(currentGhostY - targetGhostY) < SNAP_THRESHOLD) currentGhostY = targetGhostY;
            repaint();
        }

        private Rectangle convert(final Rectangle rectangle) {
            return getParent() == null ? rectangle : SwingUtilities.convertRectangle(table, rectangle, this);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (!active || ghostImage == null) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final OverlayColors colors = resolveColors();
                final Rectangle source = convert(getRowBounds(table, sourceRow));
                final Rectangle target = convert(getRowBounds(table, targetRow));
                if (source != null) {
                    g.setColor(colors.sourceFill());
                    g.fillRoundRect(source.x, source.y, source.width, source.height, ROW_CORNER_ARC, ROW_CORNER_ARC);
                    g.setColor(colors.sourceBorder());
                    g.drawRoundRect(
                            source.x,
                            source.y,
                            source.width - BORDER_INSET,
                            source.height - BORDER_INSET,
                            ROW_CORNER_ARC,
                            ROW_CORNER_ARC);
                }
                if (target != null && targetRow != sourceRow) {
                    g.setColor(colors.targetFill());
                    g.fillRoundRect(
                            target.x + TARGET_INSET,
                            target.y + TARGET_INSET,
                            target.width - TARGET_FILL_INSET_SPAN,
                            target.height - TARGET_FILL_INSET_SPAN,
                            ROW_CORNER_ARC,
                            ROW_CORNER_ARC);
                    g.setColor(colors.targetBorder());
                    g.drawRoundRect(
                            target.x + TARGET_INSET,
                            target.y + TARGET_INSET,
                            target.width - TARGET_STROKE_INSET_SPAN,
                            target.height - TARGET_STROKE_INSET_SPAN,
                            ROW_CORNER_ARC,
                            ROW_CORNER_ARC);
                }
                final Rectangle ghost = source == null
                        ? new Rectangle(0, Math.round(currentGhostY), ghostImage.getWidth(), ghostImage.getHeight())
                        : new Rectangle(source.x, Math.round(currentGhostY), source.width, source.height);
                g.setColor(colors.ghostShadow());
                g.fillRoundRect(
                        ghost.x + SHADOW_OFFSET_X,
                        ghost.y + SHADOW_OFFSET_Y,
                        ghost.width,
                        ghost.height,
                        GHOST_CORNER_ARC,
                        GHOST_CORNER_ARC);
                g.setColor(colors.ghostFill());
                g.fillRoundRect(ghost.x, ghost.y, ghost.width, ghost.height, GHOST_CORNER_ARC, GHOST_CORNER_ARC);
                g.drawImage(ghostImage, ghost.x, ghost.y, ghost.width, ghost.height, null);
                g.setColor(colors.ghostBorder());
                g.drawRoundRect(
                        ghost.x,
                        ghost.y,
                        ghost.width - BORDER_INSET,
                        ghost.height - BORDER_INSET,
                        GHOST_CORNER_ARC,
                        GHOST_CORNER_ARC);
            } finally {
                g.dispose();
            }
        }
    }
}
