package dev.turboism.plugin.mcp.domain.session.reference;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.session.reference.McpReferenceDomain.Reference;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteAdmission;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import java.util.*;
import java.util.function.BiFunction;

/** Adapts explicit source selections to existing native writers. No source coordinates or automatic pairings cross the document boundary. */
public final class McpReferenceTransfers {
    /** Cross-package constant or field for rigging. */
    public static final String PARAMETERS = "turboism.reference.transfer_parameters",
            DEFORMERS = "turboism.reference.transfer_deformers",
            RIGGING = "turboism.reference.transfer_rigging";

    private static final String REF = "referenceId",
            DOC = "documentId",
            MODEL = "modelId",
            SNAPSHOT = "snapshotId",
            IDS = "parameterIds",
            SOURCE = "sourceDeformerId",
            PART = "targetPartId",
            TEMPLATE = "templateId",
            MAPPINGS = "artMeshMappings",
            FROM = "templateArtMeshId",
            TO = "targetArtMeshId",
            ID = "id",
            NAME = "name",
            KIND = "kind",
            OP = "operation",
            OPS = "operations",
            CREATE = "create",
            BATCH = "create_many",
            DEFS = "definitions",
            PARAMS = "parameters",
            DEFS_LIST = "deformers",
            MESHES = "artMeshes",
            TYPE = "type",
            NORMAL = "NORMAL",
            REPEAT = "repeat",
            COMBINED = "combined",
            NORMAL_WIRE = "normal",
            MINIMUM = "minimum",
            DEFAULT = "default",
            MAXIMUM = "maximum",
            MIN_VALUE = "minimumValue",
            MAX_VALUE = "maximumValue",
            DEFAULT_VALUE = "defaultValue",
            FIT = "fitPartIds",
            PARENT = "parent",
            PART_KIND = "part",
            WARP = "warp_deformer",
            ROWS = "rows",
            COLS = "columns",
            MODE = "idMergeMode",
            ADD = "ADD",
            REPLACE = "replaceAutoMappings",
            SELECTED = "targetArtMeshIds",
            OUTPUT = "outputSchema",
            CONTENT = "structuredContent",
            OK = "ok",
            TRUNCATED = "artMeshesTruncated",
            TEMPLATE_MESHES = "templateArtMeshIds",
            TEMPLATE_DEFORMERS = "templateDeformerIds",
            TEMPLATE_PARAMETERS = "templateParameterIds",
            PARTNER = "partnerId",
            INVALID = "Unsupported, missing or ambiguous reference selection";
    private static final int MAX_SELECTION = 128;
    private final McpReferenceDomain references;
    private final McpToolCatalog writers;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpReferenceTransfers} instance.
     *
     * @param references the references
     * @param writers the writers
     * @param execution the execution
     */
    public McpReferenceTransfers(McpReferenceDomain references, McpToolCatalog writers, McpExecutionBridge execution) {
        this.references = references;
        this.writers = writers;
        this.execution = execution;
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                tool(
                        PARAMETERS,
                        "Create selected independent normal parameters in the active target. Use missing IDs only. Supply a fresh target documents.read snapshot.",
                        Map.of(IDS, nonEmptyBoundedArray(id(), MAX_SELECTION)),
                        McpParameterDomain.PARAMETERS_WRITE,
                        McpReferenceTransfers::parameters),
                tool(
                        DEFORMERS,
                        "Fit one reference warp grid or rotation pivot to an explicit target part. Creates a new deformer without reparenting meshes. Supply a fresh target documents.read snapshot.",
                        Map.of(SOURCE, id(), PART, id()),
                        McpProductionDomainCatalog.WRITE,
                        McpReferenceTransfers::deformer),
                tool(
                        RIGGING,
                        "Apply a user-selected template from the reference via explicit ArtMesh pairs and ADD mode. Preview with templates.preview first. Template identity requires user verification. Supply a fresh target documents.read snapshot.",
                        Map.of(
                                TEMPLATE,
                                id(),
                                MAPPINGS,
                                nonEmptyBoundedArray(object(Map.of(FROM, id(), TO, id())), MAX_SELECTION)),
                        McpModelTemplateDomain.APPLY,
                        McpReferenceTransfers::rigging)));
    }

    private McpRegisteredTool tool(
            String name,
            String description,
            Map<String, Object> fields,
            String writer,
            BiFunction<Reference, Map<String, Object>, Map<String, Object>> prepare) {
        var input = Map.of(REF, shortId(), DOC, id(), MODEL, id(), SNAPSHOT, shortId());
        var schema = new LinkedHashMap<String, Object>(input);
        schema.putAll(fields);
        var output = writers.registration(writer).publicDefinition().get(OUTPUT);
        var definition = Map.of(
                "name",
                name,
                "title",
                name,
                "description",
                description,
                "inputSchema",
                object(schema),
                OUTPUT,
                output,
                "annotations",
                Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", false));
        final String capabilityId =
                RIGGING.equals(name) ? "cubism.editor-model.template.write" : "cubism.editor-model.write";
        final List<String> versions = RIGGING.equals(name)
                ? ReviewedVersions.since("5.1.00").stream().sorted().toList()
                : McpVersionMatrix.capability(capabilityId);
        final String operation = name.substring(name.lastIndexOf('.') + 1);
        return McpRegisteredTool.typed(
                definition,
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        capabilityId,
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                operation,
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Reference-assisted transfer operation " + operation))),
                execution,
                args -> {
                    var source = references.requireSource(args);
                    var request = new LinkedHashMap<>(prepare.apply(source, args));
                    if (McpParameterDomain.PARAMETERS_WRITE.equals(writer)
                            || McpProductionDomainCatalog.WRITE.equals(writer)) {
                        request.put(
                                "expectedState",
                                execution.ui(() -> McpExpectedState.capture(references.cubism())
                                        .toMap()));
                    }
                    return McpWriteAdmission.scoped(
                            () -> {
                                references.requireTarget(source, args);
                                if (RIGGING.equals(name)) {
                                    verifyTemplate(source, request);
                                    references.requireTarget(source, args);
                                }
                            },
                            () -> writers.call(writer, request));
                });
    }

    private void verifyTemplate(Reference source, Map<String, Object> request) {
        var preview = writers.registration(McpModelTemplateDomain.PREVIEW)
                .invokeRaw(Map.of(TEMPLATE, request.get(TEMPLATE), SELECTED, request.get(SELECTED)));
        if (!(preview.get(CONTENT) instanceof Map<?, ?> result)
                || !Boolean.TRUE.equals(result.get(OK))
                || !request.get(TEMPLATE).equals(result.get(TEMPLATE))
                || Boolean.TRUE.equals(source.spatial().get(TRUNCATED))
                || !sameIds(source.spatial().get(MESHES), result.get(TEMPLATE_MESHES))
                || !sameIds(source.spatial().get(DEFS_LIST), result.get(TEMPLATE_DEFORMERS))
                || (source.structure() != null
                        && !sameIds(source.structure().get(PARAMS), result.get(TEMPLATE_PARAMETERS)))) {
            throw new IllegalArgumentException(INVALID);
        }
    }

    /**
     * Checks whether parameter rows contain the exact set of template identifiers.
     *
     * @param rows parameter row list
     * @param template template identifier list
     * @return {@code true} when both collections match without duplicates
     */
    public static boolean sameIds(Object rows, Object template) {
        if (!(rows instanceof List<?> entries) || !(template instanceof List<?> ids) || entries.size() != ids.size())
            return false;
        var remaining = new HashSet<>(ids);
        if (remaining.size() != ids.size()) return false;
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> row) || !remaining.remove(row.get(ID))) return false;
        }
        return remaining.isEmpty();
    }

    /**
     * Builds a batch parameter creation payload from a pinned source reference.
     *
     * @param source pinned source reference
     * @param args tool arguments selecting parameter identifiers
     * @return parameter batch write operation payload
     */
    public static Map<String, Object> parameters(Reference source, Map<String, Object> args) {
        if (source.structure() == null) throw new IllegalArgumentException(INVALID);
        var selected = (List<?>) args.get(IDS);
        if (new HashSet<>(selected).size() != selected.size()) throw new IllegalArgumentException(INVALID);
        var definitions = new ArrayList<Map<String, Object>>();
        for (Object id : selected) {
            var row = unique(source.structure(), PARAMS, id);
            if (!NORMAL.equals(row.get(TYPE))
                    || !Boolean.FALSE.equals(row.get(COMBINED))
                    || row.get(PARTNER) != null
                    || !(row.get(REPEAT) instanceof Boolean)
                    || !(row.get(NAME) instanceof String text)
                    || text.isBlank()) throw new IllegalArgumentException(INVALID);
            definitions.add(Map.of(
                    ID,
                    id,
                    NAME,
                    text,
                    TYPE,
                    NORMAL_WIRE,
                    REPEAT,
                    row.get(REPEAT),
                    MIN_VALUE,
                    row.get(MINIMUM),
                    DEFAULT_VALUE,
                    row.get(DEFAULT),
                    MAX_VALUE,
                    row.get(MAXIMUM)));
        }
        return Map.of(OP, BATCH, DEFS, definitions);
    }

    /**
     * Builds a deformer creation payload from a pinned source reference.
     *
     * @param source pinned source reference
     * @param args tool arguments selecting source deformer and target part
     * @return deformer create operation payload
     */
    public static Map<String, Object> deformer(Reference source, Map<String, Object> args) {
        var row = unique(source.spatial(), DEFS_LIST, args.get(SOURCE));
        var part = args.get(PART);
        var op = new LinkedHashMap<String, Object>();
        op.put(OP, CREATE);
        op.put(KIND, row.get(KIND));
        op.put(NAME, row.get(NAME));
        op.put(FIT, List.of(part));
        op.put(PARENT, Map.of(KIND, PART_KIND, ID, part));
        if (WARP.equals(row.get(KIND))) {
            op.put(ROWS, row.get(ROWS));
            op.put(COLS, row.get(COLS));
        }
        return op;
    }

    /**
     * Builds a rigging template transfer payload from a pinned source reference.
     *
     * @param source pinned source reference
     * @param args tool arguments containing template identifier and mesh mappings
     * @return rigging transfer operation payload
     */
    public static Map<String, Object> rigging(Reference source, Map<String, Object> args) {
        var pairs = (List<?>) args.get(MAPPINGS);
        var sources = new HashSet<>();
        var targets = new LinkedHashSet<>();
        for (Object item : pairs) {
            var pair = (Map<?, ?>) item;
            unique(source.spatial(), MESHES, pair.get(FROM));
            if (!sources.add(pair.get(FROM)) || !targets.add(pair.get(TO))) throw new IllegalArgumentException(INVALID);
        }
        return Map.of(
                TEMPLATE,
                args.get(TEMPLATE),
                SELECTED,
                List.copyOf(targets),
                MAPPINGS,
                pairs,
                REPLACE,
                true,
                MODE,
                ADD);
    }

    private static Map<?, ?> unique(Map<String, Object> data, String field, Object id) {
        Map<?, ?> result = null;
        for (Object item : (List<?>) data.get(field)) {
            if (item instanceof Map<?, ?> row && id.equals(row.get(ID))) {
                if (result != null) throw new IllegalArgumentException(INVALID);
                result = row;
            }
        }
        if (result == null) throw new IllegalArgumentException(INVALID);
        return result;
    }
}
