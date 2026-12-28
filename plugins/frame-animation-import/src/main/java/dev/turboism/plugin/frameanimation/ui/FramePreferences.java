package dev.turboism.plugin.frameanimation.ui;

import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.plugin.PluginContext;
import java.util.Arrays;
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

    private final PluginConfigStore<Key> options;

    /**
     * Creates a new {@code FramePreferences} instance.
     *
     * @param context the context
     */
    public FramePreferences(PluginContext context) {
        options = new PluginConfigStore<>(
                Key.class,
                context.config(),
                context.disposableScope(),
                FILE,
                PluginConfigStore.WritePolicy.IMMEDIATE,
                context.logger()::warn);
    }

    void bind(JTabbedPane tabs) {
        restoreNumber(Key.TAB, FIRST_TAB, tabs.getTabCount() - 1, tabs::setSelectedIndex);
        tabs.addChangeListener(event -> options.put(Key.TAB, Integer.toString(tabs.getSelectedIndex())));
    }

    void bind(Key key, JSpinner spinner) {
        final var model = (SpinnerNumberModel) spinner.getModel();
        restoreNumber(key, (Integer) model.getMinimum(), (Integer) model.getMaximum(), spinner::setValue);
        spinner.addChangeListener(event -> options.put(key, spinner.getValue().toString()));
    }

    private void restoreNumber(Key key, int min, int max, java.util.function.IntConsumer restore) {
        options.get(key).ifPresent(raw -> {
            try {
                final int value = Integer.parseInt(raw);
                if (value >= min && value <= max) restore.accept(value);
            } catch (NumberFormatException invalid) {
                // Obsolete settings must preserve the control default.
            }
        });
    }

    void bind(Key key, JCheckBox box) {
        options.get(key).ifPresent(raw -> box.setSelected(Boolean.parseBoolean(raw)));
        box.addItemListener(event -> options.put(key, Boolean.toString(box.isSelected())));
    }

    <E extends Enum<E>> void bind(Key key, JComboBox<E> combo) {
        final E initial = combo.getItemAt(combo.getSelectedIndex());
        options.get(key)
                .flatMap(raw -> Arrays.stream(initial.getDeclaringClass().getEnumConstants())
                        .filter(value -> value.name().equals(raw))
                        .findFirst())
                .ifPresent(combo::setSelectedItem);
        combo.addActionListener(event ->
                options.put(key, combo.getItemAt(combo.getSelectedIndex()).name()));
    }

    void bind(Key key, JTextField field) {
        options.get(key).filter(value -> !value.isBlank()).ifPresent(field::setText);
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void save() {
                // A replacement emits a removal and an insertion in the same UI event.
                SwingUtilities.invokeLater(() -> {
                    final String value = field.getText().strip();
                    if (!value.isEmpty()) options.put(key, value);
                });
            }

            @Override
            public void insertUpdate(DocumentEvent event) {
                save();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                save();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {}
        });
    }
}
