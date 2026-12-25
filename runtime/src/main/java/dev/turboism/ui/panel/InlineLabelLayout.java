package dev.turboism.ui.panel;

import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.font.FontRenderContext;
import java.awt.font.GraphicAttribute;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.Rectangle2D;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import javax.swing.Icon;

/**
 * Shared non-HTML {@link TextLayout} engine for painting {@link UiInlineLabel} runs with inline
 * icons and optional object-name emphasis.
 */
final class InlineLabelLayout {
    static final int LOGICAL_ICON_SIZE = 16;
    static final int ICON_GAP = 2;
    static final int MAX_NATURAL_WIDTH = 640;
    private static final char ICON_PLACEHOLDER = '\uFFFC';

    private InlineLabelLayout() {}

    static List<ResolvedRun> resolveRuns(
            final UiInlineLabel label,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final boolean disabled) {
        final List<ResolvedRun> resolved = new ArrayList<>(label.runs().size());
        for (UiInlineLabel.Run run : label.runs()) {
            if (run instanceof UiInlineLabel.TextRun text) {
                resolved.add(new ResolvedRun(text.text(), null));
            } else if (run instanceof UiInlineLabel.IconRun iconRun) {
                Icon icon = null;
                try {
                    icon = iconResolver
                            .apply(iconRun.icon(), disabled)
                            .filter(value -> value.getIconWidth() > 0 && value.getIconHeight() > 0)
                            .orElse(null);
                } catch (RuntimeException ignored) {
                    // A display resolver is optional. A failed/missing icon must degrade to the
                    // run's localized text rather than disabling or breaking the row.
                }
                resolved.add(new ResolvedRun(iconRun.fallbackText(), icon));
            } else {
                throw new IllegalArgumentException("unsupported inline label run: " + run.getClass());
            }
        }
        return List.copyOf(resolved);
    }

    static LabelLayout layout(
            final List<ResolvedRun> runs,
            final Font font,
            final FontRenderContext fontRenderContext,
            final int maximumWidth,
            final Component component,
            final boolean emphasizeObjectNames) {
        final int width = Math.max(1, maximumWidth);
        final ParagraphsBuilder paragraphs = new ParagraphsBuilder(component);
        boolean bold = false;
        for (ResolvedRun run : runs) {
            if (emphasizeObjectNames && run.fallbackText().isEmpty()) {
                bold = !bold;
            } else if (run.icon() != null) {
                paragraphs.appendIcon(run.icon());
            } else {
                paragraphs.appendText(run.fallbackText(), bold);
            }
        }
        paragraphs.finish();

        final List<VisualLine> lines = new ArrayList<>();
        int maximumLineWidth = 0;
        int totalHeight = 0;
        for (ParagraphBuilder paragraph : paragraphs.paragraphs()) {
            if (paragraph.isEmpty()) {
                final int lineHeight = emptyLineHeight(font, fontRenderContext);
                lines.add(new VisualLine(null, 0, lineHeight));
                totalHeight += lineHeight;
                continue;
            }

            final AttributedString attributed = paragraph.toAttributedString(font);
            final AttributedCharacterIterator iterator = attributed.getIterator();
            final LineBreakMeasurer measurer = new LineBreakMeasurer(iterator, fontRenderContext);
            final int end = iterator.getEndIndex();
            boolean emitted = false;
            while (measurer.getPosition() < end) {
                final TextLayout textLayout = measurer.nextLayout(width);
                if (textLayout == null) {
                    break;
                }
                final int lineWidth = Math.max(0, (int) Math.ceil(textLayout.getAdvance()));
                final int lineHeight = Math.max(
                        1, (int) Math.ceil(textLayout.getAscent() + textLayout.getDescent() + textLayout.getLeading()));
                lines.add(new VisualLine(textLayout, lineWidth, lineHeight));
                maximumLineWidth = Math.max(maximumLineWidth, lineWidth);
                totalHeight += lineHeight;
                emitted = true;
            }
            if (!emitted) {
                final int lineHeight = emptyLineHeight(font, fontRenderContext);
                lines.add(new VisualLine(null, 0, lineHeight));
                totalHeight += lineHeight;
            }
        }
        return new LabelLayout(List.copyOf(lines), maximumLineWidth, totalHeight);
    }

    private static int emptyLineHeight(final Font font, final FontRenderContext fontRenderContext) {
        return Math.max(
                1, (int) Math.ceil(font.getLineMetrics("", fontRenderContext).getHeight()));
    }

    private static final class ParagraphsBuilder {
        private final Component component;
        private final List<ParagraphBuilder> paragraphs = new ArrayList<>();
        private ParagraphBuilder current;
        private boolean suppressLeadingLf;

