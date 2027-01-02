package dev.turboism.adapter.cubism.editor.artpath;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ArtPathRef;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.floats;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.integer;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ints;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.list;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.number;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.unavailable;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathPointBindingSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact-version read and native-Undo write access for {@code CArtPathPointToArtMeshExtension}
 * control-point surface bindings.
 *
 * <p>Every access runs on the Editor host thread (EDT), re-validates the active model generation
 * and {@code ArtPath} handle, and resolves all host symbols through {@link VerifiedMemberResolver}.
 * Mutations construct native {@code ACUndoable} snapshots via
 * {@code CArtPathPointToArtMeshExtensionHandler} and commit through {@link EditorAuthoringWriter}.</p>
 */
public final class EditorArtPathPointBindingAccess {

    private static final String OPERATION_ID = "cubism.art-path.point-binding";
    private static final Set<EditorRefreshRequirement> BINDING_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private final VerifiedMemberResolver resolver;
    private final EditorCurrentGuard currentGuard;
    private final EditorObjectReadCore core;
    private final EditorAuthoringWriter authoringWriter;

    /**
     * Creates a new editor art path point binding access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param core core
     * @param authoringWriter authoring writer
     */
    public EditorArtPathPointBindingAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.core = Objects.requireNonNull(core, "core");
        this.authoringWriter = authoringWriter;
    }

    /**
     * Performs point bindings on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @return point bindings result
     */
    public List<ArtPathPointBinding> pointBindings(
            final String identity, final Object modelSource, final Object model, final ArtPathRef ref) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "ArtPath point bindings read", () -> pointBindings(identity, modelSource, model, ref));
        }
        requireReadAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ArtPathRef current = core.currentArtPath(identity, modelSource, model, ref);
        return readBindings(modelSource, current.source());
    }

    /**
     * Performs point binding on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param pointIndex point index
     * @return point binding result
     */
    public Optional<ArtPathPointBinding> pointBinding(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final int pointIndex) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "ArtPath point binding read", () -> pointBinding(identity, modelSource, model, ref, pointIndex));
        }
        requireReadAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ArtPathRef current = core.currentArtPath(identity, modelSource, model, ref);
        final List<?> points = defaultFormPoints(current.source());
        validatePointIndex(pointIndex, points.size());
        return readBindings(modelSource, current.source()).stream()
                .filter(binding -> binding.pointIndex() == pointIndex)
                .findFirst();
    }

    /**
     * Performs bind point to art mesh on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param pointIndex point index
     * @param targetArtMeshId target art mesh id
     * @param surfacePoint surface point
     */
    public void bindPointToArtMesh(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final int pointIndex,
            final ArtMeshId targetArtMeshId,
            final TriangleSurfacePoint surfacePoint) {
        Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        Objects.requireNonNull(surfacePoint, "surfacePoint");
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("ArtPath point binding write", () -> {
                bindPointToArtMesh(identity, modelSource, model, ref, pointIndex, targetArtMeshId, surfacePoint);
                return null;
            });
            return;
        }
        requireWriteAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ArtPathRef current = core.currentArtPath(identity, modelSource, model, ref);
        final List<?> points = defaultFormPoints(current.source());
        validatePointIndex(pointIndex, points.size());
        final Object pointGuid = requirePointGuid(points.get(pointIndex), pointIndex);
        final Optional<String> pointIdText = guidText(pointGuid);

        final Object targetMeshSource = findArtMeshSource(modelSource, targetArtMeshId);
        validateSurfacePointOnArtMesh(targetMeshSource, targetArtMeshId, surfacePoint);
        final Object targetMeshGuid = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::artMeshSourceGuid, targetMeshSource);
        if (targetMeshGuid == null) {
            throw unavailable("Target ArtMesh has no native GUID: " + targetArtMeshId.value());
        }

        final ArtPathPointBinding expected =
                new ArtPathPointBinding(pointIndex, pointIdText, targetArtMeshId, surfacePoint);
        final Optional<ArtPathPointBinding> existingBinding = readBindings(modelSource, current.source()).stream()
                .filter(binding -> binding.pointIndex() == pointIndex)
                .findFirst();
        if (existingBinding.isPresent() && existingBinding.orElseThrow().equals(expected)) {
            return;
        }

        final Object extension = getOrCreateExtension(current.source());
        final Map<?, ?> bindingMap = bindingMap(extension);
        final boolean hadPrevious = bindingMap.containsKey(pointGuid);
        final Object previousValue = bindingMap.get(pointGuid);
        final String action = "Turboism: Bind ArtPath Point to ArtMesh";

        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-point-binding:bind:" + current.id() + ":" + pointIndex)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitExtensionUndo(edit, extension, action))
                .mutate(() -> {
                    final Object pit = EditorArtPathReadViews.CALL_SITES.instantiate(
                            resolver,
                            GeneratedEditorArtPathCallSites::artMeshPointInTriangleCreate,
                            Integer.valueOf(surfacePoint.vertexIndex1()),
                            Float.valueOf(surfacePoint.weight1()),
                            Integer.valueOf(surfacePoint.vertexIndex2()),
                            Float.valueOf(surfacePoint.weight2()),
                            Integer.valueOf(surfacePoint.vertexIndex3()),
                            Float.valueOf(surfacePoint.weight3()));
                    final Object bindingData = EditorArtPathReadViews.CALL_SITES.instantiate(
                            resolver,
                            GeneratedEditorArtPathCallSites::artPathPointToArtMeshBindingDataCreate,
                            targetMeshGuid,
                            pit);
                    putBindingEntry(bindingMap, pointGuid, bindingData);
                })
                .verifyApplied(() -> readBindings(modelSource, current.source()).stream()
                        .filter(binding -> binding.pointIndex() == pointIndex)
                        .findFirst()
                        .map(expected::equals)
                        .orElse(false))
                .compensate(() -> {
                    if (hadPrevious) {
                        putBindingEntry(bindingMap, pointGuid, previousValue);
                    } else {
                        bindingMap.remove(pointGuid);
                    }
                })
                .restored(() -> {
                    final Optional<ArtPathPointBinding> actual = readBindings(modelSource, current.source()).stream()
                            .filter(binding -> binding.pointIndex() == pointIndex)
                            .findFirst();
                    return actual.equals(existingBinding);
                })
                .refresh(BINDING_REFRESH)
                .build());
    }

    /**
     * Performs unbind point on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     * @param pointIndex point index
     */
    public void unbindPoint(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtPathRef ref,
            final int pointIndex) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("ArtPath point unbinding", () -> {
                unbindPoint(identity, modelSource, model, ref, pointIndex);
                return null;
            });
            return;
        }
        requireWriteAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ArtPathRef current = core.currentArtPath(identity, modelSource, model, ref);
        final List<?> points = defaultFormPoints(current.source());
        validatePointIndex(pointIndex, points.size());
        final Object pointGuid = requirePointGuid(points.get(pointIndex), pointIndex);

        final Object extension = findExtension(current.source());
        if (extension == null) {
            return;
        }
        final Map<?, ?> bindingMap = bindingMap(extension);
        if (!bindingMap.containsKey(pointGuid)) {
            return;
        }
        final Object previousValue = bindingMap.get(pointGuid);
        final String action = "Turboism: Unbind ArtPath Point";

        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-point-binding:unbind:" + current.id() + ":" + pointIndex)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitExtensionUndo(edit, extension, action))
                .mutate(() -> bindingMap.remove(pointGuid))
                .verifyApplied(() -> !bindingMap.containsKey(pointGuid))
                .compensate(() -> putBindingEntry(bindingMap, pointGuid, previousValue))
                .restored(() -> bindingMap.containsKey(pointGuid))
                .refresh(BINDING_REFRESH)
                .build());
    }

    /**
     * Performs unbind all points on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ref ref
     */
    public void unbindAllPoints(
            final String identity, final Object modelSource, final Object model, final ArtPathRef ref) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("ArtPath unbind all points", () -> {
                unbindAllPoints(identity, modelSource, model, ref);
                return null;
            });
            return;
        }
        requireWriteAuthorized();
        currentGuard.requireCurrent(identity, model);
        final ArtPathRef current = core.currentArtPath(identity, modelSource, model, ref);

        final Object extension = findExtension(current.source());
        if (extension == null) {
            return;
        }
        final Map<?, ?> bindingMap = bindingMap(extension);
        if (bindingMap.isEmpty()) {
            return;
        }
        final Map<Object, Object> snapshot = new LinkedHashMap<>(bindingMap);
        final String action = "Turboism: Unbind All ArtPath Points";

        core.invalidateReadSnapshot();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("art-path-point-binding:unbind-all:" + current.id())
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> admitExtensionUndo(edit, extension, action))
                .mutate(bindingMap::clear)
                .verifyApplied(bindingMap::isEmpty)
                .compensate(() -> {
                    bindingMap.clear();
                    for (Map.Entry<Object, Object> entry : snapshot.entrySet()) {
                        putBindingEntry(bindingMap, entry.getKey(), entry.getValue());
                    }
                })
                .restored(() -> bindingMap.size() == snapshot.size())
                .refresh(BINDING_REFRESH)
                .build());
    }

    private void requireReadAuthorized() {
        if (!resolver.authorizesFeature(
                EditorArtPathPointBindingSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathPointBindingSelectorContract.CAPABILITY_ID,
                EditorArtPathPointBindingSelectorContract.READ_ALIASES)) {
            throw new UnsupportedOperationException(
                    "ArtPath point-binding reads require exact verified Cubism host evidence.");
        }
    }

    private void requireWriteAuthorized() {
        if (authoringWriter == null
                || !resolver.authorizesFeature(
                        EditorArtPathPointBindingSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathPointBindingSelectorContract.CAPABILITY_ID,
                        EditorArtPathPointBindingSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "ArtPath point-binding writes require exact verified Cubism host evidence and the authoring transaction coordinator.");
        }
    }

    private List<ArtPathPointBinding> readBindings(final Object modelSource, final Object artPathSource) {
        final Object extension = findExtension(artPathSource);
        if (extension == null) {
            return List.of();
        }
        final Map<?, ?> rawMap = bindingMap(extension);
        if (rawMap.isEmpty()) {
            return List.of();
        }
        final List<?> points = defaultFormPoints(artPathSource);
        final Map<String, ArtMeshId> artMeshByGuid = artMeshIdsByGuid(modelSource);
        final List<ArtPathPointBinding> result = new ArrayList<>();
        for (int index = 0; index < points.size(); index++) {
            final Object pointGuid = EditorArtPathReadViews.CALL_SITES.call(
                    resolver, GeneratedEditorArtPathCallSites::artPathPointId, points.get(index));
            if (pointGuid == null) {
                continue;
            }
            final Object bindingData = rawMap.get(pointGuid);
            if (bindingData == null) {
                continue;
            }
            if (!EditorArtPathReadViews.CALL_SITES.matchesType(
                    resolver, GeneratedEditorArtPathCallSites::artPathPointToArtMeshBindingDataClass, bindingData)) {
                throw unavailable("Editor ArtPath point-binding entry type is invalid.");
            }
            final Object meshGuid = EditorArtPathReadViews.CALL_SITES.call(
                    resolver, GeneratedEditorArtPathCallSites::artPathPointToArtMeshBindingDataGuid, bindingData);
            final Optional<String> meshGuidText = guidText(meshGuid);
            if (meshGuidText.isEmpty()) {
                continue;
            }
            final ArtMeshId targetMeshId = artMeshByGuid.get(meshGuidText.orElseThrow());
            if (targetMeshId == null) {
                continue;
            }
            final Object pit = EditorArtPathReadViews.CALL_SITES.call(
                    resolver,
                    GeneratedEditorArtPathCallSites::artPathPointToArtMeshBindingDataPointInTriangle,
                    bindingData);
            if (pit == null
                    || !EditorArtPathReadViews.CALL_SITES.matchesType(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTriangleClass, pit)) {
                throw unavailable("Editor ArtPath point-binding PointInTriangle is invalid.");
            }
            final int v1 = integer(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTrianglePtIndex1, pit),
                    "PointInTriangle ptIndex1");
            final float w1 = number(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTriangleWeight1, pit),
                    "PointInTriangle weight1");
            final int v2 = integer(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTrianglePtIndex2, pit),
                    "PointInTriangle ptIndex2");
            final float w2 = number(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTriangleWeight2, pit),
                    "PointInTriangle weight2");
            final int v3 = integer(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTrianglePtIndex3, pit),
                    "PointInTriangle ptIndex3");
            final float w3 = number(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::artMeshPointInTriangleWeight3, pit),
                    "PointInTriangle weight3");
            result.add(new ArtPathPointBinding(
                    index, guidText(pointGuid), targetMeshId, new TriangleSurfacePoint(v1, w1, v2, w2, v3, w3)));
        }
        return List.copyOf(result);
    }

    private List<?> defaultFormPoints(final Object artPathSource) {
        final Object form = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::artPathSourceDefaultKeyForm, artPathSource);
        if (form == null) {
            throw unavailable("Editor ArtPath default keyform is unavailable.");
        }
        final List<?> points = list(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver, GeneratedEditorArtPathCallSites::artPathFormPositions, form),
                "Editor ArtPath control points");
        for (Object point : points) {
            if (!EditorArtPathReadViews.CALL_SITES.matchesType(
                    resolver, GeneratedEditorArtPathCallSites::artPathPointClass, point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        return points;
    }

    private Object findExtension(final Object artPathSource) {
        final List<?> extensions = list(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver,
                        GeneratedEditorArtPathCallSites::parameterControllableSourceExtensions,
                        artPathSource),
                "Editor ArtPath extensions");
        for (Object extension : extensions) {
            if (extension != null
                    && EditorArtPathReadViews.CALL_SITES.matchesType(
                            resolver,
                            GeneratedEditorArtPathCallSites::artPathPointToArtMeshExtensionClass,
                            extension)) {
                return extension;
            }
        }
        return null;
    }

    private Object getOrCreateExtension(final Object artPathSource) {
        final Object existing = findExtension(artPathSource);
        if (existing != null) {
            return existing;
        }
        final Object created = EditorArtPathReadViews.CALL_SITES.instantiate(
                resolver, GeneratedEditorArtPathCallSites::artPathPointToArtMeshExtensionCreate, artPathSource);
        EditorArtPathReadViews.CALL_SITES.call(
                resolver,
                GeneratedEditorArtPathCallSites::parameterControllableSourceAddExtension,
                artPathSource,
                created,
                Integer.valueOf(-1));
        return created;
    }

    private Map<?, ?> bindingMap(final Object extension) {
        final Object raw = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::artPathPointToArtMeshExtensionBindings, extension);
        if (!(raw instanceof Map<?, ?> map)) {
            throw unavailable("Editor ArtPath point-binding map is unavailable.");
        }
        return map;
    }

    private static final Method MAP_PUT = resolveMapPutMethod();

    private static Method resolveMapPutMethod() {
        try {
            return HostHandleBinder.publicMethod(Map.class, "put", Object.class, Object.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("java.util.Map.put(Object, Object) is unavailable.", e);
        }
    }

    private static void putBindingEntry(final Map<?, ?> map, final Object key, final Object value) {
        try {
            HostHandleBinder.invokeMethod(MAP_PUT, map, key, value);
        } catch (InvocationTargetException e) {
            final Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Failed to update Editor ArtPath point-binding map.", cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Failed to access Editor ArtPath point-binding map.", e);
        }
    }

    private void admitExtensionUndo(final Object edit, final Object extension, final String action) {
        final Object handler = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::artPathPointToArtMeshExtensionHandler, extension);
        if (handler == null) {
            throw unavailable("Editor ArtPath point-binding Undo handler is unavailable.");
        }
        final Object undoable = EditorArtPathReadViews.CALL_SITES.call(
                resolver,
                GeneratedEditorArtPathCallSites::artPathPointToArtMeshExtensionHandlerCreateUndo,
                handler,
                action);
        if (undoable == null) {
            throw unavailable("Editor ArtPath point-binding Undo entry could not be constructed.");
        }
        final Object accepted = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::undoAdd, edit, undoable);
        EditorAuthoringWrite.requireUndoAccepted(accepted, action);
    }

    private Map<String, ArtMeshId> artMeshIdsByGuid(final Object modelSource) {
        final List<?> meshes = list(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver, GeneratedEditorArtPathCallSites::modelSourceAllArtMeshes, modelSource),
                "Editor ArtMesh source collection");
        final Map<String, ArtMeshId> byGuid = new HashMap<>(meshes.size());
        for (Object mesh : meshes) {
            if (!EditorArtPathReadViews.CALL_SITES.matchesType(
                    resolver, GeneratedEditorArtPathCallSites::artMeshSourceClass, mesh)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            final Optional<String> guid = guidText(EditorArtPathReadViews.CALL_SITES.call(
                    resolver, GeneratedEditorArtPathCallSites::artMeshSourceGuid, mesh));
            if (guid.isEmpty()) {
                continue;
            }
            final Object idObj = EditorArtPathReadViews.CALL_SITES.call(
                    resolver, GeneratedEditorArtPathCallSites::parameterControllableSourceId, mesh);
            final Object rawId = idObj == null
                    ? null
                    : EditorArtPathReadViews.CALL_SITES.call(resolver, GeneratedEditorArtPathCallSites::idValue, idObj);
            if (rawId instanceof String idText && !idText.isBlank()) {
                byGuid.put(guid.orElseThrow(), new ArtMeshId(idText));
            }
        }
        return byGuid;
    }

    private Object findArtMeshSource(final Object modelSource, final ArtMeshId targetArtMeshId) {
        final List<?> meshes = list(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver, GeneratedEditorArtPathCallSites::modelSourceAllArtMeshes, modelSource),
                "Editor ArtMesh source collection");
        for (Object mesh : meshes) {
            if (!EditorArtPathReadViews.CALL_SITES.matchesType(
                    resolver, GeneratedEditorArtPathCallSites::artMeshSourceClass, mesh)) {
                throw unavailable("Editor ArtMesh source type is invalid.");
            }
            final Object idObj = EditorArtPathReadViews.CALL_SITES.call(
                    resolver, GeneratedEditorArtPathCallSites::parameterControllableSourceId, mesh);
            final Object rawId = idObj == null
                    ? null
                    : EditorArtPathReadViews.CALL_SITES.call(resolver, GeneratedEditorArtPathCallSites::idValue, idObj);
            if (rawId instanceof String idText && idText.equals(targetArtMeshId.value())) {
                return mesh;
            }
        }
        throw new NoSuchElementException("Cubism ArtMesh is absent: " + targetArtMeshId.value());
    }

    private void validateSurfacePointOnArtMesh(
            final Object meshSource, final ArtMeshId meshId, final TriangleSurfacePoint surfacePoint) {
        final float[] positions = floats(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver, GeneratedEditorArtPathCallSites::artMeshSourcePositions, meshSource),
                "Editor ArtMesh positions");
        final int vertexCount = positions.length / 2;
        final int v1 = surfacePoint.vertexIndex1();
        final int v2 = surfacePoint.vertexIndex2();
        final int v3 = surfacePoint.vertexIndex3();
        if (v1 >= vertexCount || v2 >= vertexCount || v3 >= vertexCount) {
            throw new IllegalArgumentException("Triangle vertex indices ("
                    + v1
                    + ", "
                    + v2
                    + ", "
                    + v3
                    + ") exceed ArtMesh "
                    + meshId.value()
                    + " vertex count "
                    + vertexCount);
        }
        final int[] indices = ints(
                EditorArtPathReadViews.CALL_SITES.call(
                        resolver, GeneratedEditorArtPathCallSites::artMeshSourceIndices, meshSource),
                "Editor ArtMesh indices");
        if (indices.length < 3 || indices.length % 3 != 0) {
            throw new IllegalArgumentException("Target ArtMesh " + meshId.value() + " has no valid triangles.");
        }
        for (int i = 0; i < indices.length; i += 3) {
            if (sameTriangle(indices[i], indices[i + 1], indices[i + 2], v1, v2, v3)) {
                return;
            }
        }
        throw new IllegalArgumentException("Triangle vertex indices ("
                + v1
                + ", "
                + v2
                + ", "
                + v3
                + ") do not match any triangle on ArtMesh "
                + meshId.value());
    }

    private static boolean sameTriangle(
            final int a0, final int a1, final int a2, final int b0, final int b1, final int b2) {
        return (a0 == b0 && ((a1 == b1 && a2 == b2) || (a1 == b2 && a2 == b1)))
                || (a0 == b1 && ((a1 == b0 && a2 == b2) || (a1 == b2 && a2 == b0)))
                || (a0 == b2 && ((a1 == b0 && a2 == b1) || (a1 == b1 && a2 == b0)));
    }

    private static void validatePointIndex(final int pointIndex, final int count) {
        if (pointIndex < 0 || pointIndex >= count) {
            throw new IllegalArgumentException(
                    "ArtPath control point index out of range: " + pointIndex + " (count=" + count + ")");
        }
    }

    private Object requirePointGuid(final Object point, final int pointIndex) {
        final Object guid = EditorArtPathReadViews.CALL_SITES.call(
                resolver, GeneratedEditorArtPathCallSites::artPathPointId, point);
        if (guid == null) {
            throw new IllegalStateException("ArtPath control point at index " + pointIndex + " has no native GUID.");
        }
        return guid;
    }

    private Optional<String> guidText(final Object guid) {
        if (guid == null) {
            return Optional.empty();
        }
        if (guid instanceof String text) {
            final String trimmed = text.trim();
            return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
        }
        final Object raw =
                EditorArtPathReadViews.CALL_SITES.call(resolver, GeneratedEditorArtPathCallSites::guidValue, guid);
        if (raw instanceof String text) {
            final String trimmed = text.trim();
            return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
        }
        return Optional.empty();
    }
}
