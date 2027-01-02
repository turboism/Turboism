package dev.turboism.adapter.cubism.optimization.inspector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.IADD;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.PUTSTATIC;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.Permissions;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

@ExtendWith(SyntheticReferenceShapeExtension.class)
class InspectorPropertyBypassTransformerTest {

    private static final String SOURCE = InspectorPropertyBypassTarget.SOURCE_OWNER;
    private static final String ALPHA = "com/live2d/cubism/doc/model/drawable/AlphaComposition";
    private static final String COLOR = "com/live2d/cubism/doc/model/drawable/ColorComposition";

    private static final class Loader extends ClassLoader {
        private final ProtectionDomain domain;

        Loader(final Path artifact) throws Exception {
            super(InspectorPropertyBypassTransformerTest.class.getClassLoader());
            domain = new ProtectionDomain(
                    new CodeSource(artifact.toUri().toURL(), (java.security.CodeSigner[]) null), new Permissions());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name.replace('/', '.'), bytes, 0, bytes.length, domain);
        }
    }

    @AfterEach
    void clearSlots() {
        System.getProperties().remove(InspectorPropertyBypassBridge.BYPASS_CALLBACK_PROPERTY);
        System.getProperties().remove(InspectorPropertyBypassBridge.STATS_PROPERTY);
        System.getProperties().remove(InspectorPropertyBypassBridge.ENABLE_PROPERTY);
        System.getProperties().remove(InspectorPropertyBypassBridge.VALIDATION_PROPERTY);
        InspectorPropertyBypassBridge.setConfiguredDefault(false);
    }

    private static byte[] source() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(V17, ACC_PUBLIC, SOURCE, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "calls", "I", null, null).visitEnd();
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        final MethodVisitor update = writer.visitMethod(ACC_PUBLIC, "updateModelInstances", "()V", null, null);
        update.visitCode();
        update.visitFieldInsn(GETSTATIC, SOURCE, "calls", "I");
        update.visitInsn(ICONST_1);
        update.visitInsn(IADD);
        update.visitFieldInsn(PUTSTATIC, SOURCE, "calls", "I");
        update.visitInsn(RETURN);
        update.visitMaxs(0, 0);
        update.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] marker(final String name) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(V17, ACC_PUBLIC, name, null, "java/lang/Object", null);
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] setter(final String owner, final String method, final String descriptor) {
        return setter(owner, method, descriptor, false);
    }

    private static byte[] setter(
            final String owner, final String method, final String descriptor, final boolean changed) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        final MethodVisitor body = writer.visitMethod(ACC_PUBLIC, method, descriptor, null, null);
        body.visitCode();
        if (changed) body.visitInsn(org.objectweb.asm.Opcodes.NOP);
        body.visitTypeInsn(NEW, SOURCE);
        body.visitInsn(DUP);
        body.visitMethodInsn(INVOKESPECIAL, SOURCE, "<init>", "()V", false);
        body.visitMethodInsn(INVOKEVIRTUAL, SOURCE, "updateModelInstances", "()V", false);
        body.visitInsn(RETURN);
        body.visitMaxs(0, 0);
        body.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Map<String, byte[]> references() {
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final InspectorPropertyBypassTarget.Seam seam : InspectorPropertyBypassTarget.SEAMS) {
            references.put(seam.owner(), setter(seam.owner(), seam.method(), seam.descriptor()));
        }
        return references;
    }

    /**
     * The reviewed table must reproduce the retired prefix rule on every reviewed version.
     *
     * <p>{@code javap} of all 21 official JARs shows the six reviewed setter wrappers only on the
     * 5.3 generations; every older generation lists the shared read owners and no seam carrier, so
     * admission stays exactly as narrow as the retired rule made it.</p>
     */
    @Test
    void tableMatchesTheRetiredPrefixRuleOnEveryReviewedVersion() {
        for (String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final boolean expected = version.startsWith("5.3.");
            assertEquals(expected, InspectorPropertyBypassTarget.supports(version), version);
            assertEquals(
                    expected,
                    InspectorPropertyBypassTarget.forReviewedVersion(version).isPresent(),
                    version);
            assertEquals(
                    expected,
                    InspectorPropertyBypassTarget.targetClasses()
                            .get(version)
                            .contains(InspectorPropertyBypassTarget.SEAMS.get(0).owner()),
                    "seam carrier listed for " + version);
        }
        assertFalse(InspectorPropertyBypassTarget.supports("5.9.99"), "unreviewed version");
    }

    @Test
    void predicateTrueSkipsNativeAndFalseRunsIt() throws Exception {
        final Path artifact = Files.createTempFile("inspector-bypass-host", ".jar");
        final Loader loader = new Loader(artifact);
        loader.define(SOURCE, source());
        loader.define(ALPHA, marker(ALPHA));
        loader.define(COLOR, marker(COLOR));
        final Map<String, byte[]> references = references();

        final InspectorPropertyBypassTarget.Seam seam = InspectorPropertyBypassTarget.SEAMS.get(0);
        final InspectorPropertyBypassTransformer transformer =
                new InspectorPropertyBypassTransformer(loader, artifact, references);
        final byte[] output =
                transformer.transform(null, loader, seam.owner(), null, loader.domain, references.get(seam.owner()));
        assertNotNull(output, transformer.failure());
        final Class<?> type = loader.define(seam.owner(), output);
        final Object setter = type.getDeclaredConstructor().newInstance();
        final Method method = type.getMethod(seam.method(), loader.loadClass(ALPHA.replace('/', '.')));
        final Class<?> sourceType = loader.loadClass(SOURCE.replace('/', '.'));

        try {
            System.getProperties()
                    .put(InspectorPropertyBypassBridge.BYPASS_CALLBACK_PROPERTY, (Predicate<Object>) ignored -> true);
            method.invoke(
                    setter,
                    loader.loadClass(ALPHA.replace('/', '.'))
                            .getDeclaredConstructor()
                            .newInstance());
            assertEquals(0, sourceType.getField("calls").getInt(null));
            assertEquals(1, transformer.matches());
            assertTrue(transformer.failure() == null);

            System.getProperties()
                    .put(InspectorPropertyBypassBridge.BYPASS_CALLBACK_PROPERTY, (Predicate<Object>) ignored -> false);
            final Loader nextLoader = new Loader(artifact);
            nextLoader.define(SOURCE, source());
            nextLoader.define(ALPHA, marker(ALPHA));
            nextLoader.define(COLOR, marker(COLOR));
            final Class<?> nextType = nextLoader.define(seam.owner(), output);
            final Class<?> nextSourceType = nextLoader.loadClass(SOURCE.replace('/', '.'));
            nextType.getMethod(seam.method(), nextLoader.loadClass(ALPHA.replace('/', '.')))
                    .invoke(
                            nextType.getDeclaredConstructor().newInstance(),
                            nextLoader
                                    .loadClass(ALPHA.replace('/', '.'))
                                    .getDeclaredConstructor()
                                    .newInstance());
            assertEquals(1, nextSourceType.getField("calls").getInt(null));
        } finally {
            clearSlots();
        }
    }

    @Test
    void shapeMismatchWrongSlotAndForeignDomainFailClosed() throws Exception {
        final Path artifact = Files.createTempFile("inspector-bypass-host", ".jar");
        final Loader loader = new Loader(artifact);
        final Map<String, byte[]> references = references();
        final InspectorPropertyBypassTarget.Seam seam = InspectorPropertyBypassTarget.SEAMS.get(0);
        final InspectorPropertyBypassTransformer transformer =
                new InspectorPropertyBypassTransformer(loader, artifact, references);

        final byte[] changed = setter(seam.owner(), seam.method(), seam.descriptor(), true);
        assertNull(transformer.transform(null, loader, seam.owner(), null, loader.domain, changed));
        assertNotNull(transformer.failure());

        final Path other = Files.createTempFile("inspector-bypass-other", ".jar");
        final Loader foreign = new Loader(other);
        assertNull(
                transformer.transform(null, foreign, seam.owner(), null, foreign.domain, references.get(seam.owner())));
        assertNotNull(transformer.failure());
    }

    @Test
    void bridgeUsesTheDirectShaderPathAndFallsBackOnFailure() {
        final FakeHost host = new FakeHost();
        final InspectorPropertyBypassBridge bridge = new InspectorPropertyBypassBridge(host);
        final AtomicLong mutationVersion = new AtomicLong();
        System.getProperties().put(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, mutationVersion);
        try (bridge) {
            bridge.install();
            InspectorPropertyBypassBridge.setConfiguredDefault(true);
            assertTrue(bridge.shouldBypass("setter"));
            assertEquals(1, host.setups);
            assertEquals(1L, bridge.snapshot().get("bypassed"));
            assertEquals(1L, mutationVersion.get(), "direct shader swap must trigger next-frame uniform population");

            host.fail = true;
            assertFalse(bridge.shouldBypass("setter"));
            assertEquals(1L, bridge.snapshot().get("failures"));
            assertEquals(1L, mutationVersion.get());
        } finally {
            System.getProperties().remove(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, mutationVersion);
        }
    }

    @Test
    void bridgePublishesAndRefcountsMutationVersionSlotWithoutModelUpdateSkipBridge() {
        final FakeHost host = new FakeHost();
        assertNull(System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY));
        try (InspectorPropertyBypassBridge bridge = new InspectorPropertyBypassBridge(host)) {
            bridge.install();
            final Object slot = System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
            assertTrue(
                    slot instanceof AtomicLong,
                    "InspectorPropertyBypassBridge must publish MUTATION_VERSION_PROPERTY when absent");
            InspectorPropertyBypassBridge.setConfiguredDefault(true);
            assertTrue(bridge.shouldBypass("setter"));
            assertEquals(1L, ((AtomicLong) slot).get());
            assertEquals(1L, ExternalMutationVersion.read());
        }
        assertNull(
                System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                "closing sole InspectorPropertyBypassBridge must clear owned MUTATION_VERSION_PROPERTY slot");

        final AtomicLong otherHolder = ExternalMutationVersion.acquire();
        try (InspectorPropertyBypassBridge bridge = new InspectorPropertyBypassBridge(host)) {
            bridge.install();
            assertSame(otherHolder, System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY));
            InspectorPropertyBypassBridge.setConfiguredDefault(true);
            assertTrue(bridge.shouldBypass("setter"));
            assertEquals(1L, otherHolder.get());
        } finally {
            assertSame(
                    otherHolder,
                    System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY),
                    "closing InspectorPropertyBypassBridge must keep slot alive while another holder remains");
            ExternalMutationVersion.release();
        }
        assertNull(System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY));

        final java.util.Properties firstProps = new java.util.Properties();
        final java.util.Properties secondProps = new java.util.Properties();
        final AtomicLong firstCounter = ExternalMutationVersion.acquire(firstProps);
        final AtomicLong secondCounter = ExternalMutationVersion.acquire(secondProps);
        assertSame(firstCounter, firstProps.get(ExternalMutationVersion.PROPERTY));
        assertSame(secondCounter, secondProps.get(ExternalMutationVersion.PROPERTY));
        ExternalMutationVersion.release(firstProps);
        assertNull(firstProps.get(ExternalMutationVersion.PROPERTY));
        assertSame(secondCounter, secondProps.get(ExternalMutationVersion.PROPERTY));
        ExternalMutationVersion.release(secondProps);
        assertNull(secondProps.get(ExternalMutationVersion.PROPERTY));
    }

    @Test
    void reflectiveHostInvokesDirectAndNestedTargetsAndExactNullShader() {
        final RecordingDrawable drawable = new RecordingDrawable();
        final DirectSetter directSetter = new DirectSetter(drawable);
        final NestedSetter nestedSetter = new NestedSetter(new OuterWrapper(drawable));
        final InspectorPropertyBypassBridge.ReflectiveHost reflective =
                new InspectorPropertyBypassBridge.ReflectiveHost();

        try (InspectorPropertyBypassBridge bridge = new InspectorPropertyBypassBridge(reflective)) {
            bridge.install();
            InspectorPropertyBypassBridge.setConfiguredDefault(true);

            assertTrue(bridge.shouldBypass(directSetter), "1-step direct getter target must succeed via invokeExact");
            assertEquals(1, drawable.setups);
            assertNull(drawable.lastMap, "setupShader must receive exact (Object) null argument");
            assertEquals(1L, bridge.snapshot().get("bypassed"));
            assertEquals(0L, bridge.snapshot().get("failures"));

            drawable.lastMap = new Object();
            assertTrue(
                    bridge.shouldBypass(nestedSetter),
                    "2-step outer-field + getter target must succeed via invokeExact");
            assertEquals(2, drawable.setups);
            assertNull(drawable.lastMap);
            assertEquals(2L, bridge.snapshot().get("bypassed"));
            assertEquals(0L, bridge.snapshot().get("failures"));

            nestedSetter.outer = null;
            assertFalse(
                    bridge.shouldBypass(nestedSetter),
                    "null intermediate outer field must fail closed and fall back to native");
            assertEquals(2, drawable.setups);
            assertEquals(1L, bridge.snapshot().get("failures"));

            drawable.fail = true;
            assertFalse(
                    bridge.shouldBypass(directSetter),
                    "non-fatal exception from setupShader must fail closed and fall back to native");
            assertEquals(2, drawable.setups);
            assertEquals(2L, bridge.snapshot().get("failures"));
        }
    }

    private static final class RecordingDrawable {
        private int setups;
        private Object lastMap = new Object();
        private boolean fail;

        public void setupShader(final Map<?, ?> map) {
            if (fail) throw new IllegalStateException("shader failed");
            lastMap = map;
            setups++;
        }
    }

    private static final class DirectSetter {
        private final RecordingDrawable mesh;

        DirectSetter(final RecordingDrawable mesh) {
            this.mesh = mesh;
        }

        public RecordingDrawable getArtMesh() {
            return mesh;
        }
    }

    private static final class OuterWrapper {
        private final RecordingDrawable drawable;

        OuterWrapper(final RecordingDrawable drawable) {
            this.drawable = drawable;
        }

        public RecordingDrawable getObj() {
            return drawable;
        }
    }

    private static final class NestedSetter {
        private OuterWrapper outer;

        NestedSetter(final OuterWrapper outer) {
            this.outer = outer;
        }
    }

    private static final class FakeHost implements InspectorPropertyBypassBridge.Host {
        private Object drawable = new Object();
        private boolean fail;
        private int setups;

        @Override
        public Object drawable(final Object setter) {
            return drawable;
        }

        @Override
        public void setupShader(final Object drawable) {
            if (fail) throw new IllegalStateException("shader unavailable");
            setups++;
        }
    }
}
