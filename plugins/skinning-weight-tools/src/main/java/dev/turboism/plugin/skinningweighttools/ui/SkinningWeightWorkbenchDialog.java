package dev.turboism.plugin.skinningweighttools.ui;

import dev.turboism.plugin.skinningweighttools.domain.SkinningCanvasOverlayCoordinator;
import dev.turboism.plugin.skinningweighttools.domain.SkinningCleanupPreset;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

/**
 * Purely event-driven, non-modal Swing/FlatLaf workbench dialog exposing cross-mesh Glue skinning
 * weight transfer and weight cleanup.
 */
public final class SkinningWeightWorkbenchDialog extends JDialog {

    /** Tab index for cross-mesh Weight Transfer. */
    public static final int TAB_WEIGHT_TRANSFER = 0;
    /** Tab index for Weight Cleanup. */
    public static final int TAB_WEIGHT_CLEANUP = 1;

    private static final long serialVersionUID = 1L;
    private static final String ESCAPE_ACTION_KEY = "closeSkinningWeightWorkbenchDialog";

    private final transient Function<String, String> text;
    private final transient Supplier<Optional<SkinningModelSnapshot>> snapshotResolver;
    private final transient SkinningCanvasOverlayCoordinator overlayCoordinator;

    private final transient JLabel modelInfoLabel = new JLabel();
    private final transient JLabel staleBadgeLabel = new JLabel();
    private final transient JButton refreshButton;
    private final transient JTabbedPane tabbedPane = new JTabbedPane();
    private final transient WeightTransferPanel transferPanel;
    private final transient WeightCleanupPanel cleanupPanel;

    private final transient AtomicLong snapshotEpoch = new AtomicLong();

    private transient SkinningModelSnapshot snapshot;
    private transient boolean stale;
    private transient boolean modelUnavailable;

    /**
     * Creates the non-modal Skinning Weight Workbench dialog.
     *
     * @param owner optional owner frame
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param snapshotResolver supplier resolving a fresh model snapshot on refresh
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param overlayCoordinator canvas overlay coordinator
     * @param logger optional plugin logger
     * @param onClosed callback invoked when the dialog closes
     */
    public SkinningWeightWorkbenchDialog(
            final Frame owner,
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningModelSnapshot>> snapshotResolver,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onClosed) {
        this(
                owner,
                initialSnapshot,
                text,
                selectionReader,
                snapshotResolver,
                serviceResolver,
                null,
                overlayCoordinator,
                logger,
                onClosed);
    }

    /**
     * Creates the non-modal Skinning Weight Workbench dialog with an on-demand single-target
     * vertex position resolver.
     *
     * @param owner optional owner frame
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param snapshotResolver supplier resolving a fresh model snapshot on refresh
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param targetPositionResolver optional lazy resolver for single-target unmatched vertex positions
     * @param overlayCoordinator canvas overlay coordinator
     * @param logger optional plugin logger
     * @param onClosed callback invoked when the dialog closes
     */
    public SkinningWeightWorkbenchDialog(
            final Frame owner,
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningModelSnapshot>> snapshotResolver,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onClosed) {
        this(
                owner,
                initialSnapshot,
                text,
                selectionReader,
                snapshotResolver,
                serviceResolver,
                targetPositionResolver,
                overlayCoordinator,
                logger,
                onClosed,
                null);
    }

    /**
     * Creates the non-modal Skinning Weight Workbench dialog with an on-demand single-target
     * vertex position resolver and an optional self-mutation scope wrapper.
     *
     * @param owner optional owner frame
     * @param initialSnapshot initial model snapshot
     * @param text localization function
     * @param selectionReader supplier returning currently selected ArtMesh IDs
     * @param snapshotResolver supplier resolving a fresh model snapshot on refresh
     * @param serviceResolver supplier resolving the active {@link SkinningWeightTransferService}
     * @param targetPositionResolver optional lazy resolver for single-target unmatched vertex positions
     * @param overlayCoordinator canvas overlay coordinator
     * @param logger optional plugin logger
     * @param onClosed callback invoked when the dialog closes
     * @param mutationScope optional scope wrapper around non-dry-run model mutations
     */
    public SkinningWeightWorkbenchDialog(
            final Frame owner,
            final SkinningModelSnapshot initialSnapshot,
            final Function<String, String> text,
            final Supplier<List<String>> selectionReader,
            final Supplier<Optional<SkinningModelSnapshot>> snapshotResolver,
            final Supplier<Optional<SkinningWeightTransferService>> serviceResolver,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver,
            final SkinningCanvasOverlayCoordinator overlayCoordinator,
            final PluginLogger logger,
            final Runnable onClosed,
            final Consumer<Runnable> mutationScope) {
        super(owner, text.apply("workbench.dialog.title"), false);
        this.snapshot = Objects.requireNonNull(initialSnapshot, "initialSnapshot");
        this.text = Objects.requireNonNull(text, "text");
        this.snapshotResolver = Objects.requireNonNull(snapshotResolver, "snapshotResolver");
        this.overlayCoordinator = Objects.requireNonNull(overlayCoordinator, "overlayCoordinator");

        TurboismWindowFactory.style(this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                overlayCoordinator.clearPreview();
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });

