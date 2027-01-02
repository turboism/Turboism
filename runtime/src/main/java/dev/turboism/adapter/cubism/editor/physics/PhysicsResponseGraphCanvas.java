package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.ToolTipManager;

/**
 * Anti-aliased Swing component that renders a {@link HostPanelItem.ResponseGraph} inside the
 * Physics Simulator panel slot.
 *
 * <p>Follows {@link TurboismThemeTokens} dark and light palettes, renders the normalized input
 * excitation curve, ±1.0 saturation bounds, release timestamp marker, per-output response curves,
 * and per-channel peak saturation / settling-time legend rows. Geometry paths are cached by
 * {@code (revisionKey, plotWidthPx, plotHeightPx)} so repaints avoid rebuilding curves.</p>
 */
final class PhysicsResponseGraphCanvas extends JComponent {

    private static final int MIN_WIDTH_PX = 180;
    private static final int PREFERRED_WIDTH_PX = 280;
    private static final int PLOT_INSET_LEFT = 8;
    private static final int PLOT_INSET_RIGHT = 8;
    private static final int PLOT_INSET_TOP = 8;
    private static final int PLOT_INSET_BOTTOM = 16;
    private static final int LEGEND_TOP_GAP = 6;
    private static final int LEGEND_ROW_HEIGHT = 18;
    private static final int LEGEND_BOTTOM_PAD = 4;
    private static final int SWATCH_SIZE = 8;
    private static final int SWATCH_GAP = 6;
    private static final float Y_DOMAIN_SCALE = 1.25F;
    private static final float AXIS_FONT_SIZE = 10.0F;
    private static final float LEGEND_FONT_SIZE = 11.0F;

