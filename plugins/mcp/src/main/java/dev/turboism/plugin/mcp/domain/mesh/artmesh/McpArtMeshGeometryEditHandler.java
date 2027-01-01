package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryParsers.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine.SolveResult;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.MeshTopologyValidator.QualityReport;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer.SilhouetteSummary;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshComputeException;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DrawOrderShift;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.plugin.CancellationToken;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/** Declarative, auto-mesh, geometry replacement, draw-order, and topology edit handlers for {@link McpArtMeshGeometryDomain}. */
public final class McpArtMeshGeometryEditHandler {

    private final McpArtMeshGeometryDomain domain;

    McpArtMeshGeometryEditHandler(final McpArtMeshGeometryDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> applyDeclarative(final Map<String, Object> args) {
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
            final CubismModel model = domain.context().model();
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
                if (!domain.selectionQuery().isAvailable()) {
                    return envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE));
                }
                final SelectionTargets sel = domain.resolveSelectionTargets(model, includeDescendants);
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

            final AuthoringTransactionService transactions = domain.cubism().authoringTransactions();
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

    Map<String, Object> replaceGeometry(final Map<String, Object> args) {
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

            final var current = domain.context();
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

    Map<String, Object> autoMesh(final Map<String, Object> args) {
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
                if (!domain.autoMeshAlgorithms().isAvailable()) {
                    throw new UnsupportedOperationException("AutoMeshAlgorithmRegistry is unavailable");
                }
                registeredAlgorithm = domain.autoMeshAlgorithms()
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

            final var current = domain.context();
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
            final var transactions = domain.cubism().authoringTransactions();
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

    static Map<String, Object> optionsToMap(final NativeAutoMeshOptions options) {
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
        final var merged =
                new LinkedHashMap<String, String>(domain.autoMeshAlgorithms().parameterValues(algorithm.id()));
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

    Map<String, Object> resizeWithScale(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!RESIZE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final float scaleX = parseFiniteNonZeroFloat(args.get("scaleX"), "scaleX");
            final float scaleY = parseFiniteNonZeroFloat(args.get("scaleY"), "scaleY");
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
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
                    domain.cubism().authoringTransactions(),
                    AuthoringTransactionOptions.of("MCP Resize ArtMesh"),
                    () -> {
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

    Map<String, Object> shiftDrawOrders(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!SHIFT_DRAW_ORDERS_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final CubismModel model = domain.context().model();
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

    Map<String, Object> topologyOp(final Map<String, Object> args) {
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
            final Drawable drawable = domain.context().model().drawables().find(new ArtMeshId(artMeshId));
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
}
