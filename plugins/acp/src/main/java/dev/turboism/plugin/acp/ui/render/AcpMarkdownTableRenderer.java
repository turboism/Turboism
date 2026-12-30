package dev.turboism.plugin.acp.ui.render;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;

/** Markdown pipe-table parsing, column width allocation, cell wrapping, and box-grid rendering. */
public final class AcpMarkdownTableRenderer {

    private static final Pattern TABLE_SEPARATOR_CELL = Pattern.compile("^:?-{1,}:?$");
    private static final String ESCAPABLE_CHARS = "\\`*_{}[]()#+-.!>";
    private static final String INLINE_DELIMITERS = "\\`*_";
    private static final int MAX_TABLE_DISPLAY_WIDTH = 76;
    private static final int MIN_COLUMN_WIDTH = 1;
    private static final int MIN_WRAPPED_COLUMN_WIDTH = 10;
    private static final int CELL_HORIZONTAL_PADDING = 2;
    private static final double WORD_BREAK_PENALTY = 100_000.0;
    private static final double KINSOKU_BREAK_PENALTY = 10_000_000.0;
    private static final double SEPARATOR_BREAK_PENALTY = 4.0;
    private static final double DOT_BREAK_PENALTY = 64.0;
    private static final String NO_LINE_START = "，。、；：？！）】》」』〉〕〗〙〛…—,.!?;:)]}";
    private static final String NO_LINE_END = "（【《「『〈〔〖〘〚([{";
    private static final String SEPARATOR_BREAK_CHARS = "-_/";
    private static final String TABLE_BREAKABLE_PUNCTUATION = "…—";
    private static final int FULLWIDTH_ASCII_START = 0xFF01;
    private static final int FULLWIDTH_FORMS_END = 0xFFEF;
    private static final int CJK_PUNCTUATION_START = 0x3000;
    private static final int CJK_PUNCTUATION_END = 0x303F;

    /** Column text alignment parsed from a Markdown separator row. */
    public enum Alignment {
        /** Left-aligned column. */
        LEFT,
        /** Center-aligned column. */
        CENTER,
        /** Right-aligned column. */
        RIGHT
    }

    /**
     * Parsed inline Markdown span with style flags.
     *
     * @param text span text content
     * @param bold whether bold styling applies
     * @param italic whether italic styling applies
     * @param code whether inline code styling applies
     */
    public record InlineSpan(String text, boolean bold, boolean italic, boolean code) {}

    /**
     * Semantic colors used when rendering Markdown tables.
     *
     * @param highlight header text color
     * @param muted border and rule color
     * @param codeBackground inline code span background color
     */
    public record TableColors(Color highlight, Color muted, Color codeBackground) {}

    /**
     * Paragraph grid-cap marker constants passed to the document sink.
     *
     * @param top cap value for top border lines
     * @param none cap value for interior lines
     * @param bottom cap value for bottom border lines
     */
    public record GridCaps(int top, int none, int bottom) {}

    /** Document output sink receiving styled table text and paragraph spacing attributes. */
    public interface Sink {
        /**
         * Returns the current document character offset.
         *
         * @return current offset
         */
        int offset();

        /**
         * Appends styled text to the document.
         *
         * @param text text to append
         * @param style text attributes to apply
         * @throws BadLocationException if insertion into the underlying document fails
         */
        void append(String text, SimpleAttributeSet style) throws BadLocationException;

        /**
         * Applies paragraph spacing and vertical grid metadata to a rendered table line.
         *
         * @param start start offset in the document
         * @param length line length in characters
         * @param spaceAbove space above the paragraph in points
         * @param spaceBelow space below the paragraph in points
         * @param gridOffsets column pixel/character offsets for vertical grid lines
         * @param gridCap grid cap constant ({@link GridCaps#top()}, {@link GridCaps#none()}, or {@link GridCaps#bottom()})
         */
        void applyTableParagraphSpacing(
                int start, int length, float spaceAbove, float spaceBelow, int[] gridOffsets, int gridCap);
    }

    private record WrappedLine(List<InlineSpan> spans, int displayWidth) {}

    private record StyledUnit(String symbol, int width, boolean bold, boolean italic, boolean code) {}

