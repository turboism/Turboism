package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.TriangulationBindings;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Complete-JAR admission and immutable dependency plans for the lazy-edge weave. */
final class LazyTriangulationEdgePreparation {
    private static final String P = "com.live2d.graphics3d.editableMesh.triangulation.";
    private static final String H = TriangulationBindings.CLASS_DELAUNAY_SOLVER.replace('/', '.'),
            J = TriangulationBindings.CLASS_EDGE.replace('/', '.'),
            T = P + "TriPoint",
            L = TriangulationBindings.CLASS_TRIANGLE.replace('/', '.'),
            R = TriangulationBindings.CLASS_TRIANGULATION_GEOMETRY.replace('/', '.');
    private static final String K = TriangulationBindings.CLASS_EDGE_SET.replace('/', '.'),
            TL = TriangulationBindings.CLASS_TRIANGLE_LIST.replace('/', '.');
    private static final String V = "com.live2d.graphics3d.type.GVector2";
    private static final String ASSERTIONS = "kotlin._Assertions", INTRINSICS = "kotlin.jvm.internal.Intrinsics";
    private static final String KOTLIN_JAR = "kotlin-stdlib-1.7.21.jar";
    /** Reviewed version labels are exactly {@code major.minor.patch}. */
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    private static final int VERSION_MAJOR_GROUP = 1, VERSION_MINOR_GROUP = 2;
    /**
     * The angle singleton is {@code com.live2d.util.K} before 5.2 and
     * {@code com.live2d.util.L} from 5.2 onward.
     */
    private static final int MATH_SINGLETON_MOVED_MAJOR = 5, MATH_SINGLETON_MOVED_MINOR = 2;

    /** Classes the lazy-edge weave links against on every host, in a stable admission order. */
    private static final List<String> DEPENDENCIES = List.of(H, J, T, L, R, V, K, TL, ASSERTIONS, INTRINSICS);

