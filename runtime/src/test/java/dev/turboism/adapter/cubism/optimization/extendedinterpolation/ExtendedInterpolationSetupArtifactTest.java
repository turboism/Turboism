package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/**
 * Verifies {@link ExtendedInterpolationSetupTransformer} and {@link ExtendedInterpolationSetupBridge}
 * against real Cubism host artifacts across extended-interpolation binding transitions.
 */
@ReviewedCubismArtifactTest
final class ExtendedInterpolationSetupArtifactTest {

    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_DIR_ENV = "TURBOISM_CUBISM_REF";
    private static final String REF_ROOT_ENV = "TURBOISM_CUBISM_REF_ROOT";
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String JAR_EXTENSION = ".jar";
    private static final String CLASS_EXTENSION = ".class";
    private static final String PREFERRED_PARITY_VERSION = "5.3.05";
    private static final String MODEL_SOURCE_DOT_NAME = ExtendedInterpolationSetupTarget.MODEL_SOURCE.replace('/', '.');
    private static final String EXTENSION_DOT_NAME = ExtendedInterpolationSetupTarget.EXTENSION.replace('/', '.');
    private static final String WARP_DEFORMER_SOURCE_DOT_NAME =
            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource";
    private static final String WARP_DEFORMER_FORM_DOT_NAME =
            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerForm";
    private static final String COORD_TYPE_DOT_NAME = "com.live2d.doc.CoordType";
    private static final String PART_SOURCE_DOT_NAME = "com.live2d.cubism.doc.model.parts.CPartSource";
    private static final String PARAMETER_SOURCE_DOT_NAME = "com.live2d.cubism.doc.model.param.CParameterSource";
    private static final String PARAMETER_GUID_DOT_NAME = "com.live2d.type.CParameterGuid";
    private static final String KEYFORM_GRID_DOT_NAME = "com.live2d.cubism.doc.model.interpolator.KeyformGridSource";
    private static final String KEYFORM_BINDING_DOT_NAME =
            "com.live2d.cubism.doc.model.interpolator.KeyformBindingSource";
    private static final String EXT_INTERP_TYPE_DOT_NAME =
            "com.live2d.cubism.doc.model.interpolator.extendedInterpolation.ExtendedInterpolationType";
    private static final String AC_EXTENSION_DOT_NAME = "com.live2d.cubism.doc.model.extension.ACExtension";
    private static final String LIVE2D_PACKAGE_PREFIX = "com.live2d.";
    private static final String NOIDS_PACKAGE_PREFIX = "jp.";
    private static final String JDOM_PACKAGE_PREFIX = "org.jdom.";
    private static final String LOG4J_LEVEL_DOT_NAME = "org.apache.logging.log4j.Level";
    private static final String LOG4J_LEVEL_INTERNAL = "org/apache/logging/log4j/Level";
    private static final String LOG4J_LEVEL_DESC = "Lorg/apache/logging/log4j/Level;";
    private static final String[] LOG4J_LEVEL_FIELDS = {"FATAL", "ERROR", "WARN", "INFO", "DEBUG", "TRACE"};
    private static final String COMPANION_FIELD = "Companion";
    private static final String MODEL_NAME = "SetupParity";
    private static final int CANVAS_SIZE = 1000;
    private static final int MAX_WALK_DEPTH = 2;
    private static final int DEFORMER_GRID_SEGMENTS = 2;
    private static final int CONTROL_POINTS_PER_AXIS = 7;
    private static final int FLOAT_COMPONENTS = 2;
    private static final int WARP_ARRAY_LENGTH = CONTROL_POINTS_PER_AXIS * CONTROL_POINTS_PER_AXIS * FLOAT_COMPONENTS;
    private static final float[] KEY_VALUES = {-30.0f, -10.0f, 10.0f, 30.0f};
    private static final float INITIAL_SCALE = 1.0f;
    private static final float UPDATED_SCALE = 0.25f;
    private static final int INITIAL_INSERT_POINTS = 1;
    private static final int UPDATED_INSERT_POINTS = 2;
    private static final float FLOAT_TOLERANCE = 1.0e-5f;

