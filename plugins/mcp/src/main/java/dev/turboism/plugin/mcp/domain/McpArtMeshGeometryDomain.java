package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.declarativemesh.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.CoordinateFrames.CropRect;
import dev.turboism.plugin.declarativemesh.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine.SolveResult;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.MeshTopologyValidator.QualityReport;
import dev.turboism.plugin.declarativemesh.SilhouetteAnalyzer;
import dev.turboism.plugin.declarativemesh.SilhouetteAnalyzer.SilhouetteSummary;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshComputeException;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPreset;
import dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DrawOrderShift;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.CancellationToken;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides ArtMesh topology authoring: texture inspection, constrained custom meshing, and batch auto-mesh.
 */
public final class McpArtMeshGeometryDomain {

    /** Cross-package constant or field for inspect texture. */
    public static final String INSPECT_TEXTURE = "turboism.authoring.meshes.inspect_texture";
    /** Cross-package constant or field for inspect silhouette. */
    public static final String INSPECT_SILHOUETTE = "turboism.authoring.meshes.inspect_silhouette";
    /** Cross-package constant or field for apply declarative. */
    public static final String APPLY_DECLARATIVE = "turboism.authoring.meshes.apply_declarative";
    /** Cross-package constant or field for replace geometry. */
    public static final String REPLACE_GEOMETRY = "turboism.authoring.meshes.replace_geometry";
    /** Cross-package constant or field for auto mesh. */
    public static final String AUTO_MESH = "turboism.authoring.meshes.auto_mesh";
    /** Cross-package constant or field for resize with scale. */
    public static final String RESIZE_WITH_SCALE = "turboism.authoring.meshes.resize_with_scale";
    /** Cross-package constant or field for shift draw orders. */
    public static final String SHIFT_DRAW_ORDERS = "turboism.authoring.meshes.shift_draw_orders";
    /** Cross-package constant or field for topology op. */
    public static final String TOPOLOGY_OP = "turboism.authoring.meshes.topology_op";
    /** Cross-package constant or field for get extensions. */
    public static final String GET_EXTENSIONS = "turboism.authoring.meshes.get_extensions";
    /** Cross-package constant or field for set smoothing. */
    public static final String SET_SMOOTHING = "turboism.authoring.meshes.set_smoothing";
    /** Cross-package constant or field for set mesh lock. */
    public static final String SET_MESH_LOCK = "turboism.authoring.meshes.set_mesh_lock";
    /** Cross-package constant or field for set stored auto mesh options. */
    public static final String SET_STORED_AUTO_MESH_OPTIONS = "turboism.authoring.meshes.set_auto_mesh_options";
    /** Cross-package constant or field for list auto mesh presets. */
    public static final String LIST_AUTO_MESH_PRESETS = "turboism.authoring.meshes.list_auto_mesh_presets";
    /** Cross-package constant or field for apply auto mesh preset. */
    public static final String APPLY_AUTO_MESH_PRESET = "turboism.authoring.meshes.apply_auto_mesh_preset";

    private static final int MIN_VERTICES = 3;
    private static final int MAX_VERTICES = 4096;
    private static final int MAX_TRIANGLES_INDICES = 24576;
    private static final int MAX_CONSTRAINED_EDGES = 8192;
    private static final int MAX_POLYLINES = 512;
    private static final int MAX_DOMAIN_RINGS = 128;
    private static final int EDGE_ENDPOINT_COUNT = 2;
    private static final int MIN_POLYLINE_VERTICES = 2;
    private static final int MIN_RING_VERTICES = 3;
    private static final int MAX_EXPLICIT_TARGETS = 256;
    private static final int AUTO_MESH_BATCH_SIZE = 32;
    private static final int MAX_REPORTED_MESH_ROWS = 64;
    private static final int AFFINE_ELEMENTS = 6;
    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_ERROR_LENGTH = 128;
    private static final int MAX_MESSAGE_LENGTH = 1024;
    private static final int MAX_PRESET_LENGTH = 32;
    private static final int MAX_VIOLATION_ITEMS = 64;
    private static final int MAX_SILHOUETTE_BATCH_IMAGES = 8;
    private static final int DEFAULT_MULTI_SILHOUETTE_IMAGES = 4;
    private static final int MIN_SOLVE_PADDING_PX = 8;
    private static final int MARGIN_PADDING_SLACK_PX = 6;
    private static final int TRIANGLE_STRIDE = 3;

    private static final String DECLARATIVE_TX_LABEL = "MCP Declarative ArtMesh";
    private static final String TX_STATUS_DRY_RUN = "DRY_RUN";
    private static final String TX_STATUS_DRY_RUN_FAILED = "DRY_RUN_QUALITY_GATE_FAILED";
    private static final String TX_STATUS_REJECTED_GATE = "REJECTED_QUALITY_GATE";
    private static final String STATUS_APPLIED = "APPLIED";
    private static final String STATUS_DRY_RUN_READY = "DRY_RUN_READY";
    private static final String STATUS_SKIPPED = "SKIPPED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String ERROR_QUALITY_GATE = "QUALITY_GATE_FAILED";
    private static final String ERROR_NO_SELECTION = "NO_SELECTION";
    private static final String ERROR_SELECTION_UNAVAILABLE = "SELECTION_UNAVAILABLE";
    private static final String ERROR_TEXTURE_UNAVAILABLE = "TEXTURE_UNAVAILABLE";
    private static final String ERROR_UNAVAILABLE = "UNAVAILABLE";
    private static final String ERROR_SOLVE_FAILED = "SOLVE_FAILED";
    private static final String VIOLATION_SEPARATOR = "; ";

    private static final String PRESET_LIGHT = "light";
    private static final String PRESET_STANDARD = "standard";
    private static final String PRESET_HEAVY = "heavy";
    private static final String PRESET_DEFORMATION = "deformation";
    private static final List<String> SUPPORTED_PRESETS =
            List.of(PRESET_LIGHT, PRESET_STANDARD, PRESET_HEAVY, PRESET_DEFORMATION);
    private static final Set<String> INSPECT_TEXTURE_ARGS = Set.of(
            "artMeshId",
            "maxDimension",
            "paddingPixels",
            "fullTexture",
            "overlayMesh",
            "includeContours",
            "alphaThreshold",
            "contourTolerancePx");
    private static final Set<String> INSPECT_SILHOUETTE_ARGS = Set.of(
            "artMeshId",
            "artMeshIds",
            "partIds",
            "includeDescendantParts",
            "applyToAll",
            "useSelection",
            "alphaThreshold",
            "paddingPixels",
            "maxDimension",
            "maxImages",
            "includeBodyOverview",
            "bodyOverviewMaxDimension",
            "overlayCurrentMesh");
    private static final Set<String> APPLY_DECLARATIVE_ARGS = Set.of(
            "artMeshId",
            "recipe",
            "items",
            "artMeshIds",
            "partIds",
            "includeDescendantParts",
            "applyToAll",
            "useSelection",
            "outer_margin_px",
            "alpha_threshold",
            "max_vertices",
            "skipUnavailable",
            "dry_run");
    private static final Set<String> APPLY_ITEM_ARGS = Set.of("artMeshId", "recipe");
    private static final Set<String> REPLACE_GEOMETRY_ARGS =
            Set.of("artMeshId", "positions", "uvs", "triangleIndices", "constrainedEdges", "polylines", "domainRings");
    private static final Set<String> AUTO_MESH_ARGS = Set.of(
            "preset",
            "outerDensity",
            "innerDensity",
            "margin",
            "innerMargin",
            "minMargin",
            "densityScale",
            "minBoundsPt",
            "thresholdAlpha",
            "algorithmId",
            "algorithmParameters",
            "artMeshIds",
            "partIds",
            "includeDescendantParts",
            "applyToAll");
    private static final Set<String> RESIZE_ARGS = Set.of("artMeshId", "scaleX", "scaleY", "anchor");
    private static final Set<String> SHIFT_DRAW_ORDERS_ARGS =
            Set.of("artMeshIds", "partIds", "includeDescendantParts", "applyToAll", "delta", "drawOrder", "items");
    private static final Set<String> SHIFT_ITEM_ARGS = Set.of("artMeshId", "delta", "drawOrder");
    private static final Set<String> TOPOLOGY_OP_ARGS = Set.of("operation", "artMeshId");
    private static final List<String> TOPOLOGY_OPS = List.of("fit_contour", "auto_connect", "reset");

