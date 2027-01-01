package dev.turboism.exportsettings.orchestration;

import dev.turboism.exportsettings.moc3.Moc3ArtMeshMerger;
import dev.turboism.sdk.cubism.core.OwnedCanvasInfo;
import dev.turboism.sdk.cubism.core.OwnedModel;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private Core model behavior oracle and frame drift comparator for staged {@code .moc3}
 * validation.
 */
final class ProtectedExportBehaviorValidator {

    private ProtectedExportBehaviorValidator() {}

    /**
     * Behavior oracle: replays the exact sample sequence the host captured on the disposable copy (post-flatten)
     * against the staged model and compares evaluated vertex positions element-wise within {@link
     * #ProtectedExportStaging.BEHAVIOR_TOLERANCE}. This is the sampled-behavior proof AC08 requires beyond the structural parameter
     * contract — a flattened/baked binding that changed geometry shows up as positional drift. Fail-closed: no
     * writable parameter seam or zero comparable drawables is a rejection, not a skip.
     */
    static ProtectedExportStaging.MocFailure validateBehavior(
            final ProtectedExportStaging.CoreParameterWriter parameterWriter,
            final OwnedModel model,
            final ProtectedExportStaging.BehaviorSnapshot snapshot,
            final ProtectedExportStaging.HardeningValidation hardening) {
        if (snapshot == null) {
            return null;
        }
        if (parameterWriter == null) {
            return new ProtectedExportStaging.MocFailure("protected-export.moc3-behavior-oracle-absent", null);
        }
        final Map<String, String> paramRemap = hardening.parameterIdRemap();
        final Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance = hardening.mergeProvenance();
        // Baseline: reset every parameter to its (contract-verified) default.
        final Map<String, Float> defaults = new java.util.LinkedHashMap<>();
        for (var parameter : model.parameters()) {
            defaults.put(parameter.id(), parameter.defaultValue());
        }
        try {
            for (Map.Entry<String, Float> entry : defaults.entrySet()) {
                parameterWriter.writeParameterValue(model, entry.getKey(), entry.getValue());
            }
            model.update();
            final int[] compared = {0};
            ProtectedExportStaging.MocFailure failure =
                    compareFrame("baseline", snapshot.baseline(), model, mergeProvenance, compared);
            if (failure != null) {
                return failure;
            }
            for (int index = 0; index < snapshot.samples().size(); index++) {
                final ProtectedExportStaging.BehaviorSample sample =
                        snapshot.samples().get(index);
                final String stagedParamId = paramRemap.getOrDefault(sample.parameterId(), sample.parameterId());
                if (!defaults.containsKey(stagedParamId)) {
                    return new ProtectedExportStaging.MocFailure(
                            "protected-export.moc3-behavior-parameter-absent", "id=" + stagedParamId);
                }
                parameterWriter.writeParameterValue(model, stagedParamId, sample.value());
                model.update();
                failure = compareFrame(
                        "sample=" + index + " param=" + stagedParamId + " value=" + sample.value(),
                        snapshot.frames().get(index),
                        model,
                        mergeProvenance,
                        compared);
                // Isolate the next sample — and never leave a sampled value
                // behind on the failure path either.
                parameterWriter.writeParameterValue(model, stagedParamId, defaults.get(stagedParamId));
                if (failure != null) {
                    return failure;
                }
            }
            if (compared[0] == 0) {
                return new ProtectedExportStaging.MocFailure(
                        "protected-export.moc3-behavior-unverifiable", "no snapshot drawable present in output");
            }
            return null;
        } catch (RuntimeException failure) {
            final String message = failure.getMessage();
            return new ProtectedExportStaging.MocFailure(
                    "protected-export.moc3-behavior-eval-failed",
                    failure.getClass().getSimpleName() + ": "
                            + (message == null ? "" : message.substring(0, Math.min(160, message.length()))));
        } finally {
            // Restore every touched parameter to its default so a rejected or
            // partially replayed validation cannot leave sampled values behind.
            for (Map.Entry<String, Float> entry : defaults.entrySet()) {
                try {
                    parameterWriter.writeParameterValue(model, entry.getKey(), entry.getValue());
                } catch (RuntimeException ignored) {
                    // Best-effort restore: the staged model is task-owned and
                    // discarded after validation either way.
                }
            }
        }
    }

