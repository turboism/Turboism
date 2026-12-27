package dev.turboism.plugin.acp.support;

import java.util.List;
import java.util.Objects;

/** Detached ACP select option supplied by the agent rather than a Turboism-owned catalog. */
public record AcpConfigOption(
        String id, String name, String category, String description, String currentValue, List<Choice> choices) {
    /**
     * Creates a new {@code AcpConfigOption} instance.
     *
     * @param id the id
     * @param name the name
     * @param category the category
     * @param description the description
     * @param currentValue the current value
     * @param choices the choices
     */
    public AcpConfigOption {
        id = requireText(id, "id");
        name = requireText(name, "name");
        category = Objects.requireNonNullElse(category, "");
        description = Objects.requireNonNullElse(description, "");
        currentValue = requireText(currentValue, "currentValue");
        choices = List.copyOf(Objects.requireNonNull(choices, "choices"));
        if (choices.isEmpty()) {
            throw new IllegalArgumentException("choices must not be empty");
        }
    }

    /**
     * Creates a new {@code AcpConfigOption} instance.
     *
     * @param id the id
     * @param name the name
     * @param currentValue the current value
     * @param choices the choices
     */
    public AcpConfigOption(final String id, final String name, final String currentValue, final List<Choice> choices) {
        this(id, name, "", "", currentValue, choices);
    }

    /** Cross-package type {@code Choice}. */
    public record Choice(String value, String name, String description) {
        /**
         * Creates a new {@code Choice} instance.
         *
         * @param value the value
         * @param name the name
         * @param description the description
         */
        public Choice {
            value = requireText(value, "value");
            name = requireText(name, "name");
            description = Objects.requireNonNullElse(description, "").strip();
        }

        /**
         * Creates a new {@code Choice} instance.
         *
         * @param value the value
         * @param name the name
         */
        public Choice(final String value, final String name) {
            this(value, name, "");
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static String requireText(final String value, final String name) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank() || text.length() > 8192) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return text;
    }
}
