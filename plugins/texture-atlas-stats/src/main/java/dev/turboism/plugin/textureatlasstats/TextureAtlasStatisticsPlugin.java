package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Contributes a single-line model-image counter into the native texture-atlas editor
 * window through the framework host-view and session capabilities:
 * {@code Total model images: 849, current texture model images: 37}.
 *
 * <p>Two sources keep the line current. A one-second task reads the host only while the panel is
 * on screen. {@link TextureAtlasLifecycleEvent} observations of atlas open, layout and data-model
 * changes read it immediately. The runtime can announce an atlas open before the host view is
 * bound and showing, so the one-second task publishes the first counts of a newly opened window.
 * The panel never renders the raw localization pattern: an unreadable session keeps the line blank
 * until the first count. A visible panel dispatches only when the rendered text changed.</p>
 */
public final class TextureAtlasStatisticsPlugin implements TurboismPlugin {

    private static final int PANEL_ORDER = 0;
    private static final Duration REFRESH_INTERVAL = Duration.ofSeconds(1);
    private static final TaskId REFRESH_TASK_ID = new TaskId("texture-atlas-stats.refresh");
    private static final String LINE_KEY = "texture-atlas-stats.line";
    private static final String UNAVAILABLE_KEY = "texture-atlas-stats.unavailable";
    private static final String NO_LINE = "";
    private static final String UNKNOWN_REJECTION = "unknown";

    private PluginContext context;
    private UiScheduler uiScheduler;
    private TextureAtlasEditorSession session;
    private PluginLocalization localization;
    private HostViewPanelHandle panel;
    private volatile TaskHandle refreshTask;
    private volatile String publishedText;
    private volatile boolean enabled;

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.uiScheduler = context.uiScheduler();
        // context.logger().info("Texture Atlas Statistics plugin initialized");
    }

    @Override
    public void enable() {
        requireContext();
        if (enabled) return;
        enabled = true;
        try {
            final HostViewPanel hostViewPanel =
                    context.services().find(HostViewPanel.class).orElseGet(HostViewPanel::unavailable);
            session = context.cubism().textureAtlasEditorSession();
            localization = context.localization();
            publishedText = readLine(session, localization).orElse(NO_LINE);
            panel = hostViewPanel.attach(
                    HostViewAnchors.TEXTURE_ATLAS_EDITOR, PanelView.text(publishedText), PANEL_ORDER);
            startRefreshTask();
        } catch (RuntimeException failure) {
            disable();
            context.logger().warn("Texture Atlas Statistics panel unavailable: " + failure);
        }
    }

    /**
     * Refreshes the counter after a texture-atlas lifecycle change.
     *
     * <p>The subscription exists on the entrypoint so the runtime can register it from the
     * generated subscriber catalog; a closed plugin ignores the callback.</p>
     */
    @SubscribeEvent
    public void onTextureAtlasLifecycle(final TextureAtlasLifecycleEvent event) {
        refresh();
    }

    @Override
    public void disable() {
        enabled = false;
        final TaskHandle task = refreshTask;
        refreshTask = null;
        if (task != null) {
            try {
                task.close();
            } catch (RuntimeException ignored) {
                // Unload may close the task scheduler first; teardown stays best effort.
            }
        }
        if (panel != null) {
            panel.close();
            panel = null;
        }
        session = null;
        localization = null;
        publishedText = null;
    }

    @Override
    public void shutdown() {
        disable();
        uiScheduler = null;
        context = null;
    }

    /**
     * Re-reads the counts and publishes the line when the panel is on screen.
     *
     * <p>The panel handle owns the visibility flag, so an off-screen panel costs nothing beyond
     * this local check: no host session read, no UI-thread hop. Package-private so the tests can
     * drive one refresh deterministically.</p>
     */
    void refresh() {
        final HostViewPanelHandle target = panel;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || target == null || activeSession == null || i18n == null) return;
        if (!target.isVisible()) return;
        readLine(activeSession, i18n).ifPresent(line -> publish(target, line));
    }

    /**
     * Starts the one-second refresh that turns the host view's first shown state into counts.
     *
     * <p>A rejected or unavailable scheduler degrades to atlas-event refreshes alone, so the
     * statistics line still appears whenever the atlas publishes a change.</p>
     */
    private void startRefreshTask() {
        final PluginTaskScheduler tasks = context.tasks();
        if (!tasks.isAvailable()) {
            context.logger().warn("Texture Atlas Statistics refresh task unavailable; counts follow atlas events only");
            return;
        }
        final TaskSubmission submission;
        try {
            submission = tasks.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    REFRESH_TASK_ID,
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    REFRESH_INTERVAL,
                    REFRESH_INTERVAL,
                    ignored -> refresh()));
        } catch (RuntimeException rejected) {
            context.logger()
                    .warn("Texture Atlas Statistics refresh task rejected: "
                            + rejected.getClass().getSimpleName());
            return;
        }
        if (submission.accepted()) {
            refreshTask = submission.handle();
            return;
        }
        context.logger()
                .warn("Texture Atlas Statistics refresh task not accepted: "
                        + submission.rejectionReason().map(Object::toString).orElse(UNKNOWN_REJECTION));
    }

    /**
     * Reads both counters and formats one line.
     *
     * <p>A session without a bound host view reports both summaries empty. That is not yet a
     * counter, so the caller keeps its last line instead of rendering a zero pair.</p>
     */
    private static Optional<String> readLine(
            final TextureAtlasEditorSession activeSession, final PluginLocalization i18n) {
        try {
            final Optional<TextureAtlasSummary> whole = activeSession.summary();
            final Optional<TextureAtlasSummary> selected = activeSession.selectedTexture();
            if (whole.isEmpty() && selected.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(i18n.format(
                    LINE_KEY,
                    whole.map(TextureAtlasSummary::imageCount).orElse(0),
                    selected.map(TextureAtlasSummary::imageCount).orElse(0)));
        } catch (RuntimeException failure) {
            return Optional.of(i18n.text(UNAVAILABLE_KEY));
        }
    }

    /** Dispatches a refresh only when the rendered text changed. */
    private void publish(final HostViewPanelHandle target, final String text) {
        if (text.equals(publishedText)) return;
        publishedText = text;
        dispatchContentToUi(target, text);
    }

    private void dispatchContentToUi(final HostViewPanelHandle target, final String text) {
        if (!enabled) {
            return;
        }
        final UiScheduler ui = uiScheduler;
        if (ui == null) {
            return;
        }
        final PanelView content = PanelView.text(text);
        try {
            ui.runOnUiThread(() -> {
                if (enabled) {
                    target.setContent(content);
                }
            });
        } catch (IllegalStateException fenced) {
            // The plugin generation is fenced; late event callbacks are dropped.
        }
    }

    private void requireContext() {
        if (context == null) {
            throw new IllegalStateException("Texture Atlas Statistics plugin must be initialized before enable.");
        }
    }
}
