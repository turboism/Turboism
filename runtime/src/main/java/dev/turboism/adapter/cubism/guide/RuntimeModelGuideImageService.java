package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageService;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Plugin-facing runtime facade over {@link NativeModelGuideImageBridge}.
 *
 * <p>All host reads and writes run on the Swing EDT via {@link EdtDispatch}. Observer
 * registrations receive immutable snapshots through strictly event-driven callbacks.</p>
 */
public final class RuntimeModelGuideImageService implements ModelGuideImageService {

    private final NativeModelGuideImageBridge bridge;
    private final RuntimeModelGuideImageState state;

    /**
     * Creates a runtime Model Guide Image service bound to the given bridge and event-driven state.
     *
     * @param bridge verified native Model Guide Image bridge
     * @param state event-driven state holder
     */
    public RuntimeModelGuideImageService(
            final NativeModelGuideImageBridge bridge, final RuntimeModelGuideImageState state) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.state = Objects.requireNonNull(state, "state");
    }

    @Override
    public List<ModelGuideImage> list() {
        if (!isAvailable()) {
            return List.of();
        }
        return EdtDispatch.call("modelGuideImage list", bridge::list);
    }

    @Override
    public ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
        Objects.requireNonNull(request, "request");
        requireAvailable();
        return EdtDispatch.call("modelGuideImage import", () -> bridge.importImage(request));
    }

    @Override
    public ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
        Objects.requireNonNull(id, "id");
        requireAvailable();
        return EdtDispatch.call("modelGuideImage setVisible", () -> bridge.setVisible(id, visible));
    }

    @Override
    public ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(update, "update");
        requireAvailable();
        return EdtDispatch.call("modelGuideImage update", () -> bridge.update(id, update));
    }

    @Override
    public boolean remove(final GuideImageId id) {
        Objects.requireNonNull(id, "id");
        requireAvailable();
        return EdtDispatch.call("modelGuideImage remove", () -> bridge.remove(id));
    }

    @Override
    public Registration observe(final Consumer<List<ModelGuideImage>> listener) {
        Objects.requireNonNull(listener, "listener");
        requireAvailable();
        EdtDispatch.call("modelGuideImage attachCallbacks", () -> {
            bridge.ensureCallbacksAttached();
            return null;
        });
        return state.observe(listener);
    }

    @Override
    public boolean isAvailable() {
        return bridge.isAvailable();
    }

    /** Detaches host change callbacks and resets cached Model Guide Image session state. */
    public void resetSession() {
        EdtDispatch.call("modelGuideImage resetSession", () -> {
            bridge.resetSession();
            return null;
        });
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelGuideImageService is not available");
        }
    }
}
