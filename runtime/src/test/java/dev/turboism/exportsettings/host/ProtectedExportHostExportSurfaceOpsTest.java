package dev.turboism.exportsettings.host;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.exportsettings.orchestration.ProtectedExportStaging;
import dev.turboism.exportsettings.orchestration.ProtectedExportSurfacePort;
import dev.turboism.exportsettings.watermark.Moc3HardeningAndWatermarkTest;
import dev.turboism.exportsettings.watermark.ProtectedExportTextureEncoder;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Behavioural pins for {@link ProtectedExportHostExportSurfaceOps}.
 *
 * <p>The native export half re-drives the host's own export entry point and force-releases a
 * locked file handle, so the guards it keeps are what stand between a wrong host object and a
 * native call: a driver that is not the verified type must be rejected before any resolution, and
 * an alias the verified plan does not carry must fail closed instead of reading as "no handles
 * held".</p>
 */
class ProtectedExportHostExportSurfaceOpsTest {

    private static final String FILE_CACHE_INSTANCE = "cubism.protected-export.file-cache.instance";

    @Test
    void theNativeReDriveRejectsANullDriverBeforeTouchingThePlan() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> ops.invokeNativeExport(null, new Object(), new Object(), new Object()));
        assertEquals("export driver is not the verified driver type", failure.getMessage());
    }

    @Test
    void theNativeReDriveFailsClosedForANonDriverTypeOnceTheFrameIsPresent() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        assertThrows(
                VerifiedAccessException.class,
                () -> ops.invokeNativeExport(new Object(), new Object(), new Object(), new Object()));
    }

    @Test
    void theFileCacheProbeFailsClosedInsteadOfReportingNoHandles() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        final VerifiedAccessException release =
                assertThrows(VerifiedAccessException.class, () -> ops.releaseFileHandleFor(new File("model.cmo3")));
        assertEquals(FILE_CACHE_INSTANCE, release.alias());

        final VerifiedAccessException diagnostics =
                assertThrows(VerifiedAccessException.class, () -> ops.fileHandleDiagnostics(new File("model.cmo3")));
        assertEquals(FILE_CACHE_INSTANCE, diagnostics.alias());
    }

    @Test
    void theExportDialogProbeFailsClosedForANonDialogOwner() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        assertThrows(VerifiedAccessException.class, () -> ops.isExportDialog(new Object()));
        assertThrows(VerifiedAccessException.class, () -> ops.dialogModelSource(new Object()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void exportCompletionProxyUsesFunction1OnCubism50AndFunction2OnCubism51Plus() {
        final ProtectedExportHostExportSurfaceOps ops50 = new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases("5.0.00"));
        final AtomicReference<File> receivedFile50 = new AtomicReference<>();
        final AtomicReference<List<String>> receivedOutputs50 = new AtomicReference<>();
        final Object proxy50 = ops50.newExportCompletionProxy((file, outputs) -> {
            receivedFile50.set(file);
            receivedOutputs50.set(outputs);
        });
        final Function1<File, Object> fn1 = assertInstanceOf(Function1.class, proxy50);
        final File staged50 = new File("staged-50.moc3");
        fn1.invoke(staged50);
        assertEquals(staged50, receivedFile50.get());
        assertEquals(List.of(), receivedOutputs50.get());

        final ProtectedExportHostExportSurfaceOps ops51 = new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases("5.1.00"));
        final AtomicReference<File> receivedFile51 = new AtomicReference<>();
        final AtomicReference<List<String>> receivedOutputs51 = new AtomicReference<>();
        final Object proxy51 = ops51.newExportCompletionProxy((file, outputs) -> {
            receivedFile51.set(file);
            receivedOutputs51.set(outputs);
        });
        final Function2<File, List<String>, Object> fn2 = assertInstanceOf(Function2.class, proxy51);
        final File staged51 = new File("staged-51.moc3");
        fn2.invoke(staged51, List.of("staged-51.moc3", "staged-51.model3.json"));
        assertEquals(staged51, receivedFile51.get());
        assertEquals(List.of("staged-51.moc3", "staged-51.model3.json"), receivedOutputs51.get());
    }

    @Test
    void stageInMemoryExportStagesSidecarsWithoutEncodingPngsUntilFlush(@TempDir final Path tempDir) throws Exception {
        final int w = 16;
        final int h = 16;
        final int[] page0 = new int[w * h];
        final int[] page1 = new int[w * h];
        for (int i = 0; i < w * h; i++) {
            page0[i] = 0xFF102030 + i;
            page1[i] = 0xFF405060 + i;
        }
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMinimalValidMoc3();
        final CubismMocExportSettings settings = new CubismMocExportSettings(
                0f, 0f, 100f, false, false, false, false, false, false, Optional.empty(), true, false);
        final CubismMocExport export = new CubismMocExport(
                mocBytes,
                List.of(new CubismExportTexture(w, h, page0), new CubismExportTexture(w, h, page1)),
                settings,
                Optional.empty(),
                Optional.of("{\"FileReferences\":{\"Moc\":\"demo.moc3\",\"Textures\":[\"demo.16/texture_00.png\","
                        + "\"demo.16/texture_01.png\"]}}"),
                Optional.empty());

        final Path stagedMoc = tempDir.resolve("demo.moc3");
        final ProtectedExportSurfacePort.StagedMocBundle bundle =
                ProtectedExportHostExportSurfaceOps.stageInMemoryExport(export, stagedMoc.toFile());

        assertTrue(Files.isRegularFile(stagedMoc), ".moc3 must be written immediately during staging");
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.model3.json")), ".model3.json must be written");
        final Path tex0 = tempDir.resolve("demo.16/texture_00.png");
        final Path tex1 = tempDir.resolve("demo.16/texture_01.png");
        assertFalse(Files.exists(tex0), "PNG encoding must be deferred until parallel flush");
        assertFalse(Files.exists(tex1), "PNG encoding must be deferred until parallel flush");
        assertEquals(2, bundle.texturePages().size());
        assertTrue(bundle.texturePages().get(0).isDirty());
        assertTrue(bundle.texturePages().get(1).isDirty());

        ProtectedExportTextureEncoder.writeDirtyPages(bundle.texturePages());
        assertTrue(Files.isRegularFile(tex0));
        assertTrue(Files.isRegularFile(tex1));
        assertFalse(bundle.texturePages().get(0).isDirty());
        assertFalse(bundle.texturePages().get(1).isDirty());

        final BufferedImage img0 = ImageIO.read(tex0.toFile());
        final BufferedImage img1 = ImageIO.read(tex1.toFile());
        assertArrayEquals(page0, img0.getRGB(0, 0, w, h, null, 0, w));
        assertArrayEquals(page1, img1.getRGB(0, 0, w, h, null, 0, w));
    }

    @Test
    void stageInMemoryExportUsesNizimaLayoutAndWritesAllSixCompanionJsons(@TempDir final Path tempDir)
            throws Exception {
        final int w = 32;
        final int h = 16;
        final int[] page0 = new int[w * h];
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMinimalValidMoc3();
        final CubismMocExportSettings settings = new CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                false,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.NIZIMA));
        final CubismMocExport export = new CubismMocExport(
                mocBytes,
                List.of(new CubismExportTexture(w, h, page0)),
                settings,
                Optional.of("{\"Version\":3,\"DisplayInfo\":true}"),
                Optional.of("{\"FileReferences\":{\"Moc\":\"demo.moc3\",\"Textures\":[\"textures/texture_00.png\"]}}"),
                Optional.of("{\"Version\":3,\"Meta\":{\"PhysicsSettingCount\":1}}"),
                Optional.of("{\"Version\":3,\"Settings\":[{\"Id\":\"Default\"}]}"),
                Optional.of("{\"Version\":3,\"Meta\":{\"UserDataCount\":1}}"),
                Optional.of("{\"ParameterSetting\":[{\"Id\":\"ParamAngleX\",\"Setting\":\"MouseX\",\"Weight\":1.0}]}"));

        final Path stagedMoc = tempDir.resolve("demo.moc3");
        final ProtectedExportSurfacePort.StagedMocBundle bundle =
                ProtectedExportHostExportSurfaceOps.stageInMemoryExport(export, stagedMoc.toFile());

        final Path tex0 = tempDir.resolve("textures/texture_00.png");
        assertEquals(1, bundle.texturePages().size());
        assertEquals(
                tex0.toAbsolutePath().normalize(), bundle.texturePages().get(0).path());
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.model3.json")));
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.physics3.json")));
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.cdi3.json")));
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.userdata3.json")));
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.motionsync3.json")));
        assertTrue(Files.isRegularFile(tempDir.resolve("demo.ctc3.json")));
        assertTrue(bundle.stagedPaths()
                .contains(tempDir.resolve("demo.userdata3.json").toString()));
        assertTrue(bundle.stagedPaths()
                .contains(tempDir.resolve("demo.motionsync3.json").toString()));
        assertTrue(
                bundle.stagedPaths().contains(tempDir.resolve("demo.ctc3.json").toString()));
    }

    @Test
    void stageInMemoryExportAndStagingValidationSupportSpacedUnicodeAndUppercaseMocFilenames(
            @TempDir final Path tempDir) throws Exception {
        final int w = 32;
        final int h = 16;
        final int[] page0 = new int[w * h];
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMinimalValidMoc3();
        final CubismMocExportSettings settings = new CubismMocExportSettings(
                0f, 0f, 100f, false, false, false, false, false, false, Optional.empty(), true, false);

        final dev.turboism.sdk.cubism.core.OwnedModel emptyModel =
                (dev.turboism.sdk.cubism.core.OwnedModel) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.core.OwnedModel.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.core.OwnedModel.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "drawables", "parameters", "parts", "deformers", "glues" -> List.of();
                            case "close" -> null;
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        final dev.turboism.sdk.cubism.core.MocLoader stubLoader = data -> new dev.turboism.sdk.cubism.core.OwnedMoc() {
            @Override
            public dev.turboism.sdk.cubism.core.MocVersion version() {
                return dev.turboism.sdk.cubism.core.MocVersion.V5_0;
            }

            @Override
            public dev.turboism.sdk.cubism.core.MocConsistency consistency() {
                return dev.turboism.sdk.cubism.core.MocConsistency.CONSISTENT;
            }

            @Override
            public long nativeHandle() {
                return 1L;
            }

            @Override
            public dev.turboism.sdk.cubism.core.OwnedModel instantiateModel() {
                return emptyModel;
            }

            @Override
            public void close() {}
        };
        final ProtectedExportStaging staging = new ProtectedExportStaging(stubLoader);

        final java.util.Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("My Model.moc3", "My_Model");
        cases.put("avatar.MOC3", "avatar");
        cases.put("模型.moc3", "__");

        int index = 0;
        for (java.util.Map.Entry<String, String> entry : cases.entrySet()) {
            final String targetLeaf = entry.getKey();
            final String expectedStem = entry.getValue();
            final Path caseDir = Files.createDirectory(tempDir.resolve("case-" + (index++)));
            final Path stagedMoc;
            try {
                stagedMoc = caseDir.resolve(targetLeaf);
            } catch (java.nio.file.InvalidPathException e) {
                org.junit.jupiter.api.Assumptions.assumeTrue(
                        !targetLeaf.equals("模型.moc3"),
                        "Filesystem locale does not support Unicode filenames: " + e.getMessage());
                throw e;
            }

            assertEquals(
                    expectedStem,
                    ProtectedExportHostExportSurfaceOps.modelStemFromMocFile(stagedMoc.toFile()),
                    "modelStemFromMocFile must derive sanitized stem for " + targetLeaf);

            final List<CubismExportTexture> textures = List.of(new CubismExportTexture(w, h, page0));
            final dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout layout =
                    dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout.of(
                            expectedStem, targetLeaf, settings, textures, true, false, false, false, false, false);
            assertEquals(targetLeaf, layout.mocFileName());

            final String modelJson = dev.turboism.sdk.json.Json.stringify(java.util.Map.of(
                    "Version",
                    3,
                    "FileReferences",
                    java.util.Map.of("Moc", layout.mocFileName(), "Textures", layout.texturePaths())));
            final CubismMocExport export = new CubismMocExport(
                    mocBytes,
                    textures,
                    settings,
                    Optional.empty(),
                    Optional.of(modelJson),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            final ProtectedExportSurfacePort.StagedMocBundle bundle =
                    ProtectedExportHostExportSurfaceOps.stageInMemoryExport(export, stagedMoc.toFile());
            ProtectedExportTextureEncoder.writeDirtyPages(bundle.texturePages());

            final Path modelJsonPath = caseDir.resolve(expectedStem + ".model3.json");
            assertTrue(Files.isRegularFile(modelJsonPath), "missing model3.json for " + targetLeaf);
            assertTrue(Files.isRegularFile(stagedMoc), "missing staged moc3 for " + targetLeaf);
            final java.util.Map<String, ?> parsed =
                    dev.turboism.sdk.json.Json.parseObject(Files.readString(modelJsonPath));
            @SuppressWarnings("unchecked")
            final java.util.Map<String, ?> fileRefs = (java.util.Map<String, ?>) parsed.get("FileReferences");
            assertEquals(targetLeaf, fileRefs.get("Moc"));
            assertTrue(Files.isRegularFile(caseDir.resolve((String) fileRefs.get("Moc"))));

            final ProtectedExportStaging.Validation validation = staging.validate(
                    stagedMoc.toFile(),
                    bundle.stagedPaths(),
                    java.util.Set.of(),
                    java.util.Map.of(),
                    java.util.Set.of(),
                    java.util.Set.of(),
                    List.of(),
                    List.of(),
                    null);
            assertTrue(
                    validation.valid(),
                    "ProtectedExportStaging.validate must accept " + targetLeaf + " but got: " + validation.failureKey()
                            + " (" + validation.failureDetail() + ")");
        }
    }

    private static ProtectedExportHostExportSurfaceOps ops() {
        return new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases());
    }
}
