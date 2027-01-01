package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import java.lang.reflect.Array;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Resolves and revalidates the current native mesh editor, ArtMesh, selector, view, component, and camera. */
public final class MeshToolSessionResolver implements AutoCloseable {
    private final SnapshotReader reader;
    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorMeshCallSites handles;

    /**
     * Creates a new {@code MeshToolSessionResolver} instance.
     *
     * @param resolver the resolver
     * @param modelAccess the model access
     */
    public MeshToolSessionResolver(final VerifiedMemberResolver resolver, final CubismModelAccess modelAccess) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(modelAccess, "modelAccess");
        if (!SelectorAdmission.authorizesMeshToolSession(resolver)) {
            throw new IllegalArgumentException("Exact mesh-tool session selectors are not authorized.");
        }
        this.resolver = resolver;
        this.handles = GeneratedEditorMeshCallSites.bind(resolver);
        this.reader = exactReader(handles, modelAccess);
    }

    MeshToolSessionResolver(final SnapshotReader reader) {
        this.resolver = null;
        this.handles = null;
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    @Override
    public void close() {
        if (handles != null) {
            handles.close();
        }
    }

    /**
     * Resolves the exact current session at a verified lifecycle start.
     *
     * @param mode the mode
     * @param startEntries the start entries
     * @return the resolve
     */
    public Optional<NativeMeshToolSession> resolve(final Object mode, final List<?> startEntries) {
        return open(mode, startEntries, 0L);
    }

    Optional<NativeMeshToolSession> open(final Object mode, final List<?> startEntries, final long hostGeneration) {
        return snapshot(mode, startEntries, true).map(value -> new NativeMeshToolSession(hostGeneration, this, value));
    }

    Optional<Snapshot> currentSnapshot(final Object mode, final Object expectedArtMesh) {
        // Revalidation runs far more often than a lifecycle start, so it stays silent.
        return snapshot(mode, expectedArtMesh == null ? List.of() : List.of(expectedArtMesh), false);
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    GeneratedEditorMeshCallSites handles() {
        return handles;
    }

    /**
     * Reports why an exact session was refused and yields the supplied value.
     *
     * <p>Refusal is silent by contract — host lifecycle ingress must never throw — so without this
     * the operator cannot tell a host that is not in mesh-edit mode apart from a partially
     * materialised editor. Only a bounded step token is disclosed, and only on the lifecycle path,
     * never per sample.</p>
     */
    /** Reports one reader-level refusal; the reader only runs on the lifecycle path. */
    private static <T> T refuse(final String step) {
        return refuse(true, step, null);
    }

    private static <T> T refuse(final boolean reporting, final String step, final T value) {
        if (reporting) {
            try {
                dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                        "mesh-tool-session", "session refused at step=" + step);
            } catch (Throwable ignored) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
                // Diagnostics must never change resolution behaviour.
            }
        }
        return value;
    }

    private Optional<Snapshot> snapshot(final Object mode, final List<?> startEntries, final boolean reporting) {
        if (mode == null) return refuse(reporting, "mode-null", Optional.empty());
        try {
            final Snapshot snapshot = reader.read(mode, startEntries == null ? List.of() : List.copyOf(startEntries));
            if (snapshot == null) return refuse(reporting, "reader-no-snapshot", Optional.empty());
            if (snapshot.mode() != mode) return refuse(reporting, "mode-identity", Optional.empty());
            if (!snapshot.complete()) return refuse(reporting, "incomplete", Optional.empty());
            // The reader already derived the ArtMesh from the start entries and corroborated it
            // through the mode's own edit-data accessor, so no second entry comparison is needed.
            return Optional.of(snapshot);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            return refuse(reporting, "reader-failed", Optional.empty());
        }
    }

    private static SnapshotReader exactReader(
            final GeneratedEditorMeshCallSites handles, final CubismModelAccess modelAccess) {
        return (mode, startEntries) -> {
            if (!handles.meshEditorClass().isInstance(mode)) return refuse("editor-mode-type");
            final Object application = handles.appControllerInstance().invokeStatic();
            final Object document = handles.appControllerCurrentDocument().invoke(application);
            final Object modeDocument = handles.meshEditorDocument().invoke(mode);
            if (document == null
                    || document != modeDocument
                    || !handles.modelingDocumentClass().isInstance(document)) {
                return refuse("modeling-document");
            }

            final Object modelSource = handles.modelingDocumentModelSource().invoke(document);
            if (modelSource == null) return refuse("model-source");
            final Object allMeshes = handles.modelSourceAllArtMeshes().invoke(modelSource);
            final Object artMesh = singleArtMesh(handles, startEntries, allMeshes);
            if (artMesh == null) return refuse("art-mesh");
            final Object editData = handles.meshEditorEditDataFor().invoke(mode, artMesh);
            if (editData == null || !handles.meshEditDataClass().isInstance(editData)) {
                return refuse("edit-data");
            }
            final Object editDataArtMesh = handles.meshEditDataArtMeshSource().invoke(editData);
            final Object editableMesh = handles.meshEditDataEditableMesh().invoke(editData);
            if (editDataArtMesh != artMesh
                    || editableMesh == null
                    || !handles.editableMeshClass().isInstance(editableMesh)) {
                return refuse("editable-mesh");
            }

            final Object selection = handles.editableMeshSelection().invoke(editableMesh);
            if (selection == null || !handles.meshSelectionClass().isInstance(selection)) {
                return refuse("editable-selection");
            }
            final Object pointSelector = handles.meshSelectionPointSelector().invoke(selection);
            if (pointSelector == null || !handles.pointSelectorClass().isInstance(pointSelector)) {
                return refuse("point-selector");
            }

            final Object modelingView = handles.modelingDocumentLastActiveView().invoke(document);
            if (modelingView == null || !handles.modelingViewClass().isInstance(modelingView)) {
                return refuse("modeling-view");
            }
            final Object completePack = handles.viewCompletePack().invoke(modelingView);
            final Object mainView = handles.completePackMainView().invoke(completePack);
            final Object component = handles.widgetJcomponent().invoke(mainView);
            final Object camera = handles.modelingViewCamera().invoke(modelingView);
            if (completePack == null || mainView == null || component == null || camera == null)
                return refuse("view-component-or-camera");

            final Object id = handles.parameterControllableSourceId().invoke(artMesh);
            final Object idValue = handles.idValue().invoke(id);
            if (!(idValue instanceof String value) || value.isBlank()) return refuse("art-mesh-id");
            final Drawable drawable;
            try {
                drawable = modelAccess.active().drawables().find(new ArtMeshId(value));
            } catch (IllegalStateException | NoSuchElementException failure) {
                return refuse("drawable-lookup");
            }
            if (drawable == null
                    || drawable.id() == null
                    || !value.equals(drawable.id().value())) {
                return refuse("drawable-identity");
            }
            return new Snapshot(
                    mode,
                    editData,
                    document,
                    artMesh,
                    editableMesh,
                    selection,
                    pointSelector,
                    modelingView,
                    completePack,
                    component,
                    camera,
                    drawable,
                    application,
                    modelSource);
        };
    }

    /**
     * Derives the single ArtMesh an exact session edits from the native start list.
     *
     * <p>Native {@code startMode(List)} receives mesh-edit-data entries, and each one names the
     * ArtMesh it edits through its own accessor. Treating the entries themselves as ArtMesh sources
     * never matched, which refused every session. A host that hands over the ArtMesh source directly
     * is still accepted, and an ambiguous or unrelated list fails closed.</p>
     */
    static Object singleArtMesh(final VerifiedMemberResolver resolver, final List<?> entries, final Object allMeshes) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return singleArtMesh(handles, entries, allMeshes);
        }
    }

    static Object singleArtMesh(
            final GeneratedEditorMeshCallSites handles, final List<?> entries, final Object allMeshes) {
        Object match = null;
        if (entries == null) return null;
        for (Object entry : entries) {
            final Object source = artMeshSourceOf(handles, entry);
            if (source == null || !containsIdentity(allMeshes, source)) continue;
            if (match != null && match != source) return null;
            match = source;
        }
        return match;
    }

    /** Returns the ArtMesh source an edit-data entry names, or the entry itself when it is one. */
    private static Object artMeshSourceOf(final GeneratedEditorMeshCallSites handles, final Object entry) {
        if (entry == null) return null;
        if (handles.meshEditDataClass().isInstance(entry)) {
            final Object source = handles.meshEditDataArtMeshSource().invoke(entry);
            return source != null && handles.artMeshSourceClass().isInstance(source) ? source : null;
        }
        return handles.artMeshSourceClass().isInstance(entry) ? entry : null;
    }

    private static boolean containsIdentity(final Object values, final Object expected) {
        if (values == null || expected == null) return false;
        if (values instanceof Iterable<?> iterable) {
            for (Object value : iterable) if (value == expected) return true;
            return false;
        }
        if (values.getClass().isArray()) {
            for (int index = 0; index < Array.getLength(values); index++) {
                if (Array.get(values, index) == expected) return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    interface SnapshotReader {
        Snapshot read(Object mode, List<?> startEntries);
    }

    record Snapshot(
            Object mode,
            Object editData,
            Object document,
            Object artMesh,
            Object editableMesh,
            Object selection,
            Object pointSelector,
            Object modelingView,
            Object completePack,
            Object component,
            Object camera,
            Object drawable,
            Object application,
            Object modelSource) {
        boolean complete() {
            return mode != null
                    && editData != null
                    && document != null
                    && artMesh != null
                    && editableMesh != null
                    && selection != null
                    && pointSelector != null
                    && modelingView != null
                    && completePack != null
                    && component != null
                    && camera != null
                    && drawable != null
                    && application != null
                    && modelSource != null;
        }

        Snapshot withMode(final Object value) {
            return new Snapshot(
                    value,
                    editData,
                    document,
                    artMesh,
                    editableMesh,
                    selection,
                    pointSelector,
                    modelingView,
                    completePack,
                    component,
                    camera,
                    drawable,
                    application,
                    modelSource);
        }

        Snapshot withArtMesh(final Object value) {
            return new Snapshot(
                    mode,
                    editData,
                    document,
                    value,
                    editableMesh,
                    selection,
                    pointSelector,
                    modelingView,
                    completePack,
                    component,
                    camera,
                    drawable,
                    application,
                    modelSource);
        }
    }
}
