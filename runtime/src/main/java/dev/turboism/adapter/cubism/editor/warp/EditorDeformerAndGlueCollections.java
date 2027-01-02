package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorArtMeshEvaluationReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.EditorNativeSources;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.DeformerContainmentValidator;
import dev.turboism.sdk.cubism.model.DeformerContainmentViolation;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Package-private collection views and warp containment validation extracted from
 * {@link EditorDeformerAndGlueReadViews}.
 */
final class EditorDeformerAndGlueCollections {

    private EditorDeformerAndGlueCollections() {}

    static DeformerContainmentReport validateWarpContainment(
            final EditorDeformerAndGlueReadViews owner,
            final String identity,
            final Object modelSource,
            final Object model,
            final WarpDeformer parentWarp) {
        final EditorObjectReadCore core = owner.core;
        return EditorHostThread.dispatch("Validate deformer containment", () -> {
            final WarpEvaluationSnapshot parentSnap = parentWarp.evaluationSnapshot();
            final DeformerId parentId = parentSnap.deformerId();
            int checkedChildren = 0;
            int checkedVertices = 0;
            int outOfBounds = 0;
            final List<DeformerContainmentViolation> violations = new ArrayList<>();
            final int maxViolations = DeformerContainmentValidator.DEFAULT_MAX_VIOLATIONS;

            for (final ObjectRef drawableRef : core.artMeshes(identity, modelSource, model)) {
                final Optional<DeformerId> childParent =
                        core.parentDeformerId(identity, modelSource, model, drawableRef.source());
                if (childParent.isEmpty() || !childParent.get().equals(parentId)) {
                    continue;
                }
                final ArtMeshEvaluationSnapshot eval = new EditorArtMeshEvaluationReadAccess(owner.resolver)
                        .read(new ArtMeshId(drawableRef.id()), drawableRef.source(), drawableRef.instance(), model);
                if (eval.calculatedForm().isEmpty()) {
                    continue;
                }
                final List<Point2> positions = eval.calculatedForm().get().positions();
                checkedChildren++;
                checkedVertices += positions.size();
                final DeformerContainmentReport childReport = DeformerContainmentValidator.validateChildPoints(
                        parentSnap, "art_mesh", drawableRef.id(), positions, maxViolations);
                outOfBounds += childReport.outOfBoundsVertexCount();
                for (final var v : childReport.violations()) {
                    if (violations.size() < maxViolations) {
                        violations.add(v);
                    }
                }
            }

            for (final DeformerRef childRef : core.deformerRefs(identity, modelSource, model)) {
                if (childRef.id().equals(parentId.value())) {
                    continue;
                }
                final Optional<DeformerId> childParent =
                        core.parentDeformerId(identity, modelSource, model, childRef.source());
                if (childParent.isEmpty() || !childParent.get().equals(parentId)) {
                    continue;
                }
                final String childKind;
                final List<Point2> points;
                if (childRef.kind() == Kind.WARP) {
                    childKind = "warp_deformer";
                    points = owner.newWarp(identity, modelSource, model, childRef)
                            .evaluationSnapshot()
                            .canvasControlPoints();
                } else {
                    childKind = "rotation_deformer";
                    points = List.of(owner.newRotation(identity, modelSource, model, childRef)
                            .evaluationSnapshot()
                            .calculatedForm()
                            .origin());
                }
                checkedChildren++;
                checkedVertices += points.size();
                final DeformerContainmentReport childReport = DeformerContainmentValidator.validateChildPoints(
                        parentSnap, childKind, childRef.id(), points, maxViolations);
                outOfBounds += childReport.outOfBoundsVertexCount();
                for (final var v : childReport.violations()) {
                    if (violations.size() < maxViolations) {
                        violations.add(v);
                    }
                }
            }

            return new DeformerContainmentReport(
                    parentId, checkedChildren, checkedVertices, outOfBounds, List.copyOf(violations));
        });
    }

    static final class EditorWarpDeformers implements WarpDeformers {
        private final EditorDeformerAndGlueReadViews owner;
        private final String identity;
        private final Object source;
        private final Object model;

        EditorWarpDeformers(
                final EditorDeformerAndGlueReadViews owner,
                final String identity,
                final Object source,
                final Object model) {
            this.owner = owner;
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<WarpDeformer> all() {
            return owner.core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.WARP)
                    .map(ref -> owner.newWarp(identity, source, model, ref))
                    .toList();
        }

