package dev.turboism.plugin.acp.support;
/** JSON string unescaping helpers shared by ACP UI and support formatting paths. */
public final class AcpJsonTextSupport {

    private AcpJsonTextSupport() {}

    /**
     * Unescapes common single-line JSON string escape sequences for display.
     *
     * @param value the value
     * @return the result
     */
    public static String unescapeJson(final String value) {
        return value.replace("\\n", " ")
                .replace("\\t", " ")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }
}
