package dev.turboism.adapter.cubism.mesh;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mesh.MeshEditor;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.mesh.VertexSelection;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshKeyform;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformValues;
import dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.DrawableEvaluationState;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.MorphTargets;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.appearance.model.DrawableAppearance;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Selection-only editor whose operations are guarded by one exact activation lease. */
final class SessionBoundMeshEditor implements MeshEditor {
    private static final String OP_MESH = "mesh.mesh";
    private static final String OP_SELECTION = "mesh.selection";
    private static final String OP_SELECT = "mesh.select";

    private final MeshToolCoordinator.ActivationLease lease;
    private final PermissionChecker permissions;
    private final SessionBoundDrawable drawable;

    SessionBoundMeshEditor(final MeshToolCoordinator.ActivationLease lease, final PermissionChecker permissions) {
        this.lease = Objects.requireNonNull(lease, "lease");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.drawable = new SessionBoundDrawable(this);
    }

    @Override
    public Drawable mesh() {
        requireDrawable(OP_MESH);
        return drawable;
    }

    @Override
    public VertexSelection selection() {
        requireRead(OP_SELECTION);
        return Objects.requireNonNull(currentSession().selection(), "session.selection()");
    }

    @Override
    public void select(final VertexSelection selection) {
        select(selection, SelectionMode.REPLACE);
    }