        refreshButton = new JButton(text.apply("workbench.button.refreshSnapshot"));
        refreshButton.addActionListener(e -> refreshFromActiveModel());

        this.transferPanel = new WeightTransferPanel(
                initialSnapshot,
                text,
                selectionReader,
                serviceResolver,
                targetPositionResolver,
                overlayCoordinator,
                logger,
                () -> refreshAfterMutation(TAB_WEIGHT_TRANSFER),
                mutationScope);
        this.cleanupPanel = new WeightCleanupPanel(
                initialSnapshot,
                text,
                selectionReader,
                serviceResolver,
                () -> refreshAfterMutation(TAB_WEIGHT_CLEANUP),
                mutationScope);

        buildLayout();
        updateHeader();
        bindEscapeKey();
        pack();
        setMinimumSize(new Dimension(880, 640));
        setSize(new Dimension(980, 740));
        setLocationRelativeTo(owner);
    }

    /**
     * Selects the active tab in the workbench.
     *
     * @param tabIndex {@link #TAB_WEIGHT_TRANSFER} or {@link #TAB_WEIGHT_CLEANUP}
     */
    public void selectTab(final int tabIndex) {
        if (tabIndex >= 0 && tabIndex < tabbedPane.getTabCount()) {
            tabbedPane.setSelectedIndex(tabIndex);
        }
    }

    /**
     * Returns the currently selected tab index.
     *
     * @return selected tab index
     */
    public int selectedTabIndex() {
        return tabbedPane.getSelectedIndex();
    }

    /**
     * Returns the Weight Transfer panel.
     *
     * @return transfer panel
     */
    public WeightTransferPanel transferPanel() {
        return transferPanel;
    }

    /**
     * Returns the Weight Cleanup panel.
     *
     * @return cleanup panel
     */
    public WeightCleanupPanel cleanupPanel() {
        return cleanupPanel;
    }

    /**
     * Selects the cleanup tab and pre-populates the specified preset.
     *
     * @param preset cleanup preset to prefill
     */
    public void openCleanupPreset(final SkinningCleanupPreset preset) {
        selectTab(TAB_WEIGHT_CLEANUP);
        cleanupPanel.applyPreset(preset);
    }

    /**
     * Returns the ID of the currently bound model snapshot.
     *
     * @return bound model ID
     */
    public String boundModelId() {
        return snapshot.modelId();
    }

    /**
     * Returns the monotonically increasing snapshot epoch counter incremented on each successful
     * snapshot rebind.
     *
     * @return current snapshot epoch
     */
    public long snapshotEpoch() {
        return snapshotEpoch.get();
    }

    /**
     * Marks the displayed snapshot stale and immediately clears any canvas overlay preview.
     */
    public void markModelStale() {
        this.stale = true;
        overlayCoordinator.invalidateGeometryCache();
        overlayCoordinator.clearPreview();
        updateStaleBadge();
    }

    /**
     * Marks the displayed snapshot stale only if {@link #snapshotEpoch()} still matches
     * {@code expectedEpoch}, ignoring asynchronous stale notifications queued before a newer
     * snapshot refresh.
     *
     * @param expectedEpoch snapshot epoch captured when the invalidation event arrived
     */
    public void markModelStaleIfEpochMatches(final long expectedEpoch) {
        if (snapshotEpoch.get() != expectedEpoch) {
            return;
        }
        markModelStale();
    }

    /**
     * Returns whether the dialog currently displays the stale-snapshot indicator.
     *
     * @return {@code true} if marked stale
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
     * Marks the active model unavailable, clears the overlay preview, and disables write actions.
     */
    public void markModelUnavailable() {
        this.stale = true;
        this.modelUnavailable = true;
        overlayCoordinator.invalidateGeometryCache();
        overlayCoordinator.clearPreview();
        transferPanel.setModelAvailable(false);
        cleanupPanel.setModelAvailable(false);
        updateStaleBadge();
    }

    /**
     * Reloads the latest active model snapshot from the host.
     */
    public void refreshFromActiveModel() {
        final Optional<SkinningModelSnapshot> latest = snapshotResolver.get();
        if (latest.isEmpty()) {
            markModelUnavailable();
            return;
        }
        rebindSnapshot(latest.get());
    }

    /**
     * Reloads the latest active model snapshot after an in-workbench commit, preserving the commit
     * summary and status bar text on {@code sourceTab} when the active model ID is unchanged.
     *
     * @param sourceTab tab index that triggered the commit ({@link #TAB_WEIGHT_TRANSFER} or
     *     {@link #TAB_WEIGHT_CLEANUP})
     */
    public void refreshAfterMutation(final int sourceTab) {
        final Optional<SkinningModelSnapshot> latest = snapshotResolver.get();
        if (latest.isEmpty()) {
            markModelUnavailable();
            return;
        }
        rebindSnapshot(latest.get(), sourceTab);
    }

    /**
     * Rebinds both tabs to {@code newSnapshot} and clears the stale indicator.
     *
     * @param newSnapshot fresh model snapshot
     */
    public void rebindSnapshot(final SkinningModelSnapshot newSnapshot) {
        rebindSnapshot(newSnapshot, -1);
    }

    private void rebindSnapshot(final SkinningModelSnapshot newSnapshot, final int preserveFeedbackTab) {
        Objects.requireNonNull(newSnapshot, "newSnapshot");
        final boolean modelSwitched = !Objects.equals(this.snapshot.modelId(), newSnapshot.modelId());
        this.snapshot = newSnapshot;
        this.stale = false;
        this.modelUnavailable = false;
        this.snapshotEpoch.incrementAndGet();
        overlayCoordinator.invalidateGeometryCache();
        overlayCoordinator.clearPreview();
        final boolean preserveTransferFeedback = !modelSwitched && preserveFeedbackTab == TAB_WEIGHT_TRANSFER;
        final boolean preserveCleanupFeedback = !modelSwitched && preserveFeedbackTab == TAB_WEIGHT_CLEANUP;
        transferPanel.bindSnapshot(newSnapshot, modelSwitched, preserveTransferFeedback);
        cleanupPanel.bindSnapshot(newSnapshot, preserveCleanupFeedback);
        updateHeader();
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        modelInfoLabel.setFont(modelInfoLabel.getFont().deriveFont(Font.BOLD));
        header.add(modelInfoLabel, BorderLayout.WEST);

        final JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightHeader.setOpaque(false);
        staleBadgeLabel.setOpaque(true);
        staleBadgeLabel.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        rightHeader.add(staleBadgeLabel);
        rightHeader.add(refreshButton);
        header.add(rightHeader, BorderLayout.EAST);

        tabbedPane.addTab(text.apply("workbench.tab.transfer"), transferPanel);
        tabbedPane.addTab(text.apply("workbench.tab.cleanup"), cleanupPanel);
        tabbedPane.addChangeListener(e -> {
            if (tabbedPane.getSelectedIndex() != TAB_WEIGHT_TRANSFER) {
                overlayCoordinator.clearPreview();
            }
        });

        root.add(header, BorderLayout.NORTH);
        root.add(tabbedPane, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void updateHeader() {
        modelInfoLabel.setText(MessageFormat.format(
                text.apply("workbench.header.modelInfo"),
                snapshot.modelName(),
                snapshot.artMeshes().size(),
                snapshot.glues().size()));
        updateStaleBadge();
    }

    private void updateStaleBadge() {
        if (modelUnavailable) {
            final TurboismThemeTokens.BannerColors err = TurboismThemeTokens.errorBanner();
            staleBadgeLabel.setBackground(err.background());
            staleBadgeLabel.setForeground(err.foreground());
            staleBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(err.border()), BorderFactory.createEmptyBorder(3, 8, 3, 8)));
            staleBadgeLabel.setText(text.apply("workbench.badge.unavailable"));
            staleBadgeLabel.setVisible(true);
        } else if (stale) {
            final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
            staleBadgeLabel.setBackground(warn.background());
            staleBadgeLabel.setForeground(warn.foreground());
            staleBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(3, 8, 3, 8)));
            staleBadgeLabel.setText(text.apply("workbench.badge.stale"));
            staleBadgeLabel.setVisible(true);
        } else {
            staleBadgeLabel.setVisible(false);
        }
    }

    private void bindEscapeKey() {
        SwingDialogShortcuts.installEscapeToDispose(this, ESCAPE_ACTION_KEY, this::dispose);
    }
}
