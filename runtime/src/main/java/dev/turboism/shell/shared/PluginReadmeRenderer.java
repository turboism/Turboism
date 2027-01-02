package dev.turboism.shell.shared;

import dev.turboism.internal.TurboismEndpoints;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe Markdown-subset renderer for plugin README content shown in Swing HTML. */
public final class PluginReadmeRenderer {
    /** Approved HTTPS hosts allowed for inline preview images in rendered plugin READMEs. */
    private static final Set<String> ALLOWED_IMAGE_HOSTS = Set.of(
            "plugin.turboism.dev",
            "turboism.dev",
            "www.turboism.dev",
            "docs.turboism.dev",
            "dl.turboism.dev",
            "raw.githubusercontent.com",
            "user-images.githubusercontent.com",
            "private-user-images.githubusercontent.com",
            "github.com");

    private static final Pattern IMAGE_OR_LINK = Pattern.compile("(!)?\\[([^]\\r\\n]*)]\\(([^)\\s]+)\\)");
    private static final Pattern ALLOWED_LINK_DESTINATION =
            Pattern.compile("https?://[^)\\s]+|\\.\\./\\.\\./compatibility/cubism/plugins(?:_zh|_ja|_ko)?\\.md");
    private static final Pattern CODE = Pattern.compile("`([^`\\r\\n]+)`");
    private static final Pattern STRONG = Pattern.compile("\\*\\*([^*\\r\\n]+)\\*\\*");
    private static final Pattern EMPHASIS = Pattern.compile("(?<!\\*)\\*([^*\\r\\n]+)\\*(?!\\*)");
    private static final Pattern HORIZONTAL_RULE_PATTERN = Pattern.compile("[-*_](?:\\s*[-*_]){2,}");
    private static final Pattern ORDERED_ITEM_PATTERN = Pattern.compile("^\\d+[.)]\\s+(.+)$");
    private static final Pattern TABLE_DELIMITER_PATTERN = Pattern.compile(":?-{3,}:?");

    private PluginReadmeRenderer() {}

    /**
     * Handles render.
     *
     * @param markdown the markdown
     * @param foreground the foreground
     * @param background the background
     * @return the result
     */
    public static String render(
            final String markdown, final java.awt.Color foreground, final java.awt.Color background) {
        final String fg = ShellThemeTokens.toHex(foreground);
        final String bg = ShellThemeTokens.toHex(background);
        final boolean dark = ShellThemeTokens.isDark(background);
        final String html = render(markdown);
        final int end = html.indexOf("</style>");
        return html.substring(0, end)
                        .replace("#202124", fg)
                        .replace("#ffffff", bg)
                        .replace("#f3f4f6", ShellThemeTokens.codeBlockBackgroundHex(dark))
                        .replace("#d0d5dd", ShellThemeTokens.tableBorderHex(dark))
                        .replace("#5f6368", ShellThemeTokens.blockquoteHex(dark))
                        .replace("#155dfc", ShellThemeTokens.linkHex(dark))
                + html.substring(end);
    }

