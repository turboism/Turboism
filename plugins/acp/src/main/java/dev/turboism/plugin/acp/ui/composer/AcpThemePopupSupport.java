package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.controls.AcpPopupPositioner;
import dev.turboism.plugin.acp.ui.controls.AcpThemePalette;
import dev.turboism.plugin.acp.ui.controls.AcpThemedComponentUIs;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JPopupMenu;

/** Paints popup reveal transitions and manages FLIP reflow offsets for filtered menu rows. */
final class AcpThemePopupSupport {

    private static final double POPUP_REVEAL_MIN_RATIO = 0.72;
    private static final int POPUP_SLIDE_OFFSET_PX = 8;
    private static final double POPUP_OPACITY_RAMP = 0.45;
    private static final double MIN_FLIP_DELTA_PX = 1.0;
    private static final int MENU_CORNER_ARC = 8;
    private static final int HOVER_ALPHA = AcpThemedComponentUIs.HOVER_ALPHA;

    private AcpThemePopupSupport() {}

    static AcpPopupPositioner.Host createPopupHost() {
        return new AcpPopupPositioner.Host() {
            @Override
            public void applyThemeTree(final JPopupMenu popup) {
                AcpThemeControls.applyThemeTree(popup);
            }

            @Override
            public void prepareForShow(final JPopupMenu popup) {
                if (popup instanceof AcpThemeControls.ThemedPopupMenu themed) {
                    themed.prepareForShow();
                }
            }

            @Override
            public void setOpensUpward(final JPopupMenu popup, final boolean opensUpward) {
                if (popup instanceof AcpThemeControls.AnimatedPopupMenu animated) {
                    animated.opensUpward = opensUpward;
                }
            }

            @Override
            public void onShown(final JPopupMenu popup, final boolean opensUpward) {
                if (popup instanceof AcpThemeControls.AnimatedPopupMenu animated) {
                    animated.startOpenAnimation(
                            opensUpward,
                            AcpMotion.effectiveDurationMs(
                                    AcpMotion.POPUP_EXPAND_MS, AcpMotion.POPUP_EXPAND_KEYBOARD_MS));
                }
                if (popup instanceof AcpThemeControls.ThemedPopupMenu themed) {
                    themed.focusInitialControl();
                }
            }

            @Override
            public Rectangle workArea(final GraphicsConfiguration configuration) {
                return dev.turboism.sdk.ui.window.TurboismWindowBounds.workArea(configuration);
            }
        };
    }

