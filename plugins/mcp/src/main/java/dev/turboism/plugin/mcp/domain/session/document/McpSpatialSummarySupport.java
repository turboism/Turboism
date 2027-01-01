package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.domain.session.document.McpSpatialSummaryDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Safe-read accessors and tool schema extracted from {@link McpSpatialSummaryDomain}. */
public final class McpSpatialSummarySupport {
    private McpSpatialSummarySupport() {}

    static List<String> safeParameterIds(final Drawable drawable) {
        try {
            return drawable.parameterIds().stream().map(id -> id.value()).toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    static List<String> safeParameterIds(final Deformer deformer) {
        try {
            return deformer.parameterIds().stream().map(id -> id.value()).toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    static ParentRef parentOf(final Deformer deformer) {
        final String parentDeformer = safeParentDeformerId(deformer);
        if (parentDeformer != null) {
            return new ParentRef("deformer", parentDeformer);
        }
        final String parentPart = safeParentPartId(deformer);
        if (parentPart != null) {
            return new ParentRef("part", parentPart);
        }
        return new ParentRef(null, null);
    }

    static String safeName(final Part part) {
        try {
            return part.name();
        } catch (RuntimeException ignored) {
            return part.id().value();
        }
    }

    static String safeName(final Drawable drawable) {
        try {
            return drawable.name();
        } catch (RuntimeException ignored) {
            return drawable.id().value();
        }
    }

    static String safeName(final Deformer deformer) {
        try {
            return deformer.name();
        } catch (RuntimeException ignored) {
            return deformer.id().value();
        }
    }

    static String safeParentPartId(final Part part) {
        try {
            return part.parentId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static String safeParentPartId(final Drawable drawable) {
        try {
            return drawable.parentPartId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static String safeParentPartId(final Deformer deformer) {
        try {
            return deformer.parentPartId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static String safeParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static boolean safeVisible(final Part part) {
        try {
            return part.visible();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static boolean safeVisible(final Drawable drawable) {
        try {
            return drawable.visible();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static int safeDrawOrder(final Drawable drawable) {
        try {
            return drawable.drawOrder();
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    static double safeOpacity(final Drawable drawable) {
        try {
            return drawable.getOpacity();
        } catch (RuntimeException ignored) {
            return 1.0;
        }
    }

    static String optionalText(final Map<String, Object> args, final String key) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        return McpDomainSupport.text(args.get(key), MAX_TEXT_LENGTH);
    }

    static List<String> optionalPartIds(final Map<String, Object> args) {
        if (!args.containsKey("partIds") || args.get("partIds") == null) {
            return null;
        }
        if (!(args.get("partIds") instanceof List<?> raw) || raw.size() > MAX_PART_FILTER_IDS) {
            throw new IllegalArgumentException("partIds must be a list of at most " + MAX_PART_FILTER_IDS + " IDs");
        }
        final List<String> ids = new ArrayList<>(raw.size());
        for (Object item : raw) {
            ids.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return List.copyOf(ids);
    }

    static Map<String, Object> error(final String code, final String message) {
        return envelope(
                linked(entry("ok", false), entry("error", code), entry("message", message == null ? code : message)));
    }

    static Map<String, Object> definition() {
        final Map<String, Object> boundsSchema = object(properties(
                entry("minX", numberSchema()),
                entry("minY", numberSchema()),
                entry("maxX", numberSchema()),
                entry("maxY", numberSchema()),
                entry("width", numberSchema()),
                entry("height", numberSchema()),
                entry("centerX", numberSchema()),
                entry("centerY", numberSchema())));
        final Map<String, Object> nullableBounds = nullable(boundsSchema);

        final Map<String, Object> canvasSchema = nullable(object(properties(
                entry("widthPixels", numberSchema()),
                entry("heightPixels", numberSchema()),
                entry("pixelsPerUnit", numberSchema()),
                entry("originXPixels", numberSchema()),
                entry("originYPixels", numberSchema()))));

        final Map<String, Object> partRowSchema = object(properties(
                entry("id", text(MAX_ID_LENGTH)),
                entry("name", stringSchema()),
                entry("parentId", nullableString()),
                entry("visible", booleanSchema()),
                entry("directArtMeshCount", nonNegativeInteger()),
                entry("totalArtMeshCount", nonNegativeInteger()),
                entry("drawOrderMin", nullable(Map.of("type", "integer"))),
                entry("drawOrderMax", nullable(Map.of("type", "integer"))),
                entry("bounds", nullableBounds)));

        final Map<String, Object> deformerRowSchema = object(
                properties(
                        entry("kind", enumSchema(List.of("warp_deformer", "rotation_deformer"))),
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", stringSchema()),
                        entry("parentKind", nullable(enumSchema(List.of("part", "deformer")))),
                        entry("parentId", nullableString()),
                        entry("storedCoordinateSpace", enumSchema(List.of("WARP_NORMALIZED", "LOCAL_PIXELS"))),
                        entry("bounds", nullableBounds),
                        entry("originX", nullable(numberSchema())),
                        entry("originY", nullable(numberSchema())),
                        entry("angle", nullable(numberSchema())),
                        entry("scale", nullable(numberSchema())),
                        entry("rows", nullableNonNegativeInteger()),
                        entry("columns", nullableNonNegativeInteger()),
                        entry("parameterIds", array(stringSchema()))),
                List.of(
                        "kind",
                        "id",
                        "name",
                        "parentKind",
                        "parentId",
                        "bounds",
                        "originX",
                        "originY",
                        "angle",
                        "scale",
                        "rows",
                        "columns"));

        final Map<String, Object> artMeshRowSchema = object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", stringSchema()),
                        entry("parentPartId", nullableString()),
                        entry("parentDeformerId", nullableString()),
                        entry("visible", booleanSchema()),
                        entry("drawOrder", Map.of("type", "integer")),
                        entry("opacity", numberSchema()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("bounds", nullableBounds),
                        entry("parameterIds", array(stringSchema()))),
                List.of(
                        "id",
                        "name",
                        "parentPartId",
                        "parentDeformerId",
                        "visible",
                        "drawOrder",
                        "opacity",
                        "vertexCount",
                        "bounds"));

        final Map<String, Object> outputFields = properties(
                entry("ok", constant(true)),
                entry("state", McpDocumentFileSchemas.state()),
                entry("coordinateSpace", stringSchema()),
                entry("canvas", canvasSchema),
                entry("modelBounds", nullableBounds),
                entry(
                        "counts",
                        object(properties(
                                entry("parts", nonNegativeInteger()),
                                entry("artMeshes", nonNegativeInteger()),
                                entry("warpDeformers", nonNegativeInteger()),
                                entry("rotationDeformers", nonNegativeInteger())))),
                entry("parts", array(partRowSchema)),
                entry("deformers", array(deformerRowSchema)),
                entry("artMeshes", array(artMeshRowSchema)),
                entry("artMeshesTruncated", booleanSchema()));
        final var requiredFields = List.copyOf(outputFields.keySet());
        outputFields.put(McpListQuery.META, McpListQuery.metadataSchema());
        outputFields.put(McpListQuery.SNAPSHOT_STATE, nullable(McpExpectedState.schema()));
        outputFields.put(McpListQuery.SNAPSHOT_STATE_AVAILABILITY, enumSchema(List.of("AVAILABLE", "UNAVAILABLE")));
        final var okOutput = object(outputFields, requiredFields);

        final Map<String, Object> errOutput = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())));

        return linked(
                entry("name", READ),
                entry("title", "Read model spatial bounding-box summary"),
                entry(
                        "description",
                        "Returns model bounds and counts. Supports partIds and nameContains. " + McpListQuery.HELP
                                + " Choose contains or nameContains. Pages span enabled ArtMeshes, Parts, Warp and Rotation Deformers in that order."),
                entry(
                        "inputSchema",
                        object(
                                McpListQuery.inputs(properties(
                                        entry("documentId", text(MAX_TEXT_LENGTH)),
                                        entry("modelId", text(MAX_TEXT_LENGTH)),
                                        entry("partIds", boundedArray(text(MAX_ID_LENGTH), MAX_PART_FILTER_IDS)),
                                        entry("nameContains", text(MAX_ID_LENGTH)),
                                        entry("includeDescendantParts", booleanSchema()),
                                        entry("includeArtMeshes", booleanSchema()),
                                        entry("includeDeformers", booleanSchema()),
                                        entry("includeBindings", booleanSchema()))),
                                List.of())),
                entry("outputSchema", oneOf(okOutput, errOutput)),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }
}
