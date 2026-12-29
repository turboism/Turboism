package dev.turboism.ui;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.contribution.EditorUiContributionIdentity;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.overlay.CanvasOverlayEntry;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Package-private canvas overlay surface lifecycle and label-resolution helpers for
 * {@link RuntimeUiHostCapabilityService}.
 */
final class RuntimeCanvasOverlaySupport {

    private RuntimeCanvasOverlaySupport() {}

    static CanvasOverlayCapabilityStatus canvasOverlayCapabilities(
            final EditorUiContributionAuthority contributionAuthority) {
        if (contributionAuthority.isProviderAdmitted(EditorUiFamily.OVERLAY_STATUS)) {
            return new CanvasOverlayCapabilityStatus(true, true);
        }
        return CanvasOverlayCapabilityStatus.UNAVAILABLE;
    }

    static CanvasOverlaySurface openCanvasOverlay(
            final String pluginId,
            final OverlayContribution contribution,
            final EditorUiContributionAuthority contributionAuthority,
            final List<OverlayContribution> overlays,
            final DisposableScope disposableScope) {
        final CanvasOverlayCapabilityStatus capabilities = canvasOverlayCapabilities(contributionAuthority);
        if (!capabilities.isReady()) {
            throw new IllegalStateException(
                    "Host canvas overlay provider is unavailable on this Cubism Editor session");
        }
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(contribution);
        final Registration authorityRegistration = contributionAuthority.contribute(new EditorUiContribution<>(
                new EditorUiContributionIdentity(pluginId, EditorUiFamily.OVERLAY_STATUS, contribution.id()),
                contribution.priority(),
                entry));
        overlays.add(contribution);
        final AtomicBoolean closed = new AtomicBoolean();
        final Registration lifecycleRegistration = () -> {
            if (closed.compareAndSet(false, true)) {
                entry.clear();
                overlays.remove(contribution);
                authorityRegistration.close();
            }
        };
        try {
            disposableScope.register(lifecycleRegistration);
        } catch (RuntimeException failure) {
            lifecycleRegistration.close();
            throw failure;
        }
        return new CanvasOverlaySurface() {
            @Override
            public OverlayContribution contribution() {
                return contribution;
            }

            @Override
            public void setScene(final CanvasOverlayScene scene) {
                Objects.requireNonNull(scene, "scene");
                if (closed.get()) {
                    return;
                }
                entry.updateScene(scene);
            }

            @Override
            public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
                if (closed.get()) {
                    return () -> {};
                }
                entry.setPointerListener(listener);
                if (listener == null) {
                    return () -> {};
                }
                return () -> {
                    if (!closed.get() && entry.pointerListener() == listener) {
                        entry.setPointerListener(null);
                    }
                };
            }

            @Override
            public boolean isRenderReady() {
                return !closed.get()
                        && canvasOverlayCapabilities(contributionAuthority).renderReady();
            }

            @Override
            public boolean isPointerDispatchReady() {
                return !closed.get()
                        && canvasOverlayCapabilities(contributionAuthority).pointerDispatchReady();
            }

            @Override
            public void close() {
                lifecycleRegistration.close();
            }
        };
    }

    static MainToolbarRegistry.MainToolbarContribution resolveMainToolbarLabel(
            final PluginLocalization localization, final MainToolbarRegistry.MainToolbarContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new MainToolbarRegistry.MainToolbarContribution(
                contribution.contributionId(),
                contribution.actionId(),
                localization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                contribution.iconResourcePath(),
                contribution.anchor(),
                contribution.order());
    }

    static PaletteToolbarRegistry.PaletteToolbarContribution resolvePaletteToolbarLabel(
            final PluginLocalization localization,
            final PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new PaletteToolbarRegistry.PaletteToolbarContribution(
                contribution.contributionId(),
                contribution.actionId(),
                localization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                contribution.iconResourcePath(),
                contribution.paletteId(),
                contribution.anchor(),
                contribution.order(),
                contribution.nativeIcon());
    }

    static PaletteFilterRegistry.PaletteFilterContribution resolvePaletteFilterPlaceholder(
            final PluginLocalization localization, final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new PaletteFilterRegistry.PaletteFilterContribution(
                contribution.contributionId(),
                contribution.paletteId(),
                localization.text(Requirements.text(contribution.placeholderKey(), "placeholderKey")),
                contribution.order());
    }
}
