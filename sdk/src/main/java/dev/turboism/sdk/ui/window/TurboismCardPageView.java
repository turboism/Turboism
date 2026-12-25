package dev.turboism.sdk.ui.window;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.HyperlinkEvent;

/**
 * Reusable content page for frameless Turboism guide and onboarding card windows.
 *
 * <p>Callers supply localized text and optional footer links; this control owns typography,
 * escaping, safe inline Markdown rendering, scrolling, and link activation.</p>
 */
public final class TurboismCardPageView extends JPanel {

    private static final int INITIAL_HTML_CAPACITY = 512;
    private static final int LINK_FONT_SIZE = 12;
    private static final int LINK_GAP = 18;
    private static final int LINKS_ROW_TOP_PADDING = 4;
    private static final int SCROLL_UNIT = 24;
    private static final int INLINE_BUFFER_EXTRA = 16;
    private static final Color LINK_COLOR = new Color(0x2F6FED);
    private static final String SCHEME_HTTP = "http";
    private static final String SCHEME_HTTPS = "https";
    private static final String MIME_TEXT_HTML = "text/html";
    private static final Pattern INLINE_TOKEN = Pattern.compile("`([^`\\r\\n]+)`|\\[([^\\]\\r\\n]+)]\\(([^)\\s]+)\\)");
    private static final Pattern CODE_SPAN = Pattern.compile("`([^`\\r\\n]+)`");
    private static final Pattern STRONG = Pattern.compile("\\*\\*([^*\\r\\n]+)\\*\\*");
    private static final Pattern EMPHASIS = Pattern.compile("(?<!\\*)\\*([^*\\r\\n]+)\\*(?!\\*)");
    private static final String CLOSING_SECTION_HEADING = "<h2>%s</h2>";
    private static final String CLOSING_SECTION_BODY = "<p class=\"body\">%s</p>";
    private static final String CLOSING_SECTION_LINK = "<p class=\"body\"><a href=\"%s\">%s</a></p>";
    private static final String PAGE_END = "</body></html>";
    private static final String PAGE_STYLE = "<html><head><meta charset=\"UTF-8\"><style>"
            + "body{margin:0;font-family:\"Segoe UI\",\"Microsoft YaHei\",Inter,sans-serif;color:#3F4A5A;}"
            + "h1{margin:0 0 10px 0;font-size:20px;color:#1F2937;}"
            + "h2{margin:14px 0 6px 0;font-size:15px;color:#1F2937;}"
            + "p.intro{margin:0 0 12px 0;font-size:13px;line-height:1.65;}"
            + "p.body{margin:0 0 10px 0;font-size:13px;line-height:1.65;}"
            + "ul{margin:0;padding-left:18px;}"
            + "li{margin:0 0 8px 0;font-size:13px;line-height:1.65;}"
            + "code{font-family:monospace;background:#F1F3F7;padding:1px 4px;}"
            + "a{color:#2F6FED;text-decoration:none;}"
            + "</style></head><body>";

    /**
     * Footer link button displaying a localized label and opening a validated HTTP or HTTPS URL.
     *
     * @param label visible localized link label
     * @param url target URL handed to the page link opener
     */
    public record Link(String label, String url) {
        /**
         * Validates that label and URL are non-null.
         *
         * @param label the label
         * @param url the URL
         */
        public Link {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(url, "url");
        }
    }

    /**
     * Optional closing note appended after the page bullets with a validated HTTP or HTTPS link.
     *
     * @param title localized closing section heading
     * @param body localized closing section body text
     * @param link footer link displayed below the closing body
     */
    public record ClosingSection(String title, String body, Link link) {
        /**
         * Validates that heading, body, and link are non-null.
         *
         * @param title the title
         * @param body the body
         * @param link the link
         */
        public ClosingSection {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(link, "link");
        }
    }

    /** Serialized card page title. */
    private final String title;
    /** Serialized bullet items displayed on the card page. */
    private final List<String> bullets;

