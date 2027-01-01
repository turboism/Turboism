package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.artpath.EditorArtPathPointBindingAccess;
import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathPointBindingSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link EditorArtPathPointBindingAccess} read, write, validation, and Undo/Redo semantics. */
final class EditorArtPathPointBindingAccessTest {

    private static final String M = "cubism.editor-model.";
    private static final String MODEL_IDENTITY = "model-1";
    private static final ArtMeshId FACE_MESH_ID = new ArtMeshId("ArtMeshFace");
    private static final ArtMeshId HAIR_MESH_ID = new ArtMeshId("ArtMeshHair");

    @Test
    void bindReadUpdateUnbindAndUndoRedoRoundTrip() {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeArtPathSource artPathSource = modelSource.artPaths.get(0);
        final FakeUndoStackWriter writer = new FakeUndoStackWriter();
        final VerifiedMemberResolver resolver = bindingResolver();
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final EditorArtPathPointBindingAccess access =
                new EditorArtPathPointBindingAccess(resolver, (id, m) -> {}, core, writer);
        final EditorObjectReadCore.ArtPathRef ref = new EditorObjectReadCore.ArtPathRef("ArtPathStrand", artPathSource);

        // Initially absent extension -> empty list and Optional.empty().
        assertTrue(access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                .isEmpty());
        assertEquals(Optional.empty(), access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0));
        assertTrue(artPathSource.extensions.isEmpty());

        // Bind point 0 to ArtMeshFace triangle (0, 1, 2) -> creates extension on demand via addExtension(..., -1).
        final TriangleSurfacePoint p0Surface = new TriangleSurfacePoint(0, 0.25F, 1, 0.50F, 2, 0.25F);
        access.bindPointToArtMesh(MODEL_IDENTITY, modelSource, modelSource, ref, 0, FACE_MESH_ID, p0Surface);
        assertEquals(1, artPathSource.extensions.size());
        assertEquals(-1, artPathSource.lastAddExtensionIndex);
        assertEquals(1, writer.commitCount.get());

