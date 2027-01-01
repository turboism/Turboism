package dev.turboism.plugin.physicsgifrecorder.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.physicsgifrecorder.TestLocalization;
import java.nio.file.Path;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * The export scale/pixel/lock model is plugin-owned policy, so it is pinned here rather than in a
 * runtime adapter test.
 */
class GifExportSettingsDialogTest {

    @Test
    void percentageAndLockedPixelsStayProportionalAndUnlockAllowsIndependentDimensions() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final JPanel controls = dialog.createSettingsPanel();
            final JSpinner percent = spinner(controls, "Scale (%)");
            final JSpinner width = spinner(controls, "Width (px)");
            final JSpinner height = spinner(controls, "Height (px)");
            final JSpinner limit = spinner(controls, "Target size (MB)");
            final JCheckBox lock = checkBox(controls, TestLocalization.ENGLISH.raw("gif.lock"));
            final JCheckBox optimize = checkBox(controls, TestLocalization.ENGLISH.raw("gif.optimize"));
            assertTrue(lock.isSelected());
            assertTrue(optimize.isSelected());
            assertEquals(20.0, limit.getValue());
            percent.setValue(50.0);
            assertEquals(400, width.getValue());
            assertEquals(300, height.getValue());
            width.setValue(640);
            assertEquals(480, height.getValue());
            assertEquals(80.0, percent.getValue());
            height.setValue(150);
            assertEquals(200, width.getValue());
            lock.doClick();
            width.setValue(360);
            assertEquals(150, height.getValue());
            assertFalse(percent.isEnabled());
            try {
                dialog.commitSettingsEdits();
            } catch (java.text.ParseException failure) {
                throw new AssertionError(failure);
            }
            assertEquals(360, width.getValue(), "confirming export must retain unlocked pixel dimensions");
            assertEquals(150, height.getValue());
            optimize.doClick();
            assertFalse(limit.isEnabled());
        });
    }

    /**
     * The native rejection: the operator unchecked Optimize, cleared the Gifsicle path and pressed
     * OK, and the dialog still refused the export. An unoptimized export never spawns Gifsicle, so
     * it must accept any path; an optimized export must still refuse a blank one.
     */
    @Test
    void unoptimizedExportAcceptsABlankExecutableWhileOptimizedExportStillRequiresOne() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final JPanel controls = dialog.createSettingsPanel();
            final JCheckBox optimize = checkBox(controls, TestLocalization.ENGLISH.raw("gif.optimize"));
            final JTextField executable = field(controls, TestLocalization.ENGLISH.raw("gif.executable"));

            optimize.doClick();
            assertFalse(optimize.isSelected(), "the operator turned optimization off");
            executable.setText("   ");
            try {
                dialog.validateForExport();
            } catch (java.text.ParseException failure) {
                throw new AssertionError(failure);
            }
            final var unoptimized = dialog.exportSettings(Path.of("recording.gif"));
            assertEquals(Long.MAX_VALUE, unoptimized.maxBytes(), "an unoptimized export has no size ceiling");
            assertEquals("", unoptimized.executable(), "a cleared path is carried as empty and never spawned");

            optimize.doClick();
            assertTrue(optimize.isSelected(), "optimization is back on");
            assertThrows(
                    IllegalArgumentException.class,
                    dialog::validateForExport,
                    "an optimized export still needs an executable to spawn");
            executable.setText("D:/tools/gifsicle.exe");
            try {
                dialog.validateForExport();
            } catch (java.text.ParseException failure) {
                throw new AssertionError(failure);
            }
            assertEquals(
                    20_000_000L, dialog.exportSettings(Path.of("recording.gif")).maxBytes());
        });
    }

    /**
     * The native chooser failed before it displayed: {@code UIDefaults.getUI} resolves the installed
     * FileChooserUI through the chooser class loader, and a plugin-defined subclass carries the
     * isolated plugin loader, which cannot see the host look-and-feel class. The save chooser must
     * therefore stay the bootstrap {@link JFileChooser} class, whose null loader makes the lookup use
     * the host system loader.
     */
    @Test
    void saveChooserStaysTheStandardBootstrapClassSoTheHostLookAndFeelResolves() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JFileChooser chooser = GifExportSettingsDialog.createChooser();
            assertSame(
                    JFileChooser.class, chooser.getClass(), "a plugin subclass would select the plugin class loader");
            assertNull(chooser.getClass().getClassLoader(), "the bootstrap loader keeps the host UI lookup working");
            assertNotNull(chooser.getUI(), "the installed look and feel must provide a chooser UI");
        });
    }

    /**
     * The format selector showed its resource key instead of a format name: the enum rendered the
     * localization key, and a missing key reached the combo verbatim. A file-format acronym needs no
     * translation, so the selector must show exactly the format names.
     */
    @Test
    void formatSelectorShowsTheFormatNamesRatherThanLocalizationKeys() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final JPanel controls = dialog.createSettingsPanel();
            final javax.swing.JComboBox<?> format = combo(controls);
            final java.util.List<String> labels = new java.util.ArrayList<>();
            for (int index = 0; index < format.getItemCount(); index++) {
                labels.add(String.valueOf(format.getItemAt(index)));
            }
            assertEquals(java.util.List.of("GIF", "APNG", "PNG Sequence"), labels);
            assertSame(GifExportSettingsDialog.Format.GIF, dialog.selectedFormat());
        });
    }

    @Test
    void backgroundControlsAndChooserModeAdaptToSelectedFormat() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final JPanel controls = dialog.createSettingsPanel();
            @SuppressWarnings("unchecked")
            final javax.swing.JComboBox<GifExportSettingsDialog.Format> format =
                    (javax.swing.JComboBox<GifExportSettingsDialog.Format>) combo(controls);
            final JCheckBox transparent =
                    checkBox(controls, TestLocalization.ENGLISH.raw("gif.transparent-background"));
            final javax.swing.JButton bgButton = button(controls, TestLocalization.ENGLISH.raw("gif.background-color"));

            // Default GIF forces opaque background flattening.
            assertFalse(transparent.isEnabled(), "GIF must disable transparent background option");
            assertFalse(transparent.isSelected(), "GIF must uncheck transparent background");
            assertTrue(bgButton.isEnabled(), "GIF must enable background color selection");
            final var gifSettings = dialog.exportSettings(Path.of("out.gif"));
            assertFalse(gifSettings.transparentBackground());
            assertEquals(java.awt.Color.WHITE, gifSettings.backgroundColor());

            // Switching to PNG_SEQUENCE enables transparent background by default and disables color button.
            format.setSelectedItem(GifExportSettingsDialog.Format.PNG_SEQUENCE);
            assertTrue(transparent.isEnabled());
            assertTrue(transparent.isSelected());
            assertFalse(bgButton.isEnabled());
            assertTrue(dialog.exportSettings(Path.of("out-dir")).transparentBackground());

            // Unchecking transparent background enables solid matte color selection for PNG_SEQUENCE/APNG.
            transparent.doClick();
            assertFalse(transparent.isSelected());
            assertTrue(bgButton.isEnabled());
            dialog.setBackgroundColor(new java.awt.Color(0x12, 0x34, 0x56));
            final var seqSolidSettings = dialog.exportSettings(Path.of("out-dir"));
            assertFalse(seqSolidSettings.transparentBackground());
            assertEquals(new java.awt.Color(0x12, 0x34, 0x56), seqSolidSettings.backgroundColor());

            // Chooser switches to DIRECTORIES_ONLY for PNG_SEQUENCE and FILES_ONLY for APNG/GIF.
            final JFileChooser dirChooser = GifExportSettingsDialog.createChooser();
            dialog.configureChooser(dirChooser, GifExportSettingsDialog.Format.PNG_SEQUENCE);
            assertEquals(JFileChooser.DIRECTORIES_ONLY, dirChooser.getFileSelectionMode());

            final JFileChooser fileChooser = GifExportSettingsDialog.createChooser();
            dialog.configureChooser(fileChooser, GifExportSettingsDialog.Format.APNG);
            assertEquals(JFileChooser.FILES_ONLY, fileChooser.getFileSelectionMode());
        });
    }

    private static javax.swing.JButton button(final JPanel panel, final String label) {
        for (var component : panel.getComponents()) {
            if (component instanceof JLabel caption && caption.getText().equals(label))
                return (javax.swing.JButton) caption.getLabelFor();
        }
        throw new AssertionError("Missing button " + label);
    }

    private static javax.swing.JComboBox<?> combo(final JPanel panel) {
        for (var component : panel.getComponents()) {
            if (component instanceof javax.swing.JComboBox<?> choice) return choice;
        }
        throw new AssertionError("Missing format selector");
    }

    private static JCheckBox checkBox(final JPanel panel, final String text) {
        for (var component : panel.getComponents()) {
            if (component instanceof JCheckBox box && box.getText().equals(text)) return box;
        }
        throw new AssertionError("Missing checkbox " + text);
    }

    /**
     * The native dialog left its prompt behind: a plugins-owned modal message stayed over the Editor
     * after the plugin closed. A closing export flow must dismiss a pending prompt and release the
     * event thread, because the recorder only polls its cancellation flag from a waiting thread.
     */
    @Test
    void closingTheExportFlowDismissesAPendingPrompt() throws Exception {
        final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
        final var answer = new java.util.concurrent.atomic.AtomicInteger(Integer.MIN_VALUE);
        SwingUtilities.invokeLater(() -> answer.set(dialog.showPrompt(
                null, "message", javax.swing.JOptionPane.ERROR_MESSAGE, javax.swing.JOptionPane.DEFAULT_OPTION)));
        final javax.swing.JDialog prompt = awaitPromptWindow(dialog);

        dialog.close();

        awaitCondition(() -> !prompt.isDisplayable(), "the pending prompt is dismissed");
        awaitCondition(() -> answer.get() != Integer.MIN_VALUE, "the blocked prompt returns");
        assertEquals(javax.swing.JOptionPane.CLOSED_OPTION, answer.get(), "a dismissed prompt reports no choice");
    }

    @Test
    void cancellingSaveChooserReturnsToSettingsDialogAndPreservesModifiedControls() throws Exception {
        final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
        final var result = new java.util.concurrent.atomic.AtomicReference<GifExportSettingsDialog.Settings>();
        final var finished = new java.util.concurrent.atomic.AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            try {
                result.set(dialog.show(null));
            } finally {
                finished.set(true);
            }
        });

        final javax.swing.JDialog firstSettings = awaitWindow(dialog::activeSettingsDialog, "settings dialog");
        SwingUtilities.invokeAndWait(() -> {
            @SuppressWarnings("unchecked")
            final javax.swing.JComboBox<GifExportSettingsDialog.Format> format =
                    (javax.swing.JComboBox<GifExportSettingsDialog.Format>)
                            findFirst(firstSettings, javax.swing.JComboBox.class);
            format.setSelectedItem(GifExportSettingsDialog.Format.APNG);
            final JSpinner percent = findSpinner(firstSettings, "Scale (%)");
            percent.setValue(50.0);
            clickOptionPaneValue(firstSettings, javax.swing.JOptionPane.OK_OPTION);
        });

        final javax.swing.JDialog chooserShell = awaitWindow(dialog::activeChooserWindow, "save chooser");
        SwingUtilities.invokeAndWait(() -> {
            final JFileChooser chooser = (JFileChooser) chooserShell.getContentPane();
            chooser.cancelSelection();
        });

        final javax.swing.JDialog returnedSettings = awaitWindow(
                () -> {
                    final javax.swing.JDialog current = dialog.activeSettingsDialog();
                    return current != null && current != firstSettings ? current : null;
                },
                "returned settings dialog");
        assertFalse(finished.get(), "cancelling the chooser must not exit show()");
        SwingUtilities.invokeAndWait(() -> {
            assertSame(
                    GifExportSettingsDialog.Format.APNG,
                    dialog.selectedFormat(),
                    "selected format must be preserved after cancelling chooser");
            assertEquals(
                    400,
                    findSpinner(returnedSettings, "Width (px)").getValue(),
                    "modified dimensions must be preserved after cancelling chooser");
        });

        dialog.close();
        awaitCondition(finished::get, "external close exits show()");
        assertNull(result.get());
    }

    @Test
    void cancellingSettingsDialogRequiresConfirmationAndDecliningStaysInDialog() throws Exception {
        final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
        final var result = new java.util.concurrent.atomic.AtomicReference<GifExportSettingsDialog.Settings>();
        final var finished = new java.util.concurrent.atomic.AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            try {
                result.set(dialog.show(null));
            } finally {
                finished.set(true);
            }
        });

        final javax.swing.JDialog firstSettings = awaitWindow(dialog::activeSettingsDialog, "initial settings dialog");
        SwingUtilities.invokeAndWait(() -> clickOptionPaneValue(firstSettings, javax.swing.JOptionPane.CANCEL_OPTION));

        final javax.swing.JDialog firstConfirm = awaitWindow(dialog::activePromptWindow, "discard confirmation prompt");
        SwingUtilities.invokeAndWait(() -> {
            final javax.swing.JOptionPane pane =
                    (javax.swing.JOptionPane) findFirst(firstConfirm, javax.swing.JOptionPane.class);
            assertEquals(TestLocalization.ENGLISH.raw("gif.discard-confirm"), pane.getMessage());
            pane.setValue(javax.swing.JOptionPane.NO_OPTION);
        });

        final javax.swing.JDialog stayedSettings = awaitWindow(
                () -> {
                    final javax.swing.JDialog current = dialog.activeSettingsDialog();
                    return current != null && current != firstSettings ? current : null;
                },
                "settings dialog after declining discard");
        assertFalse(finished.get(), "declining discard must keep the settings dialog open");

        SwingUtilities.invokeAndWait(() -> clickOptionPaneValue(stayedSettings, javax.swing.JOptionPane.CANCEL_OPTION));
        final javax.swing.JDialog secondConfirm = awaitWindow(
                () -> {
                    final javax.swing.JDialog current = dialog.activePromptWindow();
                    return current != null && current != firstConfirm ? current : null;
                },
                "second discard confirmation prompt");
        SwingUtilities.invokeAndWait(() -> clickOptionPaneValue(secondConfirm, javax.swing.JOptionPane.YES_OPTION));

        awaitCondition(finished::get, "confirming discard must finish show()");
        assertNull(result.get(), "confirmed discard must return null");
    }

    @Test
    void externalCloseExitsSettingsDialogWithoutDiscardConfirmation() throws Exception {
        final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
        final var finished = new java.util.concurrent.atomic.AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            try {
                dialog.show(null);
            } finally {
                finished.set(true);
            }
        });

        awaitWindow(dialog::activeSettingsDialog, "settings dialog");
        dialog.close();

        awaitCondition(finished::get, "external close must exit immediately without confirmation");
        assertNull(dialog.activePromptWindow(), "external close must never open a discard confirmation prompt");
    }

    @Test
    void blankExecutableValidationPromptShowsSpecificExecutableHint() throws Exception {
        final var dialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
        final var finished = new java.util.concurrent.atomic.AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            try {
                dialog.show(null);
            } finally {
                finished.set(true);
            }
        });

        final javax.swing.JDialog settingsDialog = awaitWindow(dialog::activeSettingsDialog, "settings dialog");
        SwingUtilities.invokeAndWait(() -> {
            final JTextField executable = findField(settingsDialog, TestLocalization.ENGLISH.raw("gif.executable"));
            executable.setText("   ");
            clickOptionPaneValue(settingsDialog, javax.swing.JOptionPane.OK_OPTION);
        });

        final javax.swing.JDialog errorPrompt = awaitWindow(dialog::activePromptWindow, "validation error prompt");
        final var promptMessage = new java.util.concurrent.atomic.AtomicReference<Object>();
        SwingUtilities.invokeAndWait(() -> {
            final javax.swing.JOptionPane pane =
                    (javax.swing.JOptionPane) findFirst(errorPrompt, javax.swing.JOptionPane.class);
            promptMessage.set(pane.getMessage());
            pane.setValue(javax.swing.JOptionPane.OK_OPTION);
        });
        assertEquals(
                TestLocalization.ENGLISH.raw("gif.executable-hint"),
                promptMessage.get(),
                "validation error must display the specific executable hint rather than generic invalid text");

        dialog.close();
        awaitCondition(finished::get, "external close exits show()");
    }

    @Test
    void longPreviousFailureWrapsInFixedWidthReadOnlyAreaWithoutWideningDialog() throws Exception {
        final String longFailure = TestLocalization.ENGLISH.format(
                "gif.gifsicle.missing", "/usr/local/custom/very/deep/directory/path/to/gifsicle");
        assertTrue(longFailure.length() > 100, "test fixture must exceed 100 characters");

        SwingUtilities.invokeAndWait(() -> {
            final var plainDialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final var plainPane = new javax.swing.JOptionPane(
                    plainDialog.createDialogContent(null),
                    javax.swing.JOptionPane.PLAIN_MESSAGE,
                    javax.swing.JOptionPane.OK_CANCEL_OPTION);
            final javax.swing.JDialog plainWindow = plainPane.createDialog(null, "Plain");

            final var failureDialog = new GifExportSettingsDialog(TestLocalization.ENGLISH, null, 800, 600);
            final JPanel failureContent = failureDialog.createDialogContent(longFailure);
            final var failurePane = new javax.swing.JOptionPane(
                    failureContent, javax.swing.JOptionPane.PLAIN_MESSAGE, javax.swing.JOptionPane.OK_CANCEL_OPTION);
            final javax.swing.JDialog failureWindow = failurePane.createDialog(null, "Failure");
            try {
                final javax.swing.JTextArea area =
                        (javax.swing.JTextArea) findFirst(failureContent, javax.swing.JTextArea.class);
                assertNotNull(area, "previousFailure must render inside a JTextArea");
                assertTrue(area.getLineWrap(), "failure area must wrap lines");
                assertTrue(area.getWrapStyleWord(), "failure area must wrap at word boundaries");
                assertFalse(area.isEditable(), "failure area must be read-only");
                assertEquals(longFailure, area.getText());
                assertTrue(
                        failureWindow.getWidth() <= plainWindow.getWidth() + 80,
                        "long failure message must not horizontally stretch the dialog: failureWidth="
                                + failureWindow.getWidth()
                                + ", plainWidth="
                                + plainWindow.getWidth());
                assertTrue(
                        failureWindow.getHeight() > plainWindow.getHeight(),
                        "wrapped multi-line failure banner must expand vertically rather than clipping");
            } finally {
                plainWindow.dispose();
                failureWindow.dispose();
            }
        });
    }

    private static javax.swing.JDialog awaitPromptWindow(final GifExportSettingsDialog dialog)
            throws InterruptedException {
        return awaitWindow(dialog::activePromptWindow, "the prompt never showed");
    }

    private static javax.swing.JDialog awaitWindow(
            final java.util.function.Supplier<javax.swing.JDialog> supplier, final String description)
            throws InterruptedException {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            final javax.swing.JDialog window = supplier.get();
            if (window != null && window.isShowing()) return window;
            Thread.sleep(10);
        }
        throw new AssertionError(description + " never showed");
    }

    private static void clickOptionPaneValue(final javax.swing.JDialog dialog, final int optionValue) {
        final javax.swing.JOptionPane pane = (javax.swing.JOptionPane) findFirst(dialog, javax.swing.JOptionPane.class);
        assertNotNull(pane, "expected JOptionPane inside dialog");
        pane.setValue(optionValue);
    }

    private static <T extends java.awt.Component> T findFirst(final java.awt.Container root, final Class<T> type) {
        for (java.awt.Component child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof java.awt.Container nested) {
                final T found = findFirst(nested, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JSpinner findSpinner(final java.awt.Container root, final String label) {
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof JLabel caption && caption.getText().equals(label)) {
                return (JSpinner) caption.getLabelFor();
            }
            if (child instanceof java.awt.Container nested) {
                final JSpinner found = findSpinner(nested, label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JTextField findField(final java.awt.Container root, final String label) {
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof JLabel caption && caption.getText().equals(label)) {
                return (JTextField) caption.getLabelFor();
            }
            if (child instanceof java.awt.Container nested) {
                final JTextField found = findField(nested, label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void awaitCondition(final java.util.function.BooleanSupplier condition, final String message)
            throws InterruptedException {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError(message);
    }

    private static JTextField field(final JPanel panel, final String label) {
        for (var component : panel.getComponents()) {
            if (component instanceof JLabel caption && caption.getText().equals(label))
                return (JTextField) caption.getLabelFor();
        }
        throw new AssertionError("Missing field " + label);
    }

    private static JSpinner spinner(final JPanel panel, final String label) {
        for (var component : panel.getComponents()) {
            if (component instanceof JLabel field && field.getText().equals(label))
                return (JSpinner) field.getLabelFor();
        }
        throw new AssertionError("Missing field " + label);
    }
}
