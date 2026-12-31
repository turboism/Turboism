package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Package-private base class unifying shared Swing chrome, frame-range defaults, status/preview
 * rendering, and single-Undo commit error handling across animation curve workbench tabs.
 */
abstract class AbstractCurveToolPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int MIN_FRAME = -100_000;
    private static final int MAX_FRAME = 100_000;

    /** Localization key resolver for UI labels and status messages. */
    protected final transient Function<String, String> text;
    /** Callback invoked after a successful timeline mutation so sibling tabs refresh. */
    protected final transient Runnable onSceneMutated;
    /** Read-only preview text area displaying preflight summaries and diagnostics. */
    protected final transient JTextArea previewArea;
    /** Status bar label displaying the current validation or commit outcome. */
    protected final transient JLabel statusLabel = new JLabel();
    /** Action button that runs a side-effect-free preflight preview. */
    protected final transient JButton previewButton;
    /** Action button that commits the latest valid preflight plan. */
    protected final transient JButton applyButton;

    /** Currently bound animation scene. */
    protected transient AnimationScene scene;
    /** Flag set when the host throws {@link UnsupportedOperationException} for timeline writes. */
    protected transient boolean writeUnsupported;

    /**
     * Initializes shared layout, border, localization, preview area, and action buttons without
     * invoking overridable methods.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param onSceneMutated callback invoked after a successful commit
     * @param applyButtonKey localization key for the tab's apply button
     * @param previewRows initial row count for the preview text area
     * @param previewColumns initial column count for the preview text area
     */
    AbstractCurveToolPanel(
            final AnimationScene scene,
            final Function<String, String> text,
            final Runnable onSceneMutated,
            final String applyButtonKey,
            final int previewRows,
            final int previewColumns) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");
        Objects.requireNonNull(applyButtonKey, "applyButtonKey");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        this.previewArea = new JTextArea(previewRows, previewColumns);
        this.previewButton = new JButton(this.text.apply("button.preview"));
        this.applyButton = new JButton(this.text.apply(applyButtonKey));
        this.applyButton.setEnabled(false);
    }

    /**
     * Returns whether the Apply button is currently enabled (for tests).
     *
     * @return {@code true} if Apply is enabled
     */
    public final boolean isApplyEnabled() {
        return applyButton.isEnabled();
    }

    /**
     * Returns the current preview text (for tests).
     *
     * @return preview area text
     */
    public final String previewText() {
        return previewArea.getText();
    }

    /**
     * Updates the bound scene reference and clears any prior write-unsupported degradation flag.
     *
     * @param newScene active animation scene
     */
    protected final void resetSceneBase(final AnimationScene newScene) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.writeUnsupported = false;
    }

    /**
     * Computes the default inclusive start frame for a scene's work area.
     *
     * @param s animation scene
     * @return default start frame
     */
    protected static int defaultStart(final AnimationScene s) {
        return s.workspaceEndFrame() > s.workspaceStartFrame() ? s.workspaceStartFrame() : s.startFrame();
    }

    /**
     * Computes the default inclusive end frame for a scene's work area.
     *
     * @param s animation scene
     * @return default end frame
     */
    protected static int defaultEnd(final AnimationScene s) {
        return s.workspaceEndFrame() > s.workspaceStartFrame()
                ? s.workspaceEndFrame()
                : s.startFrame() + Math.max(1, s.durationFrames());
    }

    /**
     * Creates a standard integer frame spinner bounded to {@code [-100_000, 100_000]}.
     *
     * @param initialValue initial frame value
     * @return configured frame spinner
     */
    protected static JSpinner createFrameSpinner(final int initialValue) {
        return new JSpinner(new SpinnerNumberModel(initialValue, MIN_FRAME, MAX_FRAME, 1));
    }

    /**
     * Configures the read-only, word-wrapped preview text area and wraps it in a scroll pane.
     *
     * @param preferredSize preferred viewport size for the scroll pane
     * @return configured preview scroll pane
     */
    protected final JScrollPane createPreviewScrollPane(final Dimension preferredSize) {
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        final JScrollPane scroll = new JScrollPane(previewArea);
        scroll.setPreferredSize(preferredSize);
        return scroll;
    }

    /**
     * Builds the standard bottom action bar containing the status label and Preview/Apply buttons.
     *
     * @return configured action bar panel
     */
    protected final JPanel createActionBar() {
        final JPanel actionBar = new JPanel(new BorderLayout(8, 0));
        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("status.readyPreview"));
        actionBar.add(statusLabel, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(previewButton);
        buttons.add(applyButton);
        actionBar.add(buttons, BorderLayout.EAST);
        return actionBar;
    }

    /**
     * Wires the Preview and Apply action buttons to their respective handlers.
     *
     * @param onPreview preview action callback
     * @param onApply apply action callback
     */
    protected final void wireActionButtons(final Runnable onPreview, final Runnable onApply) {
        previewButton.addActionListener(e -> onPreview.run());
        applyButton.addActionListener(e -> onApply.run());
    }

    /**
     * Attaches a document listener that invokes {@code action} on insert, remove, or attribute changes.
     *
     * @param field text field to observe
     * @param action callback to invoke on document updates
     */
    protected static void addDocumentListener(final JTextField field, final Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                action.run();
            }
        });
    }

    /**
     * Updates the status label foreground/text and the preview area text.
     *
     * @param foreground status label foreground color
     * @param statusText text for the status label
     * @param previewText text for the preview area
     */
    protected final void showStatus(final Color foreground, final String statusText, final String previewText) {
        statusLabel.setForeground(foreground);
        statusLabel.setText(statusText);
        previewArea.setText(previewText);
    }

    /**
     * Updates both the status label and preview area with the same message and status color.
     *
     * @param foreground status label foreground color
     * @param message text for both the status label and preview area
     */
    protected final void showStatus(final Color foreground, final String message) {
        showStatus(foreground, message, message);
    }

    /**
     * Renders an unexpected runtime exception into the status label and preview area.
     *
     * @param ex runtime exception to render
     */
    protected final void renderRuntimeError(final RuntimeException ex) {
        final String message =
                ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        showStatus(TurboismThemeTokens.errorForeground(), message);
    }

    /**
     * Appends formatted preflight validation issues (if any) and updates status/preview state.
     *
     * @param summaryBuilder preflight summary text builder
     * @param issues preflight validation issues
     */
    protected final void renderValidationIssues(
            final StringBuilder summaryBuilder, final List<AnimationTimelineEditIssue> issues) {
        if (!issues.isEmpty()) {
            summaryBuilder.append("\n\n").append(TimelineIssueFormatter.formatIssues(issues, text));
            showStatus(
                    TurboismThemeTokens.errorForeground(),
                    text.apply("error.validationFailed"),
                    summaryBuilder.toString());
        } else {
            showStatus(
                    TurboismThemeTokens.successForeground(),
                    text.apply("status.previewValid"),
                    summaryBuilder.toString());
        }
    }

    /**
     * Executes a single-Undo timeline mutation with unified validation, write-degradation, and
     * runtime error rendering.
     *
     * @param <R> mutation result type
     * @param commitAction supplier performing the scene mutation
     * @param onCommitted callback invoked immediately after a successful mutation (e.g. clearing cached plan)
     * @param summaryFormatter formatter turning the commit result into a localized summary message
     * @return commit result, or {@code null} when an exception prevented commit
     */
    protected final <R> R executeCommit(
            final Supplier<R> commitAction, final Runnable onCommitted, final Function<R, String> summaryFormatter) {
        applyButton.setEnabled(false);
        try {
            final R result = commitAction.get();
            onCommitted.run();
            final String summary = summaryFormatter.apply(result);
            showStatus(TurboismThemeTokens.successForeground(), summary);
            onSceneMutated.run();
            return result;
        } catch (AnimationTimelineEditException ex) {
            showStatus(
                    TurboismThemeTokens.errorForeground(),
                    text.apply("error.validationFailed"),
                    TimelineIssueFormatter.formatEditException(ex, text));
            return null;
        } catch (UnsupportedOperationException ex) {
            writeUnsupported = true;
            showStatus(
                    TurboismThemeTokens.warningForeground(),
                    text.apply("error.writeUnavailable"),
                    TimelineIssueFormatter.formatUnsupported(ex, text));
            return null;
        } catch (RuntimeException ex) {
            renderRuntimeError(ex);
            return null;
        }
    }
}
