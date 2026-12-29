package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Verifies character-identical formatting, streaming JSONIC pretty-printing, 21-release host
 * patching, idempotency, and strict -Xverify:all linkage for motion3 and physics3 export.
 */
final class MotionExportAccelerationTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final long RANDOM_SEED = 0x5EED_C0B15AL;
    private static final int RANDOM_SAMPLE_COUNT = 5_000;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String JSONIC_JAR_NAME = "jsonic-1.3.10.jar";
    private static final String JSONIC_CLASS_NAME = "net.arnx.jsonic.JSON";
    private static final String CLASS_SUFFIX = ".class";
    private static final String JAR_SUFFIX = ".jar";
    private static final String VERSION_5305 = "5.3.05";
    private static final String VERSION_53_PREFIX = "5.3.";
    private static final String MOTION_CLASS_50_52 = "com/live2d/cubism/doc/animation/io/p";
    private static final String MOTION_CLASS_53 = "com/live2d/cubism/doc/animation/io/q";
    private static final String PHYSICS_CLASS = "com/live2d/cubism/doc/gameData/a/a";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_LIB_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib";
    private static final Set<String> STUB_PREFIXES =
            Set.of("org.jdom.", "org.apache.logging.", "org.apache.commons.", "com.jogamp.", "net.arnx.jsonic.");
    private static final String HELPER_INTERNAL = Type.getInternalName(MotionExportFastSupport.class);

    @Test
    void decimalFormatDoubleAndObjectParityAcrossEdgeCasesAndLocales() {
        final double[] edgeValues = {
            0.0d,
            -0.0d,
            -0.00001d,
            0.00001d,
            -0.0004d,
            -0.0005d,
            0.0005d,
            0.0015d,
            0.0025d,
            0.0035d,
            0.0045d,
            0.005d,
            0.05d,
            0.5d,
            1.0d,
            -1.0d,
            1.005d,
            2.675d,
            0.123456d,
            -0.123456d,
            999_999.9999d,
            -999_999.9999d,
            1_000_000.0d,
            1_000_000.5d,
            1e12d,
            -1e12d,
            1e-9d,
            -1e-9d,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            Double.MAX_VALUE,
            Double.MIN_VALUE
        };

        final Locale[] locales = {Locale.US, Locale.GERMANY};
        final Random rng = new Random(RANDOM_SEED);

        for (final Locale locale : locales) {
            final DecimalFormat df = new DecimalFormat("0", DecimalFormatSymbols.getInstance(locale));
            df.setGroupingUsed(false);
            for (int maxFrac = 0; maxFrac <= 8; maxFrac++) {
                final int fracDigits = maxFrac;
                df.setMaximumFractionDigits(fracDigits);
                for (final double v : edgeValues) {
                    assertEquals(
                            df.format(v),
                            MotionExportFastSupport.formatDouble(df, v),
                            () -> "Mismatch for locale=" + locale + " maxFrac=" + fracDigits + " v=" + v);
                    assertEquals(
                            df.format(Double.valueOf(v)), MotionExportFastSupport.formatObject(df, Double.valueOf(v)));
                    final float fv = (float) v;
                    assertEquals(
                            df.format(Float.valueOf(fv)), MotionExportFastSupport.formatObject(df, Float.valueOf(fv)));
                }
                for (int i = 0; i < RANDOM_SAMPLE_COUNT / 9; i++) {
                    final double v = (rng.nextDouble() - 0.5d) * 200_000.0d;
                    assertEquals(df.format(v), MotionExportFastSupport.formatDouble(df, v));
                }
            }

            df.setMaximumFractionDigits(3);
            for (final int iv : new int[] {0, 1, -1, 42, -999_999, 1_500_000, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                assertEquals(df.format(iv), MotionExportFastSupport.formatObject(df, iv));
            }
            for (final long lv : new long[] {0L, -1L, 123_456L, -123_456L, Long.MIN_VALUE, Long.MAX_VALUE}) {
                assertEquals(df.format(lv), MotionExportFastSupport.formatObject(df, lv));
            }
            assertEquals(
                    df.format(new BigDecimal("12.3456")),
                    MotionExportFastSupport.formatObject(df, new BigDecimal("12.3456")));
        }

        final DecimalFormat customGrouping = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        assertEquals(customGrouping.format(1234.5d), MotionExportFastSupport.formatDouble(customGrouping, 1234.5d));

        final DecimalFormat halfUp = new DecimalFormat("0.###", DecimalFormatSymbols.getInstance(Locale.US));
        halfUp.setGroupingUsed(false);
        halfUp.setRoundingMode(RoundingMode.HALF_UP);
        assertEquals(halfUp.format(0.0025d), MotionExportFastSupport.formatDouble(halfUp, 0.0025d));
    }

    @Test
    void stringBuilderConcatHelpersMatchStringConcatenation() {
        final StringBuilder sb = MotionExportFastSupport.newBuilder("Segments:[");
        MotionExportFastSupport.appendConcat0(sb, "\u00010,");
        MotionExportFastSupport.appendConcat1(sb, "1", "\u0001\u0001,");
        MotionExportFastSupport.appendConcat2(sb, "2", "3", "\u00010,\u0001,\u0001,");
        MotionExportFastSupport.appendConcat3(sb, "4", "5", "6", "\u0001\u0001,\u0001,\u0001,");
        MotionExportFastSupport.appendConcat4(sb, "a", "b", "c", "d", "\u0001\u0001,\u0001,0,\u0001,\u0001,");
        MotionExportFastSupport.appendConcat5(sb, "1", "2", "3", "4", "5", "\u0001\u0001\u0001\u0001\u0001\u0001");
        MotionExportFastSupport.appendConcat6(
                sb, "1", "2", "3", "4", "5", "6", "\u00011,\u0001,\u0001,\u0001,\u0001,\u0001,\u0001");
        MotionExportFastSupport.appendConcat7(
                sb, "1", "2", "3", "4", "5", "6", "7", "\u00010,\u0001,1,\u0001,\u0001,\u0001,\u0001,\u0001,\u0001,");
        MotionExportFastSupport.appendConcat8(
                sb,
                "1",
                "2",
                "3",
                "4",
                "5",
                "6",
                "7",
                "8",
                "\u0001\u0001,\u0001,1,\u0001,\u0001,\u0001,\u0001,\u0001,\u0001,");
        MotionExportFastSupport.appendBuilder(sb, "tail,");
        MotionExportFastSupport.trimTrailingComma(sb);
        assertEquals(
                "Segments:[0,1,0,2,3,4,5,6,a,b,0,c,d,123451,1,2,3,4,5,60,1,1,2,3,4,5,6,7,1,2,1,3,4,5,6,7,8,tail",
                sb.toString());
    }

    @Test
    void prettyPrintJsonicMatchesRealCubism5305JsonicCharacterForCharacter() throws Exception {
        final Path jsonicJar = discover5305LibDir().resolve(JSONIC_JAR_NAME);
        Assumptions.assumeTrue(Files.isRegularFile(jsonicJar), "Missing real Cubism 5.3.05 jsonic JAR: " + jsonicJar);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {jsonicJar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            final Class<?> jsonClass = Class.forName(JSONIC_CLASS_NAME, true, loader);
            final Method decode = jsonClass.getMethod("decode", String.class);
            final Method encode = jsonClass.getMethod("encode", Object.class, boolean.class);

            final List<String> fastPathPayloads = List.of(
                    "\n{\n"
                            + "\"Version\": 3,\n"
                            + "\"Meta\": {\n"
                            + "\"Duration\": 1.5,\n"
                            + "\"Fps\": 30.0,\n"
                            + "\"FadeInTime\": 0.5,\n"
                            + "\"FadeOutTime\": 0.25,\n"
                            + "\"Loop\": true,\n"
                            + "\"AreBeziersRestricted\": true\n"
                            + "\"CurveCount\": 3,\n"
                            + "\"TotalSegmentCount\": 4,\n"
                            + "\"TotalPointCount\": 10,\n"
                            + "\"UserDataCount\": 2,\n"
                            + "\"TotalUserDataSize\": 15\n"
                            + "},\n"
                            + "\"UserData\": [\n"
                            + "{Time: 0, Value: \"start\\n\\\"quoted\\\"\"},\n"
                            + "{Time: 0.5, Value: \"日本語イベント\"}\n"
                            + "],\n"
                            + "\"Curves\": [\n"
                            + "{Target: \"Model\", Id: \"Opacity\", Segments: [0, 1, 0, 1.5, 1]}\n"
                            + "{Target: \"Parameter\", Id: \"ParamAngleX\", FadeInTime: 0.1, Segments: [0, -0, 0, 0.5, -0.000, 1, 0.6, 1.250, 0.8, -2.5, 1.5, 0]},\n"
                            + "{Target: \"PartOpacity\", Id: \"Part01\", Segments: []}\n"
                            + "]\n"
                            + "}\n",
                    "{\"EmptyObj\": {}, \"EmptyArr\": [], \"Flags\": [true, false, null], \"Nums\": [0, -0, -0.0, 42, -3.140]}");

            for (final String raw : fastPathPayloads) {
                assertNotNull(MotionExportFastSupport.tryPrettyPrintJsonic(raw), "Expected fast path hit");
                final String expected = (String) encode.invoke(null, decode.invoke(null, raw), true);
                final String actual = MotionExportFastSupport.prettyPrintJsonic(raw, jsonClass);
                assertEquals(expected, actual);
            }

            final List<String> fallbackPayloads =
                    List.of("{a: [1, 2, ], b: 1e-10, c: 1e20}", "{dup: 1, dup: 2, esc: \"a\\/b\\u001f\\u007f\"}");

            for (final String raw : fallbackPayloads) {
                assertNull(MotionExportFastSupport.tryPrettyPrintJsonic(raw), "Expected fallback on edge syntax");
                final String expected = (String) encode.invoke(null, decode.invoke(null, raw), true);
                final String actual = MotionExportFastSupport.prettyPrintJsonic(raw, jsonClass);
                assertEquals(expected, actual);
            }
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void patchesAll21HostReleasesWithStrictVerifyAllAndIdempotency(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final Path jarPath = release.getValue();
            final Path patchDir = tempDir.resolve(version);
            final Set<String> patchedNames = new TreeSet<>();
            final String expectedMotionClass =
                    version.startsWith(VERSION_53_PREFIX) ? MOTION_CLASS_53 : MOTION_CLASS_50_52;

            try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
                final Enumeration<JarEntry> entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    final String name = entry.getName();
                    if (!name.endsWith(CLASS_SUFFIX)) {
                        continue;
                    }
                    final String internalName = name.substring(0, name.length() - CLASS_SUFFIX.length());
                    if (!MotionExportPatcher.isSupportedTarget(internalName)) {
                        continue;
                    }
                    final byte[] raw;
                    try (InputStream in = jarFile.getInputStream(entry)) {
                        raw = in.readAllBytes();
                    }
                    final byte[] patched = MotionExportPatcher.patch(internalName, raw);
                    if (patched == null) {
                        continue;
                    }
                    assertFalse(Arrays.equals(raw, patched), version + " returned identical bytes for " + internalName);
                    assertNull(
                            MotionExportPatcher.patch(internalName, patched),
                            version + " patch was not idempotent for " + internalName);

                    if (expectedMotionClass.equals(internalName)) {
                        final Set<String> helperMethods = collectHelperCalls(patched);
                        assertTrue(helperMethods.contains("formatDouble"), version + " missing formatDouble");
                        assertTrue(helperMethods.contains("formatObject"), version + " missing formatObject");
                        assertTrue(helperMethods.contains("prettyPrintJsonic"), version + " missing prettyPrintJsonic");
                        assertTrue(helperMethods.contains("newBuilder"), version + " missing newBuilder");
                        assertTrue(helperMethods.contains("appendBuilder"), version + " missing appendBuilder");
                        assertTrue(helperMethods.contains("trimTrailingComma"), version + " missing trimTrailingComma");
                        assertTrue(
                                helperMethods.stream().anyMatch(m -> m.startsWith("appendConcat")),
                                version + " missing appendConcat");
                    }

                    final Path outFile = patchDir.resolve(internalName + CLASS_SUFFIX);
                    Files.createDirectories(outFile.getParent());
                    Files.write(outFile, patched);
                    patchedNames.add(internalName);
                    manifestLines.add(
                            String.join("\t", version, jarPath.toString(), patchDir.toString(), internalName));
                }
            }

            assertEquals(
                    Set.of(expectedMotionClass, PHYSICS_CLASS),
                    patchedNames,
                    version + " patched unexpected class set");
        }

        final Path manifest = tempDir.resolve("motion-export-manifest.tsv");
        Files.write(manifest, manifestLines);
        runStrictVerifySubprocess(manifest, manifestLines.size());
    }

    @Test
    void fastSupportPublicApiExcludesAsmTypes() {
        for (final Method method : MotionExportFastSupport.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) && !Modifier.isProtected(method.getModifiers())) {
                continue;
            }
            assertFalse(
                    method.getReturnType().getName().startsWith("org.objectweb.asm."),
                    "Public/protected return type leaks ASM: " + method);
            for (final Class<?> param : method.getParameterTypes()) {
                assertFalse(
                        param.getName().startsWith("org.objectweb.asm."),
                        "Public/protected parameter type leaks ASM: " + method);
            }
        }
    }

    private static Set<String> collectHelperCalls(final byte[] classBytes) {
        final Set<String> called = new HashSet<>();
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (HELPER_INTERNAL.equals(owner)) {
                                            called.add(mName);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return called;
    }

    private static Path discover5305LibDir() {
        final String configuredRef = System.getProperty(REF_PROPERTY, System.getenv(REF_ENV));
        final Path refBase = (configuredRef != null && !configuredRef.isBlank())
                ? Path.of(configuredRef)
                : Path.of(System.getProperty("user.home"), ".local", "share", "cubism-reference", VERSION_5305);
        return refBase.resolve(REFERENCE_5305_LIB_SUBPATH);
    }

    private static Map<String, Path> discoverAll21ReleaseJars() throws IOException {
        final Map<String, Path> jars = new LinkedHashMap<>();
        final Path artifactsDir = dev.turboism.mapping.verification.ReviewedCubismArtifactRoots.resolveOrDefault(
                Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME));
        if (Files.isDirectory(artifactsDir)) {
            final List<Path> versionDirs;
            try (var stream = Files.list(artifactsDir)) {
                versionDirs = stream.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .toList();
            }
            for (final Path dir : versionDirs) {
                final Path jar = dir.resolve(JAR_NAME);
                if (Files.isRegularFile(jar)) {
                    jars.put(dir.getFileName().toString(), jar);
                }
            }
        }
        final Path jar5305 = discover5305LibDir().resolve(JAR_NAME);
        if (Files.isRegularFile(jar5305)) {
            jars.put(VERSION_5305, jar5305);
        }
        return jars;
    }

    private static void runStrictVerifySubprocess(final Path manifest, final int expectedCount) throws Exception {
        final Path javaBin = Path.of(System.getProperty("java.home"), "bin", "java");
        final ProcessBuilder pb = new ProcessBuilder(
                javaBin.toString(),
                "-Xverify:all",
                "-cp",
                System.getProperty("java.class.path"),
                ChildVerifier.class.getName(),
                manifest.toString(),
                Integer.toString(expectedCount));
        pb.redirectErrorStream(true);
        final Process process = pb.start();
        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    /** Loads and links every patched class under {@code -Xverify:all} inside an isolated loader. */
    public static final class ChildVerifier {
        private ChildVerifier() {}

        /**
         * Verifies all manifest entries using strict JVM bytecode verification.
         *
         * @param args manifest path and expected verified class count
         * @throws Exception if any patched class fails verification or count mismatches
         */
        public static void main(final String[] args) throws Exception {
            final List<String> lines = Files.readAllLines(Path.of(args[0]));
            final int expectedCount = Integer.parseInt(args[1]);
            String currentVersion = null;
            PatchedJarLoader currentLoader = null;
            int verifiedCount = 0;
            try {
                for (final String line : lines) {
                    if (line.isBlank()) {
                        continue;
                    }
                    final String[] parts = line.split("\t");
                    final String version = parts[0];
                    final Path jarPath = Path.of(parts[1]);
                    final Path patchRoot = Path.of(parts[2]);
                    final String internalName = parts[3];
                    if (!version.equals(currentVersion)) {
                        if (currentLoader != null) {
                            currentLoader.close();
                        }
                        currentVersion = version;
                        currentLoader = new PatchedJarLoader(jarPath, patchRoot, ChildVerifier.class.getClassLoader());
                    }
                    final Class<?> defined = Class.forName(internalName.replace('/', '.'), false, currentLoader);
                    defined.getDeclaredMethods();
                    verifiedCount++;
                }
            } finally {
                if (currentLoader != null) {
                    currentLoader.close();
                }
            }
            if (verifiedCount != expectedCount) {
                throw new IllegalStateException(
                        "Expected " + expectedCount + " verified classes, got " + verifiedCount);
            }
        }
    }

    private static final class PatchedJarLoader extends URLClassLoader {
        private final JarFile hostJar;
        private final Path patchRoot;
        private final ClassLoader hostParent;

        PatchedJarLoader(final Path jarPath, final Path patchRoot, final ClassLoader hostParent) throws IOException {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.patchRoot = patchRoot;
            this.hostParent = hostParent;
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                    }
                }
            }
            return urls.toArray(URL[]::new);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final Path patchedFile = patchRoot.resolve(internal + CLASS_SUFFIX);
            if (Files.isRegularFile(patchedFile)) {
                try {
                    final byte[] bytes = Files.readAllBytes(patchedFile);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (final IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            final JarEntry hostEntry = hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (hostEntry != null) {
                try (InputStream in = hostJar.getInputStream(hostEntry)) {
                    final byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (final IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (final ClassNotFoundException ignored) {
                try {
                    return hostParent.loadClass(name);
                } catch (final ClassNotFoundException absent) {
                    for (final String prefix : STUB_PREFIXES) {
                        if (name.startsWith(prefix)) {
                            final ClassWriter cw = new ClassWriter(0);
                            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
                            cw.visitEnd();
                            final byte[] stub = cw.toByteArray();
                            return defineClass(name, stub, 0, stub.length);
                        }
                    }
                    throw absent;
                }
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.") || name.startsWith("kotlin.")) {
                return hostParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                hostJar.close();
            }
        }
    }

    @Test
    void jsonicFallbackCacheAllowsDynamicClassUnloadAndPropagatesLinkageError(@TempDir final Path tempDir)
            throws Exception {
        // LinkageError on an incompatible class must propagate and not be cached.
        assertThrows(LinkageError.class, () -> MotionExportFastSupport.prettyPrintJsonic("{}", Object.class));
        assertThrows(LinkageError.class, () -> MotionExportFastSupport.prettyPrintJsonic("{}", Object.class));

        final String className = "dev.turboism.test.TransientJsonicFallback";
        final String internalName = className.replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);

        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "prototype", "Ljava/lang/Object;", null, null)
                .visitEnd();

        final MethodVisitor decode = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "decode",
                "(Ljava/lang/String;)Ljava/lang/Object;",
                null,
                null);
        decode.visitCode();
        decode.visitVarInsn(Opcodes.ALOAD, 0);
        decode.visitInsn(Opcodes.ARETURN);
        decode.visitMaxs(1, 1);
        decode.visitEnd();

        final MethodVisitor encode = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "encode",
                "(Ljava/lang/Object;Z)Ljava/lang/String;",
                null,
                null);
        encode.visitCode();
        encode.visitVarInsn(Opcodes.ALOAD, 0);
        encode.visitMethodInsn(
                Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        encode.visitInsn(Opcodes.ARETURN);
        encode.visitMaxs(1, 2);
        encode.visitEnd();

        cw.visitEnd();
        final Path classFile = tempDir.resolve(internalName + CLASS_SUFFIX);
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, cw.toByteArray());

        WeakReference<ClassLoader> loaderRef;
        WeakReference<Class<?>> classRef;
        {
            URLClassLoader transientLoader =
                    new URLClassLoader(new URL[] {tempDir.toUri().toURL()}, null);
            Class<?> transientJsonClass = transientLoader.loadClass(className);
            loaderRef = new WeakReference<>(transientLoader);
            classRef = new WeakReference<>(transientJsonClass);

            assertEquals(
                    "{\"ok\":true}", MotionExportFastSupport.prettyPrintJsonic("{\"ok\":true}", transientJsonClass));

            transientJsonClass = null;
            transientLoader.close();
            transientLoader = null;
        }

        boolean collected = false;
        for (int attempt = 0; attempt < 40; attempt++) {
            System.gc();
            if (classRef.get() == null && loaderRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(25);
        }
        assertTrue(collected, "JSONIC_FALLBACKS must not strongly retain transient classes or classloaders");
    }
}
