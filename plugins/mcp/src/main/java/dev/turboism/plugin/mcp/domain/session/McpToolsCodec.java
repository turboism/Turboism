package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.domain.session.McpTools.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;

import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectResourceSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.PsdDocumentSnapshot;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.TextureAtlasSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** MCP tool catalog and strict argument-to-SDK translation. */

/** Serialization, argument parsing, hierarchy, and schema helpers backing {@link McpTools}. */
final class McpToolsCodec {

    private McpToolsCodec() {}

    static final class ModelObjectHierarchy {
        static final String ROOT_ID = "active-model";

        private final List<ModelObjectDescriptor> descriptors;
        private final Map<ModelObjectReference, ModelObjectDescriptor> byReference;
        private final Map<ModelObjectReference, List<ModelObjectDescriptor>> children;
        private final List<ModelObjectDescriptor> roots;

        ModelObjectHierarchy(
                final List<ModelObjectDescriptor> descriptors,
                final Map<ModelObjectReference, ModelObjectDescriptor> byReference,
                final Map<ModelObjectReference, List<ModelObjectDescriptor>> children,
                final List<ModelObjectDescriptor> roots) {
            this.descriptors = descriptors;
            this.byReference = byReference;
            this.children = children;
            this.roots = roots;
        }

        static ModelObjectHierarchy from(final List<ModelObjectDescriptor> values) {
            final List<ModelObjectDescriptor> descriptors = List.copyOf(values);
            final LinkedHashMap<ModelObjectReference, ModelObjectDescriptor> byReference = new LinkedHashMap<>();
            for (ModelObjectDescriptor descriptor : descriptors) {
                if (byReference.putIfAbsent(descriptor.reference(), descriptor) != null) {
                    throw inconsistent("duplicate object reference " + descriptor.reference());
                }
            }
            final LinkedHashMap<ModelObjectReference, List<ModelObjectDescriptor>> children = new LinkedHashMap<>();
            final ArrayList<ModelObjectDescriptor> roots = new ArrayList<>();
            for (ModelObjectDescriptor descriptor : descriptors) {
                if (descriptor.parent().isEmpty()) {
                    roots.add(descriptor);
                    continue;
                }
                final ModelObjectReference parent = descriptor.parent().orElseThrow();
                if (!byReference.containsKey(parent)) {
                    throw inconsistent(descriptor.reference() + " references absent parent " + parent);
                }
                children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(descriptor);
            }
            final ModelObjectHierarchy hierarchy = new ModelObjectHierarchy(
                    descriptors, Map.copyOf(byReference), immutableChildren(children), List.copyOf(roots));
            for (ModelObjectDescriptor descriptor : descriptors) {
                hierarchy.assertAcyclic(descriptor.reference(), new java.util.LinkedHashSet<>());
            }
            return hierarchy;
        }

        List<ModelObjectDescriptor> descriptors() {
            return descriptors;
        }

        Map<String, Object> root() {
            return linked(
                    entry("id", ROOT_ID),
                    entry("name", "Active Model"),
                    entry("kind", "MODEL"),
                    entry("parentId", null),
                    entry("children", roots.stream().map(this::node).toList()));
        }

        Object findNode(final String id) {
            if (ROOT_ID.equals(id)) return root();
            final List<ModelObjectDescriptor> matches = descriptors.stream()
                    .filter(value -> value.reference().id().equals(id))
                    .toList();
            if (matches.size() > 1) {
                throw new ToolInputException("id is ambiguous across model-object kinds: " + id);
            }
            return matches.isEmpty() ? null : node(matches.get(0));
        }

        Map<String, Object> node(final ModelObjectDescriptor descriptor) {
            return linked(
                    entry("id", descriptor.reference().id()),
                    entry("name", descriptor.name()),
                    entry("kind", descriptor.reference().kind().name()),
                    entry(
                            "parentId",
                            descriptor.parent().map(ModelObjectReference::id).orElse(ROOT_ID)),
                    entry(
                            "children",
                            children.getOrDefault(descriptor.reference(), List.of()).stream()
                                    .map(this::node)
                                    .toList()));
        }

        private void assertAcyclic(
                final ModelObjectReference reference, final java.util.LinkedHashSet<ModelObjectReference> path) {
            if (!path.add(reference)) {
                throw inconsistent("cycle at " + reference);
            }
            for (ModelObjectDescriptor child : children.getOrDefault(reference, List.of())) {
                assertAcyclic(child.reference(), path);
            }
            path.remove(reference);
        }