        final ArtPathPointBinding expected0 =
                new ArtPathPointBinding(0, Optional.of("pt-guid-0"), FACE_MESH_ID, p0Surface);
        assertEquals(List.of(expected0), access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref));
        assertEquals(Optional.of(expected0), access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0));
        assertEquals(Optional.empty(), access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 1));

        // Identical re-bind is a no-op (no new undo entry).
        access.bindPointToArtMesh(MODEL_IDENTITY, modelSource, modelSource, ref, 0, FACE_MESH_ID, p0Surface);
        assertEquals(1, writer.commitCount.get());

        // Bind point 1 with permuted triangle vertex order (3, 1, 2) matching mesh triangle (1, 2, 3).
        final TriangleSurfacePoint p1Surface = new TriangleSurfacePoint(3, 0.2F, 1, 0.3F, 2, 0.5F);
        access.bindPointToArtMesh(MODEL_IDENTITY, modelSource, modelSource, ref, 1, FACE_MESH_ID, p1Surface);
        assertEquals(2, writer.commitCount.get());
        assertEquals(
                2,
                access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                        .size());

        // Overwrite point 0 to bind to ArtMeshHair triangle (0, 1, 2).
        final TriangleSurfacePoint p0Updated = new TriangleSurfacePoint(0, 0.5F, 1, 0.25F, 2, 0.25F);
        access.bindPointToArtMesh(MODEL_IDENTITY, modelSource, modelSource, ref, 0, HAIR_MESH_ID, p0Updated);
        assertEquals(3, writer.commitCount.get());
        assertEquals(
                HAIR_MESH_ID,
                access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0)
                        .orElseThrow()
                        .targetArtMeshId());

        // Undo overwrite -> restores ArtMeshFace binding on point 0.
        writer.undo();
        assertEquals(Optional.of(expected0), access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0));

        // Redo overwrite -> restores ArtMeshHair binding on point 0.
        writer.redo();
        assertEquals(
                HAIR_MESH_ID,
                access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0)
                        .orElseThrow()
                        .targetArtMeshId());

        // Unbind point 0 -> only point 1 remains.
        access.unbindPoint(MODEL_IDENTITY, modelSource, modelSource, ref, 0);
        assertEquals(4, writer.commitCount.get());
        assertEquals(Optional.empty(), access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 0));
        assertEquals(
                1,
                access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                        .size());

        // Unbinding an already-unbound point is a no-op.
        access.unbindPoint(MODEL_IDENTITY, modelSource, modelSource, ref, 0);
        assertEquals(4, writer.commitCount.get());

        // Undo unbind -> point 0 restored.
        writer.undo();
        assertEquals(
                2,
                access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                        .size());

        // Unbind all -> clears all bindings; undo restores both; redo clears again.
        access.unbindAllPoints(MODEL_IDENTITY, modelSource, modelSource, ref);
        assertEquals(5, writer.commitCount.get());
        assertTrue(access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                .isEmpty());

        // Unbinding all when already empty is a no-op.
        access.unbindAllPoints(MODEL_IDENTITY, modelSource, modelSource, ref);
        assertEquals(5, writer.commitCount.get());

        writer.undo();
        assertEquals(
                2,
                access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                        .size());
        writer.redo();
        assertTrue(access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref)
                .isEmpty());
    }

    @Test
    void rejectsInvalidPointIndexMissingMeshOutOfBoundsVertexNonExistentTriangleAndStaleHandle() {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeArtPathSource artPathSource = modelSource.artPaths.get(0);
        final FakeUndoStackWriter writer = new FakeUndoStackWriter();
        final VerifiedMemberResolver resolver = bindingResolver();
        final AtomicBoolean current = new AtomicBoolean(true);
        final EditorCurrentGuard guard = (id, m) -> {
            if (!current.get()) {
                throw new IllegalStateException("Cubism model handle is stale");
            }
        };
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, guard, null);
        final EditorArtPathPointBindingAccess access =
                new EditorArtPathPointBindingAccess(resolver, guard, core, writer);
        final EditorObjectReadCore.ArtPathRef ref = new EditorObjectReadCore.ArtPathRef("ArtPathStrand", artPathSource);
        final TriangleSurfacePoint validTriangle = new TriangleSurfacePoint(0, 0.34F, 1, 0.33F, 2, 0.33F);

        // Invalid point index.
        assertThrows(
                IllegalArgumentException.class,
                () -> access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> access.pointBinding(MODEL_IDENTITY, modelSource, modelSource, ref, 2));
        assertThrows(
                IllegalArgumentException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY, modelSource, modelSource, ref, 2, FACE_MESH_ID, validTriangle));
        assertThrows(
                IllegalArgumentException.class,
                () -> access.unbindPoint(MODEL_IDENTITY, modelSource, modelSource, ref, -1));

        // Missing target ArtMeshId.
        assertThrows(
                NoSuchElementException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY,
                        modelSource,
                        modelSource,
                        ref,
                        0,
                        new ArtMeshId("ArtMeshMissing"),
                        validTriangle));

        // Vertex index >= vertexCount (ArtMeshFace has 4 vertices: 0..3).
        final TriangleSurfacePoint outOfBoundsVertex = new TriangleSurfacePoint(0, 0.4F, 1, 0.3F, 4, 0.3F);
        assertThrows(
                IllegalArgumentException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY, modelSource, modelSource, ref, 0, FACE_MESH_ID, outOfBoundsVertex));

        // Valid vertex indices (0, 1, 3) that do NOT form a triangle in ArtMeshFace indices [0,1,2, 1,2,3].
        final TriangleSurfacePoint nonExistentTriangle = new TriangleSurfacePoint(0, 0.4F, 1, 0.3F, 3, 0.3F);
        assertThrows(
                IllegalArgumentException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY, modelSource, modelSource, ref, 0, FACE_MESH_ID, nonExistentTriangle));
        assertEquals(0, writer.commitCount.get());

        // Stale model handle fails closed on both read and write.
        current.set(false);
        assertThrows(
                IllegalStateException.class, () -> access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref));
        assertThrows(
                IllegalStateException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY, modelSource, modelSource, ref, 0, FACE_MESH_ID, validTriangle));
        assertThrows(
                IllegalStateException.class,
                () -> access.unbindPoint(MODEL_IDENTITY, modelSource, modelSource, ref, 0));
        assertThrows(
                IllegalStateException.class,
                () -> access.unbindAllPoints(MODEL_IDENTITY, modelSource, modelSource, ref));

        // Removed ArtPath fails closed via currentArtPath.
        current.set(true);
        modelSource.artPaths.clear();
        assertThrows(
                IllegalStateException.class, () -> access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref));
    }

    @Test
    void failsClosedWhenCapabilityOrWriterIsUnavailable() {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeArtPathSource artPathSource = modelSource.artPaths.get(0);
        final VerifiedMemberResolver emptyResolver = TestVerifiedResolvers.create(
                "5.1.00",
                EditorArtPathPointBindingSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(method(M + "id.value", FakeId.class, "value")),
                FakeModelSource.class.getClassLoader());
        final EditorObjectReadCore core = new EditorObjectReadCore(emptyResolver, (id, m) -> {}, null);
        final EditorArtPathPointBindingAccess access =
                new EditorArtPathPointBindingAccess(emptyResolver, (id, m) -> {}, core, null);
        final EditorObjectReadCore.ArtPathRef ref = new EditorObjectReadCore.ArtPathRef("ArtPathStrand", artPathSource);

        assertThrows(
                UnsupportedOperationException.class,
                () -> access.pointBindings(MODEL_IDENTITY, modelSource, modelSource, ref));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.bindPointToArtMesh(
                        MODEL_IDENTITY,
                        modelSource,
                        modelSource,
                        ref,
                        0,
                        FACE_MESH_ID,
                        new TriangleSurfacePoint(0, 0.34F, 1, 0.33F, 2, 0.33F)));
    }

    private static VerifiedMemberResolver bindingResolver() {
        final List<StaticSelector> selectors = List.of(
                clazz(M + "art-path-source.class", FakeArtPathSource.class),
                method(M + "model-source.all-art-paths", FakeModelSource.class, "allArtPaths"),
                method(M + "model-source.all-art-meshes", FakeModelSource.class, "allArtMeshes"),
                method(M + "parameter-controllable-source.id", FakeNamedSource.class, "id"),
                method(M + "parameter-controllable-source.name", FakeNamedSource.class, "name"),
                method(M + "parameter-controllable-source.guid", FakeNamedSource.class, "guid"),
                method(M + "parameter-controllable-source.extensions", FakeArtPathSource.class, "extensions"),
                method(
                        M + "parameter-controllable-source.add-extension",
                        FakeArtPathSource.class,
                        "addExtension",
                        Object.class,
                        int.class),
                method(M + "id.value", FakeId.class, "value"),
                method(M + "guid.value", FakeGuid.class, "value"),
                clazz(M + "art-mesh-source.class", FakeArtMeshSource.class),
                method(M + "art-mesh-source.guid", FakeArtMeshSource.class, "guid"),
                method(M + "art-mesh-source.positions", FakeArtMeshSource.class, "positions"),
                method(M + "art-mesh-source.indices", FakeArtMeshSource.class, "indices"),
                method(M + "art-path-source.default-key-form", FakeArtPathSource.class, "defaultKeyForm"),
                method(M + "art-path-form.positions", FakeArtPathForm.class, "positions"),
                clazz(M + "art-path-point.class", FakeArtPathPoint.class),
                method(M + "art-path-point.id", FakeArtPathPoint.class, "id"),
                clazz(M + "art-path-point-to-art-mesh-extension.class", FakeExtension.class),
                ctor(M + "art-path-point-to-art-mesh-extension.create", FakeExtension.class, Object.class),
                method(M + "art-path-point-to-art-mesh-extension.bindings", FakeExtension.class, "bindings"),
                method(M + "art-path-point-to-art-mesh-extension.handler", FakeExtension.class, "handler"),
                method(
                        M + "art-path-point-to-art-mesh-extension-handler.create-undo",
                        FakeExtensionHandler.class,
                        "createUndo",
                        String.class),
                clazz(M + "art-path-point-to-art-mesh-binding-data.class", FakeBindingData.class),
                ctor(
                        M + "art-path-point-to-art-mesh-binding-data.create",
                        FakeBindingData.class,
                        Object.class,
                        Object.class),
                method(M + "art-path-point-to-art-mesh-binding-data.guid", FakeBindingData.class, "guid"),
                method(
                        M + "art-path-point-to-art-mesh-binding-data.point-in-triangle",
                        FakeBindingData.class,
                        "pointInTriangle"),
                clazz(M + "art-mesh-point-in-triangle.class", FakePointInTriangle.class),
                ctor(
                        M + "art-mesh-point-in-triangle.create",
                        FakePointInTriangle.class,
                        int.class,
                        float.class,
                        int.class,
                        float.class,
                        int.class,
                        float.class),
                method(M + "art-mesh-point-in-triangle.pt-index-1", FakePointInTriangle.class, "ptIndex1"),
                method(M + "art-mesh-point-in-triangle.weight-1", FakePointInTriangle.class, "weight1"),
                method(M + "art-mesh-point-in-triangle.pt-index-2", FakePointInTriangle.class, "ptIndex2"),
                method(M + "art-mesh-point-in-triangle.weight-2", FakePointInTriangle.class, "weight2"),
                method(M + "art-mesh-point-in-triangle.pt-index-3", FakePointInTriangle.class, "ptIndex3"),
                method(M + "art-mesh-point-in-triangle.weight-3", FakePointInTriangle.class, "weight3"),
                method(M + "undo.add", FakeEdit.class, "add", Object.class));

        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorArtPathPointBindingSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorArtPathPointBindingSelectorContract.CAPABILITY_ID,
                        "cubism.editor-model.read",
                        "cubism.editor-model.art-path-inspector.write"),
                selectors,
                FakeModelSource.class.getClassLoader());
    }

    private static StaticSelector clazz(final String alias, final Class<?> type) {
        return StaticSelector.classSelector(alias, type.getName().replace('.', '/'));
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        try {
            final java.lang.reflect.Method found = owner.getMethod(name, parameterTypes);
            final String descriptor = MethodType.methodType(found.getReturnType(), found.getParameterTypes())
                    .toMethodDescriptorString();
            return StaticSelector.method(alias, owner.getName().replace('.', '/'), name, descriptor);
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static StaticSelector ctor(final String alias, final Class<?> owner, final Class<?>... parameterTypes) {
        try {
            final java.lang.reflect.Constructor<?> found = owner.getConstructor(parameterTypes);
            final String descriptor =
                    MethodType.methodType(void.class, found.getParameterTypes()).toMethodDescriptorString();
            return StaticSelector.constructor(
                    alias, owner.getName().replace('.', '/'), descriptor, java.lang.reflect.Modifier.PUBLIC);
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static final class FakeUndoStackWriter implements EditorAuthoringWriter {
        final AtomicInteger commitCount = new AtomicInteger();
        final Deque<FakeUndoable> undoStack = new ArrayDeque<>();
        final Deque<FakeUndoable> redoStack = new ArrayDeque<>();

        @Override
        public void apply(final EditorAuthoringWrite write) {
            final EditorUndoContribution contribution = write.contribution(() -> true);
            final FakeEdit edit = new FakeEdit();
            contribution.undoAdmission().admit(edit, write.label());
            assertFalse(edit.undoables.isEmpty(), "expected native ACUndoable to be admitted");
            contribution.mutation().run();
            assertTrue(contribution.applied().getAsBoolean(), "expected applied check to hold");
            for (FakeUndoable undoable : edit.undoables) {
                undoable.captureAfter();
                undoStack.push(undoable);
            }
            redoStack.clear();
            commitCount.incrementAndGet();
        }

        void undo() {
            final FakeUndoable top = undoStack.pop();
            top.undo();
            redoStack.push(top);
        }

        void redo() {
            final FakeUndoable top = redoStack.pop();
            top.redo();
            undoStack.push(top);
        }
    }

    public static final class FakeEdit {
        final List<FakeUndoable> undoables = new ArrayList<>();

        public boolean add(final Object undoable) {
            if (undoable instanceof FakeUndoable u) {
                undoables.add(u);
                return true;
            }
            return false;
        }
    }

    public static final class FakeUndoable {
        final String label;
        final FakeExtension extension;
        final Map<Object, Object> beforeSnapshot;
        Map<Object, Object> afterSnapshot;

        FakeUndoable(final String label, final FakeExtension extension) {
            this.label = label;
            this.extension = extension;
            this.beforeSnapshot = new LinkedHashMap<>(extension.bindings);
        }

        void captureAfter() {
            this.afterSnapshot = new LinkedHashMap<>(extension.bindings);
        }

        void undo() {
            extension.bindings.clear();
            extension.bindings.putAll(beforeSnapshot);
        }

        void redo() {
            extension.bindings.clear();
            extension.bindings.putAll(afterSnapshot);
        }
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeGuid {
        private final String value;

        public FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeGuid other && value.equals(other.value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    public abstract static class FakeNamedSource {
        private final FakeId id;
        private final String name;
        private final FakeGuid guid;

        FakeNamedSource(final String id, final String name, final String guid) {
            this.id = new FakeId(id);
            this.name = name;
            this.guid = new FakeGuid(guid);
        }

        public FakeId id() {
            return id;
        }

        public String name() {
            return name;
        }

        public FakeGuid guid() {
            return guid;
        }
    }

    public static final class FakeArtMeshSource extends FakeNamedSource {
        private final float[] positions;
        private final int[] indices;

        FakeArtMeshSource(
                final String id, final String name, final String guid, final float[] positions, final int[] indices) {
            super(id, name, guid);
            this.positions = positions;
            this.indices = indices;
        }

        @Override
        public FakeGuid guid() {
            return super.guid();
        }

        public float[] positions() {
            return positions;
        }

        public int[] indices() {
            return indices;
        }
    }

    public static final class FakeArtPathPoint {
        private final FakeGuid id;

        FakeArtPathPoint(final String guid) {
            this.id = new FakeGuid(guid);
        }

        public FakeGuid id() {
            return id;
        }
    }

    public static final class FakeArtPathForm {
        private final List<FakeArtPathPoint> positions;

        FakeArtPathForm(final List<FakeArtPathPoint> positions) {
            this.positions = positions;
        }

        public List<FakeArtPathPoint> positions() {
            return positions;
        }
    }

    public static final class FakeArtPathSource extends FakeNamedSource {
        final List<Object> extensions = new ArrayList<>();
        final FakeArtPathForm defaultForm;
        int lastAddExtensionIndex = Integer.MIN_VALUE;

        FakeArtPathSource(final String id, final String name, final String guid) {
            super(id, name, guid);
            this.defaultForm =
                    new FakeArtPathForm(List.of(new FakeArtPathPoint("pt-guid-0"), new FakeArtPathPoint("pt-guid-1")));
        }

        public FakeArtPathForm defaultKeyForm() {
            return defaultForm;
        }

        public List<Object> extensions() {
            return extensions;
        }

        public void addExtension(final Object extension, final int index) {
            lastAddExtensionIndex = index;
            if (index < 0 || index >= extensions.size()) {
                extensions.add(extension);
            } else {
                extensions.add(index, extension);
            }
        }
    }

    public static final class FakeExtensionHandler {
        private final FakeExtension extension;

        FakeExtensionHandler(final FakeExtension extension) {
            this.extension = extension;
        }

        public FakeUndoable createUndo(final String label) {
            return new FakeUndoable(label, extension);
        }
    }

    public static final class FakeExtension {
        final Object owner;
        final HashMap<Object, Object> bindings = new HashMap<>();
        final FakeExtensionHandler handler = new FakeExtensionHandler(this);

        public FakeExtension(final Object owner) {
            this.owner = owner;
        }

        public HashMap<Object, Object> bindings() {
            return bindings;
        }

        public FakeExtensionHandler handler() {
            return handler;
        }
    }

    public static final class FakeBindingData {
        private final Object guid;
        private final Object pointInTriangle;

        public FakeBindingData(final Object guid, final Object pointInTriangle) {
            this.guid = guid;
            this.pointInTriangle = pointInTriangle;
        }

        public Object guid() {
            return guid;
        }

        public Object pointInTriangle() {
            return pointInTriangle;
        }
    }

    public static final class FakePointInTriangle {
        private final int ptIndex1;
        private final float weight1;
        private final int ptIndex2;
        private final float weight2;
        private final int ptIndex3;
        private final float weight3;

        public FakePointInTriangle(
                final int ptIndex1,
                final float weight1,
                final int ptIndex2,
                final float weight2,
                final int ptIndex3,
                final float weight3) {
            this.ptIndex1 = ptIndex1;
            this.weight1 = weight1;
            this.ptIndex2 = ptIndex2;
            this.weight2 = weight2;
            this.ptIndex3 = ptIndex3;
            this.weight3 = weight3;
        }

        public int ptIndex1() {
            return ptIndex1;
        }

        public float weight1() {
            return weight1;
        }

        public int ptIndex2() {
            return ptIndex2;
        }

        public float weight2() {
            return weight2;
        }

        public int ptIndex3() {
            return ptIndex3;
        }

        public float weight3() {
            return weight3;
        }
    }

    public static final class FakeModelSource {
        final List<FakeArtPathSource> artPaths = new ArrayList<>();
        final List<FakeArtMeshSource> artMeshes = new ArrayList<>();

        FakeModelSource() {
            artPaths.add(new FakeArtPathSource("ArtPathStrand", "ArtPath Strand", "ap-guid-1"));
            artMeshes.add(new FakeArtMeshSource(
                    FACE_MESH_ID.value(),
                    "Face",
                    "mesh-guid-face",
                    new float[] {0F, 0F, 10F, 0F, 0F, 10F, 10F, 10F},
                    new int[] {0, 1, 2, 1, 2, 3}));
            artMeshes.add(new FakeArtMeshSource(
                    HAIR_MESH_ID.value(), "Hair", "mesh-guid-hair", new float[] {0F, 0F, 5F, 0F, 0F, 5F}, new int[] {
                        0, 1, 2
                    }));
        }

        public List<FakeArtPathSource> allArtPaths() {
            return artPaths;
        }

        public List<FakeArtMeshSource> allArtMeshes() {
            return artMeshes;
        }
    }
}
