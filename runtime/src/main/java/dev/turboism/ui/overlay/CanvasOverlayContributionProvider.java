package dev.turboism.ui.overlay;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reversible {@link EditorUiContributionProvider} for {@link EditorUiFamily#OVERLAY_STATUS}
 * realizing declarative canvas overlay scenes and interactive pointer/cancel dispatch on the
 * Cubism Editor modeling canvas.
 */
public final class CanvasOverlayContributionProvider implements EditorUiContributionProvider {

    private final EditorUiProviderAdmission admission;
    private final CanvasOverlayHostOperations host;

    /**
     * Creates a new {@code CanvasOverlayContributionProvider}.
     *
     * @param admission verified host admission for {@link EditorUiFamily#OVERLAY_STATUS}
     * @param host host realization operations
     */
    public CanvasOverlayContributionProvider(
            final EditorUiProviderAdmission admission, final CanvasOverlayHostOperations host) {
        this.admission = Objects.requireNonNull(admission, "admission");
        if (admission.family() != EditorUiFamily.OVERLAY_STATUS) {
            throw new IllegalArgumentException("canvas overlay provider requires OVERLAY_STATUS admission");
        }
        this.host = Objects.requireNonNull(host, "host");
    }

    @Override
    public EditorUiFamily family() {
        return EditorUiFamily.OVERLAY_STATUS;
    }

    @Override
    public EditorUiProviderAdmission admission() {
        return admission;
    }

    @Override
    public boolean supportsIncrementalReconcile() {
        return true;
    }

    @Override
    public Registration reconcile(
            final long hostGeneration, final List<EditorUiContribution<?>> contributions, final Registration existing) {
        if (!admission.isAdmittedTo(hostGeneration)) {
            throw new IllegalStateException("canvas overlay provider admission is stale");
        }
        final List<CanvasOverlayEntry> requested = entries(contributions);
        if (existing == null) {
            return requested.isEmpty() ? null : host.install(requested);
        }
        return host.reconcile(requested, existing);
    }

    @Override
    public Registration apply(final long hostGeneration, final List<EditorUiContribution<?>> contributions) {
        if (!admission.isAdmittedTo(hostGeneration)) {
            throw new IllegalStateException("canvas overlay provider admission is stale");
        }
        return host.install(entries(contributions));
    }

    private static List<CanvasOverlayEntry> entries(final List<EditorUiContribution<?>> contributions) {
        Objects.requireNonNull(contributions, "contributions");
        final List<CanvasOverlayEntry> result = new ArrayList<>(contributions.size());
        for (final EditorUiContribution<?> contribution : contributions) {
            final Object payload = contribution.descriptor();
            if (payload instanceof CanvasOverlayEntry entry) {
                result.add(entry);
            } else if (payload instanceof OverlayContribution overlayContribution) {
                result.add(new CanvasOverlayEntry(overlayContribution));
            } else {
                throw new IllegalArgumentException("Unsupported OVERLAY_STATUS payload type: "
                        + (payload == null ? "null" : payload.getClass().getName()));
            }
        }
        return List.copyOf(result);
    }
}
