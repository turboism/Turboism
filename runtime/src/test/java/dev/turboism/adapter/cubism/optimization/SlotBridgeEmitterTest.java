package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.core.reflect.HostSlotRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SlotBridgeEmitterTest {

    @Test
    void onlySlotBridgeEmitterEmitsRawGetPropertiesUnderAdapterTree() throws IOException {
        final Path adapterRoot = Path.of("src/main/java/dev/turboism/adapter");
        assertTrue(Files.isDirectory(adapterRoot), "expected adapter source tree at " + adapterRoot.toAbsolutePath());
        final List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(adapterRoot)) {
            files.filter(path -> path.toString().endsWith(".java")).forEach(path -> {
                if (path.getFileName().toString().equals("SlotBridgeEmitter.java")) {
                    return;
                }
                try {
                    final String source = Files.readString(path);
                    if (source.contains("\"getProperties\"")) {
                        offenders.add(adapterRoot.relativize(path).toString());
                    }
                } catch (IOException failure) {
                    throw new RuntimeException(failure);
                }
            });
        }
        assertTrue(
                offenders.isEmpty(),
                () -> "ASM transformers must use SlotBridgeEmitter instead of raw getProperties: " + offenders);
    }

    @Test
    void java11UsesConstantDynamicAtomicReferenceCellAndMatchesJava8DynamicLifecycle() throws Exception {
        final String key = "test.slot-bridge.emitter.slot";
        final AtomicBoolean first = new AtomicBoolean(true);
        final AtomicBoolean second = new AtomicBoolean(false);
        HostSlotRegistry.remove(key);
        try {
            final byte[] v17Bytes = emitSlotReader(Opcodes.V17, "fixture/SlotReaderV17", key);
            assertFalse(
                    containsGetPropertiesInsn(v17Bytes), "Java 17 class must use ConstantDynamic, not getProperties");
            assertTrue(containsCondyForKey(v17Bytes, key), "Java 17 class must contain ConstantDynamic for slot key");
            assertTrue(
                    containsAtomicReferenceGetInsn(v17Bytes),
                    "Java 17 class must read the cached AtomicReference cell via AtomicReference.get()");
            assertFalse(
                    new String(v17Bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("dev/turboism/"),
                    "Woven Java 17 class must not reference any dev.turboism.* type");

            final byte[] v8Bytes = emitSlotReader(Opcodes.V1_8, "fixture/SlotReaderV8", key);
            assertTrue(containsGetPropertiesInsn(v8Bytes), "Java 8 class must fall back to System.getProperties()");
            assertFalse(containsCondyForKey(v8Bytes, key), "Java 8 class must not contain ConstantDynamic");

            final Class<?> v17Type = new ByteLoader().define("fixture.SlotReaderV17", v17Bytes);
            final Class<?> v8Type = new ByteLoader().define("fixture.SlotReaderV8", v8Bytes);

            // Delayed publish: reading before publish must NOT cache null permanently.
            assertNull(v17Type.getMethod("read").invoke(null));
            assertNull(v8Type.getMethod("read").invoke(null));

            try (HostSlotRegistry.Lease lease = HostSlotRegistry.publish(key, first)) {
                assertSame(first, v17Type.getMethod("read").invoke(null));
                assertSame(first, v8Type.getMethod("read").invoke(null));

                HostSlotRegistry.put(key, second);
                assertSame(
                        second,
                        v17Type.getMethod("read").invoke(null),
                        "Java 17 AtomicReference cell must immediately observe HostSlotRegistry updates");
                assertSame(
                        second,
                        v8Type.getMethod("read").invoke(null),
                        "Java 8 fallback must immediately observe HostSlotRegistry updates");

                // Closing superseded lease must not clear replacement value.
                lease.close();
                assertSame(second, v17Type.getMethod("read").invoke(null));
                assertSame(second, v8Type.getMethod("read").invoke(null));
            }

            assertTrue(HostSlotRegistry.remove(key, second));
            assertNull(
                    v17Type.getMethod("read").invoke(null),
                    "Java 17 AtomicReference cell must immediately clear on HostSlotRegistry.remove");
            assertNull(
                    v8Type.getMethod("read").invoke(null),
                    "Java 8 fallback must immediately clear on HostSlotRegistry.remove");
        } finally {
            HostSlotRegistry.remove(key);
        }
    }

    @Test
    void noMainSourceMutatesBackingPropertiesDirectlyOutsideHostSlotRegistry() throws IOException {
        final List<Path> mainRoots = List.of(Path.of("src/main/java"), Path.of("../bootstrap/src/main/java"));
        final Pattern directMutation =
                Pattern.compile("\\b(properties|props|installed|System\\.getProperties\\(\\)|backingProperties\\(\\))"
                        + "\\.(put|putAll|putIfAbsent|remove|setProperty|clear)\\(");
        final List<String> offenders = new ArrayList<>();
        for (final Path mainRoot : mainRoots) {
            assertTrue(Files.isDirectory(mainRoot), "expected main source tree at " + mainRoot.toAbsolutePath());
            try (Stream<Path> files = Files.walk(mainRoot)) {
                files.filter(path -> path.toString().endsWith(".java")).forEach(path -> {
                    final String fileName = path.getFileName().toString();
                    if ("HostSlotRegistry.java".equals(fileName)) {
                        return;
                    }
                    try {
                        final String source = Files.readString(path);
                        if ((source.contains("backingProperties()") || source.contains("System.getProperties()"))
                                && directMutation.matcher(source).find()) {
                            offenders.add(mainRoot + "/" + mainRoot.relativize(path));
                        }
                    } catch (IOException failure) {
                        throw new RuntimeException(failure);
                    }
                });
            }
        }
        assertTrue(
                offenders.isEmpty(),
                () -> "Runtime and bootstrap bridges must mutate slots through HostSlotRegistry to keep"
                        + " AtomicReference cells synchronized: "
                        + offenders);
    }

    @Test
    void emitGetSystemPropertiesWorksOnJava17AndJava8() throws Exception {
        final byte[] v17Bytes = emitPropertiesReader(Opcodes.V17, "fixture/PropsReaderV17");
        final byte[] v8Bytes = emitPropertiesReader(Opcodes.V1_8, "fixture/PropsReaderV8");
        assertFalse(containsGetPropertiesInsn(v17Bytes));
        assertTrue(containsGetPropertiesInsn(v8Bytes));

        final Class<?> v17Type = new ByteLoader().define("fixture.PropsReaderV17", v17Bytes);
        final Class<?> v8Type = new ByteLoader().define("fixture.PropsReaderV8", v8Bytes);

        assertSame(System.getProperties(), v17Type.getMethod("read").invoke(null));
        assertSame(System.getProperties(), v8Type.getMethod("read").invoke(null));
    }

    @Test
    void emitTypedConsultRoutesToMatchingTypeAndFallsBackOtherwise() throws Exception {
        final String key = "test.slot-bridge.emitter.typed";
        System.getProperties().put(key, (BooleanSupplier) () -> true);
        try {
            final byte[] bytes = emitTypedConsultReader(Opcodes.V17, "fixture/TypedReader", key);
            assertFalse(containsGetPropertiesInsn(bytes));
            final Class<?> type = new ByteLoader().define("fixture.TypedReader", bytes);
            assertTrue((Boolean) type.getMethod("consult").invoke(null));
        } finally {
            System.getProperties().remove(key);
        }

        System.getProperties().put(key, "not-a-boolean-supplier");
        try {
            final byte[] bytes = emitTypedConsultReader(Opcodes.V17, "fixture/TypedReaderMismatch", key);
            final Class<?> type = new ByteLoader().define("fixture.TypedReaderMismatch", bytes);
            assertFalse((Boolean) type.getMethod("consult").invoke(null));
        } finally {
            System.getProperties().remove(key);
        }
    }

    @Test
    void slotBridgeEmitterContainsNoAsmInternalReflection() throws IOException {
        final Path emitterPath = Path.of("src/main/java/dev/turboism/adapter/cubism/weaving/SlotBridgeEmitter.java");
        assertTrue(
                Files.isRegularFile(emitterPath), "expected SlotBridgeEmitter.java at " + emitterPath.toAbsolutePath());
        final String source = Files.readString(emitterPath);
        assertFalse(source.contains("privateLookupIn"), "SlotBridgeEmitter must not use MethodHandles.privateLookupIn");
        assertFalse(source.contains("MethodWriter"), "SlotBridgeEmitter must not reference ASM MethodWriter internals");
        assertFalse(source.contains("SymbolTable"), "SlotBridgeEmitter must not reference ASM SymbolTable internals");
    }

    @Test
    void explicitClassVersionControlsCondyOnCustomNonMethodWriterVisitor() {
        final String key = "test.slot-bridge.emitter.custom-visitor";
        final int java25 = 69;
        final int[] condyVersions = {Opcodes.V11, Opcodes.V17, java25, Opcodes.V_PREVIEW | Opcodes.V17};
        for (final int version : condyVersions) {
            final RecordingMethodVisitor slotVisitor = new RecordingMethodVisitor();
            SlotBridgeEmitter.emitGetSlot(slotVisitor, version, key);
            assertTrue(
                    slotVisitor.sawCondyForKey(key),
                    "classVersion " + version + " must emit ConstantDynamic on non-MethodWriter MethodVisitor");
            assertFalse(
                    slotVisitor.sawGetProperties,
                    "classVersion " + version
                            + " must not emit System.getProperties() on non-MethodWriter MethodVisitor");

            final RecordingMethodVisitor propsVisitor = new RecordingMethodVisitor();
            SlotBridgeEmitter.emitGetSystemProperties(propsVisitor, version);
            assertTrue(
                    propsVisitor.sawAnyCondy,
                    "classVersion " + version + " emitGetSystemProperties must emit ConstantDynamic");
            assertFalse(
                    propsVisitor.sawGetProperties,
                    "classVersion " + version + " emitGetSystemProperties must not emit System.getProperties()");
        }

        final int[] fallbackVersions = {Opcodes.V1_8, 0};
        for (final int version : fallbackVersions) {
            final RecordingMethodVisitor slotVisitor = new RecordingMethodVisitor();
            SlotBridgeEmitter.emitGetSlot(slotVisitor, version, key);
            assertFalse(slotVisitor.sawAnyCondy, "classVersion " + version + " must not emit ConstantDynamic");
            assertTrue(
                    slotVisitor.sawGetProperties && slotVisitor.sawPropertiesGet && slotVisitor.sawRawKey(key),
                    "classVersion " + version + " must fall back to System.getProperties().get(key)");

            final RecordingMethodVisitor propsVisitor = new RecordingMethodVisitor();
            SlotBridgeEmitter.emitGetSystemProperties(propsVisitor, version);
            assertFalse(
                    propsVisitor.sawAnyCondy,
                    "classVersion " + version + " emitGetSystemProperties must not emit ConstantDynamic");
            assertTrue(
                    propsVisitor.sawGetProperties,
                    "classVersion " + version + " emitGetSystemProperties must fall back to System.getProperties()");
        }
    }

    @Test
    void matchesSlotLdcMatchesRawStringAndConstantDynamicKey() {
        final String key = "test.slot.marker";
        assertTrue(SlotBridgeEmitter.matchesSlotLdc(key, key));
        assertFalse(SlotBridgeEmitter.matchesSlotLdc("other.key", key));
        assertFalse(SlotBridgeEmitter.matchesSlotLdc(42, key));

        final ConstantDynamic condy = new ConstantDynamic(
                "get",
                "Ljava/lang/Object;",
                new org.objectweb.asm.Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/ConstantBootstraps",
                        "invoke",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;"
                                + "Ljava/lang/invoke/MethodHandle;[Ljava/lang/Object;)Ljava/lang/Object;",
                        false),
                "mh",
                "props",
                key);
        assertTrue(SlotBridgeEmitter.matchesSlotLdc(condy, key));
        assertFalse(SlotBridgeEmitter.matchesSlotLdc(condy, "other.key"));

        final RecordingMethodVisitor visitor = new RecordingMethodVisitor();
        SlotBridgeEmitter.emitGetSlot(visitor, Opcodes.V17, key);
        assertTrue(visitor.sawCondyForKey(key));
        assertTrue(visitor.sawAtomicReferenceGet);
        assertTrue(visitor.ldcValues.stream()
                .filter(ConstantDynamic.class::isInstance)
                .map(ConstantDynamic.class::cast)
                .anyMatch(emitted -> "Ljava/util/concurrent/atomic/AtomicReference;".equals(emitted.getDescriptor())
                        && SlotBridgeEmitter.matchesSlotLdc(emitted, key)));
    }

    private static byte[] emitSlotReader(final int classVersion, final String internalName, final String key) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(classVersion, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, key);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] emitPropertiesReader(final int classVersion, final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(classVersion, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()Ljava/util/Properties;", null, null);
        mv.visitCode();
        SlotBridgeEmitter.emitGetSystemProperties(mv, classVersion);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] emitTypedConsultReader(final int classVersion, final String internalName, final String key) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(classVersion, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "consult", "()Z", null, null);
        mv.visitCode();
        final Label fallback = new Label();
        SlotBridgeEmitter.emitTypedConsult(mv, classVersion, key, "java/util/function/BooleanSupplier", fallback);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/BooleanSupplier", "getAsBoolean", "()Z", true);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static boolean containsGetPropertiesInsn(final byte[] bytes) {
        final AtomicBoolean found = new AtomicBoolean();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String methodName,
                                            final String methodDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && "java/lang/System".equals(owner)
                                                && "getProperties".equals(methodName)) {
                                            found.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return found.get();
    }

    private static boolean containsCondyForKey(final byte[] bytes, final String key) {
        final AtomicBoolean found = new AtomicBoolean();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        if (value instanceof ConstantDynamic
                                                && SlotBridgeEmitter.matchesSlotLdc(value, key)) {
                                            found.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return found.get();
    }

    private static boolean containsAtomicReferenceGetInsn(final byte[] bytes) {
        final AtomicBoolean found = new AtomicBoolean();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String methodName,
                                            final String methodDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && "java/util/concurrent/atomic/AtomicReference".equals(owner)
                                                && "get".equals(methodName)
                                                && "()Ljava/lang/Object;".equals(methodDescriptor)) {
                                            found.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return found.get();
    }

    private static final class RecordingMethodVisitor extends MethodVisitor {
        private final List<Object> ldcValues = new ArrayList<>();
        private boolean sawAnyCondy;
        private boolean sawGetProperties;
        private boolean sawPropertiesGet;
        private boolean sawAtomicReferenceGet;

        RecordingMethodVisitor() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            ldcValues.add(value);
            if (value instanceof ConstantDynamic) {
                sawAnyCondy = true;
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKESTATIC
                    && "java/lang/System".equals(owner)
                    && "getProperties".equals(name)
                    && "()Ljava/util/Properties;".equals(descriptor)) {
                sawGetProperties = true;
            }
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/util/Properties".equals(owner)
                    && "get".equals(name)
                    && "(Ljava/lang/Object;)Ljava/lang/Object;".equals(descriptor)) {
                sawPropertiesGet = true;
            }
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/util/concurrent/atomic/AtomicReference".equals(owner)
                    && "get".equals(name)
                    && "()Ljava/lang/Object;".equals(descriptor)) {
                sawAtomicReferenceGet = true;
            }
        }

        boolean sawCondyForKey(final String key) {
            return ldcValues.stream()
                    .anyMatch(v -> v instanceof ConstantDynamic && SlotBridgeEmitter.matchesSlotLdc(v, key));
        }

        boolean sawRawKey(final String key) {
            return ldcValues.stream().anyMatch(key::equals);
        }
    }

    @Test
    void slotBridgeBytecodeAssertionsRecognizeJava11CondyAndJava8LegacyLookups() {
        final String key = "test.slot-bridge.assertions.key";
        final byte[] v17Bytes = emitSlotReader(Opcodes.V17, "fixture/SlotAssertionsV17", key);
        final byte[] v8Bytes = emitSlotReader(Opcodes.V1_8, "fixture/SlotAssertionsV8", key);

        assertTrue(SlotBridgeBytecodeAssertions.hasSlotLookup(v17Bytes, "read", "()Ljava/lang/Object;", key));
        assertTrue(SlotBridgeBytecodeAssertions.hasSlotLookup(v8Bytes, "read", "()Ljava/lang/Object;", key));
        assertFalse(SlotBridgeBytecodeAssertions.hasSlotLookup(v17Bytes, "read", "()Ljava/lang/Object;", "other.key"));
        assertFalse(SlotBridgeBytecodeAssertions.hasSlotLookup(v8Bytes, "read", "()Ljava/lang/Object;", "other.key"));
        assertFalse(SlotBridgeBytecodeAssertions.hasSlotLookup(v17Bytes, "otherMethod", null, key));

        final RecordingMethodVisitor recorder = new RecordingMethodVisitor();
        SlotBridgeEmitter.emitGetSlot(recorder, Opcodes.V17, key);
        final ConstantDynamic condy = recorder.ldcValues.stream()
                .filter(ConstantDynamic.class::isInstance)
                .map(ConstantDynamic.class::cast)
                .findFirst()
                .orElseThrow();
        assertTrue(SlotBridgeBytecodeAssertions.isSlotCellCondy(condy));
        assertTrue(SlotBridgeBytecodeAssertions.isSlotCellCondyForKey(condy, key));
        assertFalse(SlotBridgeBytecodeAssertions.isSlotCellCondyForKey(condy, "other.key"));
        assertTrue(SlotBridgeBytecodeAssertions.isPropertiesLookupCondy(condy));
    }

    private static final class ByteLoader extends ClassLoader {
        ByteLoader() {
            super(SlotBridgeEmitterTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
