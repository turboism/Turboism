package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.constant;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Typed MCP drawable domain exposing {@link Drawables#all()},
 * {@link Drawables#find(ArtMeshId)}, {@link Drawables#select(List)},
 * {@link Drawables#create(String, Part, int, ArtMeshGeometry)},
 * {@link Drawables#createWithSourceGeometry(String, Part, int, ArtMeshGeometry, List)},
 * {@link Drawables#createHitTest(Drawables.HitTestArtMeshRequest)},
 * and {@link Drawables#remove(Drawable)} with history CAS and explicit delete confirmation.
 */
public final class McpDrawableDomain {

    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.drawables.read";
    /** Cross-package constant or field for select. */
    public static final String SELECT = "turboism.drawables.select";
    /** Cross-package constant or field for write. */
    public static final String WRITE = "turboism.drawables.write";

    private static final String OP_LIST = "list";
    private static final String OP_FIND = "find";
    private static final String OP_CREATE = "create";
    private static final String OP_CREATE_WITH_SOURCE_GEOMETRY = "create_with_source_geometry";
    private static final String OP_CREATE_HIT_TEST = "create_hit_test";
    private static final String OP_REMOVE = "remove";

    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_SELECT_IDS = 4096;
    private static final int MAX_VERTICES = 4096;
    private static final int MAX_INDICES = 24576;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpDrawableDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpDrawableDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.editor-model.drawables.read", SUPPORTED_VERSIONS),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        selectDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact("cubism.editor-model.drawables.select", SUPPORTED_VERSIONS),
                        execution,
                        this::select),
                McpRegisteredTool.typed(
                        writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        writeVersionSupport(),
                        execution,
                        this::write)));
    }

    // ---- read ---------------------------------------------------------------

    private Map<String, Object> read(final Map<String, Object> arguments) {
        try {
            only(arguments, "operation", "id");
            final String operation = requireNonBlank(arguments, "operation", MAX_ID_LENGTH);
            final McpExpectedState.Snapshot state = captureState();
            final Drawables drawables = activeModel().drawables();
            return switch (operation) {
                case OP_LIST -> {
                    if (arguments.containsKey("id")) {
                        throw new DrawableDomainException("INVALID_ARGUMENT", "id is not allowed for operation=list");
                    }
                    final List<Map<String, Object>> projected = drawables.all().stream()
                            .map(McpDrawableDomain::projectDrawable)
                            .toList();
                    yield successEnvelope(linked(
                            entry("ok", true),
                            entry("operation", OP_LIST),
                            entry("state", state.toMap()),
                            entry("drawables", projected),
                            entry("count", projected.size())));
                }
                case OP_FIND -> {
                    final String id = requireNonBlank(arguments, "id", MAX_ID_LENGTH);
                    final Drawable drawable;
                    try {
                        drawable = drawables.find(new ArtMeshId(id));
                    } catch (NoSuchElementException missing) {
                        throw new DrawableDomainException("UNKNOWN_TARGET", "No drawable with id '" + id + "'");
                    }
                    yield successEnvelope(linked(
                            entry("ok", true),
                            entry("operation", OP_FIND),
                            entry("state", state.toMap()),
                            entry("drawable", projectDrawable(drawable))));
                }
                default -> throw new DrawableDomainException("INVALID_ARGUMENT", "operation must be list or find");
            };
        } catch (DrawableDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    // ---- select -------------------------------------------------------------

    private Map<String, Object> select(final Map<String, Object> arguments) {
        try {
            only(arguments, "expectedState", "artMeshIds");
            verifyState(arguments.get("expectedState"));
            final List<ArtMeshId> ids = parseArtMeshIds(arguments.get("artMeshIds"));
            activeModel().drawables().select(ids);
            final McpExpectedState.Snapshot postState = captureState();
            return successEnvelope(linked(
                    entry("ok", true),
                    entry("operation", "select"),
                    entry("selectedIds", ids.stream().map(ArtMeshId::value).toList()),
                    entry("count", ids.size()),
                    entry("postState", postState.toMap())));
        } catch (DrawableDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    // ---- write --------------------------------------------------------------

    private Map<String, Object> write(final Map<String, Object> arguments) {
        try {
            if (!arguments.containsKey("expectedState") || !arguments.containsKey("operation")) {
                throw new DrawableDomainException("INVALID_ARGUMENT", "expectedState and operation are required");
            }
            verifyState(arguments.get("expectedState"));
            final String operation = requireNonBlank(arguments, "operation", MAX_ID_LENGTH);
            final CubismModel model = activeModel();
            final Map<String, Object> payload =
                    switch (operation) {
                        case OP_CREATE -> executeCreate(arguments, model);
                        case OP_CREATE_WITH_SOURCE_GEOMETRY -> executeCreateWithSourceGeometry(arguments, model);
                        case OP_CREATE_HIT_TEST -> executeCreateHitTest(arguments, model);
                        case OP_REMOVE -> executeRemove(arguments, model);
                        default ->
                            throw new DrawableDomainException(
                                    "INVALID_ARGUMENT",
                                    "operation must be one of: " + OP_CREATE + ", " + OP_CREATE_WITH_SOURCE_GEOMETRY
                                            + ", " + OP_CREATE_HIT_TEST + ", " + OP_REMOVE);
                    };
            payload.put("postState", captureState().toMap());
            return successEnvelope(payload);
        } catch (DrawableDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> executeCreate(final Map<String, Object> arguments, final CubismModel model) {
        only(arguments, "expectedState", "operation", "name", "parentPartId", "index", "geometry");
        final String name = requireNonBlank(arguments, "name", MAX_NAME_LENGTH);
        final Part parent = resolveOptionalParent(arguments, model);
        final int index = optionalIndex(arguments);
        final ArtMeshGeometry geometry = parseGeometry(arguments.get("geometry"), "geometry");
        final Drawable created = model.drawables().create(name, parent, index, geometry);
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operation", OP_CREATE);
        out.put("id", created.id().value());
        out.put("name", safeName(created, name));
        out.put("vertexCount", geometry.positions().size());
        out.put("triangleCount", geometry.triangleIndices().size() / 3);
        return out;
    }

    private Map<String, Object> executeCreateWithSourceGeometry(
            final Map<String, Object> arguments, final CubismModel model) {
        only(
                arguments,
                "expectedState",
                "operation",
                "name",
                "parentPartId",
                "index",
                "sourceGeometry",
                "defaultPositions");
        final String name = requireNonBlank(arguments, "name", MAX_NAME_LENGTH);
        final Part parent = resolveOptionalParent(arguments, model);
        final int index = optionalIndex(arguments);
        final ArtMeshGeometry sourceGeometry = parseGeometry(arguments.get("sourceGeometry"), "sourceGeometry");
        final List<Point2> defaultPositions = parsePoints(arguments.get("defaultPositions"), "defaultPositions");
        if (defaultPositions.size() != sourceGeometry.positions().size()) {
            throw new DrawableDomainException(
                    "INVALID_ARGUMENT", "defaultPositions must match sourceGeometry.positions length");
        }
        final Drawable created =
                model.drawables().createWithSourceGeometry(name, parent, index, sourceGeometry, defaultPositions);
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operation", OP_CREATE_WITH_SOURCE_GEOMETRY);
        out.put("id", created.id().value());
        out.put("name", safeName(created, name));
        out.put("vertexCount", sourceGeometry.positions().size());
        out.put("triangleCount", sourceGeometry.triangleIndices().size() / 3);
        return out;
    }

    private Map<String, Object> executeCreateHitTest(final Map<String, Object> arguments, final CubismModel model) {
        only(
                arguments,
                "expectedState",
                "operation",
                "name",
                "id",
                "parentPartId",
                "index",
                "bounds",
                "drawOrder",
                "opacity");
        final String name = requireNonBlank(arguments, "name", MAX_NAME_LENGTH);
        final Optional<ArtMeshId> customId =
                optionalNonBlank(arguments, "id", MAX_ID_LENGTH).map(ArtMeshId::new);
        final Optional<PartId> parentPartId =
                optionalNonBlank(arguments, "parentPartId", MAX_ID_LENGTH).map(PartId::new);
        final int index = optionalIndex(arguments);
        if (index < Drawables.HitTestArtMeshRequest.APPEND_INDEX) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "index must be >= -1");
        }
        final Optional<Drawables.HitTestBounds> bounds = optionalBounds(arguments.get("bounds"));
        final OptionalInt drawOrder = optionalDrawOrder(arguments);
        final Optional<Float> opacity = optionalOpacity(arguments);

        final Drawables.HitTestArtMeshRequest request;
        try {
            request = new Drawables.HitTestArtMeshRequest(
                    name, customId, parentPartId, index, bounds, drawOrder, opacity);
        } catch (IllegalArgumentException invalid) {
            throw new DrawableDomainException("INVALID_ARGUMENT", invalid.getMessage());
        }

        final Drawable created = model.drawables().createHitTest(request);
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operation", OP_CREATE_HIT_TEST);
        out.put("id", created.id().value());
        out.put("name", safeName(created, name));
        out.put("drawOrder", safeDrawOrder(created, request.effectiveDrawOrder()));
        out.put("opacity", safeOpacity(created, request.effectiveOpacity()));
        out.put("isHitTest", safeIsHitTest(created, true));
        return out;
    }

    private Map<String, Object> executeRemove(final Map<String, Object> arguments, final CubismModel model) {
        only(arguments, "expectedState", "operation", "id", "confirmDelete");
        final String id = requireNonBlank(arguments, "id", MAX_ID_LENGTH);
        if (!Boolean.TRUE.equals(arguments.get("confirmDelete"))) {
            throw new DrawableDomainException(
                    "CONFIRM_DELETE_REQUIRED", "Removing a drawable requires explicit confirmDelete=true");
        }
        final Drawable target;
        try {
            target = model.drawables().find(new ArtMeshId(id));
        } catch (NoSuchElementException missing) {
            throw new DrawableDomainException("UNKNOWN_TARGET", "No drawable with id '" + id + "'");
        }
        model.drawables().remove(target);
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operation", OP_REMOVE);
        out.put("id", id);
        return out;
    }

    // ---- helpers ------------------------------------------------------------

    private McpExpectedState.Snapshot captureState() {
        try {
            return McpExpectedState.capture(cubism);
        } catch (McpExpectedState.ValidationException failure) {
            throw new DrawableDomainException(failure.code(), failure.getMessage());
        }
    }

    private void verifyState(final Object rawExpectedState) {
        try {
            McpExpectedState.verify(cubism, rawExpectedState);
        } catch (McpExpectedState.ValidationException mismatch) {
            throw new DrawableDomainException(mismatch.code(), mismatch.getMessage());
        }
    }

    private CubismModel activeModel() {
        try {
            return cubism.model().active();
        } catch (IllegalStateException unavailable) {
            throw new DrawableDomainException("NO_ACTIVE_MODEL", "Active Cubism model is unavailable");
        }
    }

    private static Part resolveOptionalParent(final Map<String, Object> arguments, final CubismModel model) {
        final Object raw = arguments.get("parentPartId");
        if (raw == null) return null;
        if (!(raw instanceof String id) || id.isBlank()) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "parentPartId must be a non-blank string or omitted");
        }
        if (id.length() > MAX_ID_LENGTH) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "parentPartId exceeds max length");
        }
        try {
            return model.parts().find(new PartId(id));
        } catch (NoSuchElementException missing) {
            throw new DrawableDomainException("UNKNOWN_TARGET", "No parent part with id '" + id + "'");
        }
    }

    private static int optionalIndex(final Map<String, Object> arguments) {
        if (!arguments.containsKey("index") || arguments.get("index") == null) return -1;
        return exactInt(arguments.get("index"), "index");
    }

    private static Optional<String> optionalNonBlank(
            final Map<String, Object> values, final String key, final int maxLen) {
        if (!values.containsKey(key) || values.get(key) == null) {
            return Optional.empty();
        }
        return Optional.of(requireNonBlank(values, key, maxLen));
    }

    private static Optional<Drawables.HitTestBounds> optionalBounds(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new DrawableDomainException(
                    "INVALID_ARGUMENT", "bounds must be an object with keys x, y, width, height");
        }
        if (!map.keySet().equals(Set.of("x", "y", "width", "height"))) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "bounds must have exact keys x, y, width, height");
        }
        final float x = finiteFloat(map.get("x"), "bounds.x");
        final float y = finiteFloat(map.get("y"), "bounds.y");
        final float width = finiteFloat(map.get("width"), "bounds.width");
        final float height = finiteFloat(map.get("height"), "bounds.height");
        if (width <= 0.0f || height <= 0.0f) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "bounds.width and bounds.height must be positive");
        }
        return Optional.of(new Drawables.HitTestBounds(x, y, width, height));
    }

    private static OptionalInt optionalDrawOrder(final Map<String, Object> arguments) {
        if (!arguments.containsKey("drawOrder") || arguments.get("drawOrder") == null) {
            return OptionalInt.empty();
        }
        final int order = exactInt(arguments.get("drawOrder"), "drawOrder");
        if (order < Drawables.HitTestArtMeshRequest.MIN_DRAW_ORDER
                || order > Drawables.HitTestArtMeshRequest.MAX_DRAW_ORDER) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "drawOrder must be in [0, 1000]");
        }
        return OptionalInt.of(order);
    }

    private static Optional<Float> optionalOpacity(final Map<String, Object> arguments) {
        if (!arguments.containsKey("opacity") || arguments.get("opacity") == null) {
            return Optional.empty();
        }
        final float alpha = finiteFloat(arguments.get("opacity"), "opacity");
        if (alpha < 0.0f || alpha > 1.0f) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "opacity must be in [0, 1]");
        }
        return Optional.of(alpha);
    }

    private static List<ArtMeshId> parseArtMeshIds(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "artMeshIds must be an array");
        }
        if (list.size() > MAX_SELECT_IDS) {
            throw new DrawableDomainException("INVALID_ARGUMENT", "artMeshIds exceeds maximum of " + MAX_SELECT_IDS);
        }
        final List<ArtMeshId> ids = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ID_LENGTH) {
                throw new DrawableDomainException("INVALID_ARGUMENT", "artMeshIds entries must be non-blank strings");
            }
            ids.add(new ArtMeshId(text));
        }
        return List.copyOf(ids);
    }

    private static ArtMeshGeometry parseGeometry(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an object");
        }
        final Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!(e.getKey() instanceof String key)) {
                throw new DrawableDomainException("INVALID_ARGUMENT", label + " keys must be strings");
            }
            values.put(key, e.getValue());
        }
        only(values, "positions", "uvs", "triangleIndices");
        final List<Point2> positions = parsePoints(values.get("positions"), label + ".positions");
        final List<Point2> uvs = parseUvs(values.get("uvs"), label + ".uvs");
        final List<Integer> indices = parseIndices(values.get("triangleIndices"), label + ".triangleIndices");
        try {
            return new ArtMeshGeometry(positions, uvs, indices);
        } catch (IllegalArgumentException invalid) {
            throw new DrawableDomainException("INVALID_ARGUMENT", invalid.getMessage());
        }
    }

    private static List<Point2> parsePoints(final Object raw, final String label) {
        if (!(raw instanceof List<?> list)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an array");
        }
        if (list.size() > MAX_VERTICES) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " exceeds max of " + MAX_VERTICES);
        }
        final List<Point2> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DrawableDomainException("INVALID_ARGUMENT", label + " entries must be {x, y} objects");
            }
            if (!map.keySet().equals(Set.of("x", "y"))) {
                throw new DrawableDomainException("INVALID_ARGUMENT", label + " entries must have exact keys x, y");
            }
            points.add(new Point2(finiteFloat(map.get("x"), label + ".x"), finiteFloat(map.get("y"), label + ".y")));
        }
        return List.copyOf(points);
    }

    private static List<Point2> parseUvs(final Object raw, final String label) {
        if (!(raw instanceof List<?> list)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an array");
        }
        if (list.size() > MAX_VERTICES) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " exceeds max of " + MAX_VERTICES);
        }
        final List<Point2> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DrawableDomainException("INVALID_ARGUMENT", label + " entries must be {u, v} objects");
            }
            if (!map.keySet().equals(Set.of("u", "v"))) {
                throw new DrawableDomainException("INVALID_ARGUMENT", label + " entries must have exact keys u, v");
            }
            points.add(new Point2(finiteFloat(map.get("u"), label + ".u"), finiteFloat(map.get("v"), label + ".v")));
        }
        return List.copyOf(points);
    }

    private static List<Integer> parseIndices(final Object raw, final String label) {
        if (!(raw instanceof List<?> list)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an array");
        }
        if (list.size() > MAX_INDICES) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " exceeds max of " + MAX_INDICES);
        }
        final List<Integer> result = new ArrayList<>(list.size());
        for (Object item : list) {
            result.add(exactInt(item, label));
        }
        return List.copyOf(result);
    }

    private static float finiteFloat(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be finite");
        }
        return value;
    }

    private static int exactInt(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an integer");
        }
        try {
            return new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new DrawableDomainException("INVALID_ARGUMENT", label + " must be an integer");
        }
    }

    private static Map<String, Object> projectDrawable(final Drawable drawable) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", drawable.id().value());
        out.put("name", safeName(drawable, drawable.id().value()));
        out.put("textureIndex", drawable.textureIndex());
        out.put("drawOrder", drawable.drawOrder());
        out.put("renderOrder", drawable.renderOrder());
        out.put("opacity", drawable.getOpacity());
        out.put("blendMode", drawable.blendMode().name());
        try {
            drawable.parentPartId().ifPresent(part -> out.put("parentPartId", part.value()));
        } catch (UnsupportedOperationException ignored) {
            // Optional on minimal hosts.
        }
        try {
            drawable.parentDeformerId().ifPresent(def -> out.put("parentDeformerId", def.value()));
        } catch (UnsupportedOperationException ignored) {
            // Optional on minimal hosts.
        }
        try {
            out.put("isHitTest", drawable.isHitTest());
        } catch (UnsupportedOperationException ignored) {
            // Optional on minimal hosts.
        }
        out.put("vertexCount", drawable.vertexPositions().size() / 2);
        out.put("triangleCount", drawable.indices().size() / 3);
        return out;
    }

    private static int safeDrawOrder(final Drawable drawable, final int fallback) {
        try {
            return drawable.drawOrder();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static float safeOpacity(final Drawable drawable, final float fallback) {
        try {
            return drawable.getOpacity();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static boolean safeIsHitTest(final Drawable drawable, final boolean fallback) {
        try {
            return drawable.isHitTest();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static String safeName(final Drawable drawable, final String fallback) {
        try {
            final String name = drawable.name();
            return name != null && !name.isBlank() ? name : fallback;
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> names = Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new DrawableDomainException("INVALID_ARGUMENT", "unknown argument: " + key);
            }
        }
    }

    private static String requireNonBlank(final Map<String, Object> values, final String key, final int maxLen) {
        final Object raw = values.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new DrawableDomainException("INVALID_ARGUMENT", key + " must be a non-blank string");
        }
        if (text.codePointCount(0, text.length()) > maxLen) {
            throw new DrawableDomainException("INVALID_ARGUMENT", key + " exceeds max length of " + maxLen);
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            throw new DrawableDomainException("INVALID_ARGUMENT", key + " must not contain control characters");
        }
        return text;
    }

    private static String classifyFailure(final RuntimeException failure) {
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            return "DRAWABLE_PROVIDER_UNAVAILABLE";
        }
        if (failure instanceof NoSuchElementException) {
            return "UNKNOWN_TARGET";
        }
        if (failure instanceof IllegalArgumentException) {
            return "INVALID_ARGUMENT";
        }
        return "DRAWABLE_OPERATION_FAILED";
    }

    private static String safeMessage(final RuntimeException failure) {
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "Drawable access is not permitted";
        }
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            return "Drawable operation is unavailable on the active Cubism host";
        }
        return failure.getMessage() != null && !failure.getMessage().isBlank()
                ? failure.getMessage()
                : "Drawable operation failed";
    }

    private static Map<String, Object> successEnvelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                false);
    }

    private static Map<String, Object> failureEnvelope(final String code, final String message) {
        final Map<String, Object> output = linked(entry("ok", false), entry("code", code), entry("message", message));
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                true);
    }

    private static final class DrawableDomainException extends RuntimeException {
        private final String code;

        DrawableDomainException(final String code, final String message) {
            super(message);
            this.code = code;
        }
    }

    // ---- schemas & version support ------------------------------------------

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                "cubism.editor-model.drawables.write",
                SUPPORTED_VERSIONS,
                List.of(OP_CREATE, OP_CREATE_WITH_SOURCE_GEOMETRY, OP_CREATE_HIT_TEST, OP_REMOVE).stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed single-drawable authoring write under native Undo and transaction support."))
                        .toList());
    }

    private static Map<String, Object> idSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_ID_LENGTH));
    }

    private static Map<String, Object> nameSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_NAME_LENGTH));
    }

    private static Map<String, Object> pointSchema() {
        return object(
                linked(entry("x", linked(entry("type", "number"))), entry("y", linked(entry("type", "number")))),
                List.of("x", "y"));
    }

    private static Map<String, Object> uvSchema() {
        return object(
                linked(entry("u", linked(entry("type", "number"))), entry("v", linked(entry("type", "number")))),
                List.of("u", "v"));
    }

    private static Map<String, Object> geometrySchema() {
        return object(
                linked(
                        entry(
                                "positions",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_VERTICES),
                                        entry("items", pointSchema()))),
                        entry(
                                "uvs",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_VERTICES),
                                        entry("items", uvSchema()))),
                        entry(
                                "triangleIndices",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_INDICES),
                                        entry("items", linked(entry("type", "integer"), entry("minimum", 0)))))),
                List.of("positions", "uvs", "triangleIndices"));
    }

    private static Map<String, Object> boundsSchema() {
        return object(
                linked(
                        entry("x", linked(entry("type", "number"))),
                        entry("y", linked(entry("type", "number"))),
                        entry("width", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("height", linked(entry("type", "number"), entry("exclusiveMinimum", 0)))),
                List.of("x", "y", "width", "height"));
    }

    private static Map<String, Object> drawableSummarySchema() {
        return object(
                linked(
                        entry("id", idSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("textureIndex", linked(entry("type", "integer"))),
                        entry("drawOrder", linked(entry("type", "integer"))),
                        entry("renderOrder", linked(entry("type", "integer"))),
                        entry("opacity", linked(entry("type", "number"))),
                        entry("blendMode", linked(entry("type", "string"))),
                        entry("parentPartId", idSchema()),
                        entry("parentDeformerId", idSchema()),
                        entry("isHitTest", linked(entry("type", "boolean"))),
                        entry("vertexCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("triangleCount", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of(
                        "id",
                        "name",
                        "textureIndex",
                        "drawOrder",
                        "renderOrder",
                        "opacity",
                        "blendMode",
                        "vertexCount",
                        "triangleCount"));
    }

    private static Map<String, Object> failureOutputSchema() {
        return object(
                linked(
                        entry("ok", constant(false)),
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("ok", "code", "message"));
    }

    private static Map<String, Object> readDefinition() {
        final Map<String, Object> listInput =
                object(linked(entry("operation", constant(OP_LIST))), List.of("operation"));
        final Map<String, Object> findInput = object(
                linked(entry("operation", constant(OP_FIND)), entry("id", idSchema())), List.of("operation", "id"));
        final Map<String, Object> listOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_LIST)),
                        entry("state", McpExpectedState.schema()),
                        entry("drawables", array(drawableSummarySchema())),
                        entry("count", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of("ok", "operation", "state", "drawables", "count"));
        final Map<String, Object> findOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_FIND)),
                        entry("state", McpExpectedState.schema()),
                        entry("drawable", drawableSummarySchema())),
                List.of("ok", "operation", "state", "drawable"));
        return linked(
                entry("name", READ),
                entry("title", "Read drawables"),
                entry(
                        "description",
                        "Lists all drawables or finds a single drawable by ArtMesh ID on the active model, returning "
                                + "the current state token for compare-and-set writes."),
                entry(
                        "inputSchema",
                        linked(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        linked(
                                                entry("operation", enumSchema(List.of(OP_LIST, OP_FIND))),
                                                entry("id", idSchema()))),
                                entry("required", List.of("operation")),
                                entry("oneOf", List.of(listInput, findInput)))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(listOk, findOk, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> selectDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("select")),
                        entry("selectedIds", array(idSchema())),
                        entry("count", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("postState", McpExpectedState.schema())),
                List.of("ok", "operation", "selectedIds", "count", "postState"));
        return linked(
                entry("name", SELECT),
                entry("title", "Select drawables"),
                entry(
                        "description",
                        "Replaces the active editor selection with the specified ArtMesh IDs (transient non-undoable "
                                + "UI side effect; not transaction-eligible)."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("expectedState", McpExpectedState.schema()),
                                        entry(
                                                "artMeshIds",
                                                linked(
                                                        entry("type", "array"),
                                                        entry("maxItems", MAX_SELECT_IDS),
                                                        entry("items", idSchema())))),
                                List.of("expectedState", "artMeshIds"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> writeDefinition() {
        final Map<String, Object> createInput = object(
                linked(
                        entry("expectedState", McpExpectedState.schema()),
                        entry("operation", constant(OP_CREATE)),
                        entry("name", nameSchema()),
                        entry("parentPartId", idSchema()),
                        entry("index", linked(entry("type", "integer"))),
                        entry("geometry", geometrySchema())),
                List.of("expectedState", "operation", "name", "geometry"));
        final Map<String, Object> createWithSourceInput = object(
                linked(
                        entry("expectedState", McpExpectedState.schema()),
                        entry("operation", constant(OP_CREATE_WITH_SOURCE_GEOMETRY)),
                        entry("name", nameSchema()),
                        entry("parentPartId", idSchema()),
                        entry("index", linked(entry("type", "integer"))),
                        entry("sourceGeometry", geometrySchema()),
                        entry(
                                "defaultPositions",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_VERTICES),
                                        entry("items", pointSchema())))),
                List.of("expectedState", "operation", "name", "sourceGeometry", "defaultPositions"));
        final Map<String, Object> createHitTestInput = object(
                linked(
                        entry("expectedState", McpExpectedState.schema()),
                        entry("operation", constant(OP_CREATE_HIT_TEST)),
                        entry("name", nameSchema()),
                        entry("id", idSchema()),
                        entry("parentPartId", idSchema()),
                        entry("index", linked(entry("type", "integer"), entry("minimum", -1))),
                        entry("bounds", boundsSchema()),
                        entry(
                                "drawOrder",
                                linked(
                                        entry("type", "integer"),
                                        entry("minimum", Drawables.HitTestArtMeshRequest.MIN_DRAW_ORDER),
                                        entry("maximum", Drawables.HitTestArtMeshRequest.MAX_DRAW_ORDER))),
                        entry("opacity", linked(entry("type", "number"), entry("minimum", 0), entry("maximum", 1)))),
                List.of("expectedState", "operation", "name"));
        final Map<String, Object> removeInput = object(
                linked(
                        entry("expectedState", McpExpectedState.schema()),
                        entry("operation", constant(OP_REMOVE)),
                        entry("id", idSchema()),
                        entry("confirmDelete", linked(entry("type", "boolean")))),
                List.of("expectedState", "operation", "id"));

        final Map<String, Object> createOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", enumSchema(List.of(OP_CREATE, OP_CREATE_WITH_SOURCE_GEOMETRY))),
                        entry("id", idSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("vertexCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("triangleCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("postState", McpExpectedState.schema())),
                List.of("ok", "operation", "id", "name", "vertexCount", "triangleCount", "postState"));
        final Map<String, Object> createHitTestOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_CREATE_HIT_TEST)),
                        entry("id", idSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("drawOrder", linked(entry("type", "integer"))),
                        entry("opacity", linked(entry("type", "number"))),
                        entry("isHitTest", linked(entry("type", "boolean"))),
                        entry("postState", McpExpectedState.schema())),
                List.of("ok", "operation", "id", "name", "drawOrder", "opacity", "isHitTest", "postState"));
        final Map<String, Object> removeOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_REMOVE)),
                        entry("id", idSchema()),
                        entry("postState", McpExpectedState.schema())),
                List.of("ok", "operation", "id", "postState"));

        return linked(
                entry("name", WRITE),
                entry("title", "Create or remove a drawable"),
                entry(
                        "description",
                        "Creates a single ArtMesh drawable (create, create_with_source_geometry, or create_hit_test) "
                                + "or removes an existing drawable (remove, requiring confirmDelete=true) under native "
                                + "Undo with expectedState compare-and-set."),
                entry(
                        "inputSchema",
                        linked(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        linked(
                                                entry("expectedState", McpExpectedState.schema()),
                                                entry(
                                                        "operation",
                                                        enumSchema(List.of(
                                                                OP_CREATE,
                                                                OP_CREATE_WITH_SOURCE_GEOMETRY,
                                                                OP_CREATE_HIT_TEST,
                                                                OP_REMOVE))))),
                                entry("required", List.of("expectedState", "operation")),
                                entry(
                                        "oneOf",
                                        List.of(createInput, createWithSourceInput, createHitTestInput, removeInput)))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(createOk, createHitTestOk, removeOk, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }
}
