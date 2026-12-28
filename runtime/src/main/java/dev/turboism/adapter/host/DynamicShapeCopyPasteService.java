package dev.turboism.adapter.host;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import java.util.List;
import java.util.Objects;

/** Stable fail-closed shape copy/paste service rebound with the active exact host session. */
final class DynamicShapeCopyPasteService implements ShapeCopyPasteService, DeferredSemanticLifecycleScope.VetoGuarded {

    private ShapeCopyPasteService current = ShapeCopyPasteService.unavailable();

    synchronized void connect(final ShapeCopyPasteService service) {
        current = Objects.requireNonNull(service, "service");
    }

    synchronized void deactivate() {
        current = ShapeCopyPasteService.unavailable();
    }

    private synchronized ShapeCopyPasteService active() {
        return current;
    }

    @Override
    public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
        return active().copyShapes(objectIds);
    }

    @Override
    public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
        return active().blendPaste(request);
    }

    @Override
    public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
        return active().mappedPaste(request);
    }

    @Override
    public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
        return active().constraintPaste(request);
    }

    @Override
    public PasteBlendSettingsSnapshot pasteBlendSettings() {
        return active().pasteBlendSettings();
    }

    @Override
    public PasteBlendSettingsSnapshot updatePasteBlendSettings(
            final boolean overwriteKeyform, final float blendWeight) {
        return active().updatePasteBlendSettings(overwriteKeyform, blendWeight);
    }

    @Override
    public boolean releaseSession(final String sessionId) {
        return active().releaseSession(sessionId);
    }
}
