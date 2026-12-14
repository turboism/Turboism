package dev.turboism.adapter.cubism.mirror;

import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Classifies per-endpoint snapshot deltas so non-deformation edits such as deformer reparenting,
 * draw-order adjustments, and opacity changes pass through when both mirrored endpoints are
 * selected.
 */
final class MirrorEditClassifier {

    static final float FLOAT_DIFF_EPSILON = 1.0E-5f;

    private MirrorEditClassifier() {}

    enum EditAction {
        NO_OP,
        PASS_THROUGH,
        BLOCK_CONFLICT,
        SYNC_LEFT_TO_RIGHT,
        SYNC_RIGHT_TO_LEFT
    }

    record ObjectSnapshot(Map<String, FormSnapshot> forms, String structureKey, String parentDeformerGuid) {}

    record FormSnapshot(
            String formGuid,
            Object formRef,
            int editVersion,
            float[] positions,
            float opacity,
            int drawOrder,
            float originX,
            float originY,
            float angle,
            float scale,
            boolean reflectX,
            boolean reflectY) {}

    record EndpointDiff(
            boolean reparented,
            boolean structureChanged,
            List<Object> dirtyGeometryForms,
            List<Object> dirtySyncForms,
            boolean anyAttributeChanged) {

        boolean geometryChanged() {
            return !dirtyGeometryForms.isEmpty();
        }

        boolean deformationChanged() {
            return geometryChanged() || structureChanged;
        }

        boolean anyChanged() {
            return reparented || deformationChanged() || anyAttributeChanged;
        }
    }

    /** Classifies form, structure, and parent-deformer deltas between two snapshots of one endpoint. */
    static EndpointDiff classifyDelta(
            final ObjectSnapshot pre,
            final ObjectSnapshot last,
            final ObjectSnapshot cur,
            final MirrorSyncChannels channels) {
        if (cur == null) {
            return new EndpointDiff(false, false, List.of(), List.of(), false);
        }
        final boolean reparented = pre != null && !pre.parentDeformerGuid().equals(cur.parentDeformerGuid());
        final boolean structureChanged = last != null && !last.structureKey().equals(cur.structureKey());
        if (last == null) {
            return new EndpointDiff(reparented, structureChanged, List.of(), List.of(), false);
        }

        final List<Object> dirtyGeometry = new ArrayList<>();
        final List<Object> dirtySync = new ArrayList<>();
        boolean anyAttributeChanged = false;

        for (final Map.Entry<String, FormSnapshot> entry : cur.forms().entrySet()) {
            final FormSnapshot prev = last.forms().get(entry.getKey());
            final FormSnapshot curr = entry.getValue();
            final boolean geomChanged = !reparented
                    && ((prev != null && formsGeometryDiffer(prev, curr)) || (prev == null && !structureChanged));
            final boolean attrChanged = prev != null && formsAnyAttributeDiffer(prev, curr);
            final boolean syncedAttrChanged = prev != null && formsSyncedAttributeDiffer(prev, curr, channels);

            if (geomChanged) {
                dirtyGeometry.add(curr.formRef());
            }
            if (geomChanged || syncedAttrChanged) {
                dirtySync.add(curr.formRef());
            }
            if (attrChanged) {
                anyAttributeChanged = true;
            }
        }
        return new EndpointDiff(
                reparented, structureChanged, List.copyOf(dirtyGeometry), List.copyOf(dirtySync), anyAttributeChanged);
    }

    /**
     * Returns true when neither mirrored endpoint is selected and a selected ancestor deformer is
     * compensating child coordinates (for example, Ctrl-dragging a parent deformer's default position).
     */
    static boolean isAncestorDeformerCompensation(
            final boolean leftSelected,
            final boolean rightSelected,
            final boolean leftHasSelectedAncestor,
            final boolean rightHasSelectedAncestor) {
        return !leftSelected && !rightSelected && (leftHasSelectedAncestor || rightHasSelectedAncestor);
    }

    /** Decides whether an interactive update tick should pass through, block, or mirror-sync. */
    static EditAction decideUpdateAction(
            final EndpointDiff diffA,
            final EndpointDiff diffB,
            final boolean bothSelected,
            final boolean sessionBlocked) {
        return decideUpdateAction(diffA, diffB, bothSelected, sessionBlocked, false);
    }