    /**
     * Handles render.
     *
     * @param markdown the markdown
     * @return the result
     */
    public static String render(final String markdown) {
        final String normalized =
                markdown == null ? "" : markdown.replace("\r\n", "\n").replace('\r', '\n');
        final String source = withoutFrontMatter(normalized);
        final StringBuilder html = new StringBuilder("<html><head><meta charset=\"UTF-8\"><style>")
                .append("body{font-family:sans-serif;margin:12px;color:#202124;background:#ffffff;}")
                .append("h1{font-size:22px;margin:12px 0 8px;}h2{font-size:18px;margin:12px 0 6px;}")
                .append("h3{font-size:15px;margin:10px 0 5px;}p{margin:6px 0;}li{margin:2px 0;}")
                .append("pre{background:#f3f4f6;padding:8px;}code{font-family:monospace;background:#f3f4f6;}")
                .append(
                        "table{border-collapse:collapse;margin:8px 0;}th,td{border:1px solid #d0d5dd;padding:4px 7px;text-align:left;}")
                .append("th{background:#f3f4f6;}blockquote{color:#5f6368;margin-left:12px;}a{color:#155dfc;}")
                .append("img{max-width:100%;margin:6px 0;}")
                .append("</style></head><body>");
        final List<String> paragraph = new ArrayList<>();
        final List<String> table = new ArrayList<>();
        boolean unordered = false;
        boolean ordered = false;
        boolean fenced = false;
        final HtmlComments comments = new HtmlComments();
        final StringBuilder code = new StringBuilder();
        for (String line : source.split("\n", -1)) {
            if (!fenced) {
                final boolean hidden = comments.hidden;
                final String visible = comments.strip(line);
                if (visible.isBlank() && (hidden || !line.isBlank())) continue;
                line = visible;
            }
            if (line.trim().startsWith("```")) {
                flushParagraph(html, paragraph);
                flushTable(html, table);
                if (fenced) {
                    html.append("<pre><code>").append(escape(code.toString())).append("</code></pre>");
                    code.setLength(0);
                } else {
                    if (unordered) {
                        html.append("</ul>");
                        unordered = false;
                    }
                    if (ordered) {
                        html.append("</ol>");
                        ordered = false;
                    }
                }
                fenced = !fenced;
                continue;
            }
            if (fenced) {
                if (!code.isEmpty()) code.append('\n');
                code.append(line);
                continue;
            }
            final String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                flushParagraph(html, paragraph);
                flushTable(html, table);
                if (unordered) {
                    html.append("</ul>");
                    unordered = false;
                }
                if (ordered) {
                    html.append("</ol>");
                    ordered = false;
                }
                continue;
            }
            if (trimmed.startsWith("|") && trimmed.endsWith("|")) {
                flushParagraph(html, paragraph);
                if (unordered) {
                    html.append("</ul>");
                    unordered = false;
                }
                if (ordered) {
                    html.append("</ol>");
                    ordered = false;
                }
                table.add(trimmed);
                continue;
            }
            flushTable(html, table);
            final int heading = headingLevel(trimmed);
            if (heading > 0) {
                flushParagraph(html, paragraph);
                if (unordered) {
                    html.append("</ul>");
                    unordered = false;
                }
                if (ordered) {
                    html.append("</ol>");
                    ordered = false;
                }
                html.append("<h")
                        .append(heading)
                        .append('>')
                        .append(inline(trimmed.substring(heading + 1)))
                        .append("</h")
                        .append(heading)
                        .append('>');
                continue;
            }
            if (HORIZONTAL_RULE_PATTERN.matcher(trimmed).matches()) {
                flushParagraph(html, paragraph);
                html.append("<hr>");
                continue;
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
                flushParagraph(html, paragraph);
                if (ordered) {
                    html.append("</ol>");
                    ordered = false;
                }
                if (!unordered) {
                    html.append("<ul>");
                    unordered = true;
                }
                html.append("<li>").append(inline(trimmed.substring(2))).append("</li>");
                continue;
            }
            final Matcher numbered = ORDERED_ITEM_PATTERN.matcher(trimmed);
            if (numbered.matches()) {
                flushParagraph(html, paragraph);
                if (unordered) {
                    html.append("</ul>");
                    unordered = false;
                }
                if (!ordered) {
                    html.append("<ol>");
                    ordered = true;
                }
                html.append("<li>").append(inline(numbered.group(1))).append("</li>");
                continue;
            }
            if (trimmed.startsWith("> ")) {
                flushParagraph(html, paragraph);
                html.append("<blockquote>").append(inline(trimmed.substring(2))).append("</blockquote>");
                continue;
            }
            paragraph.add(trimmed);
        }
        if (fenced) html.append("<pre><code>").append(escape(code.toString())).append("</code></pre>");
        flushParagraph(html, paragraph);
        flushTable(html, table);
        if (unordered) html.append("</ul>");
        if (ordered) html.append("</ol>");
        return html.append("</body></html>").toString();
    }

    private static String withoutFrontMatter(final String markdown) {
        if (!markdown.startsWith("---\n")) return markdown;
        final int end = markdown.indexOf("\n---\n", 4);
        return end < 0 ? markdown : markdown.substring(end + 5);
    }

    private static void flushParagraph(final StringBuilder html, final List<String> lines) {
        if (lines.isEmpty()) return;
        html.append("<p>").append(inline(String.join(" ", lines))).append("</p>");
        lines.clear();
    }

    private static void flushTable(final StringBuilder html, final List<String> lines) {
        if (lines.isEmpty()) return;
        if (lines.size() < 2 || !tableDivider(lines.get(1))) {
            lines.forEach(line -> html.append("<p>").append(inline(line)).append("</p>"));
            lines.clear();
            return;
        }
        html.append("<table><thead>");
        appendTableRow(html, lines.get(0), "th");
        html.append("</thead><tbody>");
        for (int index = 2; index < lines.size(); index++) appendTableRow(html, lines.get(index), "td");
        html.append("</tbody></table>");
        lines.clear();
    }

    private static boolean tableDivider(final String line) {
        final List<String> cells = tableCells(line);
        return !cells.isEmpty()
                && cells.stream()
                        .allMatch(cell -> TABLE_DELIMITER_PATTERN.matcher(cell).matches());
    }

    private static void appendTableRow(final StringBuilder html, final String line, final String cellTag) {
        html.append("<tr>");
        for (String cell : tableCells(line)) {
            html.append('<')
                    .append(cellTag)
                    .append('>')
                    .append(inline(cell))
                    .append("</")
                    .append(cellTag)
                    .append('>');
        }
        html.append("</tr>");
    }

    private static List<String> tableCells(final String line) {
        final String content = line.substring(1, line.length() - 1);
        return java.util.Arrays.stream(content.split("\\|", -1))
                .map(String::trim)
                .toList();
    }

    private static int headingLevel(final String line) {
        int level = 0;
        while (level < line.length() && level < 3 && line.charAt(level) == '#') level++;
        return level > 0 && line.length() > level && line.charAt(level) == ' ' ? level : 0;
    }

    private static String inline(final String value) {
        final Matcher matcher = IMAGE_OR_LINK.matcher(value);
        final StringBuilder result = new StringBuilder();
        int offset = 0;
        while (matcher.find()) {
            final boolean isImage = matcher.group(1) != null;
            final String label = matcher.group(2);
            final String destination = matcher.group(3);
            if (isImage) {
                result.append(formatInlineText(value.substring(offset, matcher.start())));
                if (isApprovedImageUrl(destination)) {
                    result.append("<img src=\"")
                            .append(escapeAttribute(destination))
                            .append("\" alt=\"")
                            .append(escapeAttribute(label))
                            .append("\" style=\"max-width:100%;\">");
                } else {
                    result.append(formatInlineText(label.isBlank() ? matcher.group(0) : label));
                }
                offset = matcher.end();
                continue;
            }
            if (!label.isEmpty()
                    && ALLOWED_LINK_DESTINATION.matcher(destination).matches()) {
                result.append(formatInlineText(value.substring(offset, matcher.start())));
                result.append("<a href=\"")
                        .append(escapeAttribute(linkDestination(destination)))
                        .append("\">")
                        .append(formatInlineText(label))
                        .append("</a>");
                offset = matcher.end();
            }
        }
        result.append(formatInlineText(value.substring(offset)));
        return result.toString();
    }

    /**
     * Returns whether approved image url.
     *
     * @param destination the destination
     * @return the result
     */
    public static boolean isApprovedImageUrl(final String destination) {
        if (destination == null || destination.isBlank()) {
            return false;
        }
        if (destination.indexOf('"') >= 0
                || destination.indexOf('\'') >= 0
                || destination.indexOf('<') >= 0
                || destination.indexOf('>') >= 0) {
            return false;
        }
        try {
            final URI uri = URI.create(destination);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getHost().isBlank()
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getUserInfo() != null) {
                return false;
            }
            return ALLOWED_IMAGE_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String linkDestination(final String destination) {
        // Generated first-party READMEs refer to the shared repository matrix.
        // Resolve only this known documentation path; arbitrary local links stay inert.
        return destination.startsWith("../../compatibility/")
                ? TurboismEndpoints.GITHUB_BLOB_MAIN_PREFIX + destination.substring(6)
                : destination;
    }

    private static final class HtmlComments {
        private static final Pattern TOKEN = Pattern.compile("`+|<!--|-->");
        private boolean hidden;

        String strip(final String line) {
            final StringBuilder visible = new StringBuilder();
            final Matcher tokens = TOKEN.matcher(line);
            int offset = 0;
            int codeDelimiter = 0;
            while (tokens.find()) {
                final String token = tokens.group();
                if (hidden) {
                    if (token.equals("-->")) {
                        hidden = false;
                        offset = tokens.end();
                    }
                } else if (token.startsWith("`")) {
                    if (codeDelimiter == 0) codeDelimiter = token.length();
                    else if (codeDelimiter == token.length()) codeDelimiter = 0;
                } else if (codeDelimiter == 0 && token.equals("<!--")) {
                    visible.append(line, offset, tokens.start());
                    hidden = true;
                }
            }
            if (!hidden) visible.append(line, offset, line.length());
            return visible.toString();
        }
    }

    private static String formatInlineText(final String value) {
        String result = escape(value);
        result = replace(CODE, result, match -> "<code>" + match.group(1) + "</code>");
        result = replace(STRONG, result, match -> "<strong>" + match.group(1) + "</strong>");
        return replace(EMPHASIS, result, match -> "<em>" + match.group(1) + "</em>");
    }

    private static String replace(
            final Pattern pattern, final String input, final java.util.function.Function<Matcher, String> replacement) {
        final Matcher matcher = pattern.matcher(input);
        final StringBuffer output = new StringBuffer();
        while (matcher.find()) matcher.appendReplacement(output, Matcher.quoteReplacement(replacement.apply(matcher)));
        matcher.appendTail(output);
        return output.toString();
    }

    private static String escapeAttribute(final String value) {
        return escape(value);
    }

    private static String escape(final String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
