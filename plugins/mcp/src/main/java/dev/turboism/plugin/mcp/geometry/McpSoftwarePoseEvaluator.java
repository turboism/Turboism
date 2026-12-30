package dev.turboism.plugin.mcp.geometry;

import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Detached read-only software pose evaluator for MCP multi-pose inspection tools.
 *
 * <p>Captures a single immutable model snapshot on the UI thread without mutating live Cubism
 * parameters, opening authoring transactions, or touching Undo history. All keyform interpolation
 * (LINEAR, ELLIPSE, SNS_CURVE, repeat wrapping), BlendShape additive morph evaluation, Part
 * hierarchy opacity/color/mask propagation, Deformer chains, Glue seam vertex blending, ArtPath
 * stroke evaluation, and Model Alias expansion execute off the UI thread on the detached snapshot.</p>
 */
public final class McpSoftwarePoseEvaluator {

    /** Cross-package constant or field for renderer id. */
    public static final String RENDERER_ID = "software.pose_evaluator";

    static final int MAX_DEFORMER_DEPTH = 128;

    private McpSoftwarePoseEvaluator() {}

    /** Fixed model-space viewport bounds shared across every pose in a scan. */
    record ViewportBounds(double minX, double minY, double width, double height) {}

    /** Immutable parameter metadata captured on the UI thread. */
    public record ParameterSpec(
            int ordinal,
            String id,
            String guid,
            float minimum,
            float maximum,
            float defaultValue,
            float baselineValue,
            boolean repeat,
            List<ParameterBinding> bindings,
            boolean bindingsKnown,
            float[] keyValues) {}

