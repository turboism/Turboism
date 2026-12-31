package dev.turboism.plugin.frameanimation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.plugin.FakePluginContext;
import java.util.Optional;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class FramePreferencesTest {

    private enum SampleOption {
        FIRST,
        SECOND
    }

    @Test
    void persistsAndRestoresAllSupportedSwingControls() throws Exception {
        final FakePluginContext context = FakePluginContext.builder().build();
        final FramePreferences prefs = new FramePreferences(context);

        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("A", new JLabel("A"));
        tabs.addTab("B", new JLabel("B"));
        prefs.bind(tabs);
        tabs.setSelectedIndex(1);

        final JSpinner rows = new JSpinner(new SpinnerNumberModel(2, 1, 16, 1));
        prefs.bind(FramePreferences.Key.ROWS, rows);
        rows.setValue(6);

        final JCheckBox flip = new JCheckBox();
        prefs.bind(FramePreferences.Key.FLIP_VERTICAL, flip);
        flip.setSelected(true);

        final JComboBox<SampleOption> combo = new JComboBox<>(SampleOption.values());
        prefs.bind(FramePreferences.Key.SCAN_ORDER, combo);
        combo.setSelectedItem(SampleOption.SECOND);

        final JTextField field = new JTextField();
        prefs.bind(FramePreferences.Key.PART_NAME, field);
        field.setText("  FramesPart  ");
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(Optional.of("1"), context.config().readString("frame-import.properties", "TAB"));
        assertEquals(Optional.of("6"), context.config().readString("frame-import.properties", "ROWS"));
        assertEquals(Optional.of("true"), context.config().readString("frame-import.properties", "FLIP_VERTICAL"));
        assertEquals(Optional.of("SECOND"), context.config().readString("frame-import.properties", "SCAN_ORDER"));
        assertEquals(Optional.of("FramesPart"), context.config().readString("frame-import.properties", "PART_NAME"));

        final FramePreferences restored = new FramePreferences(context);
        final JTabbedPane restoredTabs = new JTabbedPane();
        restoredTabs.addTab("A", new JLabel("A"));
        restoredTabs.addTab("B", new JLabel("B"));
        restored.bind(restoredTabs);
        assertEquals(1, restoredTabs.getSelectedIndex());

        final JSpinner restoredRows = new JSpinner(new SpinnerNumberModel(2, 1, 16, 1));
        restored.bind(FramePreferences.Key.ROWS, restoredRows);
        assertEquals(6, restoredRows.getValue());

        final JCheckBox restoredFlip = new JCheckBox();
        restored.bind(FramePreferences.Key.FLIP_VERTICAL, restoredFlip);
        assertTrue(restoredFlip.isSelected());

        final JComboBox<SampleOption> restoredCombo = new JComboBox<>(SampleOption.values());
        restored.bind(FramePreferences.Key.SCAN_ORDER, restoredCombo);
        assertEquals(SampleOption.SECOND, restoredCombo.getSelectedItem());

        final JTextField restoredField = new JTextField();
        restored.bind(FramePreferences.Key.PART_NAME, restoredField);
        assertEquals("FramesPart", restoredField.getText());
    }

    @Test
    void ignoresOutOfBoundsOrInvalidNumericValuesOnRestore() throws Exception {
        final FakePluginContext context = FakePluginContext.builder().build();
        context.config().writeString("frame-import.properties", "ROWS", "999");
        context.config().writeString("frame-import.properties", "COLUMNS", "not-a-number");
        context.config().writeString("frame-import.properties", "FLIP_VERTICAL", "false");

        final FramePreferences prefs = new FramePreferences(context);
        final JSpinner rows = new JSpinner(new SpinnerNumberModel(3, 1, 16, 1));
        final JSpinner columns = new JSpinner(new SpinnerNumberModel(4, 1, 16, 1));
        final JCheckBox flip = new JCheckBox("flip", true);

        prefs.bind(FramePreferences.Key.ROWS, rows);
        prefs.bind(FramePreferences.Key.COLUMNS, columns);
        prefs.bind(FramePreferences.Key.FLIP_VERTICAL, flip);

        assertEquals(3, rows.getValue());
        assertEquals(4, columns.getValue());
        assertFalse(flip.isSelected());
    }
}
