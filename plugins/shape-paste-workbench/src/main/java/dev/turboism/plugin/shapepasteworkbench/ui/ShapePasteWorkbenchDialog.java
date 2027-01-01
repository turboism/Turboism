package dev.turboism.plugin.shapepasteworkbench.ui;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteCapabilities;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteErrorFormatter;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteModelSnapshot;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePreset;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePresetStore;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteSessionManager;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteSessionManager.ActiveSession;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyEntry;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.DefaultTableModel;

/**
 * Purely event-driven, non-modal Swing/FlatLaf workbench dialog for selective 11-attribute
 * filtering, horizontal/vertical mirrored shape paste, blend weight mixing, host paste-blend
 * settings synchronization, and reusable preset management.
 */
public final class ShapePasteWorkbenchDialog extends JDialog {

    private static final long serialVersionUID = 1L;
    private static final String ESCAPE_ACTION_KEY = "closeShapePasteWorkbenchDialog";

    private final transient Function<String, String> text;
    private final transient Supplier<List<String>> selectionReader;
    private final transient Supplier<Optional<ShapePasteModelSnapshot>> snapshotResolver;
    private final transient Supplier<Optional<ShapeCopyPasteService>> serviceResolver;
    private final transient Supplier<PluginStorage> storageResolver;
    private final transient ShapePasteSessionManager sessionManager;
    private final transient ShapePastePresetStore presetStore;
    private final transient PluginLogger logger;
    private final transient Consumer<Runnable> mutationScope;

    private final transient AtomicLong snapshotEpoch = new AtomicLong();

    // Header controls
    private final transient JLabel modelInfoLabel = new JLabel();
    private final transient JLabel versionBadgeLabel = new JLabel();
    private final transient JLabel staleBadgeLabel = new JLabel();
    private final transient JButton refreshButton;

    // Preset bar
    private final transient DefaultComboBoxModel<ShapePastePreset> presetComboModel = new DefaultComboBoxModel<>();
    private final transient JComboBox<ShapePastePreset> presetCombo = new JComboBox<>(presetComboModel);
    private final transient JButton savePresetButton;
    private final transient JButton renamePresetButton;
    private final transient JButton deletePresetButton;

    // Source & Target panels
    private final transient SearchableObjectListPanel sourceSelector;
    private final transient SearchableObjectListPanel targetSelector;
    private final transient JButton captureSelectedButton;
    private final transient JButton captureListButton;
    private final transient JButton releaseSessionButton;
    private final transient JLabel sessionSummaryLabel = new JLabel();
    private final transient DefaultTableModel capturedTableModel;
    private final transient JTable capturedTable;

    // 11-attribute filter controls (5.2.00+)
    private final transient JLabel attributeVersionHintLabel = new JLabel();
    private final transient JButton selectAllAttrButton;
    private final transient JButton selectNoneAttrButton;
    private final transient JButton invertAttrButton;
    private final transient JCheckBox attrPositions;
    private final transient JCheckBox attrOpacity;
    private final transient JCheckBox attrDrawOrder;
    private final transient JCheckBox attrMultiplyColor;
    private final transient JCheckBox attrScreenColor;
    private final transient JCheckBox attrRotationAngle;
    private final transient JCheckBox attrRotationScale;
    private final transient JCheckBox attrArtPathWidth;
    private final transient JCheckBox attrArtPathColor;
    private final transient JCheckBox attrArtPathOpacity;
    private final transient JCheckBox attrArtPathCorner;
    private final transient List<JCheckBox> allAttributeCheckBoxes;

    // Mirror controls (5.2.00+)
    private final transient JLabel mirrorVersionHintLabel = new JLabel();
    private final transient JComboBox<MirrorAxis> mirrorAxisCombo = new JComboBox<>(MirrorAxis.values());
    private final transient JSpinner axisPositionSpinner =
            new JSpinner(new SpinnerNumberModel(0.0, -10000.0, 10000.0, 0.5));
    private final transient JCheckBox adjustPointOrderCheck;
    private final transient JCheckBox reflectAngleCheck;

