package dev.turboism.shell;

/** Escaping shared by the core shell's HTML-rendered labels, tooltips, and guide pages. */
public final class ShellHtml {

    private ShellHtml() {}

    /**
     * Escapes the five HTML metacharacters so localized or diagnostic text renders literally, never as markup.
     *
     * @param value raw text to escape, or {@code null}
     * @return HTML-escaped string
     */
    public static String escape(final String value) {
        return (value == null ? "" : value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