    private final CubismFacade cubism;
    private final SelectionQueryService selectionQuery;
    private final AutoMeshAlgorithmRegistry autoMeshAlgorithms;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpArtMeshGeometryDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     */
    public McpArtMeshGeometryDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, SelectionQueryService.unavailable(), AutoMeshAlgorithmRegistry.unavailable(), execution, context);
    }

    /**
     * Creates a new {@code McpArtMeshGeometryDomain} instance.
     *
     * @param cubism the cubism
     * @param selectionQuery the selection query
     * @param execution the execution
     * @param context the context
     */
    public McpArtMeshGeometryDomain(
            final CubismFacade cubism,
            final SelectionQueryService selectionQuery,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, selectionQuery, AutoMeshAlgorithmRegistry.unavailable(), execution, context);
    }

    /**
     * Creates a new {@code McpArtMeshGeometryDomain} instance.
     *
     * @param cubism the cubism
     * @param selectionQuery the selection query
     * @param autoMeshAlgorithms the auto mesh algorithms
     * @param execution the execution
     * @param context the context
     */
    public McpArtMeshGeometryDomain(
            final CubismFacade cubism,
            final SelectionQueryService selectionQuery,
            final AutoMeshAlgorithmRegistry autoMeshAlgorithms,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.selectionQuery = Objects.requireNonNull(selectionQuery, "selectionQuery");
        this.autoMeshAlgorithms = Objects.requireNonNull(autoMeshAlgorithms, "autoMeshAlgorithms");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typedUiSnapshot(
                        inspectTextureDefinition(),
                        McpOperationEffect.READ,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "inspect_artmesh_texture",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads one ArtMesh texture raster, exact pixel-to-canvas affines, and simplified alpha contours."))),
                        execution,
                        this::prepareInspectTexture,
                        this::snapshotInspectTexture,
                        this::computeInspectTexture),
                McpRegisteredTool.typedUiSnapshot(
                        inspectSilhouetteDefinition(),
                        McpOperationEffect.READ,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "inspect_artmesh_silhouette",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Extracts an isolated Crop-UV silhouette PNG, optional full-body locating thumbnail, and intrinsic geometric statistics for declarative meshing."))),
                        execution,
                        this::prepareInspectSilhouette,
                        this::snapshotInspectSilhouette,
                        this::computeInspectSilhouette),
                McpRegisteredTool.typed(
                        applyDeclarativeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "apply_declarative_artmesh",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Solves a Schema v1 declarative topology recipe in-process, enforces manifold quality gates, and commits in one Undoable Editor transaction."))),
                        execution,
                        this::applyDeclarative),
                McpRegisteredTool.typed(
                        replaceGeometryDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "replace_artmesh_geometry",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Replaces an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step."))),
                        execution,
                        this::replaceGeometry),
                McpRegisteredTool.typed(
                        autoMeshDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "auto_mesh_batch",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Regenerates subdivided, triangulated ArtMesh topology across selected or all ArtMeshes in batched Undo transactions or joined outer transaction."))),
                        execution,
                        this::autoMesh),
                McpRegisteredTool.typed(
                        resizeWithScaleDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "resize_artmesh_with_scale",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Scales an ArtMesh's source geometry and all stored keyforms around an anchor point in one Undo group."))),
                        execution,
                        this::resizeWithScale),
                McpRegisteredTool.typed(
                        shiftDrawOrdersDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "shift_artmesh_draw_orders",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Applies relative delta or absolute draw-order updates clamped to [0, 1000] across ArtMeshes in one Undo step."))),
                        execution,
                        this::shiftDrawOrders),
                McpRegisteredTool.typed(
                        topologyOpDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "artmesh_topology_op",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Runs target-addressed contour-fit, auto-connect triangulation, or mesh reset on an ArtMesh without UI selection."))),
                        execution,
                        this::topologyOp),
                McpRegisteredTool.typed(
                        getExtensionsDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "get_artmesh_extensions",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads ArtMesh smoothing settings, mesh-topology lock state, and persisted auto-mesh options."))),
                        execution,
                        this::getExtensions),
                McpRegisteredTool.typed(
                        setSmoothingDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "set_artmesh_smoothing",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Updates ArtMesh smooth subdivision settings (enabled, divisions, useEdgeRefine) in one Undo step."))),
                        execution,
                        this::setSmoothing),
                McpRegisteredTool.typed(
                        setMeshLockDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "set_artmesh_mesh_lock",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Updates ArtMesh mesh-topology lock (CEditableMeshExtension#setLocked) independently from object lock in one Undo step."))),
                        execution,
                        this::setMeshLock),
                McpRegisteredTool.typed(
                        setStoredAutoMeshOptionsDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "set_artmesh_stored_auto_mesh_options",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Persists ArtMesh MeshGenerateSetting options without invoking updateMesh in one Undo step."))),
                        execution,
                        this::setStoredAutoMeshOptions),
                McpRegisteredTool.typed(
                        listAutoMeshPresetsDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "list_auto_mesh_presets",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Lists built-in and user-saved native Cubism Auto-Mesh presets (MeshGeneratePreset)."))),
                        execution,
                        this::listAutoMeshPresets),
                McpRegisteredTool.typed(
                        applyAutoMeshPresetDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "apply_auto_mesh_preset",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Applies a named native MeshGeneratePreset to an ArtMesh's persisted MeshGenerateSetting in one Undo step."))),
                        execution,
                        this::applyAutoMeshPreset)));
    }

    private McpRegisteredTool.PrepareResult<InspectTextureRequest> prepareInspectTexture(
            final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!INSPECT_TEXTURE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final int maxDimension = parseOptionalInt(
                    args.get("maxDimension"),
                    McpArtMeshTextureInspector.DEFAULT_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION,
                    "maxDimension");
            final int paddingPixels = parseOptionalInt(
                    args.get("paddingPixels"),
                    McpArtMeshTextureInspector.DEFAULT_PADDING_PIXELS,
                    0,
                    McpArtMeshTextureInspector.MAX_PADDING_PIXELS,
                    "paddingPixels");
            final boolean fullTexture = parseOptionalBoolean(args.get("fullTexture"), false, "fullTexture");
            final boolean overlayMesh = parseOptionalBoolean(args.get("overlayMesh"), false, "overlayMesh");
            final boolean includeContours = parseOptionalBoolean(args.get("includeContours"), true, "includeContours");
            final int alphaThreshold = parseOptionalInt(
                    args.get("alphaThreshold"),
                    McpArtMeshTextureInspector.DEFAULT_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD,
                    "alphaThreshold");
            final double contourTolerancePx = parseOptionalDouble(
                    args.get("contourTolerancePx"),
                    McpArtMeshTextureInspector.DEFAULT_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX,
                    "contourTolerancePx");
            final var options = new McpArtMeshTextureInspector.Options(
                    maxDimension,
                    paddingPixels,
                    fullTexture,
                    overlayMesh,
                    includeContours,
                    alphaThreshold,
                    contourTolerancePx);
            return new McpRegisteredTool.PrepareResult.Ready<>(new InspectTextureRequest(artMeshId, options));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    private InspectTextureSnapshot snapshotInspectTexture(final InspectTextureRequest request) {
        try {
            final var current = context.get();
            final Drawable drawable = current.model().drawables().find(new ArtMeshId(request.artMeshId()));
            final Optional<TexturePixels> maybeTexture = drawable.texturePixels();
            if (maybeTexture.isEmpty()) {
                return InspectTextureSnapshot.failed(envelope(Map.of("ok", false, "error", "TEXTURE_UNAVAILABLE")));
            }
            final ArtMeshGeometry existing = sourceGeometry(drawable);
            return new InspectTextureSnapshot(request, existing, maybeTexture.orElseThrow(), null);
        } catch (RuntimeException failure) {
            return InspectTextureSnapshot.failed(envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    private Map<String, Object> computeInspectTexture(final InspectTextureSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectTextureRequest request = snapshot.request();
            final McpArtMeshTextureInspector.InspectionResult result =
                    McpArtMeshTextureInspector.inspect(snapshot.existing(), snapshot.texture(), request.options());

            final var transforms = new LinkedHashMap<String, Object>();
            transforms.put("imagePixelToCanvas", result.imagePixelToCanvas().asList());
            transforms.put("canvasToImagePixel", result.canvasToImagePixel().asList());
            transforms.put("canvasToUv", result.canvasToUv().asList());
            transforms.put("uvToCanvas", result.uvToCanvas().asList());

            final var currentMesh = new LinkedHashMap<String, Object>();
            currentMesh.put("vertexCount", result.vertexCount());
            currentMesh.put("triangleCount", result.triangleCount());

            final var contourRows =
                    new ArrayList<Map<String, Object>>(result.contours().size());
            for (McpArtMeshTextureInspector.Contour contour : result.contours()) {
                contourRows.add(contour.toMap());
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", request.artMeshId());
            out.put("textureWidth", result.textureWidth());
            out.put("textureHeight", result.textureHeight());
            out.put("imageWidth", result.imageWidth());
            out.put("imageHeight", result.imageHeight());
            out.put("crop", result.crop().toMap());
            out.put("scale", result.scale());
            out.put("overlayMesh", result.overlayMesh());
            out.put("meshBoundsCanvas", result.meshBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsCanvas",
                    result.opaqueBoundsCanvas() == null
                            ? null
                            : result.opaqueBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsImage",
                    result.opaqueBoundsImage() == null
                            ? null
                            : result.opaqueBoundsImage().toMap());
            out.put("transforms", Collections.unmodifiableMap(transforms));
            out.put("currentMesh", Collections.unmodifiableMap(currentMesh));
            out.put("contours", Collections.unmodifiableList(contourRows));
            return imageEnvelope(out, result.pngBase64());
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private McpRegisteredTool.PrepareResult<InspectSilhouetteRequest> prepareInspectSilhouette(
            final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!INSPECT_SILHOUETTE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final int alphaThreshold = parseOptionalInt(
                    args.get("alphaThreshold"),
                    DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD,
                    "alphaThreshold");
            final int paddingPixels = parseOptionalInt(
                    args.get("paddingPixels"),
                    McpSilhouetteRenderer.DEFAULT_SILHOUETTE_PADDING_PX,
                    0,
                    McpSilhouetteRenderer.MAX_SILHOUETTE_PADDING_PX,
                    "paddingPixels");
            final int maxDimension = parseOptionalInt(
                    args.get("maxDimension"),
                    McpSilhouetteRenderer.DEFAULT_SILHOUETTE_DIM,
                    McpSilhouetteRenderer.MIN_SILHOUETTE_DIM,
                    McpSilhouetteRenderer.MAX_SILHOUETTE_DIM,
                    "maxDimension");
            final boolean includeBodyOverview =
                    parseOptionalBoolean(args.get("includeBodyOverview"), false, "includeBodyOverview");
            final int bodyOverviewMaxDim = parseOptionalInt(
                    args.get("bodyOverviewMaxDimension"),
                    McpSilhouetteRenderer.DEFAULT_BODY_OVERVIEW_DIM,
                    McpSilhouetteRenderer.MIN_BODY_OVERVIEW_DIM,
                    McpSilhouetteRenderer.MAX_BODY_OVERVIEW_DIM,
                    "bodyOverviewMaxDimension");
            final boolean overlayCurrentMesh =
                    parseOptionalBoolean(args.get("overlayCurrentMesh"), false, "overlayCurrentMesh");
            final boolean includeDescendants =
                    parseOptionalBoolean(args.get("includeDescendantParts"), true, "includeDescendantParts");
            final boolean applyToAll = parseOptionalBoolean(args.get("applyToAll"), false, "applyToAll");
            final boolean useSelectionFlag = parseOptionalBoolean(args.get("useSelection"), false, "useSelection");

            final boolean hasSingleId = args.containsKey("artMeshId") && args.get("artMeshId") != null;
            final boolean hasIdList = args.containsKey("artMeshIds") && args.get("artMeshIds") != null;
            final boolean hasPartList = args.containsKey("partIds") && args.get("partIds") != null;
            if (hasSingleId && (hasIdList || hasPartList || applyToAll || useSelectionFlag)) {
                throw new IllegalArgumentException(
                        "artMeshId cannot be combined with artMeshIds, partIds, applyToAll, or useSelection");
            }
            if (useSelectionFlag && (hasIdList || hasPartList || applyToAll)) {
                throw new IllegalArgumentException(
                        "useSelection cannot be combined with artMeshIds, partIds, or applyToAll");
            }
            final String singleId = hasSingleId ? McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH) : null;
            final Integer explicitMaxImages = args.get("maxImages") != null
                    ? parseOptionalInt(args.get("maxImages"), 0, 0, MAX_SILHOUETTE_BATCH_IMAGES, "maxImages")
                    : null;
            return new McpRegisteredTool.PrepareResult.Ready<>(new InspectSilhouetteRequest(
                    alphaThreshold,
                    paddingPixels,
                    maxDimension,
                    includeBodyOverview,
                    bodyOverviewMaxDim,
                    overlayCurrentMesh,
                    includeDescendants,
                    applyToAll,
                    hasSingleId,
                    singleId,
                    hasIdList,
                    hasPartList,
                    explicitMaxImages,
                    args));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    private InspectSilhouetteSnapshot snapshotInspectSilhouette(final InspectSilhouetteRequest request) {
        try {
            final CubismModel model = context.get().model();
            final boolean selectionResolved;
            final List<String> selectedArtMeshIds;
            final List<Drawable> resolvedTargets;
            if (request.hasSingleId()) {
                resolvedTargets = List.of(model.drawables().find(new ArtMeshId(request.singleId())));
                selectionResolved = false;
                selectedArtMeshIds = List.of();
            } else if (request.hasIdList() || request.hasPartList() || request.applyToAll()) {
                resolvedTargets =
                        resolveTargets(model, request.args(), request.applyToAll(), request.includeDescendants());
                selectionResolved = false;
                selectedArtMeshIds = List.of();
            } else {
                if (!selectionQuery.isAvailable()) {
                    return InspectSilhouetteSnapshot.failed(
                            envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE)));
                }
                final SelectionTargets sel = resolveSelectionTargets(model, request.includeDescendants());
                if (sel == null) {
                    return InspectSilhouetteSnapshot.failed(
                            envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE)));
                }
                if (sel.drawables().isEmpty()) {
                    return InspectSilhouetteSnapshot.failed(envelope(Map.of("ok", false, "error", ERROR_NO_SELECTION)));
                }
                resolvedTargets = sel.drawables();
                selectionResolved = true;
                selectedArtMeshIds = sel.ids();
            }

            final int totalTargetCount = resolvedTargets.size();
            final boolean truncated = totalTargetCount > MAX_EXPLICIT_TARGETS;
            final List<Drawable> boundedTargets =
                    truncated ? resolvedTargets.subList(0, MAX_EXPLICIT_TARGETS) : resolvedTargets;

            final int defaultMaxImages = boundedTargets.size() == 1
                    ? 1
                    : boundedTargets.size() <= DEFAULT_MULTI_SILHOUETTE_IMAGES ? boundedTargets.size() : 0;
            final int maxImages = request.explicitMaxImages() != null ? request.explicitMaxImages() : defaultMaxImages;

            final List<SilhouetteTargetSnapshot> targetSnapshots = new ArrayList<>(boundedTargets.size());
            final Set<String> candidateIds = new LinkedHashSet<>();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            for (final Drawable drawable : boundedTargets) {
                final String id = drawable.id().value();
                final Optional<TexturePixels> maybeTexture = textureBatch.pixelsOf(drawable);
                if (maybeTexture.isEmpty()) {
                    if (boundedTargets.size() == 1) {
                        return InspectSilhouetteSnapshot.failed(
                                envelope(Map.of("ok", false, "error", ERROR_TEXTURE_UNAVAILABLE)));
                    }
                    targetSnapshots.add(SilhouetteTargetSnapshot.skipped(id, ERROR_TEXTURE_UNAVAILABLE));
                    continue;
                }
                try {
                    final ArtMeshGeometry existing = sourceGeometry(drawable);
                    final String name = safeDrawableName(drawable, id);
                    targetSnapshots.add(SilhouetteTargetSnapshot.ready(id, name, existing, maybeTexture.orElseThrow()));
                    candidateIds.add(id);
                } catch (IllegalStateException | IllegalArgumentException emptyOrInvalid) {
                    if (boundedTargets.size() == 1) {
                        throw emptyOrInvalid;
                    }
                    final String reason = truncateMessage(emptyOrInvalid.getMessage());
                    targetSnapshots.add(
                            SilhouetteTargetSnapshot.skipped(id, reason.isEmpty() ? ERROR_SOLVE_FAILED : reason));
                }
            }

            final List<McpMeshRasterizer.RenderMesh> bodyOverviewMeshes =
                    request.includeBodyOverview() && !candidateIds.isEmpty()
                            ? McpSilhouetteRenderer.snapshotBodyOverviewMeshes(model, candidateIds, textureBatch)
                            : List.of();

            return new InspectSilhouetteSnapshot(
                    request,
                    selectionResolved,
                    List.copyOf(selectedArtMeshIds),
                    totalTargetCount,
                    truncated,
                    maxImages,
                    List.copyOf(targetSnapshots),
                    bodyOverviewMeshes,
                    null);
        } catch (RuntimeException failure) {
            return InspectSilhouetteSnapshot.failed(envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    private Map<String, Object> computeInspectSilhouette(final InspectSilhouetteSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectSilhouetteRequest request = snapshot.request();
            final List<SilhouetteTargetSnapshot> targets = snapshot.targets();
            final List<String> images = new ArrayList<>(Math.min(snapshot.maxImages(), targets.size()) + 1);
            final List<Map<String, Object>> targetRows = new ArrayList<>(targets.size());
            final List<Map<String, Object>> skippedRows = new ArrayList<>();
            final Set<String> inspectedIds = new LinkedHashSet<>();

            String primaryId = null;
            String primaryName = null;
            Map<String, Object> primaryCurrentMesh = null;
            Integer primaryImageWidth = null;
            Integer primaryImageHeight = null;
            Map<String, Object> primaryFrames = null;
            Map<String, Object> primarySilhouette = null;

            for (final SilhouetteTargetSnapshot target : targets) {
                if (target.skippedReason() != null) {
                    skippedRows.add(Map.of("artMeshId", target.id(), "reason", target.skippedReason()));
                    continue;
                }
                try {
                    final ArtMeshGeometry existing = target.existing();
                    final CroppedAlphaContext alphaContext = CoordinateFrames.extract(
                            existing, target.texture(), request.alphaThreshold(), request.paddingPixels());
                    final SilhouetteSummary summary = SilhouetteAnalyzer.analyze(alphaContext);
                    final Map<String, Object> currentMesh = Map.of(
                            "vertexCount",
                            existing.positions().size(),
                            "triangleCount",
                            existing.triangleIndices().size() / TRIANGLE_STRIDE);
                    final Map<String, Object> framesMap = coordinateFramesMap(alphaContext.frames());
                    final Map<String, Object> silhouetteMap = summary.toMap();

                    Integer imageIndex = null;
                    Integer imgW = null;
                    Integer imgH = null;
                    if (images.size() < snapshot.maxImages()) {
                        final McpSilhouetteRenderer.RenderedPng png = McpSilhouetteRenderer.renderCroppedSilhouette(
                                alphaContext, existing, request.maxDimension(), request.overlayCurrentMesh());
                        imageIndex = images.size();
                        imgW = png.width();
                        imgH = png.height();
                        images.add(png.pngBase64());
                    }

                    final var row = new LinkedHashMap<String, Object>();
                    row.put("artMeshId", target.id());
                    row.put("artMeshName", target.name());
                    row.put("currentMesh", currentMesh);
                    row.put("imageIndex", imageIndex);
                    row.put("imageWidth", imgW);
                    row.put("imageHeight", imgH);
                    row.put("coordinateFrames", framesMap);
                    row.put("silhouette", silhouetteMap);
                    targetRows.add(Collections.unmodifiableMap(row));
                    inspectedIds.add(target.id());

                    if (primaryId == null) {
                        primaryId = target.id();
                        primaryName = target.name();
                        primaryCurrentMesh = currentMesh;
                        primaryImageWidth = imgW;
                        primaryImageHeight = imgH;
                        primaryFrames = framesMap;
                        primarySilhouette = silhouetteMap;
                    }
                } catch (IllegalStateException | IllegalArgumentException emptyOrInvalid) {
                    if (targets.size() == 1) {
                        throw emptyOrInvalid;
                    }
                    final String reason = truncateMessage(emptyOrInvalid.getMessage());
                    skippedRows.add(
                            Map.of("artMeshId", target.id(), "reason", reason.isEmpty() ? ERROR_SOLVE_FAILED : reason));
                }
            }

            if (targetRows.isEmpty()) {
                return envelope(Map.of("ok", false, "error", ERROR_TEXTURE_UNAVAILABLE));
            }

            McpSilhouetteRenderer.BodyOverview bodyOverview = null;
            if (request.includeBodyOverview()) {
                bodyOverview = McpSilhouetteRenderer.renderBodyOverview(
                        snapshot.bodyOverviewMeshes(), inspectedIds, request.bodyOverviewMaxDim());
                if (bodyOverview != null) {
                    images.add(bodyOverview.pngBase64());
                }
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", primaryId);
            out.put("artMeshName", primaryName);
            out.put("selectionResolved", snapshot.selectionResolved());
            out.put("selectedArtMeshIds", snapshot.selectedArtMeshIds());
            out.put("currentMesh", primaryCurrentMesh);
            out.put("imageWidth", primaryImageWidth);
            out.put("imageHeight", primaryImageHeight);
            out.put("bodyOverviewIncluded", bodyOverview != null);
            out.put("bodyLocationNormalized", bodyOverview == null ? null : bodyOverview.targetBoundsNormalized());
            out.put("coordinateFrames", primaryFrames);
            out.put("silhouette", primarySilhouette);
            out.put("totalTargetCount", snapshot.totalTargetCount());
            out.put("inspectedCount", targetRows.size());
            out.put("skippedCount", skippedRows.size());
            out.put("truncated", snapshot.truncated());
            out.put("targets", Collections.unmodifiableList(targetRows));
            out.put("skipped", Collections.unmodifiableList(skippedRows));
            return multiImageEnvelope(out, images);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private record InspectTextureRequest(String artMeshId, McpArtMeshTextureInspector.Options options) {}

    private record InspectTextureSnapshot(
            InspectTextureRequest request, ArtMeshGeometry existing, TexturePixels texture, Map<String, Object> error) {
        static InspectTextureSnapshot failed(final Map<String, Object> error) {
            return new InspectTextureSnapshot(null, null, null, error);
        }
    }

    private record InspectSilhouetteRequest(
            int alphaThreshold,
            int paddingPixels,
            int maxDimension,
            boolean includeBodyOverview,
            int bodyOverviewMaxDim,
            boolean overlayCurrentMesh,
            boolean includeDescendants,
            boolean applyToAll,
            boolean hasSingleId,
            String singleId,
            boolean hasIdList,
            boolean hasPartList,
            Integer explicitMaxImages,
            Map<String, Object> args) {}

    private record SilhouetteTargetSnapshot(
            String id, String name, ArtMeshGeometry existing, TexturePixels texture, String skippedReason) {
        static SilhouetteTargetSnapshot ready(
                final String id, final String name, final ArtMeshGeometry existing, final TexturePixels texture) {
            return new SilhouetteTargetSnapshot(id, name, existing, texture, null);
        }

        static SilhouetteTargetSnapshot skipped(final String id, final String reason) {
            return new SilhouetteTargetSnapshot(id, null, null, null, reason);
        }
    }

    private record InspectSilhouetteSnapshot(
            InspectSilhouetteRequest request,
            boolean selectionResolved,
            List<String> selectedArtMeshIds,
            int totalTargetCount,
            boolean truncated,
            int maxImages,
            List<SilhouetteTargetSnapshot> targets,
            List<McpMeshRasterizer.RenderMesh> bodyOverviewMeshes,
            Map<String, Object> error) {
        static InspectSilhouetteSnapshot failed(final Map<String, Object> error) {
            return new InspectSilhouetteSnapshot(null, false, List.of(), 0, false, 0, List.of(), List.of(), error);
        }
    }

    private Map<String, Object> applyDeclarative(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!APPLY_DECLARATIVE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final boolean dryRun = parseOptionalBoolean(args.get("dry_run"), false, "dry_run");
            final boolean includeDescendants =
                    parseOptionalBoolean(args.get("includeDescendantParts"), true, "includeDescendantParts");
            final boolean applyToAll = parseOptionalBoolean(args.get("applyToAll"), false, "applyToAll");
            final boolean useSelection = parseOptionalBoolean(args.get("useSelection"), false, "useSelection");

            final boolean hasSingleId = args.containsKey("artMeshId") && args.get("artMeshId") != null;
            final boolean hasItems = args.containsKey("items") && args.get("items") != null;
            final boolean hasIdList = args.containsKey("artMeshIds") && args.get("artMeshIds") != null;
            final boolean hasPartList = args.containsKey("partIds") && args.get("partIds") != null;
            final boolean hasSharedRecipe = args.containsKey("recipe") && args.get("recipe") != null;

            final double defaultOuterMargin = parseOptionalDouble(
                    args.get("outer_margin_px"),
                    DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX,
                    DeclarativeMeshRecipe.MIN_OUTER_MARGIN_PX,
                    DeclarativeMeshRecipe.MAX_OUTER_MARGIN_PX,
                    "outer_margin_px");
            final int defaultAlphaThreshold = parseOptionalInt(
                    args.get("alpha_threshold"),
                    DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD,
                    "alpha_threshold");
            final int defaultMaxVertices = parseOptionalInt(
                    args.get("max_vertices"),
                    DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES,
                    DeclarativeMeshRecipe.MIN_MAX_VERTICES,
                    DeclarativeMeshRecipe.MAX_MAX_VERTICES,
                    "max_vertices");

            if (hasItems
                    && (hasSingleId || hasIdList || hasPartList || applyToAll || useSelection || hasSharedRecipe)) {
                throw new IllegalArgumentException(
                        "items cannot be combined with artMeshId, artMeshIds, partIds, applyToAll, useSelection, or top-level recipe");
            }
            if (hasSingleId && (hasIdList || hasPartList || applyToAll || useSelection)) {
                throw new IllegalArgumentException(
                        "artMeshId cannot be combined with artMeshIds, partIds, applyToAll, or useSelection");
            }
            if (useSelection && (hasIdList || hasPartList || applyToAll)) {
                throw new IllegalArgumentException(
                        "useSelection cannot be combined with artMeshIds, partIds, or applyToAll");
            }

            final DeclarativeMeshRecipe sharedRecipe =
                    hasSharedRecipe ? parseRecipeObject(args.get("recipe"), "recipe") : null;
            final CubismModel model = context.get().model();
            final List<DeclarativeTargetSpec> plannedTargets = new ArrayList<>();
            final boolean isBatchScope;

            if (hasSingleId) {
                final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
                plannedTargets.add(
                        new DeclarativeTargetSpec(model.drawables().find(new ArtMeshId(artMeshId)), sharedRecipe));
                isBatchScope = false;
            } else if (hasItems) {
                if (!(args.get("items") instanceof List<?> rawItems)
                        || rawItems.isEmpty()
                        || rawItems.size() > MAX_EXPLICIT_TARGETS) {
                    throw new IllegalArgumentException(
                            "items must contain between 1 and " + MAX_EXPLICIT_TARGETS + " entries");
                }
                final Set<String> seen = new HashSet<>();
                for (final Object rawItem : rawItems) {
                    if (!(rawItem instanceof Map<?, ?> itemMap)) {
                        throw new IllegalArgumentException("Each items entry must be an object");
                    }
                    for (final Object rawKey : itemMap.keySet()) {
                        if (!(rawKey instanceof String key) || !APPLY_ITEM_ARGS.contains(key)) {
                            throw new IllegalArgumentException("Unexpected field in items[]: " + rawKey);
                        }
                    }
                    final String itemId = McpDomainSupport.text(itemMap.get("artMeshId"), MAX_ID_LENGTH);
                    if (!seen.add(itemId)) {
                        throw new IllegalArgumentException("Duplicate artMeshId in items: " + itemId);
                    }
                    final DeclarativeMeshRecipe itemRecipe = itemMap.get("recipe") == null
                            ? null
                            : parseRecipeObject(itemMap.get("recipe"), "items[].recipe");
                    plannedTargets.add(
                            new DeclarativeTargetSpec(model.drawables().find(new ArtMeshId(itemId)), itemRecipe));
                }
                isBatchScope = true;
            } else if (useSelection) {
                if (!selectionQuery.isAvailable()) {
                    return envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE));
                }
                final SelectionTargets sel = resolveSelectionTargets(model, includeDescendants);
                if (sel == null) {
                    return envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE));
                }
                if (sel.drawables().isEmpty()) {
                    return envelope(Map.of("ok", false, "error", ERROR_NO_SELECTION));
                }
                for (final Drawable d : sel.drawables()) {
                    plannedTargets.add(new DeclarativeTargetSpec(d, sharedRecipe));
                }
                isBatchScope = true;
            } else if (hasIdList || hasPartList || applyToAll) {
                for (final Drawable d : resolveTargets(model, args, applyToAll, includeDescendants)) {
                    plannedTargets.add(new DeclarativeTargetSpec(d, sharedRecipe));
                }
                isBatchScope = true;
            } else {
                throw new IllegalArgumentException(
                        "Specify artMeshId, items, useSelection=true, artMeshIds, partIds, or applyToAll=true");
            }

            final boolean skipUnavailable =
                    parseOptionalBoolean(args.get("skipUnavailable"), isBatchScope, "skipUnavailable");

            // Solve and manifold-validate every target in memory before opening any Editor transaction.
            final List<SolvedTarget> writableTargets = new ArrayList<>(plannedTargets.size());
            final List<Map<String, Object>> resultRows = new ArrayList<>(plannedTargets.size());
            int skippedCount = 0;
            int failedCount = 0;
            String firstFailureError = null;
            String firstFailureMessage = null;
            String firstFailureId = null;
            Map<String, Object> firstFailureQuality = null;

            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            for (final DeclarativeTargetSpec target : plannedTargets) {
                final String id = target.drawable().id().value();
                final Optional<TexturePixels> maybeTexture = textureBatch.pixelsOf(target.drawable());
                if (maybeTexture.isEmpty()) {
                    if (!isBatchScope || !skipUnavailable) {
                        return declarativeError(
                                ERROR_TEXTURE_UNAVAILABLE,
                                "Target ArtMesh exposes no texture pixels",
                                id,
                                dryRun,
                                TX_STATUS_REJECTED_GATE,
                                null);
                    }
                    skippedCount++;
                    resultRows.add(batchRow(id, null, null, STATUS_SKIPPED, ERROR_TEXTURE_UNAVAILABLE));
                    continue;
                }
                final SolveResult solved;
                try {
                    final ArtMeshGeometry existing = sourceGeometry(target.drawable());
                    solved = solveDeclarativeTarget(
                            existing,
                            maybeTexture.orElseThrow(),
                            target.recipe(),
                            defaultOuterMargin,
                            defaultAlphaThreshold,
                            defaultMaxVertices);
                } catch (IllegalStateException | IllegalArgumentException solveFailure) {
                    if (!isBatchScope || !skipUnavailable) {
                        throw solveFailure;
                    }
                    skippedCount++;
                    resultRows.add(batchRow(id, null, null, STATUS_SKIPPED, ERROR_SOLVE_FAILED));
                    continue;
                }

                final QualityReport quality = solved.quality();
                if (!solved.isWritable()) {
                    final String detail = truncateMessage(String.join(VIOLATION_SEPARATOR, quality.violations()));
                    final String msg = detail.isEmpty() ? "Generated mesh failed manifold validation" : detail;
                    if (!isBatchScope || !skipUnavailable) {
                        return declarativeError(
                                ERROR_QUALITY_GATE,
                                msg,
                                id,
                                dryRun,
                                dryRun ? TX_STATUS_DRY_RUN_FAILED : TX_STATUS_REJECTED_GATE,
                                quality.toMap());
                    }
                    failedCount++;
                    if (firstFailureError == null) {
                        firstFailureError = ERROR_QUALITY_GATE;
                        firstFailureMessage = msg;
                        firstFailureId = id;
                        firstFailureQuality = quality.toMap();
                    }
                    resultRows.add(batchRow(
                            id, solved.recipe().topology().wireName(), quality, STATUS_FAILED, ERROR_QUALITY_GATE));
                    continue;
                }

                writableTargets.add(new SolvedTarget(target.drawable(), solved));
                resultRows.add(batchRow(
                        id,
                        solved.recipe().topology().wireName(),
                        quality,
                        dryRun ? STATUS_DRY_RUN_READY : STATUS_APPLIED,
                        null));
            }

            if (writableTargets.isEmpty()) {
                if (failedCount > 0) {
                    return declarativeError(
                            firstFailureError,
                            firstFailureMessage,
                            firstFailureId,
                            dryRun,
                            dryRun ? TX_STATUS_DRY_RUN_FAILED : TX_STATUS_REJECTED_GATE,
                            firstFailureQuality);
                }
                return envelope(declarativeBatchEmptyPayload(dryRun, skippedCount, resultRows));
            }

            if (dryRun) {
                return envelope(declarativeSuccessPayload(
                        writableTargets.get(0),
                        true,
                        false,
                        TX_STATUS_DRY_RUN,
                        null,
                        writableTargets.size(),
                        skippedCount,
                        failedCount,
                        resultRows));
            }

            final AuthoringTransactionService transactions = cubism.authoringTransactions();
            String lastTxStatus = AuthoringTransactionOutcome.COMMITTED.name();
            String lastHistoryEntryId = null;
            for (int start = 0; start < writableTargets.size(); start += AUTO_MESH_BATCH_SIZE) {
                final int end = Math.min(writableTargets.size(), start + AUTO_MESH_BATCH_SIZE);
                final List<SolvedTarget> chunk = writableTargets.subList(start, end);
                final AuthoringTransactionResult<Void> txResult = McpTransactionDomain.executeOrJoin(
                        transactions, AuthoringTransactionOptions.of(DECLARATIVE_TX_LABEL), () -> {
                            for (final SolvedTarget item : chunk) {
                                item.drawable().replaceGeometry(item.solved().geometry());
                            }
                            return null;
                        });
                if (txResult != null && !txResult.successful()) {
                    final String txError = txResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE
                            ? ERROR_UNAVAILABLE
                            : "TRANSACTION_" + txResult.outcome().name();
                    final String diag =
                            txResult.diagnosticId().orElse(txResult.outcome().name());
                    final SolvedTarget first = chunk.get(0);
                    return declarativeError(
                            txError,
                            "Authoring transaction did not commit: " + diag,
                            first.drawable().id().value(),
                            false,
                            txResult.outcome().name(),
                            first.solved().quality().toMap());
                }
                if (txResult != null) {
                    lastTxStatus = txResult.outcome().name();
                    lastHistoryEntryId = txResult.receipt()
                            .flatMap(AuthoringTransactionReceipt::historyEntryId)
                            .orElse(lastHistoryEntryId);
                }
            }
            return envelope(declarativeSuccessPayload(
                    writableTargets.get(0),
                    false,
                    true,
                    lastTxStatus,
                    lastHistoryEntryId,
                    writableTargets.size(),
                    skippedCount,
                    failedCount,
                    resultRows));
        } catch (RuntimeException failure) {
            final String code = errorCode(failure);
            final var err = new LinkedHashMap<String, Object>();
            err.put("ok", false);
            err.put("error", code);
            final String msg = truncateMessage(failure.getMessage());
            if (!msg.isEmpty()) {
                err.put("message", msg);
            }
            if (ERROR_UNAVAILABLE.equals(code)) {
                err.put("applied", false);
                err.put("transactionStatus", AuthoringTransactionOutcome.UNAVAILABLE.name());
            }
            return envelope(Collections.unmodifiableMap(err));
        }
    }

    private static DeclarativeMeshRecipe parseRecipeObject(final Object raw, final String fieldName) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(fieldName + " must be a declarative topology JSON object");
        }
        return DeclarativeMeshRecipe.fromMap(map);
    }

    private static SolveResult solveDeclarativeTarget(
            final ArtMeshGeometry existing,
            final TexturePixels texture,
            final DeclarativeMeshRecipe explicitRecipe,
            final double defaultOuterMargin,
            final int defaultAlphaThreshold,
            final int defaultMaxVertices) {
        if (explicitRecipe != null) {
            return DeclarativeMeshEngine.solve(existing, texture, explicitRecipe);
        }
        final int padding =
                Math.max(MIN_SOLVE_PADDING_PX, (int) Math.ceil(defaultOuterMargin) + MARGIN_PADDING_SLACK_PX);
        final CroppedAlphaContext alphaContext =
                CoordinateFrames.extract(existing, texture, defaultAlphaThreshold, padding);
        final SilhouetteSummary summary = SilhouetteAnalyzer.analyze(alphaContext);
        final DeclarativeMeshRecipe base = summary.recommendedRecipe();
        final DeclarativeMeshRecipe tuned = new DeclarativeMeshRecipe(
                base.schemaVersion(),
                base.topology(),
                defaultOuterMargin,
                defaultAlphaThreshold,
                defaultMaxVertices,
                base.concentricRadial(),
                base.medialAxisStrip(),
                base.contourOffsetGrid(),
                base.featureAnchoredPatch());
        return DeclarativeMeshEngine.solveCropped(alphaContext, tuned);
    }

    /**
     * Resolves ArtMeshes from the active Editor selection, unifying typed selection lists with the
     * host's untyped {@code selectedModelObjectIds} view and expanding selected Parts and Deformers
     * into their contained ArtMeshes in stable document order.
     */
    private SelectionTargets resolveSelectionTargets(final CubismModel model, final boolean includeDescendantParts) {
        final Set<String> candidateMeshIds = new LinkedHashSet<>();
        final Set<String> candidateObjectIds = new LinkedHashSet<>();
        final Set<String> candidateDeformerIds = new LinkedHashSet<>();
        try {
            final SelectionSummary summary = selectionQuery.currentSelection();
            if (summary != null) {
                for (final ArtMeshId id : summary.selectedArtMeshIds()) {
                    candidateMeshIds.add(id.value());
                }
                for (final DeformerId id : summary.selectedDeformerIds()) {
                    candidateDeformerIds.add(id.value());
                }
                for (final ModelObjectId id : summary.selectedModelObjectIds()) {
                    candidateObjectIds.add(id.value());
                }
            }
            for (final ModelObjectId id : safeSelectedIds(HierarchyNode.Kind.ART_MESH)) {
                candidateMeshIds.add(id.value());
            }
            for (final ModelObjectId id : safeSelectedIds(HierarchyNode.Kind.PART)) {
                candidateObjectIds.add(id.value());
            }
            for (final ModelObjectId id : safeSelectedIds(HierarchyNode.Kind.DEFORMER)) {
                candidateDeformerIds.add(id.value());
            }
        } catch (CubismServiceException unavailable) {
            return null;
        }
        final List<Drawable> all = model.drawables().all();
        final Map<String, Drawable> byId = new LinkedHashMap<>(all.size());
        for (final Drawable d : all) {
            byId.put(d.id().value(), d);
        }
        final Map<String, Drawable> resolved = new LinkedHashMap<>();
        for (final String id : candidateMeshIds) {
            final Drawable d = byId.get(id);
            if (d != null) {
                resolved.put(id, d);
            }
        }
        // Real Cubism hosts publish selected ArtMeshes, Parts, and Deformers inside selectedModelObjectIds.
        for (final String id : candidateObjectIds) {
            final Drawable d = byId.get(id);
            if (d != null) {
                resolved.put(id, d);
            }
        }
        if (!candidateObjectIds.isEmpty()) {
            final List<String> knownPartRoots = new ArrayList<>();
            final Set<String> modelPartIds = new HashSet<>();
            for (final Part p : model.parts().all()) {
                modelPartIds.add(p.id().value());
            }
            for (final String id : candidateObjectIds) {
                if (modelPartIds.contains(id)) {
                    knownPartRoots.add(id);
                }
            }
            if (!knownPartRoots.isEmpty()) {
                final Set<String> partScope = collectPartScope(model, knownPartRoots, includeDescendantParts);
                for (final Drawable d : all) {
                    final String partId = d.parentPartId().map(p -> p.value()).orElse(null);
                    if (partId != null && partScope.contains(partId)) {
                        resolved.put(d.id().value(), d);
                    }
                }
            }
        }
        final List<ModelObjectId> deformerCandidates = new ArrayList<>();
        for (final String id : candidateDeformerIds) {
            deformerCandidates.add(new ModelObjectId(id));
        }
        for (final String id : candidateObjectIds) {
            if (!byId.containsKey(id) && !candidateDeformerIds.contains(id)) {
                deformerCandidates.add(new ModelObjectId(id));
            }
        }
        if (!deformerCandidates.isEmpty()) {
            final Set<String> deformerScope = collectDeformerSubtrees(model, deformerCandidates);
            if (!deformerScope.isEmpty()) {
                for (final Drawable d : all) {
                    final String defId = safeParentDeformerId(d);
                    if (defId != null && deformerScope.contains(defId)) {
                        resolved.put(d.id().value(), d);
                    }
                }
            }
        }
        return new SelectionTargets(List.copyOf(resolved.values()), List.copyOf(resolved.keySet()));
    }

    private List<ModelObjectId> safeSelectedIds(final HierarchyNode.Kind kind) {
        try {
            final List<ModelObjectId> ids = selectionQuery.selectedIds(kind);
            return ids == null ? List.of() : ids;
        } catch (CubismServiceException | RuntimeException ignored) {
            return List.of();
        }
    }

    private static Set<String> collectDeformerSubtrees(final CubismModel model, final List<ModelObjectId> rootIds) {
        final List<Deformer> allDeformers;
        try {
            allDeformers = model.deformers().all();
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
        final Map<String, List<String>> childrenByParent = new HashMap<>();
        final Set<String> known = new HashSet<>();
        for (final Deformer d : allDeformers) {
            final String id = d.id().value();
            known.add(id);
            final Optional<DeformerId> parent = safeDeformerParent(d);
            parent.ifPresent(p -> childrenByParent
                    .computeIfAbsent(p.value(), ignored -> new ArrayList<>())
                    .add(id));
        }
        final Set<String> scope = new LinkedHashSet<>();
        final List<String> queue = new ArrayList<>();
        for (final ModelObjectId root : rootIds) {
            if (known.contains(root.value()) && scope.add(root.value())) {
                queue.add(root.value());
            }
        }
        for (int i = 0; i < queue.size(); i++) {
            for (final String child : childrenByParent.getOrDefault(queue.get(i), List.of())) {
                if (scope.add(child)) {
                    queue.add(child);
                }
            }
        }
        return scope;
    }

    private static Optional<DeformerId> safeDeformerParent(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(DeformerId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Map<String, Object> batchRow(
            final String artMeshId,
            final String topology,
            final QualityReport quality,
            final String status,
            final String error) {
        final var row = new LinkedHashMap<String, Object>();
        row.put("artMeshId", artMeshId);
        row.put("status", status);
        if (topology != null) {
            row.put("topology", topology);
        }
        if (quality != null) {
            row.put("vertexCount", quality.vertexCount());
            row.put("triangleCount", quality.triangleCount());
            row.put("outerBoundaryEdgeCount", quality.outerBoundaryEdgeCount());
            row.put("minInteriorAngleDeg", quality.minInteriorAngleDeg());
            row.put("passed", quality.passed());
        }
        if (error != null) {
            row.put("error", error);
        }
        return Collections.unmodifiableMap(row);
    }

    private static Map<String, Object> declarativeSuccessPayload(
            final SolvedTarget primary,
            final boolean dryRun,
            final boolean applied,
            final String transactionStatus,
            final String historyEntryId,
            final int processedCount,
            final int skippedCount,
            final int failedCount,
            final List<Map<String, Object>> resultRows) {
        final SolveResult solved = primary.solved();
        final QualityReport quality = solved.quality();
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("artMeshId", primary.drawable().id().value());
        out.put("dry_run", dryRun);
        out.put("applied", applied);
        out.put("transactionStatus", transactionStatus);
        out.put("historyEntryId", historyEntryId);
        out.put("topology", solved.recipe().topology().wireName());
        out.put("vertexCount", quality.vertexCount());
        out.put("triangleCount", quality.triangleCount());
        out.put("outerBoundaryEdgeCount", quality.outerBoundaryEdgeCount());
        out.put("minInteriorAngleDeg", quality.minInteriorAngleDeg());
        out.put("quality", quality.toMap());
        out.put("coordinateFrames", coordinateFramesMap(solved.context().frames()));
        out.put("processedCount", processedCount);
        out.put("skippedCount", skippedCount);
        out.put("failedCount", failedCount);
        out.put(
                "results",
                resultRows.size() <= MAX_REPORTED_MESH_ROWS
                        ? Collections.unmodifiableList(resultRows)
                        : Collections.unmodifiableList(resultRows.subList(0, MAX_REPORTED_MESH_ROWS)));
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> declarativeBatchEmptyPayload(
            final boolean dryRun, final int skippedCount, final List<Map<String, Object>> resultRows) {
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("dry_run", dryRun);
        out.put("applied", false);
        out.put("transactionStatus", dryRun ? TX_STATUS_DRY_RUN : AuthoringTransactionOutcome.NO_CHANGE.name());
        out.put("historyEntryId", null);
        out.put("processedCount", 0);
        out.put("skippedCount", skippedCount);
        out.put("failedCount", 0);
        out.put(
                "results",
                resultRows.size() <= MAX_REPORTED_MESH_ROWS
                        ? Collections.unmodifiableList(resultRows)
                        : Collections.unmodifiableList(resultRows.subList(0, MAX_REPORTED_MESH_ROWS)));
        return Collections.unmodifiableMap(out);
    }

    private record SelectionTargets(List<Drawable> drawables, List<String> ids) {}

    private record DeclarativeTargetSpec(Drawable drawable, DeclarativeMeshRecipe recipe) {}

    private record SolvedTarget(Drawable drawable, SolveResult solved) {}

    private static Map<String, Object> declarativeError(
            final String error,
            final String message,
            final String artMeshId,
            final boolean dryRun,
            final String transactionStatus,
            final Map<String, Object> quality) {
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", false);
        out.put("error", error);
        out.put("message", truncateMessage(message));
        out.put("artMeshId", artMeshId);
        out.put("dry_run", dryRun);
        out.put("applied", false);
        out.put("transactionStatus", transactionStatus);
        if (quality != null) {
            out.put("quality", quality);
        }
        return envelope(Collections.unmodifiableMap(out));
    }

    private static Map<String, Object> coordinateFramesMap(final CoordinateFrames frames) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("rasterWidth", frames.rasterWidth());
        map.put("rasterHeight", frames.rasterHeight());
        map.put("cropRect", rectMap(frames.cropRect()));
        map.put("tightAlphaRect", rectMap(frames.tightAlphaRect()));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> rectMap(final CropRect rect) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("x", rect.x());
        map.put("y", rect.y());
        map.put("width", rect.width());
        map.put("height", rect.height());
        return Collections.unmodifiableMap(map);
    }

    /**
     * Reads the stored base geometry every semantic write operates in.
     *
     * <p>The current keyform can be deformed or evaluated in another space, so a solver or UV
     * projection based on it would write positions into the wrong space. The stored source geometry
     * is the same base position space {@code replaceGeometry} writes.</p>
     */
    private static ArtMeshGeometry sourceGeometry(final Drawable drawable) {
        return drawable.authoringSnapshot().sourceGeometry();
    }

    private static String safeDrawableName(final Drawable drawable, final String fallback) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? fallback : name;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String truncateMessage(final String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        final String stripped = raw.strip();
        return stripped.length() <= MAX_MESSAGE_LENGTH ? stripped : stripped.substring(0, MAX_MESSAGE_LENGTH);
    }

    private Map<String, Object> replaceGeometry(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!REPLACE_GEOMETRY_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final List<Point2> positions = parsePoints(args.get("positions"));
            final boolean hasExplicitIndices =
                    args.containsKey("triangleIndices") && args.get("triangleIndices") != null;
            final boolean hasConstrainedEdges =
                    args.containsKey("constrainedEdges") && args.get("constrainedEdges") != null;
            final boolean hasPolylines = args.containsKey("polylines") && args.get("polylines") != null;
            final boolean hasDomainRings = args.containsKey("domainRings") && args.get("domainRings") != null;
            if (hasExplicitIndices && (hasConstrainedEdges || hasPolylines || hasDomainRings)) {
                throw new IllegalArgumentException(
                        "Cannot combine triangleIndices with constrainedEdges, polylines, or domainRings");
            }

            final var current = context.get();
            final CubismModel model = current.model();
            final Drawable drawable = model.drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshGeometry existing = sourceGeometry(drawable);
            final List<Point2> uvs;
            final boolean uvProjected;
            if (args.containsKey("uvs") && args.get("uvs") != null) {
                uvs = parsePoints(args.get("uvs"));
                if (uvs.size() != positions.size()) {
                    throw new IllegalArgumentException("uvs length must match positions length");
                }
                uvProjected = false;
            } else {
                uvs = projectUvsFromExisting(existing, positions);
                uvProjected = true;
            }
            final List<Integer> indices;
            final boolean autoTriangulated;
            final int constrainedEdgeCount;
            final int domainRingCount;
            if (hasExplicitIndices) {
                indices = parseIndices(args.get("triangleIndices"), positions.size());
                autoTriangulated = false;
                constrainedEdgeCount = 0;
                domainRingCount = 0;
            } else {
                final List<int[]> constraints = new ArrayList<>();
                if (hasConstrainedEdges) {
                    constraints.addAll(parseConstrainedEdges(args.get("constrainedEdges"), positions.size()));
                }
                if (hasPolylines) {
                    constraints.addAll(parsePolylinesAsEdges(args.get("polylines"), positions.size()));
                }
                final List<int[]> domainRings =
                        hasDomainRings ? parseDomainRings(args.get("domainRings"), positions.size()) : List.of();
                // Enforce every domain-ring boundary edge before domain clipping removes outside triangles.
                for (int[] ring : domainRings) {
                    for (int i = 0; i < ring.length; i++) {
                        constraints.add(new int[] {ring[i], ring[(i + 1) % ring.length]});
                    }
                }
                if (constraints.size() > MAX_CONSTRAINED_EDGES) {
                    throw new IllegalArgumentException(
                            "Total constrained edges exceed limit of " + MAX_CONSTRAINED_EDGES);
                }
                final ConstrainedDelaunay.Result triangulated =
                        ConstrainedDelaunay.triangulate(positions, constraints, null, domainRings);
                if (triangulated.triangleIndices().isEmpty()) {
                    throw new IllegalArgumentException("Points are collinear or degenerate and produced no triangles");
                }
                indices = triangulated.triangleIndices();
                autoTriangulated = true;
                constrainedEdgeCount = constraints.size();
                domainRingCount = domainRings.size();
            }
            final ArtMeshGeometry nextGeometry = new ArtMeshGeometry(positions, uvs, indices);
            drawable.replaceGeometry(nextGeometry);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("vertexCount", positions.size());
            out.put("triangleCount", indices.size() / TRIANGLE_STRIDE);
            out.put("uvProjected", uvProjected);
            out.put("autoTriangulated", autoTriangulated);
            out.put("constrainedEdgeCount", constrainedEdgeCount);
            out.put("domainRingCount", domainRingCount);
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> autoMesh(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!AUTO_MESH_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String preset = args.containsKey("preset")
                    ? McpDomainSupport.text(args.get("preset"), MAX_PRESET_LENGTH)
                    : PRESET_STANDARD;
            if (!SUPPORTED_PRESETS.contains(preset)) {
                throw new IllegalArgumentException("Unsupported preset: " + preset);
            }
            final NativeAutoMeshOptions resolvedOptions = resolveAutoMeshOptions(preset, args);
            final String algorithmId = args.get("algorithmId") == null
                    ? null
                    : McpDomainSupport.text(args.get("algorithmId"), MAX_ID_LENGTH);
            final boolean useRegisteredAlgorithm =
                    algorithmId != null && !AutoMeshAlgorithm.NATIVE_ALGORITHM_ID.equals(algorithmId);
            final AutoMeshAlgorithm registeredAlgorithm;
            final Map<String, String> algorithmParams;
            if (useRegisteredAlgorithm) {
                if (!autoMeshAlgorithms.isAvailable()) {
                    throw new UnsupportedOperationException("AutoMeshAlgorithmRegistry is unavailable");
                }
                registeredAlgorithm = autoMeshAlgorithms
                        .find(algorithmId)
                        .orElseThrow(() -> new NoSuchElementException("Unknown AutoMesh algorithm: " + algorithmId));
                if (registeredAlgorithm.isNative()) {
                    throw new IllegalArgumentException("Algorithm is native");
                }
                algorithmParams = resolveAlgorithmParameters(registeredAlgorithm, args.get("algorithmParameters"));
            } else {
                registeredAlgorithm = null;
                algorithmParams = Map.of();
            }

            final boolean applyToAll = Boolean.TRUE.equals(args.get("applyToAll"));
            final boolean includeDescendants = !Boolean.FALSE.equals(args.get("includeDescendantParts"));

            final var current = context.get();
            final CubismModel model = current.model();
            final List<Drawable> targets = resolveTargets(model, args, applyToAll, includeDescendants);
            if (targets.isEmpty()) {
                final var emptyOut = new LinkedHashMap<String, Object>();
                emptyOut.put("ok", true);
                emptyOut.put("preset", preset);
                emptyOut.put("options", optionsToMap(resolvedOptions));
                if (useRegisteredAlgorithm) {
                    emptyOut.put("algorithmId", algorithmId);
                }
                emptyOut.put("processedCount", 0);
                emptyOut.put("skippedCount", 0);
                emptyOut.put("meshesPreview", List.of());
                return envelope(emptyOut);
            }

            final boolean hasCustomOverrides = hasCustomAutoMeshOverrides(args);
            int processed = 0;
            int skipped = 0;
            final var preview = new ArrayList<Map<String, Object>>();
            final var transactions = cubism.authoringTransactions();
            final McpTexturePixelBatch textureBatch = useRegisteredAlgorithm ? new McpTexturePixelBatch(model) : null;
            for (int start = 0; start < targets.size(); start += AUTO_MESH_BATCH_SIZE) {
                final int end = Math.min(targets.size(), start + AUTO_MESH_BATCH_SIZE);
                final List<Drawable> batch = targets.subList(start, end);
                final int[] counts = new int[2];
                McpTransactionDomain.executeOrJoin(
                        transactions, AuthoringTransactionOptions.of("MCP Auto-Mesh Batch"), () -> {
                            for (Drawable drawable : batch) {
                                final boolean applied;
                                if (useRegisteredAlgorithm) {
                                    applied = runRegisteredAlgorithm(
                                            drawable, registeredAlgorithm, algorithmParams, textureBatch);
                                } else if (hasCustomOverrides) {
                                    applied = drawable.autoGenerateMesh(resolvedOptions);
                                } else {
                                    applied = drawable.autoGenerateMesh(preset);
                                }
                                if (!applied) {
                                    counts[1]++;
                                    continue;
                                }
                                final ArtMeshGeometry updated = drawable.geometry();
                                counts[0]++;
                                if (preview.size() < MAX_REPORTED_MESH_ROWS) {
                                    preview.add(Map.of(
                                            "artMeshId",
                                            drawable.id().value(),
                                            "vertexCount",
                                            updated.positions().size(),
                                            "triangleCount",
                                            updated.triangleIndices().size() / 3));
                                }
                            }
                            return null;
                        });
                processed += counts[0];
                skipped += counts[1];
            }
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("preset", preset);
            out.put("options", optionsToMap(resolvedOptions));
            if (useRegisteredAlgorithm) {
                out.put("algorithmId", algorithmId);
            }
            out.put("processedCount", processed);
            out.put("skippedCount", skipped);
            out.put("meshesPreview", preview);
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static boolean hasCustomAutoMeshOverrides(final Map<String, Object> args) {
        return args.containsKey("outerDensity")
                || args.containsKey("innerDensity")
                || args.containsKey("margin")
                || args.containsKey("innerMargin")
                || args.containsKey("minMargin")
                || args.containsKey("densityScale")
                || args.containsKey("minBoundsPt")
                || args.containsKey("thresholdAlpha");
    }

    private static NativeAutoMeshOptions resolveAutoMeshOptions(final String preset, final Map<String, Object> args) {
        final NativeAutoMeshOptions base = NativeAutoMeshOptions.forPreset(preset);
        final int outerDensity =
                parseOptionalInt(args.get("outerDensity"), base.outerDensity(), 1, 10000, "outerDensity");
        final int innerDensity =
                parseOptionalInt(args.get("innerDensity"), base.innerDensity(), 0, 10000, "innerDensity");
        final int margin = parseOptionalInt(args.get("margin"), base.margin(), 0, 10000, "margin");
        final int innerMargin = parseOptionalInt(args.get("innerMargin"), base.innerMargin(), 0, 10000, "innerMargin");
        final int minMargin = parseOptionalInt(args.get("minMargin"), base.minMargin(), 0, 10000, "minMargin");
        final float densityScale = (float)
                parseOptionalDouble(args.get("densityScale"), base.densityScale(), 0.0001, 1000.0, "densityScale");
        final int minBoundsPt = parseOptionalInt(args.get("minBoundsPt"), base.minBoundsPt(), 0, 10000, "minBoundsPt");
        final int thresholdAlpha =
                parseOptionalInt(args.get("thresholdAlpha"), base.thresholdAlpha(), 0, 255, "thresholdAlpha");
        return new NativeAutoMeshOptions(
                outerDensity, innerDensity, margin, innerMargin, minMargin, densityScale, minBoundsPt, thresholdAlpha);
    }

    private static Map<String, Object> optionsToMap(final NativeAutoMeshOptions options) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("outerDensity", options.outerDensity());
        map.put("innerDensity", options.innerDensity());
        map.put("margin", options.margin());
        map.put("innerMargin", options.innerMargin());
        map.put("minMargin", options.minMargin());
        map.put("densityScale", options.densityScale());
        map.put("minBoundsPt", options.minBoundsPt());
        map.put("thresholdAlpha", options.thresholdAlpha());
        return Collections.unmodifiableMap(map);
    }

    private Map<String, String> resolveAlgorithmParameters(
            final AutoMeshAlgorithm algorithm, final Object rawOverrides) {
        final var merged = new LinkedHashMap<String, String>(autoMeshAlgorithms.parameterValues(algorithm.id()));
        if (rawOverrides == null) {
            return Collections.unmodifiableMap(merged);
        }
        if (!(rawOverrides instanceof Map<?, ?> overrideMap)) {
            throw new IllegalArgumentException("algorithmParameters must be an object");
        }
        final var descriptors = new HashMap<String, AlgorithmParameterDescriptor>();
        for (final AlgorithmParameterDescriptor descriptor : algorithm.parameters()) {
            descriptors.put(descriptor.id(), descriptor);
        }
        for (final Map.Entry<?, ?> entry : overrideMap.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !descriptors.containsKey(key)) {
                throw new IllegalArgumentException("Unknown algorithm parameter: " + entry.getKey());
            }
            final String canonical = descriptors.get(key).canonicalize(String.valueOf(entry.getValue()));
            merged.put(key, canonical);
        }
        return Collections.unmodifiableMap(merged);
    }

    private static boolean runRegisteredAlgorithm(
            final Drawable drawable,
            final AutoMeshAlgorithm algorithm,
            final Map<String, String> params,
            final McpTexturePixelBatch textureBatch) {
        final ArtMeshGeometry sourceGeom = sourceGeometry(drawable);
        final AutoMeshRequest request =
                new AutoMeshRequest(drawable.id().value(), sourceGeom, textureBatch.pixelsOf(drawable), 1, params);
        final AutoMeshResult result;
        try {
            result = algorithm.compute().compute(request, new CancellationToken() {
                @Override
                public boolean isCancellationRequested() {
                    return false;
                }

                @Override
                public void checkCanceled() {}
            });
        } catch (AutoMeshComputeException failure) {
            throw new IllegalStateException("Algorithm compute failed: " + failure.getMessage(), failure);
        }
        if (result instanceof AutoMeshResult.Success success) {
            drawable.replaceGeometry(success.geometry());
            return true;
        }
        return false;
    }

    private Map<String, Object> resizeWithScale(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!RESIZE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final float scaleX = parseFiniteNonZeroFloat(args.get("scaleX"), "scaleX");
            final float scaleY = parseFiniteNonZeroFloat(args.get("scaleY"), "scaleY");
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            final Point2 anchor;
            if (args.containsKey("anchor") && args.get("anchor") != null) {
                if (!(args.get("anchor") instanceof Map<?, ?> anchorMap)) {
                    throw new IllegalArgumentException("anchor must be an object with x and y");
                }
                final float ax = parseFiniteFloat(anchorMap.get("x"), "anchor.x");
                final float ay = parseFiniteFloat(anchorMap.get("y"), "anchor.y");
                anchor = new Point2(ax, ay);
            } else {
                anchor = geometryCenter(drawable.geometry());
            }
            McpTransactionDomain.executeOrJoin(
                    cubism.authoringTransactions(), AuthoringTransactionOptions.of("MCP Resize ArtMesh"), () -> {
                        drawable.resizeWithScale(scaleX, scaleY, anchor);
                        return null;
                    });
            final ArtMeshGeometry updated = drawable.geometry();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("scaleX", scaleX);
            out.put("scaleY", scaleY);
            out.put("anchor", Map.of("x", anchor.x(), "y", anchor.y()));
            out.put("vertexCount", updated.positions().size());
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> shiftDrawOrders(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!SHIFT_DRAW_ORDERS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final CubismModel model = context.get().model();
            final List<DrawOrderShift> shifts = new ArrayList<>();
            final Map<String, Drawable> drawableById = new LinkedHashMap<>();
            for (final Drawable d : model.drawables().all()) {
                drawableById.put(d.id().value(), d);
            }
            if (args.containsKey("items")) {
                if (args.containsKey("delta")
                        || args.containsKey("drawOrder")
                        || args.containsKey("artMeshIds")
                        || args.containsKey("partIds")
                        || args.containsKey("applyToAll")) {
                    throw new IllegalArgumentException(
                            "items cannot be combined with batch delta/drawOrder or target filters");
                }
                if (!(args.get("items") instanceof List<?> items)
                        || items.isEmpty()
                        || items.size() > MAX_EXPLICIT_TARGETS) {
                    throw new IllegalArgumentException(
                            "items must contain between 1 and " + MAX_EXPLICIT_TARGETS + " entries");
                }
                for (final Object rawItem : items) {
                    if (!(rawItem instanceof Map<?, ?> item)) {
                        throw new IllegalArgumentException("Each item must be an object");
                    }
                    for (final Object k : item.keySet()) {
                        if (!(k instanceof String s) || !SHIFT_ITEM_ARGS.contains(s)) {
                            throw new IllegalArgumentException("Unexpected item field: " + k);
                        }
                    }
                    final String id = McpDomainSupport.text(item.get("artMeshId"), MAX_ID_LENGTH);
                    if (!drawableById.containsKey(id)) {
                        throw new NoSuchElementException("Unknown ArtMesh: " + id);
                    }
                    final boolean hasDelta = item.containsKey("delta");
                    final boolean hasAbs = item.containsKey("drawOrder");
                    if (hasDelta == hasAbs) {
                        throw new IllegalArgumentException("Each item must specify exactly one of delta or drawOrder");
                    }
                    if (hasDelta) {
                        shifts.add(
                                DrawOrderShift.relative(new ArtMeshId(id), parseExactInt(item.get("delta"), "delta")));
                    } else {
                        shifts.add(DrawOrderShift.absolute(
                                new ArtMeshId(id), parseExactInt(item.get("drawOrder"), "drawOrder")));
                    }
                }
            } else {
                final boolean hasDelta = args.containsKey("delta");
                final boolean hasAbs = args.containsKey("drawOrder");
                if (hasDelta == hasAbs) {
                    throw new IllegalArgumentException("Specify exactly one of delta or drawOrder");
                }
                final boolean applyToAll = Boolean.TRUE.equals(args.get("applyToAll"));
                final boolean includeDescendants = !Boolean.FALSE.equals(args.get("includeDescendantParts"));
                final List<Drawable> targets = resolveTargets(model, args, applyToAll, includeDescendants);
                final int value = hasDelta
                        ? parseExactInt(args.get("delta"), "delta")
                        : parseExactInt(args.get("drawOrder"), "drawOrder");
                for (final Drawable d : targets) {
                    shifts.add(
                            hasDelta ? DrawOrderShift.relative(d.id(), value) : DrawOrderShift.absolute(d.id(), value));
                }
            }

            final Map<String, Integer> before = new LinkedHashMap<>();
            for (final DrawOrderShift shift : shifts) {
                final String id = shift.artMeshId().value();
                before.put(id, drawableById.get(id).drawOrder());
            }
            model.shiftDrawOrders(shifts);

            int updatedCount = 0;
            int clampedCount = 0;
            final var preview = new ArrayList<Map<String, Object>>();
            for (final DrawOrderShift shift : shifts) {
                final String id = shift.artMeshId().value();
                final int orig = before.get(id);
                final int after = drawableById.get(id).drawOrder();
                if (orig != after) {
                    updatedCount++;
                }
                final long raw = shift.mode() == DrawOrderShift.Mode.RELATIVE_DELTA
                        ? (long) orig + shift.value()
                        : shift.value();
                if (raw < DrawOrderShift.MIN_DRAW_ORDER || raw > DrawOrderShift.MAX_DRAW_ORDER) {
                    clampedCount++;
                }
                if (preview.size() < MAX_REPORTED_MESH_ROWS) {
                    preview.add(Map.of("artMeshId", id, "beforeDrawOrder", orig, "afterDrawOrder", after));
                }
            }
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("updatedCount", updatedCount);
            out.put("clampedCount", clampedCount);
            out.put("meshesPreview", Collections.unmodifiableList(preview));
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> topologyOp(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!TOPOLOGY_OP_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            if (!TOPOLOGY_OPS.contains(operation)) {
                throw new IllegalArgumentException("Unsupported topology operation: " + operation);
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            final boolean applied =
                    switch (operation) {
                        case "fit_contour" -> drawable.fitMeshContour();
                        case "auto_connect" -> drawable.autoConnectMesh();
                        case "reset" -> drawable.resetMesh();
                        default -> throw new IllegalArgumentException("Unsupported topology operation: " + operation);
                    };
            final ArtMeshGeometry updated = drawable.geometry();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("operation", operation);
            out.put("artMeshId", artMeshId);
            out.put("applied", applied);
            out.put("vertexCount", updated.positions().size());
            out.put("triangleCount", updated.triangleIndices().size() / TRIANGLE_STRIDE);
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static Point2 geometryCenter(final ArtMeshGeometry geometry) {
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (final Point2 p : geometry.positions()) {
            if (p.x() < minX) minX = p.x();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.y() > maxY) maxY = p.y();
        }
        return new Point2((minX + maxX) * 0.5f, (minY + maxY) * 0.5f);
    }

    private static float parseFiniteFloat(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    private static float parseFiniteNonZeroFloat(final Object raw, final String name) {
        final float value = parseFiniteFloat(raw, name);
        if (value == 0.0f) {
            throw new IllegalArgumentException(name + " must be non-zero");
        }
        return value;
    }

    private static int parseExactInt(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    private static List<Drawable> resolveTargets(
            final CubismModel model,
            final Map<String, Object> args,
            final boolean applyToAll,
            final boolean includeDescendants) {
        final List<Drawable> all = model.drawables().all();
        if (applyToAll) {
            return all;
        }
        final var byId = new LinkedHashMap<String, Drawable>(all.size());
        for (Drawable d : all) {
            byId.put(d.id().value(), d);
        }
        final var selected = new LinkedHashMap<String, Drawable>();
        if (args.containsKey("artMeshIds")) {
            for (String id : parseStringList(args.get("artMeshIds"), MAX_EXPLICIT_TARGETS)) {
                final Drawable d = byId.get(id);
                if (d == null) {
                    throw new NoSuchElementException("Unknown ArtMesh: " + id);
                }
                selected.put(id, d);
            }
        }
        if (args.containsKey("partIds")) {
            final List<String> rootPartIds = parseStringList(args.get("partIds"), MAX_EXPLICIT_TARGETS);
            final Set<String> targetParts = collectPartScope(model, rootPartIds, includeDescendants);
            for (Drawable d : all) {
                final String partId = d.parentPartId().map(p -> p.value()).orElse(null);
                if (partId != null && targetParts.contains(partId)) {
                    selected.put(d.id().value(), d);
                }
            }
        }
        if (selected.isEmpty() && !args.containsKey("artMeshIds") && !args.containsKey("partIds")) {
            throw new IllegalArgumentException("Specify artMeshIds, partIds, or applyToAll=true");
        }
        return List.copyOf(selected.values());
    }

    private static Set<String> collectPartScope(
            final CubismModel model, final List<String> rootPartIds, final boolean includeDescendants) {
        final var childrenByParent = new HashMap<String, List<String>>();
        final var knownParts = new HashSet<String>();
        for (Part part : model.parts().all()) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parent -> childrenByParent
                            .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        final var scope = new LinkedHashSet<String>();
        final var queue = new ArrayList<String>();
        for (String id : rootPartIds) {
            if (!knownParts.contains(id)) {
                throw new NoSuchElementException("Unknown Part: " + id);
            }
            if (scope.add(id)) {
                queue.add(id);
            }
        }
        if (includeDescendants) {
            for (int i = 0; i < queue.size(); i++) {
                final String current = queue.get(i);
                for (String child : childrenByParent.getOrDefault(current, List.of())) {
                    if (scope.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        return scope;
    }

    /** Fits an affine (x, y) -> (u, v) mapping from three non-collinear source vertices. */
    static List<Point2> projectUvsFromExisting(final ArtMeshGeometry existing, final List<Point2> targetPositions) {
        final McpArtMeshTextureInspector.Affine2x3 canvasToUv = McpArtMeshTextureInspector.fitCanvasToUv(existing);
        final var result = new ArrayList<Point2>(targetPositions.size());
        for (Point2 p : targetPositions) {
            result.add(canvasToUv.map(p.x(), p.y()));
        }
        return Collections.unmodifiableList(result);
    }

    private static List<Point2> parsePoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < MIN_VERTICES || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("positions must contain between 3 and 4096 points");
        }
        final var points = new ArrayList<Point2>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Point must be an object with x and y");
            }
            final Object rx = map.get("x");
            final Object ry = map.get("y");
            if (!(rx instanceof Number nx) || !(ry instanceof Number ny)) {
                throw new IllegalArgumentException("Point coordinates must be finite numbers");
            }
            final float x = nx.floatValue();
            final float y = ny.floatValue();
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
            points.add(new Point2(x, y));
        }
        return points;
    }

    private static List<Integer> parseIndices(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list)
                || list.isEmpty()
                || list.size() > MAX_TRIANGLES_INDICES
                || list.size() % TRIANGLE_STRIDE != 0) {
            throw new IllegalArgumentException("triangleIndices must be a non-empty multiple of 3");
        }
        final var indices = new ArrayList<Integer>(list.size());
        for (Object item : list) {
            indices.add(parseVertexIndex(item, vertexCount, "Triangle index"));
        }
        return indices;
    }

    private static List<int[]> parseConstrainedEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CONSTRAINED_EDGES) {
            throw new IllegalArgumentException("constrainedEdges must be a list of [u, v] index pairs");
        }
        final var edges = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> pair) || pair.size() != EDGE_ENDPOINT_COUNT) {
                throw new IllegalArgumentException("Each constrained edge must contain exactly 2 vertex indices");
            }
            final int u = parseVertexIndex(pair.get(0), vertexCount, "Constrained edge index");
            final int v = parseVertexIndex(pair.get(1), vertexCount, "Constrained edge index");
            if (u == v) {
                throw new IllegalArgumentException("Constrained edge endpoints must be distinct");
            }
            edges.add(new int[] {u, v});
        }
        return edges;
    }

    private static List<int[]> parsePolylinesAsEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_POLYLINES) {
            throw new IllegalArgumentException("polylines must be a list of vertex index chains");
        }
        final var edges = new ArrayList<int[]>();
        for (Object item : list) {
            if (!(item instanceof List<?> chain)
                    || chain.size() < MIN_POLYLINE_VERTICES
                    || chain.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each polyline must contain at least 2 vertex indices");
            }
            int prev = parseVertexIndex(chain.get(0), vertexCount, "Polyline index");
            for (int i = 1; i < chain.size(); i++) {
                final int cur = parseVertexIndex(chain.get(i), vertexCount, "Polyline index");
                if (cur == prev) {
                    throw new IllegalArgumentException("Consecutive polyline indices must be distinct");
                }
                edges.add(new int[] {prev, cur});
                prev = cur;
            }
        }
        return edges;
    }

    private static List<int[]> parseDomainRings(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_DOMAIN_RINGS) {
            throw new IllegalArgumentException("domainRings must be a list of closed vertex index loops");
        }
        final var rings = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> loop) || loop.size() < MIN_RING_VERTICES || loop.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each domainRing must contain at least 3 vertex indices");
            }
            final int[] ring = new int[loop.size()];
            for (int i = 0; i < loop.size(); i++) {
                ring[i] = parseVertexIndex(loop.get(i), vertexCount, "Domain ring index");
            }
            for (int i = 0; i < ring.length; i++) {
                if (ring[i] == ring[(i + 1) % ring.length]) {
                    throw new IllegalArgumentException("Consecutive domainRing indices must be distinct");
                }
            }
            rings.add(ring);
        }
        return rings;
    }

    private static int parseVertexIndex(final Object raw, final int vertexCount, final String label) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        final int idx;
        try {
            idx = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(label + " must be an exact integer", failure);
        }
        if (idx < 0 || idx >= vertexCount) {
            throw new IllegalArgumentException(label + " out of bounds: " + idx);
        }
        return idx;
    }

    private static int parseOptionalInt(
            final Object raw, final int defaultValue, final int min, final int max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        final int value;
        try {
            value = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static boolean parseOptionalBoolean(final Object raw, final boolean defaultValue, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    private static double parseOptionalDouble(
            final Object raw, final double defaultValue, final double min, final double max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final double value = n.doubleValue();
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static Map<String, Object> imageEnvelope(final Map<String, Object> output, final String pngBase64) {
        return multiImageEnvelope(output, pngBase64 == null ? List.of() : List.of(pngBase64));
    }

    private static Map<String, Object> multiImageEnvelope(
            final Map<String, Object> output, final List<String> pngBase64List) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final var content = new ArrayList<Map<String, Object>>(1 + pngBase64List.size());
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        for (final String png : pngBase64List) {
            if (png != null) {
                content.add(Map.of("type", "image", "mimeType", "image/png", "data", png));
            }
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private static List<String> parseStringList(final Object raw, final int maxItems) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > maxItems) {
            throw new IllegalArgumentException("Expected non-empty string list");
        }
        final var result = new ArrayList<String>(list.size());
        for (Object item : list) {
            result.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return result;
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }

    private static Map<String, Object> inspectTextureDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put(
                "maxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION));
        props.put(
                "paddingPixels",
                Map.of("type", "integer", "minimum", 0, "maximum", McpArtMeshTextureInspector.MAX_PADDING_PIXELS));
        props.put("fullTexture", Map.of("type", "boolean"));
        props.put("overlayMesh", Map.of("type", "boolean"));
        props.put("includeContours", Map.of("type", "boolean"));
        props.put(
                "alphaThreshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD));
        props.put(
                "contourTolerancePx",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);

        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var bounds = object(Map.of(
                "minX",
                Map.of("type", "number"),
                "minY",
                Map.of("type", "number"),
                "maxX",
                Map.of("type", "number"),
                "maxY",
                Map.of("type", "number")));
        final var nullableBounds = Map.of("oneOf", List.of(bounds, Map.of("type", "null")));
        final var affine = array(Map.of("type", "number"), AFFINE_ELEMENTS, AFFINE_ELEMENTS);
        final var crop = object(Map.of(
                "x",
                Map.of("type", "integer", "minimum", 0),
                "y",
                Map.of("type", "integer", "minimum", 0),
                "width",
                Map.of("type", "integer", "minimum", 1),
                "height",
                Map.of("type", "integer", "minimum", 1)));
        final var transforms = object(Map.of(
                "imagePixelToCanvas",
                affine,
                "canvasToImagePixel",
                affine,
                "canvasToUv",
                affine,
                "uvToCanvas",
                affine));
        final var currentMesh = object(Map.of(
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var contour = object(Map.of(
                "kind",
                Map.of("enum", List.of("outer", "hole")),
                "canvasPoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS),
                "imagePoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS)));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("textureWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("textureHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("crop", crop);
        okFields.put("scale", Map.of("type", "number"));
        okFields.put("overlayMesh", Map.of("type", "boolean"));
        okFields.put("meshBoundsCanvas", bounds);
        okFields.put("opaqueBoundsCanvas", nullableBounds);
        okFields.put("opaqueBoundsImage", nullableBounds);
        okFields.put("transforms", transforms);
        okFields.put("currentMesh", currentMesh);
        okFields.put("contours", array(contour, 0, McpArtMeshTextureInspector.MAX_CONTOURS));

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                INSPECT_TEXTURE,
                "title",
                "Inspect ArtMesh texture, coordinates, and alpha contours",
                "description",
                "Returns the ArtMesh's cropped PNG texture (optional wireframe overlay via overlayMesh=true), exact 2x3 coordinate affines (imagePixelToCanvas, canvasToImagePixel, canvasToUv, uvToCanvas), opaque bounds, and simplified alpha-silhouette contours in canvas and image pixel space for custom vertex and edge placement.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> inspectSilhouetteDefinition() {
        final var idSchema = Map.<String, Object>of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH);
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", idSchema);
        props.put("artMeshIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("partIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("useSelection", Map.of("type", "boolean"));
        props.put(
                "alphaThreshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD));
        props.put(
                "paddingPixels",
                Map.of("type", "integer", "minimum", 0, "maximum", McpSilhouetteRenderer.MAX_SILHOUETTE_PADDING_PX));
        props.put(
                "maxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpSilhouetteRenderer.MIN_SILHOUETTE_DIM,
                        "maximum",
                        McpSilhouetteRenderer.MAX_SILHOUETTE_DIM));
        props.put("maxImages", Map.of("type", "integer", "minimum", 0, "maximum", MAX_SILHOUETTE_BATCH_IMAGES));
        props.put("includeBodyOverview", Map.of("type", "boolean"));
        props.put(
                "bodyOverviewMaxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpSilhouetteRenderer.MIN_BODY_OVERVIEW_DIM,
                        "maximum",
                        McpSilhouetteRenderer.MAX_BODY_OVERVIEW_DIM));
        props.put("overlayCurrentMesh", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);

        final var rectSchema = rectSchema();
        final var uvPointSchema = object(Map.of("u", Map.of("type", "number"), "v", Map.of("type", "number")));
        final var currentMesh = object(Map.of(
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var normBounds = object(Map.of(
                "minX",
                Map.of("type", "number"),
                "minY",
                Map.of("type", "number"),
                "maxX",
                Map.of("type", "number"),
                "maxY",
                Map.of("type", "number")));
        final var nullableNormBounds = Map.of("oneOf", List.of(normBounds, Map.of("type", "null")));
        final var nullablePosInt =
                Map.of("oneOf", List.of(Map.of("type", "integer", "minimum", 1), Map.of("type", "null")));
        final var nullableNonNegInt =
                Map.of("oneOf", List.of(Map.of("type", "integer", "minimum", 0), Map.of("type", "null")));

        final var silhouetteFields = new LinkedHashMap<String, Object>();
        silhouetteFields.put("rasterWidth", Map.of("type", "integer", "minimum", 1));
        silhouetteFields.put("rasterHeight", Map.of("type", "integer", "minimum", 1));
        silhouetteFields.put("cropRect", rectSchema);
        silhouetteFields.put("tightAlphaRect", rectSchema);
        silhouetteFields.put("cropAspectRatio", Map.of("type", "number"));
        silhouetteFields.put("opaquePixelCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("opaqueAreaRatio", Map.of("type", "number"));
        silhouetteFields.put("opaqueAreaRatioInCrop", Map.of("type", "number"));
        silhouetteFields.put("centroidCropUv", uvPointSchema);
        silhouetteFields.put("poleOfInaccessibilityCropUv", uvPointSchema);
        silhouetteFields.put("solidity", Map.of("type", "number"));
        silhouetteFields.put("elongationRatio", Map.of("type", "number"));
        silhouetteFields.put("principalAngleDeg", Map.of("type", "number"));
        silhouetteFields.put("estimatedPeakCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("estimatedValleyCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("radialModulationRatio", Map.of("type", "number"));
        silhouetteFields.put("skeletonLengthPx", Map.of("type", "number"));
        silhouetteFields.put("meanHalfWidthPx", Map.of("type", "number"));
        silhouetteFields.put("maxHalfWidthPx", Map.of("type", "number"));
        silhouetteFields.put("lengthToWidthRatio", Map.of("type", "number"));
        silhouetteFields.put("shapeHint", Map.of("type", "string", "minLength", 1));
        silhouetteFields.put(
                "suggestedTopology",
                Map.of(
                        "type",
                        "string",
                        "enum",
                        List.of(
                                "concentric_radial",
                                "medial_axis_strip",
                                "contour_offset_grid",
                                "feature_anchored_patch")));
        silhouetteFields.put("recommendedRecipe", DeclarativeMeshRecipe.jsonSchema());
        final var silhouetteObj = object(silhouetteFields);
        final var framesObj = coordinateFramesSchema();

        final var targetRowFields = new LinkedHashMap<String, Object>();
        targetRowFields.put("artMeshId", idSchema);
        targetRowFields.put("artMeshName", idSchema);
        targetRowFields.put("currentMesh", currentMesh);
        targetRowFields.put("imageIndex", nullableNonNegInt);
        targetRowFields.put("imageWidth", nullablePosInt);
        targetRowFields.put("imageHeight", nullablePosInt);
        targetRowFields.put("coordinateFrames", framesObj);
        targetRowFields.put("silhouette", silhouetteObj);

        final var skippedRow = object(Map.of(
                "artMeshId",
                idSchema,
                "reason",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_MESSAGE_LENGTH)));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", idSchema);
        okFields.put("artMeshName", idSchema);
        okFields.put("selectionResolved", Map.of("type", "boolean"));
        okFields.put("selectedArtMeshIds", array(idSchema, 0, MAX_EXPLICIT_TARGETS));
        okFields.put("currentMesh", currentMesh);
        okFields.put("imageWidth", nullablePosInt);
        okFields.put("imageHeight", nullablePosInt);
        okFields.put("bodyOverviewIncluded", Map.of("type", "boolean"));
        okFields.put("bodyLocationNormalized", nullableNormBounds);
        okFields.put("coordinateFrames", framesObj);
        okFields.put("silhouette", silhouetteObj);
        okFields.put("totalTargetCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("inspectedCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("truncated", Map.of("type", "boolean"));
        okFields.put("targets", array(object(targetRowFields), 1, MAX_EXPLICIT_TARGETS));
        okFields.put("skipped", array(skippedRow, 0, MAX_EXPLICIT_TARGETS));

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                INSPECT_SILHOUETTE,
                "title",
                "Inspect ArtMesh silhouette(s) and intrinsic geometry for declarative meshing",
                "description",
                "Inspects one or many ArtMeshes (explicit artMeshId/artMeshIds, partIds, applyToAll=true, or active Editor selection including selected ArtMeshes, Parts, and Deformers when omitted/useSelection=true). Returns cropped HD PNGs (capped by maxImages), optional full-body locating thumbnail with red highlight boxes (includeBodyOverview=true), and per-mesh intrinsic statistics with starter Schema v1 recipes.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> applyDeclarativeDefinition() {
        final var idSchema = Map.<String, Object>of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH);
        final var recipeSchema = DeclarativeMeshRecipe.jsonSchema();
        final var itemProps = new LinkedHashMap<String, Object>();
        itemProps.put("artMeshId", idSchema);
        itemProps.put("recipe", recipeSchema);
        final var itemSchema = object(itemProps, List.of("artMeshId"));

        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", idSchema);
        props.put("recipe", recipeSchema);
        props.put("items", array(itemSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("artMeshIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("partIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("useSelection", Map.of("type", "boolean"));
        props.put(
                "outer_margin_px",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_OUTER_MARGIN_PX,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_OUTER_MARGIN_PX));
        props.put(
                "alpha_threshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD));
        props.put(
                "max_vertices",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_MAX_VERTICES,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_MAX_VERTICES));
        props.put("skipUnavailable", Map.of("type", "boolean"));
        props.put("dry_run", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);

        final var topologyEnum = Map.<String, Object>of(
                "type",
                "string",
                "enum",
                List.of("concentric_radial", "medial_axis_strip", "contour_offset_grid", "feature_anchored_patch"));
        final var qualitySchema = qualityReportSchema();
        final var rowProps = new LinkedHashMap<String, Object>();
        rowProps.put("artMeshId", idSchema);
        rowProps.put("status", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        rowProps.put("topology", topologyEnum);
        rowProps.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("minInteriorAngleDeg", Map.of("type", "number"));
        rowProps.put("passed", Map.of("type", "boolean"));
        rowProps.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        final var rowSchema = object(rowProps, List.of("artMeshId", "status"));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", idSchema);
        okFields.put("dry_run", Map.of("type", "boolean"));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("transactionStatus", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        okFields.put("historyEntryId", nullableString());
        okFields.put("topology", topologyEnum);
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 3));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 3));
        okFields.put("minInteriorAngleDeg", Map.of("type", "number"));
        okFields.put("quality", qualitySchema);
        okFields.put("coordinateFrames", coordinateFramesSchema());
        okFields.put("processedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("failedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("results", array(rowSchema, 0, MAX_REPORTED_MESH_ROWS));

        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("message", Map.of("type", "string", "maxLength", MAX_MESSAGE_LENGTH));
        errFields.put("artMeshId", idSchema);
        errFields.put("dry_run", Map.of("type", "boolean"));
        errFields.put("applied", Map.of("type", "boolean"));
        errFields.put("transactionStatus", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("quality", qualitySchema);

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(
                                okFields,
                                List.of(
                                        "ok",
                                        "dry_run",
                                        "applied",
                                        "transactionStatus",
                                        "historyEntryId",
                                        "processedCount",
                                        "skippedCount",
                                        "failedCount",
                                        "results")),
                        object(errFields, List.of("ok", "error"))));
        return Map.of(
                "name",
                APPLY_DECLARATIVE,
                "title",
                "Apply declarative semantic ArtMesh topology (single, selection, batch, or all)",
                "description",
                "Solves Schema v1 declarative topology recipes (concentric_radial, medial_axis_strip, contour_offset_grid, feature_anchored_patch) in-process with outward anti-clipping margin, CDT valley clipping, and manifold quality gating. Supports single artMeshId, custom per-mesh items[], current Editor selection (useSelection=true, expanding selected ArtMeshes, Parts, and Deformers), artMeshIds, partIds, or applyToAll=true. Omit recipe to auto-derive each mesh's intrinsic semantic topology from its alpha silhouette. Set dry_run=true to preview without mutating; commits inside Undoable Editor transactions when dry_run=false.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> rectSchema() {
        return object(Map.of(
                "x",
                Map.of("type", "integer", "minimum", 0),
                "y",
                Map.of("type", "integer", "minimum", 0),
                "width",
                Map.of("type", "integer", "minimum", 1),
                "height",
                Map.of("type", "integer", "minimum", 1)));
    }

    private static Map<String, Object> coordinateFramesSchema() {
        final var rect = rectSchema();
        final var fields = new LinkedHashMap<String, Object>();
        fields.put("rasterWidth", Map.of("type", "integer", "minimum", 1));
        fields.put("rasterHeight", Map.of("type", "integer", "minimum", 1));
        fields.put("cropRect", rect);
        fields.put("tightAlphaRect", rect);
        return object(fields);
    }

    private static Map<String, Object> qualityReportSchema() {
        final var fields = new LinkedHashMap<String, Object>();
        fields.put("passed", Map.of("type", "boolean"));
        fields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        fields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 0));
        fields.put("orphanVertexCount", Map.of("type", "integer", "minimum", 0));
        fields.put("degenerateTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("flippedTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("consistentCcwWinding", Map.of("type", "boolean"));
        fields.put("nonManifoldEdgeCount", Map.of("type", "integer", "minimum", 0));
        fields.put("duplicateTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("selfIntersectingTrianglePairs", Map.of("type", "integer", "minimum", 0));
        fields.put("uvBoundsValid", Map.of("type", "boolean"));
        fields.put("minInteriorAngleDeg", Map.of("type", "number"));
        fields.put("maxInteriorAngleDeg", Map.of("type", "number"));
        fields.put("meanMinAngleDeg", Map.of("type", "number"));
        fields.put("opaqueCoverageRatio", Map.of("type", "number"));
        fields.put("violations", array(Map.of("type", "string"), 0, MAX_VIOLATION_ITEMS));
        return object(fields);
    }

    private static Map<String, Object> replaceGeometryDefinition() {
        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var nonNegInt = Map.<String, Object>of("type", "integer", "minimum", 0);
        final var edgePair = array(nonNegInt, EDGE_ENDPOINT_COUNT, EDGE_ENDPOINT_COUNT);
        final var polyline = array(nonNegInt, MIN_POLYLINE_VERTICES, MAX_VERTICES);
        final var ring = array(nonNegInt, MIN_RING_VERTICES, MAX_VERTICES);
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("positions", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("uvs", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("triangleIndices", array(nonNegInt, MIN_VERTICES, MAX_TRIANGLES_INDICES));
        props.put("constrainedEdges", array(edgePair, 0, MAX_CONSTRAINED_EDGES));
        props.put("polylines", array(polyline, 0, MAX_POLYLINES));
        props.put("domainRings", array(ring, 0, MAX_DOMAIN_RINGS));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "positions"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("uvProjected", Map.of("type", "boolean"));
        okFields.put("autoTriangulated", Map.of("type", "boolean"));
        okFields.put("constrainedEdgeCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("domainRingCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                REPLACE_GEOMETRY,
                "title",
                "Replace existing ArtMesh geometry (LLM self-meshing)",
                "description",
                "Replace an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step. Omit uvs to project UVs automatically from the existing mesh's affine transform. Omit triangleIndices to run Constrained Delaunay Triangulation automatically, optionally enforcing constrainedEdges ([u,v] pairs), polylines (ordered vertex chains), and domainRings (closed outer/hole boundary loops that clip outside triangles).",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> autoMeshDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0));
        props.put("margin", Map.of("type", "integer", "minimum", 0));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0));
        props.put("densityScale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        props.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("algorithmParameters", Map.of("type", "object"));
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var meshRow = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var optionsOut = object(
                properties(
                        entry("outerDensity", Map.of("type", "integer", "minimum", 1)),
                        entry("innerDensity", Map.of("type", "integer", "minimum", 0)),
                        entry("margin", Map.of("type", "integer", "minimum", 0)),
                        entry("innerMargin", Map.of("type", "integer", "minimum", 0)),
                        entry("minMargin", Map.of("type", "integer", "minimum", 0)),
                        entry("densityScale", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("minBoundsPt", Map.of("type", "integer", "minimum", 0)),
                        entry("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255))),
                List.of(
                        "outerDensity",
                        "innerDensity",
                        "margin",
                        "innerMargin",
                        "minMargin",
                        "densityScale",
                        "minBoundsPt",
                        "thresholdAlpha"));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        okFields.put("options", optionsOut);
        okFields.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("processedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("meshesPreview", array(meshRow, 0, MAX_REPORTED_MESH_ROWS));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(
                                okFields,
                                List.of("ok", "preset", "options", "processedCount", "skippedCount", "meshesPreview")),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                AUTO_MESH,
                "title",
                "Run native Cubism Auto-Mesh generator or registered algorithm in batch",
                "description",
                "Invoke Cubism's native texture-contour Auto-Mesh generator (with preset and optional 8-field MeshGenerateSetting overrides) or a registered AutoMeshAlgorithm for specified artMeshIds, partIds, or all ArtMeshes.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> resizeWithScaleDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("scaleX", Map.of("type", "number"));
        props.put("scaleY", Map.of("type", "number"));
        props.put("anchor", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "scaleX", "scaleY"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("scaleX", Map.of("type", "number"));
        okFields.put("scaleY", Map.of("type", "number"));
        okFields.put("anchor", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                RESIZE_WITH_SCALE,
                "title",
                "Resize ArtMesh source and keyforms with scale",
                "description",
                "Scales an ArtMesh's source geometry and all stored keyforms around an anchor point (defaulting to the mesh bounding-box center) in one Undo group.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> shiftDrawOrdersDefinition() {
        final var itemProps = new LinkedHashMap<String, Object>();
        itemProps.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        itemProps.put("delta", Map.of("type", "integer"));
        itemProps.put("drawOrder", Map.of("type", "integer"));
        final var props = new LinkedHashMap<String, Object>();
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("delta", Map.of("type", "integer"));
        props.put("drawOrder", Map.of("type", "integer"));
        props.put(
                "items",
                array(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                itemProps,
                                "required",
                                List.of("artMeshId"),
                                "additionalProperties",
                                false),
                        1,
                        MAX_EXPLICIT_TARGETS));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var row = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "beforeDrawOrder",
                Map.of("type", "integer", "minimum", 0, "maximum", 1000),
                "afterDrawOrder",
                Map.of("type", "integer", "minimum", 0, "maximum", 1000)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("updatedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("clampedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("meshesPreview", array(row, 0, MAX_REPORTED_MESH_ROWS));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SHIFT_DRAW_ORDERS,
                "title",
                "Batch shift ArtMesh draw orders",
                "description",
                "Applies relative delta or absolute draw-order shifts clamped to [0, 1000] across explicit artMeshIds, partIds subtrees, all model ArtMeshes, or per-mesh items in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> topologyOpDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("operation", Map.of("enum", TOPOLOGY_OPS));
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("operation", "artMeshId"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", TOPOLOGY_OPS));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                TOPOLOGY_OP,
                "title",
                "Run target-addressed ArtMesh topology operation",
                "description",
                "Runs fit_contour, auto_connect triangulation, or reset on a specific artMeshId without requiring UI selection.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static final Set<String> GET_EXTENSIONS_ARGS = Set.of("artMeshId");
    private static final Set<String> SET_SMOOTHING_ARGS = Set.of("artMeshId", "enabled", "divisions", "useEdgeRefine");
    private static final Set<String> SET_MESH_LOCK_ARGS = Set.of("artMeshId", "meshLocked");
    private static final Set<String> SET_STORED_AUTO_MESH_OPTIONS_ARGS = Set.of(
            "artMeshId",
            "preset",
            "outerDensity",
            "innerDensity",
            "margin",
            "innerMargin",
            "minMargin",
            "densityScale",
            "minBoundsPt",
            "thresholdAlpha");
    private static final Set<String> APPLY_AUTO_MESH_PRESET_ARGS = Set.of("artMeshId", "presetName");

    private Map<String, Object> getExtensions(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!GET_EXTENSIONS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshSmoothingSettings smoothing = drawable.smoothing();
            final boolean meshLocked = drawable.meshLocked();
            final boolean objectLocked = drawable.locked();
            final NativeAutoMeshOptions storedOptions = drawable.storedAutoMeshOptions();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("smoothing", smoothingToMap(smoothing));
            out.put("meshLocked", meshLocked);
            out.put("objectLocked", objectLocked);
            out.put("storedAutoMeshOptions", optionsToMap(storedOptions));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> setSmoothing(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_SMOOTHING_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            if (!(args.get("enabled") instanceof Boolean enabled)) {
                throw new IllegalArgumentException("enabled must be a boolean");
            }
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshSmoothingSettings current = drawable.smoothing();
            final int divisions = parseOptionalInt(
                    args.get("divisions"), current.divisions(), 1, ArtMeshSmoothingSettings.MAX_DIVISIONS, "divisions");
            final boolean useEdgeRefine =
                    parseOptionalBoolean(args.get("useEdgeRefine"), current.useEdgeRefine(), "useEdgeRefine");
            final ArtMeshSmoothingSettings updated = new ArtMeshSmoothingSettings(enabled, divisions, useEdgeRefine);
            drawable.setSmoothing(updated);
            final ArtMeshSmoothingSettings after = drawable.smoothing();
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("smoothing", smoothingToMap(after));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> setMeshLock(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_MESH_LOCK_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            if (!(args.get("meshLocked") instanceof Boolean meshLocked)) {
                throw new IllegalArgumentException("meshLocked must be a boolean");
            }
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            drawable.setMeshLocked(meshLocked);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("meshLocked", drawable.meshLocked());
            out.put("objectLocked", drawable.locked());
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> setStoredAutoMeshOptions(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!SET_STORED_AUTO_MESH_OPTIONS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
            final NativeAutoMeshOptions base = args.get("preset") != null
                    ? NativeAutoMeshOptions.forPreset(McpDomainSupport.text(args.get("preset"), MAX_PRESET_LENGTH))
                    : drawable.storedAutoMeshOptions();
            final int outerDensity =
                    parseOptionalInt(args.get("outerDensity"), base.outerDensity(), 1, 10000, "outerDensity");
            final int innerDensity =
                    parseOptionalInt(args.get("innerDensity"), base.innerDensity(), 0, 10000, "innerDensity");
            final int margin = parseOptionalInt(args.get("margin"), base.margin(), 0, 10000, "margin");
            final int innerMargin =
                    parseOptionalInt(args.get("innerMargin"), base.innerMargin(), 0, 10000, "innerMargin");
            final int minMargin = parseOptionalInt(args.get("minMargin"), base.minMargin(), 0, 10000, "minMargin");
            final float densityScale = (float)
                    parseOptionalDouble(args.get("densityScale"), base.densityScale(), 0.0001, 1000.0, "densityScale");
            final int minBoundsPt =
                    parseOptionalInt(args.get("minBoundsPt"), base.minBoundsPt(), 0, 10000, "minBoundsPt");
            final int thresholdAlpha =
                    parseOptionalInt(args.get("thresholdAlpha"), base.thresholdAlpha(), 0, 255, "thresholdAlpha");
            final NativeAutoMeshOptions updated = new NativeAutoMeshOptions(
                    outerDensity,
                    innerDensity,
                    margin,
                    innerMargin,
                    minMargin,
                    densityScale,
                    minBoundsPt,
                    thresholdAlpha);
            drawable.setStoredAutoMeshOptions(updated);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("options", optionsToMap(drawable.storedAutoMeshOptions()));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> listAutoMeshPresets(final Map<String, Object> args) {
        try {
            if (!args.isEmpty()) {
                throw new IllegalArgumentException(
                        "Unexpected argument: " + args.keySet().iterator().next());
            }
            final AutoMeshPresetCatalog catalog = context.get().model().autoMeshPresets();
            final List<AutoMeshPreset> defaults = catalog.defaultPresets();
            final List<AutoMeshPreset> users = catalog.userPresets();
            final var defaultRows = new ArrayList<Map<String, Object>>(defaults.size());
            for (AutoMeshPreset preset : defaults) {
                defaultRows.add(presetToMap(preset));
            }
            final var userRows = new ArrayList<Map<String, Object>>(users.size());
            for (AutoMeshPreset preset : users) {
                userRows.add(presetToMap(preset));
            }
            final var allRows = new ArrayList<Map<String, Object>>(defaultRows.size() + userRows.size());
            allRows.addAll(defaultRows);
            allRows.addAll(userRows);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("defaultPresets", Collections.unmodifiableList(defaultRows));
            out.put("userPresets", Collections.unmodifiableList(userRows));
            out.put("presets", Collections.unmodifiableList(allRows));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> applyAutoMeshPreset(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!APPLY_AUTO_MESH_PRESET_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final String presetName = McpDomainSupport.text(args.get("presetName"), MAX_ID_LENGTH);
            final CubismModel model = context.get().model();
            final Drawable drawable = model.drawables().find(new ArtMeshId(artMeshId));
            model.autoMeshPresets().applyTo(drawable, presetName);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("presetName", presetName);
            out.put("options", optionsToMap(drawable.storedAutoMeshOptions()));
            return envelope(out);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static Map<String, Object> smoothingToMap(final ArtMeshSmoothingSettings smoothing) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("enabled", smoothing.enabled());
        map.put("divisions", smoothing.divisions());
        map.put("useEdgeRefine", smoothing.useEdgeRefine());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> presetToMap(final AutoMeshPreset preset) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("name", preset.name());
        map.put("builtIn", preset.builtIn());
        map.put("options", optionsToMap(preset.options()));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> smoothingSchema() {
        return object(Map.of(
                "enabled",
                Map.of("type", "boolean"),
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS),
                "useEdgeRefine",
                Map.of("type", "boolean")));
    }

    private static Map<String, Object> autoMeshOptionsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0));
        props.put("margin", Map.of("type", "integer", "minimum", 0));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0));
        props.put("densityScale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        return object(props);
    }

    private static Map<String, Object> presetEntrySchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("name", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("builtIn", Map.of("type", "boolean"));
        props.put("options", autoMeshOptionsSchema());
        return object(props);
    }

    private static Map<String, Object> getExtensionsDefinition() {
        final var input = Map.of(
                "type",
                "object",
                "properties",
                Map.of("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH)),
                "required",
                List.of("artMeshId"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        okFields.put("storedAutoMeshOptions", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                GET_EXTENSIONS,
                "title",
                "Read ArtMesh extensions (smoothing, mesh lock, stored auto-mesh options)",
                "description",
                "Reads smooth subdivision settings, mesh-topology lock state (independent of object lock), and persisted MeshGenerateSetting options for an ArtMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> setSmoothingDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("enabled", Map.of("type", "boolean"));
        props.put(
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS));
        props.put("useEdgeRefine", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "enabled"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_SMOOTHING,
                "title",
                "Update ArtMesh smoothing settings",
                "description",
                "Updates CSubdivisionExtension smoothing settings (enabled, divisions, useEdgeRefine) on an ArtMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> setMeshLockDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("meshLocked", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "meshLocked"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_MESH_LOCK,
                "title",
                "Update ArtMesh mesh-topology lock",
                "description",
                "Updates CEditableMeshExtension mesh-topology lock state independently from object-level lock in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> setStoredAutoMeshOptionsDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1, "maximum", 10000));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("margin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("densityScale", Map.of("type", "number", "minimum", 0.0001, "maximum", 1000.0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_STORED_AUTO_MESH_OPTIONS,
                "title",
                "Update persisted ArtMesh auto-mesh options",
                "description",
                "Persists MeshGenerateSetting options on an ArtMesh without invoking updateMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> listAutoMeshPresetsDefinition() {
        final var input = Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("defaultPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("userPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("presets", Map.of("type", "array", "items", presetEntrySchema()));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                LIST_AUTO_MESH_PRESETS,
                "title",
                "List native Cubism Auto-Mesh presets",
                "description",
                "Enumerates built-in default and user-saved Cubism MeshGeneratePreset entries.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> applyAutoMeshPresetDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "presetName"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                APPLY_AUTO_MESH_PRESET,
                "title",
                "Apply native Auto-Mesh preset to ArtMesh",
                "description",
                "Applies a named native MeshGeneratePreset's options to an ArtMesh's persisted MeshGenerateSetting in one Undo step without invoking updateMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