    /**
     * Decides whether an update tick should pass through, block, or mirror-sync, allowing
     * simultaneous geometry updates for explicit bulk commands such as Synthesize Corners.
     */
    static EditAction decideUpdateAction(
            final EndpointDiff diffA,
            final EndpointDiff diffB,
            final boolean bothSelected,
            final boolean sessionBlocked,
            final boolean allowSimultaneousBulkCommand) {
        if (!diffA.anyChanged() && !diffB.anyChanged()) {
            return EditAction.NO_OP;
        }
        final boolean geomA = diffA.geometryChanged();
        final boolean geomB = diffB.geometryChanged();
        if (!geomA && !geomB) {
            if (diffA.reparented() || diffB.reparented()) {
                return EditAction.PASS_THROUGH;
            }
            final boolean structA = diffA.structureChanged();
            final boolean structB = diffB.structureChanged();
            if (structA || structB) {
                if (bothSelected || (structA && structB)) {
                    return EditAction.PASS_THROUGH;
                }
                if (sessionBlocked) {
                    return EditAction.BLOCK_CONFLICT;
                }
                return structA ? EditAction.SYNC_LEFT_TO_RIGHT : EditAction.SYNC_RIGHT_TO_LEFT;
            }
            if (bothSelected || (diffA.anyAttributeChanged() && diffB.anyAttributeChanged())) {
                return EditAction.PASS_THROUGH;
            }
            final boolean syncA = !diffA.dirtySyncForms().isEmpty();
            final boolean syncB = !diffB.dirtySyncForms().isEmpty();
            if (!syncA && !syncB) {
                return EditAction.PASS_THROUGH;
            }
            if (sessionBlocked) {
                return EditAction.BLOCK_CONFLICT;
            }
            return syncA ? EditAction.SYNC_LEFT_TO_RIGHT : EditAction.SYNC_RIGHT_TO_LEFT;
        }
        if (allowSimultaneousBulkCommand && (bothSelected || (geomA && geomB))) {
            return EditAction.PASS_THROUGH;
        }
        if (sessionBlocked || bothSelected || (geomA && geomB)) {
            return EditAction.BLOCK_CONFLICT;
        }
        return geomA ? EditAction.SYNC_LEFT_TO_RIGHT : EditAction.SYNC_RIGHT_TO_LEFT;
    }

    /** Returns true when end-of-edit verification must revert a conflicting simultaneous deformation. */
    static boolean shouldBlockAtEndEdit(
            final EndpointDiff trailingA,
            final EndpointDiff trailingB,
            final EndpointDiff sessionA,
            final EndpointDiff sessionB,
            final boolean bothSelected) {
        return shouldBlockAtEndEdit(trailingA, trailingB, sessionA, sessionB, bothSelected, false);
    }

    /**
     * Returns true when end-of-edit verification must revert a conflicting simultaneous deformation,
     * passing through explicit bulk commands such as Synthesize Corners.
     */
    static boolean shouldBlockAtEndEdit(
            final EndpointDiff trailingA,
            final EndpointDiff trailingB,
            final EndpointDiff sessionA,
            final EndpointDiff sessionB,
            final boolean bothSelected,
            final boolean allowSimultaneousBulkCommand) {
        if (allowSimultaneousBulkCommand) {
            return false;
        }
        final boolean trailingGeomA = trailingA.geometryChanged();
        final boolean trailingGeomB = trailingB.geometryChanged();
        final boolean sessionGeomA = sessionA.geometryChanged();
        final boolean sessionGeomB = sessionB.geometryChanged();
        return (trailingGeomA && trailingGeomB)
                || (bothSelected && (trailingGeomA || trailingGeomB || sessionGeomA || sessionGeomB));
    }

    static boolean formsGeometryDiffer(final FormSnapshot a, final FormSnapshot b) {
        if (Math.abs(a.originX() - b.originX()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.originY() - b.originY()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.angle() - b.angle()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.scale() - b.scale()) > FLOAT_DIFF_EPSILON
                || a.reflectX() != b.reflectX()
                || a.reflectY() != b.reflectY()) {
            return true;
        }
        if (a.positions() == null && b.positions() == null) {
            return false;
        }
        if (a.positions() == null || b.positions() == null || a.positions().length != b.positions().length) {
            return true;
        }
        for (int i = 0; i < a.positions().length; i++) {
            if (Math.abs(a.positions()[i] - b.positions()[i]) > FLOAT_DIFF_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static boolean formsAnyAttributeDiffer(final FormSnapshot a, final FormSnapshot b) {
        return a.drawOrder() != b.drawOrder() || Math.abs(a.opacity() - b.opacity()) > FLOAT_DIFF_EPSILON;
    }

    private static boolean formsSyncedAttributeDiffer(
            final FormSnapshot a, final FormSnapshot b, final MirrorSyncChannels channels) {
        return (channels.drawOrder() && a.drawOrder() != b.drawOrder())
                || (channels.opacity() && Math.abs(a.opacity() - b.opacity()) > FLOAT_DIFF_EPSILON);
    }
}