        private ParagraphsBuilder(final Component component) {
            this.component = Objects.requireNonNull(component, "component");
            this.current = new ParagraphBuilder(component);
        }

        void appendText(final String value, final boolean bold) {
            Objects.requireNonNull(value, "value");
            for (int index = 0; index < value.length(); index++) {
                final char character = value.charAt(index);
                if (suppressLeadingLf) {
                    suppressLeadingLf = false;
                    if (character == '\n') {
                        continue;
                    }
                }
                if (character == '\r' || character == '\n') {
                    paragraphs.add(current);
                    current = new ParagraphBuilder(component);
                    suppressLeadingLf = character == '\r';
                } else {
                    final int start = index;
                    index++;
                    while (index < value.length()) {
                        final char next = value.charAt(index);
                        if (next == '\r' || next == '\n') {
                            break;
                        }
                        index++;
                    }
                    current.appendText(value.substring(start, index), bold);
                    index--;
                }
            }
        }

        void appendIcon(final Icon icon) {
            suppressLeadingLf = false;
            current.appendIcon(icon);
        }

        void finish() {
            paragraphs.add(current);
        }

        List<ParagraphBuilder> paragraphs() {
            return paragraphs;
        }
    }

    private static final class ParagraphBuilder {
        private final Component component;
        private final StringBuilder text = new StringBuilder();
        private final List<IconPlacement> icons = new ArrayList<>();
        private List<TextRange> objectNames = List.of();

        private ParagraphBuilder(final Component component) {
            this.component = Objects.requireNonNull(component, "component");
        }

        void appendText(final String value, final boolean bold) {
            final int start = text.length();
            text.append(value);
            if (bold) {
                if (objectNames.isEmpty()) {
                    objectNames = new ArrayList<>();
                }
                objectNames.add(new TextRange(start, text.length()));
            }
        }

        void appendIcon(final Icon icon) {
            final int start = text.length();
            text.append(ICON_PLACEHOLDER);
            icons.add(new IconPlacement(start, new IconGraphicAttribute(icon, component)));
        }

        boolean isEmpty() {
            return text.length() == 0;
        }

        AttributedString toAttributedString(final Font font) {
            final AttributedString attributed = new AttributedString(text.toString());
            attributed.addAttribute(TextAttribute.FONT, font);
            if (!objectNames.isEmpty()) {
                final Font boldFont = font.deriveFont(font.getStyle() | Font.BOLD);
                for (TextRange name : objectNames) {
                    attributed.addAttribute(TextAttribute.FONT, boldFont, name.start(), name.end());
                }
            }
            for (IconPlacement placement : icons) {
                attributed.addAttribute(
                        TextAttribute.CHAR_REPLACEMENT,
                        placement.attribute(),
                        placement.start(),
                        placement.start() + 1);
            }
            return attributed;
        }
    }

    private static final class IconGraphicAttribute extends GraphicAttribute {
        private final Icon icon;
        private final Component component;

        private IconGraphicAttribute(final Icon icon, final Component component) {
            super(TOP_ALIGNMENT);
            this.icon = Objects.requireNonNull(icon, "icon");
            this.component = Objects.requireNonNull(component, "component");
        }

        @Override
        public float getAscent() {
            return LOGICAL_ICON_SIZE;
        }

        @Override
        public float getDescent() {
            return 0;
        }

        @Override
        public float getAdvance() {
            return LOGICAL_ICON_SIZE + (2f * ICON_GAP);
        }

        @Override
        public Rectangle2D getBounds() {
            return new Rectangle2D.Float(ICON_GAP, -LOGICAL_ICON_SIZE, LOGICAL_ICON_SIZE, LOGICAL_ICON_SIZE);
        }

        @Override
        public void draw(final Graphics2D graphics, final float x, final float y) {
            final int width = icon.getIconWidth();
            final int height = icon.getIconHeight();
            if (width <= 0 || height <= 0) return;
            final Graphics2D iconGraphics = (Graphics2D) graphics.create();
            try {
                iconGraphics.translate(x + ICON_GAP, y - LOGICAL_ICON_SIZE);
                iconGraphics.scale((double) LOGICAL_ICON_SIZE / width, (double) LOGICAL_ICON_SIZE / height);
                icon.paintIcon(component, iconGraphics, 0, 0);
            } finally {
                iconGraphics.dispose();
            }
        }
    }

    record ResolvedRun(String fallbackText, Icon icon) {}

    private record TextRange(int start, int end) {}

    private record IconPlacement(int start, IconGraphicAttribute attribute) {}

    record VisualLine(TextLayout layout, int width, int height) {}

    record LabelLayout(List<VisualLine> lines, int width, int height) {}
}
