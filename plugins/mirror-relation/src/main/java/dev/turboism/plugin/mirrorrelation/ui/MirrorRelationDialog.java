package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationParameterSuggestion;
import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;

/**
 * Modal Swing configuration dialog supporting Entry 1 (Duplicate Mirrored &amp; Link), Entry 2
 * (Link Two Existing Objects with live point-line topology check), and Edit Existing Relation.
 */
public final class MirrorRelationDialog extends JDialog {

    private static final int DIALOG_WIDTH = 760;
    private static final int DIALOG_HEIGHT = 640;
    private static final int TABLE_ROW_HEIGHT = 24;
    private static final int PARAM_SCROLL_HEIGHT = 190;
    private static final int OUTER_PADDING = 12;
    private static final int GRID_GAP = 6;
    private static final double SPINNER_MIN_COORD = -100000.0;
    private static final double SPINNER_MAX_COORD = 100000.0;
    private static final double SPINNER_MIN_ANGLE = -360.0;
    private static final double SPINNER_MAX_ANGLE = 360.0;
    private static final double DEFAULT_VERTICAL_ANGLE = 90.0;

    /** Workflow mode that determines dialog fields, validation, and confirmation behavior. */
    public enum Mode {
        /** Duplicate the source object across the mirror axis and link the pair. */
        DUPLICATE_AND_LINK,
        /** Link two existing objects in the model as a mirror relation. */
        LINK_EXISTING,
        /** Edit settings of an existing mirror relation. */
        EDIT_EXISTING
    }

    /**
     * Selectable parent Part entry for placing the relation or duplicated object.
     *
     * @param partId optional target Part identifier, or empty for the model root
     * @param displayLabel localized label shown in the combo box
     */
    public record PartOption(Optional<PartId> partId, String displayLabel) {
        @Override
        public String toString() {
            return displayLabel;
        }
    }

    /**
     * Confirmed configuration returned when the user accepts the dialog.
     *
     * @param displayName user-facing relation name
     * @param mirroredObjectName name for the newly duplicated object, when applicable
     * @param parentPartId optional parent Part identifier for the relation node
     * @param axis configured mirror axis specification
     * @param parameterRules per-parameter mirror mapping rules
     * @param defaultParamPolicy fallback policy for unmapped parameters
     * @param channels channels enabled for mirror synchronization
     * @param enabled whether the relation is enabled
     * @param initialSyncDirection optional one-shot sync direction to run after linking
     * @param verifiedVertexMap verified vertex mapping from left to right endpoint
     */
    public record Result(
            String displayName,
            String mirroredObjectName,
            Optional<PartId> parentPartId,
            MirrorAxisSpec axis,
            List<MirrorParameterRule> parameterRules,
            MirrorDefaultParamPolicy defaultParamPolicy,
            MirrorSyncChannels channels,
            boolean enabled,
            Optional<MirrorDirection> initialSyncDirection,
            List<Integer> verifiedVertexMap) {}

    private final transient Mode mode;
    private final transient PluginLocalization i18n;
    private final transient Function<MirrorAxisSpec, TopologyCheckResult> topologyChecker;
    private final transient List<MirrorBoundParameterInfo> allModelParams;

