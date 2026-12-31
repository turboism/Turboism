package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner;
import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner.TrackAttributeRef;
import dev.turboism.plugin.animationcurvetools.domain.CurvePasteSnapshotBuilder;
import dev.turboism.plugin.animationcurvetools.domain.CurvePasteSnapshotBuilder.CapturedCurveClip;
import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Workbench tab for capturing a keyframe curve clip with Bezier handle metadata and pasting it
 * across attributes or tracks with dry-run preflight via
 * {@link AnimationScene#planBezierKeyPaste(AnimationBezierKeyPasteRequest)} and single-Undo commit
 * via {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}.
 */
public final class CurvePastePanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Runnable onSceneMutated;

    private final transient DefaultComboBoxModel<AttributeChoice> sourceAttrModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<AttributeChoice> sourceAttrCombo = new JComboBox<>(sourceAttrModel);
    private final transient JSpinner captureStartSpinner;
    private final transient JSpinner captureEndSpinner;
    private final transient JButton captureButton;
    private final transient JLabel capturedClipLabel = new JLabel();

    private final transient DefaultComboBoxModel<AttributeChoice> targetAttrModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<AttributeChoice> targetAttrCombo = new JComboBox<>(targetAttrModel);
    private final transient JCheckBox useParameterTargetCheckbox;
    private final transient DefaultComboBoxModel<TrackChoice> targetTrackModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<TrackChoice> targetTrackCombo = new JComboBox<>(targetTrackModel);
    private final transient JTextField targetParamIdField = new JTextField(18);
    private final transient JSpinner offsetFrameSpinner;
    private final transient JCheckBox replaceRangeCheckbox;
    private final transient JComboBox<AnimationPasteMissingParameterPolicy> missingPolicyCombo;

    private final transient JTextArea previewArea = new JTextArea(8, 50);
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton previewButton;
    private final transient JButton applyButton;

    private transient AnimationScene scene;
    private transient CapturedCurveClip capturedClip;
    private transient AnimationBezierKeyPasteRequest latestRequest;
    private transient AnimationBezierKeyPastePlan latestPlan;
    private transient boolean writeUnsupported;
    private transient boolean sceneAvailable = true;

    /**
     * Creates the Cross-Track Curve Paste tab.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param onSceneMutated callback invoked after a successful commit
     */
    public CurvePastePanel(
            final AnimationScene scene, final Function<String, String> text, final Runnable onSceneMutated) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final int defaultStart = defaultStart(scene);
        final int defaultEnd = defaultEnd(scene);
        captureStartSpinner = new JSpinner(new SpinnerNumberModel(defaultStart, -100_000, 100_000, 1));
        captureEndSpinner = new JSpinner(new SpinnerNumberModel(defaultEnd, -100_000, 100_000, 1));
        captureButton = new JButton(text.apply("tab.paste.button.capture"));

        useParameterTargetCheckbox = new JCheckBox(text.apply("tab.paste.target.useParamId"), false);
        offsetFrameSpinner = new JSpinner(new SpinnerNumberModel(0, -100_000, 100_000, 1));
        replaceRangeCheckbox = new JCheckBox(text.apply("tab.paste.option.replaceRange"), false);
        missingPolicyCombo = new JComboBox<>(AnimationPasteMissingParameterPolicy.values());
        missingPolicyCombo.setRenderer(new PolicyRenderer());

        previewButton = new JButton(text.apply("button.preview"));
        applyButton = new JButton(text.apply("tab.paste.button.apply"));
        applyButton.setEnabled(false);

        buildLayout();
        wireEvents();
        rebindScene(scene, true);
    }

    /**
     * Rebinds this tab to a fresh or switched {@link AnimationScene}.
     *
     * @param newScene active animation scene
     * @param resetRange whether to reset capture frame spinners
     */
    public void rebindScene(final AnimationScene newScene, final boolean resetRange) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.writeUnsupported = false;
        this.sceneAvailable = true;
        captureButton.setEnabled(true);
        previewButton.setEnabled(true);
        if (resetRange) {
            captureStartSpinner.setValue(defaultStart(newScene));
            captureEndSpinner.setValue(defaultEnd(newScene));
        }
        populateChoices(newScene, resetRange);
        updateTargetModeState();
        invalidatePlan();
    }

    /**
     * Updates whether an active animation scene is currently available for capture, preview, and
     * commit.
     *
     * @param available {@code true} when bound to an active scene, {@code false} when unavailable
     */
    public void setSceneAvailable(final boolean available) {
        this.sceneAvailable = available;
        captureButton.setEnabled(available);
        previewButton.setEnabled(available);
        if (!available) {
            invalidatePlan();
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
        } else {
            statusLabel.setForeground(TurboismThemeTokens.textMuted());
            statusLabel.setText(text.apply("status.readyPreview"));
        }
    }

    /**
     * Returns whether the Dry-Run Preview button is currently enabled.
     *
     * @return {@code true} if Preview is enabled
     */
    public boolean isPreviewEnabled() {
        return previewButton.isEnabled();
    }

    /**
     * Captures keyframes and Bezier handles from the currently selected source attribute over
     * {@code [captureStart, captureEnd]}.
     *
     * @return captured curve clip, or {@code null} when no source attribute is selected
     */
    public CapturedCurveClip captureClipNow() {
        if (!sceneAvailable) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
            applyButton.setEnabled(false);
            return null;
        }
        final AttributeChoice choice = (AttributeChoice) sourceAttrCombo.getSelectedItem();
        if (choice == null) {
            capturedClip = null;
            capturedClipLabel.setText(text.apply("tab.paste.clip.none"));
            invalidatePlan();
            return null;
        }
        final int startFrame = ((Number) captureStartSpinner.getValue()).intValue();
        final int endFrame = ((Number) captureEndSpinner.getValue()).intValue();
        if (startFrame > endFrame) {
            capturedClip = null;
            capturedClipLabel.setText(text.apply("error.invalidFrameRange"));
            invalidatePlan();
            return null;
        }
        capturedClip = CurvePasteSnapshotBuilder.capture(
                choice.ref().track(), choice.ref().attribute(), startFrame, endFrame);
        if (capturedClip.keyframes().isEmpty()) {
            capturedClipLabel.setText(text.apply("tab.paste.clip.empty"));
        } else {
            capturedClipLabel.setText(MessageFormat.format(
                    text.apply("tab.paste.clip.summary"),
                    capturedClip.sourceTrackName(),
                    capturedClip.sourceAttributeName(),
                    String.valueOf(capturedClip.keyframes().size()),
                    String.valueOf(capturedClip.minFrame()),
                    String.valueOf(capturedClip.maxFrame())));
            capturedClip.sourceParameterId().ifPresent(paramId -> {
                if (targetParamIdField.getText().isBlank()) {
                    targetParamIdField.setText(paramId.value());
                }
            });
        }
        invalidatePlan();
        return capturedClip;
    }

    /**
     * Configures paste parameters programmatically (for tests).
     *
     * @param offsetFrame signed frame offset
     * @param replaceExistingInRange whether to clear existing keys in range
     * @param policy missing-parameter policy
     */
    public void setPasteOptions(
            final int offsetFrame,
            final boolean replaceExistingInRange,
            final AnimationPasteMissingParameterPolicy policy) {
        offsetFrameSpinner.setValue(offsetFrame);
        replaceRangeCheckbox.setSelected(replaceExistingInRange);
        missingPolicyCombo.setSelectedItem(Objects.requireNonNull(policy, "policy"));
        invalidatePlan();
    }

    /**
     * Runs a side-effect-free dry-run via
     * {@link AnimationScene#planBezierKeyPaste(AnimationBezierKeyPasteRequest)}.
     *
     * @return computed paste plan, or {@code null} when no clip is captured or target is invalid
     */
    public AnimationBezierKeyPastePlan previewNow() {
        if (!sceneAvailable) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
            previewArea.setText(text.apply("error.noActiveScene"));
            applyButton.setEnabled(false);
            return null;
        }
        if (capturedClip == null || capturedClip.keyframes().isEmpty()) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("tab.paste.error.captureFirst"));
            previewArea.setText(text.apply("tab.paste.error.captureFirst"));
            applyButton.setEnabled(false);
            return null;
        }
        final AnimationBezierKeyPasteRequest request = buildCurrentRequest();
        if (request == null) {
            applyButton.setEnabled(false);
            return null;
        }
        try {
            final AnimationBezierKeyPastePlan plan = scene.planBezierKeyPaste(request);
            this.latestRequest = request;
            this.latestPlan = plan;
            renderPlan(plan);
            applyButton.setEnabled(
                    sceneAvailable && !writeUnsupported && plan.isValid() && plan.totalWrittenKeyframes() > 0);
            return plan;
        } catch (RuntimeException ex) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            previewArea.setText(statusLabel.getText());
            applyButton.setEnabled(false);
            return null;
        }
    }

    /**
     * Commits the latest valid paste plan via
     * {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}.
     *
     * @return paste execution result, or {@code null} when blocked or failed
     */
    public AnimationBezierKeyPasteResult applyNow() {
        if (!sceneAvailable) {
            applyButton.setEnabled(false);
            return null;
        }
        if (latestPlan == null || latestRequest == null) {
            previewNow();
        }
        if (!sceneAvailable
                || writeUnsupported
                || latestPlan == null
                || latestRequest == null
                || !latestPlan.isValid()) {
            return null;
        }
        applyButton.setEnabled(false);
        try {
            final AnimationBezierKeyPasteResult result = scene.pasteKeysWithCurves(latestRequest);
            latestPlan = null;
            final String summary = MessageFormat.format(
                    text.apply("tab.paste.status.applied"),
                    String.valueOf(result.affectedAttributes()),
                    String.valueOf(result.writtenKeyframes()),
                    String.valueOf(result.createdAttributes()),
                    String.valueOf(result.activatedAttributes()),
                    String.valueOf(result.unmatchedParameters().size()));
            statusLabel.setForeground(TurboismThemeTokens.successForeground());
            statusLabel.setText(summary);
            previewArea.setText(summary);
            onSceneMutated.run();
            return result;
        } catch (AnimationTimelineEditException ex) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.validationFailed"));
            previewArea.setText(TimelineIssueFormatter.formatEditException(ex, text));
            return null;
        } catch (UnsupportedOperationException ex) {
            writeUnsupported = true;
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.writeUnavailable"));
            previewArea.setText(TimelineIssueFormatter.formatUnsupported(ex, text));
            return null;
        } catch (RuntimeException ex) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            previewArea.setText(statusLabel.getText());
            return null;
        }
    }

    /**
     * Returns whether the Apply Paste button is currently enabled (for tests).
     *
     * @return {@code true} if Apply Paste is enabled
     */
    public boolean isApplyEnabled() {
        return applyButton.isEnabled();
    }

    /**
     * Returns the current preview text (for tests).
     *
     * @return preview area text
     */
    public String previewText() {
        return previewArea.getText();
    }

    private AnimationBezierKeyPasteRequest buildCurrentRequest() {
        final int offset = ((Number) offsetFrameSpinner.getValue()).intValue();
        final boolean replace = replaceRangeCheckbox.isSelected();
        final AnimationPasteMissingParameterPolicy policy =
                (AnimationPasteMissingParameterPolicy) missingPolicyCombo.getSelectedItem();
        final AnimationPasteMissingParameterPolicy safePolicy =
                policy != null ? policy : AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE;

        if (useParameterTargetCheckbox.isSelected()) {
            final TrackChoice trackChoice = (TrackChoice) targetTrackCombo.getSelectedItem();
            final String rawParam = targetParamIdField.getText() == null
                    ? ""
                    : targetParamIdField.getText().trim();
            if (trackChoice == null || rawParam.isEmpty()) {
                statusLabel.setForeground(TurboismThemeTokens.errorForeground());
                statusLabel.setText(text.apply("tab.paste.error.missingParamTarget"));
                previewArea.setText(text.apply("tab.paste.error.missingParamTarget"));
                return null;
            }
            return CurvePasteSnapshotBuilder.buildRequest(
                    capturedClip,
                    trackChoice.track().guid(),
                    Optional.empty(),
                    Optional.of(new ParameterId(rawParam)),
                    offset,
                    replace,
                    safePolicy);
        }

        final AttributeChoice targetAttr = (AttributeChoice) targetAttrCombo.getSelectedItem();
        if (targetAttr == null) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("tab.paste.error.missingTargetAttr"));
            previewArea.setText(text.apply("tab.paste.error.missingTargetAttr"));
            return null;
        }
        return CurvePasteSnapshotBuilder.buildRequest(
                capturedClip,
                targetAttr.ref().track().guid(),
                Optional.of(targetAttr.ref().attribute().guid()),
                targetAttr.ref().attribute().parameterId(),
                offset,
                replace,
                safePolicy);
    }

    private void renderPlan(final AnimationBezierKeyPastePlan plan) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                text.apply("tab.paste.preview.summary"),
                String.valueOf(plan.attributePlans().size()),
                String.valueOf(plan.totalWrittenKeyframes()),
                String.valueOf(plan.createdAttributes()),
                String.valueOf(plan.activatedAttributes()),
                String.valueOf(plan.unmatchedParameters().size())));

        if (!plan.unmatchedParameters().isEmpty()) {
            sb.append("\n\n").append(text.apply("tab.paste.preview.unmatchedHeader"));
            for (final AnimationBezierKeyPastePlan.UnmatchedParameter u : plan.unmatchedParameters()) {
                sb.append("\n• ").append(u.parameterId().value()).append(": ").append(u.reason());
            }
        }
        if (!plan.issues().isEmpty()) {
            sb.append("\n\n").append(TimelineIssueFormatter.formatIssues(plan.issues(), text));
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.validationFailed"));
        } else {
            statusLabel.setForeground(TurboismThemeTokens.successForeground());
            statusLabel.setText(text.apply("status.previewValid"));
        }
        previewArea.setText(sb.toString());
    }

    private void buildLayout() {
        final JPanel topStack = new JPanel(new GridBagLayout());
        final GridBagConstraints outer = new GridBagConstraints();
        outer.gridx = 0;
        outer.weightx = 1.0;
        outer.fill = GridBagConstraints.HORIZONTAL;
        outer.insets = new Insets(0, 0, 8, 0);

        // Source capture panel
        final JPanel sourcePanel = new JPanel(new GridBagLayout());
        sourcePanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.paste.source.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        g.gridx = 0;
        g.gridy = 0;
        g.weightx = 0.0;
        sourcePanel.add(new JLabel(text.apply("tab.paste.source.attribute")), g);
        g.gridx = 1;
        g.gridwidth = 3;
        g.weightx = 1.0;
        sourcePanel.add(sourceAttrCombo, g);

        g.gridwidth = 1;
        g.gridx = 0;
        g.gridy = 1;
        g.weightx = 0.0;
        sourcePanel.add(new JLabel(text.apply("label.startFrame")), g);
        g.gridx = 1;
        g.weightx = 0.4;
        sourcePanel.add(captureStartSpinner, g);
        g.gridx = 2;
        g.weightx = 0.0;
        sourcePanel.add(new JLabel(text.apply("label.endFrame")), g);
        g.gridx = 3;
        g.weightx = 0.4;
        sourcePanel.add(captureEndSpinner, g);

        g.gridx = 0;
        g.gridy = 2;
        g.gridwidth = 1;
        g.weightx = 0.0;
        sourcePanel.add(captureButton, g);
        g.gridx = 1;
        g.gridwidth = 3;
        g.weightx = 1.0;
        capturedClipLabel.setForeground(TurboismThemeTokens.textMuted());
        capturedClipLabel.setText(text.apply("tab.paste.clip.none"));
        sourcePanel.add(capturedClipLabel, g);

        outer.gridy = 0;
        topStack.add(sourcePanel, outer);

        // Target & options panel
        final JPanel targetPanel = new JPanel(new GridBagLayout());
        targetPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.paste.target.title")));
        final GridBagConstraints tg = new GridBagConstraints();
        tg.insets = new Insets(4, 6, 4, 6);
        tg.fill = GridBagConstraints.HORIZONTAL;

        tg.gridx = 0;
        tg.gridy = 0;
        tg.weightx = 0.0;
        targetPanel.add(new JLabel(text.apply("tab.paste.target.attribute")), tg);
        tg.gridx = 1;
        tg.gridwidth = 3;
        tg.weightx = 1.0;
        targetPanel.add(targetAttrCombo, tg);

        tg.gridx = 0;
        tg.gridy = 1;
        tg.gridwidth = 4;
        targetPanel.add(useParameterTargetCheckbox, tg);

        tg.gridwidth = 1;
        tg.gridx = 0;
        tg.gridy = 2;
        tg.weightx = 0.0;
        targetPanel.add(new JLabel(text.apply("tab.paste.target.track")), tg);
        tg.gridx = 1;
        tg.weightx = 0.5;
        targetPanel.add(targetTrackCombo, tg);
        tg.gridx = 2;
        tg.weightx = 0.0;
        targetPanel.add(new JLabel(text.apply("tab.paste.target.paramId")), tg);
        tg.gridx = 3;
        tg.weightx = 0.5;
        targetPanel.add(targetParamIdField, tg);

        tg.gridx = 0;
        tg.gridy = 3;
        tg.weightx = 0.0;
        targetPanel.add(new JLabel(text.apply("tab.paste.option.offsetFrame")), tg);
        tg.gridx = 1;
        tg.weightx = 0.4;
        targetPanel.add(offsetFrameSpinner, tg);
        tg.gridx = 2;
        tg.weightx = 0.0;
        targetPanel.add(new JLabel(text.apply("tab.paste.option.missingPolicy")), tg);
        tg.gridx = 3;
        tg.weightx = 0.6;
        targetPanel.add(missingPolicyCombo, tg);

        tg.gridx = 0;
        tg.gridy = 4;
        tg.gridwidth = 4;
        targetPanel.add(replaceRangeCheckbox, tg);

        outer.gridy = 1;
        topStack.add(targetPanel, outer);
        add(topStack, BorderLayout.NORTH);

        // Preview & actions
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        final JScrollPane scroll = new JScrollPane(previewArea);
        scroll.setPreferredSize(new Dimension(480, 140));
        add(scroll, BorderLayout.CENTER);

        final JPanel actionBar = new JPanel(new BorderLayout(8, 0));
        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("status.readyPreview"));
        actionBar.add(statusLabel, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(previewButton);
        buttons.add(applyButton);
        actionBar.add(buttons, BorderLayout.EAST);
        add(actionBar, BorderLayout.SOUTH);
    }

    private void populateChoices(final AnimationScene targetScene, final boolean resetSelection) {
        final String previousSourceAttrGuid =
                !resetSelection && sourceAttrCombo.getSelectedItem() instanceof AttributeChoice c
                        ? c.ref().attribute().guid()
                        : null;
        final String previousTargetAttrGuid =
                !resetSelection && targetAttrCombo.getSelectedItem() instanceof AttributeChoice c
                        ? c.ref().attribute().guid()
                        : null;
        final String previousTargetTrackGuid =
                !resetSelection && targetTrackCombo.getSelectedItem() instanceof TrackChoice t
                        ? t.track().guid()
                        : null;

        sourceAttrModel.removeAllElements();
        targetAttrModel.removeAllElements();
        targetTrackModel.removeAllElements();

        for (final TrackAttributeRef ref : CurveBatchPlanner.collectAllAttributes(targetScene)) {
            final AttributeChoice choice = new AttributeChoice(ref);
            sourceAttrModel.addElement(choice);
            targetAttrModel.addElement(choice);
        }
        final List<AnimationTrack> allTracks = new ArrayList<>();
        collectTracks(targetScene.tracks(), allTracks);
        for (final AnimationTrack track : allTracks) {
            final String displayLabel = track.name() + " [" + CurveDisplayNames.trackKindName(track.kind(), text) + "]";
            targetTrackModel.addElement(new TrackChoice(track, displayLabel));
        }

        if (!resetSelection) {
            restoreAttributeSelection(sourceAttrCombo, sourceAttrModel, previousSourceAttrGuid);
            restoreAttributeSelection(targetAttrCombo, targetAttrModel, previousTargetAttrGuid);
            restoreTrackSelection(targetTrackCombo, targetTrackModel, previousTargetTrackGuid);
        }
    }

    private static void restoreAttributeSelection(
            final JComboBox<AttributeChoice> combo,
            final DefaultComboBoxModel<AttributeChoice> model,
            final String previousGuid) {
        if (model.getSize() == 0) {
            return;
        }
        if (previousGuid != null) {
            for (int i = 0; i < model.getSize(); i++) {
                final AttributeChoice candidate = model.getElementAt(i);
                if (previousGuid.equals(candidate.ref().attribute().guid())) {
                    combo.setSelectedIndex(i);
                    return;
                }
            }
        }
        combo.setSelectedIndex(0);
    }

    private static void restoreTrackSelection(
            final JComboBox<TrackChoice> combo,
            final DefaultComboBoxModel<TrackChoice> model,
            final String previousGuid) {
        if (model.getSize() == 0) {
            return;
        }
        if (previousGuid != null) {
            for (int i = 0; i < model.getSize(); i++) {
                final TrackChoice candidate = model.getElementAt(i);
                if (previousGuid.equals(candidate.track().guid())) {
                    combo.setSelectedIndex(i);
                    return;
                }
            }
        }
        combo.setSelectedIndex(0);
    }

    private static void collectTracks(final List<AnimationTrack> tracks, final List<AnimationTrack> sink) {
        for (final AnimationTrack t : tracks) {
            sink.add(t);
            collectTracks(t.children(), sink);
        }
    }

    private void updateTargetModeState() {
        final boolean byParam = useParameterTargetCheckbox.isSelected();
        targetAttrCombo.setEnabled(!byParam);
        targetTrackCombo.setEnabled(byParam);
        targetParamIdField.setEnabled(byParam);
    }

    private void wireEvents() {
        captureButton.addActionListener(e -> captureClipNow());
        useParameterTargetCheckbox.addActionListener(e -> {
            updateTargetModeState();
            invalidatePlan();
        });
        targetAttrCombo.addActionListener(e -> invalidatePlan());
        targetTrackCombo.addActionListener(e -> invalidatePlan());
        offsetFrameSpinner.addChangeListener(e -> invalidatePlan());
        replaceRangeCheckbox.addActionListener(e -> invalidatePlan());
        missingPolicyCombo.addActionListener(e -> invalidatePlan());
        targetParamIdField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                invalidatePlan();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                invalidatePlan();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                invalidatePlan();
            }
        });
        previewButton.addActionListener(e -> previewNow());
        applyButton.addActionListener(e -> applyNow());
    }

    private void invalidatePlan() {
        latestPlan = null;
        latestRequest = null;
        applyButton.setEnabled(false);
    }

    private static int defaultStart(final AnimationScene s) {
        return s.workspaceEndFrame() > s.workspaceStartFrame() ? s.workspaceStartFrame() : s.startFrame();
    }

    private static int defaultEnd(final AnimationScene s) {
        return s.workspaceEndFrame() > s.workspaceStartFrame()
                ? s.workspaceEndFrame()
                : s.startFrame() + Math.max(1, s.durationFrames());
    }

    JComboBox<?> sourceAttributeComboForTest() {
        return sourceAttrCombo;
    }

    JComboBox<?> targetAttributeComboForTest() {
        return targetAttrCombo;
    }

    JComboBox<?> targetTrackComboForTest() {
        return targetTrackCombo;
    }

    private record AttributeChoice(TrackAttributeRef ref) {
        @Override
        public String toString() {
            return ref.track().name() + " / " + ref.attribute().name() + " ("
                    + ref.attribute().keyframes().size() + ")";
        }
    }

    private record TrackChoice(AnimationTrack track, String displayLabel) {
        @Override
        public String toString() {
            return displayLabel;
        }
    }

    private final class PolicyRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final String display = value instanceof AnimationPasteMissingParameterPolicy policy
                    ? text.apply("tab.paste.policy." + policy.name().toLowerCase(java.util.Locale.ROOT))
                    : "";
            return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
        }
    }
}
