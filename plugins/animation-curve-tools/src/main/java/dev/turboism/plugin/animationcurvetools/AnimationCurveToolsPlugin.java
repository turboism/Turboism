package dev.turboism.plugin.animationcurvetools;

import dev.turboism.plugin.animationcurvetools.domain.FavoriteEasingPresetStore;
import dev.turboism.plugin.animationcurvetools.ui.AnimationCurveWorkbenchDialog;
import dev.turboism.plugin.animationcurvetools.ui.EasingRefinementPanel;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.WindowConstants;

/**
 * First-party Animation Curve Tools &amp; Retime Workbench plugin.
 *
 * <p>Exposes cubic-Bezier easing presets with favorites, Bezier handle tidying, destructive
 * frame-step baking, curve-preserving cross-track keyframe paste, and multi-track selection
 * retiming through a purely event-driven, non-modal Swing workbench.</p>
 */
public final class AnimationCurveToolsPlugin implements TurboismPlugin {

    /** Action ID opening the main Animation Curve &amp; Retime Workbench. */
    public static final String OPEN_WORKBENCH_ACTION_ID = "dev.turboism.plugin.animation-curve-tools.open-workbench";
    /** Action ID opening the workbench on the Cross-Track Curve Paste tab. */
    public static final String OPEN_CURVE_PASTE_ACTION_ID =
            "dev.turboism.plugin.animation-curve-tools.open-bezier-paste";
    /** Action ID opening the workbench on the Multi-Track Selection Retime tab. */
    public static final String OPEN_SELECTION_RETIME_ACTION_ID =
            "dev.turboism.plugin.animation-curve-tools.open-selection-retime";
    /** Action ID opening the workbench focused on Handle Tidying. */
    public static final String QUICK_TIDY_HANDLES_ACTION_ID =
            "dev.turboism.plugin.animation-curve-tools.quick-tidy-handles";
    /** Action ID opening the workbench on the Effect Bake (LipSync &amp; EyeBlink) tab. */
    public static final String OPEN_EFFECT_BAKE_ACTION_ID =
            "dev.turboism.plugin.animation-curve-tools.open-effect-bake";
    /** Action ID opening the workbench on the Parameter Bookmarks tab. */
    public static final String OPEN_PARAMETER_BOOKMARKS_ACTION_ID =
            "dev.turboism.plugin.animation-curve-tools.open-parameter-bookmarks";

    private static final int MENU_ORDER_WORKBENCH = 146;
    private static final int MENU_ORDER_PASTE = 147;
    private static final int MENU_ORDER_RETIME = 148;
    private static final int MENU_ORDER_EFFECT_BAKE = 149;
    private static final int MENU_ORDER_BOOKMARKS = 150;
    private static final String NO_SCENE_ESCAPE_ACTION_KEY = "closeNoActiveSceneDialog";
    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object windowLock = new Object();
    private final AtomicLong generation = new AtomicLong();

    private PluginContext context;
    private UiScheduler cachedUiScheduler;
    private FavoriteEasingPresetStore favoriteStore;
    private final List<Registration> registrations = new ArrayList<>();
    private AnimationCurveWorkbenchDialog activeDialog;

