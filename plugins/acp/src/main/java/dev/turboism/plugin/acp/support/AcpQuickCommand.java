package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure data model and persistence codec for ACP quick-command templates.
 *
 * <p>A null prompt keeps a built-in command localized in the active interface language.</p>
 */
public record AcpQuickCommand(String name, String prompt) {

    private static final String NAME_FIELD = "name";
    private static final String PROMPT_FIELD = "prompt";
    private static final String BODY_SUFFIX = ".body";

    /** Built-in default quick commands shown when no custom list is stored. */
    public static final List<AcpQuickCommand> DEFAULTS = List.of(
            new AcpQuickCommand("quick.model", null),
            new AcpQuickCommand("quick.texture", null),
            new AcpQuickCommand("quick.performance", null),
            new AcpQuickCommand("quick.parameters", null),
            new AcpQuickCommand("quick.plugin", null),
            new AcpQuickCommand("quick.plugin.install", null),
            new AcpQuickCommand("quick.plugin.submit", null));

    /**
     * Returns the display label for this command in the given localization.
     *
     * @param language active plugin localization
     * @return localized or custom display label
     */
    public String label(final PluginLocalization language) {
        return prompt == null ? language.text(name) : name;
    }

    /**
     * Returns the expanded prompt body for this command in the given localization.
     *
     * @param language active plugin localization
     * @return localized or custom prompt body
     */
    public String body(final PluginLocalization language) {
        return prompt == null ? language.text(name + BODY_SUFFIX) : prompt;
    }

    Object data() {
        return prompt == null ? name : Map.of(NAME_FIELD, name, PROMPT_FIELD, prompt);
    }

    /**
     * Encodes a list of quick commands into its persisted JSON representation.
     *
     * @param commands quick commands to serialize
     * @return JSON array representation
     */
    public static String encode(final List<AcpQuickCommand> commands) {
        return Json.stringify(commands.stream().map(AcpQuickCommand::data).toList());
    }

    /**
     * Decodes a persisted JSON representation back into quick commands, falling back to defaults.
     *
     * @param value persisted JSON string
     * @return decoded quick commands, or {@link #DEFAULTS} if blank or malformed
     */
    public static List<AcpQuickCommand> decode(final String value) {
        if (value == null || value.isBlank()) return DEFAULTS;
        final List<AcpQuickCommand> commands = new ArrayList<>();
        try {
            for (final Object item : Json.parseArray(value)) {
                if (item instanceof String key) {
                    DEFAULTS.stream()
                            .filter(command -> command.name().equals(key))
                            .findFirst()
                            .ifPresent(commands::add);
                } else if (item instanceof Map<?, ?> fields
                        && fields.get(NAME_FIELD) instanceof String name
                        && !name.isBlank()
                        && fields.get(PROMPT_FIELD) instanceof String prompt
                        && !prompt.isBlank()) {
                    commands.add(new AcpQuickCommand(name, prompt));
                }
            }
        } catch (IllegalArgumentException malformed) {
            return DEFAULTS;
        }
        return List.copyOf(commands);
    }
}
