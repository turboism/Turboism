package dev.turboism.plugin.frameanimation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.frameanimation.domain.DisplayStrategy;
import dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig;
import dev.turboism.plugin.frameanimation.ui.FramePreferences.Key;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.stream.Stream;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class FrameAnimationDialogLayoutTest {

    private static final PluginLocalization FAKE_LOC = new PluginLocalization() {
        private final ResourceBundle bundle = ResourceBundle.getBundle("META-INF.turboism.i18n.messages", Locale.ROOT);

        @Override
        public Locale locale() {
            return Locale.ROOT;
        }

        @Override
        public String text(final String key) {
            return bundle.containsKey(key) ? bundle.getString(key) : key;
        }

        @Override
        public String format(final String key, final Object... arguments) {
            return java.text.MessageFormat.format(text(key), arguments);
        }

        @Override
        public boolean contains(final String key) {
            return bundle.containsKey(key);
        }
    };

    @Test
    void restoresChangesAcrossPluginStartsAndIgnoresInvalidGridSize() throws Exception {
        final var registry = new InMemoryConfigRegistry();
        final var context = FakePluginContext.builder().config(registry).build();
        final var first = new FramePreferences(context);
        SwingUtilities.invokeAndWait(() -> {
            final var transition = new JComboBox<>(DisplayStrategy.values());
            final var flip = new JCheckBox();
            first.bind(Key.TRANSITION, transition);
            first.bind(Key.FLIP_VERTICAL, flip);
            transition.setSelectedItem(DisplayStrategy.CROSSFADE);
            flip.setSelected(true);
        });
        final String path = registry.scopedStrings.keySet().iterator().next();
        registry.setString(path, Key.ROWS.name(), "999");
        final var restored = new FramePreferences(
                FakePluginContext.builder().config(registry).build());
        SwingUtilities.invokeAndWait(() -> {
            final var transition = new JComboBox<>(DisplayStrategy.values());
            final var flip = new JCheckBox();
            final var rows = new JSpinner(new SpinnerNumberModel(2, 1, 64, 1));
            restored.bind(Key.TRANSITION, transition);
            restored.bind(Key.FLIP_VERTICAL, flip);
            restored.bind(Key.ROWS, rows);
            assertEquals(DisplayStrategy.CROSSFADE, transition.getSelectedItem());
            assertTrue(flip.isSelected());
            assertEquals(2, rows.getValue());
        });
    }

    @Test
    void previewPanelRendersWithoutException() {
        final SpriteSheetPreviewPanel panel = new SpriteSheetPreviewPanel(FAKE_LOC);
        final BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        panel.update(img, SpriteSheetConfig.of(2, 2));
        panel.setSize(300, 200);

        final BufferedImage renderTarget = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
        panel.paint(renderTarget.createGraphics());
        assertNotNull(panel);
    }

    @Test
    void dialogGroupsTogglesAndExplainsScanAndTransitionChoices() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new FrameAnimationDialog(null, FAKE_LOC);
            try {
                final var controls = descendants(dialog.getContentPane()).toList();
                final var boxes = controls.stream()
                        .filter(JCheckBox.class::isInstance)
                        .map(JCheckBox.class::cast)
                        .toList();
                assertEquals(2, boxes.size());
                assertEquals(boxes.get(0).getY(), boxes.get(1).getY());
                assertTrue(boxes.stream()
                        .allMatch(box ->
                                box.getToolTipText() != null && !box.getText().contains("(")));
                final var hints = controls.stream()
                        .filter(JComboBox.class::isInstance)
                        .map(combo -> ((JComboBox<?>) combo).getToolTipText())
                        .toList();
                assertTrue(hints.contains(FAKE_LOC.text("dialog.grid.scanHint")));
                assertTrue(hints.contains(FAKE_LOC.text("dialog.strategy.transitionHint")));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static Stream<Component> descendants(Container root) {
        return Arrays.stream(root.getComponents())
                .flatMap(component -> component instanceof Container child
                        ? Stream.concat(Stream.of(component), descendants(child))
                        : Stream.of(component));
    }
}
