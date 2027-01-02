package dev.turboism.adapter.cubism.editor.object.read;

import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.iterable;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.list;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.stale;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.unavailable;

import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.ArtPathRef;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.DeformerRef;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.GlueRef;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.Kind;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.NamedSource;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface.ObjectRef;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Snapshot construction, ref projection, liveness validation, and mask-resolution collaborator for
 * {@code EditorObjectReadCore}.
 *
 * <p>Operates strictly on {@link EditorObjectReadSessionContext} and {@link
 * EditorObjectReadProjectionOps} with zero reverse references back to {@code editor.object}.
 */
public final class EditorObjectReadSnapshotOps {

    private final EditorObjectReadSessionContext session;
    private final EditorObjectReadProjectionOps projection;

    /**
     * Creates a new snapshot helper bound to the given read session and projection collaborator.
     *
     * @param session shared read session context
     * @param projection shared projection collaborator
     */
    public EditorObjectReadSnapshotOps(
            final EditorObjectReadSessionContext session, final EditorObjectReadProjectionOps projection) {
        this.session = Objects.requireNonNull(session, "session");
        this.projection = Objects.requireNonNull(projection, "projection");
    }

    /**
     * Validated ArtMesh source and instance bijection snapshot.
     *
     * @param sources ordered ArtMesh sources
     * @param instancesBySource identity map from source to live instance
     */
    public record ArtMeshSnapshot(List<?> sources, IdentityHashMap<Object, Object> instancesBySource) {
        /**
         * Returns whether the snapshot contains the given source.
         *
         * @param source source
         * @return true if present
         */
        public boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        /**
         * Returns the live instance bound to the given source.
         *
         * @param source source
         * @return live instance
         */
        public Object instance(final Object source) {
            return instancesBySource.get(source);
        }
    }

    /**
     * Validated Deformer source, instance, and kind snapshot.
     *
     * @param sources ordered Deformer sources
     * @param instancesBySource identity map from source to live instance
     * @param kindsBySource identity map from source to kind
     */
    public record DeformerSnapshot(
            List<?> sources,
            IdentityHashMap<Object, Object> instancesBySource,
            IdentityHashMap<Object, Kind> kindsBySource) {
        /**
         * Returns whether the snapshot contains the given source.
         *
         * @param source source
         * @return true if present
         */
        public boolean contains(final Object source) {
            return instancesBySource.containsKey(source);
        }

        /**
         * Returns the live instance bound to the given source.
         *
         * @param source source
         * @return live instance
         */
        public Object instance(final Object source) {
            return instancesBySource.get(source);
        }

        /**
         * Returns the deformer kind for the given source.
         *
         * @param source source
         * @return deformer kind
         */
        public Kind kind(final Object source) {
            return kindsBySource.get(source);
        }
    }

    /**
     * Validated Glue source snapshot.
     *
     * @param sources ordered Glue sources
     * @param sourceIdentities identity membership set
     */
    public record GlueSnapshot(List<?> sources, IdentityHashMap<Object, Boolean> sourceIdentities) {
        /**
         * Returns whether the snapshot contains the given source.
         *
         * @param source source
         * @return true if present
         */
        public boolean contains(final Object source) {
            return sourceIdentities.containsKey(source);
        }
    }

    /**
     * Validated ArtPath source snapshot.
     *
     * @param sources ordered ArtPath sources
     * @param indexBySource identity map from source to positional index
     */
    public record ArtPathSnapshot(List<?> sources, IdentityHashMap<Object, Integer> indexBySource) {
        /**
         * Returns whether the snapshot contains the given source.
         *
         * @param source source
         * @return true if present
         */
        public boolean contains(final Object source) {
            return indexBySource.containsKey(source);
        }

        /**
         * Returns the positional index for the given source, or {@code null} if absent.
         *
         * @param source source
         * @return positional index or null
         */
        public Integer index(final Object source) {
            return indexBySource.get(source);
        }
    }