    /**
     * Creates a plain-text card page with a heading and bullet lines.
     *
     * @param title localized page heading rendered literally
     * @param bullets localized bullet lines rendered literally
     * @return constructed card page view
     */
    public static TurboismCardPageView plain(final String title, final List<String> bullets) {
        return plain(title, "", bullets, List.of(), ignored -> {}, null);
    }

    /**
     * Creates a plain-text card page with a heading, lead-in paragraph, and bullet lines.
     *
     * @param title localized page heading rendered literally
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param bullets localized bullet lines rendered literally
     * @return constructed card page view
     */
    public static TurboismCardPageView plain(final String title, final String intro, final List<String> bullets) {
        return plain(title, intro, bullets, List.of(), ignored -> {}, null);
    }

    /**
     * Creates a plain-text card page with optional footer links.
     *
     * @param title localized page heading rendered literally
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param bullets localized bullet lines rendered literally
     * @param links footer links pinned above card navigation; empty omits the row
     * @param linkOpener callback invoked when a user activates a link
     * @return constructed card page view
     */
    public static TurboismCardPageView plain(
            final String title,
            final String intro,
            final List<String> bullets,
            final List<Link> links,
            final Consumer<String> linkOpener) {
        return plain(title, intro, bullets, links, linkOpener, null);
    }

    /**
     * Creates a plain-text card page with optional footer links and closing section.
     *
     * @param title localized page heading rendered literally
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param bullets localized bullet lines rendered literally
     * @param links footer links pinned above card navigation; empty omits the row
     * @param linkOpener callback invoked when a user activates a link
     * @param closingSection optional closing section appended below the bullet list
     * @return constructed card page view
     */
    public static TurboismCardPageView plain(
            final String title,
            final String intro,
            final List<String> bullets,
            final List<Link> links,
            final Consumer<String> linkOpener,
            final ClosingSection closingSection) {
        return new TurboismCardPageView(title, bullets, html(title, intro, bullets, closingSection), links, linkOpener);
    }

    /**
     * Creates a card page whose heading, intro, paragraphs, and bullets support safe inline Markdown.
     *
     * @param title localized page heading supporting inline emphasis and code spans
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param paragraphs optional body paragraphs rendered above the bullet list
     * @param bullets localized bullet lines supporting inline emphasis, code spans, and HTTP links
     * @param links footer links pinned above card navigation; empty omits the row
     * @param linkOpener callback invoked when a user activates a link
     * @param closingSection optional closing section appended below the bullet list
     * @return constructed card page view
     */
    public static TurboismCardPageView markdown(
            final String title,
            final String intro,
            final List<String> paragraphs,
            final List<String> bullets,
            final List<Link> links,
            final Consumer<String> linkOpener,
            final ClosingSection closingSection) {
        return new TurboismCardPageView(
                title, bullets, markdownHtml(title, intro, paragraphs, bullets, closingSection), links, linkOpener);
    }

    /**
     * Creates a card page with a localized header above an interactive Swing component inside a
     * scrollable body and optional footer links.
     *
     * @param title localized page heading rendered literally
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param interactiveContent interactive Swing component placed inside the scrollable body
     * @param links footer links pinned above card navigation; empty omits the row
     * @param linkOpener callback invoked when a user activates a link
     * @return constructed card page view
     */
    public static TurboismCardPageView interactive(
            final String title,
            final String intro,
            final JComponent interactiveContent,
            final List<Link> links,
            final Consumer<String> linkOpener) {
        return interactive(title, intro, interactiveContent, links, linkOpener, null);
    }

