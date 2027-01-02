package dev.turboism.exportsettings.host;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.id.ModelId;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Reads the active MODEL document identity from the live host snapshot source.
 *
 * <p>A native export always exports the active MODEL document, so the identity is the pair of the
 * active document id and the id of the model that document owns. Anything else — no host, a
 * non-MODEL document, or a MODEL document without a model — yields empty, and the authority treats
 * an absent identity as a failed-closed selection.</p>
 */
public final class HostDocumentExportSettingsIdentitySource
        implements Supplier<Optional<HostDocumentExportSettingsIdentitySource.ActiveDocumentModel>> {

    /**
     * Neutral host-layer document/model identity pair.
     *
     * @param documentId active MODEL document id
     * @param modelId active model id
     */
    public record ActiveDocumentModel(String documentId, ModelId modelId) {
        /**
         * Validates that {@code documentId} is non-blank and {@code modelId} is non-null.
         *
         * @param documentId active MODEL document id
         * @param modelId active model id
         */
        public ActiveDocumentModel {
            Objects.requireNonNull(documentId, "documentId");
            if (documentId.isBlank()) {
                throw new IllegalArgumentException("documentId must not be blank");
            }
            modelId = Objects.requireNonNull(modelId, "modelId");
        }
    }

    private final HostSnapshotSource snapshots;

    /**
     * Creates a new {@code HostDocumentExportSettingsIdentitySource} instance.
     *
     * @param snapshots the host snapshot source
     */
    public HostDocumentExportSettingsIdentitySource(final HostSnapshotSource snapshots) {
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
    }

    @Override
    public Optional<ActiveDocumentModel> get() {
        return snapshots
                .activeDocument()
                .filter(document -> document.kind() == DocumentKind.MODEL)
                .flatMap(document -> document.model()
                        .map(model -> new ActiveDocumentModel(document.documentId(), new ModelId(model.modelId()))));
    }

    /**
     * Reads the active MODEL document identity and projects it using {@code mapper}.
     *
     * @param mapper projection function accepting {@code (documentId, modelId)}
     * @param <T> projected identity type
     * @return mapped identity when an active MODEL document with a model is present
     */
    public <T> Optional<T> activeModel(final BiFunction<String, ModelId, T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return get().map(active -> mapper.apply(active.documentId(), active.modelId()));
    }
}
