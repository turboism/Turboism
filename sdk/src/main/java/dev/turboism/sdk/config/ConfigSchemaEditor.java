package dev.turboism.sdk.config;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Explicit presentation metadata for exposing selected typed-config keys in the shared settings UI.
 *
 * <p>The editor is deliberately opt-in and carries no secret/inferred-field behavior. Every field
 * names one key in the accompanying {@link ConfigSchema}; the runtime validates that reference and
 * its codec compatibility before registering the schema.</p>
 *
 * @param fields non-empty editor fields in declaration order
 */
public record ConfigSchemaEditor(List<Field> fields) {

    public ConfigSchemaEditor {
        fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("fields must not be empty");
        }
        final HashSet<String> keys = new HashSet<>();
        for (Field field : fields) {
            final Field value = Objects.requireNonNull(field, "field");
            if (!keys.add(value.key())) {
                throw new IllegalArgumentException("editor field keys must be unique");
            }
        }
    }

    /** Presentation metadata common to each supported scalar settings control. */
    public sealed interface Field permits Toggle, Text, Choice {
        /** Returns the schema key this control edits; lowercase {@code [a-z0-9._-]} form. */
        String key();

        /** Returns the user-facing control label, 1-256 characters. */
        String label();

        /** Returns the optional ordering hint among sibling fields; empty keeps declaration order. */
        OptionalInt index();
    }

    /** Boolean key rendered as a toggle. */
    public record Toggle(String key, String label, OptionalInt index) implements Field {
        public Toggle {
            key = ConfigContracts.requireKey(key);
            label = ConfigContracts.requireText(label, "label", ConfigContracts.MAX_LABEL_LENGTH);
            index = ConfigContracts.requireIndex(index);
        }
    }

    /** String or bounded-integer key rendered as a text field. */
    public record Text(String key, String label, int columns, OptionalInt index) implements Field {
        public Text {
            key = ConfigContracts.requireKey(key);
            label = ConfigContracts.requireText(label, "label", ConfigContracts.MAX_LABEL_LENGTH);
            if (columns < 1 || columns > ConfigContracts.MAX_COLUMNS) {
                throw new IllegalArgumentException("columns must be between 1 and " + ConfigContracts.MAX_COLUMNS);
            }
            index = ConfigContracts.requireIndex(index);
        }
    }

    /** String or enum key rendered as an explicitly-labelled choice. */
    public record Choice(String key, String label, List<Option> options, OptionalInt index) implements Field {
        public Choice {
            key = ConfigContracts.requireKey(key);
            label = ConfigContracts.requireText(label, "label", ConfigContracts.MAX_LABEL_LENGTH);
            options = List.copyOf(Objects.requireNonNull(options, "options"));
            if (options.isEmpty() || options.size() > ConfigContracts.MAX_OPTIONS) {
                throw new IllegalArgumentException(
                        "options must contain between 1 and " + ConfigContracts.MAX_OPTIONS + " entries");
            }
            final HashSet<String> values = new HashSet<>();
            for (Option option : options) {
                final Option value = Objects.requireNonNull(option, "option");
                if (!values.add(value.value())) {
                    throw new IllegalArgumentException("option values must be unique");
                }
            }
            index = ConfigContracts.requireIndex(index);
        }
    }

    /** One stored choice value and its localized display label. */
    public record Option(String value, String label) {
        public Option {
            value = ConfigContracts.requireText(value, "value", ConfigContracts.MAX_LABEL_LENGTH);
            label = ConfigContracts.requireText(label, "label", ConfigContracts.MAX_LABEL_LENGTH);
        }
    }
}
