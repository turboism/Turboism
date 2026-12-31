package dev.turboism.plugin.frameanimation.ui;

import dev.turboism.plugin.settingsbinding.ScopedPropertiesBridge;
import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.plugin.PluginContext;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Keeps import options independent of source files and model content. */
public final class FramePreferences {
    private static final String FILE = "frame-import.properties";
    private static final int FIRST_TAB = 0;

    enum Key {
        TAB,
        ROWS,
        COLUMNS,
        FRAME_COUNT,
        SCAN_ORDER,
        PARAMETER_NAME,
        PARAMETER_ID,
        REPEAT,
        TRANSITION,
        BINDING,
        PART_NAME,
        ANCHOR,
        DRAW_ORDER,
        FLIP_VERTICAL
    }

    private final ScopedPropertiesBridge bridge;
    private final EnumMap<Key, String> cache = new EnumMap<>(Key.class);
    private final Consumer<String> warningLogger;

    /**
     * Creates a new {@code FramePreferences} instance.
     *
     * @param context the context
     */
    public FramePreferences(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        this.warningLogger = context.logger()::warn;
        this.bridge = ScopedPropertiesBridge.open(context.config(), FILE);
        try {
            context.disposableScope().register(bridge::close);
            for (final Key key : Key.values()) {
                bridge.readOptional(key.name()).ifPresent(value -> cache.put(key, value));
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: ScopedPropertiesBridge closes write and read before rethrow with fatal prioritized
            bridge.closeAndRethrow(failure);
            throw failure;
        }
    }

    private Optional<String> read(final Key key) {
        return Optional.ofNullable(cache.get(key));
    }

    private void write(final Key key, final String value) {
        final String normalized = Objects.requireNonNull(value, "value");
        final String previous = cache.get(key);
        if (normalized.equals(previous)) {
            return;
        }
        cache.put(key, normalized);
        try {
            bridge.writeString(key.name(), normalized);
        } catch (PluginConfigException failure) {
            warningLogger.accept("Failed to save preference " + key.name() + ": " + failure.getMessage());
        }
    }

    void bind(final JTabbedPane tabs) {
        restoreNumber(Key.TAB, FIRST_TAB, tabs.getTabCount() - 1, tabs::setSelectedIndex);
        tabs.addChangeListener(event -> write(Key.TAB, Integer.toString(tabs.getSelectedIndex())));
    }

    void bind(final Key key, final JSpinner spinner) {
        final var model = (SpinnerNumberModel) spinner.getModel();
        restoreNumber(key, (Integer) model.getMinimum(), (Integer) model.getMaximum(), spinner::setValue);
        spinner.addChangeListener(event -> write(key, spinner.getValue().toString()));
    }

    private void restoreNumber(final Key key, final int min, final int max, final IntConsumer restore) {
        read(key).ifPresent(raw -> {
            final Integer parsed = SettingsContributionSupport.parseBoundedIntOrNull(raw, min, max);
            if (parsed != null) {
                restore.accept(parsed);
            }
        });
    }

    void bind(final Key key, final JCheckBox box) {
        read(key).ifPresent(raw -> box.setSelected(Boolean.parseBoolean(raw)));
        box.addItemListener(event -> write(key, Boolean.toString(box.isSelected())));
    }

    <E extends Enum<E>> void bind(final Key key, final JComboBox<E> combo) {
        final E initial = combo.getItemAt(combo.getSelectedIndex());
        read(key)
                .flatMap(raw -> Arrays.stream(initial.getDeclaringClass().getEnumConstants())
                        .filter(value -> value.name().equals(raw))
                        .findFirst())
                .ifPresent(combo::setSelectedItem);
        combo.addActionListener(
                event -> write(key, combo.getItemAt(combo.getSelectedIndex()).name()));
    }

    void bind(final Key key, final JTextField field) {
        read(key).filter(value -> !value.isBlank()).ifPresent(field::setText);
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void save() {
                // A replacement emits a removal and an insertion in the same UI event.
                SwingUtilities.invokeLater(() -> {
                    final String value = field.getText().strip();
                    if (!value.isEmpty()) {
                        write(key, value);
                    }
                });
            }

            @Override
            public void insertUpdate(final DocumentEvent event) {
                save();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                save();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {}
        });
    }
}
