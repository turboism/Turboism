package dev.turboism.sdk.cubism.owhitarea;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow ({@code OWViewer}) HitArea inspection and authoring
 * across reviewed Cubism Editor versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>All operations fail closed with {@link IllegalStateException} when {@code OWViewer} is
 * closed or no OW project/model is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwHitAreaService {

    /**
     * Lists all HitArea entries currently registered on the active Original Workflow model.
     *
     * @return immutable list of HitArea snapshots
     */
    List<HitAreaSnapshot> listHitAreas();

    /**
     * Reads a single HitArea entry by Drawable ID or HitArea name.
     *
     * @param idOrName the HitArea Drawable ID or display name
     * @return immutable HitArea snapshot
     */
    HitAreaSnapshot hitArea(String idOrName);

    /**
     * Lists all Drawable IDs available on the active Original Workflow model for HitArea binding.
     *
     * @return immutable list of Drawable IDs
     */
    List<String> listAvailableDrawables();

    /**
     * Creates a new HitArea bound to an existing model Drawable ID and registers it on the active
     * Original Workflow model.
     *
     * @param drawableId target Drawable ID from the loaded model
     * @param name display name for the HitArea (defaults to {@code drawableId} when blank)
     * @return immutable snapshot of the created HitArea
     */
    HitAreaSnapshot createHitArea(String drawableId, String name);

    /**
     * Renames an existing HitArea entry on the active Original Workflow model.
     *
     * @param idOrName current HitArea Drawable ID or display name
     * @param newName new display name for the HitArea
     * @return updated HitArea snapshot
     */
    HitAreaSnapshot renameHitArea(String idOrName, String newName);

    /**
     * Rebinds an existing HitArea entry to a different model Drawable ID while preserving its name.
     *
     * @param idOrName current HitArea Drawable ID or display name
     * @param newDrawableId replacement Drawable ID from the loaded model
     * @return updated HitArea snapshot
     */
    HitAreaSnapshot bindHitAreaDrawable(String idOrName, String newDrawableId);

    /**
     * Removes an existing HitArea entry from the active Original Workflow model.
     *
     * @param idOrName HitArea Drawable ID or display name to remove
     * @return remaining HitArea snapshots after deletion
     */
    List<HitAreaSnapshot> deleteHitArea(String idOrName);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwHitAreaService unavailable() {
        return UnavailableOwHitAreaService.INSTANCE;
    }

    /**
     * Immutable snapshot of one Original Workflow HitArea entry ({@code OWData_HitArea_forModelSDK}).
     *
     * @param id HitArea identifier (bound Drawable ID)
     * @param name HitArea display name written to {@code .model3.json}
     * @param drawableId bound Cubism Core Drawable ID
     */
    record HitAreaSnapshot(String id, String name, String drawableId) {

        /**
         * Validates non-null HitArea snapshot fields.
         *
         * @param id HitArea identifier
         * @param name HitArea display name
         * @param drawableId bound Drawable ID
         */
        public HitAreaSnapshot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(drawableId, "drawableId");
        }
    }
}

enum UnavailableOwHitAreaService implements OwHitAreaService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow HitArea service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public List<HitAreaSnapshot> listHitAreas() {
        throw unavailableError("listHitAreas");
    }

    @Override
    public HitAreaSnapshot hitArea(final String idOrName) {
        throw unavailableError("hitArea");
    }

    @Override
    public List<String> listAvailableDrawables() {
        throw unavailableError("listAvailableDrawables");
    }

    @Override
    public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
        throw unavailableError("createHitArea");
    }

    @Override
    public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
        throw unavailableError("renameHitArea");
    }

    @Override
    public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
        throw unavailableError("bindHitAreaDrawable");
    }

    @Override
    public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
        throw unavailableError("deleteHitArea");
    }
}
