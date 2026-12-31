package dev.turboism.plugin.acp.ui.transcript;

import dev.turboism.plugin.acp.ui.render.AcpFonts;
import dev.turboism.plugin.acp.ui.render.AcpMarkdownTableFont;
import dev.turboism.plugin.acp.ui.render.AcpMarkdownTableRenderer;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.ImageIcon;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** Renders the common ACP Markdown subset into native Swing text, without interpreting HTML. */
public final class AcpMessageRenderer {
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+)$");
    private static final Pattern LIST = Pattern.compile("^(\\s*)(?:[-+*]|(\\d+)[.)])\\s+(.*)$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");
    private static final Pattern IMAGE = Pattern.compile("^!\\[[^\\]]*\\]\\((.+)\\)$");
    private static final Pattern HORIZONTAL_RULE = Pattern.compile("^ {0,3}(?:([-*_])(?: *\\1){2,}) *$");

    private static final int HEADING_BASE_FONT_SIZE = 22;
    private static final int FINGERPRINT_WINDOW = 64;
    private static final int HASH_MULTIPLIER = 31;

    private static final float PARAGRAPH_SPACE_ABOVE = 6F;
    private static final float PARAGRAPH_SPACE_BELOW = 2F;
    private static final float COMPACT_SPACE_BELOW = 0F;
    private static final float BASE_LEFT_INDENT = 4F;
    private static final float FENCED_LEFT_INDENT = 12F;
    private static final float BASE_RIGHT_INDENT = 8F;
    private static final int HORIZONTAL_RULE_WIDTH = 40;
    private static final AcpMarkdownTableRenderer.GridCaps TABLE_GRID_CAPS = new AcpMarkdownTableRenderer.GridCaps(
            AcpTranscriptEditorKit.TABLE_GRID_CAP_TOP,
            AcpTranscriptEditorKit.TABLE_GRID_CAP_NONE,
            AcpTranscriptEditorKit.TABLE_GRID_CAP_BOTTOM);

    private AcpMessageRenderer() {}

    /**
     * Handles insert.
     *
     * @param document the document
     * @param offset the offset
     * @param text the text
     * @param base the base
     * @param markdown the markdown
     * @return the result
     * @throws BadLocationException if inserting into the styled document fails
     */
    public static StreamRender insert(
            final StyledDocument document,
            final int offset,
            final String text,
            final SimpleAttributeSet base,
            final boolean markdown)
            throws BadLocationException {
        return insert(document, offset, text, base, markdown, Map.of());
    }

    /**
     * Renders {@code text} at {@code offset} and returns the incremental position of the
     * trailing uncommitted block, which {@link #append} re-renders when the message grows.
     * @param document the document
     * @param offset the offset
     * @param text the text
     * @param base the base
     * @param markdown the markdown
     * @param images the images
     * @return the result
     * @throws BadLocationException if inserting into the styled document fails
     */
    public static StreamRender insert(
            final StyledDocument document,
            final int offset,
            final String text,
            final SimpleAttributeSet base,
            final boolean markdown,
            final Map<String, ImageIcon> images)
            throws BadLocationException {
        final Cursor cursor = new Cursor(markdown, null, false);
        final Writer writer = new Writer(document, offset);
        final int committedEnd = committedBoundary(text, 0, markdown, cursor.fence);
        renderSequence(document, writer, text, cursor, 0, committedEnd, base, images);
        final StreamRender state = new StreamRender(markdown);
        state.fence = cursor.fence;
        state.paragraphBreak = cursor.paragraphBreak;
        state.committedSource = committedEnd;
        state.committedFingerprint = boundaryFingerprint(text, committedEnd);
        state.tailDocumentStart = writer.offset;
        final int tailStart = writer.offset;
        renderTail(
                document,
                writer,
                text,
                new Cursor(markdown, cursor.fence, cursor.paragraphBreak),
                committedEnd,
                base,
                images);
        state.tailLength = writer.offset - tailStart;
        return state;
    }

    /**
     * Re-renders only the trailing uncommitted block of a growing message and commits newly
     * completed lines or closed tables. The result matches a full {@link #insert}.
     *
     * @param document target styled transcript document
     * @param state incremental stream rendering cursor
     * @param source full accumulated message text
     * @param base base paragraph and character style attributes
     * @param markdown {@code true} to render Markdown formatting
     * @param images inline image icons keyed by placeholder token
     * @return {@code false} when the recorded position no longer matches the source or the
     *         document, and the caller must fall back to a full render
     * @throws BadLocationException if document replacement fails
     */
    public static boolean append(
            final StyledDocument document,
            final StreamRender state,
            final CharSequence source,
            final SimpleAttributeSet base,
            final boolean markdown,
            final Map<String, ImageIcon> images)
            throws BadLocationException {
        if (state == null || state.markdown != markdown) return false;
        if (source.length() < state.committedSource) return false;
        if (boundaryFingerprint(source, state.committedSource) != state.committedFingerprint) return false;
        if (state.tailDocumentStart < 0 || state.tailDocumentStart + state.tailLength > document.getLength()) {
            return false;
        }
        document.remove(state.tailDocumentStart, state.tailLength);
        final Writer writer = new Writer(document, state.tailDocumentStart);
        final Cursor cursor = new Cursor(markdown, state.fence, state.paragraphBreak);
        final int committedEnd = committedBoundary(source, state.committedSource, markdown, cursor.fence);
        renderSequence(document, writer, source, cursor, state.committedSource, committedEnd, base, images);
        state.fence = cursor.fence;
        state.paragraphBreak = cursor.paragraphBreak;
        state.committedSource = committedEnd;
        state.committedFingerprint = boundaryFingerprint(source, committedEnd);
        state.tailLength = 0;
        final int tailStart = writer.offset;
        state.tailDocumentStart = tailStart;
        renderTail(
                document,
                writer,
                source,
                new Cursor(markdown, state.fence, state.paragraphBreak),
                committedEnd,
                base,
                images);
        state.tailLength = writer.offset - tailStart;
        return true;
    }

    /**
     * Index after the last complete line or closed table block at or after {@code from}.
     * Candidate or active pipe-table blocks remain uncommitted until a non-table line closes them.
     */
    private static int committedBoundary(
            final CharSequence source, final int from, final boolean markdown, final String initialFence) {
        final int limit = lastNewlineBoundary(source, from);
        if (!markdown || limit == from) {
            return limit;
        }
        String fence = initialFence;
        int safeCommit = from;
        int candidateTableStart = -1;
        int candidateColumns = 0;
        boolean inTable = false;
        int index = from;
        while (index < limit) {
            final int lineBreak = nextLineBreak(source, index, limit, true);
            final int lineEnd = lineBreak < 0 ? limit : lineBreak;
            final int nextIndex = lineBreak < 0 ? limit : skipLineBreak(source, lineBreak);
            final String line = source.subSequence(index, lineEnd).toString();
            final String nextFence = toggleFence(fence, line);
            if (!Objects.equals(fence, nextFence) || nextFence != null) {
                fence = nextFence;
                candidateTableStart = -1;
                candidateColumns = 0;
                inTable = false;
                safeCommit = nextIndex;
                index = nextIndex;
                continue;
            }
            if (inTable) {
                if (isTableContinuationRow(line)) {
                    index = nextIndex;
                    continue;
                }
                inTable = false;
                candidateTableStart = -1;
                candidateColumns = 0;
                safeCommit = index;
            }
            if (candidateTableStart >= 0) {
                if (AcpMarkdownTableRenderer.parseTableAlignments(line, candidateColumns) != null) {
                    inTable = true;
                    index = nextIndex;
                    continue;
                }
                candidateTableStart = -1;
                candidateColumns = 0;
                safeCommit = index;
            }
            final List<String> headerCells =
                    isPotentialTableRow(line) ? AcpMarkdownTableRenderer.splitTableCells(line) : List.of();
            if (!headerCells.isEmpty()) {
                candidateTableStart = index;
                candidateColumns = headerCells.size();
            } else {
                safeCommit = nextIndex;
            }
            index = nextIndex;
        }
        return safeCommit;
    }

    private static int lastNewlineBoundary(final CharSequence source, final int from) {
        for (int index = source.length() - 1; index >= from; index--) {
            if (source.charAt(index) == '\n') {
                return index + 1;
            }
        }
        return from;
    }

    private static int boundaryFingerprint(final CharSequence source, final int boundary) {
        int hash = boundary;
        final int from = Math.max(0, boundary - FINGERPRINT_WINDOW);
        for (int index = from; index < boundary; index++) {
            hash = HASH_MULTIPLIER * hash + source.charAt(index);
        }
        return hash;
    }

    private static void renderTail(
            final StyledDocument document,
            final Writer writer,
            final CharSequence source,
            final Cursor cursor,
            final int from,
            final SimpleAttributeSet base,
            final Map<String, ImageIcon> images)
            throws BadLocationException {
        if (from >= source.length()) {
            // The source ended with a newline; render the trailing empty line uniformly.
            renderLine(document, writer, "", cursor, base, images);
            return;
        }
        renderSequence(document, writer, source, cursor, from, source.length(), base, images);
    }

    private static void renderSequence(
            final StyledDocument document,
            final Writer writer,
            final CharSequence source,
            final Cursor cursor,
            final int from,
            final int to,
            final SimpleAttributeSet base,
            final Map<String, ImageIcon> images)
            throws BadLocationException {
        int index = from;
        while (index < to) {
            final int lineBreak = nextLineBreak(source, index, to, cursor.markdown);
            final int lineEnd = lineBreak < 0 ? to : lineBreak;
            final int nextIndex = lineBreak < 0 ? -1 : skipLineBreak(source, lineBreak);
            final String line = source.subSequence(index, lineEnd).toString();
            if (cursor.markdown
                    && cursor.fence == null
                    && nextIndex >= 0
                    && nextIndex < to
                    && isPotentialTableRow(line)) {
                final List<String> headerCells = AcpMarkdownTableRenderer.splitTableCells(line);
                if (!headerCells.isEmpty()) {
                    final int secondBreak = nextLineBreak(source, nextIndex, to, true);
                    final int secondEnd = secondBreak < 0 ? to : secondBreak;
                    final String secondLine =
                            source.subSequence(nextIndex, secondEnd).toString();
                    final List<AcpMarkdownTableRenderer.Alignment> alignments =
                            AcpMarkdownTableRenderer.parseTableAlignments(secondLine, headerCells.size());
                    if (alignments != null) {
                        final List<List<String>> rows = new ArrayList<>();
                        int tableCursor = secondBreak < 0 ? to : skipLineBreak(source, secondBreak);
                        while (tableCursor < to) {
                            final int rowBreak = nextLineBreak(source, tableCursor, to, true);
                            final int rowEnd = rowBreak < 0 ? to : rowBreak;
                            final String rowLine =
                                    source.subSequence(tableCursor, rowEnd).toString();
                            if (!isTableContinuationRow(rowLine)) {
                                break;
                            }
                            rows.add(AcpMarkdownTableRenderer.normalizeRowCells(
                                    AcpMarkdownTableRenderer.splitTableCells(rowLine), headerCells.size()));
                            if (rowBreak < 0) {
                                tableCursor = to;
                                break;
                            }
                            tableCursor = skipLineBreak(source, rowBreak);
                        }
                        renderTable(document, writer, cursor, headerCells, alignments, rows, base);
                        if (tableCursor >= to) return;
                        index = tableCursor;
                        continue;
                    }
                }
            }
            renderLine(document, writer, line, cursor, base, images);
            if (nextIndex < 0) return;
            index = nextIndex;
        }
    }

    private static int nextLineBreak(
            final CharSequence source, final int from, final int to, final boolean carriageReturn) {
        for (int index = from; index < to; index++) {
            final char current = source.charAt(index);
            if (current == '\n' || (carriageReturn && current == '\r')) {
                return index;
            }
        }
        return -1;
    }

    private static int skipLineBreak(final CharSequence source, final int lineBreak) {
        if (source.charAt(lineBreak) == '\r'
                && lineBreak + 1 < source.length()
                && source.charAt(lineBreak + 1) == '\n') {
            return lineBreak + 2;
        }
        return lineBreak + 1;
    }

    private static String toggleFence(final String currentFence, final String line) {
        final Matcher marker = FENCE.matcher(line);
        if (!marker.matches()) {
            return currentFence;
        }
        if (currentFence == null) {
            return marker.group(1);
        }
        if (marker.group(1).charAt(0) == currentFence.charAt(0)
                && marker.group(1).length() >= currentFence.length()
                && marker.group(2).isBlank()) {
            return null;
        }
        return currentFence;
    }

    private static void renderLine(
            final StyledDocument document,
            final Writer writer,
            final String line,
            final Cursor cursor,
            final SimpleAttributeSet base,
            final Map<String, ImageIcon> images)
            throws BadLocationException {
        if (cursor.markdown) {
            final String nextFence = toggleFence(cursor.fence, line);
            if (!Objects.equals(cursor.fence, nextFence)) {
                cursor.fence = nextFence;
                return;
            }
            if (cursor.fence == null && line.isBlank()) {
                cursor.paragraphBreak = true;
                return;
            }
        }
        final SimpleAttributeSet style = new SimpleAttributeSet(base);
        final int start = writer.offset;
        if (cursor.markdown && cursor.fence != null) {
            codeStyle(style, line);
            writer.append(line + "\n", style);
        } else if (cursor.markdown) {
            final Matcher image = IMAGE.matcher(line);
            if (image.matches() && images.containsKey(image.group(1))) {
                final SimpleAttributeSet imageStyle = new SimpleAttributeSet(base);
                StyleConstants.setIcon(imageStyle, images.get(image.group(1)));
                writer.append(" ", imageStyle);
                writer.append("\n", base);
                return;
            }
            final Matcher heading = HEADING.matcher(line);
            final Matcher list = LIST.matcher(line);
            if (heading.matches()) {
                StyleConstants.setBold(style, true);
                StyleConstants.setFontSize(
                        style, HEADING_BASE_FONT_SIZE - heading.group(1).length());
                inline(writer, heading.group(2), style);
            } else if (HORIZONTAL_RULE.matcher(line).matches()) {
                StyleConstants.setForeground(style, AcpChatTheme.muted());
                writer.append(AcpMarkdownTableFont.BOX_HORIZONTAL.repeat(HORIZONTAL_RULE_WIDTH), style);
            } else if (list.matches()) {
                writer.append(list.group(1) + (list.group(2) == null ? "• " : list.group(2) + ". "), style);
                inline(writer, list.group(3), style);
            } else if (line.startsWith("> ")) {
                StyleConstants.setItalic(style, true);
                writer.append("│ ", style);
                inline(writer, line.substring(2), style);
            } else {
                inline(writer, line, style);
            }
            writer.append("\n", style);
        } else {
            writer.append(line + "\n", style);
        }
        final boolean fenced = cursor.markdown && cursor.fence != null;
        applyParagraphSpacing(
                document,
                start,
                writer.offset - start,
                !fenced && cursor.paragraphBreak ? PARAGRAPH_SPACE_ABOVE : 0F,
                fenced ? COMPACT_SPACE_BELOW : PARAGRAPH_SPACE_BELOW,
                fenced ? FENCED_LEFT_INDENT : BASE_LEFT_INDENT);
        cursor.paragraphBreak = false;
    }

    private static void applyParagraphSpacing(
            final StyledDocument document,
            final int start,
            final int length,
            final float spaceAbove,
            final float spaceBelow,
            final float leftIndent) {
        document.setParagraphAttributes(
                start, length, paragraphSpacingAttributes(spaceAbove, spaceBelow, leftIndent), false);
    }

    private static SimpleAttributeSet paragraphSpacingAttributes(
            final float spaceAbove, final float spaceBelow, final float leftIndent) {
        final SimpleAttributeSet paragraph = new SimpleAttributeSet();
        StyleConstants.setSpaceAbove(paragraph, spaceAbove);
        StyleConstants.setSpaceBelow(paragraph, spaceBelow);
        StyleConstants.setLeftIndent(paragraph, leftIndent);
        StyleConstants.setRightIndent(paragraph, BASE_RIGHT_INDENT);
        return paragraph;
    }

    private static void applyTableParagraphSpacing(
            final StyledDocument document,
            final int start,
            final int length,
            final float spaceAbove,
            final float spaceBelow,
            final int[] gridOffsets,
            final int gridCap) {
        final SimpleAttributeSet paragraph = paragraphSpacingAttributes(spaceAbove, spaceBelow, BASE_LEFT_INDENT);
        paragraph.addAttribute(AcpTranscriptEditorKit.TABLE_GRID_OFFSETS, gridOffsets);
        paragraph.addAttribute(AcpTranscriptEditorKit.TABLE_GRID_CAP, gridCap);
        document.setParagraphAttributes(start, length, paragraph, false);
    }

    private static void renderTable(
            final StyledDocument document,
            final Writer writer,
            final Cursor cursor,
            final List<String> headerCells,
            final List<AcpMarkdownTableRenderer.Alignment> alignments,
            final List<List<String>> bodyRows,
            final SimpleAttributeSet base)
            throws BadLocationException {
        final AcpMarkdownTableRenderer.Sink sink = new AcpMarkdownTableRenderer.Sink() {
            @Override
            public int offset() {
                return writer.offset;
            }

            @Override
            public void append(final String text, final SimpleAttributeSet style) throws BadLocationException {
                writer.append(text, style);
            }

            @Override
            public void applyTableParagraphSpacing(
                    final int start,
                    final int length,
                    final float spaceAbove,
                    final float spaceBelow,
                    final int[] gridOffsets,
                    final int gridCap) {
                AcpMessageRenderer.applyTableParagraphSpacing(
                        document, start, length, spaceAbove, spaceBelow, gridOffsets, gridCap);
            }
        };
        final AcpMarkdownTableRenderer.TableColors colors = new AcpMarkdownTableRenderer.TableColors(
                AcpChatTheme.highlight(), AcpChatTheme.muted(), AcpChatTheme.codeBackground());
        final float firstLineSpaceAbove = cursor.paragraphBreak ? PARAGRAPH_SPACE_ABOVE : 0F;
        AcpMarkdownTableRenderer.renderTable(
                sink,
                headerCells,
                alignments,
                bodyRows,
                base,
                colors,
                firstLineSpaceAbove,
                COMPACT_SPACE_BELOW,
                PARAGRAPH_SPACE_BELOW,
                TABLE_GRID_CAPS);
        cursor.paragraphBreak = false;
    }

    private static SimpleAttributeSet spanAttributeSet(
            final SimpleAttributeSet base, final AcpMarkdownTableRenderer.InlineSpan span) {
        final SimpleAttributeSet style = new SimpleAttributeSet(base);
        if (span.code()) {
            codeStyle(style, span.text());
            return style;
        }
        if (span.bold()) {
            StyleConstants.setBold(style, true);
        }
        if (span.italic()) {
            StyleConstants.setItalic(style, true);
        }
        return style;
    }

    /**
     * Returns the monospace column display width of a Unicode code point.
     *
     * @param codePoint Unicode code point
     * @return display column width
     */
    public static int codePointDisplayWidth(final int codePoint) {
        return AcpMarkdownTableFont.codePointDisplayWidth(codePoint);
    }

    private static boolean isPotentialTableRow(final String line) {
        return !line.isBlank()
                && !FENCE.matcher(line).matches()
                && !HEADING.matcher(line).matches()
                && !LIST.matcher(line).matches()
                && !HORIZONTAL_RULE.matcher(line).matches()
                && !line.startsWith("> ")
                && AcpMarkdownTableRenderer.hasUnescapedPipeOutsideCode(line);
    }

    private static boolean isTableContinuationRow(final String line) {
        return isPotentialTableRow(line);
    }

    private static void inline(final Writer writer, final String text, final SimpleAttributeSet base)
            throws BadLocationException {
        final List<AcpMarkdownTableRenderer.InlineSpan> spans = new ArrayList<>();
        AcpMarkdownTableRenderer.parseInline(text, false, false, spans);
        for (AcpMarkdownTableRenderer.InlineSpan span : spans) {
            writer.append(span.text(), spanAttributeSet(base, span));
        }
    }

    private static void codeStyle(final SimpleAttributeSet style, final String text) {
        StyleConstants.setFontFamily(style, AcpFonts.codeFontFamilyFor(text));
        StyleConstants.setBackground(style, AcpChatTheme.codeBackground());
        StyleConstants.setItalic(style, false);
        StyleConstants.setBold(style, false);
    }

    /**
     * Computes the font size used for rendered Markdown tables relative to base attributes.
     *
     * @param base base text attribute set
     * @return table font size in points
     */
    public static int tableFontSize(final SimpleAttributeSet base) {
        return AcpMarkdownTableFont.tableFontSize(base);
    }

    /**
     * Resolves the monospace family that renders every table glyph on a whole number of space widths.
     *
     * @param size table font size in points
     * @return resolved monospace font family name
     */
    public static String tableFontFamily(final int size) {
        return AcpMarkdownTableFont.resolve(size).family();
    }

    /**
     * Returns the box-drawing or ASCII border glyph set for the resolved table font.
     *
     * @param size table font size in points
     * @return table border glyph set
     */
    public static TableGlyphs tableGlyphs(final int size) {
        return AcpMarkdownTableFont.resolve(size).glyphs().boxed() ? TableGlyphs.BOXED : TableGlyphs.ASCII;
    }

    /**
     * Returns the column width occupied by each table border glyph.
     *
     * @param size table font size in points
     * @return border width in space columns
     */
    public static int tableBorderColumns(final int size) {
        return AcpMarkdownTableFont.resolve(size).borderColumns();
    }

    /**
     * Measures rendered table columns with the resolved table font metrics.
     *
     * @param text cell text to measure
     * @param size table font size in points
     * @return display width in columns
     */
    public static int tableDisplayWidth(final String text, final int size) {
        return AcpMarkdownTableFont.tableDisplayWidth(text, size);
    }

    /**
     * Reports whether every glyph advance is an exact integer multiple of the space advance.
     *
     * @param family font family name
     * @param size font size in points
     * @return {@code true} when glyph advances align to whole space columns
     */
    public static boolean isAlignedTableFont(final String family, final int size) {
        return AcpMarkdownTableFont.isAlignedTableFont(family, size);
    }

    /**
     * Border glyph set used to render Markdown tables.
     *
     * @param topLeft top-left corner glyph
     * @param topTee top T-junction glyph
     * @param topRight top-right corner glyph
     * @param midLeft middle-left T-junction glyph
     * @param midCross center cross junction glyph
     * @param midRight middle-right T-junction glyph
     * @param bottomLeft bottom-left corner glyph
     * @param bottomTee bottom T-junction glyph
     * @param bottomRight bottom-right corner glyph
     * @param horizontal horizontal rule glyph
     * @param vertical vertical divider glyph
     */
    public record TableGlyphs(
            String topLeft,
            String topTee,
            String topRight,
            String midLeft,
            String midCross,
            String midRight,
            String bottomLeft,
            String bottomTee,
            String bottomRight,
            String horizontal,
            String vertical) {
        static final TableGlyphs BOXED = from(AcpMarkdownTableFont.Glyphs.BOXED);
        /** Fallback ASCII table border glyph set. */
        public static final TableGlyphs ASCII = from(AcpMarkdownTableFont.Glyphs.ASCII);

        private static TableGlyphs from(final AcpMarkdownTableFont.Glyphs glyphs) {
            return new TableGlyphs(
                    glyphs.topLeft(),
                    glyphs.topTee(),
                    glyphs.topRight(),
                    glyphs.midLeft(),
                    glyphs.midCross(),
                    glyphs.midRight(),
                    glyphs.bottomLeft(),
                    glyphs.bottomTee(),
                    glyphs.bottomRight(),
                    glyphs.horizontal(),
                    glyphs.vertical());
        }
    }

    /** Line-rendering state that must survive a stream chunk boundary. */
    private static final class Cursor {
        private final boolean markdown;
        private String fence;
        private boolean paragraphBreak;

        private Cursor(final boolean markdown, final String fence, final boolean paragraphBreak) {
            this.markdown = markdown;
            this.fence = fence;
            this.paragraphBreak = paragraphBreak;
        }
    }

    /**
     * Incremental position of one streamed message: the raw source offset already covered by
     * committed lines, the fence and paragraph state at that boundary, and the document range
     * of the trailing uncommitted block that the next chunk replaces.
     */
    public static final class StreamRender {
        private final boolean markdown;
        private int committedSource;
        private int committedFingerprint;
        private String fence;
        private boolean paragraphBreak;
        private int tailDocumentStart = -1;
        private int tailLength;

        private StreamRender(final boolean markdown) {
            this.markdown = markdown;
        }

        /**
         * Returns the document offset where the uncommitted tail block begins.
         *
         * @return start offset in the styled document, or {@code -1} if unset
         */
        public int tailDocumentStart() {
            return tailDocumentStart;
        }

        /**
         * Returns the length in characters of the uncommitted tail block.
         *
         * @return tail block length
         */
        public int tailLength() {
            return tailLength;
        }

        /**
         * Shifts the recorded tail start offset after earlier document insertions or removals.
         *
         * @param delta signed offset adjustment in characters
         */
        public void shift(final int delta) {
            if (delta != 0 && tailDocumentStart >= 0) {
                tailDocumentStart += delta;
            }
        }
    }

    private static final class Writer {
        private final StyledDocument document;
        private int offset;

        private Writer(final StyledDocument document, final int offset) {
            this.document = document;
            this.offset = offset;
        }

        private void append(final String text, final SimpleAttributeSet style) throws BadLocationException {
            document.insertString(offset, text, style);
            offset += text.length();
        }
    }
}
