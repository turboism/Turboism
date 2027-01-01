package dev.turboism.plugin.skinningweighttools.ui;

import dev.turboism.plugin.skinningweighttools.domain.SkinningCanvasOverlayCoordinator;
import dev.turboism.plugin.skinningweighttools.domain.SkinningErrorFormatter;
import dev.turboism.plugin.skinningweighttools.domain.SkinningInputParser;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.GlueItem;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.plugin.PluginLogger;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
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
 * Tab 0 of the Skinning Weight Workbench: cross-mesh Glue skinning weight transfer with
 * side-effect-free dry-run preview, unmatched-vertex canvas overlay highlighting, and single-Undo
 * commit.
 */
public final class WeightTransferPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Supplier<Optional<SkinningWeightTransferService>> serviceResolver;
    private final transient BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver;
    private final transient SkinningCanvasOverlayCoordinator overlayCoordinator;
    private final transient PluginLogger logger;
    private final transient Runnable onModelMutated;
    private final transient Consumer<Runnable> mutationScope;

    private final transient SearchableArtMeshSelector sourceSelector;
    private final transient SearchableArtMeshSelector targetSelector;
    private final transient JComboBox<TransferMode> modeCombo = new JComboBox<>(TransferMode.values());
    private final transient JComboBox<GeometrySpace> spaceCombo = new JComboBox<>(GeometrySpace.values());
    private final transient JTextField toleranceField = new JTextField("0.05", 8);
    private final transient JCheckBox mirrorAxisCheck = new JCheckBox();
    private final transient JTextField mirrorAxisField = new JTextField("0.0", 8);
    private final transient JCheckBox createMissingGluesCheck = new JCheckBox("", true);
    private final transient JTextField vertexIndicesField = new JTextField();
    private final transient JTextArea glueMappingArea = new JTextArea(3, 24);
    private final transient DefaultListModel<GlueItem> targetGlueListModel = new DefaultListModel<>();
    private final transient JList<GlueItem> targetGlueList = new JList<>(targetGlueListModel);

    private final transient JCheckBox postCleanupCheck = new JCheckBox();
    private final transient JTextField postMaxInfluencesField = new JTextField("4", 6);
    private final transient JTextField postCutoffField = new JTextField("0.01", 6);
    private final transient JComboBox<EmptyVertexPolicy> postPolicyCombo = new JComboBox<>(EmptyVertexPolicy.values());
    private final transient JTextField postRestrictGluesField = new JTextField();

    private final transient JTextArea previewSummaryArea = new JTextArea(8, 36);
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton previewButton;
    private final transient JButton clearPreviewButton;
    private final transient JButton applyButton;

    private transient SkinningModelSnapshot snapshot;
    private transient WeightTransferPreview lastPreview;
    private transient boolean modelAvailable = true;

    /**
     * Creates the Weight Transfer panel.
     *
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param overlayCoordinator canvas overlay coordinator for unmatched vertex markers
     * @param logger optional plugin logger
     * @param onModelMutated callback invoked after a successful apply commit
     */
    public WeightTransferPanel(
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onModelMutated) {
        this(initialSnapshot, text, selectionReader, serviceResolver, null, overlayCoordinator, logger, onModelMutated);
    }

    /**
     * Creates the Weight Transfer panel with an on-demand single-target vertex position resolver.
     *
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param targetPositionResolver optional lazy resolver for single-target unmatched vertex positions
     * @param overlayCoordinator canvas overlay coordinator for unmatched vertex markers
     * @param logger optional plugin logger
     * @param onModelMutated callback invoked after a successful apply commit
     */
    public WeightTransferPanel(
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onModelMutated) {
        this(
                initialSnapshot,
                text,
                selectionReader,
                serviceResolver,
                targetPositionResolver,
                overlayCoordinator,
                logger,
                onModelMutated,
                null);
    }

    /**
     * Creates the Weight Transfer panel with an on-demand single-target vertex position resolver
     * and an optional self-mutation scope wrapper.
     *
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param targetPositionResolver optional lazy resolver for single-target unmatched vertex positions
     * @param overlayCoordinator canvas overlay coordinator for unmatched vertex markers
     * @param logger optional plugin logger
     * @param onModelMutated callback invoked after a successful apply commit
     * @param mutationScope optional scope wrapper around non-dry-run model mutations
     */
    public WeightTransferPanel(
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onModelMutated,
            final Consumer<Runnable> mutationScope) {
        super(new BorderLayout(8, 8));
        this.snapshot = Objects.requireNonNull(initialSnapshot, "initialSnapshot");
        this.text = Objects.requireNonNull(text, "text");
        this.serviceResolver = Objects.requireNonNull(serviceResolver, "serviceResolver");
        this.targetPositionResolver = targetPositionResolver;
        this.overlayCoordinator = Objects.requireNonNull(overlayCoordinator, "overlayCoordinator");
        this.logger = logger;
        this.onModelMutated = onModelMutated;
        this.mutationScope = mutationScope;

        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        this.sourceSelector = new SearchableArtMeshSelector(text, selectionReader);
        this.targetSelector = new SearchableArtMeshSelector(text, selectionReader);
        this.sourceSelector.setOnEmptySelectionNotice(() -> setStatusWarning(text.apply("status.selectionEmpty")));
        this.targetSelector.setOnEmptySelectionNotice(() -> setStatusWarning(text.apply("status.selectionEmpty")));
        this.targetSelector.addSelectionListener(this::refreshTargetGlueList);

        this.previewButton = new JButton(text.apply("transfer.button.preview"));
        this.clearPreviewButton = new JButton(text.apply("transfer.button.clearPreview"));
        this.applyButton = new JButton(text.apply("transfer.button.apply"));

        configureControls();
        buildLayout();
        bindSnapshot(initialSnapshot, true);
    }

    /**
     * Rebinds the panel to a fresh {@link SkinningModelSnapshot}.
     *
     * @param newSnapshot latest model snapshot
     * @param resetDefaults whether to initialize default source/target selections
     */
    public void bindSnapshot(final SkinningModelSnapshot newSnapshot, final boolean resetDefaults) {
        bindSnapshot(newSnapshot, resetDefaults, false);
    }

    /**
     * Rebinds the panel to a fresh {@link SkinningModelSnapshot}, optionally preserving the
     * current result summary and status bar text when refreshing after an in-panel commit on the
     * same model.
     *
     * @param newSnapshot latest model snapshot
     * @param resetDefaults whether to initialize default source/target selections
     * @param preserveFeedback {@code true} to preserve summary and status text when {@code resetDefaults} is {@code false}
     */
    public void bindSnapshot(
            final SkinningModelSnapshot newSnapshot, final boolean resetDefaults, final boolean preserveFeedback) {
        this.snapshot = Objects.requireNonNull(newSnapshot, "newSnapshot");
        this.modelAvailable = true;
        this.lastPreview = null;
        sourceSelector.setArtMeshes(newSnapshot.artMeshes());
        targetSelector.setArtMeshes(newSnapshot.artMeshes());
        if (resetDefaults && newSnapshot.artMeshes().size() >= 2) {
            sourceSelector.selectArtMeshId(newSnapshot.artMeshes().get(0).id());
            targetSelector.selectArtMeshId(newSnapshot.artMeshes().get(1).id());
        }
        refreshTargetGlueList();
        updateActionStates();
        if (!preserveFeedback || resetDefaults) {
            previewSummaryArea.setText(text.apply("transfer.preview.empty"));
            setStatusInfo(text.apply("transfer.status.ready"));
        }
    }

    /**
     * Enables or disables write/preview actions when no active model is available.
     *
     * @param available {@code true} when an active model is bound
     */
    public void setModelAvailable(final boolean available) {
        this.modelAvailable = available;
        sourceSelector.setEnabled(available);
        targetSelector.setEnabled(available);
        updateActionStates();
    }

    /**
     * Executes a read-only weight transfer preview and updates both text diagnostics and canvas
     * overlay highlights.
     *
     * @return preview result, or {@code null} if validation or service invocation failed
     */
    public WeightTransferPreview runPreviewNow() {
        if (!modelAvailable) {
            return null;
        }
        final Optional<SkinningWeightTransferService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(text.apply("error.noActiveModel"));
            return null;
        }
        try {
            final WeightTransferRequest request = buildRequest();
            final WeightTransferPreview preview = serviceOpt.get().previewWeightTransfer(request);
            this.lastPreview = preview;
            final SkinningCanvasOverlayCoordinator.PublishStatus overlayStatus =
                    overlayCoordinator.publishUnmatchedPreview(preview, snapshot, targetPositionResolver, logger);
            previewSummaryArea.setText(formatPreview(preview, overlayStatus));
            previewSummaryArea.setCaretPosition(0);
            setStatusInfo(MessageFormat.format(
                    text.apply("transfer.status.previewDone"),
                    preview.matchedVertices(),
                    preview.unmatchedVertices(),
                    preview.plannedNewGlueCount()));
            return preview;
        } catch (final RuntimeException ex) {
            this.lastPreview = null;
            overlayCoordinator.clearPreview();
            final String msg = SkinningErrorFormatter.format(ex, text);
            previewSummaryArea.setText(msg);
            setStatusError(msg);
            return null;
        }
    }

    /**
     * Clears the displayed preview summary and removes any published canvas overlay markers.
     */
    public void clearPreviewNow() {
        this.lastPreview = null;
        overlayCoordinator.clearPreview();
        previewSummaryArea.setText(text.apply("transfer.preview.empty"));
        setStatusInfo(text.apply("transfer.status.previewCleared"));
    }

    /**
     * Executes {@link SkinningWeightTransferService#applyWeightTransfer} in a single native Undo
     * group.
     *
     * @return apply result, or {@code null} if validation or execution failed
     */
    public WeightTransferApplyResult applyTransferNow() {
        if (!modelAvailable) {
            return null;
        }
        final Optional<SkinningWeightTransferService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(text.apply("error.noActiveModel"));
            return null;
        }
        try {
            final WeightTransferRequest request = buildRequest();
            final WeightTransferApplyResult[] resultHolder = new WeightTransferApplyResult[1];
            runInMutationScope(() -> resultHolder[0] = serviceOpt.get().applyWeightTransfer(request));
            final WeightTransferApplyResult result = resultHolder[0];
            this.lastPreview = null;
            overlayCoordinator.clearPreview();
            previewSummaryArea.setText(formatApplyResult(result));
            previewSummaryArea.setCaretPosition(0);
            setStatusInfo(MessageFormat.format(
                    text.apply("transfer.status.applyDone"),
                    result.affectedGlueIds().size(),
                    result.createdGlueIds().size(),
                    result.changedWeightCount()));
            if (onModelMutated != null) {
                onModelMutated.run();
            }
            return result;
        } catch (final RuntimeException ex) {
            final String msg = SkinningErrorFormatter.format(ex, text);
            previewSummaryArea.setText(msg);
            setStatusError(msg);
            return null;
        }
    }

    /**
     * Returns the source ArtMesh selector (for UI tests).
     *
     * @return the source ArtMesh selector component
     */
    public SearchableArtMeshSelector sourceSelectorForTest() {
        return sourceSelector;
    }

    /**
     * Returns the target ArtMesh selector (for UI tests).
     *
     * @return the target ArtMesh selector component
     */
    public SearchableArtMeshSelector targetSelectorForTest() {
        return targetSelector;
    }

    /**
     * Configures transfer mode, geometry space, tolerance, and optional mirror axis (for UI tests).
     *
     * @param mode weight transfer sampling mode
     * @param space geometry coordinate space
     * @param tolerance distance tolerance input text
     * @param useMirror whether X-axis mirroring is enabled
     * @param mirrorAxis mirror X-axis coordinate text, or {@code null}
     * @param createMissingGlues whether missing target Glues should be created
     */
    public void setTransferOptionsForTest(
            final TransferMode mode,
            final GeometrySpace space,
            final String tolerance,
            final boolean useMirror,
            final String mirrorAxis,
            final boolean createMissingGlues) {
        modeCombo.setSelectedItem(mode);
        spaceCombo.setSelectedItem(space);
        toleranceField.setText(tolerance);
        mirrorAxisCheck.setSelected(useMirror);
        mirrorAxisField.setText(mirrorAxis == null ? "" : mirrorAxis);
        mirrorAxisField.setEnabled(useMirror);
        createMissingGluesCheck.setSelected(createMissingGlues);
    }

    /**
     * Configures optional post-transfer cleanup controls (for UI tests).
     *
     * @param enabled whether post-transfer cleanup is enabled
     * @param maxInfluences maximum influences input text
     * @param cutoff weight cutoff threshold input text
     * @param policy empty-vertex handling policy
     * @param restrictGlues comma-separated Glue ID filter text, or {@code null}
     */
    public void setPostCleanupForTest(
            final boolean enabled,
            final String maxInfluences,
            final String cutoff,
            final EmptyVertexPolicy policy,
            final String restrictGlues) {
        postCleanupCheck.setSelected(enabled);
        postMaxInfluencesField.setText(maxInfluences);
        postCutoffField.setText(cutoff);
        postPolicyCombo.setSelectedItem(policy);
        postRestrictGluesField.setText(restrictGlues == null ? "" : restrictGlues);
        updatePostCleanupEnabled();
    }

    /**
     * Returns the preview/diagnostic text currently shown (for UI tests).
     *
     * @return current text in the preview summary area
     */
    public String previewTextForTest() {
        return previewSummaryArea.getText();
    }

    /**
     * Returns the current status bar text (for UI tests).
     *
     * @return current status label text
     */
    public String statusTextForTest() {
        return statusLabel.getText();
    }

    /**
     * Selects target Glue items by ID in the target Glue filter list (for UI tests).
     *
     * @param glueIds Glue IDs to select
     */
    public void selectTargetGlueIdsForTest(final List<String> glueIds) {
        final Set<String> wanted = new HashSet<>(glueIds);
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < targetGlueListModel.getSize(); i++) {
            if (wanted.contains(targetGlueListModel.getElementAt(i).id())) {
                indices.add(i);
            }
        }
        targetGlueList.clearSelection();
        if (!indices.isEmpty()) {
            targetGlueList.setSelectedIndices(
                    indices.stream().mapToInt(Integer::intValue).toArray());
        }
    }

    /**
     * Returns the currently selected target Glue IDs (for UI tests).
     *
     * @return list of selected target Glue IDs
     */
    public List<String> selectedTargetGlueIdsForTest() {
        return targetGlueList.getSelectedValuesList().stream().map(GlueItem::id).toList();
    }

    /**
     * Returns the last computed preview, if any (for UI tests).
     *
     * @return the most recent {@link WeightTransferPreview}, or {@code null} if none
     */
    public WeightTransferPreview lastPreviewForTest() {
        return lastPreview;
    }

    private WeightTransferRequest buildRequest() {
        final String sourceId = sourceSelector
                .selectedArtMeshId()
                .orElseThrow(() -> new IllegalArgumentException(text.apply("error.selectSourceArtMesh")));
        final String targetId = targetSelector
                .selectedArtMeshId()
                .orElseThrow(() -> new IllegalArgumentException(text.apply("error.selectTargetArtMesh")));
        final TransferMode mode = (TransferMode) modeCombo.getSelectedItem();
        final GeometrySpace space = (GeometrySpace) spaceCombo.getSelectedItem();
        final float tolerance = SkinningInputParser.parseNonNegativeFloat(toleranceField.getText(), "tolerance");
        final Optional<Float> mirrorAxis = mirrorAxisCheck.isSelected()
                ? SkinningInputParser.parseOptionalFiniteFloat(mirrorAxisField.getText())
                : Optional.empty();
        if (mirrorAxisCheck.isSelected() && mirrorAxis.isEmpty()) {
            throw new IllegalArgumentException(text.apply("error.mirrorAxisRequired"));
        }
        final Map<String, String> glueMapping = SkinningInputParser.parseGlueMapping(glueMappingArea.getText());
        final List<String> selectedTargetGlues = new ArrayList<>();
        for (final GlueItem glue : targetGlueList.getSelectedValuesList()) {
            selectedTargetGlues.add(glue.id());
        }
        final List<Integer> vertexIndices = SkinningInputParser.parseVertexIndices(vertexIndicesField.getText());
        final Optional<WeightCleanupOptions> postCleanup;
        if (postCleanupCheck.isSelected()) {
            final int maxInf = SkinningInputParser.parsePositiveInt(postMaxInfluencesField.getText(), "maxInfluences");
            final float cutoff = SkinningInputParser.parseCutoff(postCutoffField.getText());
            final List<String> restrictIds = SkinningInputParser.parseIdList(postRestrictGluesField.getText());
            final EmptyVertexPolicy policy = (EmptyVertexPolicy) postPolicyCombo.getSelectedItem();
            postCleanup = Optional.of(new WeightCleanupOptions(maxInf, cutoff, restrictIds, policy));
        } else {
            postCleanup = Optional.empty();
        }
        return new WeightTransferRequest(
                sourceId,
                targetId,
                mode,
                space,
                tolerance,
                mirrorAxis,
                glueMapping,
                selectedTargetGlues,
                vertexIndices,
                createMissingGluesCheck.isSelected(),
                postCleanup);
    }

    private void configureControls() {
        modeCombo.setRenderer(enumRenderer(TransferMode.class, mode -> switch (mode) {
            case INTERPOLATE -> text.apply("mode.interpolate");
            case NEAREST -> text.apply("mode.nearest");
            case TOPOLOGY -> text.apply("mode.topology");
        }));
        modeCombo.addActionListener(e -> updateToleranceState());

        spaceCombo.setRenderer(enumRenderer(GeometrySpace.class, space -> switch (space) {
            case SOURCE -> text.apply("space.source");
            case CURRENT_KEYFORM -> text.apply("space.currentKeyform");
        }));

        postPolicyCombo.setRenderer(enumRenderer(EmptyVertexPolicy.class, policy -> switch (policy) {
            case KEEP_DOMINANT -> text.apply("policy.keepDominant");
            case REJECT -> text.apply("policy.reject");
        }));

        mirrorAxisCheck.setText(text.apply("transfer.label.mirrorAxis"));
        mirrorAxisCheck.setOpaque(false);
        mirrorAxisField.setEnabled(false);
        mirrorAxisCheck.addActionListener(e -> mirrorAxisField.setEnabled(mirrorAxisCheck.isSelected()));

        createMissingGluesCheck.setText(text.apply("transfer.label.createMissingGlues"));
        createMissingGluesCheck.setOpaque(false);

        postCleanupCheck.setText(text.apply("transfer.label.postCleanup"));
        postCleanupCheck.setOpaque(false);
        postCleanupCheck.addActionListener(e -> updatePostCleanupEnabled());
        updatePostCleanupEnabled();
        updateToleranceState();

        glueMappingArea.setLineWrap(true);
        glueMappingArea.setWrapStyleWord(false);
        glueMappingArea.setToolTipText(text.apply("transfer.tooltip.glueMapping"));
        vertexIndicesField.setToolTipText(text.apply("common.tooltip.vertexIndices"));
        postRestrictGluesField.setToolTipText(text.apply("transfer.tooltip.postRestrictGlues"));

        targetGlueList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        targetGlueList.setVisibleRowCount(4);
        targetGlueList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof GlueItem item) {
                    setText(item.displayLabel());
                }
                return this;
            }
        });

        previewSummaryArea.setEditable(false);
        previewSummaryArea.setLineWrap(true);
        previewSummaryArea.setWrapStyleWord(true);
        previewSummaryArea.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        previewButton.addActionListener(e -> runPreviewNow());
        clearPreviewButton.addActionListener(e -> clearPreviewNow());
        applyButton.addActionListener(e -> applyTransferNow());
    }

    private void buildLayout() {
        final JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        addRow(form, gbc, row++, text.apply("transfer.label.sourceArtMesh"), sourceSelector);
        addRow(form, gbc, row++, text.apply("transfer.label.targetArtMesh"), targetSelector);

        final JPanel modeSpaceRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        modeSpaceRow.setOpaque(false);
        modeSpaceRow.add(modeCombo);
        modeSpaceRow.add(new JLabel(text.apply("transfer.label.geometrySpace")));
        modeSpaceRow.add(spaceCombo);
        modeSpaceRow.add(new JLabel(text.apply("transfer.label.tolerance")));
        modeSpaceRow.add(toleranceField);
        addRow(form, gbc, row++, text.apply("transfer.label.mode"), modeSpaceRow);

        final JPanel optionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        optionsRow.setOpaque(false);
        optionsRow.add(mirrorAxisCheck);
        optionsRow.add(mirrorAxisField);
        optionsRow.add(createMissingGluesCheck);
        addRow(form, gbc, row++, text.apply("transfer.label.options"), optionsRow);

        addRow(form, gbc, row++, text.apply("common.label.vertexIndices"), vertexIndicesField);

        final JScrollPane mappingScroll = new JScrollPane(glueMappingArea);
        mappingScroll.setPreferredSize(new Dimension(380, 52));
        addRow(form, gbc, row++, text.apply("transfer.label.glueMapping"), mappingScroll);

        final JScrollPane targetGlueScroll = new JScrollPane(targetGlueList);
        targetGlueScroll.setPreferredSize(new Dimension(380, 64));
        addRow(form, gbc, row++, text.apply("transfer.label.targetGlueIds"), targetGlueScroll);

        final JPanel postPanel = new JPanel(new GridBagLayout());
        postPanel.setOpaque(false);
        postPanel.setBorder(BorderFactory.createTitledBorder(text.apply("transfer.section.postCleanup")));
        final GridBagConstraints pgbc = new GridBagConstraints();
        pgbc.insets = new Insets(2, 4, 2, 4);
        pgbc.anchor = GridBagConstraints.WEST;
        pgbc.fill = GridBagConstraints.HORIZONTAL;
        pgbc.gridx = 0;
        pgbc.gridy = 0;
        pgbc.gridwidth = 6;
        postPanel.add(postCleanupCheck, pgbc);

        pgbc.gridwidth = 1;
        pgbc.gridy = 1;
        pgbc.gridx = 0;
        postPanel.add(new JLabel(text.apply("cleanup.label.maxInfluences")), pgbc);
        pgbc.gridx = 1;
        postPanel.add(postMaxInfluencesField, pgbc);
        pgbc.gridx = 2;
        postPanel.add(new JLabel(text.apply("cleanup.label.cutoff")), pgbc);
        pgbc.gridx = 3;
        postPanel.add(postCutoffField, pgbc);
        pgbc.gridx = 4;
        postPanel.add(new JLabel(text.apply("cleanup.label.emptyPolicy")), pgbc);
        pgbc.gridx = 5;
        pgbc.weightx = 1.0;
        postPanel.add(postPolicyCombo, pgbc);

        pgbc.gridy = 2;
        pgbc.gridx = 0;
        pgbc.weightx = 0.0;
        postPanel.add(new JLabel(text.apply("cleanup.label.restrictGlues")), pgbc);
        pgbc.gridx = 1;
        pgbc.gridwidth = 5;
        pgbc.weightx = 1.0;
        postPanel.add(postRestrictGluesField, pgbc);

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        form.add(postPanel, gbc);

        final JPanel previewCard = new JPanel(new BorderLayout(4, 4));
        previewCard.setOpaque(false);
        previewCard.setBorder(BorderFactory.createTitledBorder(text.apply("transfer.section.preview")));
        final JScrollPane previewScroll = new JScrollPane(previewSummaryArea);
        previewScroll.setPreferredSize(new Dimension(420, 145));
        previewCard.add(previewScroll, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(form), previewCard);
        split.setResizeWeight(0.68);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);
        footer.add(statusLabel, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(clearPreviewButton);
        buttons.add(previewButton);
        buttons.add(applyButton);
        footer.add(buttons, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
    }

    private void runInMutationScope(final Runnable action) {
        if (mutationScope != null) {
            mutationScope.accept(action);
        } else {
            action.run();
        }
    }

    private void refreshTargetGlueList() {
        final Set<String> previouslySelectedIds = new HashSet<>();
        for (final GlueItem selected : targetGlueList.getSelectedValuesList()) {
            previouslySelectedIds.add(selected.id());
        }
        final String targetId = targetSelector.selectedArtMeshId().orElse("");
        targetGlueListModel.clear();
        final List<GlueItem> candidates = targetId.isEmpty() ? snapshot.glues() : snapshot.gluesForArtMesh(targetId);
        final List<Integer> restoredIndices = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            final GlueItem item = candidates.get(i);
            targetGlueListModel.addElement(item);
            if (previouslySelectedIds.contains(item.id())) {
                restoredIndices.add(i);
            }
        }
        if (!restoredIndices.isEmpty()) {
            targetGlueList.setSelectedIndices(
                    restoredIndices.stream().mapToInt(Integer::intValue).toArray());
        }
    }

    private void updateToleranceState() {
        final TransferMode mode = (TransferMode) modeCombo.getSelectedItem();
        toleranceField.setEnabled(mode == TransferMode.NEAREST);
    }

    private void updatePostCleanupEnabled() {
        final boolean enabled = postCleanupCheck.isSelected();
        postMaxInfluencesField.setEnabled(enabled);
        postCutoffField.setEnabled(enabled);
        postPolicyCombo.setEnabled(enabled);
        postRestrictGluesField.setEnabled(enabled);
    }

    private void updateActionStates() {
        final boolean hasMeshes = modelAvailable && !snapshot.artMeshes().isEmpty();
        previewButton.setEnabled(hasMeshes);
        clearPreviewButton.setEnabled(modelAvailable);
        applyButton.setEnabled(hasMeshes);
    }

    private String formatPreview(
            final WeightTransferPreview preview, final SkinningCanvasOverlayCoordinator.PublishStatus overlayStatus) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                        text.apply("transfer.preview.header"),
                        preview.sourceArtMeshId(),
                        preview.targetArtMeshId(),
                        preview.mode(),
                        preview.geometrySpace()))
                .append('\n');
        sb.append(MessageFormat.format(
                        text.apply("transfer.preview.vertices"),
                        preview.matchedVertices(),
                        preview.unmatchedVertices()))
                .append('\n');
        sb.append(MessageFormat.format(
                        text.apply("transfer.preview.glues"),
                        preview.affectedGlueIds().size(),
                        preview.plannedNewGlueCount(),
                        preview.updatedBindingCount(),
                        preview.changedWeightCount()))
                .append('\n');
        if (!preview.affectedGlueIds().isEmpty()) {
            sb.append(MessageFormat.format(
                            text.apply("transfer.preview.affectedGlueList"),
                            String.join(", ", preview.affectedGlueIds())))
                    .append('\n');
        }
        if (!preview.unmatchedVertexIndices().isEmpty()) {
            final String sample = preview.unmatchedVertexIndices().stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining(", "));
            sb.append(MessageFormat.format(text.apply("transfer.preview.unmatchedSample"), sample))
                    .append('\n');
            if (preview.unmatchedVertexIndicesTruncated()) {
                sb.append(text.apply("transfer.preview.unmatchedTruncated")).append('\n');
            }
            if (overlayStatus == SkinningCanvasOverlayCoordinator.PublishStatus.PUBLISHED) {
                sb.append(text.apply("transfer.preview.overlayPublished"));
            } else {
                sb.append(text.apply("transfer.preview.overlayUnavailable"));
            }
        }
        return sb.toString().trim();
    }

    private String formatApplyResult(final WeightTransferApplyResult result) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                        text.apply("transfer.apply.header"),
                        result.sourceArtMeshId(),
                        result.targetArtMeshId(),
                        result.changed()))
                .append('\n');
        sb.append(MessageFormat.format(
                        text.apply("transfer.preview.vertices"), result.matchedVertices(), result.unmatchedVertices()))
                .append('\n');
        sb.append(MessageFormat.format(
                text.apply("transfer.apply.glues"),
                result.affectedGlueIds().size(),
                result.createdGlueIds().size(),
                result.updatedBindingCount(),
                result.changedWeightCount()));
        if (!result.createdGlueIds().isEmpty()) {
            sb.append('\n')
                    .append(MessageFormat.format(
                            text.apply("transfer.apply.createdGlueList"), String.join(", ", result.createdGlueIds())));
        }
        return sb.toString();
    }

    private void setStatusInfo(final String msg) {
        statusLabel.setForeground(TurboismThemeTokens.textPrimary());
        statusLabel.setText(msg);
    }

    private void setStatusWarning(final String msg) {
        statusLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        statusLabel.setText(msg);
    }

    private void setStatusError(final String msg) {
        statusLabel.setForeground(TurboismThemeTokens.errorBanner().foreground());
        statusLabel.setText(msg);
    }

    private static void addRow(
            final JPanel panel,
            final GridBagConstraints gbc,
            final int row,
            final String label,
            final Component field) {
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(field, gbc);
    }

    private static <E extends Enum<E>> DefaultListCellRenderer enumRenderer(
            final Class<E> enumType, final Function<E, String> formatter) {
        return new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (enumType.isInstance(value)) {
                    setText(formatter.apply(enumType.cast(value)));
                }
                return this;
            }
        };
    }
}
