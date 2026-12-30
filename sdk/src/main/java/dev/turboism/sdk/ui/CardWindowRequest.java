package dev.turboism.sdk.ui;

import java.net.URI;
import java.util.List;
import java.util.Objects;

/**
 * Declarative descriptor for a multi-page frameless rounded card window.
 *
 * <p>Used for plugin onboarding guides, walkthroughs, and release notes without exposing
 * Swing or AWT types. The host renders corner navigation chevrons, centered page dots,
 * keyboard shortcuts (Left, Right, Escape), safe inline Markdown, and validated HTTP/HTTPS
 * links. User dismissals notify {@code onDismissed} at most once per display cycle; closing
 * the returned {@link dev.turboism.sdk.plugin.Registration} tears down the window without
 * firing {@code onDismissed}.</p>
 *
 * @param id caller-chosen card window identity, bounded non-blank text
 * @param windowTitle localized title shown in the card header
 * @param navigation localized tooltips and accessible names for card controls
 * @param pages ordered non-empty list of pages to display
 * @param onDismissed optional callback invoked at most once when the user closes or finishes the card
 * @param modalExcluded {@code true} to keep the window interactive alongside application-modal host dialogs
 */
public record CardWindowRequest(
        String id,
        String windowTitle,
        NavigationLabels navigation,
        List<Page> pages,
        Runnable onDismissed,
        boolean modalExcluded) {

    private static final int MAX_PAGES = 64;
    private static final int MAX_PARAGRAPHS = 64;
    private static final int MAX_BULLETS = 64;
    private static final int MAX_LINKS = 16;
    private static final String SCHEME_HTTP = "http";
    private static final String SCHEME_HTTPS = "https";

    /**
     * Validates all descriptor fields and defensively copies {@code pages}.
     *
     * @param id caller-chosen card window identity, bounded non-blank text
     * @param windowTitle localized title shown in the card header
     * @param navigation localized tooltips and accessible names for card controls
     * @param pages ordered non-empty list of pages to display
     * @param onDismissed optional callback invoked at most once when the user closes or finishes the card
     * @param modalExcluded {@code true} to exclude the window from application-modal blocking
     * @throws NullPointerException when required fields or list elements are {@code null}
     * @throws IllegalArgumentException when {@code pages} is empty or bounds are exceeded
     */
    public CardWindowRequest {
        id = UiContracts.requireBoundedText(id, "id", UiContracts.MAX_ID_LENGTH);
        windowTitle = UiContracts.requireBoundedText(windowTitle, "windowTitle", UiContracts.MAX_TITLE_LENGTH);
        Objects.requireNonNull(navigation, "navigation");
        pages = List.copyOf(Objects.requireNonNull(pages, "pages"));
        if (pages.isEmpty() || pages.size() > MAX_PAGES) {
            throw new IllegalArgumentException("card window requires 1-" + MAX_PAGES + " pages");
        }
    }

    /**
     * Creates a card window descriptor without a dismissal listener or modal exclusion.
     *
     * @param id caller-chosen card window identity
     * @param windowTitle localized title shown in the card header
     * @param navigation localized tooltips for navigation controls
     * @param pages ordered non-empty list of pages
     */
    public CardWindowRequest(
            final String id, final String windowTitle, final NavigationLabels navigation, final List<Page> pages) {
        this(id, windowTitle, navigation, pages, null, false);
    }

    /**
     * Creates a card window descriptor without modal exclusion.
     *
     * @param id caller-chosen card window identity
     * @param windowTitle localized title shown in the card header
     * @param navigation localized tooltips for navigation controls
     * @param pages ordered non-empty list of pages
     * @param onDismissed optional callback invoked at most once when the user closes or finishes the card
     */
    public CardWindowRequest(
            final String id,
            final String windowTitle,
            final NavigationLabels navigation,
            final List<Page> pages,
            final Runnable onDismissed) {
        this(id, windowTitle, navigation, pages, onDismissed, false);
    }

    /**
     * Returns a copy of this request with a user-dismissal listener attached.
     *
     * @param onDismissed callback invoked at most once when the user closes or finishes the card
     * @return updated card window request
     */
    public CardWindowRequest withOnDismissed(final Runnable onDismissed) {
        return new CardWindowRequest(
                id, windowTitle, navigation, pages, Objects.requireNonNull(onDismissed, "onDismissed"), modalExcluded);
    }

    /**
     * Returns a copy of this request with application-modal exclusion configured.
     *
     * @param modalExcluded {@code true} to keep the card interactive alongside application-modal host dialogs
     * @return updated card window request
     */
    public CardWindowRequest withModalExcluded(final boolean modalExcluded) {
        return new CardWindowRequest(id, windowTitle, navigation, pages, onDismissed, modalExcluded);
    }

    /**
     * Localized tooltips and accessible names for card window navigation controls.
     *
     * @param closeTooltip tooltip for the top-right close button
     * @param previousTooltip tooltip for the bottom-left previous-page button
     * @param nextTooltip tooltip for the bottom-right next-page button
     * @param finishTooltip tooltip for the bottom-right button on the final page
     */
    public record NavigationLabels(
            String closeTooltip, String previousTooltip, String nextTooltip, String finishTooltip) {
        /**
         * Validates that every navigation label is bounded non-blank text.
         *
         * @param closeTooltip tooltip for the top-right close button
         * @param previousTooltip tooltip for the bottom-left previous-page button
         * @param nextTooltip tooltip for the bottom-right next-page button
         * @param finishTooltip tooltip for the bottom-right button on the final page
         */
        public NavigationLabels {
            closeTooltip = UiContracts.requireBoundedText(closeTooltip, "closeTooltip", UiContracts.MAX_LABEL_LENGTH);
            previousTooltip =
                    UiContracts.requireBoundedText(previousTooltip, "previousTooltip", UiContracts.MAX_LABEL_LENGTH);
            nextTooltip = UiContracts.requireBoundedText(nextTooltip, "nextTooltip", UiContracts.MAX_LABEL_LENGTH);
            finishTooltip =
                    UiContracts.requireBoundedText(finishTooltip, "finishTooltip", UiContracts.MAX_LABEL_LENGTH);
        }
    }

    /**
     * Footer or closing-section link button opening a validated {@code http} or {@code https} URL.
     *
     * @param label visible localized link label
     * @param url absolute {@code http} or {@code https} URL with a non-null host
     */
    public record CardLink(String label, String url) {
        /**
         * Validates that {@code label} is bounded non-blank text and {@code url} is an allowed
         * {@code http} or {@code https} URL with a non-null host.
         *
         * @param label visible localized link label
         * @param url absolute {@code http} or {@code https} URL with a non-null host
         */
        public CardLink {
            label = UiContracts.requireBoundedText(label, "label", UiContracts.MAX_LABEL_LENGTH);
            url = UiContracts.requireBoundedText(url, "url", UiContracts.MAX_URL_LENGTH);
            if (!isAllowedHttpUrl(url)) {
                throw new IllegalArgumentException("url must use http or https scheme with a non-null host: " + url);
            }
        }

        /**
         * Reports whether {@code value} uses an absolute {@code http} or {@code https} scheme with a non-null host.
         *
         * @param value candidate URL text
         * @return {@code true} when safe to render and open in the host browser
         */
        public static boolean isAllowedHttpUrl(final String value) {
            if (value == null || value.isBlank()) {
                return false;
            }
            try {
                final URI uri = URI.create(value);
                return (SCHEME_HTTP.equalsIgnoreCase(uri.getScheme()) || SCHEME_HTTPS.equalsIgnoreCase(uri.getScheme()))
                        && uri.getHost() != null;
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }
    }

    /**
     * Optional closing note appended below the page bullets with a validated HTTP or HTTPS link.
     *
     * @param title localized closing section heading
     * @param body localized closing section body text
     * @param link link displayed below the closing body
     */
    public record ClosingSection(String title, String body, CardLink link) {
        /**
         * Validates that heading, body, and link are non-null and within bounds.
         *
         * @param title localized closing section heading
         * @param body localized closing section body text
         * @param link link displayed below the closing body
         */
        public ClosingSection {
            title = UiContracts.requireBoundedText(title, "title", UiContracts.MAX_TITLE_LENGTH);
            body = UiContracts.requireLengthAtMost(body, "body", UiContracts.MAX_TEXT_VALUE_LENGTH);
            Objects.requireNonNull(link, "link");
        }
    }

    /**
     * Declarative page content for a card window, rendered either as escaped plain text or safe inline Markdown.
     *
     * @param title localized page heading
     * @param intro optional lead-in paragraph; blank omits the paragraph
     * @param paragraphs optional body paragraphs rendered above bullets (used by Markdown pages)
     * @param bullets localized bullet lines
     * @param links optional footer links pinned above card navigation
     * @param closingSection optional closing section appended below the bullet list
     * @param markdown {@code true} to enable safe inline Markdown rendering, {@code false} for literal plain text
     */
    public record Page(
            String title,
            String intro,
            List<String> paragraphs,
            List<String> bullets,
            List<CardLink> links,
            ClosingSection closingSection,
            boolean markdown) {

        /**
         * Validates page bounds and defensively copies all lists.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph; blank omits the paragraph
         * @param paragraphs optional body paragraphs rendered above bullets
         * @param bullets localized bullet lines
         * @param links optional footer links pinned above card navigation
         * @param closingSection optional closing section appended below the bullet list
         * @param markdown {@code true} to enable safe inline Markdown rendering, {@code false} for literal plain text
         */
        public Page {
            title = UiContracts.requireBoundedText(title, "title", UiContracts.MAX_TITLE_LENGTH);
            intro = intro == null
                    ? ""
                    : UiContracts.requireLengthAtMost(intro, "intro", UiContracts.MAX_TEXT_VALUE_LENGTH);
            paragraphs = copyBoundedStrings(paragraphs, "paragraphs", MAX_PARAGRAPHS);
            bullets = copyBoundedStrings(bullets, "bullets", MAX_BULLETS);
            links = List.copyOf(Objects.requireNonNull(links, "links"));
            if (links.size() > MAX_LINKS) {
                throw new IllegalArgumentException("links must contain at most " + MAX_LINKS + " entries");
            }
        }

        /**
         * Creates a plain-text card page with a heading and bullet lines.
         *
         * @param title localized page heading
         * @param bullets localized bullet lines
         * @return plain-text card page descriptor
         */
        public static Page plain(final String title, final List<String> bullets) {
            return plain(title, "", bullets, List.of(), null);
        }

        /**
         * Creates a plain-text card page with a heading, lead-in paragraph, and bullet lines.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph
         * @param bullets localized bullet lines
         * @return plain-text card page descriptor
         */
        public static Page plain(final String title, final String intro, final List<String> bullets) {
            return plain(title, intro, bullets, List.of(), null);
        }

        /**
         * Creates a plain-text card page with optional footer links.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph
         * @param bullets localized bullet lines
         * @param links optional footer links pinned above card navigation
         * @return plain-text card page descriptor
         */
        public static Page plain(
                final String title, final String intro, final List<String> bullets, final List<CardLink> links) {
            return plain(title, intro, bullets, links, null);
        }

        /**
         * Creates a plain-text card page with optional footer links and closing section.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph
         * @param bullets localized bullet lines
         * @param links optional footer links pinned above card navigation
         * @param closingSection optional closing section appended below the bullet list
         * @return plain-text card page descriptor
         */
        public static Page plain(
                final String title,
                final String intro,
                final List<String> bullets,
                final List<CardLink> links,
                final ClosingSection closingSection) {
            return new Page(title, intro, List.of(), bullets, links, closingSection, false);
        }

        /**
         * Creates a card page with safe inline Markdown formatting.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph
         * @param paragraphs optional body paragraphs rendered above bullets
         * @param bullets localized bullet lines
         * @return Markdown card page descriptor
         */
        public static Page markdown(
                final String title, final String intro, final List<String> paragraphs, final List<String> bullets) {
            return markdown(title, intro, paragraphs, bullets, List.of(), null);
        }

        /**
         * Creates a card page with safe inline Markdown formatting, footer links, and an optional closing section.
         *
         * @param title localized page heading
         * @param intro optional lead-in paragraph
         * @param paragraphs optional body paragraphs rendered above bullets
         * @param bullets localized bullet lines
         * @param links optional footer links pinned above card navigation
         * @param closingSection optional closing section appended below the bullet list
         * @return Markdown card page descriptor
         */
        public static Page markdown(
                final String title,
                final String intro,
                final List<String> paragraphs,
                final List<String> bullets,
                final List<CardLink> links,
                final ClosingSection closingSection) {
            return new Page(title, intro, paragraphs, bullets, links, closingSection, true);
        }

        private static List<String> copyBoundedStrings(
                final List<String> values, final String name, final int maxItems) {
            final List<String> copy = List.copyOf(Objects.requireNonNull(values, name));
            if (copy.size() > maxItems) {
                throw new IllegalArgumentException(name + " must contain at most " + maxItems + " entries");
            }
            for (final String entry : copy) {
                UiContracts.requireLengthAtMost(entry, name + " item", UiContracts.MAX_TEXT_VALUE_LENGTH);
            }
            return copy;
        }
    }
}
