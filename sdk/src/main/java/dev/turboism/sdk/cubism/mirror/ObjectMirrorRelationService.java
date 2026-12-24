package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.permission.RequiresPermission;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;

/**
 * Runtime service backing bidirectional near-real-time Mirror Relations across ArtMeshes,
 * Warp Deformers, and Rotation Deformers.
 *
 * <p>All live mirroring edits write directly to native Cubism objects inside the host's active
 * {@code GroupUndo}, so both mirrored sides remain native, undo atomically in one step, and stay
 * completely independent once unbound.</p>
 */
@CubismEditor
@RequiresPermission("turboism.cubism.model.write")
public interface ObjectMirrorRelationService {

    /**
     * Validates strict vertex-edge topological 1:1 correspondence between two existing objects.
     *
     * @param modelGuid owning Cubism model GUID
     * @param left object A target descriptor
     * @param right object B target descriptor
     * @param axis reflection axis used for spatial pairing
     * @return immutable validation outcome containing diagnostics and proven vertex map
     */
    TopologyCheckResult validateTopology(
            String modelGuid, MirrorRelationTarget left, MirrorRelationTarget right, MirrorAxisSpec axis);

    /**
     * Duplicates one native object into its mirrored counterpart and applies configured parameter
     * mappings in one atomic native Undo transaction.
     *
     * @param request duplication and mirroring specification
     * @return duplication result carrying the created object's identity and resolved parameter rules
     */
    DuplicateMirroredResult duplicateMirrored(DuplicateMirroredRequest request);

    /**
     * Executes a one-shot full synchronization of parameter bindings, keyforms, and enabled channels.
     *
     * @param relation relation definition describing endpoints, axis, and parameter rules
     * @param direction synchronization direction ({@code A -> B} or {@code B -> A})
     * @return synchronization outcome
     */
    MirrorSyncResult syncNow(MirrorRelationDefinition relation, MirrorDirection direction);

    /**
     * Activates live bidirectional synchronization and simultaneous-edit protection for one relation.
     *
     * @param relation relation definition
     * @param listener callback sink for conflict, health, and auto-mapped parameter updates
     * @return registration whose closure unbinds the relation cleanly without altering either object
     */
    Registration activateRelation(MirrorRelationDefinition relation, MirrorRelationListener listener);

    /**
     * Updates configuration of an already active Mirror Relation without interrupting its lifecycle.
     *
     * @param relation updated relation definition carrying the same {@code relationId}
     */
    void updateRelation(MirrorRelationDefinition relation);

    /**
     * Inspects all parameters currently bound to a native object (ordinary and BlendShape).
     *
     * @param modelGuid owning Cubism model GUID
     * @param kind object category
     * @param objectGuid native object GUID
     * @return immutable list of bound parameter descriptors
     */
    List<MirrorBoundParameterInfo> inspectBoundParameters(String modelGuid, MirrorObjectKind kind, String objectGuid);

    /**
     * Lists all parameters defined on the active Cubism model.
     *
     * @param modelGuid owning Cubism model GUID
     * @return immutable list of parameter descriptors
     */
    List<MirrorBoundParameterInfo> listModelParameters(String modelGuid);

    /**
     * Resolves a native object's current target metadata by GUID or ID.
     *
     * @param modelGuid owning Cubism model GUID
     * @param kind object category
     * @param objectIdOrGuid object ID or native GUID string
     * @return target descriptor, or {@code null} if absent
     */
    MirrorRelationTarget resolveTarget(String modelGuid, MirrorObjectKind kind, String objectIdOrGuid);

    /**
     * Selects the specified native object GUIDs in Cubism's editor selection.
     *
     * @param modelGuid owning Cubism model GUID
     * @param objectGuids native object GUIDs to select
     */
    void selectTargets(String modelGuid, List<String> objectGuids);

    /**
     * Reports whether a live Cubism runtime backs this service.
     *
     * @return {@code false} only for {@link #unavailable()}
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed unavailable sentinel.
     *
     * @return shared unavailable sentinel
     */
    static ObjectMirrorRelationService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed sentinel returned when Mirror Relation runtime support is unavailable. */
    enum Unavailable implements ObjectMirrorRelationService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public TopologyCheckResult validateTopology(
                final String modelGuid,
                final MirrorRelationTarget left,
                final MirrorRelationTarget right,
                final MirrorAxisSpec axis) {
            Objects.requireNonNull(modelGuid, "modelGuid");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(axis, "axis");
            return TopologyCheckResult.incompatible(
                    "Mirror relation service is unavailable.",
                    "Host session is inactive or unsupported.",
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0);
        }

        @Override
        public DuplicateMirroredResult duplicateMirrored(final DuplicateMirroredRequest request) {
            Objects.requireNonNull(request, "request");
            return DuplicateMirroredResult.failed("Mirror relation service is unavailable.");
        }

        @Override
        public MirrorSyncResult syncNow(final MirrorRelationDefinition relation, final MirrorDirection direction) {
            Objects.requireNonNull(relation, "relation");
            Objects.requireNonNull(direction, "direction");
            return MirrorSyncResult.failed("Mirror relation service is unavailable.");
        }

        @Override
        public Registration activateRelation(
                final MirrorRelationDefinition relation, final MirrorRelationListener listener) {
            Objects.requireNonNull(relation, "relation");
            Objects.requireNonNull(listener, "listener");
            throw new UnsupportedOperationException("Mirror relation service is unavailable.");
        }

        @Override
        public void updateRelation(final MirrorRelationDefinition relation) {
            Objects.requireNonNull(relation, "relation");
            throw new UnsupportedOperationException("Mirror relation service is unavailable.");
        }

        @Override
        public List<MirrorBoundParameterInfo> inspectBoundParameters(
                final String modelGuid, final MirrorObjectKind kind, final String objectGuid) {
            return List.of();
        }

        @Override
        public List<MirrorBoundParameterInfo> listModelParameters(final String modelGuid) {
            return List.of();
        }

        @Override
        public MirrorRelationTarget resolveTarget(
                final String modelGuid, final MirrorObjectKind kind, final String objectIdOrGuid) {
            return null;
        }

        @Override
        public void selectTargets(final String modelGuid, final List<String> objectGuids) {}
    }
}