    private AcpMarkdownTableRenderer() {}

    /**
     * Parses inline Markdown emphasis and code delimiters into styled spans.
     *
     * @param text raw inline Markdown text
     * @param bold inherited bold flag
     * @param italic inherited italic flag
     * @param out destination list receiving parsed spans
     */
    public static void parseInline(
            final String text, final boolean bold, final boolean italic, final List<InlineSpan> out) {
        int cursor = 0;
        while (cursor < text.length()) {
            final char current = text.charAt(cursor);
            if (current == '\\'
                    && cursor + 1 < text.length()
                    && ESCAPABLE_CHARS.indexOf(text.charAt(cursor + 1)) >= 0) {
                out.add(new InlineSpan(text.substring(cursor + 1, cursor + 2), bold, italic, false));
                cursor += 2;
                continue;
            }
            final String delimiter;
            if (current == '`') {
                int end = cursor + 1;
                while (end < text.length() && text.charAt(end) == '`') end++;
                delimiter = text.substring(cursor, end);
            } else if (text.startsWith("**", cursor) || text.startsWith("__", cursor)) {
                delimiter = text.substring(cursor, cursor + 2);
            } else if (current == '*') {
                delimiter = "*";
            } else {
                delimiter = null;
            }
            if (delimiter != null) {
                final int end = text.indexOf(delimiter, cursor + delimiter.length());
                if (end > cursor + delimiter.length()) {
                    final String content = text.substring(cursor + delimiter.length(), end);
                    if (current == '`') {
                        out.add(new InlineSpan(content, bold, italic, true));
                    } else if (delimiter.length() == 2) {
                        parseInline(content, true, italic, out);
                    } else {
                        parseInline(content, bold, true, out);
                    }
                    cursor = end + delimiter.length();
                    continue;
                }
            }
            // Unmatched delimiters remain visible until a later stream chunk closes them.
            int next = cursor + 1;
            while (next < text.length() && INLINE_DELIMITERS.indexOf(text.charAt(next)) < 0) next++;
            out.add(new InlineSpan(text.substring(cursor, next), bold, italic, false));
            cursor = next;
        }
    }

