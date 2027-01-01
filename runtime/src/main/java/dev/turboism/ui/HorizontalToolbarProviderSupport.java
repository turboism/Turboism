package dev.turboism.ui;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.panel.SwingPanelViewRenderer;
import dev.turboism.ui.toolbar.HorizontalPanelViewAdapter;
import dev.turboism.ui.toolbar.HorizontalToolbarContributionProvider;
import dev.turboism.ui.toolbar.VerifiedHorizontalToolbarHostOperations;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import javax.swing.Icon;
import javax.swing.JComponent;

/**
 * Factory and shared helpers bridging {@code dev.turboism.ui.panel} and
 * {@code dev.turboism.ui.toolbar} without introducing a package cycle between them.
 */
public final class HorizontalToolbarProviderSupport {

    static final PluginLogger NOOP_LOGGER = new PluginLogger() {
        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {}

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {}
    };

    private HorizontalToolbarProviderSupport() {}

    /**
     * Creates a verified {@link HorizontalToolbarContributionProvider} wired with native icon
     * resolution and {@link SwingPanelViewRenderer} delegation for embedded {@link PanelView}
     * fragments.
     *
     * @param admission provider admission
     * @param resolver verified host member resolver
     * @param pluginResources plugin resource bundle store
     * @param iconResolver native Cubism icon resolver
     * @param actionRouter editor UI action router
     * @return configured provider
     */
    public static HorizontalToolbarContributionProvider createVerifiedProvider(
            final EditorUiProviderAdmission admission,
            final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver,
            final dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry pluginResources,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final EditorUiActionRouter actionRouter) {
        final BiFunction<UiIconRef, Boolean, Optional<Icon>> safeIcons =
                iconResolver == null ? (ref, disabled) -> Optional.empty() : iconResolver;
        final HorizontalPanelViewAdapter panelAdapter = new HorizontalPanelViewAdapter() {
            @Override
            public JComponent render(final PanelView view, final BiConsumer<String, Optional<UiActionEvent>> action) {
                return SwingPanelViewRenderer.render(view, action, safeIcons);
            }

            @Override
            public JComponent update(
                    final JComponent current,
                    final PanelView view,
                    final BiConsumer<String, Optional<UiActionEvent>> action) {
                return SwingPanelViewRenderer.update(
                        current, view, action, dev.turboism.i18n.CubismHostLocale.resolve());
            }
        };
        return new HorizontalToolbarContributionProvider(
                admission,
                new VerifiedHorizontalToolbarHostOperations(resolver, pluginResources, safeIcons, panelAdapter),
                actionRouter);
    }
}
