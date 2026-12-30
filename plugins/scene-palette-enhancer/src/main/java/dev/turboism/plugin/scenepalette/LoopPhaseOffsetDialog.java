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
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/**
 * Pure event-driven Swing dialog for previewing ({@code dryRun}) and atomically applying cyclic
 * loop phase offsets with optional per-attribute follow-through cascade on an active
 * {@link AnimationScene}.
 */
final class LoopPhaseOffsetDialog extends JDialog {

    private final AnimationScene scene;
    private final Function<String, String> text;
    private final DefaultListModel<AttributeItem> attributeModel = new DefaultListModel<>();
    private final JList<AttributeItem> attributeList = new JList<>(attributeModel);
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

    LoopPhaseOffsetDialog(
            final Frame owner,
            final AnimationScene scene,
            final Function<String, String> text,
            final Runnable onClosed) {
        super(owner, text.apply("phaseOffset.dialog.title"), false);
        this.scene = Objects.requireNonNull(scene, "scene");
        this.text = Objects.requireNonNull(text, "text");

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });

        final int defaultStart = scene.workspaceEndFrame() > scene.workspaceStartFrame()
                ? scene.workspaceStartFrame()
                : scene.startFrame();
        final int defaultEnd = scene.workspaceEndFrame() > scene.workspaceStartFrame()
                ? scene.workspaceEndFrame()
                : scene.startFrame() + Math.max(1, scene.durationFrames());

        loopStartSpinner = new JSpinner(new SpinnerNumberModel(defaultStart, -100_000, 100_000, 1));
        loopEndSpinner = new JSpinner(new SpinnerNumberModel(defaultEnd, -100_000, 100_000, 1));
        baseOffsetSpinner = new JSpinner(new SpinnerNumberModel(10, -100_000, 100_000, 1));
        cascadeStepSpinner = new JSpinner(new SpinnerNumberModel(0, -10_000, 10_000, 1));
        unclosedPolicyCombo = new JComboBox<>(AnimationLoopUnclosedPolicy.values());
        autoCloseAnchorCombo = new JComboBox<>(AnimationCurveTools.LoopAnchor.values());
        autoCloseAnchorCombo.setEnabled(false);

        populateAttributes(scene);

        moveUpButton = new JButton(text.apply("phaseOffset.button.up"));
        moveDownButton = new JButton(text.apply("phaseOffset.button.down"));
        previewButton = new JButton(text.apply("phaseOffset.button.preview"));
        applyButton = new JButton(text.apply("phaseOffset.button.apply"));
        applyButton.setEnabled(false);

        buildLayout();
        wireEvents();
        pack();
        setMinimumSize(new Dimension(740, 520));
        setSize(new Dimension(780, 560));
        setLocationRelativeTo(owner);
    }

    private void populateAttributes(final AnimationScene targetScene) {
        for (final AnimationTrack track : targetScene.tracks()) {
            collectTrackAttributes(track);
        }
        if (!attributeModel.isEmpty()) {
            attributeList.setSelectionInterval(0, attributeModel.size() - 1);
        }
    }

    private void collectTrackAttributes(final AnimationTrack track) {
        for (final AnimationAttribute attr : track.attributes()) {
            if (attr.kind() == AnimationAttributeKind.FLOAT || attr.kind() == AnimationAttributeKind.INTEGER) {
                attributeModel.addElement(new AttributeItem(
                        track.name(), attr.guid(), attr.name(), attr.keyframes().size(), attr.editable()));
            }
        }
        for (final AnimationTrack child : track.children()) {
            collectTrackAttributes(child);
        }
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        // Header
        final JPanel header = new JPanel(new BorderLayout());
        final JLabel sceneInfo = new JLabel(String.format(
                Locale.ROOT,
                "%s: %s  |  %.1f fps  |  [%d..%d]",
                text.apply("phaseOffset.label.scene"),
                scene.name(),
                scene.framesPerSecond(),
                scene.startFrame(),
                scene.startFrame() + scene.durationFrames()));
        sceneInfo.setFont(sceneInfo.getFont().deriveFont(Font.BOLD));
        header.add(sceneInfo, BorderLayout.WEST);
        root.add(header, BorderLayout.NORTH);

        // Left: ordered target attributes for cascade
        final JPanel attrPanel = new JPanel(new BorderLayout(6, 6));
        attrPanel.setBorder(BorderFactory.createTitledBorder(text.apply("phaseOffset.section.attributes")));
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

        // Bottom: dry-run preview area
        final JPanel previewPanel = new JPanel(new BorderLayout(4, 4));
        previewPanel.setBorder(BorderFactory.createTitledBorder(text.apply("phaseOffset.section.preview")));
        previewArea.setEditable(false);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        previewArea.setText(text.apply("phaseOffset.preview.placeholder"));
        previewPanel.add(new JScrollPane(previewArea), BorderLayout.CENTER);

        final JSplitPane mainSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topSplit, previewPanel);
        mainSplit.setResizeWeight(0.52);
        root.add(mainSplit, BorderLayout.CENTER);

        // Footer: status + action buttons
        final JPanel footer = new JPanel(new BorderLayout(8, 0));
        statusLabel.setText(text.apply("phaseOffset.status.ready"));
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
            final java.awt.Component control) {
        gc.gridx = 0;
        gc.gridy = row;
        gc.weightx = 0.0;
        panel.add(new JLabel(label), gc);
        gc.gridx = 1;
        gc.weightx = 1.0;
        panel.add(control, gc);
    }

    private void wireEvents() {
        moveUpButton.addActionListener(e -> moveSelection(-1));
        moveDownButton.addActionListener(e -> moveSelection(1));
        unclosedPolicyCombo.addActionListener(e -> {
            final AnimationLoopUnclosedPolicy policy =
                    (AnimationLoopUnclosedPolicy) unclosedPolicyCombo.getSelectedItem();
            autoCloseAnchorCombo.setEnabled(policy == AnimationLoopUnclosedPolicy.AUTO_CLOSE);
            applyButton.setEnabled(false);
        });
        autoCloseAnchorCombo.addActionListener(e -> applyButton.setEnabled(false));
        loopStartSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        loopEndSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        baseOffsetSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        cascadeStepSpinner.addChangeListener(e -> applyButton.setEnabled(false));
        attributeList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                applyButton.setEnabled(false);
            }
        });
        previewButton.addActionListener(e -> previewNow());
        applyButton.addActionListener(e -> applyNow());
    }

    private void moveSelection(final int delta) {
        final int idx = attributeList.getSelectedIndex();
        if (idx < 0) {
            return;
        }
        final int next = idx + delta;
        if (next < 0 || next >= attributeModel.size()) {
            return;
        }
        final AttributeItem item = attributeModel.remove(idx);
        attributeModel.add(next, item);
        attributeList.setSelectedIndex(next);
        applyButton.setEnabled(false);
    }

    AnimationCyclicPhaseOffsetPlan previewNow() {
        final List<String> guids = selectedAttributeGuids();
        if (guids.isEmpty()) {
            previewArea.setText(text.apply("phaseOffset.error.noAttributes"));
            statusLabel.setText(text.apply("phaseOffset.status.invalid"));
            applyButton.setEnabled(false);
            return null;
        }
        final AnimationCyclicPhaseOffsetRequest request = buildRequest(guids);
        try {
            final AnimationCyclicPhaseOffsetPlan plan = scene.planCyclicPhaseOffset(request);
            renderPlan(plan);
            applyButton.setEnabled(plan.isValid());
            statusLabel.setText(
                    plan.isValid()
                            ? text.apply("phaseOffset.status.previewValid")
                            : text.apply("phaseOffset.status.invalid"));
            return plan;
        } catch (RuntimeException ex) {
            renderRuntimeError(ex);
            statusLabel.setText(text.apply("phaseOffset.status.invalid"));
            applyButton.setEnabled(false);
            return null;
        }
    }

    AnimationCyclicPhaseOffsetResult applyNow() {
        final List<String> guids = selectedAttributeGuids();
        if (guids.isEmpty()) {
            previewArea.setText(text.apply("phaseOffset.error.noAttributes"));
            statusLabel.setText(text.apply("phaseOffset.status.invalid"));
            return null;
        }
        final AnimationCyclicPhaseOffsetRequest request = buildRequest(guids);
        try {
            final AnimationCyclicPhaseOffsetResult result = scene.applyCyclicPhaseOffset(request);
            renderResult(result);
            statusLabel.setText(text.apply("phaseOffset.status.applied"));
            return result;
        } catch (AnimationTimelineEditException ex) {
            renderIssues(ex.issues());
            statusLabel.setText(text.apply("phaseOffset.status.invalid"));
            applyButton.setEnabled(false);
            return null;
        } catch (RuntimeException ex) {
            renderRuntimeError(ex);
            statusLabel.setText(text.apply("phaseOffset.status.invalid"));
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
        sb.append(String.format(
                Locale.ROOT,
                "Dry Run [%s]  Loop [%d..%d]  Base: %+df  Cascade: %+df/attr%n",
                plan.isValid() ? "VALID" : "ISSUES",
                plan.loopStartFrame(),
                plan.loopEndFrame(),
                plan.basePhaseOffsetFrames(),
                plan.cascadeStepFrames()));
        sb.append(String.format(
                Locale.ROOT,
                "Attributes: %d  |  Moved keys: %d  |  Boundary keys inserted: %d%n",
                plan.attributePlans().size(),
                plan.totalMovedKeyframes(),
                plan.totalBoundaryKeyframesInserted()));
        sb.append("--------------------------------------------------------------------\n");
        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap : plan.attributePlans()) {
            sb.append(String.format(
                    Locale.ROOT,
                    "• %s  offset=%+df  moved=%d  boundary=+%d  C0=%s  C1=%s%n",
                    ap.attributeGuid(),
                    ap.appliedOffsetFrames(),
                    ap.movedKeyframes(),
                    ap.boundaryKeyframesInserted(),
                    ap.afterContinuity()
                            .map(c -> c.valueContinuous() ? "OK" : "GAP")
                            .orElse("-"),
                    ap.afterContinuity()
                            .map(c -> c.tangentContinuous() ? "OK" : "KINK")
                            .orElse("-")));
        }
        if (!plan.issues().isEmpty()) {
            sb.append("\nPreflight Issues:\n");
            for (final AnimationTimelineEditIssue issue : plan.issues()) {
                sb.append("  [")
                        .append(issue.code().name())
                        .append("] ")
                        .append(issue.message())
                        .append('\n');
            }
        }
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void renderResult(final AnimationCyclicPhaseOffsetResult result) {
        final StringBuilder sb = new StringBuilder();
        sb.append(String.format(
                Locale.ROOT,
                "Applied in 1 Undo step  |  Loop [%d..%d]  |  Attributes: %d  |  Moved: %d  |  Boundary: +%d%n",
                result.loopStartFrame(),
                result.loopEndFrame(),
                result.affectedAttributes(),
                result.movedKeyframes(),
                result.boundaryKeyframesInserted()));
        sb.append("--------------------------------------------------------------------\n");
        for (final AnimationCyclicPhaseOffsetResult.AttributeSummary s : result.attributeSummaries()) {
            sb.append(String.format(
                    Locale.ROOT,
                    "• %s  offset=%+df  moved=%d  boundary=+%d  C0=%s  C1=%s%n",
                    s.attributeGuid(),
                    s.appliedOffsetFrames(),
                    s.movedKeyframes(),
                    s.boundaryKeyframesInserted(),
                    s.afterContinuity()
                            .map(c -> c.valueContinuous() ? "OK" : "GAP")
                            .orElse("-"),
                    s.afterContinuity()
                            .map(c -> c.tangentContinuous() ? "OK" : "KINK")
                            .orElse("-")));
        }
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void renderIssues(final List<AnimationTimelineEditIssue> issues) {
        final StringBuilder sb = new StringBuilder("Preflight rejected (zero changes written):\n");
        for (final AnimationTimelineEditIssue issue : issues) {
            sb.append("  [")
                    .append(issue.code().name())
                    .append("] ")
                    .append(issue.message())
                    .append('\n');
        }
        previewArea.setText(sb.toString());
        previewArea.setCaretPosition(0);
    }

    private void renderRuntimeError(final RuntimeException ex) {
        final String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : ex.getClass().getSimpleName();
        previewArea.setText("Operation failed: " + detail + '\n');
        previewArea.setCaretPosition(0);
    }

    private record AttributeItem(
            String trackName, String attributeGuid, String attributeName, int keyframeCount, boolean editable) {
        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT,
                    "%s / %s  (%d keys%s)",
                    trackName,
                    attributeName,
                    keyframeCount,
                    editable ? "" : ", locked");
        }
    }
}
