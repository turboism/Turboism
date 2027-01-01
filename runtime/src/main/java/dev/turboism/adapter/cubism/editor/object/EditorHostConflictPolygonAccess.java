package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.HostConflictPolygonsVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonDiagnostic;
import dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport;
import dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState;
import dev.turboism.sdk.cubism.model.HostConflictPolygonQuery;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Accessor for Cubism Editor's native {@code ConflictPolygon} diagnostics, synchronous cache
 * controls, and editor-global viewport highlight settings.
 *
 * <p>Host class/field/method mappings are loaded exclusively from the externalized
 * {@code host-conflict-polygons} target-classes table (and optionally an independently verified
 * {@link HostConflictPolygonsVerificationManifest} slice resolver), with zero hardcoded obfuscated
 * names and zero polling/background timers. Read operations require
 * {@link HostConflictPolygonsVerificationManifest#READ_CAPABILITY_ID}; cache refresh/clear and
 * highlight mutations require
 * {@link HostConflictPolygonsVerificationManifest#CONTROL_CAPABILITY_ID}. On Cubism versions
 * where {@code supportsConflictPolygons} is {@code false}, every operation fails closed with
 * {@link UnsupportedOperationException}.</p>
 */
public final class EditorHostConflictPolygonAccess implements AutoCloseable {

    private static final String TABLE_NAME = "host-conflict-polygons";
    private static final String SUPPORTS_FLAG = "supportsConflictPolygons";
    private static final String OWNER_KEY = "conflictPolyOwner";
    private static final String COUNT_METHOD_KEY = "conflictPolyCountMethod";
    private static final String VERTICES_METHOD_KEY = "conflictPolyVerticesMethod";
    private static final String UPDATE_METHOD_KEY = "conflictPolyUpdateMethod";
    private static final String CLEAR_METHOD_KEY = "conflictPolyClearMethod";
    private static final String HIGHLIGHT_OWNER_KEY = "conflictPolyHighlightOwner";
    private static final String HIGHLIGHT_INSTANCE_FIELD_KEY = "conflictPolyHighlightInstanceField";
    private static final String HIGHLIGHT_GET_ENABLED_METHOD_KEY = "conflictPolyHighlightGetEnabledMethod";
    private static final String HIGHLIGHT_SET_ENABLED_METHOD_KEY = "conflictPolyHighlightSetEnabledMethod";
    private static final String HIGHLIGHT_GET_COLOR_METHOD_KEY = "conflictPolyHighlightGetColorMethod";
    private static final String HIGHLIGHT_SET_COLOR_METHOD_KEY = "conflictPolyHighlightSetColorMethod";

    private static final String SLICE_INTERFACE_ALIAS = "cubism.host-conflict-polygons.interface";
    private static final String SLICE_COUNT_ALIAS = "cubism.host-conflict-polygons.get-calc-count";
    private static final String SLICE_VERTICES_ALIAS = "cubism.host-conflict-polygons.get-vertices";
    private static final String SLICE_UPDATE_ALIAS = "cubism.host-conflict-polygons.update";
    private static final String SLICE_CLEAR_ALIAS = "cubism.host-conflict-polygons.clear";
    private static final String SLICE_HIGHLIGHT_CLASS_ALIAS = "cubism.host-conflict-polygons.highlight-settings.class";
    private static final String SLICE_HIGHLIGHT_INSTANCE_ALIAS =
            "cubism.host-conflict-polygons.highlight-settings.instance";
    private static final String SLICE_HIGHLIGHT_GET_ENABLED_ALIAS =
            "cubism.host-conflict-polygons.highlight-settings.is-enabled";
    private static final String SLICE_HIGHLIGHT_SET_ENABLED_ALIAS =
            "cubism.host-conflict-polygons.highlight-settings.set-enabled";
    private static final String SLICE_HIGHLIGHT_GET_COLOR_ALIAS =
            "cubism.host-conflict-polygons.highlight-settings.get-color";
    private static final String SLICE_HIGHLIGHT_SET_COLOR_ALIAS =
            "cubism.host-conflict-polygons.highlight-settings.set-color";

    private static final Set<String> SLICE_COUNT_ALIASES = Set.of(SLICE_INTERFACE_ALIAS, SLICE_COUNT_ALIAS);
    private static final Set<String> SLICE_DIAGNOSE_VERTICES_ALIASES =
            Set.of(SLICE_INTERFACE_ALIAS, SLICE_COUNT_ALIAS, SLICE_VERTICES_ALIAS);
    private static final Set<String> SLICE_UPDATE_ALIASES = Set.of(SLICE_INTERFACE_ALIAS, SLICE_UPDATE_ALIAS);
    private static final Set<String> SLICE_CLEAR_ALIASES = Set.of(SLICE_INTERFACE_ALIAS, SLICE_CLEAR_ALIAS);
    private static final Set<String> SLICE_HIGHLIGHT_READ_ALIASES = Set.of(
            SLICE_HIGHLIGHT_CLASS_ALIAS,
            SLICE_HIGHLIGHT_INSTANCE_ALIAS,
            SLICE_HIGHLIGHT_GET_ENABLED_ALIAS,
            SLICE_HIGHLIGHT_GET_COLOR_ALIAS);
    private static final Set<String> SLICE_HIGHLIGHT_WRITE_ALIASES = Set.of(
            SLICE_HIGHLIGHT_CLASS_ALIAS,
            SLICE_HIGHLIGHT_INSTANCE_ALIAS,
            SLICE_HIGHLIGHT_SET_ENABLED_ALIAS,
            SLICE_HIGHLIGHT_SET_COLOR_ALIAS);

    private static final Map<String, List<String>> TABLE_CLASSES = TargetClassTable.load(TABLE_NAME);

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorObjectCallSites callSites;
    private final boolean ownsCallSites;
    private final VerifiedMemberResolver conflictPolygonResolver;
    private final HostConflictPolygonCallSites conflictPolygonCallSites;
    private final EditorCurrentGuard currentGuard;

    /**
     * Creates a new editor host conflict polygon access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     */
    public EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver, final EditorCurrentGuard currentGuard) {
        this(resolver, null, currentGuard, null);
    }

    /**
     * Creates a new editor host conflict polygon access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final GeneratedEditorObjectCallSites sharedCallSites) {
        this(resolver, null, currentGuard, sharedCallSites);
    }

    /**
     * Creates a new editor host conflict polygon access instance.
     *
     * @param resolver resolver
     * @param conflictPolygonResolver conflict polygon resolver
     * @param currentGuard current guard
     */
    public EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver conflictPolygonResolver,
            final EditorCurrentGuard currentGuard) {
        this(resolver, conflictPolygonResolver, currentGuard, null);
    }

    /**
     * Creates a new editor host conflict polygon access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param conflictPolygonResolver conflict polygon resolver
     * @param currentGuard current guard
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver conflictPolygonResolver,
            final EditorCurrentGuard currentGuard,
            final GeneratedEditorObjectCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorObjectCallSites.bind(this.resolver);
        this.conflictPolygonResolver = conflictPolygonResolver;
        this.conflictPolygonCallSites = this.conflictPolygonResolver == null
                ? null
                : HostConflictPolygonCallSites.open(this.conflictPolygonResolver);
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
    }

    @Override
    public void close() {
        RuntimeException first = null;
        if (conflictPolygonCallSites != null) {
            try {
                conflictPolygonCallSites.close();
            } catch (RuntimeException failure) {
                first = failure;
            }
        }
        if (ownsCallSites) {
            try {
                callSites.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    /**
     * Performs report on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     * @return report result
     */
    public HostConflictPolygonReport report(final String identity, final Object model) {
        final String version = requireSupportedVersion();
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<?> artMeshes = list(callSites.modelAllArtMeshes().invoke(model), "Editor ArtMesh collection");

        final boolean useSliceResolver =
                authorizesSlice(HostConflictPolygonsVerificationManifest.READ_CAPABILITY_ID, SLICE_COUNT_ALIASES);
        final Class<?> conflictInterface = useSliceResolver ? null : resolveClass(version, OWNER_KEY);
        final Method countMethod =
                useSliceResolver ? null : resolveNoArgMethod(conflictInterface, version, COUNT_METHOD_KEY);

        final List<DrawableConflictPolygonCount> counts = new ArrayList<>(artMeshes.size());
        int total = 0;
        for (Object mesh : artMeshes) {
            if (mesh == null) {
                continue;
            }
            final int count;
            if (useSliceResolver) {
                if (!conflictPolygonCallSites.conflictInterface().isInstance(mesh)) {
                    continue;
                }
                count = asNonNegativeInt(
                        conflictPolygonCallSites.getCalcCount().invoke(mesh), "Host conflict-polygon count");
            } else {
                if (!conflictInterface.isInstance(mesh)) {
                    continue;
                }
                count = asNonNegativeInt(invokeMethod(countMethod, mesh), "Host conflict-polygon count");
            }
            final String idText = drawableIdOf(mesh);
            counts.add(new DrawableConflictPolygonCount(new ArtMeshId(idText), count));
            total = Math.addExact(total, count);
        }
        currentGuard.requireCurrent(identity, model);
        return new HostConflictPolygonReport(total > 0, total, List.copyOf(counts));
    }

    /**
     * Performs diagnose on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     * @param query query
     * @return diagnose result
     */
    public HostConflictPolygonDiagnosticReport diagnose(
            final String identity, final Object model, final HostConflictPolygonQuery query) {
        Objects.requireNonNull(query, "query");
        final String version = requireSupportedVersion();
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<?> artMeshes = list(callSites.modelAllArtMeshes().invoke(model), "Editor ArtMesh collection");

        final Set<String> requiredAliases =
                query.includeVertices() ? SLICE_DIAGNOSE_VERTICES_ALIASES : SLICE_COUNT_ALIASES;
        final boolean useSliceResolver =
                authorizesSlice(HostConflictPolygonsVerificationManifest.READ_CAPABILITY_ID, requiredAliases);
        final Class<?> conflictInterface = useSliceResolver ? null : resolveClass(version, OWNER_KEY);
        final Method countMethod =
                useSliceResolver ? null : resolveNoArgMethod(conflictInterface, version, COUNT_METHOD_KEY);
        final Method verticesMethod = (!useSliceResolver && query.includeVertices())
                ? resolveNoArgMethod(conflictInterface, version, VERTICES_METHOD_KEY)
                : null;

        final Set<String> filterIds = toIdFilter(query.drawableIds());
        final List<DrawableConflictPolygonDiagnostic> diagnostics = new ArrayList<>(artMeshes.size());
        int remainingTotalVertices = query.includeVertices() ? query.maxTotalVertices() : 0;

        for (Object mesh : artMeshes) {
            if (mesh == null) {
                continue;
            }
            if (useSliceResolver) {
                if (!conflictPolygonCallSites.conflictInterface().isInstance(mesh)) {
                    continue;
                }
            } else if (!conflictInterface.isInstance(mesh)) {
                continue;
            }

            final String idText = drawableIdOf(mesh);
            if (!filterIds.isEmpty() && !filterIds.contains(idText)) {
                continue;
            }

            final int count = useSliceResolver
                    ? asNonNegativeInt(
                            conflictPolygonCallSites.getCalcCount().invoke(mesh), "Host conflict-polygon count")
                    : asNonNegativeInt(invokeMethod(countMethod, mesh), "Host conflict-polygon count");
            if (!query.includeZeroCounts() && count == 0) {
                continue;
            }

            final List<Point2> vertices;
            final int totalVertexCount;
            final boolean truncated;
            if (query.includeVertices()) {
                final Object rawVertices = useSliceResolver
                        ? conflictPolygonCallSites.getVertices().invoke(mesh)
                        : invokeMethod(verticesMethod, mesh);
                final float[] coords = asFloatArrayOrNull(rawVertices);
                if (coords == null || coords.length == 0) {
                    vertices = List.of();
                    totalVertexCount = 0;
                    truncated = false;
                } else {
                    if ((coords.length & 1) != 0) {
                        throw new IllegalStateException(
                                "Host conflict-polygon vertices length must be even (XY pairs): " + coords.length);
                    }
                    totalVertexCount = coords.length / 2;
                    final int budget = Math.min(query.maxVerticesPerDrawable(), remainingTotalVertices);
                    final int keep = Math.min(totalVertexCount, budget);
                    final List<Point2> decoded = new ArrayList<>(keep);
                    for (int i = 0; i < keep; i++) {
                        decoded.add(new Point2(coords[i * 2], coords[i * 2 + 1]));
                    }
                    remainingTotalVertices -= keep;
                    vertices = List.copyOf(decoded);
                    truncated = keep < totalVertexCount;
                }
            } else {
                vertices = List.of();
                totalVertexCount = 0;
                truncated = false;
            }

            diagnostics.add(new DrawableConflictPolygonDiagnostic(
                    new ArtMeshId(idText), count, vertices, totalVertexCount, truncated));
        }

        currentGuard.requireCurrent(identity, model);
        return HostConflictPolygonDiagnosticReport.fromDrawables(diagnostics);
    }

    /**
     * Performs update on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     * @param drawableIds drawable ids
     * @return update result
     */
    public int update(final String identity, final Object model, final List<ArtMeshId> drawableIds) {
        return invokeCacheControl(identity, model, drawableIds, SLICE_UPDATE_ALIASES, true, UPDATE_METHOD_KEY);
    }

    /**
     * Performs clear on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     * @param drawableIds drawable ids
     * @return clear result
     */
    public int clear(final String identity, final Object model, final List<ArtMeshId> drawableIds) {
        return invokeCacheControl(identity, model, drawableIds, SLICE_CLEAR_ALIASES, false, CLEAR_METHOD_KEY);
    }

    private int invokeCacheControl(
            final String identity,
            final Object model,
            final List<ArtMeshId> drawableIds,
            final Set<String> sliceAliases,
            final boolean isUpdate,
            final String tableMethodKey) {
        Objects.requireNonNull(drawableIds, "drawableIds");
        final Set<String> filterIds = toIdFilter(drawableIds);
        final String version = requireSupportedVersion();
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<?> artMeshes = list(callSites.modelAllArtMeshes().invoke(model), "Editor ArtMesh collection");

        final boolean useSliceResolver =
                authorizesSlice(HostConflictPolygonsVerificationManifest.CONTROL_CAPABILITY_ID, sliceAliases);
        final Class<?> conflictInterface = useSliceResolver ? null : resolveClass(version, OWNER_KEY);
        final Method controlMethod =
                useSliceResolver ? null : resolveNoArgMethod(conflictInterface, version, tableMethodKey);

        int affected = 0;
        for (Object mesh : artMeshes) {
            if (mesh == null) {
                continue;
            }
            if (useSliceResolver) {
                if (!conflictPolygonCallSites.conflictInterface().isInstance(mesh)) {
                    continue;
                }
            } else if (!conflictInterface.isInstance(mesh)) {
                continue;
            }
            if (!filterIds.isEmpty() && !filterIds.contains(drawableIdOf(mesh))) {
                continue;
            }
            if (useSliceResolver) {
                if (isUpdate) {
                    conflictPolygonCallSites.update().invoke(mesh);
                } else {
                    conflictPolygonCallSites.clear().invoke(mesh);
                }
            } else {
                invokeMethod(controlMethod, mesh);
            }
            affected++;
        }
        currentGuard.requireCurrent(identity, model);
        return affected;
    }

    /**
     * Performs read highlight on the active editor adapter.
     *
     * @return read highlight result
     */
    public HostConflictPolygonHighlightState readHighlight() {
        final String version = requireSupportedVersion();
        requireAuthorized();
        final boolean useSliceResolver = authorizesSlice(
                HostConflictPolygonsVerificationManifest.READ_CAPABILITY_ID, SLICE_HIGHLIGHT_READ_ALIASES);
        final boolean enabled;
        final Object rawColor;
        if (useSliceResolver) {
            final Object singleton = requireNonNullSingleton(
                    conflictPolygonCallSites.highlightInstance().readStatic());
            enabled = asBoolean(
                    conflictPolygonCallSites.highlightIsEnabled().invoke(singleton),
                    "Host conflict-polygon highlight enabled");
            rawColor = conflictPolygonCallSites.highlightGetColor().invoke(singleton);
        } else {
            final Class<?> highlightClass = resolveClass(version, HIGHLIGHT_OWNER_KEY);
            final Object singleton = requireNonNullSingleton(readStaticField(highlightClass, version));
            final Method getEnabled = resolveNoArgMethod(highlightClass, version, HIGHLIGHT_GET_ENABLED_METHOD_KEY);
            final Method getColor = resolveNoArgMethod(highlightClass, version, HIGHLIGHT_GET_COLOR_METHOD_KEY);
            enabled = asBoolean(invokeMethod(getEnabled, singleton), "Host conflict-polygon highlight enabled");
            rawColor = invokeMethod(getColor, singleton);
        }
        if (rawColor == null) {
            throw new IllegalStateException("Host conflict-polygon highlight color was null.");
        }
        return new HostConflictPolygonHighlightState(enabled, toSdkColor(rawColor));
    }

    /**
     * Performs set highlight on the active editor adapter.
     *
     * @param enabled enabled
     * @param color color
     * @return set highlight result
     */
    public HostConflictPolygonHighlightState setHighlight(final boolean enabled, final Color color) {
        final HostConflictPolygonHighlightState validated = new HostConflictPolygonHighlightState(enabled, color);
        final String version = requireSupportedVersion();
        requireAuthorized();
        final Object hostColor = toHostColor(validated.color());
        final boolean useSliceResolver = authorizesSlice(
                HostConflictPolygonsVerificationManifest.CONTROL_CAPABILITY_ID, SLICE_HIGHLIGHT_WRITE_ALIASES);
        if (useSliceResolver) {
            final Object singleton = requireNonNullSingleton(
                    conflictPolygonCallSites.highlightInstance().readStatic());
            conflictPolygonCallSites.highlightSetEnabled().invoke(singleton, validated.enabled());
            conflictPolygonCallSites.highlightSetColor().invoke(singleton, hostColor);
        } else {
            final Class<?> highlightClass = resolveClass(version, HIGHLIGHT_OWNER_KEY);
            final Object singleton = requireNonNullSingleton(readStaticField(highlightClass, version));
            final Method setEnabled =
                    resolveMethod(highlightClass, version, HIGHLIGHT_SET_ENABLED_METHOD_KEY, boolean.class);
            final Method setColor =
                    resolveMethod(highlightClass, version, HIGHLIGHT_SET_COLOR_METHOD_KEY, hostColor.getClass());
            invokeMethod(setEnabled, singleton, validated.enabled());
            invokeMethod(setColor, singleton, hostColor);
        }
        return validated;
    }

    /**
     * Performs supports conflict polygons on the active editor adapter.
     *
     * @param cubismVersion cubism version
     * @return supports conflict polygons result
     */
    public static boolean supportsConflictPolygons(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank() || !TABLE_CLASSES.containsKey(cubismVersion)) {
            return false;
        }
        return TargetClassTable.flag(TABLE_NAME, cubismVersion, SUPPORTS_FLAG);
    }

    private String requireSupportedVersion() {
        final String version = resolver.cubismVersion();
        if (!supportsConflictPolygons(version)) {
            throw new UnsupportedOperationException(
                    "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later (host version: " + version
                            + ").");
        }
        return version;
    }

    private boolean authorizesSlice(final String capabilityId, final Set<String> requiredAliases) {
        return conflictPolygonResolver != null
                && conflictPolygonResolver.authorizesFeature(
                        HostConflictPolygonsVerificationManifest.ADAPTER_SLICE_ID, capabilityId, requiredAliases);
    }

    private String drawableIdOf(final Object mesh) {
        final Object meshSource = callSites.artMeshSource().invoke(mesh);
        final Object idObj = callSites.parameterControllableSourceId().invoke(meshSource);
        return text(callSites.idValue().invoke(idObj));
    }

    private Color toSdkColor(final Object hostColor) {
        final float r = asUnitFloat(callSites.colorRed().invoke(hostColor), "red");
        final float g = asUnitFloat(callSites.colorGreen().invoke(hostColor), "green");
        final float b = asUnitFloat(callSites.colorBlue().invoke(hostColor), "blue");
        final float a = asUnitFloat(callSites.colorAlpha().invoke(hostColor), "alpha");
        return new Color(r, g, b, a);
    }

    private Object toHostColor(final Color color) {
        return callSites.newColorCreate().construct(color.red(), color.green(), color.blue(), color.alpha());
    }

    private Class<?> resolveClass(final String version, final String ownerKey) {
        final Map<String, String> values = TargetClassTable.values(TABLE_NAME, version);
        final String ownerInternal = values.get(ownerKey);
        if (ownerInternal == null || ownerInternal.isBlank()) {
            throw new IllegalStateException(
                    "Host conflict-polygon table is missing " + ownerKey + " for Cubism " + version + ".");
        }
        final String binaryName = ownerInternal.replace('/', '.');
        try {
            return HostClassCache.load(resolver.hostClassLoader(), binaryName, false);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(
                    "Host conflict-polygon class (" + ownerKey + ") could not be loaded for Cubism " + version + ".",
                    missing);
        }
    }

    private static Object readStaticField(final Class<?> ownerClass, final String version) {
        final Map<String, String> values = TargetClassTable.values(TABLE_NAME, version);
        final String fieldName = values.get(HIGHLIGHT_INSTANCE_FIELD_KEY);
        if (fieldName == null || fieldName.isBlank()) {
            throw new IllegalStateException("Host conflict-polygon table is missing " + HIGHLIGHT_INSTANCE_FIELD_KEY
                    + " for Cubism " + version + ".");
        }
        try {
            final Field field = HostHandleBinder.publicField(ownerClass, fieldName);
            return field.get(null);
        } catch (NoSuchFieldException | IllegalAccessException failure) {
            throw new IllegalStateException(
                    "Host conflict-polygon highlight singleton field could not be read for Cubism " + version + ".",
                    failure);
        }
    }

    private static Method resolveNoArgMethod(final Class<?> ownerClass, final String version, final String methodKey) {
        return resolveMethod(ownerClass, version, methodKey);
    }

    private static Method resolveMethod(
            final Class<?> ownerClass, final String version, final String methodKey, final Class<?>... parameterTypes) {
        final Map<String, String> values = TargetClassTable.values(TABLE_NAME, version);
        final String methodName = values.get(methodKey);
        if (methodName == null || methodName.isBlank()) {
            throw new IllegalStateException(
                    "Host conflict-polygon table is missing " + methodKey + " for Cubism " + version + ".");
        }
        try {
            return HostHandleBinder.publicMethod(ownerClass, methodName, parameterTypes);
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException(
                    "Host conflict-polygon method (" + methodKey + ") could not be resolved for Cubism " + version
                            + ".",
                    missing);
        }
    }

    private static Object invokeMethod(final Method method, final Object target, final Object... args) {
        try {
            return HostHandleBinder.invokeMethod(method, target, args);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("Failed to invoke host conflict-polygon method.", failure);
        }
    }

    private static Set<String> toIdFilter(final List<ArtMeshId> drawableIds) {
        if (drawableIds.isEmpty()) {
            return Set.of();
        }
        final Set<String> ids = new LinkedHashSet<>(drawableIds.size());
        for (ArtMeshId id : drawableIds) {
            Objects.requireNonNull(id, "drawableIds entry");
            ids.add(id.value());
        }
        return ids;
    }

    private static Object requireNonNullSingleton(final Object singleton) {
        if (singleton == null) {
            throw new IllegalStateException("Host conflict-polygon highlight settings singleton was null.");
        }
        return singleton;
    }

    private void requireAuthorized() {
        if (!resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.REQUIRED_ALIASES)) {
            throw new IllegalStateException("Editor object read access is not authorized.");
        }
    }

    private static List<?> list(final Object raw, final String label) {
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException(label + " did not return a List.");
        }
        return values;
    }

    private static int asNonNegativeInt(final Object raw, final String label) {
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException(label + " returned invalid value: " + raw);
        }
        return value;
    }

    private static boolean asBoolean(final Object raw, final String label) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalStateException(label + " returned invalid value: " + raw);
        }
        return value;
    }

    private static float asUnitFloat(final Object raw, final String channel) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Host color " + channel + " returned invalid value: " + raw);
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
            throw new IllegalStateException("Host color " + channel + " out of [0.0, 1.0] range: " + value);
        }
        return value;
    }

    private static float[] asFloatArrayOrNull(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof float[] values)) {
            throw new IllegalStateException("Host conflict-polygon vertices did not return float[]: " + raw);
        }
        return values;
    }

    private static String text(final Object raw) {
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor drawable ID was blank.");
        }
        return value;
    }

    /** Prebound host call sites, field handles, and class checks for {@link EditorHostConflictPolygonAccess}. */
    private static final class HostConflictPolygonCallSites implements AutoCloseable {

        private final VerifiedCallSiteBundle bundle;
        final VerifiedClassCheck conflictInterface;
        final VerifiedMethodCallSite getCalcCount;
        final VerifiedMethodCallSite getVertices;
        final VerifiedMethodCallSite update;
        final VerifiedMethodCallSite clear;
        final VerifiedFieldHandle highlightInstance;
        final VerifiedMethodCallSite highlightIsEnabled;
        final VerifiedMethodCallSite highlightSetEnabled;
        final VerifiedMethodCallSite highlightGetColor;
        final VerifiedMethodCallSite highlightSetColor;

        private HostConflictPolygonCallSites(final VerifiedCallSiteBundle bundle) {
            this.bundle = bundle;
            this.conflictInterface = bundle.bindClassOptional("cubism.host-conflict-polygons.interface");
            this.getCalcCount = bundle.bindOptional("cubism.host-conflict-polygons.get-calc-count");
            this.getVertices = bundle.bindOptional("cubism.host-conflict-polygons.get-vertices");
            this.update = bundle.bindOptional("cubism.host-conflict-polygons.update");
            this.clear = bundle.bindOptional("cubism.host-conflict-polygons.clear");
            this.highlightInstance =
                    bundle.bindStaticFieldOptional("cubism.host-conflict-polygons.highlight-settings.instance");
            this.highlightIsEnabled =
                    bundle.bindOptional("cubism.host-conflict-polygons.highlight-settings.is-enabled");
            this.highlightSetEnabled =
                    bundle.bindOptional("cubism.host-conflict-polygons.highlight-settings.set-enabled");
            this.highlightGetColor = bundle.bindOptional("cubism.host-conflict-polygons.highlight-settings.get-color");
            this.highlightSetColor = bundle.bindOptional("cubism.host-conflict-polygons.highlight-settings.set-color");
        }

        static HostConflictPolygonCallSites open(final VerifiedMemberResolver resolver) {
            return VerifiedCallSiteBundle.build(resolver, HostConflictPolygonCallSites::new);
        }

        VerifiedClassCheck conflictInterface() {
            return require("cubism.host-conflict-polygons.interface", conflictInterface);
        }

        VerifiedMethodCallSite getCalcCount() {
            return require("cubism.host-conflict-polygons.get-calc-count", getCalcCount);
        }

        VerifiedMethodCallSite getVertices() {
            return require("cubism.host-conflict-polygons.get-vertices", getVertices);
        }

        VerifiedMethodCallSite update() {
            return require("cubism.host-conflict-polygons.update", update);
        }

        VerifiedMethodCallSite clear() {
            return require("cubism.host-conflict-polygons.clear", clear);
        }

        VerifiedFieldHandle highlightInstance() {
            return require("cubism.host-conflict-polygons.highlight-settings.instance", highlightInstance);
        }

        VerifiedMethodCallSite highlightIsEnabled() {
            return require("cubism.host-conflict-polygons.highlight-settings.is-enabled", highlightIsEnabled);
        }

        VerifiedMethodCallSite highlightSetEnabled() {
            return require("cubism.host-conflict-polygons.highlight-settings.set-enabled", highlightSetEnabled);
        }

        VerifiedMethodCallSite highlightGetColor() {
            return require("cubism.host-conflict-polygons.highlight-settings.get-color", highlightGetColor);
        }

        VerifiedMethodCallSite highlightSetColor() {
            return require("cubism.host-conflict-polygons.highlight-settings.set-color", highlightSetColor);
        }

        @Override
        public void close() {
            bundle.close();
        }

        private static <T> T require(final String alias, final T handle) {
            if (handle == null) {
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is unavailable in the access plan.",
                        null);
            }
            return handle;
        }
    }
}
