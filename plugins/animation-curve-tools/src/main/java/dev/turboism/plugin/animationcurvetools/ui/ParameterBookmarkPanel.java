package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.TimelineIssueFormatter;
import dev.turboism.plugin.animationcurvetools.ui.ParameterBookmarkFormatters.BookmarkItem;
import dev.turboism.plugin.animationcurvetools.ui.ParameterBookmarkFormatters.CarrierTrackItem;
import dev.turboism.plugin.animationcurvetools.ui.ParameterBookmarkFormatters.ConflictPolicyRenderer;
import dev.turboism.plugin.animationcurvetools.ui.ParameterBookmarkFormatters.ParameterIdRenderer;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCreateRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/**
 * Workbench tab for browsing, filtering, creating, renaming, editing parameters of, reordering,
 * deleting, and cross-track batch copying Animator parameter bookmarks via
 * {@link AnimationParameterBookmarkService} without triggering native Cubism modal copy dialogs.
 */
public final class ParameterBookmarkPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Supplier<Optional<AnimationParameterBookmarkService>> bookmarkServiceResolver;
    private final transient Runnable onSceneMutated;

    private final transient DefaultListModel<CarrierTrackItem> carrierTrackModel = new DefaultListModel<>();
    private final transient JList<CarrierTrackItem> carrierTrackList = new JList<>(carrierTrackModel);
    private final transient JButton moveTrackUpButton;
    private final transient JButton moveTrackDownButton;

    private final transient JTextField searchField = new JTextField(16);
    private final transient DefaultListModel<BookmarkItem> bookmarkModel = new DefaultListModel<>();
    private final transient JList<BookmarkItem> bookmarkList = new JList<>(bookmarkModel);
    private final transient JButton moveLabelUpButton;
    private final transient JButton moveLabelDownButton;
    private final transient JButton deleteLabelButton;

    private final transient JTextField titleField = new JTextField(18);
    private final transient DefaultListModel<ParameterId> parameterModel = new DefaultListModel<>();
    private final transient JList<ParameterId> parameterList = new JList<>(parameterModel);
    private final transient JButton createLabelButton;
    private final transient JButton renameLabelButton;
    private final transient JButton updateParamsButton;

    private final transient JCheckBox copySelectedOnlyCheckbox;
    private final transient DefaultListModel<CarrierTrackItem> targetTrackModel = new DefaultListModel<>();
    private final transient JList<CarrierTrackItem> targetTrackList = new JList<>(targetTrackModel);
    private final transient JComboBox<ParameterBookmarkConflictPolicy> conflictPolicyCombo;
    private final transient JButton copyLabelsButton;

    private final transient JLabel statusLabel = new JLabel();
    private final transient JTextArea resultArea = new JTextArea(6, 50);

    private transient AnimationScene scene;
    private transient ParameterBookmarkSceneSnapshot latestSnapshot;
    private transient boolean sceneAvailable = true;
    private transient boolean serviceUnavailable;
    private transient boolean updatingUi;

    /**
     * Creates the Parameter Bookmarks management tab.
     *
     * @param scene initial bound animation scene
     * @param text localization function
     * @param bookmarkServiceResolver supplier resolving {@link AnimationParameterBookmarkService}
     * @param onSceneMutated callback invoked after a successful bookmark mutation
     */
    public ParameterBookmarkPanel(
            final AnimationScene scene,
            final Function<String, String> text,
            final Supplier<Optional<AnimationParameterBookmarkService>> bookmarkServiceResolver,
            final Runnable onSceneMutated) {
        super(new BorderLayout(8, 8));
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.bookmarkServiceResolver = bookmarkServiceResolver != null ? bookmarkServiceResolver : Optional::empty;
        this.onSceneMutated = Objects.requireNonNull(onSceneMutated, "onSceneMutated");

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        this.moveTrackUpButton = new JButton(text.apply("tab.bookmarks.button.moveTrackUp"));
        this.moveTrackDownButton = new JButton(text.apply("tab.bookmarks.button.moveTrackDown"));
        this.moveLabelUpButton = new JButton(text.apply("tab.bookmarks.button.moveUp"));
        this.moveLabelDownButton = new JButton(text.apply("tab.bookmarks.button.moveDown"));
        this.deleteLabelButton = new JButton(text.apply("tab.bookmarks.button.delete"));

        this.createLabelButton = new JButton(text.apply("tab.bookmarks.button.create"));
        this.renameLabelButton = new JButton(text.apply("tab.bookmarks.button.rename"));
        this.updateParamsButton = new JButton(text.apply("tab.bookmarks.button.updateParams"));

        this.copySelectedOnlyCheckbox = new JCheckBox(text.apply("tab.bookmarks.copy.selectedOnly"), false);
        this.conflictPolicyCombo = new JComboBox<>(ParameterBookmarkConflictPolicy.values());
        this.conflictPolicyCombo.setRenderer(new ConflictPolicyRenderer(text));
        this.copyLabelsButton = new JButton(text.apply("tab.bookmarks.button.copy"));

        buildLayout();
        wireEvents();
        rebindScene(scene, true);
    }

    /**
     * Rebinds this tab to a fresh or switched {@link AnimationScene}.
     *
     * @param newScene active animation scene
     * @param resetSelection whether to reset track/bookmark selections and result text
     */
    public void rebindScene(final AnimationScene newScene, final boolean resetSelection) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        this.sceneAvailable = true;
        if (resetSelection) {
            searchField.setText("");
            resultArea.setText("");
        }
        reloadSnapshot(resetSelection);
    }

    /**
     * Updates whether an active animation scene is currently available for bookmark operations.
     *
     * @param available {@code true} when bound to an active scene, {@code false} when unavailable
     */
    public void setSceneAvailable(final boolean available) {
        this.sceneAvailable = available;
        updateActionButtons();
        if (!available) {
            statusLabel.setForeground(TurboismThemeTokens.warningForeground());
            statusLabel.setText(text.apply("error.noActiveScene"));
        } else if (!serviceUnavailable) {
            statusLabel.setForeground(TurboismThemeTokens.textMuted());
            statusLabel.setText(text.apply("tab.bookmarks.status.ready"));
        }
    }

    /**
     * Returns whether bookmark write actions are currently enabled.
     *
     * @return {@code true} if write operations are permitted
     */
    public boolean isWriteEnabled() {
        return createLabelButton.isEnabled();
    }

    /**
     * Returns whether the bookmark service is currently degraded/unavailable.
     *
     * @return {@code true} if unavailable
     */
    public boolean isServiceUnavailable() {
        return serviceUnavailable;
    }

    /**
     * Returns the current result area text (for tests).
     *
     * @return result area text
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
     * Creates a new bookmark on the selected carrier track using the title field and selected
     * parameters.
     *
     * @return created bookmark snapshot, or {@code null} if blocked or failed
     */
    public ParameterBookmarkSnapshot createBookmarkNow() {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        if (track == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noCarrierTrack"));
            return null;
        }
        final String title = titleField.getText().trim();
        if (title.isEmpty()) {
            showStatus(TurboismThemeTokens.errorForeground(), text.apply("tab.bookmarks.error.emptyTitle"));
            return null;
        }
        final List<ParameterId> selectedParams = parameterList.getSelectedValuesList();
        try {
            final ParameterBookmarkSnapshot created = serviceOpt
                    .get()
                    .createLabel(new ParameterBookmarkCreateRequest(
                            sceneNameArg(), track.trackGuid(), title, selectedParams, null));
            final String msg = MessageFormat.format(
                    text.apply("tab.bookmarks.status.created"),
                    created.title(),
                    String.valueOf(created.paramIds().size()));
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return created;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Renames the currently selected bookmark using the text in the title field.
     *
     * @return refreshed scene snapshot, or {@code null} if blocked or failed
     */
    public ParameterBookmarkSceneSnapshot renameSelectedBookmarkNow() {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        final BookmarkItem bookmark = bookmarkList.getSelectedValue();
        if (track == null || bookmark == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noBookmarkSelected"));
            return null;
        }
        final String newTitle = titleField.getText().trim();
        if (newTitle.isEmpty()) {
            showStatus(TurboismThemeTokens.errorForeground(), text.apply("tab.bookmarks.error.emptyTitle"));
            return null;
        }
        try {
            final ParameterBookmarkSceneSnapshot updated = serviceOpt
                    .get()
                    .renameLabel(
                            sceneNameArg(),
                            track.trackGuid(),
                            bookmark.snapshot().index(),
                            newTitle);
            final String msg = MessageFormat.format(text.apply("tab.bookmarks.status.renamed"), newTitle);
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return updated;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Updates the parameter list of the currently selected bookmark using the selected parameters in
     * the parameter list.
     *
     * @return refreshed scene snapshot, or {@code null} if blocked or failed
     */
    public ParameterBookmarkSceneSnapshot updateSelectedParametersNow() {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        final BookmarkItem bookmark = bookmarkList.getSelectedValue();
        if (track == null || bookmark == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noBookmarkSelected"));
            return null;
        }
        final List<ParameterId> selectedParams = parameterList.getSelectedValuesList();
        try {
            final ParameterBookmarkSceneSnapshot updated = serviceOpt
                    .get()
                    .updateLabelParameters(
                            sceneNameArg(),
                            track.trackGuid(),
                            bookmark.snapshot().index(),
                            selectedParams);
            final String msg = MessageFormat.format(
                    text.apply("tab.bookmarks.status.paramsUpdated"),
                    bookmark.snapshot().title(),
                    String.valueOf(selectedParams.size()));
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return updated;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Deletes the currently selected bookmark.
     *
     * @return refreshed scene snapshot, or {@code null} if blocked or failed
     */
    public ParameterBookmarkSceneSnapshot deleteSelectedBookmarkNow() {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        final BookmarkItem bookmark = bookmarkList.getSelectedValue();
        if (track == null || bookmark == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noBookmarkSelected"));
            return null;
        }
        try {
            final ParameterBookmarkSceneSnapshot updated = serviceOpt
                    .get()
                    .deleteLabel(
                            sceneNameArg(),
                            track.trackGuid(),
                            bookmark.snapshot().index());
            final String msg = MessageFormat.format(
                    text.apply("tab.bookmarks.status.deleted"),
                    bookmark.snapshot().title());
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return updated;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Moves the currently selected bookmark by {@code delta} ({@code -1} up or {@code +1} down).
     *
     * @param delta signed index offset
     * @return refreshed scene snapshot, or {@code null} if blocked or out of range
     */
    public ParameterBookmarkSceneSnapshot moveSelectedBookmarkNow(final int delta) {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        final BookmarkItem bookmark = bookmarkList.getSelectedValue();
        if (track == null || bookmark == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noBookmarkSelected"));
            return null;
        }
        final int fromIndex = bookmark.snapshot().index();
        final int toIndex = fromIndex + delta;
        if (toIndex < 0 || toIndex >= track.snapshot().labels().size()) {
            return null;
        }
        try {
            final ParameterBookmarkSceneSnapshot updated =
                    serviceOpt.get().moveLabel(sceneNameArg(), track.trackGuid(), fromIndex, toIndex);
            final String msg = MessageFormat.format(
                    text.apply("tab.bookmarks.status.movedLabel"),
                    bookmark.snapshot().title(),
                    String.valueOf(toIndex + 1));
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return updated;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Moves the currently selected carrier track by {@code delta} ({@code -1} up or {@code +1} down).
     *
     * @param delta signed index offset
     * @return refreshed scene snapshot, or {@code null} if blocked or out of range
     */
    public ParameterBookmarkSceneSnapshot moveSelectedCarrierTrackNow(final int delta) {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final int selectedIdx = carrierTrackList.getSelectedIndex();
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        if (track == null || selectedIdx < 0) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noCarrierTrack"));
            return null;
        }
        final int toIndex = selectedIdx + delta;
        if (toIndex < 0 || toIndex >= carrierTrackModel.getSize()) {
            return null;
        }
        try {
            final ParameterBookmarkSceneSnapshot updated =
                    serviceOpt.get().moveCarrierTrack(sceneNameArg(), track.trackGuid(), toIndex);
            final String msg = MessageFormat.format(
                    text.apply("tab.bookmarks.status.movedTrack"), track.displayName(), String.valueOf(toIndex + 1));
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), msg);
            return updated;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    /**
     * Copies bookmarks from the selected source carrier track to all selected target carrier tracks
     * without opening native Cubism modal dialogs.
     *
     * @return structured copy result, or {@code null} if blocked or failed
     */
    public ParameterBookmarkCopyResult copyBookmarksNow() {
        final Optional<AnimationParameterBookmarkService> serviceOpt = requireWritableService();
        if (serviceOpt.isEmpty()) {
            return null;
        }
        final CarrierTrackItem sourceTrack = carrierTrackList.getSelectedValue();
        if (sourceTrack == null) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noCarrierTrack"));
            return null;
        }
        final List<CarrierTrackItem> selectedTargets = targetTrackList.getSelectedValuesList();
        if (selectedTargets.isEmpty()) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noTargetTracks"));
            return null;
        }
        final List<Integer> labelIndices = new ArrayList<>();
        if (copySelectedOnlyCheckbox.isSelected()) {
            for (final BookmarkItem item : bookmarkList.getSelectedValuesList()) {
                labelIndices.add(item.snapshot().index());
            }
            if (labelIndices.isEmpty()) {
                showStatus(
                        TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.noBookmarkSelected"));
                return null;
            }
        }
        final List<String> targetGuids =
                selectedTargets.stream().map(CarrierTrackItem::trackGuid).toList();
        final ParameterBookmarkConflictPolicy policy =
                (ParameterBookmarkConflictPolicy) conflictPolicyCombo.getSelectedItem();
        try {
            final ParameterBookmarkCopyResult result = serviceOpt
                    .get()
                    .copyLabels(new ParameterBookmarkCopyRequest(
                            sceneNameArg(), sourceTrack.trackGuid(), targetGuids, labelIndices, policy));
            final String statusSummary = MessageFormat.format(
                    text.apply("tab.bookmarks.status.copied"),
                    String.valueOf(result.copiedCount()),
                    String.valueOf(result.skippedCount()),
                    String.valueOf(result.targets().size()));
            final String detailSummary = ParameterBookmarkFormatters.formatCopyResult(latestSnapshot, result, text);
            onSceneMutated.run();
            showStatus(TurboismThemeTokens.successForeground(), statusSummary, detailSummary);
            return result;
        } catch (RuntimeException ex) {
            handleWriteException(ex);
            return null;
        }
    }

    JList<CarrierTrackItem> carrierTrackListForTest() {
        return carrierTrackList;
    }

    JList<BookmarkItem> bookmarkListForTest() {
        return bookmarkList;
    }

    JTextField searchFieldForTest() {
        return searchField;
    }

    JTextField titleFieldForTest() {
        return titleField;
    }

    JList<ParameterId> parameterListForTest() {
        return parameterList;
    }

    JCheckBox copySelectedOnlyCheckboxForTest() {
        return copySelectedOnlyCheckbox;
    }

    JList<CarrierTrackItem> targetTrackListForTest() {
        return targetTrackList;
    }

    JComboBox<ParameterBookmarkConflictPolicy> conflictPolicyComboForTest() {
        return conflictPolicyCombo;
    }

    private void buildLayout() {
        // Left: Carrier tracks + reorder
        final JPanel leftPanel = new JPanel(new BorderLayout(4, 4));
        leftPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.tracks.title")));
        carrierTrackList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        final JScrollPane trackScroll = new JScrollPane(carrierTrackList);
        trackScroll.setPreferredSize(new Dimension(210, 220));
        leftPanel.add(trackScroll, BorderLayout.CENTER);

        final JPanel trackButtons = new JPanel(new GridLayout(1, 2, 4, 0));
        trackButtons.add(moveTrackUpButton);
        trackButtons.add(moveTrackDownButton);
        leftPanel.add(trackButtons, BorderLayout.SOUTH);

        // Center: Search + Bookmarks list + bookmark reorder/delete
        final JPanel centerPanel = new JPanel(new BorderLayout(4, 4));
        centerPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.list.title")));

        final JPanel searchBar = new JPanel(new BorderLayout(6, 0));
        searchBar.add(new JLabel(text.apply("label.search")), BorderLayout.WEST);
        searchBar.add(searchField, BorderLayout.CENTER);
        centerPanel.add(searchBar, BorderLayout.NORTH);

        bookmarkList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        final JScrollPane bookmarkScroll = new JScrollPane(bookmarkList);
        bookmarkScroll.setPreferredSize(new Dimension(280, 200));
        centerPanel.add(bookmarkScroll, BorderLayout.CENTER);

        final JPanel bookmarkButtons = new JPanel(new GridLayout(1, 3, 4, 0));
        bookmarkButtons.add(moveLabelUpButton);
        bookmarkButtons.add(moveLabelDownButton);
        bookmarkButtons.add(deleteLabelButton);
        centerPanel.add(bookmarkButtons, BorderLayout.SOUTH);

        // Right: Inline editor + Cross-track batch copy
        final JPanel rightPanel = new JPanel(new BorderLayout(4, 6));

        final JPanel editorPanel = new JPanel(new GridBagLayout());
        editorPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.editor.title")));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.gridy = 0;
        editorPanel.add(new JLabel(text.apply("tab.bookmarks.editor.titleLabel")), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        editorPanel.add(titleField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        parameterList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        parameterList.setCellRenderer(new ParameterIdRenderer());
        final JScrollPane paramScroll = new JScrollPane(parameterList);
        paramScroll.setPreferredSize(new Dimension(260, 100));
        paramScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.editor.paramsLabel")));
        editorPanel.add(paramScroll, gbc);

        gbc.gridy = 2;
        gbc.weighty = 0.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        final JPanel editorButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        editorButtons.add(createLabelButton);
        editorButtons.add(renameLabelButton);
        editorButtons.add(updateParamsButton);
        editorPanel.add(editorButtons, gbc);

        final JPanel copyPanel = new JPanel(new GridBagLayout());
        copyPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.copy.title")));
        final GridBagConstraints cg = new GridBagConstraints();
        cg.insets = new Insets(3, 4, 3, 4);
        cg.anchor = GridBagConstraints.WEST;

        cg.gridx = 0;
        cg.gridy = 0;
        cg.gridwidth = 2;
        copyPanel.add(copySelectedOnlyCheckbox, cg);

        cg.gridy = 1;
        cg.gridwidth = 1;
        copyPanel.add(new JLabel(text.apply("tab.bookmarks.copy.policyLabel")), cg);

        cg.gridx = 1;
        cg.weightx = 1.0;
        cg.fill = GridBagConstraints.HORIZONTAL;
        copyPanel.add(conflictPolicyCombo, cg);

        cg.gridx = 0;
        cg.gridy = 2;
        cg.gridwidth = 2;
        cg.weightx = 1.0;
        cg.weighty = 1.0;
        cg.fill = GridBagConstraints.BOTH;
        targetTrackList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        final JScrollPane targetScroll = new JScrollPane(targetTrackList);
        targetScroll.setPreferredSize(new Dimension(260, 72));
        targetScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.copy.targetsLabel")));
        copyPanel.add(targetScroll, cg);

        cg.gridy = 3;
        cg.weighty = 0.0;
        cg.fill = GridBagConstraints.NONE;
        cg.anchor = GridBagConstraints.EAST;
        copyPanel.add(copyLabelsButton, cg);

        rightPanel.add(editorPanel, BorderLayout.CENTER);
        rightPanel.add(copyPanel, BorderLayout.SOUTH);

        final JSplitPane leftCenterSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, centerPanel);
        leftCenterSplit.setResizeWeight(0.40);
        final JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCenterSplit, rightPanel);
        mainSplit.setResizeWeight(0.56);

        add(mainSplit, BorderLayout.CENTER);

        final JPanel bottomPanel = new JPanel(new BorderLayout(4, 4));
        resultArea.setEditable(false);
        resultArea.setLineWrap(true);
        resultArea.setWrapStyleWord(true);
        final JScrollPane resultScroll = new JScrollPane(resultArea);
        resultScroll.setPreferredSize(new Dimension(600, 110));
        resultScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.result.title")));
        bottomPanel.add(resultScroll, BorderLayout.CENTER);

        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("tab.bookmarks.status.ready"));
        bottomPanel.add(statusLabel, BorderLayout.SOUTH);

        add(bottomPanel, BorderLayout.SOUTH);
    }

    private void wireEvents() {
        carrierTrackList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingUi) {
                populateBookmarksForSelectedTrack(true);
                populateParametersForSelectedTrack();
                populateTargetTracks();
                updateActionButtons();
            }
        });
        bookmarkList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingUi) {
                syncEditorFromSelectedBookmark();
                updateActionButtons();
            }
        });
        AbstractCurveToolPanel.addDocumentListener(searchField, () -> {
            if (!updatingUi) {
                populateBookmarksForSelectedTrack(false);
                updateActionButtons();
            }
        });
        moveTrackUpButton.addActionListener(e -> moveSelectedCarrierTrackNow(-1));
        moveTrackDownButton.addActionListener(e -> moveSelectedCarrierTrackNow(1));
        moveLabelUpButton.addActionListener(e -> moveSelectedBookmarkNow(-1));
        moveLabelDownButton.addActionListener(e -> moveSelectedBookmarkNow(1));
        deleteLabelButton.addActionListener(e -> deleteSelectedBookmarkNow());
        createLabelButton.addActionListener(e -> createBookmarkNow());
        renameLabelButton.addActionListener(e -> renameSelectedBookmarkNow());
        updateParamsButton.addActionListener(e -> updateSelectedParametersNow());
        copyLabelsButton.addActionListener(e -> copyBookmarksNow());
    }

    private void reloadSnapshot(final boolean resetSelection) {
        final String prevTrackGuid = !resetSelection && carrierTrackList.getSelectedValue() != null
                ? carrierTrackList.getSelectedValue().trackGuid()
                : null;
        final Optional<AnimationParameterBookmarkService> serviceOpt = resolveAvailableService();
        if (serviceOpt.isEmpty()) {
            enterServiceUnavailable(text.apply("tab.bookmarks.error.serviceUnavailable"));
            return;
        }
        try {
            final AnimationParameterBookmarkService service = serviceOpt.get();
            final String name = sceneNameArg();
            latestSnapshot = name.isEmpty() ? service.scene() : service.scene(name);
            serviceUnavailable = false;
        } catch (UnsupportedOperationException ex) {
            enterServiceUnavailable(TimelineIssueFormatter.formatUnsupported(ex, text));
            return;
        } catch (RuntimeException ex) {
            final String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : text.apply("tab.bookmarks.error.serviceUnavailable");
            enterServiceUnavailable(detail);
            return;
        }

        updatingUi = true;
        try {
            carrierTrackModel.clear();
            int restoreIndex = 0;
            final List<ParameterBookmarkTrackSnapshot> tracks = latestSnapshot.tracks();
            for (int i = 0; i < tracks.size(); i++) {
                final ParameterBookmarkTrackSnapshot track = tracks.get(i);
                carrierTrackModel.addElement(new CarrierTrackItem(track, text));
                if (prevTrackGuid != null && prevTrackGuid.equals(track.trackGuid())) {
                    restoreIndex = i;
                }
            }
            if (!carrierTrackModel.isEmpty()) {
                carrierTrackList.setSelectedIndex(restoreIndex);
            }
        } finally {
            updatingUi = false;
        }

        populateBookmarksForSelectedTrack(resetSelection);
        populateParametersForSelectedTrack();
        populateTargetTracks();
        updateActionButtons();
        if (resetSelection) {
            if (carrierTrackModel.isEmpty()) {
                showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.empty.tracks"));
            } else {
                statusLabel.setForeground(TurboismThemeTokens.textMuted());
                statusLabel.setText(text.apply("tab.bookmarks.status.ready"));
            }
        }
    }

    private void enterServiceUnavailable(final String detail) {
        serviceUnavailable = true;
        latestSnapshot = null;
        updatingUi = true;
        try {
            carrierTrackModel.clear();
            bookmarkModel.clear();
            parameterModel.clear();
            targetTrackModel.clear();
        } finally {
            updatingUi = false;
        }
        updateActionButtons();
        showStatus(
                TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.serviceUnavailable"), detail);
    }

    private void populateBookmarksForSelectedTrack(final boolean resetSelection) {
        final Integer prevBookmarkIndex = !resetSelection && bookmarkList.getSelectedValue() != null
                ? bookmarkList.getSelectedValue().snapshot().index()
                : null;
        final CarrierTrackItem track = carrierTrackList.getSelectedValue();
        final String query = searchField.getText().trim().toLowerCase(Locale.ROOT);

        updatingUi = true;
        try {
            bookmarkModel.clear();
            int restoreRow = -1;
            if (track != null) {
                for (final ParameterBookmarkSnapshot label : track.snapshot().labels()) {
                    if (!ParameterBookmarkFormatters.matchesQuery(label, query)) {
                        continue;
                    }
                    final int row = bookmarkModel.getSize();
                    bookmarkModel.addElement(new BookmarkItem(label, text));
                    if (prevBookmarkIndex != null && prevBookmarkIndex == label.index()) {
                        restoreRow = row;
                    }
                }
            }
            if (restoreRow >= 0) {
                bookmarkList.setSelectedIndex(restoreRow);
            } else if (!bookmarkModel.isEmpty()) {
                bookmarkList.setSelectedIndex(0);
            }
        } finally {
            updatingUi = false;
        }
        syncEditorFromSelectedBookmark();
    }

    private void populateParametersForSelectedTrack() {
        final CarrierTrackItem selectedTrack = carrierTrackList.getSelectedValue();
        final Set<ParameterId> params = new LinkedHashSet<>();
        if (selectedTrack != null) {
            final Optional<AnimationTrack> hostTrack =
                    ParameterBookmarkFormatters.findTrackByGuid(scene.tracks(), selectedTrack.trackGuid());
            hostTrack.ifPresent(track -> {
                for (final AnimationAttribute attr : track.attributes()) {
                    attr.parameterId().ifPresent(params::add);
                }
            });
            for (final ParameterBookmarkSnapshot label :
                    selectedTrack.snapshot().labels()) {
                params.addAll(label.paramIds());
            }
        }
        updatingUi = true;
        try {
            parameterModel.clear();
            for (final ParameterId paramId : params) {
                parameterModel.addElement(paramId);
            }
        } finally {
            updatingUi = false;
        }
        syncEditorFromSelectedBookmark();
    }

    private void syncEditorFromSelectedBookmark() {
        final BookmarkItem selected = bookmarkList.getSelectedValue();
        if (selected == null) {
            return;
        }
        titleField.setText(selected.snapshot().title());
        final Set<ParameterId> pinned = new LinkedHashSet<>(selected.snapshot().paramIds());
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < parameterModel.getSize(); i++) {
            if (pinned.contains(parameterModel.getElementAt(i))) {
                indices.add(i);
            }
        }
        parameterList.setSelectedIndices(
                indices.stream().mapToInt(Integer::intValue).toArray());
    }

    private void populateTargetTracks() {
        final CarrierTrackItem sourceTrack = carrierTrackList.getSelectedValue();
        final String sourceGuid = sourceTrack != null ? sourceTrack.trackGuid() : null;
        final Set<String> previouslySelected = new LinkedHashSet<>();
        for (final CarrierTrackItem item : targetTrackList.getSelectedValuesList()) {
            previouslySelected.add(item.trackGuid());
        }
        updatingUi = true;
        try {
            targetTrackModel.clear();
            final List<Integer> restoreIndices = new ArrayList<>();
            for (int i = 0; i < carrierTrackModel.getSize(); i++) {
                final CarrierTrackItem candidate = carrierTrackModel.getElementAt(i);
                if (Objects.equals(candidate.trackGuid(), sourceGuid)) {
                    continue;
                }
                final int row = targetTrackModel.getSize();
                targetTrackModel.addElement(candidate);
                if (previouslySelected.contains(candidate.trackGuid())) {
                    restoreIndices.add(row);
                }
            }
            if (!restoreIndices.isEmpty()) {
                targetTrackList.setSelectedIndices(
                        restoreIndices.stream().mapToInt(Integer::intValue).toArray());
            } else if (!targetTrackModel.isEmpty()) {
                targetTrackList.setSelectionInterval(0, targetTrackModel.getSize() - 1);
            }
        } finally {
            updatingUi = false;
        }
    }

    private void updateActionButtons() {
        final boolean canWrite = sceneAvailable && !serviceUnavailable;
        final int trackIndex = carrierTrackList.getSelectedIndex();
        final boolean hasTrack = trackIndex >= 0;
        final BookmarkItem selectedBookmark = bookmarkList.getSelectedValue();
        final boolean hasBookmark = selectedBookmark != null;
        final boolean filterActive = !searchField.getText().trim().isEmpty();
        final int totalLabelsOnTrack = hasTrack
                ? carrierTrackList.getSelectedValue().snapshot().labels().size()
                : 0;

        moveTrackUpButton.setEnabled(canWrite && hasTrack && trackIndex > 0);
        moveTrackDownButton.setEnabled(canWrite && hasTrack && trackIndex < carrierTrackModel.getSize() - 1);

        createLabelButton.setEnabled(canWrite && hasTrack);
        renameLabelButton.setEnabled(canWrite && hasBookmark);
        updateParamsButton.setEnabled(canWrite && hasBookmark);
        deleteLabelButton.setEnabled(canWrite && hasBookmark);

        moveLabelUpButton.setEnabled(canWrite
                && hasBookmark
                && !filterActive
                && selectedBookmark.snapshot().index() > 0);
        moveLabelDownButton.setEnabled(canWrite
                && hasBookmark
                && !filterActive
                && selectedBookmark.snapshot().index() < totalLabelsOnTrack - 1);

        copyLabelsButton.setEnabled(canWrite && hasTrack && !targetTrackModel.isEmpty());
    }

    private Optional<AnimationParameterBookmarkService> resolveAvailableService() {
        try {
            final Optional<AnimationParameterBookmarkService> opt = bookmarkServiceResolver.get();
            if (opt == null || opt.isEmpty()) {
                return Optional.empty();
            }
            final AnimationParameterBookmarkService service = opt.get();
            if (service == AnimationParameterBookmarkService.unavailable()) {
                return Optional.empty();
            }
            return Optional.of(service);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private Optional<AnimationParameterBookmarkService> requireWritableService() {
        if (!sceneAvailable) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("error.noActiveScene"));
            updateActionButtons();
            return Optional.empty();
        }
        if (serviceUnavailable) {
            showStatus(TurboismThemeTokens.warningForeground(), text.apply("tab.bookmarks.error.serviceUnavailable"));
            updateActionButtons();
            return Optional.empty();
        }
        final Optional<AnimationParameterBookmarkService> serviceOpt = resolveAvailableService();
        if (serviceOpt.isEmpty()) {
            enterServiceUnavailable(text.apply("tab.bookmarks.error.serviceUnavailable"));
            return Optional.empty();
        }
        return serviceOpt;
    }

    private void handleWriteException(final RuntimeException ex) {
        if (ex instanceof UnsupportedOperationException unsupported) {
            enterServiceUnavailable(TimelineIssueFormatter.formatUnsupported(unsupported, text));
            return;
        }
        final String message =
                ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        showStatus(TurboismThemeTokens.errorForeground(), message);
    }

    private String sceneNameArg() {
        return scene.name() != null ? scene.name() : "";
    }

    private void showStatus(final Color foreground, final String statusText, final String detailText) {
        statusLabel.setForeground(foreground);
        statusLabel.setText(statusText);
        resultArea.setText(detailText);
    }

    private void showStatus(final Color foreground, final String message) {
        showStatus(foreground, message, message);
    }
}
