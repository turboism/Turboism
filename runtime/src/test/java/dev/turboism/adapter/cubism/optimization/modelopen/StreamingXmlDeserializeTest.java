package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Verifies {@link StreamingXmlDeserializePatcher}, {@link StreamingXmlDeserializeBridge}, and
 * {@link Utf8XmlPullScanner} across synthetic host contracts and all 21 official Cubism JARs.
 */
final class StreamingXmlDeserializeTest {

    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String JAR_5305_REL =
            ".local/share/cubism-reference/5.3.05/proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/"
                    + JAR_NAME;
    private static final String VERSION_5305 = "5.3.05";
    private static final String CLASS_SUFFIX = ".class";

    private static final String BRIDGE_OWNER =
            "dev/turboism/adapter/cubism/optimization/modelopen/StreamingXmlDeserializeBridge";
    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String GC_NAME = "gc";
    private static final String VOID_DESC = "()V";
    private static final String DESERIALIZE_FROM_FILE = "deserializeFromFile";
    private static final String DESERIALIZE_FROM_BYTES = "deserializeFromBytes";
    private static final String DESERIALIZE_EXE = "deserialize_exe";
    private static final String DESERIALIZE_EXE_DESC =
            "(Lcom/live2d/serialize/archiver/ArchiveReader;Ljava/util/HashMap;IZ)Ljava/lang/Object;";
    private static final int EXPECTED_RAW_GC_CALLS = 4;
    private static final int EXPECTED_BRIDGE_CALLS = 1;
    private static final int APP_VERSION_OLD = 50000;
    private static final int APP_VERSION_CURRENT = 50305;

    @Test
    @ReviewedCubismArtifactTest
    void patchesAllCubismJarsAndCoexistsInBothOrdersWithGcElision() throws Exception {
        final List<Path> jars = discoverHostJars();
        Assumptions.assumeFalse(jars.isEmpty(), "No Cubism host JARs present under ~/cubism-host-artifacts");

        for (final Path jarPath : jars) {
            final String version = versionLabel(jarPath);
            try (JarFile jar = new JarFile(jarPath.toFile(), false);
                    URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
                final byte[] raw = readClassEntry(jar, StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME);
                assertNotNull(raw, "Missing UUSerialize in " + version);
                assertEquals(EXPECTED_RAW_GC_CALLS, countGcCalls(raw), "Raw GC calls in " + version);
                assertEquals(0, countBridgeCalls(raw), "Raw bridge calls in " + version);

                // Order 1: StreamingXmlDeserializePatcher -> DeserializeGcElisionPatcher.
                final byte[] streamFirst = StreamingXmlDeserializePatcher.tryPatch(
                        StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, hostLoader, raw);
                assertNotNull(streamFirst, "Streaming patch failed on " + version);
                assertEquals(EXPECTED_BRIDGE_CALLS, countBridgeCalls(streamFirst), "Bridge calls in " + version);
                assertNull(
                        StreamingXmlDeserializePatcher.tryPatch(
                                StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, hostLoader, streamFirst),
                        "Streaming patch must be idempotent on " + version);

                final byte[] streamThenGc = DeserializeGcElisionPatcher.tryPatch(
                        DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME, hostLoader, streamFirst);
                assertNotNull(streamThenGc, "GC elision after streaming failed on " + version);
                assertEquals(0, countGcCalls(streamThenGc), "GC calls after order 1 in " + version);
                assertEquals(EXPECTED_BRIDGE_CALLS, countBridgeCalls(streamThenGc), "Bridge calls order 1 " + version);
                assertNull(StreamingXmlDeserializePatcher.tryPatch(
                        StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, hostLoader, streamThenGc));
                assertNull(DeserializeGcElisionPatcher.tryPatch(
                        DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME, hostLoader, streamThenGc));

                // Order 2: DeserializeGcElisionPatcher -> StreamingXmlDeserializePatcher.
                final byte[] gcFirst = DeserializeGcElisionPatcher.tryPatch(
                        DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME, hostLoader, raw);
                assertNotNull(gcFirst, "GC elision failed on " + version);
                final byte[] gcThenStream = StreamingXmlDeserializePatcher.tryPatch(
                        StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, hostLoader, gcFirst);
                assertNotNull(gcThenStream, "Streaming after GC elision failed on " + version);
                assertEquals(0, countGcCalls(gcThenStream), "GC calls after order 2 in " + version);
                assertEquals(EXPECTED_BRIDGE_CALLS, countBridgeCalls(gcThenStream), "Bridge calls order 2 " + version);
                assertNull(StreamingXmlDeserializePatcher.tryPatch(
                        StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, hostLoader, gcThenStream));
                assertNull(DeserializeGcElisionPatcher.tryPatch(
                        DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME, hostLoader, gcThenStream));
            }
        }
    }

    @Test
    void patcherFailsClosedOnUnrelatedOrMismatchedClasses() {
        final byte[] minimal = buildMinimalClass("com/example/Unrelated");
        assertNull(StreamingXmlDeserializePatcher.tryPatch("com/example/Unrelated", null, minimal));
        assertNull(StreamingXmlDeserializePatcher.tryPatch(
                StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, null, minimal));
        assertNull(StreamingXmlDeserializePatcher.tryPatch(
                StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, null, null));
    }

