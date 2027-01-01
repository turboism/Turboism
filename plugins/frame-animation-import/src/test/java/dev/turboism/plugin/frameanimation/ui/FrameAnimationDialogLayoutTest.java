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
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JSpinner;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;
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
                "dialog.preview.loading",
                "dialog.status.loadingSpriteSheet",
                "dialog.validation.paramNameRequired",
                "dialog.validation.paramIdRequired",
                "dialog.validation.partNameRequired",
                "dialog.validation.drawOrderRange",
                "status.loadSpriteSheetFailed",
                "status.invalidImage",
                "status.transactionAborted");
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

    @Test
    void dialogConfiguresDisposeOnCloseDefaultButtonAndEscapeCancelsActiveLoader(@TempDir final Path tempDir)
            throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final File sheet = tempDir.resolve("slow.png").toFile();
        final CountDownLatch readerStarted = new CountDownLatch(1);
        final CountDownLatch releaseReader = new CountDownLatch(1);
        final AtomicReference<FrameAnimationDialog> dialogRef = new AtomicReference<>();
        final AtomicReference<SwingWorker<BufferedImage, Void>> loaderRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = new FrameAnimationDialog(null, FAKE_LOC);
                dialogRef.set(dialog);
                assertEquals(WindowConstants.DISPOSE_ON_CLOSE, dialog.getDefaultCloseOperation());
                assertSame(dialog.importButtonForTest(), dialog.getRootPane().getDefaultButton());

                dialog.setSpriteSheetReaderForTest(file -> {
                    readerStarted.countDown();
                    try {
                        releaseReader.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
                });
                dialog.loadSpriteSheet(sheet);
                loaderRef.set(dialog.activeSheetLoaderForTest());
                assertNotNull(loaderRef.get());
                assertFalse(dialog.importButtonForTest().isEnabled());
            });

            assertTrue(readerStarted.await(5, TimeUnit.SECONDS), "sprite sheet reader should start");

            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                final Object actionKey = dialog.getRootPane()
                        .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertNotNull(actionKey, "Escape key must be bound on root pane");
                final Action escapeAction = dialog.getRootPane().getActionMap().get(actionKey);
                assertNotNull(escapeAction, "Escape action must exist in root pane action map");
                escapeAction.actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, ""));
                assertTrue(loaderRef.get().isCancelled(), "Escape dispose must cancel activeSheetLoader");
                assertFalse(dialog.isDisplayable());
            });
        } finally {
            releaseReader.countDown();
            final var dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void dialogFormValidationDisablesImportAndBlocksPreparation(@TempDir final Path tempDir) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Path pngPath = tempDir.resolve("sheet.png");
        assertTrue(ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", pngPath.toFile()));

        final AtomicReference<FrameAnimationDialog> dialogRef = new AtomicReference<>();
        final AtomicInteger importCalls = new AtomicInteger();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = new FrameAnimationDialog(null, FAKE_LOC);
                dialogRef.set(dialog);
                dialog.setModal(false);
                dialog.showDialog((plan, progress) -> {
                    importCalls.incrementAndGet();
                    return ImportOutcome.success();
                });

                // Initially disabled because no sprite sheet is loaded yet.
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("status.noFrames"),
                        dialog.statusLabelForTest().getText());
                dialog.loadSpriteSheet(pngPath.toFile());
            });

            waitForActiveLoader(dialogRef.get());

            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                assertTrue(dialog.importButtonForTest().isEnabled());
                assertEquals("", dialog.statusLabelForTest().getText());

                // Clear Parameter Name -> immediately disabled & blocks preparation.
                dialog.paramNameFieldForTest().setText("   ");
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("dialog.validation.paramNameRequired"),
                        dialog.statusLabelForTest().getText());
                dialog.onImportConfirmed();
                assertEquals(0, importCalls.get());
                assertTrue(dialog.isVisible());

                // Restore Parameter Name, clear Parameter ID -> immediately disabled.
                dialog.paramNameFieldForTest().setText("Anim");
                dialog.paramIdFieldForTest().setText("");
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("dialog.validation.paramIdRequired"),
                        dialog.statusLabelForTest().getText());
                dialog.onImportConfirmed();
                assertEquals(0, importCalls.get());

                // Restore Parameter ID, clear Part Name -> immediately disabled.
                dialog.paramIdFieldForTest().setText("PARAM_ANIM");
                dialog.partNameFieldForTest().setText("");
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("dialog.validation.partNameRequired"),
                        dialog.statusLabelForTest().getText());
                dialog.onImportConfirmed();
                assertEquals(0, importCalls.get());

                // Restore Part Name, set out-of-range draw order -> immediately disabled.
                dialog.partNameFieldForTest().setText("Part_Anim");
                assertTrue(dialog.importButtonForTest().isEnabled());
                final JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor)
                        dialog.drawOrderSpinnerForTest().getEditor();
                editor.getTextField().setText("1500");
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("dialog.validation.drawOrderRange"),
                        dialog.statusLabelForTest().getText());
                editor.getTextField().setText("500");
                assertTrue(dialog.importButtonForTest().isEnabled());

                // Switch to Image Sequence tab -> disabled until files are added.
                dialog.tabbedPaneForTest().setSelectedIndex(1);
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("status.noFrames"),
                        dialog.statusLabelForTest().getText());

                dialog.imageListPanelForTest().addFiles(List.of(pngPath.toFile()));
                assertTrue(dialog.importButtonForTest().isEnabled());
                assertEquals("", dialog.statusLabelForTest().getText());
            });
        } finally {
            final var dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void dialogShowsLoadingFeedbackWhileDecodingAndRecoversOnError(@TempDir final Path tempDir) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final File firstFile = tempDir.resolve("first.png").toFile();
        final File secondFile = tempDir.resolve("second.png").toFile();
        final File brokenFile = tempDir.resolve("broken.png").toFile();
        final BufferedImage firstImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage secondImg = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);

        final CountDownLatch secondStarted = new CountDownLatch(1);
        final CountDownLatch releaseSecond = new CountDownLatch(1);
        final AtomicReference<FrameAnimationDialog> dialogRef = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = new FrameAnimationDialog(null, FAKE_LOC);
                dialogRef.set(dialog);
                dialog.setSpriteSheetReaderForTest(file -> {
                    if (file.equals(firstFile)) {
                        return firstImg;
                    }
                    if (file.equals(secondFile)) {
                        secondStarted.countDown();
                        try {
                            releaseSecond.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        return secondImg;
                    }
                    throw new IOException("corrupt header");
                });
                dialog.loadSpriteSheet(firstFile);
            });

            waitForActiveLoader(dialogRef.get());

            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                assertTrue(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        firstFile.getAbsolutePath(),
                        dialog.sheetPathFieldForTest().getText());
                assertSame(firstImg, dialog.currentSpriteSheetForTest());

                // Trigger second decode that blocks until we release the latch.
                dialog.loadSpriteSheet(secondFile);
                assertFalse(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.text("dialog.status.loadingSpriteSheet"),
                        dialog.sheetPathFieldForTest().getText());
                assertTrue(dialog.previewPanelForTest().isLoadingForTest());
                assertEquals(
                        FAKE_LOC.text("dialog.status.loadingSpriteSheet"),
                        dialog.statusLabelForTest().getText());
            });

            assertTrue(secondStarted.await(5, TimeUnit.SECONDS), "second decode should start");
            releaseSecond.countDown();
            waitForActiveLoader(dialogRef.get());

            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                assertTrue(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        secondFile.getAbsolutePath(),
                        dialog.sheetPathFieldForTest().getText());
                assertFalse(dialog.previewPanelForTest().isLoadingForTest());
                assertSame(secondImg, dialog.currentSpriteSheetForTest());
                assertEquals("", dialog.statusLabelForTest().getText());

                // Trigger broken decode -> keeps secondImg and restores secondFile path with inline error.
                dialog.loadSpriteSheet(brokenFile);
            });

            waitForActiveLoader(dialogRef.get());

            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                assertFalse(dialog.previewPanelForTest().isLoadingForTest());
                assertSame(secondImg, dialog.currentSpriteSheetForTest());
                assertEquals(
                        secondFile.getAbsolutePath(),
                        dialog.sheetPathFieldForTest().getText());
                assertTrue(dialog.importButtonForTest().isEnabled());
                assertEquals(
                        FAKE_LOC.format("status.loadSpriteSheetFailed", "corrupt header"),
                        dialog.statusLabelForTest().getText());
            });
        } finally {
            releaseSecond.countDown();
            final var dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void dialogStaysOpenAndPreservesAssetsOnImportFailureAndDisposesOnSuccess(@TempDir final Path tempDir)
            throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Path sheetPath = tempDir.resolve("sheet.png");
        final Path seqPath = tempDir.resolve("seq_1.png");
        assertTrue(ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", sheetPath.toFile()));
        assertTrue(ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", seqPath.toFile()));

        final AtomicReference<FrameAnimationDialog> dialogRef = new AtomicReference<>();
        final AtomicReference<ImportOutcome> nextOutcome =
                new AtomicReference<>(ImportOutcome.failure("Failed to import frame animation: model.locked"));
        final AtomicBoolean throwOnImport = new AtomicBoolean(false);

        try {
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = new FrameAnimationDialog(null, FAKE_LOC);
                dialogRef.set(dialog);
                dialog.setModal(false);
                dialog.imageListPanelForTest().addFiles(List.of(seqPath.toFile()));
                dialog.showDialog((plan, progress) -> {
                    if (throwOnImport.get()) {
                        throw new IllegalStateException("host crashed");
                    }
                    return nextOutcome.get();
                });
                dialog.loadSpriteSheet(sheetPath.toFile());
            });

            waitForActiveLoader(dialogRef.get());

            // 1. Transaction failure outcome -> keeps dialog open, preserves assets, shows inline failure.
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                assertTrue(dialog.importButtonForTest().isEnabled());
                dialog.onImportConfirmed();
                assertTrue(dialog.isVisible(), "dialog must stay visible after ImportOutcome.Failure");
                assertTrue(dialog.isDisplayable(), "dialog must not be disposed after ImportOutcome.Failure");
                assertNotNull(dialog.currentSpriteSheetForTest(), "sprite sheet selection must be preserved");
                assertEquals(
                        List.of(seqPath.toFile()),
                        dialog.imageListPanelForTest().getFiles(),
                        "image sequence selection must be preserved");
                assertEquals(
                        "Failed to import frame animation: model.locked",
                        dialog.statusLabelForTest().getText());
            });

            // 2. Runtime exception from importer -> keeps dialog open, preserves assets, shows inline failure.
            throwOnImport.set(true);
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                dialog.onImportConfirmed();
                assertTrue(dialog.isVisible(), "dialog must stay visible after importer exception");
                assertTrue(dialog.isDisplayable(), "dialog must not be disposed after importer exception");
                assertNotNull(dialog.currentSpriteSheetForTest());
                assertEquals(
                        List.of(seqPath.toFile()),
                        dialog.imageListPanelForTest().getFiles());
                assertEquals(
                        FAKE_LOC.format("status.failed", "host crashed"),
                        dialog.statusLabelForTest().getText());
            });

            // 3. Success outcome -> disposes dialog cleanly.
            throwOnImport.set(false);
            nextOutcome.set(ImportOutcome.success());
            SwingUtilities.invokeAndWait(() -> {
                final var dialog = dialogRef.get();
                dialog.onImportConfirmed();
                assertFalse(dialog.isVisible(), "dialog must close after ImportOutcome.Success");
                assertFalse(dialog.isDisplayable(), "dialog must be disposed after ImportOutcome.Success");
            });
        } finally {
            final var dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    private static void waitForActiveLoader(final FrameAnimationDialog dialog) throws Exception {
        final CountDownLatch completedOnEdt = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            final SwingWorker<BufferedImage, Void> worker = dialog.activeSheetLoaderForTest();
            if (worker == null) {
                completedOnEdt.countDown();
                return;
            }
            worker.addPropertyChangeListener(event -> {
                if ("state".equals(event.getPropertyName()) && event.getNewValue() == SwingWorker.StateValue.DONE) {
                    SwingUtilities.invokeLater(completedOnEdt::countDown);
                }
            });
            if (worker.getState() == SwingWorker.StateValue.DONE && dialog.activeSheetLoaderForTest() == null) {
                completedOnEdt.countDown();
            }
        });
        assertTrue(completedOnEdt.await(5, TimeUnit.SECONDS), "sprite sheet loader should finish on EDT");
    }

    private static Stream<Component> descendants(Container root) {
        return Arrays.stream(root.getComponents())
                .flatMap(component -> component instanceof Container child
                        ? Stream.concat(Stream.of(component), descendants(child))
                        : Stream.of(component));
    }
}