        @Override
        public WarpDeformer find(final DeformerId id) {
            Objects.requireNonNull(id, "id");
            return owner.core
                    .findDeformerRefById(identity, source, model, id.value())
                    .filter(ref -> ref.kind() == Kind.WARP)
                    .map(ref -> owner.newWarp(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism Warp Deformer is absent: " + id.value()));
        }
    }

    static final class EditorRotationDeformers implements RotationDeformers {
        private final EditorDeformerAndGlueReadViews owner;
        private final String identity;
        private final Object source;
        private final Object model;

        EditorRotationDeformers(
                final EditorDeformerAndGlueReadViews owner,
                final String identity,
                final Object source,
                final Object model) {
            this.owner = owner;
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<RotationDeformer> all() {
            return owner.core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.ROTATION)
                    .map(ref -> owner.newRotation(identity, source, model, ref))
                    .toList();
        }

        @Override
        public RotationDeformer find(final DeformerId id) {
            Objects.requireNonNull(id, "id");
            return owner.core
                    .findDeformerRefById(identity, source, model, id.value())
                    .filter(ref -> ref.kind() == Kind.ROTATION)
                    .map(ref -> owner.newRotation(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism Rotation Deformer is absent: " + id.value()));
        }
    }

    static final class EditorGlues implements Glues {
        private final EditorDeformerAndGlueReadViews owner;
        private final String identity;
        private final Object source;
        private final Object model;

        EditorGlues(
                final EditorDeformerAndGlueReadViews owner,
                final String identity,
                final Object source,
                final Object model) {
            this.owner = owner;
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Glue> all() {
            return owner.core.glueRefs(identity, source, model).stream()
                    .map(ref -> owner.newGlue(identity, source, model, ref))
                    .toList();
        }

        @Override
        public Glue find(final GlueId id) {
            Objects.requireNonNull(id, "id");
            return owner.core.glueRefs(identity, source, model).stream()
                    .filter(ref -> ref.id().equals(id.value()))
                    .findFirst()
                    .map(ref -> owner.newGlue(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism Glue is absent: " + id.value()));
        }

        @Override
        public Glue create(final String name, final ArtMeshId drawableA, final ArtMeshId drawableB) {
            return create(name, drawableA, drawableB, List.of());
        }

        @Override
        public Glue create(
                final String name,
                final ArtMeshId drawableA,
                final ArtMeshId drawableB,
                final List<GlueVertexBinding> vertexBindings) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(drawableA, "drawableA");
            Objects.requireNonNull(drawableB, "drawableB");
            final List<GlueVertexBinding> bindings =
                    List.copyOf(Objects.requireNonNull(vertexBindings, "vertexBindings"));
            if (drawableA.equals(drawableB)) {
                throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
            }
            return EditorModelObjectLifecycleSupport.runCreate(
                    owner.modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    Optional.empty(),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> EditorHostThread.dispatch("Cubism Glue creation", () -> {
                        final EditorObjectHierarchyEditAccess hierarchyEditAccess = owner.requireHierarchyEditAccess();
                        final List<ObjectRef> meshes = owner.core.artMeshes(identity, source, model);
                        final Object drawableASource = meshes.stream()
                                .filter(ref -> ref.id().equals(drawableA.value()))
                                .findFirst()
                                .orElseThrow(() ->
                                        new NoSuchElementException("Cubism ArtMesh is absent: " + drawableA.value()))
                                .source();
                        final Object drawableBSource = meshes.stream()
                                .filter(ref -> ref.id().equals(drawableB.value()))
                                .findFirst()
                                .orElseThrow(() ->
                                        new NoSuchElementException("Cubism ArtMesh is absent: " + drawableB.value()))
                                .source();
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createGlueSource(
                                        identity, source, model, name, drawableASource, drawableBSource, bindings);
                        return owner.core.glueRefs(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> owner.newGlue(identity, source, model, ref))
                                .orElseThrow(
                                        () -> unavailable("Created Glue is absent after the Editor instance update."));
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.GLUE, created.id().value()),
                    Glue::name);
        }

        @Override
        public void remove(final Glue glue) {
            Objects.requireNonNull(glue, "glue");
            EditorModelObjectLifecycleSupport.runDelete(
                    owner.modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    EditorModelObjectLifecycleSupport.objectRef(
                            glue, ModelObjectKind.GLUE, () -> glue.id().value()),
                    () -> EditorHostThread.dispatch("Cubism Glue deletion", () -> {
                        final Object nodeSource = EditorNativeSources.nativeSourceOf(glue, "Glue");
                        final boolean present = owner.core.glueRefs(identity, source, model).stream()
                                .anyMatch(ref -> ref.source() == nodeSource);
                        if (!present) {
                            throw unavailable("Cubism Glue reference is stale for the active Editor model generation.");
                        }
                        final EditorObjectHierarchyEditAccess hierarchyEditAccess = owner.requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, nodeSource, "Glue");
                        return null;
                    }));
        }

        @Override
        public void remove(final GlueId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    owner.modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    new ModelObjectReference(ModelObjectKind.GLUE, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Glue deletion", () -> {
                        final GlueRef target = owner.core.glueRefs(identity, source, model).stream()
                                .filter(ref -> ref.id().equals(id.value()))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException("Cubism Glue is absent: " + id.value()));
                        final EditorObjectHierarchyEditAccess hierarchyEditAccess = owner.requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, target.source(), "Glue");
                        return null;
                    }));
        }

        @Override
        public Optional<String> providerVersion() {
            owner.currentGuard.requireCurrent(identity, model);
            return Optional.of(owner.resolver.cubismVersion());
        }
    }

    static void setDeformerId(
            final EditorDeformerAndGlueReadViews owner,
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef value,
            final DeformerId id) {
        final ModelObjectKind kind =
                value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
        EditorModelObjectLifecycleSupport.runSetId(
                owner.modelObjectLifecycleEvents,
                kind,
                new ModelObjectReference(kind, value.id()),
                id != null ? id.value() : null,
                () -> owner.inspector.setDeformerId(identity, modelSource, model, value, id));
    }

    static void setDeformerTarget(
            final EditorDeformerAndGlueReadViews owner,
            final String identity,
            final Object modelSource,
            final Object model,
            final DeformerRef value,
            final Optional<DeformerId> target) {
        final Optional<DeformerId> checked = Objects.requireNonNull(target, "target");
        final ModelObjectKind kind =
                value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
        final Optional<ModelObjectReference> parentRef =
                resolveTargetDeformerRef(owner.core, identity, modelSource, model, checked);
        EditorModelObjectLifecycleSupport.runReparent(
                owner.modelObjectLifecycleEvents,
                kind,
                new ModelObjectReference(kind, value.id()),
                parentRef,
                () -> owner.inspector.setDeformerTarget(identity, modelSource, model, value, checked));
    }

    static void setGlueId(
            final EditorDeformerAndGlueReadViews owner,
            final String identity,
            final Object modelSource,
            final Object model,
            final GlueRef value,
            final GlueId id) {
        EditorModelObjectLifecycleSupport.runSetId(
                owner.modelObjectLifecycleEvents,
                ModelObjectKind.GLUE,
                new ModelObjectReference(ModelObjectKind.GLUE, value.id()),
                id != null ? id.value() : null,
                () -> owner.inspector.setGlueId(identity, modelSource, model, value, id));
    }

    static void applyDeformerToChildren(
            final EditorDeformerAndGlueReadViews owner,
            final String identity,
            final Object source,
            final Object model,
            final dev.turboism.sdk.cubism.model.Deformer deformer) {
        Objects.requireNonNull(deformer, "deformer");
        final Object nodeSource = EditorNativeSources.nativeSourceOf(deformer, "Deformer");
        owner.core.requireCurrentDeformerSource(identity, source, model, nodeSource);
        final EditorObjectHierarchyEditAccess hierarchyEditAccess = owner.requireHierarchyEditAccess();
        final ModelObjectKind kind = EditorModelObjectLifecycleSupport.deformerKind(deformer);
        EditorModelObjectLifecycleSupport.runDeleteAndReflect(
                owner.modelObjectLifecycleEvents,
                kind,
                EditorModelObjectLifecycleSupport.objectRef(
                        deformer, kind, () -> deformer.id().value()),
                () -> {
                    hierarchyEditAccess.applyToChildren(
                            identity,
                            source,
                            model,
                            nodeSource,
                            () -> owner.core.requireCurrentDeformerSource(identity, source, model, nodeSource));
                    return null;
                });
    }

    private static Optional<ModelObjectReference> resolveTargetDeformerRef(
            final EditorObjectReadCore core,
            final String currentIdentity,
            final Object currentModelSource,
            final Object currentModel,
            final Optional<DeformerId> target) {
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final DeformerId targetId = target.get();
        final ModelObjectKind parentKind = core.deformerRefs(currentIdentity, currentModelSource, currentModel).stream()
                .filter(candidate -> candidate.id().equals(targetId.value()))
                .findFirst()
                .map(candidate -> candidate.kind() == Kind.ROTATION
                        ? ModelObjectKind.ROTATION_DEFORMER
                        : ModelObjectKind.WARP_DEFORMER)
                .orElse(ModelObjectKind.WARP_DEFORMER);
        return Optional.of(new ModelObjectReference(parentKind, targetId.value()));
    }
}
