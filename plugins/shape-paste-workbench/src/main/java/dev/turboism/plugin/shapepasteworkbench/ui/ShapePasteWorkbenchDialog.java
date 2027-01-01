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
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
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
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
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
    private final transient ShapePastePresetBar presetBar;

    // Source & Target panels
    private final transient SearchableObjectListPanel sourceSelector;
    private final transient SearchableObjectListPanel targetSelector;
    private final transient JButton captureSelectedButton;
    private final transient JButton captureListButton;
    private final transient JButton releaseSessionButton;
    private final transient JLabel sessionSummaryLabel = new JLabel();
    private final transient DefaultTableModel capturedTableModel;
    private final transient JTable capturedTable;

    // Options panel (11-attribute filter, mirror, blend & host settings)
    private final transient ShapePasteOptionsPanel optionsPanel;

    // Footer status & apply button
    private final transient JLabel statusLabel = new JLabel();
    private final transient JButton applyPasteButton;

    private transient ShapePasteModelSnapshot snapshot;
    private transient boolean stale;
    private transient boolean modelUnavailable;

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

        presetBar = new ShapePastePresetBar(
                this,
                text,
                presetStore,
                storageResolver,
                this::applyPresetToControls,
                this::saveCurrentAsCustomPreset,
                this::setStatusInfo);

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

        optionsPanel = new ShapePasteOptionsPanel(text, this::readHostBlendSettings, this::syncHostBlendSettings);

        applyPasteButton = new JButton(text.apply("paste.button.apply"));
        applyPasteButton.addActionListener(e -> applyPasteNow());

        buildLayout();
        presetBar.reload(presetStore.lastUsedPreset().id());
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
            final String msg = ShapePasteErrorFormatter.formatException(ex, snapshot.capabilities(), text);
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
            optionsPanel.setBlendWeightValue(settings.blendWeight());
            optionsPanel.setOverwriteKeyform(settings.overwriteKeyform());
            setStatusInfo(MessageFormat.format(
                    text.apply("status.hostSettingsRead"),
                    String.format(Locale.ROOT, "%.2f", settings.blendWeight()),
                    settings.overwriteKeyform()));
            return Optional.of(settings);
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, snapshot.capabilities(), text);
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
        final boolean overwrite = optionsPanel.isOverwriteKeyform();
        final PasteBlendSettingsSnapshot[] holder = new PasteBlendSettingsSnapshot[1];
        try {
            runInMutationScope(() -> holder[0] = serviceOpt.get().updatePasteBlendSettings(overwrite, weight));
            final PasteBlendSettingsSnapshot updated = holder[0];
            if (updated != null) {
                optionsPanel.setBlendWeightValue(updated.blendWeight());
                optionsPanel.setOverwriteKeyform(updated.overwriteKeyform());
                setStatusInfo(MessageFormat.format(
                        text.apply("status.hostSettingsSynced"),
                        String.format(Locale.ROOT, "%.2f", updated.blendWeight()),
                        updated.overwriteKeyform()));
                return Optional.of(updated);
            }
            return Optional.empty();
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, snapshot.capabilities(), text);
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
                optionsPanel.isOverwriteKeyform(),
                effectiveFilter,
                effectiveMirror);

        final ShapeCopyPasteResult[] holder = new ShapeCopyPasteResult[1];
        try {
            runInMutationScope(() -> holder[0] = serviceOpt.get().blendPaste(request));
        } catch (final RuntimeException ex) {
            final String msg = ShapePasteErrorFormatter.formatException(ex, caps, text);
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
        return optionsPanel.currentAttributeFilter();
    }

    /**
     * Reads the current mirror paste configuration from the UI controls.
     *
     * @return mirror paste configuration
     */
    public ShapeMirrorPasteConfig currentMirrorConfig() {
        return optionsPanel.currentMirrorConfig();
    }

    /**
     * Returns the current blend weight in {@code [0.0, 1.0]}.
     *
     * @return blend weight
     */
    public float currentBlendWeight() {
        return optionsPanel.currentBlendWeight();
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
        presetBar.reload(presetId);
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
                optionsPanel.isOverwriteKeyform(),
                currentAttributeFilter(),
                currentMirrorConfig(),
                storageResolver.get());
        presetBar.reload(created.id());
        setStatusInfo(MessageFormat.format(text.apply("preset.status.saved"), created.name()));
        return created;
    }

    /**
     * Sets all 11 attribute checkboxes to {@code selected}.
     *
     * @param selected checked state
     */
    public void setAllAttributes(final boolean selected) {
        optionsPanel.setAllAttributes(selected);
    }

    /** Inverts all 11 attribute checkboxes. */
    public void invertAttributes() {
        optionsPanel.invertAttributes();
    }

    /**
     * Returns whether the 11-attribute filter checkboxes are enabled (for version-gating tests).
     *
     * @return {@code true} when attribute filter controls are enabled
     */
    public boolean areAttributeControlsEnabledForTest() {
        return optionsPanel.areAttributeControlsEnabled();
    }

    /**
     * Returns whether the mirror controls are enabled (for version-gating tests).
     *
     * @return {@code true} when mirror axis control is enabled
     */
    public boolean areMirrorControlsEnabledForTest() {
        return optionsPanel.areMirrorControlsEnabled();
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
        optionsPanel.setMirrorAxis(axis);
    }

    /**
     * Sets the blend weight programmatically (for tests).
     *
     * @param weight blend weight in {@code [0.0, 1.0]}
     */
    public void setBlendWeightForTest(final float weight) {
        optionsPanel.setBlendWeightValue(weight);
    }

    /**
     * Sets overwrite-keyform programmatically (for tests).
     *
     * @param overwrite overwrite flag
     */
    public void setOverwriteKeyformForTest(final boolean overwrite) {
        optionsPanel.setOverwriteKeyform(overwrite);
    }

    private void applyPresetToControls(final ShapePastePreset preset) {
        optionsPanel.applyPreset(preset);
    }

    private void applyCapabilityGating(final ShapePasteCapabilities caps) {
        optionsPanel.applyCapabilityGating(caps);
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
        topStack.add(presetBar, BorderLayout.SOUTH);
        root.add(topStack, BorderLayout.NORTH);

        // Center: Left (Source + Target) | Right (11 Attributes + Mirror + Blend)
        final JPanel objectsColumn = buildObjectsColumn();
        objectsColumn.setPreferredSize(new Dimension(490, 560));
        final JScrollPane optionsScroll = new JScrollPane(optionsPanel);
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
