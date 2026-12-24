package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostConflictPolygonsVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent read-only diagnostic accessor for Cubism Editor's native {@code ConflictPolygon}
 * counts per drawable.
 *
 * <p>Host class/method mappings are loaded exclusively from the externalized
 * {@code host-conflict-polygons} target-classes table (and optionally an independently verified
 * {@link HostConflictPolygonsVerificationManifest} slice resolver), with zero dependency on
 * warp-deform edit acceleration. On Cubism 5.0.00..5.2.03 (where native {@code ConflictPolygon}
 * does not exist), this accessor fails closed with {@link UnsupportedOperationException}.</p>
 */
final class EditorHostConflictPolygonAccess {

    private static final String TABLE_NAME = "host-conflict-polygons";
    private static final String SUPPORTS_FLAG = "supportsConflictPolygons";
    private static final String OWNER_KEY = "conflictPolyOwner";
    private static final String COUNT_METHOD_KEY = "conflictPolyCountMethod";
    private static final String SLICE_INTERFACE_ALIAS = "cubism.host-conflict-polygons.interface";
    private static final String SLICE_COUNT_ALIAS = "cubism.host-conflict-polygons.get-calc-count";
    private static final Set<String> SLICE_REQUIRED_ALIASES = Set.of(SLICE_INTERFACE_ALIAS, SLICE_COUNT_ALIAS);

    private static final Map<String, List<String>> TABLE_CLASSES = TargetClassTable.load(TABLE_NAME);

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver conflictPolygonResolver;
    private final EditorObjectReadAccess.CurrentGuard currentGuard;

    EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver, final EditorObjectReadAccess.CurrentGuard currentGuard) {
        this(resolver, null, currentGuard);
    }

    EditorHostConflictPolygonAccess(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver conflictPolygonResolver,
            final EditorObjectReadAccess.CurrentGuard currentGuard) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.conflictPolygonResolver = conflictPolygonResolver;
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
    }

    HostConflictPolygonReport report(final String identity, final Object model) {
        final String version = resolver.cubismVersion();
        if (!supportsConflictPolygons(version)) {
            throw new UnsupportedOperationException(
                    "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later (host version: " + version
                            + ").");
        }
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final List<?> artMeshes =
                list(resolver.invoke("cubism.editor-model.model.all-art-meshes", model), "Editor ArtMesh collection");

        final boolean useSliceResolver = conflictPolygonResolver != null
                && conflictPolygonResolver.authorizesFeature(
                        HostConflictPolygonsVerificationManifest.ADAPTER_SLICE_ID,
                        HostConflictPolygonsVerificationManifest.CAPABILITY_ID,
                        SLICE_REQUIRED_ALIASES);
        final Class<?> conflictInterface = useSliceResolver ? null : resolveConflictInterface(version);
        final Method countMethod = useSliceResolver ? null : resolveCountMethod(conflictInterface, version);

        final List<DrawableConflictPolygonCount> counts = new ArrayList<>(artMeshes.size());
        int total = 0;
        for (Object mesh : artMeshes) {
            if (mesh == null) {
                continue;
            }
            final int count;
            if (useSliceResolver) {
                if (!conflictPolygonResolver.isInstance(SLICE_INTERFACE_ALIAS, mesh)) {
                    continue;
                }
                count = asNonNegativeInt(
                        conflictPolygonResolver.invoke(SLICE_COUNT_ALIAS, mesh), "Host conflict-polygon count");
            } else {
                if (!conflictInterface.isInstance(mesh)) {
                    continue;
                }
                count = invokeCountMethod(countMethod, mesh);
            }
            final Object meshSource = resolver.invoke("cubism.editor-model.art-mesh.source", mesh);
            final Object idObj = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", meshSource);
            final String idText = text(resolver.invoke("cubism.editor-model.id.value", idObj));
            counts.add(new DrawableConflictPolygonCount(new ArtMeshId(idText), count));
            total = Math.addExact(total, count);
        }
        currentGuard.requireCurrent(identity, model);
        return new HostConflictPolygonReport(total > 0, total, List.copyOf(counts));
    }

    static boolean supportsConflictPolygons(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank() || !TABLE_CLASSES.containsKey(cubismVersion)) {
            return false;
        }
        return TargetClassTable.flag(TABLE_NAME, cubismVersion, SUPPORTS_FLAG);
    }

    private Class<?> resolveConflictInterface(final String version) {
        final Map<String, String> values = TargetClassTable.values(TABLE_NAME, version);
        final String ownerInternal = values.get(OWNER_KEY);
        if (ownerInternal == null || ownerInternal.isBlank()) {
            throw new IllegalStateException(
                    "Host conflict-polygon table is missing " + OWNER_KEY + " for Cubism " + version + ".");
        }
        final String binaryName = ownerInternal.replace('/', '.');
        try {
            return Class.forName(binaryName, false, resolver.hostClassLoader());
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(
                    "Host conflict-polygon interface could not be loaded for Cubism " + version + ".", missing);
        }
    }

    private static Method resolveCountMethod(final Class<?> conflictInterface, final String version) {
        final Map<String, String> values = TargetClassTable.values(TABLE_NAME, version);
        final String methodName = values.get(COUNT_METHOD_KEY);
        if (methodName == null || methodName.isBlank()) {
            throw new IllegalStateException(
                    "Host conflict-polygon table is missing " + COUNT_METHOD_KEY + " for Cubism " + version + ".");
        }
        try {
            return conflictInterface.getMethod(methodName);
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException(
                    "Host conflict-polygon count method could not be resolved for Cubism " + version + ".", missing);
        }
    }

    private static int invokeCountMethod(final Method method, final Object mesh) {
        try {
            return asNonNegativeInt(method.invoke(mesh), "Host conflict-polygon count");
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("Failed to read host conflict-polygon count.", failure);
        }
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

    private static String text(final Object raw) {
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor drawable ID was blank.");
        }
        return value;
    }
}
