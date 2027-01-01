package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileSchemas;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryQuality;
import dev.turboism.plugin.mcp.geometry.quality.McpKeyformContinuity;
import dev.turboism.plugin.mcp.geometry.quality.McpUvAlphaCoverage;
import dev.turboism.plugin.mcp.geometry.quality.McpWarpQuality;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.mcp.vts.VtsClosedLoopAuditor;
import dev.turboism.plugin.mcp.vts.VtubeJsonConfig;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/** Unified read-only geometry, warp-fold, and keyform-continuity validator across live model objects. */
public final class McpValidationDomain {

    /** Cross-package constant or field for check. */
    public static final String CHECK = "turboism.validation.check";

    /** Cross-package constant for VTS closed-loop face-tracking audit. */
    public static final String VTS_AUDIT = "turboism.validation.vts_audit";

    private static final Set<String> VTUBE_JSON_EXTENSIONS = Set.of("json", "vtube.json");
    private static final int MAX_VTS_OVERRIDES = 64;
    private static final int MAX_VTS_TRACE_INTERVAL = 120;

    private static final String CHECK_GEOMETRY = "geometry";
    private static final String CHECK_WARP = "warp";
    private static final String CHECK_CONTINUITY = "continuity";
    private static final String CHECK_CONTAINMENT = "containment";
    private static final String CHECK_TEXTURE_COVERAGE = "texture_coverage";
    private static final List<String> ALL_CHECKS =
            List.of(CHECK_GEOMETRY, CHECK_WARP, CHECK_CONTINUITY, CHECK_CONTAINMENT, CHECK_TEXTURE_COVERAGE);
    private static final List<String> KINDS = List.of("art_mesh", "warp_deformer", "rotation_deformer");
    private static final int MAX_OBJECTS = 64;
    private static final int MAX_FORMS_PER_OBJECT = 32;
    private static final int DEFAULT_MAX_FINDINGS = 24;
    private static final int MAX_FINDINGS_LIMIT = 200;
    private static final int MAX_RESPONSE_BYTES = 240 * 1024;
    private static final double DEFAULT_MIN_JACOBIAN = 0.05;
    private static final double DEFAULT_MIN_AREA_RATIO = 0.05;
    private static final double DEFAULT_MAX_EDGE_STRETCH = 4.0;
    private static final double DEFAULT_MIN_EDGE_COMPRESSION = 0.25;
    private static final double DEFAULT_MAX_ASPECT_RATIO = 20.0;
    private static final double DEFAULT_MAX_POS_SLOPE = 250.0;
    private static final double DEFAULT_MAX_ANGLE_SLOPE = 90.0;
    private static final double DEFAULT_MAX_SCALE_SLOPE = 2.0;

    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpValidationDomain} instance without file-grant access.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpValidationDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this(null, null, execution, contextSupplier);
    }

    /**
     * Creates a new {@code McpValidationDomain} instance with optional user file-grant access for VTS audits.
     *
     * @param userFiles optional user file access service for reading authorized {@code .vtube.json} grants
     * @param grants optional file grant domain for consuming READ grants
     * @param execution the execution bridge
     * @param contextSupplier the active model context supplier
     */
    public McpValidationDomain(
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.userFiles = userFiles;
        this.grants = grants;
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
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
                        definition(),
                        McpOperationEffect.READ,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "model_validation",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Direct geometry, warp Jacobian, and keyform continuity checks on active model objects."))),
                        execution,
                        this::prepareCheck,
                        this::snapshotCheck,
                        this::computeCheck),
                McpRegisteredTool.typed(
                        vtsAuditDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "vts_closed_loop_audit",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Deterministic 60Hz VTube Studio (.vtube.json) closed-loop face-tracking audit (G-VTS1..G-VTS5)."))),
                        execution,
                        this::vtsAudit)));
    }

    private McpRegisteredTool.PrepareResult<PreparedCheck> prepareCheck(final Map<String, Object> args) {
        try {
            final String kind =
                    args.containsKey("kind") ? McpDomainSupport.text(args.get("kind"), 32) : "warp_deformer";
            if (!KINDS.contains(kind)) {
                throw new IllegalArgumentException("kind must be art_mesh, warp_deformer, or rotation_deformer");
            }
            final List<String> checks = List.copyOf(parseChecks(args.get("checks"), kind));
            final McpUvAlphaCoverage.Thresholds uvThresholds =
                    McpUvAlphaCoverage.Thresholds.parse(args.get("textureCoverageThresholds"));
            final int maxFindings = args.containsKey("maxFindings")
                    ? Math.max(1, Math.min(MAX_FINDINGS_LIMIT, ((Number) args.get("maxFindings")).intValue()))
                    : DEFAULT_MAX_FINDINGS;
            final List<String> explicitObjectIds;
            final boolean all;
            if (args.containsKey("objectIds")) {
                if (!(args.get("objectIds") instanceof List<?> raw) || raw.isEmpty() || raw.size() > MAX_OBJECTS) {
                    throw new IllegalArgumentException("objectIds must contain 1.." + MAX_OBJECTS + " IDs");
                }
                explicitObjectIds = raw.stream()
                        .map(v -> McpDomainSupport.text(v, 256))
                        .distinct()
                        .toList();
                all = false;
            } else if (Boolean.TRUE.equals(args.get("all"))) {
                explicitObjectIds = List.of();
                all = true;
            } else {
                throw new IllegalArgumentException("Specify objectIds or all=true");
            }
            return new McpRegisteredTool.PrepareResult.Ready<>(
                    new PreparedCheck(kind, checks, uvThresholds, maxFindings, explicitObjectIds, all));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failureEnvelope(failure));
        }
    }

    private CheckSnapshot snapshotCheck(final PreparedCheck prepared) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final CubismModel model = active.model();
            final List<String> objectIds =
                    prepared.all() ? resolveAllObjectIds(model, prepared.kind()) : prepared.explicitObjectIds();
            final McpTexturePixelBatch pixelBatch =
                    "art_mesh".equals(prepared.kind()) && prepared.checks().contains(CHECK_TEXTURE_COVERAGE)
                            ? new McpTexturePixelBatch(model)
                            : null;
            final List<ObjectSnapshot> objects = new ArrayList<>(objectIds.size());
            for (String objectId : objectIds) {
                objects.add(captureOne(model, prepared.kind(), objectId, prepared.checks(), pixelBatch));
            }
            return new CheckSnapshot(prepared, active.binding(), List.copyOf(objects), null);
        } catch (RuntimeException failure) {
            return new CheckSnapshot(prepared, null, List.of(), failure);
        }
    }

    private Map<String, Object> computeCheck(final CheckSnapshot snapshot) {
        if (snapshot.failure() != null) {
            if (snapshot.failure() instanceof CancellationException cancelled) {
                throw cancelled;
            }
            return failureEnvelope(snapshot.failure());
        }
        try {
            final PreparedCheck prepared = snapshot.prepared();
            final long[] remainingPixelTestBudget = {McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET};
            final List<Map<String, Object>> results =
                    new ArrayList<>(snapshot.objects().size());
            int totalFindings = 0;
            boolean anyIncomplete = false;
            for (ObjectSnapshot object : snapshot.objects()) {
                McpRequestRegistry.throwIfCancelled();
                final Map<String, Object> row = computeOne(object, prepared, remainingPixelTestBudget);
                totalFindings += ((Number) row.get("findingCount")).intValue();
                if ("INCOMPLETE".equals(row.get("verdict"))) {
                    anyIncomplete = true;
                }
                results.add(row);
            }
            final String verdict = anyIncomplete ? "INCOMPLETE" : totalFindings == 0 ? "PASS" : "FINDINGS";
            final Map<String, Object> response = linked(
                    entry("ok", true),
                    entry("state", snapshot.binding()),
                    entry("kind", prepared.kind()),
                    entry("checks", prepared.checks()),
                    entry("checkedCount", results.size()),
                    entry("totalFindings", totalFindings),
                    entry("verdict", verdict),
                    entry("results", List.copyOf(results)));
            if (McpDomainSupport.bytes(response) > MAX_RESPONSE_BYTES) {
                return envelope(linked(
                        entry("ok", false),
                        entry("error", "BUDGET_EXCEEDED"),
                        entry("message", "Validation response exceeded 240 KiB byte budget")));
            }
            return envelope(response);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private Map<String, Object> vtsAudit(final Map<String, Object> args) {
        try {
            McpRequestRegistry.throwIfCancelled();
            final byte[] vtubeBytes = readVtubeJsonPayload(args);
            final VtubeJsonConfig config = VtubeJsonConfig.parse(vtubeBytes);
            final VtsClosedLoopAuditor.AuditOptions options = parseVtsAuditOptions(args);
            final record UiAuditOutcome(Map<String, Object> state, VtsClosedLoopAuditor.AuditReport report) {}
            final UiAuditOutcome outcome = execution.ui(() -> {
                final McpStoredAuthoringDomain.Context active = contextSupplier.get();
                final VtsClosedLoopAuditor.AuditReport report =
                        VtsClosedLoopAuditor.audit(config, active.model(), options);
                return new UiAuditOutcome(active.binding(), report);
            });
            McpRequestRegistry.throwIfCancelled();
            final VtsClosedLoopAuditor.AuditReport report = outcome.report();
            final int totalViolations = report.gates().stream()
                    .mapToInt(gate -> gate.violations().size())
                    .sum();
            final Map<String, Object> response = linked(
                    entry("ok", true),
                    entry("state", outcome.state()),
                    entry("configName", report.configName()),
                    entry("configModelId", report.configModelId()),
                    entry("effectiveFps", report.effectiveFps()),
                    entry("totalSteps", report.totalSteps()),
                    entry("passed", report.passed()),
                    entry("verdict", report.passed() ? "PASS" : "FINDINGS"),
                    entry("totalViolations", totalViolations),
                    entry(
                            "gates",
                            report.gates().stream()
                                    .map(VtsClosedLoopAuditor.GateResult::toMap)
                                    .toList()));
            if (McpDomainSupport.bytes(response) > MAX_RESPONSE_BYTES) {
                return envelope(linked(
                        entry("ok", false),
                        entry("error", "BUDGET_EXCEEDED"),
                        entry("message", "VTS audit response exceeded 240 KiB byte budget")));
            }
            return envelope(response);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private byte[] readVtubeJsonPayload(final Map<String, Object> args) {
        final Object rawInline = args.get("vtubeJsonContent");
        if (rawInline != null) {
            if (!(rawInline instanceof String inline) || inline.isBlank()) {
                throw new IllegalArgumentException("vtubeJsonContent must be a non-blank JSON string");
            }
            final byte[] bytes = inline.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > VtubeJsonConfig.MAX_VTUBE_JSON_BYTES) {
                throw new IllegalArgumentException(
                        "vtubeJsonContent exceeds " + VtubeJsonConfig.MAX_VTUBE_JSON_BYTES + " bytes");
            }
            return bytes;
        }
        final Object rawGrant = args.get("grantId");
        if (rawGrant == null) {
            throw new IllegalArgumentException("Specify vtubeJsonContent or a READ .vtube.json grantId");
        }
        if (userFiles == null || grants == null) {
            throw new IllegalArgumentException("File grant access is not configured; supply inline vtubeJsonContent");
        }
        final String grantId = McpDomainSupport.text(rawGrant, 128);
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, VTUBE_JSON_EXTENSIONS)) {
            final UserFileReadResult<byte[]> read = execution.stage(
                    () -> userFiles.readBytesBounded(lease.handle(), VtubeJsonConfig.MAX_VTUBE_JSON_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read the authorized .vtube.json payload");
            }
            return read.value().get();
        }
    }

    private static VtsClosedLoopAuditor.AuditOptions parseVtsAuditOptions(final Map<String, Object> args) {
        final List<String> gates;
        if (args.containsKey("gates") && args.get("gates") != null) {
            if (!(args.get("gates") instanceof List<?> rawList) || rawList.isEmpty()) {
                throw new IllegalArgumentException("gates must be a non-empty list of G-VTS1..G-VTS5");
            }
            final List<String> parsed = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                final String gate = McpDomainSupport.text(item, 16);
                if (!VtsClosedLoopAuditor.ALL_GATES.contains(gate)) {
                    throw new IllegalArgumentException("Unsupported VTS gate: " + gate);
                }
                if (!parsed.contains(gate)) {
                    parsed.add(gate);
                }
            }
            gates = List.copyOf(parsed);
        } else {
            gates = List.of();
        }
        final Map<String, String> parameterOverrides =
                parseStringMap(args.get("parameterOverrides"), "parameterOverrides");
        final Map<String, String> meshRoles = parseStringMap(args.get("meshRoles"), "meshRoles");
        final boolean includeTrace = Boolean.TRUE.equals(args.get("includeTrace"));
        final int traceSampleInterval = args.containsKey("traceSampleInterval")
                        && args.get("traceSampleInterval") != null
                ? Math.max(1, Math.min(MAX_VTS_TRACE_INTERVAL, ((Number) args.get("traceSampleInterval")).intValue()))
                : 6;
        final int maxTotalFrames = args.containsKey("maxTotalFrames") && args.get("maxTotalFrames") != null
                ? ((Number) args.get("maxTotalFrames")).intValue()
                : VtsClosedLoopAuditor.AuditOptions.DEFAULT_MAX_TOTAL_FRAMES;
        return new VtsClosedLoopAuditor.AuditOptions(
                gates, parameterOverrides, meshRoles, includeTrace, traceSampleInterval, maxTotalFrames);
    }

    private static Map<String, String> parseStringMap(final Object raw, final String fieldName) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map) || map.size() > MAX_VTS_OVERRIDES) {
            throw new IllegalArgumentException(
                    fieldName + " must be an object with at most " + MAX_VTS_OVERRIDES + " entries");
        }
        final Map<String, String> out = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            final String key = McpDomainSupport.text(entry.getKey(), 128);
            final String value = McpDomainSupport.text(entry.getValue(), 128);
            out.put(key, value);
        }
        return Map.copyOf(out);
    }

    private static Map<String, Object> vtsAuditDefinition() {
        return linked(
                entry("name", VTS_AUDIT),
                entry("title", "Audit VTube Studio closed-loop face tracking"),
                entry(
                        "description",
                        "Runs deterministic 60Hz VTube Studio (.vtube.json) closed-loop face-tracking gates "
                                + "(G-VTS1 nod-to-mouth isolation, G-VTS2 single-eye blink & 16 extreme closure "
                                + "sclera check, G-VTS3 gaze polarity, G-VTS4 blink/speech responsiveness, "
                                + "G-VTS5 pitch gain & brow isolation) using a 1-Euro filter against the active model."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("grantId", id()),
                                        entry("vtubeJsonContent", text(VtubeJsonConfig.MAX_VTUBE_JSON_BYTES)),
                                        entry("gates", boundedArray(enumSchema(VtsClosedLoopAuditor.ALL_GATES), 5)),
                                        entry(
                                                "parameterOverrides",
                                                Map.of("type", "object", "additionalProperties", text(128))),
                                        entry("meshRoles", Map.of("type", "object", "additionalProperties", text(128))),
                                        entry("includeTrace", booleanSchema()),
                                        entry("traceSampleInterval", integer(1, MAX_VTS_TRACE_INTERVAL)),
                                        entry(
                                                "maxTotalFrames",
                                                integer(1, VtsClosedLoopAuditor.AuditOptions.HARD_MAX_TOTAL_FRAMES))),
                                List.of())),
                entry(
                        "outputSchema",
                        oneOf(
                                object(
                                        properties(
                                                entry("ok", constant(true)),
                                                entry("state", McpDocumentFileSchemas.state()),
                                                entry("configName", stringSchema()),
                                                entry("configModelId", stringSchema()),
                                                entry("effectiveFps", nonNegativeInteger()),
                                                entry("totalSteps", nonNegativeInteger()),
                                                entry("passed", booleanSchema()),
                                                entry("verdict", enumSchema(List.of("PASS", "FINDINGS"))),
                                                entry("totalViolations", nonNegativeInteger()),
                                                entry("gates", array(vtsGateSchema()))),
                                        List.of(
                                                "ok",
                                                "state",
                                                "configName",
                                                "configModelId",
                                                "effectiveFps",
                                                "totalSteps",
                                                "passed",
                                                "verdict",
                                                "totalViolations",
                                                "gates")),
                                object(properties(
                                        entry("ok", constant(false)),
                                        entry("error", text(128)),
                                        entry("message", stringSchema()))))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> vtsGateSchema() {
        return object(
                properties(
                        entry("gate", enumSchema(VtsClosedLoopAuditor.ALL_GATES)),
                        entry("title", stringSchema()),
                        entry("passed", booleanSchema()),
                        entry("violationCount", nonNegativeInteger()),
                        entry("metrics", Map.of("type", "object", "additionalProperties", true)),
                        entry("violations", array(Map.of("type", "object", "additionalProperties", true)))),
                List.of("gate", "title", "passed", "violationCount", "metrics", "violations"));
    }

    private static Map<String, Object> failureEnvelope(final RuntimeException failure) {
        final String code = failure instanceof McpStoredAuthoringDomain.NoModel
                ? "NO_ACTIVE_MODEL"
                : failure instanceof NoSuchElementException
                        ? "NOT_FOUND"
                        : failure instanceof IllegalArgumentException ? "INVALID_ARGUMENT" : "VALIDATION_FAILED";
        return envelope(linked(
                entry("ok", false),
                entry("error", code),
                entry("message", failure.getMessage() == null ? code : failure.getMessage())));
    }

    private static ObjectSnapshot captureOne(
            final CubismModel model,
            final String kind,
            final String objectId,
            final List<String> checks,
            final McpTexturePixelBatch pixelBatch) {
        try {
            if ("warp_deformer".equals(kind)) {
                final Deformer deformer = model.deformers().find(new DeformerId(objectId));
                if (!(deformer instanceof WarpDeformer warp)) {
                    throw new IllegalArgumentException("Not a WarpDeformer: " + objectId);
                }
                final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
                final DeformerContainmentReport containment =
                        checks.contains(CHECK_CONTAINMENT) ? warp.validateContainment() : null;
                return new ObjectSnapshot.Warp(objectId, snap, containment);
            }
            if ("art_mesh".equals(kind)) {
                final Drawable drawable = model.drawables().find(new ArtMeshId(objectId));
                final ArtMeshAuthoringSnapshot snap = drawable.authoringSnapshot();
                final McpTexturePixelBatch.TextureSample sample =
                        checks.contains(CHECK_TEXTURE_COVERAGE) ? pixelBatch.sampleOf(drawable) : null;
                return new ObjectSnapshot.ArtMesh(objectId, snap, sample);
            }
            final Deformer deformer = model.deformers().find(new DeformerId(objectId));
            if (!(deformer instanceof RotationDeformer rotation)) {
                throw new IllegalArgumentException("Not a RotationDeformer: " + objectId);
            }
            final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
            return new ObjectSnapshot.Rotation(objectId, snap);
        } catch (RuntimeException failure) {
            final String message =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return new ObjectSnapshot.Failed(objectId, message);
        }
    }

    private static Map<String, Object> computeOne(
            final ObjectSnapshot object, final PreparedCheck prepared, final long[] remainingPixelTestBudget) {
        final List<Map<String, Object>> findings = new ArrayList<>();
        long findingCount = 0;
        String error = null;
        McpUvAlphaCoverage.Report coverageReport = null;
        if (object instanceof ObjectSnapshot.Failed failed) {
            error = failed.error();
        } else {
            final List<String> checks = prepared.checks();
            final int maxFindings = prepared.maxFindings();
            try {
                if (object instanceof ObjectSnapshot.Warp warp) {
                    final WarpAuthoringSnapshot snap = warp.snapshot();
                    if (checks.contains(CHECK_WARP) && !snap.axes().isEmpty()) {
                        final String defaultGuid = defaultWarpFormGuid(snap);
                        final List<String> targets = snap.forms().stream()
                                .map(WarpAuthoringSnapshot.Form::formGuid)
                                .filter(g -> !g.equals(defaultGuid))
                                .limit(MAX_FORMS_PER_OBJECT)
                                .toList();
                        if (defaultGuid != null && !targets.isEmpty()) {
                            final var report = McpWarpQuality.analyze(
                                    snap, defaultGuid, targets, DEFAULT_MIN_JACOBIAN, maxFindings);
                            findingCount += report.findingCount();
                            appendFindings(findings, CHECK_WARP, report.findings(), maxFindings);
                        }
                    }
                    if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                        final var report = McpKeyformContinuity.analyze(
                                snap,
                                new McpKeyformContinuity.Thresholds(
                                        DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                                maxFindings);
                        findingCount += report.findingCount();
                        appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                    }
                    if (checks.contains(CHECK_CONTAINMENT)) {
                        final var containmentFindings = McpWarpQuality.projectContainmentFindings(warp.containment());
                        findingCount += containmentFindings.size();
                        appendFindings(findings, CHECK_CONTAINMENT, containmentFindings, maxFindings);
                    }
                } else if (object instanceof ObjectSnapshot.ArtMesh mesh) {
                    final ArtMeshAuthoringSnapshot snap = mesh.snapshot();
                    if (checks.contains(CHECK_GEOMETRY)) {
                        final var thresholds = new McpGeometryQuality.Thresholds(
                                DEFAULT_MIN_AREA_RATIO,
                                DEFAULT_MAX_EDGE_STRETCH,
                                DEFAULT_MIN_EDGE_COMPRESSION,
                                DEFAULT_MAX_ASPECT_RATIO);
                        final var report =
                                McpGeometryQuality.analyze(snap, true, null, List.of(), thresholds, maxFindings);
                        findingCount += report.findingCount();
                        appendFindings(findings, CHECK_GEOMETRY, report.findings(), maxFindings);
                    }
                    if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                        final var report = McpKeyformContinuity.analyze(
                                snap,
                                new McpKeyformContinuity.Thresholds(
                                        DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                                maxFindings);
                        findingCount += report.findingCount();
                        appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                    }
                    if (checks.contains(CHECK_TEXTURE_COVERAGE)) {
                        final McpTexturePixelBatch.TextureSample sample = mesh.textureSample();
                        final int remainingFindings = Math.max(0, maxFindings - findings.size());
                        coverageReport = McpUvAlphaCoverage.analyze(
                                snap.sourceGeometry(),
                                sample.pixels(),
                                sample.textureInput(),
                                prepared.uvThresholds(),
                                remainingFindings,
                                remainingPixelTestBudget[0]);
                        remainingPixelTestBudget[0] =
                                Math.max(0L, remainingPixelTestBudget[0] - coverageReport.pixelCellsTested());
                        findingCount += coverageReport.findingCount();
                        appendFindings(findings, CHECK_TEXTURE_COVERAGE, coverageReport.findings(), maxFindings);
                    }
                } else if (object instanceof ObjectSnapshot.Rotation rotation) {
                    final RotationAuthoringSnapshot snap = rotation.snapshot();
                    if (checks.contains(CHECK_CONTINUITY) && !snap.axes().isEmpty()) {
                        final var report = McpKeyformContinuity.analyze(
                                snap,
                                new McpKeyformContinuity.Thresholds(
                                        DEFAULT_MAX_POS_SLOPE, DEFAULT_MAX_ANGLE_SLOPE, DEFAULT_MAX_SCALE_SLOPE),
                                maxFindings);
                        findingCount += report.findingCount();
                        appendFindings(findings, CHECK_CONTINUITY, report.findings(), maxFindings);
                    }
                }
            } catch (CancellationException cancelled) {
                throw cancelled;
            } catch (RuntimeException failure) {
                error = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            }
        }
        final String verdict = error != null
                ? "SKIPPED"
                : coverageReport != null && coverageReport.budgetExceeded()
                        ? "INCOMPLETE"
                        : findingCount == 0 ? "PASS" : "FINDINGS";
        final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
        row.put("objectId", object.objectId());
        row.put("findingCount", findingCount);
        row.put("verdict", verdict);
        row.put("error", error);
        row.put("findings", List.copyOf(findings));
        if (coverageReport != null) {
            row.put("textureCoverage", coverageReport.toSummaryMap());
        }
        return row;
    }

    private static void appendFindings(
            final List<Map<String, Object>> target,
            final String category,
            final List<Map<String, Object>> source,
            final int maxFindings) {
        for (Map<String, Object> item : source) {
            if (target.size() >= maxFindings) break;
            final LinkedHashMap<String, Object> enriched = new LinkedHashMap<>(item);
            enriched.put("category", category);
            target.add(enriched);
        }
    }

    private static String defaultWarpFormGuid(final WarpAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(axis -> defaults.put(axis.parameterGuid(), axis.defaultValue()));
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Float.compare(c.value(), defaults.get(c.parameterGuid())) == 0)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    private static Set<String> parseChecks(final Object raw, final String kind) {
        if (raw == null) {
            return switch (kind) {
                case "warp_deformer" -> new LinkedHashSet<>(List.of(CHECK_WARP, CHECK_CONTINUITY));
                case "art_mesh" -> new LinkedHashSet<>(List.of(CHECK_GEOMETRY, CHECK_CONTINUITY));
                default -> new LinkedHashSet<>(List.of(CHECK_CONTINUITY));
            };
        }
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("checks must be a non-empty list");
        }
        final Set<String> result = new LinkedHashSet<>();
        for (Object item : list) {
            final String value = McpDomainSupport.text(item, 32);
            if (!ALL_CHECKS.contains(value)) {
                throw new IllegalArgumentException("Unsupported check: " + value);
            }
            result.add(value);
        }
        return result;
    }

    private static List<String> resolveAllObjectIds(final CubismModel model, final String kind) {
        return switch (kind) {
            case "warp_deformer" ->
                model.warpDeformers().all().stream()
                        .map(w -> w.id().value())
                        .limit(MAX_OBJECTS)
                        .toList();
            case "rotation_deformer" ->
                model.rotationDeformers().all().stream()
                        .map(r -> r.id().value())
                        .limit(MAX_OBJECTS)
                        .toList();
            default ->
                model.drawables().all().stream()
                        .map(d -> d.id().value())
                        .limit(MAX_OBJECTS)
                        .toList();
        };
    }

    private record PreparedCheck(
            String kind,
            List<String> checks,
            McpUvAlphaCoverage.Thresholds uvThresholds,
            int maxFindings,
            List<String> explicitObjectIds,
            boolean all) {}

    private record CheckSnapshot(
            PreparedCheck prepared,
            Map<String, Object> binding,
            List<ObjectSnapshot> objects,
            RuntimeException failure) {}

    private sealed interface ObjectSnapshot {
        String objectId();

        record Warp(String objectId, WarpAuthoringSnapshot snapshot, DeformerContainmentReport containment)
                implements ObjectSnapshot {}

        record ArtMesh(
                String objectId, ArtMeshAuthoringSnapshot snapshot, McpTexturePixelBatch.TextureSample textureSample)
                implements ObjectSnapshot {}

        record Rotation(String objectId, RotationAuthoringSnapshot snapshot) implements ObjectSnapshot {}

        record Failed(String objectId, String error) implements ObjectSnapshot {}
    }

    private static Map<String, Object> definition() {
        return linked(
                entry("name", CHECK),
                entry("title", "Validate model geometry, warp folds, keyform continuity, and UV alpha coverage"),
                entry(
                        "description",
                        "Runs direct warp Jacobian fold checks, ArtMesh topology/overlap checks, bounded UV alpha texture coverage diagnostics (sharing texture reads per authored resource), and keyform slope continuity checks across up to 64 active model objects without requiring prior snapshot tokens."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("kind", enumSchema(KINDS)),
                                        entry("objectIds", nonEmptyBoundedArray(text(256), MAX_OBJECTS)),
                                        entry("all", booleanSchema()),
                                        entry(
                                                "checks",
                                                nonEmptyBoundedArray(enumSchema(ALL_CHECKS), ALL_CHECKS.size())),
                                        entry("textureCoverageThresholds", McpUvAlphaCoverage.thresholdsSchema()),
                                        entry(
                                                "maxFindings",
                                                Map.of(
                                                        "type",
                                                        "integer",
                                                        "minimum",
                                                        1,
                                                        "maximum",
                                                        MAX_FINDINGS_LIMIT))),
                                List.of())),
                entry(
                        "outputSchema",
                        oneOf(
                                object(
                                        properties(
                                                entry("ok", constant(true)),
                                                entry("state", McpDocumentFileSchemas.state()),
                                                entry("kind", enumSchema(KINDS)),
                                                entry("checks", array(enumSchema(ALL_CHECKS))),
                                                entry("checkedCount", nonNegativeInteger()),
                                                entry("totalFindings", nonNegativeInteger()),
                                                entry("verdict", enumSchema(List.of("PASS", "FINDINGS", "INCOMPLETE"))),
                                                entry("results", array(validationResultSchema()))),
                                        List.of(
                                                "ok",
                                                "state",
                                                "kind",
                                                "checks",
                                                "checkedCount",
                                                "totalFindings",
                                                "verdict",
                                                "results")),
                                object(properties(
                                        entry("ok", constant(false)),
                                        entry("error", text(128)),
                                        entry("message", stringSchema()))))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> validationResultSchema() {
        final Map<String, Object> warpFinding = object(properties(
                entry("category", constant(CHECK_WARP)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", stringSchema()),
                entry("row", nonNegativeInteger()),
                entry("column", nonNegativeInteger()),
                entry("controlPointIndices", array(nonNegativeInteger())),
                entry("observedMinimumAbsJacobianRatio", numberSchema()),
                entry("threshold", numberSchema())));
        final Map<String, Object> geometryFinding = object(properties(
                entry("category", constant(CHECK_GEOMETRY)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", nullable(stringSchema())),
                entry("triangleIndex", nullable(nonNegativeInteger())),
                entry("relatedTriangleIndex", nullable(nonNegativeInteger())),
                entry("indices", array(nonNegativeInteger())),
                entry("observed", nullable(numberSchema())),
                entry("threshold", nullable(numberSchema()))));
        final Map<String, Object> continuityFinding = object(properties(
                entry("category", constant(CHECK_CONTINUITY)),
                entry("parameterGuid", stringSchema()),
                entry(
                        "centerCoordinates",
                        array(object(
                                properties(entry("parameterGuid", stringSchema()), entry("value", numberSchema()))))),
                entry("formGuids", array(stringSchema())),
                entry("axisValues", array(numberSchema())),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("component", stringSchema()),
                entry("pointIndex", nullable(nonNegativeInteger())),
                entry("observed", numberSchema()),
                entry("threshold", numberSchema())));
        final Map<String, Object> containmentFinding = object(properties(
                entry("category", constant(CHECK_CONTAINMENT)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("parentDeformerId", stringSchema()),
                entry("childId", stringSchema()),
                entry("childKind", stringSchema()),
                entry("vertexIndex", nonNegativeInteger()),
                entry("evaluatedPosition", object(properties(entry("x", numberSchema()), entry("y", numberSchema())))),
                entry("distanceOutside", numberSchema())));
        final Map<String, Object> textureCoverageFinding = object(properties(
                entry("category", constant(CHECK_TEXTURE_COVERAGE)),
                entry("code", stringSchema()),
                entry("severity", stringSchema()),
                entry("scope", stringSchema()),
                entry("formGuid", nullable(stringSchema())),
                entry("triangleIndex", nullable(nonNegativeInteger())),
                entry("relatedTriangleIndex", nullable(nonNegativeInteger())),
                entry("indices", array(nonNegativeInteger())),
                entry("observed", nullable(numberSchema())),
                entry("threshold", nullable(numberSchema()))));
        return object(
                properties(
                        entry("objectId", stringSchema()),
                        entry("findingCount", nonNegativeInteger()),
                        entry("verdict", enumSchema(List.of("PASS", "FINDINGS", "INCOMPLETE", "SKIPPED"))),
                        entry("error", nullable(stringSchema())),
                        entry(
                                "findings",
                                array(oneOf(
                                        warpFinding,
                                        geometryFinding,
                                        continuityFinding,
                                        containmentFinding,
                                        textureCoverageFinding))),
                        entry("textureCoverage", McpUvAlphaCoverage.summarySchema())),
                List.of("objectId", "findingCount", "verdict", "error", "findings"));
    }
}
