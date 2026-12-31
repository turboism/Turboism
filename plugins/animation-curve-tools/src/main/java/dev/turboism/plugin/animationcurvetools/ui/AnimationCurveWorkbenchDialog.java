package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.plugin.animationcurvetools.domain.FavoriteEasingPresetStore;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;

/**
 * Purely event-driven, non-modal Swing workbench dialog for animation curve easing presets,
 * handle tidying, frame-step baking, curve-preserving cross-track paste, and multi-track selection
 * retiming.
 */
public final class AnimationCurveWorkbenchDialog extends JDialog {

    /** Tab index for Easing Presets &amp; Curve Refinement. */
    public static final int TAB_EASING_REFINEMENT = 0;
    /** Tab index for Cross-Track Curve Paste. */
    public static final int TAB_CURVE_PASTE = 1;
    /** Tab index for Multi-Track Selection Retime. */
    public static final int TAB_SELECTION_RETIME = 2;

    private static final long serialVersionUID = 1L;
    private static final String ESCAPE_ACTION_KEY = "closeAnimationCurveWorkbenchDialog";

    private final transient Function<String, String> text;
    private final transient Supplier<Optional<AnimationScene>> sceneResolver;
    private final transient JLabel sceneInfoLabel = new JLabel();
    private final transient JLabel staleBadgeLabel = new JLabel();
    private final transient JButton refreshSceneButton;
    private final transient JTabbedPane tabbedPane = new JTabbedPane();
    private final transient EasingRefinementPanel easingPanel;
    private final transient CurvePastePanel pastePanel;
    private final transient SelectionRetimePanel retimePanel;

    private transient AnimationScene scene;
    private transient boolean stale;
    private transient boolean sceneUnavailable;

    /**
     * Creates the non-modal Animation Curve &amp; Retime Workbench dialog.
     *
     * @param owner optional owner frame
     * @param scene initial bound animation scene
     * @param text localization function
     * @param favoriteStore favorite easing preset store
     * @param sceneResolver supplier resolving the latest active {@link AnimationScene} on refresh
     * @param onClosed callback invoked when this dialog closes
     */
    public AnimationCurveWorkbenchDialog(
            final Frame owner,
            final AnimationScene scene,
            final Function<String, String> text,
            final FavoriteEasingPresetStore favoriteStore,
            final Supplier<Optional<AnimationScene>> sceneResolver,
            final Runnable onClosed) {
        super(owner, text.apply("workbench.dialog.title"), false);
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

        refreshSceneButton = new JButton(text.apply("workbench.button.refreshScene"));
        refreshSceneButton.addActionListener(e -> refreshFromActiveScene());

        final Runnable refreshAfterMutation = this::refreshFromActiveScene;
        this.easingPanel = new EasingRefinementPanel(scene, text, favoriteStore, refreshAfterMutation);
        this.pastePanel = new CurvePastePanel(scene, text, refreshAfterMutation);
        this.retimePanel = new SelectionRetimePanel(scene, text, refreshAfterMutation);

        buildLayout();
        updateSceneHeader();
        bindEscapeKey();
        pack();
        setMinimumSize(new Dimension(880, 620));
        setSize(new Dimension(960, 680));
        setLocationRelativeTo(owner);
    }

    /**
     * Returns the GUID of the currently bound {@link AnimationScene}.
     *
     * @return bound scene GUID
     */
    public String boundSceneGuid() {
        return scene.guid();
    }

    /**
     * Selects the active workbench tab.
     *
     * @param tabIndex one of {@link #TAB_EASING_REFINEMENT}, {@link #TAB_CURVE_PASTE}, or {@link #TAB_SELECTION_RETIME}
     */
    public void selectTab(final int tabIndex) {
        if (tabIndex >= 0 && tabIndex < tabbedPane.getTabCount()) {
            tabbedPane.setSelectedIndex(tabIndex);
        }
    }

    /**
     * Returns the currently selected tab index.
     *
     * @return active tab index
     */
    public int selectedTabIndex() {
        return tabbedPane.getSelectedIndex();
    }

    /**
     * Returns the Easing &amp; Curve Refinement panel.
     *
     * @return easing refinement panel
     */
    public EasingRefinementPanel easingPanel() {
        return easingPanel;
    }

    /**
     * Returns the Cross-Track Curve Paste panel.
     *
     * @return curve paste panel
     */
    public CurvePastePanel pastePanel() {
        return pastePanel;
    }

    /**
     * Returns the Multi-Track Selection Retime panel.
     *
     * @return selection retime panel
     */
    public SelectionRetimePanel retimePanel() {
        return retimePanel;
    }

    /**
     * Marks the displayed timeline snapshot as stale after an external history, document, or
     * resource lifecycle event.
     */
    public void markSceneStale() {
        this.stale = true;
        updateStaleBadge();
    }