    private final transient JTextField displayNameField = new JTextField();
    private final transient JTextField mirroredNameField = new JTextField();
    private final transient JComboBox<AxisChoice> axisCombo = new JComboBox<>();
    private final transient JSpinner pivotXSpinner =
            new JSpinner(new SpinnerNumberModel(0.0, SPINNER_MIN_COORD, SPINNER_MAX_COORD, 1.0));
    private final transient JSpinner pivotYSpinner =
            new JSpinner(new SpinnerNumberModel(0.0, SPINNER_MIN_COORD, SPINNER_MAX_COORD, 1.0));
    private final transient JSpinner angleSpinner =
            new JSpinner(new SpinnerNumberModel(DEFAULT_VERTICAL_ANGLE, SPINNER_MIN_ANGLE, SPINNER_MAX_ANGLE, 1.0));
    private final transient JPanel customAxisPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, GRID_GAP, 0));
    private final transient JButton recheckButton;
    private final transient ParameterTableModel paramTableModel;
    private final transient JTable paramTable;
    private final transient JComboBox<PolicyChoice> policyCombo = new JComboBox<>();
    private final transient JComboBox<PartOption> partCombo = new JComboBox<>();
    private final transient JComboBox<InitialSyncChoice> initialSyncCombo = new JComboBox<>();
    private final transient JCheckBox mirrorPositionBox;
    private final transient JCheckBox geomBox;
    private final transient JCheckBox opacityBox;
    private final transient JCheckBox drawOrderBox;
    private final transient JCheckBox blendShapeBox;
    private final transient JCheckBox enabledBox;
    private final transient JButton confirmButton;

    private transient TopologyCheckResult latestTopology;
    private transient Result acceptedResult;

    /**
     * Creates a modal dialog for creating or editing a mirror relation.
     *
     * @param mode workflow mode for the dialog
     * @param i18n plugin localization bundle
     * @param kind kind of mirrored object
     * @param leftTarget left endpoint target
     * @param rightTarget right endpoint target, or {@code null} when duplicating
     * @param boundParamsA parameters bound to the left endpoint
     * @param allModelParams all parameters defined in the model
     * @param partOptions selectable parent Part options
     * @param defaultParentPartId default parent Part selection
     * @param defaultAxis initial mirror axis specification
     * @param existing existing relation definition when editing, or {@code null}
     * @param topologyChecker optional topology validator invoked when checking compatibility
     */
    public MirrorRelationDialog(
            final Mode mode,
            final PluginLocalization i18n,
            final MirrorObjectKind kind,
            final MirrorRelationTarget leftTarget,
            final MirrorRelationTarget rightTarget,
            final List<MirrorBoundParameterInfo> boundParamsA,
            final List<MirrorBoundParameterInfo> allModelParams,
            final List<PartOption> partOptions,
            final Optional<PartId> defaultParentPartId,
            final MirrorAxisSpec defaultAxis,
            final MirrorRelationDefinition existing,
            final Function<MirrorAxisSpec, TopologyCheckResult> topologyChecker) {
        super(
                TurboismWindowFactory.editorOwner(),
                dialogTitle(mode, i18n, kind, leftTarget, rightTarget),
                ModalityType.APPLICATION_MODAL);
        TurboismWindowFactory.style(this);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.topologyChecker = topologyChecker;
        this.allModelParams = List.copyOf(allModelParams);

        this.recheckButton = new JButton(i18n.text("button.recheck"));
        this.mirrorPositionBox = new JCheckBox(i18n.text("axis.mirrorPosition"), true);
        this.geomBox = new JCheckBox(i18n.text("channel.geometry"), true);
        this.opacityBox = new JCheckBox(i18n.text("channel.opacity"), true);
        this.drawOrderBox = new JCheckBox(i18n.text("channel.drawOrder"), kind == MirrorObjectKind.ART_MESH);
        this.blendShapeBox = new JCheckBox(i18n.text("channel.blendShapes"), true);
        this.enabledBox = new JCheckBox(i18n.text("dialog.enabled"), true);
        this.confirmButton = new JButton(i18n.text("button.confirm"));

        populateChoices(partOptions, defaultParentPartId, defaultAxis, existing, leftTarget, rightTarget);
        final List<ParamRow> rows = buildInitialParamRows(boundParamsA, existing);
        this.paramTableModel = new ParameterTableModel(rows, i18n);
        this.paramTable = new JTable(paramTableModel);
        configureParamTable();

        buildLayout(kind);
        wireListeners();
        updateCustomAxisVisibility();
        runTopologyCheck();

        setPreferredSize(new Dimension(DIALOG_WIDTH, DIALOG_HEIGHT));
        pack();
        setLocationRelativeTo(getOwner());
    }

    /**
     * Displays the modal dialog and returns the confirmed configuration.
     *
     * @return the confirmed dialog result, or empty if cancelled
     */
    public Optional<Result> showModal() {
        setVisible(true);
        return Optional.ofNullable(acceptedResult);
    }

    private static String dialogTitle(
            final Mode mode,
            final PluginLocalization i18n,
            final MirrorObjectKind kind,
            final MirrorRelationTarget leftTarget,
            final MirrorRelationTarget rightTarget) {
        final String base =
                switch (mode) {
                    case DUPLICATE_AND_LINK -> i18n.text("dialog.title.duplicate");
                    case LINK_EXISTING -> i18n.text("dialog.title.link");
                    case EDIT_EXISTING -> i18n.text("dialog.title.edit");
                };
        final String kindLabel =
                switch (kind) {
                    case ART_MESH -> i18n.text("inspector.kind.artMesh");
                    case WARP_DEFORMER -> i18n.text("inspector.kind.warpDeformer");
                    case ROTATION_DEFORMER -> i18n.text("inspector.kind.rotationDeformer");
                };
        final String leftName = leftTarget == null ? "" : leftTarget.displayName();
        if (rightTarget == null) {
            return base + " " + kindLabel + " \"" + leftName + "\"";
        }
        return base + " " + kindLabel + " \"" + leftName + "\" <-> \"" + rightTarget.displayName() + "\"";
    }

    private void populateChoices(
            final List<PartOption> partOptions,
            final Optional<PartId> defaultParentPartId,
            final MirrorAxisSpec defaultAxis,
            final MirrorRelationDefinition existing,
            final MirrorRelationTarget leftTarget,
            final MirrorRelationTarget rightTarget) {
        if (mode == Mode.DUPLICATE_AND_LINK) {
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.CANVAS_X_ZERO, i18n.text("axis.canvasX")));
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.CANVAS_Y_ZERO, i18n.text("axis.canvasY")));
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.CUSTOM, i18n.text("axis.custom")));
        } else {
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.OBJECT_MIDPOINT_X, i18n.text("axis.midpointX")));
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.OBJECT_MIDPOINT_Y, i18n.text("axis.midpointY")));
            axisCombo.addItem(new AxisChoice(MirrorAxisMode.CUSTOM, i18n.text("axis.custom")));
        }

        policyCombo.addItem(new PolicyChoice(
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME, i18n.text("defaultPolicy.autoPairOrSame")));
        policyCombo.addItem(
                new PolicyChoice(MirrorDefaultParamPolicy.SAME_PARAMETER, i18n.text("defaultPolicy.sameParam")));
        policyCombo.addItem(new PolicyChoice(
                MirrorDefaultParamPolicy.AUTO_CREATE_COUNTERPART, i18n.text("defaultPolicy.autoCreate")));

        initialSyncCombo.addItem(new InitialSyncChoice(Optional.empty(), i18n.text("dialog.initialSync.none")));
        initialSyncCombo.addItem(new InitialSyncChoice(
                Optional.of(MirrorDirection.LEFT_TO_RIGHT), i18n.text("dialog.initialSync.leftToRight")));
        initialSyncCombo.addItem(new InitialSyncChoice(
                Optional.of(MirrorDirection.RIGHT_TO_LEFT), i18n.text("dialog.initialSync.rightToLeft")));

        for (final PartOption option : partOptions) {
            partCombo.addItem(option);
        }

        if (existing != null) {
            displayNameField.setText(existing.displayName());
            final MirrorAxisSpec normalizedExisting =
                    switch (existing.axis().mode()) {
                        case CANVAS_X_ZERO ->
                            MirrorAxisSpec.midpointVertical()
                                    .withMirrorPosition(existing.axis().mirrorPosition());
                        case CANVAS_Y_ZERO ->
                            MirrorAxisSpec.midpointHorizontal()
                                    .withMirrorPosition(existing.axis().mirrorPosition());
                        case OBJECT_MIDPOINT_X, OBJECT_MIDPOINT_Y, CUSTOM -> existing.axis();
                    };
            selectAxis(normalizedExisting);
            selectPolicy(existing.defaultParamPolicy());
            selectPart(existing.parentPartId());
            geomBox.setSelected(existing.channels().geometry());
            opacityBox.setSelected(existing.channels().opacity());
            drawOrderBox.setSelected(existing.channels().drawOrder());
            blendShapeBox.setSelected(existing.channels().blendShapes());
            enabledBox.setSelected(existing.enabled());
        } else {
            final String suggestedMirrorName =
                    MirrorRelationParameterSuggestion.suggestMirroredObjectName(leftTarget.displayName());
            mirroredNameField.setText(suggestedMirrorName);
            final String rightLabel = rightTarget != null ? rightTarget.displayName() : suggestedMirrorName;
            displayNameField.setText(leftTarget.displayName() + " <-> " + rightLabel);
            selectAxis(
                    defaultAxis != null
                            ? defaultAxis
                            : (mode == Mode.DUPLICATE_AND_LINK
                                    ? MirrorAxisSpec.canvasVertical()
                                    : MirrorAxisSpec.midpointVertical()));
            selectPolicy(MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME);
            selectPart(defaultParentPartId == null ? Optional.empty() : defaultParentPartId);
        }
    }

    private List<ParamRow> buildInitialParamRows(
            final List<MirrorBoundParameterInfo> boundParamsA, final MirrorRelationDefinition existing) {
        final Map<String, MirrorParameterRule> existingById = new LinkedHashMap<>();
        if (existing != null) {
            for (final MirrorParameterRule rule : existing.parameterRules()) {
                existingById.put(rule.sourceParameterId(), rule);
            }
        }
        final MirrorAxisSpec axis = currentAxisSpec();
        final List<ParamRow> rows = new ArrayList<>();
        for (final MirrorBoundParameterInfo bound : boundParamsA) {
            final MirrorParameterRule rule = existingById.getOrDefault(
                    bound.parameterId(),
                    MirrorRelationParameterSuggestion.suggestInitialRule(
                            bound, allModelParams, axis, mode == Mode.DUPLICATE_AND_LINK));
            rows.add(ParamRow.from(bound, rule));
        }
        return rows;
    }

    private void configureParamTable() {
        paramTable.setRowHeight(TABLE_ROW_HEIGHT);
        paramTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        final JComboBox<ModeChoice> modeEditor = new JComboBox<>();
        modeEditor.addItem(new ModeChoice(MirrorParameterMode.SAME_PARAMETER, i18n.text("param.mode.same")));
        modeEditor.addItem(new ModeChoice(MirrorParameterMode.EXISTING_COUNTERPART, i18n.text("param.mode.existing")));
        modeEditor.addItem(new ModeChoice(MirrorParameterMode.CREATE_COUNTERPART, i18n.text("param.mode.create")));
        modeEditor.addItem(new ModeChoice(MirrorParameterMode.UNMAPPED, i18n.text("param.mode.unmapped")));
        paramTable.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(modeEditor));

        final JComboBox<String> targetEditor = new JComboBox<>();
        targetEditor.setEditable(true);
        for (final MirrorBoundParameterInfo p : allModelParams) {
            targetEditor.addItem(p.parameterId());
        }
        paramTable.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(targetEditor));
    }

    private void buildLayout(final MirrorObjectKind kind) {
        final JPanel root = new JPanel(new BorderLayout(GRID_GAP, GRID_GAP));
        root.setBorder(BorderFactory.createEmptyBorder(OUTER_PADDING, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING));

        final JPanel form = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;

        if (mode == Mode.DUPLICATE_AND_LINK) {
            gbc.gridx = 0;
            gbc.gridy = row;
            gbc.weightx = 0.0;
            form.add(new JLabel(i18n.text("dialog.mirroredName")), gbc);
            gbc.gridx = 1;
            gbc.weightx = 1.0;
            form.add(mirroredNameField, gbc);
            row++;
        }

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        form.add(new JLabel(i18n.text("dialog.displayName")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(displayNameField, gbc);
        row++;

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        form.add(new JLabel(i18n.text("axis.label")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(axisCombo, gbc);
        row++;

        customAxisPanel.add(new JLabel(i18n.text("axis.customPivotX")));
        customAxisPanel.add(pivotXSpinner);
        customAxisPanel.add(new JLabel(i18n.text("axis.customPivotY")));
        customAxisPanel.add(pivotYSpinner);
        customAxisPanel.add(new JLabel(i18n.text("axis.customAngle")));
        customAxisPanel.add(angleSpinner);
        gbc.gridx = 1;
        gbc.gridy = row;
        gbc.weightx = 1.0;
        form.add(customAxisPanel, gbc);
        row++;

        gbc.gridx = 1;
        gbc.gridy = row;
        gbc.weightx = 1.0;
        form.add(mirrorPositionBox, gbc);
        row++;

        // Parameter mapping table.
        final JPanel paramPanel = new JPanel(new BorderLayout());
        paramPanel.setBorder(BorderFactory.createTitledBorder(i18n.text("param.sectionTitle")));
        final JScrollPane scrollPane = new JScrollPane(paramTable);
        scrollPane.setPreferredSize(new Dimension(DIALOG_WIDTH - 48, PARAM_SCROLL_HEIGHT));
        paramPanel.add(scrollPane, BorderLayout.CENTER);
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        form.add(paramPanel, gbc);
        gbc.gridwidth = 1;
        gbc.weighty = 0.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        row++;

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        form.add(new JLabel(i18n.text("defaultPolicy.label")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(policyCombo, gbc);
        row++;

        final JPanel channelsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, GRID_GAP, 0));
        channelsPanel.add(geomBox);
        channelsPanel.add(opacityBox);
        if (kind == MirrorObjectKind.ART_MESH) {
            channelsPanel.add(drawOrderBox);
        }
        channelsPanel.add(blendShapeBox);
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        form.add(new JLabel(i18n.text("channel.label")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(channelsPanel, gbc);
        row++;

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        form.add(new JLabel(i18n.text("dialog.targetPart")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(partCombo, gbc);
        row++;

        if (mode == Mode.LINK_EXISTING) {
            gbc.gridx = 0;
            gbc.gridy = row;
            gbc.weightx = 0.0;
            form.add(new JLabel(i18n.text("dialog.initialSync")), gbc);
            gbc.gridx = 1;
            gbc.weightx = 1.0;
            form.add(initialSyncCombo, gbc);
            row++;
        }

        root.add(form, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, GRID_GAP, 0));
        final JButton cancelButton = new JButton(i18n.text("button.cancel"));
        cancelButton.addActionListener(e -> dispose());
        footer.add(confirmButton);
        footer.add(cancelButton);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
        getRootPane().setDefaultButton(confirmButton);
        getRootPane()
                .registerKeyboardAction(
                        e -> dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    private void wireListeners() {
        axisCombo.addActionListener(e -> {
            updateCustomAxisVisibility();
            runTopologyCheck();
        });
        mirrorPositionBox.addActionListener(e -> runTopologyCheck());
        recheckButton.addActionListener(e -> runTopologyCheck());
        confirmButton.addActionListener(e -> onConfirm());
    }

    private void updateCustomAxisVisibility() {
        final AxisChoice selected = (AxisChoice) axisCombo.getSelectedItem();
        customAxisPanel.setVisible(selected != null && selected.mode() == MirrorAxisMode.CUSTOM);
        revalidate();
    }

    private void runTopologyCheck() {
        if (topologyChecker == null) {
            confirmButton.setEnabled(true);
            return;
        }
        latestTopology = topologyChecker.apply(currentAxisSpec());
        confirmButton.setEnabled(true);
    }

    private void onConfirm() {
        if (paramTable.isEditing() && paramTable.getCellEditor() != null) {
            paramTable.getCellEditor().stopCellEditing();
        }
        if (topologyChecker != null) {
            latestTopology = topologyChecker.apply(currentAxisSpec());
            if (latestTopology == null || !latestTopology.compatible()) {
                final String summary = latestTopology == null
                        ? i18n.format("topology.failed", "")
                        : i18n.format("topology.failed", latestTopology.summary());
                final String details = latestTopology == null ? "" : latestTopology.details();
                final String message = (details == null || details.isBlank()) ? summary : summary + "\n\n" + details;
                javax.swing.JOptionPane.showMessageDialog(
                        this, message, i18n.text("topology.title"), javax.swing.JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        final String displayName = displayNameField.getText().trim();
        final String mirroredName = mirroredNameField.getText().trim();
        final PartOption partOption = (PartOption) partCombo.getSelectedItem();
        final PolicyChoice policyChoice = (PolicyChoice) policyCombo.getSelectedItem();
        final InitialSyncChoice syncChoice = (InitialSyncChoice) initialSyncCombo.getSelectedItem();

        final List<MirrorParameterRule> rules = paramTableModel.toRules();
        final MirrorSyncChannels channels = new MirrorSyncChannels(
                geomBox.isSelected(), opacityBox.isSelected(), drawOrderBox.isSelected(), blendShapeBox.isSelected());
        acceptedResult = new Result(
                displayName.isEmpty() ? "Mirror Relation" : displayName,
                mirroredName.isEmpty() ? displayName : mirroredName,
                partOption == null ? Optional.empty() : partOption.partId(),
                currentAxisSpec(),
                rules,
                policyChoice == null ? MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME : policyChoice.policy(),
                channels,
                enabledBox.isSelected(),
                mode == Mode.LINK_EXISTING && syncChoice != null ? syncChoice.direction() : Optional.empty(),
                latestTopology == null ? List.of() : latestTopology.vertexMapAtoB());
        dispose();
    }

    private MirrorAxisSpec currentAxisSpec() {
        final AxisChoice selected = (AxisChoice) axisCombo.getSelectedItem();
        final MirrorAxisMode axisMode = selected == null ? MirrorAxisMode.CANVAS_X_ZERO : selected.mode();
        final MirrorAxisSpec base =
                switch (axisMode) {
                    case CANVAS_X_ZERO -> MirrorAxisSpec.canvasVertical();
                    case CANVAS_Y_ZERO -> MirrorAxisSpec.canvasHorizontal();
                    case OBJECT_MIDPOINT_X -> MirrorAxisSpec.midpointVertical();
                    case OBJECT_MIDPOINT_Y -> MirrorAxisSpec.midpointHorizontal();
                    case CUSTOM ->
                        MirrorAxisSpec.custom(
                                ((Number) pivotXSpinner.getValue()).floatValue(),
                                ((Number) pivotYSpinner.getValue()).floatValue(),
                                Math.toRadians(((Number) angleSpinner.getValue()).doubleValue()));
                };
        return base.withMirrorPosition(mirrorPositionBox.isSelected());
    }

    private void selectAxis(final MirrorAxisSpec axis) {
        for (int i = 0; i < axisCombo.getItemCount(); i++) {
            if (axisCombo.getItemAt(i).mode() == axis.mode()) {
                axisCombo.setSelectedIndex(i);
                break;
            }
        }
        pivotXSpinner.setValue((double) axis.pivotX());
        pivotYSpinner.setValue((double) axis.pivotY());
        angleSpinner.setValue(Math.toDegrees(axis.angleRadians()));
        mirrorPositionBox.setSelected(axis.mirrorPosition());
    }

    private void selectPolicy(final MirrorDefaultParamPolicy policy) {
        for (int i = 0; i < policyCombo.getItemCount(); i++) {
            if (policyCombo.getItemAt(i).policy() == policy) {
                policyCombo.setSelectedIndex(i);
                break;
            }
        }
    }

    private void selectPart(final Optional<PartId> partId) {
        for (int i = 0; i < partCombo.getItemCount(); i++) {
            if (partCombo.getItemAt(i).partId().equals(partId)) {
                partCombo.setSelectedIndex(i);
                break;
            }
        }
    }

    private record AxisChoice(MirrorAxisMode mode, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record PolicyChoice(MirrorDefaultParamPolicy policy, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record ModeChoice(MirrorParameterMode mode, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record InitialSyncChoice(Optional<MirrorDirection> direction, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class ParamRow {
        final MirrorBoundParameterInfo bound;
        MirrorParameterMode mode;
        String targetId;
        String newName;
        boolean invert;

        ParamRow(
                final MirrorBoundParameterInfo bound,
                final MirrorParameterMode mode,
                final String targetId,
                final String newName,
                final boolean invert) {
            this.bound = bound;
            this.mode = mode;
            this.targetId = targetId;
            this.newName = newName;
            this.invert = invert;
        }

        static ParamRow from(final MirrorBoundParameterInfo bound, final MirrorParameterRule rule) {
            return new ParamRow(
                    bound, rule.mode(), rule.targetParameterId(), rule.newParameterName(), rule.invertValues());
        }
    }

    private static final class ParameterTableModel extends AbstractTableModel {
        private static final int COLUMN_COUNT = 5;
        private final List<ParamRow> rows;
        private final PluginLocalization i18n;
        private final String[] headers;

        ParameterTableModel(final List<ParamRow> rows, final PluginLocalization i18n) {
            this.rows = rows;
            this.i18n = i18n;
            this.headers = new String[] {
                i18n.text("param.col.source"),
                i18n.text("param.col.mode"),
                i18n.text("param.col.target"),
                i18n.text("param.col.newName"),
                i18n.text("param.col.invert")
            };
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMN_COUNT;
        }

        @Override
        public String getColumnName(final int column) {
            return headers[column];
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == 4 ? Boolean.class : Object.class;
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            if (columnIndex == 0) {
                return false;
            }
            final ParamRow row = rows.get(rowIndex);
            if (columnIndex == 2) {
                return row.mode == MirrorParameterMode.EXISTING_COUNTERPART
                        || row.mode == MirrorParameterMode.CREATE_COUNTERPART;
            }
            if (columnIndex == 3) {
                return row.mode == MirrorParameterMode.CREATE_COUNTERPART;
            }
            if (columnIndex == 4) {
                return row.mode != MirrorParameterMode.UNMAPPED;
            }
            return true;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final ParamRow row = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> row.bound.name() + " (" + row.bound.parameterId() + ")";
                case 1 -> new ModeChoice(row.mode, modeLabel(row.mode));
                case 2 -> row.mode == MirrorParameterMode.SAME_PARAMETER ? row.bound.parameterId() : row.targetId;
                case 3 -> row.mode == MirrorParameterMode.CREATE_COUNTERPART ? row.newName : "";
                case 4 -> row.invert;
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object value, final int rowIndex, final int columnIndex) {
            final ParamRow row = rows.get(rowIndex);
            switch (columnIndex) {
                case 1 -> {
                    if (value instanceof ModeChoice choice) {
                        row.mode = choice.mode();
                        if (row.mode == MirrorParameterMode.SAME_PARAMETER) {
                            row.targetId = row.bound.parameterId();
                        } else if ((row.mode == MirrorParameterMode.EXISTING_COUNTERPART
                                        || row.mode == MirrorParameterMode.CREATE_COUNTERPART)
                                && (row.targetId == null
                                        || row.targetId.isBlank()
                                        || row.targetId.equals(row.bound.parameterId()))) {
                            row.targetId = MirrorRelationParameterSuggestion.suggestCounterpart(row.bound.parameterId())
                                    .orElse(row.bound.parameterId() + "_Mirror");
                            if (row.newName == null || row.newName.isBlank()) {
                                row.newName = MirrorRelationParameterSuggestion.suggestCounterpart(row.bound.name())
                                        .orElse(row.targetId);
                            }
                        }
                        fireTableRowsUpdated(rowIndex, rowIndex);
                    }
                }
                case 2 -> {
                    if (value != null) {
                        row.targetId = value.toString().trim();
                    }
                }
                case 3 -> {
                    if (value != null) {
                        row.newName = value.toString().trim();
                    }
                }
                case 4 -> {
                    if (value instanceof Boolean b) {
                        row.invert = b;
                    }
                }
                default -> {}
            }
        }

        List<MirrorParameterRule> toRules() {
            final List<MirrorParameterRule> out = new ArrayList<>(rows.size());
            for (final ParamRow row : rows) {
                final String target = row.mode == MirrorParameterMode.SAME_PARAMETER
                        ? row.bound.parameterId()
                        : (row.targetId == null || row.targetId.isBlank()
                                ? row.bound.parameterId() + "_Mirror"
                                : row.targetId);
                out.add(new MirrorParameterRule(
                        row.bound.parameterId(),
                        target,
                        row.mode,
                        row.invert,
                        row.newName == null ? "" : row.newName,
                        row.bound.minValue(),
                        row.bound.defaultValue(),
                        row.bound.maxValue(),
                        row.bound.blendShape()));
            }
            return List.copyOf(out);
        }

        private String modeLabel(final MirrorParameterMode mode) {
            return switch (mode) {
                case SAME_PARAMETER -> i18n.text("param.mode.same");
                case EXISTING_COUNTERPART -> i18n.text("param.mode.existing");
                case CREATE_COUNTERPART -> i18n.text("param.mode.create");
                case UNMAPPED -> i18n.text("param.mode.unmapped");
            };
        }
    }
}
