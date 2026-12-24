package dev.turboism.sdk.cubism.service.clipmask;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Read-only clip-mask inspection service for SDK-only plugins.
 *
 * <p>Implementations adapt verified {@code CubismReadCapabilityService} clip-mask and
 * mesh snapshots into stable {@link ClipMaskRecord} values. Plugins must not depend on
 * Cubism internal ArtMesh classes or reflection to inspect clip-mask relationships.</p>
 */
@CubismEditor
public interface CubismClipMaskService {

    /**
     * Returns a snapshot of the current model's ArtMesh clip-mask data.
     *
     * @return immutable snapshot records deduplicated by {@code guid} (first occurrence
     *         wins); empty when no active model or no clip-mask data is available
     */
    @CubismEditor(from = "5.0.00")
    List<ClipMaskRecord> collectClipMaskRecords();

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static CubismClipMaskService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements CubismClipMaskService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<ClipMaskRecord> collectClipMaskRecords() {
            throw new UnsupportedOperationException("clipMask service is not available");
        }
    }

    /**
     * Read-only ArtMesh clip-mask snapshot exposed to plugins.
     *
     * @param guid stable ArtMesh GUID (the clip-mask target mesh id)
     * @param id user-visible ArtMesh ID string, or an empty string
     * @param displayName short display name: the mesh name when known, otherwise the
     *        first 8 characters of the GUID
     * @param inverted whether this ArtMesh uses inverted clipping masks
     * @param orderedMaskGuids ordered GUID list of ArtMeshes used as this ArtMesh's
     *        clip masks; immutable, elements non-blank
     */
    record ClipMaskRecord(String guid, String id, String displayName, boolean inverted, List<String> orderedMaskGuids) {
        /**
         * Creates a new {@code ClipMaskRecord} instance.
         *
         * @param guid the guid
         * @param id the ID
         * @param displayName the display name
         * @param inverted the inverted
         * @param orderedMaskGuids the ordered mask guids
         */
        public ClipMaskRecord {
            Objects.requireNonNull(guid, "guid");
            if (guid.isBlank()) {
                throw new IllegalArgumentException("guid must not be blank");
            }
            id = id == null ? "" : id;
            displayName = displayName == null ? "" : displayName;
            orderedMaskGuids = List.copyOf(Objects.requireNonNull(orderedMaskGuids, "orderedMaskGuids"));
            for (String maskGuid : orderedMaskGuids) {
                Objects.requireNonNull(maskGuid, "orderedMaskGuids element");
                if (maskGuid.isBlank()) {
                    throw new IllegalArgumentException("orderedMaskGuids must not contain blank values");
                }
            }
        }

        /**
         * Returns whether this ArtMesh has any clip-mask references.
         *
         * @return {@code true} if has masks, otherwise {@code false}
         */
        public boolean hasMasks() {
            return !orderedMaskGuids.isEmpty();
        }
    }
}
