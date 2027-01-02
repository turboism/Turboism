package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;

import dev.turboism.adapter.cubism.editor.artmesh.EditorArtMeshMorphAccess;
import dev.turboism.adapter.cubism.editor.artpath.EditorArtPathReadViews;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerAndGlueReadViews;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.DrawableEvaluationState;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.MorphTargets;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Exact-version Editor projection for ArtMesh, Deformer, and Glue authoring reads.
 *
 * <p>This class owns the ArtMesh projections and composes the write families; the Deformer and
 * Glue read views live in {@link EditorDeformerAndGlueReadViews} and are reached through
 * {@link #deformers}, {@link #warpDeformers}, {@link #rotationDeformers}, and {@link #glues}.</p>
 */
/** Drawable projection views for {@link EditorObjectReadAccess}. */
abstract class EditorObjectReadAccessSupport {
    static final String COLOR_COMPOSITION = "cubism.editor-model.art-mesh-source.color-composition";

    VerifiedMemberResolver resolver;
    GeneratedEditorObjectCallSites objectCallSites;
    boolean ownsObjectCallSites;
    GeneratedEditorCoreCallSites coreCallSites;
    boolean ownsCoreCallSites;

    final GeneratedEditorCoreCallSites coreHandles() {
        return coreCallSites;
    }

    EditorCurrentGuard currentGuard;
    EditorMorphTargetAccess morphTargetAccess;

    EditorObjectReadCore core;
    EditorObjectWriteAccess writes;
    EditorObjectClipMaskAccess clipMasks;
    EditorObjectBindingReadAccess bindingReads;
    EditorDeformerAndGlueReadViews views;
    EditorArtPathReadViews artPathViews;

    EditorObjectHierarchyEditAccess hierarchyEditAccess;
    dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess batchRenames;
    EditorAuthoringTransactionCoordinator authoringCoordinator;
    Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents = new ModelObjectLifecycleEvents();
    volatile MeshEditLifecycleEvents meshEditLifecycleEvents = new MeshEditLifecycleEvents();
    volatile dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents
            parameterStructureLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents();
    volatile Supplier<dev.turboism.core.event.RuntimeEventBroker> eventBrokerSupplier = () -> null;

    abstract class ObjectView {
        final String identity;
        final Object modelSource;
        final Object model;
        final ObjectRef ref;

        ObjectView(final String identity, final Object modelSource, final Object model, final ObjectRef ref) {
            this.identity = identity;
            this.modelSource = modelSource;
            this.model = model;
            this.ref = ref;
        }

        ObjectRef current() {
            return core.currentArtMesh(identity, modelSource, model, ref);
        }
    }

    final class EditorDrawable extends ObjectView
            implements Drawable, EditorNativeObjectRef, EditorModelObjectLifecycleSupport.EditorLifecycleHandle {
        EditorDrawable(final String identity, final Object modelSource, final Object model, final ObjectRef ref) {
            super(identity, modelSource, model, ref);
        }

        @Override
        public ModelObjectReference rawLifecycleReference() {
            return new ModelObjectReference(ModelObjectKind.ART_MESH, ref.id());
        }

        private dev.turboism.adapter.cubism.core.CoreDrawableDefinition evaluated() {
            final ObjectRef value = current();
            return core.evaluated(identity, value.id());
        }

        @Override
        public Object nativeSource() {
            return ref.source();
        }

        @Override
        public ArtMeshId id() {
            current();
            return new ArtMeshId(ref.id());
        }

        @Override
        public int index() {
            return core.artMeshIndex(identity, modelSource, model, current().source());
        }

        @Override
        public boolean doubleSided() {
            return !culling();
        }

        @Override
        public boolean isHitTest() {
            final Object meshSource = current().source();
            if (!resolver.authorizesFeature(
                    EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorObjectReadSelectorContract.CAPABILITY_ID,
                    EditorObjectReadSelectorContract.HIT_TEST_READ_ALIASES)) {
                throw unavailable("ArtMesh hit-test state is unavailable without exact verified host evidence.");
            }
            final Object extension =
                    coreHandles().artMeshSourceTextureInputExtension().invoke(meshSource);
            if (extension == null || !coreHandles().textureInputExtensionClass().isInstance(extension)) {
                return false;
            }
            final Object currentInput =
                    coreHandles().textureInputExtensionCurrentInput().invoke(extension);
            if (currentInput == null
                    || !coreHandles().textureInputModelImageClass().isInstance(currentInput)) {
                return false;
            }
            final Object inputGuid =
                    coreHandles().textureInputModelImageModelImageGuid().invoke(currentInput);
            if (inputGuid == null) {
                return false;
            }
            final Object emptyGuid = coreHandles().modelImageGuidEmpty().invokeStatic();
            if (emptyGuid == null) {
                return false;
            }
            return core.guidValue(emptyGuid).equals(core.guidValue(inputGuid));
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
        public List<ArtMeshId> maskIds() {
            core.requireClipMaskReadAuthorized();
            return core.maskIds(identity, modelSource, model, current().source());
        }

        @Override
        public String guid() {
            current();
            return core.guidValue(
                    coreHandles().artMeshSourceGuid().invoke(current().source()));
        }

        @Override
        public String name() {
            return core.objectName(current().source(), ref.id());
        }

        @Override
        public boolean visible() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible",
                    current().source(),
                    "ArtMesh visibility");
        }

        @Override
        public void setVisible(final boolean visible) {
            final ObjectRef value = current();
            writes.setSourceFlag(
                    Kind.ART_MESH,
                    modelSource,
                    value.source(),
                    "cubism.editor-model.parameter-controllable-source.visible",
                    "cubism.editor-model.parameter-controllable-source.set-visible",
                    visible,
                    "Set ArtMesh visibility");
        }

        @Override
        public boolean locked() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked",
                    current().source(),
                    "ArtMesh lock state");
        }

        @Override
        public void setLocked(final boolean locked) {
            final ObjectRef value = current();
            writes.setSourceFlag(
                    Kind.ART_MESH,
                    modelSource,
                    value.source(),
                    "cubism.editor-model.parameter-controllable-source.locked",
                    "cubism.editor-model.parameter-controllable-source.set-locked",
                    locked,
                    "Set ArtMesh lock state");
        }

        @Override
        public boolean visibleInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                    current().source(),
                    "ArtMesh effective visibility");
        }

        @Override
        public boolean lockedInHierarchy() {
            return core.sourceFlag(
                    "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                    current().source(),
                    "ArtMesh effective lock state");
        }

        @Override
        public float getOpacity() {
            return number(
                    coreHandles()
                            .drawableFormOpacity()
                            .invoke(core.artMeshForm(current().instance())),
                    "ArtMesh opacity");
        }

        @Override
        public void setOpacity(final float opacity) {
            final ObjectRef value = current();
            writes.setOpacity(
                    Kind.ART_MESH,
                    modelSource,
                    value.source(),
                    core.artMeshForm(value.instance()),
                    "cubism.editor-model.drawable-form.opacity",
                    "cubism.editor-model.drawable-form.set-opacity",
                    opacity,
                    "Set ArtMesh opacity");
        }

        @Override
        public void setId(final String id) {
            final ObjectRef value = current();
            EditorModelObjectLifecycleSupport.runSetId(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, value.id()),
                    id,
                    () -> writes.setId(modelSource, value.source(), id));
        }

        @Override
        public void setTargetDeformer(final Optional<DeformerId> targetDeformer) {
            final Optional<DeformerId> checked = Objects.requireNonNull(targetDeformer, "targetDeformer");
            final ObjectRef value = current();
            final Optional<ModelObjectReference> parentRef =
                    resolveTargetDeformerRef(identity, modelSource, model, checked);
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, value.id()),
                    parentRef,
                    () -> writes.setTargetDeformer(identity, modelSource, model, value, checked));
        }

        private Optional<ModelObjectReference> resolveTargetDeformerRef(
                final String currentIdentity,
                final Object currentModelSource,
                final Object currentModel,
                final Optional<DeformerId> targetDeformer) {
            if (targetDeformer.isEmpty()) {
                return Optional.empty();
            }
            final DeformerId targetId = targetDeformer.get();
            final Object source = resolver.hasAlias("cubism.editor-model.model-source.all-deformers")
                    ? core.deformerSourceById(currentIdentity, currentModelSource, currentModel, targetId)
                    : null;
            final ModelObjectKind parentKind = source != null
                            && objectCallSites.hasWarpSourceClass()
                            && !objectCallSites.warpSourceClass().isInstance(source)
                    ? ModelObjectKind.ROTATION_DEFORMER
                    : ModelObjectKind.WARP_DEFORMER;
            return Optional.of(new ModelObjectReference(parentKind, targetId.value()));
        }

        @Override
        public void setClippingMaskIds(final List<ArtMeshId> maskIds) {
            final ObjectRef value = current();
            writes.setClippingMaskIds(identity, modelSource, model, value, maskIds);
        }

        @Override
        public void setInvertedMask(final boolean inverted) {
            final ObjectRef value = current();
            writes.setInvertedMask(modelSource, value.source(), inverted);
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            final ObjectRef value = current();
            writes.setDrawOrder(modelSource, value.source(), core.artMeshForm(value.instance()), drawOrder);
        }

        @Override
        public void setMultiplyColor(final Color color) {
            final ObjectRef value = current();
            writes.setColor(
                    modelSource,
                    value.source(),
                    core.artMeshForm(value.instance()),
                    "cubism.editor-model.drawable-form.multiply-color",
                    color,
                    "Set ArtMesh multiply color");
        }

        @Override
        public void setScreenColor(final Color color) {
            final ObjectRef value = current();
            writes.setColor(
                    modelSource,
                    value.source(),
                    core.artMeshForm(value.instance()),
                    "cubism.editor-model.drawable-form.screen-color",
                    color,
                    "Set ArtMesh screen color");
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            final ObjectRef value = current();
            writes.setColorComposition(modelSource, value.source(), composition);
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            final ObjectRef value = current();
            writes.setAlphaComposition(modelSource, value.source(), composition);
        }

        @Override
        public void setCulling(final boolean culling) {
            final ObjectRef value = current();
            writes.setCulling(modelSource, value.source(), value.instance(), culling);
        }

        @Override
        public void setUserData(final String userData) {
            final ObjectRef value = current();
            writes.setUserData(modelSource, value.source(), userData);
        }

        @Override
        public int drawOrder() {
            return integer(
                    coreHandles()
                            .drawableFormDrawOrder()
                            .invoke(core.artMeshForm(current().instance())),
                    "ArtMesh draw order");
        }

        @Override
        public ArtMeshGeometry geometry() {
            final ObjectRef value = current();
            return core.geometry(value.source(), value.instance());
        }

        @Override
        public void replaceGeometry(final ArtMeshGeometry geometry) {
            final ObjectRef value = current();
            writes.replaceArtMeshGeometry(modelSource, value, geometry);
        }

        @Override
        public boolean autoGenerateMesh(final String preset) {
            return EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        return writes.autoGenerateArtMesh(modelSource, value, preset);
                    },
                    Boolean::booleanValue);
        }

        @Override
        public boolean autoGenerateMesh(final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
            return EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        return writes.autoGenerateArtMesh(modelSource, value, options);
                    },
                    Boolean::booleanValue);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings smoothing() {
            final ObjectRef value = current();
            return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readSmoothing(resolver, value.source());
        }

        @Override
        public void setSmoothing(final dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings settings) {
            final ObjectRef value = current();
            writes.setArtMeshSmoothing(modelSource, value, settings);
        }

        @Override
        public boolean meshLocked() {
            final ObjectRef value = current();
            return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readMeshLocked(resolver, value.source());
        }

        @Override
        public void setMeshLocked(final boolean locked) {
            final ObjectRef value = current();
            writes.setArtMeshMeshLocked(modelSource, value, locked);
        }

        @Override
        public dev.turboism.sdk.cubism.model.NativeAutoMeshOptions storedAutoMeshOptions() {
            final ObjectRef value = current();
            return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readStoredAutoMeshOptions(
                    resolver, value.source());
        }

        @Override
        public void setStoredAutoMeshOptions(final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
            final ObjectRef value = current();
            writes.setArtMeshStoredAutoMeshOptions(modelSource, value, options);
        }

        @Override
        public dev.turboism.sdk.cubism.mesh.MeshSnapshot meshSnapshot() {
            final ObjectRef value = current();
            return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.collectMeshSnapshot(
                    resolver, value.source());
        }

        @Override
        public void resizeWithScale(
                final float scaleX, final float scaleY, final dev.turboism.sdk.cubism.model.Point2 anchor) {
            EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        writes.resizeArtMeshWithScale(modelSource, value, scaleX, scaleY, anchor);
                        return Boolean.TRUE;
                    },
                    Boolean::booleanValue);
        }

        @Override
        public boolean fitMeshContour() {
            return EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.FIT_CONTOUR,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        return writes.fitArtMeshContour(modelSource, value);
                    },
                    Boolean::booleanValue);
        }

        @Override
        public boolean autoConnectMesh() {
            return EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.AUTO_CONNECT,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        return writes.autoConnectArtMesh(modelSource, value);
                    },
                    Boolean::booleanValue);
        }

        @Override
        public boolean resetMesh() {
            return EditorModelObjectLifecycleSupport.runMeshEdit(
                    meshEditLifecycleEvents,
                    MeshEditLifecycleEvent.Operation.RESET_MESH,
                    1,
                    () -> {
                        final ObjectRef value = current();
                        return writes.resetArtMesh(modelSource, value);
                    },
                    Boolean::booleanValue);
        }

        @Override
        public Optional<TexturePixels> texturePixels() {
            return core.texturePixels(current().source());
        }

        @Override
        public Optional<TexturePixels> textureThumbnail() {
            return core.textureThumbnail(current().source());
        }

        @Override
        public boolean invertedMask() {
            core.requireClipMaskReadAuthorized();
            return core.sourceFlag(
                    "cubism.editor-model.art-mesh-source.inverted-mask",
                    current().source(),
                    "ArtMesh inverted-mask state");
        }

        @Override
        public boolean culling() {
            return core.sourceFlag(
                    "cubism.editor-model.art-mesh-source.culling", current().source(), "ArtMesh culling state");
        }

        @Override
        public String userData() {
            final Object value =
                    coreHandles().artMeshSourceUserData().invoke(current().source());
            return value == null ? "" : string(value, "ArtMesh user data");
        }

        @Override
        public FloatSequence vertexPositions() {
            return floatSequence(flatten(geometry().positions()));
        }

        @Override
        public FloatSequence vertexUvs() {
            return floatSequence(flatten(geometry().uvs()));
        }

        @Override
        public IntSequence indices() {
            return intSequence(geometry().triangleIndices());
        }

        @Override
        public byte constantFlag() {
            return evaluated().constantFlag();
        }

        @Override
        public byte dynamicFlag() {
            return evaluated().dynamicFlag();
        }

        @Override
        public DrawableEvaluationState evaluationState() {
            final int flags = Byte.toUnsignedInt(evaluated().dynamicFlag());
            return new DrawableEvaluationState(
                    (flags & 0x01) != 0,
                    (flags & 0x02) != 0,
                    (flags & 0x04) != 0,
                    (flags & 0x08) != 0,
                    (flags & 0x10) != 0,
                    (flags & 0x20) != 0,
                    (flags & 0x40) != 0);
        }

        @Override
        public BlendMode blendMode() {
            // PSD imports can expose Inspector settings before Cubism publishes a Core model.
            if (!core.compositionReads().hasArtMeshColorComposition())
                return evaluated().blendMode();
            return EditorCompositionCodec.toBlendMode(colorComposition());
        }

        @Override
        public ColorComposition colorComposition() {
            if (!core.compositionReads().hasArtMeshColorComposition()) {
                return EditorCompositionCodec.colorCompositionFromBlendMode(
                        evaluated().blendMode());
            }
            return core.compositionReads().artMeshColorComposition(current().source());
        }

        @Override
        public AlphaComposition alphaComposition() {
            if (!core.compositionReads().hasArtMeshAlphaComposition()) {
                throw new UnsupportedOperationException(
                        "ArtMesh alpha composition is unavailable on this Cubism host (its verified record carries no"
                                + " AlphaComposition member family).");
            }
            return core.compositionReads().artMeshAlphaComposition(current().source());
        }

        @Override
        public int textureIndex() {
            return evaluated().textureIndex();
        }

        @Override
        public int renderOrder() {
            return evaluated().renderOrder();
        }

        @Override
        public IntSequence masks() {
            final List<ArtMeshId> ids = maskIds();
            return intSequence(core.artMeshIndices(identity, modelSource, model, ids));
        }

        @Override
        public Color multiplyColor() {
            return evaluated().multiplyColor();
        }

        @Override
        public Color screenColor() {
            return evaluated().screenColor();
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
        public MorphTargets morphTargets() {
            final ObjectRef value = current();
            return morphTargetAccess.morphTargets(identity, modelSource, model, value.source());
        }

        @Override
        public void setName(final String name) {
            final ObjectRef value = current();
            requireHierarchyEditAccess();
            EditorModelObjectLifecycleSupport.runRename(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, value.id()),
                    name,
                    () -> hierarchyEditAccess.setName(identity, modelSource, model, value.source(), name, "Drawable"));
        }

        @Override
        public void setParent(final Part parent, final int index) {
            final ObjectRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Part parent");
            core.requireCurrentPartSource(identity, modelSource, model, parentSource);
            requireHierarchyEditAccess();
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, false, index, "Drawable");
                        current();
                    });
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            final ObjectRef value = current();
            final Object parentSource = EditorNativeSources.nativeSourceOf(parent, "Deformer parent");
            core.requireCurrentDeformerSource(identity, modelSource, model, parentSource);
            requireHierarchyEditAccess();
            EditorModelObjectLifecycleSupport.runReparent(
                    modelObjectLifecycleEvents,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, value.id()),
                    EditorModelObjectLifecycleSupport.parentRef(parent),
                    () -> {
                        hierarchyEditAccess.setParent(
                                identity, modelSource, model, value.source(), parentSource, true, index, "Drawable");
                        current();
                    });
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            final ObjectRef value = current();
            return bindingReads.parameterBindings(
                    identity,
                    modelSource,
                    model,
                    value.source(),
                    ParameterBindingTarget.artMesh(new ArtMeshId(value.id())));
        }

        @Override
        public List<ParameterBinding> getNormalParameterBindings() {
            final ObjectRef value = current();
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> !bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public List<ParameterBinding> getCombinedParameterBindings() {
            final ObjectRef value = current();
            return getParameterBindings().stream()
                    .filter(binding -> binding.family() == ParameterBindingFamily.KEYFORM_GRID)
                    .filter(binding -> bindingReads.parameterCombined(model, binding.parameterId()))
                    .toList();
        }

        @Override
        public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return EditorHostThread.dispatch("Ordinary keyform write prerequisite observation", () -> {
                current();
                return EditorOrdinaryKeyformWriteSupport.read(resolver, Kind.ART_MESH, authoringCoordinator != null);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot authoringSnapshot() {
            return EditorHostThread.dispatch("ArtMesh stored authoring snapshot", () -> {
                final ObjectRef value = current();
                return new EditorArtMeshAuthoringReadAccess(resolver).read(new ArtMeshId(value.id()), value.source());
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot evaluationSnapshot() {
            return EditorHostThread.dispatch("ArtMesh calculated-form observation", () -> {
                final ObjectRef value = current();
                return new EditorArtMeshEvaluationReadAccess(resolver)
                        .read(new ArtMeshId(value.id()), value.source(), value.instance(), model);
            });
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshKeyform ordinaryKeyform(
                final List<dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
            return EditorArtMeshKeyformAccess.open(
                    resolver,
                    new ArtMeshId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    coordinates,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored keyform edits require the authoring transaction coordinator.");
                        }
                    },
                    keyformWriter());
        }

        @Override
        public void setOrdinaryKeyformPositions(
                final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions> edits) {
            EditorArtMeshKeyformAccess.writeBatch(
                    resolver,
                    new ArtMeshId(ref.id()),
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
                                    "Stored keyform batches require the authoring transaction coordinator.");
                        }
                    },
                    keyformWriter());
        }

        @Override
        public void setOrdinaryKeyformDrawOrders(
                final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits) {
            EditorArtMeshKeyformAccess.writeOrders(
                    resolver,
                    new ArtMeshId(ref.id()),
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
                                    "Stored keyform batches require the authoring transaction coordinator.");
                        }
                    },
                    keyformWriter());
        }

        @Override
        public void setOrdinaryKeyformValues(
                final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits) {
            EditorArtMeshKeyformAccess.writeValues(
                    resolver,
                    new ArtMeshId(ref.id()),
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
                                    "Stored keyform batches require the authoring transaction coordinator.");
                        }
                    },
                    keyformWriter());
        }

        @Override
        public void setOrdinaryKeyforms(
                final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions> positions,
                final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders) {
            EditorArtMeshKeyformAccess.writeCombined(
                    resolver,
                    new ArtMeshId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    expected,
                    positions,
                    drawOrders,
                    () -> {
                        if (authoringCoordinator == null
                                || !resolver.authorizesFeature(
                                        "adapter.editor-model.readwrite",
                                        "cubism.editor-history.read",
                                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                            throw new UnsupportedOperationException(
                                    "Stored keyform batches require the authoring transaction coordinator.");
                        }
                    },
                    keyformWriter());
        }

        private EditorKeyformWriter keyformWriter() {
            return new EditorKeyformWriter() {
                @Override
                public void write(
                        final Object form,
                        final String property,
                        final String label,
                        final Runnable mutation,
                        final BooleanSupplier applied,
                        final Runnable compensation,
                        final BooleanSupplier restored) {
                    writes.writeArtMeshProperty(
                            EditorObjectWriteAccess.UndoKind.KEYFORM_EDIT,
                            modelSource,
                            current().source(),
                            form,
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
                            && authoringCoordinator.ownsArtMeshParentRecovery(
                                    Objects.requireNonNull(authoringBinding.get()), identity + ":artmesh:" + ref.id());
                }
            };
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform morphKeyform(
                final String parameterGuid, final float keyValue) {
            return morphKeyform(parameterGuid, keyValue, false);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform createMorphKeyform(
                final String parameterGuid, final float keyValue) {
            return morphKeyform(parameterGuid, keyValue, true);
        }

        private dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform morphKeyform(
                final String parameterGuid, final float keyValue, final boolean create) {
            final Runnable requireTransaction = () -> {
                if (authoringCoordinator == null
                        || !resolver.authorizesFeature(
                                "adapter.editor-model.readwrite",
                                "cubism.editor-history.read",
                                EditorHistoryReadSelectorContract.REQUIRED_ALIASES)) {
                    throw new UnsupportedOperationException(
                            "Morph edits require the authoring transaction coordinator.");
                }
            };
            return EditorArtMeshMorphAccess.open(
                    resolver,
                    new ArtMeshId(ref.id()),
                    () -> current().source(),
                    modelSource,
                    model,
                    parameterGuid,
                    keyValue,
                    create,
                    requireTransaction,
                    contribution -> {
                        requireTransaction.run();
                        authoringCoordinator.mutate(
                                Objects.requireNonNull(authoringBinding.get(), "authoring binding"), contribution);
                    },
                    () -> {
                        current();
                        coreHandles().modelSourceUpdateInstances().invoke(modelSource);
                        writes.refresh(coreHandles().appControllerInstance().invokeStatic(), Kind.ART_MESH, true);
                    });
        }
    }

    abstract void requireHierarchyEditAccess();
}
