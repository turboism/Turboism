package dev.turboism.plugin.physicsgifrecorder.ui;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Post-recording export settings, followed by a remembered GIF destination chooser.
 *
 * <p>Feature-owned policy: the scale/pixel/lock model, the target-size limit, the remembered
 * directory and the Gifsicle path live here because they describe this plugin's export, not a
 * framework capability. Every member that touches Swing is called on the event dispatch thread by
 * {@code GifRecordingController}.</p>
 */
public final class GifExportSettingsDialog {

    private static final String DIRECTORY_KEY = "lastGifExportDirectory";

    /** The Cubism Editor window title the owner lookup matches, as the SDK progress window does. */
    private static final String EDITOR_TITLE_FRAGMENT = "Live2D Cubism Editor";

    /** Fixed text width for wrapped retry failure banners so long messages never widen the dialog. */
    private static final int FAILURE_BANNER_WIDTH = 380;

    private static final Color ERROR_BACKGROUND_COLOR = new Color(0xFD, 0xED, 0xED);
    private static final Color ERROR_BORDER_COLOR = new Color(0xC6, 0x28, 0x28);
    private static final Color ERROR_TEXT_COLOR = new Color(0x8E, 0x1B, 0x1B);

    private final PluginLocalization i18n;
    private final PluginLogger logger;
    private final int originalWidth;
    private final int originalHeight;
    private final JSpinner percent = new JSpinner(new SpinnerNumberModel(100.0, 0.001, 3_276_800.0, 1.0));
    private final JSpinner width;
    private final JSpinner height;
    private final JCheckBox lock;
    private final JCheckBox transparentBackground;
    private final JButton backgroundColorButton;
    private final JCheckBox optimize;
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(20.0, 0.01, 1024.0, 1.0));
    private final JTextField executable = new JTextField(System.getProperty("turboism.gifsicle.path", "gifsicle"), 24);
    private final javax.swing.JComboBox<Format> format = new javax.swing.JComboBox<>(Format.values());
    private Color backgroundColor = Color.WHITE;
    private boolean preferredTransparentBackground = true;
    private boolean updating;
    private volatile javax.swing.JDialog activeDialog;
    private volatile javax.swing.JDialog activePrompt;
    /** The chooser shell this plugin owns while the save chooser is showing. */
    private volatile javax.swing.JDialog activeChooser;

    private volatile boolean closed;

    /**
     * Creates an export settings dialog seeded with the recorded frame dimensions.
     *
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param originalWidth captured frame width in pixels
     * @param originalHeight captured frame height in pixels
     */
    public GifExportSettingsDialog(
            final PluginLocalization i18n,
            final PluginLogger logger,
            final int originalWidth,
            final int originalHeight) {
        this.i18n = i18n;
        this.logger = logger;
        this.originalWidth = originalWidth;
        this.originalHeight = originalHeight;
        width = new JSpinner(new SpinnerNumberModel(originalWidth, 1, 32768, 1));
        height = new JSpinner(new SpinnerNumberModel(originalHeight, 1, 32768, 1));
        lock = new JCheckBox(tr("gif.lock"), true);
        transparentBackground = new JCheckBox(tr("gif.transparent-background"), true);
        backgroundColorButton = new JButton();
        updateBackgroundColorButton();
        optimize = new JCheckBox(tr("gif.optimize"), true);
        percent.addChangeListener(event -> updateFromPercent());
        width.addChangeListener(event -> updateFromPixels(true));
        height.addChangeListener(event -> updateFromPixels(false));
        lock.addActionListener(event -> {
            percent.setEnabled(lock.isSelected());
            updateFromPixels(true);
        });
        transparentBackground.addActionListener(event -> {
            if (transparentBackground.isEnabled()) {
                preferredTransparentBackground = transparentBackground.isSelected();
            }
            refreshFormatControls();
        });
        backgroundColorButton.addActionListener(event -> pickBackgroundColor());
        optimize.addActionListener(event -> refreshFormatControls());
        format.addActionListener(event -> refreshFormatControls());
    }

    /** Updates format-specific controls: GIF enforces solid background flattening and allows Gifsicle. */
    private void refreshFormatControls() {
        final Format chosen = selectedFormat();
        final boolean gif = chosen == Format.GIF;
        if (gif) {
            transparentBackground.setEnabled(false);
            transparentBackground.setSelected(false);
        } else {
            transparentBackground.setEnabled(true);
            transparentBackground.setSelected(preferredTransparentBackground);
        }
        backgroundColorButton.setEnabled(!effectiveTransparentBackground());
        optimize.setEnabled(gif);
        executable.setEnabled(gif && optimize.isSelected());
        limit.setEnabled(gif && optimize.isSelected());
    }

    private boolean effectiveTransparentBackground() {
        return selectedFormat() != Format.GIF && transparentBackground.isSelected();
    }

    void setBackgroundColor(final Color color) {
        if (color == null) return;
        backgroundColor = new Color(color.getRed(), color.getGreen(), color.getBlue());
        updateBackgroundColorButton();
    }

    Color backgroundColor() {
        return backgroundColor;
    }

    private void updateBackgroundColorButton() {
        final String hex = String.format(
                Locale.ROOT,
                "#%02X%02X%02X",
                backgroundColor.getRed(),
                backgroundColor.getGreen(),
                backgroundColor.getBlue());
        backgroundColorButton.setText(hex);
        backgroundColorButton.setIcon(new ColorSwatchIcon(backgroundColor));
    }

    private void pickBackgroundColor() {
        if (closed) return;
        final JColorChooser chooser = new JColorChooser(backgroundColor);
        final Component parent = activeDialog != null ? activeDialog : owner();
        final javax.swing.JDialog colorDialog = JColorChooser.createDialog(
                parent,
                tr("gif.background-color"),
                true,
                chooser,
                event -> setBackgroundColor(chooser.getColor()),
                null);
        activePrompt = colorDialog;
        try {
            colorDialog.setVisible(true);
        } finally {
            activePrompt = null;
            colorDialog.dispose();
        }
    }

    /**
     * Returns the currently selected export format.
     *
     * @return selected export format
     */
    public Format selectedFormat() {
        return format.getSelectedItem() instanceof Format chosen ? chosen : Format.GIF;
    }

    private String tr(final String key) {
        return i18n.text(key);
    }

    private void updateFromPercent() {
        if (updating) return;
        updating = true;
        try {
            final double factor = ((Number) percent.getValue()).doubleValue() / 100;
            width.setValue(clamp(originalWidth * factor));
            height.setValue(clamp(originalHeight * factor));
        } finally {
            updating = false;
        }
    }

    private void updateFromPixels(final boolean widthChanged) {
        if (updating) return;
        updating = true;
        try {
            final int currentWidth = ((Number) width.getValue()).intValue();
            final int currentHeight = ((Number) height.getValue()).intValue();
            final double factor =
                    widthChanged ? (double) currentWidth / originalWidth : (double) currentHeight / originalHeight;
            if (lock.isSelected()) {
                if (widthChanged) height.setValue(clamp(originalHeight * factor));
                else width.setValue(clamp(originalWidth * factor));
            }
            if (lock.isSelected()) percent.setValue(factor * 100);
        } finally {
            updating = false;
        }
    }

    private static int clamp(final double pixels) {
        return (int) Math.max(1, Math.min(32768, Math.round(pixels)));
    }

    /**
     * Displays the export settings dialog and save chooser, returning the chosen settings.
     *
     * @param previousFailure optional error message from a prior export attempt
     * @return chosen export settings, or {@code null} when cancelled
     */
    public Settings show(final String previousFailure) {
        final Component parent = owner();
        final JPanel content = createDialogContent(previousFailure);

        while (true) {
            if (closed) return null;
            final JOptionPane pane = new JOptionPane(content, JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
            final javax.swing.JDialog dialog = pane.createDialog(parent, tr("gif.export"));
            activeDialog = dialog;
            try {
                if (closed) return null;
                dialog.setVisible(true);
            } finally {
                activeDialog = null;
                dialog.dispose();
            }
            if (closed) return null;
            if (!(pane.getValue() instanceof Integer value) || value != JOptionPane.OK_OPTION) {
                if (confirmDiscard(parent)) {
                    return null;
                }
                continue;
            }
            try {
                validateForExport();
            } catch (IllegalArgumentException invalid) {
                final String detail = invalid.getMessage();
                final String message = (detail != null && !detail.isBlank()) ? detail : tr("gif.invalid");
                showPrompt(parent, message, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION);
                continue;
            } catch (java.text.ParseException invalid) {
                showPrompt(parent, tr("gif.invalid"), JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION);
                continue;
            }

            final JFileChooser chooser = createChooser();
            final Path previous = lastDirectory();
            if (previous != null && Files.isDirectory(previous)) chooser.setCurrentDirectory(previous.toFile());
            final Format chosen = selectedFormat();
            configureChooser(chooser, chosen);
            while (true) {
                if (closed) return null;
                final int chooserResult = showChooser(chooser, parent);
                if (closed) return null;
                if (chooserResult != JFileChooser.APPROVE_OPTION) {
                    break;
                }
                final java.io.File selected = chooser.getSelectedFile();
                if (selected == null) {
                    break;
                }
                Path destination = selected.toPath().toAbsolutePath();
                if (chosen.isDirectory()) {
                    if (isNonEmptyDirectory(destination)
                            && showPrompt(
                                            parent,
                                            tr("gif.overwrite-directory"),
                                            JOptionPane.PLAIN_MESSAGE,
                                            JOptionPane.YES_NO_OPTION)
                                    != JOptionPane.YES_OPTION) {
                        if (closed) return null;
                        continue;
                    }
                    return exportSettings(destination);
                }
                final String suffix = "." + chosen.extension();
                if (!destination
                        .getFileName()
                        .toString()
                        .toLowerCase(Locale.ROOT)
                        .endsWith(suffix)) {
                    destination = destination.resolveSibling(destination.getFileName() + suffix);
                }
                if (Files.exists(destination)
                        && showPrompt(parent, tr("gif.overwrite"), JOptionPane.PLAIN_MESSAGE, JOptionPane.YES_NO_OPTION)
                                != JOptionPane.YES_OPTION) {
                    if (closed) return null;
                    continue;
                }
                return exportSettings(destination);
            }
        }
    }

    JPanel createDialogContent(final String previousFailure) {
        final JPanel settings = createSettingsPanel();
        final JPanel content = new JPanel(new java.awt.BorderLayout(0, 8));
        content.add(settings, java.awt.BorderLayout.CENTER);
        content.add(new JLabel(tr("gif.optimization-hint")), java.awt.BorderLayout.SOUTH);
        if (previousFailure != null && !previousFailure.isBlank()) {
            content.add(createFailureBanner(previousFailure), java.awt.BorderLayout.NORTH);
        }
        return content;
    }

    private JComponent createFailureBanner(final String message) {
        final JTextArea area = new JTextArea(message);
        area.setName("gif-export-failure-message");
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setOpaque(false);
        area.setFont(UIManager.getFont("Label.font"));
        area.setForeground(ERROR_TEXT_COLOR);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.setSize(new Dimension(FAILURE_BANNER_WIDTH, Short.MAX_VALUE));
        final Dimension preferred = area.getPreferredSize();
        area.setPreferredSize(new Dimension(FAILURE_BANNER_WIDTH, preferred.height));

        final JPanel banner = new JPanel(new java.awt.BorderLayout(8, 0));
        banner.setName("gif-export-failure-banner");
        banner.setOpaque(true);
        banner.setBackground(ERROR_BACKGROUND_COLOR);
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ERROR_BORDER_COLOR), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        final Icon errorIcon = UIManager.getIcon("OptionPane.errorIcon");
        if (errorIcon != null) {
            final JLabel iconLabel = new JLabel(errorIcon);
            iconLabel.setVerticalAlignment(SwingConstants.TOP);
            banner.add(iconLabel, java.awt.BorderLayout.WEST);
        }
        banner.add(area, java.awt.BorderLayout.CENTER);
        return banner;
    }

    private boolean confirmDiscard(final Component parent) {
        if (closed) return true;
        final int answer =
                showPrompt(parent, tr("gif.discard-confirm"), JOptionPane.WARNING_MESSAGE, JOptionPane.YES_NO_OPTION);
        return closed || answer == JOptionPane.YES_OPTION;
    }

    void configureChooser(final JFileChooser chooser, final Format chosen) {
        if (chosen.isDirectory()) {
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setDialogTitle(tr("gif.select-directory"));
            chooser.setAcceptAllFileFilterUsed(false);
        } else {
            chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
            chooser.setFileFilter(new FileNameExtensionFilter(chosen.name(), chosen.extension()));
            chooser.setSelectedFile(new java.io.File(chooser.getCurrentDirectory(), "physics." + chosen.extension()));
        }
    }

    static boolean isNonEmptyDirectory(final Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return false;
        }
        try (var entries = Files.list(directory)) {
            return entries.findAny().isPresent();
        } catch (IOException unreadable) {
            return false;
        }
    }

    /**
     * Shows the save chooser inside a dialog this plugin owns.
     *
     * <p>The chooser itself stays the plain {@link JFileChooser} the host look and feel resolves; only
     * its container is ours, so a shutdown can dispose the window without discovering the host's
     * window tree.</p>
     *
     * @return {@link JFileChooser#APPROVE_OPTION}, {@link JFileChooser#CANCEL_OPTION}, or
     *     {@link JFileChooser#ERROR_OPTION} when nothing was approved
     */
    private int showChooser(final JFileChooser chooser, final Component parent) {
        final javax.swing.JDialog shell =
                new javax.swing.JDialog(parent instanceof java.awt.Frame frame ? frame : null, tr("gif.export"), true);
        shell.setName("gif-export-chooser");
        final java.util.concurrent.atomic.AtomicInteger result =
                new java.util.concurrent.atomic.AtomicInteger(JFileChooser.ERROR_OPTION);
        chooser.addActionListener(event -> {
            result.set(
                    JFileChooser.APPROVE_SELECTION.equals(event.getActionCommand())
                            ? JFileChooser.APPROVE_OPTION
                            : JFileChooser.CANCEL_OPTION);
            shell.dispose();
        });
        shell.setContentPane(chooser);
        shell.pack();
        shell.setLocationRelativeTo(parent);
        activeChooser = shell;
        try {
            if (closed) return JFileChooser.CANCEL_OPTION;
            shell.setVisible(true);
        } finally {
            activeChooser = null;
            shell.dispose();
        }
        return result.get();
    }

    /**
     * Builds the save chooser.
     *
     * <p>The instance must stay exactly {@link JFileChooser}. {@code UIDefaults.getUI} resolves the
     * installed FileChooserUI through the component class loader, and a plugin-defined subclass
     * carries the plugin loader, which cannot see the host look-and-feel class. That lookup failed
     * before this dialog could show the chooser at all.</p>
     *
     * @return a standard chooser owned by the host look and feel
     */
    public static JFileChooser createChooser() {
        return new JFileChooser();
    }

    /**
     * Shows one short modal prompt and returns the chosen option.
     *
     * <p>The {@code JOptionPane} convenience methods own a dialog this class cannot reach, so a
     * plugin shutdown during such a prompt left a modal window over the Editor. A tracked prompt
     * lets {@link #close()} dispose it and release the event thread.</p>
     *
     * @param parent parent component for dialog positioning
     * @param message prompt message object
     * @param messageType {@link JOptionPane} message type
     * @param optionType {@link JOptionPane} option type
     * @return the chosen option, or {@link JOptionPane#CLOSED_OPTION} when no prompt ran
     */
    public int showPrompt(final Component parent, final Object message, final int messageType, final int optionType) {
        if (closed) return JOptionPane.CLOSED_OPTION;
        final JOptionPane pane = new JOptionPane(message, messageType, optionType);
        final javax.swing.JDialog dialog = pane.createDialog(parent, tr("gif.export"));
        activePrompt = dialog;
        try {
            if (closed) return JOptionPane.CLOSED_OPTION;
            dialog.setVisible(true);
        } finally {
            activePrompt = null;
            dialog.dispose();
        }
        return pane.getValue() instanceof Integer value ? value : JOptionPane.CLOSED_OPTION;
    }

    /** Test hook: the settings dialog that is waiting for confirmation, if any. */
    javax.swing.JDialog activeSettingsDialog() {
        return activeDialog;
    }

    /** Test hook: the save chooser window that is waiting for selection, if any. */
    javax.swing.JDialog activeChooserWindow() {
        return activeChooser;
    }

    /** Test hook: the prompt window that is waiting for an answer, if any. */
    javax.swing.JDialog activePromptWindow() {
        return activePrompt;
    }

    /**
     * Confirms the edited controls can produce an export before a destination is chosen.
     *
     * <p>Only an optimized export runs Gifsicle, so only that path requires an executable. An
     * unoptimized export re-encodes the recording in process and accepts a blank or unusable path,
     * because the path is never spawned.</p>
     *
     * @throws java.text.ParseException when an edited spinner value is not a number
     * @throws IllegalArgumentException when optimization is on and the executable is blank
     */
    public void validateForExport() throws java.text.ParseException {
        commitSettingsEdits();
        if (selectedFormat() == Format.GIF
                && optimize.isSelected()
                && executable.getText().isBlank()) {
            throw new IllegalArgumentException(tr("gif.executable-hint"));
        }
    }

    /**
     * Builds the export policy the recorder applies to the finished recording.
     *
     * @param destination where the finalized GIF is written
     * @return the policy, with an unlimited size ceiling when optimization is off
     */
    public Settings exportSettings(final Path destination) {
        final Format chosen = selectedFormat();
        final boolean optimized = chosen == Format.GIF && optimize.isSelected();
        final boolean transparent = effectiveTransparentBackground();
        return new Settings(
                destination,
                ((Number) width.getValue()).intValue(),
                ((Number) height.getValue()).intValue(),
                optimized ? (long) (((Number) limit.getValue()).doubleValue() * 1_000_000) : Long.MAX_VALUE,
                optimized ? executable.getText().trim() : "",
                chosen,
                transparent,
                backgroundColor);
    }

    /**
     * Commits pending spinner text edits to their underlying models.
     *
     * @throws java.text.ParseException when a spinner contains an unparseable value
     */
    public void commitSettingsEdits() throws java.text.ParseException {
        // An inactive percentage must never reapply proportional scaling to custom dimensions.
        if (lock.isSelected()) percent.commitEdit();
        width.commitEdit();
        height.commitEdit();
        limit.commitEdit();
    }

    /**
     * Builds the Swing panel containing the export configuration controls.
     *
     * @return configured settings panel
     */
    public JPanel createSettingsPanel() {
        final JPanel settings = new JPanel(new GridLayout(0, 2, 8, 8));
        addSetting(settings, "gif.format", format);
        addSetting(settings, "gif.scale", percent);
        addSetting(settings, "gif.width", width);
        addSetting(settings, "gif.height", height);
        settings.add(lock);
        settings.add(new JLabel());
        settings.add(transparentBackground);
        settings.add(new JLabel());
        addSetting(settings, "gif.background-color", backgroundColorButton);
        settings.add(optimize);
        settings.add(new JLabel());
        addSetting(settings, "gif.limit", limit);
        addSetting(settings, "gif.executable", executable);
        executable.setToolTipText(tr("gif.executable-hint"));
        refreshFormatControls();
        return settings;
    }

    private void addSetting(final JPanel settings, final String key, final javax.swing.JComponent input) {
        final JLabel label = new JLabel(tr(key));
        label.setLabelFor(input);
        input.getAccessibleContext().setAccessibleName(tr(key));
        settings.add(label);
        settings.add(input);
    }

    /** Disposes every open export window and rejects later prompts; safe from any thread. */
    public void close() {
        closed = true;
        disposeWindow(activeDialog);
        disposeWindow(activePrompt);
        dismissChooser();
    }

    private static void disposeWindow(final javax.swing.JDialog window) {
        if (window == null) return;
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            window.dispose();
        } else {
            javax.swing.SwingUtilities.invokeLater(window::dispose);
        }
    }

    /**
     * Closes the save chooser shell this plugin owns.
     *
     * <p>The close is queued: the chooser shell is a nested event loop, so the task runs while it is
     * showing and disposing it unblocks the caller.</p>
     */
    private void dismissChooser() {
        final javax.swing.JDialog shell = activeChooser;
        if (shell == null) return;
        javax.swing.SwingUtilities.invokeLater(shell::dispose);
    }

    /**
     * Returns the last directory used for saving an export, if remembered.
     *
     * @return remembered directory path, or {@code null}
     */
    public Path lastDirectory() {
        try {
            final String value = preferences().get(DIRECTORY_KEY, "");
            return value.isBlank() ? null : Path.of(value);
        } catch (RuntimeException failure) {
            logger.error("GIF export directory could not be read", failure);
            return null;
        }
    }

    /**
     * Persists the parent directory of {@code destination} for subsequent exports.
     *
     * @param destination saved output file path
     */
    public void rememberDirectory(final Path destination) {
        try {
            final Path absolute = destination.toAbsolutePath();
            final Path directory = Files.isDirectory(absolute) ? absolute : absolute.getParent();
            if (directory == null) return;
            preferences().put(DIRECTORY_KEY, directory.toString());
            preferences().flush();
        } catch (BackingStoreException | RuntimeException failure) {
            logger.error("GIF export directory could not be remembered", failure);
        }
    }

    private static Preferences preferences() {
        return Preferences.userRoot().node("turboism/plugin/physics-gif-recorder");
    }

    /**
     * Resolves the window the export dialogs are owned by.
     *
     * <p>A modal dialog needs the Editor as its owner, so it blocks the Editor rather than floating
     * beside it. This is the same two-step lookup the SDK progress window uses: the visible Editor
     * frame, then the active window's root owner.</p>
     *
     * @return owning editor window, or {@code null} if none is showing
     */
    public static Window owner() {
        for (Frame frame : Frame.getFrames()) {
            if (frame.isShowing() && frame.getTitle().contains(EDITOR_TITLE_FRAGMENT)) return frame;
        }
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        while (active != null && active.getOwner() != null) active = active.getOwner();
        return active;
    }

    /**
     * Export formats offered by this dialog; both run in process except GIF optimization.
     *
     * <p>The format name is a file-format acronym, identical in every locale, so the selector shows
     * it verbatim: a localized key here leaked the raw resource name into the dropdown.</p>
     */
    public enum Format {
        /** Animated GIF format. */
        GIF("gif", "GIF", false),
        /** Animated PNG format. */
        APNG("png", "APNG", false),
        /** Numbered PNG image sequence directory format. */
        PNG_SEQUENCE("png", "PNG Sequence", true);

        private final String extension;
        private final String displayLabel;
        private final boolean directory;

        Format(final String extension, final String displayLabel, final boolean directory) {
            this.extension = extension;
            this.displayLabel = displayLabel;
            this.directory = directory;
        }

        String extension() {
            return extension;
        }

        boolean isDirectory() {
            return directory;
        }

        @Override
        public String toString() {
            return displayLabel;
        }
    }

    /**
     * The chosen export policy.
     *
     * @param destination where the finalized animation or sequence directory is written
     * @param width the requested pixel width
     * @param height the requested pixel height
     * @param maxBytes the size ceiling, or {@link Long#MAX_VALUE} when optimization is off
     * @param executable the Gifsicle executable to run
     * @param format chosen output format
     * @param transparentBackground {@code true} to preserve alpha when supported by the format
     * @param backgroundColor matte background color when flattening transparency
     */
    public record Settings(
            Path destination,
            int width,
            int height,
            long maxBytes,
            String executable,
            Format format,
            boolean transparentBackground,
            Color backgroundColor) {}

    private static final class ColorSwatchIcon implements Icon {
        private static final int SIZE = 12;
        private final Color color;

        private ColorSwatchIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            g.setColor(color);
            g.fillRect(x, y, SIZE, SIZE);
            g.setColor(Color.DARK_GRAY);
            g.drawRect(x, y, SIZE - 1, SIZE - 1);
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }
}
