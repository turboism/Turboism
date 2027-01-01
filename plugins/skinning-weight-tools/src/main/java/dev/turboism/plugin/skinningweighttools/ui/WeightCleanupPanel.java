package dev.turboism.plugin.skinningweighttools.ui;

import dev.turboism.plugin.skinningweighttools.domain.SkinningCleanupPreset;
import dev.turboism.plugin.skinningweighttools.domain.SkinningErrorFormatter;
import dev.turboism.plugin.skinningweighttools.domain.SkinningInputParser;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.GlueItem;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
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
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Tab 1 of the Skinning Weight Workbench: low-weight pruning, max-influence limiting, and
 * deterministic normalization with dry-run preview and quick presets.
 */
public final class WeightCleanupPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient Supplier<Optional<SkinningWeightTransferService>> serviceResolver;
    private final transient Runnable onModelMutated;
    private final transient Consumer<Runnable> mutationScope;

    private final transient SearchableArtMeshSelector artMeshSelector;
    private final transient JTextField maxInfluencesField = new JTextField("4", 8);
    private final transient JTextField cutoffField = new JTextField("0.01", 8);
    private final transient JComboBox<EmptyVertexPolicy> emptyPolicyCombo = new JComboBox<>(EmptyVertexPolicy.values());
    private final transient JTextField glueFilterField = new JTextField();
    private final transient DefaultListModel<GlueItem> glueListModel = new DefaultListModel<>();
    private final transient JList<GlueItem> glueList = new JList<>(glueListModel);
    private final transient JTextField vertexIndicesField = new JTextField();

    private final transient JTextArea resultSummaryArea = new JTextArea(8, 36);
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton dryRunButton;
    private final transient JButton applyButton;

    private transient SkinningModelSnapshot snapshot;
    private transient List<GlueItem> currentMeshGlues = List.of();
    private transient boolean modelAvailable = true;

    /**
     * Creates the Weight Cleanup panel.
     *
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param onModelMutated callback invoked after a non-dry-run cleanup commit
     */
    public WeightCleanupPanel(
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final Runnable onModelMutated) {
        this(initialSnapshot, text, selectionReader, serviceResolver, onModelMutated, null);
    }

    /**
     * Creates the Weight Cleanup panel with an optional self-mutation scope wrapper.
     *
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param onModelMutated callback invoked after a non-dry-run cleanup commit
     * @param mutationScope optional scope wrapper around non-dry-run model mutations
     */
    public WeightCleanupPanel(
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final Runnable onModelMutated,
            final Consumer<Runnable> mutationScope) {
        super(new BorderLayout(8, 8));
        this.snapshot = Objects.requireNonNull(initialSnapshot, "initialSnapshot");
        this.text = Objects.requireNonNull(text, "text");
        this.serviceResolver = Objects.requireNonNull(serviceResolver, "serviceResolver");
        this.onModelMutated = onModelMutated;
        this.mutationScope = mutationScope;

        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        this.artMeshSelector = new SearchableArtMeshSelector(text, selectionReader);
        this.artMeshSelector.setOnEmptySelectionNotice(() -> setStatusWarning(text.apply("status.selectionEmpty")));
        this.artMeshSelector.addSelectionListener(this::refreshMeshGlues);

        this.dryRunButton = new JButton(text.apply("cleanup.button.dryRun"));
        this.applyButton = new JButton(text.apply("cleanup.button.apply"));

        configureControls();
        buildLayout();
        bindSnapshot(initialSnapshot);
    }

    /**
     * Rebinds the panel to a fresh {@link SkinningModelSnapshot}.
     *
     * @param newSnapshot latest model snapshot
     */
    public void bindSnapshot(final SkinningModelSnapshot newSnapshot) {
        bindSnapshot(newSnapshot, false);
    }

    /**
     * Rebinds the panel to a fresh {@link SkinningModelSnapshot}, optionally preserving the
     * current result summary and status bar text when refreshing after an in-panel commit on the
     * same model.
     *
     * @param newSnapshot latest model snapshot
     * @param preserveFeedback {@code true} to keep existing result summary and status bar text
     */
    public void bindSnapshot(final SkinningModelSnapshot newSnapshot, final boolean preserveFeedback) {
        this.snapshot = Objects.requireNonNull(newSnapshot, "newSnapshot");
        this.modelAvailable = true;
        artMeshSelector.setArtMeshes(newSnapshot.artMeshes());
        refreshMeshGlues();
        updateActionStates();
        if (!preserveFeedback) {
            resultSummaryArea.setText(text.apply("cleanup.preview.empty"));
            setStatusInfo(text.apply("cleanup.status.ready"));
        }
    }

    /**
     * Enables or disables interactive controls when no active model is available.
     *
     * @param available {@code true} when an active model is bound
     */
    public void setModelAvailable(final boolean available) {
        this.modelAvailable = available;
        artMeshSelector.setEnabled(available);
        updateActionStates();
    }

    /**
     * Populates cleanup fields from a {@link SkinningCleanupPreset}.
     *
     * @param preset preset to apply to the UI controls
     */
    public void applyPreset(final SkinningCleanupPreset preset) {
        Objects.requireNonNull(preset, "preset");
        maxInfluencesField.setText(String.valueOf(preset.maxInfluences()));
        cutoffField.setText(String.valueOf(preset.cutoff()));
        emptyPolicyCombo.setSelectedItem(preset.emptyVertexPolicy());
        setStatusInfo(MessageFormat.format(text.apply("cleanup.status.presetLoaded"), text.apply(preset.labelKey())));
    }

    /**
     * Executes weight cleanup in either read-only dry-run mode or single-Undo commit mode.
     *
     * @param dryRun {@code true} to preview without mutating model state
     * @return cleanup result, or {@code null} on validation/service error
     */
    public WeightCleanupResult executeCleanup(final boolean dryRun) {
        if (!modelAvailable) {
            return null;
        }
        final Optional<SkinningWeightTransferService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(text.apply("error.noActiveModel"));
            return null;
        }
        try {
            final WeightCleanupRequest request = buildRequest(dryRun);
            final WeightCleanupResult result;
            if (dryRun) {
                result = serviceOpt.get().cleanupWeights(request);
            } else {
                final WeightCleanupResult[] resultHolder = new WeightCleanupResult[1];
                runInMutationScope(() -> resultHolder[0] = serviceOpt.get().cleanupWeights(request));
                result = resultHolder[0];
            }
            resultSummaryArea.setText(formatResult(result));
            resultSummaryArea.setCaretPosition(0);
            if (dryRun) {
                setStatusInfo(MessageFormat.format(
                        text.apply("cleanup.status.dryRunDone"),
                        result.prunedBindingCount(),
                        result.modifiedVertices(),
                        result.fallbackVertices()));
            } else {
                setStatusInfo(MessageFormat.format(
                        text.apply("cleanup.status.applyDone"),
                        result.prunedBindingCount(),
                        result.modifiedVertices()));
                if (onModelMutated != null) {
                    onModelMutated.run();
                }
            }
            return result;
        } catch (final RuntimeException ex) {
            final String msg = SkinningErrorFormatter.format(ex, text);
            resultSummaryArea.setText(msg);
            setStatusError(msg);
            return null;
        }
    }

    /**
     * Returns the ArtMesh selector (for UI tests).
     *
     * @return the target ArtMesh selector component
     */
    public SearchableArtMeshSelector artMeshSelectorForTest() {
        return artMeshSelector;
    }

    /**
     * Sets cleanup parameters programmatically (for UI tests).
     *
     * @param maxInfluences maximum influences input text
     * @param cutoff weight cutoff threshold input text
     * @param policy empty-vertex handling policy
     * @param vertexIndices vertex index filter text, or {@code null} for all vertices
     */
    public void setParametersForTest(
            final String maxInfluences,
            final String cutoff,
            final EmptyVertexPolicy policy,
            final String vertexIndices) {
        maxInfluencesField.setText(maxInfluences);
        cutoffField.setText(cutoff);
        emptyPolicyCombo.setSelectedItem(policy);
        vertexIndicesField.setText(vertexIndices == null ? "" : vertexIndices);
    }

    /**
     * Returns the result/diagnostic summary text currently shown (for UI tests).
     *
     * @return current text in the result summary area
     */
    public String resultTextForTest() {
        return resultSummaryArea.getText();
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
     * Sets the Glue filter query text (for UI tests).
     *
     * @param query filter text
     */
    public void setGlueFilterForTest(final String query) {
        glueFilterField.setText(query == null ? "" : query);
    }

    /**
     * Selects Glue items by ID in the cleanup Glue filter list (for UI tests).
     *
     * @param glueIds Glue IDs to select
     */
    public void selectGlueIdsForTest(final List<String> glueIds) {
        final Set<String> wanted = new HashSet<>(glueIds);
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < glueListModel.getSize(); i++) {
            if (wanted.contains(glueListModel.getElementAt(i).id())) {
                indices.add(i);
            }
        }
        glueList.clearSelection();
        if (!indices.isEmpty()) {
            glueList.setSelectedIndices(
                    indices.stream().mapToInt(Integer::intValue).toArray());
        }
    }

    /**
     * Returns the currently selected Glue IDs in the cleanup Glue filter list (for UI tests).
     *
     * @return list of selected Glue IDs
     */
    public List<String> selectedGlueIdsForTest() {
        return glueList.getSelectedValuesList().stream().map(GlueItem::id).toList();
    }

    private WeightCleanupRequest buildRequest(final boolean dryRun) {
        final String artMeshId = artMeshSelector
                .selectedArtMeshId()
                .orElseThrow(() -> new IllegalArgumentException(text.apply("error.selectTargetArtMesh")));
        final int maxInfluences = SkinningInputParser.parsePositiveInt(maxInfluencesField.getText(), "maxInfluences");
        final float cutoff = SkinningInputParser.parseCutoff(cutoffField.getText());
        final EmptyVertexPolicy policy = (EmptyVertexPolicy) emptyPolicyCombo.getSelectedItem();
        final List<String> restrictGlues = new ArrayList<>();
        for (final GlueItem item : glueList.getSelectedValuesList()) {
            restrictGlues.add(item.id());
        }
        final List<Integer> vertexIndices = SkinningInputParser.parseVertexIndices(vertexIndicesField.getText());
        return new WeightCleanupRequest(artMeshId, maxInfluences, cutoff, restrictGlues, vertexIndices, policy, dryRun);
    }

    private void configureControls() {
        emptyPolicyCombo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof EmptyVertexPolicy policy) {
                    setText(
                            policy == EmptyVertexPolicy.REJECT
                                    ? text.apply("policy.reject")
                                    : text.apply("policy.keepDominant"));
                }
                return this;
            }
        });

        glueFilterField.setToolTipText(text.apply("cleanup.tooltip.glueFilter"));
        glueFilterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyGlueFilter();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyGlueFilter();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyGlueFilter();
            }
        });

        glueList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        glueList.setVisibleRowCount(5);
        glueList.setCellRenderer(new DefaultListCellRenderer() {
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

        vertexIndicesField.setToolTipText(text.apply("common.tooltip.vertexIndices"));

        resultSummaryArea.setEditable(false);
        resultSummaryArea.setLineWrap(true);
        resultSummaryArea.setWrapStyleWord(true);
        resultSummaryArea.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        dryRunButton.addActionListener(e -> executeCleanup(true));
        applyButton.addActionListener(e -> executeCleanup(false));
    }

    private void buildLayout() {
        final JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        addRow(form, gbc, row++, text.apply("cleanup.label.artMesh"), artMeshSelector);

        final JPanel presetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        presetRow.setOpaque(false);
        for (final SkinningCleanupPreset preset : SkinningCleanupPreset.values()) {
            final JButton btn = new JButton(text.apply(preset.labelKey()));
            btn.addActionListener(e -> applyPreset(preset));
            presetRow.add(btn);
        }
        addRow(form, gbc, row++, text.apply("cleanup.label.presets"), presetRow);

        final JPanel paramsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        paramsRow.setOpaque(false);
        paramsRow.add(new JLabel(text.apply("cleanup.label.maxInfluences")));
        paramsRow.add(maxInfluencesField);
        paramsRow.add(new JLabel(text.apply("cleanup.label.cutoff")));
        paramsRow.add(cutoffField);
        addRow(form, gbc, row++, text.apply("cleanup.label.parameters"), paramsRow);
        addRow(form, gbc, row++, text.apply("cleanup.label.emptyPolicy"), emptyPolicyCombo);

        addRow(form, gbc, row++, text.apply("common.label.vertexIndices"), vertexIndicesField);

        final JPanel gluePanel = new JPanel(new BorderLayout(4, 4));
        gluePanel.setOpaque(false);
        gluePanel.add(glueFilterField, BorderLayout.NORTH);
        final JScrollPane glueScroll = new JScrollPane(glueList);
        glueScroll.setPreferredSize(new Dimension(380, 96));
        gluePanel.add(glueScroll, BorderLayout.CENTER);
        addRow(form, gbc, row, text.apply("cleanup.label.restrictGlues"), gluePanel);

        final JPanel resultCard = new JPanel(new BorderLayout(4, 4));
        resultCard.setOpaque(false);
        resultCard.setBorder(BorderFactory.createTitledBorder(text.apply("cleanup.section.preview")));
        final JScrollPane resultScroll = new JScrollPane(resultSummaryArea);
        resultScroll.setPreferredSize(new Dimension(420, 150));
        resultCard.add(resultScroll, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(form), resultCard);
        split.setResizeWeight(0.64);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);
        footer.add(statusLabel, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(dryRunButton);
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

    private void refreshMeshGlues() {
        final String meshId = artMeshSelector.selectedArtMeshId().orElse("");
        this.currentMeshGlues = meshId.isEmpty() ? snapshot.glues() : snapshot.gluesForArtMesh(meshId);
        applyGlueFilter();
    }

    private void applyGlueFilter() {
        final Set<String> previouslySelectedIds = new HashSet<>();
        for (final GlueItem selected : glueList.getSelectedValuesList()) {
            previouslySelectedIds.add(selected.id());
        }
        final String query = glueFilterField.getText();
        final String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        glueListModel.clear();
        final List<Integer> restoredIndices = new ArrayList<>();
        for (final GlueItem item : currentMeshGlues) {
            if (normalized.isEmpty()
                    || item.id().toLowerCase(Locale.ROOT).contains(normalized)
                    || item.name().toLowerCase(Locale.ROOT).contains(normalized)) {
                final int index = glueListModel.getSize();
                glueListModel.addElement(item);
                if (previouslySelectedIds.contains(item.id())) {
                    restoredIndices.add(index);
                }
            }
        }
        if (!restoredIndices.isEmpty()) {
            glueList.setSelectedIndices(
                    restoredIndices.stream().mapToInt(Integer::intValue).toArray());
        }
    }

    private void updateActionStates() {
        final boolean hasMeshes = modelAvailable && !snapshot.artMeshes().isEmpty();
        dryRunButton.setEnabled(hasMeshes);
        applyButton.setEnabled(hasMeshes);
    }

    private String formatResult(final WeightCleanupResult result) {
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                        text.apply(result.dryRun() ? "cleanup.result.dryRunHeader" : "cleanup.result.applyHeader"),
                        result.artMeshId(),
                        result.changed()))
                .append('\n');
        sb.append(MessageFormat.format(
                        text.apply("cleanup.result.vertices"),
                        result.processedVertices(),
                        result.modifiedVertices(),
                        result.fallbackVertices()))
                .append('\n');
        sb.append(MessageFormat.format(
                text.apply("cleanup.result.bindings"),
                result.prunedBindingCount(),
                result.totalBindingsBefore(),
                result.totalBindingsAfter()));
        if (!result.affectedGlueIds().isEmpty()) {
            sb.append('\n')
                    .append(MessageFormat.format(
                            text.apply("cleanup.result.affectedGlueList"),
                            String.join(", ", result.affectedGlueIds())));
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
}