    /**
     * Renders a complete box-drawn Markdown table to {@code sink}.
     *
     * @param sink target document sink
     * @param headerCells header row cell texts
     * @param alignments column alignments
     * @param bodyRows body row cell lists
     * @param base base text attribute set
     * @param colors semantic table colors
     * @param firstLineSpaceAbove spacing above the first table line
     * @param compactSpaceBelow spacing below interior table lines
     * @param paragraphSpaceBelow spacing below the final table line
     * @param gridCaps grid cap constants for top, interior, and bottom lines
     * @throws BadLocationException if appending to the document sink fails
     */
    public static void renderTable(
            final Sink sink,
            final List<String> headerCells,
            final List<Alignment> alignments,
            final List<List<String>> bodyRows,
            final SimpleAttributeSet base,
            final TableColors colors,
            final float firstLineSpaceAbove,
            final float compactSpaceBelow,
            final float paragraphSpaceBelow,
            final GridCaps gridCaps)
            throws BadLocationException {
        final int columnCount = headerCells.size();
        final AcpMarkdownTableFont.ResolvedFont tableFont =
                AcpMarkdownTableFont.resolve(AcpMarkdownTableFont.tableFontSize(base));
        final int borderColumns = tableFont.borderColumns();
        final List<List<InlineSpan>> parsedHeader = parseRowSpans(headerCells);
        final List<List<List<InlineSpan>>> parsedBody = new ArrayList<>(bodyRows.size());
        for (List<String> row : bodyRows) {
            parsedBody.add(parseRowSpans(row));
        }
        final int[] columnWidths = computeColumnWidths(columnCount, parsedHeader, parsedBody, tableFont, borderColumns);
        final int[] gridOffsets = tableGridOffsets(columnWidths, tableFont);
        final List<List<WrappedLine>> wrappedHeader = wrapRow(parsedHeader, columnWidths, tableFont);
        final List<List<List<WrappedLine>>> wrappedBody = new ArrayList<>(parsedBody.size());
        boolean anyBodyRowWrapped = false;
        for (List<List<InlineSpan>> row : parsedBody) {
            final List<List<WrappedLine>> wrapped = wrapRow(row, columnWidths, tableFont);
            if (maxCellHeight(wrapped) > 1) {
                anyBodyRowWrapped = true;
            }
            wrappedBody.add(wrapped);
        }

        final AcpMarkdownTableFont.Glyphs glyphs = tableFont.glyphs();
        final SimpleAttributeSet borderStyle = tableBorderStyle(base, tableFont, colors.muted());
        final SimpleAttributeSet cellBase = tableCellStyle(base, tableFont);
        final SimpleAttributeSet headerBase = new SimpleAttributeSet(cellBase);
        StyleConstants.setForeground(headerBase, colors.highlight());
        StyleConstants.setBold(headerBase, true);

        appendBorderLine(
                sink,
                borderLine(glyphs, glyphs.topLeft(), glyphs.topTee(), glyphs.topRight(), columnWidths, borderColumns),
                borderStyle,
                firstLineSpaceAbove,
                compactSpaceBelow,
                gridOffsets,
                gridCaps.top());
        appendTableVisualRow(
                sink,
                wrappedHeader,
                alignments,
                columnWidths,
                headerBase,
                borderStyle,
                glyphs,
                colors.codeBackground(),
                compactSpaceBelow,
                gridOffsets,
                gridCaps.none());
        appendBorderLine(
                sink,
                borderLine(glyphs, glyphs.midLeft(), glyphs.midCross(), glyphs.midRight(), columnWidths, borderColumns),
                borderStyle,
                0F,
                compactSpaceBelow,
                gridOffsets,
                gridCaps.none());
        for (int rowIndex = 0; rowIndex < wrappedBody.size(); rowIndex++) {
            appendTableVisualRow(
                    sink,
                    wrappedBody.get(rowIndex),
                    alignments,
                    columnWidths,
                    cellBase,
                    borderStyle,
                    glyphs,
                    colors.codeBackground(),
                    compactSpaceBelow,
                    gridOffsets,
                    gridCaps.none());
            if (anyBodyRowWrapped && rowIndex < wrappedBody.size() - 1) {
                appendBorderLine(
                        sink,
                        borderLine(
                                glyphs,
                                glyphs.midLeft(),
                                glyphs.midCross(),
                                glyphs.midRight(),
                                columnWidths,
                                borderColumns),
                        borderStyle,
                        0F,
                        compactSpaceBelow,
                        gridOffsets,
                        gridCaps.none());
            }
        }
        appendBorderLine(
                sink,
                borderLine(
                        glyphs,
                        glyphs.bottomLeft(),
                        glyphs.bottomTee(),
                        glyphs.bottomRight(),
                        columnWidths,
                        borderColumns),
                borderStyle,
                0F,
                paragraphSpaceBelow,
                gridOffsets,
                gridCaps.bottom());
    }

    /**
     * Returns whether {@code line} contains at least one unescaped pipe character outside inline code spans.
     *
     * @param line candidate Markdown line
     * @return {@code true} if an unescaped pipe outside backticks is present
     */
    public static boolean hasUnescapedPipeOutsideCode(final String line) {
        boolean inCode = false;
        int tickLen = 0;
        for (int index = 0; index < line.length(); index++) {
            final char current = line.charAt(index);
            if (current == '\\' && !inCode && index + 1 < line.length()) {
                index++;
                continue;
            }
            if (current == '`') {
                int end = index + 1;
                while (end < line.length() && line.charAt(end) == '`') end++;
                final int run = end - index;
                if (!inCode) {
                    inCode = true;
                    tickLen = run;
                } else if (run == tickLen) {
                    inCode = false;
                }
                index = end - 1;
                continue;
            }
            if (!inCode && current == '|') {
                return true;
            }
        }
        return false;
    }

