package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.core.CoreEvaluatedJoin;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadArtPathOps;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSessionContext;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSnapshotOps;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSnapshotOps.ArtMeshSnapshot;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSnapshotOps.ArtPathSnapshot;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSnapshotOps.DeformerSnapshot;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSnapshotOps.GlueSnapshot;
import dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadSurface;
import dev.turboism.adapter.cubism.editor.object.read.GeneratedEditorObjectReadSessionCallSites;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** Exact-version Editor read projection for ArtMesh, Deformer, and Glue object state. */
public final class EditorObjectReadCore implements AutoCloseable, EditorObjectReadSurface {

    /** Maximum pixel budget admitted for host texture reads. */
    public static final long MAX_TEXTURE_PIXELS = EditorObjectReadProjectionOps.MAX_TEXTURE_PIXELS;

    private final EditorObjectReadSessionContext session;
    private final EditorObjectReadProjectionOps projection;
    private final EditorObjectReadArtPathOps artPathOps;
    private final EditorObjectReadSnapshotOps snapshotOps;
    private final EditorAuthoringTransactionCoordinator coordinator;
    private final ThreadLocal<ExplicitScope> explicitScope = new ThreadLocal<>();

    /**
     * Creates a new editor object read core instance.
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final CoreEvaluatedJoin evaluatedJoin) {
        this(resolver, currentGuard, evaluatedJoin, null);
    }

    /**
     * Creates a new editor object read core instance.
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final CoreEvaluatedJoin evaluatedJoin,
            final Function<String, Boolean> lazyPublish) {
        this(resolver, currentGuard, evaluatedJoin, lazyPublish, null);
    }

    /**
     * Creates a new editor object read core instance.
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     * @param coordinator coordinator
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final CoreEvaluatedJoin evaluatedJoin,
            final Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator) {
        this(resolver, currentGuard, evaluatedJoin, lazyPublish, coordinator, null);
    }

    /**
     * Creates a new editor object read core instance.
     * @param resolver resolver
     * @param currentGuard current guard
     * @param evaluatedJoin evaluated join
     * @param lazyPublish lazy publish
     * @param coordinator coordinator
     * @param sharedObjectCallSites optional shared object call sites owned by the caller
     */
    public EditorObjectReadCore(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final CoreEvaluatedJoin evaluatedJoin,
            final Function<String, Boolean> lazyPublish,
            final EditorAuthoringTransactionCoordinator coordinator,
            final GeneratedEditorObjectCallSites sharedObjectCallSites) {
        this.coordinator = coordinator;
        this.session = new EditorObjectReadSessionContext(
                resolver,
                currentGuard == null ? (identity, model) -> {} : currentGuard::requireCurrent,
                evaluatedJoin,
                lazyPublish,
                coordinator);
        this.projection = new EditorObjectReadProjectionOps(session);
        this.artPathOps = new EditorObjectReadArtPathOps(session, projection);
        this.snapshotOps = new EditorObjectReadSnapshotOps(session, projection);
    }

    @Override
    public EditorObjectReadSessionContext readSession() {
        return session;
    }

    @Override
    public EditorObjectReadProjectionOps readProjection() {
        return projection;
    }

    @Override
    public EditorObjectReadArtPathOps readArtPathOps() {
        return artPathOps;
    }

    @Override
    public EditorObjectReadSnapshotOps readSnapshotOps() {
        return snapshotOps;
    }

    GeneratedEditorObjectReadSessionCallSites handles() {
        return session.handles();
    }

    boolean sourceFlag(final VerifiedMethodCallSite site, final Object source, final String label) {
        return projection.sourceFlag(site, source, label);
    }

    /** Releases any prebound native call-site handles held by this read core. */
    @Override
    public void close() {
        session.close();
    }

    /**
     * Opens a thread-confined read-snapshot scope for synchronous read projections on the calling
     * thread. Nested scopes stack and close independently; any write invalidates cached snapshots
     * immediately.
     * @return open read snapshot scope result
     */
    public ReadSnapshotScope openReadSnapshotScope() {
        final ExplicitScope parent = explicitScope.get();
        final ExplicitScope frame = new ExplicitScope(parent, HostReadEpoch.writeSequence());
        explicitScope.set(frame);
        return frame;
    }