    private static final Stroke GRID_STROKE = new BasicStroke(1.0F);
    private static final Stroke DASHED_STROKE =
            new BasicStroke(1.0F, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0F, new float[] {4.0F, 3.0F}, 0.0F);
    private static final Stroke INPUT_STROKE = new BasicStroke(1.3F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Stroke OUTPUT_STROKE = new BasicStroke(1.8F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Color[] DARK_SERIES_COLORS = {
        new Color(0x4FC3F7),
        new Color(0xFFB74D),
        new Color(0x81C784),
        new Color(0xCE93D8),
        new Color(0xF06292),
        new Color(0x4DB6AC)
    };

    private static final Color[] LIGHT_SERIES_COLORS = {
        new Color(0x0277BD),
        new Color(0xE65100),
        new Color(0x2E7D32),
        new Color(0x6A1B9A),
        new Color(0xAD1457),
        new Color(0x00695C)
    };

    private HostPanelItem.ResponseGraph graph;
    private boolean dark;
    private CachedGeometry cachedGeometry;
    private int pathRebuildCount;

    PhysicsResponseGraphCanvas(final HostPanelItem.ResponseGraph graph, final boolean dark) {
        this.graph = Objects.requireNonNull(graph, "graph");
        this.dark = dark;
        setOpaque(false);
        updateTooltipRegistration();
        updatePreferredSizes();
    }

    boolean updateGraph(final HostPanelItem.ResponseGraph nextGraph, final boolean nextDark) {
        Objects.requireNonNull(nextGraph, "nextGraph");
        final boolean graphChanged = !this.graph.equals(nextGraph);
        final boolean themeChanged = this.dark != nextDark;
        if (!graphChanged && !themeChanged) {
            return false;
        }
        final int oldSeriesCount = this.graph.outputSeries().size();
        final int oldPreferredHeight = this.graph.preferredHeightPx();
        this.graph = nextGraph;
        this.dark = nextDark;
        if (graphChanged) {
            cachedGeometry = null;
            updateTooltipRegistration();
        }
        final boolean sizeChanged = oldSeriesCount != nextGraph.outputSeries().size()
                || oldPreferredHeight != nextGraph.preferredHeightPx();
        if (sizeChanged) {
            updatePreferredSizes();
            revalidate();
        }
        repaint();
        return sizeChanged;
    }

    @Override
    public String getToolTipText(final MouseEvent event) {
        if (event != null) {
            final int row = legendRowAt(event.getX(), event.getY());
            if (row >= 0) {
                final String seriesTooltip = graph.outputSeries().get(row).summaryTooltip();
                if (seriesTooltip != null && !seriesTooltip.isBlank()) {
                    return seriesTooltip;
                }
            }
        }
        final String graphTooltip = graph.tooltip();
        return graphTooltip != null && !graphTooltip.isBlank() ? graphTooltip : null;
    }

    private void updateTooltipRegistration() {
        final String graphTooltip = graph.tooltip();
        final boolean hasGraphTooltip = graphTooltip != null && !graphTooltip.isBlank();
        boolean hasSeriesTooltip = false;
        for (final HostPanelItem.ResponseSeries series : graph.outputSeries()) {
            if (series.summaryTooltip() != null && !series.summaryTooltip().isBlank()) {
                hasSeriesTooltip = true;
                break;
            }
        }
        setToolTipText(hasGraphTooltip ? graphTooltip : null);
        if (hasGraphTooltip || hasSeriesTooltip) {
            ToolTipManager.sharedInstance().registerComponent(this);
        } else {
            ToolTipManager.sharedInstance().unregisterComponent(this);
        }
    }

    private int computePlotHeight(final int componentHeight) {
        return Math.max(24, Math.min(graph.preferredHeightPx(), componentHeight) - PLOT_INSET_TOP - PLOT_INSET_BOTTOM);
    }

    int legendStartY(final int componentHeight) {
        return PLOT_INSET_TOP + computePlotHeight(componentHeight) + PLOT_INSET_BOTTOM + LEGEND_TOP_GAP - 8;
    }

    int legendRowAt(final int x, final int y) {
        final int width = getWidth();
        final int height = getHeight();
        final List<HostPanelItem.ResponseSeries> seriesList = graph.outputSeries();
        if (seriesList.isEmpty()
                || width <= PLOT_INSET_LEFT + PLOT_INSET_RIGHT + 4
                || height <= PLOT_INSET_TOP + PLOT_INSET_BOTTOM + 4) {
            return -1;
        }
        if (x < PLOT_INSET_LEFT || x > width - PLOT_INSET_RIGHT) {
            return -1;
        }
        final int startY = legendStartY(height);
        if (y < startY) {
            return -1;
        }
        final int row = (y - startY) / LEGEND_ROW_HEIGHT;
        if (row < 0 || row >= seriesList.size()) {
            return -1;
        }
        return row;
    }

    void setDarkTheme(final boolean dark) {
        if (this.dark != dark) {
            this.dark = dark;
            repaint();
        }
    }

    boolean isDarkTheme() {
        return dark;
    }

    int pathRebuildCount() {
        return pathRebuildCount;
    }

    HostPanelItem.ResponseGraph graph() {
        return graph;
    }

    private void updatePreferredSizes() {
        final int legendRows = graph.outputSeries().size();
        final int legendHeight =
                legendRows == 0 ? 0 : LEGEND_TOP_GAP + legendRows * LEGEND_ROW_HEIGHT + LEGEND_BOTTOM_PAD;
        final int totalHeight = graph.preferredHeightPx() + legendHeight;
        setMinimumSize(new Dimension(MIN_WIDTH_PX, totalHeight));
        setPreferredSize(new Dimension(PREFERRED_WIDTH_PX, totalHeight));
    }

    @Override
    protected void paintComponent(final Graphics rawGraphics) {
        super.paintComponent(rawGraphics);
        final int width = getWidth();
        final int height = getHeight();
        if (width <= PLOT_INSET_LEFT + PLOT_INSET_RIGHT + 4 || height <= PLOT_INSET_TOP + PLOT_INSET_BOTTOM + 4) {
            return;
        }
        final Graphics2D g = (Graphics2D) rawGraphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            final int plotX = PLOT_INSET_LEFT;
            final int plotY = PLOT_INSET_TOP;
            final int plotW = Math.max(10, width - PLOT_INSET_LEFT - PLOT_INSET_RIGHT);
            final int plotH = computePlotHeight(height);

            final GraphPalette palette = resolveGraphPalette(dark);
            paintPlotBackground(g, plotX, plotY, plotW, plotH, palette);
            paintReferenceLines(g, plotX, plotY, plotW, plotH, palette);

            final CachedGeometry geometry = ensureGeometry(plotX, plotY, plotW, plotH);
            if (geometry.inputPath != null) {
                g.setColor(palette.inputCurve);
                g.setStroke(INPUT_STROKE);
                g.draw(geometry.inputPath);
            }
            for (int i = 0; i < geometry.outputPaths.size(); i++) {
                final Path2D.Float path = geometry.outputPaths.get(i);
                if (path == null) {
                    continue;
                }
                g.setColor(seriesColor(i, dark));
                g.setStroke(OUTPUT_STROKE);
                g.draw(path);
            }

            paintAxisLabels(g, plotX, plotY, plotW, plotH, palette);
            paintLegend(g, plotX, legendStartY(height), plotW, palette);
        } finally {
            g.dispose();
        }
    }

    private void paintPlotBackground(
            final Graphics2D g,
            final int plotX,
            final int plotY,
            final int plotW,
            final int plotH,
            final GraphPalette palette) {
        g.setColor(palette.plotBackground);
        g.fillRoundRect(plotX, plotY, plotW, plotH, 6, 6);
        g.setColor(palette.border);
        g.setStroke(GRID_STROKE);
        g.drawRoundRect(plotX, plotY, plotW, plotH, 6, 6);
    }

    private void paintReferenceLines(
            final Graphics2D g,
            final int plotX,
            final int plotY,
            final int plotW,
            final int plotH,
            final GraphPalette palette) {
        final float yRange = graph.thresholdMagnitude() * Y_DOMAIN_SCALE;
        final int zeroY = mapY(0.0F, plotY, plotH, yRange);
        final int posBoundY = mapY(graph.thresholdMagnitude(), plotY, plotH, yRange);
        final int negBoundY = mapY(-graph.thresholdMagnitude(), plotY, plotH, yRange);

        g.setColor(palette.zeroLine);
        g.setStroke(GRID_STROKE);
        g.drawLine(plotX + 1, zeroY, plotX + plotW - 1, zeroY);

        g.setColor(palette.thresholdLine);
        g.setStroke(DASHED_STROKE);
        g.drawLine(plotX + 1, posBoundY, plotX + plotW - 1, posBoundY);
        g.drawLine(plotX + 1, negBoundY, plotX + plotW - 1, negBoundY);

        final float releaseRatio = graph.releaseSeconds() / graph.durationSeconds();
        final int releaseX = plotX + Math.round(releaseRatio * plotW);
        g.setColor(palette.releaseLine);
        g.drawLine(releaseX, plotY + 1, releaseX, plotY + plotH - 1);
    }

    private void paintAxisLabels(
            final Graphics2D g,
            final int plotX,
            final int plotY,
            final int plotW,
            final int plotH,
            final GraphPalette palette) {
        final Font baseFont = getFont() != null ? getFont() : new Font(Font.SANS_SERIF, Font.PLAIN, 11);
        g.setFont(baseFont.deriveFont(Font.PLAIN, AXIS_FONT_SIZE));
        final FontMetrics fm = g.getFontMetrics();
        final int baselineY = plotY + plotH + fm.getAscent() + 2;

        g.setColor(palette.mutedText);
        g.drawString("0s", plotX, baselineY);

        final String releaseLabel = formatSeconds(graph.releaseSeconds());
        final int releaseX = plotX + Math.round((graph.releaseSeconds() / graph.durationSeconds()) * plotW);
        final int releaseWidth = fm.stringWidth(releaseLabel);
        g.drawString(
                releaseLabel,
                Math.max(plotX + 16, Math.min(plotX + plotW - releaseWidth - 16, releaseX - releaseWidth / 2)),
                baselineY);

        final String endLabel = formatSeconds(graph.durationSeconds());
        g.drawString(endLabel, plotX + plotW - fm.stringWidth(endLabel), baselineY);

        final float yRange = graph.thresholdMagnitude() * Y_DOMAIN_SCALE;
        final int posBoundY = mapY(graph.thresholdMagnitude(), plotY, plotH, yRange);
        final int negBoundY = mapY(-graph.thresholdMagnitude(), plotY, plotH, yRange);
        g.drawString("+1", plotX + 3, posBoundY + fm.getAscent() - 1);
        g.drawString("-1", plotX + 3, negBoundY - 2);
    }

    private void paintLegend(
            final Graphics2D g, final int x, final int startY, final int width, final GraphPalette palette) {
        final List<HostPanelItem.ResponseSeries> seriesList = graph.outputSeries();
        if (seriesList.isEmpty()) {
            return;
        }
        final Font baseFont = getFont() != null ? getFont() : new Font(Font.SANS_SERIF, Font.PLAIN, 11);
        final Font normalFont = baseFont.deriveFont(Font.PLAIN, LEGEND_FONT_SIZE);
        final Font boldFont = baseFont.deriveFont(Font.BOLD, LEGEND_FONT_SIZE);
        final FontMetrics normalFm = g.getFontMetrics(normalFont);
        final FontMetrics boldFm = g.getFontMetrics(boldFont);

        for (int i = 0; i < seriesList.size(); i++) {
            final HostPanelItem.ResponseSeries series = seriesList.get(i);
            final int rowTop = startY + i * LEGEND_ROW_HEIGHT;
            final int baseline = rowTop + normalFm.getAscent() + 2;

            g.setColor(seriesColor(i, dark));
            g.fillRoundRect(x, rowTop + 4, SWATCH_SIZE, SWATCH_SIZE, 2, 2);

            final String peakText = String.format(Locale.ROOT, "%.0f%%", series.peakPercent());
            final String settleText = series.settleText();
            final int settleWidth = normalFm.stringWidth(settleText);
            final int peakWidth = boldFm.stringWidth(peakText);
            final int metricsGap = 8;
            final int settleX = x + width - settleWidth;
            final int peakX = settleX - metricsGap - peakWidth;

            g.setFont(normalFont);
            g.setColor(palette.mutedText);
            g.drawString(settleText, settleX, baseline);

            g.setFont(boldFont);
            g.setColor(series.clipping() ? palette.clippingText : palette.primaryText);
            g.drawString(peakText, peakX, baseline);

            final int labelX = x + SWATCH_SIZE + SWATCH_GAP;
            final int maxLabelW = Math.max(20, peakX - labelX - 6);
            g.setFont(normalFont);
            g.setColor(palette.primaryText);
            g.drawString(elide(series.label(), normalFm, maxLabelW), labelX, baseline);
        }
    }

    private CachedGeometry ensureGeometry(final int plotX, final int plotY, final int plotW, final int plotH) {
        final CachedGeometry existing = cachedGeometry;
        if (existing != null
                && existing.revisionKey.equals(graph.revisionKey())
                && existing.plotX == plotX
                && existing.plotY == plotY
                && existing.plotW == plotW
                && existing.plotH == plotH) {
            return existing;
        }
        final float yRange = graph.thresholdMagnitude() * Y_DOMAIN_SCALE;
        final Path2D.Float inputPath = buildPath(graph.inputSamples(), plotX, plotY, plotW, plotH, yRange);
        final List<Path2D.Float> outputPaths =
                new ArrayList<>(graph.outputSeries().size());
        for (final HostPanelItem.ResponseSeries series : graph.outputSeries()) {
            outputPaths.add(buildPath(series.normalizedSamples(), plotX, plotY, plotW, plotH, yRange));
        }
        final CachedGeometry built = new CachedGeometry(
                graph.revisionKey(), plotX, plotY, plotW, plotH, inputPath, List.copyOf(outputPaths));
        cachedGeometry = built;
        pathRebuildCount++;
        return built;
    }

    private static Path2D.Float buildPath(
            final List<Float> samples,
            final int plotX,
            final int plotY,
            final int plotW,
            final int plotH,
            final float yRange) {
        if (samples.size() < 2) {
            return null;
        }
        final Path2D.Float path = new Path2D.Float(Path2D.WIND_NON_ZERO, samples.size());
        final float denom = (float) (samples.size() - 1);
        for (int i = 0; i < samples.size(); i++) {
            final float raw = samples.get(i).floatValue();
            final float clamped = Math.max(-yRange, Math.min(yRange, Float.isFinite(raw) ? raw : 0.0F));
            final float px = plotX + (i / denom) * plotW;
            final float py = mapYFloat(clamped, plotY, plotH, yRange);
            if (i == 0) {
                path.moveTo(px, py);
            } else {
                path.lineTo(px, py);
            }
        }
        return path;
    }

    private static int mapY(final float value, final int plotY, final int plotH, final float yRange) {
        return Math.round(mapYFloat(value, plotY, plotH, yRange));
    }

    private static float mapYFloat(final float value, final int plotY, final int plotH, final float yRange) {
        final float normalized = 0.5F - (value / (2.0F * yRange));
        return plotY + normalized * plotH;
    }

    private static Color seriesColor(final int index, final boolean dark) {
        final Color[] colors = dark ? DARK_SERIES_COLORS : LIGHT_SERIES_COLORS;
        return colors[index % colors.length];
    }

    private static String formatSeconds(final float seconds) {
        return String.format(Locale.ROOT, "%.1fs", seconds);
    }

    private static String elide(final String text, final FontMetrics fm, final int maxWidth) {
        if (fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        final String ellipsis = "…";
        final int ellipsisW = fm.stringWidth(ellipsis);
        int end = text.length();
        while (end > 1 && fm.stringWidth(text.substring(0, end)) + ellipsisW > maxWidth) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    static GraphPalette resolveGraphPalette(final boolean dark) {
        final TurboismThemeTokens.BannerColors warning = TurboismThemeTokens.warningBanner(dark);
        final Color plotBg = TurboismThemeTokens.surfaceBackground(dark);
        final Color primary = TurboismThemeTokens.textPrimary(dark);
        final Color muted = TurboismThemeTokens.textMuted(dark);
        final Color border = TurboismThemeTokens.borderColor(dark);
        final Color zeroLine = new Color(muted.getRed(), muted.getGreen(), muted.getBlue(), dark ? 95 : 85);
        final Color thresholdLine = new Color(
                warning.border().getRed(),
                warning.border().getGreen(),
                warning.border().getBlue(),
                dark ? 175 : 190);
        final Color releaseLine = new Color(muted.getRed(), muted.getGreen(), muted.getBlue(), dark ? 160 : 150);
        final Color inputCurve = new Color(muted.getRed(), muted.getGreen(), muted.getBlue(), dark ? 155 : 140);
        final Color clippingText = TurboismThemeTokens.errorForeground(dark);
        return new GraphPalette(
                plotBg, border, zeroLine, thresholdLine, releaseLine, inputCurve, primary, muted, clippingText);
    }

    record GraphPalette(
            Color plotBackground,
            Color border,
            Color zeroLine,
            Color thresholdLine,
            Color releaseLine,
            Color inputCurve,
            Color primaryText,
            Color mutedText,
            Color clippingText) {}

    private record CachedGeometry(
            String revisionKey,
            int plotX,
            int plotY,
            int plotW,
            int plotH,
            Path2D.Float inputPath,
            List<Path2D.Float> outputPaths) {}
}
