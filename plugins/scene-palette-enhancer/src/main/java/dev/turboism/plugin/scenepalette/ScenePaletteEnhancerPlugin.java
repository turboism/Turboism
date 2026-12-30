package dev.turboism.plugin.scenepalette;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableItemOrderEvent;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.JOptionPane;

/** Scene palette sorting, manual-order workflow, and cyclic loop phase-offset dialog. */
public final class ScenePaletteEnhancerPlugin implements TurboismPlugin {

    static final String LOOP_PHASE_OFFSET_ACTION_ID = "dev.turboism.plugin.scene-palette-enhancer.loop-phase-offset";
    private static final int MENU_ORDER = 145;
    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object windowLock = new Object();
    private final AtomicLong generation = new AtomicLong();

    private PluginContext context;
    private UiScheduler cachedUiScheduler;
    private SceneTableSorter sorter;
    private Registration actionRegistration;
    private Registration menuRegistration;
    private LoopPhaseOffsetDialog activeDialog;

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.cachedUiScheduler = findOptional(UiScheduler.class).orElse(null);
    }

    @Override
    public void enable() {
        if (context == null) {
            throw new IllegalStateException("Scene Palette Enhancer must be initialized before enable.");
        }
        disable();
        final long currentGen = generation.incrementAndGet();
        sorter = new SceneTableSorter(context.services().require(SceneTableService.class));
        registerLoopPhaseOffsetUi(currentGen);
    }

    /**
     * Forwards a scene-table header click to the active palette sorter.
     *
     * @param event scene-table header click event
     */
    @SubscribeEvent
    public void onHeaderClick(final SceneTableHeaderClickEvent event) {
        if (sorter != null) {
            sorter.onHeaderClick(event.click());
        }
    }

    /**
     * Forwards the latest scene-table snapshot to the active palette sorter.
     *
     * @param event scene-table snapshot event
     */
    @SubscribeEvent
    public void onSnapshot(final SceneTableSnapshotEvent event) {
        if (sorter != null) {
            sorter.onSnapshot(event.snapshot());
        }
    }

    /**
     * Forwards a scene-table order change to the active palette sorter.
     *
     * @param event scene-table item order change event
     */
    @SubscribeEvent
    public void onItemOrderChanged(final SceneTableItemOrderEvent event) {
        if (sorter != null) {
            sorter.onItemOrderChanged(event.change());
        }
    }

    @Override
    public void disable() {
        final LoopPhaseOffsetDialog dialogToDispose;
        final Registration actionToClose;
        final Registration menuToClose;
        synchronized (windowLock) {
            generation.incrementAndGet();
            dialogToDispose = activeDialog;
            activeDialog = null;
            actionToClose = actionRegistration;
            actionRegistration = null;
            menuToClose = menuRegistration;
            menuRegistration = null;
        }
        if (menuToClose != null) {
            menuToClose.close();
        }
        if (actionToClose != null) {
            actionToClose.close();
        }
        if (dialogToDispose != null) {
            final UiScheduler scheduler = cachedUiScheduler;
            if (scheduler != null) {
                scheduler.runUiTeardown(dialogToDispose::dispose, TEARDOWN_TIMEOUT);
            } else {
                dialogToDispose.dispose();
            }
        }
        if (sorter != null) {
            sorter.close();
            sorter = null;
        }
    }

    @Override
    public void shutdown() {
        disable();
        context = null;
    }

    private void registerLoopPhaseOffsetUi(final long enabledGeneration) {
        final Optional<ActionRegistry> actions = findOptional(ActionRegistry.class);
        final Optional<MenuRegistry> menus = findOptional(MenuRegistry.class);
        final Optional<UiScheduler> schedulerOpt =
                cachedUiScheduler != null ? Optional.of(cachedUiScheduler) : findOptional(UiScheduler.class);
        if (actions.isEmpty() || menus.isEmpty() || schedulerOpt.isEmpty()) {
            return;
        }
        final UiScheduler scheduler = schedulerOpt.get();
        cachedUiScheduler = scheduler;
        final String actionLabel = text("phaseOffset.action.label");
        final Registration actReg = actions.get().register(LOOP_PHASE_OFFSET_ACTION_ID, new ActionRegistry.Action() {
            @Override
            public String id() {
                return LOOP_PHASE_OFFSET_ACTION_ID;
            }

            @Override
            public String label() {
                return actionLabel;
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> scheduler.runOnUiThread(() -> openDialog(enabledGeneration));
            }
        });
        final Registration menuReg = menus.get()
                .contribute(MenuRegistry.MenuContribution.of(
                        "Turboism/" + actionLabel, LOOP_PHASE_OFFSET_ACTION_ID, MENU_ORDER));
        synchronized (windowLock) {
            if (generation.get() != enabledGeneration) {
                menuReg.close();
                actReg.close();
                return;
            }
            actionRegistration = actReg;
            menuRegistration = menuReg;
        }
    }

    private void openDialog(final long expectedGeneration) {
        if (generation.get() != expectedGeneration || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final LoopPhaseOffsetDialog existing;
        synchronized (windowLock) {
            existing = activeDialog;
        }
        final Optional<AnimationScene> sceneOpt = resolveActiveAnimationScene();
        if (existing != null && existing.isDisplayable()) {
            if (sceneOpt.isEmpty()) {
                JOptionPane.showMessageDialog(
                        existing,
                        text("phaseOffset.error.noActiveScene"),
                        text("phaseOffset.dialog.title"),
                        JOptionPane.INFORMATION_MESSAGE);
                synchronized (windowLock) {
                    if (activeDialog == existing) {
                        activeDialog = null;
                    }
                }
                existing.dispose();
                return;
            }
            final AnimationScene activeScene = sceneOpt.get();
            if (!Objects.equals(existing.boundSceneGuid(), activeScene.guid())) {
                existing.rebindScene(activeScene);
            }
            existing.toFront();
            existing.requestFocus();
            return;
        }
        if (sceneOpt.isEmpty()) {
            JOptionPane.showMessageDialog(
                    null,
                    text("phaseOffset.error.noActiveScene"),
                    text("phaseOffset.dialog.title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final LoopPhaseOffsetDialog dialog =
                new LoopPhaseOffsetDialog(null, sceneOpt.get(), this::text, this::resolveActiveAnimationScene, () -> {
                    synchronized (windowLock) {
                        if (activeDialog != null && !activeDialog.isDisplayable()) {
                            activeDialog = null;
                        }
                    }
                });
        synchronized (windowLock) {
            if (generation.get() != expectedGeneration) {
                dialog.dispose();
                return;
            }
            activeDialog = dialog;
        }
        dialog.setVisible(true);
    }

    LoopPhaseOffsetDialog activeDialogForTest() {
        synchronized (windowLock) {
            return activeDialog;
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
}