    /** Creates the Animation Curve Tools plugin instance. */
    public AnimationCurveToolsPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.cachedUiScheduler = findOptional(UiScheduler.class).orElse(null);
        final PluginStorage storage = findOptional(PluginStorage.class).orElse(null);
        final PluginLogger logger = safeLogger(context);
        this.favoriteStore = new FavoriteEasingPresetStore(storage, logger);
    }

    @Override
    public void enable() {
        if (context == null) {
            throw new IllegalStateException("Animation Curve Tools must be initialized before enable.");
        }
        disable();
        final long currentGen = generation.incrementAndGet();
        registerActionsAndMenus(currentGen);
        if (favoriteStore != null) {
            favoriteStore.loadAsync().thenAccept(ignored -> {
                final UiScheduler scheduler = cachedUiScheduler;
                if (scheduler != null) {
                    scheduler.runOnUiThread(() -> refreshFavoritesOnEdt(currentGen));
                }
            });
        }
    }

    /**
     * Marks the open workbench stale when Undo/Redo or timeline transactions settle.
     *
     * @param event history lifecycle after event
     */
    @SubscribeEvent
    public void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        scheduleSceneSync(false);
    }

    /**
     * Rebinds or marks the open workbench when the active project document changes.
     *
     * @param event project document lifecycle after event
     */
    @SubscribeEvent
    public void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        final boolean shouldRebind = event.operation() == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE
                || event.operation() == ProjectDocumentLifecycleEvent.Operation.OPEN
                || event.operation() == ProjectDocumentLifecycleEvent.Operation.CREATE;
        scheduleSceneSync(shouldRebind);
    }

    /**
     * Marks the open workbench stale when animation model resources or resource trees mutate.
     *
     * @param event animation resource lifecycle after event
     */
    @SubscribeEvent
    public void onAnimationResourceAfter(final AnimationResourceLifecycleEvent.After event) {
        scheduleSceneSync(false);
    }

    /**
     * Marks the open workbench stale when parameter bookmarks mutate externally.
     *
     * @param event animation parameter bookmark lifecycle after event
     */
    @SubscribeEvent
    public void onAnimationParameterBookmarkAfter(final AnimationParameterBookmarkLifecycleEvent.After event) {
        scheduleSceneSync(false);
    }

    @Override
    public void disable() {
        final AnimationCurveWorkbenchDialog dialogToDispose;
        final List<Registration> toClose;
        synchronized (windowLock) {
            generation.incrementAndGet();
            dialogToDispose = activeDialog;
            activeDialog = null;
            toClose = List.copyOf(registrations);
            registrations.clear();
        }
        for (final Registration reg : toClose) {
            reg.close();
        }
        if (dialogToDispose != null) {
            final UiScheduler scheduler = cachedUiScheduler;
            if (scheduler != null) {
                scheduler.runUiTeardown(dialogToDispose::dispose, TEARDOWN_TIMEOUT);
            } else {
                dialogToDispose.dispose();
            }
        }
    }

    @Override
    public void shutdown() {
        disable();
        context = null;
    }

    /**
     * Returns the currently active dialog instance for lifecycle testing.
     *
     * @return active dialog, or {@code null}
     */
    AnimationCurveWorkbenchDialog activeDialogForTest() {
        synchronized (windowLock) {
            return activeDialog;
        }
    }

    private void registerActionsAndMenus(final long enabledGeneration) {
        final Optional<ActionRegistry> actionsOpt = findOptional(ActionRegistry.class);
        final Optional<MenuRegistry> menusOpt = findOptional(MenuRegistry.class);
        final Optional<UiScheduler> schedulerOpt =
                cachedUiScheduler != null ? Optional.of(cachedUiScheduler) : findOptional(UiScheduler.class);
        if (actionsOpt.isEmpty() || schedulerOpt.isEmpty()) {
            return;
        }
        final ActionRegistry actions = actionsOpt.get();
        final UiScheduler scheduler = schedulerOpt.get();
        cachedUiScheduler = scheduler;

        final List<Registration> created = new ArrayList<>();
        final String workbenchLabel = text("action.openWorkbench.label");
        final String pasteLabel = text("action.openPaste.label");
        final String retimeLabel = text("action.openRetime.label");
        final String tidyLabel = text("action.quickTidy.label");
        final String effectBakeLabel = text("action.openEffectBake.label");
        final String bookmarksLabel = text("action.openBookmarks.label");

        created.add(registerAction(
                actions,
                OPEN_WORKBENCH_ACTION_ID,
                workbenchLabel,
                () -> scheduler.runOnUiThread(() ->
                        openWorkbench(enabledGeneration, AnimationCurveWorkbenchDialog.TAB_EASING_REFINEMENT, null))));
        created.add(registerAction(
                actions,
                OPEN_CURVE_PASTE_ACTION_ID,
                pasteLabel,
                () -> scheduler.runOnUiThread(
                        () -> openWorkbench(enabledGeneration, AnimationCurveWorkbenchDialog.TAB_CURVE_PASTE, null))));
        created.add(registerAction(
                actions,
                OPEN_SELECTION_RETIME_ACTION_ID,
                retimeLabel,
                () -> scheduler.runOnUiThread(() ->
                        openWorkbench(enabledGeneration, AnimationCurveWorkbenchDialog.TAB_SELECTION_RETIME, null))));
        created.add(registerAction(
                actions,
                QUICK_TIDY_HANDLES_ACTION_ID,
                tidyLabel,
                () -> scheduler.runOnUiThread(() -> openWorkbench(
                        enabledGeneration,
                        AnimationCurveWorkbenchDialog.TAB_EASING_REFINEMENT,
                        EasingRefinementPanel.OperationMode.TIDY_HANDLES))));
        created.add(registerAction(
                actions,
                OPEN_EFFECT_BAKE_ACTION_ID,
                effectBakeLabel,
                () -> scheduler.runOnUiThread(
                        () -> openWorkbench(enabledGeneration, AnimationCurveWorkbenchDialog.TAB_EFFECT_BAKE, null))));
        created.add(registerAction(
                actions,
                OPEN_PARAMETER_BOOKMARKS_ACTION_ID,
                bookmarksLabel,
                () -> scheduler.runOnUiThread(() -> openWorkbench(
                        enabledGeneration, AnimationCurveWorkbenchDialog.TAB_PARAMETER_BOOKMARKS, null))));

        if (menusOpt.isPresent()) {
            final MenuRegistry menus = menusOpt.get();
            final String submenu = text("menu.turboism.group");
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + workbenchLabel, OPEN_WORKBENCH_ACTION_ID, MENU_ORDER_WORKBENCH)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + submenu + "/" + pasteLabel, OPEN_CURVE_PASTE_ACTION_ID, MENU_ORDER_PASTE)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + submenu + "/" + retimeLabel, OPEN_SELECTION_RETIME_ACTION_ID, MENU_ORDER_RETIME)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + submenu + "/" + effectBakeLabel,
                    OPEN_EFFECT_BAKE_ACTION_ID,
                    MENU_ORDER_EFFECT_BAKE)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + submenu + "/" + bookmarksLabel,
                    OPEN_PARAMETER_BOOKMARKS_ACTION_ID,
                    MENU_ORDER_BOOKMARKS)));
        }

        synchronized (windowLock) {
            if (generation.get() != enabledGeneration) {
                for (final Registration reg : created) {
                    reg.close();
                }
                return;
            }
            registrations.addAll(created);
        }
    }

    private static Registration registerAction(
            final ActionRegistry registry, final String id, final String label, final Runnable callback) {
        return registry.register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> callback.run();
            }
        });
    }

    private void openWorkbench(
            final long expectedGeneration,
            final int initialTab,
            final EasingRefinementPanel.OperationMode initialMode) {
        if (generation.get() != expectedGeneration || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final AnimationCurveWorkbenchDialog existing;
        synchronized (windowLock) {
            existing = activeDialog;
        }
        final Optional<AnimationScene> sceneOpt = resolveActiveAnimationScene();
        if (existing != null && existing.isDisplayable()) {
            if (sceneOpt.isEmpty()) {
                showNoActiveSceneDialog(existing);
                synchronized (windowLock) {
                    if (activeDialog == existing) {
                        activeDialog = null;
                    }
                }
                existing.dispose();
                return;
            }
            final AnimationScene activeScene = sceneOpt.get();
            if (existing.isSceneUnavailable() || !Objects.equals(existing.boundSceneGuid(), activeScene.guid())) {
                existing.rebindScene(activeScene);
            }
            existing.selectTab(initialTab);
            if (initialMode != null) {
                existing.easingPanel().selectMode(initialMode);
            }
            existing.toFront();
            existing.requestFocus();
            return;
        }
        if (sceneOpt.isEmpty()) {
            showNoActiveSceneDialog(null);
            return;
        }
        final FavoriteEasingPresetStore store =
                favoriteStore != null ? favoriteStore : new FavoriteEasingPresetStore(null, null);
        final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                null,
                sceneOpt.get(),
                this::text,
                store,
                this::resolveActiveAnimationScene,
                this::resolveBookmarkService,
                () -> {
                    synchronized (windowLock) {
                        if (activeDialog != null && !activeDialog.isDisplayable()) {
                            activeDialog = null;
                        }
                    }
                });
        dialog.selectTab(initialTab);
        if (initialMode != null) {
            dialog.easingPanel().selectMode(initialMode);
        }
        synchronized (windowLock) {
            if (generation.get() != expectedGeneration) {
                dialog.dispose();
                return;
            }
            activeDialog = dialog;
        }
        dialog.setVisible(true);
    }

    private void showNoActiveSceneDialog(final Window owner) {
        final JDialog dialog = createNoActiveSceneDialog(owner);
        if (dialog != null) {
            dialog.setVisible(true);
        }
    }

    /**
     * Builds the themed modal notice dialog shown when no active animation scene is open.
     * Package-private for lifecycle and owner-binding verification tests.
     *
     * @param owner explicit owner window, or {@code null} to resolve via {@link TurboismWindowFactory#editorOwner()}
     * @return configured modal dialog, or {@code null} in a headless JVM
     */
    JDialog createNoActiveSceneDialog(final Window owner) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        final Window resolvedOwner = owner != null ? owner : TurboismWindowFactory.editorOwner();
        final JDialog dialog = TurboismWindowFactory.dialog(resolvedOwner, text("workbench.dialog.title"), true);
        if (dialog == null) {
            return null;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
        final JTextArea messageArea = new JTextArea(text("error.noActiveScene"));
        messageArea.setEditable(false);
        messageArea.setFocusable(false);
        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        messageArea.setBackground(warn.background());
        messageArea.setForeground(warn.foreground());
        messageArea.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        messageArea.setPreferredSize(new Dimension(380, 64));
        root.add(messageArea, BorderLayout.CENTER);

        final JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttonRow.setOpaque(false);
        final JButton okButton = new JButton(text("button.ok"));
        okButton.addActionListener(e -> dialog.dispose());
        buttonRow.add(okButton);
        root.add(buttonRow, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(okButton);
        SwingDialogShortcuts.installEscapeToDispose(dialog, NO_SCENE_ESCAPE_ACTION_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(resolvedOwner);
        return dialog;
    }

    private void scheduleSceneSync(final boolean rebindIfSwitched) {
        final long expectedGen = generation.get();
        final UiScheduler scheduler = cachedUiScheduler;
        if (scheduler == null || GraphicsEnvironment.isHeadless()) {
            return;
        }
        synchronized (windowLock) {
            if (activeDialog == null) {
                return;
            }
        }
        scheduler.runOnUiThread(() -> {
            if (generation.get() != expectedGen || GraphicsEnvironment.isHeadless()) {
                return;
            }
            final AnimationCurveWorkbenchDialog dialog;
            synchronized (windowLock) {
                dialog = activeDialog;
            }
            if (dialog == null || !dialog.isDisplayable()) {
                return;
            }
            if (rebindIfSwitched) {
                final Optional<AnimationScene> latest = resolveActiveAnimationScene();
                if (latest.isPresent()
                        && (dialog.isSceneUnavailable()
                                || !Objects.equals(
                                        dialog.boundSceneGuid(), latest.get().guid()))) {
                    dialog.rebindScene(latest.get());
                    return;
                }
            }
            dialog.markSceneStale();
        });
    }

    private void refreshFavoritesOnEdt(final long expectedGen) {
        if (generation.get() != expectedGen || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final AnimationCurveWorkbenchDialog dialog;
        synchronized (windowLock) {
            dialog = activeDialog;
        }
        if (dialog != null && dialog.isDisplayable()) {
            dialog.refreshFavorites();
        }
    }

    private Optional<AnimationScene> resolveActiveAnimationScene() {
        final Optional<CubismFacade> cubismOpt = findOptional(CubismFacade.class);
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final List<AnimationDocument> docs =
                    cubismOpt.get().model().active().animationDocuments();
            for (final AnimationDocument doc : docs) {
                final List<AnimationScene> scenes = doc.scenes();
                if (scenes.isEmpty()) {
                    continue;
                }
                final Optional<String> currentName = doc.currentSceneName();
                if (currentName.isPresent()) {
                    for (final AnimationScene candidate : scenes) {
                        if (currentName.get().equals(candidate.name())) {
                            return Optional.of(candidate);
                        }
                    }
                }
                return Optional.of(scenes.get(0));
            }
            return Optional.empty();
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    private Optional<AnimationParameterBookmarkService> resolveBookmarkService() {
        final Optional<CubismFacade> cubismOpt = findOptional(CubismFacade.class);
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final AnimationParameterBookmarkService service = cubismOpt.get().animationParameterBookmarks();
            if (service == null || service == AnimationParameterBookmarkService.unavailable()) {
                return Optional.empty();
            }
            return Optional.of(service);
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    private String text(final String key) {
        final PluginContext ctx = context;
        if (ctx == null) {
            return key;
        }
        try {
            return ctx.localization().text(key);
        } catch (AssertionError | RuntimeException ignored) {
            return key;
        }
    }

    private <T> Optional<T> findOptional(final Class<T> type) {
        final PluginContext ctx = context;
        if (ctx == null) {
            return Optional.empty();
        }
        try {
            return ctx.services().find(type);
        } catch (AssertionError | UnsupportedOperationException ignored) {
            return Optional.empty();
        }
    }

    private static PluginLogger safeLogger(final PluginContext ctx) {
        try {
            return ctx.logger();
        } catch (AssertionError | RuntimeException ignored) {
            return null;
        }
    }
}