    @Test
    void streamingDeserializesFullGraphWithSharedCyclesArraysCollectionsAndHybridFallback() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);
        final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!-- leading comment -->\n"
                + "<?version SerializeFormatVersion:2?>\n"
                + "<?import " + ModelNode.class.getName() + "?>\n"
                + "<?import " + BaseNode.class.getName() + "?>\n"
                + "<?import " + CustomPayload.class.getName() + "?>\n"
                + "<?import " + PostProcessNode.class.getName() + "?>\n"
                + "<?import " + SampleMode.class.getName() + "?>\n"
                + "<root fileFormatVersion=\"50304\">\n"
                + "  <shared>\n"
                + "    <ModelNode xs.id=\"n1\">\n"
                + "      <s xs.n=\"label\">alpha &lt;1&gt; &amp; &quot;q&quot; &apos;a&apos; &#65; &#x3042; &#x1F600;<![CDATA[ <raw>&tag ]]></s>\n"
                + "      <ModelNode xs.n=\"peer\" xs.ref=\"n2\"/>\n"
                + "    </ModelNode>\n"
                + "    <ModelNode xs.id=\"n2\">\n"
                + "      <s xs.n=\"label\">beta</s>\n"
                + "      <ModelNode xs.n=\"peer\" xs.ref=\"n1\"/>\n"
                + "    </ModelNode>\n"
                + "    <CustomPayload xs.id=\"c1\" attr=\"hello &amp; world\">\n"
                + "      <nested k=\"v\"><!-- inner comment -->body<![CDATA[ !raw! ]]></nested>\n"
                + "    </CustomPayload>\n"
                + "  </shared>\n"
                + "  <main>\n"
                + "    <ModelNode>\n"
                + "      <BaseNode xs.n=\"super\">\n"
                + "        <i xs.n=\"baseId\">77</i>\n"
                + "      </BaseNode>\n"
                + "      <s xs.n=\"label\">root-node</s>\n"
                + "      <i xs.n=\"ignoredUnknownProp\">999</i>\n"
                + "      <ModelNode xs.n=\"peer\" xs.ref=\"n1\"/>\n"
                + "      <CustomPayload xs.n=\"custom\" xs.ref=\"c1\"/>\n"
                + "      <PostProcessNode xs.n=\"postNode\" tag=\"pp-attr\">\n"
                + "        <s xs.n=\"value\">pp-val</s>\n"
                + "      </PostProcessNode>\n"
                + "      <SampleMode xs.n=\"mode\" v=\"BETA\"/>\n"
                + "      <float-array xs.n=\"floats\" count=\"6\">0.0 -0.0 1.5 -3.25 1.4E-45 NaN</float-array>\n"
                + "      <float-array xs.n=\"emptyFloats\" count=\"0\"/>\n"
                + "      <int-array xs.n=\"ints\" count=\"4\">-2147483648 -1 0 2147483647</int-array>\n"
                + "      <array_list xs.n=\"list\" count=\"2\">\n"
                + "        <s xs.id=\"inlineS\">first</s>\n"
                + "        <s xs.ref=\"inlineS\"/>\n"
                + "      </array_list>\n"
                + "      <carray_list xs.n=\"clist\" count=\"2\">\n"
                + "        <i>10</i>\n"
                + "        <i>20</i>\n"
                + "      </carray_list>\n"
                + "      <hash_map xs.n=\"strMap\" count=\"2\" keyType=\"string\">\n"
                + "        <i xs.n=\"one\">1</i>\n"
                + "        <null xs.n=\"empty\"/>\n"
                + "      </hash_map>\n"
                + "      <linked_map xs.n=\"objMap\" count=\"1\">\n"
                + "        <entry>\n"
                + "          <ModelNode xs.n=\"key\" xs.ref=\"n2\"/>\n"
                + "          <s xs.n=\"value\">mapped-beta</s>\n"
                + "        </entry>\n"
                + "      </linked_map>\n"
                + "      <linked_set xs.n=\"set\" count=\"2\">\n"
                + "        <s>s1</s>\n"
                + "        <s>s2</s>\n"
                + "      </linked_set>\n"
                + "      <array xs.n=\"nodeArray\" count=\"2\" type=\"ModelNode\">\n"
                + "        <ModelNode xs.ref=\"n1\"/>\n"
                + "        <null/>\n"
                + "      </array>\n"
                + "    </ModelNode>\n"
                + "  </main>\n"
                + "</root>";

        final Object rawResult = StreamingXmlDeserializeBridge.tryDeserialize(
                xml.getBytes(StandardCharsets.UTF_8),
                env.newArchiveReader(),
                new HashMap<>(),
                APP_VERSION_CURRENT,
                true);

        assertTrue(rawResult instanceof ModelNode, "Expected ModelNode, got: " + rawResult);
        final ModelNode root = (ModelNode) rawResult;

        assertEquals(77, root.baseId);
        assertEquals("root-node", root.label);
        assertEquals(SampleMode.BETA, root.mode);

        // Verify <shared> forward and cyclic references plus entity/CDATA/UTF-8 unescaping.
        assertNotNull(root.peer);
        assertEquals("alpha <1> & \"q\" 'a' A \u3042 \uD83D\uDE00 <raw>&tag ", root.peer.label);
        assertNotNull(root.peer.peer);
        assertEquals("beta", root.peer.peer.label);
        assertSame(root.peer, root.peer.peer.peer, "Cyclic <shared> reference must preserve identity");

        // Verify float[] bit-exact parity and int[] edge values.
        assertEquals(6, root.floats.length);
        assertEquals(Float.floatToRawIntBits(0.0f), Float.floatToRawIntBits(root.floats[0]));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(root.floats[1]));
        assertEquals(Float.floatToRawIntBits(1.5f), Float.floatToRawIntBits(root.floats[2]));
        assertEquals(Float.floatToRawIntBits(-3.25f), Float.floatToRawIntBits(root.floats[3]));
        assertEquals(Float.floatToRawIntBits(Float.MIN_VALUE), Float.floatToRawIntBits(root.floats[4]));
        assertTrue(Float.isNaN(root.floats[5]));
        assertEquals(0, root.emptyFloats.length);
        assertArrayEquals(new int[] {Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE}, root.ints);

        // Verify lists, inline xs.id/xs.ref, string-keyed and deferred object-keyed maps, sets, arrays.
        assertEquals(List.of("first", "first"), root.list);
        assertSame(root.list.get(0), root.list.get(1));
        assertEquals(List.of(10, 20), root.clist);
        assertEquals(1, root.strMap.get("one"));
        assertTrue(root.strMap.containsKey("empty"));
        assertNull(root.strMap.get("empty"));
        assertEquals("mapped-beta", root.objMap.get(root.peer.peer));
        assertEquals(new LinkedHashSet<>(List.of("s1", "s2")), root.set);
        assertEquals(2, root.nodeArray.length);
        assertSame(root.peer, root.nodeArray[0]);
        assertNull(root.nodeArray[1]);

        // Verify hybrid local JDOM materialization for CustomClassSerializer and IXmlSerializable_postProcess.
        assertNotNull(root.custom);
        assertEquals("hello & world", root.custom.attrValue);
        assertEquals("v:body !raw! ", root.custom.nestedSummary);
        assertNotNull(root.postNode);
        assertEquals("pp-val", root.postNode.value);
        assertEquals("pp-attr", root.postNode.postProcessedTag);

        // Verify PI version was recorded on XmlReader.
        assertEquals(Integer.valueOf(2), env.lastVersionFor("SerializeFormatVersion"));
    }

    @Test
    void failsClosedToUnhandledOnNewerVersionUnsupportedXmlOrMalformedInput() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);
        final Object reader = env.newArchiveReader();

        final String newerVersionXml =
                "<root fileFormatVersion=\"50305\"><shared/><main><s xs.n=\"x\">ok</s></main></root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        newerVersionXml.getBytes(StandardCharsets.UTF_8),
                        reader,
                        new HashMap<>(),
                        APP_VERSION_OLD,
                        true));

        final String nonUtf8Xml =
                "<?xml version=\"1.0\" encoding=\"Shift_JIS\"?><root><shared/><main><s>x</s></main></root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        nonUtf8Xml.getBytes(StandardCharsets.UTF_8), reader, new HashMap<>(), -1, false));

        final String doctypeXml = "<!DOCTYPE root><root><shared/><main><s>x</s></main></root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        doctypeXml.getBytes(StandardCharsets.UTF_8), reader, new HashMap<>(), -1, false));

        final String unknownEntityXml = "<root><shared/><main><s>hello &nbsp; world</s></main></root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        unknownEntityXml.getBytes(StandardCharsets.UTF_8), reader, new HashMap<>(), -1, false));

        final String unresolvedRefXml = "<root><shared/><main><s xs.ref=\"missing\"/></main></root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        unresolvedRefXml.getBytes(StandardCharsets.UTF_8), reader, new HashMap<>(), -1, false));

        final String exportTokenXml = "<root><shared/><main><bool-array count=\"1\">@b0</bool-array></main></root>";
        RuntimeExportScope.enter(null);
        try {
            RuntimeExportScope.storeBooleanArray(new boolean[] {true});
            assertSame(
                    StreamingXmlDeserializeBridge.UNHANDLED,
                    StreamingXmlDeserializeBridge.tryDeserialize(
                            exportTokenXml.getBytes(StandardCharsets.UTF_8), reader, new HashMap<>(), -1, false));
        } finally {
            RuntimeExportScope.exit();
        }
    }

    @Test
    void patchedSyntheticUUSerializeUsesFastPathAndFallsBackOnUnhandled() throws Exception {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);
        final byte[] syntheticUU = buildSyntheticUUSerialize();
        final byte[] patched = StreamingXmlDeserializePatcher.tryPatch(
                StreamingXmlDeserializePatcher.TARGET_INTERNAL_NAME, env.loader, syntheticUU);
        assertNotNull(patched);

        final Class<?> uuClass = env.defineClass("com.live2d.serialize.UUSerialize", patched);
        final Object uuInstance = uuClass.getDeclaredConstructor().newInstance();
        final Method deserializeExe = uuClass.getDeclaredMethod(
                DESERIALIZE_EXE, env.archiveReaderClass, HashMap.class, int.class, boolean.class);
        deserializeExe.setAccessible(true);

        final String handledXml = "<root><shared/><main><s>fast-path-ok</s></main></root>";
        final Object fastResult = deserializeExe.invoke(
                uuInstance,
                env.newArchiveReaderWithBytes(handledXml.getBytes(StandardCharsets.UTF_8)),
                new HashMap<>(),
                -1,
                false);
        assertEquals("fast-path-ok", fastResult);
        assertEquals(0, env.fallbackParserCallCount(), "Native JDOM parser must not run on fast path");

        final String fallbackXml = "<!DOCTYPE root><root><shared/><main><s>x</s></main></root>";
        final Object fallbackResult = deserializeExe.invoke(
                uuInstance,
                env.newArchiveReaderWithBytes(fallbackXml.getBytes(StandardCharsets.UTF_8)),
                new HashMap<>(),
                -1,
                false);
        assertEquals("FALLBACK_DOC_RESULT", fallbackResult);
        assertEquals(1, env.fallbackParserCallCount(), "Native JDOM parser must run when bridge returns UNHANDLED");
    }

    @Test
    void fastUuidParserMatchesJdkUuidAcrossCanonicalAndNonCanonicalInputs() {
        final String[] samples = {
            "12345678-9abc-def0-1234-56789abcdef0",
            "A1B2C3D4-E5F6-7890-ABCD-EF0123456789",
            "00000000-0000-0000-0000-000000000000",
            "ffffffff-ffff-ffff-ffff-ffffffffffff",
            "1-2-3-4-5"
        };
        for (final String sample : samples) {
            assertEquals(UUID.fromString(sample), Utf8XmlPullScanner.parseUuidFast(sample), "Mismatch for " + sample);
        }
        assertThrows(IllegalArgumentException.class, () -> Utf8XmlPullScanner.parseUuidFast("not-a-uuid"));
        assertThrows(
                IllegalArgumentException.class,
                () -> Utf8XmlPullScanner.parseUuidFast("12345678-9abc-def0-1234-56789abcdefg"));
    }

    @Test
    void fastPathsCustomValueTypesWithZeroJdomAndFallsBackOnEdgeCases() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);
        assertNotNull(binding.customClassSerializerType);
        assertNotNull(binding.guidType);
        assertNotNull(binding.floatColorType);
        assertNotNull(binding.affineType);
        assertNotNull(binding.sizeType);
        assertNotNull(binding.idType);

        env.resetJdomElementCount();
        final String fastXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<?import " + CustomFastHolder.class.getName() + "?>\n"
                + "<?import com.live2d.type.CFormGuid?>\n"
                + "<?import com.live2d.type.NoUuidCtorGuid?>\n"
                + "<?import com.live2d.type.CFloatColor?>\n"
                + "<?import com.live2d.type.CAffine?>\n"
                + "<?import com.live2d.type.CSize?>\n"
                + "<?import com.live2d.graphics.filter.id.FilterValueId?>\n"
                + "<?import com.live2d.cubism.doc.model.id.CDrawableId?>\n"
                + "<root>\n"
                + "  <shared>\n"
                + "    <CFormGuid xs.id=\"g1\" uuid=\"12345678-9abc-def0-1234-56789abcdef0\" note=\"form-1\"/>\n"
                + "    <NoUuidCtorGuid xs.id=\"g2\" uuid=\"A1B2C3D4-E5F6-7890-ABCD-EF0123456789\" note=\"form-2\"/>\n"
                + "    <CFloatColor xs.id=\"fc1\" red=\"0.25\" green=\"0.5\" blue=\"0.75\" alpha=\"0.125\"/>\n"
                + "    <CFloatColor xs.id=\"fcDefault\" red=\"0.5\"/>\n"
                + "    <CAffine xs.id=\"af1\" m00=\"2.0\" m01=\"0.5\" m02=\"10.0\" m10=\"-0.5\" m11=\"3.0\" m12=\"-20.0\"/>\n"
                + "    <CSize xs.id=\"sz1\" width=\"292\" height=\"242\"/>\n"
                + "    <FilterValueId xs.id=\"id1\" idstr=\"fv_blur_radius\"/>\n"
                + "    <CDrawableId xs.id=\"id2\" idstr=\"ArtMesh12\"/>\n"
                + "  </shared>\n"
                + "  <main>\n"
                + "    <CustomFastHolder>\n"
                + "      <CFormGuid xs.n=\"sharedGuid\" xs.ref=\"g1\"/>\n"
                + "      <CFormGuid xs.n=\"sharedGuidAgain\" xs.ref=\"g1\"/>\n"
                + "      <NoUuidCtorGuid xs.n=\"sharedNoCtorGuid\" xs.ref=\"g2\"/>\n"
                + "      <CFormGuid xs.n=\"inlineGuid\" uuid=\"00000000-0000-0000-0000-000000000001\" note=\"inline\"/>\n"
                + "      <CFloatColor xs.n=\"sharedColor\" xs.ref=\"fc1\"/>\n"
                + "      <CFloatColor xs.n=\"defaultColor\" xs.ref=\"fcDefault\"/>\n"
                + "      <CFloatColor xs.n=\"inlineColor\" red=\"0.1\" green=\"0.2\" blue=\"0.3\" alpha=\"0.4\"/>\n"
                + "      <CAffine xs.n=\"sharedAffine\" xs.ref=\"af1\"/>\n"
                + "      <CAffine xs.n=\"inlineAffine\" m00=\"1.0\" m01=\"0.0\" m02=\"5.0\" m10=\"0.0\" m11=\"1.0\" m12=\"-5.0\"/>\n"
                + "      <CSize xs.n=\"sharedSize\" xs.ref=\"sz1\"/>\n"
                + "      <CSize xs.n=\"inlineSize\" width=\"1024\" height=\"768\"/>\n"
                + "      <FilterValueId xs.n=\"sharedFilterId\" xs.ref=\"id1\"/>\n"
                + "      <CDrawableId xs.n=\"sharedDrawableId\" xs.ref=\"id2\"/>\n"
                + "      <CDrawableId xs.n=\"inlineDrawableId\" idstr=\"InlineMesh\"/>\n"
                + "    </CustomFastHolder>\n"
                + "  </main>\n"
                + "</root>";

        final Object raw = StreamingXmlDeserializeBridge.tryDeserialize(
                fastXml.getBytes(StandardCharsets.UTF_8), env.newArchiveReader(), new HashMap<>(), -1, false);
        assertTrue(raw instanceof CustomFastHolder, "Expected CustomFastHolder, got: " + raw);
        final CustomFastHolder h = (CustomFastHolder) raw;

        assertEquals(0, env.jdomElementCount(), "Zero JDOM elements should be allocated on custom value fast path");
        assertSame(h.sharedGuid, h.sharedGuidAgain);
        assertEquals("12345678-9abc-def0-1234-56789abcdef0", invokeStringGetter(h.sharedGuid, "getUuidString"));
        assertEquals("form-1", invokeStringGetter(h.sharedGuid, "getDebug_string"));
        assertEquals("a1b2c3d4-e5f6-7890-abcd-ef0123456789", invokeStringGetter(h.sharedNoCtorGuid, "getUuidString"));
        assertEquals("form-2", invokeStringGetter(h.sharedNoCtorGuid, "getDebug_string"));
        assertEquals("00000000-0000-0000-0000-000000000001", invokeStringGetter(h.inlineGuid, "getUuidString"));
        assertEquals("inline", invokeStringGetter(h.inlineGuid, "getDebug_string"));

        assertFloatColor(h.sharedColor, 0.25f, 0.5f, 0.75f, 0.125f);
        assertFloatColor(h.defaultColor, 0.5f, 1.0f, 1.0f, 1.0f);
        assertFloatColor(h.inlineColor, 0.1f, 0.2f, 0.3f, 0.4f);

        final AffineTransform sharedAt = (AffineTransform) h.sharedAffine;
        assertEquals(2.0d, sharedAt.getScaleX());
        assertEquals(-0.5d, sharedAt.getShearY());
        assertEquals(0.5d, sharedAt.getShearX());
        assertEquals(3.0d, sharedAt.getScaleY());
        assertEquals(10.0d, sharedAt.getTranslateX());
        assertEquals(-20.0d, sharedAt.getTranslateY());

        final AffineTransform inlineAt = (AffineTransform) h.inlineAffine;
        assertEquals(5.0d, inlineAt.getTranslateX());
        assertEquals(-5.0d, inlineAt.getTranslateY());

        assertEquals(292, invokeIntGetter(h.sharedSize, "getWidth"));
        assertEquals(242, invokeIntGetter(h.sharedSize, "getHeight"));
        assertEquals(1024, invokeIntGetter(h.inlineSize, "getWidth"));
        assertEquals(768, invokeIntGetter(h.inlineSize, "getHeight"));

        assertEquals("fv_blur_radius", invokeStringGetter(h.sharedFilterId, "getIdString"));
        assertEquals("ArtMesh12", invokeStringGetter(h.sharedDrawableId, "getIdString"));
        assertEquals("InlineMesh", invokeStringGetter(h.inlineDrawableId, "getIdString"));

        // Verify fallback to JDOM for version < 1 CFloatColor, non-empty CSize, and Guid missing note.
        env.resetJdomElementCount();
        final String fallbackXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<?version CFloatColor:0?>\n"
                + "<?import " + CustomFastHolder.class.getName() + "?>\n"
                + "<?import com.live2d.type.CFloatColor?>\n"
                + "<?import com.live2d.type.CSize?>\n"
                + "<root>\n"
                + "  <shared/>\n"
                + "  <main>\n"
                + "    <CustomFastHolder>\n"
                + "      <CFloatColor xs.n=\"inlineColor\" red=\"0.2\" green=\"0.3\" blue=\"0.4\" alpha=\"0.5\"/>\n"
                + "      <CSize xs.n=\"inlineSize\" width=\"64\" height=\"32\"></CSize>\n"
                + "    </CustomFastHolder>\n"
                + "  </main>\n"
                + "</root>";
        final Object fallbackRaw = StreamingXmlDeserializeBridge.tryDeserialize(
                fallbackXml.getBytes(StandardCharsets.UTF_8), env.newArchiveReader(), new HashMap<>(), -1, false);
        assertTrue(fallbackRaw instanceof CustomFastHolder);
        final CustomFastHolder fh = (CustomFastHolder) fallbackRaw;
        assertTrue(env.jdomElementCount() >= 2, "Version < 1 CFloatColor and non-empty CSize must fall back to JDOM");
        assertFloatColor(fh.inlineColor, 1.0f, 1.0f, 1.0f, 1.0f);
        assertEquals(64, invokeIntGetter(fh.inlineSize, "getWidth"));
        assertEquals(32, invokeIntGetter(fh.inlineSize, "getHeight"));
    }

    @Test
    void defersJdomMaterializationInSharedPass1ForCustomAndPostProcessEntries() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        env.resetJdomElementCount();
        final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<?import " + DeferredSharedHolder.class.getName() + "?>\n"
                + "<?import " + CustomPayload.class.getName() + "?>\n"
                + "<?import com.live2d.test.DeferredPostProcessNode?>\n"
                + "<root>\n"
                + "  <shared>\n"
                + "    <DeferredPostProcessNode xs.id=\"pp1\" tag=\"deferred-tag\">\n"
                + "      <s xs.n=\"value\">pp-body</s>\n"
                + "    </DeferredPostProcessNode>\n"
                + "    <CustomPayload xs.id=\"c1\" attr=\"deferred-custom\">\n"
                + "      <nested k=\"nk\">nv</nested>\n"
                + "    </CustomPayload>\n"
                + "  </shared>\n"
                + "  <main>\n"
                + "    <DeferredSharedHolder>\n"
                + "      <DeferredPostProcessNode xs.n=\"ppA\" xs.ref=\"pp1\"/>\n"
                + "      <DeferredPostProcessNode xs.n=\"ppB\" xs.ref=\"pp1\"/>\n"
                + "      <CustomPayload xs.n=\"customA\" xs.ref=\"c1\"/>\n"
                + "      <CustomPayload xs.n=\"customB\" xs.ref=\"c1\"/>\n"
                + "    </DeferredSharedHolder>\n"
                + "  </main>\n"
                + "</root>";

        final Object raw = StreamingXmlDeserializeBridge.tryDeserialize(
                xml.getBytes(StandardCharsets.UTF_8), env.newArchiveReader(), new HashMap<>(), -1, false);
        assertTrue(raw instanceof DeferredSharedHolder, "Expected DeferredSharedHolder, got: " + raw);
        final DeferredSharedHolder h = (DeferredSharedHolder) raw;
        assertSame(h.ppA, h.ppB);
        assertSame(h.customA, h.customB);
        assertEquals(
                0,
                invokeIntGetter(h.ppA, "getJdomCountAtConstruct"),
                "Pass 1 must not materialize JDOM before creating ClassSerializer + postProcess instance");
        assertEquals("pp-body", invokeStringGetter(h.ppA, "getValue"));
        assertEquals("deferred-tag", invokeStringGetter(h.ppA, "getPostProcessedTag"));
        assertEquals("deferred-custom", h.customA.attrValue);
        assertEquals("nk:nv", h.customA.nestedSummary);
        assertTrue(env.jdomElementCount() > 0, "Pass 2 must materialize deferred JDOM subtrees on demand");
    }

    @Test
    void drainsDeferredFloatBatchesBeforeHostCallbacksAndKotlinSetters() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        final int tailCount = 128;
        final int pooledCount = 8_200;
        final String tailFloatText = buildFloatSequence(tailCount, 1.25f);
        final String pooledFloatText = buildFloatSequence(pooledCount, 10.5f);
        final String afterSharedFloatText = buildFloatSequence(tailCount, 50.25f);
        final String childFloatText = buildFloatSequence(tailCount, 200.5f);
        final String kotlinSetterFloatText = buildFloatSequence(tailCount, 300.25f);
        final String kotlinFallbackFloatText = buildFloatSequence(tailCount, 400.75f);
        final String kotlinFieldFloatText = buildFloatSequence(tailCount, 500.5f);

        // Register KMutableProperty1 proxies for KotlinSetterFloatHolder:
        // 1. kotlinSetterFloats -> Java setter method (invokesHostSetter == true)
        // 2. kotlinFallbackFloats -> Kotlin reflection fallback (invokesHostSetter == true)
        // 3. kotlinDirectFieldFloats -> direct backing field (invokesHostSetter == false)
        final Object propJavaSetter = env.newKotlinMutablePropertyProxy(null);
        final Method javaSetterMethod =
                KotlinSetterFloatHolder.class.getDeclaredMethod("setKotlinSetterFloats", float[].class);
        env.registerKotlinSetter(propJavaSetter, javaSetterMethod);
        env.registerClassKotlinProperty("KotlinSetterFloatHolder.kotlinSetterFloats", propJavaSetter, true);

        final Object propFallback = env.newKotlinMutablePropertyProxy((target, value) -> {
            final KotlinSetterFloatHolder holder = (KotlinSetterFloatHolder) target;
            final float[] arr = (float[]) value;
            holder.fallbackObservedFirst = arr[0];
            holder.fallbackObservedLast = arr[arr.length - 1];
            holder.kotlinFallbackFloats = arr;
        });
        env.registerClassKotlinProperty("KotlinSetterFloatHolder.kotlinFallbackFloats", propFallback, false);

        final Object propDirectField = env.newKotlinMutablePropertyProxy(null);
        final Field directField = KotlinSetterFloatHolder.class.getDeclaredField("kotlinDirectFieldFloats");
        env.registerKotlinField(propDirectField, directField);
        env.registerClassKotlinProperty("KotlinSetterFloatHolder.kotlinDirectFieldFloats", propDirectField, true);

        final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<?import " + DeferredFloatGraphRoot.class.getName() + "?>\n"
                + "<?import " + KotlinSetterFloatHolder.class.getName() + "?>\n"
                + "<?import com.live2d.test.SharedEagerFloatCallbackNode?>\n"
                + "<?import com.live2d.test.SharedDeferredFloatCallbackNode?>\n"
                + "<?import com.live2d.test.MainLocalJdomFloatNode?>\n"
                + "<?import com.live2d.test.SuperFloatBase?>\n"
                + "<?import com.live2d.test.SuperFloatChild?>\n"
                + "<root>\n"
                + "  <shared>\n"
                + "    <float-array xs.id=\"sfPooled\" count=\"" + pooledCount + "\">" + pooledFloatText
                + "</float-array>\n"
                + "    <float-array xs.id=\"sfTail\" count=\"" + tailCount + "\">" + tailFloatText + "</float-array>\n"
                + "    <SharedEagerFloatCallbackNode xs.id=\"eagerCb\" createRef=\"sfTail\" createPooledRef=\"sfPooled\" setupRef=\"sfAfter\"/>\n"
                + "    <SharedDeferredFloatCallbackNode xs.id=\"deferCb\" setupRef=\"sfAfter\" postRef=\"sfPooled\"/>\n"
                + "    <float-array xs.id=\"sfAfter\" count=\"" + tailCount + "\">" + afterSharedFloatText
                + "</float-array>\n"
                + "  </shared>\n"
                + "  <main>\n"
                + "    <DeferredFloatGraphRoot>\n"
                + "      <SharedEagerFloatCallbackNode xs.n=\"eagerShared\" xs.ref=\"eagerCb\"/>\n"
                + "      <SharedDeferredFloatCallbackNode xs.n=\"deferredShared\" xs.ref=\"deferCb\"/>\n"
                + "      <float-array xs.n=\"mainDirectFloats\" count=\"" + tailCount + "\">" + tailFloatText
                + "</float-array>\n"
                + "      <MainLocalJdomFloatNode xs.n=\"localJdom\" refId=\"sfAfter\"/>\n"
                + "      <SuperFloatChild xs.n=\"superChild\">\n"
                + "        <float-array xs.n=\"childFloats\" count=\"" + tailCount + "\">" + childFloatText
                + "</float-array>\n"
                + "        <SuperFloatBase xs.n=\"super\" refId=\"sfAfter\"/>\n"
                + "      </SuperFloatChild>\n"
                + "      <KotlinSetterFloatHolder xs.n=\"kotlinHolder\">\n"
                + "        <float-array xs.n=\"kotlinSetterFloats\" count=\"" + tailCount + "\">"
                + kotlinSetterFloatText + "</float-array>\n"
                + "        <float-array xs.n=\"kotlinFallbackFloats\" count=\"" + tailCount + "\">"
                + kotlinFallbackFloatText + "</float-array>\n"
                + "        <float-array xs.n=\"kotlinDirectFieldFloats\" count=\"" + tailCount + "\">"
                + kotlinFieldFloatText + "</float-array>\n"
                + "      </KotlinSetterFloatHolder>\n"
                + "    </DeferredFloatGraphRoot>\n"
                + "  </main>\n"
                + "</root>";

        final Object raw = StreamingXmlDeserializeBridge.tryDeserialize(
                xml.getBytes(StandardCharsets.UTF_8), env.newArchiveReader(), new HashMap<>(), -1, false);
        assertTrue(raw instanceof DeferredFloatGraphRoot, "Expected DeferredFloatGraphRoot, got: " + raw);
        final DeferredFloatGraphRoot root = (DeferredFloatGraphRoot) raw;

        // 1. Shared Pass 1 createInstance + Pass 2 setupInstance & onDeserialized (eager JDOM).
        assertNotNull(root.eagerShared);
        assertEquals(1.25f, invokeFloatGetter(root.eagerShared, "getCreateObservedFirst"));
        assertEquals(1.25f + (tailCount - 1), invokeFloatGetter(root.eagerShared, "getCreateObservedLast"));
        assertEquals(10.5f, invokeFloatGetter(root.eagerShared, "getCreatePooledFirst"));
        assertEquals(10.5f + (pooledCount - 1), invokeFloatGetter(root.eagerShared, "getCreatePooledLast"));
        assertEquals(50.25f, invokeFloatGetter(root.eagerShared, "getSetupObservedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.eagerShared, "getSetupObservedLast"));
        assertEquals(50.25f, invokeFloatGetter(root.eagerShared, "getPostObservedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.eagerShared, "getPostObservedLast"));

        // 2. Shared Pass 2 setupInstance & onDeserialized (deferred JDOM).
        assertNotNull(root.deferredShared);
        assertEquals(50.25f, invokeFloatGetter(root.deferredShared, "getSetupObservedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.deferredShared, "getSetupObservedLast"));
        assertEquals(10.5f, invokeFloatGetter(root.deferredShared, "getPostObservedFirst"));
        assertEquals(10.5f + (pooledCount - 1), invokeFloatGetter(root.deferredShared, "getPostObservedLast"));

        // 3. Main-section deserializeViaLocalJdom (createInstance, setupInstance, onDeserialized).
        assertNotNull(root.localJdom);
        assertEquals(50.25f, invokeFloatGetter(root.localJdom, "getSetupObservedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.localJdom, "getSetupObservedLast"));
        assertEquals(50.25f, invokeFloatGetter(root.localJdom, "getPostObservedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.localJdom, "getPostObservedLast"));

        // 4. <super> JDOM fallback inspecting both child's inline deferred float[] and shared float[].
        assertNotNull(root.superChild);
        assertEquals(200.5f, invokeFloatGetter(root.superChild, "getSuperObservedChildFirst"));
        assertEquals(200.5f + (tailCount - 1), invokeFloatGetter(root.superChild, "getSuperObservedChildLast"));
        assertEquals(50.25f, invokeFloatGetter(root.superChild, "getSuperObservedSharedFirst"));
        assertEquals(50.25f + (tailCount - 1), invokeFloatGetter(root.superChild, "getSuperObservedSharedLast"));

        // 5. Kotlin KMutableProperty1 setters (Java setter, Kotlin reflection fallback, and direct field).
        assertNotNull(root.kotlinHolder);
        assertEquals(300.25f, root.kotlinHolder.setterObservedFirst);
        assertEquals(300.25f + (tailCount - 1), root.kotlinHolder.setterObservedLast);
        assertEquals(400.75f, root.kotlinHolder.fallbackObservedFirst);
        assertEquals(400.75f + (tailCount - 1), root.kotlinHolder.fallbackObservedLast);
        assertNotNull(root.kotlinHolder.kotlinDirectFieldFloats);
        assertEquals(500.5f, root.kotlinHolder.kotlinDirectFieldFloats[0]);
        assertEquals(500.5f + (tailCount - 1), root.kotlinHolder.kotlinDirectFieldFloats[tailCount - 1]);

        // 6. Bulk backing-field float[] on root still populated.
        assertNotNull(root.mainDirectFloats);
        assertEquals(1.25f, root.mainDirectFloats[0]);
        assertEquals(1.25f + (tailCount - 1), root.mainDirectFloats[tailCount - 1]);

        // 7. Malformed deferred float-array drained inside assignProperty must abort to UNHANDLED, not be swallowed.
        final String malformedFloatText = buildFloatSequence(tailCount - 1, 1.0f) + " not-a-float";
        final String malformedXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<?import " + KotlinSetterFloatHolder.class.getName() + "?>\n"
                + "<root>\n"
                + "  <shared/>\n"
                + "  <main>\n"
                + "    <KotlinSetterFloatHolder>\n"
                + "      <float-array xs.n=\"kotlinSetterFloats\" count=\"" + tailCount + "\">"
                + malformedFloatText + "</float-array>\n"
                + "    </KotlinSetterFloatHolder>\n"
                + "  </main>\n"
                + "</root>";
        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        malformedXml.getBytes(StandardCharsets.UTF_8),
                        env.newArchiveReader(),
                        new HashMap<>(),
                        -1,
                        false),
                "Malformed deferred float-array drained inside assignProperty must fail closed to UNHANDLED");
    }

    @Test
    void skipsDrainForInterleavedOrdinarySettersAndDispatchesSmallerBatchesEarly() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        final Object propLabel = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(propLabel, OrdinarySetterNode.class.getDeclaredMethod("setLabel", String.class));
        env.registerClassKotlinProperty("OrdinarySetterNode.label", propLabel, true);

        final Object propCount = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(propCount, OrdinarySetterNode.class.getDeclaredMethod("setCount", int.class));
        env.registerClassKotlinProperty("OrdinarySetterNode.count", propCount, true);

        final Object propEnabled = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(propEnabled, OrdinarySetterNode.class.getDeclaredMethod("setEnabled", boolean.class));
        env.registerClassKotlinProperty("OrdinarySetterNode.enabled", propEnabled, true);

        final Object propMode = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(propMode, OrdinarySetterNode.class.getDeclaredMethod("setMode", SampleMode.class));
        env.registerClassKotlinProperty("OrdinarySetterNode.mode", propMode, true);

        final int arrayCount = 18;
        final int floatsPerArray = 128;
        final StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<?import ")
                .append(ScopedInterleavedRoot.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(OrdinarySetterNode.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(CustomPayload.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(SampleMode.class.getName())
                .append("?>\n")
                .append("<root>\n")
                .append("  <shared/>\n")
                .append("  <main>\n")
                .append("    <ScopedInterleavedRoot>\n")
                .append("      <array_list xs.n=\"items\" count=\"")
                .append(arrayCount + 2)
                .append("\">\n");
        for (int i = 0; i < arrayCount; i++) {
            xml.append("        <float-array count=\"")
                    .append(floatsPerArray)
                    .append("\">")
                    .append(buildFloatSequence(floatsPerArray, (i + 1) * 10.0f))
                    .append("</float-array>\n");
            if (i == 5) {
                xml.append("        <OrdinarySetterNode>\n")
                        .append("          <s xs.n=\"label\">interleaved-label</s>\n")
                        .append("          <i xs.n=\"count\">42</i>\n")
                        .append("          <b xs.n=\"enabled\">true</b>\n")
                        .append("          <SampleMode xs.n=\"mode\" v=\"BETA\"/>\n")
                        .append("        </OrdinarySetterNode>\n");
            } else if (i == 12) {
                xml.append("        <CustomPayload attr=\"no-ref\">\n")
                        .append("          <nested k=\"k\">v</nested>\n")
                        .append("        </CustomPayload>\n");
            }
        }
        xml.append("      </array_list>\n")
                .append("    </ScopedInterleavedRoot>\n")
                .append("  </main>\n")
                .append("</root>");

        final Object xmlReader =
                binding.newXmlReader.invokeExact(env.newArchiveReader(), new HashMap<String, Object>());
        final StreamingXmlDeserializeBridge.FloatBatchTelemetry telemetry =
                new StreamingXmlDeserializeBridge.FloatBatchTelemetry();
        final Object raw = StreamingXmlDeserializeBridge.deserializeWithReader(
                xml.toString().getBytes(StandardCharsets.UTF_8), xmlReader, binding, -1, telemetry);

        assertTrue(raw instanceof ScopedInterleavedRoot, "Expected ScopedInterleavedRoot, got: " + raw);
        final ScopedInterleavedRoot root = (ScopedInterleavedRoot) raw;
        assertEquals(arrayCount + 2, root.items.size());

        if (Runtime.getRuntime().availableProcessors() >= 2) {
            assertTrue(
                    telemetry.batchesSubmitted >= 1,
                    "Lowered thresholds (16 arrays / 2048 floats) must dispatch at least one batch early");
            assertTrue(telemetry.maxBatchSequence >= 2, "Expected at least two distinct batch sequences");
            assertEquals(
                    0,
                    telemetry.scopedAwaitCalls,
                    "Interleaved ordinary setters and ref-free local JDOM must not trigger any scoped drain");
            assertTrue(
                    telemetry.scopedAwaitSkipped >= 5,
                    "Expected 4 ordinary setters + 1 local JDOM to skip draining, got: "
                            + telemetry.scopedAwaitSkipped);
            assertTrue(
                    telemetry.finalDrainBatchesAwaited >= 1,
                    "Submitted batches must remain unblocked until final drain");
        }

        int floatIdx = 0;
        for (final Object item : root.items) {
            if (item instanceof float[] arr) {
                final float expectedStart = (floatIdx + 1) * 10.0f;
                assertEquals(floatsPerArray, arr.length);
                assertEquals(expectedStart, arr[0]);
                assertEquals(expectedStart + (floatsPerArray - 1), arr[floatsPerArray - 1]);
                floatIdx++;
            } else if (item instanceof OrdinarySetterNode node) {
                assertEquals("interleaved-label", node.label);
                assertEquals(42, node.count);
                assertTrue(node.enabled);
                assertEquals(SampleMode.BETA, node.mode);
                assertEquals(4, node.setterInvocationCount);
            } else if (item instanceof CustomPayload payload) {
                assertEquals("no-ref", payload.attrValue);
                assertEquals("k:v", payload.nestedSummary);
            }
        }
        assertEquals(arrayCount, floatIdx);
    }

    @Test
    void awaitsScopedDependencyForTaintedTargetNestedContainersAndTailOnlyBatch() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        final Object propTrigger = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(
                propTrigger, TaintedTargetSetterNode.class.getDeclaredMethod("setTriggerLabel", String.class));
        env.registerClassKotlinProperty("TaintedTargetSetterNode.triggerLabel", propTrigger, true);

        final Object propNested = env.newKotlinMutablePropertyProxy(null);
        env.registerKotlinSetter(
                propNested, NestedContainerSetterNode.class.getDeclaredMethod("setNestedSet", Object.class));
        env.registerClassKotlinProperty("NestedContainerSetterNode.nestedSet", propNested, true);

        final int backgroundArrays = 18;
        final int floatsPerArray = 128;
        final StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<?import ")
                .append(ScopedTaintRoot.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(TaintedTargetSetterNode.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(NestedContainerSetterNode.class.getName())
                .append("?>\n")
                .append("<?import java.lang.Object?>\n")
                .append("<root>\n")
                .append("  <shared/>\n")
                .append("  <main>\n")
                .append("    <ScopedTaintRoot>\n")
                .append("      <array_list xs.n=\"backgroundFloats\" count=\"")
                .append(backgroundArrays)
                .append("\">\n");
        for (int i = 0; i < backgroundArrays; i++) {
            xml.append("        <float-array count=\"")
                    .append(floatsPerArray)
                    .append("\">")
                    .append(buildFloatSequence(floatsPerArray, (i + 1) * 5.0f))
                    .append("</float-array>\n");
        }
        xml.append("      </array_list>\n")
                // TaintedTargetSetterNode: direct-field float[] lands in tail batch, then setter reads it.
                .append("      <TaintedTargetSetterNode xs.n=\"taintedTarget\">\n")
                .append("        <float-array xs.n=\"directFloats\" count=\"")
                .append(floatsPerArray)
                .append("\">")
                .append(buildFloatSequence(floatsPerArray, 700.25f))
                .append("</float-array>\n")
                .append("        <s xs.n=\"triggerLabel\">read-earlier-floats</s>\n")
                .append("      </TaintedTargetSetterNode>\n")
                // NestedContainerSetterNode: float[] nested inside Object[] -> ArrayList -> HashMap -> LinkedHashSet.
                .append("      <NestedContainerSetterNode xs.n=\"nestedTarget\">\n")
                .append("        <linked_set xs.n=\"nestedSet\" count=\"1\">\n")
                .append("          <hash_map count=\"1\" keyType=\"string\">\n")
                .append("            <array_list xs.n=\"bucket\" count=\"1\">\n")
                .append("              <array count=\"1\" type=\"Object\">\n")
                .append("                <float-array count=\"")
                .append(floatsPerArray)
                .append("\">")
                .append(buildFloatSequence(floatsPerArray, 900.5f))
                .append("</float-array>\n")
                .append("              </array>\n")
                .append("            </array_list>\n")
                .append("          </hash_map>\n")
                .append("        </linked_set>\n")
                .append("      </NestedContainerSetterNode>\n")
                .append("    </ScopedTaintRoot>\n")
                .append("  </main>\n")
                .append("</root>");

        final Object xmlReader =
                binding.newXmlReader.invokeExact(env.newArchiveReader(), new HashMap<String, Object>());
        final StreamingXmlDeserializeBridge.FloatBatchTelemetry telemetry =
                new StreamingXmlDeserializeBridge.FloatBatchTelemetry();
        final Object raw = StreamingXmlDeserializeBridge.deserializeWithReader(
                xml.toString().getBytes(StandardCharsets.UTF_8), xmlReader, binding, -1, telemetry);

        assertTrue(raw instanceof ScopedTaintRoot, "Expected ScopedTaintRoot, got: " + raw);
        final ScopedTaintRoot root = (ScopedTaintRoot) raw;

        assertNotNull(root.taintedTarget);
        assertEquals("read-earlier-floats", root.taintedTarget.triggerLabel);
        assertEquals(700.25f, root.taintedTarget.observedEarlierFirst);
        assertEquals(700.25f + (floatsPerArray - 1), root.taintedTarget.observedEarlierLast);

        assertNotNull(root.nestedTarget);
        assertEquals(900.5f, root.nestedTarget.observedNestedFirst);
        assertEquals(900.5f + (floatsPerArray - 1), root.nestedTarget.observedNestedLast);

        if (Runtime.getRuntime().availableProcessors() >= 2) {
            assertTrue(telemetry.batchesSubmitted >= 1, "Background arrays must submit at least one batch");
            assertEquals(
                    2,
                    telemetry.scopedAwaitCalls,
                    "Expected exactly two scoped awaits (tainted target + nested container)");
            assertEquals(
                    2,
                    telemetry.inlineTailRuns,
                    "On-demand awaits hitting pending tail batches should execute only those tail batches inline");
            assertTrue(
                    telemetry.finalDrainBatchesAwaited >= 1,
                    "Earlier submitted background batch must not be blocked by tail-batch on-demand awaits");
        }
    }

    @Test
    void localJdomWithXsRefAwaitsSharedFloatWithoutBlockingUnrelatedMainBatches() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        final int floatsPerArray = 128;
        final int mainArrays = 18;
        final StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<?import ")
                .append(ScopedLocalJdomRoot.class.getName())
                .append("?>\n")
                .append("<?import ")
                .append(CustomPayload.class.getName())
                .append("?>\n")
                .append("<?import com.live2d.test.XsRefLocalJdomNode?>\n")
                .append("<root>\n")
                .append("  <shared>\n")
                .append("    <float-array xs.id=\"sfRef\" count=\"")
                .append(floatsPerArray)
                .append("\">")
                .append(buildFloatSequence(floatsPerArray, 333.5f))
                .append("</float-array>\n")
                .append("  </shared>\n")
                .append("  <main>\n")
                .append("    <ScopedLocalJdomRoot>\n")
                .append("      <XsRefLocalJdomNode xs.n=\"xsRefNode\">\n")
                .append("        <float-array xs.ref=\"sfRef\"/>\n")
                .append("      </XsRefLocalJdomNode>\n")
                .append("      <array_list xs.n=\"mainFloats\" count=\"")
                .append(mainArrays)
                .append("\">\n");
        for (int i = 0; i < mainArrays; i++) {
            xml.append("        <float-array count=\"")
                    .append(floatsPerArray)
                    .append("\">")
                    .append(buildFloatSequence(floatsPerArray, (i + 1) * 2.0f))
                    .append("</float-array>\n");
        }
        xml.append("      </array_list>\n")
                .append("      <CustomPayload xs.n=\"plainLocalJdom\" attr=\"after-main\">\n")
                .append("        <nested k=\"p\">q</nested>\n")
                .append("      </CustomPayload>\n")
                .append("    </ScopedLocalJdomRoot>\n")
                .append("  </main>\n")
                .append("</root>");

        final Object xmlReader =
                binding.newXmlReader.invokeExact(env.newArchiveReader(), new HashMap<String, Object>());
        final StreamingXmlDeserializeBridge.FloatBatchTelemetry telemetry =
                new StreamingXmlDeserializeBridge.FloatBatchTelemetry();
        final Object raw = StreamingXmlDeserializeBridge.deserializeWithReader(
                xml.toString().getBytes(StandardCharsets.UTF_8), xmlReader, binding, -1, telemetry);

        assertTrue(raw instanceof ScopedLocalJdomRoot, "Expected ScopedLocalJdomRoot, got: " + raw);
        final ScopedLocalJdomRoot root = (ScopedLocalJdomRoot) raw;
        assertNotNull(root.xsRefNode);
        assertEquals(333.5f, invokeFloatGetter(root.xsRefNode, "getObservedFirst"));
        assertEquals(333.5f + (floatsPerArray - 1), invokeFloatGetter(root.xsRefNode, "getObservedLast"));
        assertNotNull(root.plainLocalJdom);
        assertEquals("after-main", root.plainLocalJdom.attrValue);
        assertEquals("p:q", root.plainLocalJdom.nestedSummary);
        assertEquals(mainArrays, root.mainFloats.size());

        if (Runtime.getRuntime().availableProcessors() >= 2) {
            assertEquals(1, telemetry.scopedAwaitCalls, "Only the xs.ref local JDOM should trigger a scoped await");
            assertEquals(
                    1,
                    telemetry.scopedAwaitSkipped,
                    "Subsequent local JDOM without pending shared refs must skip draining");
            assertTrue(telemetry.batchesSubmitted >= 1);
            assertTrue(
                    telemetry.finalDrainBatchesAwaited >= 1,
                    "Main-section submitted float batches must not be drained by ref-free local JDOM");
        }
    }

    @Test
    void cancelsRemainingBatchesOnMalformedPooledBatchOrInterruption() throws Throwable {
        final SyntheticHostEnv env = new SyntheticHostEnv();
        final StreamingXmlDeserializeBridge.HostBinding binding =
                StreamingXmlDeserializeBridge.resolveHostBinding(env.loader);
        assertTrue(binding.available, () -> "HostBinding failed: " + binding.resolutionFailure);

        final int floatsPerArray = 128;
        final StringBuilder malformedXml = new StringBuilder();
        malformedXml
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<?import ")
                .append(ScopedInterleavedRoot.class.getName())
                .append("?>\n")
                .append("<root>\n")
                .append("  <shared/>\n")
                .append("  <main>\n")
                .append("    <ScopedInterleavedRoot>\n")
                .append("      <array_list xs.n=\"items\" count=\"20\">\n");
        for (int i = 0; i < 19; i++) {
            malformedXml
                    .append("        <float-array count=\"")
                    .append(floatsPerArray)
                    .append("\">")
                    .append(buildFloatSequence(floatsPerArray, 1.0f))
                    .append("</float-array>\n");
        }
        malformedXml
                .append("        <float-array count=\"")
                .append(floatsPerArray)
                .append("\">")
                .append(buildFloatSequence(floatsPerArray - 1, 1.0f))
                .append(" bad-token</float-array>\n")
                .append("      </array_list>\n")
                .append("    </ScopedInterleavedRoot>\n")
                .append("  </main>\n")
                .append("</root>");

        assertSame(
                StreamingXmlDeserializeBridge.UNHANDLED,
                StreamingXmlDeserializeBridge.tryDeserialize(
                        malformedXml.toString().getBytes(StandardCharsets.UTF_8),
                        env.newArchiveReader(),
                        new HashMap<>(),
                        -1,
                        false),
                "Malformed deferred float batch must fail closed to UNHANDLED");

        // Pre-interrupted calling thread awaiting a submitted batch must fail closed and restore interrupt status.
        final StringBuilder validPooledXml = new StringBuilder();
        validPooledXml
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<?import ")
                .append(ScopedInterleavedRoot.class.getName())
                .append("?>\n")
                .append("<root>\n")
                .append("  <shared/>\n")
                .append("  <main>\n")
                .append("    <ScopedInterleavedRoot>\n")
                .append("      <array_list xs.n=\"items\" count=\"20\">\n");
        for (int i = 0; i < 20; i++) {
            validPooledXml
                    .append("        <float-array count=\"")
                    .append(floatsPerArray)
                    .append("\">")
                    .append(buildFloatSequence(floatsPerArray, 2.0f))
                    .append("</float-array>\n");
        }
        validPooledXml
                .append("      </array_list>\n")
                .append("    </ScopedInterleavedRoot>\n")
                .append("  </main>\n")
                .append("</root>");

        if (Runtime.getRuntime().availableProcessors() >= 2) {
            Thread.currentThread().interrupt();
            try {
                final Object result = StreamingXmlDeserializeBridge.tryDeserialize(
                        validPooledXml.toString().getBytes(StandardCharsets.UTF_8),
                        env.newArchiveReader(),
                        new HashMap<>(),
                        -1,
                        false);
                assertSame(
                        StreamingXmlDeserializeBridge.UNHANDLED,
                        result,
                        "Interrupted parallel float await must fail closed to UNHANDLED");
                assertTrue(Thread.currentThread().isInterrupted(), "Interrupt status must be restored");
            } finally {
                Thread.interrupted();
            }
        }
    }

    private static String buildFloatSequence(final int count, final float start) {
        final StringBuilder sb = new StringBuilder(count * 8);
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(start + i);
        }
        return sb.toString();
    }

    private static float invokeFloatGetter(final Object target, final String methodName) throws Exception {
        return ((Number) target.getClass().getMethod(methodName).invoke(target)).floatValue();
    }

    @Test
    void realCubism5305HostBindingResolvesCustomValueFastPaths() throws Exception {
        final Path jar5305 = Path.of(System.getProperty("user.home")).resolve(JAR_5305_REL);
        Assumptions.assumeTrue(Files.isRegularFile(jar5305), "Cubism 5.3.05 JAR not present");
        final List<URL> urls = new ArrayList<>();
        try (var stream = Files.list(jar5305.getParent())) {
            stream.filter(p -> p.getFileName().toString().endsWith(".jar")).forEach(p -> {
                try {
                    urls.add(p.toUri().toURL());
                } catch (final IOException ex) {
                    throw new RuntimeException(ex);
                }
            });
        }
        try (URLClassLoader hostLoader =
                new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
            final StreamingXmlDeserializeBridge.HostBinding binding =
                    StreamingXmlDeserializeBridge.resolveHostBinding(hostLoader);
            assertTrue(binding.available, () -> "HostBinding failed on 5.3.05: " + binding.resolutionFailure);
            assertNotNull(binding.customClassSerializerType);
            assertNotNull(binding.getVersion);
            assertNotNull(binding.guidType);
            assertNotNull(binding.guidSetUuid);
            assertNotNull(binding.guidSetDebugString);
            assertNotNull(binding.floatColorType);
            assertNotNull(binding.newFloatColor4);
            assertNotNull(binding.affineType);
            assertNotNull(binding.newAffine);
            assertNotNull(binding.sizeType);
            assertNotNull(binding.newSize2);
            assertNotNull(binding.idType);
            assertNotNull(binding.idSetIdString);

            assertEquals(
                    "GUID",
                    binding.getCustomFastDescriptor(hostLoader.loadClass("com.live2d.type.CFormGuid"))
                            .kind
                            .name());
            assertEquals(
                    "FLOAT_COLOR",
                    binding.getCustomFastDescriptor(binding.floatColorType).kind.name());
            assertEquals(
                    "AFFINE",
                    binding.getCustomFastDescriptor(binding.affineType).kind.name());
            assertEquals(
                    "SIZE",
                    binding.getCustomFastDescriptor(binding.sizeType).kind.name());
            assertEquals(
                    "ID",
                    binding.getCustomFastDescriptor(hostLoader.loadClass("com.live2d.graphics.filter.id.FilterValueId"))
                            .kind
                            .name());
            assertEquals(
                    "ID",
                    binding.getCustomFastDescriptor(hostLoader.loadClass("com.live2d.cubism.doc.model.id.CDrawableId"))
                            .kind
                            .name());
            assertEquals(
                    "NONE",
                    binding.getCustomFastDescriptor(hostLoader.loadClass("com.live2d.type.CParameterControllableGuid"))
                            .kind
                            .name());
            assertEquals(
                    "NONE",
                    binding.getCustomFastDescriptor(
                                    hostLoader.loadClass("com.live2d.cubism.doc.model.id.CParameterControllableId"))
                            .kind
                            .name());
            assertEquals(
                    "NONE",
                    binding.getCustomFastDescriptor(hostLoader.loadClass("com.live2d.core.id.DummyId"))
                            .kind
                            .name());
        }
    }

    private static String invokeStringGetter(final Object target, final String methodName) throws Exception {
        return (String) target.getClass().getMethod(methodName).invoke(target);
    }

    private static int invokeIntGetter(final Object target, final String methodName) throws Exception {
        return ((Number) target.getClass().getMethod(methodName).invoke(target)).intValue();
    }

    private static void assertFloatColor(final Object color, final float r, final float g, final float b, final float a)
            throws Exception {
        assertEquals(r, ((Number) color.getClass().getMethod("getRed").invoke(color)).floatValue());
        assertEquals(g, ((Number) color.getClass().getMethod("getGreen").invoke(color)).floatValue());
        assertEquals(b, ((Number) color.getClass().getMethod("getBlue").invoke(color)).floatValue());
        assertEquals(a, ((Number) color.getClass().getMethod("getAlpha").invoke(color)).floatValue());
    }

    // ---- Test model classes ----

    public enum SampleMode {
        ALPHA,
        BETA
    }

    public static class BaseNode {
        public int baseId;
    }

    public static final class ModelNode extends BaseNode {
        public String label;
        public ModelNode peer;
        public CustomPayload custom;
        public PostProcessNode postNode;
        public SampleMode mode;
        public float[] floats;
        public float[] emptyFloats;
        public int[] ints;
        public ArrayList<Object> list;
        public List<Object> clist;
        public HashMap<Object, Object> strMap;
        public LinkedHashMap<Object, Object> objMap;
        public LinkedHashSet<Object> set;
        public ModelNode[] nodeArray;
    }

    public static final class CustomPayload {
        public String attrValue;
        public String nestedSummary;
    }

    public static final class PostProcessNode {
        public String value;
        public String postProcessedTag;
    }

    public static final class CustomFastHolder {
        public Object sharedGuid;
        public Object sharedGuidAgain;
        public Object sharedNoCtorGuid;
        public Object inlineGuid;
        public Object sharedColor;
        public Object defaultColor;
        public Object inlineColor;
        public Object sharedAffine;
        public Object inlineAffine;
        public Object sharedSize;
        public Object inlineSize;
        public Object sharedFilterId;
        public Object sharedDrawableId;
        public Object inlineDrawableId;
    }

    public static final class DeferredSharedHolder {
        public Object ppA;
        public Object ppB;
        public CustomPayload customA;
        public CustomPayload customB;
    }

    public static final class DeferredFloatGraphRoot {
        public Object eagerShared;
        public Object deferredShared;
        public float[] mainDirectFloats;
        public Object localJdom;
        public Object superChild;
        public KotlinSetterFloatHolder kotlinHolder;
    }

    public static final class KotlinSetterFloatHolder {
        public float[] kotlinSetterFloats;
        public float setterObservedFirst;
        public float setterObservedLast;
        public float[] kotlinFallbackFloats;
        public float fallbackObservedFirst;
        public float fallbackObservedLast;
        public float[] kotlinDirectFieldFloats;

        public void setKotlinSetterFloats(final float[] values) {
            this.setterObservedFirst = values[0];
            this.setterObservedLast = values[values.length - 1];
            this.kotlinSetterFloats = values;
        }
    }

    public static final class ScopedInterleavedRoot {
        public ArrayList<Object> items;
    }

    public static final class OrdinarySetterNode {
        public String label;
        public int count;
        public boolean enabled;
        public SampleMode mode;
        public int setterInvocationCount;

        public void setLabel(final String value) {
            this.label = value;
            this.setterInvocationCount++;
        }

        public void setCount(final int value) {
            this.count = value;
            this.setterInvocationCount++;
        }

        public void setEnabled(final boolean value) {
            this.enabled = value;
            this.setterInvocationCount++;
        }

        public void setMode(final SampleMode value) {
            this.mode = value;
            this.setterInvocationCount++;
        }
    }

    public static final class ScopedTaintRoot {
        public ArrayList<Object> backgroundFloats;
        public TaintedTargetSetterNode taintedTarget;
        public NestedContainerSetterNode nestedTarget;
    }

    public static final class TaintedTargetSetterNode {
        public float[] directFloats;
        public String triggerLabel;
        public float observedEarlierFirst;
        public float observedEarlierLast;

        public void setTriggerLabel(final String value) {
            this.triggerLabel = value;
            this.observedEarlierFirst = this.directFloats[0];
            this.observedEarlierLast = this.directFloats[this.directFloats.length - 1];
        }
    }

    public static final class NestedContainerSetterNode {
        public Object nestedSet;
        public float observedNestedFirst;
        public float observedNestedLast;

        @SuppressWarnings("unchecked")
        public void setNestedSet(final Object value) {
            this.nestedSet = value;
            final LinkedHashSet<Object> set = (LinkedHashSet<Object>) value;
            final Map<Object, Object> map = (Map<Object, Object>) set.iterator().next();
            final List<Object> list = (List<Object>) map.get("bucket");
            final Object[] array = (Object[]) list.get(0);
            final float[] floats = (float[]) array[0];
            this.observedNestedFirst = floats[0];
            this.observedNestedLast = floats[floats.length - 1];
        }
    }

    public static final class ScopedLocalJdomRoot {
        public Object xsRefNode;
        public ArrayList<Object> mainFloats;
        public CustomPayload plainLocalJdom;
    }

    @FunctionalInterface
    private interface FallbackSetterAction {
        void apply(Object target, Object value);
    }

    // ---- Helpers for host JAR discovery & bytecode inspection ----

    private static List<Path> discoverHostJars() throws IOException {
        final List<Path> jars = new ArrayList<>();
        final Path home = Path.of(System.getProperty("user.home"));
        final Path artifactsDir = dev.turboism.mapping.verification.ReviewedCubismArtifactRoots.resolveOrDefault(
                home.resolve(ARTIFACTS_DIR_NAME));
        if (Files.isDirectory(artifactsDir)) {
            try (var stream = Files.list(artifactsDir)) {
                stream.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .map(dir -> dir.resolve(JAR_NAME))
                        .filter(Files::isRegularFile)
                        .forEach(jars::add);
            }
        }
        final Path jar5305 = home.resolve(JAR_5305_REL);
        if (Files.isRegularFile(jar5305)) {
            jars.add(jar5305);
        }
        return jars;
    }

    private static String versionLabel(final Path jarPath) {
        if (jarPath.toString().contains(VERSION_5305)) {
            return VERSION_5305;
        }
        return jarPath.getParent().getFileName().toString();
    }

    private static byte[] readClassEntry(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + CLASS_SUFFIX);
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static int countGcCalls(final byte[] bytecode) {
        final int[] count = new int[1];
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!DESERIALIZE_FROM_FILE.equals(name) && !DESERIALIZE_FROM_BYTES.equals(name)) {
                                    return null;
                                }
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (opcode == INVOKESTATIC
                                                && SYSTEM_OWNER.equals(owner)
                                                && GC_NAME.equals(mName)
                                                && VOID_DESC.equals(mDesc)) {
                                            count[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return count[0];
    }

    private static int countBridgeCalls(final byte[] bytecode) {
        final int[] count = new int[1];
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!DESERIALIZE_EXE.equals(name) || !DESERIALIZE_EXE_DESC.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (opcode == INVOKESTATIC && BRIDGE_OWNER.equals(owner)) {
                                            count[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return count[0];
    }

    private static byte[] buildMinimalClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", VOID_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", VOID_DESC, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Generates a synthetic {@code com.live2d.serialize.UUSerialize} class whose
     * {@code deserialize_exe} invokes {@code com/live2d/util/aL.a([B)Lorg/jdom/Document;} so
     * {@link StreamingXmlDeserializePatcher} can be verified at runtime.
     */
    private static byte[] buildSyntheticUUSerialize() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                V17,
                ACC_PUBLIC | ACC_FINAL | ACC_SUPER,
                "com/live2d/serialize/UUSerialize",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", VOID_DESC, null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", VOID_DESC, false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, DESERIALIZE_EXE, DESERIALIZE_EXE_DESC, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, "com/live2d/util/aL", "a", "Lcom/live2d/util/aL;");
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(
                INVOKEVIRTUAL, "com/live2d/serialize/archiver/ArchiveReader", "getMainXmlBytes", "()[B", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/util/aL", "a", "([B)Lorg/jdom/Document;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitLdcInsn("FALLBACK_DOC_RESULT");
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Isolated in-memory stub loader providing minimal Cubism & JDOM types so streaming
     * deserialization parity can be exercised without licensed Cubism JARs on the test classpath.
     */
    private static final class SyntheticHostEnv {

        final StubLoader loader;
        final Class<?> archiveReaderClass;
        final Class<?> xmlReaderClass;
        final Class<?> aLClass;
        final Class<?> jdomFactoryClass;

        SyntheticHostEnv() throws Exception {
            this.loader = new StubLoader(StreamingXmlDeserializeTest.class.getClassLoader());
            defineAllStubs();
            this.archiveReaderClass = loader.loadClass("com.live2d.serialize.archiver.ArchiveReader");
            this.xmlReaderClass = loader.loadClass("com.live2d.serialize.XmlReader");
            this.aLClass = loader.loadClass("com.live2d.util.aL");
            this.jdomFactoryClass = loader.loadClass("org.jdom.UncheckedJDOMFactory");
        }

        void resetJdomElementCount() throws Exception {
            jdomFactoryClass.getField("elementCreateCount").setInt(null, 0);
        }

        int jdomElementCount() throws Exception {
            return jdomFactoryClass.getField("elementCreateCount").getInt(null);
        }

        Class<?> defineClass(final String name, final byte[] bytes) {
            return loader.define(name, bytes);
        }

        Object newArchiveReader() throws Exception {
            return archiveReaderClass.getDeclaredConstructor().newInstance();
        }

        Object newArchiveReaderWithBytes(final byte[] bytes) throws Exception {
            return archiveReaderClass.getDeclaredConstructor(byte[].class).newInstance((Object) bytes);
        }

        int fallbackParserCallCount() throws Exception {
            return aLClass.getField("callCount").getInt(null);
        }

        Integer lastVersionFor(final String key) throws Exception {
            @SuppressWarnings("unchecked")
            final Map<String, Integer> versions = (Map<String, Integer>)
                    xmlReaderClass.getField("lastVersions").get(null);
            return versions.get(key);
        }

        Object newKotlinMutablePropertyProxy(final FallbackSetterAction fallbackAction) throws Exception {
            final Class<?> kMutableProp1 = loader.loadClass("kotlin.reflect.KMutableProperty1");
            final Class<?> kMutableSetter = loader.loadClass("kotlin.reflect.KMutableProperty1$Setter");
            final Object setterProxy =
                    Proxy.newProxyInstance(loader, new Class<?>[] {kMutableSetter}, (proxy, method, args) -> {
                        if ("call".equals(method.getName())
                                && fallbackAction != null
                                && args != null
                                && args.length == 1) {
                            final Object[] callArgs = (Object[]) args[0];
                            fallbackAction.apply(callArgs[0], callArgs[1]);
                            return null;
                        }
                        if ("toString".equals(method.getName())) {
                            return "StubKMutableSetter";
                        }
                        if ("hashCode".equals(method.getName())) {
                            return System.identityHashCode(proxy);
                        }
                        if ("equals".equals(method.getName())) {
                            return proxy == args[0];
                        }
                        return null;
                    });
            return Proxy.newProxyInstance(loader, new Class<?>[] {kMutableProp1}, (proxy, method, args) -> {
                if ("getSetter".equals(method.getName())) {
                    return setterProxy;
                }
                if ("toString".equals(method.getName())) {
                    return "StubKMutableProperty1";
                }
                if ("hashCode".equals(method.getName())) {
                    return System.identityHashCode(proxy);
                }
                if ("equals".equals(method.getName())) {
                    return proxy == args[0];
                }
                return null;
            });
        }

        @SuppressWarnings("unchecked")
        void registerKotlinSetter(final Object property, final Method setter) throws Exception {
            final Class<?> mapping = loader.loadClass("kotlin.reflect.jvm.ReflectJvmMapping");
            ((Map<Object, Method>) mapping.getField("SETTERS").get(null)).put(property, setter);
        }

        @SuppressWarnings("unchecked")
        void registerKotlinField(final Object property, final Field field) throws Exception {
            final Class<?> mapping = loader.loadClass("kotlin.reflect.jvm.ReflectJvmMapping");
            ((Map<Object, Field>) mapping.getField("FIELDS").get(null)).put(property, field);
        }

        @SuppressWarnings("unchecked")
        void registerClassKotlinProperty(
                final String classDotField, final Object kProperty, final boolean keepBackingField) throws Exception {
            final Class<?> manager = loader.loadClass("com.live2d.serialize.impl.SerializeManager");
            ((Map<String, Object>) manager.getField("KOTLIN_PROPS").get(null)).put(classDotField, kProperty);
            if (!keepBackingField) {
                ((Map<String, Boolean>) manager.getField("OMIT_BACKING_FIELD").get(null))
                        .put(classDotField, Boolean.TRUE);
            }
        }

        private void defineAllStubs() throws Exception {
            // Minimal JDOM classes: Content, Parent, Attribute, Text, CDATA, ProcessingInstruction,
            // Element, Document, UncheckedJDOMFactory.
            final javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
            final Path tmpDir = Files.createTempDirectory("streaming-xml-stubs");
            try {
                writeJava(tmpDir, "org/jdom/Content.java", "package org.jdom; public abstract class Content {}");
                writeJava(tmpDir, "org/jdom/Parent.java", "package org.jdom; public interface Parent {}");
                writeJava(
                        tmpDir,
                        "org/jdom/Attribute.java",
                        "package org.jdom; public class Attribute { public final String name; public final String value; "
                                + "public Attribute(String n, String v) { name = n; value = v; } }");
                writeJava(
                        tmpDir,
                        "org/jdom/Text.java",
                        "package org.jdom; public class Text extends Content { public final String text; "
                                + "public Text(String t) { text = t; } }");
                writeJava(
                        tmpDir,
                        "org/jdom/CDATA.java",
                        "package org.jdom; public class CDATA extends Text { public CDATA(String t) { super(t); } }");
                writeJava(
                        tmpDir,
                        "org/jdom/ProcessingInstruction.java",
                        "package org.jdom; public class ProcessingInstruction extends Content { "
                                + "public final String target; public final String data; "
                                + "public ProcessingInstruction(String t, String d) { target = t; data = d; } "
                                + "public String getTarget() { return target; } public String getData() { return data; } }");
                writeJava(
                        tmpDir,
                        "org/jdom/Element.java",
                        "package org.jdom; import java.util.*; public class Element extends Content implements Parent { "
                                + "public final String name; public final Map<String,String> attrs = new LinkedHashMap<>(); "
                                + "public final List<Content> contents = new ArrayList<>(); "
                                + "public Element(String n) { name = n; } "
                                + "public String getName() { return name; } "
                                + "public String getAttributeValue(String k) { return attrs.get(k); } "
                                + "public List<Element> getChildren() { List<Element> r = new ArrayList<>(); "
                                + "for (Content c : contents) if (c instanceof Element) r.add((Element)c); return r; } "
                                + "public String getText() { StringBuilder sb = new StringBuilder(); "
                                + "for (Content c : contents) if (c instanceof Text) sb.append(((Text)c).text); return sb.toString(); } }");
                writeJava(tmpDir, "org/jdom/Document.java", "package org.jdom; public class Document {}");
                writeJava(
                        tmpDir,
                        "org/jdom/UncheckedJDOMFactory.java",
                        "package org.jdom; public class UncheckedJDOMFactory { "
                                + "public static int elementCreateCount = 0; "
                                + "public Element element(String n) { elementCreateCount++; return new Element(n); } "
                                + "public Attribute attribute(String n, String v) { return new Attribute(n, v); } "
                                + "public Text text(String t) { return new Text(t); } "
                                + "public CDATA cdata(String t) { return new CDATA(t); } "
                                + "public ProcessingInstruction processingInstruction(String t, String d) { return new ProcessingInstruction(t, d); } "
                                + "public void addContent(Parent p, Content c) { ((Element)p).contents.add(c); } "
                                + "public void setAttribute(Element e, Attribute a) { e.attrs.put(a.name, a.value); } }");

                // Minimal Cubism serialization stubs.
                writeJava(
                        tmpDir,
                        "com/live2d/type/CArrayList.java",
                        "package com.live2d.type; import java.util.ArrayList; "
                                + "public class CArrayList<T> extends ArrayList<T> { "
                                + "public CArrayList() { super(); } public CArrayList(int cap) { super(cap); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/Guid.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import java.util.UUID; import org.jdom.Element; "
                                + "public abstract class Guid { "
                                + "private UUID uuid = UUID.randomUUID(); private String debug_string = \"(no debug info)\"; "
                                + "public Guid() {} public Guid(UUID u) { this.uuid = u; } "
                                + "public String getUuidString() { return uuid.toString(); } "
                                + "public String getDebug_string() { return debug_string; } "
                                + "public final void setDebug_string(String s) { this.debug_string = s; } "
                                + "public void deserialize(Element e, XmlReader r) { throw new IllegalStateException(); } "
                                + "protected final void deserialize_forSubClass(Element e, XmlReader r) { "
                                + "  this.uuid = UUID.fromString(e.getAttributeValue(\"uuid\")); "
                                + "  String note = e.getAttributeValue(\"note\"); if (note == null) throw new NullPointerException(); "
                                + "  this.debug_string = note; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/CFormGuid.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import java.util.UUID; import org.jdom.Element; "
                                + "public final class CFormGuid extends Guid { "
                                + "public CFormGuid() { super(); } public CFormGuid(UUID u) { super(u); } "
                                + "public void deserialize(Element e, XmlReader r) { deserialize_forSubClass(e, r); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/NoUuidCtorGuid.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class NoUuidCtorGuid extends Guid { "
                                + "public NoUuidCtorGuid() { super(); } "
                                + "public void deserialize(Element e, XmlReader r) { deserialize_forSubClass(e, r); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/CFloatColor.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class CFloatColor { private float r = 1f, g = 1f, b = 1f, a = 1f; "
                                + "public CFloatColor() {} "
                                + "public CFloatColor(float r, float g, float b, float a) { this.r = r; this.g = g; this.b = b; this.a = a; } "
                                + "public float getRed() { return r; } public float getGreen() { return g; } "
                                + "public float getBlue() { return b; } public float getAlpha() { return a; } "
                                + "public void deserialize(Element e, XmlReader rdr) { "
                                + "  Integer v = rdr.getVersion(\"CFloatColor\"); int ver = v != null ? v : 1; "
                                + "  if (ver >= 1) { "
                                + "    Float rf = rdr.readFloat(e, \"red\"); this.r = rf != null ? rf : 1f; "
                                + "    Float gf = rdr.readFloat(e, \"green\"); this.g = gf != null ? gf : 1f; "
                                + "    Float bf = rdr.readFloat(e, \"blue\"); this.b = bf != null ? bf : 1f; "
                                + "    Float af = rdr.readFloat(e, \"alpha\"); this.a = af != null ? af : 1f; } } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/CAffine.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import java.awt.geom.AffineTransform; import org.jdom.Element; "
                                + "public final class CAffine extends AffineTransform { "
                                + "public CAffine() { super(); } "
                                + "public void deserialize(Element e, XmlReader rdr) { "
                                + "  float m00 = Float.parseFloat(e.getAttributeValue(\"m00\")); "
                                + "  float m01 = Float.parseFloat(e.getAttributeValue(\"m01\")); "
                                + "  float m02 = Float.parseFloat(e.getAttributeValue(\"m02\")); "
                                + "  float m10 = Float.parseFloat(e.getAttributeValue(\"m10\")); "
                                + "  float m11 = Float.parseFloat(e.getAttributeValue(\"m11\")); "
                                + "  float m12 = Float.parseFloat(e.getAttributeValue(\"m12\")); "
                                + "  setTransform(m00, m10, m01, m11, m02, m12); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/type/CSize.java",
                        "package com.live2d.type; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class CSize { private int width; private int height; "
                                + "public CSize() {} public CSize(int w, int h) { this.width = w; this.height = h; } "
                                + "public int getWidth() { return width; } public int getHeight() { return height; } "
                                + "public void deserialize(Element e, XmlReader rdr) { "
                                + "  this.width = rdr.readInt(e, \"width\"); this.height = rdr.readInt(e, \"height\"); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/core/id/Id.java",
                        "package com.live2d.core.id; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public abstract class Id { private String idString = \"Not Initialized\"; "
                                + "public Id() {} public String getIdString() { return idString; } "
                                + "protected final void setIdString(String s) { this.idString = s; } "
                                + "public final void internal_setIdString(String s) { setIdString(s); } "
                                + "public void deserialize(Element e, XmlReader r) { throw new IllegalStateException(); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/graphics/filter/id/FilterValueId.java",
                        "package com.live2d.graphics.filter.id; import com.live2d.core.id.Id; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public class FilterValueId extends Id { public FilterValueId() {} "
                                + "public void deserialize(Element e, XmlReader r) { setIdString(e.getAttributeValue(\"idstr\")); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/cubism/doc/model/id/CDrawableId.java",
                        "package com.live2d.cubism.doc.model.id; import com.live2d.core.id.Id; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public class CDrawableId extends Id { public CDrawableId() {} "
                                + "public void deserialize(Element e, XmlReader r) { setIdString(e.getAttributeValue(\"idstr\")); } }");
                writeJava(
                        tmpDir,
                        "kotlin/reflect/jvm/ReflectJvmMapping.java",
                        "package kotlin.reflect.jvm; import java.lang.reflect.Field; import java.lang.reflect.Method; "
                                + "import java.util.Map; import java.util.concurrent.ConcurrentHashMap; "
                                + "import kotlin.reflect.KMutableProperty; import kotlin.reflect.KProperty; "
                                + "public final class ReflectJvmMapping { "
                                + "public static final Map<Object, Method> SETTERS = new ConcurrentHashMap<>(); "
                                + "public static final Map<Object, Field> FIELDS = new ConcurrentHashMap<>(); "
                                + "public static Method getJavaSetter(KMutableProperty property) { return SETTERS.get(property); } "
                                + "public static Field getJavaField(KProperty property) { return FIELDS.get(property); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/SharedEagerFloatCallbackNode.java",
                        "package com.live2d.test; import com.live2d.serialize.IXmlSerializable_postProcess; "
                                + "import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class SharedEagerFloatCallbackNode implements IXmlSerializable_postProcess { "
                                + "public float createObservedFirst; public float createObservedLast; "
                                + "public float createPooledFirst; public float createPooledLast; "
                                + "public float setupObservedFirst; public float setupObservedLast; "
                                + "public float postObservedFirst; public float postObservedLast; "
                                + "public float getCreateObservedFirst() { return createObservedFirst; } "
                                + "public float getCreateObservedLast() { return createObservedLast; } "
                                + "public float getCreatePooledFirst() { return createPooledFirst; } "
                                + "public float getCreatePooledLast() { return createPooledLast; } "
                                + "public float getSetupObservedFirst() { return setupObservedFirst; } "
                                + "public float getSetupObservedLast() { return setupObservedLast; } "
                                + "public float getPostObservedFirst() { return postObservedFirst; } "
                                + "public float getPostObservedLast() { return postObservedLast; } "
                                + "public void onDeserialized(Element e, XmlReader r) { "
                                + "  float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"setupRef\")); "
                                + "  this.postObservedFirst = arr[0]; this.postObservedLast = arr[arr.length - 1]; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/SharedDeferredFloatCallbackNode.java",
                        "package com.live2d.test; import com.live2d.serialize.IXmlSerializable_postProcess; "
                                + "import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class SharedDeferredFloatCallbackNode implements IXmlSerializable_postProcess { "
                                + "public float setupObservedFirst; public float setupObservedLast; "
                                + "public float postObservedFirst; public float postObservedLast; "
                                + "public float getSetupObservedFirst() { return setupObservedFirst; } "
                                + "public float getSetupObservedLast() { return setupObservedLast; } "
                                + "public float getPostObservedFirst() { return postObservedFirst; } "
                                + "public float getPostObservedLast() { return postObservedLast; } "
                                + "public void deserialize(Element e, XmlReader r) { "
                                + "  float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"setupRef\")); "
                                + "  this.setupObservedFirst = arr[0]; this.setupObservedLast = arr[arr.length - 1]; } "
                                + "public void onDeserialized(Element e, XmlReader r) { "
                                + "  float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"postRef\")); "
                                + "  this.postObservedFirst = arr[0]; this.postObservedLast = arr[arr.length - 1]; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/MainLocalJdomFloatNode.java",
                        "package com.live2d.test; import com.live2d.serialize.IXmlSerializable_postProcess; "
                                + "import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class MainLocalJdomFloatNode implements IXmlSerializable_postProcess { "
                                + "public float setupObservedFirst; public float setupObservedLast; "
                                + "public float postObservedFirst; public float postObservedLast; "
                                + "public float getSetupObservedFirst() { return setupObservedFirst; } "
                                + "public float getSetupObservedLast() { return setupObservedLast; } "
                                + "public float getPostObservedFirst() { return postObservedFirst; } "
                                + "public float getPostObservedLast() { return postObservedLast; } "
                                + "public void deserialize(Element e, XmlReader r) { "
                                + "  float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"refId\")); "
                                + "  this.setupObservedFirst = arr[0]; this.setupObservedLast = arr[arr.length - 1]; } "
                                + "public void onDeserialized(Element e, XmlReader r) { "
                                + "  float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"refId\")); "
                                + "  this.postObservedFirst = arr[0]; this.postObservedLast = arr[arr.length - 1]; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/XsRefLocalJdomNode.java",
                        "package com.live2d.test; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class XsRefLocalJdomNode { "
                                + "public float observedFirst; public float observedLast; "
                                + "public float getObservedFirst() { return observedFirst; } "
                                + "public float getObservedLast() { return observedLast; } "
                                + "public void deserialize(Element e, XmlReader r) { "
                                + "  Element child = e.getChildren().get(0); "
                                + "  float[] arr = (float[]) r.getReadObjectRef(child.getAttributeValue(\"xs.ref\")); "
                                + "  this.observedFirst = arr[0]; this.observedLast = arr[arr.length - 1]; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/SuperFloatBase.java",
                        "package com.live2d.test; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public class SuperFloatBase { "
                                + "public float superObservedChildFirst; public float superObservedChildLast; "
                                + "public float superObservedSharedFirst; public float superObservedSharedLast; "
                                + "public float getSuperObservedChildFirst() { return superObservedChildFirst; } "
                                + "public float getSuperObservedChildLast() { return superObservedChildLast; } "
                                + "public float getSuperObservedSharedFirst() { return superObservedSharedFirst; } "
                                + "public float getSuperObservedSharedLast() { return superObservedSharedLast; } "
                                + "public void deserialize(Element e, XmlReader r) { "
                                + "  float[] sharedArr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"refId\")); "
                                + "  this.superObservedSharedFirst = sharedArr[0]; this.superObservedSharedLast = sharedArr[sharedArr.length - 1]; "
                                + "  if (this instanceof SuperFloatChild) { "
                                + "    float[] childArr = ((SuperFloatChild) this).childFloats; "
                                + "    this.superObservedChildFirst = childArr[0]; this.superObservedChildLast = childArr[childArr.length - 1]; } } }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/SuperFloatChild.java",
                        "package com.live2d.test; public final class SuperFloatChild extends SuperFloatBase { "
                                + "public float[] childFloats; }");
                writeJava(
                        tmpDir,
                        "com/live2d/test/DeferredPostProcessNode.java",
                        "package com.live2d.test; import com.live2d.serialize.IXmlSerializable_postProcess; "
                                + "import com.live2d.serialize.XmlReader; import org.jdom.Element; import org.jdom.UncheckedJDOMFactory; "
                                + "public final class DeferredPostProcessNode implements IXmlSerializable_postProcess { "
                                + "public String value; public String postProcessedTag; public final int jdomCountAtConstruct; "
                                + "public DeferredPostProcessNode() { this.jdomCountAtConstruct = UncheckedJDOMFactory.elementCreateCount; } "
                                + "public String getValue() { return value; } public String getPostProcessedTag() { return postProcessedTag; } "
                                + "public int getJdomCountAtConstruct() { return jdomCountAtConstruct; } "
                                + "public void onDeserialized(Element e, XmlReader r) { this.postProcessedTag = e.getAttributeValue(\"tag\"); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/archiver/ArchiveReader.java",
                        "package com.live2d.serialize.archiver; public class ArchiveReader { "
                                + "private final byte[] bytes; public ArchiveReader() { this.bytes = null; } "
                                + "public ArchiveReader(byte[] b) { this.bytes = b; } "
                                + "public byte[] getMainXmlBytes() { return bytes; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/util/aL.java",
                        "package com.live2d.util; import org.jdom.Document; public class aL { "
                                + "public static final aL a = new aL(); public static int callCount = 0; "
                                + "public Document a(byte[] b) { callCount++; return new Document(); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/XmlParam.java",
                        "package com.live2d.serialize; public class XmlParam {}");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/IXmlSerializable_postProcess.java",
                        "package com.live2d.serialize; import org.jdom.Element; "
                                + "public interface IXmlSerializable_postProcess { void onDeserialized(Element e, XmlReader r); }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/SimpleSerializer.java",
                        "package com.live2d.serialize.impl; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class SimpleSerializer { public interface c { "
                                + "Object createInstance(Element e, XmlReader r); "
                                + "void setupInstance(Element e, Object o, XmlReader r); } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/AClassSerializer.java",
                        "package com.live2d.serialize.impl; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public abstract class AClassSerializer implements SimpleSerializer.c { "
                                + "public abstract void setupInstance(Element e, Object o, XmlReader r); }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/PropertySet.java",
                        "package com.live2d.serialize.impl; import java.lang.reflect.Field; import kotlin.reflect.KProperty1; "
                                + "public final class PropertySet { private final KProperty1 prop; private final Field field; "
                                + "public PropertySet(KProperty1 p, Field f) { this.prop = p; this.field = f; } "
                                + "public KProperty1 getProperty() { return prop; } "
                                + "public Field getBackingField() { return field; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/ClassSerializer.java",
                        "package com.live2d.serialize.impl; import com.live2d.serialize.XmlReader; import java.util.*; import org.jdom.Element; "
                                + "public final class ClassSerializer extends AClassSerializer { "
                                + "private final Class<?> clazz; private final Map<String, PropertySet> map; "
                                + "public ClassSerializer(Class<?> c, Map<String, PropertySet> m) { this.clazz = c; this.map = m; } "
                                + "public Map<String, PropertySet> getNameInParentToPropertySetMap() { return map; } "
                                + "public Object createInstance(Element e, XmlReader r) { try { return clazz.getDeclaredConstructor().newInstance(); } catch (Exception ex) { throw new RuntimeException(ex); } } "
                                + "public void setupInstance(Element e, Object o, XmlReader r) { "
                                + "  for (Element ch : e.getChildren()) { PropertySet ps = map.get(ch.getAttributeValue(\"xs.n\")); "
                                + "    if (ps != null && ps.getBackingField() != null) { try { ps.getBackingField().set(o, ch.getText()); } catch (Exception ex) { throw new RuntimeException(ex); } } } "
                                + "  if (o.getClass().getSimpleName().equals(\"PostProcessNode\")) { try { "
                                + "    o.getClass().getField(\"postProcessedTag\").set(o, e.getAttributeValue(\"tag\")); "
                                + "  } catch (Exception ex) { throw new RuntimeException(ex); } } } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/CustomClassSerializer.java",
                        "package com.live2d.serialize.impl; import com.live2d.serialize.XmlReader; import org.jdom.Element; "
                                + "public final class CustomClassSerializer extends AClassSerializer { "
                                + "private final Class<?> clazz; public CustomClassSerializer(Class<?> c) { this.clazz = c; } "
                                + "public Object createInstance(Element e, XmlReader r) { try { return clazz.getDeclaredConstructor().newInstance(); } catch (Exception ex) { throw new RuntimeException(ex); } } "
                                + "public void setupInstance(Element e, Object o, XmlReader r) { try { "
                                + "  if (clazz.getSimpleName().equals(\"CustomPayload\")) { "
                                + "    clazz.getField(\"attrValue\").set(o, e.getAttributeValue(\"attr\")); "
                                + "    Element nested = e.getChildren().get(0); "
                                + "    clazz.getField(\"nestedSummary\").set(o, nested.getAttributeValue(\"k\") + \":\" + nested.getText()); "
                                + "    return; } "
                                + "  clazz.getMethod(\"deserialize\", Element.class, XmlReader.class).invoke(o, e, r); "
                                + "} catch (Exception ex) { throw new RuntimeException(ex); } } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/impl/SerializeManager.java",
                        "package com.live2d.serialize.impl; import com.live2d.serialize.XmlParam; import java.lang.reflect.Field; import java.util.*; import org.jdom.Element; "
                                + "public final class SerializeManager { public static final SerializeManager INSTANCE = new SerializeManager(); "
                                + "public static final Map<String, Object> KOTLIN_PROPS = new HashMap<>(); "
                                + "public static final Map<String, Boolean> OMIT_BACKING_FIELD = new HashMap<>(); "
                                + "private final Map<Class<?>, AClassSerializer> cache = new HashMap<>(); "
                                + "public AClassSerializer findOrBuildObjectSerializer(Class<?> c, XmlParam p) { "
                                + "  if (c == Object.class) return null; "
                                + "  AClassSerializer existing = cache.get(c); if (existing != null) return existing; "
                                + "  AClassSerializer created; "
                                + "  boolean hasCustomDeser = c.getSimpleName().equals(\"CustomPayload\"); "
                                + "  if (!hasCustomDeser) { try { c.getDeclaredMethod(\"deserialize\", Element.class, com.live2d.serialize.XmlReader.class); hasCustomDeser = true; } catch (NoSuchMethodException ignored) {} } "
                                + "  if (hasCustomDeser) { created = new CustomClassSerializer(c); } "
                                + "  else { Map<String, PropertySet> props = new LinkedHashMap<>(); "
                                + "    for (Field f : c.getDeclaredFields()) { "
                                + "      String key = c.getSimpleName() + \".\" + f.getName(); "
                                + "      Object kProp = KOTLIN_PROPS.get(key); "
                                + "      Field backing = Boolean.TRUE.equals(OMIT_BACKING_FIELD.get(key)) ? null : f; "
                                + "      props.put(f.getName(), new PropertySet((kotlin.reflect.KProperty1) kProp, backing)); } "
                                + "    created = new ClassSerializer(c, props); } "
                                + "  cache.put(c, created); return created; } }");
                writeJava(
                        tmpDir,
                        "com/live2d/serialize/XmlReader.java",
                        "package com.live2d.serialize; import com.live2d.serialize.archiver.ArchiveReader; "
                                + "import com.live2d.serialize.impl.*; import com.live2d.type.CArrayList; "
                                + "import java.util.*; import org.jdom.Element; import org.jdom.ProcessingInstruction; "
                                + "public final class XmlReader extends XmlParam { "
                                + "public static HashMap<String, Integer> lastVersions = new HashMap<>(); "
                                + "private final HashMap<String, Integer> versions = new HashMap<>(); "
                                + "private final HashMap<String, Object> readObjectRefs = new HashMap<>(); "
                                + "private final ArrayList<Object> postProcessTasks = new ArrayList<>(); "
                                + "private final HashMap<String, Class<?>> simpleNameToClassMap = new HashMap<>(); "
                                + "public XmlReader(ArchiveReader ar, HashMap<String, Object> cp) { lastVersions = versions; } "
                                + "public Object getReadObjectRef(String id) { return readObjectRefs.get(id); } "
                                + "public Integer getVersion(String key) { return versions.get(key); } "
                                + "public Float readFloat(Element e, String name) { String v = e.getAttributeValue(name); return v != null ? Float.valueOf(Float.parseFloat(v)) : null; } "
                                + "public Integer readInt(Element e, String name) { String v = e.getAttributeValue(name); return v != null ? Integer.valueOf(Integer.parseInt(v)) : null; } "
                                + "public void parse_ProcessingInstruction(ProcessingInstruction pi, CArrayList<String> missing) { "
                                + "  if (\"version\".equals(pi.getTarget().trim())) { String[] parts = pi.getData().trim().split(\":\"); "
                                + "    if (parts.length == 2) versions.put(parts[0], Integer.parseInt(parts[1])); } } "
                                + "public void parseImport(String fqcn, String debug, CArrayList<String> missing) { "
                                + "  try { Class<?> c = Class.forName(fqcn, false, getClass().getClassLoader()); simpleNameToClassMap.put(c.getSimpleName(), c); } catch (ClassNotFoundException ignored) {} } "
                                + "public Class<?> getClassByTagName(String tag) { return simpleNameToClassMap.get(tag); } "
                                + "public SimpleSerializer.c findSerializer$core(String tag) { "
                                + "  Class<?> c = getClassByTagName(tag); if (c == null) return null; "
                                + "  if (c.getSimpleName().equals(\"PostProcessNode\")) { return new CustomPostProcessSerializer(c); } "
                                + "  if (c.getSimpleName().equals(\"SharedEagerFloatCallbackNode\")) { return new EagerFloatCallbackSerializer(c); } "
                                + "  return SerializeManager.INSTANCE.findOrBuildObjectSerializer(c, this); } "
                                + "private static final class EagerFloatCallbackSerializer implements SimpleSerializer.c { "
                                + "  private final Class<?> c; EagerFloatCallbackSerializer(Class<?> c) { this.c = c; } "
                                + "  public Object createInstance(org.jdom.Element e, XmlReader r) { try { "
                                + "    Object o = c.getDeclaredConstructor().newInstance(); "
                                + "    float[] tail = (float[]) r.getReadObjectRef(e.getAttributeValue(\"createRef\")); "
                                + "    c.getField(\"createObservedFirst\").setFloat(o, tail[0]); "
                                + "    c.getField(\"createObservedLast\").setFloat(o, tail[tail.length - 1]); "
                                + "    float[] pooled = (float[]) r.getReadObjectRef(e.getAttributeValue(\"createPooledRef\")); "
                                + "    c.getField(\"createPooledFirst\").setFloat(o, pooled[0]); "
                                + "    c.getField(\"createPooledLast\").setFloat(o, pooled[pooled.length - 1]); "
                                + "    return o; "
                                + "  } catch (Exception ex) { throw new RuntimeException(ex); } } "
                                + "  public void setupInstance(org.jdom.Element e, Object o, XmlReader r) { try { "
                                + "    float[] arr = (float[]) r.getReadObjectRef(e.getAttributeValue(\"setupRef\")); "
                                + "    c.getField(\"setupObservedFirst\").setFloat(o, arr[0]); "
                                + "    c.getField(\"setupObservedLast\").setFloat(o, arr[arr.length - 1]); "
                                + "  } catch (Exception ex) { throw new RuntimeException(ex); } } } "
                                + "private static final class CustomPostProcessSerializer implements SimpleSerializer.c { "
                                + "  private final Class<?> c; CustomPostProcessSerializer(Class<?> c) { this.c = c; } "
                                + "  public Object createInstance(org.jdom.Element e, XmlReader r) { try { return c.getDeclaredConstructor().newInstance(); } catch (Exception ex) { throw new RuntimeException(ex); } } "
                                + "  public void setupInstance(org.jdom.Element e, Object o, XmlReader r) { try { "
                                + "    c.getField(\"value\").set(o, e.getChildren().get(0).getText()); "
                                + "    c.getField(\"postProcessedTag\").set(o, e.getAttributeValue(\"tag\")); "
                                + "  } catch (Exception ex) { throw new RuntimeException(ex); } } } }");

                // Compile all stubs together.
                final List<String> sources = new ArrayList<>();
                try (var walk = Files.walk(tmpDir)) {
                    walk.filter(p -> p.toString().endsWith(".java")).forEach(p -> sources.add(p.toString()));
                }
                final List<String> args = new ArrayList<>();
                args.add("-d");
                args.add(tmpDir.toString());
                args.addAll(sources);
                final int rc = compiler.run(null, null, null, args.toArray(new String[0]));
                assertEquals(0, rc, "Stub compilation failed");

                try (var walk = Files.walk(tmpDir)) {
                    for (final Path classFile : walk.filter(p -> p.toString().endsWith(CLASS_SUFFIX))
                            .toList()) {
                        final String rel = tmpDir.relativize(classFile).toString();
                        final String className = rel.substring(0, rel.length() - CLASS_SUFFIX.length())
                                .replace('/', '.')
                                .replace('\\', '.');
                        loader.addClassBytes(className, Files.readAllBytes(classFile));
                    }
                }
            } finally {
                deleteRecursively(tmpDir);
            }
        }

        private static void writeJava(final Path root, final String relPath, final String source) throws IOException {
            final Path target = root.resolve(relPath);
            Files.createDirectories(target.getParent());
            Files.writeString(target, source, StandardCharsets.UTF_8);
        }

        private static void deleteRecursively(final Path dir) throws IOException {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (final IOException ignored) {
                        // Best-effort temp cleanup.
                    }
                });
            }
        }
    }

    private static final class StubLoader extends ClassLoader {
        private final Map<String, byte[]> bytecodeByName = new HashMap<>();

        StubLoader(final ClassLoader parent) {
            super(parent);
        }

        void addClassBytes(final String name, final byte[] bytes) {
            bytecodeByName.put(name, bytes);
        }

        Class<?> define(final String name, final byte[] bytes) {
            bytecodeByName.put(name, bytes);
            return defineClass(name, bytes, 0, bytes.length);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null && bytecodeByName.containsKey(name)) {
                    loaded = findClass(name);
                }
                if (loaded == null) {
                    loaded = super.loadClass(name, false);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = bytecodeByName.get(name);
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }

        @Override
        public InputStream getResourceAsStream(final String name) {
            if (name != null && name.endsWith(CLASS_SUFFIX)) {
                final String className =
                        name.substring(0, name.length() - CLASS_SUFFIX.length()).replace('/', '.');
                final byte[] bytes = bytecodeByName.get(className);
                if (bytes != null) {
                    return new java.io.ByteArrayInputStream(bytes);
                }
            }
            return super.getResourceAsStream(name);
        }
    }
}
