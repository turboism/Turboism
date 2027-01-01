package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrack.EffectParameterBakeResult;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/**
 * Workbench tab for inspecting timeline LipSync and EyeBlink effects on model tracks
 * ({@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3}) and baking them
 * onto editable Live2D parameter keyframe curves in a single native Undo step via
 * {@link AnimationTrack#bakeLipSyncToParameters(boolean)} and
 * {@link AnimationTrack#bakeEyeBlinkToParameters(boolean)}.
 */
public final class EffectBakePanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Runnable onSceneMutated;

    private final transient DefaultComboBoxModel<TrackItem> trackModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<TrackItem> trackCombo = new JComboBox<>(trackModel);

    private final transient JLabel lipSyncStatusValue = new JLabel();
    private final transient JTextArea lipSyncParamsArea = new JTextArea(3, 24);
    private final transient JLabel eyeBlinkStatusValue = new JLabel();
    private final transient JTextArea eyeBlinkParamsArea = new JTextArea(3, 24);

    private final transient JCheckBox clearSourceEffectCheckbox;
    private final transient JButton bakeLipSyncButton;
    private final transient JButton bakeEyeBlinkButton;
    private final transient JLabel statusLabel = new JLabel();
    private final transient JTextArea resultArea = new JTextArea(8, 50);

    private transient AnimationScene scene;
    private transient boolean sceneAvailable = true;
    private transient boolean writeUnsupported;

    /**
     * Creates the Effect Bake tab.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param onSceneMutated callback invoked after a successful bake mutation
     */
    public EffectBakePanel(
            final AnimationScene scene, final Function<String, String> text, final Runnable onSceneMutated) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        this.clearSourceEffectCheckbox = new JCheckBox(text.apply("tab.effectBake.option.clearSource"), true);
        this.bakeLipSyncButton = new JButton(text.apply("tab.effectBake.button.bakeLipSync"));
        this.bakeEyeBlinkButton = new JButton(text.apply("tab.effectBake.button.bakeEyeBlink"));

        buildLayout();
        wireEvents();
        rebindScene(scene, true);
    }

    /**
     * Rebinds this tab to a fresh or switched {@link AnimationScene}.
     *
     * @param newScene active animation scene
     * @param resetSelection whether to reset selected track and result area
     */
    public void rebindScene(final AnimationScene newScene, final boolean resetSelection) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.sceneAvailable = true;
        this.writeUnsupported = false;
        populateTracks(newScene, resetSelection);
        updateEffectDetails();
        updateActionButtons();
        if (resetSelection) {
            if (trackModel.getSize() == 0) {
                showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.effectBake.empty.tracks"));
            } else {
                showStatus(TurboismThemeTokens.textMuted(), text.apply("tab.effectBake.status.ready"), "");
            }
        }
    }

    /**
     * Updates whether an active animation scene is currently available for effect baking.
     *
     * @param available {@code true} when bound to an active scene, {@code false} when unavailable
     */
    public void setSceneAvailable(final boolean available) {
        this.sceneAvailable = available;
        updateActionButtons();
        if (!available) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
        } else {
            statusLabel.setForeground(TurboismThemeTokens.textMuted());
            statusLabel.setText(text.apply("tab.effectBake.status.ready"));
        }
    }

    /**
     * Returns whether the Bake LipSync button is currently enabled.
     *
     * @return {@code true} if Bake LipSync is enabled
     */
    public boolean isBakeLipSyncEnabled() {
        return bakeLipSyncButton.isEnabled();
    }

    /**
     * Returns whether the Bake EyeBlink button is currently enabled.
     *
     * @return {@code true} if Bake EyeBlink is enabled
     */
    public boolean isBakeEyeBlinkEnabled() {
        return bakeEyeBlinkButton.isEnabled();
    }

    /**
     * Sets whether the source effect should be cleared after baking (for tests and programmatic use).
     *
     * @param clearSourceEffect {@code true} to clear source effect attributes after baking
     */
    public void setClearSourceEffect(final boolean clearSourceEffect) {
        clearSourceEffectCheckbox.setSelected(clearSourceEffect);
    }

    /**
     * Returns whether the "Clear source effect after baking" checkbox is selected.
     *
     * @return {@code true} if selected
     */
    public boolean isClearSourceEffectSelected() {
        return clearSourceEffectCheckbox.isSelected();
    }

    /**
     * Returns the current result summary text (for tests).
     *
     * @return result text area contents
     */
    public String resultText() {
        return resultArea.getText();
    }

    /**
     * Returns the current status bar text (for tests).
     *
     * @return status label text
     */
    public String statusText() {
        return statusLabel.getText();
    }

    /**
     * Bakes the LipSync effect on the currently selected model track onto its target parameter curves.
     *
     * @return bake result, or {@code null} if blocked or failed
     */
    public EffectParameterBakeResult bakeLipSyncNow() {
        return bakeEffect(true);
    }

    /**
     * Bakes the EyeBlink effect on the currently selected model track onto its target parameter curves.
     *
     * @return bake result, or {@code null} if blocked or failed
     */
    public EffectParameterBakeResult bakeEyeBlinkNow() {
        return bakeEffect(false);
    }

    JComboBox<TrackItem> trackComboForTest() {
        return trackCombo;
    }

    JLabel lipSyncStatusLabelForTest() {
        return lipSyncStatusValue;
    }

    JLabel eyeBlinkStatusLabelForTest() {
        return eyeBlinkStatusValue;
    }

    private EffectParameterBakeResult bakeEffect(final boolean lipSync) {
        if (!sceneAvailable) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("error.noActiveScene"));
            updateActionButtons();
            return null;
        }
        final TrackItem selected = (TrackItem) trackCombo.getSelectedItem();
        if (selected == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.effectBake.empty.tracks"));
            return null;
        }
        final boolean clearSource = clearSourceEffectCheckbox.isSelected();
        final String effectName =
                text.apply(lipSync ? "tab.effectBake.lipSync.title" : "tab.effectBake.eyeBlink.title");
        try {
            final EffectParameterBakeResult result = lipSync
                    ? selected.track().bakeLipSyncToParameters(clearSource)
                    : selected.track().bakeEyeBlinkToParameters(clearSource);
            if (result.bakedParameterIds().isEmpty()) {
                final String emptyMsg = MessageFormat.format(
                        text.apply("tab.effectBake.result.emptyTargets"),
                        effectName,
                        selected.track().name());
                showStatus(TurboismThemeTokens.warningForeground(), emptyMsg);
                return result;
            }
            final String statusSummary = MessageFormat.format(
                    text.apply("tab.effectBake.status.baked"),
                    effectName,
                    String.valueOf(result.bakedParameterIds().size()),
                    String.valueOf(result.totalKeyframesWritten()));
            final String detailSummary = formatBakeResult(effectName, selected.track(), result);
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), statusSummary, detailSummary);
            return result;
        } catch (IllegalStateException ex) {
            if (isEffectMissingException(selected.track(), lipSync, ex)) {
                final String missingSummary = MessageFormat.format(
                        text.apply("tab.effectBake.error.effectMissing"),
                        effectName,
                        selected.track().name());
                final String detail =
                        ex.getMessage() != null && !ex.getMessage().isBlank() ? ex.getMessage() : missingSummary;
                showStatus(TurboismThemeTokens.warningForeground(), missingSummary, detail);
            } else {
                final String message =
                        ex.getMessage() != null && !ex.getMessage().isBlank()
                                ? ex.getMessage()
                                : ex.getClass().getSimpleName();
                showStatus(TurboismThemeTokens.errorForeground(), message);
            }
            return null;
        } catch (UnsupportedOperationException ex) {
            writeUnsupported = true;
            updateActionButtons();
            showStatus(
                    TurboismThemeTokens.warningForeground(),
                    text.apply("error.writeUnavailable"),
                    TimelineIssueFormatter.formatUnsupported(ex, text));
            return null;
        } catch (RuntimeException ex) {
            final String message =
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            showStatus(TurboismThemeTokens.errorForeground(), message);
            return null;
        }
    }

    private boolean isEffectMissingException(
            final AnimationTrack track, final boolean lipSync, final IllegalStateException ex) {
        final String msg = ex.getMessage() != null ? ex.getMessage().toLowerCase(Locale.ROOT) : "";
        if (msg.contains("closed")
                || msg.contains("disposed")
                || msg.contains("stale")
                || msg.contains("expired")
                || msg.contains("generation")) {
            return false;
        }
        if (msg.contains("no lipsync")
                || msg.contains("no eyeblink")
                || msg.contains("effect not present")
                || msg.contains("missing effect")
                || msg.contains("not configured")) {
            return true;
        }
        try {
            final Optional<?> effect = lipSync ? track.lipSyncEffect() : track.eyeBlinkEffect();
            return effect == null || effect.isEmpty();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private String formatBakeResult(
            final String effectName, final AnimationTrack track, final EffectParameterBakeResult result) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                text.apply("tab.effectBake.result.header"),
                effectName,
                track.name(),
                String.valueOf(result.bakedParameterIds().size()),
                String.valueOf(result.totalKeyframesWritten())));
        sb.append('\n');
        sb.append(text.apply(
                result.clearedSourceEffect()
                        ? "tab.effectBake.result.sourceCleared"
                        : "tab.effectBake.result.sourcePreserved"));
        sb.append("\n\n").append(text.apply("tab.effectBake.result.perParameterHeader"));
        final Map<ParameterId, Integer> counts = result.keyframeCountsByParameter();
        for (final ParameterId paramId : result.bakedParameterIds()) {
            final int count = counts.getOrDefault(paramId, 0);
            sb.append('\n')
                    .append(MessageFormat.format(
                            text.apply("tab.effectBake.result.perParameterLine"),
                            paramId.value(),
                            String.valueOf(count)));
        }
        return sb.toString();
    }

    private void buildLayout() {
        final JPanel topSection = new JPanel(new BorderLayout(8, 8));

        final JPanel trackPanel = new JPanel(new GridBagLayout());
        trackPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.effectBake.track.title")));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.gridy = 0;
        trackPanel.add(new JLabel(text.apply("tab.effectBake.track.label")), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        trackPanel.add(trackCombo, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.NONE;
        trackPanel.add(clearSourceEffectCheckbox, gbc);

        topSection.add(trackPanel, BorderLayout.NORTH);

        final JPanel cardsPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        cardsPanel.add(
                buildEffectCard(text.apply("tab.effectBake.lipSync.title"), lipSyncStatusValue, lipSyncParamsArea));
        cardsPanel.add(
                buildEffectCard(text.apply("tab.effectBake.eyeBlink.title"), eyeBlinkStatusValue, eyeBlinkParamsArea));
        topSection.add(cardsPanel, BorderLayout.CENTER);

        add(topSection, BorderLayout.NORTH);

        resultArea.setEditable(false);
        resultArea.setLineWrap(true);
        resultArea.setWrapStyleWord(true);
        final JScrollPane resultScroll = new JScrollPane(resultArea);
        resultScroll.setPreferredSize(new Dimension(600, 170));
        resultScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.effectBake.result.title")));
        add(resultScroll, BorderLayout.CENTER);

        final JPanel actionBar = new JPanel(new BorderLayout(8, 0));
        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("tab.effectBake.status.ready"));
        actionBar.add(statusLabel, BorderLayout.CENTER);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(bakeLipSyncButton);
        buttons.add(bakeEyeBlinkButton);
        actionBar.add(buttons, BorderLayout.EAST);
        add(actionBar, BorderLayout.SOUTH);
    }

    private JPanel buildEffectCard(final String title, final JLabel statusValue, final JTextArea paramsArea) {
        final JPanel card = new JPanel(new BorderLayout(4, 6));
        card.setBorder(BorderFactory.createTitledBorder(title));

        final JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        statusRow.add(new JLabel(text.apply("tab.effectBake.effect.statusLabel")));
        statusRow.add(statusValue);
        card.add(statusRow, BorderLayout.NORTH);

        paramsArea.setEditable(false);
        paramsArea.setLineWrap(true);
        paramsArea.setWrapStyleWord(true);
        final JScrollPane paramsScroll = new JScrollPane(paramsArea);
        paramsScroll.setPreferredSize(new Dimension(260, 72));
        paramsScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.effectBake.effect.targetsLabel")));
        card.add(paramsScroll, BorderLayout.CENTER);

        return card;
    }

    private void wireEvents() {
        trackCombo.addActionListener(e -> {
            updateEffectDetails();
            updateActionButtons();
        });
        bakeLipSyncButton.addActionListener(e -> bakeLipSyncNow());
        bakeEyeBlinkButton.addActionListener(e -> bakeEyeBlinkNow());
    }

    private void populateTracks(final AnimationScene targetScene, final boolean resetSelection) {
        final String previousGuid = !resetSelection && trackCombo.getSelectedItem() instanceof TrackItem item
                ? item.track().guid()
                : null;
        final List<AnimationTrack> modelTracks = new ArrayList<>();
        collectModelTracks(targetScene.tracks(), modelTracks);

        trackModel.removeAllElements();
        int restoreIndex = 0;
        for (int i = 0; i < modelTracks.size(); i++) {
            final AnimationTrack track = modelTracks.get(i);
            trackModel.addElement(new TrackItem(track, text));
            if (previousGuid != null && previousGuid.equals(track.guid())) {
                restoreIndex = i;
            }
        }
        if (trackModel.getSize() > 0) {
            trackCombo.setSelectedIndex(restoreIndex);
        }
    }

    private static void collectModelTracks(final List<AnimationTrack> tracks, final List<AnimationTrack> out) {
        if (tracks == null) {
            return;
        }
        for (final AnimationTrack track : tracks) {
            if (track.kind() == AnimationTrackKind.LIVE2D_MODEL || track.kind() == AnimationTrackKind.MOC3) {
                out.add(track);
            }
            collectModelTracks(track.children(), out);
        }
    }

    private void updateEffectDetails() {
        final TrackItem selected = (TrackItem) trackCombo.getSelectedItem();
        if (selected == null) {
            lipSyncStatusValue.setText(text.apply("tab.effectBake.effect.notConfigured"));
            lipSyncStatusValue.setForeground(TurboismThemeTokens.textMuted());
            lipSyncParamsArea.setText(text.apply("tab.effectBake.effect.noTargets"));
            eyeBlinkStatusValue.setText(text.apply("tab.effectBake.effect.notConfigured"));
            eyeBlinkStatusValue.setForeground(TurboismThemeTokens.textMuted());
            eyeBlinkParamsArea.setText(text.apply("tab.effectBake.effect.noTargets"));
            return;
        }
        final Optional<AnimationLipSyncEffect> lipSync = safeLipSyncEffect(selected.track());
        if (lipSync.isPresent()) {
            final AnimationLipSyncEffect eff = lipSync.get();
            lipSyncStatusValue.setText(formatEffectStatus(eff.active(), eff.name()));
            lipSyncStatusValue.setForeground(
                    eff.active() ? TurboismThemeTokens.successForeground() : TurboismThemeTokens.warningForeground());
            lipSyncParamsArea.setText(formatTargetParameters(eff.targetParameterIds()));
        } else {
            lipSyncStatusValue.setText(text.apply("tab.effectBake.effect.notConfigured"));
            lipSyncStatusValue.setForeground(TurboismThemeTokens.textMuted());
            lipSyncParamsArea.setText(text.apply("tab.effectBake.effect.noTargets"));
        }

        final Optional<AnimationEyeBlinkEffect> eyeBlink = safeEyeBlinkEffect(selected.track());
        if (eyeBlink.isPresent()) {
            final AnimationEyeBlinkEffect eff = eyeBlink.get();
            eyeBlinkStatusValue.setText(formatEffectStatus(eff.active(), eff.name()));
            eyeBlinkStatusValue.setForeground(
                    eff.active() ? TurboismThemeTokens.successForeground() : TurboismThemeTokens.warningForeground());
            eyeBlinkParamsArea.setText(formatTargetParameters(eff.targetParameterIds()));
        } else {
            eyeBlinkStatusValue.setText(text.apply("tab.effectBake.effect.notConfigured"));
            eyeBlinkStatusValue.setForeground(TurboismThemeTokens.textMuted());
            eyeBlinkParamsArea.setText(text.apply("tab.effectBake.effect.noTargets"));
        }
    }

    private Optional<AnimationLipSyncEffect> safeLipSyncEffect(final AnimationTrack track) {
        try {
            final Optional<AnimationLipSyncEffect> result = track.lipSyncEffect();
            return result != null ? result : Optional.empty();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private Optional<AnimationEyeBlinkEffect> safeEyeBlinkEffect(final AnimationTrack track) {
        try {
            final Optional<AnimationEyeBlinkEffect> result = track.eyeBlinkEffect();
            return result != null ? result : Optional.empty();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private String formatEffectStatus(final boolean active, final String name) {
        final String stateText = text.apply(active ? "tab.effectBake.effect.active" : "tab.effectBake.effect.inactive");
        if (name == null || name.isBlank()) {
            return stateText;
        }
        return stateText + " (" + name + ")";
    }

    private String formatTargetParameters(final List<ParameterId> targetParameterIds) {
        if (targetParameterIds == null || targetParameterIds.isEmpty()) {
            return text.apply("tab.effectBake.effect.noTargets");
        }
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < targetParameterIds.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(targetParameterIds.get(i).value());
        }
        return sb.toString();
    }

    private void updateActionButtons() {
        final boolean enabled = sceneAvailable && !writeUnsupported && trackCombo.getSelectedItem() != null;
        bakeLipSyncButton.setEnabled(enabled);
        bakeEyeBlinkButton.setEnabled(enabled);
    }

    private void showStatus(final Color foreground, final String statusText, final String detailText) {
        statusLabel.setForeground(foreground);
        statusLabel.setText(statusText);
        resultArea.setText(detailText);
    }

    private void showStatus(final Color foreground, final String message) {
        showStatus(foreground, message, message);
    }

    record TrackItem(AnimationTrack track, Function<String, String> text) {
        @Override
        public String toString() {
            return track.name() + " [" + CurveDisplayNames.trackKindName(track.kind(), text) + "]";
        }
    }
}