    /**
     * Clears any active read-snapshot state on the calling thread and notifies {@link HostReadEpoch}
     * that model state is mutating.
     */
    public void invalidateReadSnapshot() {
        HostReadEpoch.noteHostWrite();
        for (ExplicitScope f = explicitScope.get(); f != null; f = f.parent) f.clear(HostReadEpoch.writeSequence());
    }

    /**
     * Returns the active read-snapshot cache bound to the given model, or {@code null} if none is open.
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @return active read-snapshot state, or {@code null}
     */
    public ReadSnapshotState activeReadSnapshot(final String identity, final Object modelSource, final Object model) {
        final ExplicitScope frame = explicitScope.get();
        if (frame != null) {
            final long sequence = HostReadEpoch.writeSequence();
            if (frame.observedWriteSequence != sequence) frame.clear(sequence);
            return frame.state.forBinding(identity, modelSource, model);
        }
        final ReadSnapshotState epochState =
                HostReadEpoch.attachment(this, ReadSnapshotState.class, ReadSnapshotState::new);
        return epochState == null ? null : epochState.forBinding(identity, modelSource, model);
    }

    /**
     * Reads the ARGB raster of the texture input the ArtMesh samples.
     * @param source the ArtMesh source whose texture input to read
     * @return the raster and uv affine, or empty when unavailable
     */
    public Optional<TexturePixels> texturePixels(final Object source) {
        return TextureThumbnail.texturePixels(session.resolver(), this::handles, source, false);
    }

    /**
     * Reads a downsampled thumbnail raster for the texture input sampled by the ArtMesh.
     * @param source source
     * @return texture thumbnail result
     */
    public Optional<TexturePixels> textureThumbnail(final Object source) {
        return TextureThumbnail.texturePixels(session.resolver(), this::handles, source, true);
    }

    /**
     * Reads ARGB pixels from a native CImageResource using verified writable-image selectors.
     * @param resolver resolver
     * @param resource resource
     * @return read image resource pixels result
     */
    public static Optional<TexturePixels> readImageResourcePixels(
            final VerifiedMemberResolver resolver, final Object resource) {
        return TextureThumbnail.readImageResourcePixels(resolver, resource);
    }

    /**
     * Resolves the host's default CachedImageParam instance for read-only cache queries.
     * @param resolver resolver
     * @return default cached image param result
     */
    public static Object defaultCachedImageParam(final VerifiedMemberResolver resolver) {
        return TextureThumbnail.defaultCachedImageParam(resolver);
    }

    /**
     * Extracts the CImageResource from a CCachedImage using verified selectors.
     * @param resolver resolver
     * @param cached cached
     * @return cached image resource result
     */
    public static Object cachedImageResource(final VerifiedMemberResolver resolver, final Object cached) {
        return TextureThumbnail.cachedImageResource(resolver, cached);
    }

