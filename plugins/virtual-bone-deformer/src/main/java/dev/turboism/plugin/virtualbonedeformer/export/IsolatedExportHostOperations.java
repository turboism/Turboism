package dev.turboism.plugin.virtualbonedeformer.export;

import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;

/**
 * Host seam isolating `.moc3` and `.motion3` export baking onto a disposable document copy,
 * mirroring {@code ProtectedExportOrchestrator}'s zero-pollution guarantee.
 */
public interface IsolatedExportHostOperations {

    /**
     * Immutable snapshot of source document invariants captured before an export session starts.
     *
     * @param modelGuid source model GUID
     * @param documentContentHash SHA-256 or structural fingerprint of the source {@code .cmo3}
     * @param undoStackDepth host Undo stack depth before export
     */
    record SourceInvariants(String modelGuid, String documentContentHash, int undoStackDepth) {}

    /**
     * Handle representing one isolated working copy of the source model.
     *
     * @param copyId unique copy identifier
     * @param sourceModelGuid owning source model GUID
     */
    record IsolatedCopyHandle(String copyId, String sourceModelGuid) {}

    /**
     * Captures source document invariants (content fingerprint and Undo depth) before export.
     *
     * @param modelGuid active source model GUID
     * @return immutable source invariants
     */
    SourceInvariants snapshotSourceInvariants(String modelGuid);

    /**
     * Creates an isolated disposable copy of the active document so baking never mutates the
     * source {@code .cmo3} document or its Undo history.
     *
     * @param modelGuid active source model GUID
     * @return isolated copy handle
     */
    IsolatedCopyHandle cloneToIsolatedCopy(String modelGuid);

    /**
     * Reads rest-pose canvas control points for a bound {@code WarpDeformer} from the isolated copy.
     *
     * @param copy isolated copy handle
     * @param warpDeformerId target WarpDeformer ID
     * @return rest-pose control points
     */
    List<Point2> readWarpRestControlPoints(IsolatedCopyHandle copy, String warpDeformerId);

    /**
     * Applies baked WarpDeformer keyform samples onto the isolated copy (never the source model).
     *
     * @param copy isolated copy handle
     * @param plan baked keyform plan
     */
    void applyWarpBakePlanToCopy(IsolatedCopyHandle copy, WarpDeformerBaker.WarpBakePlan plan);

    /**
     * Applies timeline-sampled baked motion frames onto the isolated copy for {@code .motion3}
     * export.
     *
     * @param copy isolated copy handle
     * @param warpDeformerId target WarpDeformer ID
     * @param framesByTimeSeconds baked control points keyed by monotonic frame timestamp
     */
    void applyMotionFramesToCopy(
            IsolatedCopyHandle copy, String warpDeformerId, Map<Double, List<Point2>> framesByTimeSeconds);

    /**
     * Returns whether this host adapter can deliver a baked export artifact to the user's chosen
     * destination for {@code descriptor}. When {@code false}, callers must not veto or cancel the
     * native Cubism export.
     *
     * @param descriptor export lifecycle descriptor
     * @return {@code true} when this adapter can deliver the exported artifact to its destination
     */
    default boolean canDeliverNativeExport(final ExportLifecycleEvent.Descriptor descriptor) {
        return true;
    }

    /**
     * Triggers the native export ({@code .moc3} or {@code .motion3}) against the isolated copy.
     *
     * @param copy isolated copy handle
     * @param descriptor original export lifecycle descriptor
     */
    void driveNativeExportOnCopy(IsolatedCopyHandle copy, ExportLifecycleEvent.Descriptor descriptor);

    /**
     * Disposes and removes the isolated working copy. Always invoked in a {@code finally} block.
     *
     * @param copy isolated copy handle
     */
    void disposeIsolatedCopy(IsolatedCopyHandle copy);
}
