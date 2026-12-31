package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner;
import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner.BatchPlan;
import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner.TrackAttributeRef;
import dev.turboism.plugin.animationcurvetools.domain.FavoriteEasingPresetStore;
import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Workbench tab for applying the 25 standard {@link AnimationEasingPreset} curves across 8
 * families with favorite pinning, tidying out-of-range Bezier handles, and destructively baking
 * stepped keyframes ({@code stepFrames >= 2}) via {@link AnimationScene#applyKeyframeBatch(List)}.
 */
public final class EasingRefinementPanel extends JPanel {

    /** Curve refinement operation modes available on this tab. */
    public enum OperationMode {
        /** Apply a named cubic-Bezier easing preset to intervals in range. */
        APPLY_EASING_PRESET,
        /** Clamp out-of-range Bezier handles in range to restore time monotonicity. */
        TIDY_HANDLES,
        /** Destructively sample float curves every N frames as {@code STEP} keyframes. */
        APPLY_FRAME_STEP
    }

    private static final long serialVersionUID = 1L;
    private static final String CATEGORY_ALL = "__ALL__";
    private static final String CATEGORY_FAVORITES = "__FAVORITES__";
    private static final String CARD_PRESET_GRID = "GRID";
    private static final String CARD_PRESET_EMPTY = "EMPTY";
    private static final List<String> FAMILIES =
            List.of("Basic", "Cubic", "Sine", "Quad", "Quart", "Quint", "Expo", "Circ");

    private final transient Function<String, String> text;
    private final transient FavoriteEasingPresetStore favoriteStore;
    private final transient Runnable onSceneMutated;

    private final transient List<AttributeEntry> allFloatAttributes = new ArrayList<>();
    private final transient Set<String> selectedGuids = new LinkedHashSet<>();
    private final transient DefaultListModel<AttributeEntry> attributeModel = new DefaultListModel<>();
    private final transient JList<AttributeEntry> attributeList = new JList<>(attributeModel);
    private final transient JTextField trackFilterField = new JTextField();
    private final transient JSpinner startFrameSpinner;
    private final transient JSpinner endFrameSpinner;

    private final transient JRadioButton easingModeRadio;
    private final transient JRadioButton tidyModeRadio;
    private final transient JRadioButton frameStepModeRadio;
    private final transient CardLayout modeCardLayout = new CardLayout();
    private final transient JPanel modeCardPanel = new JPanel(modeCardLayout);

    private final transient JComboBox<String> familyFilterCombo = new JComboBox<>();
    private final transient JTextField presetSearchField = new JTextField();
    private final transient CardLayout presetContentCardLayout = new CardLayout();
    private final transient JPanel presetContentPanel = new JPanel(presetContentCardLayout);
    private final transient JPanel presetGridPanel = new JPanel(new GridLayout(0, 3, 8, 8));
    private final transient JLabel emptyStateLabel = new JLabel("", SwingConstants.CENTER);
    private final transient JButton showAllPresetsButton;
    private final transient Map<AnimationEasingPreset, EasingCurveThumbnail> thumbnails = new LinkedHashMap<>();
    private final transient Map<AnimationEasingPreset, JPanel> presetCards = new LinkedHashMap<>();
    private final transient JSpinner stepFramesSpinner;

    private final transient JTextArea previewArea = new JTextArea(6, 48);
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton previewButton;
    private final transient JButton applyButton;

    private transient AnimationScene scene;
    private transient OperationMode currentMode = OperationMode.APPLY_EASING_PRESET;
    private transient AnimationEasingPreset selectedPreset = AnimationEasingPreset.CUBIC_IN_OUT;
    private transient BatchPlan latestPlan;
    private transient boolean updatingModel;
    private transient boolean writeUnsupported;
    private transient boolean sceneAvailable = true;

    /**
     * Creates the Easing Presets &amp; Curve Refinement tab.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param favoriteStore favorite preset store
     * @param onSceneMutated callback invoked after a successful commit so sibling tabs refresh
     */
    public EasingRefinementPanel(
            final AnimationScene scene,
            final Function<String, String> text,
            final FavoriteEasingPresetStore favoriteStore,
            final Runnable onSceneMutated) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.favoriteStore = Objects.requireNonNull(favoriteStore, "favoriteStore");
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final int defaultStart = defaultStart(scene);
        final int defaultEnd = defaultEnd(scene);
        startFrameSpinner = new JSpinner(new SpinnerNumberModel(defaultStart, -100_000, 100_000, 1));
        endFrameSpinner = new JSpinner(new SpinnerNumberModel(defaultEnd, -100_000, 100_000, 1));
        stepFramesSpinner = new JSpinner(new SpinnerNumberModel(2, 2, 120, 1));

        easingModeRadio = new JRadioButton(text.apply("tab.easing.mode.preset"), true);
        tidyModeRadio = new JRadioButton(text.apply("tab.easing.mode.tidy"), false);
        frameStepModeRadio = new JRadioButton(text.apply("tab.easing.mode.frameStep"), false);
        final ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(easingModeRadio);
        modeGroup.add(tidyModeRadio);
        modeGroup.add(frameStepModeRadio);

        showAllPresetsButton = new JButton(text.apply("tab.easing.empty.showAll"));
        previewButton = new JButton(text.apply("button.preview"));
        applyButton = new JButton(text.apply("button.apply"));
        applyButton.setEnabled(false);

        populateCategoryCombo();
        buildLayout();
        wireEvents();
        populateAttributes(scene, true);
        rebuildPresetGrid();
    }

    /**
     * Rebinds this tab to a fresh or switched {@link AnimationScene}.
     *
     * @param newScene active animation scene
     * @param resetRange whether to reset frame spinners to the scene's default work area
     */
    public void rebindScene(final AnimationScene newScene, final boolean resetRange) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.writeUnsupported = false;
        this.sceneAvailable = true;
        previewButton.setEnabled(true);
        if (resetRange) {
            startFrameSpinner.setValue(defaultStart(newScene));
            endFrameSpinner.setValue(defaultEnd(newScene));
        }
        populateAttributes(newScene, resetRange);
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
     * Switches the active refinement mode programmatically (used by quick actions and tests).
     *
     * @param mode target operation mode
     */
    public void selectMode(final OperationMode mode) {
        this.currentMode = Objects.requireNonNull(mode, "mode");
        switch (mode) {
            case APPLY_EASING_PRESET -> easingModeRadio.setSelected(true);
            case TIDY_HANDLES -> tidyModeRadio.setSelected(true);
            case APPLY_FRAME_STEP -> frameStepModeRadio.setSelected(true);
        }
        modeCardLayout.show(modeCardPanel, mode.name());
        invalidatePlan();
    }

    /**
     * Refreshes the preset card grid after asynchronous favorites loading completes.
     */
    public void refreshFavoritesView() {
        rebuildPresetGrid();
    }

    /**
     * Selects a specific easing preset programmatically (for tests and quick actions).
     *
     * @param preset easing preset to select
     */
    public void selectPreset(final AnimationEasingPreset preset) {
        this.selectedPreset = Objects.requireNonNull(preset, "preset");
        for (final Map.Entry<AnimationEasingPreset, EasingCurveThumbnail> entry : thumbnails.entrySet()) {
            entry.getValue().setSelected(entry.getKey() == selectedPreset);
        }
        for (final Map.Entry<AnimationEasingPreset, JPanel> entry : presetCards.entrySet()) {
            entry.getValue().setBorder(createCardBorder(entry.getKey() == selectedPreset));
            entry.getValue().repaint();
        }
        invalidatePlan();
    }

    /**
     * Sets the frame range and stepping stride programmatically (for tests).
     *
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param stepFrames stepping stride ({@code >= 2})
     */
    public void setParameters(final int startFrame, final int endFrame, final int stepFrames) {
        startFrameSpinner.setValue(startFrame);
        endFrameSpinner.setValue(endFrame);
        stepFramesSpinner.setValue(Math.max(2, stepFrames));
        invalidatePlan();
    }

    /**
     * Runs a side-effect-free preflight preview and updates the preview area and Apply button.
     *
     * @return computed batch plan
     */
    public BatchPlan previewNow() {
        if (!sceneAvailable) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
            previewArea.setText(text.apply("error.noActiveScene"));
            applyButton.setEnabled(false);
            return null;
        }
        final int startFrame = ((Number) startFrameSpinner.getValue()).intValue();
        final int endFrame = ((Number) endFrameSpinner.getValue()).intValue();
        final int stepFrames = ((Number) stepFramesSpinner.getValue()).intValue();

        final BatchPlan plan =
                switch (currentMode) {
                    case APPLY_EASING_PRESET ->
                        CurveBatchPlanner.planEasingPreset(scene, selectedGuids, startFrame, endFrame, selectedPreset);
                    case TIDY_HANDLES -> CurveBatchPlanner.planTidyHandles(scene, selectedGuids, startFrame, endFrame);
                    case APPLY_FRAME_STEP ->
                        CurveBatchPlanner.planFrameStep(scene, selectedGuids, startFrame, endFrame, stepFrames);
                };
        this.latestPlan = plan;
        renderPlanSummary(plan, startFrame, endFrame, stepFrames);
        applyButton.setEnabled(sceneAvailable && !writeUnsupported && plan.canCommit());
        return plan;
    }

    /**
     * Commits the latest valid preflight plan via {@link AnimationScene#applyKeyframeBatch(List)}
     * inside a single native Undo transaction.
     *
     * @return batch execution result, or {@code null} when blocked or failed
     */
    public AnimationKeyframeBatchResult applyNow() {
        if (!sceneAvailable) {
            applyButton.setEnabled(false);
            return null;
        }
        final BatchPlan plan = latestPlan != null ? latestPlan : previewNow();
        if (!sceneAvailable || writeUnsupported || plan == null || !plan.canCommit()) {
            return null;
        }
        applyButton.setEnabled(false);
        try {
            final AnimationKeyframeBatchResult result = scene.applyKeyframeBatch(plan.operations());
            latestPlan = null;
            final String summary = MessageFormat.format(
                    text.apply("tab.easing.status.applied"),
                    String.valueOf(result.appliedOperations()),
                    String.valueOf(result.affectedAttributes()),
                    String.valueOf(result.materializedKeyframes()));
            statusLabel.setForeground(TurboismThemeTokens.successForeground());
            statusLabel.setText(summary);
            previewArea.setText(summary);
            onSceneMutated.run();
            return result;
        } catch (AnimationTimelineEditException ex) {
            final String msg = TimelineIssueFormatter.formatEditException(ex, text);
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.validationFailed"));
            previewArea.setText(msg);
            return null;
        } catch (UnsupportedOperationException ex) {
            writeUnsupported = true;
            final String msg = TimelineIssueFormatter.formatUnsupported(ex, text);
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.writeUnavailable"));
            previewArea.setText(msg);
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
     * Returns whether the Apply button is currently enabled (for tests).
     *
     * @return {@code true} if Apply is enabled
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

    /**
     * Returns the currently selected easing preset (for tests).
     *
     * @return selected easing preset
     */
    public AnimationEasingPreset selectedPreset() {
        return selectedPreset;
    }

    private void buildLayout() {
        // Left panel: track/attribute picker + frame range
        final JPanel leftPanel = new JPanel(new BorderLayout(6, 6));
        leftPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.easing.tracks.title")));

        final JPanel filterBar = new JPanel(new BorderLayout(4, 4));
        filterBar.add(new JLabel(text.apply("label.filter")), BorderLayout.WEST);
        filterBar.add(trackFilterField, BorderLayout.CENTER);
        leftPanel.add(filterBar, BorderLayout.NORTH);

        attributeList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        attributeList.setCellRenderer(new AttributeCellRenderer());
        leftPanel.add(new JScrollPane(attributeList), BorderLayout.CENTER);

        final JPanel leftBottom = new JPanel(new BorderLayout(4, 6));
        final JPanel selectButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        final JButton selectAllBtn = new JButton(text.apply("button.selectAll"));
        final JButton clearSelBtn = new JButton(text.apply("button.clearSelection"));
        selectAllBtn.addActionListener(e -> selectAllVisibleAttributes(true));
        clearSelBtn.addActionListener(e -> selectAllVisibleAttributes(false));
        selectButtons.add(selectAllBtn);
        selectButtons.add(clearSelBtn);
        leftBottom.add(selectButtons, BorderLayout.NORTH);

        final JPanel rangePanel = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 4, 2, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridx = 0;
        gbc.gridy = 0;
        rangePanel.add(new JLabel(text.apply("label.startFrame")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        rangePanel.add(startFrameSpinner, gbc);
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        rangePanel.add(new JLabel(text.apply("label.endFrame")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        rangePanel.add(endFrameSpinner, gbc);
        leftBottom.add(rangePanel, BorderLayout.SOUTH);
        leftPanel.add(leftBottom, BorderLayout.SOUTH);

        // Right panel: mode selector + card area
        final JPanel rightPanel = new JPanel(new BorderLayout(6, 6));
        final JPanel modeBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        modeBar.setBorder(BorderFactory.createTitledBorder(text.apply("tab.easing.mode.title")));
        modeBar.add(easingModeRadio);
        modeBar.add(tidyModeRadio);
        modeBar.add(frameStepModeRadio);
        rightPanel.add(modeBar, BorderLayout.NORTH);

        modeCardPanel.add(buildPresetExplorerCard(), OperationMode.APPLY_EASING_PRESET.name());
        modeCardPanel.add(buildTidyHandlesCard(), OperationMode.TIDY_HANDLES.name());
        modeCardPanel.add(buildFrameStepCard(), OperationMode.APPLY_FRAME_STEP.name());
        rightPanel.add(modeCardPanel, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, rightPanel);
        split.setResizeWeight(0.32);
        split.setDividerLocation(260);
        add(split, BorderLayout.CENTER);

        // Bottom: preflight preview & action bar
        final JPanel bottomPanel = new JPanel(new BorderLayout(6, 6));
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        final JScrollPane previewScroll = new JScrollPane(previewArea);
        previewScroll.setPreferredSize(new Dimension(400, 110));
        bottomPanel.add(previewScroll, BorderLayout.CENTER);

        final JPanel actionBar = new JPanel(new BorderLayout(8, 0));
        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("status.readyPreview"));
        actionBar.add(statusLabel, BorderLayout.CENTER);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(previewButton);
        buttons.add(applyButton);
        actionBar.add(buttons, BorderLayout.EAST);
        bottomPanel.add(actionBar, BorderLayout.SOUTH);
        add(bottomPanel, BorderLayout.SOUTH);
    }

    private JPanel buildPresetExplorerCard() {
        final JPanel panel = new JPanel(new BorderLayout(6, 6));
        final JPanel filterRow = new JPanel(new BorderLayout(6, 4));
        final JPanel leftFilter = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftFilter.add(new JLabel(text.apply("tab.easing.family.label")));
        leftFilter.add(familyFilterCombo);
        filterRow.add(leftFilter, BorderLayout.WEST);

        final JPanel searchWrap = new JPanel(new BorderLayout(4, 0));
        searchWrap.add(new JLabel(text.apply("label.search")), BorderLayout.WEST);
        searchWrap.add(presetSearchField, BorderLayout.CENTER);
        filterRow.add(searchWrap, BorderLayout.CENTER);
        panel.add(filterRow, BorderLayout.NORTH);

        final JPanel gridWrap = new JPanel(new BorderLayout());
        gridWrap.add(presetGridPanel, BorderLayout.NORTH);
        final JScrollPane scroll = new JScrollPane(gridWrap);
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        final JPanel emptyStatePanel = new JPanel(new GridBagLayout());
        emptyStatePanel.setBorder(BorderFactory.createEmptyBorder(24, 16, 24, 16));
        final JPanel emptyInner = new JPanel();
        emptyInner.setOpaque(false);
        emptyInner.setLayout(new BoxLayout(emptyInner, BoxLayout.Y_AXIS));
        emptyStateLabel.setForeground(TurboismThemeTokens.textMuted());
        emptyStateLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        showAllPresetsButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        showAllPresetsButton.addActionListener(e -> resetPresetFilters());
        emptyInner.add(emptyStateLabel);
        emptyInner.add(Box.createVerticalStrut(10));
        emptyInner.add(showAllPresetsButton);
        emptyStatePanel.add(emptyInner);

        presetContentPanel.add(scroll, CARD_PRESET_GRID);
        presetContentPanel.add(emptyStatePanel, CARD_PRESET_EMPTY);
        panel.add(presetContentPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildTidyHandlesCard() {
        final JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        final JTextArea desc = new JTextArea(text.apply("tab.easing.tidy.description"));
        desc.setEditable(false);
        desc.setOpaque(false);
        desc.setLineWrap(true);
        desc.setWrapStyleWord(true);
        panel.add(desc, BorderLayout.NORTH);
        return panel;
    }

    private JPanel buildFrameStepCard() {
        final JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
        final JTextArea warningBanner = new JTextArea(text.apply("tab.easing.frameStep.destructiveWarning"));
        warningBanner.setEditable(false);
        warningBanner.setLineWrap(true);
        warningBanner.setWrapStyleWord(true);
        warningBanner.setBackground(warn.background());
        warningBanner.setForeground(warn.foreground());
        warningBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        panel.add(warningBanner, BorderLayout.NORTH);

        final JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        controls.add(new JLabel(text.apply("tab.easing.frameStep.stepLabel")));
        controls.add(stepFramesSpinner);
        for (final int stride : new int[] {2, 3, 4}) {
            final JButton quick = new JButton(MessageFormat.format(text.apply("tab.easing.frameStep.quick"), stride));
            quick.addActionListener(e -> {
                stepFramesSpinner.setValue(stride);
                invalidatePlan();
            });
            controls.add(quick);
        }
        panel.add(controls, BorderLayout.CENTER);
        return panel;
    }

    private void populateCategoryCombo() {
        familyFilterCombo.addItem(CATEGORY_ALL);
        familyFilterCombo.addItem(CATEGORY_FAVORITES);
        for (final String family : FAMILIES) {
            familyFilterCombo.addItem(family);
        }
        familyFilterCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                final String raw = value == null ? "" : value.toString();
                final String display =
                        switch (raw) {
                            case CATEGORY_ALL -> text.apply("tab.easing.family.all");
                            case CATEGORY_FAVORITES -> text.apply("tab.easing.family.favorites");
                            default -> raw.isEmpty() ? "" : CurveDisplayNames.familyName(raw, text);
                        };
                return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
            }
        });
    }

    private void resetPresetFilters() {
        final boolean hadQuery = presetSearchField.getText() != null
                && !presetSearchField.getText().isEmpty();
        final boolean hadCategory = !CATEGORY_ALL.equals(familyFilterCombo.getSelectedItem());
        if (hadQuery) {
            presetSearchField.setText("");
        }
        if (hadCategory) {
            familyFilterCombo.setSelectedItem(CATEGORY_ALL);
        }
        if (!hadQuery && !hadCategory) {
            rebuildPresetGrid();
        }
    }

    private void rebuildPresetGrid() {
        presetGridPanel.removeAll();
        thumbnails.clear();
        presetCards.clear();

        final String selectedCategory = familyFilterCombo.getSelectedItem() == null
                ? CATEGORY_ALL
                : familyFilterCombo.getSelectedItem().toString();
        final String query = presetSearchField.getText() == null
                ? ""
                : presetSearchField.getText().trim().toLowerCase(Locale.ROOT);

        final List<AnimationEasingPreset> favorites = favoriteStore.snapshot();
        final List<AnimationEasingPreset> ordered = new ArrayList<>();
        // Favorites pinned to top first
        for (final AnimationEasingPreset fav : favorites) {
            if (matchesFilter(fav, selectedCategory, query, true)) {
                ordered.add(fav);
            }
        }
        if (!CATEGORY_FAVORITES.equals(selectedCategory)) {
            for (final AnimationEasingPreset preset : AnimationEasingPreset.values()) {
                if (!favorites.contains(preset) && matchesFilter(preset, selectedCategory, query, false)) {
                    ordered.add(preset);
                }
            }
        }

        if (ordered.isEmpty()) {
            final String emptyKey = CATEGORY_FAVORITES.equals(selectedCategory) && query.isEmpty()
                    ? "tab.easing.empty.favorites"
                    : "tab.easing.empty.search";
            emptyStateLabel.setText(text.apply(emptyKey));
            presetContentCardLayout.show(presetContentPanel, CARD_PRESET_EMPTY);
        } else {
            for (final AnimationEasingPreset preset : ordered) {
                final JPanel card = createPresetCard(preset, favoriteStore.isFavorite(preset));
                presetCards.put(preset, card);
                presetGridPanel.add(card);
            }
            presetContentCardLayout.show(presetContentPanel, CARD_PRESET_GRID);
        }
        presetGridPanel.revalidate();
        presetGridPanel.repaint();
        presetContentPanel.revalidate();
        presetContentPanel.repaint();
    }

    private boolean matchesFilter(
            final AnimationEasingPreset preset, final String category, final String query, final boolean isFavorite) {
        if (CATEGORY_FAVORITES.equals(category) && !isFavorite) {
            return false;
        }
        if (!CATEGORY_ALL.equals(category)
                && !CATEGORY_FAVORITES.equals(category)
                && !preset.family().equals(category)) {
            return false;
        }
        if (query.isEmpty()) {
            return true;
        }
        final String localizedName = CurveDisplayNames.presetName(preset, text).toLowerCase(Locale.ROOT);
        final String localizedFamily =
                CurveDisplayNames.familyName(preset.family(), text).toLowerCase(Locale.ROOT);
        final String rawName = preset.name().toLowerCase(Locale.ROOT);
        final String spacedRawName = rawName.replace('_', ' ');
        final String rawFamily = preset.family().toLowerCase(Locale.ROOT);
        return localizedName.contains(query)
                || localizedFamily.contains(query)
                || rawName.contains(query)
                || spacedRawName.contains(query)
                || rawFamily.contains(query);
    }

    private static Border createCardBorder(final boolean selected) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                        selected ? TurboismThemeTokens.primaryActionBackground() : TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(4, 6, 4, 6));
    }

    private JPanel createPresetCard(final AnimationEasingPreset preset, final boolean favorite) {
        final JPanel card = new JPanel(new BorderLayout(4, 4));
        card.setBorder(createCardBorder(preset == selectedPreset));
        card.setBackground(TurboismThemeTokens.cardBackground());
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        final EasingCurveThumbnail thumb = new EasingCurveThumbnail(preset);
        thumb.setSelected(preset == selectedPreset);
        thumbnails.put(preset, thumb);

        final JPanel header = new JPanel(new BorderLayout(2, 0));
        header.setOpaque(false);
        final JLabel nameLabel = new JLabel(CurveDisplayNames.presetName(preset, text));
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 11f));
        header.add(nameLabel, BorderLayout.CENTER);

        final JButton starBtn = new JButton(favorite ? "★" : "☆");
        starBtn.setMargin(new Insets(0, 4, 0, 4));
        starBtn.setFocusable(false);
        starBtn.setToolTipText(text.apply("tab.easing.favorite.tooltip"));
        starBtn.addActionListener(e -> {
            favoriteStore.toggle(preset);
            rebuildPresetGrid();
        });
        header.add(starBtn, BorderLayout.EAST);

        final JLabel familyLabel = new JLabel(CurveDisplayNames.familyName(preset.family(), text), SwingConstants.LEFT);
        familyLabel.setFont(familyLabel.getFont().deriveFont(10f));
        familyLabel.setForeground(TurboismThemeTokens.textMuted());

        card.add(header, BorderLayout.NORTH);
        card.add(thumb, BorderLayout.CENTER);
        card.add(familyLabel, BorderLayout.SOUTH);

        final MouseAdapter selectListener = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    selectPreset(preset);
                }
            }
        };
        card.addMouseListener(selectListener);
        header.addMouseListener(selectListener);
        thumb.addMouseListener(selectListener);
        nameLabel.addMouseListener(selectListener);
        familyLabel.addMouseListener(selectListener);
        return card;
    }

    private void populateAttributes(final AnimationScene targetScene, final boolean selectAllByDefault) {
        allFloatAttributes.clear();
        final Set<String> previousSelection = new LinkedHashSet<>(selectedGuids);
        selectedGuids.clear();
        for (final TrackAttributeRef ref : CurveBatchPlanner.collectAllAttributes(targetScene)) {
            if (ref.attribute().kind() == AnimationAttributeKind.FLOAT) {
                final boolean editable =
                        ref.track().editable() && ref.attribute().editable();
                final int keys = ref.attribute().keyframes().size();
                final String label = editable
                        ? MessageFormat.format(
                                text.apply("attribute.item"),
                                ref.track().name(),
                                ref.attribute().name(),
                                String.valueOf(keys))
                        : MessageFormat.format(
                                text.apply("attribute.itemLocked"),
                                ref.track().name(),
                                ref.attribute().name(),
                                String.valueOf(keys));
                allFloatAttributes.add(new AttributeEntry(ref.attribute().guid(), label, editable));
                if (selectAllByDefault
                        || previousSelection.contains(ref.attribute().guid())) {
                    selectedGuids.add(ref.attribute().guid());
                }
            }
        }
        rebuildAttributeList();
    }

    private void rebuildAttributeList() {
        final String query = trackFilterField.getText() == null
                ? ""
                : trackFilterField.getText().trim().toLowerCase(Locale.ROOT);
        updatingModel = true;
        try {
            attributeModel.clear();
            final List<Integer> selectedIndices = new ArrayList<>();
            int idx = 0;
            for (final AttributeEntry entry : allFloatAttributes) {
                if (!query.isEmpty() && !entry.label().toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
                attributeModel.addElement(entry);
                if (selectedGuids.contains(entry.guid())) {
                    selectedIndices.add(idx);
                }
                idx++;
            }
            if (!selectedIndices.isEmpty()) {
                final int[] arr =
                        selectedIndices.stream().mapToInt(Integer::intValue).toArray();
                attributeList.setSelectedIndices(arr);
            } else {
                attributeList.clearSelection();
            }
        } finally {
            updatingModel = false;
        }
    }

    private void selectAllVisibleAttributes(final boolean select) {
        updatingModel = true;
        try {
            if (select) {
                final int size = attributeModel.getSize();
                final int[] indices = new int[size];
                for (int i = 0; i < size; i++) {
                    indices[i] = i;
                    selectedGuids.add(attributeModel.getElementAt(i).guid());
                }
                attributeList.setSelectedIndices(indices);
            } else {
                for (int i = 0; i < attributeModel.getSize(); i++) {
                    selectedGuids.remove(attributeModel.getElementAt(i).guid());
                }
                attributeList.clearSelection();
            }
        } finally {
            updatingModel = false;
        }
        invalidatePlan();
    }

    private void wireEvents() {
        easingModeRadio.addActionListener(e -> selectMode(OperationMode.APPLY_EASING_PRESET));
        tidyModeRadio.addActionListener(e -> selectMode(OperationMode.TIDY_HANDLES));
        frameStepModeRadio.addActionListener(e -> selectMode(OperationMode.APPLY_FRAME_STEP));

        familyFilterCombo.addActionListener(e -> rebuildPresetGrid());
        addDocListener(presetSearchField, this::rebuildPresetGrid);
        addDocListener(trackFilterField, this::rebuildAttributeList);

        attributeList.addListSelectionListener(e -> {
            if (updatingModel || e.getValueIsAdjusting()) {
                return;
            }
            for (int i = 0; i < attributeModel.getSize(); i++) {
                selectedGuids.remove(attributeModel.getElementAt(i).guid());
            }
            for (final AttributeEntry entry : attributeList.getSelectedValuesList()) {
                selectedGuids.add(entry.guid());
            }
            invalidatePlan();
        });

        startFrameSpinner.addChangeListener(e -> invalidatePlan());
        endFrameSpinner.addChangeListener(e -> invalidatePlan());
        stepFramesSpinner.addChangeListener(e -> invalidatePlan());

        previewButton.addActionListener(e -> previewNow());
        applyButton.addActionListener(e -> applyNow());
    }

    private void renderPlanSummary(
            final BatchPlan plan, final int startFrame, final int endFrame, final int stepFrames) {
        final StringBuilder sb = new StringBuilder();
        if (plan.warnings().contains("INVALID_RANGE")) {
            sb.append(text.apply("error.invalidFrameRange"));
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.invalidFrameRange"));
            previewArea.setText(sb.toString());
            return;
        }
        if (plan.budgetExceeded()) {
            sb.append(MessageFormat.format(
                    text.apply("error.batchBudgetExceeded"),
                    String.valueOf(AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS)));
            statusLabel.setForeground(TurboismThemeTokens.errorForeground());
            statusLabel.setText(text.apply("error.validationFailed"));
            previewArea.setText(sb.toString());
            return;
        }
        if (plan.operations().isEmpty()) {
            sb.append(text.apply("tab.easing.preview.empty"));
            if (!plan.lockedAttributeNames().isEmpty()) {
                sb.append('\n')
                        .append(MessageFormat.format(
                                text.apply("tab.easing.preview.lockedSkipped"),
                                String.join(", ", plan.lockedAttributeNames())));
            }
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("tab.easing.preview.empty"));
            previewArea.setText(sb.toString());
            return;
        }

        switch (currentMode) {
            case APPLY_EASING_PRESET ->
                sb.append(MessageFormat.format(
                        text.apply("tab.easing.preview.presetSummary"),
                        CurveDisplayNames.presetName(selectedPreset, text),
                        String.valueOf(plan.affectedAttributeCount()),
                        String.valueOf(plan.intervalCount()),
                        String.valueOf(startFrame),
                        String.valueOf(endFrame),
                        String.valueOf(plan.estimatedMaterializedKeyframes())));
            case TIDY_HANDLES ->
                sb.append(MessageFormat.format(
                        text.apply("tab.easing.preview.tidySummary"),
                        String.valueOf(plan.affectedAttributeCount()),
                        String.valueOf(plan.intervalCount()),
                        String.valueOf(plan.outOfRangeHandleCount()),
                        String.valueOf(startFrame),
                        String.valueOf(endFrame)));
            case APPLY_FRAME_STEP ->
                sb.append(MessageFormat.format(
                        text.apply("tab.easing.preview.frameStepSummary"),
                        String.valueOf(stepFrames),
                        String.valueOf(plan.affectedAttributeCount()),
                        String.valueOf(plan.estimatedMaterializedKeyframes()),
                        String.valueOf(startFrame),
                        String.valueOf(endFrame)));
        }
        if (!plan.lockedAttributeNames().isEmpty()) {
            sb.append('\n')
                    .append(MessageFormat.format(
                            text.apply("tab.easing.preview.lockedSkipped"),
                            String.join(", ", plan.lockedAttributeNames())));
        }
        statusLabel.setForeground(TurboismThemeTokens.successForeground());
        statusLabel.setText(text.apply("status.previewValid"));
        previewArea.setText(sb.toString());
    }

    private void invalidatePlan() {
        latestPlan = null;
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

    private static void addDocListener(final JTextField field, final Runnable action) {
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

    Map<AnimationEasingPreset, JPanel> presetCardsForTest() {
        return presetCards;
    }

    JComboBox<String> familyFilterComboForTest() {
        return familyFilterCombo;
    }

    JTextField presetSearchFieldForTest() {
        return presetSearchField;
    }

    JLabel emptyStateLabelForTest() {
        return emptyStateLabel;
    }

    JButton showAllPresetsButtonForTest() {
        return showAllPresetsButton;
    }

    private record AttributeEntry(String guid, String label, boolean editable) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class AttributeCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (!isSelected && value instanceof AttributeEntry entry && !entry.editable()) {
                c.setForeground(TurboismThemeTokens.textMuted());
            }
            return c;
        }
    }
}
