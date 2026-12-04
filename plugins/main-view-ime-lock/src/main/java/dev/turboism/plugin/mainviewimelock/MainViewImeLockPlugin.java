package dev.turboism.plugin.mainviewimelock;

import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.UiScheduler;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Plugin entrypoint that locks IME composition to English while operating Cubism's main view.
 *
 * <p>Controls in Plugin Settings toggle the lock and switch scope strategies live without restarting.
 */
public final class MainViewImeLockPlugin implements TurboismPlugin {

    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object lifecycleLock = new Object();
    private final AtomicLong generation = new AtomicLong();

    private PluginContext context;
    private PluginLogger logger;
    private UiScheduler uiScheduler;
    private MainViewImeLockController controller;

    @Override
    public void init(final PluginContext pluginContext) {
        synchronized (lifecycleLock) {
            this.context = pluginContext;
            this.logger = pluginContext.logger();
            this.uiScheduler = pluginContext.uiScheduler();
        }
    }

    @Override
    public void enable() {
        final PluginContext activeContext;
        final UiScheduler scheduler;
        final MainViewImeLockController activeController;
        final long activeGeneration;
        synchronized (lifecycleLock) {
            activeContext = context;
            scheduler = uiScheduler;
            if (activeContext == null || scheduler == null) {
                return;
            }
            activeGeneration = generation.incrementAndGet();
            activeController = new MainViewImeLockController();
            controller = activeController;
        }

        final MainViewImeLockSettings settings = new MainViewImeLockSettings(
                activeContext,
                (enabled, scope) -> applyPolicy(scheduler, activeController, activeGeneration, enabled, scope));
        settings.enable(activeContext.localization());
        final boolean initialEnabled = settings.isEnabled();
        final MainViewImePolicy.Scope initialScope = settings.scope();
        activeContext.disposableScope().register(() -> teardownController(scheduler, activeController));
        applyPolicy(scheduler, activeController, activeGeneration, initialEnabled, initialScope);
        logger.info(
                "Main View IME Lock enabled (locked=" + initialEnabled + ", scope=" + initialScope.configValue() + ")");
    }

    @Override
    public void disable() {
        deactivate();
    }

    @Override
    public void shutdown() {
        deactivate();
    }

    private void applyPolicy(
            final UiScheduler scheduler,
            final MainViewImeLockController target,
            final long expectedGeneration,
            final boolean enabled,
            final MainViewImePolicy.Scope scope) {
        scheduler.runOnUiThread(() -> {
            if (generation.get() != expectedGeneration) {
                return;
            }
            target.applyPolicy(enabled, scope);
        });
    }

    private void deactivate() {
        final UiScheduler scheduler;
        final MainViewImeLockController previous;
        synchronized (lifecycleLock) {
            generation.incrementAndGet();
            scheduler = uiScheduler;
            previous = controller;
            controller = null;
        }
        if (scheduler != null && previous != null) {
            teardownController(scheduler, previous);
        }
    }

    private static void teardownController(final UiScheduler scheduler, final MainViewImeLockController target) {
        try {
            scheduler.runUiTeardown(target::close, TEARDOWN_TIMEOUT);
        } catch (IllegalStateException ignored) {
            // Scheduler is already closed during runtime shutdown.
        }
    }
}
