package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dMeshSource;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dRenderer;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Session-scoped 3D head reference library supporting built-in anime presets and user-authorized
 * external {@code .glb}/{@code .obj} models without exposing filesystem paths.
 */
public final class McpHead3dLibrary implements McpHead3dMeshSource {

    /** Constant or field for load. */
    public static final String LOAD = "turboism.authoring.head3d.load";

    private static final int MAX_PER_SESSION = 8;
    private static final int READ_TIMEOUT_SECONDS = 30;
    private static final int GLB_MAGIC_B0 = 'g';
    private static final int GLB_MAGIC_B1 = 'l';
    private static final int GLB_MAGIC_B2 = 'T';
    private static final int GLB_MAGIC_B3 = 'F';
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("glb", "obj");

    private final UserFileAccessService files;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Map<String, LinkedHashMap<String, McpHead3dMesh>> bySession = new LinkedHashMap<>();

    /**
     * Creates a new {@code McpHead3dLibrary} instance.
     *
     * @param files the files
     * @param grants the grants
     * @param execution the execution
     */
    public McpHead3dLibrary(
            final UserFileAccessService files, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.files = Objects.requireNonNull(files, "files");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Creates an empty library for tests that use built-in presets without external file grants.
     *
     * @return the result
     */
    public static McpHead3dLibrary presetsOnly() {
        return new McpHead3dLibrary();
    }

    private McpHead3dLibrary() {
        this.files = null;
        this.grants = null;
        this.execution = null;
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        if (execution == null) {
            return McpToolCatalog.empty();
        }
        final String capabilityId = "cubism.editor-ui.file-commands";
        final List<String> versions = McpVersionMatrix.capability(capabilityId);
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                loadDefinition(),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        capabilityId,
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                "load",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Loads a user-authorized 3D head reference mesh into the MCP session"))),
                execution,
                this::load)));
    }

    /**
     * Resolves either a session-loaded custom 3D mesh or a built-in anime head preset.
     *
     * @param sessionId the session id
     * @param spec the spec
     * @return the result
     */
    @Override
    public McpHead3dMesh resolve(final String sessionId, final Map<?, ?> spec) {
        if (spec != null && spec.get("referenceId") instanceof String refId && !refId.isBlank()) {
            synchronized (bySession) {
                final Map<String, McpHead3dMesh> map = bySession.get(sessionId);
                final McpHead3dMesh found = map == null ? null : map.get(refId);
                if (found == null) {
                    throw new NoSuchElementException("Unknown 3D head referenceId: " + refId);
                }
                return found;
            }
        }
        final String preset =
                spec != null && spec.get("preset") instanceof String p ? p : McpHead3dMesh.PRESET_STANDARD;
        return McpHead3dMesh.preset(preset);
    }

    /**
     * Registers a parsed custom 3D mesh for a session and returns its opaque handle.
     *
     * @param sessionId the session id
     * @param mesh the mesh
     * @return the result
     */
    public String register(final String sessionId, final McpHead3dMesh mesh) {
        Objects.requireNonNull(mesh, "mesh");
        final String id = "head3d-" + UUID.randomUUID();
        synchronized (bySession) {
            final LinkedHashMap<String, McpHead3dMesh> map =
                    bySession.computeIfAbsent(sessionId, ignored -> new LinkedHashMap<>());
            while (map.size() >= MAX_PER_SESSION) {
                final String oldest = map.keySet().iterator().next();
                map.remove(oldest);
            }
            map.put(id, mesh);
        }
        return id;
    }

    /**
     * Handles drop session.
     *
     * @param sessionId the session id
     */
    public void dropSession(final String sessionId) {
        synchronized (bySession) {
            bySession.remove(sessionId);
        }
    }

    private Map<String, Object> load(final Map<String, Object> args) {
        try {
            final String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) return error("SESSION_REQUIRED", "An active MCP session is required");
            final String grantId = requireText(args.get("grantId"), "grantId", 128);
            final String format =
                    args.get("format") instanceof String f ? f.trim().toLowerCase(Locale.ROOT) : "auto";
            final boolean yUp = !Boolean.FALSE.equals(args.get("yUp"));
            final double yawOffsetDeg = args.get("yawOffsetDeg") instanceof Number n ? n.doubleValue() : 0.0;
            if (!Double.isFinite(yawOffsetDeg) || Math.abs(yawOffsetDeg) > 180.0) {
                throw new IllegalArgumentException("yawOffsetDeg must be in [-180, 180]");
            }
            final byte[] bytes;
            try (McpFileGrantDomain.Lease lease =
                    grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, ALLOWED_EXTENSIONS)) {
                final UserFileReadResult<byte[]> read = files.readBytesBounded(
                                lease.handle(), McpHead3dMesh.MAX_FILE_BYTES)
                        .toCompletableFuture()
                        .get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (read.value().isEmpty() || read.truncated()) {
                    return error("READ_FAILED", "Failed to read authorized 3D head file within 16 MiB budget");
                }
                bytes = read.value().get();
            }
            final boolean isGlb = "glb".equals(format) || ("auto".equals(format) && looksLikeGlb(bytes));
            final McpHead3dMesh mesh = isGlb
                    ? McpHead3dMesh.parseGlb(bytes, yUp, yawOffsetDeg)
                    : McpHead3dMesh.parseObj(bytes, yUp, yawOffsetDeg);
            final String referenceId = register(session, mesh);
            final Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("ok", true);
            payload.put("referenceId", referenceId);
            payload.put("mesh", mesh.summary());
            return McpWriteResults.envelope(payload);
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT", failure.getMessage());
        } catch (Exception failure) {
            return error("UNAVAILABLE", failure.getMessage() == null ? "3D head load failed" : failure.getMessage());
        }
    }

    private static String requireText(final Object raw, final String field, final int maxLen) {
        if (!(raw instanceof String s)
                || s.isBlank()
                || s.length() > maxLen
                || s.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        return s;
    }

    private static boolean looksLikeGlb(final byte[] bytes) {
        return bytes.length >= 4
                && bytes[0] == GLB_MAGIC_B0
                && bytes[1] == GLB_MAGIC_B1
                && bytes[2] == GLB_MAGIC_B2
                && bytes[3] == GLB_MAGIC_B3;
    }

    private static Map<String, Object> error(final String code, final String message) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("error", Map.of("code", code, "message", message == null ? code : message));
        return McpWriteResults.envelope(payload);
    }

    /**
     * Shared JSON Schema for aligning a 3D anime head reference mesh in canvas space.
     *
     * @param includeRenderOptions the include render options
     * @return the result
     */
    public static Map<String, Object> headReferenceSchema(final boolean includeRenderOptions) {
        final Map<String, Object> landmarkProps = new LinkedHashMap<>();
        landmarkProps.put("centerX", Map.of("type", "number", "description", "Canvas X of face symmetry midline."));
        landmarkProps.put(
                "faceHalfWidth",
                Map.of(
                        "type",
                        "number",
                        "exclusiveMinimum",
                        0,
                        "description",
                        "Half width of face silhouette at eye level in canvas pixels."));
        landmarkProps.put("eyeY", Map.of("type", "number", "description", "Canvas Y of eye center line (Y-down)."));
        landmarkProps.put("chinY", Map.of("type", "number", "description", "Canvas Y of chin tip (chinY > eyeY)."));
        landmarkProps.put(
                "neckBaseY",
                Map.of(
                        "type",
                        "number",
                        "description",
                        "Optional canvas Y of collar/neck base where neck stays pinned (default chinY + 0.6*(chinY-eyeY))."));
        landmarkProps.put(
                "cameraDistance",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        2.0,
                        "description",
                        "Optional virtual perspective camera distance in canonical head radii (default 6.0)."));
        final Map<String, Object> landmarks = object(
                java.util.Collections.unmodifiableMap(landmarkProps),
                List.of("centerX", "faceHalfWidth", "eyeY", "chinY"));

        final Map<String, Object> props = new LinkedHashMap<>();
        props.put(
                "preset",
                Map.of(
                        "enum",
                        List.of(McpHead3dMesh.PRESET_STANDARD, McpHead3dMesh.PRESET_CHIBI, McpHead3dMesh.PRESET_SHARP),
                        "description",
                        "Built-in Japanese anime 3D head preset (default anime_standard)."));
        props.put("referenceId", text(1, 128));
        props.put("landmarks", landmarks);
        props.put(
                "yawDeg",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        1,
                        "maximum",
                        60,
                        "description",
                        "Max yaw angle in degrees (default 34)."));
        props.put(
                "pitchDeg",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        1,
                        "maximum",
                        60,
                        "description",
                        "Max pitch angle in degrees (default 26)."));
        props.put(
                "rollDeg",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        1,
                        "maximum",
                        60,
                        "description",
                        "Max roll angle in degrees (default 14)."));
        if (includeRenderOptions) {
            props.put(
                    "mode",
                    Map.of(
                            "enum",
                            List.of(
                                    McpHead3dRenderer.MODE_OVERLAY,
                                    McpHead3dRenderer.MODE_SIDE_BY_SIDE,
                                    McpHead3dRenderer.MODE_REFERENCE_ONLY),
                            "description",
                            "Visual comparison mode: overlay (default), side_by_side, or reference_only."));
            props.put("yawParam", text(1, 256));
            props.put("pitchParam", text(1, 256));
            props.put("rollParam", text(1, 256));
            props.put("yawParamRange", Map.of("type", "number", "exclusiveMinimum", 0));
            props.put("pitchParamRange", Map.of("type", "number", "exclusiveMinimum", 0));
            props.put("rollParamRange", Map.of("type", "number", "exclusiveMinimum", 0));
        }
        return object(java.util.Collections.unmodifiableMap(props), List.of("landmarks"));
    }

    private static Map<String, Object> loadDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("grantId", text(1, 128)),
                        entry("format", enumSchema(List.of("auto", "glb", "obj"))),
                        entry("yUp", Map.of("type", "boolean")),
                        entry("yawOffsetDeg", Map.of("type", "number", "minimum", -180, "maximum", 180))),
                List.of("grantId"));
        final Map<String, Object> okOut = object(
                properties(
                        entry("ok", Map.of("const", true)),
                        entry("referenceId", text(1, 128)),
                        entry("mesh", Map.of("type", "object", "additionalProperties", true))),
                List.of("ok", "referenceId", "mesh"));
        final Map<String, Object> errOut = object(
                properties(
                        entry("ok", Map.of("const", false)),
                        entry(
                                "error",
                                object(
                                        properties(entry("code", text(1, 64)), entry("message", text(1, 512))),
                                        List.of("code", "message")))),
                List.of("ok", "error"));
        return Map.of(
                "name",
                LOAD,
                "title",
                "Load custom 3D head reference model (.glb/.obj)",
                "description",
                "Loads a user-authorized .glb or .obj 3D head mesh from a one-use READ file grant into the current MCP session (normalized to Cubism Y-down space). Returns a referenceId usable in keyforms.manage (project_head_3d) and render.pose_grid (headReference). Built-in presets ('anime_standard', 'anime_chibi', 'anime_sharp') require no load call.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of("oneOf", List.of(okOut, errOut)),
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
}