    /**
     * Splits a Markdown pipe-table row into trimmed cell strings, respecting escaped pipes and code spans.
     *
     * @param rawLine raw table row text
     * @return list of parsed cell strings
     */
    public static List<String> splitTableCells(final String rawLine) {
        final String trimmed = rawLine.trim();
        if (trimmed.isEmpty()) {
            return List.of();
        }
        final List<String> cells = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean inCode = false;
        int tickLen = 0;
        int start = trimmed.charAt(0) == '|' ? 1 : 0;
        for (int index = start; index < trimmed.length(); index++) {
            final char ch = trimmed.charAt(index);
            if (ch == '\\' && !inCode && index + 1 < trimmed.length() && trimmed.charAt(index + 1) == '|') {
                current.append('|');
                index++;
                continue;
            }
            if (ch == '`') {
                int end = index + 1;
                while (end < trimmed.length() && trimmed.charAt(end) == '`') end++;
                final int run = end - index;
                if (!inCode) {
                    inCode = true;
                    tickLen = run;
                } else if (run == tickLen) {
                    inCode = false;
                }
                current.append(trimmed, index, end);
                index = end - 1;
                continue;
            }
            if (!inCode && ch == '|') {
                cells.add(current.toString().trim());
                current.setLength(0);
                continue;
            }
            current.append(ch);
        }
        final String trailing = current.toString().trim();
        if (!trailing.isEmpty() || !endsWithUnescapedPipe(trimmed)) {
            cells.add(trailing);
        }
        return cells;
    }

    /**
     * Parses a Markdown table separator row into column alignments, or {@code null} if invalid.
     *
     * @param separatorLine separator row text
     * @param expectedColumns expected number of columns matching the header row
     * @return parsed column alignments, or {@code null} if {@code separatorLine} is not a valid separator
     */
    public static List<Alignment> parseTableAlignments(final String separatorLine, final int expectedColumns) {
        if (expectedColumns <= 0 || !hasUnescapedPipeOutsideCode(separatorLine)) {
            return null;
        }
        final List<String> cells = splitTableCells(separatorLine);
        if (cells.size() != expectedColumns) {
            return null;
        }
        final List<Alignment> alignments = new ArrayList<>(expectedColumns);
        for (String cell : cells) {
            if (!TABLE_SEPARATOR_CELL.matcher(cell).matches()) {
                return null;
            }
            final boolean left = cell.startsWith(":");
            final boolean right = cell.endsWith(":");
            if (left && right) {
                alignments.add(Alignment.CENTER);
            } else if (right) {
                alignments.add(Alignment.RIGHT);
            } else {
                alignments.add(Alignment.LEFT);
            }
        }
        return alignments;
    }

    /**
     * Pads or truncates a parsed cell list to match {@code columnCount}.
     *
     * @param rawCells parsed row cells
     * @param columnCount target column count
     * @return normalized cell list of length {@code columnCount}
     */
    public static List<String> normalizeRowCells(final List<String> rawCells, final int columnCount) {
        final List<String> normalized = new ArrayList<>(columnCount);
        for (int col = 0; col < columnCount; col++) {
            normalized.add(col < rawCells.size() ? rawCells.get(col) : "");
        }
        return normalized;
    }

    private static SimpleAttributeSet tableBorderStyle(
            final SimpleAttributeSet base, final AcpMarkdownTableFont.ResolvedFont tableFont, final Color mutedColor) {
        final SimpleAttributeSet border = new SimpleAttributeSet(base);
        StyleConstants.setFontFamily(border, tableFont.family());
        StyleConstants.setFontSize(border, tableFont.size());
        StyleConstants.setForeground(border, mutedColor);
        StyleConstants.setBold(border, false);
        StyleConstants.setItalic(border, false);
        return border;
    }

    private static SimpleAttributeSet tableCellStyle(
            final SimpleAttributeSet base, final AcpMarkdownTableFont.ResolvedFont tableFont) {
        final SimpleAttributeSet cell = new SimpleAttributeSet(base);
        StyleConstants.setFontFamily(cell, tableFont.family());
        StyleConstants.setFontSize(cell, tableFont.size());
        // Keep table text regular at the base so cell padding uses the measured advances.
        StyleConstants.setBold(cell, false);
        StyleConstants.setItalic(cell, false);
        return cell;
    }