    /**
     * Reads and validates the ArtMesh source/instance bijection for the active model.
     *
     * @param source host model source
     * @param model live host model
     * @return validated ArtMesh snapshot
     */
    public ArtMeshSnapshot readArtMeshSnapshot(final Object source, final Object model) {
        final GeneratedEditorObjectReadSessionCallSites handles = session.handles();
        final List<?> sources =
                list(handles.modelSourceAllArtMeshes().invoke(source), "Editor ArtMesh source collection");
        final List<?> instances = list(handles.modelAllArtMeshes().invoke(model), "Editor ArtMesh instance collection");
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            if (!handles.artMeshClass().isInstance(instance)) {
                throw unavailable("Editor ArtMesh instance type is invalid.");
            }
            final Object objectSource = handles.artMeshSource().invoke(instance);
            if (!sourceIdentities.containsKey(objectSource)
                    || !handles.artMeshSourceClass().isInstance(objectSource)
                    || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor ArtMesh source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            if (!handles.artMeshSourceClass().isInstance(objectSource)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            if (!instancesBySource.containsKey(objectSource) || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor ArtMesh source has no active instance.");
            }
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor ArtMesh instance has no source.");
        }
        return new ArtMeshSnapshot(sources, instancesBySource);
    }

    /**
     * Reads and validates the Deformer source/instance bijection and kinds for the active model.
     *
     * @param source host model source
     * @param model live host model
     * @return validated Deformer snapshot
     */
    public DeformerSnapshot readDeformerSnapshot(final Object source, final Object model) {
        final GeneratedEditorObjectReadSessionCallSites handles = session.handles();
        final List<?> sources =
                list(handles.modelSourceAllDeformers().invoke(source), "Editor Deformer source collection");
        final List<?> instances =
                list(handles.modelAllDeformers().invoke(model), "Editor Deformer instance collection");
        final IdentityHashMap<Object, Boolean> sourceIdentities = new IdentityHashMap<>();
        for (Object objectSource : sources) sourceIdentities.put(objectSource, Boolean.TRUE);
        final IdentityHashMap<Object, Object> instancesBySource = new IdentityHashMap<>();
        for (Object instance : instances) {
            final Object objectSource = handles.deformerSource().invoke(instance);
            if (!sourceIdentities.containsKey(objectSource) || instancesBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor Deformer source/instance binding is invalid.");
            }
        }
        final IdentityHashMap<Object, Kind> kindsBySource = new IdentityHashMap<>();
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object objectSource : sources) {
            final Object instance = instancesBySource.get(objectSource);
            if (instance == null || seenSources.put(objectSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Deformer source has no active instance.");
            }
            kindsBySource.put(objectSource, deformerKind(instance, objectSource));
        }
        if (instancesBySource.size() != sources.size()) {
            throw unavailable("Editor Deformer instance has no source.");
        }
        return new DeformerSnapshot(sources, instancesBySource, kindsBySource);
    }

    /**
     * Classifies a live deformer instance/source pair as Warp or Rotation.
     *
     * @param instance live deformer instance
     * @param objectSource host deformer source
     * @return deformer kind
     */
    public Kind deformerKind(final Object instance, final Object objectSource) {
        final GeneratedEditorObjectReadSessionCallSites h = session.handles();
        if (h.warpClass().isInstance(instance) && h.warpSourceClass().isInstance(objectSource)) return Kind.WARP;
        if (h.rotationClass().isInstance(instance) && h.rotationSourceClass().isInstance(objectSource)) {
            return Kind.ROTATION;
        }
        throw unavailable("Editor Deformer type is unsupported by this verified projection.");
    }

    /**
     * Reads and validates the Glue source collection for the active model.
     *
     * @param source host model source
     * @return validated Glue snapshot
     */
    public GlueSnapshot readGlueSnapshot(final Object source) {
        final GeneratedEditorObjectReadSessionCallSites handles = session.handles();
        final List<?> sources = list(handles.modelSourceAllGlues().invoke(source), "Editor Glue source collection");
        final IdentityHashMap<Object, Boolean> seenSources = new IdentityHashMap<>();
        for (Object glueSource : sources) {
            if (!handles.glueSourceClass().isInstance(glueSource)) {
                throw unavailable("Editor Glue source type is invalid.");
            }
            if (seenSources.put(glueSource, Boolean.TRUE) != null) {
                throw unavailable("Editor Glue identifiers are not unique.");
            }
        }
        return new GlueSnapshot(sources, seenSources);
    }

    /**
     * Reads and validates the ArtPath source collection for the active model.
     *
     * @param source host model source
     * @return validated ArtPath snapshot
     */
    public ArtPathSnapshot readArtPathSnapshot(final Object source) {
        final GeneratedEditorObjectReadSessionCallSites handles = session.handles();
        final List<?> sources =
                list(handles.modelSourceAllArtPaths().invoke(source), "Editor ArtPath source collection");
        final IdentityHashMap<Object, Integer> indexBySource = new IdentityHashMap<>();
        for (int index = 0; index < sources.size(); index++) {
            final Object artPathSource = sources.get(index);
            if (!handles.artPathSourceClass().isInstance(artPathSource)) {
                throw unavailable("Editor ArtPath source type is invalid.");
            }
            if (indexBySource.put(artPathSource, index) != null) {
                throw unavailable("Editor ArtPath identifiers are not unique.");
            }
        }
        return new ArtPathSnapshot(sources, indexBySource);
    }

    /**
     * Projects an ArtMesh snapshot into unique {@link ObjectRef} records.
     *
     * @param snapshot ArtMesh snapshot
     * @return immutable list of ArtMesh refs
     */
    public List<ObjectRef> projectMeshes(final ArtMeshSnapshot snapshot) {
        final ArrayList<ObjectRef> values = new ArrayList<>(snapshot.sources().size());
        final HashSet<String> ids = new HashSet<>();
        for (Object objectSource : snapshot.sources()) {
            final String id = projection.objectId(objectSource);
            if (!ids.add(id)) throw unavailable("Editor ArtMesh identifiers are not unique.");
            values.add(new ObjectRef(id, objectSource, snapshot.instance(objectSource)));
        }
        return List.copyOf(values);
    }

    /**
     * Projects a Deformer snapshot into unique {@link DeformerRef} records.
     *
     * @param snapshot Deformer snapshot
     * @return immutable list of Deformer refs
     */
    public List<DeformerRef> projectDeformers(final DeformerSnapshot snapshot) {
        final ArrayList<DeformerRef> values = new ArrayList<>(snapshot.sources().size());
        final HashSet<String> ids = new HashSet<>();
        for (Object objectSource : snapshot.sources()) {
            final String id = projection.objectId(objectSource);
            if (!ids.add(id)) throw unavailable("Editor Deformer identifiers are not unique.");
            values.add(new DeformerRef(id, objectSource, snapshot.instance(objectSource), snapshot.kind(objectSource)));
        }
        return List.copyOf(values);
    }

    /**
     * Projects a Glue snapshot into unique {@link GlueRef} records.
     *
     * @param snapshot Glue snapshot
     * @return immutable list of Glue refs
     */
    public List<GlueRef> projectGlues(final GlueSnapshot snapshot) {
        final List<?> sources = snapshot.sources();
        final ArrayList<GlueRef> values = new ArrayList<>(sources.size());
        final HashSet<String> ids = new HashSet<>();
        for (Object glueSource : sources) {
            final String id = projection.objectId(glueSource);
            if (!ids.add(id)) throw unavailable("Editor Glue identifiers are not unique.");
            values.add(new GlueRef(id, glueSource));
        }
        return List.copyOf(values);
    }

    /**
     * Projects an ArtPath snapshot into unique {@link ArtPathRef} records.
     *
     * @param snapshot ArtPath snapshot
     * @return immutable list of ArtPath refs
     */
    public List<ArtPathRef> projectArtPaths(final ArtPathSnapshot snapshot) {
        final List<?> sources = snapshot.sources();
        final ArrayList<ArtPathRef> values = new ArrayList<>(sources.size());
        final HashSet<String> ids = new HashSet<>();
        for (Object artPathSource : sources) {
            final String id = projection.objectId(artPathSource);
            if (!ids.add(id)) throw unavailable("Editor ArtPath identifiers are not unique.");
            values.add(new ArtPathRef(id, artPathSource));
        }
        return List.copyOf(values);
    }

    /**
     * Validates that an expected ArtMesh reference is still live in the given snapshot.
     *
     * @param snapshot ArtMesh snapshot
     * @param expected expected ArtMesh ref
     * @return validated ref
     */
    public ObjectRef validateCurrentArtMesh(final ArtMeshSnapshot snapshot, final ObjectRef expected) {
        if (!snapshot.contains(expected.source()) || snapshot.instance(expected.source()) != expected.instance()) {
            throw stale("ArtMesh", expected.id());
        }
        if (!projection.objectId(expected.source()).equals(expected.id())) throw stale("ArtMesh", expected.id());
        return expected;
    }

    /**
     * Validates that an expected Deformer reference is still live in the given snapshot.
     *
     * @param snapshot Deformer snapshot
     * @param expected expected Deformer ref
     * @return validated ref
     */
    public DeformerRef validateCurrentDeformer(final DeformerSnapshot snapshot, final DeformerRef expected) {
        if (!snapshot.contains(expected.source())
                || snapshot.instance(expected.source()) != expected.instance()
                || snapshot.kind(expected.source()) != expected.kind()
                || !projection.objectId(expected.source()).equals(expected.id())) {
            throw stale("Deformer", expected.id());
        }
        return expected;
    }

    /**
     * Validates that an expected Glue reference is still live in the given snapshot.
     *
     * @param snapshot Glue snapshot
     * @param expected expected Glue ref
     * @return validated ref
     */
    public GlueRef validateCurrentGlue(final GlueSnapshot snapshot, final GlueRef expected) {
        if (!snapshot.contains(expected.source())
                || !projection.objectId(expected.source()).equals(expected.id())) {
            throw stale("Glue", expected.id());
        }
        return expected;
    }

    /**
     * Validates that an expected ArtPath reference is still live in the given snapshot.
     *
     * @param snapshot ArtPath snapshot
     * @param expected expected ArtPath ref
     * @return validated ref
     */
    public ArtPathRef validateCurrentArtPath(final ArtPathSnapshot snapshot, final ArtPathRef expected) {
        if (!snapshot.contains(expected.source())
                || !projection.objectId(expected.source()).equals(expected.id())) {
            throw stale("ArtPath", expected.id());
        }
        return expected;
    }

    /**
     * Enumerates all Part sources in the given model source as {@link NamedSource} records.
     *
     * @param modelSource host model source
     * @return immutable list of named part sources
     */
    public List<NamedSource> enumeratePartSources(final Object modelSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = session.handles();
        final Object raw = handles.modelSourceParts().invoke(modelSource);
        if (!(raw instanceof List<?> parts)) {
            throw unavailable("Editor Part source collection is unavailable.");
        }
        final ArrayList<NamedSource> values = new ArrayList<>(parts.size());
        for (Object partSource : parts) {
            if (!handles.partSourceClass().isInstance(partSource)) continue;
            values.add(new NamedSource(projection.partId(partSource).value(), partSource));
        }
        return List.copyOf(values);
    }

    /**
     * Indexes ArtMesh IDs by their host GUID string.
     *
     * @param meshes projected ArtMesh refs
     * @return GUID-to-ArtMeshId map
     */
    public Map<String, ArtMeshId> indexArtMeshIdsByGuid(final List<ObjectRef> meshes) {
        final HashMap<String, ArtMeshId> idsByGuid = new HashMap<>(meshes.size());
        for (ObjectRef mesh : meshes) {
            final String guid = projection.sourceGuid(mesh.source());
            if (idsByGuid.put(guid, new ArtMeshId(mesh.id())) != null) {
                throw unavailable("Editor ArtMesh GUIDs are not unique.");
            }
        }
        return idsByGuid;
    }

    /**
     * Resolves positional indices for the requested ArtMesh IDs.
     *
     * @param meshes projected ArtMesh refs
     * @param ids requested ArtMesh IDs
     * @return matching indices
     */
    public List<Integer> artMeshIndices(final List<ObjectRef> meshes, final List<ArtMeshId> ids) {
        final HashMap<String, Integer> indices = new HashMap<>();
        for (int index = 0; index < meshes.size(); index++)
            indices.put(meshes.get(index).id(), index);
        return ids.stream()
                .map(id -> {
                    final Integer index = indices.get(id.value());
                    if (index == null) throw unavailable("Editor ArtMesh relation targets an absent ArtMesh.");
                    return index;
                })
                .toList();
    }

    /**
     * Resolves clipping mask ArtMesh IDs for an ArtMesh or ArtPath source using the supplied GUID index.
     *
     * @param clippingSource host ArtMesh or ArtPath source
     * @param idsByGuidSupplier lazy supplier of active model ArtMesh IDs indexed by GUID
     * @return immutable list of resolved mask ArtMesh IDs
     */
    public List<ArtMeshId> resolveMaskIds(
            final Object clippingSource, final Supplier<Map<String, ArtMeshId>> idsByGuidSupplier) {
        final List<?> masks = iterable(
                session.handles().artMeshSourceClipGuidList().invoke(clippingSource), "Editor ArtMesh clipping masks");
        if (masks.isEmpty()) return List.of();
        final Map<String, ArtMeshId> idsByGuid = idsByGuidSupplier.get();
        final ArrayList<ArtMeshId> result = new ArrayList<>(masks.size());
        for (Object mask : masks) {
            final ArtMeshId id = idsByGuid.get(projection.guidValue(mask));
            if (id == null) throw unavailable("Editor ArtMesh clipping mask is outside the active model.");
            result.add(id);
        }
        return List.copyOf(result);
    }
}
