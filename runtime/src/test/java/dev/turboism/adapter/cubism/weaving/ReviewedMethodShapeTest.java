package dev.turboism.adapter.cubism.weaving;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Verifies single-pass class-level ASM parsing, bounded concurrent caching, fail-closed edge
 * cases, and byte-level equivalence against legacy single-method parsing for
 * {@link ReviewedMethodShape}.
 */
class ReviewedMethodShapeTest {

    private static final String OWNER = "dev/turboism/synthetic/MultiMethodSample";

    @Test
    void inspectClassParsesAndFingerprintsOnceAcrossMultipleMethods() {
        ReviewedMethodShape.clearCacheForTests();
        final byte[] bytes = multiMethodClassBytes(OWNER, 6);

        final long parsesBefore = ReviewedMethodShape.parseCountForTests();
        final long fingerprintsBefore = ReviewedMethodShape.fingerprintCountForTests();

        final ReviewedMethodShape.ClassShapes view = ReviewedMethodShape.inspectClass(bytes, OWNER);
        assertEquals(OWNER, view.owner());
        for (int i = 0; i < 6; i++) {
            assertNotNull(view.read("m" + i, "(I)I"), "method m" + i + " should be present");
        }
        assertNull(view.read("missing", "()V"));

        assertEquals(
                1L,
                ReviewedMethodShape.parseCountForTests() - parsesBefore,
                "inspectClass should parse the classfile exactly once");
        assertEquals(
                1L,
                ReviewedMethodShape.fingerprintCountForTests() - fingerprintsBefore,
                "inspectClass should fingerprint the byte array exactly once");

        // Subsequent static read calls for other methods on the same bytes hit the class cache without re-parsing.
        for (int i = 0; i < 6; i++) {
            assertEquals(view.read("m" + i, "(I)I"), ReviewedMethodShape.read(bytes, OWNER, "m" + i, "(I)I"));
        }
        assertEquals(
                1L,
                ReviewedMethodShape.parseCountForTests() - parsesBefore,
                "static read calls on cached class bytes must not trigger additional ASM parses");
    }

    @Test
    void failClosedForAbsentOwnerMismatchAbstractNativeAndDuplicateMethods() {
        ReviewedMethodShape.clearCacheForTests();
        final byte[] bytes = edgeCaseClassBytes(OWNER);

        final ReviewedMethodShape.ClassShapes view = ReviewedMethodShape.inspectClass(bytes, OWNER);
        assertNotNull(view.read("concrete", "(I)I"));
        assertNull(view.read("absent", "()V"));
        assertNull(view.read("abstractMethod", "()V"));
        assertNull(view.read("nativeMethod", "()I"));
        assertNull(view.read("dupConcreteConcrete", "()I"));
        assertNull(view.read("dupConcreteAbstract", "()I"));
        assertNull(view.read("dupAbstractConcrete", "()I"));

        // Mismatched owner fails closed to null for all methods.
        final ReviewedMethodShape.ClassShapes wrongOwner =
                ReviewedMethodShape.inspectClass(bytes, "dev/turboism/synthetic/WrongOwner");
        assertNull(wrongOwner.read("concrete", "(I)I"));

        // Exact equivalence with reference single-method parser on every edge case.
        for (final String[] target : new String[][] {
            {"concrete", "(I)I"},
            {"absent", "()V"},
            {"abstractMethod", "()V"},
            {"nativeMethod", "()I"},
            {"dupConcreteConcrete", "()I"},
            {"dupConcreteAbstract", "()I"},
            {"dupAbstractConcrete", "()I"},
        }) {
            assertEquals(
                    legacySingleMethodParse(bytes, OWNER, target[0], target[1]),
                    view.read(target[0], target[1]),
                    "mismatch for " + target[0] + target[1]);
        }
    }

