package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CropRect;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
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
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.json.Json;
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

    /** Constant or field for min vertices. */
    public static final int MIN_VERTICES = 3;
    /** Constant or field for max vertices. */
    public static final int MAX_VERTICES = 4096;
    /** Constant or field for max triangles indices. */
    public static final int MAX_TRIANGLES_INDICES = 24576;
    /** Constant or field for max constrained edges. */
    public static final int MAX_CONSTRAINED_EDGES = 8192;
    /** Constant or field for max polylines. */
    public static final int MAX_POLYLINES = 512;
    /** Constant or field for max domain rings. */
    public static final int MAX_DOMAIN_RINGS = 128;
    /** Constant or field for edge endpoint count. */
    public static final int EDGE_ENDPOINT_COUNT = 2;
    /** Constant or field for min polyline vertices. */
    public static final int MIN_POLYLINE_VERTICES = 2;
    /** Constant or field for min ring vertices. */
    public static final int MIN_RING_VERTICES = 3;
    /** Constant or field for max explicit targets. */
    public static final int MAX_EXPLICIT_TARGETS = 256;
    /** Constant or field for auto mesh batch size. */
    public static final int AUTO_MESH_BATCH_SIZE = 32;
    /** Constant or field for max reported mesh rows. */
    public static final int MAX_REPORTED_MESH_ROWS = 64;
    /** Constant or field for affine elements. */
    public static final int AFFINE_ELEMENTS = 6;
    /** Constant or field for max id length. */
    public static final int MAX_ID_LENGTH = 4096;
    /** Constant or field for max error length. */
    public static final int MAX_ERROR_LENGTH = 128;
    /** Constant or field for max message length. */
    public static final int MAX_MESSAGE_LENGTH = 1024;
    /** Constant or field for max preset length. */
    public static final int MAX_PRESET_LENGTH = 32;
    /** Constant or field for max violation items. */
    public static final int MAX_VIOLATION_ITEMS = 64;
    /** Constant or field for max silhouette batch images. */
    public static final int MAX_SILHOUETTE_BATCH_IMAGES = 8;
    /** Constant or field for default multi silhouette images. */
    public static final int DEFAULT_MULTI_SILHOUETTE_IMAGES = 4;
    /** Constant or field for min solve padding px. */
    public static final int MIN_SOLVE_PADDING_PX = 8;
    /** Constant or field for margin padding slack px. */
    public static final int MARGIN_PADDING_SLACK_PX = 6;
    /** Constant or field for triangle stride. */
    public static final int TRIANGLE_STRIDE = 3;

    /** Constant or field for declarative tx label. */
    public static final String DECLARATIVE_TX_LABEL = "MCP Declarative ArtMesh";
    /** Constant or field for tx status dry run. */
    public static final String TX_STATUS_DRY_RUN = "DRY_RUN";
    /** Constant or field for tx status dry run failed. */
    public static final String TX_STATUS_DRY_RUN_FAILED = "DRY_RUN_QUALITY_GATE_FAILED";
    /** Constant or field for tx status rejected gate. */
    public static final String TX_STATUS_REJECTED_GATE = "REJECTED_QUALITY_GATE";
    /** Constant or field for status applied. */
    public static final String STATUS_APPLIED = "APPLIED";
    /** Constant or field for status dry run ready. */
    public static final String STATUS_DRY_RUN_READY = "DRY_RUN_READY";
    /** Constant or field for status skipped. */
    public static final String STATUS_SKIPPED = "SKIPPED";
    /** Constant or field for status failed. */
    public static final String STATUS_FAILED = "FAILED";
    /** Constant or field for error quality gate. */
    public static final String ERROR_QUALITY_GATE = "QUALITY_GATE_FAILED";
    /** Constant or field for error no selection. */
    public static final String ERROR_NO_SELECTION = "NO_SELECTION";
    /** Constant or field for error selection unavailable. */
    public static final String ERROR_SELECTION_UNAVAILABLE = "SELECTION_UNAVAILABLE";
    /** Constant or field for error texture unavailable. */
    public static final String ERROR_TEXTURE_UNAVAILABLE = "TEXTURE_UNAVAILABLE";
    /** Constant or field for error unavailable. */
    public static final String ERROR_UNAVAILABLE = "UNAVAILABLE";
    /** Constant or field for error solve failed. */
    public static final String ERROR_SOLVE_FAILED = "SOLVE_FAILED";
    /** Constant or field for violation separator. */
    public static final String VIOLATION_SEPARATOR = "; ";

    /** Constant or field for preset light. */
    public static final String PRESET_LIGHT = "light";
    /** Constant or field for preset standard. */
    public static final String PRESET_STANDARD = "standard";
    /** Constant or field for preset heavy. */
    public static final String PRESET_HEAVY = "heavy";
    /** Constant or field for preset deformation. */
    public static final String PRESET_DEFORMATION = "deformation";
    /** Constant or field for supported presets. */
    public static final List<String> SUPPORTED_PRESETS =
            List.of(PRESET_LIGHT, PRESET_STANDARD, PRESET_HEAVY, PRESET_DEFORMATION);
    /** Constant or field for inspect texture args. */
    public static final Set<String> INSPECT_TEXTURE_ARGS = Set.of(
            "artMeshId",
            "maxDimension",
            "paddingPixels",
            "fullTexture",
            "overlayMesh",
            "includeContours",
            "alphaThreshold",
            "contourTolerancePx");
    /** Constant or field for inspect silhouette args. */
    public static final Set<String> INSPECT_SILHOUETTE_ARGS = Set.of(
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
    /** Constant or field for apply declarative args. */
    public static final Set<String> APPLY_DECLARATIVE_ARGS = Set.of(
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
    /** Constant or field for apply item args. */
    public static final Set<String> APPLY_ITEM_ARGS = Set.of("artMeshId", "recipe");
    /** Constant or field for replace geometry args. */
    public static final Set<String> REPLACE_GEOMETRY_ARGS =
            Set.of("artMeshId", "positions", "uvs", "triangleIndices", "constrainedEdges", "polylines", "domainRings");
    /** Constant or field for auto mesh args. */
    public static final Set<String> AUTO_MESH_ARGS = Set.of(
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
    /** Constant or field for resize args. */
    public static final Set<String> RESIZE_ARGS = Set.of("artMeshId", "scaleX", "scaleY", "anchor");
    /** Constant or field for shift draw orders args. */
    public static final Set<String> SHIFT_DRAW_ORDERS_ARGS =
            Set.of("artMeshIds", "partIds", "includeDescendantParts", "applyToAll", "delta", "drawOrder", "items");
    /** Constant or field for shift item args. */
    public static final Set<String> SHIFT_ITEM_ARGS = Set.of("artMeshId", "delta", "drawOrder");
    /** Constant or field for topology op args. */
    public static final Set<String> TOPOLOGY_OP_ARGS = Set.of("operation", "artMeshId");
    /** Constant or field for topology ops. */
    public static final List<String> TOPOLOGY_OPS = List.of("fit_contour", "auto_connect", "reset");

    private final CubismFacade cubism;
    private final SelectionQueryService selectionQuery;
    private final AutoMeshAlgorithmRegistry autoMeshAlgorithms;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final McpArtMeshGeometryInspectHandler inspectHandler;
    private final McpArtMeshGeometryEditHandler editHandler;
    private final McpArtMeshGeometryExtensionsHandler extensionsHandler;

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
        this.inspectHandler = new McpArtMeshGeometryInspectHandler(this);
        this.editHandler = new McpArtMeshGeometryEditHandler(this);
        this.extensionsHandler = new McpArtMeshGeometryExtensionsHandler(this);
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
                        McpArtMeshGeometrySchemas.inspectTextureDefinition(),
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
                        inspectHandler::prepareInspectTexture,
                        inspectHandler::snapshotInspectTexture,
                        inspectHandler::computeInspectTexture),
                McpRegisteredTool.typedUiSnapshot(
                        McpArtMeshGeometrySchemas.inspectSilhouetteDefinition(),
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
                        inspectHandler::prepareInspectSilhouette,
                        inspectHandler::snapshotInspectSilhouette,
                        inspectHandler::computeInspectSilhouette),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.applyDeclarativeDefinition(),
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
                        editHandler::applyDeclarative),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.replaceGeometryDefinition(),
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
                        editHandler::replaceGeometry),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.autoMeshDefinition(),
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
                        editHandler::autoMesh),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.resizeWithScaleDefinition(),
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
                        editHandler::resizeWithScale),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.shiftDrawOrdersDefinition(),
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
                        editHandler::shiftDrawOrders),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.topologyOpDefinition(),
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
                        editHandler::topologyOp),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.getExtensionsDefinition(),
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
                        extensionsHandler::getExtensions),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.setSmoothingDefinition(),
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
                        extensionsHandler::setSmoothing),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.setMeshLockDefinition(),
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
                        extensionsHandler::setMeshLock),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.setStoredAutoMeshOptionsDefinition(),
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
                        extensionsHandler::setStoredAutoMeshOptions),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.listAutoMeshPresetsDefinition(),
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
                        extensionsHandler::listAutoMeshPresets),
                McpRegisteredTool.typed(
                        McpArtMeshGeometrySchemas.applyAutoMeshPresetDefinition(),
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
                        extensionsHandler::applyAutoMeshPreset)));
    }

    CubismFacade cubism() {
        return cubism;
    }

    SelectionQueryService selectionQuery() {
        return selectionQuery;
    }

    AutoMeshAlgorithmRegistry autoMeshAlgorithms() {
        return autoMeshAlgorithms;
    }

    McpStoredAuthoringDomain.Context context() {
        return context.get();
    }

    /**
     * Resolves ArtMeshes from the active Editor selection, unifying typed selection lists with the
     * host's untyped {@code selectedModelObjectIds} view and expanding selected Parts and Deformers
     * into their contained ArtMeshes in stable document order.
     */
    SelectionTargets resolveSelectionTargets(final CubismModel model, final boolean includeDescendantParts) {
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

    static Set<String> collectDeformerSubtrees(final CubismModel model, final List<ModelObjectId> rootIds) {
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

    static Optional<DeformerId> safeDeformerParent(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(DeformerId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    record SelectionTargets(List<Drawable> drawables, List<String> ids) {}

    static Map<String, Object> coordinateFramesMap(final CoordinateFrames frames) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("rasterWidth", frames.rasterWidth());
        map.put("rasterHeight", frames.rasterHeight());
        map.put("cropRect", rectMap(frames.cropRect()));
        map.put("tightAlphaRect", rectMap(frames.tightAlphaRect()));
        return Collections.unmodifiableMap(map);
    }

    static Map<String, Object> rectMap(final CropRect rect) {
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
    static ArtMeshGeometry sourceGeometry(final Drawable drawable) {
        return drawable.authoringSnapshot().sourceGeometry();
    }

    static String safeDrawableName(final Drawable drawable, final String fallback) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? fallback : name;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    static String truncateMessage(final String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        final String stripped = raw.strip();
        return stripped.length() <= MAX_MESSAGE_LENGTH ? stripped : stripped.substring(0, MAX_MESSAGE_LENGTH);
    }

    static Point2 geometryCenter(final ArtMeshGeometry geometry) {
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

    static float parseFiniteFloat(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    static float parseFiniteNonZeroFloat(final Object raw, final String name) {
        final float value = parseFiniteFloat(raw, name);
        if (value == 0.0f) {
            throw new IllegalArgumentException(name + " must be non-zero");
        }
        return value;
    }

    static int parseExactInt(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    static List<Drawable> resolveTargets(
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

    static Set<String> collectPartScope(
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

    static List<Point2> parsePoints(final Object raw) {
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

    static List<Integer> parseIndices(final Object raw, final int vertexCount) {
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

    static List<int[]> parseConstrainedEdges(final Object raw, final int vertexCount) {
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

    static List<int[]> parsePolylinesAsEdges(final Object raw, final int vertexCount) {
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

    static List<int[]> parseDomainRings(final Object raw, final int vertexCount) {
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

    static int parseVertexIndex(final Object raw, final int vertexCount, final String label) {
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

    static int parseOptionalInt(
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

    static boolean parseOptionalBoolean(final Object raw, final boolean defaultValue, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    static double parseOptionalDouble(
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

    static Map<String, Object> imageEnvelope(final Map<String, Object> output, final String pngBase64) {
        return multiImageEnvelope(output, pngBase64 == null ? List.of() : List.of(pngBase64));
    }

    static Map<String, Object> multiImageEnvelope(final Map<String, Object> output, final List<String> pngBase64List) {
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

    static List<String> parseStringList(final Object raw, final int maxItems) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > maxItems) {
            throw new IllegalArgumentException("Expected non-empty string list");
        }
        final var result = new ArrayList<String>(list.size());
        for (Object item : list) {
            result.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return result;
    }

    static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }
}