    /**
     * Returns whether the dialog currently displays the stale-scene indicator.
     *
     * @return {@code true} if marked stale
     */
    public boolean isSceneStale() {
        return stale;
    }

    /**
     * Marks the workbench as having no active animation scene, keeping the stale state active,
     * displaying an unavailable-scene banner, and disabling write actions across all tabs until a
     * valid scene is rebound.
     */
    public void markSceneUnavailable() {
        this.stale = true;
        this.sceneUnavailable = true;
        updateStaleBadge();
        easingPanel.setSceneAvailable(false);
        pastePanel.setSceneAvailable(false);
        retimePanel.setSceneAvailable(false);
    }

    /**
     * Returns whether the dialog is currently in the no-active-scene unavailable state.
     *
     * @return {@code true} if no active scene is available
     */
    public boolean isSceneUnavailable() {
        return sceneUnavailable;
    }

    /**
     * Rebinds the workbench to {@code newScene}, refreshing all three tabs and clearing the stale
     * indicator.
     *
     * @param newScene active animation scene
     */
    public void rebindScene(final AnimationScene newScene) {
        Objects.requireNonNull(newScene, "newScene");
        final boolean differentScene = !Objects.equals(this.scene.guid(), newScene.guid());
        this.scene = newScene;
        this.stale = false;
        this.sceneUnavailable = false;
        updateSceneHeader();
        updateStaleBadge();
        easingPanel.setSceneAvailable(true);
        pastePanel.setSceneAvailable(true);
        retimePanel.setSceneAvailable(true);
        easingPanel.rebindScene(newScene, differentScene);
        pastePanel.rebindScene(newScene, differentScene);
        retimePanel.rebindScene(newScene, differentScene);
    }

    /**
     * Refreshes the workbench from the active scene resolver (or re-reads the currently bound scene
     * when no resolver is supplied). When the resolver returns empty, transitions the workbench
     * into an explicit unavailable state instead of silently falling back to the previous snapshot.
     */
    public void refreshFromActiveScene() {
        if (sceneResolver != null) {
            final Optional<AnimationScene> fresh = sceneResolver.get();
            if (fresh.isPresent()) {
                rebindScene(fresh.get());
            } else {
                markSceneUnavailable();
            }
            return;
        }
        rebindScene(scene);
    }

    /**
     * Refreshes the preset favorites grid after asynchronous storage load finishes.
     */
    public void refreshFavorites() {
        easingPanel.refreshFavoritesView();
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        final JPanel headerBar = new JPanel(new BorderLayout(8, 0));
        headerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(2, 2, 8, 2)));

        sceneInfoLabel.setFont(sceneInfoLabel.getFont().deriveFont(Font.BOLD, 13f));
        headerBar.add(sceneInfoLabel, BorderLayout.CENTER);

        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        headerRight.setOpaque(false);
        staleBadgeLabel.setVisible(false);
        headerRight.add(staleBadgeLabel);
        headerRight.add(refreshSceneButton);
        headerBar.add(headerRight, BorderLayout.EAST);

        tabbedPane.addTab(text.apply("workbench.tab.easing"), easingPanel);
        tabbedPane.addTab(text.apply("workbench.tab.paste"), pastePanel);
        tabbedPane.addTab(text.apply("workbench.tab.retime"), retimePanel);

        root.add(headerBar, BorderLayout.NORTH);
        root.add(tabbedPane, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void updateSceneHeader() {
        sceneInfoLabel.setText(MessageFormat.format(
                text.apply("workbench.header.sceneInfo"),
                scene.name(),
                String.valueOf(scene.startFrame()),
                String.valueOf(scene.startFrame() + scene.durationFrames()),
                String.format(java.util.Locale.ROOT, "%.2f", scene.framesPerSecond())));
    }

    private void updateStaleBadge() {
        if (sceneUnavailable) {
            final TurboismThemeTokens.BannerColors err = TurboismThemeTokens.errorBanner();
            staleBadgeLabel.setText(text.apply("workbench.badge.noActiveScene"));
            staleBadgeLabel.setOpaque(true);
            staleBadgeLabel.setBackground(err.background());
            staleBadgeLabel.setForeground(err.foreground());
            staleBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(err.border()), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
            staleBadgeLabel.setVisible(true);
        } else if (stale) {
            final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
            staleBadgeLabel.setText(text.apply("workbench.badge.stale"));
            staleBadgeLabel.setOpaque(true);
            staleBadgeLabel.setBackground(warn.background());
            staleBadgeLabel.setForeground(warn.foreground());
            staleBadgeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
            staleBadgeLabel.setVisible(true);
        } else {
            staleBadgeLabel.setVisible(false);
        }
    }

    JLabel staleBadgeLabelForTest() {
        return staleBadgeLabel;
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
}
