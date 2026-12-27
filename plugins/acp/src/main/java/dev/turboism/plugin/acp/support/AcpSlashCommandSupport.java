package dev.turboism.plugin.acp.support;

import java.util.List;
import java.util.regex.Pattern;

/** Pure normalization and matching helpers for ACP session slash commands. */
public final class AcpSlashCommandSupport {

    private static final String PREFIX = "/";
    private static final Pattern NAME = Pattern.compile("/?[\\p{L}\\p{N}_.:-][\\p{L}\\p{N}_.:/-]{0,127}");
    private static final Pattern ARGUMENT = Pattern.compile("(?U)\\s");
    private static final int MAX_COMMANDS = 512;
    private static final int FIRST = 0;

    private AcpSlashCommandSupport() {}

    /**
     * Filters, normalizes leading slashes, deduplicates, and bounds a command catalog.
     *
     * @param names raw slash command names
     * @return normalized command list
     */
    public static List<String> normalize(final List<String> names) {
        return names.stream()
                .filter(name -> NAME.matcher(name).matches())
                .map(name -> name.startsWith(PREFIX) ? name : PREFIX + name)
                .distinct()
                .limit(MAX_COMMANDS)
                .toList();
    }

    /**
     * Returns whether the leading token of {@code text} matches a command in {@code commands}.
     *
     * @param text user input text
     * @param commands normalized slash commands
     * @return {@code true} if the leading token matches a known command
     */
    public static boolean matches(final String text, final List<String> commands) {
        if (!text.startsWith(PREFIX)) return false;
        final var boundary = ARGUMENT.matcher(text);
        return commands.contains(boundary.find() ? text.substring(FIRST, boundary.start()) : text);
    }
}
