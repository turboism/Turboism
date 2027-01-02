package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Dual-track ASM9 bytecode anti-regression gate across {@code :runtime} and {@code :bootstrap}.
 *
 * <ul>
 *   <li><b>Track 1 (zero-exemption declarative binding gate):</b> ensures no production class in
 *       {@code :runtime} or {@code :bootstrap} bypasses {@link HostTableHandleBinder} by calling
 *       string-based {@code HostHandles} lookup methods directly. Direct reflective re-wrapping of
 *       already-discovered {@link java.lang.reflect.Method}, {@link java.lang.reflect.Constructor},
 *       or {@link java.lang.reflect.Field} objects remains permitted.</li>
 *   <li><b>Track 2 (fail-closed imperative reflection ratchet):</b> scans {@code :runtime} and
 *       {@code :bootstrap} production bytecode (excluding {@code dev/turboism/core/reflect/*}) for
 *       imperative reflection APIs ({@code MethodHandleCache}, {@code ReflectHandles},
 *       {@code MethodHandles.lookup()/privateLookupIn()/publicLookup()}, and {@code Class}
 *       {@code getDeclared*}, {@code getMethods}, {@code getFields}, and {@code getConstructors}),
 *       enforcing exact per-class call count ceilings in
 *       {@code dev/turboism/mapping/verification/imperative-reflection-ratchet.json}. Unlisted
 *       classes, increased counts, and stale/underutilized ceilings all fail the build.</li>
 *   <li><b>Track 3 (zero-exemption reflection boundary gate):</b> scans {@code :runtime} and
 *       {@code :bootstrap} production bytecode (excluding {@code dev/turboism/core/reflect/*}) and
 *       forbids direct {@code AccessibleObject/Field/Method/Constructor.setAccessible},
 *       {@code Method.invoke}, and {@code Constructor.newInstance} calls (including method
 *       references and {@code LDC} {@link Handle}/{@link ConstantDynamic} constants).</li>
 *   <li><b>Track 3b (fail-closed {@code Field} read/write reflection ratchet):</b> scans
 *       {@code :runtime} and {@code :bootstrap} production bytecode (excluding
 *       {@code dev/turboism/core/reflect/*}) for {@code java/lang/reflect/Field} {@code get*} and
 *       {@code set*} calls (including method references and {@code LDC}
 *       {@link Handle}/{@link ConstantDynamic} constants), enforcing exact per-class ceilings in
 *       {@code dev/turboism/mapping/verification/field-reflection-ratchet.json}.</li>
 * </ul>
 */
final class HostHandlesDeclarativeGateTest {

    private static final String RUNTIME_MODULE = "runtime";
    private static final String BOOTSTRAP_MODULE = "bootstrap";
    private static final String BOOTSTRAP_CLASSES_PROPERTY = "turboism.bootstrapClassesDir";
    private static final String RATCHET_RESOURCE =
            "/dev/turboism/mapping/verification/imperative-reflection-ratchet.json";
    private static final String HOST_HANDLE_BINDER_RATCHET_RESOURCE =
            "/dev/turboism/mapping/verification/host-handle-binder-ratchet.json";
    private static final String FIELD_REFLECTION_RATCHET_RESOURCE =
            "/dev/turboism/mapping/verification/field-reflection-ratchet.json";
    private static final String DYNAMIC_PROXY_RATCHET_RESOURCE =
            "/dev/turboism/mapping/verification/dynamic-proxy-ratchet.json";

    private static final String HOST_HANDLES_OWNER = "dev/turboism/core/reflect/HostHandles";
    private static final String HOST_HANDLE_BINDER_OWNER = "dev/turboism/core/reflect/HostHandleBinder";
    private static final String CANVAS_OVERLAY_HOST_OPERATIONS_CLASS =
            "dev/turboism/ui/overlay/VerifiedCanvasOverlayHostOperations";
    private static final String REFLECT_INFRA_PREFIX = "dev/turboism/core/reflect/";
    private static final String METHOD_HANDLE_CACHE_OWNER = "dev/turboism/core/reflect/MethodHandleCache";
    private static final String REFLECT_HANDLES_OWNER = "dev/turboism/core/reflect/ReflectHandles";
    private static final String METHOD_HANDLES_OWNER = "java/lang/invoke/MethodHandles";
    private static final String CLASS_OWNER = "java/lang/Class";
    private static final Set<String> ACCESSIBLE_OBJECT_OWNERS = Set.of(
            "java/lang/reflect/AccessibleObject",
            "java/lang/reflect/Field",
            "java/lang/reflect/Method",
            "java/lang/reflect/Constructor",
            "java/lang/reflect/Executable");

    private static final Set<String> ALLOWED_TRACK1_CALLERS = Set.of(
            "dev/turboism/mapping/verification/resolver/HostTableHandleBinder",
            "dev/turboism/core/reflect/HostHandleBinder",
            "dev/turboism/core/reflect/HostHandles",
            "dev/turboism/adapter/cubism/optimization/HostMemberVerifier");

    private static final Set<String> FORBIDDEN_STRING_BASED_SIGNATURES = Set.of(
            "load(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
            "virtual(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "staticCall(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "construct(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "getter(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "setter(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
            "field(Ljava/lang/Class;Ljava/lang/String;)Ldev/turboism/core/reflect/HostHandles$HostField;",
            "field(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Ldev/turboism/core/reflect/HostHandles$HostField;");

    private static final Set<String> TRACK2_CLASS_DECLARED_METHODS = Set.of(
            "getDeclaredField",
            "getDeclaredFields",
            "getDeclaredMethod",
            "getDeclaredMethods",
            "getDeclaredConstructor",
            "getDeclaredConstructors",
            "getMethods",
            "getFields",
            "getConstructors");

    private static final Set<String> TRACK3_SET_ACCESSIBLE_OWNERS = Set.of(
            "java/lang/reflect/AccessibleObject",
            "java/lang/reflect/Field",
            "java/lang/reflect/Method",
            "java/lang/reflect/Constructor");
    private static final String REFLECT_FIELD_OWNER = "java/lang/reflect/Field";
    private static final String REFLECT_METHOD_OWNER = "java/lang/reflect/Method";
    private static final String REFLECT_CONSTRUCTOR_OWNER = "java/lang/reflect/Constructor";
    private static final String REFLECT_PROXY_OWNER = "java/lang/reflect/Proxy";
    private static final Set<String> HOT_PATH_PROXY_FORBIDDEN_PREFIXES = Set.of(
            "dev/turboism/adapter/cubism/edit/",
            "dev/turboism/adapter/cubism/mesh/",
            "dev/turboism/adapter/cubism/optimization/");
    /** Converged packages with zero exemptions across Track 2, Track 2b, and Track 3b. */
    private static final Set<String> CONVERGED_DECLARATIVE_PREFIXES =
            Set.of("dev/turboism/adapter/cubism/optimization/", "dev/turboism/adapter/cubism/temporarydeform/");
    /** Host-classloader Kotlin Function* callback bridges cannot statically implement host-only interfaces. */
    private static final Set<String> ALLOWED_HOT_PATH_HOST_CALLBACK_PROXY_CLASSES = Set.of(
            "dev/turboism/adapter/cubism/mesh/NativeArtMeshTopologyWrite",
            "dev/turboism/adapter/cubism/mesh/RuntimeMeshEditUiService",
            "dev/turboism/adapter/cubism/optimization/atlas/AtlasPageRebuildCoordinator",
            "dev/turboism/adapter/cubism/optimization/export/ExportDeepCopySupport",
            "dev/turboism/adapter/cubism/optimization/interpolation/NativeXmlStreamingBridge",
            "dev/turboism/adapter/cubism/optimization/save/StreamingXmlArchiveBridge");

    private static final Set<String> TRACK3B_FIELD_ACCESS_METHODS = Set.of(
            "get",
            "getBoolean",
            "getByte",
            "getChar",
            "getShort",
            "getInt",
            "getLong",
            "getFloat",
            "getDouble",
            "set",
            "setBoolean",
            "setByte",
            "setChar",
            "setShort",
            "setInt",
            "setLong",
            "setFloat",
            "setDouble");
    private static final Set<String> ALLOWED_TRACK3_METHOD_INVOKE_BOUNDARIES =
            Set.of("dev/turboism/permissions/ServiceGateInstaller");

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void noProductionRuntimeOrBootstrapClassInvokesStringBasedHostHandlesDirectly() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final List<String> violations = new ArrayList<>();
        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanTrack1Class(RUNTIME_MODULE, in, violations));
        final int bootstrapScanned =
                scanLocation(bootstrapRoot, in -> scanTrack1Class(BOOTSTRAP_MODULE, in, violations));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);
        assertTrue(
                violations.isEmpty(),
                "Found direct string-based HostHandles/HostHandleBinder calls outside HostTableHandleBinder "
                        + "(migrate to dev/turboism/mapping/host-bindings/*.json):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void noProductionRuntimeOrBootstrapClassInvokesSetAccessibleOutsideCoreReflect() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final List<String> violations = new ArrayList<>();
        final int runtimeScanned =
                scanLocation(runtimeRoot, in -> scanSetAccessibleClass(RUNTIME_MODULE, in, violations));
        final int bootstrapScanned =
                scanLocation(bootstrapRoot, in -> scanSetAccessibleClass(BOOTSTRAP_MODULE, in, violations));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);
        assertTrue(
                violations.isEmpty(),
                "Found direct setAccessible(...) calls outside dev/turboism/core/reflect/ "
                        + "(route through HostHandleBinder):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void imperativeReflectionSitesStayWithinRatchetManifest() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final Map<String, Map<String, Integer>> actual = new LinkedHashMap<>();
        final Map<String, Integer> runtimeCounts = new TreeMap<>();
        final Map<String, Integer> bootstrapCounts = new TreeMap<>();

        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanTrack2Class(in, runtimeCounts));
        final int bootstrapScanned = scanLocation(bootstrapRoot, in -> scanTrack2Class(in, bootstrapCounts));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);

        actual.put(RUNTIME_MODULE, runtimeCounts);
        actual.put(BOOTSTRAP_MODULE, bootstrapCounts);

        final Map<String, Map<String, Integer>> expected = loadRatchetManifest(RATCHET_RESOURCE);
        final List<String> violations = evaluateRatchet(expected, actual);

        assertTrue(
                violations.isEmpty(),
                "Track 2 imperative reflection ratchet failed (manifest: "
                        + RATCHET_RESOURCE
                        + "):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void hostHandleBinderImperativeSitesStayWithinRatchetManifest() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final Map<String, Map<String, Integer>> actual = new LinkedHashMap<>();
        final Map<String, Integer> runtimeCounts = new TreeMap<>();
        final Map<String, Integer> bootstrapCounts = new TreeMap<>();

        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanHostHandleBinderClass(in, runtimeCounts));
        final int bootstrapScanned = scanLocation(bootstrapRoot, in -> scanHostHandleBinderClass(in, bootstrapCounts));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);
        assertEquals(
                0,
                runtimeCounts.getOrDefault(CANVAS_OVERLAY_HOST_OPERATIONS_CLASS, 0),
                "VerifiedCanvasOverlayHostOperations must have 0 HostHandleBinder calls");

        actual.put(RUNTIME_MODULE, runtimeCounts);
        actual.put(BOOTSTRAP_MODULE, bootstrapCounts);

        final Map<String, Map<String, Integer>> expected = loadRatchetManifest(HOST_HANDLE_BINDER_RATCHET_RESOURCE);
        final List<String> violations = evaluateRatchet(expected, actual);

        assertTrue(
                violations.isEmpty(),
                "Track 2b HostHandleBinder imperative reflection ratchet failed (manifest: "
                        + HOST_HANDLE_BINDER_RATCHET_RESOURCE
                        + "):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void noProductionRuntimeOrBootstrapClassInvokesDirectReflectAccessOrInvokeOutsideCoreReflect() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final List<String> violations = new ArrayList<>();
        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanTrack3Class(RUNTIME_MODULE, in, violations));
        final int bootstrapScanned =
                scanLocation(bootstrapRoot, in -> scanTrack3Class(BOOTSTRAP_MODULE, in, violations));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);
        assertTrue(
                violations.isEmpty(),
                "Track 3 reflection boundary gate failed — direct setAccessible / Method.invoke / "
                        + "Constructor.newInstance calls outside dev.turboism.core.reflect are forbidden "
                        + "(route through HostHandleBinder):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void fieldReflectionSitesStayWithinRatchetManifest() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final Map<String, Map<String, Integer>> actual = new LinkedHashMap<>();
        final Map<String, Integer> runtimeCounts = new TreeMap<>();
        final Map<String, Integer> bootstrapCounts = new TreeMap<>();

        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanFieldReflectionClass(in, runtimeCounts));
        final int bootstrapScanned = scanLocation(bootstrapRoot, in -> scanFieldReflectionClass(in, bootstrapCounts));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);

        actual.put(RUNTIME_MODULE, runtimeCounts);
        actual.put(BOOTSTRAP_MODULE, bootstrapCounts);

        final Map<String, Map<String, Integer>> expected = loadRatchetManifest(FIELD_REFLECTION_RATCHET_RESOURCE);
        final List<String> violations = evaluateRatchet(expected, actual);

        assertTrue(
                violations.isEmpty(),
                "Track 3b Field.get*/set* reflection ratchet failed (manifest: "
                        + FIELD_REFLECTION_RATCHET_RESOURCE
                        + "):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void noConvergedOptimizationClassUsesImperativeOrFieldReflection() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();

        final Map<String, Integer> track2Counts = new TreeMap<>();
        final Map<String, Integer> track2bCounts = new TreeMap<>();
        final Map<String, Integer> track3bCounts = new TreeMap<>();

        final int scanned = scanLocation(runtimeRoot, in -> {
            final byte[] bytes = in.readAllBytes();
            scanTrack2Class(new ByteArrayInputStream(bytes), track2Counts);
            scanHostHandleBinderClass(new ByteArrayInputStream(bytes), track2bCounts);
            scanFieldReflectionClass(new ByteArrayInputStream(bytes), track3bCounts);
        });
        assertTrue(scanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);

        final List<String> violations = new ArrayList<>();
        violations.addAll(findConvergedPrefixViolations("Track2", track2Counts));
        violations.addAll(findConvergedPrefixViolations("Track2b", track2bCounts));
        violations.addAll(findConvergedPrefixViolations("Track3b", track3bCounts));

        for (final String resource :
                List.of(RATCHET_RESOURCE, HOST_HANDLE_BINDER_RATCHET_RESOURCE, FIELD_REFLECTION_RATCHET_RESOURCE)) {
            final Map<String, Map<String, Integer>> manifest = loadRatchetManifest(resource);
            for (final Map.Entry<String, Map<String, Integer>> mod : manifest.entrySet()) {
                for (final String cls : mod.getValue().keySet()) {
                    if (isConvergedDeclarativePrefix(cls)) {
                        violations.add("RatchetManifest(" + resource + "):" + mod.getKey() + ":" + cls);
                    }
                }
            }
        }

        assertTrue(
                violations.isEmpty(),
                "Converged declarative packages "
                        + CONVERGED_DECLARATIVE_PREFIXES
                        + " must have zero Track 2 / Track 2b / Track 3b reflection sites and zero ratchet entries:\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void convergedOptimizationZeroExemptionGateRejectsSyntheticViolations() throws Exception {
        // 1. Track 2: MethodHandles.lookup()
        final ClassWriter track2Writer = new ClassWriter(0);
        track2Writer.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/optimization/SyntheticTrack2Violation",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor mv2 = track2Writer.visitMethod(
                Opcodes.ACC_STATIC, "bad", "()Ljava/lang/invoke/MethodHandles$Lookup;", null, null);
        mv2.visitCode();
        mv2.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                METHOD_HANDLES_OWNER,
                "lookup",
                "()Ljava/lang/invoke/MethodHandles$Lookup;",
                false);
        mv2.visitInsn(Opcodes.ARETURN);
        mv2.visitMaxs(1, 0);
        mv2.visitEnd();
        track2Writer.visitEnd();
        final Map<String, Integer> track2Counts = new TreeMap<>();
        scanTrack2Class(new ByteArrayInputStream(track2Writer.toByteArray()), track2Counts);
        assertEquals(1, findConvergedPrefixViolations("Track2", track2Counts).size());

        // 2. Track 2b: HostHandleBinder.publicMethod(...)
        final ClassWriter track2bWriter = new ClassWriter(0);
        track2bWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/optimization/SyntheticTrack2bViolation",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor mv2b = track2bWriter.visitMethod(
                Opcodes.ACC_STATIC,
                "bad",
                "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                null,
                null);
        mv2b.visitCode();
        mv2b.visitVarInsn(Opcodes.ALOAD, 0);
        mv2b.visitVarInsn(Opcodes.ALOAD, 1);
        mv2b.visitVarInsn(Opcodes.ALOAD, 2);
        mv2b.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                HOST_HANDLE_BINDER_OWNER,
                "publicMethod",
                "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                false);
        mv2b.visitInsn(Opcodes.ARETURN);
        mv2b.visitMaxs(3, 3);
        mv2b.visitEnd();
        track2bWriter.visitEnd();
        final Map<String, Integer> track2bCounts = new TreeMap<>();
        scanHostHandleBinderClass(new ByteArrayInputStream(track2bWriter.toByteArray()), track2bCounts);
        assertEquals(1, findConvergedPrefixViolations("Track2b", track2bCounts).size());

        // 3. Track 3b: Field.get(Object)
        final ClassWriter track3bWriter = new ClassWriter(0);
        track3bWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/optimization/SyntheticTrack3bViolation",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor mv3b = track3bWriter.visitMethod(
                Opcodes.ACC_STATIC,
                "bad",
                "(Ljava/lang/reflect/Field;Ljava/lang/Object;)Ljava/lang/Object;",
                null,
                null);
        mv3b.visitCode();
        mv3b.visitVarInsn(Opcodes.ALOAD, 0);
        mv3b.visitVarInsn(Opcodes.ALOAD, 1);
        mv3b.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, REFLECT_FIELD_OWNER, "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        mv3b.visitInsn(Opcodes.ARETURN);
        mv3b.visitMaxs(2, 2);
        mv3b.visitEnd();
        track3bWriter.visitEnd();
        final Map<String, Integer> track3bCounts = new TreeMap<>();
        scanFieldReflectionClass(new ByteArrayInputStream(track3bWriter.toByteArray()), track3bCounts);
        assertEquals(1, findConvergedPrefixViolations("Track3b", track3bCounts).size());
    }

    private static List<String> findConvergedPrefixViolations(final String track, final Map<String, Integer> counts) {
        final List<String> violations = new ArrayList<>();
        for (final Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > 0 && isConvergedDeclarativePrefix(entry.getKey())) {
                violations.add(track + ":" + entry.getKey() + " (" + entry.getValue() + " site(s))");
            }
        }
        return violations;
    }

    private static boolean isConvergedDeclarativePrefix(final String topLevel) {
        if (topLevel == null) {
            return false;
        }
        for (final String prefix : CONVERGED_DECLARATIVE_PREFIXES) {
            if (topLevel.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void noEditOrMeshHotPathUsesDynamicProxy() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();

        final List<String> violations = new ArrayList<>();
        final int runtimeScanned =
                scanLocation(runtimeRoot, in -> scanHotPathProxyClass(RUNTIME_MODULE, in, violations));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(
                violations.isEmpty(),
                "Hot-path dynamic proxy gate failed — java.lang.reflect.Proxy.newProxyInstance is forbidden in "
                        + HOT_PATH_PROXY_FORBIDDEN_PREFIXES
                        + " (use static delegates instead):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void hotPathProxyScannerCatchesDirectMethodRefAndLdcBypasses() throws Exception {
        final String proxyDesc =
                "(Ljava/lang/ClassLoader;[Ljava/lang/Class;Ljava/lang/reflect/InvocationHandler;)Ljava/lang/Object;";
        final Handle proxyHandle =
                new Handle(Opcodes.H_INVOKESTATIC, REFLECT_PROXY_OWNER, "newProxyInstance", proxyDesc, false);

        // 1. Direct INVOKESTATIC call inside edit hot path
        final ClassWriter directWriter = new ClassWriter(0);
        directWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/edit/SyntheticDirectProxy",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor directMv = directWriter.visitMethod(Opcodes.ACC_STATIC, "create", proxyDesc, null, null);
        directMv.visitCode();
        directMv.visitVarInsn(Opcodes.ALOAD, 0);
        directMv.visitVarInsn(Opcodes.ALOAD, 1);
        directMv.visitVarInsn(Opcodes.ALOAD, 2);
        directMv.visitMethodInsn(Opcodes.INVOKESTATIC, REFLECT_PROXY_OWNER, "newProxyInstance", proxyDesc, false);
        directMv.visitInsn(Opcodes.ARETURN);
        directMv.visitMaxs(3, 3);
        directMv.visitEnd();
        directWriter.visitEnd();
        final List<String> directViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(directWriter.toByteArray()), directViolations);
        assertEquals(1, directViolations.size(), directViolations.toString());

        // 2. INVOKEDYNAMIC method reference inside mesh hot path
        final ClassWriter indyWriter = new ClassWriter(0);
        indyWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/mesh/SyntheticIndyProxy",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor indyMv =
                indyWriter.visitMethod(Opcodes.ACC_STATIC, "ref", "()Ljava/lang/Object;", null, null);
        indyMv.visitCode();
        indyMv.visitInvokeDynamicInsn(
                "apply",
                "()Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/LambdaMetafactory",
                        "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                        false),
                proxyHandle);
        indyMv.visitInsn(Opcodes.ARETURN);
        indyMv.visitMaxs(1, 0);
        indyMv.visitEnd();
        indyWriter.visitEnd();
        final List<String> indyViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(indyWriter.toByteArray()), indyViolations);
        assertEquals(1, indyViolations.size(), indyViolations.toString());

        // 3. LDC Handle and ConstantDynamic inside edit hot path
        final byte[] ldcHandleBytes =
                syntheticLdcHandleClass("dev/turboism/adapter/cubism/edit/SyntheticLdcProxy", proxyHandle);
        final List<String> ldcViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(ldcHandleBytes), ldcViolations);
        assertEquals(1, ldcViolations.size(), ldcViolations.toString());

        final ConstantDynamic condy = new ConstantDynamic(
                "proxy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                proxyHandle);
        final byte[] condyBytes =
                syntheticLdcHandleClass("dev/turboism/adapter/cubism/mesh/SyntheticCondyProxy", condy);
        final List<String> condyViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(condyBytes), condyViolations);
        assertEquals(1, condyViolations.size(), condyViolations.toString());

        // 4. Classes outside edit/mesh/optimization hot-path prefixes are not flagged by this scanner
        final byte[] outsideBytes =
                syntheticLdcHandleClass("dev/turboism/permissions/SyntheticOutsideProxy", proxyHandle);
        final List<String> outsideViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(outsideBytes), outsideViolations);
        assertTrue(outsideViolations.isEmpty(), outsideViolations.toString());

        // 5. Optimization hot-path classes outside the 4 host-callback whitelist entries are flagged
        final byte[] optBytes = syntheticLdcHandleClass(
                "dev/turboism/adapter/cubism/optimization/triangulation/SyntheticOptProxy", proxyHandle);
        final List<String> optViolations = new ArrayList<>();
        scanHotPathProxyClass(RUNTIME_MODULE, new ByteArrayInputStream(optBytes), optViolations);
        assertEquals(1, optViolations.size(), optViolations.toString());
    }

    @Test
    void dynamicProxySitesStayWithinRatchetManifest() throws Exception {
        final Path runtimeRoot = runtimeClassesRoot();
        final Path bootstrapRoot = bootstrapClassesRoot();

        final Map<String, Map<String, Integer>> actual = new LinkedHashMap<>();
        final Map<String, Integer> runtimeCounts = new TreeMap<>();
        final Map<String, Integer> bootstrapCounts = new TreeMap<>();

        final int runtimeScanned = scanLocation(runtimeRoot, in -> scanDynamicProxyClass(in, runtimeCounts));
        final int bootstrapScanned = scanLocation(bootstrapRoot, in -> scanDynamicProxyClass(in, bootstrapCounts));

        assertTrue(runtimeScanned > 100, "Expected to scan >100 :runtime classes from " + runtimeRoot);
        assertTrue(bootstrapScanned > 0, "Expected to scan >0 :bootstrap classes from " + bootstrapRoot);

        actual.put(RUNTIME_MODULE, runtimeCounts);
        actual.put(BOOTSTRAP_MODULE, bootstrapCounts);

        final Map<String, Map<String, Integer>> expected = loadRatchetManifest(DYNAMIC_PROXY_RATCHET_RESOURCE);
        final List<String> violations = evaluateRatchet(expected, actual);

        assertTrue(
                violations.isEmpty(),
                "Global dynamic proxy ratchet failed (manifest: "
                        + DYNAMIC_PROXY_RATCHET_RESOURCE
                        + "):\n  - "
                        + String.join("\n  - ", violations));
    }

    @Test
    void dynamicProxyRatchetScannerDetectsDirectMethodRefAndLdcBypasses() throws Exception {
        final String proxyDesc =
                "(Ljava/lang/ClassLoader;[Ljava/lang/Class;Ljava/lang/reflect/InvocationHandler;)Ljava/lang/Object;";
        final Handle proxyHandle =
                new Handle(Opcodes.H_INVOKESTATIC, REFLECT_PROXY_OWNER, "newProxyInstance", proxyDesc, false);

        // 1. Direct INVOKESTATIC call outside forbidden hot-path prefixes
        final ClassWriter directWriter = new ClassWriter(0);
        directWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/permissions/SyntheticDirectRatchetProxy",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor directMv = directWriter.visitMethod(Opcodes.ACC_STATIC, "create", proxyDesc, null, null);
        directMv.visitCode();
        directMv.visitVarInsn(Opcodes.ALOAD, 0);
        directMv.visitVarInsn(Opcodes.ALOAD, 1);
        directMv.visitVarInsn(Opcodes.ALOAD, 2);
        directMv.visitMethodInsn(Opcodes.INVOKESTATIC, REFLECT_PROXY_OWNER, "newProxyInstance", proxyDesc, false);
        directMv.visitInsn(Opcodes.ARETURN);
        directMv.visitMaxs(3, 3);
        directMv.visitEnd();
        directWriter.visitEnd();

        // 2. INVOKEDYNAMIC method reference outside forbidden hot-path prefixes
        final ClassWriter indyWriter = new ClassWriter(0);
        indyWriter.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/permissions/SyntheticIndyRatchetProxy",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor indyMv =
                indyWriter.visitMethod(Opcodes.ACC_STATIC, "ref", "()Ljava/lang/Object;", null, null);
        indyMv.visitCode();
        indyMv.visitInvokeDynamicInsn(
                "apply",
                "()Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/LambdaMetafactory",
                        "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                        false),
                proxyHandle);
        indyMv.visitInsn(Opcodes.ARETURN);
        indyMv.visitMaxs(1, 0);
        indyMv.visitEnd();
        indyWriter.visitEnd();

        // 3. LDC Handle and ConstantDynamic outside forbidden hot-path prefixes
        final byte[] ldcHandleBytes =
                syntheticLdcHandleClass("dev/turboism/permissions/SyntheticLdcRatchetProxy", proxyHandle);
        final ConstantDynamic condy = new ConstantDynamic(
                "proxy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                proxyHandle);
        final byte[] condyBytes = syntheticLdcHandleClass("dev/turboism/permissions/SyntheticCondyRatchetProxy", condy);

        // 4. Classes inside forbidden hot-path prefixes are excluded from the global ratchet
        final byte[] hotPathBytes = syntheticLdcHandleClass(
                "dev/turboism/adapter/cubism/optimization/export/ExportDeepCopySupport", proxyHandle);

        final Map<String, Integer> counts = new TreeMap<>();
        scanDynamicProxyClass(new ByteArrayInputStream(directWriter.toByteArray()), counts);
        scanDynamicProxyClass(new ByteArrayInputStream(indyWriter.toByteArray()), counts);
        scanDynamicProxyClass(new ByteArrayInputStream(ldcHandleBytes), counts);
        scanDynamicProxyClass(new ByteArrayInputStream(condyBytes), counts);
        scanDynamicProxyClass(new ByteArrayInputStream(hotPathBytes), counts);

        assertEquals(1, counts.get("dev/turboism/permissions/SyntheticDirectRatchetProxy"), counts.toString());
        assertEquals(1, counts.get("dev/turboism/permissions/SyntheticIndyRatchetProxy"), counts.toString());
        assertEquals(1, counts.get("dev/turboism/permissions/SyntheticLdcRatchetProxy"), counts.toString());
        assertEquals(1, counts.get("dev/turboism/permissions/SyntheticCondyRatchetProxy"), counts.toString());
        assertFalse(
                counts.containsKey("dev/turboism/adapter/cubism/optimization/export/ExportDeepCopySupport"),
                counts.toString());

        // Verify fail-closed ratchet semantics on unlisted, exceeded, and stale ceilings
        final Map<String, Map<String, Integer>> expectedUnlisted = Map.of(RUNTIME_MODULE, Map.of());
        final List<String> unlistedViolations = evaluateRatchet(expectedUnlisted, Map.of(RUNTIME_MODULE, counts));
        assertEquals(4, unlistedViolations.size(), unlistedViolations.toString());
        assertTrue(unlistedViolations.stream().allMatch(v -> v.startsWith("UNLISTED:")), unlistedViolations.toString());

        final Map<String, Integer> exceededActual = Map.of("dev/turboism/permissions/SyntheticDirectRatchetProxy", 2);
        final Map<String, Integer> exceededExpected = Map.of("dev/turboism/permissions/SyntheticDirectRatchetProxy", 1);
        final List<String> exceededViolations =
                evaluateRatchet(Map.of(RUNTIME_MODULE, exceededExpected), Map.of(RUNTIME_MODULE, exceededActual));
        assertEquals(1, exceededViolations.size(), exceededViolations.toString());
        assertTrue(exceededViolations.get(0).startsWith("EXCEEDED:"), exceededViolations.toString());

        final Map<String, Integer> staleExpected = Map.of("dev/turboism/permissions/SyntheticDirectRatchetProxy", 2);
        final Map<String, Integer> staleActual = Map.of("dev/turboism/permissions/SyntheticDirectRatchetProxy", 1);
        final List<String> staleViolations =
                evaluateRatchet(Map.of(RUNTIME_MODULE, staleExpected), Map.of(RUNTIME_MODULE, staleActual));
        assertEquals(1, staleViolations.size(), staleViolations.toString());
        assertTrue(staleViolations.get(0).startsWith("STALE:"), staleViolations.toString());
    }

    @Test
    void track3ScannerDetectsDirectMethodRefAndLdcReflectBoundaryBypasses() throws Exception {
        final List<String> directViolations = new ArrayList<>();
        try (InputStream in = classBytesOf(Track3DirectBypassFixture.class)) {
            scanTrack3Class(RUNTIME_MODULE, in, directViolations);
        }
        assertEquals(3, directViolations.size(), directViolations.toString());
        assertTrue(directViolations.stream().anyMatch(v -> v.contains("setAccessible")), directViolations.toString());
        assertTrue(directViolations.stream().anyMatch(v -> v.contains("Method.invoke")), directViolations.toString());
        assertTrue(
                directViolations.stream().anyMatch(v -> v.contains("Constructor.newInstance")),
                directViolations.toString());

        final Handle setAccessibleHandle = new Handle(
                Opcodes.H_INVOKEVIRTUAL, "java/lang/reflect/AccessibleObject", "setAccessible", "(Z)V", false);
        final byte[] ldcBytecode = syntheticLdcHandleClass("dev/turboism/test/Track3LdcBypass", setAccessibleHandle);
        final List<String> ldcViolations = new ArrayList<>();
        scanTrack3Class(RUNTIME_MODULE, new ByteArrayInputStream(ldcBytecode), ldcViolations);
        assertEquals(1, ldcViolations.size(), ldcViolations.toString());
        assertTrue(ldcViolations.get(0).contains("setAccessible"), ldcViolations.get(0));
    }

    @Test
    void ratchetRejectsUnlistedImperativeReflectionClass() {
        final Map<String, Map<String, Integer>> expected =
                Map.of(RUNTIME_MODULE, Map.of("dev/turboism/a/Existing", 2), BOOTSTRAP_MODULE, Map.of());
        final Map<String, Map<String, Integer>> actual = Map.of(
                RUNTIME_MODULE,
                Map.of("dev/turboism/a/Existing", 2, "dev/turboism/b/NewSite", 1),
                BOOTSTRAP_MODULE,
                Map.of());

        final List<String> violations = evaluateRatchet(expected, actual);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("UNLISTED"), violations.get(0));
        assertTrue(violations.get(0).contains("dev/turboism/b/NewSite"), violations.get(0));
    }

    @Test
    void ratchetRejectsExceededImperativeReflectionCount() {
        final Map<String, Map<String, Integer>> expected =
                Map.of(RUNTIME_MODULE, Map.of("dev/turboism/a/Existing", 2), BOOTSTRAP_MODULE, Map.of());
        final Map<String, Map<String, Integer>> actual =
                Map.of(RUNTIME_MODULE, Map.of("dev/turboism/a/Existing", 3), BOOTSTRAP_MODULE, Map.of());

        final List<String> violations = evaluateRatchet(expected, actual);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("EXCEEDED"), violations.get(0));
        assertTrue(violations.get(0).contains("3 > ceiling 2"), violations.get(0));
    }

    @Test
    void ratchetRejectsStaleOrUnderutilizedCeiling() {
        final Map<String, Map<String, Integer>> expected = Map.of(
                RUNTIME_MODULE,
                Map.of("dev/turboism/a/Reduced", 3, "dev/turboism/b/Cleaned", 1),
                BOOTSTRAP_MODULE,
                Map.of());
        final Map<String, Map<String, Integer>> actual =
                Map.of(RUNTIME_MODULE, Map.of("dev/turboism/a/Reduced", 2), BOOTSTRAP_MODULE, Map.of());

        final List<String> violations = evaluateRatchet(expected, actual);
        assertEquals(2, violations.size());
        assertTrue(violations.stream().allMatch(v -> v.contains("STALE")), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("dev/turboism/a/Reduced")), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("dev/turboism/b/Cleaned")), violations.toString());
    }

    @Test
    void ratchetPassesWhenActualMatchesManifestExactly() {
        final Map<String, Map<String, Integer>> expected = Map.of(
                RUNTIME_MODULE,
                Map.of("dev/turboism/a/Existing", 2),
                BOOTSTRAP_MODULE,
                Map.of("dev/turboism/bootstrap/Agent", 1));
        final Map<String, Map<String, Integer>> actual = Map.of(
                RUNTIME_MODULE,
                Map.of("dev/turboism/a/Existing", 2),
                BOOTSTRAP_MODULE,
                Map.of("dev/turboism/bootstrap/Agent", 1));

        assertTrue(evaluateRatchet(expected, actual).isEmpty());
    }

    @Test
    void track1ScannerRejectsMethodReferenceAndLdcHandleConstantBypasses() throws Exception {
        final List<String> methodRefViolations = new ArrayList<>();
        try (InputStream in = classBytesOf(Track1MethodRefBypassFixture.class)) {
            scanTrack1Class(RUNTIME_MODULE, in, methodRefViolations);
        }
        assertEquals(1, methodRefViolations.size(), methodRefViolations.toString());
        assertTrue(methodRefViolations.get(0).contains("HostHandles.field"), methodRefViolations.get(0));

        final Handle forbiddenHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                HOST_HANDLES_OWNER,
                "field",
                "(Ljava/lang/Class;Ljava/lang/String;)Ldev/turboism/core/reflect/HostHandles$HostField;",
                false);
        final byte[] ldcBytecode = syntheticLdcHandleClass("dev/turboism/test/Track1LdcBypass", forbiddenHandle);
        final List<String> ldcViolations = new ArrayList<>();
        scanTrack1Class(RUNTIME_MODULE, new ByteArrayInputStream(ldcBytecode), ldcViolations);
        assertEquals(1, ldcViolations.size(), ldcViolations.toString());
        assertTrue(ldcViolations.get(0).contains("HostHandles.field"), ldcViolations.get(0));
    }

    @Test
    void track1ScannerRejectsHostHandleBinderStringPassthroughDirectMethodRefAndLdcBypasses() throws Exception {
        final List<String> directViolations = new ArrayList<>();
        try (InputStream in = classBytesOf(Track1HostHandleBinderDirectBypassFixture.class)) {
            scanTrack1Class(RUNTIME_MODULE, in, directViolations);
        }
        assertEquals(8, directViolations.size(), directViolations.toString());
        for (final String sig : FORBIDDEN_STRING_BASED_SIGNATURES) {
            final String expectedFragment = HOST_HANDLE_BINDER_OWNER + "." + sig;
            assertTrue(
                    directViolations.stream().anyMatch(v -> v.contains(expectedFragment)),
                    "Missing Track 1 violation for " + expectedFragment + " in " + directViolations);
        }

        final List<String> methodRefViolations = new ArrayList<>();
        try (InputStream in = classBytesOf(Track1HostHandleBinderMethodRefBypassFixture.class)) {
            scanTrack1Class(RUNTIME_MODULE, in, methodRefViolations);
        }
        assertEquals(1, methodRefViolations.size(), methodRefViolations.toString());
        assertTrue(methodRefViolations.get(0).contains("HostHandleBinder.field"), methodRefViolations.get(0));

        final Handle binderVirtualHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                HOST_HANDLE_BINDER_OWNER,
                "virtual",
                "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;",
                false);
        final byte[] ldcBytecode =
                syntheticLdcHandleClass("dev/turboism/test/Track1BinderLdcBypass", binderVirtualHandle);
        final List<String> ldcViolations = new ArrayList<>();
        scanTrack1Class(RUNTIME_MODULE, new ByteArrayInputStream(ldcBytecode), ldcViolations);
        assertEquals(1, ldcViolations.size(), ldcViolations.toString());
        assertTrue(ldcViolations.get(0).contains("HostHandleBinder.virtual"), ldcViolations.get(0));

        final Handle binderLoadHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                HOST_HANDLE_BINDER_OWNER,
                "load",
                "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                false);
        final ConstantDynamic condy = new ConstantDynamic(
                "binderLoadCondy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                binderLoadHandle);
        final byte[] condyBytecode = syntheticLdcHandleClass("dev/turboism/test/Track1BinderCondyBypass", condy);
        final List<String> condyViolations = new ArrayList<>();
        scanTrack1Class(RUNTIME_MODULE, new ByteArrayInputStream(condyBytecode), condyViolations);
        assertEquals(1, condyViolations.size(), condyViolations.toString());
        assertTrue(condyViolations.get(0).contains("HostHandleBinder.load"), condyViolations.get(0));
    }

    @Test
    void hostHandleBinderRatchetScannerDetectsDirectMethodRefAndLdcBypasses() throws Exception {
        final Map<String, Integer> directCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track2bHostHandleBinderDirectFixture.class)) {
            scanHostHandleBinderClass(in, directCounts);
        }
        final String directTopLevel = topLevelInternalName(
                Track2bHostHandleBinderDirectFixture.class.getName().replace('.', '/'));
        assertEquals(2, directCounts.getOrDefault(directTopLevel, 0), directCounts.toString());

        final Map<String, Integer> methodRefCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track2bHostHandleBinderMethodRefFixture.class)) {
            scanHostHandleBinderClass(in, methodRefCounts);
        }
        final String methodRefTopLevel = topLevelInternalName(
                Track2bHostHandleBinderMethodRefFixture.class.getName().replace('.', '/'));
        assertEquals(1, methodRefCounts.getOrDefault(methodRefTopLevel, 0), methodRefCounts.toString());

        final Handle declaredFieldHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                HOST_HANDLE_BINDER_OWNER,
                "declaredField",
                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;",
                false);
        final byte[] ldcBytecode =
                syntheticLdcHandleClass("dev/turboism/test/Track2bBinderLdcBypass", declaredFieldHandle);
        final Map<String, Integer> ldcCounts = new TreeMap<>();
        scanHostHandleBinderClass(new ByteArrayInputStream(ldcBytecode), ldcCounts);
        assertEquals(1, ldcCounts.getOrDefault("dev/turboism/test/Track2bBinderLdcBypass", 0), ldcCounts.toString());

        final Handle invokeMethodHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                HOST_HANDLE_BINDER_OWNER,
                "invokeMethod",
                "(Ljava/lang/reflect/Method;Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;",
                false);
        final ConstantDynamic condy = new ConstantDynamic(
                "binderInvokeCondy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                invokeMethodHandle);
        final byte[] condyBytecode = syntheticLdcHandleClass("dev/turboism/test/Track2bBinderCondyBypass", condy);
        final Map<String, Integer> condyCounts = new TreeMap<>();
        scanHostHandleBinderClass(new ByteArrayInputStream(condyBytecode), condyCounts);
        assertEquals(
                1, condyCounts.getOrDefault("dev/turboism/test/Track2bBinderCondyBypass", 0), condyCounts.toString());

        // Track 1 pass-through signatures are forbidden with zero exemptions and must not double-count in Track 2b.
        final Map<String, Integer> passthroughCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track1HostHandleBinderDirectBypassFixture.class)) {
            scanHostHandleBinderClass(in, passthroughCounts);
        }
        assertTrue(passthroughCounts.isEmpty(), passthroughCounts.toString());
    }

    @Test
    void track2ScannerDetectsMethodReferenceAndLdcHandleConstantBypasses() throws Exception {
        final Map<String, Integer> methodRefCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track2MethodRefBypassFixture.class)) {
            scanTrack2Class(in, methodRefCounts);
        }
        final String fixtureTopLevel = topLevelInternalName(
                Track2MethodRefBypassFixture.class.getName().replace('.', '/'));
        assertEquals(2, methodRefCounts.getOrDefault(fixtureTopLevel, 0), methodRefCounts.toString());

        final Handle declaredMethodsHandle = new Handle(
                Opcodes.H_INVOKEVIRTUAL, CLASS_OWNER, "getDeclaredMethods", "()[Ljava/lang/reflect/Method;", false);
        final byte[] ldcBytecode = syntheticLdcHandleClass("dev/turboism/test/Track2LdcBypass", declaredMethodsHandle);
        final Map<String, Integer> ldcCounts = new TreeMap<>();
        scanTrack2Class(new ByteArrayInputStream(ldcBytecode), ldcCounts);
        assertEquals(1, ldcCounts.getOrDefault("dev/turboism/test/Track2LdcBypass", 0), ldcCounts.toString());

        final Handle lookupHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                METHOD_HANDLES_OWNER,
                "lookup",
                "()Ljava/lang/invoke/MethodHandles$Lookup;",
                false);
        final ConstantDynamic condy = new ConstantDynamic(
                "lookupCondy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                lookupHandle);
        final byte[] condyBytecode = syntheticLdcHandleClass("dev/turboism/test/Track2CondyBypass", condy);
        final Map<String, Integer> condyCounts = new TreeMap<>();
        scanTrack2Class(new ByteArrayInputStream(condyBytecode), condyCounts);
        assertEquals(1, condyCounts.getOrDefault("dev/turboism/test/Track2CondyBypass", 0), condyCounts.toString());
    }

    @Test
    void track2ScannerDetectsPublicLookupAndPluralClassReflectionBypasses() throws Exception {
        final Map<String, Integer> directCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track2PublicLookupAndPluralDirectFixture.class)) {
            scanTrack2Class(in, directCounts);
        }
        final String directTopLevel = topLevelInternalName(
                Track2PublicLookupAndPluralDirectFixture.class.getName().replace('.', '/'));
        assertEquals(4, directCounts.getOrDefault(directTopLevel, 0), directCounts.toString());

        final Map<String, Integer> methodRefCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track2PublicLookupAndPluralMethodRefFixture.class)) {
            scanTrack2Class(in, methodRefCounts);
        }
        final String methodRefTopLevel = topLevelInternalName(
                Track2PublicLookupAndPluralMethodRefFixture.class.getName().replace('.', '/'));
        assertEquals(4, methodRefCounts.getOrDefault(methodRefTopLevel, 0), methodRefCounts.toString());

        final Handle publicLookupHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                METHOD_HANDLES_OWNER,
                "publicLookup",
                "()Ljava/lang/invoke/MethodHandles$Lookup;",
                false);
        final byte[] ldcPublicLookup =
                syntheticLdcHandleClass("dev/turboism/test/Track2PublicLookupLdcBypass", publicLookupHandle);
        final Map<String, Integer> ldcPublicLookupCounts = new TreeMap<>();
        scanTrack2Class(new ByteArrayInputStream(ldcPublicLookup), ldcPublicLookupCounts);
        assertEquals(
                1,
                ldcPublicLookupCounts.getOrDefault("dev/turboism/test/Track2PublicLookupLdcBypass", 0),
                ldcPublicLookupCounts.toString());

        final Handle getMethodsHandle =
                new Handle(Opcodes.H_INVOKEVIRTUAL, CLASS_OWNER, "getMethods", "()[Ljava/lang/reflect/Method;", false);
        final ConstantDynamic condy = new ConstantDynamic(
                "getMethodsCondy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                getMethodsHandle);
        final byte[] condyBytecode = syntheticLdcHandleClass("dev/turboism/test/Track2PluralCondyBypass", condy);
        final Map<String, Integer> condyCounts = new TreeMap<>();
        scanTrack2Class(new ByteArrayInputStream(condyBytecode), condyCounts);
        assertEquals(
                1, condyCounts.getOrDefault("dev/turboism/test/Track2PluralCondyBypass", 0), condyCounts.toString());
    }

    @Test
    void track3bFieldReflectionScannerDetectsDirectMethodRefAndLdcBypasses() throws Exception {
        final Map<String, Integer> directCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track3bFieldDirectBypassFixture.class)) {
            scanFieldReflectionClass(in, directCounts);
        }
        final String directTopLevel = topLevelInternalName(
                Track3bFieldDirectBypassFixture.class.getName().replace('.', '/'));
        assertEquals(4, directCounts.getOrDefault(directTopLevel, 0), directCounts.toString());

        final Map<String, Integer> methodRefCounts = new TreeMap<>();
        try (InputStream in = classBytesOf(Track3bFieldMethodRefBypassFixture.class)) {
            scanFieldReflectionClass(in, methodRefCounts);
        }
        final String methodRefTopLevel = topLevelInternalName(
                Track3bFieldMethodRefBypassFixture.class.getName().replace('.', '/'));
        assertEquals(3, methodRefCounts.getOrDefault(methodRefTopLevel, 0), methodRefCounts.toString());

        final Handle fieldGetHandle = new Handle(
                Opcodes.H_INVOKEVIRTUAL, REFLECT_FIELD_OWNER, "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        final byte[] ldcBytecode = syntheticLdcHandleClass("dev/turboism/test/Track3bFieldLdcBypass", fieldGetHandle);
        final Map<String, Integer> ldcCounts = new TreeMap<>();
        scanFieldReflectionClass(new ByteArrayInputStream(ldcBytecode), ldcCounts);
        assertEquals(1, ldcCounts.getOrDefault("dev/turboism/test/Track3bFieldLdcBypass", 0), ldcCounts.toString());

        final Handle fieldSetIntHandle =
                new Handle(Opcodes.H_INVOKEVIRTUAL, REFLECT_FIELD_OWNER, "setInt", "(Ljava/lang/Object;I)V", false);
        final ConstantDynamic condy = new ConstantDynamic(
                "fieldSetIntCondy",
                "Ljava/lang/Object;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "dev/turboism/test/Bootstrap",
                        "bsm",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                fieldSetIntHandle);
        final byte[] condyBytecode = syntheticLdcHandleClass("dev/turboism/test/Track3bFieldCondyBypass", condy);
        final Map<String, Integer> condyCounts = new TreeMap<>();
        scanFieldReflectionClass(new ByteArrayInputStream(condyBytecode), condyCounts);
        assertEquals(
                1, condyCounts.getOrDefault("dev/turboism/test/Track3bFieldCondyBypass", 0), condyCounts.toString());
    }

    private static InputStream classBytesOf(final Class<?> type) {
        final String resource = "/" + type.getName().replace('.', '/') + ".class";
        final InputStream in = type.getResourceAsStream(resource);
        assertNotNull(in, "Missing compiled fixture bytecode: " + resource);
        return in;
    }

    private static byte[] syntheticLdcHandleClass(final String internalName, final Object constant) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(Opcodes.ACC_STATIC, "load", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitLdcInsn(constant);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @FunctionalInterface
    private interface HostFieldLookup {
        HostHandles.HostField apply(Class<?> owner, String name) throws Exception;
    }

    @SuppressWarnings("unused")
    private static final class Track1MethodRefBypassFixture {
        static HostFieldLookup ref() {
            return HostHandles::field;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track1HostHandleBinderDirectBypassFixture {
        static void allEightPassthroughs(final ClassLoader loader, final Class<?> owner, final MethodType shape)
                throws Exception {
            HostHandleBinder.load(loader, "com/example/Host");
            HostHandleBinder.virtual(owner, "m", "()V", shape);
            HostHandleBinder.staticCall(owner, "s", "()V", shape);
            HostHandleBinder.construct(owner, "()V", shape);
            HostHandleBinder.getter(owner, "f", "I", shape);
            HostHandleBinder.setter(owner, "f", "I", shape);
            HostHandleBinder.field(owner, "f");
            HostHandleBinder.field(owner, "f", "I");
        }
    }

    @SuppressWarnings("unused")
    private static final class Track1HostHandleBinderMethodRefBypassFixture {
        static HostFieldLookup ref() {
            return HostHandleBinder::field;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track2bHostHandleBinderDirectFixture {
        static Object direct(final Class<?> owner, final Method method) throws Exception {
            HostHandleBinder.findField(owner, "x");
            return HostHandleBinder.invokeMethod(method, null);
        }
    }

    @SuppressWarnings("unused")
    private static final class Track2bHostHandleBinderMethodRefFixture {
        static Consumer<AccessibleObject> openRef() {
            return HostHandleBinder::open;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track2MethodRefBypassFixture {
        static Function<Class<?>, Method[]> declaredMethodsRef() {
            return Class::getDeclaredMethods;
        }

        static Supplier<MethodHandles.Lookup> lookupRef() {
            return MethodHandles::lookup;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track3DirectBypassFixture {
        static void bypass(
                final java.lang.reflect.Field field, final Method method, final java.lang.reflect.Constructor<?> ctor)
                throws Exception {
            field.setAccessible(true);
            method.invoke(null);
            ctor.newInstance();
        }
    }

    @SuppressWarnings("unused")
    private static final class Track2PublicLookupAndPluralDirectFixture {
        static Object direct(final Class<?> owner) {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final Method[] methods = owner.getMethods();
            final java.lang.reflect.Field[] fields = owner.getFields();
            final java.lang.reflect.Constructor<?>[] ctors = owner.getConstructors();
            return lookup.toString() + methods.length + fields.length + ctors.length;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track2PublicLookupAndPluralMethodRefFixture {
        static Supplier<MethodHandles.Lookup> publicLookupRef() {
            return MethodHandles::publicLookup;
        }

        static Function<Class<?>, Method[]> methodsRef() {
            return Class::getMethods;
        }

        static Function<Class<?>, java.lang.reflect.Field[]> fieldsRef() {
            return Class::getFields;
        }

        static Function<Class<?>, java.lang.reflect.Constructor<?>[]> constructorsRef() {
            return Class::getConstructors;
        }
    }

    @FunctionalInterface
    private interface FieldGetter {
        Object read(java.lang.reflect.Field field, Object target) throws IllegalAccessException;
    }

    @FunctionalInterface
    private interface FieldIntGetter {
        int readInt(java.lang.reflect.Field field, Object target) throws IllegalAccessException;
    }

    @FunctionalInterface
    private interface FieldSetter {
        void write(java.lang.reflect.Field field, Object target, Object value) throws IllegalAccessException;
    }

    @SuppressWarnings("unused")
    private static final class Track3bFieldDirectBypassFixture {
        static String bypass(final java.lang.reflect.Field field, final Object target) throws Exception {
            final String metadataOnly = field.getName();
            final Object value = field.get(target);
            final int intValue = field.getInt(target);
            field.set(target, value);
            field.setBoolean(target, intValue == 0);
            return metadataOnly;
        }
    }

    @SuppressWarnings("unused")
    private static final class Track3bFieldMethodRefBypassFixture {
        static FieldGetter getRef() {
            return java.lang.reflect.Field::get;
        }

        static FieldIntGetter getIntRef() {
            return java.lang.reflect.Field::getInt;
        }

        static FieldSetter setRef() {
            return java.lang.reflect.Field::set;
        }
    }

    static List<String> evaluateRatchet(
            final Map<String, Map<String, Integer>> expectedByModule,
            final Map<String, Map<String, Integer>> actualByModule) {
        final List<String> violations = new ArrayList<>();
        final Set<String> allModules = new TreeSet<>();
        allModules.addAll(expectedByModule.keySet());
        allModules.addAll(actualByModule.keySet());

        for (final String module : allModules) {
            if (!actualByModule.containsKey(module)) {
                violations.add("UNEXPECTED_MODULE: ratchet manifest references unknown module '" + module + "'");
                continue;
            }
            final Map<String, Integer> expected = expectedByModule.getOrDefault(module, Map.of());
            final Map<String, Integer> actual = actualByModule.getOrDefault(module, Map.of());

            final Set<String> allClasses = new TreeSet<>();
            allClasses.addAll(expected.keySet());
            allClasses.addAll(actual.keySet());

            for (final String className : allClasses) {
                final Integer ceiling = expected.get(className);
                final int observed = actual.getOrDefault(className, 0);
                if (ceiling == null) {
                    if (observed > 0) {
                        violations.add("UNLISTED: "
                                + module
                                + ":"
                                + className
                                + " has "
                                + observed
                                + " imperative reflection call(s) not listed in ratchet manifest");
                    }
                } else if (ceiling <= 0) {
                    violations.add("INVALID_CEILING: "
                            + module
                            + ":"
                            + className
                            + " has non-positive ceiling "
                            + ceiling
                            + " (remove entry instead)");
                } else if (observed > ceiling) {
                    violations.add("EXCEEDED: "
                            + module
                            + ":"
                            + className
                            + " has "
                            + observed
                            + " imperative reflection call(s): "
                            + observed
                            + " > ceiling "
                            + ceiling);
                } else if (observed < ceiling) {
                    violations.add("STALE: "
                            + module
                            + ":"
                            + className
                            + " has "
                            + observed
                            + " imperative reflection call(s): "
                            + observed
                            + " < ceiling "
                            + ceiling
                            + " (shrink or remove ratchet entry)");
                }
            }
        }
        return violations;
    }

    private static Map<String, Map<String, Integer>> loadRatchetManifest(final String resourcePath) throws IOException {
        try (InputStream in = HostHandlesDeclarativeGateTest.class.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing ratchet manifest resource: " + resourcePath);
            final JsonNode root = JSON.readTree(in);
            assertEquals(1, root.path("schemaVersion").asInt(-1), "Unsupported ratchet manifest schemaVersion");
            final JsonNode modulesNode = root.path("modules");
            assertTrue(modulesNode.isObject(), "Ratchet manifest must contain a 'modules' object");

            final Map<String, Map<String, Integer>> expected = new LinkedHashMap<>();
            final Iterator<Map.Entry<String, JsonNode>> moduleFields = modulesNode.fields();
            while (moduleFields.hasNext()) {
                final Map.Entry<String, JsonNode> moduleEntry = moduleFields.next();
                final JsonNode classMapNode = moduleEntry.getValue();
                assertTrue(
                        classMapNode.isObject(),
                        "Ratchet manifest module '" + moduleEntry.getKey() + "' must be a JSON object");
                final Map<String, Integer> classCeilings = new TreeMap<>();
                final Iterator<Map.Entry<String, JsonNode>> classFields = classMapNode.fields();
                while (classFields.hasNext()) {
                    final Map.Entry<String, JsonNode> classEntry = classFields.next();
                    assertTrue(
                            classEntry.getValue().isInt(),
                            "Ceiling for " + moduleEntry.getKey() + ":" + classEntry.getKey() + " must be an int");
                    classCeilings.put(classEntry.getKey(), classEntry.getValue().asInt());
                }
                expected.put(moduleEntry.getKey(), classCeilings);
            }
            assertTrue(expected.containsKey(RUNTIME_MODULE), "Ratchet manifest must declare 'runtime' module");
            assertTrue(expected.containsKey(BOOTSTRAP_MODULE), "Ratchet manifest must declare 'bootstrap' module");
            return expected;
        }
    }

    private static Path runtimeClassesRoot() throws Exception {
        final URL codeSource =
                HostBindingTable.class.getProtectionDomain().getCodeSource().getLocation();
        return Path.of(codeSource.toURI());
    }

    private static Path bootstrapClassesRoot() {
        final String property = System.getProperty(BOOTSTRAP_CLASSES_PROPERTY);
        assertNotNull(
                property,
                "System property '"
                        + BOOTSTRAP_CLASSES_PROPERTY
                        + "' must be configured by Gradle so :bootstrap bytecode is always scanned");
        assertFalse(property.isBlank(), BOOTSTRAP_CLASSES_PROPERTY + " must not be blank");
        final Path root = Path.of(property);
        assertTrue(Files.isDirectory(root), "Expected :bootstrap classes directory to exist at " + root);
        return root;
    }

    @FunctionalInterface
    private interface ClassStreamConsumer {
        void accept(InputStream in) throws IOException;
    }

    private static int scanLocation(final Path root, final ClassStreamConsumer consumer) throws IOException {
        int scanned = 0;
        if (Files.isDirectory(root)) {
            try (Stream<Path> paths = Files.walk(root)) {
                final List<Path> classFiles = paths.filter(p -> Files.isRegularFile(p)
                                && p.getFileName().toString().endsWith(".class"))
                        .sorted()
                        .toList();
                for (final Path classFile : classFiles) {
                    try (InputStream in = Files.newInputStream(classFile)) {
                        consumer.accept(in);
                        scanned++;
                    }
                }
            }
        } else if (Files.isRegularFile(root) && root.getFileName().toString().endsWith(".jar")) {
            try (JarFile jar = new JarFile(root.toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            consumer.accept(in);
                            scanned++;
                        }
                    }
                }
            }
        } else {
            throw new IllegalStateException("Unexpected classes location: " + root);
        }
        return scanned;
    }

    private static void scanTrack1Class(final String module, final InputStream in, final List<String> violations)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String currentClass;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.currentClass = name;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (isAllowedTrack1Caller(currentClass)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfForbidden(owner, name, descriptor);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfForbidden(handle.getOwner(), handle.getName(), handle.getDesc());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfForbidden(
                                    final String owner, final String name, final String descriptor) {
                                if ((HOST_HANDLES_OWNER.equals(owner) || HOST_HANDLE_BINDER_OWNER.equals(owner))
                                        && FORBIDDEN_STRING_BASED_SIGNATURES.contains(name + descriptor)) {
                                    violations.add(module
                                            + ":"
                                            + currentClass
                                            + "."
                                            + methodName
                                            + methodDescriptor
                                            + " -> "
                                            + owner
                                            + "."
                                            + name
                                            + descriptor);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void scanSetAccessibleClass(final String module, final InputStream in, final List<String> violations)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String currentClass;
                    private boolean skip;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.currentClass = name;
                        final String topLevel = topLevelInternalName(name);
                        this.skip = topLevel == null || topLevel.startsWith(REFLECT_INFRA_PREFIX);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (skip) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfSetAccessible(owner, name, descriptor);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfSetAccessible(handle.getOwner(), handle.getName(), handle.getDesc());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfSetAccessible(
                                    final String owner, final String name, final String descriptor) {
                                if (ACCESSIBLE_OBJECT_OWNERS.contains(owner) && "setAccessible".equals(name)) {
                                    violations.add(module
                                            + ":"
                                            + currentClass
                                            + "."
                                            + methodName
                                            + methodDescriptor
                                            + " -> "
                                            + owner
                                            + "."
                                            + name
                                            + descriptor);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void scanTrack2Class(final InputStream in, final Map<String, Integer> countsByTopLevelClass)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String topLevelClass;
                    private boolean skip;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.topLevelClass = topLevelInternalName(name);
                        this.skip = this.topLevelClass == null || this.topLevelClass.startsWith(REFLECT_INFRA_PREFIX);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (skip) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfImperative(owner, name);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfImperative(handle.getOwner(), handle.getName());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfImperative(final String owner, final String name) {
                                if (isTrack2ImperativeCall(owner, name)) {
                                    countsByTopLevelClass.merge(topLevelClass, 1, Integer::sum);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void scanHostHandleBinderClass(
            final InputStream in, final Map<String, Integer> countsByTopLevelClass) throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String topLevelClass;
                    private boolean skip;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.topLevelClass = topLevelInternalName(name);
                        this.skip = this.topLevelClass == null || this.topLevelClass.startsWith(REFLECT_INFRA_PREFIX);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (skip) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfHostHandleBinderImperative(owner, name, descriptor);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfHostHandleBinderImperative(
                                                handle.getOwner(), handle.getName(), handle.getDesc());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfHostHandleBinderImperative(
                                    final String owner, final String name, final String descriptor) {
                                if (isHostHandleBinderImperativeCall(owner, name, descriptor)) {
                                    countsByTopLevelClass.merge(topLevelClass, 1, Integer::sum);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static boolean isHostHandleBinderImperativeCall(
            final String owner, final String name, final String descriptor) {
        if (!HOST_HANDLE_BINDER_OWNER.equals(owner) && !owner.startsWith(HOST_HANDLE_BINDER_OWNER + "$")) {
            return false;
        }
        return !(HOST_HANDLE_BINDER_OWNER.equals(owner)
                && FORBIDDEN_STRING_BASED_SIGNATURES.contains(name + descriptor));
    }

    private static boolean isMethodHandle(final Handle handle) {
        return switch (handle.getTag()) {
            case Opcodes.H_INVOKEVIRTUAL,
                    Opcodes.H_INVOKESTATIC,
                    Opcodes.H_INVOKESPECIAL,
                    Opcodes.H_NEWINVOKESPECIAL,
                    Opcodes.H_INVOKEINTERFACE -> true;
            default -> false;
        };
    }

    private static void scanTrack3Class(final String module, final InputStream in, final List<String> violations)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String currentClass;
                    private String topLevelClass;
                    private boolean skip;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.currentClass = name;
                        this.topLevelClass = topLevelInternalName(name);
                        this.skip = this.topLevelClass == null || this.topLevelClass.startsWith(REFLECT_INFRA_PREFIX);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (skip) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfForbidden(owner, name, descriptor);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfForbidden(handle.getOwner(), handle.getName(), handle.getDesc());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfForbidden(
                                    final String owner, final String name, final String descriptor) {
                                if (isTrack3ForbiddenCall(topLevelClass, owner, name)) {
                                    violations.add(module
                                            + ":"
                                            + currentClass
                                            + "."
                                            + methodName
                                            + methodDescriptor
                                            + " -> "
                                            + owner
                                            + "."
                                            + name
                                            + descriptor);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void scanFieldReflectionClass(final InputStream in, final Map<String, Integer> countsByTopLevelClass)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String topLevelClass;
                    private boolean skip;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.topLevelClass = topLevelInternalName(name);
                        this.skip = this.topLevelClass == null || this.topLevelClass.startsWith(REFLECT_INFRA_PREFIX);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (skip) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfFieldReflection(owner, name);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfFieldReflection(handle.getOwner(), handle.getName());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfFieldReflection(final String owner, final String name) {
                                if (isTrack3bFieldReflectionCall(owner, name)) {
                                    countsByTopLevelClass.merge(topLevelClass, 1, Integer::sum);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void scanDynamicProxyClass(final InputStream in, final Map<String, Integer> counts)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String topLevel;
                    private boolean inForbiddenHotPathPrefix;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.topLevel = topLevelInternalName(name);
                        this.inForbiddenHotPathPrefix = topLevel != null && hasForbiddenHotPathProxyPrefix(topLevel);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (topLevel == null || inForbiddenHotPathPrefix) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfDynamicProxy(owner, name);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfDynamicProxy(handle.getOwner(), handle.getName());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfDynamicProxy(final String owner, final String name) {
                                if (REFLECT_PROXY_OWNER.equals(owner) && "newProxyInstance".equals(name)) {
                                    counts.merge(topLevel, 1, Integer::sum);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static boolean hasForbiddenHotPathProxyPrefix(final String topLevel) {
        for (final String prefix : HOT_PATH_PROXY_FORBIDDEN_PREFIXES) {
            if (topLevel.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static void scanHotPathProxyClass(final String module, final InputStream in, final List<String> violations)
            throws IOException {
        final ClassReader reader = new ClassReader(in);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private String currentClass;
                    private boolean inHotPath;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.currentClass = name;
                        final String topLevel = topLevelInternalName(name);
                        this.inHotPath = topLevel != null && isHotPathProxyForbiddenClass(topLevel);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!inHotPath) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String descriptor,
                                    final boolean isInterface) {
                                recordIfDynamicProxy(owner, name, descriptor);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String descriptor,
                                    final Handle bootstrapMethodHandle,
                                    final Object... bootstrapMethodArguments) {
                                inspectConstant(bootstrapMethodHandle);
                                if (bootstrapMethodArguments != null) {
                                    for (final Object arg : bootstrapMethodArguments) {
                                        inspectConstant(arg);
                                    }
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                inspectConstant(value);
                            }

                            private void inspectConstant(final Object value) {
                                if (value instanceof Handle handle) {
                                    if (isMethodHandle(handle)) {
                                        recordIfDynamicProxy(handle.getOwner(), handle.getName(), handle.getDesc());
                                    }
                                } else if (value instanceof ConstantDynamic condy) {
                                    inspectConstant(condy.getBootstrapMethod());
                                    for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                                        inspectConstant(condy.getBootstrapMethodArgument(i));
                                    }
                                }
                            }

                            private void recordIfDynamicProxy(
                                    final String owner, final String name, final String descriptor) {
                                if (REFLECT_PROXY_OWNER.equals(owner) && "newProxyInstance".equals(name)) {
                                    violations.add(module
                                            + ":"
                                            + currentClass
                                            + "."
                                            + methodName
                                            + methodDescriptor
                                            + " -> "
                                            + owner
                                            + "."
                                            + name
                                            + descriptor);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static boolean isHotPathProxyForbiddenClass(final String topLevelClass) {
        if (ALLOWED_HOT_PATH_HOST_CALLBACK_PROXY_CLASSES.contains(topLevelClass)) {
            return false;
        }
        for (final String prefix : HOT_PATH_PROXY_FORBIDDEN_PREFIXES) {
            if (topLevelClass.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTrack3bFieldReflectionCall(final String owner, final String name) {
        return REFLECT_FIELD_OWNER.equals(owner) && TRACK3B_FIELD_ACCESS_METHODS.contains(name);
    }

    private static boolean isTrack3ForbiddenCall(final String topLevelClass, final String owner, final String name) {
        if (TRACK3_SET_ACCESSIBLE_OWNERS.contains(owner) && "setAccessible".equals(name)) {
            return true;
        }
        if (REFLECT_METHOD_OWNER.equals(owner) && "invoke".equals(name)) {
            return !ALLOWED_TRACK3_METHOD_INVOKE_BOUNDARIES.contains(topLevelClass);
        }
        return REFLECT_CONSTRUCTOR_OWNER.equals(owner) && "newInstance".equals(name);
    }

    private static boolean isTrack2ImperativeCall(final String owner, final String name) {
        if (METHOD_HANDLE_CACHE_OWNER.equals(owner) || owner.startsWith(METHOD_HANDLE_CACHE_OWNER + "$")) {
            return true;
        }
        if (REFLECT_HANDLES_OWNER.equals(owner) || owner.startsWith(REFLECT_HANDLES_OWNER + "$")) {
            return true;
        }
        if (METHOD_HANDLES_OWNER.equals(owner)
                && ("lookup".equals(name) || "privateLookupIn".equals(name) || "publicLookup".equals(name))) {
            return true;
        }
        return CLASS_OWNER.equals(owner) && TRACK2_CLASS_DECLARED_METHODS.contains(name);
    }

    private static boolean isAllowedTrack1Caller(final String internalName) {
        final String topLevel = topLevelInternalName(internalName);
        return topLevel != null && ALLOWED_TRACK1_CALLERS.contains(topLevel);
    }

    private static String topLevelInternalName(final String internalName) {
        if (internalName == null) {
            return null;
        }
        final int dollar = internalName.indexOf('$');
        return dollar > 0 ? internalName.substring(0, dollar) : internalName;
    }
}
