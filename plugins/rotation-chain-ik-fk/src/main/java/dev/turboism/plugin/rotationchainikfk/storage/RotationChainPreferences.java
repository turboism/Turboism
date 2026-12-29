package dev.turboism.plugin.rotationchainikfk.storage;

import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable per-model IK/FK posing preferences and saved chain bookmarks.
 *
 * @param bendAuto whether 2-bone IK automatically infers bend direction from the current pose
 * @param bendPositive explicit bend direction when {@code bendAuto} is {@code false} ({@code true} CCW, {@code false} CW)
 * @param softness non-negative IK softness damping distance
 * @param stretch whether IK allows uniform stretching beyond maximum reach
 * @param compress whether IK allows uniform compression inside minimum reach
 * @param mix IK blend factor in {@code [0.0, 1.0]}
 * @param fkSpace active FK coordinate space ({@code WORLD}, {@code PARENT}, {@code LOCAL})
 * @param writeTargetKind active write target ({@code CURRENT_POSE} or {@code ORDINARY_KEYFORM})
 * @param storageBackend preferred persistence backend ({@code EXTERNAL_DATA} or {@code ARCHIVE_EXTENSION})
 * @param bookmarks saved chain bookmarks for quick re-selection
 */
public record RotationChainPreferences(
        boolean bendAuto,
        boolean bendPositive,
        float softness,
        boolean stretch,
        boolean compress,
        float mix,
        CoordinateSpace fkSpace,
        WriteTargetKind writeTargetKind,
        StorageBackend storageBackend,
        List<ChainBookmark> bookmarks) {

    /** Preferred persistence backend selector. */
    public enum StorageBackend {
        /** Default external JSON file inside {@code StorageRoot.DATA}. */
        EXTERNAL_DATA,
        /** Optional project archive extension entry ({@code turboism/rotation-chain-ik-fk.json}, PR #1668). */
        ARCHIVE_EXTENSION
    }

    /**
     * One saved rotation chain bookmark.
     *
     * @param name human-readable bookmark name
     * @param chainDeformerIds ordered parent-to-child deformer ID strings
     */
    public record ChainBookmark(String name, List<String> chainDeformerIds) {

        /**
         * Creates a validated {@code ChainBookmark}.
         *
         * @param name non-blank bookmark name
         * @param chainDeformerIds non-empty ordered deformer IDs
         */
        public ChainBookmark {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
            chainDeformerIds = List.copyOf(Objects.requireNonNull(chainDeformerIds, "chainDeformerIds"));
            if (chainDeformerIds.isEmpty()) {
                throw new IllegalArgumentException("chainDeformerIds must not be empty");
            }
        }
    }

    /**
     * Creates a validated {@code RotationChainPreferences} instance.
     *
     * @param bendAuto auto-infer bend direction flag
     * @param bendPositive explicit bend direction flag
     * @param softness non-negative softness value
     * @param stretch stretch flag
     * @param compress compress flag
     * @param mix blend factor in {@code [0.0, 1.0]}
     * @param fkSpace FK coordinate space
     * @param writeTargetKind write target kind
     * @param storageBackend preferred storage backend
     * @param bookmarks saved chain bookmarks
     */
    public RotationChainPreferences {
        if (!Float.isFinite(softness) || softness < 0.0f) {
            softness = 0.0f;
        }
        if (!Float.isFinite(mix)) {
            mix = 1.0f;
        }
        mix = Math.max(0.0f, Math.min(1.0f, mix));
        fkSpace = Objects.requireNonNull(fkSpace, "fkSpace");
        writeTargetKind = Objects.requireNonNull(writeTargetKind, "writeTargetKind");
        storageBackend = Objects.requireNonNull(storageBackend, "storageBackend");
        bookmarks = List.copyOf(Objects.requireNonNull(bookmarks, "bookmarks"));
    }

    /**
     * Returns default preferences aligned with {@code RotationChainPoseService} and
     * {@code virtual-bone-deformer} defaults.
     *
     * @return default preferences
     */
    public static RotationChainPreferences defaults() {
        return new RotationChainPreferences(
                true,
                true,
                0.0f,
                false,
                false,
                1.0f,
                CoordinateSpace.LOCAL,
                WriteTargetKind.CURRENT_POSE,
                StorageBackend.EXTERNAL_DATA,
                List.of());
    }

    /**
     * Returns the effective {@code bendPositive} option for {@code IkPoseRequest}.
     *
     * @return empty when {@code bendAuto} is enabled, otherwise the explicit bend direction
     */
    public Optional<Boolean> effectiveBendPositive() {
        return bendAuto ? Optional.empty() : Optional.of(bendPositive);
    }

    /**
     * Returns a copy with updated {@code bendAuto}.
     *
     * @param value new bendAuto value
     * @return updated preferences
     */
    public RotationChainPreferences withBendAuto(final boolean value) {
        return new RotationChainPreferences(
                value,
                bendPositive,
                softness,
                stretch,
                compress,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated explicit {@code bendPositive} and {@code bendAuto = false}.
     *
     * @param value new explicit bendPositive value
     * @return updated preferences
     */
    public RotationChainPreferences withBendPositive(final boolean value) {
        return new RotationChainPreferences(
                false, value, softness, stretch, compress, mix, fkSpace, writeTargetKind, storageBackend, bookmarks);
    }

    /**
     * Returns a copy with updated {@code softness}.
     *
     * @param value new softness value
     * @return updated preferences
     */
    public RotationChainPreferences withSoftness(final float value) {
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                value,
                stretch,
                compress,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated {@code stretch}.
     *
     * @param value new stretch value
     * @return updated preferences
     */
    public RotationChainPreferences withStretch(final boolean value) {
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                value,
                compress,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated {@code compress}.
     *
     * @param value new compress value
     * @return updated preferences
     */
    public RotationChainPreferences withCompress(final boolean value) {
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                stretch,
                value,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated {@code mix}.
     *
     * @param value new mix value in {@code [0.0, 1.0]}
     * @return updated preferences
     */
    public RotationChainPreferences withMix(final float value) {
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                stretch,
                compress,
                value,
                fkSpace,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated {@code fkSpace}.
     *
     * @param value new coordinate space
     * @return updated preferences
     */
    public RotationChainPreferences withFkSpace(final CoordinateSpace value) {
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                stretch,
                compress,
                mix,
                value,
                writeTargetKind,
                storageBackend,
                bookmarks);
    }

    /**
     * Returns a copy with updated {@code writeTargetKind}.
     *
     * @param value new write target kind
     * @return updated preferences
     */
    public RotationChainPreferences withWriteTargetKind(final WriteTargetKind value) {
        return new RotationChainPreferences(
                bendAuto, bendPositive, softness, stretch, compress, mix, fkSpace, value, storageBackend, bookmarks);
    }

    /**
     * Returns a copy with updated {@code storageBackend}.
     *
     * @param value new storage backend preference
     * @return updated preferences
     */
    public RotationChainPreferences withStorageBackend(final StorageBackend value) {
        return new RotationChainPreferences(
                bendAuto, bendPositive, softness, stretch, compress, mix, fkSpace, writeTargetKind, value, bookmarks);
    }

    /**
     * Returns a copy with an added or replaced bookmark by name.
     *
     * @param bookmark bookmark to upsert
     * @return updated preferences
     */
    public RotationChainPreferences withBookmark(final ChainBookmark bookmark) {
        Objects.requireNonNull(bookmark, "bookmark");
        final List<ChainBookmark> next = new java.util.ArrayList<>();
        for (final ChainBookmark existing : bookmarks) {
            if (!existing.name().equals(bookmark.name())) {
                next.add(existing);
            }
        }
        next.add(bookmark);
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                stretch,
                compress,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                next);
    }

    /**
     * Finds a saved bookmark by exact name.
     *
     * @param name bookmark name to look up
     * @return matching bookmark if present
     */
    public Optional<ChainBookmark> findBookmark(final String name) {
        Objects.requireNonNull(name, "name");
        for (final ChainBookmark existing : bookmarks) {
            if (existing.name().equals(name)) {
                return Optional.of(existing);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a copy with any bookmark matching {@code name} removed.
     *
     * @param name bookmark name to remove
     * @return updated preferences
     */
    public RotationChainPreferences withoutBookmark(final String name) {
        Objects.requireNonNull(name, "name");
        final List<ChainBookmark> next = new java.util.ArrayList<>(bookmarks.size());
        for (final ChainBookmark existing : bookmarks) {
            if (!existing.name().equals(name)) {
                next.add(existing);
            }
        }
        return new RotationChainPreferences(
                bendAuto,
                bendPositive,
                softness,
                stretch,
                compress,
                mix,
                fkSpace,
                writeTargetKind,
                storageBackend,
                next);
    }
}