    /** Immutable Part node captured on the UI thread. */
    record PartNode(
            String id,
            String name,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertClippingMask,
            PartAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable deformer node captured on the UI thread. */
    record DeformerNode(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            WarpAuthoringSnapshot warpSnapshot,
            WarpMorphSnapshot warpMorphSnapshot,
            RotationAuthoringSnapshot rotationSnapshot,
            RotationMorphSnapshot rotationMorphSnapshot,
            float staticBaseAngle,
            RotationDeformerForm staticRotationForm,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable drawable node captured on the UI thread. */
    record DrawableNode(
            String id,
            String guid,
            String name,
            String parentDeformerId,
            String parentPartId,
            int stableOrder,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            TexturePixels pixels,
            float[] uvs,
            int[] indices,
            float[] baselinePositions,
            ArtMeshAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable ArtPath node captured on the UI thread. */
    record ArtPathNode(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            int stableOrder,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            boolean closed,
            String curveType,
            List<ArtPathPoint> baselinePoints,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            ArtPathAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable Glue seam node captured on the UI thread. */
    record GlueNode(
            String id,
            String drawableAId,
            String drawableBId,
            float baselineIntensity,
            List<GlueVertexBinding> vertexBindings,
            GlueAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable Model Alias node captured on the UI thread. */
    record AliasNode(
            String id,
            String name,
            String parentPartId,
            int stableOrder,
            ModelObjectReference referenceObject,
            boolean circulated,
            boolean visibleInHierarchy,
            float opacity,
            int drawOrder,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            AliasAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /**
     * Evaluated scene ready for unified draw-order software rasterization and diagnostic overlays.
     *
     * @param meshes evaluated ArtMesh primitives
     * @param artPaths evaluated ArtPath primitives
     * @param deformers evaluated deformer overlay nodes in model space
     */
    public record EvaluatedScene(
            List<McpMeshRasterizer.RenderMesh> meshes,
            List<McpMeshRasterizer.RenderArtPath> artPaths,
            List<McpRasterInspectTypes.DeformerOverlayNode> deformers) {
        /**
         * Creates an evaluated scene without deformer overlay nodes.
         *
         * @param meshes evaluated ArtMesh primitives
         * @param artPaths evaluated ArtPath primitives
         */
        public EvaluatedScene(
                final List<McpMeshRasterizer.RenderMesh> meshes, final List<McpMeshRasterizer.RenderArtPath> artPaths) {
            this(meshes, artPaths, List.of());
        }
    }

    /** Result of evaluating and software-rasterizing one pose with its exact reversible view transform. */
    public record RenderedPose(BufferedImage image, McpMeshRasterizer.ViewTransform transform, int[] cleanPixels) {}

    /**
     * Evaluated model-space vertex geometry for one ArtMesh produced by the geometry-only
     * evaluation pipeline without visual, hierarchy-mask, or rasterization metadata.
     *
     * @param id ArtMesh ID
     * @param name ArtMesh display name
     * @param positions interleaved model-space vertex coordinates {@code [x0, y0, x1, y1, ...]}
     * @param indices triangle vertex index buffer
     */
    public record EvaluatedGeometryMesh(String id, String name, float[] positions, int[] indices) {}

    /**
     * Optional Form Animation override applied to one drawable during detached offline evaluation.
     *
     * @param scope coordinate scope ({@link AnimationFormScope#LOCAL} before deformer chain or
     *     {@link AnimationFormScope#GLOBAL} after deformer chain)
     * @param points interleaved {@code [x0, y0, x1, y1, ...]} vertex positions, or {@code null} when
     *     only non-vertex channels are overridden
     * @param drawOrder optional draw-order override
     * @param opacity optional drawable opacity override in {@code [0, 1]}
     * @param multiplyColor optional multiply color override
     * @param screenColor optional screen color override
     */
    public record DrawableFormOverride(
            AnimationFormScope scope,
            float[] points,
            Optional<Integer> drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {

        /**
         * Validates and defensively copies the Form Animation override fields.
         *
         * @param scope coordinate scope
         * @param points interleaved vertex coordinates or {@code null}
         * @param drawOrder optional draw-order override
         * @param opacity optional opacity override
         * @param multiplyColor optional multiply color override
         * @param screenColor optional screen color override
         */
        public DrawableFormOverride {
            Objects.requireNonNull(scope, "scope");
            points = points == null ? null : points.clone();
            drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
            opacity = Objects.requireNonNull(opacity, "opacity");
            multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
            screenColor = Objects.requireNonNull(screenColor, "screenColor");
        }
    }

    /**
     * Optional animation-evaluated overrides applied alongside model parameter values during detached
     * offline software rendering.
     *
     * @param partOpacityOverrides map from {@code PartId} value to evaluated opacity in {@code [0, 1]}
     * @param drawableFormOverrides map from drawable GUID or ID to evaluated {@link DrawableFormOverride}
     */
    public record PoseOverrides(
            Map<String, Float> partOpacityOverrides, Map<String, DrawableFormOverride> drawableFormOverrides) {

        /** Empty override set with no part opacity or Form Animation overrides. */
        public static final PoseOverrides NONE = new PoseOverrides(Map.of(), Map.of());

        /**
         * Validates and defensively copies the override maps.
         *
         * @param partOpacityOverrides part opacity overrides keyed by part ID
         * @param drawableFormOverrides Form Animation overrides keyed by drawable GUID or ID
         */
        public PoseOverrides {
            partOpacityOverrides = partOpacityOverrides == null || partOpacityOverrides.isEmpty()
                    ? Map.of()
                    : Map.copyOf(partOpacityOverrides);
            drawableFormOverrides = drawableFormOverrides == null || drawableFormOverrides.isEmpty()
                    ? Map.of()
                    : Map.copyOf(drawableFormOverrides);
        }
    }

    /** Complete immutable model snapshot used for off-UI-thread pose evaluation. */
    public record ModelPoseSnapshot(
            Map<String, Object> state,
            List<Map<String, Object>> initialParameters,
            HistorySnapshot history,
            double canvasWidth,
            double canvasHeight,
            ViewportBounds viewport,
            Map<String, ParameterSpec> parametersById,
            Map<String, String> parameterGuidToId,
            Map<String, PartNode> partsById,
            Map<String, DeformerNode> deformersById,
            List<DrawableNode> drawables,
            List<ArtPathNode> artPaths,
            List<GlueNode> glues,
            List<AliasNode> aliases,
            Set<String> referencedMaskIds,
            List<String> diagnostics) {

        /**
         * Returns the snapshot's default model-space viewport as a {@link McpMeshRasterizer.ModelRoi}.
         *
         * @return the default viewport ROI
         */
        public McpMeshRasterizer.ModelRoi viewportRoi() {
            return new McpMeshRasterizer.ModelRoi(
                    viewport.minX(),
                    viewport.minY(),
                    viewport.minX() + viewport.width(),
                    viewport.minY() + viewport.height());
        }

        /**
         * Returns baseline vertex positions keyed by drawable ID (used for deformation strain overlays).
         *
         * @return map of drawable ID to baseline positions
         */
        public Map<String, float[]> baselinePositionsByDrawableId() {
            final Map<String, float[]> map = new HashMap<>(drawables.size());
            for (DrawableNode node : drawables) {
                if (node.baselinePositions() != null && node.baselinePositions().length > 0) {
                    map.put(node.id(), node.baselinePositions());
                }
            }
            return map;
        }

        /**
         * Returns parent Part IDs keyed by drawable ID.
         *
         * @return map of drawable ID to parent Part ID
         */
        public Map<String, String> partIdByDrawableId() {
            final Map<String, String> map = new HashMap<>(drawables.size() + aliases.size());
            for (DrawableNode node : drawables) {
                if (node.parentPartId() != null) {
                    map.put(node.id(), node.parentPartId());
                }
            }
            for (AliasNode alias : aliases) {
                if (alias.parentPartId() != null) {
                    map.put(alias.id(), alias.parentPartId());
                }
            }
            return map;
        }

        /**
         * Returns deformer chain nodes keyed by deformer ID for off-UI-thread hit-picking.
         *
         * @return map of deformer ID to chain node
         */
        public Map<String, McpRasterPickTypes.ChainNode> deformerChainNodes() {
            final Map<String, McpRasterPickTypes.ChainNode> nodes = new HashMap<>(deformersById.size());
            for (DeformerNode node : deformersById.values()) {
                final String kind = node.warpSnapshot() != null
                        ? "warp_deformer"
                        : (node.rotationSnapshot() != null || node.staticRotationForm() != null)
                                ? "rotation_deformer"
                                : "deformer";
                nodes.put(node.id(), new McpRasterPickTypes.ChainNode(node.id(), node.name(), kind));
            }
            return Map.copyOf(nodes);
        }

        /**
         * Returns deformer parent IDs keyed by deformer ID for off-UI-thread hit-picking.
         *
         * @return map of deformer ID to parent deformer ID
         */
        public Map<String, String> deformerParentIds() {
            final Map<String, String> parents = new HashMap<>(deformersById.size());
            for (DeformerNode node : deformersById.values()) {
                if (node.parentDeformerId() != null) {
                    parents.put(node.id(), node.parentDeformerId());
                }
            }
            return Map.copyOf(parents);
        }

        /**
         * Returns part chain nodes keyed by part ID for off-UI-thread hit-picking.
         *
         * @return map of part ID to chain node
         */
        public Map<String, McpRasterPickTypes.ChainNode> partChainNodes() {
            final Map<String, McpRasterPickTypes.ChainNode> nodes = new HashMap<>(partsById.size());
            for (PartNode node : partsById.values()) {
                nodes.put(node.id(), new McpRasterPickTypes.ChainNode(node.id(), node.name(), null));
            }
            return Map.copyOf(nodes);
        }

        /**
         * Returns part parent IDs keyed by part ID for off-UI-thread hit-picking.
         *
         * @return map of part ID to parent part ID
         */
        public Map<String, String> partParentIds() {
            final Map<String, String> parents = new HashMap<>(partsById.size());
            for (PartNode node : partsById.values()) {
                if (node.parentPartId() != null) {
                    parents.put(node.id(), node.parentPartId());
                }
            }
            return Map.copyOf(parents);
        }

        /**
         * Resolves mixed ArtMesh, Deformer, Part, and Alias target IDs for off-UI-thread
         * hit-picking.
         *
         * @param targetIds requested target IDs (empty or {@code null} means unfiltered)
         * @return resolved set of target ArtMesh IDs, or {@code null} when unfiltered
         */
        public Set<String> resolvePickTargetArtMeshIds(final List<String> targetIds) {
            if (targetIds == null || targetIds.isEmpty()) {
                return null;
            }
            final Set<String> knownDrawables = new HashSet<>(drawables.size());
            for (DrawableNode node : drawables) {
                knownDrawables.add(node.id());
            }
            final Map<String, ModelObjectReference> rawAliasById = new HashMap<>(aliases.size());
            for (AliasNode alias : aliases) {
                if (alias.referenceObject() != null) {
                    rawAliasById.put(alias.id(), alias.referenceObject());
                }
            }
            final List<String> artMeshIds = new ArrayList<>();
            final List<String> deformerIds = new ArrayList<>();
            final List<String> partIds = new ArrayList<>();
            for (String rawId : targetIds) {
                ModelObjectReference ref = rawAliasById.get(rawId);
                if (ref != null) {
                    final Set<String> visited = new LinkedHashSet<>();
                    visited.add(rawId);
                    while (ref != null && ref.kind() == dev.turboism.sdk.cubism.model.ModelObjectKind.ALIAS) {
                        if (!visited.add(ref.id())) {
                            ref = null;
                            break;
                        }
                        ref = rawAliasById.get(ref.id());
                    }
                }
                if (ref != null) {
                    switch (ref.kind()) {
                        case ART_MESH -> artMeshIds.add(ref.id());
                        case WARP_DEFORMER, ROTATION_DEFORMER -> deformerIds.add(ref.id());
                        case PART -> partIds.add(ref.id());
                        default -> {
                            // Non-mesh alias target ignored.
                        }
                    }
                } else if (knownDrawables.contains(rawId)) {
                    artMeshIds.add(rawId);
                } else if (deformersById.containsKey(rawId)) {
                    deformerIds.add(rawId);
                } else if (partsById.containsKey(rawId)) {
                    partIds.add(rawId);
                } else {
                    throw new java.util.NoSuchElementException("Target ID not found: " + rawId);
                }
            }
            return resolveTargetArtMeshIds(artMeshIds, deformerIds, partIds, true, true);
        }

        /**
         * Resolves requested ArtMesh, Deformer, and Part target IDs against this snapshot,
         * validating that each referenced ID exists and expanding child deformers/parts when
         * requested.
         *
         * @param artMeshIds requested ArtMesh IDs
         * @param deformerIds requested Deformer IDs
         * @param partIds requested Part IDs
         * @param includeChildDeformers whether to include descendant deformers
         * @param includeChildParts whether to include descendant parts
         * @return resolved set of target ArtMesh IDs
         */
        public Set<String> resolveTargetArtMeshIds(
                final List<String> artMeshIds,
                final List<String> deformerIds,
                final List<String> partIds,
                final boolean includeChildDeformers,
                final boolean includeChildParts) {
            final Set<String> knownDrawables = new HashSet<>(drawables.size());
            for (DrawableNode node : drawables) {
                knownDrawables.add(node.id());
            }
            final Set<String> resolvedTargets = new LinkedHashSet<>();
            for (String meshId : artMeshIds) {
                if (!knownDrawables.contains(meshId)) {
                    throw new java.util.NoSuchElementException("ArtMesh not found: " + meshId);
                }
                resolvedTargets.add(meshId);
            }
            final Set<String> deformerScope = resolveTargetDeformerScope(deformerIds, includeChildDeformers);
            final Set<String> partScope = new LinkedHashSet<>();
            for (String partId : partIds) {
                if (!partsById.containsKey(partId)) {
                    throw new java.util.NoSuchElementException("Part not found: " + partId);
                }
                partScope.add(partId);
                if (includeChildParts) {
                    boolean added = true;
                    while (added) {
                        added = false;
                        for (PartNode node : partsById.values()) {
                            if (node.parentPartId() != null
                                    && partScope.contains(node.parentPartId())
                                    && partScope.add(node.id())) {
                                added = true;
                            }
                        }
                    }
                }
            }
            if (!deformerScope.isEmpty() || !partScope.isEmpty()) {
                for (DrawableNode node : drawables) {
                    if ((node.parentDeformerId() != null && deformerScope.contains(node.parentDeformerId()))
                            || (node.parentPartId() != null && partScope.contains(node.parentPartId()))) {
                        resolvedTargets.add(node.id());
                    }
                }
            }
            return Collections.unmodifiableSet(resolvedTargets);
        }

        /**
         * Resolves target deformer IDs, optionally expanding descendant deformers in the hierarchy.
         *
         * @param deformerIds requested Deformer IDs
         * @param includeChildDeformers whether to include descendant deformers
         * @return resolved set of target Deformer IDs
         */
        public Set<String> resolveTargetDeformerScope(
                final List<String> deformerIds, final boolean includeChildDeformers) {
            if (deformerIds == null || deformerIds.isEmpty()) {
                return Set.of();
            }
            final Set<String> deformerScope = new LinkedHashSet<>();
            for (String deformerId : deformerIds) {
                if (!deformersById.containsKey(deformerId)) {
                    throw new java.util.NoSuchElementException("Deformer not found: " + deformerId);
                }
                deformerScope.add(deformerId);
                if (includeChildDeformers) {
                    boolean added = true;
                    while (added) {
                        added = false;
                        for (DeformerNode node : deformersById.values()) {
                            if (node.parentDeformerId() != null
                                    && deformerScope.contains(node.parentDeformerId())
                                    && deformerScope.add(node.id())) {
                                added = true;
                            }
                        }
                    }
                }
            }
            return Collections.unmodifiableSet(deformerScope);
        }

        /**
         * Computes the pose-specific state binding (same document/history, updated poseHash).
         *
         * @param poseValues the pose values
         * @return the result
         */
        public Map<String, Object> stateForPose(final Map<String, Float> poseValues) {
            final List<Map<String, Object>> rows = new ArrayList<>(parametersById.size());
            for (ParameterSpec spec : parametersById.values()) {
                final float val = poseValues.getOrDefault(spec.id(), spec.baselineValue());
                rows.add(Map.of("ordinal", spec.ordinal(), "id", spec.id(), "value", val));
            }
            final byte[] encoded = Json.stringify(rows).getBytes(StandardCharsets.UTF_8);
            final Map<String, Object> copy = new LinkedHashMap<>(state);
            copy.put("poseHash", McpDigests.sha256Hex(encoded));
            return Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Immutable precompiled pose evaluation index built once per {@link ModelPoseSnapshot} and
     * reused across multiple off-thread pose evaluations.
     */
    public static final class CompiledPoseSnapshot {
        private final ModelPoseSnapshot snapshot;
        private final List<ParameterSpec> parameters;
        private final List<McpPoseSnapshotCompiler.CompiledPart> parts;
        private final List<McpPoseSnapshotCompiler.CompiledDeformer> deformers;
        private final List<McpPoseSnapshotCompiler.CompiledDrawable> activeDrawables;
        private final List<McpPoseSnapshotCompiler.CompiledArtPath> activeArtPaths;
        private final List<McpPoseSnapshotCompiler.CompiledGlue> glues;
        private final List<McpPoseSnapshotCompiler.CompiledAlias> aliases;

        CompiledPoseSnapshot(
                final ModelPoseSnapshot snapshot,
                final List<ParameterSpec> parameters,
                final List<McpPoseSnapshotCompiler.CompiledPart> parts,
                final List<McpPoseSnapshotCompiler.CompiledDeformer> deformers,
                final List<McpPoseSnapshotCompiler.CompiledDrawable> activeDrawables,
                final List<McpPoseSnapshotCompiler.CompiledArtPath> activeArtPaths,
                final List<McpPoseSnapshotCompiler.CompiledGlue> glues,
                final List<McpPoseSnapshotCompiler.CompiledAlias> aliases) {
            this.snapshot = snapshot;
            this.parameters = parameters;
            this.parts = parts;
            this.deformers = deformers;
            this.activeDrawables = activeDrawables;
            this.activeArtPaths = activeArtPaths;
            this.glues = glues;
            this.aliases = aliases;
        }

        ModelPoseSnapshot snapshot() {
            return snapshot;
        }

        List<ParameterSpec> parameters() {
            return parameters;
        }

        List<McpPoseSnapshotCompiler.CompiledPart> parts() {
            return parts;
        }

        List<McpPoseSnapshotCompiler.CompiledDeformer> deformers() {
            return deformers;
        }

        List<McpPoseSnapshotCompiler.CompiledDrawable> activeDrawables() {
            return activeDrawables;
        }

        List<McpPoseSnapshotCompiler.CompiledArtPath> activeArtPaths() {
            return activeArtPaths;
        }

        List<McpPoseSnapshotCompiler.CompiledGlue> glues() {
            return glues;
        }

        List<McpPoseSnapshotCompiler.CompiledAlias> aliases() {
            return aliases;
        }
    }

    /**
     * Immutable precompiled geometry-only pose evaluation index pruned to a target drawable
     * dependency subgraph (target/tracked drawables, their undirected Glue closure, and ancestor
     * deformers), omitting Parts, ArtPaths, and Aliases.
     */
    public static final class CompiledGeometrySnapshot {
        private final ModelPoseSnapshot snapshot;
        private final List<ParameterSpec> parameters;
        private final List<McpPoseSnapshotCompiler.CompiledDeformer> deformers;
        private final List<McpPoseSnapshotCompiler.CompiledDrawable> drawables;
        private final List<McpPoseSnapshotCompiler.CompiledGlue> glues;

        CompiledGeometrySnapshot(
                final ModelPoseSnapshot snapshot,
                final List<ParameterSpec> parameters,
                final List<McpPoseSnapshotCompiler.CompiledDeformer> deformers,
                final List<McpPoseSnapshotCompiler.CompiledDrawable> drawables,
                final List<McpPoseSnapshotCompiler.CompiledGlue> glues) {
            this.snapshot = snapshot;
            this.parameters = parameters;
            this.deformers = deformers;
            this.drawables = drawables;
            this.glues = glues;
        }

        ModelPoseSnapshot snapshot() {
            return snapshot;
        }

        List<ParameterSpec> parameters() {
            return parameters;
        }

        List<McpPoseSnapshotCompiler.CompiledDeformer> deformers() {
            return deformers;
        }

        List<McpPoseSnapshotCompiler.CompiledDrawable> drawables() {
            return drawables;
        }

        List<McpPoseSnapshotCompiler.CompiledGlue> glues() {
            return glues;
        }
    }

    /**
     * Handles capture snapshot.
     *
     * @param cubism cubism
     * @param render render
     * @param expectedState expected state
     * @return result of capture snapshot
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism, final McpRenderGeometry.RenderContextSource render, final Object expectedState) {
        return McpPoseSnapshotCapture.captureSnapshot(cubism, render, expectedState);
    }

    /**
     * Handles capture snapshot.
     *
     * @param cubism cubism
     * @param render render
     * @param expectedState expected state
     * @param bindingParameterIds binding parameter ids
     * @return result of capture snapshot
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final Object expectedState,
            final Set<String> bindingParameterIds) {
        return McpPoseSnapshotCapture.captureSnapshot(cubism, render, expectedState, bindingParameterIds);
    }

    /**
     * Handles capture snapshot.
     *
     * @param cubism cubism
     * @param render render
     * @param expectedState expected state
     * @param bindingParameterIds binding parameter ids
     * @param includeHidden include hidden
     * @return result of capture snapshot
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final Object expectedState,
            final Set<String> bindingParameterIds,
            final boolean includeHidden) {
        return McpPoseSnapshotCapture.captureSnapshot(
                cubism, render, expectedState, bindingParameterIds, includeHidden);
    }

    /**
     * Handles compile.
     *
     * @param snapshot snapshot
     * @return result of compile
     */
    public static CompiledPoseSnapshot compile(final ModelPoseSnapshot snapshot) {
        return McpPoseSnapshotCompiler.compile(snapshot);
    }

    /**
     * Precompiles a geometry-only evaluation index pruned to {@code targetDrawableIds} and their
     * transitive Glue and ancestor-deformer dependencies.
     *
     * @param snapshot immutable model pose snapshot
     * @param targetDrawableIds root drawable IDs (e.g. target ArtMeshes union tracked vertex meshes)
     * @return immutable pruned geometry snapshot
     */
    public static CompiledGeometrySnapshot compileGeometry(
            final ModelPoseSnapshot snapshot, final Set<String> targetDrawableIds) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(targetDrawableIds, "targetDrawableIds");
        return McpPoseSnapshotCompiler.compileGeometry(snapshot, targetDrawableIds);
    }

    static float[] applyWarpTransform(
            final float[] positions, final int rows, final int columns, final float[] controlPoints) {
        return McpPoseHierarchyVisuals.applyWarpTransform(positions, rows, columns, controlPoints);
    }

    static void applyWarpTransformInto(
            final float[] src, final float[] dst, final int rows, final int columns, final float[] controlPoints) {
        McpPoseHierarchyVisuals.applyWarpTransformInto(src, dst, rows, columns, controlPoints);
    }

    static float[] applyRotationTransform(final float[] positions, final RotationDeformerForm form) {
        return McpPoseHierarchyVisuals.applyRotationTransform(positions, form);
    }

    static void applyRotationTransformInto(final float[] src, final float[] dst, final RotationDeformerForm form) {
        McpPoseHierarchyVisuals.applyRotationTransformInto(src, dst, form);
    }

    /**
     * Evaluates all visible drawables, ArtPaths, Parts, Deformers, Glues, and Aliases at
     * {@code poseValues} off the UI thread and returns draw-order-sorted render primitives.
     */
    static EvaluatedScene evaluateScene(final ModelPoseSnapshot snapshot, final Map<String, Float> poseValues) {
        return evaluateScene(compile(snapshot), poseValues);
    }

    /**
     * Evaluates all visible drawables, ArtPaths, Parts, Deformers, Glues, and Aliases at
     * {@code poseValues} off the UI thread using a precompiled {@link CompiledPoseSnapshot}.
     *
     * @param compiled the precompiled pose snapshot
     * @param poseValues parameter values for this pose
     * @return draw-order-sorted evaluated scene
     */
    public static EvaluatedScene evaluateScene(
            final CompiledPoseSnapshot compiled, final Map<String, Float> poseValues) {
        return evaluateScene(compiled, poseValues, PoseOverrides.NONE);
    }

    /**
     * Evaluates all visible drawables, ArtPaths, Parts, Deformers, Glues, and Aliases at
     * {@code poseValues} with optional animation {@code overrides} off the UI thread using a
     * precompiled {@link CompiledPoseSnapshot}.
     *
     * @param compiled the precompiled pose snapshot
     * @param poseValues parameter values for this pose
     * @param overrides optional part opacity and Form Animation overrides
     * @return draw-order-sorted evaluated scene
     */
    static EvaluatedScene evaluateScene(
            final CompiledPoseSnapshot compiled, final Map<String, Float> poseValues, final PoseOverrides overrides) {
        final PoseOverrides effectiveOverrides = overrides == null ? PoseOverrides.NONE : overrides;
        final Map<String, Float> partOpacityOverrides = effectiveOverrides.partOpacityOverrides();
        final Map<String, DrawableFormOverride> formOverrides = effectiveOverrides.drawableFormOverrides();
        final ModelPoseSnapshot snapshot = compiled.snapshot;
        final Map<String, Float> resolvedParams = new HashMap<>(compiled.parameters.size());
        for (ParameterSpec spec : compiled.parameters) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // 1. Evaluate Parts (ordinary keyframes + BlendShapes + optional animation opacity overrides).
        final Map<String, McpPoseStageEvaluators.EvaluatedPart> evaluatedParts =
                compiled.parts.isEmpty() ? Map.of() : new HashMap<>(compiled.parts.size());
        for (McpPoseSnapshotCompiler.CompiledPart part : compiled.parts) {
            McpPoseStageEvaluators.EvaluatedPart evalPart =
                    McpPoseStageEvaluators.evaluatePart(part, snapshot, resolvedParams);
            final Float opacityOverride = partOpacityOverrides.get(part.node().id());
            if (opacityOverride != null && Float.isFinite(opacityOverride)) {
                evalPart = new McpPoseStageEvaluators.EvaluatedPart(
                        evalPart.id(),
                        evalPart.parentPartId(),
                        evalPart.visibleInHierarchy(),
                        McpPoseStageEvaluators.clamp01(opacityOverride),
                        evalPart.multiplyColor(),
                        evalPart.screenColor(),
                        evalPart.maskIds(),
                        evalPart.invertClippingMask());
            }
            evaluatedParts.put(part.node().id(), evalPart);
        }

        // 2. Evaluate Deformers (ordinary keyframes + BlendShapes).
        final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> evaluatedDeformers =
                compiled.deformers.isEmpty() ? Map.of() : new HashMap<>(compiled.deformers.size());
        for (McpPoseSnapshotCompiler.CompiledDeformer deformer : compiled.deformers) {
            evaluatedDeformers.put(
                    deformer.node().id(), McpPoseStageEvaluators.evaluateDeformer(deformer, snapshot, resolvedParams));
        }

        // 3. Evaluate Drawables to model-space positions (with optional Form Animation overrides).
        final boolean hasGlues = !compiled.glues.isEmpty();
        final boolean hasAliases = !compiled.aliases.isEmpty();
        final List<McpPoseStageEvaluators.EvaluatedDrawableStage> drawableStages =
                new ArrayList<>(compiled.activeDrawables.size());
        final Map<String, float[]> modelPositionsByDrawableId =
                hasGlues ? new HashMap<>(compiled.activeDrawables.size()) : Map.of();
        for (McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable : compiled.activeDrawables) {
            final DrawableNode drawable = compiledDrawable.node();
            McpPoseStageEvaluators.EvaluatedDrawable eval =
                    McpPoseStageEvaluators.evaluateDrawable(compiledDrawable, snapshot, resolvedParams);
            final DrawableFormOverride formOverride =
                    McpPoseStageEvaluators.lookupFormOverride(formOverrides, drawable);
            float[] localPositions = eval.positions();
            if (formOverride != null) {
                if (formOverride.scope() == AnimationFormScope.LOCAL
                        && formOverride.points() != null
                        && formOverride.points().length == localPositions.length) {
                    localPositions = formOverride.points().clone();
                }
                eval = new McpPoseStageEvaluators.EvaluatedDrawable(
                        localPositions,
                        formOverride.drawOrder().orElse(eval.drawOrder()),
                        formOverride
                                .opacity()
                                .map(McpPoseStageEvaluators::clamp01)
                                .orElse(eval.opacity()),
                        formOverride.multiplyColor().orElse(eval.multiplyColor()),
                        formOverride.screenColor().orElse(eval.screenColor()));
            }
            float[] transformed = McpPoseHierarchyVisuals.applyDeformerChain(
                    localPositions, drawable.parentDeformerId(), evaluatedDeformers);
            if (formOverride != null
                    && formOverride.scope() == AnimationFormScope.GLOBAL
                    && formOverride.points() != null
                    && formOverride.points().length == transformed.length) {
                transformed = formOverride.points().clone();
            }
            if (hasGlues) {
                modelPositionsByDrawableId.put(drawable.id(), transformed);
            }
            drawableStages.add(new McpPoseStageEvaluators.EvaluatedDrawableStage(drawable, eval, transformed));
        }

        // 4. Apply Glue seam vertex blending in model space.
        if (hasGlues) {
            McpPoseStageEvaluators.applyGlues(compiled.glues, modelPositionsByDrawableId, resolvedParams);
        }

        // 5. Finalize RenderMeshes with combined Deformer + Part hierarchy visuals and masks.
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>(drawableStages.size());
        final Map<String, McpMeshRasterizer.RenderMesh> meshById =
                hasAliases ? new HashMap<>(drawableStages.size()) : Map.of();
        final Map<String, DrawableNode> drawableNodeById = hasAliases ? new HashMap<>(drawableStages.size()) : Map.of();
        for (McpPoseStageEvaluators.EvaluatedDrawableStage stage : drawableStages) {
            final DrawableNode drawable = stage.node();
            final McpPoseStageEvaluators.EvaluatedDrawable eval = stage.eval();
            final McpPoseHierarchyVisuals.HierarchyVisual visual = McpPoseHierarchyVisuals.combineFullHierarchyVisual(
                    drawable.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    drawable.maskIds(),
                    drawable.invertedMask(),
                    drawable.parentDeformerId(),
                    drawable.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderMesh rm = new McpMeshRasterizer.RenderMesh(
                    drawable.id(),
                    drawable.name(),
                    drawable.parentDeformerId(),
                    eval.drawOrder(),
                    drawable.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    stage.modelPositions(),
                    drawable.uvs(),
                    drawable.indices(),
                    drawable.pixels(),
                    drawable.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            meshes.add(rm);
            if (hasAliases) {
                meshById.put(rm.id(), rm);
                drawableNodeById.put(drawable.id(), drawable);
            }
        }

        // 6. Evaluate ArtPaths.
        final List<McpMeshRasterizer.RenderArtPath> artPaths = new ArrayList<>(compiled.activeArtPaths.size());
        final Map<String, McpMeshRasterizer.RenderArtPath> artPathById =
                hasAliases ? new HashMap<>(compiled.activeArtPaths.size()) : Map.of();
        final Map<String, ArtPathNode> artPathNodeById =
                hasAliases ? new HashMap<>(compiled.activeArtPaths.size()) : Map.of();
        for (McpPoseSnapshotCompiler.CompiledArtPath compiledPath : compiled.activeArtPaths) {
            final ArtPathNode path = compiledPath.node();
            final McpPoseStageEvaluators.EvaluatedArtPath eval =
                    McpPoseStageEvaluators.evaluateArtPath(compiledPath, snapshot, resolvedParams);
            final List<ArtPathPoint> transformedPts = McpPoseStageEvaluators.transformArtPathPoints(
                    eval.points(), path.parentDeformerId(), evaluatedDeformers);
            final McpPoseHierarchyVisuals.HierarchyVisual visual = McpPoseHierarchyVisuals.combineFullHierarchyVisual(
                    path.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    path.maskIds(),
                    path.invertedMask(),
                    path.parentDeformerId(),
                    path.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderArtPath rap = new McpMeshRasterizer.RenderArtPath(
                    path.id(),
                    path.name(),
                    path.parentDeformerId(),
                    eval.drawOrder(),
                    path.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    path.closed(),
                    path.curveType(),
                    transformedPts,
                    path.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            artPaths.add(rap);
            if (hasAliases) {
                artPathById.put(rap.id(), rap);
                artPathNodeById.put(path.id(), path);
            }
        }

        // 7. Evaluate Model Aliases.
        if (hasAliases) {
            McpPoseStageEvaluators.evaluateAliases(
                    compiled.aliases,
                    snapshot,
                    resolvedParams,
                    evaluatedParts,
                    meshes,
                    artPaths,
                    meshById,
                    artPathById,
                    drawableNodeById,
                    artPathNodeById);
        }

        meshes.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));
        if (!artPaths.isEmpty()) {
            artPaths.sort(Comparator.comparingInt(McpMeshRasterizer.RenderArtPath::drawOrder)
                    .thenComparingInt(McpMeshRasterizer.RenderArtPath::stableOrder));
        }
        final List<McpRasterInspectTypes.DeformerOverlayNode> deformerOverlayNodes =
                McpPoseHierarchyVisuals.buildDeformerOverlayNodes(snapshot, evaluatedDeformers);
        return new EvaluatedScene(
                List.copyOf(meshes), artPaths.isEmpty() ? List.of() : List.copyOf(artPaths), deformerOverlayNodes);
    }

    /**
     * Evaluates all visible drawables at {@code poseValues} off the UI thread and returns
     * draw-order-sorted {@link McpMeshRasterizer.RenderMesh} instances ready for rasterization.
     * @param snapshot the snapshot
     * @param poseValues the pose values
     * @return the result
     */
    public static List<McpMeshRasterizer.RenderMesh> evaluatePose(
            final ModelPoseSnapshot snapshot, final Map<String, Float> poseValues) {
        return evaluatePose(compile(snapshot), poseValues);
    }

    /**
     * Evaluates all visible drawables at {@code poseValues} off the UI thread using a precompiled
     * {@link CompiledPoseSnapshot} and returns draw-order-sorted
     * {@link McpMeshRasterizer.RenderMesh} instances ready for rasterization.
     * @param compiled the compiled
     * @param poseValues the pose values
     * @return the result
     */
    public static List<McpMeshRasterizer.RenderMesh> evaluatePose(
            final CompiledPoseSnapshot compiled, final Map<String, Float> poseValues) {
        return evaluateScene(compiled, poseValues, PoseOverrides.NONE).meshes();
    }

    /**
     * Evaluates all visible drawables at {@code poseValues} with optional animation
     * {@code overrides} off the UI thread using a precompiled {@link CompiledPoseSnapshot}.
     *
     * @param compiled the compiled pose snapshot
     * @param poseValues the parameter pose values
     * @param overrides optional part opacity and Form Animation overrides
     * @return draw-order-sorted render meshes
     */
    public static List<McpMeshRasterizer.RenderMesh> evaluatePose(
            final CompiledPoseSnapshot compiled, final Map<String, Float> poseValues, final PoseOverrides overrides) {
        return evaluateScene(compiled, poseValues, overrides).meshes();
    }

    /**
     * Evaluates only the pruned geometry dependency subgraph at {@code poseValues}, executing
     * required deformers, required drawables with ancestor deformer chains, and ordered filtered
     * Glue seam blending while skipping Parts, hierarchy visual/mask compositing, ArtPaths,
     * Aliases, draw-order sorting, and deformer overlay construction.
     *
     * @param compiled precompiled geometry-only snapshot
     * @param poseValues parameter values for this pose
     * @return evaluated model-space mesh geometries for the pruned subgraph
     */
    public static List<EvaluatedGeometryMesh> evaluateGeometry(
            final CompiledGeometrySnapshot compiled, final Map<String, Float> poseValues) {
        Objects.requireNonNull(compiled, "compiled");
        Objects.requireNonNull(poseValues, "poseValues");
        if (compiled.drawables.isEmpty()) {
            return List.of();
        }
        final ModelPoseSnapshot snapshot = compiled.snapshot;
        final Map<String, Float> resolvedParams =
                new HashMap<>(Math.max(16, (int) (compiled.parameters.size() / 0.75f) + 1));
        for (ParameterSpec spec : compiled.parameters) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // 1. Evaluate required ancestor deformers (ordinary keyframes + BlendShapes).
        final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> evaluatedDeformers = compiled.deformers.isEmpty()
                ? Map.of()
                : new HashMap<>(Math.max(16, (int) (compiled.deformers.size() / 0.75f) + 1));
        for (McpPoseSnapshotCompiler.CompiledDeformer deformer : compiled.deformers) {
            evaluatedDeformers.put(
                    deformer.node().id(), McpPoseStageEvaluators.evaluateDeformer(deformer, snapshot, resolvedParams));
        }

        // 2. Evaluate required drawables' local vertex positions and apply ancestor deformer chains.
        final boolean hasGlues = !compiled.glues.isEmpty();
        final List<EvaluatedGeometryMesh> meshes = new ArrayList<>(compiled.drawables.size());
        final Map<String, float[]> modelPositionsByDrawableId =
                hasGlues ? new HashMap<>(Math.max(16, (int) (compiled.drawables.size() / 0.75f) + 1)) : Map.of();
        for (McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable : compiled.drawables) {
            final DrawableNode drawable = compiledDrawable.node();
            final float[] localPositions =
                    McpPoseStageEvaluators.evaluateDrawablePositions(compiledDrawable, snapshot, resolvedParams);
            final float[] transformed = McpPoseHierarchyVisuals.applyDeformerChain(
                    localPositions, drawable.parentDeformerId(), evaluatedDeformers);
            if (hasGlues) {
                modelPositionsByDrawableId.put(drawable.id(), transformed);
            }
            meshes.add(new EvaluatedGeometryMesh(drawable.id(), drawable.name(), transformed, drawable.indices()));
        }

        // 3. Apply filtered Glue seam vertex blending in original snapshot order.
        if (hasGlues) {
            McpPoseStageEvaluators.applyGlues(compiled.glues, modelPositionsByDrawableId, resolvedParams);
        }

        return List.copyOf(meshes);
    }

    /**
     * Compiles and evaluates only the pruned geometry dependency subgraph for
     * {@code targetDrawableIds} at {@code poseValues}.
     *
     * @param snapshot immutable model pose snapshot
     * @param targetDrawableIds root drawable IDs
     * @param poseValues parameter values for this pose
     * @return evaluated model-space mesh geometries for the pruned subgraph
     */
    public static List<EvaluatedGeometryMesh> evaluateGeometry(
            final ModelPoseSnapshot snapshot,
            final Set<String> targetDrawableIds,
            final Map<String, Float> poseValues) {
        return evaluateGeometry(compileGeometry(snapshot, targetDrawableIds), poseValues);
    }

    /**
     * Evaluates and software-rasterizes one pose into the requested viewport and crop.
     *
     * @param snapshot the snapshot
     * @param poseValues the pose values
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @return the result
     */
    public static BufferedImage renderPose(
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> poseValues,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        return renderPose(compile(snapshot), poseValues, PoseOverrides.NONE, fullWidth, fullHeight, crop);
    }

    /**
     * Evaluates and software-rasterizes one pose with optional animation {@code overrides} into the
     * requested viewport and crop.
     *
     * @param snapshot the snapshot
     * @param poseValues the parameter pose values
     * @param overrides optional part opacity and Form Animation overrides
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @return the rendered image
     */
    public static BufferedImage renderPose(
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> poseValues,
            final PoseOverrides overrides,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        return renderPose(compile(snapshot), poseValues, overrides, fullWidth, fullHeight, crop);
    }

    /**
     * Evaluates and software-rasterizes one pose from a precompiled {@link CompiledPoseSnapshot}
     * into the requested viewport and crop.
     * @param compiled the compiled
     * @param poseValues the pose values
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @return the result
     */
    public static BufferedImage renderPose(
            final CompiledPoseSnapshot compiled,
            final Map<String, Float> poseValues,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        return renderPoseWithTransform(compiled, poseValues, fullWidth, fullHeight, crop)
                .image();
    }

    /**
     * Evaluates and software-rasterizes one pose with optional animation {@code overrides} from a
     * precompiled {@link CompiledPoseSnapshot} into the requested viewport and crop.
     *
     * @param compiled the compiled pose snapshot
     * @param poseValues the parameter pose values
     * @param overrides optional part opacity and Form Animation overrides
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @return the rendered image
     */
    public static BufferedImage renderPose(
            final CompiledPoseSnapshot compiled,
            final Map<String, Float> poseValues,
            final PoseOverrides overrides,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        final EvaluatedScene scene = evaluateScene(compiled, poseValues, overrides);
        return renderEvaluatedScene(scene, compiled.snapshot().viewportRoi(), fullWidth, fullHeight, crop)
                .image();
    }

    /**
     * Evaluates and software-rasterizes one pose from a precompiled {@link CompiledPoseSnapshot}
     * into the default viewport and crop, returning the image, reversible
     * {@link McpMeshRasterizer.ViewTransform}, and clean pre-overlay ARGB pixels.
     *
     * @param compiled precompiled pose snapshot
     * @param poseValues parameter values for this pose
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @return rendered pose with transform and clean ARGB pixels
     */
    public static RenderedPose renderPoseWithTransform(
            final CompiledPoseSnapshot compiled,
            final Map<String, Float> poseValues,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        final EvaluatedScene scene = evaluateScene(compiled, poseValues);
        return renderEvaluatedScene(scene, compiled.snapshot().viewportRoi(), fullWidth, fullHeight, crop);
    }

    /**
     * Software-rasterizes an already evaluated scene into an explicit model-space {@code roi} and
     * pixel {@code crop}, returning the image, reversible {@link McpMeshRasterizer.ViewTransform},
     * and clean pre-overlay ARGB pixels.
     *
     * @param scene evaluated scene for one pose
     * @param roi model-space framing ROI
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @return rendered pose with transform and clean ARGB pixels
     */
    public static RenderedPose renderEvaluatedScene(
            final EvaluatedScene scene,
            final McpMeshRasterizer.ModelRoi roi,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        return renderEvaluatedScene(scene, roi, fullWidth, fullHeight, crop, false);
    }

    /**
     * Software-rasterizes an already evaluated scene into an explicit model-space {@code roi} and
     * pixel {@code crop}, returning the image, reversible {@link McpMeshRasterizer.ViewTransform},
     * and clean pre-overlay ARGB pixels.
     *
     * @param scene evaluated scene for one pose
     * @param roi model-space framing ROI
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @param includeHidden whether meshes and ArtPaths with {@code visibleInHierarchy == false} should be rasterized
     * @return rendered pose with transform and clean ARGB pixels
     */
    public static RenderedPose renderEvaluatedScene(
            final EvaluatedScene scene,
            final McpMeshRasterizer.ModelRoi roi,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final boolean includeHidden) {
        final McpRasterInspectTypes.ViewportRenderResult rendered = McpMeshRasterizer.rasterizeToViewportWithTransform(
                scene.meshes(),
                scene.artPaths(),
                fullWidth,
                fullHeight,
                crop,
                roi.minX(),
                roi.minY(),
                roi.width(),
                roi.height(),
                includeHidden);
        return new RenderedPose(rendered.image(), rendered.transform(), rendered.cleanPixels());
    }

    /**
     * Computes the reversible {@link McpMeshRasterizer.ViewTransform} for a snapshot's default
     * viewport and pixel crop.
     *
     * @param snapshot model pose snapshot
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @return exact reversible view transform
     */
    public static McpMeshRasterizer.ViewTransform computeViewportTransform(
            final ModelPoseSnapshot snapshot,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop) {
        final ViewportBounds vp = snapshot.viewport();
        return McpMeshRasterizer.computeViewportTransform(
                fullWidth, fullHeight, crop, vp.minX(), vp.minY(), vp.width(), vp.height());
    }
}
