package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.swing.ImageIcon;
import javax.swing.JButton;

/** Attachment strip that reuses card instances and applies FLIP reflow on insert and removal. */
public final class AcpAttachmentStripPanel extends AcpThemeControls.CollapsibleStripPanel {
    private final transient Map<AcpAttachment, AcpAttachmentCard> cards = new LinkedHashMap<>();
    private final transient Map<AcpAttachmentCard, double[]> flipOffsets = new IdentityHashMap<>();
    private final transient Set<AcpAttachmentCard> enteringCards = Collections.newSetFromMap(new IdentityHashMap<>());
    private final transient AcpMotion.Track cardFlipTrack = new AcpMotion.Track(1.0);

    /** Creates an empty attachment strip panel with wrapping layout. */
    public AcpAttachmentStripPanel() {
        super(new AcpComposerPanel.WrapLayout());
    }

    /**
     * Reconciles displayed attachment cards with the current draft attachments and previews.
     *
     * @param attachments ordered draft attachments
     * @param previews decoded thumbnail previews keyed by attachment
     * @param cardFactory factory creating a card for a newly added attachment
     */
    public void syncAttachments(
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
    public void stopAnimations() {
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

    /**
     * Collapsible selection context chip strip shown above the composer when the active Cubism
     * Editor document has selected objects or an active ArtMesh, Deformer, or Parameter.
     */
    public static final class SelectionStrip extends AcpThemeControls.CollapsibleStripPanel {

        /** Swing component name for the selection context toggle chip. */
        public static final String CHIP_NAME = "turboism-acp.selection-chip";

        private static final String SUMMARY_KEY = "composer.selection.summary";
        private static final String COUNT_KEY = "composer.selection.count";
        private static final String INCLUDED_HINT_KEY = "composer.selection.included-hint";
        private static final String EXCLUDED_HINT_KEY = "composer.selection.excluded-hint";
        private static final String SEPARATOR = " · ";
        private static final int MAX_LABEL_CHARS = 56;
        private static final int MAX_TOOLTIP_IDS = 12;

        private final transient PluginLocalization localization;
        private final transient JButton chip = new AcpComposerPanel.OptionButton("");
        private final transient AtomicBoolean includeSelection = new AtomicBoolean(true);
        private transient volatile AcpSelectionContext currentSelection = AcpSelectionContext.EMPTY;
        private transient volatile AcpModelEntityIndex.ModelEntitySnapshot currentEntities =
                AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL;

        /**
         * Creates a collapsible selection context chip strip.
         *
         * @param localization plugin localization bundle
         */
        public SelectionStrip(final PluginLocalization localization) {
            super(new FlowLayout(FlowLayout.LEADING, 4, 2));
            this.localization = Objects.requireNonNull(localization, "localization");
            chip.setName(CHIP_NAME);
            dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.configureCompactButton(chip);
            chip.addActionListener(ignored -> toggleInclude());
            add(chip);
            refreshChipAppearance();
        }

        /**
         * Updates the active selection context and model entity snapshot.
         *
         * @param selection current editor selection context
         * @param entities current model entity snapshot
         */
        public void updateSelection(
                final AcpSelectionContext selection, final AcpModelEntityIndex.ModelEntitySnapshot entities) {
            currentSelection = selection == null ? AcpSelectionContext.EMPTY : selection;
            currentEntities = entities == null ? AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL : entities;
            final boolean hasSelection = currentSelection.hasSelection();
            if (hasSelection) {
                refreshChipAppearance();
            }
            setExpanded(hasSelection, AcpMotion.STRIP_EXPAND_MS, null);
            revalidate();
            repaint();
        }

        /**
         * Refreshes the cached model entity snapshot used to label selected objects.
         *
         * @param entities updated model entity snapshot
         */
        public void updateEntities(final AcpModelEntityIndex.ModelEntitySnapshot entities) {
            currentEntities = entities == null ? AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL : entities;
            if (currentSelection.hasSelection()) {
                refreshChipAppearance();
                revalidate();
                repaint();
            }
        }

        /**
         * Sets whether selection context is included in the next prompt.
         *
         * @param include {@code true} to include selection context
         */
        public void setIncludeSelection(final boolean include) {
            includeSelection.set(include);
            refreshChipAppearance();
            repaint();
        }

        /**
         * Returns whether selection context is currently included.
         *
         * @return {@code true} when selection context is included
         */
        public boolean isSelectionIncluded() {
            return includeSelection.get();
        }

        /**
         * Returns the latest selection context displayed by this strip.
         *
         * @return current selection context
         */
        public AcpSelectionContext selectionContext() {
            return currentSelection;
        }

        /**
         * Returns the toggle chip button component.
         *
         * @return selection chip button
         */
        public JButton chipButton() {
            return chip;
        }

        private void toggleInclude() {
            includeSelection.set(!includeSelection.get());
            refreshChipAppearance();
            repaint();
        }

        private void refreshChipAppearance() {
            final boolean included = includeSelection.get();
            chip.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, included);
            chip.setSelected(included);
            final String summary = buildSummaryText(currentSelection, currentEntities);
            final String label = localization.format(SUMMARY_KEY, summary);
            chip.setText(truncate(label, MAX_LABEL_CHARS));
            chip.setToolTipText(buildTooltip(currentSelection, currentEntities, included));
        }

        private String buildSummaryText(
                final AcpSelectionContext selection, final AcpModelEntityIndex.ModelEntitySnapshot entities) {
            if (!selection.hasSelection()) {
                return "";
            }
            final List<String> parts = new ArrayList<>();
            final int count = selection.selectedObjectIds().size();
            if (count == 1) {
                parts.add(displayName(selection.selectedObjectIds().get(0), entities));
            } else if (count > 1) {
                parts.add(localization.format(COUNT_KEY, count));
            }
            selection
                    .activeArtMeshId()
                    .filter(id ->
                            count != 1 || !selection.selectedObjectIds().get(0).equals(id))
                    .ifPresent(id -> parts.add(displayName(id, entities)));
            selection
                    .activeDeformerId()
                    .filter(id ->
                            count != 1 || !selection.selectedObjectIds().get(0).equals(id))
                    .ifPresent(id -> parts.add(displayName(id, entities)));
            selection.activeParameterId().ifPresent(id -> parts.add(displayName(id, entities)));
            return String.join(SEPARATOR, parts);
        }

        private String buildTooltip(
                final AcpSelectionContext selection,
                final AcpModelEntityIndex.ModelEntitySnapshot entities,
                final boolean included) {
            final StringBuilder tip = new StringBuilder();
            tip.append(localization.text(included ? INCLUDED_HINT_KEY : EXCLUDED_HINT_KEY));
            if (!selection.selectedObjectIds().isEmpty()) {
                tip.append(" | ");
                final int shown = Math.min(selection.selectedObjectIds().size(), MAX_TOOLTIP_IDS);
                for (int i = 0; i < shown; i++) {
                    if (i > 0) tip.append(", ");
                    tip.append(displayName(selection.selectedObjectIds().get(i), entities));
                }
                if (selection.selectedObjectIds().size() > shown) {
                    tip.append(" (+")
                            .append(selection.selectedObjectIds().size() - shown)
                            .append(')');
                }
            }
            selection
                    .activeArtMeshId()
                    .ifPresent(id -> tip.append(" | ArtMesh: ").append(displayName(id, entities)));
            selection
                    .activeDeformerId()
                    .ifPresent(id -> tip.append(" | Deformer: ").append(displayName(id, entities)));
            selection
                    .activeParameterId()
                    .ifPresent(id -> tip.append(" | Parameter: ").append(displayName(id, entities)));
            return tip.toString();
        }

        private static String displayName(final String id, final AcpModelEntityIndex.ModelEntitySnapshot entities) {
            if (entities == null) return id;
            return entities.findById(id)
                    .map(AcpModelEntityIndex.ModelEntity::name)
                    .orElse(id);
        }

        private static String truncate(final String text, final int maxChars) {
            if (text == null || text.length() <= maxChars) return text == null ? "" : text;
            return text.substring(
                            0, dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.safePrefixLength(text, maxChars - 1))
                    + "…";
        }
    }
}
