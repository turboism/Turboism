package dev.turboism.plugin.scenepalette;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Pure event-driven Swing dialog for previewing and atomically applying cyclic loop phase offsets
 * with optional per-attribute follow-through cascade on an active {@link AnimationScene}.
 */
final class LoopPhaseOffsetDialog extends JDialog {

    private static final String ESCAPE_ACTION_KEY = "closeLoopPhaseOffsetDialog";

    private final Function<String, String> text;
    private final Supplier<Optional<AnimationScene>> sceneResolver;
    private final List<AttributeItem> allAttributes = new ArrayList<>();
    private final Map<String, AttributeItem> attributeByGuid = new LinkedHashMap<>();
    private final Set<String> selectedGuids = new LinkedHashSet<>();
    private final DefaultListModel<AttributeItem> attributeModel = new DefaultListModel<>();
    private final JList<AttributeItem> attributeList = new JList<>(attributeModel);
    private final JTextField filterField = new JTextField();
    private final JLabel sceneInfoLabel = new JLabel();
    private final JButton refreshSceneButton;
    private final JSpinner loopStartSpinner;
    private final JSpinner loopEndSpinner;
    private final JSpinner baseOffsetSpinner;
    private final JSpinner cascadeStepSpinner;
    private final JComboBox<AnimationLoopUnclosedPolicy> unclosedPolicyCombo;
    private final JComboBox<AnimationCurveTools.LoopAnchor> autoCloseAnchorCombo;
    private final JTextArea previewArea = new JTextArea(10, 52);
    private final JLabel statusLabel = new JLabel();
    private final JButton moveUpButton;
    private final JButton moveDownButton;
    private final JButton previewButton;
    private final JButton applyButton;

    private AnimationScene scene;
    private boolean updatingListModel;

    LoopPhaseOffsetDialog(
            final Frame owner,
            final AnimationScene scene,
            final Function<String, String> text,
            final Runnable onClosed) {
        this(owner, scene, text, null, onClosed);
    }

    LoopPhaseOffsetDialog(
            final Frame owner,
            final AnimationScene scene,
            final Function<String, String> text,
            final Supplier<Optional<AnimationScene>> sceneResolver,
            final Runnable onClosed) {
        super(owner, text.apply("phaseOffset.dialog.title"), false);
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");
        this.sceneResolver = sceneResolver;

        TurboismWindowFactory.style(this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });

        final int defaultStart = defaultLoopStart(scene);
        final int defaultEnd = defaultLoopEnd(scene);

        loopStartSpinner = new JSpinner(new SpinnerNumberModel(defaultStart, -100_000, 100_000, 1));
        loopEndSpinner = new JSpinner(new SpinnerNumberModel(defaultEnd, -100_000, 100_000, 1));
        baseOffsetSpinner = new JSpinner(new SpinnerNumberModel(10, -100_000, 100_000, 1));
        cascadeStepSpinner = new JSpinner(new SpinnerNumberModel(0, -10_000, 10_000, 1));

        unclosedPolicyCombo = new JComboBox<>(AnimationLoopUnclosedPolicy.values());
        unclosedPolicyCombo.setRenderer(new PolicyCellRenderer());
        updatePolicyTooltip();

        autoCloseAnchorCombo = new JComboBox<>(AnimationCurveTools.LoopAnchor.values());
        autoCloseAnchorCombo.setRenderer(new AnchorCellRenderer());
        autoCloseAnchorCombo.setEnabled(false);
        updateAnchorTooltip();

        attributeList.setCellRenderer(new AttributeCellRenderer());
        populateAttributes(scene);

        refreshSceneButton = new JButton(text.apply("phaseOffset.button.refreshScene"));
        moveUpButton = new JButton(text.apply("phaseOffset.button.up"));
        moveDownButton = new JButton(text.apply("phaseOffset.button.down"));
        previewButton = new JButton(text.apply("phaseOffset.button.preview"));
        applyButton = new JButton(text.apply("phaseOffset.button.apply"));
        applyButton.setEnabled(false);

