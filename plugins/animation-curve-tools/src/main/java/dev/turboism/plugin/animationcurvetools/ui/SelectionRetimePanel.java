package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner;
import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner.TrackAttributeRef;
import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/**
 * Workbench tab for multi-track selection retiming across animated attributes, scene
 * {@link AnimationScene#markers()}, and track {@link AnimationTrack#userDataEvents()} with dry-run
 * preflight via {@link AnimationScene#planSelectionRetime(AnimationSelectionRetimeRequest)} and
 * single-Undo commit via {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)}.
 */
public final class SelectionRetimePanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final String PRESET_NONE = "__PRESERVE__";

    private final transient Function<String, String> text;
    private final transient Runnable onSceneMutated;

    private final transient DefaultListModel<AttributeItem> attrModel = new DefaultListModel<>();
    private final transient JList<AttributeItem> attrList = new JList<>(attrModel);
    private final transient DefaultListModel<MarkerItem> markerModel = new DefaultListModel<>();
    private final transient JList<MarkerItem> markerList = new JList<>(markerModel);
    private final transient DefaultListModel<UserDataItem> userDataModel = new DefaultListModel<>();
    private final transient JList<UserDataItem> userDataList = new JList<>(userDataModel);

    private final transient JSpinner rangeStartSpinner;
    private final transient JSpinner rangeEndSpinner;
    private final transient JComboBox<AnimationRetimeAnchor> anchorCombo;
    private final transient JSpinner scaleFactorSpinner;
    private final transient JComboBox<Object> intervalPresetCombo;

    private final transient JTextArea previewArea = new JTextArea(7, 50);
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton previewButton;
    private final transient JButton applyButton;

    private transient AnimationScene scene;
    private transient AnimationSelectionRetimeRequest latestRequest;
    private transient AnimationSelectionRetimePlan latestPlan;
    private transient boolean writeUnsupported;
    private transient boolean sceneAvailable = true;

    /**
     * Creates the Multi-Track Selection Retime tab.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param onSceneMutated callback invoked after a successful commit
     */
    public SelectionRetimePanel(
            final AnimationScene scene, final Function<String, String> text, final Runnable onSceneMutated) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final int defaultStart = defaultStart(scene);
        final int defaultEnd = defaultEnd(scene);
        rangeStartSpinner = new JSpinner(new SpinnerNumberModel(defaultStart, -100_000, 100_000, 1));
        rangeEndSpinner = new JSpinner(new SpinnerNumberModel(defaultEnd, -100_000, 100_000, 1));

        anchorCombo = new JComboBox<>(AnimationRetimeAnchor.values());
        anchorCombo.setRenderer(new AnchorRenderer());
        scaleFactorSpinner = new JSpinner(new SpinnerNumberModel(1.25, 0.05, 20.0, 0.05));

        intervalPresetCombo = new JComboBox<>();
        intervalPresetCombo.addItem(PRESET_NONE);
        for (final AnimationEasingPreset preset : AnimationEasingPreset.values()) {
            intervalPresetCombo.addItem(preset);
        }
        intervalPresetCombo.setRenderer(new PresetRenderer());

        previewButton = new JButton(text.apply("button.preview"));
        applyButton = new JButton(text.apply("tab.retime.button.apply"));
        applyButton.setEnabled(false);

        buildLayout();
        wireEvents();
        rebindScene(scene, true);
    }

    /**
     * Rebinds this tab to a fresh or switched {@link AnimationScene}.
     *
     * @param newScene active animation scene
     * @param resetRange whether to reset range spinners and select all items by default
     */
    public void rebindScene(final AnimationScene newScene, final boolean resetRange) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.writeUnsupported = false;
        this.sceneAvailable = true;
        previewButton.setEnabled(true);
        if (resetRange) {
            rangeStartSpinner.setValue(defaultStart(newScene));
            rangeEndSpinner.setValue(defaultEnd(newScene));
        }
        populateItems(newScene, resetRange);
        invalidatePlan();
    }

    /**
     * Updates whether an active animation scene is currently available for preview and commit.
     *
     * @param available {@code true} when bound to an active scene, {@code false} when unavailable
     */
    public void setSceneAvailable(final boolean available) {
        this.sceneAvailable = available;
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
     * Sets retime parameters programmatically (for tests).
     *
     * @param startFrame inclusive selection start frame
     * @param endFrame inclusive selection end frame
     * @param anchor fixed anchor endpoint
     * @param scaleFactor positive finite scale factor
     * @param optionalPreset optional easing preset override, or {@code null} to preserve existing
     */
    public void setParameters(
            final int startFrame,
            final int endFrame,
            final AnimationRetimeAnchor anchor,
            final double scaleFactor,
            final AnimationEasingPreset optionalPreset) {
        rangeStartSpinner.setValue(startFrame);
        rangeEndSpinner.setValue(endFrame);
        anchorCombo.setSelectedItem(Objects.requireNonNull(anchor, "anchor"));
        scaleFactorSpinner.setValue(scaleFactor);
        intervalPresetCombo.setSelectedItem(optionalPreset == null ? PRESET_NONE : optionalPreset);
        invalidatePlan();
    }

    /**
     * Runs a side-effect-free preflight via
     * {@link AnimationScene#planSelectionRetime(AnimationSelectionRetimeRequest)}.
     *
     * @return computed retime plan, or {@code null} if local parameter validation failed
     */
    public AnimationSelectionRetimePlan previewNow() {
        if (!sceneAvailable) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
            previewArea.setText(text.apply("error.noActiveScene"));
            applyButton.setEnabled(false);
            return null;
        }
        final double scaleFactor = ((Number) scaleFactorSpinner.getValue()).doubleValue();
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("tab.retime.error.invalidScale"));
            previewArea.setText(text.apply("tab.retime.error.invalidScale"));
            applyButton.setEnabled(false);
            return null;
        }
        final int rangeStart = ((Number) rangeStartSpinner.getValue()).intValue();
        final int rangeEnd = ((Number) rangeEndSpinner.getValue()).intValue();
        if (rangeStart > rangeEnd) {
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.invalidFrameRange"));
            previewArea.setText(text.apply("error.invalidFrameRange"));
            applyButton.setEnabled(false);
            return null;
        }

        final Map<String, List<Integer>> selectedKeysByAttr = new LinkedHashMap<>();
        final Map<String, Map<Integer, AnimationEasingPreset>> intervalPresets = new LinkedHashMap<>();
        final AnimationEasingPreset chosenPreset =
                intervalPresetCombo.getSelectedItem() instanceof AnimationEasingPreset p ? p : null;

        for (final AttributeItem item : attrList.getSelectedValuesList()) {
            final List<Integer> frames = new ArrayList<>();
            for (final AnimationKeyframe kf : item.ref().attribute().keyframes()) {
                if (kf.frame() >= rangeStart && kf.frame() <= rangeEnd) {
                    frames.add(kf.frame());
                }
            }
            frames.sort(Integer::compareTo);
            if (!frames.isEmpty()) {
                final String guid = item.ref().attribute().guid();
                selectedKeysByAttr.put(guid, frames);
                if (chosenPreset != null && frames.size() >= 2) {
                    final Map<Integer, AnimationEasingPreset> perStart = new LinkedHashMap<>();
                    for (int i = 0; i < frames.size() - 1; i++) {
                        perStart.put(frames.get(i), chosenPreset);
                    }
                    intervalPresets.put(guid, perStart);
                }
            }
        }

        final List<Integer> selectedMarkers = new ArrayList<>();
        for (final MarkerItem marker : markerList.getSelectedValuesList()) {
            if (marker.frame() >= rangeStart && marker.frame() <= rangeEnd) {
                selectedMarkers.add(marker.frame());
            }
        }
        selectedMarkers.sort(Integer::compareTo);

        final Map<String, List<Integer>> selectedUserData = new LinkedHashMap<>();
        for (final UserDataItem ud : userDataList.getSelectedValuesList()) {
            if (ud.frame() >= rangeStart && ud.frame() <= rangeEnd) {
                selectedUserData
                        .computeIfAbsent(ud.trackGuid(), k -> new ArrayList<>())
                        .add(ud.frame());
            }
        }
        for (final List<Integer> list : selectedUserData.values()) {
            list.sort(Integer::compareTo);
        }

        if (selectedKeysByAttr.isEmpty() && selectedMarkers.isEmpty() && selectedUserData.isEmpty()) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("tab.retime.error.emptySelection"));
            previewArea.setText(text.apply("tab.retime.error.emptySelection"));
            applyButton.setEnabled(false);
            return null;
        }

        final AnimationRetimeAnchor anchor = (AnimationRetimeAnchor) anchorCombo.getSelectedItem();
        final AnimationSelectionRetimeRequest request = new AnimationSelectionRetimeRequest(
                selectedKeysByAttr,
                selectedMarkers,
                selectedUserData,
                anchor != null ? anchor : AnimationRetimeAnchor.EARLIEST,
                scaleFactor,
                intervalPresets);

        try {
            final AnimationSelectionRetimePlan plan = scene.planSelectionRetime(request);
            this.latestRequest = request;
            this.latestPlan = plan;
            renderPlan(plan);
            applyButton.setEnabled(sceneAvailable && !writeUnsupported && plan.isValid());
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
     * Commits the latest valid retime plan via
     * {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)}.
     *
     * @return retime execution result, or {@code null} when blocked or failed
     */
    public AnimationSelectionRetimeResult applyNow() {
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
            final AnimationSelectionRetimeResult result = scene.retimeSelection(latestRequest);
            latestPlan = null;
            final String summary = MessageFormat.format(
                    text.apply("tab.retime.status.applied"),
                    String.valueOf(result.affectedAttributes()),
                    String.valueOf(result.movedKeyframes()),
                    String.valueOf(result.movedMarkers()),
                    String.valueOf(result.movedUserDataEvents()),
                    String.valueOf(result.anchorFrame()));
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
     * Returns whether the Apply Retime button is currently enabled (for tests).
     *
     * @return {@code true} if Apply Retime is enabled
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

    private void renderPlan(final AnimationSelectionRetimePlan plan) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                text.apply("tab.retime.preview.summary"),
                String.valueOf(plan.anchorFrame()),
                String.format(java.util.Locale.ROOT, "%.3fx", plan.scaleFactor()),
                String.valueOf(plan.attributePlans().size()),
                String.valueOf(plan.totalMovedKeyframes()),
                String.valueOf(plan.markerMoves().size()),
                String.valueOf(plan.userDataEventMoves().size())));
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
        // Top 3-column selection lists: attributes, markers, user data events
        final JPanel listsPanel = new JPanel(new GridLayout(1, 3, 8, 4));
        listsPanel.add(wrapList(attrList, text.apply("tab.retime.list.attributes")));
        listsPanel.add(wrapList(markerList, text.apply("tab.retime.list.markers")));
        listsPanel.add(wrapList(userDataList, text.apply("tab.retime.list.userData")));
        listsPanel.setPreferredSize(new Dimension(640, 175));
        add(listsPanel, BorderLayout.NORTH);

        // Middle: parameters + preview
        final JPanel centerPanel = new JPanel(new BorderLayout(6, 6));
        final JPanel paramsPanel = new JPanel(new GridBagLayout());
        paramsPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.retime.params.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 6);
        g.fill = GridBagConstraints.HORIZONTAL;

        g.gridx = 0;
        g.gridy = 0;
        g.weightx = 0.0;
        paramsPanel.add(new JLabel(text.apply("label.startFrame")), g);
        g.gridx = 1;
        g.weightx = 0.35;
        paramsPanel.add(rangeStartSpinner, g);
        g.gridx = 2;
        g.weightx = 0.0;
        paramsPanel.add(new JLabel(text.apply("label.endFrame")), g);
        g.gridx = 3;
        g.weightx = 0.35;
        paramsPanel.add(rangeEndSpinner, g);

        g.gridx = 0;
        g.gridy = 1;
        g.weightx = 0.0;
        paramsPanel.add(new JLabel(text.apply("tab.retime.anchor.label")), g);
        g.gridx = 1;
        g.weightx = 0.35;
        paramsPanel.add(anchorCombo, g);
        g.gridx = 2;
        g.weightx = 0.0;
        paramsPanel.add(new JLabel(text.apply("tab.retime.scale.label")), g);
        g.gridx = 3;
        g.weightx = 0.35;
        paramsPanel.add(scaleFactorSpinner, g);

        final JPanel quickScaleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (final double factor : new double[] {0.5, 0.75, 1.25, 1.5, 2.0}) {
            final JButton btn = new JButton(factor + "x");
            btn.addActionListener(e -> {
                scaleFactorSpinner.setValue(factor);
                invalidatePlan();
            });
            quickScaleRow.add(btn);
        }
        g.gridx = 0;
        g.gridy = 2;
        g.gridwidth = 4;
        paramsPanel.add(quickScaleRow, g);

        g.gridwidth = 1;
        g.gridx = 0;
        g.gridy = 3;
        g.weightx = 0.0;
        paramsPanel.add(new JLabel(text.apply("tab.retime.preset.label")), g);
        g.gridx = 1;
        g.gridwidth = 3;
        g.weightx = 1.0;
        paramsPanel.add(intervalPresetCombo, g);

        centerPanel.add(paramsPanel, BorderLayout.NORTH);

        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        final JScrollPane previewScroll = new JScrollPane(previewArea);
        previewScroll.setPreferredSize(new Dimension(480, 120));
        centerPanel.add(previewScroll, BorderLayout.CENTER);
        add(centerPanel, BorderLayout.CENTER);

        // Bottom action bar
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

    private static JPanel wrapList(final JList<?> list, final String title) {
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        final JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(title));
        panel.add(new JScrollPane(list), BorderLayout.CENTER);
        return panel;
    }

    private void populateItems(final AnimationScene targetScene, final boolean selectAllByDefault) {
        final Set<String> previousAttrGuids = new LinkedHashSet<>();
        final Set<Integer> previousMarkerFrames = new LinkedHashSet<>();
        final Set<UserDataKey> previousUserDataKeys = new LinkedHashSet<>();
        if (!selectAllByDefault) {
            for (final AttributeItem item : attrList.getSelectedValuesList()) {
                previousAttrGuids.add(item.ref().attribute().guid());
            }
            for (final MarkerItem marker : markerList.getSelectedValuesList()) {
                previousMarkerFrames.add(marker.frame());
            }
            for (final UserDataItem userData : userDataList.getSelectedValuesList()) {
                previousUserDataKeys.add(new UserDataKey(userData.trackGuid(), userData.frame()));
            }
        }

        attrModel.clear();
        for (final TrackAttributeRef ref : CurveBatchPlanner.collectAllAttributes(targetScene)) {
            attrModel.addElement(new AttributeItem(ref));
        }
        if (selectAllByDefault) {
            selectAll(attrList, attrModel.getSize());
        } else {
            selectMatching(
                    attrList,
                    attrModel,
                    item -> previousAttrGuids.contains(item.ref().attribute().guid()));
        }

        markerModel.clear();
        targetScene.markers().entrySet().stream()
                .sorted(Comparator.comparingInt(Map.Entry::getKey))
                .forEach(e -> markerModel.addElement(new MarkerItem(e.getKey(), e.getValue())));
        if (selectAllByDefault) {
            selectAll(markerList, markerModel.getSize());
        } else {
            selectMatching(markerList, markerModel, item -> previousMarkerFrames.contains(item.frame()));
        }

        userDataModel.clear();
        collectUserData(targetScene.tracks(), userDataModel);
        if (selectAllByDefault) {
            selectAll(userDataList, userDataModel.getSize());
        } else {
            selectMatching(
                    userDataList,
                    userDataModel,
                    item -> previousUserDataKeys.contains(new UserDataKey(item.trackGuid(), item.frame())));
        }
    }

    private static <T> void selectMatching(
            final JList<T> list, final DefaultListModel<T> model, final Predicate<T> matcher) {
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < model.getSize(); i++) {
            if (matcher.test(model.getElementAt(i))) {
                indices.add(i);
            }
        }
        if (indices.isEmpty()) {
            list.clearSelection();
            return;
        }
        list.setSelectedIndices(indices.stream().mapToInt(Integer::intValue).toArray());
    }

    private static void collectUserData(final List<AnimationTrack> tracks, final DefaultListModel<UserDataItem> sink) {
        for (final AnimationTrack track : tracks) {
            track.userDataEvents().entrySet().stream()
                    .sorted(Comparator.comparingInt(Map.Entry::getKey))
                    .forEach(e ->
                            sink.addElement(new UserDataItem(track.guid(), track.name(), e.getKey(), e.getValue())));
            collectUserData(track.children(), sink);
        }
    }

    private static void selectAll(final JList<?> list, final int size) {
        if (size <= 0) {
            list.clearSelection();
            return;
        }
        final int[] idx = new int[size];
        for (int i = 0; i < size; i++) {
            idx[i] = i;
        }
        list.setSelectedIndices(idx);
    }

    private void wireEvents() {
        attrList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                invalidatePlan();
            }
        });
        markerList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                invalidatePlan();
            }
        });
        userDataList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                invalidatePlan();
            }
        });
        rangeStartSpinner.addChangeListener(e -> invalidatePlan());
        rangeEndSpinner.addChangeListener(e -> invalidatePlan());
        anchorCombo.addActionListener(e -> invalidatePlan());
        scaleFactorSpinner.addChangeListener(e -> invalidatePlan());
        intervalPresetCombo.addActionListener(e -> invalidatePlan());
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

    JList<?> attributeListForTest() {
        return attrList;
    }

    JList<?> markerListForTest() {
        return markerList;
    }

    JList<?> userDataListForTest() {
        return userDataList;
    }

    JComboBox<Object> intervalPresetComboForTest() {
        return intervalPresetCombo;
    }

    private record UserDataKey(String trackGuid, int frame) {}

    private record AttributeItem(TrackAttributeRef ref) {
        @Override
        public String toString() {
            return ref.track().name() + " / " + ref.attribute().name() + " ("
                    + ref.attribute().keyframes().size() + ")";
        }
    }

    private record MarkerItem(int frame, String label) {
        @Override
        public String toString() {
            return "f" + frame + ": " + label;
        }
    }

    private record UserDataItem(String trackGuid, String trackName, int frame, String payload) {
        @Override
        public String toString() {
            return trackName + " @f" + frame + ": " + payload;
        }
    }

    private final class AnchorRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final String display = value instanceof AnimationRetimeAnchor anchor
                    ? text.apply("tab.retime.anchor." + anchor.name().toLowerCase(java.util.Locale.ROOT))
                    : "";
            return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
        }
    }

    private final class PresetRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final String display;
            if (PRESET_NONE.equals(value)) {
                display = text.apply("tab.retime.preset.preserve");
            } else if (value instanceof AnimationEasingPreset preset) {
                display = CurveDisplayNames.familyName(preset.family(), text)
                        + " / "
                        + CurveDisplayNames.presetName(preset, text);
            } else {
                display = "";
            }
            return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
        }
    }
}