    private static void appendBorderLine(
            final Sink sink,
            final String line,
            final SimpleAttributeSet borderStyle,
            final float spaceAbove,
            final float spaceBelow,
            final int[] gridOffsets,
            final int gridCap)
            throws BadLocationException {
        final int start = sink.offset();
        sink.append(line + "\n", borderStyle);
        sink.applyTableParagraphSpacing(start, sink.offset() - start, spaceAbove, spaceBelow, gridOffsets, gridCap);
    }

    private static void appendTableVisualRow(
            final Sink sink,
            final List<List<WrappedLine>> rowCells,
            final List<Alignment> alignments,
            final int[] columnWidths,
            final SimpleAttributeSet cellBase,
            final SimpleAttributeSet borderStyle,
            final AcpMarkdownTableFont.Glyphs glyphs,
            final Color codeBackground,
            final float compactSpaceBelow,
            final int[] gridOffsets,
            final int gridCapNone)
            throws BadLocationException {
        final int height = maxCellHeight(rowCells);
        for (int lineIndex = 0; lineIndex < height; lineIndex++) {
            final int start = sink.offset();
            for (int col = 0; col < columnWidths.length; col++) {
                sink.append(glyphs.vertical(), borderStyle);
                sink.append(" ", cellBase);
                final List<WrappedLine> cellLines = rowCells.get(col);
                final WrappedLine cellLine =
                        lineIndex < cellLines.size() ? cellLines.get(lineIndex) : new WrappedLine(List.of(), 0);
                final int remaining = Math.max(0, columnWidths[col] - cellLine.displayWidth());
                final Alignment alignment = alignments.get(col);
                final int leftPad =
                        switch (alignment) {
                            case LEFT -> 0;
                            case RIGHT -> remaining;
                            case CENTER -> remaining / 2;
                        };
                final int rightPad = remaining - leftPad;
                if (leftPad > 0) {
                    sink.append(" ".repeat(leftPad), cellBase);
                }
                for (InlineSpan span : cellLine.spans()) {
                    final SimpleAttributeSet spanStyle = tableSpanAttributeSet(cellBase, span, codeBackground);
                    sink.append(span.text(), spanStyle);
                }
                if (rightPad > 0) {
                    sink.append(" ".repeat(rightPad), cellBase);
                }
                sink.append(" ", cellBase);
            }
            sink.append(glyphs.vertical() + "\n", borderStyle);
            sink.applyTableParagraphSpacing(
                    start, sink.offset() - start, 0F, compactSpaceBelow, gridOffsets, gridCapNone);
        }
    }

    private static SimpleAttributeSet tableSpanAttributeSet(
            final SimpleAttributeSet base, final InlineSpan span, final Color codeBackground) {
        final SimpleAttributeSet style = new SimpleAttributeSet(base);
        if (span.code()) {
            // Keep the aligned table family so inline code cannot shift a border.
            StyleConstants.setBackground(style, codeBackground);
        }
        if (span.bold()) {
            StyleConstants.setBold(style, true);
        }
        if (span.italic()) {
            StyleConstants.setItalic(style, true);
        }
        return style;
    }

    private static String borderLine(
            final AcpMarkdownTableFont.Glyphs glyphs,
            final String left,
            final String join,
            final String right,
            final int[] columnWidths,
            final int borderColumns) {
        final StringBuilder line = new StringBuilder(left);
        for (int col = 0; col < columnWidths.length; col++) {
            if (col > 0) {
                line.append(join);
            }
            final int segmentColumns = columnWidths[col] + CELL_HORIZONTAL_PADDING;
            line.append(glyphs.horizontal().repeat(segmentColumns / borderColumns));
        }
        return line.append(right).toString();
    }