    // Blend weight & host settings controls (5.0.00+)
    private final transient JSlider blendWeightSlider = new JSlider(0, 100, 100);
    private final transient JSpinner blendWeightSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1.0, 0.05));
    private final transient JCheckBox overwriteKeyformCheck;
    private final transient JButton readHostSettingsButton;
    private final transient JButton syncHostSettingsButton;

    // Footer status & apply button
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton applyPasteButton;

    private transient ShapePasteModelSnapshot snapshot;
    private transient boolean stale;
    private transient boolean modelUnavailable;
    private transient boolean syncingWeightControls;
    private transient boolean syncingPresetSelection;

    /**
     * Creates the non-modal Shape Paste Workbench dialog.
     *
     * @param owner optional owner frame
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected Cubism model object IDs
     * @param snapshotResolver supplier resolving a fresh model snapshot on refresh
     * @param serviceResolver supplier resolving the active {@link ShapeCopyPasteService}
     * @param storageResolver supplier resolving {@link PluginStorage} for custom presets
     * @param sessionManager shared session manager
     * @param presetStore shared preset store
     * @param logger optional plugin logger
     * @param onClosed callback invoked when the dialog closes
     * @param mutationScope optional scope wrapper around self-initiated mutations
     */
    public ShapePasteWorkbenchDialog(
            final Frame owner,
            final ShapePasteModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<ShapePasteModelSnapshot>> snapshotResolver,
            final Supplier<Optional<ShapeCopyPasteService>> serviceResolver,
            final Supplier<PluginStorage> storageResolver,
            final ShapePasteSessionManager sessionManager,
            final ShapePastePresetStore presetStore,
            final PluginLogger logger,
            final Runnable onClosed,
            final Consumer<Runnable> mutationScope) {
        super(owner, text.apply("workbench.dialog.title"), false);
        this.snapshot = Objects.requireNonNull(initialSnapshot, "initialSnapshot");
        this.text = Objects.requireNonNull(text, "text");
        this.selectionReader = Objects.requireNonNull(selectionReader, "selectionReader");
        this.snapshotResolver = Objects.requireNonNull(snapshotResolver, "snapshotResolver");
        this.serviceResolver = Objects.requireNonNull(serviceResolver, "serviceResolver");
        this.storageResolver = Objects.requireNonNull(storageResolver, "storageResolver");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager");
        this.presetStore = Objects.requireNonNull(presetStore, "presetStore");
        this.logger = logger;
        this.mutationScope = mutationScope;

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

        refreshButton = new JButton(text.apply("workbench.button.refreshSnapshot"));
        refreshButton.addActionListener(e -> refreshFromActiveModel());

        savePresetButton = new JButton(text.apply("preset.button.saveAs"));
        savePresetButton.addActionListener(e -> promptSaveCustomPreset());
        renamePresetButton = new JButton(text.apply("preset.button.rename"));
        renamePresetButton.addActionListener(e -> promptRenameSelectedPreset());
        deletePresetButton = new JButton(text.apply("preset.button.delete"));
        deletePresetButton.addActionListener(e -> deleteSelectedPreset());

        sourceSelector = new SearchableObjectListPanel(text, selectionReader);
        sourceSelector.setOnEmptySelectionNotice(() -> setStatusWarning(text.apply("status.selectionEmpty")));
        targetSelector = new SearchableObjectListPanel(text, selectionReader);
        targetSelector.setOnEmptySelectionNotice(() -> setStatusWarning(text.apply("status.selectionEmpty")));

        captureSelectedButton = new JButton(text.apply("source.button.captureSelected"));
        captureSelectedButton.addActionListener(e -> captureFromCurrentSelection());
        captureListButton = new JButton(text.apply("source.button.captureChosen"));
        captureListButton.addActionListener(e -> captureFromSourceList());
        releaseSessionButton = new JButton(text.apply("source.button.release"));
        releaseSessionButton.addActionListener(e -> releaseActiveSession());

        capturedTableModel =
                new DefaultTableModel(
                        new Object[] {
                            text.apply("table.col.objectId"),
                            text.apply("table.col.kind"),
                            text.apply("table.col.vertices"),
                            text.apply("table.col.pointWeights")
                        },
                        0) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public boolean isCellEditable(final int row, final int column) {
                        return false;
                    }
                };
        capturedTable = new JTable(capturedTableModel);
        capturedTable.setFillsViewportHeight(true);

        selectAllAttrButton = new JButton(text.apply("attributes.button.selectAll"));
        selectAllAttrButton.addActionListener(e -> setAllAttributes(true));
        selectNoneAttrButton = new JButton(text.apply("attributes.button.selectNone"));
        selectNoneAttrButton.addActionListener(e -> setAllAttributes(false));
        invertAttrButton = new JButton(text.apply("attributes.button.invert"));
        invertAttrButton.addActionListener(e -> invertAttributes());

        attrPositions = new JCheckBox(text.apply("attr.positions"), true);
        attrOpacity = new JCheckBox(text.apply("attr.opacity"), true);
        attrDrawOrder = new JCheckBox(text.apply("attr.drawOrder"), true);
        attrMultiplyColor = new JCheckBox(text.apply("attr.multiplyColor"), true);
        attrScreenColor = new JCheckBox(text.apply("attr.screenColor"), true);
        attrRotationAngle = new JCheckBox(text.apply("attr.rotationAngle"), true);
        attrRotationScale = new JCheckBox(text.apply("attr.rotationScale"), true);
        attrArtPathWidth = new JCheckBox(text.apply("attr.artPathWidth"), true);
        attrArtPathColor = new JCheckBox(text.apply("attr.artPathColor"), true);
        attrArtPathOpacity = new JCheckBox(text.apply("attr.artPathOpacity"), true);
        attrArtPathCorner = new JCheckBox(text.apply("attr.artPathCorner"), true);
        allAttributeCheckBoxes = List.of(
                attrPositions,
                attrOpacity,
                attrDrawOrder,
                attrMultiplyColor,
                attrScreenColor,
                attrRotationAngle,
                attrRotationScale,
                attrArtPathWidth,
                attrArtPathColor,
                attrArtPathOpacity,
                attrArtPathCorner);

        adjustPointOrderCheck = new JCheckBox(text.apply("mirror.adjustPointOrder"), true);
        reflectAngleCheck = new JCheckBox(text.apply("mirror.reflectAngle"), true);
        configureMirrorControls();

        overwriteKeyformCheck = new JCheckBox(text.apply("blend.overwriteKeyform"), true);
        readHostSettingsButton = new JButton(text.apply("blend.button.readHost"));
        readHostSettingsButton.addActionListener(e -> readHostBlendSettings());
        syncHostSettingsButton = new JButton(text.apply("blend.button.syncHost"));
        syncHostSettingsButton.addActionListener(e -> syncHostBlendSettings());
        configureWeightControls();

        applyPasteButton = new JButton(text.apply("paste.button.apply"));
        applyPasteButton.addActionListener(e -> applyPasteNow());

        configurePresetCombo();
        buildLayout();
        reloadPresetCombo(presetStore.lastUsedPreset().id());
        applyPresetToControls(presetStore.lastUsedPreset());
        rebindSnapshot(initialSnapshot);
        syncSessionDisplay();
        setStatusInfo(text.apply("status.ready"));

        SwingDialogShortcuts.installEscapeToDispose(this, ESCAPE_ACTION_KEY, this::dispose);
        pack();
        setMinimumSize(new Dimension(1020, 680));
        setSize(new Dimension(1160, 760));
        setLocationRelativeTo(owner);
    }

    /**
     * Returns the bound active model ID.
     *
     * @return model ID
     */
    public String boundModelId() {
        return snapshot.modelId();
    }

    /**
     * Returns the current snapshot epoch counter.
     *
     * @return snapshot epoch
     */
    public long snapshotEpoch() {
        return snapshotEpoch.get();
    }

    /**
     * Returns whether the model snapshot is currently marked stale.
     *
     * @return {@code true} when stale
     */
    public boolean isModelStale() {
        return stale;
    }

    /**
     * Returns whether the active model is currently unavailable.
     *
     * @return {@code true} when unavailable
     */
    public boolean isModelUnavailable() {
        return modelUnavailable;
    }

    /**
     * Marks the dialog stale if the current epoch matches {@code expectedEpoch}.
     *
     * @param expectedEpoch captured snapshot epoch
     */
    public void markModelStaleIfEpochMatches(final long expectedEpoch) {
        if (snapshotEpoch.get() != expectedEpoch) {
            return;
        }
        stale = true;
        updateHeader();
        syncSessionDisplay();
    }

    /** Marks the active model unavailable and updates header badges. */
    public void markModelUnavailable() {
        modelUnavailable = true;
        stale = false;
        updateHeader();
        syncSessionDisplay();
    }

    /**
     * Rebinds the dialog to a fresh {@link ShapePasteModelSnapshot} and reapplies version gating.
     *
     * @param nextSnapshot fresh model snapshot
     */
    public void rebindSnapshot(final ShapePasteModelSnapshot nextSnapshot) {
        this.snapshot = Objects.requireNonNull(nextSnapshot, "nextSnapshot");
        this.stale = false;
        this.modelUnavailable = false;
        snapshotEpoch.incrementAndGet();
        sourceSelector.setObjects(nextSnapshot.objects());
        targetSelector.setObjects(nextSnapshot.objects());
        updateHeader();
        applyCapabilityGating(nextSnapshot.capabilities());
        syncSessionDisplay();
    }

    /** Refreshes the model snapshot, capabilities, and session status from the active Cubism model. */
    public void refreshFromActiveModel() {
        final Optional<ShapePasteModelSnapshot> fresh = snapshotResolver.get();
        if (fresh.isEmpty()) {
            markModelUnavailable();
            setStatusWarning(text.apply("error.noActiveModel"));
            return;
        }
        rebindSnapshot(fresh.get());
        setStatusInfo(text.apply("status.refreshed"));
    }

    /**
     * Captures a source shape snapshot from the current Cubism Editor selection.
     *
     * @return captured session, or empty on failure
     */
    public Optional<ActiveSession> captureFromCurrentSelection() {
        final List<String> selected = selectionReader.get();
        if (selected == null || selected.isEmpty()) {
            setStatusWarning(text.apply("status.selectionEmpty"));
            return Optional.empty();
        }
        sourceSelector.selectObjectIds(selected);
        return captureObjects(selected);
    }

    /**
     * Captures a source shape snapshot from the objects currently highlighted in the Source list.
     *
     * @return captured session, or empty on failure
     */
    public Optional<ActiveSession> captureFromSourceList() {
        final List<String> chosen = sourceSelector.selectedObjectIds();
        if (chosen.isEmpty()) {
            setStatusWarning(text.apply("error.selectSourceObject"));
            return Optional.empty();
        }
        return captureObjects(chosen);
    }

    /**
     * Captures the specified object IDs into a headless shape copy session.
     *
     * @param objectIds source object IDs
     * @return captured session, or empty on failure
     */
    public Optional<ActiveSession> captureObjects(final List<String> objectIds) {
        final Optional<ShapeCopyPasteService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(ShapePasteErrorFormatter.formatStatus(ShapeCopyPasteService.Status.UNAVAILABLE, "", text));
            return Optional.empty();
        }
        try {
            final ActiveSession captured = sessionManager.capture(serviceOpt.get(), objectIds, snapshot.modelId());
            syncSessionDisplay();
            setStatusInfo(MessageFormat.format(
                    text.apply("status.captureSuccess"),
                    captured.snapshot().entries().size(),
                    captured.sessionId()));
            return Optional.of(captured);
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, text);
            setStatusError(msg);
            if (logger != null) {
                logger.warn(msg);
            }
            return Optional.empty();
        }
    }

    /** Releases the currently held copy session, if any. */
    public void releaseActiveSession() {
        final ShapeCopyPasteService service = serviceResolver.get().orElse(null);
        final boolean released = sessionManager.releaseActiveSession(service);
        syncSessionDisplay();
        if (released) {
            setStatusInfo(text.apply("status.sessionReleased"));
        }
    }

    /** Synchronizes the captured session summary label and table with {@link ShapePasteSessionManager}. */
    public void syncSessionDisplay() {
        capturedTableModel.setRowCount(0);
        final Optional<ActiveSession> sessionOpt = sessionManager.activeSession();
        if (sessionOpt.isEmpty()) {
            sessionSummaryLabel.setText(text.apply("source.session.none"));
            sessionSummaryLabel.setForeground(TurboismThemeTokens.textMuted());
            releaseSessionButton.setEnabled(false);
            return;
        }
        final ActiveSession session = sessionOpt.get();
        for (final ShapeCopyEntry entry : session.snapshot().entries()) {
            capturedTableModel.addRow(new Object[] {
                entry.objectId(), entry.objectKind().name(), entry.vertexCount(), entry.pointWeightCount()
            });
        }
        releaseSessionButton.setEnabled(true);
        if (session.stale()) {
            sessionSummaryLabel.setText(MessageFormat.format(
                    text.apply("source.session.stale"),
                    session.snapshot().entries().size(),
                    session.sessionId()));
            sessionSummaryLabel.setForeground(
                    TurboismThemeTokens.warningBanner().foreground());
        } else {
            sessionSummaryLabel.setText(MessageFormat.format(
                    text.apply("source.session.active"),
                    session.snapshot().entries().size(),
                    session.sessionId()));
            sessionSummaryLabel.setForeground(TurboismThemeTokens.textPrimary());
        }
    }

    /**
     * Reads host paste-blend settings via {@link ShapeCopyPasteService#pasteBlendSettings()} and
     * updates the blend weight and overwrite controls.
     *
     * @return read snapshot, or empty on failure
     */
    public Optional<PasteBlendSettingsSnapshot> readHostBlendSettings() {
        final Optional<ShapeCopyPasteService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(ShapePasteErrorFormatter.formatStatus(ShapeCopyPasteService.Status.UNAVAILABLE, "", text));
            return Optional.empty();
        }
        try {
            final PasteBlendSettingsSnapshot settings = serviceOpt.get().pasteBlendSettings();
            setBlendWeightValue(settings.blendWeight());
            overwriteKeyformCheck.setSelected(settings.overwriteKeyform());
            setStatusInfo(MessageFormat.format(
                    text.apply("status.hostSettingsRead"),
                    String.format(Locale.ROOT, "%.2f", settings.blendWeight()),
                    settings.overwriteKeyform()));
            return Optional.of(settings);
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, text);
            setStatusError(msg);
            return Optional.empty();
        }
    }

    /**
     * Writes the current blend weight and overwrite mode to host settings via
     * {@link ShapeCopyPasteService#updatePasteBlendSettings(boolean, float)}.
     *
     * @return readback-verified snapshot, or empty on failure
     */
    public Optional<PasteBlendSettingsSnapshot> syncHostBlendSettings() {
        final Optional<ShapeCopyPasteService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(ShapePasteErrorFormatter.formatStatus(ShapeCopyPasteService.Status.UNAVAILABLE, "", text));
            return Optional.empty();
        }
        final float weight = currentBlendWeight();
        final boolean overwrite = overwriteKeyformCheck.isSelected();
        final PasteBlendSettingsSnapshot[] holder = new PasteBlendSettingsSnapshot[1];
        try {
            runInMutationScope(() -> holder[0] = serviceOpt.get().updatePasteBlendSettings(overwrite, weight));
            final PasteBlendSettingsSnapshot updated = holder[0];
            if (updated != null) {
                setBlendWeightValue(updated.blendWeight());
                overwriteKeyformCheck.setSelected(updated.overwriteKeyform());
                setStatusInfo(MessageFormat.format(
                        text.apply("status.hostSettingsSynced"),
                        String.format(Locale.ROOT, "%.2f", updated.blendWeight()),
                        updated.overwriteKeyform()));
                return Optional.of(updated);
            }
            return Optional.empty();
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, text);
            setStatusError(msg);
            return Optional.empty();
        }
    }

    /**
     * Applies the current workbench configuration to the selected target objects (falling back to
     * current Editor selection when the Target list has no selection).
     *
     * @return execution result, or empty if blocked by preflight validation
     */
    public Optional<ShapeCopyPasteResult> applyPasteNow() {
        final Optional<ActiveSession> sessionOpt = sessionManager.activeSession();
        if (sessionOpt.isEmpty()) {
            setStatusWarning(text.apply("error.noSnapshotCaptured"));
            return Optional.empty();
        }
        List<String> targetIds = targetSelector.selectedObjectIds();
        if (targetIds.isEmpty()) {
            final List<String> hostSelection = selectionReader.get();
            if (hostSelection != null && !hostSelection.isEmpty()) {
                targetSelector.selectObjectIds(hostSelection);
                targetIds = hostSelection;
            }
        }
        if (targetIds.isEmpty()) {
            setStatusWarning(text.apply("error.selectTargetObject"));
            return Optional.empty();
        }

        final ShapePasteCapabilities caps = snapshot.capabilities();
        final ShapePasteAttributeFilter filter = currentAttributeFilter();
        if (caps.supportsSelectiveAttributesAndMirror() && !ShapePastePreset.hasAnyAttributeEnabled(filter)) {
            setStatusWarning(text.apply("error.selectAtLeastOneAttribute"));
            return Optional.empty();
        }

        final Optional<ShapeCopyPasteService> serviceOpt = serviceResolver.get();
        if (serviceOpt.isEmpty()) {
            setStatusError(ShapePasteErrorFormatter.formatStatus(ShapeCopyPasteService.Status.UNAVAILABLE, "", text));
            return Optional.empty();
        }

        final ShapePasteAttributeFilter effectiveFilter =
                caps.supportsSelectiveAttributesAndMirror() ? filter : ShapePasteAttributeFilter.all();
        final ShapeMirrorPasteConfig effectiveMirror =
                caps.supportsSelectiveAttributesAndMirror() ? currentMirrorConfig() : ShapeMirrorPasteConfig.disabled();

        final ShapeBlendPasteRequest request = new ShapeBlendPasteRequest(
                sessionOpt.get().sessionId(),
                targetIds,
                currentBlendWeight(),
                overwriteKeyformCheck.isSelected(),
                effectiveFilter,
                effectiveMirror);

        final ShapeCopyPasteResult[] holder = new ShapeCopyPasteResult[1];
        try {
            runInMutationScope(() -> holder[0] = serviceOpt.get().blendPaste(request));
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, text);
            setStatusError(msg);
            if (logger != null) {
                logger.warn(msg);
            }
            return Optional.empty();
        }

        final ShapeCopyPasteResult result = holder[0];
        if (result == null) {
            return Optional.empty();
        }
        if (!result.executed()) {
            final String formatted = ShapePasteErrorFormatter.formatResultError(result, text);
            setStatusError(formatted);
            if (logger != null) {
                logger.warn(formatted);
            }
            return Optional.of(result);
        }

        final String undoLabel = result.undoLabel().isBlank() ? text.apply("status.undoDefault") : result.undoLabel();
        final String successMsg = MessageFormat.format(
                text.apply("status.pasteSuccess"),
                result.affectedObjectIds().size(),
                undoLabel,
                String.format(Locale.ROOT, "%.0f%%", result.appliedWeight() * 100.0f));
        setStatusInfo(successMsg);
        if (logger != null) {
            logger.info(successMsg);
        }
        return Optional.of(result);
    }

    /**
     * Reads the current 11-attribute filter from the UI checkboxes.
     *
     * @return attribute filter
     */
    public ShapePasteAttributeFilter currentAttributeFilter() {
        return new ShapePasteAttributeFilter(
                attrPositions.isSelected(),
                attrOpacity.isSelected(),
                attrDrawOrder.isSelected(),
                attrMultiplyColor.isSelected(),
                attrScreenColor.isSelected(),
                attrRotationAngle.isSelected(),
                attrRotationScale.isSelected(),
                attrArtPathWidth.isSelected(),
                attrArtPathColor.isSelected(),
                attrArtPathOpacity.isSelected(),
                attrArtPathCorner.isSelected());
    }

    /**
     * Reads the current mirror paste configuration from the UI controls.
     *
     * @return mirror paste configuration
     */
    public ShapeMirrorPasteConfig currentMirrorConfig() {
        final MirrorAxis axis = (MirrorAxis) mirrorAxisCombo.getSelectedItem();
        if (axis == null || axis == MirrorAxis.NONE) {
            return ShapeMirrorPasteConfig.disabled();
        }
        final float axisPos = ((Number) axisPositionSpinner.getValue()).floatValue();
        return new ShapeMirrorPasteConfig(
                true, axis, axisPos, adjustPointOrderCheck.isSelected(), reflectAngleCheck.isSelected());
    }

    /**
     * Returns the current blend weight in {@code [0.0, 1.0]}.
     *
     * @return blend weight
     */
    public float currentBlendWeight() {
        final double val = ((Number) blendWeightSpinner.getValue()).doubleValue();
        return (float) Math.max(0.0, Math.min(1.0, val));
    }

    /**
     * Selects a preset by ID and applies its settings to the workbench controls.
     *
     * @param presetId preset ID
     * @return {@code true} if found and applied
     */
    public boolean selectPresetById(final String presetId) {
        final Optional<ShapePastePreset> found = presetStore.findById(presetId);
        if (found.isEmpty()) {
            return false;
        }
        reloadPresetCombo(presetId);
        applyPresetToControls(found.get());
        presetStore.setLastUsedPresetId(presetId, storageResolver.get());
        return true;
    }

    /**
     * Creates and persists a custom preset using the current workbench control values.
     *
     * @param name custom preset display name
     * @return created custom preset
     */
    public ShapePastePreset saveCurrentAsCustomPreset(final String name) {
        final ShapePastePreset created = presetStore.createCustomPreset(
                name,
                currentBlendWeight(),
                overwriteKeyformCheck.isSelected(),
                currentAttributeFilter(),
                currentMirrorConfig(),
                storageResolver.get());
        reloadPresetCombo(created.id());
        setStatusInfo(MessageFormat.format(text.apply("preset.status.saved"), created.name()));
        return created;
    }

    /**
     * Sets all 11 attribute checkboxes to {@code selected}.
     *
     * @param selected checked state
     */
    public void setAllAttributes(final boolean selected) {
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setSelected(selected);
        }
    }

    /** Inverts all 11 attribute checkboxes. */
    public void invertAttributes() {
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setSelected(!cb.isSelected());
        }
    }

    /**
     * Returns whether the 11-attribute filter checkboxes are enabled (for version-gating tests).
     *
     * @return {@code true} when attribute filter controls are enabled
     */
    public boolean areAttributeControlsEnabledForTest() {
        return attrPositions.isEnabled() && selectAllAttrButton.isEnabled();
    }

    /**
     * Returns whether the mirror controls are enabled (for version-gating tests).
     *
     * @return {@code true} when mirror axis control is enabled
     */
    public boolean areMirrorControlsEnabledForTest() {
        return mirrorAxisCombo.isEnabled();
    }

    /**
     * Returns the current inline status banner text (for tests).
     *
     * @return status label text
     */
    public String statusTextForTest() {
        return statusLabel.getText();
    }

    /**
     * Returns the source object selector (for tests).
     *
     * @return source selector
     */
    public SearchableObjectListPanel sourceSelectorForTest() {
        return sourceSelector;
    }

    /**
     * Returns the target object selector (for tests).
     *
     * @return target selector
     */
    public SearchableObjectListPanel targetSelectorForTest() {
        return targetSelector;
    }

    /**
     * Returns the captured entries row count in the session table (for tests).
     *
     * @return table row count
     */
    public int capturedEntryCountForTest() {
        return capturedTableModel.getRowCount();
    }

    /**
     * Sets the mirror axis programmatically (for tests).
     *
     * @param axis mirror axis
     */
    public void setMirrorAxisForTest(final MirrorAxis axis) {
        mirrorAxisCombo.setSelectedItem(axis);
    }

    /**
     * Sets the blend weight programmatically (for tests).
     *
     * @param weight blend weight in {@code [0.0, 1.0]}
     */
    public void setBlendWeightForTest(final float weight) {
        setBlendWeightValue(weight);
    }

    /**
     * Sets overwrite-keyform programmatically (for tests).
     *
     * @param overwrite overwrite flag
     */
    public void setOverwriteKeyformForTest(final boolean overwrite) {
        overwriteKeyformCheck.setSelected(overwrite);
    }

    private void configurePresetCombo() {
        presetCombo.setPreferredSize(new Dimension(260, 26));
        presetCombo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ShapePastePreset preset) {
                    setText(formatPresetDisplayName(preset));
                }
                return this;
            }
        });
        presetCombo.addActionListener(e -> {
            if (syncingPresetSelection) {
                return;
            }
            final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
            if (selected != null) {
                applyPresetToControls(selected);
                presetStore.setLastUsedPresetId(selected.id(), storageResolver.get());
                updatePresetActionButtons(selected);
                setStatusInfo(
                        MessageFormat.format(text.apply("preset.status.loaded"), formatPresetDisplayName(selected)));
            }
        });
    }

    private void reloadPresetCombo(final String selectedId) {
        syncingPresetSelection = true;
        try {
            presetComboModel.removeAllElements();
            ShapePastePreset toSelect = null;
            for (final ShapePastePreset preset : presetStore.allPresets()) {
                presetComboModel.addElement(preset);
                if (preset.id().equals(selectedId)) {
                    toSelect = preset;
                }
            }
            if (toSelect == null && presetComboModel.getSize() > 0) {
                toSelect = presetComboModel.getElementAt(0);
            }
            if (toSelect != null) {
                presetCombo.setSelectedItem(toSelect);
                updatePresetActionButtons(toSelect);
            }
        } finally {
            syncingPresetSelection = false;
        }
    }

    private void updatePresetActionButtons(final ShapePastePreset selected) {
        final boolean isCustom = selected != null && !selected.builtIn();
        renamePresetButton.setEnabled(isCustom);
        deletePresetButton.setEnabled(isCustom);
    }

    private void applyPresetToControls(final ShapePastePreset preset) {
        setBlendWeightValue(preset.blendWeight());
        overwriteKeyformCheck.setSelected(preset.overwriteKeyform());
        final ShapePasteAttributeFilter f = preset.attributeFilter();
        attrPositions.setSelected(f.positions());
        attrOpacity.setSelected(f.opacity());
        attrDrawOrder.setSelected(f.drawOrder());
        attrMultiplyColor.setSelected(f.multiplyColor());
        attrScreenColor.setSelected(f.screenColor());
        attrRotationAngle.setSelected(f.rotationAngle());
        attrRotationScale.setSelected(f.rotationScale());
        attrArtPathWidth.setSelected(f.artPathWidth());
        attrArtPathColor.setSelected(f.artPathColor());
        attrArtPathOpacity.setSelected(f.artPathOpacity());
        attrArtPathCorner.setSelected(f.artPathCorner());

        final ShapeMirrorPasteConfig m = preset.mirrorConfig();
        mirrorAxisCombo.setSelectedItem(m.isActive() ? m.axis() : MirrorAxis.NONE);
        axisPositionSpinner.setValue((double) m.axisPosition());
        adjustPointOrderCheck.setSelected(m.adjustPointOrder());
        reflectAngleCheck.setSelected(m.reflectAngle());
        updateMirrorSubControlsEnabled();
    }

    private void promptSaveCustomPreset() {
        final String name = JOptionPane.showInputDialog(
                this,
                text.apply("preset.dialog.savePrompt"),
                text.apply("preset.button.saveAs"),
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        saveCurrentAsCustomPreset(name.trim());
    }

    private void promptRenameSelectedPreset() {
        final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
        if (selected == null || selected.builtIn()) {
            return;
        }
        final Object input = JOptionPane.showInputDialog(
                this,
                text.apply("preset.dialog.renamePrompt"),
                text.apply("preset.button.rename"),
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                selected.name());
        if (input instanceof String newName && !newName.isBlank()) {
            presetStore
                    .renameCustomPreset(selected.id(), newName.trim(), storageResolver.get())
                    .ifPresent(updated -> {
                        reloadPresetCombo(updated.id());
                        setStatusInfo(MessageFormat.format(text.apply("preset.status.renamed"), updated.name()));
                    });
        }
    }

    private void deleteSelectedPreset() {
        final ShapePastePreset selected = (ShapePastePreset) presetCombo.getSelectedItem();
        if (selected == null || selected.builtIn()) {
            return;
        }
        if (presetStore.deleteCustomPreset(selected.id(), storageResolver.get())) {
            reloadPresetCombo(ShapePastePreset.BUILTIN_FULL_OVERWRITE);
            applyPresetToControls(presetStore.lastUsedPreset());
            setStatusInfo(MessageFormat.format(text.apply("preset.status.deleted"), selected.name()));
        }
    }

    private void configureMirrorControls() {
        mirrorAxisCombo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof MirrorAxis axis) {
                    setText(
                            switch (axis) {
                                case NONE -> text.apply("mirror.axis.none");
                                case HORIZONTAL -> text.apply("mirror.axis.horizontal");
                                case VERTICAL -> text.apply("mirror.axis.vertical");
                            });
                }
                return this;
            }
        });
        mirrorAxisCombo.addActionListener(e -> updateMirrorSubControlsEnabled());
    }

    private void configureWeightControls() {
        blendWeightSlider.setMajorTickSpacing(25);
        blendWeightSlider.setPaintTicks(true);
        blendWeightSlider.addChangeListener(e -> {
            if (syncingWeightControls) {
                return;
            }
            syncingWeightControls = true;
            try {
                blendWeightSpinner.setValue(blendWeightSlider.getValue() / 100.0);
            } finally {
                syncingWeightControls = false;
            }
        });
        blendWeightSpinner.setEditor(new JSpinner.NumberEditor(blendWeightSpinner, "0.00"));
        blendWeightSpinner.addChangeListener(e -> {
            if (syncingWeightControls) {
                return;
            }
            syncingWeightControls = true;
            try {
                final double val = ((Number) blendWeightSpinner.getValue()).doubleValue();
                blendWeightSlider.setValue((int) Math.round(Math.max(0.0, Math.min(1.0, val)) * 100.0));
            } finally {
                syncingWeightControls = false;
            }
        });
    }

    private void setBlendWeightValue(final float weight) {
        final float clamped = Float.isFinite(weight) ? Math.max(0.0f, Math.min(1.0f, weight)) : 1.0f;
        syncingWeightControls = true;
        try {
            blendWeightSpinner.setValue((double) clamped);
            blendWeightSlider.setValue(Math.round(clamped * 100.0f));
        } finally {
            syncingWeightControls = false;
        }
    }

    private void applyCapabilityGating(final ShapePasteCapabilities caps) {
        final boolean full52 = caps.supportsSelectiveAttributesAndMirror();
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setEnabled(full52);
        }
        selectAllAttrButton.setEnabled(full52);
        selectNoneAttrButton.setEnabled(full52);
        invertAttrButton.setEnabled(full52);
        attributeVersionHintLabel.setVisible(!full52);

        mirrorAxisCombo.setEnabled(full52);
        mirrorVersionHintLabel.setVisible(!full52);
        updateMirrorSubControlsEnabled();
    }

    private void updateMirrorSubControlsEnabled() {
        final boolean full52 = snapshot.capabilities().supportsSelectiveAttributesAndMirror();
        final MirrorAxis axis = (MirrorAxis) mirrorAxisCombo.getSelectedItem();
        final boolean mirrorActive = full52 && axis != null && axis != MirrorAxis.NONE;
        axisPositionSpinner.setEnabled(mirrorActive);
        adjustPointOrderCheck.setEnabled(mirrorActive);
        reflectAngleCheck.setEnabled(mirrorActive);
    }

    private void updateHeader() {
        final ShapePasteCapabilities caps = snapshot.capabilities();
        final String modelDisplay = snapshot.modelName().isBlank() ? snapshot.modelId() : snapshot.modelName();
        final String versionDisplay =
                caps.cubismVersion().isBlank() ? text.apply("workbench.version.unknown") : caps.cubismVersion();
        modelInfoLabel.setText(MessageFormat.format(
                text.apply("workbench.header.modelInfo"),
                modelDisplay,
                snapshot.objects().size()));

        final String tierKey = caps.supportsPartAndAliasObjects()
                ? "workbench.badge.tier53"
                : (caps.supportsSelectiveAttributesAndMirror() ? "workbench.badge.tier52" : "workbench.badge.tier50");
        versionBadgeLabel.setText(MessageFormat.format(text.apply(tierKey), versionDisplay));
        if (caps.supportsSelectiveAttributesAndMirror()) {
            versionBadgeLabel.setForeground(TurboismThemeTokens.textMuted());
        } else {
            versionBadgeLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        }

        if (modelUnavailable) {
            staleBadgeLabel.setText(text.apply("workbench.badge.unavailable"));
            staleBadgeLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
            staleBadgeLabel.setVisible(true);
        } else if (stale) {
            staleBadgeLabel.setText(text.apply("workbench.badge.stale"));
            staleBadgeLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
            staleBadgeLabel.setVisible(true);
        } else {
            staleBadgeLabel.setVisible(false);
        }
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        // Top section: Header + Preset Bar
        final JPanel topStack = new JPanel(new BorderLayout(0, 8));
        topStack.setOpaque(false);
        topStack.add(buildHeaderBar(), BorderLayout.NORTH);
        topStack.add(buildPresetBar(), BorderLayout.SOUTH);
        root.add(topStack, BorderLayout.NORTH);

        // Center: Left (Source + Target) | Right (11 Attributes + Mirror + Blend)
        final JPanel objectsColumn = buildObjectsColumn();
        objectsColumn.setPreferredSize(new Dimension(490, 560));
        final JScrollPane optionsScroll = new JScrollPane(buildOptionsColumn());
        optionsScroll.setPreferredSize(new Dimension(620, 560));
        optionsScroll.setBorder(BorderFactory.createEmptyBorder());
        final JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, objectsColumn, optionsScroll);
        mainSplit.setResizeWeight(0.43);
        mainSplit.setDividerLocation(495);
        mainSplit.setBorder(BorderFactory.createEmptyBorder());
        root.add(mainSplit, BorderLayout.CENTER);

        // Footer: Inline Status Banner + Primary Apply Button
        root.add(buildFooterBar(), BorderLayout.SOUTH);
        setContentPane(root);
    }

    private JPanel buildHeaderBar() {
        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);

        final JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        modelInfoLabel.setFont(modelInfoLabel.getFont().deriveFont(Font.BOLD));
        left.add(modelInfoLabel);
        left.add(versionBadgeLabel);
        left.add(staleBadgeLabel);

        header.add(left, BorderLayout.CENTER);
        header.add(refreshButton, BorderLayout.EAST);
        return header;
    }

    private JPanel buildPresetBar() {
        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createTitledBorder(text.apply("preset.section.title")));
        bar.add(new JLabel(text.apply("preset.label.active")));
        bar.add(presetCombo);
        bar.add(savePresetButton);
        bar.add(renamePresetButton);
        bar.add(deletePresetButton);
        return bar;
    }

    private JPanel buildObjectsColumn() {
        final JPanel col = new JPanel(new GridBagLayout());
        col.setOpaque(false);
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.BOTH;

        // Source Snapshot Card
        final JPanel sourceCard = new JPanel(new BorderLayout(6, 6));
        sourceCard.setOpaque(false);
        sourceCard.setBorder(BorderFactory.createTitledBorder(text.apply("source.section.title")));

        final JPanel sourceTop = new JPanel(new BorderLayout(4, 4));
        sourceTop.setOpaque(false);
        sourceTop.add(sourceSelector, BorderLayout.CENTER);

        final JPanel captureButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        captureButtons.setOpaque(false);
        captureButtons.add(captureSelectedButton);
        captureButtons.add(captureListButton);
        captureButtons.add(releaseSessionButton);
        sourceTop.add(captureButtons, BorderLayout.SOUTH);

        final JPanel sessionArea = new JPanel(new BorderLayout(4, 4));
        sessionArea.setOpaque(false);
        sessionArea.add(sessionSummaryLabel, BorderLayout.NORTH);
        final JScrollPane tableScroll = new JScrollPane(capturedTable);
        tableScroll.setPreferredSize(new Dimension(320, 100));
        sessionArea.add(tableScroll, BorderLayout.CENTER);

        sourceCard.add(sourceTop, BorderLayout.NORTH);
        sourceCard.add(sessionArea, BorderLayout.CENTER);

        gbc.gridy = 0;
        gbc.weighty = 0.62;
        gbc.insets = new Insets(0, 0, 8, 6);
        col.add(sourceCard, gbc);

        // Target Selection Card
        final JPanel targetCard = new JPanel(new BorderLayout(6, 6));
        targetCard.setOpaque(false);
        targetCard.setBorder(BorderFactory.createTitledBorder(text.apply("target.section.title")));
        targetCard.add(targetSelector, BorderLayout.CENTER);

        gbc.gridy = 1;
        gbc.weighty = 0.38;
        gbc.insets = new Insets(0, 0, 0, 6);
        col.add(targetCard, gbc);
        return col;
    }

    private JPanel buildOptionsColumn() {
        final JPanel col = new JPanel(new GridBagLayout());
        col.setOpaque(false);
        col.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;

        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 8, 0);
        col.add(buildAttributesCard(), gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 8, 0);
        col.add(buildMirrorCard(), gbc);

        gbc.gridy = 2;
        gbc.insets = new Insets(0, 0, 0, 0);
        col.add(buildBlendCard(), gbc);

        gbc.gridy = 3;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        final JPanel filler = new JPanel();
        filler.setOpaque(false);
        col.add(filler, gbc);
        return col;
    }

    private JPanel buildAttributesCard() {
        final JPanel card = new JPanel(new BorderLayout(6, 6));
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.section.title")));

        final JPanel top = new JPanel(new BorderLayout(4, 4));
        top.setOpaque(false);
        attributeVersionHintLabel.setText(
                "<html><body style='width:460px'>" + text.apply("gating.requires52.attributes") + "</body></html>");
        attributeVersionHintLabel.setForeground(
                TurboismThemeTokens.warningBanner().foreground());
        attributeVersionHintLabel.setVisible(false);
        top.add(attributeVersionHintLabel, BorderLayout.NORTH);

        final JPanel quickButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        quickButtons.setOpaque(false);
        quickButtons.add(selectAllAttrButton);
        quickButtons.add(selectNoneAttrButton);
        quickButtons.add(invertAttrButton);
        top.add(quickButtons, BorderLayout.SOUTH);
        card.add(top, BorderLayout.NORTH);

        final JPanel groups = new JPanel(new GridBagLayout());
        groups.setOpaque(false);
        final GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(2, 0, 4, 0);

        // Group 1: General Geometry & Appearance (5)
        final JPanel generalGroup = new JPanel(new GridLayout(0, 3, 6, 2));
        generalGroup.setOpaque(false);
        generalGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.general")));
        generalGroup.add(attrPositions);
        generalGroup.add(attrOpacity);
        generalGroup.add(attrDrawOrder);
        generalGroup.add(attrMultiplyColor);
        generalGroup.add(attrScreenColor);
        g.gridy = 0;
        groups.add(generalGroup, g);

        // Group 2: Rotation Deformer (2)
        final JPanel rotationGroup = new JPanel(new GridLayout(0, 2, 6, 2));
        rotationGroup.setOpaque(false);
        rotationGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.rotation")));
        rotationGroup.add(attrRotationAngle);
        rotationGroup.add(attrRotationScale);
        g.gridy = 1;
        groups.add(rotationGroup, g);

        // Group 3: ArtPath Stroke (4)
        final JPanel artPathGroup = new JPanel(new GridLayout(0, 2, 6, 2));
        artPathGroup.setOpaque(false);
        artPathGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.artPath")));
        artPathGroup.add(attrArtPathWidth);
        artPathGroup.add(attrArtPathColor);
        artPathGroup.add(attrArtPathOpacity);
        artPathGroup.add(attrArtPathCorner);
        g.gridy = 2;
        groups.add(artPathGroup, g);

        card.add(groups, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildMirrorCard() {
        final JPanel card = new JPanel(new GridBagLayout());
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("mirror.section.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;

        mirrorVersionHintLabel.setText(
                "<html><body style='width:460px'>" + text.apply("gating.requires52.mirror") + "</body></html>");
        mirrorVersionHintLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        mirrorVersionHintLabel.setVisible(false);
        g.gridx = 0;
        g.gridy = 0;
        g.gridwidth = 4;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(mirrorVersionHintLabel, g);

        g.gridwidth = 1;
        g.gridy = 1;
        g.gridx = 0;
        g.fill = GridBagConstraints.NONE;
        card.add(new JLabel(text.apply("mirror.label.axis")), g);

        g.gridx = 1;
        g.weightx = 0.5;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(mirrorAxisCombo, g);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        card.add(new JLabel(text.apply("mirror.label.axisPosition")), g);

        g.gridx = 3;
        g.weightx = 0.5;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(axisPositionSpinner, g);

        g.gridy = 2;
        g.gridx = 0;
        g.gridwidth = 2;
        card.add(adjustPointOrderCheck, g);

        g.gridx = 2;
        g.gridwidth = 2;
        card.add(reflectAngleCheck, g);
        return card;
    }

    private JPanel buildBlendCard() {
        final JPanel card = new JPanel(new GridBagLayout());
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("blend.section.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;

        g.gridx = 0;
        g.gridy = 0;
        card.add(new JLabel(text.apply("blend.label.weight")), g);

        g.gridx = 1;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(blendWeightSlider, g);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        blendWeightSpinner.setPreferredSize(new Dimension(76, 26));
        card.add(blendWeightSpinner, g);

        g.gridx = 0;
        g.gridy = 1;
        g.gridwidth = 3;
        card.add(overwriteKeyformCheck, g);

        final JPanel hostRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        hostRow.setOpaque(false);
        hostRow.add(readHostSettingsButton);
        hostRow.add(syncHostSettingsButton);
        g.gridy = 2;
        card.add(hostRow, g);
        return card;
    }

    private JPanel buildFooterBar() {
        final JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.setOpaque(false);
        footer.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        footer.add(statusLabel, BorderLayout.CENTER);
        footer.add(applyPasteButton, BorderLayout.EAST);
        return footer;
    }

    private void runInMutationScope(final Runnable action) {
        if (mutationScope != null) {
            mutationScope.accept(action);
        } else {
            action.run();
        }
    }

    private String formatPresetDisplayName(final ShapePastePreset preset) {
        return preset.builtIn() ? text.apply(preset.name()) : preset.name();
    }

    private void setStatusInfo(final String message) {
        statusLabel.setForeground(TurboismThemeTokens.textPrimary());
        statusLabel.setText(message);
    }

    private void setStatusWarning(final String message) {
        statusLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        statusLabel.setText(message);
    }

    private void setStatusError(final String message) {
        statusLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        statusLabel.setText(message);
    }
}