    /**
     * Compares one captured frame against the model's freshly re-projected drawable positions, splitting merged
     * drawables back into their exact pre-merge source slices when {@code mergeProvenance} is non-empty.
     */
    private static ProtectedExportStaging.MocFailure compareFrame(
            final String label,
            final Map<String, float[]> expected,
            final OwnedModel model,
            final Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance,
            final int[] compared) {
        if (expected == null || expected.isEmpty()) {
            return null;
        }
        final Map<String, List<Float>> positions = new java.util.LinkedHashMap<>();
        if (mergeProvenance == null || mergeProvenance.isEmpty()) {
            for (var drawable : model.drawables()) {
                positions.put(drawable.id(), drawable.vertexPositions());
            }
        } else {
            for (var drawable : model.drawables()) {
                final List<Float> mergedPositions = drawable.vertexPositions();
                final List<Moc3ArtMeshMerger.MergedSlice> slices = mergeProvenance.get(drawable.id());
                if (slices == null || slices.isEmpty()) {
                    positions.put(drawable.id(), mergedPositions);
                    continue;
                }
                for (Moc3ArtMeshMerger.MergedSlice slice : slices) {
                    final int end = slice.vertexFloatOffset() + slice.vertexFloatCount();
                    if (slice.vertexFloatOffset() < 0 || end > mergedPositions.size()) {
                        return new ProtectedExportStaging.MocFailure(
                                "protected-export.moc3-behavior-drift",
                                label + " drawable=" + drawable.id() + " merged-slice-out-of-bounds");
                    }
                    positions.put(slice.originalDrawableId(), mergedPositions.subList(slice.vertexFloatOffset(), end));
                }
            }
        }
        // Host-evaluated frames are captured in canvas pixels; Core drawable
        // vertex positions live in origin-centered moc model space with Y
        // pointing up (canvas Y points down). Verified r35/r36:
        //   canvasX =  mocX*ppu + originX   (0.32898822*1000+500 = 828.98822)
        //   canvasY = -mocY*ppu + originY   (-0.4159348*1000+500 = 84.0652)
        final OwnedCanvasInfo canvas = model.canvasInfo();
        final float ppu = canvas.pixelsPerUnit();
        final float originX = canvas.originXPixels();
        final float originY = canvas.originYPixels();
        float worst = 0f;
        String worstDrawable = null;
        int worstIndex = -1;
        float worstExpected = 0f;
        float worstActual = 0f;
        int driftedTotal = 0;
        for (Map.Entry<String, float[]> entry : expected.entrySet()) {
            final float[] expectedPositions = entry.getValue();
            // A corrupt snapshot frame is a rejection even when the drawable
            // was legitimately dropped from the output — corrupt evidence can
            // never stand in for a comparison.
            final String invalid = invalidPositions(expectedPositions);
            if (invalid != null) {
                return new ProtectedExportStaging.MocFailure(
                        "protected-export.moc3-behavior-drift",
                        label + " drawable=" + entry.getKey() + " invalid-snapshot:" + invalid);
            }
            final List<Float> actual = positions.get(entry.getKey());
            if (actual == null) {
                continue;
            }
            if (actual.isEmpty() || (actual.size() & 1) != 0) {
                return new ProtectedExportStaging.MocFailure(
                        "protected-export.moc3-behavior-drift",
                        label + " drawable=" + entry.getKey() + " invalid-output-vertices=" + actual.size());
            }
            if (actual.size() != expectedPositions.length) {
                return new ProtectedExportStaging.MocFailure(
                        "protected-export.moc3-behavior-drift",
                        label + " drawable=" + entry.getKey()
                                + " vertex-count " + actual.size()
                                + "!=" + expectedPositions.length);
            }
            compared[0]++;
            for (int i = 0; i < expectedPositions.length; i++) {
                final float actualValue = actual.get(i);
                if (!Float.isFinite(actualValue)) {
                    return new ProtectedExportStaging.MocFailure(
                            "protected-export.moc3-behavior-drift",
                            label + " drawable=" + entry.getKey() + " non-finite-output-index=" + i);
                }
                final float projected = (i & 1) == 0 ? actualValue * ppu + originX : -actualValue * ppu + originY;
                final float delta = Math.abs(projected - expectedPositions[i]);
                if (delta > worst) {
                    worst = delta;
                    worstDrawable = entry.getKey();
                    worstIndex = i;
                    worstExpected = expectedPositions[i];
                    worstActual = projected;
                    driftedTotal++;
                }
            }
        }
        if (worst > ProtectedExportStaging.BEHAVIOR_TOLERANCE) {
            return new ProtectedExportStaging.MocFailure(
                    "protected-export.moc3-behavior-drift",
                    label + " drawable=" + worstDrawable + " index=" + worstIndex
                            + " expected=" + worstExpected + " actual=" + worstActual
                            + " delta=" + worst + " drifted=" + driftedTotal
                            + " canvas=" + canvas.widthPixels() + "x"
                            + canvas.heightPixels() + " origin=("
                            + canvas.originXPixels() + "," + canvas.originYPixels()
                            + ") ppu=" + canvas.pixelsPerUnit());
        }
        return null;
    }