    @Override
    public void select(final VertexSelection selection, final SelectionMode mode) {
        lease.requireCurrent();
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_SELECT);
        currentSession().select(Objects.requireNonNull(selection, "selection"), Objects.requireNonNull(mode, "mode"));
    }

    Drawable requireDrawable(final String operation) {
        requireRead(operation);
        final Drawable target = currentSession().drawable();
        if (target == null) {
            throw new IllegalStateException("active mesh drawable is unavailable");
        }
        return target;
    }

    private MeshToolCoordinator.Session currentSession() {
        return lease.session();
    }

    private void requireRead(final String operation) {
        lease.requireCurrent();
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, operation);
    }

    /**
     * Static {@link Drawable} delegate bound to one {@link SessionBoundMeshEditor} activation lease.
     *
     * <p>Replaces the former {@code java.lang.reflect.Proxy} wrapper in {@link SessionBoundMeshEditor#mesh()}:
     * every method validates the activation lease, checks {@code TURBOISM_CUBISM_MODEL_READ} against a
     * predefined static operation constant, re-fetches the active session drawable, and forwards
     * directly with zero reflection or per-call allocation.</p>
     */
    static final class SessionBoundDrawable implements Drawable {
        private static final String OP_ORDINARY_KEYFORM_WRITE_SUPPORT = "mesh.drawable.ordinaryKeyformWriteSupport";
        private static final String OP_ID = "mesh.drawable.id";
        private static final String OP_UI = "mesh.drawable.ui";
        private static final String OP_INDEX = "mesh.drawable.index";
        private static final String OP_DOUBLE_SIDED = "mesh.drawable.doubleSided";
        private static final String OP_IS_HIT_TEST = "mesh.drawable.isHitTest";
        private static final String OP_EVALUATION_STATE = "mesh.drawable.evaluationState";
        private static final String OP_PARENT_PART_ID = "mesh.drawable.parentPartId";
        private static final String OP_PARENT_DEFORMER_ID = "mesh.drawable.parentDeformerId";
        private static final String OP_PARAMETER_IDS = "mesh.drawable.parameterIds";
        private static final String OP_MASK_IDS = "mesh.drawable.maskIds";
        private static final String OP_GUID = "mesh.drawable.guid";
        private static final String OP_SET_NAME = "mesh.drawable.setName";
        private static final String OP_SET_PARENT = "mesh.drawable.setParent";
        private static final String OP_NAME = "mesh.drawable.name";
        private static final String OP_VISIBLE = "mesh.drawable.visible";
        private static final String OP_SET_VISIBLE = "mesh.drawable.setVisible";
        private static final String OP_LOCKED = "mesh.drawable.locked";
        private static final String OP_SET_LOCKED = "mesh.drawable.setLocked";
        private static final String OP_MESH_LOCKED = "mesh.drawable.meshLocked";
        private static final String OP_SET_MESH_LOCKED = "mesh.drawable.setMeshLocked";
        private static final String OP_SMOOTHING = "mesh.drawable.smoothing";
        private static final String OP_SET_SMOOTHING = "mesh.drawable.setSmoothing";
        private static final String OP_VISIBLE_IN_HIERARCHY = "mesh.drawable.visibleInHierarchy";
        private static final String OP_LOCKED_IN_HIERARCHY = "mesh.drawable.lockedInHierarchy";
        private static final String OP_CONSTANT_FLAG = "mesh.drawable.constantFlag";
        private static final String OP_DYNAMIC_FLAG = "mesh.drawable.dynamicFlag";
        private static final String OP_BLEND_MODE = "mesh.drawable.blendMode";
        private static final String OP_COLOR_COMPOSITION = "mesh.drawable.colorComposition";
        private static final String OP_ALPHA_COMPOSITION = "mesh.drawable.alphaComposition";
        private static final String OP_TEXTURE_INDEX = "mesh.drawable.textureIndex";
        private static final String OP_TEXTURE_PIXELS = "mesh.drawable.texturePixels";
        private static final String OP_TEXTURE_THUMBNAIL = "mesh.drawable.textureThumbnail";
        private static final String OP_DRAW_ORDER = "mesh.drawable.drawOrder";
        private static final String OP_RENDER_ORDER = "mesh.drawable.renderOrder";
        private static final String OP_GET_OPACITY = "mesh.drawable.getOpacity";
        private static final String OP_SET_OPACITY = "mesh.drawable.setOpacity";
        private static final String OP_SET_ID = "mesh.drawable.setId";
        private static final String OP_SET_TARGET_DEFORMER = "mesh.drawable.setTargetDeformer";
        private static final String OP_SET_CLIPPING_MASK_IDS = "mesh.drawable.setClippingMaskIds";
        private static final String OP_SET_INVERTED_MASK = "mesh.drawable.setInvertedMask";
        private static final String OP_SET_DRAW_ORDER = "mesh.drawable.setDrawOrder";
        private static final String OP_SET_MULTIPLY_COLOR = "mesh.drawable.setMultiplyColor";
        private static final String OP_SET_SCREEN_COLOR = "mesh.drawable.setScreenColor";
        private static final String OP_SET_COLOR_COMPOSITION = "mesh.drawable.setColorComposition";
        private static final String OP_SET_ALPHA_COMPOSITION = "mesh.drawable.setAlphaComposition";
        private static final String OP_SET_CULLING = "mesh.drawable.setCulling";
        private static final String OP_SET_USER_DATA = "mesh.drawable.setUserData";
        private static final String OP_AUTHORING_SNAPSHOT = "mesh.drawable.authoringSnapshot";
        private static final String OP_EVALUATION_SNAPSHOT = "mesh.drawable.evaluationSnapshot";
        private static final String OP_ORDINARY_KEYFORM = "mesh.drawable.ordinaryKeyform";
        private static final String OP_SET_ORDINARY_KEYFORM_POSITIONS = "mesh.drawable.setOrdinaryKeyformPositions";
        private static final String OP_SET_ORDINARY_KEYFORM_DRAW_ORDERS = "mesh.drawable.setOrdinaryKeyformDrawOrders";
        private static final String OP_SET_ORDINARY_KEYFORMS = "mesh.drawable.setOrdinaryKeyforms";
        private static final String OP_SET_ORDINARY_KEYFORM_VALUES = "mesh.drawable.setOrdinaryKeyformValues";
        private static final String OP_MORPH_KEYFORM = "mesh.drawable.morphKeyform";
        private static final String OP_CREATE_MORPH_KEYFORM = "mesh.drawable.createMorphKeyform";
        private static final String OP_GEOMETRY = "mesh.drawable.geometry";
        private static final String OP_REPLACE_GEOMETRY = "mesh.drawable.replaceGeometry";
        private static final String OP_AUTO_GENERATE_MESH = "mesh.drawable.autoGenerateMesh";
        private static final String OP_STORED_AUTO_MESH_OPTIONS = "mesh.drawable.storedAutoMeshOptions";
        private static final String OP_SET_STORED_AUTO_MESH_OPTIONS = "mesh.drawable.setStoredAutoMeshOptions";
        private static final String OP_MESH_SNAPSHOT = "mesh.drawable.meshSnapshot";
        private static final String OP_RESIZE_WITH_SCALE = "mesh.drawable.resizeWithScale";
        private static final String OP_FIT_MESH_CONTOUR = "mesh.drawable.fitMeshContour";
        private static final String OP_AUTO_CONNECT_MESH = "mesh.drawable.autoConnectMesh";
        private static final String OP_RESET_MESH = "mesh.drawable.resetMesh";
        private static final String OP_MASKS = "mesh.drawable.masks";
        private static final String OP_INVERTED_MASK = "mesh.drawable.invertedMask";
        private static final String OP_CULLING = "mesh.drawable.culling";
        private static final String OP_USER_DATA = "mesh.drawable.userData";
        private static final String OP_VERTEX_POSITIONS = "mesh.drawable.vertexPositions";
        private static final String OP_VERTEX_UVS = "mesh.drawable.vertexUvs";
        private static final String OP_INDICES = "mesh.drawable.indices";
        private static final String OP_MULTIPLY_COLOR = "mesh.drawable.multiplyColor";
        private static final String OP_SCREEN_COLOR = "mesh.drawable.screenColor";
        private static final String OP_PARENT_PART_INDEX = "mesh.drawable.parentPartIndex";
        private static final String OP_PARENT_DEFORMER_INDEX = "mesh.drawable.parentDeformerIndex";
        private static final String OP_PARAMETERS = "mesh.drawable.parameters";
        private static final String OP_GET_PARAMETER_BINDINGS = "mesh.drawable.getParameterBindings";
        private static final String OP_GET_MORPH_PARAMETER_BINDINGS = "mesh.drawable.getMorphParameterBindings";
        private static final String OP_GET_NORMAL_PARAMETER_BINDINGS = "mesh.drawable.getNormalParameterBindings";
        private static final String OP_GET_COMBINED_PARAMETER_BINDINGS = "mesh.drawable.getCombinedParameterBindings";
        private static final String OP_MORPH_TARGETS = "mesh.drawable.morphTargets";

        private final SessionBoundMeshEditor editor;

        SessionBoundDrawable(final SessionBoundMeshEditor editor) {
            this.editor = Objects.requireNonNull(editor, "editor");
        }

        @Override
        public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
            return editor.requireDrawable(OP_ORDINARY_KEYFORM_WRITE_SUPPORT).ordinaryKeyformWriteSupport();
        }

        @Override
        public ArtMeshId id() {
            return editor.requireDrawable(OP_ID).id();
        }

        @Override
        public DrawableAppearance ui() {
            return editor.requireDrawable(OP_UI).ui();
        }

        @Override
        public int index() {
            return editor.requireDrawable(OP_INDEX).index();
        }

        @Override
        public boolean doubleSided() {
            return editor.requireDrawable(OP_DOUBLE_SIDED).doubleSided();
        }

        @Override
        public boolean isHitTest() {
            return editor.requireDrawable(OP_IS_HIT_TEST).isHitTest();
        }

        @Override
        public DrawableEvaluationState evaluationState() {
            return editor.requireDrawable(OP_EVALUATION_STATE).evaluationState();
        }

        @Override
        public Optional<PartId> parentPartId() {
            return editor.requireDrawable(OP_PARENT_PART_ID).parentPartId();
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return editor.requireDrawable(OP_PARENT_DEFORMER_ID).parentDeformerId();
        }

        @Override
        public List<ParameterId> parameterIds() {
            return editor.requireDrawable(OP_PARAMETER_IDS).parameterIds();
        }

        @Override
        public List<ArtMeshId> maskIds() {
            return editor.requireDrawable(OP_MASK_IDS).maskIds();
        }

        @Override
        public String guid() {
            return editor.requireDrawable(OP_GUID).guid();
        }

        @Override
        public void setName(final String name) {
            editor.requireDrawable(OP_SET_NAME).setName(name);
        }

        @Override
        public void setParent(final Part parent, final int index) {
            editor.requireDrawable(OP_SET_PARENT).setParent(parent, index);
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            editor.requireDrawable(OP_SET_PARENT).setParent(parent, index);
        }

        @Override
        public String name() {
            return editor.requireDrawable(OP_NAME).name();
        }

        @Override
        public boolean visible() {
            return editor.requireDrawable(OP_VISIBLE).visible();
        }

        @Override
        public void setVisible(final boolean visible) {
            editor.requireDrawable(OP_SET_VISIBLE).setVisible(visible);
        }

        @Override
        public boolean locked() {
            return editor.requireDrawable(OP_LOCKED).locked();
        }

        @Override
        public void setLocked(final boolean locked) {
            editor.requireDrawable(OP_SET_LOCKED).setLocked(locked);
        }

        @Override
        public boolean meshLocked() {
            return editor.requireDrawable(OP_MESH_LOCKED).meshLocked();
        }

        @Override
        public void setMeshLocked(final boolean locked) {
            editor.requireDrawable(OP_SET_MESH_LOCKED).setMeshLocked(locked);
        }

        @Override
        public ArtMeshSmoothingSettings smoothing() {
            return editor.requireDrawable(OP_SMOOTHING).smoothing();
        }

        @Override
        public void setSmoothing(final ArtMeshSmoothingSettings settings) {
            editor.requireDrawable(OP_SET_SMOOTHING).setSmoothing(settings);
        }

        @Override
        public boolean visibleInHierarchy() {
            return editor.requireDrawable(OP_VISIBLE_IN_HIERARCHY).visibleInHierarchy();
        }

        @Override
        public boolean lockedInHierarchy() {
            return editor.requireDrawable(OP_LOCKED_IN_HIERARCHY).lockedInHierarchy();
        }

        @Override
        public byte constantFlag() {
            return editor.requireDrawable(OP_CONSTANT_FLAG).constantFlag();
        }

        @Override
        public byte dynamicFlag() {
            return editor.requireDrawable(OP_DYNAMIC_FLAG).dynamicFlag();
        }

        @Override
        public BlendMode blendMode() {
            return editor.requireDrawable(OP_BLEND_MODE).blendMode();
        }

        @Override
        public ColorComposition colorComposition() {
            return editor.requireDrawable(OP_COLOR_COMPOSITION).colorComposition();
        }

        @Override
        public AlphaComposition alphaComposition() {
            return editor.requireDrawable(OP_ALPHA_COMPOSITION).alphaComposition();
        }

        @Override
        public int textureIndex() {
            return editor.requireDrawable(OP_TEXTURE_INDEX).textureIndex();
        }

        @Override
        public Optional<TexturePixels> texturePixels() {
            return editor.requireDrawable(OP_TEXTURE_PIXELS).texturePixels();
        }

        @Override
        public Optional<TexturePixels> textureThumbnail() {
            return editor.requireDrawable(OP_TEXTURE_THUMBNAIL).textureThumbnail();
        }

        @Override
        public int drawOrder() {
            return editor.requireDrawable(OP_DRAW_ORDER).drawOrder();
        }

        @Override
        public int renderOrder() {
            return editor.requireDrawable(OP_RENDER_ORDER).renderOrder();
        }

        @Override
        public float getOpacity() {
            return editor.requireDrawable(OP_GET_OPACITY).getOpacity();
        }

        @Override
        public void setOpacity(final float opacity) {
            editor.requireDrawable(OP_SET_OPACITY).setOpacity(opacity);
        }

        @Override
        public void setId(final String id) {
            editor.requireDrawable(OP_SET_ID).setId(id);
        }

        @Override
        public void setTargetDeformer(final Optional<DeformerId> targetDeformer) {
            editor.requireDrawable(OP_SET_TARGET_DEFORMER).setTargetDeformer(targetDeformer);
        }

        @Override
        public void setClippingMaskIds(final List<ArtMeshId> maskIds) {
            editor.requireDrawable(OP_SET_CLIPPING_MASK_IDS).setClippingMaskIds(maskIds);
        }

        @Override
        public void setInvertedMask(final boolean inverted) {
            editor.requireDrawable(OP_SET_INVERTED_MASK).setInvertedMask(inverted);
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            editor.requireDrawable(OP_SET_DRAW_ORDER).setDrawOrder(drawOrder);
        }

        @Override
        public void setMultiplyColor(final Color color) {
            editor.requireDrawable(OP_SET_MULTIPLY_COLOR).setMultiplyColor(color);
        }

        @Override
        public void setScreenColor(final Color color) {
            editor.requireDrawable(OP_SET_SCREEN_COLOR).setScreenColor(color);
        }

        @Override
        public void setColorComposition(final ColorComposition composition) {
            editor.requireDrawable(OP_SET_COLOR_COMPOSITION).setColorComposition(composition);
        }

        @Override
        public void setAlphaComposition(final AlphaComposition composition) {
            editor.requireDrawable(OP_SET_ALPHA_COMPOSITION).setAlphaComposition(composition);
        }

        @Override
        public void setCulling(final boolean culling) {
            editor.requireDrawable(OP_SET_CULLING).setCulling(culling);
        }

        @Override
        public void setUserData(final String userData) {
            editor.requireDrawable(OP_SET_USER_DATA).setUserData(userData);
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            return editor.requireDrawable(OP_AUTHORING_SNAPSHOT).authoringSnapshot();
        }

        @Override
        public ArtMeshEvaluationSnapshot evaluationSnapshot() {
            return editor.requireDrawable(OP_EVALUATION_SNAPSHOT).evaluationSnapshot();
        }

        @Override
        public ArtMeshKeyform ordinaryKeyform(final List<ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
            return editor.requireDrawable(OP_ORDINARY_KEYFORM).ordinaryKeyform(coordinates);
        }

        @Override
        public void setOrdinaryKeyformPositions(
                final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformPositions> edits) {
            editor.requireDrawable(OP_SET_ORDINARY_KEYFORM_POSITIONS).setOrdinaryKeyformPositions(expected, edits);
        }

        @Override
        public void setOrdinaryKeyformDrawOrders(
                final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformDrawOrder> edits) {
            editor.requireDrawable(OP_SET_ORDINARY_KEYFORM_DRAW_ORDERS).setOrdinaryKeyformDrawOrders(expected, edits);
        }

        @Override
        public void setOrdinaryKeyforms(
                final ArtMeshAuthoringSnapshot expected,
                final List<ArtMeshKeyformPositions> positions,
                final List<ArtMeshKeyformDrawOrder> drawOrders) {
            editor.requireDrawable(OP_SET_ORDINARY_KEYFORMS).setOrdinaryKeyforms(expected, positions, drawOrders);
        }

        @Override
        public void setOrdinaryKeyformValues(
                final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformValues> edits) {
            editor.requireDrawable(OP_SET_ORDINARY_KEYFORM_VALUES).setOrdinaryKeyformValues(expected, edits);
        }

        @Override
        public ArtMeshMorphKeyform morphKeyform(final String parameterGuid, final float keyValue) {
            return editor.requireDrawable(OP_MORPH_KEYFORM).morphKeyform(parameterGuid, keyValue);
        }

        @Override
        public ArtMeshMorphKeyform createMorphKeyform(final String parameterGuid, final float keyValue) {
            return editor.requireDrawable(OP_CREATE_MORPH_KEYFORM).createMorphKeyform(parameterGuid, keyValue);
        }

        @Override
        public ArtMeshGeometry geometry() {
            return editor.requireDrawable(OP_GEOMETRY).geometry();
        }

        @Override
        public void replaceGeometry(final ArtMeshGeometry geometry) {
            editor.requireDrawable(OP_REPLACE_GEOMETRY).replaceGeometry(geometry);
        }

        @Override
        public boolean autoGenerateMesh(final String preset) {
            return editor.requireDrawable(OP_AUTO_GENERATE_MESH).autoGenerateMesh(preset);
        }

        @Override
        public boolean autoGenerateMesh(final NativeAutoMeshOptions options) {
            return editor.requireDrawable(OP_AUTO_GENERATE_MESH).autoGenerateMesh(options);
        }

        @Override
        public NativeAutoMeshOptions storedAutoMeshOptions() {
            return editor.requireDrawable(OP_STORED_AUTO_MESH_OPTIONS).storedAutoMeshOptions();
        }

        @Override
        public void setStoredAutoMeshOptions(final NativeAutoMeshOptions options) {
            editor.requireDrawable(OP_SET_STORED_AUTO_MESH_OPTIONS).setStoredAutoMeshOptions(options);
        }

        @Override
        public MeshSnapshot meshSnapshot() {
            return editor.requireDrawable(OP_MESH_SNAPSHOT).meshSnapshot();
        }

        @Override
        public void resizeWithScale(final float scaleX, final float scaleY, final Point2 anchor) {
            editor.requireDrawable(OP_RESIZE_WITH_SCALE).resizeWithScale(scaleX, scaleY, anchor);
        }

        @Override
        public boolean fitMeshContour() {
            return editor.requireDrawable(OP_FIT_MESH_CONTOUR).fitMeshContour();
        }

        @Override
        public boolean autoConnectMesh() {
            return editor.requireDrawable(OP_AUTO_CONNECT_MESH).autoConnectMesh();
        }

        @Override
        public boolean resetMesh() {
            return editor.requireDrawable(OP_RESET_MESH).resetMesh();
        }

        @Override
        public IntSequence masks() {
            return editor.requireDrawable(OP_MASKS).masks();
        }

        @Override
        public boolean invertedMask() {
            return editor.requireDrawable(OP_INVERTED_MASK).invertedMask();
        }

        @Override
        public boolean culling() {
            return editor.requireDrawable(OP_CULLING).culling();
        }

        @Override
        public String userData() {
            return editor.requireDrawable(OP_USER_DATA).userData();
        }

        @Override
        public FloatSequence vertexPositions() {
            return editor.requireDrawable(OP_VERTEX_POSITIONS).vertexPositions();
        }

        @Override
        public FloatSequence vertexUvs() {
            return editor.requireDrawable(OP_VERTEX_UVS).vertexUvs();
        }

        @Override
        public IntSequence indices() {
            return editor.requireDrawable(OP_INDICES).indices();
        }

        @Override
        public Color multiplyColor() {
            return editor.requireDrawable(OP_MULTIPLY_COLOR).multiplyColor();
        }

        @Override
        public Color screenColor() {
            return editor.requireDrawable(OP_SCREEN_COLOR).screenColor();
        }

        @Override
        public int parentPartIndex() {
            return editor.requireDrawable(OP_PARENT_PART_INDEX).parentPartIndex();
        }

        @Override
        public int parentDeformerIndex() {
            return editor.requireDrawable(OP_PARENT_DEFORMER_INDEX).parentDeformerIndex();
        }

        @Override
        public IntSequence parameters() {
            return editor.requireDrawable(OP_PARAMETERS).parameters();
        }

        @Override
        public List<ParameterBinding> getParameterBindings() {
            return editor.requireDrawable(OP_GET_PARAMETER_BINDINGS).getParameterBindings();
        }

        @Override
        public List<ParameterBinding> getMorphParameterBindings() {
            return editor.requireDrawable(OP_GET_MORPH_PARAMETER_BINDINGS).getMorphParameterBindings();
        }

        @Override
        public List<ParameterBinding> getNormalParameterBindings() {
            return editor.requireDrawable(OP_GET_NORMAL_PARAMETER_BINDINGS).getNormalParameterBindings();
        }

        @Override
        public List<ParameterBinding> getCombinedParameterBindings() {
            return editor.requireDrawable(OP_GET_COMBINED_PARAMETER_BINDINGS).getCombinedParameterBindings();
        }

        @Override
        public MorphTargets morphTargets() {
            return editor.requireDrawable(OP_MORPH_TARGETS).morphTargets();
        }
    }
}
