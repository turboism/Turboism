package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.ArtPathRef;
import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.integer;
import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.number;
import static dev.turboism.adapter.cubism.editor.EditorObjectReadCore.unavailable;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact-version read and lifecycle views for the Editor's Cubism 5.1+ ArtPath family.
 *
 * <p>Every {@link ArtPath} handle re-validates its backing {@code CArtPathSource} against the
 * active model generation on every access so stale handles fail closed.</p>
 */
final class EditorArtPathReadViews {

    private final VerifiedMemberResolver resolver;
    private final EditorObjectReadAccess.CurrentGuard currentGuard;
    private final EditorObjectReadCore core;
    private final EditorObjectInspectorAccess inspector;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;

    EditorArtPathReadViews(
            final VerifiedMemberResolver resolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectInspectorAccess inspector,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.core = Objects.requireNonNull(core, "core");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.hierarchyEditAccess = hierarchyEditAccess;
    }

    ArtPaths artPaths(final String identity, final Object source, final Object model) {
        core.requireArtPathReadAuthorized();
        return new EditorArtPaths(identity, source, model);
    }

    private final class EditorArtPath implements ArtPath, EditorNativeObjectRef {
        final String identity;
        final Object modelSource;
        final Object model;
        final ArtPathRef ref;

        EditorArtPath(final String identity, final Object modelSource, final Object model, final ArtPathRef ref) {
            this.identity = identity;
            this.modelSource = modelSource;
            this.model = model;
            this.ref = ref;
        }

        @Override
        public Object nativeSource() {
            return ref.source();
        }

        private ArtPathRef current() {
            return core.currentArtPath(identity, modelSource, model, ref);
        }

        @Override
        public ArtPathId id() {
            current();
            return new ArtPathId(ref.id());
        }

        @Override
        public String name() {
            final ArtPathRef value = current();
            return core.objectName(value.source(), value.id());
        }

        @Override
        public int index() {
            return core.artPathIndex(identity, modelSource, model, current().source());
        }

        @Override
        public Optional<PartId> parentPartId() {
            return core.parentPartId(current().source());
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return core.parentDeformerId(identity, modelSource, model, current().source());
        }

        @Override
        public boolean visible() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible",
                    current().source(),
                    "ArtPath visibility");
        }

        @Override
        public boolean locked() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked",
                    current().source(),
                    "ArtPath lock state");
        }

        @Override
        public boolean visibleInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    current().source(),
                    "ArtPath effective visibility");
        }

        @Override
        public boolean lockedInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    current().source(),
                    "ArtPath effective lock state");
        }

        @Override
        public float getOpacity() {
            final Object form = core.artPathForm(model, current().source());
            return number(resolver.invoke("cubism.editor-model.drawable-form.opacity", form), "ArtPath opacity");
        }

        @Override
        public int drawOrder() {
            final Object form = core.artPathForm(model, current().source());
            return integer(resolver.invoke("cubism.editor-model.drawable-form.draw-order", form), "ArtPath draw order");
        }

        @Override
        public Optional<String> brushGuid() {
            return core.artPathBrushGuid(current().source());
        }

        @Override
        public Optional<String> curveType() {
            return core.artPathCurveType(current().source());
        }

        @Override
        public int controlPointCount() {
            return core.artPathControlPointCount(model, current().source());
        }

        @Override
        public void setName(final String name) {
            final ArtPathRef value = current();
            inspector.setArtPathName(identity, modelSource, model, value, name);
        }

        @Override
        public void setId(final ArtPathId id) {
            final ArtPathRef value = current();
            inspector.setArtPathId(identity, modelSource, model, value, id);
        }

        @Override
        public void setVisible(final boolean visible) {
            final ArtPathRef value = current();
            inspector.setArtPathVisible(identity, modelSource, model, value, visible);
        }

        @Override
        public void setLocked(final boolean locked) {
            final ArtPathRef value = current();
            inspector.setArtPathLocked(identity, modelSource, model, value, locked);
        }

        @Override
        public void setOpacity(final float opacity) {
            final ArtPathRef value = current();
            inspector.setArtPathOpacity(identity, modelSource, model, value, opacity);
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            final ArtPathRef value = current();
            inspector.setArtPathDrawOrder(identity, modelSource, model, value, drawOrder);
        }

        @Override
        public void setParent(final Part parent, final int index) {
            final ArtPathRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(modelSource, parentSource);
            requireHierarchyEditAccess();
            hierarchyEditAccess.setParent(
                    identity, modelSource, model, value.source(), parentSource, false, index, "ArtPath");
            current();
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            final ArtPathRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Deformer parent");
            core.requireCurrentDeformerSource(identity, modelSource, model, parentSource);
            requireHierarchyEditAccess();
            hierarchyEditAccess.setParent(
                    identity, modelSource, model, value.source(), parentSource, true, index, "ArtPath");
            current();
        }
    }

    private final class EditorArtPaths implements ArtPaths {
        final String identity;
        final Object source;
        final Object model;

        EditorArtPaths(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<ArtPath> all() {
            return core.artPathRefs(identity, source, model).stream()
                    .map(ref -> (ArtPath) new EditorArtPath(identity, source, model, ref))
                    .toList();
        }

        @Override
        public ArtPath find(final ArtPathId id) {
            Objects.requireNonNull(id, "id");
            return core.artPathRefs(identity, source, model).stream()
                    .filter(ref -> ref.id().equals(id.value()))
                    .findFirst()
                    .map(ref -> (ArtPath) new EditorArtPath(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism ArtPath is absent: " + id.value()));
        }

        @Override
        public void remove(final ArtPath artPath) {
            Objects.requireNonNull(artPath, "artPath");
            EditorHostThread.dispatch("Cubism ArtPath deletion", () -> {
                final Object nodeSource = EditorNativeSources.nativeSourceOf(artPath, "ArtPath");
                final boolean present =
                        core.artPathRefs(identity, source, model).stream().anyMatch(ref -> ref.source() == nodeSource);
                if (!present) {
                    throw unavailable("Cubism ArtPath reference is stale for the active Editor model generation.");
                }
                requireHierarchyEditAccess();
                hierarchyEditAccess.remove(identity, source, model, nodeSource, "ArtPath");
                return null;
            });
        }

        @Override
        public void remove(final ArtPathId id) {
            Objects.requireNonNull(id, "id");
            EditorHostThread.dispatch("Cubism ArtPath deletion", () -> {
                final ArtPathRef target = core.artPathRefs(identity, source, model).stream()
                        .filter(ref -> ref.id().equals(id.value()))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException("Cubism ArtPath is absent: " + id.value()));
                requireHierarchyEditAccess();
                hierarchyEditAccess.remove(identity, source, model, target.source(), "ArtPath");
                return null;
            });
        }

        @Override
        public Optional<String> providerVersion() {
            currentGuard.requireCurrent(identity, model);
            return Optional.of(resolver.cubismVersion());
        }
    }

    private void requireHierarchyEditAccess() {
        if (hierarchyEditAccess == null) {
            throw new UnsupportedOperationException(
                    "Object-hierarchy editing is unavailable without the verified Editor hierarchy access.");
        }
    }
}
