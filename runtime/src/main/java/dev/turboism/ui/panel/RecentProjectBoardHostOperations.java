package dev.turboism.ui.panel;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.toolbar.ProjectFileCompletionSource;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.JComponent;

/**
 * Installs a plugin's recent-project board over the native modeling viewport.
 *
 * <p>This host deliberately bypasses the dock-palette provider: a viewport board is not a
 * palette, must not enter the workspace dock tree, and must remain usable during the early
 * startup window before the dock provider has finished binding. The verified recent-preview
 * adapter slice already carries the main-frame resolver used here.</p>
 */
public final class RecentProjectBoardHostOperations {

    private static final String VIEWPORT_PLACEMENT = "viewport";
    private static final List<String> ANIMATION_PROJECT_ICON_RESOURCES = List.of(
            "res/image/icon/fileIcon/Cubism_Animator [ 512 x 512 ].png",
            "res/image/icon/fileIcon/Cubism_Animator [ 1024 x 1024 ].png",
            "res/image/icon/fileIcon/Cubism_Animator [ 256 x 256 ].png");

    private final VerifiedMemberResolver resolver;
    private final EditorUiActionRouter actionRouter;
    private final Supplier<java.util.Locale> locale;
    private final ProjectFileCompletionSource projectFileLifecycle;
    private final ReplacingPanelRegistry boards = new ReplacingPanelRegistry();
    private final Map<PanelView.HostImageKind, Optional<BufferedImage>> hostImages = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code RecentProjectBoardHostOperations} instance.
     *
     * @param resolver the resolver
     * @param actionRouter the action router
     * @param locale the locale
     */
    public RecentProjectBoardHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiActionRouter actionRouter,
            final Supplier<java.util.Locale> locale) {
        this(resolver, actionRouter, locale, null);
    }

    /**
     * Creates recent-project board host operations wired to optional project-file lifecycle callbacks.
     *
     * @param resolver verified member resolver for host UI entry points
     * @param actionRouter router used to dispatch host UI actions
     * @param locale supplier of the active UI locale
     * @param projectFileLifecycle optional project-file completion source driving viewport board visibility sync
     */
    public RecentProjectBoardHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiActionRouter actionRouter,
            final Supplier<java.util.Locale> locale,
            final ProjectFileCompletionSource projectFileLifecycle) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.projectFileLifecycle = projectFileLifecycle;
    }

    /**
     * Dispatches the host's native New Animation action. The native entry point opens
     * Cubism's own New Animation flow (usually a dialog); the caller only owns the dispatch.
     *
     * @return {@code true} when the native action was invoked
     */
    public boolean createNewAnimation() {
        final Object app;
        try (GeneratedUiPanelCallSites handles = GeneratedUiPanelCallSites.bind(resolver)) {
            app = handles.appControllerInstance().invokeStatic();
        }
        if (app == null) {
            return false;
        }
        final Object pack;
        try {
            pack = HostHandleBinder.invokeMethod(
                    MethodHandleCache.method(app.getClass(), hostSymbol("cEAppCtrl.getCompletePack")), app);
        } catch (ReflectiveOperationException failure) {
            return false;
        }
        if (pack == null) {
            return false;
        }
        try {
            final java.lang.reflect.Method action = HostHandleBinder.publicMethod(
                    pack.getClass(), hostSymbol("appCtrl.actionPerformed"), String.class, Map.class);
            final Runnable dispatch = () -> {
                try {
                    HostHandleBinder.invokeMethod(action, pack, "CMD_NEW_ANIMATION", Map.of());
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Cubism New Animation action failed", failure);
                }
            };
            EdtDispatch.call("recent project board new animation", () -> {
                dispatch.run();
                return null;
            });
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Installs one board.
     *
     * @param pluginId the contributing plugin, used to route card actions
     * @param contribution the board content
     * @return a registration that removes the board when closed
     */
    public Registration install(final String pluginId, final EmbeddedPanelContribution contribution) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(contribution, "contribution");
        final EmbeddedPanelContributionDescriptor descriptor = new EmbeddedPanelContributionDescriptor(
                pluginId,
                contribution.id(),
                contribution.title(),
                VIEWPORT_PLACEMENT,
                contribution.priority(),
                contribution.content(),
                false);
        return boards.replace(descriptor, () -> {
            final AtomicReference<JComponent> content = new AtomicReference<>();
            final Function<EmbeddedPanelContributionDescriptor, JComponent> contentBuilder = updated -> {
                final JComponent previous = content.get();
                final JComponent next = previous == null
                        ? SwingPanelViewRenderer.render(
                                updated.content(),
                                (actionId, event) -> actionRouter.invoke(pluginId, actionId, event),
                                locale.get(),
                                (ref, disabled) -> Optional.empty(),
                                this::resolveHostImage)
                        : SwingPanelViewRenderer.update(
                                previous,
                                updated.content(),
                                (actionId, event) -> actionRouter.invoke(pluginId, actionId, event),
                                locale.get(),
                                this::resolveHostImage);
                content.set(next);
                return next;
            };
            return ViewportPanelInstaller.install(
                    resolver, descriptor, () -> true, contentBuilder, projectFileLifecycle);
        });
    }

    /** Resolves and caches a runtime-owned high-resolution host image from the Cubism classloader. */
    Optional<BufferedImage> resolveHostImage(final PanelView.HostImageKind kind) {
        Objects.requireNonNull(kind, "kind");
        return hostImages.computeIfAbsent(kind, this::loadHostImage);
    }

    private Optional<BufferedImage> loadHostImage(final PanelView.HostImageKind kind) {
        final ClassLoader hostClassLoader = resolver.hostClassLoader();
        if (hostClassLoader == null) {
            return Optional.empty();
        }
        final List<String> candidates =
                switch (kind) {
                    case ANIMATION_PROJECT_ICON -> ANIMATION_PROJECT_ICON_RESOURCES;
                };
        for (String resourcePath : candidates) {
            try (InputStream stream = hostClassLoader.getResourceAsStream(resourcePath)) {
                if (stream == null) {
                    continue;
                }
                final BufferedImage decoded = ImageIO.read(stream);
                if (decoded != null && decoded.getWidth() > 0 && decoded.getHeight() > 0) {
                    return Optional.of(decoded);
                }
            } catch (IOException | RuntimeException ignored) {
                // Try the next resolution candidate before falling back to text.
            }
        }
        return Optional.empty();
    }
}