        updateSceneHeader();
        buildLayout();
        wireEvents();
        bindEscapeKey();
        pack();
        setMinimumSize(new Dimension(760, 540));
        setSize(new Dimension(820, 580));
        setLocationRelativeTo(owner);
    }

    private static int defaultLoopStart(final AnimationScene targetScene) {
        return targetScene.workspaceEndFrame() > targetScene.workspaceStartFrame()
                ? targetScene.workspaceStartFrame()
                : targetScene.startFrame();
    }

    private static int defaultLoopEnd(final AnimationScene targetScene) {
        return targetScene.workspaceEndFrame() > targetScene.workspaceStartFrame()
                ? targetScene.workspaceEndFrame()
                : targetScene.startFrame() + Math.max(1, targetScene.durationFrames());
    }

    private void populateAttributes(final AnimationScene targetScene) {
        allAttributes.clear();
        attributeByGuid.clear();
        selectedGuids.clear();
        for (final AnimationTrack track : targetScene.tracks()) {
            collectTrackAttributes(track, allAttributes);
        }
        for (final AttributeItem item : allAttributes) {
            attributeByGuid.put(item.attributeGuid(), item);
            selectedGuids.add(item.attributeGuid());
        }
        rebuildVisibleAttributes();
    }

    private void collectTrackAttributes(final AnimationTrack track, final List<AttributeItem> sink) {
        for (final AnimationAttribute attr : track.attributes()) {
            if (attr.kind() == AnimationAttributeKind.FLOAT || attr.kind() == AnimationAttributeKind.INTEGER) {
                sink.add(createAttributeItem(track.name(), attr));
            }
        }
        for (final AnimationTrack child : track.children()) {
            collectTrackAttributes(child, sink);
        }
    }

    private AttributeItem createAttributeItem(final String trackName, final AnimationAttribute attr) {
        final int keyCount = attr.keyframes().size();
        final boolean editable = attr.editable();
        final String displayLabel = editable
                ? format("phaseOffset.attribute.item", trackName, attr.name(), String.valueOf(keyCount))
                : format("phaseOffset.attribute.itemLocked", trackName, attr.name(), String.valueOf(keyCount));
        return new AttributeItem(trackName, attr.guid(), attr.name(), keyCount, editable, displayLabel);
    }

    private void refreshAttributeMetadata(final AnimationScene targetScene) {
        final List<AttributeItem> latest = new ArrayList<>();
        for (final AnimationTrack track : targetScene.tracks()) {
            collectTrackAttributes(track, latest);
        }
        final Map<String, AttributeItem> latestByGuid = new LinkedHashMap<>();
        for (final AttributeItem item : latest) {
            latestByGuid.put(item.attributeGuid(), item);
        }

        final List<AttributeItem> updatedOrder = new ArrayList<>(latest.size());
        final Set<String> seen = new LinkedHashSet<>();
        for (final AttributeItem existing : allAttributes) {
            final AttributeItem fresh = latestByGuid.get(existing.attributeGuid());
            if (fresh != null) {
                updatedOrder.add(fresh);
                seen.add(fresh.attributeGuid());
            }
        }
        for (final AttributeItem item : latest) {
            if (seen.add(item.attributeGuid())) {
                updatedOrder.add(item);
            }
        }

        allAttributes.clear();
        allAttributes.addAll(updatedOrder);
        attributeByGuid.clear();
        for (final AttributeItem item : allAttributes) {
            attributeByGuid.put(item.attributeGuid(), item);
        }
        selectedGuids.retainAll(attributeByGuid.keySet());
        rebuildVisibleAttributes();
    }

    private void rebuildVisibleAttributes() {
        final String query = filterField.getText() == null
                ? ""
                : filterField.getText().trim().toLowerCase(Locale.ROOT);
        updatingListModel = true;
        try {
            attributeModel.clear();
            final List<Integer> indicesToSelect = new ArrayList<>();
            for (final AttributeItem item : allAttributes) {
                if (matchesFilter(item, query)) {
                    final int idx = attributeModel.size();
                    attributeModel.addElement(item);
                    if (selectedGuids.contains(item.attributeGuid())) {
                        indicesToSelect.add(idx);
                    }
                }
            }
            if (indicesToSelect.isEmpty()) {
                attributeList.clearSelection();
            } else {
                final int[] indices = new int[indicesToSelect.size()];
                for (int i = 0; i < indicesToSelect.size(); i++) {
                    indices[i] = indicesToSelect.get(i);
                }
                attributeList.setSelectedIndices(indices);
            }
        } finally {
            updatingListModel = false;
        }
    }

    private static boolean matchesFilter(final AttributeItem item, final String normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            return true;
        }
        final String combined = (item.trackName() + " / " + item.attributeName()).toLowerCase(Locale.ROOT);
        return combined.contains(normalizedQuery);
    }

    private void updateSceneHeader() {
        sceneInfoLabel.setText(format(
                "phaseOffset.header.sceneInfo",
                text.apply("phaseOffset.label.scene"),
                scene.name(),
                String.format(Locale.ROOT, "%.1f", scene.framesPerSecond()),
                String.valueOf(scene.startFrame()),
                String.valueOf(scene.startFrame() + scene.durationFrames())));
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        // Header
        final JPanel header = new JPanel(new BorderLayout(8, 0));
        sceneInfoLabel.setFont(sceneInfoLabel.getFont().deriveFont(Font.BOLD));
        sceneInfoLabel.setForeground(TurboismThemeTokens.textPrimary());
        header.add(sceneInfoLabel, BorderLayout.WEST);
        header.add(refreshSceneButton, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        // Left: filter + ordered target attributes for cascade
        final JPanel attrPanel = new JPanel(new BorderLayout(6, 6));
        attrPanel.setBorder(BorderFactory.createTitledBorder(text.apply("phaseOffset.section.attributes")));

        final JPanel filterBar = new JPanel(new BorderLayout(6, 0));
        final JLabel filterLabel = new JLabel(text.apply("phaseOffset.label.filter"));
        filterLabel.setForeground(TurboismThemeTokens.textMuted());
        filterField.setToolTipText(text.apply("phaseOffset.filter.tooltip"));
        filterBar.add(filterLabel, BorderLayout.WEST);
        filterBar.add(filterField, BorderLayout.CENTER);
        attrPanel.add(filterBar, BorderLayout.NORTH);

        attributeList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        attributeList.setVisibleRowCount(8);
        attrPanel.add(new JScrollPane(attributeList), BorderLayout.CENTER);

        final JPanel orderButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        final JButton selectAllButton = new JButton(text.apply("phaseOffset.button.selectAll"));
        selectAllButton.addActionListener(e -> {
            if (!attributeModel.isEmpty()) {
                attributeList.setSelectionInterval(0, attributeModel.size() - 1);
            }
        });
        orderButtons.add(moveUpButton);
        orderButtons.add(moveDownButton);
        orderButtons.add(selectAllButton);
        attrPanel.add(orderButtons, BorderLayout.SOUTH);

        // Right: parameters
        final JPanel paramsPanel = new JPanel(new GridBagLayout());
        paramsPanel.setBorder(BorderFactory.createTitledBorder(text.apply("phaseOffset.section.parameters")));
        final GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(4, 6, 4, 6);
        gc.anchor = GridBagConstraints.WEST;
        gc.fill = GridBagConstraints.HORIZONTAL;

        addRow(paramsPanel, gc, 0, text.apply("phaseOffset.label.loopStart"), loopStartSpinner);
        addRow(paramsPanel, gc, 1, text.apply("phaseOffset.label.loopEnd"), loopEndSpinner);
        addRow(paramsPanel, gc, 2, text.apply("phaseOffset.label.baseOffset"), baseOffsetSpinner);
        addRow(paramsPanel, gc, 3, text.apply("phaseOffset.label.cascadeStep"), cascadeStepSpinner);
        addRow(paramsPanel, gc, 4, text.apply("phaseOffset.label.unclosedPolicy"), unclosedPolicyCombo);
        addRow(paramsPanel, gc, 5, text.apply("phaseOffset.label.autoCloseAnchor"), autoCloseAnchorCombo);

        gc.gridx = 0;
        gc.gridy = 6;
        gc.gridwidth = 2;
        gc.weighty = 1.0;
        paramsPanel.add(new JPanel(), gc);

        final JSplitPane topSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, attrPanel, paramsPanel);
        topSplit.setResizeWeight(0.55);

        // Bottom: preflight preview area
        final JPanel previewPanel = new JPanel(new BorderLayout(4, 4));
        previewPanel.setBorder(BorderFactory.createTitledBorder(text.apply("phaseOffset.section.preview")));
        previewArea.setEditable(false);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        previewArea.setBackground(TurboismThemeTokens.surfaceSubtleBackground());
        previewArea.setForeground(TurboismThemeTokens.textPrimary());
        previewArea.setText(text.apply("phaseOffset.preview.placeholder"));
        previewPanel.add(new JScrollPane(previewArea), BorderLayout.CENTER);

        final JSplitPane mainSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topSplit, previewPanel);
        mainSplit.setResizeWeight(0.52);
        root.add(mainSplit, BorderLayout.CENTER);

        // Footer: status + action buttons
        final JPanel footer = new JPanel(new BorderLayout(8, 0));
        setStatus(text.apply("phaseOffset.status.ready"), TurboismThemeTokens.textMuted());
        footer.add(statusLabel, BorderLayout.WEST);

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        final JButton closeButton = new JButton(text.apply("phaseOffset.button.close"));
        closeButton.addActionListener(e -> dispose());
        actions.add(previewButton);
        actions.add(applyButton);
        actions.add(closeButton);
        footer.add(actions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private static void addRow(
            final JPanel panel,
            final GridBagConstraints gc,
            final int row,
            final String label,
            final Component control) {
        gc.gridx = 0;
        gc.gridy = row;
        gc.weightx = 0.0;
        panel.add(new JLabel(label), gc);
        gc.gridx = 1;
        gc.weightx = 1.0;
        panel.add(control, gc);
    }

    private void wireEvents() {
        refreshSceneButton.addActionListener(e -> refreshSceneNow());
        moveUpButton.addActionListener(e -> moveSelection(-1));
        moveDownButton.addActionListener(e -> moveSelection(1));
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                onFilterChanged();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                onFilterChanged();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                onFilterChanged();
            }
        });
        unclosedPolicyCombo.addActionListener(e -> {
            final AnimationLoopUnclosedPolicy policy =
                    (AnimationLoopUnclosedPolicy) unclosedPolicyCombo.getSelectedItem();
            autoCloseAnchorCombo.setEnabled(policy == AnimationLoopUnclosedPolicy.AUTO_CLOSE);
            updatePolicyTooltip();
            applyButton.setEnabled(false);
        });
        autoCloseAnchorCombo.addActionListener(e -> {
            updateAnchorTooltip();
            applyButton.setEnabled(false);
        });
        loopStartSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        loopEndSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        baseOffsetSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        cascadeStepSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        attributeList.addListSelectionListener(e -> {
            if (updatingListModel || e.getValueIsAdjusting()) {
                return;
            }
            syncVisibleSelectionToSelectedGuids();
            applyButton.setEnabled(false);
        });
        previewButton.addActionListener(e -> previewNow());
        applyButton.addActionListener(e -> applyNow());
    }

    private void bindEscapeKey() {
        getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
        getRootPane().getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent e) {
                dispose();
            }
        });
    }

    private void onFilterChanged() {
        if (updatingListModel) {
            return;
        }
        rebuildVisibleAttributes();
        applyButton.setEnabled(false);
    }

    private void syncVisibleSelectionToSelectedGuids() {
        final Set<String> visibleSelected = new LinkedHashSet<>();
        for (final AttributeItem item : attributeList.getSelectedValuesList()) {
            visibleSelected.add(item.attributeGuid());
        }
        for (int i = 0; i < attributeModel.size(); i++) {
            final String guid = attributeModel.getElementAt(i).attributeGuid();
            if (visibleSelected.contains(guid)) {
                selectedGuids.add(guid);
            } else {
                selectedGuids.remove(guid);
            }
        }
    }

    private void setStatus(final String message, final Color foreground) {
        statusLabel.setText(message);
        statusLabel.setForeground(foreground);
    }

    private void updatePolicyTooltip() {
        final AnimationLoopUnclosedPolicy policy = (AnimationLoopUnclosedPolicy) unclosedPolicyCombo.getSelectedItem();
        unclosedPolicyCombo.setToolTipText(policy == null ? null : policyTooltip(policy));
    }

    private void updateAnchorTooltip() {
        final AnimationCurveTools.LoopAnchor anchor =
                (AnimationCurveTools.LoopAnchor) autoCloseAnchorCombo.getSelectedItem();
        autoCloseAnchorCombo.setToolTipText(anchor == null ? null : anchorTooltip(anchor));
    }

    String boundSceneGuid() {
        return scene.guid();
    }

    void rebindScene(final AnimationScene newScene) {
        this.scene = Objects.requireNonNull(newScene, "newScene");
        updateSceneHeader();
        loopStartSpinner.setValue(defaultLoopStart(newScene));
        loopEndSpinner.setValue(defaultLoopEnd(newScene));

        updatingListModel = true;
        try {
            filterField.setText("");
        } finally {
            updatingListModel = false;
        }
        populateAttributes(newScene);
        previewArea.setText(text.apply("phaseOffset.preview.placeholder"));
        previewArea.setCaretPosition(0);
        applyButton.setEnabled(false);
        setStatus(text.apply("phaseOffset.status.ready"), TurboismThemeTokens.textMuted());
    }

    void refreshSceneNow() {
        final Optional<AnimationScene> latestOpt = sceneResolver != null ? sceneResolver.get() : Optional.of(scene);
        if (latestOpt.isEmpty()) {
            applyButton.setEnabled(false);
            setStatus(text.apply("phaseOffset.error.noActiveScene"), TurboismThemeTokens.errorForeground());
            return;
        }
        final AnimationScene latest = latestOpt.get();
        if (!Objects.equals(latest.guid(), scene.guid())) {
            rebindScene(latest);
            setStatus(
                    format("phaseOffset.status.sceneSwitched", latest.name()), TurboismThemeTokens.successForeground());
            return;
        }
        this.scene = latest;
        updateSceneHeader();
        refreshAttributeMetadata(latest);
        applyButton.setEnabled(false);
        setStatus(text.apply("phaseOffset.status.sceneRefreshed"), TurboismThemeTokens.successForeground());
    }

    void moveSelection(final int delta) {
        if (delta == 0) {
            return;
        }
        final int[] indices = attributeList.getSelectedIndices();
        if (indices.length == 0) {
            return;
        }
        if (delta < 0 && indices[0] == 0) {
            return;
        }
        if (delta > 0 && indices[indices.length - 1] == attributeModel.size() - 1) {
            return;
        }

        final int[] newIndices = new int[indices.length];
        updatingListModel = true;
        try {
            if (delta < 0) {
                for (int i = 0; i < indices.length; i++) {
                    final int idx = indices[i];
                    final int target = idx - 1;
                    swapVisibleAndMaster(idx, target);
                    newIndices[i] = target;
                }
            } else {
                for (int i = indices.length - 1; i >= 0; i--) {
                    final int idx = indices[i];
                    final int target = idx + 1;
                    swapVisibleAndMaster(idx, target);
                    newIndices[i] = target;
                }
            }
            attributeList.setSelectedIndices(newIndices);
            attributeList.ensureIndexIsVisible(delta < 0 ? newIndices[0] : newIndices[newIndices.length - 1]);
        } finally {
            updatingListModel = false;
        }
        applyButton.setEnabled(false);
    }

    private void swapVisibleAndMaster(final int indexA, final int indexB) {
        final AttributeItem itemA = attributeModel.getElementAt(indexA);
        final AttributeItem itemB = attributeModel.getElementAt(indexB);
        attributeModel.set(indexA, itemB);
        attributeModel.set(indexB, itemA);

        final int masterA = indexOfMaster(itemA.attributeGuid());
        final int masterB = indexOfMaster(itemB.attributeGuid());
        if (masterA >= 0 && masterB >= 0) {
            allAttributes.set(masterA, itemB);
            allAttributes.set(masterB, itemA);
        }
    }

    private int indexOfMaster(final String guid) {
        for (int i = 0; i < allAttributes.size(); i++) {
            if (Objects.equals(allAttributes.get(i).attributeGuid(), guid)) {
                return i;
            }
        }
        return -1;
    }

    AnimationCyclicPhaseOffsetPlan previewNow() {
        final List<String> guids = selectedAttributeGuids();
        if (guids.isEmpty()) {
            previewArea.setText(text.apply("phaseOffset.error.noAttributes"));
            setStatus(text.apply("phaseOffset.status.invalid"), TurboismThemeTokens.errorForeground());
            applyButton.setEnabled(false);
            return null;
        }
        final AnimationCyclicPhaseOffsetRequest request = buildRequest(guids);
        try {
            final AnimationCyclicPhaseOffsetPlan plan = scene.planCyclicPhaseOffset(request);
            renderPlan(plan);
            applyButton.setEnabled(plan.isValid());
            setStatus(
                    plan.isValid()
                            ? text.apply("phaseOffset.status.previewValid")
                            : text.apply("phaseOffset.status.invalid"),
                    plan.isValid() ? TurboismThemeTokens.successForeground() : TurboismThemeTokens.errorForeground());
            return plan;
        } catch (RuntimeException ex) {
            renderRuntimeError(ex);
            setStatus(text.apply("phaseOffset.status.invalid"), TurboismThemeTokens.errorForeground());
            applyButton.setEnabled(false);
            return null;
        }
    }

    AnimationCyclicPhaseOffsetResult applyNow() {
        final List<String> guids = selectedAttributeGuids();
        if (guids.isEmpty()) {
            previewArea.setText(text.apply("phaseOffset.error.noAttributes"));
            setStatus(text.apply("phaseOffset.status.invalid"), TurboismThemeTokens.errorForeground());
            applyButton.setEnabled(false);
            return null;
        }
        final AnimationCyclicPhaseOffsetRequest request = buildRequest(guids);
        try {
            final AnimationCyclicPhaseOffsetResult result = scene.applyCyclicPhaseOffset(request);
            applyButton.setEnabled(false);
            refreshAttributeMetadata(scene);
            renderResult(result);
            setStatus(text.apply("phaseOffset.status.applied"), TurboismThemeTokens.successForeground());
            return result;
        } catch (AnimationTimelineEditException ex) {
            renderIssues(ex.issues());
            setStatus(text.apply("phaseOffset.status.invalid"), TurboismThemeTokens.errorForeground());
            applyButton.setEnabled(false);
            return null;
        } catch (RuntimeException ex) {
            renderRuntimeError(ex);
            setStatus(text.apply("phaseOffset.status.invalid"), TurboismThemeTokens.errorForeground());
            applyButton.setEnabled(false);
            return null;
        }
    }

    void setParameters(
            final int loopStart,
            final int loopEnd,
            final int baseOffset,
            final int cascadeStep,
            final AnimationLoopUnclosedPolicy policy,
            final AnimationCurveTools.LoopAnchor anchor) {
        loopStartSpinner.setValue(loopStart);
        loopEndSpinner.setValue(loopEnd);
        baseOffsetSpinner.setValue(baseOffset);
        cascadeStepSpinner.setValue(cascadeStep);
        unclosedPolicyCombo.setSelectedItem(policy);
        autoCloseAnchorCombo.setSelectedItem(anchor);
        autoCloseAnchorCombo.setEnabled(policy == AnimationLoopUnclosedPolicy.AUTO_CLOSE);
        updatePolicyTooltip();
        updateAnchorTooltip();
    }

    void setSelectedIndicesForTest(final int... indices) {
        attributeList.setSelectedIndices(indices);
    }

    void setFilterText(final String query) {
        filterField.setText(query == null ? "" : query);
    }

    List<String> visibleAttributeLabels() {
        final List<String> labels = new ArrayList<>(attributeModel.size());
        for (int i = 0; i < attributeModel.size(); i++) {
            labels.add(attributeModel.getElementAt(i).displayLabel());
        }
        return labels;
    }

    List<String> visibleAttributeGuids() {
        final List<String> guids = new ArrayList<>(attributeModel.size());
        for (int i = 0; i < attributeModel.size(); i++) {
            guids.add(attributeModel.getElementAt(i).attributeGuid());
        }
        return guids;
    }

    JComboBox<AnimationLoopUnclosedPolicy> unclosedPolicyComboForTest() {
        return unclosedPolicyCombo;
    }

    JComboBox<AnimationCurveTools.LoopAnchor> autoCloseAnchorComboForTest() {
        return autoCloseAnchorCombo;
    }

    List<String> selectedAttributeGuids() {
        final List<AttributeItem> selected = attributeList.getSelectedValuesList();
        final List<String> guids = new ArrayList<>(selected.size());
        for (final AttributeItem item : selected) {
            guids.add(item.attributeGuid());
        }
        return guids;
    }

    String previewText() {
        return previewArea.getText();
    }

    boolean isApplyEnabled() {
        return applyButton.isEnabled();
    }

    private AnimationCyclicPhaseOffsetRequest buildRequest(final List<String> guids) {
        return new AnimationCyclicPhaseOffsetRequest(
                ((Number) loopStartSpinner.getValue()).intValue(),
                ((Number) loopEndSpinner.getValue()).intValue(),
                guids,
                ((Number) baseOffsetSpinner.getValue()).intValue(),
                ((Number) cascadeStepSpinner.getValue()).intValue(),
                (AnimationLoopUnclosedPolicy) unclosedPolicyCombo.getSelectedItem(),
                (AnimationCurveTools.LoopAnchor) autoCloseAnchorCombo.getSelectedItem());
    }

    private void renderPlan(final AnimationCyclicPhaseOffsetPlan plan) {
        final StringBuilder sb = new StringBuilder();
        final String status = plan.isValid()
                ? text.apply("phaseOffset.preview.statusValid")
                : text.apply("phaseOffset.preview.statusIssues");
        sb.append(format(
                        "phaseOffset.preview.header",
                        status,
                        String.valueOf(plan.loopStartFrame()),
                        String.valueOf(plan.loopEndFrame()),
                        formatSigned(plan.basePhaseOffsetFrames()),
                        formatSigned(plan.cascadeStepFrames())))
                .append('\n');
        sb.append(format(
                        "phaseOffset.preview.summary",
                        String.valueOf(plan.attributePlans().size()),
                        String.valueOf(plan.totalMovedKeyframes()),
                        String.valueOf(plan.totalBoundaryKeyframesInserted())))
                .append('\n');
        sb.append("--------------------------------------------------------------------\n");
        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap : plan.attributePlans()) {
            sb.append(format(
                            "phaseOffset.preview.attributeLine",
                            formatAttributeName(ap.attributeGuid()),
                            formatSigned(ap.appliedOffsetFrames()),
                            String.valueOf(ap.movedKeyframes()),
                            String.valueOf(ap.boundaryKeyframesInserted()),
                            formatValueContinuity(ap.afterContinuity()),
                            formatTangentContinuity(ap.afterContinuity())))
                    .append('\n');
        }
        if (!plan.issues().isEmpty()) {
            sb.append('\n')
                    .append(text.apply("phaseOffset.issues.preflightHeading"))
                    .append('\n');
            appendIssues(sb, plan.issues());
        }
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void renderResult(final AnimationCyclicPhaseOffsetResult result) {
        final StringBuilder sb = new StringBuilder();
        sb.append(format(
                        "phaseOffset.result.header",
                        String.valueOf(result.loopStartFrame()),
                        String.valueOf(result.loopEndFrame()),
                        String.valueOf(result.affectedAttributes()),
                        String.valueOf(result.movedKeyframes()),
                        String.valueOf(result.boundaryKeyframesInserted())))
                .append('\n');
        sb.append("--------------------------------------------------------------------\n");
        for (final AnimationCyclicPhaseOffsetResult.AttributeSummary s : result.attributeSummaries()) {
            sb.append(format(
                            "phaseOffset.preview.attributeLine",
                            formatAttributeName(s.attributeGuid()),
                            formatSigned(s.appliedOffsetFrames()),
                            String.valueOf(s.movedKeyframes()),
                            String.valueOf(s.boundaryKeyframesInserted()),
                            formatValueContinuity(s.afterContinuity()),
                            formatTangentContinuity(s.afterContinuity())))
                    .append('\n');
        }
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void renderIssues(final List<AnimationTimelineEditIssue> issues) {
        final StringBuilder sb = new StringBuilder();
        sb.append(text.apply("phaseOffset.issues.rejectedHeading")).append('\n');
        appendIssues(sb, issues);
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void appendIssues(final StringBuilder sb, final List<AnimationTimelineEditIssue> issues) {
        for (final AnimationTimelineEditIssue issue : issues) {
            sb.append("  [").append(localizeIssueCode(issue.code())).append("] ");
            if (issue.attributeGuid().isPresent()) {
                sb.append(formatAttributeName(issue.attributeGuid().get())).append(" - ");
            }
            sb.append(issue.message()).append('\n');
        }
    }

    private void renderRuntimeError(final RuntimeException ex) {
        final String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : ex.getClass().getSimpleName();
        previewArea.setText(format("phaseOffset.error.operationFailed", detail) + '\n');
        previewArea.setCaretPosition(0);
    }

    private String formatAttributeName(final String guid) {
        final AttributeItem item = attributeByGuid.get(guid);
        if (item != null) {
            return item.trackName() + " / " + item.attributeName();
        }
        return guid;
    }

    private String formatValueContinuity(final Optional<AnimationCurveTools.LoopSeamContinuity> continuity) {
        return continuity
                .map(c -> text.apply(
                        c.valueContinuous() ? "phaseOffset.continuity.valueOk" : "phaseOffset.continuity.valueGap"))
                .orElseGet(() -> text.apply("phaseOffset.continuity.unavailable"));
    }

    private String formatTangentContinuity(final Optional<AnimationCurveTools.LoopSeamContinuity> continuity) {
        return continuity
                .map(c -> text.apply(
                        c.tangentContinuous()
                                ? "phaseOffset.continuity.tangentOk"
                                : "phaseOffset.continuity.tangentKink"))
                .orElseGet(() -> text.apply("phaseOffset.continuity.unavailable"));
    }

    private String policyLabel(final AnimationLoopUnclosedPolicy policy) {
        return switch (policy) {
            case FAIL -> text.apply("phaseOffset.policy.fail");
            case AUTO_CLOSE -> text.apply("phaseOffset.policy.autoClose");
        };
    }

    private String policyTooltip(final AnimationLoopUnclosedPolicy policy) {
        return switch (policy) {
            case FAIL -> text.apply("phaseOffset.policy.fail.tooltip");
            case AUTO_CLOSE -> text.apply("phaseOffset.policy.autoClose.tooltip");
        };
    }

    private String anchorLabel(final AnimationCurveTools.LoopAnchor anchor) {
        return switch (anchor) {
            case MATCH_START -> text.apply("phaseOffset.anchor.matchStart");
            case MATCH_END -> text.apply("phaseOffset.anchor.matchEnd");
            case AVERAGE -> text.apply("phaseOffset.anchor.average");
        };
    }

    private String anchorTooltip(final AnimationCurveTools.LoopAnchor anchor) {
        return switch (anchor) {
            case MATCH_START -> text.apply("phaseOffset.anchor.matchStart.tooltip");
            case MATCH_END -> text.apply("phaseOffset.anchor.matchEnd.tooltip");
            case AVERAGE -> text.apply("phaseOffset.anchor.average.tooltip");
        };
    }

    private String localizeIssueCode(final AnimationTimelineEditIssue.EditIssueCode code) {
        return switch (code) {
            case OUT_OF_SCENE_BOUNDS -> text.apply("phaseOffset.issue.outOfSceneBounds");
            case OUT_OF_TRACK_BOUNDS -> text.apply("phaseOffset.issue.outOfTrackBounds");
            case TRACK_LOCKED -> text.apply("phaseOffset.issue.trackLocked");
            case ATTRIBUTE_LOCKED -> text.apply("phaseOffset.issue.attributeLocked");
            case MARKER_LOCKED -> text.apply("phaseOffset.issue.markerLocked");
            case KEYFRAME_COLLISION -> text.apply("phaseOffset.issue.keyframeCollision");
            case EVENT_COLLISION -> text.apply("phaseOffset.issue.eventCollision");
            case NON_MONOTONIC_BEZIER_HANDLE -> text.apply("phaseOffset.issue.nonMonotonicBezierHandle");
            case VALUE_OUT_OF_RANGE -> text.apply("phaseOffset.issue.valueOutOfRange");
            case MISSING_KEYFRAME -> text.apply("phaseOffset.issue.missingKeyframe");
            case MISSING_EVENT -> text.apply("phaseOffset.issue.missingEvent");
            case ATTRIBUTE_NOT_FOUND -> text.apply("phaseOffset.issue.attributeNotFound");
            case TRACK_NOT_FOUND -> text.apply("phaseOffset.issue.trackNotFound");
            case PARAMETER_NOT_DEFINED -> text.apply("phaseOffset.issue.parameterNotDefined");
            case UNSUPPORTED_ATTRIBUTE_KIND -> text.apply("phaseOffset.issue.unsupportedAttributeKind");
            case BUDGET_EXCEEDED -> text.apply("phaseOffset.issue.budgetExceeded");
            case INVALID_LOOP_RANGE -> text.apply("phaseOffset.issue.invalidLoopRange");
            case LOOP_NOT_CLOSED -> text.apply("phaseOffset.issue.loopNotClosed");
            case EMPTY_LOOP_RANGE -> text.apply("phaseOffset.issue.emptyLoopRange");
        };
    }

    private String format(final String key, final Object... args) {
        final String pattern = text.apply(key);
        if (args == null || args.length == 0) {
            return pattern;
        }
        try {
            return MessageFormat.format(pattern, args);
        } catch (IllegalArgumentException ignored) {
            return pattern;
        }
    }

    private static String formatSigned(final int value) {
        return value >= 0 ? "+" + value : Integer.toString(value);
    }

    private final class PolicyCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final JLabel label =
                    (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof AnimationLoopUnclosedPolicy policy) {
                label.setText(policyLabel(policy));
                label.setToolTipText(policyTooltip(policy));
            }
            return label;
        }
    }

    private final class AnchorCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final JLabel label =
                    (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof AnimationCurveTools.LoopAnchor anchor) {
                label.setText(anchorLabel(anchor));
                label.setToolTipText(anchorTooltip(anchor));
            }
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
            final JLabel label =
                    (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof AttributeItem item) {
                label.setText(item.displayLabel());
                if (!isSelected) {
                    label.setForeground(
                            item.editable() ? TurboismThemeTokens.textPrimary() : TurboismThemeTokens.textMuted());
                }
            }
            return label;
        }
    }

    private record AttributeItem(
            String trackName,
            String attributeGuid,
            String attributeName,
            int keyframeCount,
            boolean editable,
            String displayLabel) {
        @Override
        public String toString() {
            return displayLabel;
        }
    }
}