    /**
     * Creates a card page with a localized header above an interactive Swing component inside a
     * scrollable body, optional footer links, and an optional closing section.
     *
     * @param title localized page heading rendered literally
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param interactiveContent interactive Swing component placed inside the scrollable body
     * @param links footer links pinned above card navigation; empty omits the row
     * @param linkOpener callback invoked when a user activates a link
     * @param closingSection optional closing section appended below the interactive content
     * @return constructed card page view
     */
    public static TurboismCardPageView interactive(
            final String title,
            final String intro,
            final JComponent interactiveContent,
            final List<Link> links,
            final Consumer<String> linkOpener,
            final ClosingSection closingSection) {
        return new TurboismCardPageView(title, intro, interactiveContent, links, linkOpener, closingSection);
    }

    private TurboismCardPageView(
            final String title,
            final String intro,
            final JComponent interactiveContent,
            final List<Link> links,
            final Consumer<String> linkOpener,
            final ClosingSection closingSection) {
        super(new BorderLayout());
        setOpaque(false);
        this.title = Objects.requireNonNull(title, "title");
        this.bullets = List.of();
        final JComponent content = Objects.requireNonNull(interactiveContent, "interactiveContent");
        final List<Link> checkedLinks = List.copyOf(Objects.requireNonNull(links, "links"));
        final Consumer<String> opener = Objects.requireNonNull(linkOpener, "linkOpener");

        final JEditorPane header = createHtmlPane(headerHtml(title, intro), opener);
        add(header, BorderLayout.NORTH);

        final JPanel bodyContainer = new JPanel(new BorderLayout());
        bodyContainer.setOpaque(false);
        bodyContainer.add(content, BorderLayout.NORTH);
        if (closingSection != null) {
            final JEditorPane closing = createHtmlPane(closingHtml(closingSection), opener);
            bodyContainer.add(closing, BorderLayout.SOUTH);
        }

        final JScrollPane scroll = new JScrollPane(bodyContainer);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        scroll.getVerticalScrollBar().setUnitIncrement(SCROLL_UNIT);
        add(scroll, BorderLayout.CENTER);

        if (!checkedLinks.isEmpty()) {
            add(linksRow(checkedLinks, opener), BorderLayout.SOUTH);
        }
    }