    static void paintCollapsibleStrip(
            final Component strip,
            final Graphics graphics,
            final double rawProgress,
            final boolean targetExpanded,
            final Consumer<Graphics> superPaint) {
        final double progress = AcpMotion.clamp01(rawProgress);
        final float alpha = AcpMotion.isReduceMotion()
                ? (float) progress
                : targetExpanded ? AcpMotion.enterAlpha(progress) : AcpMotion.exitAlpha(1.0 - progress);
        if (alpha <= 0.0F) return;
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(0, 0, strip.getWidth(), strip.getHeight());
            g.setComposite(AlphaComposite.SrcOver.derive(alpha));
            superPaint.accept(g);
        } finally {
            g.dispose();
        }
    }

    static void paintSlidingHighlightBar(
            final Graphics graphics, final int x, final int width, final int y, final int height) {
        if (width <= 0 || height <= 2) return;
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(AcpThemePalette.withAlpha(AcpChatTheme.accent(), HOVER_ALPHA));
            g.fillRoundRect(x, y + 1, width, height - 2, MENU_CORNER_ARC, MENU_CORNER_ARC);
        } finally {
            g.dispose();
        }
    }

    static void paintOpeningPopup(
            final Component popup,
            final Graphics graphics,
            final double rawProgress,
            final boolean opensUpward,
            final Consumer<Graphics> superPaint) {
        final double progress = AcpMotion.clamp01(rawProgress);
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            if (AcpMotion.isReduceMotion()) {
                g.setComposite(AlphaComposite.SrcOver.derive((float) progress));
                superPaint.accept(g);
                return;
            }
            final int width = popup.getWidth();
            final int height = popup.getHeight();
            if (width <= 0 || height <= 0) {
                superPaint.accept(g);
                return;
            }
            final int revealHeight = Math.max(
                    1, (int) Math.round(height * (POPUP_REVEAL_MIN_RATIO + (1.0 - POPUP_REVEAL_MIN_RATIO) * progress)));
            final int clipY = opensUpward ? height - revealHeight : 0;
            final int slideY = (int) Math.round((1.0 - progress) * POPUP_SLIDE_OFFSET_PX * (opensUpward ? 1 : -1));
            final float alpha = (float) AcpMotion.clamp01(progress / POPUP_OPACITY_RAMP);
            g.clipRect(0, clipY, width, revealHeight);
            g.setComposite(AlphaComposite.SrcOver.derive(alpha));
            g.translate(0, slideY);
            superPaint.accept(g);
            g.translate(0, -slideY);
            g.setColor(AcpChatTheme.border());
            g.drawRect(0, clipY, width - 1, revealHeight - 1);
        } finally {
            g.dispose();
        }
    }

    static void paintFilteredListChildren(
            final Container container, final Graphics graphics, final double rawProgress) {
        final double progress = AcpMotion.clamp01(rawProgress);
        final boolean reduceMotion = AcpMotion.isReduceMotion();
        for (int i = container.getComponentCount() - 1; i >= 0; i--) {
            final Component child = container.getComponent(i);
            if (!child.isVisible()) continue;
            final int dy = child instanceof AcpThemeControls.ThemedMenuItem item && !reduceMotion
                    ? (int) Math.round(item.flipDeltaY * (1.0 - progress))
                    : 0;
            final float alpha = child instanceof AcpThemeControls.ThemedMenuItem item && item.flipEntering
                    ? AcpMotion.enterAlpha(progress)
                    : 1.0F;
            if (alpha <= 0.0F) continue;
            final Graphics2D cg = (Graphics2D) graphics.create();
            try {
                cg.translate(child.getX(), child.getY() + dy);
                cg.clipRect(0, 0, child.getWidth(), child.getHeight());
                if (alpha < 1.0F) {
                    cg.setComposite(AlphaComposite.SrcOver.derive(alpha));
                }
                child.paint(cg);
            } finally {
                cg.dispose();
            }
        }
    }

    static Map<AcpThemeControls.ThemedMenuItem, Double> capturePreviousRowY(
            final List<AcpThemeControls.ThemedMenuItem> choices, final AcpMotion.Track flipTrack) {
        final double activeProgress = AcpMotion.clamp01(flipTrack.value());
        final Map<AcpThemeControls.ThemedMenuItem, Double> previousY = new IdentityHashMap<>();
        for (AcpThemeControls.ThemedMenuItem item : choices) {
            if (item.isVisible()) {
                final double currentOffset = flipTrack.isRunning() ? item.flipDeltaY * (1.0 - activeProgress) : 0.0;
                previousY.put(item, item.getY() + currentOffset);
            }
        }
        return previousY;
    }

    static void startFilterFlipAnimation(
            final List<AcpThemeControls.ThemedMenuItem> choices,
            final Map<AcpThemeControls.ThemedMenuItem, Double> previousY,
            final AcpMotion.Track flipTrack,
            final Component repaintTarget) {
        boolean hasMotion = false;
        for (AcpThemeControls.ThemedMenuItem item : choices) {
            if (!item.isVisible()) {
                item.flipDeltaY = 0.0;
                item.flipEntering = false;
                continue;
            }
            final Double oldY = previousY.get(item);
            if (oldY == null) {
                item.flipDeltaY = 0.0;
                item.flipEntering = true;
                hasMotion = true;
            } else {
                item.flipDeltaY = oldY - item.getY();
                item.flipEntering = false;
                if (Math.abs(item.flipDeltaY) >= MIN_FLIP_DELTA_PX) hasMotion = true;
            }
        }
        if (hasMotion) {
            final int durationMs =
                    AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.FILTER_REFLOW_MS;
            flipTrack.snapTo(0.0);
            flipTrack.animateTo(1.0, durationMs, AcpMotion.EASE_IN_OUT, repaintTarget::repaint, () -> {
                for (AcpThemeControls.ThemedMenuItem item : choices) {
                    item.flipDeltaY = 0.0;
                    item.flipEntering = false;
                }
                repaintTarget.repaint();
            });
        }
    }
}