        static Map<ModelObjectReference, List<ModelObjectDescriptor>> immutableChildren(
                final Map<ModelObjectReference, List<ModelObjectDescriptor>> values) {
            final LinkedHashMap<ModelObjectReference, List<ModelObjectDescriptor>> result = new LinkedHashMap<>();
            values.forEach((key, value) -> result.put(key, List.copyOf(value)));
            return Map.copyOf(result);
        }

        static ModelObjectOperationException inconsistent(final String detail) {
            return new ModelObjectOperationException(
                    ModelObjectOperationException.Code.FAILED,
                    "Authoritative model-object hierarchy is inconsistent: " + detail);
        }
    }

    static ArtMeshGeometry artMeshGeometry(final Map<String, Object> arguments) {
        final Optional<Object> positionsValue = Optional.ofNullable(arguments.get("positions"));
        final Optional<Object> uvsValue = Optional.ofNullable(arguments.get("uvs"));
        final Optional<Object> indicesValue = Optional.ofNullable(arguments.get("triangleIndices"));
        if (positionsValue.isEmpty() && uvsValue.isEmpty() && indicesValue.isEmpty()) {
            return new ArtMeshGeometry(
                    List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                    List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                    List.of(0, 1, 2));
        }
        if (positionsValue.isEmpty() || uvsValue.isEmpty() || indicesValue.isEmpty()) {
            throw new ToolInputException("positions, uvs, and triangleIndices must be supplied together");
        }
        return new ArtMeshGeometry(
                points(positionsValue.orElseThrow(), "positions"),
                points(uvsValue.orElseThrow(), "uvs"),
                integers(indicesValue.orElseThrow(), "triangleIndices"));
    }

    static WarpGrid warpGrid(final Map<String, Object> arguments) {
        final int rows = optionalInteger(arguments, "rows").orElse(2);
        final int columns = optionalInteger(arguments, "columns").orElse(2);
        if (rows < 1 || rows > 64 || columns < 1 || columns > 64) {
            throw new ToolInputException("rows and columns must be between 1 and 64");
        }
        final boolean quadTransform =
                optionalBoolean(arguments, "quadTransform").orElse(false);
        final List<Point2> controlPoints;
        if (arguments.containsKey("controlPoints")) {
            controlPoints = points(arguments.get("controlPoints"), "controlPoints");
        } else {
            final float originX = optionalFloat(arguments, "originX").orElse(0.0f);
            final float originY = optionalFloat(arguments, "originY").orElse(0.0f);
            final float width = optionalFloat(arguments, "width").orElse(1.0f);
            final float height = optionalFloat(arguments, "height").orElse(1.0f);
            if (!(width > 0.0f) || !(height > 0.0f)) {
                throw new ToolInputException("width and height must be positive");
            }
            final ArrayList<Point2> generated = new ArrayList<>((rows + 1) * (columns + 1));
            for (int row = 0; row <= rows; row++) {
                final float y = originY + height * row / rows;
                for (int column = 0; column <= columns; column++) {
                    final float x = originX + width * column / columns;
                    generated.add(new Point2(x, y));
                }
            }
            controlPoints = List.copyOf(generated);
        }
        return new WarpGrid(rows, columns, quadTransform, controlPoints);
    }

    static RotationDeformerForm rotationForm(final Map<String, Object> arguments) {
        return new RotationDeformerForm(
                optionalFloat(arguments, "angle").orElse(0.0f),
                optionalFloat(arguments, "originX").orElse(0.0f),
                optionalFloat(arguments, "originY").orElse(0.0f),
                optionalFloat(arguments, "scale").orElse(1.0f),
                optionalBoolean(arguments, "reflectedX").orElse(false),
                optionalBoolean(arguments, "reflectedY").orElse(false));
    }

    static Optional<ModelObjectReference> optionalParent(final Map<String, Object> arguments) {
        final Object value = arguments.get("parent");
        if (value == null) return Optional.empty();
        return Optional.of(reference(object(value, "parent")));
    }

    static ModelObjectReference reference(final Map<String, Object> values) {
        return new ModelObjectReference(kind(requiredString(values, "kind", 64)), requiredString(values, "id", 256));
    }

