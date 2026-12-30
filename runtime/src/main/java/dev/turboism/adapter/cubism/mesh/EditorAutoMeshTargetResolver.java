package dev.turboism.adapter.cubism.mesh;

import dev.turboism.automesh.host.AutoMeshFunnel;
import dev.turboism.automesh.host.AutoMeshResolvedTarget;
import dev.turboism.automesh.host.AutoMeshTargetResolver;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.selector.MeshToolSessionSelectorContract;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves the Auto Mesh Generate selection of both guarded funnels into host targets.
 *
 * <p>Each funnel names its targets differently. The modeling-mode funnel hands over
 * {@code CMeshGeneratorExtension} entries, and each entry names its owning ArtMesh source through
 * the extension base class; the editable mesh belongs to that source's own editable-mesh extension.
 * The mesh-editor funnel hands over {@code CModelingEditMode_MeshEditor$b} entries, which name both
 * the ArtMesh source and the editable mesh the mesh editor holds. Every accessor is a verified
 * selector of the reviewed Editor-model record.</p>
 *
 * <p>The projection matches each host source against the live ArtMeshes of the active model by the
 * host-issued object id, which is the same selector the SDK adapter reads for
 * {@link Drawable#id()}. A source the model does not carry — a deleted mesh, or a stale selection —
 * makes the whole resolution fail, so a custom run never writes a different selection than the one
 * the user confirmed.</p>
 *
 * <p>The editable mesh is resolved here, from the very element the funnel delivered, because the
 * write must replace that instance. Re-resolving it from the current selection would address a
 * different mesh whenever the user changes the selection while the compute runs.</p>
 */
public final class EditorAutoMeshTargetResolver implements AutoMeshTargetResolver, AutoCloseable {

    private static final String MODELING_EXTENSION_OWNER = "cubism.editor-model.editable-mesh-extension.owner";
    private static final String MESH_EDIT_DATA_CLASS = "cubism.editor-model.mesh-edit-data.class";
    private static final String MESH_EDIT_DATA_SOURCE = MeshToolSessionSelectorContract.ARTMESH_EDIT_DATA_SOURCE;
    private static final String MESH_EDIT_DATA_EDITABLE_MESH =
            MeshToolSessionSelectorContract.ARTMESH_EDIT_DATA_STAGING;
    private static final String ART_MESH_SOURCE_CLASS = MeshToolSessionSelectorContract.ARTMESH_SOURCE_CLASS;
    private static final String SOURCE_ID = MeshToolSessionSelectorContract.ARTMESH_SOURCE_ID;
    private static final String ID_VALUE = MeshToolSessionSelectorContract.ID_VALUE;
    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String EDITABLE_MESH_EXTENSION_CLASS = "cubism.editor-model.editable-mesh-extension.class";
    private static final String EDITABLE_MESH_EXTENSION_MESH = "cubism.editor-model.editable-mesh-extension.mesh";

    /** Index of the first declared argument in the bridge's token-and-receiver-prefixed array. */
    private static final int FIRST_DECLARED_ARGUMENT = 2;

    /** Index of the selection list among the declared arguments of both funnels. */
    private static final int SELECTION_ARGUMENT = 2;

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorMeshCallSites handles;
    private final CubismModelAccess modelAccess;

    /**
     * Creates the resolver.
     *
     * @param resolver the verified Editor-model resolver of the active session
     * @param modelAccess the live model access the projection reads
     */
    public EditorAutoMeshTargetResolver(final VerifiedMemberResolver resolver, final CubismModelAccess modelAccess) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.handles = GeneratedEditorMeshCallSites.bind(this.resolver);
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
    }

    @Override
    public void close() {
        handles.close();
    }

    @Override
    public Optional<List<AutoMeshResolvedTarget>> resolve(final AutoMeshFunnel funnel, final Object[] hostArguments) {
        Objects.requireNonNull(funnel, "funnel");
        final int selectionIndex = FIRST_DECLARED_ARGUMENT + SELECTION_ARGUMENT;
        if (hostArguments == null || hostArguments.length <= selectionIndex) {
            return Optional.empty();
        }
        if (!(hostArguments[selectionIndex] instanceof List<?> entries)) {
            return Optional.empty();
        }
        try {
            return project(funnel, entries, hostArguments[FIRST_DECLARED_ARGUMENT]);
        } catch (RuntimeException | LinkageError failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    private Optional<List<AutoMeshResolvedTarget>> project(
            final AutoMeshFunnel funnel, final List<?> entries, final Object completePack) {
        if (entries.isEmpty()) {
            return Optional.of(List.of());
        }
        final CubismModel active = modelAccess.active();
        final Drawables drawables = active.drawables();
        final List<Drawable> all = drawables.all();
        // One target has nothing to share a raster with, so its observation is not worth a read.
        final boolean sharesTextures = entries.size() > 1;
        final List<AutoMeshResolvedTarget> resolved = new ArrayList<>(entries.size());
        for (final Object entry : entries) {
            final Object source = sourceOf(funnel, entry);
            final String id = idOf(source);
            final Drawable match = id == null ? null : matching(all, id);
            if (match == null) {
                return Optional.empty();
            }
            resolved.add(new AutoMeshResolvedTarget(
                    funnel,
                    match,
                    source,
                    editableMeshOf(funnel, entry, source),
                    completePack,
                    sharesTextures ? textureInputOf(active, match) : Optional.empty()));
        }
        return Optional.of(List.copyOf(resolved));
    }

    /**
     * Returns the ArtMesh source one funnel element names, or {@code null} when it names none.
     *
     * <p>The modeling-mode funnel passes mesh-generator extensions, which reach their owner through
     * the extension base class. The mesh-editor funnel passes edit-data entries, which reach their
     * ArtMesh source directly. An element of the wrong type fails the receiver check of the
     * verified call site, which the caller turns into an unresolvable selection.</p>
     */
    private Object sourceOf(final AutoMeshFunnel funnel, final Object entry) {
        if (entry == null) {
            return null;
        }
        final Object source =
                switch (funnel) {
                    case MODELING_MODE -> handles.editableMeshExtensionOwner().invoke(entry);
                    case MESH_EDITOR_MODE ->
                        handles.meshEditDataClass().isInstance(entry)
                                ? handles.meshEditDataArtMeshSource().invoke(entry)
                                : null;
                };
        return source != null && handles.artMeshSourceClass().isInstance(source) ? source : null;
    }

    /**
     * Returns the editable mesh one funnel element carries for its source.
     *
     * <p>The mesh-editor funnel hands the editable mesh over directly. The modeling funnel carries
     * only the mesh-generator extension, so the drawable's own editable-mesh extension answers with
     * the mesh the Editor's generator replaces.</p>
     *
     * @return the editable mesh, or {@code null} when the host exposes none
     */
    private Object editableMeshOf(final AutoMeshFunnel funnel, final Object entry, final Object source) {
        switch (funnel) {
            case MESH_EDITOR_MODE:
                return handles.meshEditDataClass().isInstance(entry)
                        ? handles.meshEditDataEditableMesh().invoke(entry)
                        : null;
            case MODELING_MODE:
                return firstEditableMesh(source);
            default:
                return null;
        }
    }

    /**
     * Observes the authored texture input of one target.
     *
     * <p>The observation only feeds the dispatch's one-per-resource raster read, so a host that
     * cannot report it answers empty and the target pays its own read. It never fails the
     * resolution: the Editor still places the mesh, just without sharing a raster with its
     * neighbours.</p>
     *
     * @param active the model the projection already reads
     * @param drawable the SDK view of the target ArtMesh
     * @return the observed texture input, or empty when the host exposed none
     */
    private static Optional<ArtMeshTextureInput> textureInputOf(final CubismModel active, final Drawable drawable) {
        try {
            return active.textures().textureInput(drawable.id());
        } catch (RuntimeException | LinkageError unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            return Optional.empty();
        }
    }

    private Object firstEditableMesh(final Object source) {
        final Object extensions =
                handles.parameterControllableSourceExtensions().invoke(source);
        if (!(extensions instanceof Iterable<?> values)) {
            return null;
        }
        for (final Object extension : values) {
            if (handles.editableMeshExtensionClass().isInstance(extension)) {
                return handles.editableMeshExtensionMesh().invoke(extension);
            }
        }
        return null;
    }

    private String idOf(final Object source) {
        if (source == null) {
            return null;
        }
        final Object id = handles.parameterControllableSourceId().invoke(source);
        final Object value = id == null ? null : handles.idValue().invoke(id);
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static Drawable matching(final List<Drawable> drawables, final String id) {
        for (final Drawable drawable : drawables) {
            if (drawable.id().value().equals(id)) {
                return drawable;
            }
        }
        return null;
    }
}