    private static int[] computeColumnWidths(
            final int columnCount,
            final List<List<InlineSpan>> header,
            final List<List<List<InlineSpan>>> body,
            final AcpMarkdownTableFont.ResolvedFont tableFont,
            final int borderColumns) {
        final int step = Math.max(1, borderColumns);
        final int[] natural = new int[columnCount];
        for (int col = 0; col < columnCount; col++) {
            natural[col] =
                    roundUpToStep(Math.max(MIN_COLUMN_WIDTH, spansDisplayWidth(header.get(col), tableFont)), step);
        }
        for (List<List<InlineSpan>> row : body) {
            for (int col = 0; col < columnCount; col++) {
                natural[col] = Math.max(
                        natural[col],
                        roundUpToStep(Math.max(MIN_COLUMN_WIDTH, spansDisplayWidth(row.get(col), tableFont)), step));
            }
        }
        final int overhead = columnCount * (borderColumns + CELL_HORIZONTAL_PADDING) + borderColumns;
        final int minimumBudget = columnCount * step;
        int budget = Math.max(minimumBudget, MAX_TABLE_DISPLAY_WIDTH - overhead);
        budget -= budget % step;
        if (budget < minimumBudget) {
            budget = minimumBudget;
        }
        int totalNatural = 0;
        for (int width : natural) {
            totalNatural += width;
        }
        if (totalNatural <= budget) {
            return natural;
        }

        final int budgetUnits = budget / step;
        final int minUnitsPerColumn = Math.max(1, (MIN_WRAPPED_COLUMN_WIDTH + step - 1) / step);
        final int[] naturalUnits = new int[columnCount];
        final int[] units = new int[columnCount];
        int totalMin = 0;
        for (int col = 0; col < columnCount; col++) {
            naturalUnits[col] = Math.max(1, natural[col] / step);
            units[col] = Math.min(naturalUnits[col], minUnitsPerColumn);
            totalMin += units[col];
        }
        while (totalMin > budgetUnits) {
            int candidate = -1;
            for (int col = 0; col < columnCount; col++) {
                if (units[col] > 1 && (candidate < 0 || units[col] > units[candidate])) {
                    candidate = col;
                }
            }
            if (candidate < 0) {
                break;
            }
            units[candidate]--;
            totalMin--;
        }
        final int extra = Math.max(0, budgetUnits - totalMin);
        int totalExcess = 0;
        for (int col = 0; col < columnCount; col++) {
            totalExcess += naturalUnits[col] - units[col];
        }
        if (extra > 0 && totalExcess > 0) {
            final int[] added = new int[columnCount];
            final double[] remainder = new double[columnCount];
            int used = 0;
            for (int col = 0; col < columnCount; col++) {
                final int excess = naturalUnits[col] - units[col];
                final double share = (double) extra * excess / totalExcess;
                added[col] = Math.min(excess, (int) Math.floor(share));
                remainder[col] = share - added[col];
                used += added[col];
            }
            int leftover = extra - used;
            while (leftover > 0) {
                int candidate = -1;
                for (int col = 0; col < columnCount; col++) {
                    if (units[col] + added[col] < naturalUnits[col]
                            && (candidate < 0 || remainder[col] > remainder[candidate])) {
                        candidate = col;
                    }
                }
                if (candidate < 0) {
                    break;
                }
                added[candidate]++;
                remainder[candidate] = -1.0;
                leftover--;
            }
            for (int col = 0; col < columnCount; col++) {
                units[col] += added[col];
            }
        }
        final int[] widths = new int[columnCount];
        for (int col = 0; col < columnCount; col++) {
            widths[col] = units[col] * step;
        }
        return widths;
    }

    private static int roundUpToStep(final int value, final int step) {
        return ((value + step - 1) / step) * step;
    }

    private static int[] tableGridOffsets(final int[] columnWidths, final AcpMarkdownTableFont.ResolvedFont tableFont) {
        final int unit = tableFont.unitWidth();
        final int borderWidth = tableFont.borderColumns() * unit;
        final int[] offsets = new int[columnWidths.length + 1];
        int cursor = 0;
        for (int col = 0; col < columnWidths.length; col++) {
            offsets[col] = cursor + borderWidth / 2;
            cursor += borderWidth + CELL_HORIZONTAL_PADDING * unit + columnWidths[col] * unit;
        }
        offsets[columnWidths.length] = cursor + borderWidth / 2;
        return offsets;
    }

    private static List<List<InlineSpan>> parseRowSpans(final List<String> cells) {
        final List<List<InlineSpan>> parsed = new ArrayList<>(cells.size());
        for (String cell : cells) {
            final List<InlineSpan> spans = new ArrayList<>();
            parseInline(cell, false, false, spans);
            parsed.add(spans);
        }
        return parsed;
    }