    @Override
    public List<ObjectRef> artMeshes(final String identity, final Object source, final Object model) {
        if (coordinator != null && coordinator.sourceBatchActive()) {
            return batchMeshes(identity, source, model).objects();
        }
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artMeshes != null) {
            requireCurrent(identity, model);
            return scope.artMeshes;
        }
        final List<ObjectRef> projected = snapshotOps.projectMeshes(artMeshSnapshot(identity, source, model));
        if (scope != null) scope.artMeshes = projected;
        return projected;
    }

    BatchMeshes batchMeshes(final String identity, final Object source, final Object model) {
        requireCurrent(identity, model);
        return coordinator.sourceBatchMeshIndex(source, BatchMeshes.class, () -> {
            final ArtMeshSnapshot snapshot = artMeshSnapshot(identity, source, model);
            return new BatchMeshes(snapshot, snapshotOps.projectMeshes(snapshot));
        });
    }

    /**
     * Projects all Deformers in the active model.
     * @param identity document identity
     * @param source host model source
     * @param model live host model
     * @return immutable list of Deformer references
     */
    public List<DeformerRef> deformerRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.deformerRefs != null) {
            requireCurrent(identity, model);
            return scope.deformerRefs;
        }
        final List<DeformerRef> projected = snapshotOps.projectDeformers(readDeformerSnapshot(identity, source, model));
        if (scope != null) scope.deformerRefs = projected;
        return projected;
    }

    /**
     * Finds a deformer reference by its identifier.
     * @param identity document identity
     * @param source model source
     * @param model live host model
     * @param deformerId deformer identifier string
     * @return matching deformer reference, or empty if absent
     */
    public Optional<DeformerRef> findDeformerRefById(
            final String identity, final Object source, final Object model, final String deformerId) {
        Objects.requireNonNull(deformerId, "deformerId");
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null) {
            return Optional.ofNullable(
                    scope.deformerRefById(deformerRefs(identity, source, model)).get(deformerId));
        }
        for (DeformerRef ref : deformerRefs(identity, source, model))
            if (ref.id().equals(deformerId)) return Optional.of(ref);
        return Optional.empty();
    }

    @Override
    public Optional<ObjectRef> findArtMeshRefById(
            final String identity, final Object source, final Object model, final String artMeshId) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && !sourceBatchActive()) {
            return Optional.ofNullable(
                    scope.artMeshRefById(artMeshes(identity, source, model)).get(artMeshId));
        }
        for (ObjectRef ref : artMeshes(identity, source, model))
            if (ref.id().equals(artMeshId)) return Optional.of(ref);
        return Optional.empty();
    }

    /**
     * Projects all Glues in the active model.
     * @param identity identity
     * @param source source
     * @param model model
     * @return glue refs result
     */
    public List<GlueRef> glueRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.glueRefs != null) {
            requireCurrent(identity, model);
            return scope.glueRefs;
        }
        final List<GlueRef> projected = snapshotOps.projectGlues(readGlueSnapshot(identity, source, model));
        if (scope != null) scope.glueRefs = projected;
        return projected;
    }

    /**
     * Projects all ArtPaths in the active model.
     * @param identity identity
     * @param source source
     * @param model model
     * @return art path refs
     */
    public List<ArtPathRef> artPathRefs(final String identity, final Object source, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathRefs != null) {
            requireCurrent(identity, model);
            return scope.artPathRefs;
        }
        final List<ArtPathRef> projected = snapshotOps.projectArtPaths(readArtPathSnapshot(identity, source, model));
        if (scope != null) scope.artPathRefs = projected;
        return projected;
    }

    /**
     * Verifies that an ArtMesh reference is still current in the active model.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param expected expected reference
     * @return validated reference
     */
    public ObjectRef currentArtMesh(
            final String identity, final Object modelSource, final Object model, final ObjectRef expected) {
        final ArtMeshSnapshot snapshot = coordinator != null && coordinator.sourceBatchActive()
                ? batchMeshes(identity, modelSource, model).snapshot()
                : artMeshSnapshot(identity, modelSource, model);
        return snapshotOps.validateCurrentArtMesh(snapshot, expected);
    }

    ArtMeshSnapshot artMeshSnapshot(final String identity, final Object source, final Object model) {
        requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artMeshSnapshot != null) return scope.artMeshSnapshot;
        final ArtMeshSnapshot snapshot = snapshotOps.readArtMeshSnapshot(source, model);
        if (scope != null) scope.artMeshSnapshot = snapshot;
        return snapshot;
    }

    @Override
    public DeformerSnapshot readDeformerSnapshot(final String identity, final Object source, final Object model) {
        requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.deformerSnapshot != null) return scope.deformerSnapshot;
        final DeformerSnapshot snapshot = snapshotOps.readDeformerSnapshot(source, model);
        if (scope != null) scope.deformerSnapshot = snapshot;
        return snapshot;
    }

    @Override
    public GlueSnapshot readGlueSnapshot(final String identity, final Object source, final Object model) {
        requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.glueSnapshot != null) return scope.glueSnapshot;
        final GlueSnapshot snapshot = snapshotOps.readGlueSnapshot(source);
        if (scope != null) scope.glueSnapshot = snapshot;
        return snapshot;
    }

    @Override
    public ArtPathSnapshot readArtPathSnapshot(final String identity, final Object source, final Object model) {
        requireCurrent(identity, model);
        final ReadSnapshotState scope = activeReadSnapshot(identity, source, model);
        if (scope != null && scope.artPathSnapshot != null) return scope.artPathSnapshot;
        final ArtPathSnapshot snapshot = snapshotOps.readArtPathSnapshot(source);
        if (scope != null) scope.artPathSnapshot = snapshot;
        return snapshot;
    }

    @Override
    public Map<String, ArtMeshId> readArtMeshIdsByGuid(
            final String identity, final Object modelSource, final Object model) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null && scope.artMeshIdsByGuid != null) return scope.artMeshIdsByGuid;
        final Map<String, ArtMeshId> idsByGuid =
                snapshotOps.indexArtMeshIdsByGuid(artMeshes(identity, modelSource, model));
        if (scope != null) scope.artMeshIdsByGuid = idsByGuid;
        return idsByGuid;
    }

    /**
     * Resolves the positional index of an ArtMesh source in the active model.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param source art mesh source
     * @return art mesh index
     */
    public int artMeshIndex(final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final Integer index = scope.artMeshIndexBySource(artMeshes(identity, modelSource, model))
                    .get(source);
            if (index != null) return index;
            throw unavailable("Editor ArtMesh is outside the active model.");
        }
        final List<ObjectRef> values = artMeshes(identity, modelSource, model);
        for (int i = 0; i < values.size(); i++) if (values.get(i).source() == source) return i;
        throw unavailable("Editor ArtMesh is outside the active model.");
    }

    @Override
    public Integer readDeformerIndexOrNull(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            return scope.deformerIndexBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
        }
        final List<DeformerRef> values = deformerRefs(identity, modelSource, model);
        for (int i = 0; i < values.size(); i++) if (values.get(i).source() == source) return i;
        return null;
    }

    @Override
    public DeformerRef readDeformerRef(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final DeformerRef found = scope.deformerRefBySource(deformerRefs(identity, modelSource, model))
                    .get(source);
            if (found != null) return found;
            throw unavailable("Editor object target Deformer is outside the active model.");
        }
        return deformerRefs(identity, modelSource, model).stream()
                .filter(value -> value.source() == source)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor object target Deformer is outside the active model."));
    }

    /**
     * Resolves the target ArtMesh reference for a Glue reference.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param glue glue reference
     * @param alias target selector alias
     * @return target ArtMesh reference
     */
    public ObjectRef glueTarget(
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef glue,
            final String alias) {
        final Object target = projection.glueTargetSource(glue.source(), alias);
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            final ObjectRef found = scope.artMeshRefBySource(artMeshes(identity, modelSource, model))
                    .get(target);
            if (found != null) return found;
            throw unavailable("Editor Glue target ArtMesh is outside the active model.");
        }
        return artMeshes(identity, modelSource, model).stream()
                .filter(value -> value.source() == target)
                .findFirst()
                .orElseThrow(() -> unavailable("Editor Glue target ArtMesh is outside the active model."));
    }

    @Override
    public boolean hasArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null && !sourceBatchActive()) {
            return scope.artMeshRefBySource(artMeshes(identity, modelSource, model))
                    .containsKey(artMeshSource);
        }
        for (ObjectRef ref : artMeshes(identity, modelSource, model)) if (ref.source() == artMeshSource) return true;
        return false;
    }

    @Override
    public boolean hasDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            return scope.deformerRefBySource(deformerRefs(identity, modelSource, model))
                    .containsKey(deformerSource);
        }
        for (DeformerRef ref : deformerRefs(identity, modelSource, model))
            if (ref.source() == deformerSource) return true;
        return false;
    }

    @Override
    public boolean hasPartSource(
            final String identity, final Object modelSource, final Object model, final Object partSource) {
        final ReadSnapshotState scope = activeReadSnapshot(identity, modelSource, model);
        if (scope != null) {
            requireCurrent(identity, model);
            return scope.partRefBySource(() -> snapshotOps.enumeratePartSources(modelSource))
                    .containsKey(partSource);
        }
        return projection.containsPartSourceUnscoped(modelSource, partSource);
    }

    /**
     * Flattens 2D points into a primitive float array.
     * @param points points
     * @return flattened array
     */
    public static float[] flattenArray(final List<Point2> points) {
        return EditorObjectReadProjectionOps.flattenArray(points);
    }

    /**
     * Unboxes integer indices into a primitive int array.
     * @param indices indices
     * @return int array
     */
    public static int[] indexArray(final List<Integer> indices) {
        return EditorObjectReadProjectionOps.indexArray(indices);
    }

    /**
     * Validates a host value as a List.
     * @param value host value
     * @param label error label
     * @return list
     */
    public static List<?> list(final Object value, final String label) {
        return EditorObjectReadProjectionOps.list(value, label);
    }

    /**
     * Validates a host value as an Iterable or List.
     * @param value host value
     * @param label error label
     * @return list
     */
    public static List<?> iterable(final Object value, final String label) {
        return EditorObjectReadProjectionOps.iterable(value, label);
    }

    /**
     * Checks identity membership in a list.
     * @param values list
     * @param expected element
     * @return true if present
     */
    public static boolean containsIdentity(final List<?> values, final Object expected) {
        return EditorObjectReadProjectionOps.containsIdentity(values, expected);
    }

    /**
     * Validates a non-blank text string.
     * @param value host value
     * @param label error label
     * @return string
     */
    public static String text(final Object value, final String label) {
        return EditorObjectReadProjectionOps.text(value, label);
    }

    /**
     * Validates a string value.
     * @param value host value
     * @param label error label
     * @return string
     */
    public static String string(final Object value, final String label) {
        return EditorObjectReadProjectionOps.string(value, label);
    }

    /**
     * Validates a boolean value.
     * @param value host value
     * @param label error label
     * @return boolean
     */
    public static boolean flag(final Object value, final String label) {
        return EditorObjectReadProjectionOps.flag(value, label);
    }

    /**
     * Validates an integer value.
     * @param value host value
     * @param label error label
     * @return int
     */
    public static int integer(final Object value, final String label) {
        return EditorObjectReadProjectionOps.integer(value, label);
    }

    /**
     * Validates a finite float number.
     * @param value host value
     * @param label error label
     * @return float
     */
    public static float number(final Object value, final String label) {
        return EditorObjectReadProjectionOps.number(value, label);
    }

    /**
     * Validates a finite float array.
     * @param value host value
     * @param label error label
     * @return float array
     */
    public static float[] floats(final Object value, final String label) {
        return EditorObjectReadProjectionOps.floats(value, label);
    }

    /**
     * Validates an int array.
     * @param value host value
     * @param label error label
     * @return int array
     */
    public static int[] ints(final Object value, final String label) {
        return EditorObjectReadProjectionOps.ints(value, label);
    }

    /**
     * Converts packed coordinates to 2D points.
     * @param values packed floats
     * @param label error label
     * @return points
     */
    public static List<Point2> points(final float[] values, final String label) {
        return EditorObjectReadProjectionOps.points(values, label);
    }

    /**
     * Validates triangle index bounds.
     * @param values indices
     * @param vertexCount vertex count
     * @param label error label
     */
    public static void validateTriangleIndices(final int[] values, final int vertexCount, final String label) {
        EditorObjectReadProjectionOps.validateTriangleIndices(values, vertexCount, label);
    }

    /**
     * Boxes an int array into an immutable list.
     * @param values int array
     * @return boxed list
     */
    public static List<Integer> boxed(final int[] values) {
        return EditorObjectReadProjectionOps.boxed(values);
    }

    /**
     * Flattens 2D points into an immutable Float list.
     * @param points points
     * @return float list
     */
    public static List<Float> flatten(final List<Point2> points) {
        return EditorObjectReadProjectionOps.flatten(points);
    }

    /**
     * Wraps a Float list as a FloatSequence.
     * @param values float list
     * @return float sequence
     */
    public static FloatSequence floatSequence(final List<Float> values) {
        return EditorObjectReadProjectionOps.floatSequence(values);
    }

    /**
     * Wraps an Integer list as an IntSequence.
     * @param values int list
     * @return int sequence
     */
    public static IntSequence intSequence(final List<Integer> values) {
        return EditorObjectReadProjectionOps.intSequence(values);
    }

    /**
     * Creates an unsupported-feature exception.
     * @param feature feature label
     * @return exception
     */
    public static UnsupportedOperationException unsupported(final String feature) {
        return EditorObjectReadProjectionOps.unsupported(feature);
    }

    /**
     * Creates an unavailable-state exception.
     * @param message message
     * @return exception
     */
    public static IllegalStateException unavailable(final String message) {
        return EditorObjectReadProjectionOps.unavailable(message);
    }

    /**
     * Creates a stale-handle exception.
     * @param kind object kind
     * @param id object ID
     * @return exception
     */
    public static IllegalStateException stale(final String kind, final String id) {
        return EditorObjectReadProjectionOps.stale(kind, id);
    }

    record BatchMeshes(ArtMeshSnapshot snapshot, List<ObjectRef> objects) {}

    final class ExplicitScope implements ReadSnapshotScope {
        final ExplicitScope parent;
        final ReadSnapshotState state = new ReadSnapshotState();
        long observedWriteSequence;
        boolean closed;

        ExplicitScope(final ExplicitScope parent, final long observedWriteSequence) {
            this.parent = parent;
            this.observedWriteSequence = observedWriteSequence;
        }

        void clear(final long sequence) {
            state.clear();
            observedWriteSequence = sequence;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            state.clear();
            if (parent == null) explicitScope.remove();
            else explicitScope.set(parent);
        }
    }

    /** Cached snapshot state for a read scope on the active editor adapter. */
    public static final class ReadSnapshotState {
        String boundIdentity;
        Object boundModelSource;
        Object boundModel;
        ArtMeshSnapshot artMeshSnapshot;
        List<ObjectRef> artMeshes;
        IdentityHashMap<Object, Integer> artMeshIndexBySource;
        IdentityHashMap<Object, ObjectRef> artMeshRefBySource;
        Map<String, ObjectRef> artMeshRefById;
        Map<String, ArtMeshId> artMeshIdsByGuid;
        IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject;
        Map<String, Object> artMeshSourceById;
        DeformerSnapshot deformerSnapshot;
        List<DeformerRef> deformerRefs;
        Map<String, DeformerRef> deformerRefById;
        IdentityHashMap<Object, DeformerRef> deformerRefBySource;
        IdentityHashMap<Object, Integer> deformerIndexBySource;
        Map<String, Object> warpDeformerSourceById;
        Map<String, Object> rotationDeformerSourceById;
        GlueSnapshot glueSnapshot;
        List<GlueRef> glueRefs;
        Map<String, Object> glueSourceById;
        ArtPathSnapshot artPathSnapshot;
        List<ArtPathRef> artPathRefs;
        Map<String, Object> artPathSourceById;
        List<NamedSource> partSources;
        Map<String, Object> partSourceById;
        IdentityHashMap<Object, NamedSource> partRefBySource;
        final Map<Object, Object> customCache = new HashMap<>();
        List<NamedSource> aliasSources;
        Map<String, Object> aliasSourceById;
        List<EditorAliasAccess.AliasBinding> aliasBindings;
        IdentityHashMap<Object, EditorAliasAccess.AliasBinding> aliasBindingBySource;
        Map<AliasId, EditorAliasAccess.AliasBinding> aliasBindingById;
        Map<ParameterId, List<ParameterBinding>> parameterBindingsByParameterId;

        ReadSnapshotState forBinding(final String identity, final Object modelSource, final Object model) {
            if (boundIdentity == null && boundModelSource == null && boundModel == null) {
                boundIdentity = identity;
                boundModelSource = modelSource;
                boundModel = model;
                return this;
            }
            return Objects.equals(boundIdentity, identity) && boundModelSource == modelSource && boundModel == model
                    ? this
                    : null;
        }

        IdentityHashMap<Object, Integer> artMeshIndexBySource(final List<ObjectRef> meshes) {
            return artMeshIndexBySource != null
                    ? artMeshIndexBySource
                    : (artMeshIndexBySource = EditorHostCollections.identityPositions(meshes, ObjectRef::source));
        }

        IdentityHashMap<Object, ObjectRef> artMeshRefBySource(final List<ObjectRef> meshes) {
            return artMeshRefBySource != null
                    ? artMeshRefBySource
                    : (artMeshRefBySource = EditorHostCollections.identityIndex(meshes, ObjectRef::source, false));
        }

        Map<String, ObjectRef> artMeshRefById(final List<ObjectRef> meshes) {
            return artMeshRefById != null
                    ? artMeshRefById
                    : (artMeshRefById = EditorHostCollections.indexFirst(meshes, ObjectRef::id, mesh -> mesh));
        }

        IdentityHashMap<Object, DeformerRef> deformerRefBySource(final List<DeformerRef> refs) {
            return deformerRefBySource != null
                    ? deformerRefBySource
                    : (deformerRefBySource = EditorHostCollections.identityIndex(refs, DeformerRef::source, false));
        }

        Map<String, DeformerRef> deformerRefById(final List<DeformerRef> refs) {
            return deformerRefById != null
                    ? deformerRefById
                    : (deformerRefById = EditorHostCollections.indexFirst(refs, DeformerRef::id, ref -> ref));
        }

        IdentityHashMap<Object, Integer> deformerIndexBySource(final List<DeformerRef> refs) {
            return deformerIndexBySource != null
                    ? deformerIndexBySource
                    : (deformerIndexBySource = EditorHostCollections.identityPositions(refs, DeformerRef::source));
        }

        Map<String, Object> artMeshSourceById(final Supplier<List<ObjectRef>> supplier) {
            return artMeshSourceById != null
                    ? artMeshSourceById
                    : (artMeshSourceById =
                            EditorHostCollections.indexFirst(supplier.get(), ObjectRef::id, ObjectRef::source));
        }

        Map<String, Object> artPathSourceById(final Supplier<List<ArtPathRef>> supplier) {
            return artPathSourceById != null
                    ? artPathSourceById
                    : (artPathSourceById =
                            EditorHostCollections.indexFirst(supplier.get(), ArtPathRef::id, ArtPathRef::source));
        }

        Map<String, Object> deformerSourceById(final Kind kind, final Supplier<List<DeformerRef>> supplier) {
            if (warpDeformerSourceById == null || rotationDeformerSourceById == null) {
                final HashMap<String, Object> warps = new HashMap<>();
                final HashMap<String, Object> rotations = new HashMap<>();
                for (DeformerRef ref : supplier.get()) {
                    if (ref.kind() == Kind.WARP) warps.putIfAbsent(ref.id(), ref.source());
                    else if (ref.kind() == Kind.ROTATION) rotations.putIfAbsent(ref.id(), ref.source());
                }
                warpDeformerSourceById = warps;
                rotationDeformerSourceById = rotations;
            }
            return kind == Kind.WARP ? warpDeformerSourceById : rotationDeformerSourceById;
        }

        Map<String, Object> glueSourceById(final Supplier<List<GlueRef>> supplier) {
            return glueSourceById != null
                    ? glueSourceById
                    : (glueSourceById = EditorHostCollections.indexFirst(supplier.get(), GlueRef::id, GlueRef::source));
        }

        List<NamedSource> partSources(final Supplier<List<NamedSource>> supplier) {
            return partSources != null ? partSources : (partSources = supplier.get());
        }

        Map<String, Object> partSourceById(final Supplier<List<NamedSource>> supplier) {
            return partSourceById != null
                    ? partSourceById
                    : (partSourceById = EditorHostCollections.indexFirst(
                            partSources(supplier), NamedSource::id, NamedSource::source));
        }

        IdentityHashMap<Object, NamedSource> partRefBySource(final Supplier<List<NamedSource>> supplier) {
            return partRefBySource != null
                    ? partRefBySource
                    : (partRefBySource =
                            EditorHostCollections.identityIndex(partSources(supplier), NamedSource::source, true));
        }

        List<NamedSource> aliasSources(final Supplier<List<NamedSource>> supplier) {
            return aliasSources != null ? aliasSources : (aliasSources = supplier.get());
        }

        Map<String, Object> aliasSourceById(final Supplier<List<NamedSource>> supplier) {
            return aliasSourceById != null
                    ? aliasSourceById
                    : (aliasSourceById = EditorHostCollections.indexFirst(
                            aliasSources(supplier), NamedSource::id, NamedSource::source));
        }

        IdentityHashMap<Object, ArtMeshId> artMeshIdsByGuidObject(
                final Supplier<IdentityHashMap<Object, ArtMeshId>> supplier) {
            return artMeshIdsByGuidObject != null ? artMeshIdsByGuidObject : (artMeshIdsByGuidObject = supplier.get());
        }

        /**
         * Returns a cached value computed for the caller-owned key token.
         * @param <T> cached value type
         * @param key key
         * @param supplier supplier
         * @return cached result
         */
        // Cache entries are keyed per caller-owned type token, so the cast back to T is safe.
        @SuppressWarnings("unchecked")
        public <T> T cached(final Object key, final Supplier<T> supplier) {
            T value = (T) customCache.get(key);
            if (value == null) customCache.put(key, value = supplier.get());
            return value;
        }

        List<EditorAliasAccess.AliasBinding> aliasBindings(
                final Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            return aliasBindings != null ? aliasBindings : (aliasBindings = supplier.get());
        }

        IdentityHashMap<Object, EditorAliasAccess.AliasBinding> aliasBindingBySource(
                final Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            return aliasBindingBySource != null
                    ? aliasBindingBySource
                    : (aliasBindingBySource = EditorHostCollections.identityIndex(
                            aliasBindings(supplier), EditorAliasAccess.AliasBinding::source, true));
        }

        Map<AliasId, EditorAliasAccess.AliasBinding> aliasBindingById(
                final Supplier<List<EditorAliasAccess.AliasBinding>> supplier) {
            return aliasBindingById != null
                    ? aliasBindingById
                    : (aliasBindingById = EditorHostCollections.indexFirst(
                            aliasBindings(supplier), EditorAliasAccess.AliasBinding::id, binding -> binding));
        }

        Map<ParameterId, List<ParameterBinding>> parameterBindingsByParameterId() {
            return parameterBindingsByParameterId;
        }

        void setParameterBindingsByParameterId(final Map<ParameterId, List<ParameterBinding>> index) {
            this.parameterBindingsByParameterId = index;
        }

        void clear() {
            boundIdentity = null;
            boundModelSource = boundModel = null;
            artMeshSnapshot = null;
            artMeshes = null;
            artMeshIndexBySource = deformerIndexBySource = null;
            artMeshRefBySource = null;
            artMeshRefById = null;
            artMeshIdsByGuid = null;
            artMeshIdsByGuidObject = null;
            deformerSnapshot = null;
            deformerRefs = null;
            deformerRefById = null;
            deformerRefBySource = null;
            glueSnapshot = null;
            glueRefs = null;
            artPathSnapshot = null;
            artPathRefs = null;
            partSources = aliasSources = null;
            partRefBySource = null;
            artMeshSourceById = warpDeformerSourceById = rotationDeformerSourceById =
                    glueSourceById = artPathSourceById = partSourceById = aliasSourceById = null;
            customCache.clear();
            aliasBindings = null;
            aliasBindingBySource = null;
            aliasBindingById = null;
            parameterBindingsByParameterId = null;
        }
    }
}
