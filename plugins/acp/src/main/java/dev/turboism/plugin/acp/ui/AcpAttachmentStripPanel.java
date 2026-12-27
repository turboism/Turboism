package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpAttachment;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.swing.ImageIcon;

/** Attachment strip that reuses card instances and applies FLIP reflow on insert and removal. */
final class AcpAttachmentStripPanel extends AcpThemeControls.CollapsibleStripPanel {
    private final Map<AcpAttachment, AcpAttachmentCard> cards = new LinkedHashMap<>();
    private final Map<AcpAttachmentCard, double[]> flipOffsets = new IdentityHashMap<>();
    private final Set<AcpAttachmentCard> enteringCards = Collections.newSetFromMap(new IdentityHashMap<>());
    private final AcpMotion.Track cardFlipTrack = new AcpMotion.Track(1.0);

    AcpAttachmentStripPanel() {
        super(new AcpComposerPanel.WrapLayout());
    }

    void syncAttachments(
            final List<AcpAttachment> attachments,
            final Map<AcpAttachment, ImageIcon> previews,
            final Function<AcpAttachment, AcpAttachmentCard> cardFactory) {
        final boolean captureFlip = isShowing() && getWidth() > 0 && getHeight() > 0;
        final double activeProgress = AcpMotion.clamp01(cardFlipTrack.value());
        final Map<AcpAttachmentCard, double[]> previousPositions = new IdentityHashMap<>();
        if (captureFlip) {
            for (AcpAttachmentCard existing : cards.values()) {
                final double[] prior = flipOffsets.get(existing);
                final double offsetX =
                        cardFlipTrack.isRunning() && prior != null ? prior[0] * (1.0 - activeProgress) : 0.0;
                final double offsetY =
                        cardFlipTrack.isRunning() && prior != null ? prior[1] * (1.0 - activeProgress) : 0.0;
                previousPositions.put(existing, new double[] {existing.getX() + offsetX, existing.getY() + offsetY});
            }
        }

        final Map<AcpAttachment, AcpAttachmentCard> nextCards = new LinkedHashMap<>();
        removeAll();
        for (AcpAttachment attachment : attachments) {
            AcpAttachmentCard card = cards.get(attachment);
            if (card == null) {
                card = cardFactory.apply(attachment);
            }
            card.setPreview(previews.get(attachment));
            nextCards.put(attachment, card);
            add(card);
        }
        cards.clear();
        cards.putAll(nextCards);

        setExpanded(!attachments.isEmpty(), AcpMotion.STRIP_EXPAND_MS, null);
        revalidate();
        if (captureFlip) {
            doLayout();
            flipOffsets.clear();
            enteringCards.clear();
            boolean hasMotion = false;
            for (AcpAttachmentCard card : cards.values()) {
                final double[] oldPos = previousPositions.get(card);
                if (oldPos == null) {
                    enteringCards.add(card);
                    hasMotion = true;
                } else {
                    final double dx = oldPos[0] - card.getX();
                    final double dy = oldPos[1] - card.getY();
                    if (Math.abs(dx) >= 1.0 || Math.abs(dy) >= 1.0) {
                        flipOffsets.put(card, new double[] {dx, dy});
                        hasMotion = true;
                    }
                }
            }
            if (hasMotion) {
                final int durationMs =
                        AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.CARD_REFLOW_MS;
                cardFlipTrack.snapTo(0.0);
                cardFlipTrack.animateTo(1.0, durationMs, AcpMotion.EASE_IN_OUT, this::repaint, () -> {
                    flipOffsets.clear();
                    enteringCards.clear();
                    repaint();
                });
            }
        }
        repaint();
    }

    @Override
    void stopAnimations() {
        super.stopAnimations();
        cardFlipTrack.snapTo(1.0);
        flipOffsets.clear();
        enteringCards.clear();
    }

    @Override
    protected void paintChildren(final Graphics graphics) {
        if (!cardFlipTrack.isRunning()) {
            super.paintChildren(graphics);
            return;
        }
        final double progress = AcpMotion.clamp01(cardFlipTrack.value());
        final boolean reduceMotion = AcpMotion.isReduceMotion();
        for (int i = getComponentCount() - 1; i >= 0; i--) {
            final Component child = getComponent(i);
            if (!child.isVisible()) continue;
            int dx = 0;
            int dy = 0;
            float alpha = 1.0F;
            if (child instanceof AcpAttachmentCard card) {
                final double[] delta = flipOffsets.get(card);
                if (delta != null && !reduceMotion) {
                    dx = (int) Math.round(delta[0] * (1.0 - progress));
                    dy = (int) Math.round(delta[1] * (1.0 - progress));
                }
                if (enteringCards.contains(card)) {
                    alpha = AcpMotion.enterAlpha(progress);
                }
            }
            if (alpha <= 0.0F) continue;
            final Graphics2D cg = (Graphics2D) graphics.create();
            try {
                cg.translate(child.getX() + dx, child.getY() + dy);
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
}