    static ModelObjectKind kind(final String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "part" -> ModelObjectKind.PART;
            case "art_mesh", "artmesh" -> ModelObjectKind.ART_MESH;
            case "warp_deformer", "warp" -> ModelObjectKind.WARP_DEFORMER;
            case "rotation_deformer", "rotation" -> ModelObjectKind.ROTATION_DEFORMER;
            case "glue" -> ModelObjectKind.GLUE;
            case "art_path", "artpath" -> ModelObjectKind.ART_PATH;
            case "alias" -> ModelObjectKind.ALIAS;
            default ->
                throw new ToolInputException(
                        "kind must be part, art_mesh, warp_deformer, rotation_deformer, glue, art_path, or alias");
        };
    }

    static Map<String, Object> descriptor(final ModelObjectDescriptor value) {
        return linked(
                entry("kind", wire(value.reference().kind())),
                entry("id", value.reference().id()),
                entry("name", value.name()),
                entry("parent", value.parent().map(McpToolsCodec::reference).orElse(null)));
    }

    static Map<String, Object> reference(final ModelObjectReference value) {
        return linked(entry("kind", wire(value.kind())), entry("id", value.id()));
    }

    static String wire(final ModelObjectKind kind) {
        return switch (kind) {
            case PART -> "part";
            case ART_MESH -> "art_mesh";
            case WARP_DEFORMER -> "warp_deformer";
            case ROTATION_DEFORMER -> "rotation_deformer";
            case GLUE -> "glue";
            case ART_PATH -> "art_path";
            case ALIAS -> "alias";
        };
    }

    static Map<String, Object> parameter(final Parameter value) {
        final ParameterAppearance appearance = value.ui();
        return linked(
                entry("id", value.id().value()),
                entry("name", value.name().orElse("")),
                entry("currentValue", (double) value.getValue()),
                entry("minValue", (double) value.getMinimumValue()),
                entry("maxValue", (double) value.getMaximumValue()),
                entry("defaultValue", (double) value.getDefaultValue()),
                entry("visible", appearance.visible().orElse(false)),
                entry("editable", appearance.editable().orElse(false)));
    }

    static Map<String, Object> clipMaskRecord(final ClipMaskRecord value) {
        return linked(
                entry("guid", value.guid()),
                entry("id", value.id()),
                entry("displayName", value.displayName()),
                entry("inverted", value.inverted()),
                entry("orderedMaskGuids", value.orderedMaskGuids()),
                entry("targetKind", value.targetKind().name()));
    }

    static Map<String, Object> project(final ProjectSnapshot value) {
        return linked(
                entry("projectId", value.projectId()),
                entry("name", value.name()),
                entry(
                        "contents",
                        value.contents().stream()
                                .map(McpToolsCodec::projectContent)
                                .toList()),
                entry(
                        "documents",
                        value.documents().stream().map(McpToolsCodec::document).toList()));
    }

    static Map<String, Object> projectContent(final ProjectContentSnapshot value) {
        return linked(
                entry("contentId", value.contentId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("documentIds", value.documentIds()),
                entry(
                        "resources",
                        value.resources().stream()
                                .map(McpToolsCodec::projectResource)
                                .toList()));
    }

    static Map<String, Object> projectResource(final ProjectResourceSnapshot value) {
        return linked(
                entry("resourceId", value.resourceId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("relativePath", value.relativePath().orElse(null)));
    }

    static Map<String, Object> document(final DocumentSnapshot value) {
        return linked(
                entry("documentId", value.documentId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("relativePath", value.relativePath()),
                entry("contentId", value.contentId().orElse(null)),
                entry("model", value.model().map(McpToolsCodec::model).orElse(null)),
                entry(
                        "animation",
                        value.animation().map(McpToolsCodec::animation).orElse(null)));
    }

    static Map<String, Object> animation(final AnimationSnapshot value) {
        return linked(
                entry("animationId", value.animationId()),
                entry("name", value.name()),
                entry("sceneDocumentIds", value.sceneDocumentIds()),
                entry("activeSceneDocumentId", value.activeSceneDocumentId().orElse(null)));
    }

    static Map<String, Object> model(final ModelSnapshot value) {
        return linked(
                entry("modelId", value.modelId()),
                entry("name", value.name()),
                entry(
                        "objects",
                        value.objects().stream().map(McpToolsCodec::modelObject).toList()),
                entry(
                        "parameters",
                        value.parameters().stream()
                                .map(McpToolsCodec::parameterSnapshot)
                                .toList()),
                entry(
                        "artMeshes",
                        value.artMeshes().stream().map(McpToolsCodec::artMesh).toList()),
                entry(
                        "deformers",
                        value.deformers().stream().map(McpToolsCodec::deformer).toList()));
    }

    static Map<String, Object> modelObject(final ModelObjectSnapshot value) {
        if (value instanceof ParameterSnapshot parameter) return parameterSnapshot(parameter);
        if (value instanceof ArtMeshSnapshot mesh) return artMesh(mesh);
        if (value instanceof DeformerSnapshot deformer) return deformer(deformer);
        throw new IllegalArgumentException(
                "Unsupported model object snapshot: " + value.getClass().getName());
    }

    static Map<String, Object> parameterSnapshot(final ParameterSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("value", value.value()),
                entry("defaultValue", value.defaultValue()),
                entry("minValue", value.minValue()),
                entry("maxValue", value.maxValue()),
                entry("visible", value.visible()),
                entry("editable", value.editable()));
    }

    static Map<String, Object> artMesh(final ArtMeshSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("textureId", value.textureId().orElse(null)),
                entry("visible", value.visible()),
                entry("renderable", value.renderable()));
    }

    static Map<String, Object> deformer(final DeformerSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("type", value.type().name()),
                entry("parentId", value.parentId().orElse(null)),
                entry("childIds", value.childIds()));
    }

    static Map<String, Object> selection(final SelectionSnapshot value) {
        return linked(
                entry("selectedObjectIds", value.selectedObjectIds()),
                entry("activeParameterId", value.activeParameterId().orElse(null)),
                entry("activeArtMeshId", value.activeArtMeshId().orElse(null)),
                entry("activeDeformerId", value.activeDeformerId().orElse(null)));
    }

    static Map<String, Object> psdDocument(final PsdDocumentSnapshot value) {
        return linked(
                entry("documentId", value.documentId()),
                entry("relativePath", value.relativePath()),
                entry(
                        "layers",
                        value.layers().stream().map(McpToolsCodec::psdLayer).toList()));
    }

    static Map<String, Object> psdLayer(final PsdDocumentSnapshot.PsdLayerSnapshot value) {
        return linked(
                entry("layerId", value.layerId()), entry("name", value.name()), entry("visible", value.visible()));
    }

    static Map<String, Object> clipMask(final ClipMaskSnapshot value) {
        return linked(
                entry("targetMeshId", value.targetMeshId()),
                entry("orderedMaskSourceIds", value.orderedMaskSourceIds()),
                entry("inverted", value.inverted()),
                entry("targetKind", value.targetKind().name()));
    }

    static Map<String, Object> textureAtlas(final TextureAtlasSnapshot value) {
        return linked(
                entry("atlasId", value.atlasId()),
                entry("width", value.width()),
                entry("height", value.height()),
                entry("textureIds", value.textureIds()));
    }

    static Map<String, Object> renderStatus(final RenderStatusSnapshot value) {
        return linked(
                entry("rendering", value.rendering()),
                entry("framesPerSecond", value.framesPerSecond()),
                entry("rendererName", value.rendererName()));
    }

    static Map<String, Object> workspace(final WorkspaceSnapshot value) {
        return linked(
                entry("workspaceId", value.workspaceId()),
                entry("displayName", value.displayName()),
                entry("rootRelativePath", value.rootRelativePath()),
                entry("recentProjectIds", value.recentProjectIds()));
    }

    static Map<String, Object> themeStatus(final ThemeStatusSnapshot value) {
        return linked(
                entry("themeId", value.themeId()),
                entry("displayName", value.displayName()),
                entry("dark", value.dark()));
    }

    static <T> Object list(final List<T> values, final Function<T, Map<String, Object>> serializer) {
        return values.isEmpty() ? null : values.stream().map(serializer).toList();
    }

    static boolean containsIgnoreCase(final String text, final String fragment) {
        return text.toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT));
    }

    static List<Point2> points(final Object value, final String label) {
        final List<Object> values = array(value, label);
        final ArrayList<Point2> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            final Map<String, Object> point = object(values.get(index), label + "[" + index + "]");
            only(point, "x", "y");
            result.add(new Point2(requiredFloat(point, "x"), requiredFloat(point, "y")));
        }
        return List.copyOf(result);
    }

    static List<Integer> integers(final Object value, final String label) {
        final List<Object> values = array(value, label);
        final ArrayList<Integer> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            result.add(integer(values.get(index), label + "[" + index + "]"));
        }
        return List.copyOf(result);
    }

    static String requiredString(final Map<String, Object> values, final String key, final int maxLength) {
        final Object value = values.get(key);
        if (!(value instanceof String text)) {
            throw new ToolInputException(key + " must be a string");
        }
        final String normalized = text.strip();
        if (normalized.isEmpty()) throw new ToolInputException(key + " must not be blank");
        if (normalized.length() > maxLength) {
            throw new ToolInputException(key + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }

    static Optional<String> optionalString(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(requiredString(values, key, 256));
    }

    static float requiredFloat(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) throw new ToolInputException(key + " is required");
        return floating(values.get(key), key);
    }

    static Optional<Float> optionalFloat(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(floating(values.get(key), key));
    }

    static float floating(final Object value, final String label) {
        if (!(value instanceof Number number)) {
            throw new ToolInputException(label + " must be a number");
        }
        final float result = number.floatValue();
        if (!Float.isFinite(result)) throw new ToolInputException(label + " must be finite");
        return result;
    }

    static Optional<Integer> optionalInteger(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(integer(values.get(key), key));
    }

    static int integer(final Object value, final String label) {
        try {
            if (value instanceof BigDecimal decimal) return decimal.intValueExact();
            if (value instanceof Byte || value instanceof Short || value instanceof Integer) {
                return ((Number) value).intValue();
            }
            if (value instanceof Long number) return Math.toIntExact(number);
        } catch (ArithmeticException failure) {
            throw new ToolInputException(label + " must be a 32-bit integer");
        }
        throw new ToolInputException(label + " must be an integer");
    }

    static Optional<Boolean> optionalBoolean(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        final Object value = values.get(key);
        if (!(value instanceof Boolean flag)) {
            throw new ToolInputException(key + " must be a boolean");
        }
        return Optional.of(flag);
    }

    static Map<String, Object> object(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new ToolInputException(label + " must be an object");
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new ToolInputException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    static List<Object> array(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new ToolInputException(label + " must be an array");
        }
        return new ArrayList<>(values);
    }

    static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) throw new ToolInputException("unknown argument: " + key);
        }
    }

    static Map<String, Object> tool(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> annotations) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("annotations", annotations));
    }

    static Map<String, Object> createSchema() {
        return McpSchemas.object(
                properties(
                        entry("kind", kindSchema("Object family to create.")),
                        entry("name", stringSchema("Display name.", 1, 256)),
                        entry(
                                "parent",
                                McpSchemas.object(
                                        properties(
                                                entry("kind", kindSchema("Parent object family.")),
                                                entry("id", stringSchema("Parent object ID.", 1, 256))),
                                        List.of("kind", "id"))),
                        entry("parentPartId", stringSchema("Optional parent Part ID for alias creation.", 1, 256)),
                        entry(
                                "referenceObject",
                                McpSchemas.object(
                                        properties(
                                                entry(
                                                        "kind",
                                                        kindSchema("Referenced object family for alias creation.")),
                                                entry("id", stringSchema("Referenced object ID.", 1, 256))),
                                        List.of("kind", "id"))),
                        entry("positions", pointArraySchema("ArtMesh vertex positions.")),
                        entry("uvs", pointArraySchema("ArtMesh UV coordinates.")),
                        entry(
                                "triangleIndices",
                                linked(
                                        entry("type", "array"),
                                        entry("description", "ArtMesh triangle vertex indices."),
                                        entry("items", Map.of("type", "integer", "minimum", 0)))),
                        entry("rows", integerSchema("Warp grid rows.", 1, 64)),
                        entry("columns", integerSchema("Warp grid columns.", 1, 64)),
                        entry("quadTransform", Map.of("type", "boolean")),
                        entry("controlPoints", pointArraySchema("Explicit Warp control points.")),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("width", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("height", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("angle", Map.of("type", "number")),
                        entry("scale", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("reflectedX", Map.of("type", "boolean")),
                        entry("reflectedY", Map.of("type", "boolean"))),
                List.of("kind", "name"));
    }

    static Map<String, Object> pointArraySchema(final String description) {
        return linked(
                entry("type", "array"),
                entry("description", description),
                entry(
                        "items",
                        McpSchemas.object(
                                properties(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))),
                                List.of("x", "y"))));
    }

    static Map<String, Object> kindSchema(final String description) {
        return enumSchema(
                description, List.of("part", "art_mesh", "warp_deformer", "rotation_deformer", "art_path", "alias"));
    }

    static Map<String, Object> enumSchema(final String description, final List<String> values) {
        return linked(entry("type", "string"), entry("description", description), entry("enum", values));
    }

    static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
        return linked(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimum),
                entry("maxLength", maximum));
    }

    static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return linked(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    static final class ToolInputException extends RuntimeException {
        ToolInputException(final String message) {
            super(message);
        }
    }

    @FunctionalInterface
    interface ServiceCall<T> {
        T run() throws CubismServiceException;
    }

    static final class ReadServiceException extends RuntimeException {
        ReadServiceException(final CubismServiceException failure) {
            super(
                    failure.getMessage() == null || failure.getMessage().isBlank()
                            ? "Cubism read service failed"
                            : failure.getMessage());
        }
    }
}
