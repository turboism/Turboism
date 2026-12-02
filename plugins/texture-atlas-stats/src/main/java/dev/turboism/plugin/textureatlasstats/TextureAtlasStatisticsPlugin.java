package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.Objects;

/**
 * Contributes a single-line model-image counter into the native texture-atlas editor
 * window through the framework host-view and session capabilities:
 * {@code Total model images: 849, current texture model images: 37}.
 *
 * <p>The counter refreshes from {@link TextureAtlasLifecycleEvent}: the runtime already
 * publishes atlas open, layout and data-model changes, so the plugin reads the host only when the
 * atlas actually changed. The panel handle still gates every read: an off-screen panel is never
 * read, and a visible panel dispatches only when the rendered text changed.</p>
 */
public final class TextureAtlasStatisticsPlugin implements TurboismPlugin {

    private static final int PANEL_ORDER = 0;
    private static final String LINE_KEY = "texture-atlas-stats.line";
    private static final String UNAVAILABLE_KEY = "texture-atlas-stats.unavailable";

    private PluginContext context;
    private UiScheduler uiScheduler;
    private TextureAtlasEditorSession session;
    private PluginLocalization localization;
    private HostViewPanelHandle panel;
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
            publishedText = localization.text(LINE_KEY);
            panel = hostViewPanel.attach(
                    HostViewAnchors.TEXTURE_ATLAS_EDITOR, PanelView.text(publishedText), PANEL_ORDER);
            refresh();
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
     * Re-reads the counts and publishes the line when it changed.
     *
     * <p>The panel handle owns the visibility flag, so an off-screen panel costs nothing beyond
     * this local check: no host session read, no UI-thread hop. Package-private so the lifecycle
     * tests can drive one refresh deterministically.</p>
     */
    void refresh() {
        final HostViewPanelHandle target = panel;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || target == null || activeSession == null || i18n == null) return;
        if (!target.isVisible()) return;
        try {
            final int whole =
                    activeSession.summary().map(TextureAtlasSummary::imageCount).orElse(0);
            final int selected = activeSession
                    .selectedTexture()
                    .map(TextureAtlasSummary::imageCount)
                    .orElse(0);
            publish(target, i18n.format(LINE_KEY, whole, selected));
        } catch (RuntimeException failure) {
            publish(target, i18n.text(UNAVAILABLE_KEY));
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
