package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDeformerInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Exact-version read views for the Editor's Deformer and Glue families: the warp and rotation
 * deformer views, the glue view, and the collections that enumerate and create them.
 *
 * <p>{@code EditorObjectReadAccess} stays the composition point (it owns the write families and
 * the ArtMesh projections) and delegates the deformer/glue families here. Every view re-resolves
 * its live instance through {@link EditorObjectReadCore} per access, so a stale SDK handle fails
 * closed instead of reading another generation.</p>
 */
public final class EditorDeformerAndGlueReadViews {
    private static final String MULTIPLY_COLOR = "cubism.editor-model.deformer-form.multiply-color";
    private static final String SCREEN_COLOR = "cubism.editor-model.deformer-form.screen-color";

    private final VerifiedMemberResolver resolver;
    private final EditorCurrentGuard currentGuard;
    private final EditorObjectReadCore core;
    private final EditorObjectWriteAccess writes;
    private final EditorObjectBindingReadAccess bindingReads;
    private final EditorObjectInspectorAccess inspector;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents = new ModelObjectLifecycleEvents();

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events model-object lifecycle event publisher
     */
    public void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Creates a new editor deformer and glue read views instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param core core
     * @param writes writes
     * @param bindingReads binding reads
     * @param inspector inspector
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     */
    public EditorDeformerAndGlueReadViews(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectWriteAccess writes,
            final EditorObjectBindingReadAccess bindingReads,
            final EditorObjectInspectorAccess inspector,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.core = Objects.requireNonNull(core, "core");
        this.writes = Objects.requireNonNull(writes, "writes");
        this.bindingReads = Objects.requireNonNull(bindingReads, "bindingReads");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
    }

    /**
     * Performs deformers on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return deformers result
     */
    public Deformers deformers(final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        return new EditorDeformers(identity, source, model);
    }

    /**
     * Performs warp deformers on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return warp deformers result
     */
    public WarpDeformers warpDeformers(final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        return new EditorWarpDeformers(identity, source, model);
    }

    /**
     * Performs rotation deformers on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return rotation deformers result
     */
    public RotationDeformers rotationDeformers(final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        return new EditorRotationDeformers(identity, source, model);
    }

    /**
     * Performs glues on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return glues result
     */
    public Glues glues(final String identity, final Object source, final Object model) {
        core.requireAuthorized();
        return new EditorGlues(identity, source, model);
    }

    private abstract class DeformerView
            implements Deformer, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        final String identity;
        final Object modelSource;
        final Object model;
        final DeformerRef ref;