    private static JEditorPane createHtmlPane(final String documentHtml, final Consumer<String> opener) {
        final JEditorPane pane = new JEditorPane(MIME_TEXT_HTML, documentHtml);
        pane.setEditable(false);
        pane.setOpaque(false);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setCaretPosition(0);
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED && event.getDescription() != null) {
                opener.accept(event.getDescription());
            }
        });
        return pane;
    }

    private static String headerHtml(final String title, final String intro) {
        final StringBuilder html = new StringBuilder(INITIAL_HTML_CAPACITY);
        html.append(PAGE_STYLE).append("<h1>").append(escapeHtml(title)).append("</h1>");
        if (intro != null && !intro.isBlank()) {
            html.append("<p class=\"intro\">").append(escapeHtml(intro)).append("</p>");
        }
        return html.append(PAGE_END).toString();
    }

    private static String closingHtml(final ClosingSection section) {
        return finishHtml(new StringBuilder(INITIAL_HTML_CAPACITY).append(PAGE_STYLE), section);
    }

    private TurboismCardPageView(
            final String title,
            final List<String> bullets,
            final String documentHtml,
            final List<Link> links,
            final Consumer<String> linkOpener) {
        super(new BorderLayout());
        setOpaque(false);
        this.title = Objects.requireNonNull(title, "title");
        this.bullets = List.copyOf(Objects.requireNonNull(bullets, "bullets"));
        final List<Link> checkedLinks = List.copyOf(Objects.requireNonNull(links, "links"));
        final Consumer<String> opener = Objects.requireNonNull(linkOpener, "linkOpener");

        final JEditorPane body = new JEditorPane(MIME_TEXT_HTML, documentHtml);
        body.setEditable(false);
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder());
        body.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        body.setCaretPosition(0);
        body.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED && event.getDescription() != null) {
                opener.accept(event.getDescription());
            }
        });
        final JScrollPane scroll = new JScrollPane(body);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        scroll.getVerticalScrollBar().setUnitIncrement(SCROLL_UNIT);
        add(scroll, BorderLayout.CENTER);

        if (!checkedLinks.isEmpty()) {
            add(linksRow(checkedLinks, opener), BorderLayout.SOUTH);
        }
    }

    /**
     * Returns the localized title displayed by this page.
     *
     * @return page title
     */
    public String title() {
        return title;
    }

    /**
     * Returns the immutable list of bullet lines displayed by this page.
     *
     * @return bullet lines
     */
    public List<String> bullets() {
        return bullets;
    }

    /**
     * Renders plain escaped HTML for a guide page without a closing section.
     *
     * @param title page heading
     * @param intro optional lead-in paragraph
     * @param bullets content bullet lines
     * @return rendered HTML document
     */
    public static String html(final String title, final String intro, final List<String> bullets) {
        return html(title, intro, bullets, null);
    }

    /**
     * Renders plain escaped HTML for a guide page with an optional closing section.
     *
     * @param title page heading
     * @param intro optional lead-in paragraph
     * @param bullets content bullet lines
     * @param closingSection optional closing section
     * @return rendered HTML document
     */
    public static String html(
            final String title, final String intro, final List<String> bullets, final ClosingSection closingSection) {
        final StringBuilder html = new StringBuilder(INITIAL_HTML_CAPACITY);
        html.append(PAGE_STYLE).append("<h1>").append(escapeHtml(title)).append("</h1>");
        if (intro != null && !intro.isBlank()) {
            html.append("<p class=\"intro\">").append(escapeHtml(intro)).append("</p>");
        }
        html.append("<ul>");
        for (final String bullet : bullets) {
            html.append("<li>").append(escapeHtml(bullet)).append("</li>");
        }
        return finishHtml(html.append("</ul>"), closingSection);
    }

    /**
     * Renders HTML with safe inline Markdown formatting without a closing section.
     *
     * @param title page heading
     * @param intro optional lead-in paragraph
     * @param paragraphs body paragraphs rendered above bullets
     * @param bullets content bullet lines
     * @return rendered HTML document
     */
    public static String markdownHtml(
            final String title, final String intro, final List<String> paragraphs, final List<String> bullets) {
        return markdownHtml(title, intro, paragraphs, bullets, null);
    }

    /**
     * Renders HTML with safe inline Markdown formatting and an optional closing section.
     *
     * @param title page heading
     * @param intro optional lead-in paragraph
     * @param paragraphs body paragraphs rendered above bullets
     * @param bullets content bullet lines
     * @param closingSection optional closing section
     * @return rendered HTML document
     */
    public static String markdownHtml(
            final String title,
            final String intro,
            final List<String> paragraphs,
            final List<String> bullets,
            final ClosingSection closingSection) {
        final StringBuilder html = new StringBuilder(INITIAL_HTML_CAPACITY);
        html.append(PAGE_STYLE).append("<h1>").append(inlineMarkdown(title)).append("</h1>");
        if (intro != null && !intro.isBlank()) {
            html.append("<p class=\"intro\">").append(inlineMarkdown(intro)).append("</p>");
        }
        for (final String paragraph : paragraphs) {
            if (paragraph != null && !paragraph.isBlank()) {
                html.append("<p class=\"body\">")
                        .append(inlineMarkdown(paragraph))
                        .append("</p>");
            }
        }
        if (!bullets.isEmpty()) {
            html.append("<ul>");
            for (final String bullet : bullets) {
                html.append("<li>").append(inlineMarkdown(bullet)).append("</li>");
            }
            html.append("</ul>");
        }
        return finishHtml(html, closingSection);
    }

    /**
     * Escapes the five HTML metacharacters so localized text renders literally.
     *
     * @param value raw text, or {@code null}
     * @return HTML-escaped string
     */
    public static String escapeHtml(final String value) {
        return (value == null ? "" : value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /**
     * Returns whether a URL uses an absolute {@code http} or {@code https} scheme with a host.
     *
     * @param value candidate URL text
     * @return {@code true} when safe to render as a link and hand to an external browser
     */
    public static boolean isAllowedHttpUrl(final String value) {
        if (value == null || value.isBlank()) return false;
        try {
            final URI uri = URI.create(value);
            return (SCHEME_HTTP.equalsIgnoreCase(uri.getScheme()) || SCHEME_HTTPS.equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String finishHtml(final StringBuilder html, final ClosingSection section) {
        if (section != null) {
            html.append(CLOSING_SECTION_HEADING.formatted(escapeHtml(section.title())));
            html.append(CLOSING_SECTION_BODY.formatted(escapeHtml(section.body())));
            if (isAllowedHttpUrl(section.link().url())) {
                html.append(CLOSING_SECTION_LINK.formatted(
                        escapeHtml(section.link().url()),
                        escapeHtml(section.link().label())));
            }
        }
        return html.append(PAGE_END).toString();
    }

    private static String inlineMarkdown(final String value) {
        if (value == null || value.isEmpty()) return "";
        final Matcher matcher = INLINE_TOKEN.matcher(value);
        final StringBuilder out = new StringBuilder(value.length() + INLINE_BUFFER_EXTRA);
        int offset = 0;
        while (matcher.find()) {
            out.append(formatEmphasis(value.substring(offset, matcher.start())));
            if (matcher.group(1) != null) {
                out.append("<code>").append(escapeHtml(matcher.group(1))).append("</code>");
            } else {
                final String label = formatInlineText(matcher.group(2));
                final String url = matcher.group(3);
                if (isAllowedHttpUrl(url)) {
                    out.append("<a href=\"")
                            .append(escapeHtml(url))
                            .append("\">")
                            .append(label)
                            .append("</a>");
                } else {
                    out.append(label);
                }
            }
            offset = matcher.end();
        }
        out.append(formatEmphasis(value.substring(offset)));
        return out.toString();
    }

    private static String formatInlineText(final String value) {
        final Matcher matcher = CODE_SPAN.matcher(value);
        final StringBuilder out = new StringBuilder(value.length());
        int offset = 0;
        while (matcher.find()) {
            out.append(formatEmphasis(value.substring(offset, matcher.start())));
            out.append("<code>").append(escapeHtml(matcher.group(1))).append("</code>");
            offset = matcher.end();
        }
        out.append(formatEmphasis(value.substring(offset)));
        return out.toString();
    }

    private static String formatEmphasis(final String value) {
        final String escaped = escapeHtml(value);
        final String bolded = replaceAll(STRONG, escaped, "<strong>$1</strong>");
        return replaceAll(EMPHASIS, bolded, "<em>$1</em>");
    }

    private static String replaceAll(final Pattern pattern, final String input, final String template) {
        final Matcher matcher = pattern.matcher(input);
        final StringBuilder out = new StringBuilder(input.length());
        while (matcher.find()) {
            final String group = Matcher.quoteReplacement(matcher.group(1));
            matcher.appendReplacement(out, template.replace("$1", group));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private JComponent linksRow(final List<Link> links, final Consumer<String> opener) {
        final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(LINKS_ROW_TOP_PADDING, 0, 0, 0));
        for (final Link link : links) {
            final JButton button = new JButton(link.label());
            button.setContentAreaFilled(false);
            button.setBorderPainted(false);
            button.setFocusPainted(false);
            button.setOpaque(false);
            button.setMargin(new Insets(0, 0, 0, 0));
            button.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, LINK_GAP));
            button.setForeground(LINK_COLOR);
            button.setFont(button.getFont().deriveFont((float) LINK_FONT_SIZE));
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            button.setToolTipText(link.url());
            button.getAccessibleContext().setAccessibleName(link.label());
            button.addActionListener(event -> opener.accept(link.url()));
            row.add(button);
        }
        return row;
    }
}