    /**
     * Compares the pre-flatten snapshot (keyed by authored source GUID) against the post-flatten/post-obfuscation
     * snapshot (keyed by drawable token) over the GUID→token mapping. Returns null when behavior is equivalent
     * within {@link #ProtectedExportStaging.BEHAVIOR_TOLERANCE}, otherwise a bounded drift detail. Fail-closed: every authored GUID must
     * resolve and appear on the transformed side, no unmapped transformed drawable is accepted, and at least one
     * drawable must actually be compared.
     * @param original the original
     * @param transformed the transformed
     * @param guidToToken the guid to token
     * @return the behavior drift
     */
    public static String behaviorDrift(
            final ProtectedExportStaging.BehaviorSnapshot original,
            final ProtectedExportStaging.BehaviorSnapshot transformed,
            final Map<String, String> guidToToken) {
        if (original == null || transformed == null || guidToToken == null) {
            return "snapshot-or-mapping-absent";
        }
        if (!original.samples().equals(transformed.samples())) {
            return "sample-sequence-mismatch";
        }
        final int[] compared = {0};
        String drift = frameDrift("baseline", original.baseline(), transformed.baseline(), guidToToken, compared);
        for (int i = 0; drift == null && i < original.frames().size(); i++) {
            drift = frameDrift(
                    "sample=" + i,
                    original.frames().get(i),
                    transformed.frames().get(i),
                    guidToToken,
                    compared);
        }
        if (drift == null && compared[0] == 0) {
            drift = "no-comparable-drawables";
        }
        return drift;
    }

    private static String frameDrift(
            final String label,
            final Map<String, float[]> original,
            final Map<String, float[]> transformed,
            final Map<String, String> guidToToken,
            final int[] compared) {
        // Coverage is driven by the plan, not by either frame's key set: a mesh
        // missing from BOTH snapshots must still reject, never be equivalent.
        for (Map.Entry<String, String> entry : guidToToken.entrySet()) {
            final String guid = entry.getKey();
            final String token = entry.getValue();
            final float[] expected = original.get(guid);
            if (expected == null) {
                return label + " guid=" + guid + " missing-original";
            }
            final float[] actual = transformed.get(token);
            if (actual == null) {
                return label + " drawable=" + token + " missing-transformed";
            }
            String invalid = invalidPositions(expected);
            if (invalid != null) {
                return label + " guid=" + guid + " invalid-original:" + invalid;
            }
            invalid = invalidPositions(actual);
            if (invalid != null) {
                return label + " drawable=" + token + " invalid-transformed:" + invalid;
            }
            if (actual.length != expected.length) {
                return label + " drawable=" + token + " vertex-count " + actual.length + "!=" + expected.length;
            }
            compared[0]++;
            int drifted = 0;
            int firstDrift = -1;
            double sumDx = 0;
            double sumDy = 0;
            float worstDelta = 0;
            for (int i = 0; i < expected.length; i++) {
                final float delta = Math.abs(actual[i] - expected[i]);
                if (delta > ProtectedExportStaging.BEHAVIOR_TOLERANCE) {
                    drifted++;
                    if (firstDrift < 0) {
                        firstDrift = i;
                    }
                    if (delta > worstDelta) {
                        worstDelta = delta;
                    }
                    final int pair = i & ~1;
                    sumDx += actual[pair] - expected[pair];
                    sumDy += actual[pair + 1] - expected[pair + 1];
                }
            }
            if (drifted > 0) {
                return label + " drawable=" + token + " index=" + firstDrift
                        + " delta=" + worstDelta
                        + " drifted=" + drifted + "/" + expected.length
                        + " meanDelta=(" + (sumDx / drifted) + ","
                        + (sumDy / drifted) + ")";
            }
        }
        for (String key : original.keySet()) {
            if (!guidToToken.containsKey(key)) {
                return label + " guid=" + key + " unmapped-original";
            }
        }
        final Set<String> mapped = new HashSet<>(guidToToken.values());
        for (String key : transformed.keySet()) {
            if (!mapped.contains(key)) {
                return label + " drawable=" + key + " unexpected-transformed";
            }
        }
        return null;
    }

    /**
     * Frame coordinates are xy pairs: a drawable must contribute a non-empty, even-length, all-finite array. NaN
     * or Infinity can never be equivalent — {@code Math.abs(NaN - x) > tolerance} is false, so finiteness is a
     * hard precondition, not part of the delta check.
     */
    private static String invalidPositions(final float[] positions) {
        if (positions.length == 0) {
            return "empty";
        }
        if ((positions.length & 1) != 0) {
            return "odd-length=" + positions.length;
        }
        for (int i = 0; i < positions.length; i++) {
            if (!Float.isFinite(positions[i])) {
                return "non-finite-index=" + i;
            }
        }
        return null;
    }

    /** {@code actual \ expected} for float key sets. */
    private static Set<Float> floatDiff(final Set<Float> actual, final Set<Float> expected) {
        final Set<Float> out = new LinkedHashSet<>(actual);
        expected.forEach(out::remove);
        return out;
    }
}