    @Test
    void matchesLegacySingleMethodParserOnComplexControlFlowAndConstants() {
        ReviewedMethodShape.clearCacheForTests();
        final byte[] bytes = complexControlFlowClassBytes("dev/turboism/synthetic/ComplexFlow");

        final ReviewedMethodShape.ClassShapes view =
                ReviewedMethodShape.inspectClass(bytes, "dev/turboism/synthetic/ComplexFlow");
        for (final String[] target : new String[][] {
            {"branchesAndTryCatch", "(I)I"},
            {"switches", "(I)I"},
            {"constantsAndArrays", "()Ljava/lang/Object;"},
        }) {
            final List<String> expected =
                    legacySingleMethodParse(bytes, "dev/turboism/synthetic/ComplexFlow", target[0], target[1]);
            assertNotNull(expected);
            assertEquals(expected, view.read(target[0], target[1]), "shape mismatch on " + target[0]);
        }
    }

    @Test
    void concurrentReadsStayRaceFreeAndRespectCacheBound() throws Exception {
        ReviewedMethodShape.clearCacheForTests();
        final int maxClasses = ReviewedMethodShape.maxCachedClassesForTests();
        final int totalClasses = maxClasses + 96;
        final List<String> owners = new ArrayList<>(totalClasses);
        final List<byte[]> classBytes = new ArrayList<>(totalClasses);
        final List<List<String>> expectedM0 = new ArrayList<>(totalClasses);
        for (int i = 0; i < totalClasses; i++) {
            final String owner = "dev/turboism/synthetic/ConcurrentClass" + i;
            final byte[] bytes = multiMethodClassBytes(owner, 3);
            owners.add(owner);
            classBytes.add(bytes);
            expectedM0.add(legacySingleMethodParse(bytes, owner, "m0", "(I)I"));
        }

        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final int threadIdx = t;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int round = 0; round < 2; round++) {
                        for (int i = 0; i < totalClasses; i++) {
                            final int idx = (i + threadIdx * 17) % totalClasses;
                            final String owner = owners.get(idx);
                            final byte[] bytes = classBytes.get(idx);
                            final List<String> shape = ReviewedMethodShape.read(bytes, owner, "m0", "(I)I");
                            assertEquals(expectedM0.get(idx), shape, "concurrent shape mismatch at " + owner);
                            final ReviewedMethodShape.ClassShapes view = ReviewedMethodShape.inspectClass(bytes, owner);
                            assertNotNull(view.read("m1", "(I)I"));
                            assertNotNull(view.read("m2", "(I)I"));
                        }
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "worker threads failed to start");
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }

        final int cached = ReviewedMethodShape.cachedClassCountForTests();
        assertTrue(cached <= maxClasses, "cached class count " + cached + " exceeded bound " + maxClasses);
    }

    @Test
    void dispatchChainReusesOriginalShapesForUnmodifiedMethodsAndReparsesModifiedMethodOnDemand() {
        ReviewedMethodShape.clearCacheForTests();
        final byte[] original = multiMethodClassBytes(OWNER, 6);
        final byte[] step1 = rewriteMethodBodyAddConstant(original, OWNER, "m1", "(I)I", 42);
        final byte[] step2 = rewriteMethodBodyAddConstant(step1, OWNER, "m3", "(I)I", 77);

        final long parsesBefore = ReviewedMethodShape.parseCountForTests();
        final long fingerprintsBefore = ReviewedMethodShape.fingerprintCountForTests();
        final long singleParsesBefore = ReviewedMethodShape.singleMethodParseCountForTests();

        try (ReviewedMethodShape.DispatchChainScope scope = ReviewedMethodShape.beginDispatchChain(OWNER, original)) {
            final ReviewedMethodShape.ClassShapes initialView = ReviewedMethodShape.inspectClass(original, OWNER);
            final List<String> originalM1 = initialView.read("m1", "(I)I");
            assertNotNull(originalM1);
            assertEquals(1L, ReviewedMethodShape.parseCountForTests() - parsesBefore);
            assertEquals(1L, ReviewedMethodShape.fingerprintCountForTests() - fingerprintsBefore);
            assertEquals(1, ReviewedMethodShape.cachedClassCountForTests());

            scope.advance(step1);
            final ReviewedMethodShape.ClassShapes afterStep1 = ReviewedMethodShape.inspectClass(step1, OWNER);
            assertEquals(
                    1L,
                    ReviewedMethodShape.parseCountForTests() - parsesBefore,
                    "chained retransform must not trigger a full-class ASM re-parse");
            assertEquals(
                    1L,
                    ReviewedMethodShape.fingerprintCountForTests() - fingerprintsBefore,
                    "chained retransform must not fingerprint intermediate byte arrays");
            assertEquals(
                    1,
                    ReviewedMethodShape.cachedClassCountForTests(),
                    "intermediate chained byte arrays must not pollute CLASS_SHAPES");

            // Unmodified methods hit original shapes with zero single-method re-parses.
            for (final String untouched : List.of("m0", "m2", "m3", "m4", "m5")) {
                assertEquals(
                        legacySingleMethodParse(step1, OWNER, untouched, "(I)I"),
                        afterStep1.read(untouched, "(I)I"),
                        "unmodified method " + untouched + " must match legacy shape");
            }
            assertEquals(0L, ReviewedMethodShape.singleMethodParseCountForTests() - singleParsesBefore);

            // Modified method m1 triggers targeted single-method re-parse on demand and caches in overlay.
            final List<String> updatedM1 = afterStep1.read("m1", "(I)I");
            assertEquals(legacySingleMethodParse(step1, OWNER, "m1", "(I)I"), updatedM1);
            assertTrue(!originalM1.equals(updatedM1), "modified method must reflect new bytecode shape");
            assertEquals(1L, ReviewedMethodShape.singleMethodParseCountForTests() - singleParsesBefore);
            assertEquals(updatedM1, afterStep1.read("m1", "(I)I"));
            assertEquals(
                    1L,
                    ReviewedMethodShape.singleMethodParseCountForTests() - singleParsesBefore,
                    "repeated read of modified method in same step must hit overlay cache");

            // Second chained transform modifies m3 while preserving original m0/m2/m4/m5.
            scope.advance(step2);
            final ReviewedMethodShape.ClassShapes afterStep2 = ReviewedMethodShape.inspectClass(step2, OWNER);
            assertEquals(1L, ReviewedMethodShape.parseCountForTests() - parsesBefore);
            assertEquals(1, ReviewedMethodShape.cachedClassCountForTests());
            for (final String untouched : List.of("m0", "m2", "m4", "m5")) {
                assertEquals(
                        legacySingleMethodParse(step2, OWNER, untouched, "(I)I"), afterStep2.read(untouched, "(I)I"));
            }
            assertEquals(legacySingleMethodParse(step2, OWNER, "m1", "(I)I"), afterStep2.read("m1", "(I)I"));
            assertEquals(legacySingleMethodParse(step2, OWNER, "m3", "(I)I"), afterStep2.read("m3", "(I)I"));
            assertEquals(1L, ReviewedMethodShape.parseCountForTests() - parsesBefore);
        }
    }

    @Test
    void dispatchChainFailsClosedToFullParseWhenConstantPoolIsRebuilt() {
        ReviewedMethodShape.clearCacheForTests();
        final byte[] original = multiMethodClassBytes(OWNER, 4);
        // Rebuild from scratch with a fresh ClassWriter (no ClassReader CP copy) so CP indices diverge.
        final ClassWriter freshWriter = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        freshWriter.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
        // Insert an extra field first to shift CP entries.
        freshWriter
                .visitField(Opcodes.ACC_PRIVATE, "extraShift", "Ljava/lang/String;", null, "shift")
                .visitEnd();
        for (int i = 0; i < 4; i++) {
            final MethodVisitor mv = freshWriter.visitMethod(Opcodes.ACC_PUBLIC, "m" + i, "(I)I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ILOAD, 1);
            mv.visitIntInsn(Opcodes.BIPUSH, i + 10);
            mv.visitInsn(Opcodes.IADD);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        freshWriter.visitEnd();
        final byte[] rebuilt = freshWriter.toByteArray();

        final long parsesBefore = ReviewedMethodShape.parseCountForTests();
        try (ReviewedMethodShape.DispatchChainScope scope = ReviewedMethodShape.beginDispatchChain(OWNER, original)) {
            assertNotNull(ReviewedMethodShape.inspectClass(original, OWNER).read("m0", "(I)I"));
            assertEquals(1L, ReviewedMethodShape.parseCountForTests() - parsesBefore);

            scope.advance(rebuilt);
            final ReviewedMethodShape.ClassShapes fallback = ReviewedMethodShape.inspectClass(rebuilt, OWNER);
            assertEquals(
                    2L,
                    ReviewedMethodShape.parseCountForTests() - parsesBefore,
                    "rebuilt constant pool must fail closed to full-class ASM parse");
            for (int i = 0; i < 4; i++) {
                assertEquals(legacySingleMethodParse(rebuilt, OWNER, "m" + i, "(I)I"), fallback.read("m" + i, "(I)I"));
            }
        }
    }

    @Test
    void dispatchChainNestedScopesRestorePreviousScopeCleanly() {
        ReviewedMethodShape.clearCacheForTests();
        final String outerOwner = OWNER;
        final String innerOwner = "dev/turboism/synthetic/InnerNestedSample";
        final byte[] outerOriginal = multiMethodClassBytes(outerOwner, 3);
        final byte[] outerStep1 = rewriteMethodBodyAddConstant(outerOriginal, outerOwner, "m0", "(I)I", 99);
        final byte[] innerOriginal = multiMethodClassBytes(innerOwner, 2);

        final long parsesBefore = ReviewedMethodShape.parseCountForTests();
        try (ReviewedMethodShape.DispatchChainScope outer =
                ReviewedMethodShape.beginDispatchChain(outerOwner, outerOriginal)) {
            assertNotNull(
                    ReviewedMethodShape.inspectClass(outerOriginal, outerOwner).read("m0", "(I)I"));
            outer.advance(outerStep1);

            try (ReviewedMethodShape.DispatchChainScope inner =
                    ReviewedMethodShape.beginDispatchChain(innerOwner, innerOriginal)) {
                assertNotNull(ReviewedMethodShape.inspectClass(innerOriginal, innerOwner)
                        .read("m0", "(I)I"));
            }

            // Outer scope must be restored after inner scope closes.
            final long parsesBeforeOuterReuse = ReviewedMethodShape.parseCountForTests();
            final ReviewedMethodShape.ClassShapes restoredOuter =
                    ReviewedMethodShape.inspectClass(outerStep1, outerOwner);
            assertEquals(
                    parsesBeforeOuterReuse,
                    ReviewedMethodShape.parseCountForTests(),
                    "restored outer scope must continue reusing original shapes without full re-parse");
            assertEquals(
                    legacySingleMethodParse(outerStep1, outerOwner, "m1", "(I)I"), restoredOuter.read("m1", "(I)I"));
            assertEquals(
                    legacySingleMethodParse(outerStep1, outerOwner, "m0", "(I)I"), restoredOuter.read("m0", "(I)I"));
        }
        assertEquals(2L, ReviewedMethodShape.parseCountForTests() - parsesBefore);
    }

    private static byte[] rewriteMethodBodyAddConstant(
            final byte[] bytes,
            final String owner,
            final String methodName,
            final String descriptor,
            final int constantToAdd) {
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        final ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate = super.visitMethod(access, name, desc, signature, exceptions);
                        if (!methodName.equals(name) || !descriptor.equals(desc)) {
                            return delegate;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitCode() {
                                delegate.visitCode();
                                delegate.visitVarInsn(Opcodes.ILOAD, 1);
                                delegate.visitIntInsn(Opcodes.BIPUSH, constantToAdd);
                                delegate.visitInsn(Opcodes.IADD);
                                delegate.visitInsn(Opcodes.IRETURN);
                                delegate.visitMaxs(0, 0);
                                delegate.visitEnd();
                            }
                        };
                    }
                },
                0);
        return writer.toByteArray();
    }

    @Test
    void matchesLegacySingleMethodParserAcrossReviewedCubismJarsWhenAvailable() throws Exception {
        final Path root = resolveCubismArtifactRoot();
        if (root == null) {
            return;
        }
        final List<Path> jars = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(root)) {
            for (final Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
                final Path cubismJar = dir.resolve("Live2D_Cubism.jar");
                if (Files.isRegularFile(cubismJar)) {
                    jars.add(cubismJar);
                }
            }
        }
        if (jars.isEmpty()) {
            return;
        }
        assertEquals(
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()
                        .size(),
                jars.size(),
                "expected all reviewed Cubism JARs under " + root);

        int classesChecked = 0;
        int methodsChecked = 0;
        for (final Path jarPath : jars) {
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                int perJarClasses = 0;
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements() && perJarClasses < 12) {
                    final JarEntry entry = entries.nextElement();
                    final String name = entry.getName();
                    if (!name.endsWith(".class") || !name.startsWith("com/live2d/cubism/")) {
                        continue;
                    }
                    final byte[] bytes;
                    try (InputStream in = jar.getInputStream(entry)) {
                        bytes = in.readAllBytes();
                    }
                    final String owner = name.substring(0, name.length() - ".class".length());
                    final List<Map.Entry<String, String>> declaredMethods = listDeclaredMethods(bytes);
                    final ReviewedMethodShape.ClassShapes view = ReviewedMethodShape.inspectClass(bytes, owner);
                    for (final Map.Entry<String, String> method : declaredMethods) {
                        final List<String> legacy =
                                legacySingleMethodParse(bytes, owner, method.getKey(), method.getValue());
                        final List<String> actual = view.read(method.getKey(), method.getValue());
                        assertEquals(
                                legacy,
                                actual,
                                "shape mismatch in " + jarPath.getParent().getFileName() + " " + owner + "#"
                                        + method.getKey() + method.getValue());
                        methodsChecked++;
                    }
                    perJarClasses++;
                    classesChecked++;
                }
            }
        }
        assertTrue(classesChecked >= 21, "expected to inspect classes across all 21 JARs");
        assertTrue(methodsChecked > 100, "expected to compare >100 real host methods");
    }

    private static Path resolveCubismArtifactRoot() {
        for (final String env : List.of("TURBOISM_CUBISM_REF_ROOT", "TURBOISM_CUBISM_REF")) {
            final String value = System.getenv(env);
            if (value != null && !value.isBlank()) {
                final Path path = Path.of(value);
                if (Files.isDirectory(path)) {
                    return path;
                }
            }
        }
        return null;
    }

    private static List<Map.Entry<String, String>> listDeclaredMethods(final byte[] bytes) {
        final List<Map.Entry<String, String>> methods = new ArrayList<>();
        HostClassWriters.newClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                methods.add(Map.entry(name, desc));
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static byte[] multiMethodClassBytes(final String owner, final int methodCount) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        for (int i = 0; i < methodCount; i++) {
            final MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "m" + i, "(I)I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ILOAD, 1);
            mv.visitIntInsn(Opcodes.BIPUSH, i + 1);
            mv.visitInsn(Opcodes.IADD);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] edgeCaseClassBytes(final String owner) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, owner, null, "java/lang/Object", null);

        final MethodVisitor concrete = writer.visitMethod(Opcodes.ACC_PUBLIC, "concrete", "(I)I", null, null);
        concrete.visitCode();
        concrete.visitVarInsn(Opcodes.ILOAD, 1);
        concrete.visitInsn(Opcodes.IRETURN);
        concrete.visitMaxs(0, 0);
        concrete.visitEnd();

        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "abstractMethod", "()V", null, null)
                .visitEnd();
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "nativeMethod", "()I", null, null)
                .visitEnd();

        // Duplicate: concrete + concrete
        for (int i = 0; i < 2; i++) {
            final MethodVisitor dup = writer.visitMethod(Opcodes.ACC_PUBLIC, "dupConcreteConcrete", "()I", null, null);
            dup.visitCode();
            dup.visitInsn(Opcodes.ICONST_0 + i);
            dup.visitInsn(Opcodes.IRETURN);
            dup.visitMaxs(0, 0);
            dup.visitEnd();
        }

        // Duplicate: concrete + abstract
        final MethodVisitor dupCA = writer.visitMethod(Opcodes.ACC_PUBLIC, "dupConcreteAbstract", "()I", null, null);
        dupCA.visitCode();
        dupCA.visitInsn(Opcodes.ICONST_1);
        dupCA.visitInsn(Opcodes.IRETURN);
        dupCA.visitMaxs(0, 0);
        dupCA.visitEnd();
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "dupConcreteAbstract", "()I", null, null)
                .visitEnd();

        // Duplicate: abstract + concrete
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "dupAbstractConcrete", "()I", null, null)
                .visitEnd();
        final MethodVisitor dupAC = writer.visitMethod(Opcodes.ACC_PUBLIC, "dupAbstractConcrete", "()I", null, null);
        dupAC.visitCode();
        dupAC.visitInsn(Opcodes.ICONST_2);
        dupAC.visitInsn(Opcodes.IRETURN);
        dupAC.visitMaxs(0, 0);
        dupAC.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] complexControlFlowClassBytes(final String owner) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);

        // Method 1: jumps + try-catch + iinc
        final MethodVisitor m1 = writer.visitMethod(Opcodes.ACC_PUBLIC, "branchesAndTryCatch", "(I)I", null, null);
        m1.visitCode();
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label catchHandler = new Label();
        final Label done = new Label();
        m1.visitTryCatchBlock(tryStart, tryEnd, catchHandler, "java/lang/RuntimeException");
        m1.visitLabel(tryStart);
        m1.visitVarInsn(Opcodes.ILOAD, 1);
        m1.visitJumpInsn(Opcodes.IFLE, done);
        m1.visitIincInsn(1, 5);
        m1.visitLabel(tryEnd);
        m1.visitJumpInsn(Opcodes.GOTO, done);
        m1.visitLabel(catchHandler);
        m1.visitInsn(Opcodes.POP);
        m1.visitInsn(Opcodes.ICONST_M1);
        m1.visitInsn(Opcodes.IRETURN);
        m1.visitLabel(done);
        m1.visitVarInsn(Opcodes.ILOAD, 1);
        m1.visitInsn(Opcodes.IRETURN);
        m1.visitMaxs(0, 0);
        m1.visitEnd();

        // Method 2: tableswitch + lookupswitch
        final MethodVisitor m2 = writer.visitMethod(Opcodes.ACC_PUBLIC, "switches", "(I)I", null, null);
        m2.visitCode();
        final Label t0 = new Label();
        final Label t1 = new Label();
        final Label tDef = new Label();
        final Label l10 = new Label();
        final Label lDef = new Label();
        m2.visitVarInsn(Opcodes.ILOAD, 1);
        m2.visitTableSwitchInsn(0, 1, tDef, t0, t1);
        m2.visitLabel(t0);
        m2.visitInsn(Opcodes.ICONST_1);
        m2.visitInsn(Opcodes.IRETURN);
        m2.visitLabel(t1);
        m2.visitInsn(Opcodes.ICONST_2);
        m2.visitInsn(Opcodes.IRETURN);
        m2.visitLabel(tDef);
        m2.visitVarInsn(Opcodes.ILOAD, 1);
        m2.visitLookupSwitchInsn(lDef, new int[] {10}, new Label[] {l10});
        m2.visitLabel(l10);
        m2.visitInsn(Opcodes.ICONST_3);
        m2.visitInsn(Opcodes.IRETURN);
        m2.visitLabel(lDef);
        m2.visitInsn(Opcodes.ICONST_0);
        m2.visitInsn(Opcodes.IRETURN);
        m2.visitMaxs(0, 0);
        m2.visitEnd();

        // Method 3: LDC constants + multiANewArray
        final MethodVisitor m3 =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "constantsAndArrays", "()Ljava/lang/Object;", null, null);
        m3.visitCode();
        m3.visitLdcInsn("hello");
        m3.visitInsn(Opcodes.POP);
        m3.visitLdcInsn(1.5f);
        m3.visitInsn(Opcodes.POP);
        m3.visitLdcInsn(2.5d);
        m3.visitInsn(Opcodes.POP2);
        m3.visitLdcInsn(Type.getType("Ljava/lang/String;"));
        m3.visitInsn(Opcodes.POP);
        m3.visitInsn(Opcodes.ICONST_2);
        m3.visitInsn(Opcodes.ICONST_3);
        m3.visitMultiANewArrayInsn("[[I", 2);
        m3.visitInsn(Opcodes.ARETURN);
        m3.visitMaxs(0, 0);
        m3.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Standalone reference copy of the original single-method ASM parser for equivalence verification. */
    private static List<String> legacySingleMethodParse(
            final byte[] bytes, final String owner, final String methodName, final String descriptor) {
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        if (!owner.equals(reader.getClassName())) {
            return null;
        }
        final List<List<String>> results = new ArrayList<>();
        final int[] count = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (!methodName.equals(name) || !descriptor.equals(desc)) {
                            return null;
                        }
                        count[0]++;
                        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            final List<String> ops = new ArrayList<>();
                            final IdentityHashMap<Label, Integer> positions = new IdentityHashMap<>();
                            final List<LegacyJump> jumps = new ArrayList<>();
                            final List<LegacySwitch> switches = new ArrayList<>();
                            final List<LegacyHandler> handlers = new ArrayList<>();

                            @Override
                            public void visitLabel(final Label label) {
                                positions.put(label, ops.size());
                            }

                            @Override
                            public void visitInsn(final int op) {
                                ops.add("op:" + op);
                            }

                            @Override
                            public void visitIntInsn(final int op, final int operand) {
                                ops.add("int:" + op + ":" + operand);
                            }

                            @Override
                            public void visitVarInsn(final int op, final int variable) {
                                ops.add("var:" + op + ":" + variable);
                            }

                            @Override
                            public void visitTypeInsn(final int op, final String type) {
                                ops.add("type:" + op + ":" + encode(type));
                            }

                            @Override
                            public void visitFieldInsn(
                                    final int op, final String type, final String field, final String desc) {
                                ops.add("field:" + op + ":" + encode(type) + ":" + encode(field) + ":" + encode(desc));
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int op,
                                    final String type,
                                    final String method,
                                    final String desc,
                                    final boolean itf) {
                                ops.add("call:" + op + ":" + encode(type) + ":" + encode(method) + ":" + encode(desc)
                                        + ":" + itf);
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                ops.add("ldc:" + encode(constant(value)));
                            }

                            @Override
                            public void visitIincInsn(final int variable, final int increment) {
                                ops.add("inc:" + variable + ":" + increment);
                            }

                            @Override
                            public void visitJumpInsn(final int op, final Label label) {
                                jumps.add(new LegacyJump(ops.size(), op, label));
                                ops.add("jump");
                            }

                            @Override
                            public void visitTableSwitchInsn(
                                    final int min, final int max, final Label fallback, final Label... targets) {
                                final int[] keys = new int[targets.length];
                                for (int i = 0; i < keys.length; i++) {
                                    keys[i] = min + i;
                                }
                                switches.add(new LegacySwitch(
                                        ops.size(), "table:" + min + ":" + max, keys, fallback, targets.clone()));
                                ops.add("switch");
                            }

                            @Override
                            public void visitLookupSwitchInsn(
                                    final Label fallback, final int[] keys, final Label[] targets) {
                                switches.add(new LegacySwitch(
                                        ops.size(), "lookup", keys.clone(), fallback, targets.clone()));
                                ops.add("switch");
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    final String name,
                                    final String desc,
                                    final Handle bootstrap,
                                    final Object... args) {
                                ops.add("dynamic:" + encode(name) + ":" + encode(desc) + ":"
                                        + encode(constant(bootstrap)) + ":" + constants(args));
                            }

                            @Override
                            public void visitMultiANewArrayInsn(final String desc, final int dimensions) {
                                ops.add("multiarray:" + encode(desc) + ":" + dimensions);
                            }

                            @Override
                            public void visitTryCatchBlock(
                                    final Label start, final Label end, final Label target, final String type) {
                                handlers.add(new LegacyHandler(start, end, target, type));
                            }

                            private int at(final Label label) {
                                final Integer value = positions.get(label);
                                if (value == null) {
                                    throw new IllegalArgumentException("unresolved native method label");
                                }
                                return value;
                            }

                            @Override
                            public void visitEnd() {
                                for (final LegacyJump jump : jumps) {
                                    ops.set(jump.index(), "jump:" + jump.opcode() + ":" + at(jump.target()));
                                }
                                for (final LegacySwitch branch : switches) {
                                    final String targets = Arrays.stream(branch.targets())
                                            .map(label -> Integer.toString(at(label)))
                                            .collect(Collectors.joining(","));
                                    ops.set(
                                            branch.index(),
                                            "switch:" + branch.kind() + ":" + Arrays.toString(branch.keys()) + ":"
                                                    + at(branch.fallback()) + ":" + targets);
                                }
                                final List<String> result = new ArrayList<>();
                                result.add("access:" + access);
                                result.addAll(ops);
                                for (final LegacyHandler handler : handlers) {
                                    result.add("handler:" + at(handler.start()) + ":" + at(handler.end()) + ":"
                                            + at(handler.target()) + ":" + encode(handler.type()));
                                }
                                results.add(List.copyOf(result));
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return count[0] == 1 && results.size() == 1 ? results.get(0) : null;
    }

    private static String encode(final String text) {
        return text == null ? "~" : Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String constants(final Object[] values) {
        return Arrays.stream(values).map(value -> encode(constant(value))).collect(Collectors.joining(","));
    }

    private static String constant(final Object value) {
        if (value instanceof String text) return "string:" + encode(text);
        if (value instanceof Float number) return "float:" + Integer.toHexString(Float.floatToRawIntBits(number));
        if (value instanceof Double number) return "double:" + Long.toHexString(Double.doubleToRawLongBits(number));
        if (value instanceof Integer || value instanceof Long) {
            return value.getClass().getName() + ":" + value;
        }
        if (value instanceof Type type) return "type:" + encode(type.getDescriptor());
        if (value instanceof Handle handle) {
            return "handle:" + handle.getTag() + ":" + encode(handle.getOwner()) + ":" + encode(handle.getName()) + ":"
                    + encode(handle.getDesc()) + ":" + handle.isInterface();
        }
        if (value instanceof ConstantDynamic dynamic) {
            final Object[] args = new Object[dynamic.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < args.length; i++) {
                args[i] = dynamic.getBootstrapMethodArgument(i);
            }
            return "constantDynamic:" + encode(dynamic.getName()) + ":" + encode(dynamic.getDescriptor()) + ":"
                    + encode(constant(dynamic.getBootstrapMethod())) + ":" + constants(args);
        }
        throw new IllegalArgumentException("unsupported native classfile constant");
    }

    private record LegacyJump(int index, int opcode, Label target) {}

    private record LegacySwitch(int index, String kind, int[] keys, Label fallback, Label[] targets) {}

    private record LegacyHandler(Label start, Label end, Label target, String type) {}
}