    private static List<List<WrappedLine>> wrapRow(
            final List<List<InlineSpan>> row,
            final int[] columnWidths,
            final AcpMarkdownTableFont.ResolvedFont tableFont) {
        final List<List<WrappedLine>> wrapped = new ArrayList<>(row.size());
        for (int col = 0; col < row.size(); col++) {
            wrapped.add(wrapCell(row.get(col), columnWidths[col], tableFont));
        }
        return wrapped;
    }

    private static int maxCellHeight(final List<List<WrappedLine>> row) {
        int max = 1;
        for (List<WrappedLine> cell : row) {
            if (cell.size() > max) {
                max = cell.size();
            }
        }
        return max;
    }

    private static List<WrappedLine> wrapCell(
            final List<InlineSpan> spans, final int maxWidth, final AcpMarkdownTableFont.ResolvedFont tableFont) {
        if (spans.isEmpty()) {
            return List.of(new WrappedLine(List.of(), 0));
        }
        final List<StyledUnit> units = new ArrayList<>();
        for (InlineSpan span : spans) {
            final String text = span.text();
            for (int offset = 0; offset < text.length(); ) {
                final int codePoint = text.codePointAt(offset);
                final int charCount = Character.charCount(codePoint);
                units.add(new StyledUnit(
                        text.substring(offset, offset + charCount),
                        tableFont.columnsFor(codePoint),
                        span.bold(),
                        span.italic(),
                        span.code()));
                offset += charCount;
            }
        }
        if (units.isEmpty()) {
            return List.of(new WrappedLine(List.of(), 0));
        }
        return wrapUnits(units, maxWidth);
    }

    private static List<WrappedLine> wrapUnits(final List<StyledUnit> units, final int maxWidth) {
        final int count = units.size();
        final int[] prefix = new int[count + 1];
        for (int index = 0; index < count; index++) {
            prefix[index + 1] = prefix[index] + units.get(index).width();
        }
        final double[] best = new double[count + 1];
        final int[] next = new int[count + 1];
        final int[] lineEnd = new int[count + 1];
        Arrays.fill(best, Double.POSITIVE_INFINITY);
        best[count] = 0.0;
        next[count] = count;
        lineEnd[count] = count;
        for (int start = count - 1; start >= 0; start--) {
            if (isSpaceUnit(units.get(start))) {
                best[start] = best[start + 1];
                next[start] = next[start + 1];
                lineEnd[start] = lineEnd[start + 1];
                continue;
            }
            for (int boundary = start + 1; boundary <= count; boundary++) {
                int trimmedEnd = boundary;
                while (trimmedEnd > start && isSpaceUnit(units.get(trimmedEnd - 1))) {
                    trimmedEnd--;
                }
                if (trimmedEnd == start) {
                    continue;
                }
                final int width = prefix[trimmedEnd] - prefix[start];
                if (width > maxWidth && trimmedEnd > start + 1) {
                    break;
                }
                int nextStart = boundary;
                while (nextStart < count && isSpaceUnit(units.get(nextStart))) {
                    nextStart++;
                }
                final double penalty =
                        breakPenalty(units.get(trimmedEnd - 1), nextStart < count ? units.get(nextStart) : null);
                final double cost = raggednessCost(width, maxWidth) + penalty + best[nextStart];
                if (cost < best[start]) {
                    best[start] = cost;
                    next[start] = nextStart;
                    lineEnd[start] = trimmedEnd;
                }
                if (width > maxWidth) {
                    break;
                }
            }
            if (Double.isInfinite(best[start])) {
                final int singleEnd = start + 1;
                best[start] = raggednessCost(units.get(start).width(), maxWidth) + best[singleEnd];
                next[start] = singleEnd;
                lineEnd[start] = singleEnd;
            }
        }

        final List<WrappedLine> lines = new ArrayList<>();
        int position = 0;
        while (position < count) {
            while (position < count && isSpaceUnit(units.get(position))) {
                position++;
            }
            if (position >= count) {
                break;
            }
            int end = lineEnd[position];
            if (end <= position) {
                end = position + 1;
            }
            lines.add(collapseUnits(units.subList(position, end)));
            position = Math.max(next[position], end);
        }
        if (lines.isEmpty()) {
            lines.add(new WrappedLine(List.of(), 0));
        }
        return lines;
    }