    private LazyTriangulationEdgePreparation() {}

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }

    static byte[] prepare(
            byte[] baseline,
            ProtectionDomain domain,
            ClassLoader loader,
            TriangulationDefinitionLifecycle lifecycle,
            Consumer<String> receipt)
            throws Exception {
        require(
                lifecycle != null
                        && lifecycle.startupReason().equals(TriangulationDefinitionLifecycle.SUPPORTED_PREMAIN),
                "owned lifecycle unavailable");
        require(loader != null, "bootstrap host rejected");
        require(
                Class.forName(LazyTriangulationEdgeBridge.class.getName(), false, loader)
                        == LazyTriangulationEdgeBridge.class,
                "bridge identity rejected");
        require(
                Class.forName(TriangulationBuilderEdges.class.getName(), false, loader)
                        == TriangulationBuilderEdges.class,
                "builder helper identity rejected");
        require(
                Class.forName(TriangulationAngleGuard.class.getName(), false, loader) == TriangulationAngleGuard.class,
                "angle helper identity rejected");
        URI hostOrigin = origin(domain);
        require(hostOrigin != null && hostOrigin.getScheme().equalsIgnoreCase("file"), "host origin rejected");
        Path hostPath = Path.of(hostOrigin), kotlinPath = hostPath.getParent().resolve(KOTLIN_JAR);
        // Whole-JAR identity stays the outer trust boundary: an unreviewed build never reaches
        // the structural contract below. Everything inside the JAR is admitted by live shape.
        String cubismVersion = ReviewedHostArtifacts.cubismVersionOf(HostArtifactDigest.cached(hostPath))
                .orElseThrow(() -> new IllegalArgumentException("unreviewed complete host JAR"));
        require(Files.isRegularFile(kotlinPath), "unreviewed complete Kotlin JAR");
        String mathName = mathSingleton(cubismVersion);
        byte[] output;
        try (ArtifactJarSession.JarHandle hostHandle = ArtifactJarSession.openJar(hostPath);
                ArtifactJarSession.JarHandle kotlinHandle = ArtifactJarSession.openJar(kotlinPath)) {
            ZipFile host = hostHandle.jar();
            ZipFile kotlin = kotlinHandle.jar();
            Map<String, byte[]> metadata = new HashMap<>();
            output = LazyTriangulationEdgePatcher.patch(
                    baseline, name -> metadata.computeIfAbsent(name, key -> definition(host, kotlin, key)));
            output = TriangulationAngleGuardPatcher.patch(output);
            byte[] list = definition(host, kotlin, TL.replace('.', '/'));
            byte[] collection = definition(host, kotlin, K.replace('.', '/'));
            require(list != null && collection != null, "builder dependencies missing");
            TriangleListEdgeBuilderPatcher.patch(new TriangulationEdgeIndexPatcher().patch(list));
            require(definition(host, kotlin, mathName.replace('.', '/')) != null, "angle threshold dependency missing");
        }
        Plan plan = new Plan(lifecycle, mathName, hostOrigin, kotlinPath.toUri().normalize(), receipt);
        require(LazyTriangulationEdgeBridge.register(loader, plan::capture), "loader already has a lazy plan");
        return output;
    }

    /**
     * Names the reviewed angle singleton for one admitted Editor version.
     *
     * <p>The 5.0/5.1 family declares the singleton as {@code com.live2d.util.K}; every later
     * family declares it as {@code com.live2d.util.L}. The admitted version selects the name,
     * and the live structural contract still rejects a host whose shape disagrees.</p>
     *
     * @param cubismVersion exact reviewed version label
     * @return the binary name of the angle singleton for that version
     * @throws IllegalArgumentException when the label is not a reviewed version
     */
    static String mathSingleton(final String cubismVersion) {
        if (cubismVersion != null
                && ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return TriangulationBindings.classMathUtil(cubismVersion).replace('/', '.');
        }
        Matcher version = VERSION.matcher(cubismVersion == null ? "" : cubismVersion);
        require(version.matches(), "unreviewed host version");
        int major = Integer.parseInt(version.group(VERSION_MAJOR_GROUP));
        int minor = Integer.parseInt(version.group(VERSION_MINOR_GROUP));
        List<String> mathOwners = List.copyOf(TriangulationBindings.classMathUtilValues());
        return (major < MATH_SINGLETON_MOVED_MAJOR
                                || (major == MATH_SINGLETON_MOVED_MAJOR && minor < MATH_SINGLETON_MOVED_MINOR)
                        ? mathOwners.get(1)
                        : mathOwners.get(0))
                .replace('/', '.');
    }

    /**
     * Dependency names for one admitted version: the fixed weave set plus its angle singleton.
     *
     * <p>The singleton name differs per version family, so it joins the captured set here
     * instead of in a static list.</p>
     *
     * @param mathName binary name of the angle singleton
     * @return immutable dependency names in admission order
     */
    static List<String> dependencyNames(final String mathName) {
        List<String> names = new ArrayList<>(DEPENDENCIES);
        if (!names.contains(mathName)) names.add(mathName);
        return List.copyOf(names);
    }

    /**
     * Verifies the live link contract for one resolved dependency set.
     *
     * @param types the resolved dependency classes
     * @param mathName binary name of the angle singleton inside {@code types}
     * @return {@code null} when every link matches, otherwise a stable rejection reason
     */
    static String verifyLinks(final Class<?>[] types, final String mathName) {
        try {
            links(index(types), mathName);
            return null;
        } catch (IllegalArgumentException | ReflectiveOperationException rejected) {
            return "LIVE_DEPENDENCY_REJECTED reason=" + rejected.getMessage();
        }
    }

    private record Plan(
            TriangulationDefinitionLifecycle lifecycle,
            String mathName,
            URI hostOrigin,
            URI kotlinOrigin,
            Consumer<String> receipt) {
        TriangulationDefinitionLifecycle.Gate capture(Class<?> owner) {
            try {
                require(owner.getName().equals(H) && !owner.getModule().isNamed(), "host identity/module rejected");
                Class<?>[] actual = resolve(owner, mathName, hostOrigin, kotlinOrigin);
                TriangulationDefinitionLifecycle.Gate gate =
                        lifecycle.capture(actual, types -> verifyLinks(types, mathName));
                report(receipt, "TRIANGULATION_LAZY_EDGE_ADMISSION reason=" + gate.reason());
                return gate;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                report(
                        receipt,
                        "TRIANGULATION_LAZY_EDGE_ADMISSION reason=LIVE_DEPENDENCY_REJECTED failure="
                                + failure.getClass().getSimpleName());
                return null;
            }
        }
    }

    /**
     * Resolves and origin-checks every dependency of one admitted version.
     *
     * <p>The angle singleton belongs to the captured set, so its absence rejects admission
     * instead of failing later inside the link contract.</p>
     *
     * @param owner the live weave owner class
     * @param mathName binary name of the angle singleton for the admitted version
     * @param hostOrigin expected origin of every host class
     * @param kotlinOrigin expected origin of every Kotlin runtime class
     * @return the resolved classes in admission order
     */
    static Class<?>[] resolve(
            final Class<?> owner, final String mathName, final URI hostOrigin, final URI kotlinOrigin) {
        ClassLoader loader = owner.getClassLoader();
        Map<String, Class<?>> actual = new LinkedHashMap<>();
        for (String name : dependencyNames(mathName)) {
            Class<?> type;
            try {
                type = name.equals(H) ? owner : Class.forName(name, false, loader);
            } catch (ClassNotFoundException absent) {
                throw new IllegalArgumentException("missing dependency: " + name, absent);
            }
            URI wantedOrigin = name.startsWith("kotlin.") ? kotlinOrigin : hostOrigin;
            require(wantedOrigin.equals(origin(type.getProtectionDomain())), "live origin rejected: " + name);
            if (!name.startsWith("kotlin.")) require(type.getClassLoader() == loader, "split host loader: " + name);
            // Resolve metadata and verifier links without initializing official classes.
            final var unusedFields = type.getDeclaredFields();
            final var unusedMethods = type.getDeclaredMethods();
            final var unusedConstructors = type.getDeclaredConstructors();
            actual.put(name, type);
        }
        return actual.values().toArray(Class<?>[]::new);
    }

    private static Map<String, Class<?>> index(Class<?>[] types) {
        Map<String, Class<?>> byName = new LinkedHashMap<>();
        for (Class<?> type : types) byName.put(type.getName(), type);
        return byName;
    }

    private static void links(Map<String, Class<?>> types, String mathName) throws ReflectiveOperationException {
        Class<?> host = types.get(H), edge = types.get(J), point = types.get(T), face = types.get(L);
        Class<?> geometry = types.get(R), vector = types.get(V);
        Class<?> math = types.get(mathName);
        // A captured set that omits a linked class must reject, never dereference null.
        require(
                host != null
                        && edge != null
                        && point != null
                        && face != null
                        && geometry != null
                        && vector != null
                        && math != null,
                "missing dependency");
        require(Modifier.isFinal(edge.getModifiers()) && edge.getSuperclass() == Object.class, "edge hierarchy");
        require(Modifier.isFinal(point.getModifiers()) && point.getSuperclass() == vector, "point hierarchy");
        require(
                Modifier.isFinal(face.getModifiers()) && Modifier.isFinal(geometry.getModifiers()),
                "dependency finality");
        final var unusedConstructor = ReflectAccess.declaredConstructor(edge, point, point);
        for (String name :
                new String[] {TriangulationBindings.EDGE_START.member(), TriangulationBindings.EDGE_END.member()})
            require(ReflectAccess.declaredMethod(edge, name).getReturnType() == point, "edge endpoint link");
        for (String name : new String[] {
            TriangulationBindings.TRIANGLE_CORNER_A.member(),
            TriangulationBindings.TRIANGLE_CORNER_B.member(),
            TriangulationBindings.TRIANGLE_CORNER_C.member()
        }) require(ReflectAccess.declaredMethod(face, name).getReturnType() == point, "face endpoint link");
        require(ReflectAccess.declaredMethod(point, "getIndex").getReturnType() == int.class, "point index link");
        require(
                ReflectAccess.declaredField(geometry, TriangulationBindings.GEOMETRY_SINGLETON.member())
                                .getType()
                        == geometry,
                "geometry singleton link");
        require(
                ReflectAccess.declaredMethod(
                                        geometry,
                                        TriangulationBindings.GEOMETRY_SEGMENT_INTERSECTS.member(),
                                        edge,
                                        edge)
                                .getReturnType()
                        == vector,
                "edge intersection link");
        require(
                ReflectAccess.declaredMethod(
                                        geometry,
                                        TriangulationBindings.GEOMETRY_SEGMENT_INTERSECTS.member(),
                                        vector,
                                        vector,
                                        vector,
                                        vector)
                                .getReturnType()
                        == vector,
                "endpoint intersection link");
        var angle =
                ReflectAccess.declaredMethod(geometry, TriangulationBindings.GEOMETRY_ANGLE.member(), vector, vector);
        require(angle.getReturnType() == float.class && Modifier.isFinal(angle.getModifiers()), "native angle link");
        for (String name : new String[] {"getX", "getY"}) {
            var getter = ReflectAccess.declaredMethod(vector, name);
            require(
                    getter.getReturnType() == float.class && Modifier.isFinal(getter.getModifiers()),
                    "angle scalar getter link");
        }
        require(
                Modifier.isFinal(math.getModifiers()) && math.getSuperclass() == Object.class,
                "angle threshold hierarchy");
        var threshold = ReflectAccess.declaredMethod(
                math, TriangulationBindings.mathThresholdDefault().member());
        require(
                threshold.getReturnType() == float.class && Modifier.isFinal(threshold.getModifiers()),
                "angle threshold method link");
        var epsilon = ReflectAccess.declaredField(
                math, TriangulationBindings.mathEpsilonDefault().member());
        require(
                epsilon.getType() == float.class
                        && Modifier.isPrivate(epsilon.getModifiers())
                        && Modifier.isStatic(epsilon.getModifiers())
                        && Modifier.isFinal(epsilon.getModifiers()),
                "immutable angle threshold field");
        var mathSingleton = ReflectAccess.declaredField(
                math, TriangulationBindings.mathSingletonDefault().member());
        require(
                mathSingleton.getType() == math
                        && Modifier.isStatic(mathSingleton.getModifiers())
                        && Modifier.isFinal(mathSingleton.getModifiers()),
                "angle threshold singleton link");
        require(
                ReflectAccess.declaredMethod(host, TriangulationBindings.SOLVER_COLLINEAR.member())
                                .getReturnType()
                        == void.class,
                "native angle operation link");
        require(
                ReflectAccess.declaredMethod(host, TriangulationBindings.SOLVER_CONSTRAINTS.member())
                                .getReturnType()
                        == void.class,
                "host operation link");
        Class<?> collection = types.get(K), list = types.get(TL);
        require(
                Modifier.isFinal(collection.getModifiers()) && Modifier.isFinal(list.getModifiers()),
                "builder finality");
        require(
                ReflectAccess.declaredMethod(list, TriangulationBindings.TRIANGLE_LIST_EDGE_SET.member())
                                .getReturnType()
                        == collection,
                "builder return link");
        require(
                ReflectAccess.declaredMethod(
                                        collection,
                                        TriangulationBindings.EDGE_SET_CONTAINS.member(),
                                        edge,
                                        boolean.class)
                                .getReturnType()
                        == boolean.class,
                "builder membership link");
        require(
                ReflectAccess.declaredMethod(collection, TriangulationBindings.EDGE_SET_ADD.member(), edge)
                                .getReturnType()
                        == boolean.class,
                "builder append link");
        require(
                ReflectAccess.declaredMethod(host, TriangulationBindings.SOLVER_FLIP_EDGE.member(), face, face, edge)
                                .getReturnType()
                        == java.util.List.class,
                "host membership link");
        require(
                ReflectAccess.declaredField(types.get(ASSERTIONS), "ENABLED").getType() == boolean.class,
                "assertion link");
        require(
                ReflectAccess.declaredMethod(types.get(INTRINSICS), "checkNotNullParameter", Object.class, String.class)
                                .getReturnType()
                        == void.class,
                "intrinsics link");
    }

    private static URI origin(ProtectionDomain domain) {
        try {
            return domain == null
                            || domain.getCodeSource() == null
                            || domain.getCodeSource().getLocation() == null
                    ? null
                    : domain.getCodeSource().getLocation().toURI().normalize();
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    private static byte[] definition(ZipFile host, ZipFile kotlin, String name) {
        try {
            for (ZipFile jar : new ZipFile[] {host, kotlin}) {
                var entry = jar.getEntry(name + ".class");
                if (entry != null)
                    try (InputStream input = jar.getInputStream(entry)) {
                        return input.readAllBytes();
                    }
            }
            if (name.startsWith("java/")
                    || name.startsWith("javax/")
                    || name.startsWith("jdk/")
                    || name.startsWith("sun/")) {
                try (InputStream input = ClassLoader.getSystemResourceAsStream(name + ".class")) {
                    return input == null ? null : input.readAllBytes();
                }
            }
            return null;
        } catch (Exception failure) {
            throw new IllegalArgumentException("hierarchy metadata rejected: " + name, failure);
        }
    }

    private static void report(Consumer<String> receipt, String value) {
        try {
            receipt.accept(value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