        DeformerView(final String identity, final Object modelSource, final Object model, final DeformerRef ref) {
            this.identity = identity;
            this.modelSource = modelSource;
            this.model = model;
            this.ref = ref;
        }

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(EditorModelObjectLifecycleSupport.deformerKind(this), ref.id());
        }

        DeformerRef current() {
            return core.currentDeformer(identity, modelSource, model, ref);
        }

        @Override
        public Object nativeSource() {
            return ref.source();
        }

        @Override
        public DeformerId id() {
            current();
            return new DeformerId(ref.id());
        }

        @Override
        public int index() {
            return core.deformerIndex(identity, modelSource, model, current().source());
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
        public List<ParameterId> parameterIds() {
            return bindingReads.parameterIds(current().source());
        }

        @Override
        public String name() {
            return core.objectName(current().source(), ref.id());
        }

        @Override
        public void setName(final String name) {
            final DeformerRef value = current();
            final ModelObjectKind kind =
                    value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents, kind, new ModelObjectReference(kind, value.id()), name, () -> {
                        // Two verified rename seams exist: the Inspector envelope (deformer-source
                        // set-local-name + basic-setting undo + both palette refreshes) and the
                        // hierarchy rename seam (shared parameter-controllable-source set-local-name).
                        // Dispatch by the capability evidence actually loaded by the session.
                        if (resolver.authorizesFeature(
                                EditorDeformerInspectorSelectorContract.ADAPTER_SLICE_ID,
                                EditorDeformerInspectorSelectorContract.CAPABILITY_ID,
                                EditorDeformerInspectorSelectorContract.REQUIRED_ALIASES)) {
                            inspector.setDeformerName(identity, modelSource, model, value, name);
                        } else {
                            requireHierarchyEditAccess();
                            hierarchyEditAccess.setName(identity, modelSource, model, value.source(), name, "Deformer");
                        }
                    });
        }

        @Override
        public void setId(final DeformerId id) {
            final DeformerRef value = current();
            inspector.setDeformerId(identity, modelSource, model, value, id);
        }

        @Override
        public void setTargetDeformer(final Optional<DeformerId> target) {
            final DeformerRef value = current();
            inspector.setDeformerTarget(identity, modelSource, model, value, target);
        }

        @Override
        public void setMultiplyColor(final Color color) {
            final DeformerRef value = current();
            inspector.setDeformerMultiplyColor(identity, modelSource, model, value, color);
        }

        @Override
        public void setScreenColor(final Color color) {
            final DeformerRef value = current();
            inspector.setDeformerScreenColor(identity, modelSource, model, value, color);
        }

        @Override
        public boolean visible() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible",
                    current().source(),
                    "Deformer visibility");
        }

        @Override
        public void setVisible(final boolean visible) {
            final DeformerRef value = current();
            writes.setSourceFlag(
                    value.kind(),
                    modelSource,
                    value.source(),
                    "cubism.editor-model.parameter-controllable-source.visible",
                    "cubism.editor-model.parameter-controllable-source.set-visible",
                    visible,
                    "Set Deformer visibility");
        }

        @Override
        public boolean locked() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked",
                    current().source(),
                    "Deformer lock state");
        }

        @Override
        public void setLocked(final boolean locked) {
            final DeformerRef value = current();
            writes.setSourceFlag(
                    value.kind(),
                    modelSource,
                    value.source(),
                    "cubism.editor-model.parameter-controllable-source.locked",
                    "cubism.editor-model.parameter-controllable-source.set-locked",
                    locked,
                    "Set Deformer lock state");
        }

        @Override
        public boolean visibleInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    current().source(),
                    "Deformer effective visibility");
        }

        @Override
        public boolean lockedInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    current().source(),
                    "Deformer effective lock state");
        }

        @Override
        public float getOpacity() {
            return number(
                    resolver.invoke(
                            "cubism.editor-model.deformer-form.opacity",
                            core.deformerForm(current().instance())),
                    "Deformer opacity");
        }

        @Override
        public void setOpacity(final float opacity) {
            final DeformerRef value = current();
            writes.setOpacity(
                    value.kind(),
                    modelSource,
                    value.source(),
                    core.deformerForm(value.instance()),
                    "cubism.editor-model.deformer-form.opacity",
                    "cubism.editor-model.deformer-form.set-opacity",
                    opacity,
                    "Set Deformer opacity");
        }

        @Override
        public Color multiplyColor() {
            return core.readColor(
                    resolver.invoke(MULTIPLY_COLOR, core.deformerForm(current().instance())));
        }

        @Override
        public Color screenColor() {
            return core.readColor(
                    resolver.invoke(SCREEN_COLOR, core.deformerForm(current().instance())));
        }

        @Override
        public int parentPartIndex() {
            return core.parentPartIndex(modelSource, current().source());
        }

        @Override
        public int parentDeformerIndex() {
            return core.parentDeformerIndex(
                    identity, modelSource, model, current().source());
        }

        @Override
        public IntSequence parameters() {
            final List<ParameterId> ids = parameterIds();
            return intSequence(core.parameterIndices(model, ids));
        }

        @Override
        public void setParent(final Part parent, final int index) {
            final DeformerRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(modelSource, parentSource);
            final ModelObjectKind kind =
                    value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    kind,
                    new ModelObjectReference(kind, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, false, index, "Deformer");
                        current();
                    });
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            final DeformerRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Deformer parent");
            core.requireCurrentDeformerSource(identity, modelSource, model, parentSource);
            final ModelObjectKind kind =
                    value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    kind,
                    new ModelObjectReference(kind, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, true, index, "Deformer");
                        current();
                    });
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final DeformerRef value = current();
            final ParameterBindingTarget target = value.kind() == Kind.WARP
                    ? ParameterBindingTarget.warpDeformer(new DeformerId(value.id()))
                    : ParameterBindingTarget.rotationDeformer(new DeformerId(value.id()));
            return bindingReads.parameterBindings(identity, modelSource, model, value.source(), target);
        }

        @Override
        public List<ParameterBinding> getNormalParameterBindings() {
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> !bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public List<ParameterBinding> getCombinedParameterBindings() {
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public boolean hasOriginalShape() {
            return EditorHostThread.dispatch(
                    "Check deformer original shape",
                    () -> NativeDeformerLifecycleBridge.hasOriginalShape(
                            resolver, current().source()));
        }

        @Override
        public void restoreOriginalShape() {
            final DeformerRef value = current();
            NativeDeformerLifecycleBridge.restoreOriginalShape(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.source());
        }

        @Override
        public void updateOriginalShape() {
            final DeformerRef value = current();
            NativeDeformerLifecycleBridge.updateOriginalShape(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.instance());
        }

        @Override
        public void deleteOriginalShape() {
            final DeformerRef value = current();
            NativeDeformerLifecycleBridge.deleteOriginalShape(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.source());
        }

        @Override
        public dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult deleteAndReflectToChildren() {
            final DeformerRef value = current();
            final ModelObjectKind kind =
                    value.kind() == Kind.WARP ? ModelObjectKind.WARP_DEFORMER : ModelObjectKind.ROTATION_DEFORMER;
            return EditorModelObjectLifecycleSupport.runDeleteAndReflect(
                    modelObjectLifecycleEvents, kind, new ModelObjectReference(kind, value.id()), () -> {
                        final List<dev.turboism.sdk.cubism.id.ParameterId> boundParameters =
                                getParameterBindings().stream()
                                        .map(ParameterBinding::parameterId)
                                        .distinct()
                                        .toList();
                        return NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                                resolver,
                                currentGuard,
                                authoringCoordinator,
                                authoringBinding,
                                identity,
                                modelSource,
                                model,
                                value.id(),
                                value.source(),
                                boundParameters);
                    });
        }

        @Override
        public Point2 transformLocalToCanvas(final Point2 localPoint) {
            Objects.requireNonNull(localPoint, "localPoint");
            return transformPoint("cubism.editor-model.deformer.transform-local-to-canvas", true, localPoint);
        }

        @Override
        public Point2 transformCanvasToLocal(final Point2 canvasPoint) {
            Objects.requireNonNull(canvasPoint, "canvasPoint");
            return transformPoint("cubism.editor-model.deformer.transform-canvas-to-local", false, canvasPoint);
        }

        private Point2 transformPoint(final String alias, final boolean localToCanvas, final Point2 input) {
            if (!Float.isFinite(input.x()) || !Float.isFinite(input.y())) {
                throw new IllegalArgumentException("Transform input coordinates must be finite");
            }
            return EditorHostThread.dispatch("Deformer canvas transform", () -> {
                final java.util.Set<String> required = java.util.Set.of(alias);
                final boolean authorized = EditorReviewedGeneration.admits(resolver)
                        && (resolver.authorizesFeature(
                                        dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract
                                                .ADAPTER_SLICE_ID,
                                        dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract
                                                .CAPABILITY_ID,
                                        required)
                                || resolver.authorizesFeature(
                                        dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract
                                                .ADAPTER_SLICE_ID,
                                        dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract
                                                .WRITE_CAPABILITY_ID,
                                        required));
                if (!authorized) {
                    throw new UnsupportedOperationException(
                            "Verified Deformer canvas transform is unavailable for alias: " + alias);
                }
                final DeformerRef value = current();
                final float[] src = new float[] {input.x(), input.y()};
                final float[] dst = new float[2];
                core.transformDeformerPoint(value.instance(), localToCanvas, src, dst);
                if (!Float.isFinite(dst[0]) || !Float.isFinite(dst[1])) {
                    throw new IllegalStateException("Deformer transform produced non-finite coordinates");
                }
                return new Point2(dst[0], dst[1]);
            });
        }
    }

    private final class EditorWarp extends DeformerView implements WarpDeformer {
        EditorWarp(final String identity, final Object modelSource, final Object model, final DeformerRef ref) {
            super(identity, modelSource, model, ref);
        }

        @Override
        public java.util.Optional<BezierGrid> bezierGrid(int level) {
            return writes.bezierGrid(current().source(), level);
        }

        @Override
        public BezierEditType globalBezierEditType() {
            return NativeWarpBezierBridge.editType(current().source());
        }

        @Override
        public void setGlobalBezierEditType(BezierEditType type) {
            NativeWarpBezierBridge.setEditType(current().source(), type);
        }

        @Override
        public void replaceBezierGrid(BezierGrid grid) {
            writes.replaceBezierGrid(modelSource, current().source(), grid);
        }

        @Override
        public WarpGrid grid() {
            final DeformerRef value = current();
            return core.warpGrid(value.source(), value.instance());
        }

        @Override
        public void replaceGrid(final WarpGrid grid) {
            final DeformerRef value = current();
            writes.replaceWarpGrid(modelSource, value, grid);
        }

        @Override
        public void smartExpand() {
            final DeformerRef value = current();
            NativeDeformerLifecycleBridge.smartExpand(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.source());
        }

        @Override
        public void reshape(final int editLevel) {
            final DeformerRef value = current();
            NativeDeformerLifecycleBridge.reshape(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.instance(),
                    editLevel);
        }

        @Override
        public dev.turboism.sdk.cubism.model.DeformerContainmentReport validateContainment() {
            return EditorDeformerAndGlueReadViews.this.validateWarpContainment(identity, modelSource, model, this);
        }

        @Override
        public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorHostThread.dispatch("Ordinary keyform write prerequisite observation", () -> {
                current();
                return EditorOrdinaryKeyformWriteSupport.read(resolver, Kind.WARP, authoringCoordinator != null);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch(
                    "Warp stored authoring snapshot",
                    () -> new EditorWarpAuthoringReadAccess(resolver)
                            .read(new DeformerId(ref.id()), current().source()));
        }

        @Override
        public dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot evaluationSnapshot() {
            return EditorHostThread.dispatch("Warp evaluated canvas snapshot", () -> {
                final DeformerRef value = current();
                return new EditorWarpEvaluationAccess(resolver)
                        .read(new DeformerId(ref.id()), value.source(), value.instance(), modelSource);
            });
        }

        @Override
        public void setCurrentKeyformCanvasPositions(
                final dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot expected,
                final List<Point2> canvasControlPoints) {
            new EditorWarpEvaluationAccess(resolver)
                    .writeCanvasPositions(
                            new DeformerId(ref.id()),
                            this::current,
                            modelSource,
                            model,
                            expected,
                            canvasControlPoints,
                            () -> {
                                if (authoringCoordinator == null
                                        || !resolver.authorizesFeature(
                                                "adapter.editor-model.readwrite",
                                                "cubism.editor-history.read",
                                                EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                                    throw new UnsupportedOperationException(
                                            "Canvas-space Warp writes require the authoring transaction coordinator");
                                }
                            },
                            (label, mutation, applied, compensation, restored) -> writes.writeWarpKeyforms(
                                    modelSource, current().source(), label, mutation, applied, compensation, restored));
        }

        @Override
        public dev.turboism.sdk.cubism.model.WarpMorphSnapshot morphSnapshot() {
            return EditorHostThread.dispatch(
                    "Warp opacity morph snapshot",
                    () -> new EditorWarpMorphState(resolver, current().source(), modelSource, model)
                            .snapshot(new DeformerId(ref.id())));
        }

        @Override
        public void createOpacityMorphKeyform(
                final ParameterId parameterId, final float keyValue, final float absoluteOpacity) {
            createWarpMorph(parameterId, keyValue, absoluteOpacity, null);
        }

        @Override
        public void createMorphKeyform(
                final ParameterId parameterId, final float keyValue, final List<Point2> controls) {
            createWarpMorph(parameterId, keyValue, null, List.copyOf(controls));
        }

        private void createWarpMorph(
                final ParameterId parameterId,
                final float keyValue,
                final Float absoluteOpacity,
                final List<Point2> controls) {
            final Runnable requireTransaction = () -> {
                if (authoringCoordinator == null
                        || !resolver.authorizesFeature(
                                "adapter.editor-model.readwrite",
                                "cubism.editor-history.read",
                                EditorHistoryReadSelectorContract.REQUIRED_ALIASES))
                    throw new UnsupportedOperationException("Warp opacity morph requires authoring coordinator");
            };
            // Reject stale public handles now; captured history callbacks use source identity.
            EditorHostThread.dispatch(
                    "Warp morph source identity", () -> current().source());
            final java.util.function.Supplier<Object> replaySource =
                    () -> core.replayDeformerSource(identity, modelSource, model, ref);
            EditorWarpMorphAccess.create(
                    resolver,
                    new DeformerId(ref.id()),
                    replaySource,
                    modelSource,
                    model,
                    parameterId,
                    keyValue,
                    absoluteOpacity,
                    controls,
                    requireTransaction,
                    () -> authoringCoordinator.isCreatedTargetRestored(
                            Objects.requireNonNull(authoringBinding.get(), "authoring binding"), ref.source()),
                    contribution -> {
                        requireTransaction.run();
                        authoringCoordinator.mutate(
                                Objects.requireNonNull(authoringBinding.get(), "authoring binding"), contribution);
                    },
                    () -> {
                        final var unused = replaySource.get();
                        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                        writes.refresh(
                                resolver.invokeStatic("cubism.editor-model.app-controller.instance"), Kind.WARP, true);
                    });
        }

        @Override
        public void setOrdinaryKeyformPositions(
                final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.WarpKeyformPositions> edits) {
            EditorWarpKeyformAccess.writeBatch(
                    resolver,
                    new DeformerId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    expected,
                    edits,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored Warp batches require the authoring transaction coordinator");
                        }
                    },
                    (form, property, label, mutation, applied, compensation, restored) -> writes.writeWarpKeyforms(
                            modelSource, current().source(), label, mutation, applied, compensation, restored));
        }

        @Override
        public void setOrdinaryKeyformCanvasPositions(
                final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.WarpKeyformPositions> edits) {
            new EditorWarpEvaluationAccess(resolver)
                    .writeOrdinaryCanvasPositions(
                            new DeformerId(ref.id()),
                            this::current,
                            modelSource,
                            model,
                            expected,
                            edits,
                            () -> {
                                if (authoringCoordinator == null
                                        || !resolver.authorizesFeature(
                                                "adapter.editor-model.readwrite",
                                                "cubism.editor-history.read",
                                                EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                                    throw new UnsupportedOperationException(
                                            "Canvas-space Warp batches require the authoring transaction coordinator");
                                }
                            },
                            (form, property, label, mutation, applied, compensation, restored) ->
                                    writes.writeWarpKeyforms(
                                            modelSource,
                                            current().source(),
                                            label,
                                            mutation,
                                            applied,
                                            compensation,
                                            restored));
        }

        @Override
        public void setOrdinaryKeyformValues(
                final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.WarpKeyformValues> edits) {
            EditorWarpKeyformAccess.writeValues(
                    resolver,
                    new DeformerId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    expected,
                    edits,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored Warp batches require the authoring transaction coordinator");
                        }
                    },
                    (form, property, label, mutation, applied, compensation, restored) -> writes.writeWarpKeyforms(
                            modelSource, current().source(), label, mutation, applied, compensation, restored));
        }
    }

    private final class EditorRotation extends DeformerView implements RotationDeformer {
        EditorRotation(final String identity, final Object modelSource, final Object model, final DeformerRef ref) {
            super(identity, modelSource, model, ref);
        }

        @Override
        public float baseAngle() {
            return number(
                    resolver.invoke(
                            "cubism.editor-model.rotation-source.base-angle",
                            current().source()),
                    "Rotation base angle");
        }

        @Override
        public void setBaseAngle(final float angle) {
            if (!Float.isFinite(angle)) throw new IllegalArgumentException("angle must be finite");
            final DeformerRef value = current();
            writes.requireWriteAuthorized(Kind.ROTATION);
            if (Float.compare(baseAngle(), angle) == 0) return;
            writes.write(
                    Kind.ROTATION,
                    modelSource,
                    value.source(),
                    "Set Rotation base angle",
                    () -> resolver.invoke(
                            "cubism.editor-model.rotation-source.set-base-angle", value.source(), Float.valueOf(angle)),
                    () -> Float.compare(
                                    number(
                                            resolver.invoke(
                                                    "cubism.editor-model.rotation-source.base-angle", value.source()),
                                            "Rotation base angle"),
                                    angle)
                            == 0);
        }

        @Override
        public RotationDeformerForm form() {
            return core.rotationForm(current().instance());
        }

        @Override
        public void replaceForm(final RotationDeformerForm form) {
            final DeformerRef value = current();
            writes.replaceRotationForm(modelSource, value, form);
        }

        @Override
        public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorHostThread.dispatch("Ordinary keyform write prerequisite observation", () -> {
                current();
                return EditorOrdinaryKeyformWriteSupport.read(resolver, Kind.ROTATION, authoringCoordinator != null);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch(
                    "Rotation stored authoring snapshot",
                    () -> new EditorRotationAuthoringReadAccess(resolver)
                            .read(new DeformerId(ref.id()), current().source()));
        }

        @Override
        public dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot evaluationSnapshot() {
            return EditorHostThread.dispatch("Rotation evaluated snapshot", () -> {
                final DeformerRef value = current();
                return new EditorRotationEvaluationAccess(resolver)
                        .read(new DeformerId(ref.id()), value.source(), value.instance(), modelSource);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.RotationMorphSnapshot morphSnapshot() {
            return EditorHostThread.dispatch(
                    "Rotation morph snapshot",
                    () -> new EditorRotationMorphState(resolver, current().source(), modelSource, model)
                            .snapshot(new DeformerId(ref.id())));
        }

        @Override
        public void createOpacityMorphKeyform(
                final ParameterId parameterId, final float keyValue, final float absoluteOpacity) {
            createRotationMorph(parameterId, keyValue, absoluteOpacity, null);
        }

        @Override
        public void createMorphKeyform(
                final ParameterId parameterId, final float keyValue, final RotationDeformerForm absoluteForm) {
            createRotationMorph(parameterId, keyValue, null, Objects.requireNonNull(absoluteForm, "absoluteForm"));
        }

        private void createRotationMorph(
                final ParameterId parameterId,
                final float keyValue,
                final Float absoluteOpacity,
                final RotationDeformerForm absoluteForm) {
            final Runnable requireTransaction = () -> {
                if (authoringCoordinator == null
                        || !resolver.authorizesFeature(
                                "adapter.editor-model.readwrite",
                                "cubism.editor-history.read",
                                EditorHistoryReadSelectorContract.REQUIRED_ALIASES))
                    throw new UnsupportedOperationException("Rotation morph requires authoring coordinator");
            };
            EditorHostThread.dispatch(
                    "Rotation morph source identity", () -> current().source());
            final java.util.function.Supplier<Object> replaySource =
                    () -> core.replayDeformerSource(identity, modelSource, model, ref);
            EditorRotationMorphAccess.create(
                    resolver,
                    new DeformerId(ref.id()),
                    replaySource,
                    modelSource,
                    model,
                    parameterId,
                    keyValue,
                    absoluteOpacity,
                    absoluteForm,
                    requireTransaction,
                    () -> authoringCoordinator.isCreatedTargetRestored(
                            Objects.requireNonNull(authoringBinding.get(), "authoring binding"), ref.source()),
                    contribution -> {
                        requireTransaction.run();
                        authoringCoordinator.mutate(
                                Objects.requireNonNull(authoringBinding.get(), "authoring binding"), contribution);
                    },
                    () -> {
                        final var unused = replaySource.get();
                        resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                        writes.refresh(
                                resolver.invokeStatic("cubism.editor-model.app-controller.instance"),
                                Kind.ROTATION,
                                true);
                    });
        }

        @Override
        public void setOrdinaryKeyformForms(
                final dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.RotationKeyformForm> edits) {
            writes.requireWriteAuthorized(Kind.ROTATION);
            EditorRotationKeyformAccess.writeBatch(
                    resolver,
                    new DeformerId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    expected,
                    edits,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored Rotation batches require the authoring transaction coordinator");
                        }
                    },
                    (form, property, label, mutation, applied, compensation, restored) -> writes.writeRotationKeyforms(
                            modelSource, current().source(), label, mutation, applied, compensation, restored));
        }

        @Override
        public void setOrdinaryKeyformValues(
                final dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.RotationKeyformValues> edits) {
            writes.requireWriteAuthorized(Kind.ROTATION);
            EditorRotationKeyformAccess.writeValues(
                    resolver,
                    new DeformerId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    expected,
                    edits,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored Rotation batches require the authoring transaction coordinator");
                        }
                    },
                    (form, property, label, mutation, applied, compensation, restored) -> writes.writeRotationKeyforms(
                            modelSource, current().source(), label, mutation, applied, compensation, restored));
        }

        @Override
        public ParameterId addRotationParameter(
                final String parameterName, final ParameterId parameterId, final float maxAngle) {
            final DeformerRef value = current();
            return NativeDeformerLifecycleBridge.addRotationParameter(
                    resolver,
                    currentGuard,
                    authoringCoordinator,
                    authoringBinding,
                    identity,
                    modelSource,
                    model,
                    value.id(),
                    value.instance(),
                    parameterName,
                    parameterId,
                    maxAngle);
        }
    }

    private final class EditorGlue
            implements Glue, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        final String identity;
        final Object modelSource;
        final Object model;
        final GlueRef ref;

        EditorGlue(final String identity, final Object modelSource, final Object model, final GlueRef ref) {
            this.identity = identity;
            this.modelSource = modelSource;
            this.model = model;
            this.ref = ref;
        }

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.GLUE, ref.id());
        }

        @Override
        public Object nativeSource() {
            return ref.source();
        }

        GlueRef current() {
            return core.currentGlue(identity, modelSource, model, ref);
        }

        ObjectRef target(final String alias) {
            return core.glueTarget(identity, modelSource, model, current(), alias);
        }

        @Override
        public GlueId id() {
            current();
            return new GlueId(ref.id());
        }

        @Override
        public String name() {
            return inspector.glueName(current());
        }

        @Override
        public void setName(final String name) {
            final GlueRef value = current();
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    new ModelObjectReference(ModelObjectKind.GLUE, value.id()),
                    name,
                    () -> inspector.setGlueName(identity, modelSource, model, value, name));
        }

        @Override
        public void setId(final GlueId id) {
            final GlueRef value = current();
            inspector.setGlueId(identity, modelSource, model, value, id);
        }

        @Override
        public float intensity() {
            return inspector.glueIntensity(identity, modelSource, model, current());
        }

        @Override
        public void setIntensity(final float intensity) {
            final GlueRef value = current();
            inspector.setGlueIntensity(identity, modelSource, model, value, intensity);
        }

        @Override
        public void setDrawableA(final ArtMeshId id) {
            final GlueRef value = current();
            inspector.setGlueDrawableA(identity, modelSource, model, value, id);
        }

        @Override
        public void setDrawableB(final ArtMeshId id) {
            final GlueRef value = current();
            inspector.setGlueDrawableB(identity, modelSource, model, value, id);
        }

        @Override
        public int index() {
            final GlueRef value = current();
            final List<GlueRef> values = core.glueRefs(identity, modelSource, model);
            for (int index = 0; index < values.size(); index++) {
                if (values.get(index).source() == value.source()) return index;
            }
            throw unavailable("Editor Glue is outside the active model.");
        }

        @Override
        public ArtMeshId drawableAId() {
            return new ArtMeshId(
                    target("cubism.editor-model.glue-source.target-art-mesh-a").id());
        }

        @Override
        public ArtMeshId drawableBId() {
            return new ArtMeshId(
                    target("cubism.editor-model.glue-source.target-art-mesh-b").id());
        }

        @Override
        public List<ParameterId> parameterIds() {
            return bindingReads.parameterIds(current().source());
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings() {
            return inspector.glueVertexBindings(identity, modelSource, model, current());
        }

        @Override
        public void setVertexBindings(final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> bindings) {
            final GlueRef value = current();
            inspector.setGlueVertexBindings(identity, modelSource, model, value, bindings);
        }

        @Override
        public int drawableA() {
            return core.artMeshIndex(
                    identity,
                    modelSource,
                    model,
                    target("cubism.editor-model.glue-source.target-art-mesh-a").source());
        }

        @Override
        public int drawableB() {
            return core.artMeshIndex(
                    identity,
                    modelSource,
                    model,
                    target("cubism.editor-model.glue-source.target-art-mesh-b").source());
        }

        @Override
        public IntSequence parameters() {
            return intSequence(core.parameterIndices(model, parameterIds()));
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final GlueRef value = current();
            return bindingReads.parameterBindings(
                    identity, modelSource, model, value.source(), ParameterBindingTarget.glue(new GlueId(value.id())));
        }

        @Override
        public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorHostThread.dispatch("Ordinary keyform write prerequisite observation", () -> {
                current();
                return EditorOrdinaryKeyformWriteSupport.readGlue(resolver, authoringCoordinator != null);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch(
                    "Glue stored authoring snapshot",
                    () -> new EditorGlueAuthoringReadAccess(resolver)
                            .read(new GlueId(ref.id()), current().source()));
        }

        @Override
        public dev.turboism.sdk.cubism.model.GlueKeyform ordinaryKeyform(
                final List<dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate> coordinates) {
            return EditorGlueKeyformAccess.open(
                    resolver,
                    new GlueId(ref.id()),
                    () -> current().source(),
                    coordinates,
                    this::requireAuthoringTransaction,
                    glueKeyformWriter());
        }

        @Override
        public void setOrdinaryKeyformValues(
                final dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.GlueKeyformValues> edits) {
            EditorGlueKeyformAccess.writeValues(
                    resolver,
                    new GlueId(ref.id()),
                    () -> current().source(),
                    expected,
                    edits,
                    this::requireAuthoringTransaction,
                    glueKeyformWriter());
        }

        private void requireAuthoringTransaction() {
            if (authoringCoordinator == null
                    || !resolver.authorizesFeature(
                            "adapter.editor-model.readwrite",
                            "cubism.editor-history.read",
                            EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Stored Glue keyform writes require the authoring transaction coordinator.");
            }
        }

        private EditorKeyformWriter glueKeyformWriter() {
            return new EditorKeyformWriter() {
                @Override
                public void write(
                        final Object form,
                        final String property,
                        final String label,
                        final Runnable mutation,
                        final java.util.function.BooleanSupplier applied,
                        final Runnable compensation,
                        final java.util.function.BooleanSupplier restored) {
                    writes.writeGlueKeyformProperty(
                            EditorObjectWriteAccess.UndoKind.KEYFORM_EDIT,
                            modelSource,
                            current().source(),
                            property,
                            label,
                            mutation,
                            applied,
                            compensation,
                            restored);
                }

                @Override
                public boolean ownsParentRecovery() {
                    return authoringCoordinator != null
                            && authoringBinding != null
                            && authoringCoordinator.isCreatedTargetRestored(authoringBinding.get(), ref.source());
                }
            };
        }
    }

    private final class EditorDeformers implements Deformers {
        final String identity;
        final Object source;
        final Object model;

        EditorDeformers(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Deformer> all() {
            return core.deformerRefs(identity, source, model).stream()
                    .map(this::view)
                    .toList();
        }

        @Override
        public Deformer find(final DeformerId id) {
            Objects.requireNonNull(id, "id");
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.id().equals(id.value()))
                    .findFirst()
                    .map(this::view)
                    .orElseThrow(() -> new NoSuchElementException("Cubism Deformer is absent: " + id.value()));
        }

        private Deformer view(final DeformerRef ref) {
            return ref.kind() == Kind.WARP
                    ? new EditorWarp(identity, source, model, ref)
                    : new EditorRotation(identity, source, model, ref);
        }

        @Override
        public WarpDeformer createWarp(
                final String name, final Part parent, final int index, final int rows, final int columns) {
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(source, parentSource);
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.WARP_DEFORMER,
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> {
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createWarpSource(
                                        identity,
                                        source,
                                        model,
                                        name,
                                        parentSource,
                                        false,
                                        index,
                                        EditorObjectHierarchyEditAccess.defaultWarpGrid(rows, columns));
                        return core.deformerRefs(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (WarpDeformer) new EditorWarp(identity, source, model, ref))
                                .orElseThrow(() -> unavailable(
                                        "Created Warp Deformer is absent after the Editor instance update."));
                    },
                    created -> new ModelObjectReference(
                            ModelObjectKind.WARP_DEFORMER, created.id().value()),
                    WarpDeformer::name);
        }

        @Override
        public WarpDeformer createWarp(
                final String name,
                final Part parent,
                final int index,
                final Optional<DeformerId> target,
                final WarpGrid grid) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(grid, "grid");
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.WARP_DEFORMER,
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> EditorHostThread.dispatch("Create initialized Warp", () -> {
                        final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
                        core.requireCurrentPartSource(source, parentSource);
                        final Object targetSource = target.map(id -> core.deformerRefs(identity, source, model).stream()
                                        .filter(ref -> ref.id().equals(id.value()))
                                        .findFirst()
                                        .orElseThrow(() ->
                                                new NoSuchElementException("Warp target is absent: " + id.value()))
                                        .source())
                                .orElse(null);
                        final var created = hierarchyEditAccess.createWarpSource(
                                identity, source, model, name, parentSource, false, index, grid, targetSource);
                        return core.deformerRefs(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (WarpDeformer) new EditorWarp(identity, source, model, ref))
                                .orElseThrow(() -> unavailable("Created Warp is absent after instance update."));
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.WARP_DEFORMER, created.id().value()),
                    WarpDeformer::name);
        }

        @Override
        public RotationDeformer createRotation(final String name, final Part parent, final int index) {
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(source, parentSource);
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ROTATION_DEFORMER,
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> {
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createRotationSource(
                                        identity,
                                        source,
                                        model,
                                        name,
                                        parentSource,
                                        false,
                                        index,
                                        new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
                        return core.deformerRefs(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (RotationDeformer) new EditorRotation(identity, source, model, ref))
                                .orElseThrow(() -> unavailable(
                                        "Created Rotation Deformer is absent after the Editor instance update."));
                    },
                    created -> new ModelObjectReference(
                            ModelObjectKind.ROTATION_DEFORMER, created.id().value()),
                    RotationDeformer::name);
        }

        @Override
        public void remove(final Deformer deformer) {
            Objects.requireNonNull(deformer, "deformer");
            final Object nodeSource = EditorNativeSources.nativeSourceOf(deformer, "Deformer");
            core.requireCurrentDeformerSource(identity, source, model, nodeSource);
            final ModelObjectKind kind = EditorModelObjectLifecycleSupport.deformerKind(deformer);
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    kind,
                    EditorModelObjectLifecycleSupport.objectRef(
                            deformer, kind, () -> deformer.id().value()),
                    () -> hierarchyEditAccess.remove(identity, source, model, nodeSource, "Deformer"));
        }

        @Override
        public void applyToChildren(final Deformer deformer) {
            Objects.requireNonNull(deformer, "deformer");
            final Object nodeSource = EditorNativeSources.nativeSourceOf(deformer, "Deformer");
            core.requireCurrentDeformerSource(identity, source, model, nodeSource);
            requireHierarchyEditAccess();
            hierarchyEditAccess.applyToChildren(
                    identity,
                    source,
                    model,
                    nodeSource,
                    () -> core.requireCurrentDeformerSource(identity, source, model, nodeSource));
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoCreateDeformersResult autoCreate(
                final java.util.Map<ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot> assignments) {
            if (assignments == null || assignments.isEmpty()) {
                throw new IllegalArgumentException("assignments must not be null or empty");
            }
            final java.util.Set<dev.turboism.sdk.cubism.model.AutoDeformerSlot> distinctSlots =
                    new java.util.LinkedHashSet<>();
            for (final dev.turboism.sdk.cubism.model.AutoDeformerSlot slot : assignments.values()) {
                if (slot != null && slot != dev.turboism.sdk.cubism.model.AutoDeformerSlot.NOTHING) {
                    distinctSlots.add(slot);
                }
            }
            final List<EditorModelObjectLifecycleSupport.CreateRequest> requests = distinctSlots.stream()
                    .map(slot -> new EditorModelObjectLifecycleSupport.CreateRequest(
                            EditorModelObjectLifecycleSupport.autoDeformerSlotKind(slot),
                            Optional.empty(),
                            Optional.of(slot.name())))
                    .toList();
            return EditorModelObjectLifecycleSupport.runCreateHeterogeneousBatch(
                    modelObjectLifecycleEvents,
                    requests,
                    () -> NativeDeformerLifecycleBridge.autoCreate(
                            resolver,
                            currentGuard,
                            authoringCoordinator,
                            authoringBinding,
                            identity,
                            source,
                            model,
                            assignments),
                    result -> result.createdDeformers().entrySet().stream()
                            .map(entry -> {
                                final ModelObjectKind refKind =
                                        EditorModelObjectLifecycleSupport.autoDeformerSlotKind(entry.getKey());
                                return new EditorModelObjectLifecycleSupport.CreatedObject(
                                        refKind,
                                        new ModelObjectReference(
                                                refKind, entry.getValue().value()),
                                        Optional.of(entry.getValue().value()));
                            })
                            .toList());
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.DeformerContainmentReport> validateContainment() {
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.WARP)
                    .map(ref -> validateWarpContainment(
                            identity, source, model, new EditorWarp(identity, source, model, ref)))
                    .toList();
        }
    }

    private dev.turboism.sdk.cubism.model.DeformerContainmentReport validateWarpContainment(
            final String identity, final Object modelSource, final Object model, final EditorWarp parentWarp) {
        return EditorHostThread.dispatch("Validate deformer containment", () -> {
            final dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot parentSnap = parentWarp.evaluationSnapshot();
            final DeformerId parentId = parentSnap.deformerId();
            int checkedChildren = 0;
            int checkedVertices = 0;
            int outOfBounds = 0;
            final java.util.List<dev.turboism.sdk.cubism.model.DeformerContainmentViolation> violations =
                    new java.util.ArrayList<>();
            final int maxViolations = dev.turboism.sdk.cubism.model.DeformerContainmentValidator.DEFAULT_MAX_VIOLATIONS;

            for (final ObjectRef drawableRef : core.artMeshes(identity, modelSource, model)) {
                final Optional<DeformerId> childParent =
                        core.parentDeformerId(identity, modelSource, model, drawableRef.source());
                if (childParent.isEmpty() || !childParent.get().equals(parentId)) {
                    continue;
                }
                final dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot eval =
                        new EditorArtMeshEvaluationReadAccess(resolver)
                                .read(
                                        new ArtMeshId(drawableRef.id()),
                                        drawableRef.source(),
                                        drawableRef.instance(),
                                        model);
                if (eval.calculatedForm().isEmpty()) {
                    continue;
                }
                final List<Point2> positions = eval.calculatedForm().get().positions();
                checkedChildren++;
                checkedVertices += positions.size();
                final dev.turboism.sdk.cubism.model.DeformerContainmentReport childReport =
                        dev.turboism.sdk.cubism.model.DeformerContainmentValidator.validateChildPoints(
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
                    points = new EditorWarp(identity, modelSource, model, childRef)
                            .evaluationSnapshot()
                            .canvasControlPoints();
                } else {
                    childKind = "rotation_deformer";
                    points = List.of(new EditorRotation(identity, modelSource, model, childRef)
                            .evaluationSnapshot()
                            .calculatedForm()
                            .origin());
                }
                checkedChildren++;
                checkedVertices += points.size();
                final dev.turboism.sdk.cubism.model.DeformerContainmentReport childReport =
                        dev.turboism.sdk.cubism.model.DeformerContainmentValidator.validateChildPoints(
                                parentSnap, childKind, childRef.id(), points, maxViolations);
                outOfBounds += childReport.outOfBoundsVertexCount();
                for (final var v : childReport.violations()) {
                    if (violations.size() < maxViolations) {
                        violations.add(v);
                    }
                }
            }

            return new dev.turboism.sdk.cubism.model.DeformerContainmentReport(
                    parentId, checkedChildren, checkedVertices, outOfBounds, List.copyOf(violations));
        });
    }

    private final class EditorWarpDeformers implements WarpDeformers {
        final String identity;
        final Object source;
        final Object model;

        EditorWarpDeformers(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<WarpDeformer> all() {
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.WARP)
                    .map(ref -> (WarpDeformer) new EditorWarp(identity, source, model, ref))
                    .toList();
        }

        @Override
        public WarpDeformer find(final DeformerId id) {
            Objects.requireNonNull(id, "id");
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.WARP && ref.id().equals(id.value()))
                    .findFirst()
                    .map(ref -> (WarpDeformer) new EditorWarp(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism Warp Deformer is absent: " + id.value()));
        }
    }

    private final class EditorRotationDeformers implements RotationDeformers {
        final String identity;
        final Object source;
        final Object model;

        EditorRotationDeformers(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<RotationDeformer> all() {
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.ROTATION)
                    .map(ref -> (RotationDeformer) new EditorRotation(identity, source, model, ref))
                    .toList();
        }

        @Override
        public RotationDeformer find(final DeformerId id) {
            Objects.requireNonNull(id, "id");
            return core.deformerRefs(identity, source, model).stream()
                    .filter(ref -> ref.kind() == Kind.ROTATION && ref.id().equals(id.value()))
                    .findFirst()
                    .map(ref -> (RotationDeformer) new EditorRotation(identity, source, model, ref))
                    .orElseThrow(() -> new NoSuchElementException("Cubism Rotation Deformer is absent: " + id.value()));
        }
    }

    private final class EditorGlues implements Glues {
        final String identity;
        final Object source;
        final Object model;

        EditorGlues(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<Glue> all() {
            return core.glueRefs(identity, source, model).stream()
                    .map(ref -> (Glue) new EditorGlue(identity, source, model, ref))
                    .toList();
        }

        @Override
        public Glue find(final GlueId id) {
            Objects.requireNonNull(id, "id");
            return core.glueRefs(identity, source, model).stream()
                    .filter(ref -> ref.id().equals(id.value()))
                    .findFirst()
                    .map(ref -> (Glue) new EditorGlue(identity, source, model, ref))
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
                final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(drawableA, "drawableA");
            Objects.requireNonNull(drawableB, "drawableB");
            final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> bindings =
                    List.copyOf(Objects.requireNonNull(vertexBindings, "vertexBindings"));
            if (drawableA.equals(drawableB)) {
                throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
            }
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    Optional.empty(),
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> EditorHostThread.dispatch("Cubism Glue creation", () -> {
                        requireHierarchyEditAccess();
                        final List<ObjectRef> meshes = core.artMeshes(identity, source, model);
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
                        return core.glueRefs(identity, source, model).stream()
                                .filter(ref -> ref.source() == created.source())
                                .findFirst()
                                .map(ref -> (Glue) new EditorGlue(identity, source, model, ref))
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
                    modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    EditorModelObjectLifecycleSupport.objectRef(
                            glue, ModelObjectKind.GLUE, () -> glue.id().value()),
                    () -> EditorHostThread.dispatch("Cubism Glue deletion", () -> {
                        final Object nodeSource = EditorNativeSources.nativeSourceOf(glue, "Glue");
                        final boolean present = core.glueRefs(identity, source, model).stream()
                                .anyMatch(ref -> ref.source() == nodeSource);
                        if (!present) {
                            throw unavailable("Cubism Glue reference is stale for the active Editor model generation.");
                        }
                        requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, nodeSource, "Glue");
                        return null;
                    }));
        }

        @Override
        public void remove(final GlueId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.GLUE,
                    new ModelObjectReference(ModelObjectKind.GLUE, id.value()),
                    () -> EditorHostThread.dispatch("Cubism Glue deletion", () -> {
                        final GlueRef target = core.glueRefs(identity, source, model).stream()
                                .filter(ref -> ref.id().equals(id.value()))
                                .findFirst()
                                .orElseThrow(() -> new NoSuchElementException("Cubism Glue is absent: " + id.value()));
                        requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, target.source(), "Glue");
                        return null;
                    }));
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
