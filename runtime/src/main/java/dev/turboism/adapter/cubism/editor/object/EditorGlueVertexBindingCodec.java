package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorGlueWeightsSelectorContract;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Validated encoder/decoder between SDK {@link GlueVertexBinding} lists and native {@code CGlueSource} arrays. */
final class EditorGlueVertexBindingCodec {

    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;

    public EditorGlueVertexBindingCodec(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = EditorObjectCallSites.open(this.resolver);
    }

    public void requireReadAuthorized() {
        if (!resolver.authorizesFeature(
                EditorGlueWeightsSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueWeightsSelectorContract.CAPABILITY_ID,
                EditorGlueWeightsSelectorContract.READ_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Glue vertex-weight reads require exact verified host evidence.");
        }
    }

    public void requireWriteAuthorized() {
        if (!resolver.authorizesFeature(
                EditorGlueWeightsSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueWeightsSelectorContract.CAPABILITY_ID,
                EditorGlueWeightsSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Glue vertex-weight writes require exact verified host evidence.");
        }
    }

    public List<GlueVertexBinding> read(final Object glueSource) {
        Objects.requireNonNull(glueSource, "glueSource");
        requireReadAuthorized();
        final long[] uids = readUids(glueSource);
        final float[] weights = readWeights(glueSource);
        if ((uids.length & 1) != 0 || weights.length != uids.length) {
            throw new IllegalStateException("Editor Glue vertex bindings and weights have mismatched lengths.");
        }
        if (uids.length == 0) {
            return List.of();
        }
        final Object meshA = callSites.invoke("cubism.editor-model.glue-source.target-art-mesh-a", glueSource);
        final Object meshB = callSites.invoke("cubism.editor-model.glue-source.target-art-mesh-b", glueSource);
        final int[] cached = readCachedIndices(glueSource);
        final HashMap<Long, Integer> uidToIndexA = cachedValid(cached, uids.length) ? null : uidIndexMap(meshA);
        final HashMap<Long, Integer> uidToIndexB = cachedValid(cached, uids.length) ? null : uidIndexMap(meshB);
        final int pairCount = uids.length / 2;
        final var result = new ArrayList<GlueVertexBinding>(pairCount);
        for (int i = 0; i < pairCount; i++) {
            final int indexA;
            final int indexB;
            if (uidToIndexA == null) {
                indexA = cached[i * 2];
                indexB = cached[i * 2 + 1];
            } else {
                final Integer resolvedA = uidToIndexA.get(uids[i * 2]);
                final Integer resolvedB = uidToIndexB.get(uids[i * 2 + 1]);
                if (resolvedA == null || resolvedB == null) {
                    throw new IllegalStateException("Editor Glue vertex UID is absent from target ArtMesh.");
                }
                indexA = resolvedA;
                indexB = resolvedB;
            }
            result.add(new GlueVertexBinding(indexA, indexB, weights[i * 2], weights[i * 2 + 1]));
        }
        return List.copyOf(result);
    }

    public Encoded encode(
            final Object drawableASource, final Object drawableBSource, final List<GlueVertexBinding> bindings) {
        Objects.requireNonNull(drawableASource, "drawableASource");
        Objects.requireNonNull(drawableBSource, "drawableBSource");
        final List<GlueVertexBinding> copy = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        final long[] pointUidsA = editableMeshPointUids(drawableASource, "drawableA");
        final long[] pointUidsB = editableMeshPointUids(drawableBSource, "drawableB");
        final long[] uids = new long[copy.size() * 2];
        final float[] weights = new float[copy.size() * 2];
        final var seenPairs = new HashSet<Long>(copy.size() * 2);
        for (int i = 0; i < copy.size(); i++) {
            final GlueVertexBinding binding = Objects.requireNonNull(copy.get(i), "binding");
            if (binding.vertexIndexA() < 0 || binding.vertexIndexA() >= pointUidsA.length) {
                throw new IllegalArgumentException("vertexIndexA " + binding.vertexIndexA()
                        + " is out of bounds for drawableA (vertexCount=" + pointUidsA.length + ").");
            }
            if (binding.vertexIndexB() < 0 || binding.vertexIndexB() >= pointUidsB.length) {
                throw new IllegalArgumentException("vertexIndexB " + binding.vertexIndexB()
                        + " is out of bounds for drawableB (vertexCount=" + pointUidsB.length + ").");
            }
            final long pairKey = (((long) binding.vertexIndexA()) << 32) | (binding.vertexIndexB() & 0xFFFFFFFFL);
            if (!seenPairs.add(pairKey)) {
                throw new IllegalArgumentException("Duplicate Glue vertex binding pair (" + binding.vertexIndexA()
                        + ", " + binding.vertexIndexB() + ").");
            }
            uids[i * 2] = pointUidsA[binding.vertexIndexA()];
            uids[i * 2 + 1] = pointUidsB[binding.vertexIndexB()];
            weights[i * 2] = binding.weightA();
            weights[i * 2 + 1] = binding.weightB();
        }
        return new Encoded(uids, weights);
    }

    public Encoded snapshotRaw(final Object glueSource) {
        final long[] uids = readUids(glueSource);
        final float[] weights = readWeights(glueSource);
        return new Encoded(Arrays.copyOf(uids, uids.length), Arrays.copyOf(weights, weights.length));
    }

    public void writeRaw(final Object glueSource, final Encoded encoded) {
        callSites.invoke(
                "cubism.editor-model.glue-source.set-bind-vertex-uids",
                glueSource,
                Arrays.copyOf(encoded.bindVertexUids(), encoded.bindVertexUids().length));
        callSites.invoke(
                "cubism.editor-model.glue-source.set-weights",
                glueSource,
                Arrays.copyOf(encoded.weights(), encoded.weights().length));
        callSites.invoke("cubism.editor-model.glue-source.set-updated", glueSource);
    }

    public boolean matchesRaw(final Object glueSource, final Encoded expected) {
        return Arrays.equals(readUids(glueSource), expected.bindVertexUids())
                && Arrays.equals(readWeights(glueSource), expected.weights());
    }

    private long[] readUids(final Object glueSource) {
        final Object raw = callSites.invoke("cubism.editor-model.glue-source.bind-vertex-uids", glueSource);
        if (!(raw instanceof long[] values)) {
            throw new IllegalStateException("Editor Glue bindVertexUids is not a long[].");
        }
        return values;
    }

    private float[] readWeights(final Object glueSource) {
        final Object raw = callSites.invoke("cubism.editor-model.glue-source.weights", glueSource);
        if (!(raw instanceof float[] values)) {
            throw new IllegalStateException("Editor Glue weights is not a float[].");
        }
        return values;
    }

    private int[] readCachedIndices(final Object glueSource) {
        final Object raw = callSites.invoke("cubism.editor-model.glue-source.cached-bind-vertex-indices", glueSource);
        return raw instanceof int[] values ? values : null;
    }

    private static boolean cachedValid(final int[] cached, final int expectedLength) {
        if (cached == null || cached.length != expectedLength) {
            return false;
        }
        for (int index : cached) {
            if (index < 0) return false;
        }
        return true;
    }

    private HashMap<Long, Integer> uidIndexMap(final Object artMeshSource) {
        final long[] uids = editableMeshPointUids(artMeshSource, "target ArtMesh");
        final var map = new HashMap<Long, Integer>(uids.length * 2);
        for (int i = 0; i < uids.length; i++) {
            map.putIfAbsent(uids[i], i);
        }
        return map;
    }

    private long[] editableMeshPointUids(final Object artMeshSource, final String label) {
        if (artMeshSource == null) {
            throw new IllegalStateException("Glue " + label + " is missing.");
        }
        final Object extensionsRaw =
                callSites.invoke("cubism.editor-model.parameter-controllable-source.extensions", artMeshSource);
        if (!(extensionsRaw instanceof List<?> extensions)) {
            throw new IllegalStateException("Editor ArtMesh extensions are unavailable for " + label + ".");
        }
        Object editableMesh = null;
        for (Object extension : extensions) {
            if (extension != null
                    && callSites.isInstance("cubism.editor-model.editable-mesh-extension.class", extension)) {
                editableMesh = callSites.invoke("cubism.editor-model.editable-mesh-extension.mesh", extension);
                break;
            }
        }
        if (editableMesh == null) {
            throw new IllegalStateException("Editable mesh extension is missing for " + label + ".");
        }
        final Object pointsRaw = callSites.invoke("cubism.editor-model.editable-mesh.points", editableMesh);
        if (!(pointsRaw instanceof List<?> points)) {
            throw new IllegalStateException("Editable mesh points are unavailable for " + label + ".");
        }
        final long[] uids = new long[points.size()];
        for (int i = 0; i < points.size(); i++) {
            final Object uidRaw = callSites.invoke("cubism.editor-model.editable-mesh-point.uid", points.get(i));
            if (!(uidRaw instanceof Number number)) {
                throw new IllegalStateException("Editable mesh point UID is not numeric for " + label + ".");
            }
            uids[i] = number.longValue();
        }
        return uids;
    }

    public record Encoded(long[] bindVertexUids, float[] weights) {
        boolean sameAs(final Encoded other) {
            return Arrays.equals(bindVertexUids, other.bindVertexUids) && Arrays.equals(weights, other.weights);
        }
    }
}
