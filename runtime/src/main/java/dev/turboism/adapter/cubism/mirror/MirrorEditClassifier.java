package dev.turboism.adapter.cubism.mirror;

import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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

    /**
     * Immutable structural fingerprint of a controllable's keyform grid bindings and morph targets,
     * avoiding per-frame {@code StringBuilder} and UUID string allocations on the hot path.
     */
    static final class StructureSnapshot {
        static final StructureSnapshot EMPTY = new StructureSnapshot(
                new Object[0], new String[0], new float[0][], new Object[0], new String[0], new Float[0], null);

        final Object[] bindingParamGuidObjs;
        final String[] bindingParamGuidStrs;
        final float[][] bindingKeys;
        final Object[] morphTargetParamGuidObjs;
        final String[] morphTargetParamGuidStrs;
        final Float[] morphTargetKeyValues;
        final String legacyKey;

        StructureSnapshot(
                final Object[] bindingParamGuidObjs,
                final String[] bindingParamGuidStrs,
                final float[][] bindingKeys,
                final Object[] morphTargetParamGuidObjs,
                final String[] morphTargetParamGuidStrs,
                final Float[] morphTargetKeyValues) {
            this(
                    bindingParamGuidObjs,
                    bindingParamGuidStrs,
                    bindingKeys,
                    morphTargetParamGuidObjs,
                    morphTargetParamGuidStrs,
                    morphTargetKeyValues,
                    null);
        }

        private StructureSnapshot(
                final Object[] bindingParamGuidObjs,
                final String[] bindingParamGuidStrs,
                final float[][] bindingKeys,
                final Object[] morphTargetParamGuidObjs,
                final String[] morphTargetParamGuidStrs,
                final Float[] morphTargetKeyValues,
                final String legacyKey) {
            this.bindingParamGuidObjs = bindingParamGuidObjs;
            this.bindingParamGuidStrs = bindingParamGuidStrs;
            this.bindingKeys = bindingKeys;
            this.morphTargetParamGuidObjs = morphTargetParamGuidObjs;
            this.morphTargetParamGuidStrs = morphTargetParamGuidStrs;
            this.morphTargetKeyValues = morphTargetKeyValues;
            this.legacyKey = legacyKey;
        }

        static StructureSnapshot fromLegacyKey(final String key) {
            if (key == null || key.isEmpty()) {
                return EMPTY;
            }
            return new StructureSnapshot(
                    new Object[0], new String[0], new float[0][], new Object[0], new String[0], new Float[0], key);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof StructureSnapshot other)) {
                return false;
            }
            if (legacyKey != null || other.legacyKey != null) {
                return Objects.equals(legacyKey, other.legacyKey);
            }
            return Arrays.equals(bindingParamGuidStrs, other.bindingParamGuidStrs)
                    && Arrays.deepEquals(bindingKeys, other.bindingKeys)
                    && Arrays.equals(morphTargetParamGuidStrs, other.morphTargetParamGuidStrs)
                    && Arrays.equals(morphTargetKeyValues, other.morphTargetKeyValues);
        }

        @Override
        public int hashCode() {
            if (legacyKey != null) {
                return legacyKey.hashCode();
            }
            int result = Arrays.hashCode(bindingParamGuidStrs);
            result = 31 * result + Arrays.deepHashCode(bindingKeys);
            result = 31 * result + Arrays.hashCode(morphTargetParamGuidStrs);
            result = 31 * result + Arrays.hashCode(morphTargetKeyValues);
            return result;
        }
    }

    record ObjectSnapshot(
            Map<String, FormSnapshot> forms,
            StructureSnapshot structure,
            Object parentDeformerGuidObj,
            String parentDeformerGuid) {

        ObjectSnapshot(
                final Map<String, FormSnapshot> forms, final String structureKey, final String parentDeformerGuid) {
            this(forms, StructureSnapshot.fromLegacyKey(structureKey), parentDeformerGuid, parentDeformerGuid);
        }
    }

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

        static final EndpointDiff UNCHANGED = new EndpointDiff(false, false, List.of(), List.of(), false);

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
        return classifyDelta(pre, last, cur, channels, false);
    }

    /**
     * Classifies form, structure, and parent-deformer deltas between two snapshots of one endpoint.
     * When {@code capturedAgainstLast} is true, {@code cur} was captured using {@code last} as its
     * previous baseline under {@link #FLOAT_DIFF_EPSILON} semantics, so differing {@code float[]}
     * references already prove geometry changed without a second array scan.
     */
    static EndpointDiff classifyDelta(
            final ObjectSnapshot pre,
            final ObjectSnapshot last,
            final ObjectSnapshot cur,
            final MirrorSyncChannels channels,
            final boolean capturedAgainstLast) {
        if (cur == null) {
            return EndpointDiff.UNCHANGED;
        }
        final boolean reparented = pre != null && !pre.parentDeformerGuid().equals(cur.parentDeformerGuid());
        if (sameInstance(cur, last)) {
            return reparented ? new EndpointDiff(true, false, List.of(), List.of(), false) : EndpointDiff.UNCHANGED;
        }
        final boolean structureChanged = last != null && !last.structure().equals(cur.structure());
        if (last == null) {
            return (!reparented && !structureChanged)
                    ? EndpointDiff.UNCHANGED
                    : new EndpointDiff(reparented, structureChanged, List.of(), List.of(), false);
        }

        Object firstDirtyGeom = null;
        List<Object> dirtyGeometry = null;
        Object firstDirtySync = null;
        List<Object> dirtySync = null;
        boolean anyAttributeChanged = false;

        for (final Map.Entry<String, FormSnapshot> entry : cur.forms().entrySet()) {
            final FormSnapshot prev = last.forms().get(entry.getKey());
            final FormSnapshot curr = entry.getValue();
            if (sameInstance(prev, curr)) {
                continue;
            }
            final boolean geomChanged = !reparented
                    && ((prev != null && formsGeometryDiffer(prev, curr, capturedAgainstLast))
                            || (prev == null && !structureChanged));
            final boolean attrChanged = prev != null && formsAnyAttributeDiffer(prev, curr);
            final boolean syncedAttrChanged = prev != null && formsSyncedAttributeDiffer(prev, curr, channels);

            if (geomChanged) {
                if (firstDirtyGeom == null) {
                    firstDirtyGeom = curr.formRef();
                } else {
                    if (dirtyGeometry == null) {
                        dirtyGeometry = new ArrayList<>();
                        dirtyGeometry.add(firstDirtyGeom);
                    }
                    dirtyGeometry.add(curr.formRef());
                }
            }
            if (geomChanged || syncedAttrChanged) {
                if (firstDirtySync == null) {
                    firstDirtySync = curr.formRef();
                } else {
                    if (dirtySync == null) {
                        dirtySync = new ArrayList<>();
                        dirtySync.add(firstDirtySync);
                    }
                    dirtySync.add(curr.formRef());
                }
            }
            if (attrChanged) {
                anyAttributeChanged = true;
            }
        }
        if (!reparented
                && !structureChanged
                && firstDirtyGeom == null
                && firstDirtySync == null
                && !anyAttributeChanged) {
            return EndpointDiff.UNCHANGED;
        }
        final List<Object> geomList = dirtyGeometry != null
                ? List.copyOf(dirtyGeometry)
                : (firstDirtyGeom != null ? List.of(firstDirtyGeom) : List.of());
        final List<Object> syncList = dirtySync != null
                ? List.copyOf(dirtySync)
                : (firstDirtySync != null ? List.of(firstDirtySync) : List.of());
        return new EndpointDiff(reparented, structureChanged, geomList, syncList, anyAttributeChanged);
    }

    /**
     * Fast-path delta classification when only a single active keyform was inspected and updated
     * against {@code last} under {@link #FLOAT_DIFF_EPSILON} semantics.
     */
    static EndpointDiff classifySingleFormDelta(
            final ObjectSnapshot pre,
            final ObjectSnapshot last,
            final ObjectSnapshot cur,
            final FormSnapshot prevForm,
            final FormSnapshot currForm,
            final MirrorSyncChannels channels) {
        if (cur == null) {
            return EndpointDiff.UNCHANGED;
        }
        final boolean reparented = pre != null && !pre.parentDeformerGuid().equals(cur.parentDeformerGuid());
        if (last == null || sameInstance(prevForm, currForm)) {
            return reparented ? new EndpointDiff(true, false, List.of(), List.of(), false) : EndpointDiff.UNCHANGED;
        }
        final boolean geomChanged = !reparented && formsGeometryDiffer(prevForm, currForm, true);
        final boolean attrChanged = formsAnyAttributeDiffer(prevForm, currForm);
        final boolean syncedAttrChanged = formsSyncedAttributeDiffer(prevForm, currForm, channels);
        if (!reparented && !geomChanged && !syncedAttrChanged && !attrChanged) {
            return EndpointDiff.UNCHANGED;
        }
        final List<Object> geomList = geomChanged ? List.of(currForm.formRef()) : List.of();
        final List<Object> syncList = (geomChanged || syncedAttrChanged) ? List.of(currForm.formRef()) : List.of();
        return new EndpointDiff(reparented, false, geomList, syncList, attrChanged);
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
        return formsGeometryDiffer(a, b, false);
    }

    static boolean formsGeometryDiffer(final FormSnapshot a, final FormSnapshot b, final boolean capturedAgainstLast) {
        if (Math.abs(a.originX() - b.originX()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.originY() - b.originY()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.angle() - b.angle()) > FLOAT_DIFF_EPSILON
                || Math.abs(a.scale() - b.scale()) > FLOAT_DIFF_EPSILON
                || a.reflectX() != b.reflectX()
                || a.reflectY() != b.reflectY()) {
            return true;
        }
        if (a.positions() == b.positions()) {
            return false;
        }
        if (capturedAgainstLast) {
            return true;
        }
        return positionsDiffer(a.positions(), b.positions());
    }

    static boolean sameInstance(final Object a, final Object b) {
        return a == b;
    }

    static boolean positionsDiffer(final float[] a, final float[] b) {
        if (a == b) {
            return false;
        }
        if (a == null || b == null || a.length != b.length) {
            return true;
        }
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > FLOAT_DIFF_EPSILON) {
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
