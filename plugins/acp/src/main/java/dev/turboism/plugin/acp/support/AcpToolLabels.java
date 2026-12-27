package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Resolves the localized short name of a Turboism MCP tool from the raw title an agent reports.
 *
 * <p>ACP titles carry the dotted tool id ({@code turboism.model_objects.read}) or a harness-flattened
 * form ({@code mcp__turboism__model_objects_read}, {@code mcp_turboism_model_objects_read}). Each
 * catalog names the tools it can label through the {@code tool-name.<tool id>} keys. A title that is
 * no Turboism MCP tool — an agent's own tool such as {@code Edit}, or free-form prose — resolves to
 * {@code null}, so the transcript keeps showing the agent's title unchanged.
 */
public final class AcpToolLabels {

    /** Localized short names live in every catalog under this prefix followed by the tool id. */
    static final String KEY_PREFIX = "tool-name.";

    /** A title longer than this is prose rather than a tool id, and is never resolved. */
    static final int MAX_TITLE_CHARS = 120;

    /**
     * Upper bound on separators expanded while matching a flattened title; the search space is
     * {@code 2^MAX_SEPARATORS} lookups, and every real tool id stays far below the bound.
     */
    static final int MAX_SEPARATORS = 8;

    private static final String TOOL_ID_PREFIX = "turboism.";
    private static final String MCP_COLON_PREFIX = "turboism: ";
    private static final String MCP_DOUBLE_UNDERSCORE_PREFIX = "mcp__turboism__";
    private static final String MCP_SINGLE_UNDERSCORE_PREFIX = "mcp_turboism_";
    private static final char FLATTENED_SEPARATOR = '_';
    private static final char DOTTED_SEPARATOR = '.';

    /**
     * Canonical dotted tool id together with its localized short name.
     *
     * @param id canonical dotted tool identifier
     * @param name localized short display name
     */
    public record Label(String id, String name) {}

    private AcpToolLabels() {}

    /**
     * Resolves one tool card title: the canonical tool id and the localized short name for it.
     *
     * @param localization the catalog holding the tool labels
     * @param rawTitle the title the agent reported for the tool call
     * @return the label, or {@code null} when the title is no labeled Turboism MCP tool
     */
    public static Label resolve(final PluginLocalization localization, final String rawTitle) {
        if (localization == null || !localization.isAvailable()) return null;
        final String id = canonicalId(localization, rawTitle);
        if (id == null) return null;
        final String name = localization.text(key(id), null);
        if (name == null || name.isBlank()) return null;
        return new Label(id, name.strip());
    }

    /**
     * Builds the catalog key for a tool id. The catalog key grammar requires a lowercase letter
     * after every separator, so a separator in front of a digit is dropped and {@code rotate_3d}
     * keys as {@code tool-name.turboism.rotate3d.read}.
     */
    static String key(final String toolId) {
        final String candidate = KEY_PREFIX + toolId;
        final StringBuilder key = new StringBuilder(candidate.length());
        for (int index = 0; index < candidate.length(); index++) {
            final char character = candidate.charAt(index);
            if (isSeparator(character) && !startsWord(candidate, index + 1)) {
                continue;
            }
            key.append(character);
        }
        return key.toString();
    }

    private static boolean isSeparator(final char character) {
        return character == '.' || character == '_' || character == '-';
    }

    private static boolean startsWord(final CharSequence text, final int index) {
        return index < text.length() && text.charAt(index) >= 'a' && text.charAt(index) <= 'z';
    }

    /**
     * Matches a reported title back to a labeled dotted tool id. A title that already reads as a
     * dotted id is looked up directly; a flattened title is expanded by re-dotting every combination
     * of its separators, which is exact even though {@code model_objects} itself contains one.
     */
    private static String canonicalId(final PluginLocalization localization, final String rawTitle) {
        final String title = Objects.requireNonNullElse(rawTitle, "").strip();
        if (title.isEmpty() || title.length() > MAX_TITLE_CHARS) return null;
        final String body = stripHarnessPrefix(title);
        if (body.isEmpty()) return null;
        // The tool path is what follows the shared "turboism." prefix, so a flat title stays flat
        // here while a dotted title keeps its own dots.
        final String toolPath = body.startsWith(TOOL_ID_PREFIX) ? body.substring(TOOL_ID_PREFIX.length()) : body;
        if (toolPath.isEmpty()) return null;
        final String candidate = TOOL_ID_PREFIX + toolPath;
        if (toolPath.indexOf(DOTTED_SEPARATOR) >= 0) {
            return localized(localization, candidate) ? candidate : null;
        }
        final int offset = TOOL_ID_PREFIX.length();
        final List<Integer> separators = new ArrayList<>();
        for (int index = 0; index < toolPath.length(); index++) {
            if (toolPath.charAt(index) == FLATTENED_SEPARATOR) separators.add(offset + index);
        }
        if (separators.isEmpty() || separators.size() > MAX_SEPARATORS) return null;
        final char[] expanded = candidate.toCharArray();
        for (int mask = 0; mask < (1 << separators.size()); mask++) {
            for (int bit = 0; bit < separators.size(); bit++) {
                expanded[separators.get(bit)] = (mask & (1 << bit)) == 0 ? FLATTENED_SEPARATOR : DOTTED_SEPARATOR;
            }
            final String id = new String(expanded);
            if (localized(localization, id)) return id;
        }
        return null;
    }

    /** Strips the per-harness wrappers agents put around an MCP tool id. */
    private static String stripHarnessPrefix(final String title) {
        if (title.regionMatches(true, 0, MCP_COLON_PREFIX, 0, MCP_COLON_PREFIX.length())) {
            return title.substring(MCP_COLON_PREFIX.length()).strip();
        }
        if (title.startsWith(MCP_DOUBLE_UNDERSCORE_PREFIX)) {
            return title.substring(MCP_DOUBLE_UNDERSCORE_PREFIX.length()).strip();
        }
        if (title.startsWith(MCP_SINGLE_UNDERSCORE_PREFIX)) {
            return title.substring(MCP_SINGLE_UNDERSCORE_PREFIX.length()).strip();
        }
        return title;
    }

    private static boolean localized(final PluginLocalization localization, final String toolId) {
        return localization.contains(key(toolId));
    }
}