    @AfterEach
    void tearDown() {
        ExtendedInterpolationSetupBridge.clearNativeEditIntent();
        System.getProperties().remove(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.STATS_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY);
    }

    @Test
    void everyConfiguredReviewedArtifactRewritesSetup() throws Exception {
        final Path root = referenceRoot();
        int rewritten = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path artifact = root.resolve(version).resolve(CUBISM_JAR);
            if (!Files.isRegularFile(artifact)) {
                continue;
            }
            final byte[] original = readClassBytes(artifact, ExtendedInterpolationSetupTarget.MODEL_SOURCE);
            if (!ExtendedInterpolationSetupTarget.verify(original).isEmpty()) {
                continue;
            }
            try (HostClassLoader loader = hostLoader(artifact.getParent(), null)) {
                final ExtendedInterpolationSetupTransformer transformer =
                        new ExtendedInterpolationSetupTransformer(loader, artifact, original);
                final byte[] woven = transformer.transform(
                        null,
                        loader,
                        ExtendedInterpolationSetupTarget.MODEL_SOURCE,
                        null,
                        protectionDomain(artifact),
                        original);
                assertNotNull(woven, version + ": " + transformer.failure());
                assertEquals(ExtendedInterpolationSetupTarget.EXPECTED_CALL_SITES, transformer.sites(), version);
                assertNull(transformer.failure(), version);
                assertFalse(ExtendedInterpolationSetupTarget.verify(woven).isEmpty(), version);
            }
            rewritten++;
        }
        assertTrue(rewritten > 0, "no reviewed exact artifact found under " + root);
    }

    @Test
    void wovenSetupMatchesNativeHostAcrossBindingTransitions() throws Exception {
        final Path root = referenceRoot();
        final Path artifact = resolveParityArtifact(root);
        final byte[] originalBytes = readClassBytes(artifact, ExtendedInterpolationSetupTarget.MODEL_SOURCE);
        final ProtectionDomain domain = protectionDomain(artifact);

        try (HostClassLoader origLoader = hostLoader(artifact.getParent(), null);
                HostClassLoader rewrLoader = hostLoader(artifact.getParent(), domain)) {
            final ExtendedInterpolationSetupTransformer transformer =
                    new ExtendedInterpolationSetupTransformer(rewrLoader, artifact, originalBytes);
            final byte[] wovenBytes = transformer.transform(
                    null, rewrLoader, ExtendedInterpolationSetupTarget.MODEL_SOURCE, null, domain, originalBytes);
            assertNotNull(wovenBytes, String.valueOf(transformer.failure()));
            rewrLoader.defineOverridden(MODEL_SOURCE_DOT_NAME, wovenBytes, domain);

            try (ExtendedInterpolationSetupBridge bridge = new ExtendedInterpolationSetupBridge(rewrLoader)) {
                bridge.install();

                final HostHarness orig = new HostHarness(origLoader);
                final HostHarness rewr = new HostHarness(rewrLoader);
                final Scenario origScene = orig.createScenario("LINEAR", INITIAL_INSERT_POINTS, INITIAL_SCALE);
                final Scenario rewrScene = rewr.createScenario("LINEAR", INITIAL_INSERT_POINTS, INITIAL_SCALE);

                // Baseline: LINEAR -> extended interpolation disabled on both.
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertFalse(orig.isExtendedEnabled(origScene.deformer));
                assertFalse(rewr.isExtendedEnabled(rewrScene.deformer));

                // Transition A: LINEAR -> ELLIPSE during native edit intent.
                ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                orig.configureBinding(origScene.binding, "ELLIPSE", INITIAL_INSERT_POINTS, INITIAL_SCALE);
                rewr.configureBinding(rewrScene.binding, "ELLIPSE", INITIAL_INSERT_POINTS, INITIAL_SCALE);
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertTrue(orig.isExtendedEnabled(origScene.deformer), "native host must enable extended interp");
                assertTrue(rewr.isExtendedEnabled(rewrScene.deformer), "woven setup must enable extended interp");
                assertArrayEquals(
                        orig.interpolatedPositions(origScene.deformer),
                        rewr.interpolatedPositions(rewrScene.deformer),
                        FLOAT_TOLERANCE,
                        "LINEAR -> ELLIPSE interpolated positions must match native host");

                // Transition B: unchanged enabled extension during native edit intent takes incremental path.
                final long beforeIncremental = bridge.snapshot().get("incremental");
                ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertTrue(
                        bridge.snapshot().get("incremental") > beforeIncremental,
                        "unchanged enabled extension should take incremental fast path");
                assertArrayEquals(
                        orig.interpolatedPositions(origScene.deformer),
                        rewr.interpolatedPositions(rewrScene.deformer),
                        FLOAT_TOLERANCE,
                        "unchanged refresh must preserve interpolated positions");

                // Transition C: ELLIPSE -> SNS_CURVE during native edit intent.
                ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                orig.configureBinding(origScene.binding, "SNS_CURVE", INITIAL_INSERT_POINTS, INITIAL_SCALE);
                rewr.configureBinding(rewrScene.binding, "SNS_CURVE", INITIAL_INSERT_POINTS, INITIAL_SCALE);
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertArrayEquals(
                        orig.interpolatedPositions(origScene.deformer),
                        rewr.interpolatedPositions(rewrScene.deformer),
                        FLOAT_TOLERANCE,
                        "ELLIPSE -> SNS_CURVE interpolated positions must match native host");

                // Transition D: scale and insert-point count change during native edit intent.
                ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                orig.configureBinding(origScene.binding, "ELLIPSE", UPDATED_INSERT_POINTS, UPDATED_SCALE);
                rewr.configureBinding(rewrScene.binding, "ELLIPSE", UPDATED_INSERT_POINTS, UPDATED_SCALE);
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertEquals(
                        orig.extendedKeyformCount(origScene.deformer),
                        rewr.extendedKeyformCount(rewrScene.deformer),
                        "updated insert-point count must match native host");
                assertArrayEquals(
                        orig.interpolatedPositions(origScene.deformer),
                        rewr.interpolatedPositions(rewrScene.deformer),
                        FLOAT_TOLERANCE,
                        "updated scale/insert-point positions must match native host");

                // Transition E: ELLIPSE -> LINEAR during native edit intent.
                ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                orig.configureBinding(origScene.binding, "LINEAR", UPDATED_INSERT_POINTS, UPDATED_SCALE);
                rewr.configureBinding(rewrScene.binding, "LINEAR", UPDATED_INSERT_POINTS, UPDATED_SCALE);
                orig.invokeSetup(origScene.modelSource);
                rewr.invokeSetup(rewrScene.modelSource);
                assertFalse(orig.isExtendedEnabled(origScene.deformer), "native host must disable extended interp");
                assertFalse(rewr.isExtendedEnabled(rewrScene.deformer), "woven setup must disable extended interp");
            }
        }
    }

    private static Path resolveParityArtifact(final Path root) {
        final Path preferred = root.resolve(PREFERRED_PARITY_VERSION).resolve(CUBISM_JAR);
        if (Files.isRegularFile(preferred)) {
            return preferred;
        }
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path candidate = root.resolve(version).resolve(CUBISM_JAR);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError("no reviewed exact artifact found under " + root);
    }

    private static HostClassLoader hostLoader(final Path directory, final ProtectionDomain unsignedDomain)
            throws Exception {
        final List<URL> urls = new ArrayList<>();
        try (var files = Files.walk(directory, MAX_WALK_DEPTH)) {
            for (final Path path :
                    files.filter(p -> p.toString().endsWith(JAR_EXTENSION)).toList()) {
                urls.add(path.toUri().toURL());
            }
        }
        return new HostClassLoader(
                urls.toArray(URL[]::new),
                ExtendedInterpolationSetupArtifactTest.class.getClassLoader(),
                unsignedDomain);
    }

    private static byte[] readClassBytes(final Path artifact, final String owner) throws Exception {
        try (JarFile jar = new JarFile(artifact.toFile())) {
            final var entry = jar.getJarEntry(owner + CLASS_EXTENSION);
            assertNotNull(entry, owner + " absent from " + artifact);
            try (var input = jar.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }
    }

    private static ProtectionDomain protectionDomain(final Path artifact) throws Exception {
        return new ProtectionDomain(new CodeSource(artifact.toUri().toURL(), (Certificate[]) null), null);
    }

    private static Path referenceRoot() {
        String configured = System.getProperty(REF_DIR_PROPERTY, "");
        if (configured.isBlank()) {
            configured = System.getenv().getOrDefault(REF_ROOT_ENV, "");
        }
        if (configured.isBlank()) {
            configured = System.getenv().getOrDefault(REF_DIR_ENV, "");
        }
        assumeTrue(!configured.isBlank(), "exact Cubism reference directory not configured");
        final Path root = Path.of(configured);
        assumeTrue(Files.isDirectory(root), "reference directory absent: " + root);
        return root;
    }

    private record Scenario(Object modelSource, Object deformer, Object binding) {}

    private static final class HostHarness {
        private final Class<?> modelSourceClass;
        private final Class<?> warpDeformerSourceClass;
        private final Class<?> warpDeformerFormClass;
        private final Class<?> partSourceClass;
        private final Class<?> extensionClass;
        private final Class<?> extTypeClass;
        private final Method setupMethod;
        private final Object localCoordType;

        private HostHarness(final ClassLoader loader) throws Exception {
            this.modelSourceClass = Class.forName(MODEL_SOURCE_DOT_NAME, true, loader);
            this.warpDeformerSourceClass = Class.forName(WARP_DEFORMER_SOURCE_DOT_NAME, true, loader);
            this.warpDeformerFormClass = Class.forName(WARP_DEFORMER_FORM_DOT_NAME, true, loader);
            this.partSourceClass = Class.forName(PART_SOURCE_DOT_NAME, true, loader);
            this.extensionClass = Class.forName(EXTENSION_DOT_NAME, true, loader);
            this.extTypeClass = Class.forName(EXT_INTERP_TYPE_DOT_NAME, true, loader);
            this.setupMethod = modelSourceClass.getMethod("setup");

            final Class<?> coordTypeClass = Class.forName(COORD_TYPE_DOT_NAME, true, loader);
            final Object coordCompanion =
                    coordTypeClass.getField(COMPANION_FIELD).get(null);
            this.localCoordType = coordCompanion.getClass().getMethod("b").invoke(coordCompanion);
        }

        private Scenario createScenario(final String interpTypeName, final int insertPoints, final float scale)
                throws Exception {
            final ClassLoader cl = modelSourceClass.getClassLoader();
            final Class<?> controllableSourceClass =
                    Class.forName("com.live2d.cubism.doc.model.ACParameterControllableSource", true, cl);
            final Class<?> warpDeformerClass =
                    Class.forName("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformer", true, cl);
            final Class<?> coordTypeClass = Class.forName(COORD_TYPE_DOT_NAME, true, cl);
            final Class<?> formGuidClass = Class.forName("com.live2d.type.CFormGuid", true, cl);
            final Class<?> paramGuidClass = Class.forName(PARAMETER_GUID_DOT_NAME, true, cl);
            final Class<?> acExtClass = Class.forName(AC_EXTENSION_DOT_NAME, true, cl);

            final Object modelCompanion =
                    modelSourceClass.getField(COMPANION_FIELD).get(null);
            final Object modelSource = modelCompanion
                    .getClass()
                    .getMethod("a", String.class, int.class, int.class)
                    .invoke(modelCompanion, MODEL_NAME, CANVAS_SIZE, CANVAS_SIZE);
            final Object rootPart = modelSourceClass.getMethod("getRootPart").invoke(modelSource);
            final Object paramSet =
                    modelSourceClass.getMethod("getParameterSourceSet").invoke(modelSource);
            final List<?> params =
                    (List<?>) paramSet.getClass().getMethod("getSources").invoke(paramSet);
            final Object param = params.get(0);
            final Object paramGuid = param.getClass().getMethod("getGuid").invoke(param);

            final Object deformer =
                    warpDeformerSourceClass.getConstructor(modelSourceClass).newInstance(modelSource);
            warpDeformerSourceClass.getMethod("setRow", int.class).invoke(deformer, DEFORMER_GRID_SEGMENTS);
            warpDeformerSourceClass.getMethod("setCol", int.class).invoke(deformer, DEFORMER_GRID_SEGMENTS);

            final Object initialForm = warpDeformerFormClass
                    .getConstructor(warpDeformerSourceClass, warpDeformerClass, coordTypeClass)
                    .newInstance(deformer, null, localCoordType);
            final float[] initialPositions = new float[WARP_ARRAY_LENGTH];
            for (int i = 0; i < initialPositions.length; i++) {
                initialPositions[i] = i;
            }
            warpDeformerFormClass.getMethod("setPositions", float[].class).invoke(initialForm, initialPositions);
            @SuppressWarnings("unchecked")
            final List<Object> keyforms = (List<Object>)
                    controllableSourceClass.getMethod("getKeyforms").invoke(deformer);
            keyforms.add(initialForm);

            modelSourceClass
                    .getMethod("addParameterControllableSource", controllableSourceClass)
                    .invoke(modelSource, deformer);
            partSourceClass
                    .getMethod("addChild", controllableSourceClass, int.class)
                    .invoke(rootPart, deformer, -1);

            final Object grid =
                    controllableSourceClass.getMethod("getKeyformGridSource").invoke(deformer);
            final Object initialGuid =
                    initialForm.getClass().getMethod("getGuid").invoke(initialForm);
            grid.getClass().getMethod("setInitialKeyform", formGuidClass).invoke(grid, initialGuid);
            final Method addKey = grid.getClass().getMethod("addKey", float.class, paramGuidClass);
            for (int k = 0; k < KEY_VALUES.length; k++) {
                addKey.invoke(grid, KEY_VALUES[k], paramGuid);
                final Object kf = keyforms.get(keyforms.size() - 1);
                final float[] pos = (float[])
                        warpDeformerFormClass.getMethod("getPositions").invoke(kf);
                for (int p = 0; p < pos.length; p += 2) {
                    pos[p] += k * 5.0f;
                    pos[p + 1] += k * k * 2.0f;
                }
            }

            final Object binding = grid.getClass()
                    .getMethod("findKeyformBinding", paramGuidClass)
                    .invoke(grid, paramGuid);
            configureBinding(binding, interpTypeName, insertPoints, scale);

            final Object extension =
                    extensionClass.getConstructor(controllableSourceClass).newInstance(deformer);
            controllableSourceClass
                    .getMethod("addExtension", acExtClass, int.class)
                    .invoke(deformer, extension, 0);
            return new Scenario(modelSource, deformer, binding);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void configureBinding(
                final Object binding, final String interpTypeName, final int insertPoints, final float scale)
                throws Exception {
            final Object interpType = Enum.valueOf((Class<? extends Enum>) extTypeClass, interpTypeName);
            binding.getClass()
                    .getMethod("setExtendedInterpolationType", extTypeClass)
                    .invoke(binding, interpType);
            binding.getClass().getMethod("setInsertPointCount", int.class).invoke(binding, insertPoints);
            binding.getClass()
                    .getMethod("setExtendedInterpolationScale", float.class)
                    .invoke(binding, scale);
        }

        private void invokeSetup(final Object modelSource) throws Exception {
            setupMethod.invoke(modelSource);
        }

        private boolean isExtendedEnabled(final Object deformer) throws Exception {
            final Object ext = extensionOf(deformer);
            return (boolean)
                    extensionClass.getMethod("isExtendedInterpolationEnabled").invoke(ext);
        }

        private int extendedKeyformCount(final Object deformer) throws Exception {
            final Object ext = extensionOf(deformer);
            final List<?> forms = (List<?>)
                    extensionClass.getMethod("getNormalExtendedKeyforms").invoke(ext);
            return forms.size();
        }

        private float[] interpolatedPositions(final Object deformer) throws Exception {
            final Object ext = extensionOf(deformer);
            final List<?> forms = (List<?>)
                    extensionClass.getMethod("getNormalExtendedKeyforms").invoke(ext);
            assertTrue(forms.size() > 1, "expected interpolated extended keyforms");
            final Object interpolatedForm = forms.get(1);
            return (float[]) warpDeformerFormClass.getMethod("getPositions").invoke(interpolatedForm);
        }

        private Object extensionOf(final Object deformer) throws Exception {
            final List<?> extensions =
                    (List<?>) warpDeformerSourceClass.getMethod("getExtensions").invoke(deformer);
            for (final Object ext : extensions) {
                if (extensionClass.isInstance(ext)) {
                    return ext;
                }
            }
            throw new AssertionError("CExtendedInterpolationExtension absent");
        }
    }

    private static final class HostClassLoader extends URLClassLoader {
        private static final String MODEL_PACKAGE_PREFIX = "com.live2d.cubism.doc.model.";
        private final ProtectionDomain unsignedDomain;

        HostClassLoader(final URL[] urls, final ClassLoader parent, final ProtectionDomain unsignedDomain) {
            super(urls, parent);
            this.unsignedDomain = unsignedDomain;
        }

        void defineOverridden(final String name, final byte[] bytes, final ProtectionDomain domain) {
            defineClass(name, bytes, 0, bytes.length, domain);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    if (LOG4J_LEVEL_DOT_NAME.equals(name)) {
                        final byte[] stub = log4jLevelStub();
                        loaded = defineClass(name, stub, 0, stub.length);
                    } else if (name.startsWith(JDOM_PACKAGE_PREFIX)) {
                        loaded = defineStubClass(name);
                    } else if (name.startsWith(LIVE2D_PACKAGE_PREFIX) || name.startsWith(NOIDS_PACKAGE_PREFIX)) {
                        loaded = findClass(name);
                    } else {
                        loaded = super.loadClass(name, false);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if (unsignedDomain != null
                    && name.startsWith(MODEL_PACKAGE_PREFIX)
                    && name.indexOf('.', MODEL_PACKAGE_PREFIX.length()) < 0) {
                final String resource = name.replace('.', '/') + CLASS_EXTENSION;
                try (var input = getResourceAsStream(resource)) {
                    if (input != null) {
                        final byte[] bytes = input.readAllBytes();
                        return defineClass(name, bytes, 0, bytes.length, unsignedDomain);
                    }
                } catch (final java.io.IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
            return super.findClass(name);
        }

        private Class<?> defineStubClass(final String binaryName) {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, binaryName.replace('.', '/'), null, "java/lang/Object", null);
            cw.visitEnd();
            final byte[] raw = cw.toByteArray();
            return defineClass(binaryName, raw, 0, raw.length);
        }

        private static byte[] log4jLevelStub() {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    LOG4J_LEVEL_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            for (final String field : LOG4J_LEVEL_FIELDS) {
                cw.visitField(
                                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                                field,
                                LOG4J_LEVEL_DESC,
                                null,
                                null)
                        .visitEnd();
            }
            final var init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();
            final var clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            for (final String field : LOG4J_LEVEL_FIELDS) {
                clinit.visitTypeInsn(Opcodes.NEW, LOG4J_LEVEL_INTERNAL);
                clinit.visitInsn(Opcodes.DUP);
                clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, LOG4J_LEVEL_INTERNAL, "<init>", "()V", false);
                clinit.visitFieldInsn(Opcodes.PUTSTATIC, LOG4J_LEVEL_INTERNAL, field, LOG4J_LEVEL_DESC);
            }
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(2, 0);
            clinit.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }
}