    private static double raggednessCost(final int width, final int maxWidth) {
        final double slack = Math.max(0, maxWidth - width);
        return slack * slack;
    }

    private static double breakPenalty(final StyledUnit previous, final StyledUnit next) {
        if (next == null) {
            return 0.0;
        }
        if (isSpaceUnit(previous) || isSpaceUnit(next)) {
            return 0.0;
        }
        final int previousCodePoint = previous.symbol().codePointAt(0);
        final int nextCodePoint = next.symbol().codePointAt(0);
        if (NO_LINE_START.indexOf(nextCodePoint) >= 0 || NO_LINE_END.indexOf(previousCodePoint) >= 0) {
            return KINSOKU_BREAK_PENALTY;
        }
        if (SEPARATOR_BREAK_CHARS.indexOf(nextCodePoint) >= 0) {
            return WORD_BREAK_PENALTY;
        }
        if (isCjkBreakable(previousCodePoint) || isCjkBreakable(nextCodePoint)) {
            return 0.0;
        }
        if (SEPARATOR_BREAK_CHARS.indexOf(previousCodePoint) >= 0) {
            return SEPARATOR_BREAK_PENALTY;
        }
        if (previousCodePoint == '.') {
            return DOT_BREAK_PENALTY;
        }
        return WORD_BREAK_PENALTY;
    }

    private static boolean isSpaceUnit(final StyledUnit unit) {
        return " ".equals(unit.symbol());
    }

    private static boolean isCjkBreakable(final int codePoint) {
        if (TABLE_BREAKABLE_PUNCTUATION.indexOf(codePoint) >= 0) {
            return true;
        }
        final Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        if (script == Character.UnicodeScript.HAN
                || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA
                || script == Character.UnicodeScript.HANGUL
                || script == Character.UnicodeScript.BOPOMOFO
                || Character.isIdeographic(codePoint)) {
            return true;
        }
        return (codePoint >= CJK_PUNCTUATION_START && codePoint <= CJK_PUNCTUATION_END)
                || (codePoint >= FULLWIDTH_ASCII_START && codePoint <= FULLWIDTH_FORMS_END);
    }

    private static WrappedLine collapseUnits(final List<StyledUnit> units) {
        if (units.isEmpty()) {
            return new WrappedLine(List.of(), 0);
        }
        final List<InlineSpan> spans = new ArrayList<>();
        final StringBuilder buffer = new StringBuilder();
        boolean bold = units.get(0).bold();
        boolean italic = units.get(0).italic();
        boolean code = units.get(0).code();
        int width = 0;
        for (StyledUnit unit : units) {
            if (unit.bold() != bold || unit.italic() != italic || unit.code() != code) {
                spans.add(new InlineSpan(buffer.toString(), bold, italic, code));
                buffer.setLength(0);
                bold = unit.bold();
                italic = unit.italic();
                code = unit.code();
            }
            buffer.append(unit.symbol());
            width += unit.width();
        }
        if (!buffer.isEmpty()) {
            spans.add(new InlineSpan(buffer.toString(), bold, italic, code));
        }
        return new WrappedLine(spans, width);
    }

    private static int spansDisplayWidth(
            final List<InlineSpan> spans, final AcpMarkdownTableFont.ResolvedFont tableFont) {
        int width = 0;
        for (InlineSpan span : spans) {
            final String text = span.text();
            for (int offset = 0; offset < text.length(); ) {
                final int codePoint = text.codePointAt(offset);
                width += tableFont.columnsFor(codePoint);
                offset += Character.charCount(codePoint);
            }
        }
        return width;
    }

    private static boolean endsWithUnescapedPipe(final String trimmed) {
        if (trimmed.isEmpty() || trimmed.charAt(trimmed.length() - 1) != '|') {
            return false;
        }
        int backslashes = 0;
        for (int index = trimmed.length() - 2; index >= 0 && trimmed.charAt(index) == '\\'; index--) {
            backslashes++;
        }
        return backslashes % 2 == 0;
    }
}
