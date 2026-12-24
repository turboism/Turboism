package dev.turboism.plugin.frameanimation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    @Test
    void spriteSheetAsyncDecodeSucceedsOffEdtAndDeliversOnEdt(@TempDir final Path tempDir) throws Exception {
        final Path pngPath = tempDir.resolve("sheet.png");
        final BufferedImage source = new BufferedImage(16, 12, BufferedImage.TYPE_INT_ARGB);
        assertTrue(ImageIO.write(source, "png", pngPath.toFile()));

        final CompletableFuture<BufferedImage> decodedFuture = new CompletableFuture<>();
        final AtomicBoolean callbackOnEdt = new AtomicBoolean(false);
        final AtomicBoolean errorCalled = new AtomicBoolean(false);

        FrameAnimationDialog.loadSpriteSheetAsync(
                pngPath.toFile(),
                FAKE_LOC,
                img -> {
                    callbackOnEdt.set(SwingUtilities.isEventDispatchThread());
                    decodedFuture.complete(img);
                },
                err -> {
                    errorCalled.set(true);
                    decodedFuture.completeExceptionally(new AssertionError("Unexpected error: " + err));
                });

        final BufferedImage decoded = decodedFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(decoded);
        assertEquals(16, decoded.getWidth());
        assertEquals(12, decoded.getHeight());
        assertTrue(callbackOnEdt.get(), "success callback must run on Swing EDT");
        assertFalse(errorCalled.get());
    }

    @Test
    void spriteSheetAsyncDecodeRejectsCorruptFileWithLocalizedError(@TempDir final Path tempDir) throws Exception {
        final Path corrupt = tempDir.resolve("corrupt.png");
        Files.writeString(corrupt, "not a valid png image", StandardCharsets.UTF_8);

        final CompletableFuture<String> errorFuture = new CompletableFuture<>();
        final AtomicBoolean callbackOnEdt = new AtomicBoolean(false);
        final AtomicBoolean successCalled = new AtomicBoolean(false);

        FrameAnimationDialog.loadSpriteSheetAsync(
                corrupt.toFile(),
                FAKE_LOC,
                img -> {
                    successCalled.set(true);
                    errorFuture.completeExceptionally(new AssertionError("Corrupt file must not succeed"));
                },
                err -> {
                    callbackOnEdt.set(SwingUtilities.isEventDispatchThread());
                    errorFuture.complete(err);
                });

        final String message = errorFuture.get(5, TimeUnit.SECONDS);
        assertFalse(successCalled.get());
        assertTrue(callbackOnEdt.get(), "error callback must run on Swing EDT");
        assertEquals(FAKE_LOC.format("status.loadSpriteSheetFailed", FAKE_LOC.text("status.invalidImage")), message);
    }

    @Test
    void imageSequencePanelShowsEmptyStateAndUpdatesButtonEnablement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final ImageSequenceListPanel panel = new ImageSequenceListPanel(FAKE_LOC);
            assertSame(
                    panel.emptyStateLabelForTest(),
                    panel.scrollPaneForTest().getViewport().getView());
            assertEquals(
                    FAKE_LOC.text("dialog.file.emptyState"),
                    panel.emptyStateLabelForTest().getText());
            assertTrue(panel.addButtonForTest().isEnabled());
            assertFalse(panel.removeButtonForTest().isEnabled());
            assertFalse(panel.moveUpButtonForTest().isEnabled());
            assertFalse(panel.moveDownButtonForTest().isEnabled());
            assertFalse(panel.sortButtonForTest().isEnabled());

            final File first = new File("frame_1.png");
            panel.addFiles(List.of(first));
            assertSame(
                    panel.fileListForTest(),
                    panel.scrollPaneForTest().getViewport().getView());
            assertFalse(panel.removeButtonForTest().isEnabled());
            assertFalse(panel.moveUpButtonForTest().isEnabled());
            assertFalse(panel.moveDownButtonForTest().isEnabled());
            assertFalse(panel.sortButtonForTest().isEnabled());

            final File second = new File("frame_2.png");
            final File third = new File("frame_3.png");
            panel.addFiles(List.of(third, second));
            assertTrue(panel.sortButtonForTest().isEnabled());

            // Select first item: can remove and move down, cannot move up.
            panel.fileListForTest().setSelectedIndex(0);
            assertTrue(panel.removeButtonForTest().isEnabled());
            assertFalse(panel.moveUpButtonForTest().isEnabled());
            assertTrue(panel.moveDownButtonForTest().isEnabled());

            // Select middle item: can remove, move up, and move down.
            panel.fileListForTest().setSelectedIndex(1);
            assertTrue(panel.removeButtonForTest().isEnabled());
            assertTrue(panel.moveUpButtonForTest().isEnabled());
            assertTrue(panel.moveDownButtonForTest().isEnabled());

            // Select last item: can remove and move up, cannot move down.
            panel.fileListForTest().setSelectedIndex(2);
            assertTrue(panel.removeButtonForTest().isEnabled());
            assertTrue(panel.moveUpButtonForTest().isEnabled());
            assertFalse(panel.moveDownButtonForTest().isEnabled());

            // Multi-selection: can remove, cannot move up or down.
            panel.fileListForTest().setSelectedIndices(new int[] {0, 2});
            assertTrue(panel.removeButtonForTest().isEnabled());
            assertFalse(panel.moveUpButtonForTest().isEnabled());
            assertFalse(panel.moveDownButtonForTest().isEnabled());

            // Remove all items: returns to empty state with buttons disabled.
            panel.fileListForTest().setSelectedIndices(new int[] {0, 1, 2});
            panel.removeButtonForTest().doClick();
            assertTrue(panel.getFiles().isEmpty());
            assertSame(
                    panel.emptyStateLabelForTest(),
                    panel.scrollPaneForTest().getViewport().getView());
            assertFalse(panel.removeButtonForTest().isEnabled());
            assertFalse(panel.moveUpButtonForTest().isEnabled());
            assertFalse(panel.moveDownButtonForTest().isEnabled());
            assertFalse(panel.sortButtonForTest().isEnabled());
        });
    }

    @Test
    void allFrameAnimationBundlesIncludeNewDialogKeys() throws Exception {
        final List<String> bundles = List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties");
        final List<String> requiredKeys = List.of(
                "dialog.file.filter.spriteSheet",
                "dialog.file.filter.images",
                "dialog.file.emptyState",
                "status.loadSpriteSheetFailed",
                "status.invalidImage");
        for (String bundleName : bundles) {
            final String path = "META-INF/turboism/i18n/" + bundleName;
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "Missing bundle " + path);
                final Properties props = new Properties();
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String key : requiredKeys) {
                    final String val = props.getProperty(key);
                    assertNotNull(val, bundleName + " missing key " + key);
                    assertFalse(val.isBlank(), bundleName + " has blank value for " + key);
                }
            }
        }
    }

    private static Stream<Component> descendants(Container root) {
        return Arrays.stream(root.getComponents())
                .flatMap(component -> component instanceof Container child
                        ? Stream.concat(Stream.of(component), descendants(child))
                        : Stream.of(component));
    }
}
