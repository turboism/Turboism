package dev.turboism.sdk.ui.settings;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Toolkit-neutral controls supported by the shared Turboism settings window. */
public sealed interface SettingsControl
        permits SettingsControl.Choice,
                SettingsControl.Toggle,
                SettingsControl.Text,
                SettingsControl.Password,
                SettingsControl.FilePath,
                SettingsControl.Action,
                SettingsControl.Note {

    /** Returns the control's stable identifier within its tab. */
    String id();

    /** Returns the control's display label. */
    String label();

    /** One selectable option of a {@link Choice} control. */
    record Option(String value, String label) {
        public Option {
            value = SettingsContracts.requireText(value, "value", SettingsContracts.MAX_LABEL_LENGTH);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Single-select dropdown control bound to a {@code String} value. */
    record Choice(
            String id,
            String label,
            List<Option> options,
            SettingsBinding<String> binding,
            SettingsChangeValidator<String> validator)
            implements SettingsControl {
        public Choice {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            options = List.copyOf(Objects.requireNonNull(options, "options"));
            if (options.isEmpty() || options.size() > SettingsContracts.MAX_OPTIONS) {
                throw new IllegalArgumentException(
                        "options must contain between 1 and " + SettingsContracts.MAX_OPTIONS + " entries");
            }
            final HashSet<String> values = new HashSet<>();
            for (Option option : options) {
                Objects.requireNonNull(option, "option");
                if (!values.add(option.value())) {
                    throw new IllegalArgumentException("option values must be unique");
                }
            }
            binding = Objects.requireNonNull(binding, "binding");
            validator = Objects.requireNonNull(validator, "validator");
        }

        public Choice(
                final String id,
                final String label,
                final List<Option> options,
                final SettingsBinding<String> binding) {
            this(id, label, options, binding, SettingsChangeValidator.acceptAll());
        }
    }

    /** Checkbox control bound to a {@code Boolean} value. */
    record Toggle(String id, String label, SettingsBinding<Boolean> binding, SettingsChangeValidator<Boolean> validator)
            implements SettingsControl {
        public Toggle {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            binding = Objects.requireNonNull(binding, "binding");
            validator = Objects.requireNonNull(validator, "validator");
        }

        public Toggle(final String id, final String label, final SettingsBinding<Boolean> binding) {
            this(id, label, binding, SettingsChangeValidator.acceptAll());
        }
    }

    /** Free-text input control bound to a {@code String} value; {@code columns} sizes the field. */
    record Text(
            String id,
            String label,
            int columns,
            SettingsBinding<String> binding,
            SettingsChangeValidator<String> validator)
            implements SettingsControl {
        public Text {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            if (columns < 1 || columns > SettingsContracts.MAX_COLUMNS) {
                throw new IllegalArgumentException("columns must be between 1 and " + SettingsContracts.MAX_COLUMNS);
            }
            binding = Objects.requireNonNull(binding, "binding");
            validator = Objects.requireNonNull(validator, "validator");
        }

        public Text(final String id, final String label, final int columns, final SettingsBinding<String> binding) {
            this(id, label, columns, binding, SettingsChangeValidator.acceptAll());
        }
    }

    /**
     * Masked secret input control bound to a {@code String} value; {@code columns} sizes the field
     * and an optional {@code clearLabel} renders an inline clear button that writes an empty value
     * on Apply/OK.
     */
    record Password(
            String id,
            String label,
            int columns,
            SettingsBinding<String> binding,
            SettingsChangeValidator<String> validator,
            Optional<String> clearLabel)
            implements SettingsControl {
        public Password {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            if (columns < 1 || columns > SettingsContracts.MAX_COLUMNS) {
                throw new IllegalArgumentException("columns must be between 1 and " + SettingsContracts.MAX_COLUMNS);
            }
            binding = Objects.requireNonNull(binding, "binding");
            validator = Objects.requireNonNull(validator, "validator");
            clearLabel = Objects.requireNonNull(clearLabel, "clearLabel")
                    .map(text -> SettingsContracts.requireText(text, "clearLabel", SettingsContracts.MAX_LABEL_LENGTH));
        }

        public Password(final String id, final String label, final int columns, final SettingsBinding<String> binding) {
            this(id, label, columns, binding, SettingsChangeValidator.acceptAll(), Optional.empty());
        }

        public Password(
                final String id,
                final String label,
                final int columns,
                final SettingsBinding<String> binding,
                final String clearLabel) {
            this(
                    id,
                    label,
                    columns,
                    binding,
                    SettingsChangeValidator.acceptAll(),
                    Optional.of(SettingsContracts.requireText(
                            clearLabel, "clearLabel", SettingsContracts.MAX_LABEL_LENGTH)));
        }
    }

    /** Editable path with an explicit browse action; the renderer saves only on Apply/OK. */
    record FilePath(
            String id,
            String label,
            int columns,
            SettingsBinding<String> binding,
            String browseLabel,
            java.util.function.Supplier<java.util.Optional<String>> browse)
            implements SettingsControl {
        public FilePath {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            if (columns < 1 || columns > SettingsContracts.MAX_COLUMNS) {
                throw new IllegalArgumentException("columns must be between 1 and " + SettingsContracts.MAX_COLUMNS);
            }
            binding = Objects.requireNonNull(binding, "binding");
            browseLabel = SettingsContracts.requireText(browseLabel, "browseLabel", SettingsContracts.MAX_LABEL_LENGTH);
            browse = Objects.requireNonNull(browse, "browse");
        }
    }

    /** Inline button control that starts an explicit asynchronous {@link SettingsAction}. */
    record Action(String id, String label, SettingsAction action) implements SettingsControl {
        public Action {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
            action = Objects.requireNonNull(action, "action");
        }
    }

    /** Read-only annotation rendered as small supporting text; has no binding. */
    record Note(String id, String label) implements SettingsControl {
        public Note {
            id = SettingsContracts.requireId(id);
            label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_NOTE_LENGTH);
        }
    }
}
