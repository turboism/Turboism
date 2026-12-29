package dev.turboism.plugin.mcp.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Section-level Markdown reader for bundled MCP guides.
 *
 * <p>Resolves guides by ID, URI, or title, slices individual {@code ##}/{@code ###} sections
 * (including nested {@code ###} subsections when a {@code ##} heading is requested), and supports
 * optional 1-based line range clipping without forcing callers to download all 224 KB of guide
 * Markdown.</p>
 */
public final class McpHelpGuideReader {

    private McpHelpGuideReader() {}

    /**
     * Reads a guide's table of contents or a specific section from {@code catalog}.
     *
     * @param catalog help catalog containing parsed guides
     * @param guideIdOrUri guide ID, URI, or title
     * @param sectionQuery optional section ID or heading (exact, prefix, or substring match)
     * @param startLine optional 1-based inclusive start line relative to the guide
     * @param endLine optional 1-based inclusive end line relative to the guide
     * @return structured read outcome
     */
    public static GuideReadResult read(
            final McpHelpCatalog catalog,
            final String guideIdOrUri,
            final String sectionQuery,
            final Integer startLine,
            final Integer endLine) {
        Objects.requireNonNull(catalog, "catalog");
        final McpHelpCatalog.GuideEntry guide = catalog.findGuide(guideIdOrUri);
        if (guide == null) {
            return GuideReadResult.notFound("GUIDE_NOT_FOUND", "Unknown guide: " + guideIdOrUri, null, List.of());
        }
        final List<SectionTocItem> toc = buildToc(guide);
        if (sectionQuery == null || sectionQuery.isBlank()) {
            if (startLine != null || endLine != null) {
                final String full = reconstructGuideMarkdown(guide);
                final ClippedSlice slice = clipLines(full, 1, guide.lineCount(), startLine, endLine);
                return GuideReadResult.found(
                        guide,
                        null,
                        slice.startLine(),
                        slice.endLine(),
                        slice.content(),
                        guide.relatedOperations(),
                        toc);
            }
            return GuideReadResult.found(guide, null, 1, guide.lineCount(), null, guide.relatedOperations(), toc);
        }

        final int matchIndex = findSectionIndex(guide.sections(), sectionQuery.strip());
        if (matchIndex < 0) {
            return GuideReadResult.notFound(
                    "SECTION_NOT_FOUND",
                    "Section '" + sectionQuery.strip() + "' was not found in guide '" + guide.id() + "'.",
                    guide,
                    toc);
        }

        final McpHelpCatalog.GuideSection primary = guide.sections().get(matchIndex);
        final StringBuilder combined = new StringBuilder(primary.content());
        int blockEndLine = primary.endLine();
        final TreeSet<String> relatedOps = new TreeSet<>(primary.relatedOperations());

        if (primary.level() == 2) {
            for (int i = matchIndex + 1; i < guide.sections().size(); i++) {
                final McpHelpCatalog.GuideSection next = guide.sections().get(i);
                if (next.level() <= 2) {
                    break;
                }
                combined.append('\n').append(next.content());
                blockEndLine = next.endLine();
                relatedOps.addAll(next.relatedOperations());
            }
        }

        final ClippedSlice slice =
                clipLines(combined.toString(), primary.startLine(), blockEndLine, startLine, endLine);
        return GuideReadResult.found(
                guide, primary, slice.startLine(), slice.endLine(), slice.content(), List.copyOf(relatedOps), toc);
    }

    /**
     * Builds the flat table-of-contents list for a guide.
     *
     * @param guide guide entry
     * @return immutable list of TOC items
     */
    public static List<SectionTocItem> buildToc(final McpHelpCatalog.GuideEntry guide) {
        final ArrayList<SectionTocItem> items = new ArrayList<>(guide.sections().size());
        for (final McpHelpCatalog.GuideSection section : guide.sections()) {
            items.add(new SectionTocItem(
                    section.id(),
                    section.heading(),
                    section.level(),
                    section.parentHeading(),
                    section.startLine(),
                    section.endLine(),
                    section.relatedOperations()));
        }
        return List.copyOf(items);
    }

    private static int findSectionIndex(final List<McpHelpCatalog.GuideSection> sections, final String query) {
        final String lower = query.toLowerCase(Locale.ROOT);
        final String slug = McpHelpCatalog.slugify(query);
        for (int i = 0; i < sections.size(); i++) {
            final McpHelpCatalog.GuideSection s = sections.get(i);
            if (s.id().equalsIgnoreCase(lower)
                    || s.id().equals(slug)
                    || s.heading().toLowerCase(Locale.ROOT).equals(lower)) {
                return i;
            }
        }
        for (int i = 0; i < sections.size(); i++) {
            final McpHelpCatalog.GuideSection s = sections.get(i);
            if (s.heading().toLowerCase(Locale.ROOT).startsWith(lower) || s.id().startsWith(slug)) {
                return i;
            }
        }
        for (int i = 0; i < sections.size(); i++) {
            final McpHelpCatalog.GuideSection s = sections.get(i);
            if (s.heading().toLowerCase(Locale.ROOT).contains(lower)) {
                return i;
            }
        }
        return -1;
    }

    private static String reconstructGuideMarkdown(final McpHelpCatalog.GuideEntry guide) {
        final StringBuilder out = new StringBuilder();
        for (int i = 0; i < guide.sections().size(); i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(guide.sections().get(i).content());
        }
        return out.toString();
    }

    private static ClippedSlice clipLines(
            final String content,
            final int baseStartLine,
            final int baseEndLine,
            final Integer reqStart,
            final Integer reqEnd) {
        if (reqStart == null && reqEnd == null) {
            return new ClippedSlice(baseStartLine, baseEndLine, content);
        }
        final String[] lines = content.split("\n", -1);
        final int effectiveStart = reqStart == null ? baseStartLine : Math.max(baseStartLine, reqStart);
        final int effectiveEnd = reqEnd == null ? baseEndLine : Math.min(baseEndLine, reqEnd);
        if (effectiveStart > effectiveEnd) {
            return new ClippedSlice(effectiveStart, effectiveEnd, "");
        }
        final int fromIdx = Math.max(0, effectiveStart - baseStartLine);
        final int toIdx = Math.min(lines.length - 1, effectiveEnd - baseStartLine);
        final StringBuilder out = new StringBuilder();
        for (int i = fromIdx; i <= toIdx; i++) {
            if (i > fromIdx) {
                out.append('\n');
            }
            out.append(lines[i]);
        }
        return new ClippedSlice(baseStartLine + fromIdx, baseStartLine + toIdx, out.toString());
    }

    private record ClippedSlice(int startLine, int endLine, String content) {}

    /**
     * Table-of-contents item for a guide section.
     *
     * @param id section slug identifier
     * @param heading section heading text
     * @param level heading level (1, 2, or 3)
     * @param parentHeading enclosing level-2 heading or empty string
     * @param startLine 1-based start line
     * @param endLine 1-based end line
     * @param relatedOperations canonical {@code turboism.*} tools referenced in this section
     */
    public record SectionTocItem(
            String id,
            String heading,
            int level,
            String parentHeading,
            int startLine,
            int endLine,
            List<String> relatedOperations) {}

    /**
     * Result of reading a guide TOC or section slice.
     *
     * @param ok whether the guide and optional section were found
     * @param errorCode machine-readable error code when {@code ok} is {@code false}
     * @param errorMessage human-readable error message when {@code ok} is {@code false}
     * @param guide resolved guide entry (may be {@code null} when guide not found)
     * @param section resolved section entry (may be {@code null} when TOC-only or not found)
     * @param startLine 1-based inclusive start line of returned content
     * @param endLine 1-based inclusive end line of returned content
     * @param content Markdown content slice (may be {@code null} for TOC-only reads or errors)
     * @param relatedOperations related canonical {@code turboism.*} operations
     * @param availableSections full section table of contents for the guide
     */
    public record GuideReadResult(
            boolean ok,
            String errorCode,
            String errorMessage,
            McpHelpCatalog.GuideEntry guide,
            McpHelpCatalog.GuideSection section,
            int startLine,
            int endLine,
            String content,
            List<String> relatedOperations,
            List<SectionTocItem> availableSections) {

        static GuideReadResult found(
                final McpHelpCatalog.GuideEntry guide,
                final McpHelpCatalog.GuideSection section,
                final int startLine,
                final int endLine,
                final String content,
                final List<String> relatedOperations,
                final List<SectionTocItem> availableSections) {
            return new GuideReadResult(
                    true,
                    null,
                    null,
                    guide,
                    section,
                    startLine,
                    endLine,
                    content,
                    relatedOperations,
                    availableSections);
        }

        static GuideReadResult notFound(
                final String errorCode,
                final String errorMessage,
                final McpHelpCatalog.GuideEntry guide,
                final List<SectionTocItem> availableSections) {
            return new GuideReadResult(
                    false, errorCode, errorMessage, guide, null, 0, 0, null, List.of(), availableSections);
        }
    }
}
