package dev.turboism.adapter.cubism.editor.artpath;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ArtPathRef;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.integer;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.number;
import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.unavailable;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.model.ArtPathLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Exact-version read and lifecycle views for the Editor's Cubism 5.0+ ArtPath family.
 *
 * <p>Every {@link ArtPath} handle re-validates its backing {@code CArtPathSource} against the
 * active model generation on every access so stale handles fail closed.</p>
 */
public final class EditorArtPathReadViews {

    static final CallSiteScope<GeneratedEditorArtPathCallSites> CALL_SITES = new CallSiteScope<>(
            GeneratedEditorArtPathCallSites::bind,
            GeneratedEditorArtPathCallSites::isClosed,
            GeneratedEditorArtPathCallSites::close);

    private final VerifiedMemberResolver resolver;
    private final EditorCurrentGuard currentGuard;
    private final EditorObjectReadCore core;
    private final EditorObjectWriteAccess writes;
    private final EditorObjectBindingReadAccess bindingReads;
    private final EditorObjectInspectorAccess inspector;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorArtPathPointBindingAccess pointBindings;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents = new ModelObjectLifecycleEvents();
    private volatile ArtPathLifecycleEvents artPathLifecycleEvents = new ArtPathLifecycleEvents();

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events model-object lifecycle event publisher
     */
    public void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Binds the session lifecycle event publisher for direct ArtPath and brush-preset writes.
     *
     * @param events ArtPath lifecycle event publisher
     */
    public void bindArtPathLifecycleEvents(final ArtPathLifecycleEvents events) {
        this.artPathLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Creates a new editor art path read views instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param core core
     * @param writes writes
     * @param bindingReads binding reads
     * @param inspector inspector
     * @param hierarchyEditAccess hierarchy edit access
     * @param pointBindings point bindings
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     */
    public EditorArtPathReadViews(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorObjectReadCore core,
            final EditorObjectWriteAccess writes,
            final EditorObjectBindingReadAccess bindingReads,
            final EditorObjectInspectorAccess inspector,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorArtPathPointBindingAccess pointBindings,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        this.core = Objects.requireNonNull(core, "core");
        this.writes = Objects.requireNonNull(writes, "writes");
        this.bindingReads = Objects.requireNonNull(bindingReads, "bindingReads");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.hierarchyEditAccess = hierarchyEditAccess;
        this.pointBindings = Objects.requireNonNull(pointBindings, "pointBindings");
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
    }

    /**
     * Performs art paths on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return art paths result
     */
    public ArtPaths artPaths(final String identity, final Object source, final Object model) {
        core.requireArtPathReadAuthorized();
        return new EditorArtPaths(identity, source, model);
    }

    private final class EditorArtPath
            implements ArtPath, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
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
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.ART_PATH, ref.id());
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
        public String guid() {
            final ArtPathRef value = current();
            return core.sourceGuid(value.source());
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
            return number(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::drawableFormOpacity, form),
                    "ArtPath opacity");
        }

        @Override
        public int drawOrder() {
            final Object form = core.artPathForm(model, current().source());
            return integer(
                    EditorArtPathReadViews.CALL_SITES.call(
                            resolver, GeneratedEditorArtPathCallSites::drawableFormDrawOrder, form),
                    "ArtPath draw order");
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
        public List<ArtPathPoint> controlPoints() {
            return core.artPathControlPoints(model, current().source());
        }

        @Override
        public boolean closed() {
            return core.artPathClosed(model, current().source());
        }

        @Override
        public Optional<ArtPathLineAlignment> lineAlignment() {
            return core.artPathLineAlignment(current().source());
        }

        @Override
        public int divNum() {
            return core.artPathDivNum(current().source());
        }

        @Override
        public List<ArtMeshId> clippingMaskIds() {
            return core.artPathClippingMaskIds(
                    identity, modelSource, model, current().source());
        }

        @Override
        public boolean invertClippingMask() {
            return core.artPathInvertClippingMask(current().source());
        }

        @Override
        public BlendMode blendMode() {
            return core.artPathBlendMode(current().source());
        }

        @Override
        public ColorComposition colorComposition() {
            return core.artPathColorComposition(current().source());
        }

        @Override
        public Color multiplyColor() {
            return core.artPathMultiplyColor(model, current().source());
        }

        @Override
        public Color screenColor() {
            return core.artPathScreenColor(model, current().source());
        }

        @Override
        public String userData() {
            return core.artPathUserData(current().source());
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final ArtPathRef value = current();
            return bindingReads.parameterBindings(
                    identity,
                    modelSource,
                    model,
                    value.source(),
                    ParameterBindingTarget.artPath(new ArtPathId(value.id())));
        }

        @Override
        public List<ParameterBinding> getNormalParameterBindings() {
            current();
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> !bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public List<ParameterBinding> getCombinedParameterBindings() {
            current();
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public void setName(final String name) {
            final ArtPathRef value = current();
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    new ModelObjectReference(ModelObjectKind.ART_PATH, value.id()),
                    name,
                    () -> inspector.setArtPathName(identity, modelSource, model, value, name));
        }

        @Override
        public void setId(final ArtPathId id) {
            final ArtPathRef value = current();
            EditorModelObjectLifecycleSupport.runSetId(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    new ModelObjectReference(ModelObjectKind.ART_PATH, value.id()),
                    id != null ? id.value() : null,
                    () -> inspector.setArtPathId(identity, modelSource, model, value, id));
        }

        @Override
        public void setVisible(final boolean visible) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_VISIBLE,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathVisible(identity, modelSource, model, value, visible));
        }

        @Override
        public void setLocked(final boolean locked) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_LOCKED,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathLocked(identity, modelSource, model, value, locked));
        }

        @Override
        public void setOpacity(final float opacity) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_OPACITY,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathOpacity(identity, modelSource, model, value, opacity));
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_DRAW_ORDER,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathDrawOrder(identity, modelSource, model, value, drawOrder));
        }

        @Override
        public void setControlPoints(final List<ArtPathPoint> controlPoints) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_CONTROL_POINTS,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathControlPoints(identity, modelSource, model, value, controlPoints));
        }

        @Override
        public void setBrushGuid(final Optional<String> brushGuid) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_BRUSH_GUID,
                    Optional.of(new ArtPathId(value.id())),
                    brushGuid == null ? Optional.empty() : brushGuid,
                    () -> inspector.setArtPathBrushGuid(identity, modelSource, model, value, brushGuid));
        }

        @Override
        public void setCurveType(final String curveType) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_CURVE_TYPE,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathCurveType(identity, modelSource, model, value, curveType));
        }

        @Override
        public void setClosed(final boolean closed) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_CLOSED,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathClosed(identity, modelSource, model, value, closed));
        }

        @Override
        public void setLineAlignment(final ArtPathLineAlignment alignment) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_LINE_ALIGNMENT,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathLineAlignment(identity, modelSource, model, value, alignment));
        }

        @Override
        public void setDivNum(final int divNum) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_DIV_NUM,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathDivNum(identity, modelSource, model, value, divNum));
        }

        @Override
        public void setClippingMaskIds(final List<ArtMeshId> maskIds) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_CLIPPING_MASK_IDS,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathClippingMaskIds(identity, modelSource, model, value, maskIds));
        }

        @Override
        public void setInvertClippingMask(final boolean inverted) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_INVERT_CLIPPING_MASK,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathInvertClippingMask(identity, modelSource, model, value, inverted));
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathColorComposition(identity, modelSource, model, value, composition));
        }

        @Override
        public void setMultiplyColor(final Color color) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathMultiplyColor(identity, modelSource, model, value, color));
        }

        @Override
        public void setScreenColor(final Color color) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_SCREEN_COLOR,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathScreenColor(identity, modelSource, model, value, color));
        }

        @Override
        public void setUserData(final String userData) {
            final ArtPathRef value = current();
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_USER_DATA,
                    Optional.of(new ArtPathId(value.id())),
                    Optional.empty(),
                    () -> inspector.setArtPathUserData(identity, modelSource, model, value, userData));
        }

        @Override
        public void setParent(final Part parent, final int index) {
            final ArtPathRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(identity, modelSource, model, parentSource);
            requireHierarchyEditAccess();
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    new ModelObjectReference(ModelObjectKind.ART_PATH, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, false, index, "ArtPath");
                        current();
                    });
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            final ArtPathRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Deformer parent");
            core.requireCurrentDeformerSource(identity, modelSource, model, parentSource);
            requireHierarchyEditAccess();
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    new ModelObjectReference(ModelObjectKind.ART_PATH, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, true, index, "ArtPath");
                        current();
                    });
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorOrdinaryKeyformWriteSupport.readArtPath(resolver, authoringCoordinator != null);
        }

        @Override
        public ArtPathAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch(
                    "ArtPath stored authoring snapshot",
                    () -> new EditorArtPathAuthoringReadAccess(resolver)
                            .read(new ArtPathId(ref.id()), current().source()));
        }

        @Override
        public ArtPathKeyform ordinaryKeyform(final List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
            final ArtPathKeyform inner = EditorArtPathKeyformAccess.open(
                    resolver,
                    new ArtPathId(ref.id()),
                    () -> current().source(),
                    coordinates,
                    this::requireAuthoringTransaction,
                    keyformWriter());
            return new ArtPathKeyform() {
                @Override
                public List<ArtPathAuthoringSnapshot.Coordinate> coordinates() {
                    return inner.coordinates();
                }

                @Override
                public ArtPathAuthoringSnapshot.Form snapshot() {
                    return inner.snapshot();
                }

                @Override
                public boolean defaultKeyform() {
                    return inner.defaultKeyform();
                }

                @Override
                public void setControlPoints(final List<ArtPathPoint> controlPoints) {
                    ArtPathLifecycleEvents.runGuardedKeyform(
                            artPathLifecycleEvents,
                            ArtPathLifecycleEvent.Operation.SET_KEYFORM_CONTROL_POINTS,
                            () -> Optional.of(new ArtPathId(ref.id())),
                            () -> inner.setControlPoints(controlPoints));
                }

                @Override
                public void setDrawOrder(final int drawOrder) {
                    ArtPathLifecycleEvents.runGuardedKeyform(
                            artPathLifecycleEvents,
                            ArtPathLifecycleEvent.Operation.SET_KEYFORM_DRAW_ORDER,
                            () -> Optional.of(new ArtPathId(ref.id())),
                            () -> inner.setDrawOrder(drawOrder));
                }

                @Override
                public void setOpacity(final float opacity) {
                    ArtPathLifecycleEvents.runGuardedKeyform(
                            artPathLifecycleEvents,
                            ArtPathLifecycleEvent.Operation.SET_KEYFORM_OPACITY,
                            () -> Optional.of(new ArtPathId(ref.id())),
                            () -> inner.setOpacity(opacity));
                }

                @Override
                public void setMultiplyColor(final Color color) {
                    ArtPathLifecycleEvents.runGuardedKeyform(
                            artPathLifecycleEvents,
                            ArtPathLifecycleEvent.Operation.SET_KEYFORM_MULTIPLY_COLOR,
                            () -> Optional.of(new ArtPathId(ref.id())),
                            () -> inner.setMultiplyColor(color));
                }

                @Override
                public void setScreenColor(final Color color) {
                    ArtPathLifecycleEvents.runGuardedKeyform(
                            artPathLifecycleEvents,
                            ArtPathLifecycleEvent.Operation.SET_KEYFORM_SCREEN_COLOR,
                            () -> Optional.of(new ArtPathId(ref.id())),
                            () -> inner.setScreenColor(color));
                }
            };
        }

        @Override
        public void setOrdinaryKeyformValues(
                final ArtPathAuthoringSnapshot expected, final List<ArtPathKeyformValues> edits) {
            ArtPathLifecycleEvents.runGuardedKeyform(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_ORDINARY_KEYFORM_VALUES,
                    () -> Optional.of(new ArtPathId(ref.id())),
                    () -> EditorArtPathKeyformAccess.writeValues(
                            resolver,
                            new ArtPathId(ref.id()),
                            () -> current().source(),
                            expected,
                            edits,
                            this::requireAuthoringTransaction,
                            keyformWriter()));
        }

        @Override
        public List<ArtPathPointBinding> pointBindings() {
            return pointBindings.pointBindings(identity, modelSource, model, ref);
        }

        @Override
        public Optional<ArtPathPointBinding> pointBinding(final int pointIndex) {
            return pointBindings.pointBinding(identity, modelSource, model, ref, pointIndex);
        }

        @Override
        public void bindPointToArtMesh(
                final int pointIndex, final ArtMeshId targetArtMeshId, final TriangleSurfacePoint surfacePoint) {
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.BIND_POINT_TO_ART_MESH,
                    Optional.of(new ArtPathId(ref.id())),
                    Optional.empty(),
                    () -> pointBindings.bindPointToArtMesh(
                            identity, modelSource, model, ref, pointIndex, targetArtMeshId, surfacePoint));
        }

        @Override
        public void unbindPoint(final int pointIndex) {
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.UNBIND_POINT,
                    Optional.of(new ArtPathId(ref.id())),
                    Optional.empty(),
                    () -> pointBindings.unbindPoint(identity, modelSource, model, ref, pointIndex));
        }

        @Override
        public void unbindAllPoints() {
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.UNBIND_ALL_POINTS,
                    Optional.of(new ArtPathId(ref.id())),
                    Optional.empty(),
                    () -> pointBindings.unbindAllPoints(identity, modelSource, model, ref));
        }

        private void requireAuthoringTransaction() {
            if (authoringCoordinator == null
                    || !resolver.authorizesFeature(
                            "adapter.editor-model.readwrite",
                            "cubism.editor-history.read",
                            EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Stored ArtPath keyform writes require the authoring transaction coordinator.");
            }
        }

        private EditorKeyformWriter keyformWriter() {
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
                    writes.writeArtPathProperty(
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

    private final class EditorArtPaths implements ArtPaths, DeferredSemanticLifecycleScope.VetoGuarded {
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
        public ArtPath create(
                final String name, final Optional<ModelObjectReference> parent, final ArtPathGeometry geometry) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(geometry, "geometry");
            return EditorModelObjectLifecycleSupport.runCreate(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    parent,
                    EditorModelObjectLifecycleSupport.nonBlankName(name),
                    () -> EditorHostThread.dispatch("Cubism ArtPath creation", () -> {
                        requireHierarchyEditAccess();
                        final Object parentSource;
                        final boolean parentIsDeformer;
                        if (parent.isEmpty()) {
                            parentSource = null;
                            parentIsDeformer = false;
                        } else {
                            final ModelObjectReference parentRef = parent.orElseThrow();
                            if (parentRef.kind() == ModelObjectKind.PART) {
                                final List<?> parts = EditorObjectReadCore.list(
                                        EditorArtPathReadViews.CALL_SITES.call(
                                                resolver, GeneratedEditorArtPathCallSites::modelSourceParts, source),
                                        "Editor Part collection");
                                Object foundPart = null;
                                for (Object part : parts) {
                                    if (parentRef.id().equals(core.objectId(part))) {
                                        foundPart = part;
                                        break;
                                    }
                                }
                                if (foundPart == null) {
                                    throw new NoSuchElementException("Cubism Part is absent: " + parentRef.id());
                                }
                                parentSource = foundPart;
                                parentIsDeformer = false;
                            } else if (parentRef.kind() == ModelObjectKind.WARP_DEFORMER
                                    || parentRef.kind() == ModelObjectKind.ROTATION_DEFORMER) {
                                parentSource = core.deformerRefs(identity, source, model).stream()
                                        .filter(def -> def.id().equals(parentRef.id()))
                                        .map(EditorObjectReadCore.DeformerRef::source)
                                        .findFirst()
                                        .orElseThrow(() -> new NoSuchElementException(
                                                "Cubism Deformer is absent: " + parentRef.id()));
                                parentIsDeformer = true;
                            } else {
                                throw new IllegalArgumentException(parentRef.kind() + " cannot be used as a parent");
                            }
                        }
                        final EditorObjectHierarchyEditAccess.CreatedSource created =
                                hierarchyEditAccess.createArtPathSource(
                                        identity, source, model, name, parentSource, parentIsDeformer, -1, geometry);
                        return find(new ArtPathId(created.id()));
                    }),
                    created -> new ModelObjectReference(
                            ModelObjectKind.ART_PATH, created.id().value()),
                    ArtPath::name);
        }

        @Override
        public void remove(final ArtPath artPath) {
            Objects.requireNonNull(artPath, "artPath");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    EditorModelObjectLifecycleSupport.objectRef(
                            artPath,
                            ModelObjectKind.ART_PATH,
                            () -> artPath.id().value()),
                    () -> EditorHostThread.dispatch("Cubism ArtPath deletion", () -> {
                        final Object nodeSource = EditorNativeSources.nativeSourceOf(artPath, "ArtPath");
                        final boolean present = core.artPathRefs(identity, source, model).stream()
                                .anyMatch(ref -> ref.source() == nodeSource);
                        if (!present) {
                            throw unavailable(
                                    "Cubism ArtPath reference is stale for the active Editor model generation.");
                        }
                        requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, nodeSource, "ArtPath");
                        return null;
                    }));
        }

        @Override
        public void remove(final ArtPathId id) {
            Objects.requireNonNull(id, "id");
            EditorModelObjectLifecycleSupport.runDelete(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_PATH,
                    new ModelObjectReference(ModelObjectKind.ART_PATH, id.value()),
                    () -> EditorHostThread.dispatch("Cubism ArtPath deletion", () -> {
                        final ArtPathRef target = core.artPathRefs(identity, source, model).stream()
                                .filter(ref -> ref.id().equals(id.value()))
                                .findFirst()
                                .orElseThrow(
                                        () -> new NoSuchElementException("Cubism ArtPath is absent: " + id.value()));
                        requireHierarchyEditAccess();
                        hierarchyEditAccess.remove(identity, source, model, target.source(), "ArtPath");
                        return null;
                    }));
        }

        @Override
        public List<ArtPathBrushPreset> brushes() {
            return EditorHostThread.dispatch("Cubism ArtPath brush catalog read", () -> {
                currentGuard.requireCurrent(identity, model);
                return core.artPathBrushes(source);
            });
        }

        @Override
        public ArtPathBrushPreset createBrush(final ArtPathBrushSpec spec) {
            return ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.CREATE_BRUSH,
                    Optional.empty(),
                    Optional.empty(),
                    () -> inspector.createArtPathBrush(identity, source, model, spec),
                    Objects::nonNull,
                    created -> Optional.ofNullable(created.guid()));
        }

        @Override
        public ArtPathBrushPreset updateBrush(final String brushGuid, final ArtPathBrushSpec spec) {
            return ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.UPDATE_BRUSH,
                    Optional.empty(),
                    Optional.ofNullable(brushGuid),
                    () -> inspector.updateArtPathBrush(identity, source, model, brushGuid, spec),
                    Objects::nonNull,
                    created -> Optional.ofNullable(created.guid()));
        }

        @Override
        public void removeBrush(final String brushGuid) {
            ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.REMOVE_BRUSH,
                    Optional.empty(),
                    Optional.ofNullable(brushGuid),
                    () -> inspector.removeArtPathBrush(identity, source, model, brushGuid));
        }

        @Override
        public ArtPathDefaultBrushSetting defaultBrushSetting() {
            return EditorHostThread.dispatch("Cubism ArtPath default brush setting read", () -> {
                currentGuard.requireCurrent(identity, model);
                return core.artPathDefaultBrushSetting();
            });
        }

        @Override
        public ArtPathDefaultBrushSetting setDefaultBrushSetting(final ArtPathDefaultBrushSetting setting) {
            return ArtPathLifecycleEvents.runGuarded(
                    artPathLifecycleEvents,
                    ArtPathLifecycleEvent.Operation.SET_DEFAULT_BRUSH_SETTING,
                    Optional.empty(),
                    Optional.empty(),
                    () -> inspector.setArtPathDefaultBrushSetting(identity, source, model, setting),
                    Objects::nonNull,
                    ignored -> Optional.empty());
        }

        @Override
        public ArtPathLineInfoPickResult pickLineInfo(
                final ArtMeshId artMeshId,
                final Point2 startPoint,
                final Point2 endPoint,
                final ArtPathLineInfoPickParam param) {
            return EditorHostThread.dispatch(
                    "Cubism ArtPath line info pick",
                    () -> core.pickArtPathLineInfo(identity, source, model, artMeshId, startPoint, endPoint, param));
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
