package dev.turboism.adapter.cubism.optimization.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTransformer;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.Permissions;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

@ReviewedCubismArtifactTest
class MemoryLeakMitigationTest {

    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final Path DEFAULT_LOCAL_ARTIFACTS = Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    private static final int EXPECTED_REWRITTEN_OWNERS = 34;
    private static final String XVERIFY_ALL_FLAG = "-Xverify:all";
    private static final long VERIFY_TIMEOUT_SECONDS = 30L;
    private static final int DETACHED_REUSE_VBO_ID = 73;
    private static final int LARGE_SUBTREE_CHILD_COUNT = 600;
    private static final int LARGE_SUBTREE_VBO_BASE = 1000;
    private static final String KOTLIN_LAMBDA_SUPER = "kotlin/jvm/internal/Lambda";
    private static final String COMPLETE_PACK_OWNER = "com/live2d/cubism/pack/CECompletePack";
    private static final String UPDATE_PART_PALETTE_METHOD = "updatePartPalette";
    private static final String UPDATE_PART_PALETTE_DESC = "(Z)V";

    private MemoryLeakMitigationBridge activeBridge;
    private boolean registeredAwtGuard;

    @Test
    void onlyDirectDeferredParameterUpdatesCoverTheCanvas() throws Exception {
        final var armed = new PartsPaletteHelper.ParameterRefresh(true);
        final var disarmed = new PartsPaletteHelper.ParameterRefresh(false);
        // Off-EDT is never a canvas-covering parameter refresh, even if depth > 0.
        OptimizationRuntimeSignals.enterParameterRefresh();
        try {
            assertFalse(armed.coversCanvas());
        } finally {
            OptimizationRuntimeSignals.exitParameterRefresh();
        }
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            assertFalse(armed.coversCanvas());
            OptimizationRuntimeSignals.enterParameterRefresh();
            try {
                assertTrue(armed.coversCanvas());
                assertFalse(disarmed.coversCanvas());
                // Nested enter/exit keeps depth > 0 until outer exit.
                OptimizationRuntimeSignals.enterParameterRefresh();
                try {
                    assertTrue(armed.coversCanvas());
                } finally {
                    OptimizationRuntimeSignals.exitParameterRefresh();
                }
                assertTrue(armed.coversCanvas());
                // Async readback suppresses canvas coverage.
                OptimizationRuntimeSignals.setAsyncReadbackActive(true);
                try {
                    assertFalse(armed.coversCanvas());
                } finally {
                    OptimizationRuntimeSignals.setAsyncReadbackActive(false);
                }
                assertTrue(armed.coversCanvas());
            } finally {
                OptimizationRuntimeSignals.exitParameterRefresh();
            }
            assertFalse(armed.coversCanvas());
        });
    }

    @AfterEach
    void tearDown() {
        if (activeBridge != null) {
            activeBridge.close();
            activeBridge = null;
        }
        registeredAwtGuard = false;
    }

    /**
     * Obfuscated owners and members the memory-leak-mitigation table must resolve for every
     * reviewed release. These are the values the target record held as version-range constants
     * before the table owned them, captured here so a table edit cannot silently change a hook.
     */
    private static final List<String[]> RECORDED_OBFUSCATION = List.of(
            row(
                    "5.0.00",
                    "com/live2d/util/d/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/j",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d",
                    "com/live2d/cubism/view/palette/parameter/aj"),
            row(
                    "5.0.01",
                    "com/live2d/util/d/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/j",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d",
                    "com/live2d/cubism/view/palette/parameter/aj"),
            row(
                    "5.0.02",
                    "com/live2d/util/d/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/j",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d",
                    "com/live2d/cubism/view/palette/parameter/aj"),
            row(
                    "5.0.03",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/k",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d",
                    "com/live2d/cubism/view/palette/parameter/al"),
            row(
                    "5.0.04",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/k",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d",
                    "com/live2d/cubism/view/palette/parameter/al"),
            row(
                    "5.0.05",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/o",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/al"),
            row(
                    "5.0.06",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/o",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/al"),
            row(
                    "5.1.00",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/an"),
            row(
                    "5.1.01",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/an"),
            row(
                    "5.1.02",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/ar"),
            row(
                    "5.1.03",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "w",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "s",
                    "com/live2d/cubism/doc/model/parts/k",
                    "com/live2d/cubism/doc/model/parts/j",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d",
                    "com/live2d/cubism/view/palette/parameter/ar"),
            row(
                    "5.2.00",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "x",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "q",
                    "com/live2d/cubism/doc/model/parts/i",
                    "com/live2d/cubism/doc/model/parts/h",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.2.01",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "x",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "q",
                    "com/live2d/cubism/doc/model/parts/i",
                    "com/live2d/cubism/doc/model/parts/h",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.2.02",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "x",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "p",
                    "q",
                    "com/live2d/cubism/doc/model/parts/i",
                    "com/live2d/cubism/doc/model/parts/h",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.2.03",
                    "com/live2d/util/e/m",
                    "com/live2d/graphics3d/rendering/a",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/p",
                    "q",
                    "q",
                    "com/live2d/cubism/doc/model/parts/i",
                    "com/live2d/cubism/doc/model/parts/h",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.3.00",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/s",
                    "q",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.3.01",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/s",
                    "q",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.3.02",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/s",
                    "q",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aD"),
            row(
                    "5.3.03",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/t",
                    "q",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aE"),
            row(
                    "5.3.04",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/t",
                    "r",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aE"),
            row(
                    "5.3.05",
                    "com/live2d/util/f/n",
                    "com/live2d/graphics3d/rendering/b",
                    "y",
                    "com/live2d/cubism/view/palette/deformer/t",
                    "r",
                    "q",
                    "com/live2d/cubism/doc/model/parts/r",
                    "com/live2d/cubism/doc/model/parts/q",
                    "com/live2d/cubism/view/palette/parts/a/a#d,com/live2d/cubism/appCtrlImpl/ui/a/a#d,com/live2d/cubism/view/palette/parameter/dialog/G#d,com/live2d/cubism/view/palette/parameter/dialog/af#i,com/live2d/cubism/doc/animation/ui/a#u,com/live2d/cubism/view/palette/timeline/Utils/v#k",
                    "com/live2d/cubism/view/palette/parameter/aE"));

    private static String[] row(final String... values) {
        return values;
    }

    @Test
    void everyReviewedVersionResolvesTheRecordedObfuscationNames() {
        final Map<String, String[]> expected = new java.util.LinkedHashMap<>();
        for (final String[] entry : RECORDED_OBFUSCATION) {
            expected.put(entry[0], entry);
        }
        assertEquals(ReviewedHostArtifacts.all().size(), expected.size());
        for (final MemoryLeakMitigationTarget target : MemoryLeakMitigationTarget.all()) {
            final String[] entry = expected.get(target.version());
            assertNotNull(entry, "no recorded obfuscation for " + target.version());
            assertEquals(entry[1], target.keyRegistryOwner(), target.version());
            assertEquals(entry[2], target.renderingCacheOwner(), target.version());
            assertEquals(entry[3], target.partsCloseMethod(), target.version());
            assertEquals(entry[4], target.deformerPanelOwner(), target.version());
            assertEquals(entry[5], target.deformerCloseMethod(), target.version());
            assertEquals(entry[6], target.deformerInitFlagField(), target.version());
            assertEquals(entry[7], target.partsTraversalOwner(), target.version());
            assertEquals(entry[8], target.partsNodeOwner(), target.version());
            assertEquals(
                    entry[9],
                    target.staticHolders().stream()
                            .map(holder -> holder.owner() + "#" + holder.field())
                            .collect(java.util.stream.Collectors.joining(",")),
                    target.version());
            assertEquals(entry[10], target.parameterRefreshOwner(), target.version());
        }
    }

    /** Newest reviewed generation, whose obfuscated names the synthetic host fixtures model. */
    private static MemoryLeakMitigationTarget modernTarget() {
        return MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                .orElseThrow();
    }

    @Test
    void everyReviewedArtifactHasAMemoryLeakTargetAndUnknownIsRejected() {
        final List<MemoryLeakMitigationTarget> all = MemoryLeakMitigationTarget.all();
        assertEquals(ReviewedHostArtifacts.all().size(), all.size());
        for (final MemoryLeakMitigationTarget target : all) {
            assertEquals(EXPECTED_REWRITTEN_OWNERS, target.rewrittenOwners().size());
            assertSame(target, MemoryLeakMitigationTarget.of(target.digest()).orElseThrow());
        }
        assertTrue(MemoryLeakMitigationTarget.of(new HostArtifactDigest(1L, "9".repeat(64)))
                .isEmpty());
    }

    @Test
    void transformerFailsClosedOnWrongLoaderWrongSourceOrMissingAnchor() throws Exception {
        final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                .orElseThrow();
        final Path fakeJar = Files.createTempFile("memory-leak-wrong", ".jar");
        final Path otherJar = Files.createTempFile("memory-leak-other", ".jar");
        try {
            final SyntheticHost host = new SyntheticHost(fakeJar);
            final MemoryLeakMitigationTransformer transformer =
                    new MemoryLeakMitigationTransformer(host.loader, fakeJar, target);

            final byte[] writableBytes = host.rawClasses.get(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER);
            assertNull(transformer.transform(
                    null,
                    MemoryLeakMitigationTest.class.getClassLoader(),
                    MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER,
                    null,
                    host.loader.domain,
                    writableBytes));

            final ProtectionDomain wrongDomain = new ProtectionDomain(
                    new CodeSource(otherJar.toUri().toURL(), (java.security.CodeSigner[]) null), new Permissions());
            assertNull(transformer.transform(
                    null,
                    host.loader,
                    MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER,
                    null,
                    wrongDomain,
                    writableBytes));
            assertNotNull(transformer.failure());

            final byte[] drifted = buildSimpleVoidClass(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER, "flush");
            assertNull(transformer.transform(
                    null,
                    host.loader,
                    MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER,
                    null,
                    host.loader.domain,
                    drifted));
            assertTrue(transformer.failure().contains("anchor drift"));
            assertEquals(0, transformer.matches());
        } finally {
            Files.deleteIfExists(fakeJar);
            Files.deleteIfExists(otherJar);
        }
    }

    @Test
    void weavesAllAvailableLocalCubismJarsBindsHandlesAndComposesWithUploadElision() throws Exception {
        final List<Path> jars = findLocalCubismJars();
        assumeTrue(!jars.isEmpty(), "no local Cubism Editor JARs present");

        int checked = 0;
        final Path verifyRoot = Files.createTempDirectory("memory-leak-xverify");
        final List<String> manifestLines = new ArrayList<>();
        try {
            for (int i = 0; i < jars.size(); i++) {
                final Path jarPath = jars.get(i);
                final HostArtifactDigest digest = HostArtifactDigestCache.cached(jarPath);
                final MemoryLeakMitigationTarget target =
                        MemoryLeakMitigationTarget.of(digest).orElse(null);
                if (target == null) {
                    continue;
                }
                checked++;
                final Path patchDir = verifyRoot.resolve(target.version());
                try (var jar = new JarFile(jarPath.toFile());
                        var urlLoader = openHostJarLoader(jarPath)) {
                    final ProtectionDomain domain = new ProtectionDomain(
                            new CodeSource(jarPath.toUri().toURL(), (java.security.cert.Certificate[]) null), null);
                    final MemoryLeakMitigationTransformer transformer =
                            new MemoryLeakMitigationTransformer(urlLoader, jarPath, target);

                    for (final String owner : target.rewrittenOwners()) {
                        final byte[] raw = readJarEntry(jar, owner + ".class");
                        assertNotNull(raw, "missing " + owner + " in " + target.version());
                        final byte[] woven = transformer.transform(null, urlLoader, owner, null, domain, raw);
                        assertNotNull(
                                woven,
                                () -> "transform failed on " + target.version() + " " + owner + ": "
                                        + transformer.failure());
                        new ClassReader(woven).accept(new org.objectweb.asm.ClassVisitor(ASM9) {}, 0);
                        writePatchedClass(patchDir, owner, woven);
                        manifestLines.add(target.version() + "\t" + jarPath + "\t" + patchDir + "\t" + owner);
                    }
                    assertEquals(EXPECTED_REWRITTEN_OWNERS, transformer.matches(), target.version());
                    assertEquals(MemoryLeakMitigationTransformer.EXPECTED_SITES, transformer.sites(), target.version());
                    assertNull(transformer.failure(), target.version());

                    final byte[] refreshCallbackBytes = readJarEntry(jar, target.parameterRefreshOwner() + ".class");
                    assertNotNull(
                            refreshCallbackBytes,
                            "missing parameterRefreshOwner " + target.parameterRefreshOwner() + " in "
                                    + target.version());
                    assertParameterRefreshCallback(refreshCallbackBytes, target.version());

                    try (MemoryLeakMitigationBridge bridge = new MemoryLeakMitigationBridge(urlLoader, target)) {
                        bridge.install();
                        assertNotNull(bridge.snapshot());
                    }

                    if (i == 0 || "5.3.02".equals(target.version()) || i == jars.size() - 1) {
                        // Verify composition when SkippedFrameUploadElisionTransformer runs before us on mesh/a/{b,c}.
                        for (final String vboOwner : SkippedFrameUploadElisionTarget.OWNERS) {
                            final byte[] vboBytes = readJarEntry(jar, vboOwner + ".class");
                            final SkippedFrameUploadElisionTransformer uploadTx =
                                    new SkippedFrameUploadElisionTransformer(urlLoader, jarPath, vboBytes, vboOwner);
                            final byte[] afterUpload =
                                    uploadTx.transform(null, urlLoader, vboOwner, null, domain, vboBytes);
                            assertNotNull(afterUpload, uploadTx.failure());
                            final MemoryLeakMitigationTransformer composedTx =
                                    new MemoryLeakMitigationTransformer(urlLoader, jarPath, target);
                            final byte[] afterLeakFix =
                                    composedTx.transform(null, urlLoader, vboOwner, null, domain, afterUpload);
                            assertNotNull(afterLeakFix, composedTx.failure());
                        }

                        // Verify composition with EditDragResponsivenessTransformer across drag deferral & deformer
                        // panel.
                        final EditDragResponsivenessTarget dragTarget =
                                EditDragResponsivenessTarget.of(digest).orElse(null);
                        if (dragTarget != null) {
                            final Path composedDir = verifyRoot.resolve(target.version() + "-composed");
                            final Map<String, byte[]> dragRefs = new LinkedHashMap<>();
                            for (final String dragOwner : dragTarget.targetClasses()) {
                                dragRefs.put(dragOwner, readJarEntry(jar, dragOwner + ".class"));
                            }
                            final EditDragResponsivenessTransformer dragTx =
                                    new EditDragResponsivenessTransformer(urlLoader, jarPath, dragRefs, dragTarget);
                            final MemoryLeakMitigationTransformer composedWithDragTx =
                                    new MemoryLeakMitigationTransformer(urlLoader, jarPath, target);
                            for (final String owner : List.of(
                                    EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER,
                                    EditDragResponsivenessTarget.WIDGET_OWNER,
                                    EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER,
                                    EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER,
                                    EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER,
                                    EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER,
                                    target.deformerPanelOwner())) {
                                final byte[] origBytes = readJarEntry(jar, owner + ".class");
                                final byte[] afterDrag =
                                        dragTx.transform(null, urlLoader, owner, null, domain, origBytes);
                                final byte[] cur = afterDrag != null ? afterDrag : origBytes;
                                final byte[] afterMem =
                                        composedWithDragTx.transform(null, urlLoader, owner, null, domain, cur);
                                final byte[] finalBytes = afterMem != null ? afterMem : cur;
                                new ClassReader(finalBytes).accept(new org.objectweb.asm.ClassVisitor(ASM9) {}, 0);
                                writePatchedClass(composedDir, owner, finalBytes);
                                manifestLines.add(
                                        target.version() + "-composed\t" + jarPath + "\t" + composedDir + "\t" + owner);
                            }
                            assertNull(dragTx.failure(), dragTx::failure);
                            assertNull(composedWithDragTx.failure(), composedWithDragTx::failure);
                        }
                    }
                }
            }
            assertTrue(checked > 0, "expected at least one reviewed JAR to match");
            final Path manifestFile = verifyRoot.resolve("verify-manifest.txt");
            Files.write(manifestFile, manifestLines);
            runStrictVerifySubprocess(manifestFile, manifestLines.size());
        } finally {
            try (var walk = Files.walk(verifyRoot)) {
                for (final Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    @Test
    void partsTreeReplacementAndRebuildReuseEliminateListenerLeakAndAllocStorm() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-parts", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);

            final Class<?> keyRegCls = host.load(modernTarget().keyRegistryOwner());
            final Map<?, ?> keyRegistry = (Map<?, ?>) keyRegCls.getField("e").get(null);
            final Class<?> docCls = host.load("com/live2d/cubism/doc/modeling/CModelingDocument");
            final Object doc = docCls.getConstructor().newInstance();
            final Object model = host.load("com/live2d/cubism/doc/model/CModel")
                    .getConstructor()
                    .newInstance();
            final Object vc = host.load(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object pack = host.load("com/live2d/cubism/pack/CECompletePack")
                    .getConstructor()
                    .newInstance();

            final Class<?> panelCls = host.load(MemoryLeakMitigationTarget.PARTS_PANEL_OWNER);
            final Object panel = panelCls.getConstructor(pack.getClass(), docCls, model.getClass(), vc.getClass())
                    .newInstance(pack, doc, model, vc);

            // Initial build creates Tree1 + KeyListener registered in keyRegistry.e, and reuses it on unchanged
            // rebuilds.
            final WeakReference<Object> tree1Ref = buildAndVerifyInitialPartsTree(panel, panelCls, keyRegistry);

            // Changing part name invalidates fingerprint -> rebuilds Tree2 and detaches Tree1 KeyListener.
            host.renameFirstPart(panel, "RenamedPart");
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree2 = panelCls.getField("b").get(panel);
            assertNotNull(tree2);
            assertFalse(tree2 == tree1Ref.get());
            assertEquals(1, keyRegistry.size());
            assertTrue(activeBridge.snapshot().get("partsTreesDetached") >= 1L);

            forceGcUntilCollected(tree1Ref);
            assertNull(tree1Ref.get(), "old CPartsTreeTable must be collectable after replacement");

            // The tree node caches visibility and lock state, so a toggle from another palette
            // must invalidate the fingerprint and rebuild the Parts tree.
            final Object firstPart = ((List<?>) panelCls.getMethod("t").invoke(panel)).get(0);
            firstPart.getClass().getMethod("setVisible", boolean.class).invoke(firstPart, false);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree3 = panelCls.getField("b").get(panel);
            assertFalse(tree3 == tree2);
            firstPart.getClass().getMethod("setLocked", boolean.class).invoke(firstPart, true);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree4 = panelCls.getField("b").get(panel);
            assertFalse(tree4 == tree3);

            // CPartsTreeTable nodes cache calculated draw order on construction, so changing
            // either a Part or ArtMesh draw order must invalidate the fingerprint and rebuild.
            final int initialDrawOrder = 500;
            final int updatedPartDrawOrder = 638;
            final int updatedMeshDrawOrder = 720;
            final Object firstPartGuid =
                    firstPart.getClass().getMethod("getGuid").invoke(firstPart);
            final Object partInstance = host.load("com/live2d/cubism/doc/model/parts/CPart")
                    .getConstructor()
                    .newInstance();
            partInstance.getClass().getField("drawOrder").setInt(partInstance, initialDrawOrder);
            @SuppressWarnings("unchecked")
            final Map<Object, Object> partByGuid = (Map<Object, Object>)
                    model.getClass().getField("partByGuid").get(model);
            partByGuid.put(firstPartGuid, partInstance);

            final Object meshChild = host.load("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource")
                    .getConstructor()
                    .newInstance();
            final Object meshGuid =
                    host.load("com/live2d/type/CGuid").getConstructor().newInstance();
            meshChild.getClass().getField("guid").set(meshChild, meshGuid);
            meshChild.getClass().getField("id").set(meshChild, meshGuid);
            final Object drawableInstance = host.load("com/live2d/cubism/doc/model/drawable/ACDrawable")
                    .getConstructor()
                    .newInstance();
            drawableInstance.getClass().getField("drawOrder").setInt(drawableInstance, initialDrawOrder);
            @SuppressWarnings("unchecked")
            final Map<Object, Object> drawableByGuid = (Map<Object, Object>)
                    model.getClass().getField("drawableByGuid").get(model);
            drawableByGuid.put(meshGuid, drawableInstance);
            final Object aliasChild = host.load("com/live2d/cubism/doc/model/alias/CAliasSource")
                    .getConstructor()
                    .newInstance();
            final Object aliasGuid = aliasChild.getClass().getMethod("getGuid").invoke(aliasChild);
            final Object aliasInstance = host.load("com/live2d/cubism/doc/model/alias/CAlias")
                    .getConstructor()
                    .newInstance();
            aliasInstance.getClass().getField("drawOrder").setInt(aliasInstance, initialDrawOrder);
            @SuppressWarnings("unchecked")
            final Map<Object, Object> aliasByGuid = (Map<Object, Object>)
                    model.getClass().getField("aliasByGuid").get(model);
            aliasByGuid.put(aliasGuid, aliasInstance);
            final Method addChildMethod = firstPart
                    .getClass()
                    .getMethod("addChild", host.load(MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_OWNER), int.class);
            addChildMethod.invoke(firstPart, meshChild, 0);
            addChildMethod.invoke(firstPart, aliasChild, 1);

            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree5 = panelCls.getField("b").get(panel);
            assertFalse(tree5 == tree4);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            assertSame(tree5, panelCls.getField("b").get(panel));

            final Object partForm = host.load(MemoryLeakMitigationTarget.PART_FORM_OWNER)
                    .getConstructor()
                    .newInstance();
            partForm.getClass().getField("drawOrder").setInt(partForm, initialDrawOrder);
            partInstance.getClass().getField("drawOrder").setInt(partInstance, updatedPartDrawOrder);
            partForm.getClass().getMethod("setDrawOrder", int.class).invoke(partForm, updatedPartDrawOrder);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree6 = panelCls.getField("b").get(panel);
            assertFalse(tree6 == tree5);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            assertSame(tree6, panelCls.getField("b").get(panel));

            final Object drawableForm = host.load(MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER)
                    .getConstructor()
                    .newInstance();
            drawableForm.getClass().getField("drawOrder").setInt(drawableForm, initialDrawOrder);
            drawableInstance.getClass().getField("drawOrder").setInt(drawableInstance, updatedMeshDrawOrder);
            drawableForm.getClass().getMethod("setDrawOrder", int.class).invoke(drawableForm, updatedMeshDrawOrder);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree7 = panelCls.getField("b").get(panel);
            assertFalse(tree7 == tree6);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            assertSame(tree7, panelCls.getField("b").get(panel));

            final int updatedAliasDrawOrder = 810;
            aliasInstance.getClass().getField("drawOrder").setInt(aliasInstance, updatedAliasDrawOrder);
            final Object modelSource = docCls.getField("src").get(doc);
            modelSource.getClass().getMethod("updateModelInstances").invoke(modelSource);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            final Object tree8 = panelCls.getField("b").get(panel);
            assertFalse(tree8 == tree7);
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            assertSame(tree8, panelCls.getField("b").get(panel));

            // Closing parts panel detaches the remaining tree's KeyListener and resets init flag B before nulling b.
            panelCls.getMethod("y").invoke(panel);
            assertEquals(0, keyRegistry.size());
            assertNull(panelCls.getField("b").get(panel));
            assertFalse(panelCls.getField("B").getBoolean(panel));

            // Reopening a model calls b(ZZ) after close; without resetting B, Kotlin's x()->k() throws on null b.
            panelCls.getMethod("b", boolean.class, boolean.class).invoke(panel, false, false);
            assertNotNull(panelCls.getField("b").get(panel));
            assertTrue(panelCls.getField("B").getBoolean(panel));
            assertEquals(1, keyRegistry.size());
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void deformerTreeRebuildSkipAndInvalidationAndLifecycleWorkCleanly() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-deformer", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> keyRegCls = host.load(modernTarget().keyRegistryOwner());
            final Map<?, ?> keyRegistry = (Map<?, ?>) keyRegCls.getField("e").get(null);
            final Class<?> docCls = host.load(MemoryLeakMitigationTarget.MODELING_DOC_OWNER);
            final Object doc1 = docCls.getConstructor().newInstance();
            final Object doc2 = docCls.getConstructor().newInstance();
            final Object model = host.load("com/live2d/cubism/doc/model/CModel")
                    .getConstructor()
                    .newInstance();
            final Object modelSource = host.load(MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object modelingVc = host.load("com/live2d/cubism/view/context/CEViewContext_ModelingView")
                    .getConstructor()
                    .newInstance();
            final Object nonModelingVc = host.load(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object pack = host.load("com/live2d/cubism/pack/CECompletePack")
                    .getConstructor()
                    .newInstance();

            final Class<?> panelCls = host.load(modernTarget().deformerPanelOwner());
            final Object panel = panelCls.getConstructor(
                            pack.getClass(),
                            docCls,
                            model.getClass(),
                            modelSource.getClass(),
                            host.load(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER))
                    .newInstance(pack, doc1, model, modelSource, modelingVc);
            final Method updateMethod = panelCls.getMethod("a", boolean.class);
            final Field treeField = panelCls.getField("b");
            final Field initField = panelCls.getField("q");
            final Field rebuildCountField = panelCls.getField("rebuildCount");

            // Populate model deformer/artMesh/part hierarchy.
            final Object defSrc = host.load("com/live2d/cubism/doc/model/deformer/ACDeformerSource")
                    .getConstructor()
                    .newInstance();
            final Object deformer = host.load("com/live2d/cubism/doc/model/deformer/ACDeformer")
                    .getConstructor(defSrc.getClass())
                    .newInstance(defSrc);
            final Object meshSrc = host.load("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource")
                    .getConstructor()
                    .newInstance();
            final Object artMesh = host.load("com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh")
                    .getConstructor(meshSrc.getClass())
                    .newInstance(meshSrc);
            final Object part1 = host.load("com/live2d/cubism/doc/model/parts/CPartSource")
                    .getConstructor()
                    .newInstance();
            final Object part2 = host.load("com/live2d/cubism/doc/model/parts/CPartSource")
                    .getConstructor()
                    .newInstance();
            @SuppressWarnings("unchecked")
            final List<Object> deformers =
                    (List<Object>) model.getClass().getMethod("getAllDeformers").invoke(model);
            deformers.add(deformer);
            @SuppressWarnings("unchecked")
            final List<Object> meshes =
                    (List<Object>) model.getClass().getMethod("getAllArtMeshes").invoke(model);
            meshes.add(artMesh);
            @SuppressWarnings("unchecked")
            final List<Object> parts = (List<Object>)
                    modelSource.getClass().getMethod("getAllParts").invoke(modelSource);
            parts.add(part1);
            parts.add(part2);
            final Object rootPart =
                    modelSource.getClass().getMethod("getRootPart").invoke(modelSource);
            @SuppressWarnings("unchecked")
            final List<Object> rootChildGuids = (List<Object>)
                    rootPart.getClass().getMethod("getChildGuids").invoke(rootPart);
            final Object g1 =
                    host.load("com/live2d/type/CGuid").getConstructor().newInstance();
            g1.getClass().getField("idStr").set(g1, "part-guid-1");
            final Object g2 =
                    host.load("com/live2d/type/CGuid").getConstructor().newInstance();
            g2.getClass().getField("idStr").set(g2, "part-guid-2");
            rootChildGuids.add(g1);
            rootChildGuids.add(g2);

            // Non-modeling view context must fail closed without throwing or reusing.
            panelCls.getField("vc").set(panel, nonModelingVc);
            updateMethod.invoke(panel, true);
            assertEquals(1, rebuildCountField.getInt(panel));

            // First modeling update builds Tree1 (detaches non-modeling Tree0); repeated updates skip rebuild cleanly.
            panelCls.getField("vc").set(panel, modelingVc);
            updateMethod.invoke(panel, true);
            final Object tree1 = treeField.get(panel);
            assertNotNull(tree1);
            assertTrue(initField.getBoolean(panel));
            assertEquals(2, rebuildCountField.getInt(panel));
            assertEquals(1L, activeBridge.snapshot().get("deformerTreesDetached"));
            assertEquals(1, keyRegistry.size());

            updateMethod.invoke(panel, true);
            updateMethod.invoke(panel, false);
            assertSame(tree1, treeField.get(panel));
            assertEquals(2, rebuildCountField.getInt(panel));
            assertEquals(2L, activeBridge.snapshot().get("deformerTreesReused"));

            // Rename invalidates fingerprint and triggers rebuild + old tree detach.
            defSrc.getClass().getMethod("setLocalName", String.class).invoke(defSrc, "RenamedDeformer");
            updateMethod.invoke(panel, true);
            final Object tree2 = treeField.get(panel);
            assertFalse(tree2 == tree1);
            assertEquals(3, rebuildCountField.getInt(panel));
            assertEquals(2L, activeBridge.snapshot().get("deformerTreesDetached"));
            assertEquals(1, keyRegistry.size());

            // Reparenting deformer invalidates fingerprint -> rebuilds.
            final Class<?> defGuidCls = host.load("com/live2d/type/CDeformerGuid");
            final Object parentGuid = defGuidCls.getConstructor().newInstance();
            parentGuid.getClass().getField("idStr").set(parentGuid, "new-parent-guid");
            defSrc.getClass().getMethod("setTargetDeformerGuid", defGuidCls).invoke(defSrc, parentGuid);
            updateMethod.invoke(panel, true);
            final Object tree3 = treeField.get(panel);
            assertFalse(tree3 == tree2);
            assertEquals(4, rebuildCountField.getInt(panel));

            // Reordering child GUIDs under rootPart invalidates fingerprint -> rebuilds.
            rootChildGuids.set(0, g2);
            rootChildGuids.set(1, g1);
            rootPart.getClass().getMethod("removeChildAt", int.class).invoke(rootPart, 0);
            updateMethod.invoke(panel, true);
            final Object tree4 = treeField.get(panel);
            assertFalse(tree4 == tree3);
            assertEquals(5, rebuildCountField.getInt(panel));

            // Toggling visibility or lock state invalidates fingerprint -> rebuilds.
            meshSrc.getClass().getMethod("setVisible", boolean.class).invoke(meshSrc, false);
            updateMethod.invoke(panel, true);
            final Object tree5 = treeField.get(panel);
            assertFalse(tree5 == tree4);
            meshSrc.getClass().getMethod("setLocked", boolean.class).invoke(meshSrc, true);
            updateMethod.invoke(panel, true);
            final Object tree6 = treeField.get(panel);
            assertFalse(tree6 == tree5);

            // Panel filter boolean change & document switch invalidate fingerprint -> rebuilds.
            final WeakReference<Object> staleTreeRef =
                    toggleDeformerFilterAndSwitchDoc(panel, panelCls, tree6, doc2, updateMethod, treeField);
            forceGcUntilCollected(staleTreeRef);
            assertNull(staleTreeRef.get(), "replaced CDeformerTreeTable must be collectable");

            // Closing panel detaches remaining tree KeyListener and resets init flag before reopening.
            panelCls.getMethod(modernTarget().deformerCloseMethod()).invoke(panel);
            assertEquals(0, keyRegistry.size());
            assertNull(treeField.get(panel));
            assertFalse(initField.getBoolean(panel));

            // Reopening builds fresh tree cleanly.
            updateMethod.invoke(panel, true);
            assertNotNull(treeField.get(panel));
            assertTrue(initField.getBoolean(panel));
            assertEquals(1, keyRegistry.size());
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void epochFastPathSkipsModelTraversalAndUnrelatedBumpFallsBackCleanly() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-epoch-fastpath", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> docCls = host.load(MemoryLeakMitigationTarget.MODELING_DOC_OWNER);
            final Object doc = docCls.getConstructor().newInstance();
            final Object model = host.load("com/live2d/cubism/doc/model/CModel")
                    .getConstructor()
                    .newInstance();
            final Object modelSource = host.load(MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object modelingVc = host.load("com/live2d/cubism/view/context/CEViewContext_ModelingView")
                    .getConstructor()
                    .newInstance();
            final Object pack = host.load("com/live2d/cubism/pack/CECompletePack")
                    .getConstructor()
                    .newInstance();

            final Class<?> partsPanelCls = host.load(MemoryLeakMitigationTarget.PARTS_PANEL_OWNER);
            final Object partsPanel = partsPanelCls
                    .getConstructor(
                            pack.getClass(),
                            docCls,
                            model.getClass(),
                            host.load(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER))
                    .newInstance(pack, doc, model, modelingVc);
            final Class<?> deformerPanelCls = host.load(modernTarget().deformerPanelOwner());
            final Object deformerPanel = deformerPanelCls
                    .getConstructor(
                            pack.getClass(),
                            docCls,
                            model.getClass(),
                            modelSource.getClass(),
                            host.load(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER))
                    .newInstance(pack, doc, model, modelSource, modelingVc);

            final List<?> parts = (List<?>) partsPanelCls.getMethod("t").invoke(partsPanel);
            final Object firstPart = parts.get(0);
            final Field getLocalNameCallsField = firstPart.getClass().getField("getLocalNameCalls");

            // Initial build populates caches.
            partsPanelCls.getMethod("b", boolean.class, boolean.class).invoke(partsPanel, false, false);
            deformerPanelCls.getMethod("a", boolean.class).invoke(deformerPanel, true);
            final Object partsTree = partsPanelCls.getField("b").get(partsPanel);
            final Object deformerTree = deformerPanelCls.getField("b").get(deformerPanel);
            assertTrue(getLocalNameCallsField.getInt(firstPart) > 0);

            // Reset getter counter: repeated refreshes must hit O(1) epoch fast path with ZERO traversal.
            getLocalNameCallsField.setInt(firstPart, 0);
            partsPanelCls.getMethod("b", boolean.class, boolean.class).invoke(partsPanel, false, false);
            partsPanelCls.getMethod("b", boolean.class, boolean.class).invoke(partsPanel, false, false);
            deformerPanelCls.getMethod("a", boolean.class).invoke(deformerPanel, true);
            deformerPanelCls.getMethod("a", boolean.class).invoke(deformerPanel, false);

            assertSame(partsTree, partsPanelCls.getField("b").get(partsPanel));
            assertSame(deformerTree, deformerPanelCls.getField("b").get(deformerPanel));
            assertEquals(0, getLocalNameCallsField.getInt(firstPart), "O(1) fast path must not traverse model");
            assertEquals(2L, activeBridge.snapshot().get("partsEpochFastHits"));
            assertEquals(0L, activeBridge.snapshot().get("partsFingerprintFallbacks"));
            assertEquals(2L, activeBridge.snapshot().get("deformerEpochFastHits"));
            assertEquals(0L, activeBridge.snapshot().get("deformerFingerprintFallbacks"));

            // Unrelated epoch bump triggers Level-2 fallback, preserves trees, and re-arms O(1) fast path.
            OptimizationRuntimeSignals.bumpPaletteModelEpoch();
            partsPanelCls.getMethod("b", boolean.class, boolean.class).invoke(partsPanel, false, false);
            deformerPanelCls.getMethod("a", boolean.class).invoke(deformerPanel, true);
            assertSame(partsTree, partsPanelCls.getField("b").get(partsPanel));
            assertSame(deformerTree, deformerPanelCls.getField("b").get(deformerPanel));
            assertEquals(1L, activeBridge.snapshot().get("partsFingerprintFallbacks"));
            assertEquals(1L, activeBridge.snapshot().get("deformerFingerprintFallbacks"));

            // Subsequent refresh returns to O(1) fast path without model traversal.
            getLocalNameCallsField.setInt(firstPart, 0);
            partsPanelCls.getMethod("b", boolean.class, boolean.class).invoke(partsPanel, false, false);
            deformerPanelCls.getMethod("a", boolean.class).invoke(deformerPanel, true);
            assertEquals(0, getLocalNameCallsField.getInt(firstPart));
            assertEquals(3L, activeBridge.snapshot().get("partsEpochFastHits"));
            assertEquals(3L, activeBridge.snapshot().get("deformerEpochFastHits"));
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void parameterRefreshInvokeWovenWithTryFinallyMaintainsThreadLocalDepth() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-param-refresh", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> refreshCls = host.load(modernTarget().parameterRefreshOwner());
            final Object callback = refreshCls.getConstructor().newInstance();
            final Method invokeMethod = refreshCls.getMethod("invoke");
            final Field actionField = refreshCls.getField("action");

            assertFalse(OptimizationRuntimeSignals.isInParameterRefresh());
            final AtomicBoolean observedInside = new AtomicBoolean(false);
            final AtomicBoolean observedNested = new AtomicBoolean(false);
            actionField.set(callback, (Runnable) () -> {
                observedInside.set(OptimizationRuntimeSignals.isInParameterRefresh());
                try {
                    final Object inner = refreshCls.getConstructor().newInstance();
                    actionField.set(inner, (Runnable)
                            () -> observedNested.set(OptimizationRuntimeSignals.isInParameterRefresh()));
                    invokeMethod.invoke(inner);
                    assertTrue(OptimizationRuntimeSignals.isInParameterRefresh());
                } catch (final Exception failure) {
                    throw new RuntimeException(failure);
                }
            });
            invokeMethod.invoke(callback);
            assertTrue(observedInside.get());
            assertTrue(observedNested.get());
            assertFalse(OptimizationRuntimeSignals.isInParameterRefresh());

            // Exception inside invoke() must still unwind ThreadLocal depth cleanly via bytecode try/finally.
            actionField.set(callback, (Runnable) () -> {
                assertTrue(OptimizationRuntimeSignals.isInParameterRefresh());
                throw new IllegalStateException("simulated refresh failure");
            });
            boolean threw = false;
            try {
                invokeMethod.invoke(callback);
            } catch (final java.lang.reflect.InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof IllegalStateException);
                threw = true;
            }
            assertTrue(threw);
            assertFalse(OptimizationRuntimeSignals.isInParameterRefresh());
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void drawOrderInterpolationWithoutNetChangeDoesNotBumpEpochWhileRealChangeDoes() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-draw-order", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> drawableFormCls = host.load(MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER);
            final Object drawableForm = drawableFormCls.getConstructor().newInstance();
            drawableFormCls.getField("drawOrder").setInt(drawableForm, 500);

            final Method drawableSetZero = drawableFormCls.getMethod("setZero");
            final Method drawableSetOrder = drawableFormCls.getMethod("setDrawOrder", int.class);

            final long epochStart = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            // Interpolation 500 -> setZero(0) -> postBlend(500): net zero change -> NO epoch bump!
            drawableSetZero.invoke(drawableForm);
            drawableSetOrder.invoke(drawableForm, 500);
            assertEquals(epochStart, OptimizationRuntimeSignals.currentPaletteModelEpoch());

            // Interpolation 500 -> setZero(0) -> postBlend(550): real change -> bumps epoch!
            drawableSetZero.invoke(drawableForm);
            drawableSetOrder.invoke(drawableForm, 550);
            final long epochAfterChange = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            assertTrue(epochAfterChange > epochStart);

            // Interpolation 550 -> setZero(0) -> postBlend(0): real change to zero -> bumps epoch!
            drawableSetZero.invoke(drawableForm);
            drawableSetOrder.invoke(drawableForm, 0);
            final long epochAfterZeroChange = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            assertTrue(epochAfterZeroChange > epochAfterChange);

            // Direct unchanged setDrawOrder(0) -> NO bump; direct change to 300 -> bumps epoch!
            drawableSetOrder.invoke(drawableForm, 0);
            assertEquals(epochAfterZeroChange, OptimizationRuntimeSignals.currentPaletteModelEpoch());
            drawableSetOrder.invoke(drawableForm, 300);
            final long epochAfterDirect = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            assertTrue(epochAfterDirect > epochAfterZeroChange);
            drawableSetOrder.invoke(drawableForm, 300);
            assertEquals(epochAfterDirect, OptimizationRuntimeSignals.currentPaletteModelEpoch());

            // CPartForm interpolate(grid, list) -> setDrawOrder(0) -> postBlend(500) vs 600.
            final Class<?> partFormCls = host.load(MemoryLeakMitigationTarget.PART_FORM_OWNER);
            final Object partForm = partFormCls.getConstructor().newInstance();
            partFormCls.getField("drawOrder").setInt(partForm, 500);
            final Method partInterpolate = partFormCls.getMethod(
                    "interpolate", host.load("com/live2d/cubism/doc/model/interpolator/KeyformGridSource"), List.class);
            final Method partSetOrder = partFormCls.getMethod("setDrawOrder", int.class);

            partInterpolate.invoke(partForm, null, List.of());
            partSetOrder.invoke(partForm, 500);
            assertEquals(epochAfterDirect, OptimizationRuntimeSignals.currentPaletteModelEpoch());

            partInterpolate.invoke(partForm, null, List.of());
            partSetOrder.invoke(partForm, 600);
            assertTrue(OptimizationRuntimeSignals.currentPaletteModelEpoch() > epochAfterDirect);
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void legacyPre53PaletteSelectionSyncSkipsPrivateButtonMethodsAndRefreshesDeformerNodes() throws Throwable {
        // Legacy 5.0-5.2 deformer handler declares private h() for button state and public g() for tree paths.
        final class LegacyDeformerHandler {
            final ArrayList<Object> j = new ArrayList<>();
            boolean privateHCalled;
            boolean publicGCalled;

            @SuppressWarnings("unused")
            private void h() {
                privateHCalled = true;
            }

            @SuppressWarnings("unused")
            public void g() {
                publicGCalled = true;
            }
        }
        // Legacy 5.0-5.2 parts handler declares private f() for button state and public e() for selection sync.
        final class LegacyPartsHandler {
            boolean privateFCalled;
            boolean publicECalled;

            @SuppressWarnings("unused")
            private void f() {
                privateFCalled = true;
            }

            @SuppressWarnings("unused")
            public void e() {
                publicECalled = true;
            }
        }

        final dev.turboism.mapping.verification.resolver.HostTableHandleBinder deformerBinder =
                dev.turboism.mapping.verification.resolver.HostTableHandleBinder.forLoader(
                        "deformer-palette", LegacyDeformerHandler.class.getClassLoader());
        assertFalse(deformerBinder.hasPublicVirtualMethod(LegacyDeformerHandler.class, "handlerSyncSelection"));
        assertTrue(deformerBinder.hasPublicVirtualMethod(LegacyDeformerHandler.class, "handlerSyncTreeSelection"));
        final java.lang.invoke.MethodHandle deformerTreeSync = deformerBinder.virtual(
                LegacyDeformerHandler.class,
                "handlerSyncTreeSelection",
                java.lang.invoke.MethodType.methodType(void.class, Object.class));

        final LegacyDeformerHandler deformerHandler = new LegacyDeformerHandler();
        final javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        final javax.swing.tree.DefaultMutableTreeNode staleNode = new javax.swing.tree.DefaultMutableTreeNode("stale");
        final javax.swing.tree.DefaultMutableTreeNode activeNode =
                new javax.swing.tree.DefaultMutableTreeNode("active");
        root.add(staleNode);
        root.add(activeNode);
        final javax.swing.JTree jTree = new javax.swing.JTree(root);
        jTree.setSelectionPath(new javax.swing.tree.TreePath(new Object[] {root, activeNode}));
        deformerHandler.j.add(staleNode);

        deformerTreeSync.invokeExact((Object) deformerHandler);
        final dev.turboism.core.reflect.HostHandles.HostField listField =
                TreeTableSupport.findOptionalUniqueFieldByAssignableType(LegacyDeformerHandler.class, ArrayList.class);
        assertNotNull(listField);
        TreeTableSupport.syncSelectionListFromTree(
                deformerHandler, listField, jTree, javax.swing.tree.DefaultMutableTreeNode.class);

        assertFalse(deformerHandler.privateHCalled);
        assertTrue(deformerHandler.publicGCalled);
        assertEquals(List.of(activeNode), deformerHandler.j);

        final dev.turboism.mapping.verification.resolver.HostTableHandleBinder partsBinder =
                dev.turboism.mapping.verification.resolver.HostTableHandleBinder.forLoader(
                        "parts-palette", LegacyPartsHandler.class.getClassLoader());
        assertFalse(partsBinder.hasPublicVirtualMethod(LegacyPartsHandler.class, "interactionFullSync"));
        assertTrue(partsBinder.hasPublicVirtualMethod(LegacyPartsHandler.class, "interactionLegacySync"));
        final java.lang.invoke.MethodHandle partsSync = partsBinder.virtual(
                LegacyPartsHandler.class,
                "interactionLegacySync",
                java.lang.invoke.MethodType.methodType(void.class, Object.class));
        final LegacyPartsHandler partsHandler = new LegacyPartsHandler();
        partsSync.invokeExact((Object) partsHandler);
        assertFalse(partsHandler.privateFCalled);
        assertTrue(partsHandler.publicECalled);
    }

    @Test
    void vboReuseContextQueueDrainSubtreeReleaseAndContextPruningPreventGlLeaks() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-gl", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);

            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx2 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Object gl2 = glImplCls.getConstructor(ctxCls).newInstance(ctx2);

            // Activate ctx1 and create/upload VBO on gl1.
            currentCtxField.set(null, ctx1);
            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Object vbo = floatBufCls.getConstructor().newInstance();
            final Method uploadMethod =
                    floatBufCls.getDeclaredMethod("b", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER), int.class);
            uploadMethod.setAccessible(true);

            // Initial upload generates buffer #1 on gl1.
            uploadMethod.invoke(vbo, gl1, 1);
            assertEquals(1, glImplCls.getField("gens").getInt(gl1));
            assertEquals(0, glImplCls.getField("deletes").getInt(gl1));
            floatBufCls
                    .getMethod("a", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER))
                    .invoke(vbo, gl1);

            // Reallocate trigger (j() == true) with same GL1 reuses VBO ID without glDeleteBuffers/glGenBuffers.
            floatBufCls.getMethod("c", boolean.class).invoke(vbo, true);
            uploadMethod.invoke(vbo, gl1, 1);
            assertEquals(1, glImplCls.getField("gens").getInt(gl1));
            assertEquals(0, glImplCls.getField("deletes").getInt(gl1));
            assertEquals(1L, activeBridge.snapshot().get("vbosReused"));

            // Context switch to ctx2 queues gl1's VBO cleanly instead of calling gl1.glDeleteBuffers on ctx2!
            currentCtxField.set(null, ctx2);
            uploadMethod.invoke(vbo, gl2, 1);
            assertEquals(1L, activeBridge.snapshot().get("vbosQueued"));
            assertEquals(0, glImplCls.getField("deletes").getInt(gl2));
            assertEquals(0, glImplCls.getField("deletes").getInt(gl1));

            // Returning to ctx1 drains ctx1's deferred queue via gl1.glDeleteBuffers.
            currentCtxField.set(null, ctx1);
            final Object otherVbo = floatBufCls.getConstructor().newInstance();
            uploadMethod.invoke(otherVbo, gl1, 1);
            assertTrue(glImplCls.getField("deletes").getInt(gl1) >= 1);
            assertTrue(activeBridge.snapshot().get("vbosDeleted") >= 1L);

            // Multi-batch drain (> 64 queued VBOs) deletes and counts both full 64-batches and the tail batch.
            final long queuedBeforeBatch = activeBridge.snapshot().get("vbosQueued");
            final long deletedBeforeBatch = activeBridge.snapshot().get("vbosDeleted");
            final List<Object> batchVbos = new ArrayList<>();
            for (int k = 0; k < 70; k++) {
                final Object bv = floatBufCls.getConstructor().newInstance();
                uploadMethod.invoke(bv, gl1, 1);
                floatBufCls
                        .getMethod("a", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER))
                        .invoke(bv, gl1);
                batchVbos.add(bv);
            }
            currentCtxField.set(null, ctx2);
            for (final Object bv : batchVbos) {
                uploadMethod.invoke(bv, gl2, 1);
            }
            assertEquals(70L, activeBridge.snapshot().get("vbosQueued") - queuedBeforeBatch);
            assertEquals(deletedBeforeBatch, activeBridge.snapshot().get("vbosDeleted"));
            currentCtxField.set(null, ctx1);
            uploadMethod.invoke(otherVbo, gl1, 1);
            assertEquals(70L, activeBridge.snapshot().get("vbosDeleted") - deletedBeforeBatch);

            // Detaching persistent reusable entities (e.g. WarpDeformer_Draw.eTriangleOnCornerBlack) via
            // Entities.removeAll() must preserve their live VBO state without deleting or corrupting reinit flags.
            final Class<?> entitiesCls = host.load(MemoryLeakMitigationTarget.ENTITIES_OWNER);
            final Object entitiesObj = entitiesCls.getConstructor().newInstance();
            entitiesCls.getMethod("removeAll").invoke(entitiesObj);
            final Class<?> entityCls = host.load(MemoryLeakMitigationTarget.G_ENTITY_OWNER);
            final Class<?> meshCls = host.load("com/live2d/graphics3d/mesh/GMesh2");
            final Class<?> meshContainerCls = host.load("com/live2d/graphics3d/component/GMeshContainer");
            final Class<?> meshArgCls = host.load("com/live2d/graphics3d/mesh/a");
            final Class<?> meshRendererCls = host.load(MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER);
            final var setGlMethod = floatBufCls.getMethod("a", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER));
            final var getGlMethod = floatBufCls.getMethod("h");
            final var getReinitMethod = floatBufCls.getMethod("j");
            final var getIntBufMethod = floatBufCls.getMethod("i");
            final Object subVbo = floatBufCls.getConstructor().newInstance();
            setGlMethod.invoke(subVbo, gl1);
            ((IntBuffer) getIntBufMethod.invoke(subVbo)).put(0, DETACHED_REUSE_VBO_ID);
            final Object subEntity = entityCls.getConstructor().newInstance();
            final Object subMesh = meshCls.getConstructor().newInstance();
            meshCls.getField("posBuffer").set(subMesh, subVbo);
            final Object subCont = meshContainerCls.getConstructor(meshArgCls).newInstance(subMesh);
            final Object subRend =
                    meshRendererCls.getConstructor(meshContainerCls).newInstance(subCont);
            ((List<Object>) entityCls.getMethod("getComponents").invoke(subEntity)).add(subRend);
            ((List<Object>) entitiesObj).add(subEntity);

            final long queuedBeforeDetach = activeBridge.snapshot().get("vbosQueued");
            final long deletedBeforeDetach = activeBridge.snapshot().get("vbosDeleted");
            final int deletesBeforeDetach = glImplCls.getField("deletes").getInt(gl1);
            entitiesCls.getMethod("removeAll").invoke(entitiesObj);
            assertEquals(DETACHED_REUSE_VBO_ID, ((IntBuffer) getIntBufMethod.invoke(subVbo)).get(0));
            assertSame(gl1, getGlMethod.invoke(subVbo));
            assertEquals(false, getReinitMethod.invoke(subVbo));
            assertEquals(queuedBeforeDetach, activeBridge.snapshot().get("vbosQueued"));
            assertEquals(deletedBeforeDetach, activeBridge.snapshot().get("vbosDeleted"));
            assertEquals(deletesBeforeDetach, glImplCls.getField("deletes").getInt(gl1));

            // Re-attaching and uploading after parent removeAll() cleanly reuses the existing VBO handle.
            ((List<Object>) entitiesObj).add(subEntity);
            uploadMethod.invoke(subVbo, gl1, 1);
            assertEquals(DETACHED_REUSE_VBO_ID, ((IntBuffer) getIntBufMethod.invoke(subVbo)).get(0));
            assertSame(gl1, getGlMethod.invoke(subVbo));
            assertEquals(false, getReinitMethod.invoke(subVbo));
            assertEquals(queuedBeforeDetach, activeBridge.snapshot().get("vbosQueued"));
            assertEquals(deletedBeforeDetach, activeBridge.snapshot().get("vbosDeleted"));

            // Actual destruction via GEntity.dispose() sets reinit=true and gl=null before clearing VBO ID and
            // deleting.
            entityCls.getMethod("dispose").invoke(subEntity);
            assertEquals(0, ((IntBuffer) getIntBufMethod.invoke(subVbo)).get(0));
            assertNull(getGlMethod.invoke(subVbo));
            assertEquals(true, getReinitMethod.invoke(subVbo));
            assertEquals(deletedBeforeDetach + 1L, activeBridge.snapshot().get("vbosDeleted"));
            assertEquals(deletesBeforeDetach + 1, glImplCls.getField("deletes").getInt(gl1));

            // Re-uploading a disposed-then-reinitialized VBO regenerates a valid > 0 handle without leaving vboId == 0.
            uploadMethod.invoke(subVbo, gl1, 1);
            assertTrue(((IntBuffer) getIntBufMethod.invoke(subVbo)).get(0) > 0);
            assertSame(gl1, getGlMethod.invoke(subVbo));
            assertEquals(false, getReinitMethod.invoke(subVbo));

            // Disposing repeated large (>512 node) subtrees via EditableMeshSelectionEntity.reset() reuses
            // TraversalScratch cleanly.
            final Class<?> selectionCls = host.load(MemoryLeakMitigationTarget.EDITABLE_MESH_SEL_OWNER);
            final var getChildrenMethod = entityCls.getMethod("getChildren");
            final var getComponentsMethod = entityCls.getMethod("getComponents");
            final long deletedBeforeLarge = activeBridge.snapshot().get("vbosDeleted");
            for (int cycle = 0; cycle < 2; cycle++) {
                final Object bigSelection = selectionCls.getConstructor().newInstance();
                final List<Object> bigChildren = (List<Object>) getChildrenMethod.invoke(bigSelection);
                for (int childIdx = 0; childIdx < LARGE_SUBTREE_CHILD_COUNT; childIdx++) {
                    final Object childVbo = floatBufCls.getConstructor().newInstance();
                    setGlMethod.invoke(childVbo, gl1);
                    ((IntBuffer) getIntBufMethod.invoke(childVbo))
                            .put(0, LARGE_SUBTREE_VBO_BASE + cycle * LARGE_SUBTREE_CHILD_COUNT + childIdx);
                    final Object childEntity = entityCls.getConstructor().newInstance();
                    final Object childMesh = meshCls.getConstructor().newInstance();
                    meshCls.getField("posBuffer").set(childMesh, childVbo);
                    final Object childCont =
                            meshContainerCls.getConstructor(meshArgCls).newInstance(childMesh);
                    final Object childRend =
                            meshRendererCls.getConstructor(meshContainerCls).newInstance(childCont);
                    ((List<Object>) getComponentsMethod.invoke(childEntity)).add(childRend);
                    bigChildren.add(childEntity);
                }
                selectionCls.getMethod("reset").invoke(bigSelection);
            }
            assertEquals(
                    deletedBeforeLarge + 2L * LARGE_SUBTREE_CHILD_COUNT,
                    activeBridge.snapshot().get("vbosDeleted"));

            // Entity subtree disposal under CEViewContext_MeshEditor releases nested mesh VBO.
            final Object entityVbo = floatBufCls.getConstructor().newInstance();
            floatBufCls
                    .getMethod("a", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER))
                    .invoke(entityVbo, gl1);
            ((IntBuffer) floatBufCls.getMethod("i").invoke(entityVbo)).put(0, 42);
            final Object meshEditorVc = host.buildMeshEditorWithBuffer(entityVbo);
            host.load(MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER)
                    .getMethod("deactivateView")
                    .invoke(meshEditorVc);
            assertEquals(0, ((IntBuffer) floatBufCls.getMethod("i").invoke(entityVbo)).get(0));
            assertTrue(glImplCls.getField("deletes").getInt(gl1) >= 2);

            // GTexture2D.setup_exe + dispose releases CImageResource first, then queues GL texture/sampler & clears
            // _preBuffer.
            final Object graphicsA = host.load("com/live2d/graphics3d/a")
                    .getConstructor(host.load("com/jogamp/opengl/GL3"))
                    .newInstance(gl1);
            final Object res = host.load(MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object tex2d = host.load(MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER)
                    .getConstructor(res.getClass())
                    .newInstance(res);
            tex2d.getClass().getField("glTextureName").setInt(tex2d, 77);
            tex2d.getClass().getField("glSamplerName").setInt(tex2d, 88);
            tex2d.getClass().getField("initializedGl").set(tex2d, gl1);
            tex2d.getClass().getField("_preBuffer").set(tex2d, IntBuffer.allocate(4));
            tex2d.getClass().getMethod("setup_exe", graphicsA.getClass()).invoke(tex2d, graphicsA);
            tex2d.getClass().getMethod("dispose").invoke(tex2d);
            assertTrue(res.getClass().getField("releasedCalls").getInt(res) >= 1);
            assertNull(tex2d.getClass().getField("_preBuffer").get(tex2d));
            assertNull(tex2d.getClass().getField("initializedGl").get(tex2d));
            assertEquals(-1, tex2d.getClass().getField("glTextureName").getInt(tex2d));

            // glWrapper.a$b.dispose + glWrapper.a.c() prunes dead rendering/b.c entries and clears wrapper fields.
            final Map<Object, Object> renderMap =
                    (Map<Object, Object>) host.load(modernTarget().renderingCacheOwner())
                            .getField("c")
                            .get(null);
            final Object deadCtx = ctxCls.getConstructor(boolean.class).newInstance(false);
            final Object deadGl = glImplCls.getConstructor(ctxCls).newInstance(deadCtx);
            renderMap.put(deadGl, "staleFbo");
            renderMap.put(gl1, "liveFbo");

            final Object wrapper = host.load(MemoryLeakMitigationTarget.GL_WRAPPER_OWNER)
                    .getConstructor()
                    .newInstance();
            ((List<Object>) wrapper.getClass().getField("k").get(wrapper)).add("callback");
            wrapper.getClass()
                    .getField("o")
                    .set(
                            wrapper,
                            host.load(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER)
                                    .getConstructor(java.awt.Image.class)
                                    .newInstance(new Object[] {null}));
            final Object listener = host.load(MemoryLeakMitigationTarget.GL_WRAPPER_LISTENER_OWNER)
                    .getConstructor(wrapper.getClass())
                    .newInstance(wrapper);
            final Object drawable = host.load("TestDrawable")
                    .getConstructor(host.load("com/jogamp/opengl/GL"))
                    .newInstance(deadGl);
            listener.getClass()
                    .getMethod("dispose", host.load("com/jogamp/opengl/GLAutoDrawable"))
                    .invoke(listener, drawable);
            wrapper.getClass().getMethod("c").invoke(wrapper);
            assertFalse(renderMap.containsKey(deadGl));
            assertTrue(renderMap.containsKey(gl1));
            assertTrue(((List<?>) wrapper.getClass().getField("k").get(wrapper)).isEmpty());
            assertNull(wrapper.getClass().getField("o").get(wrapper));
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void sharedDestroyedContextVbosDrainViaActiveSharedContextWithoutGlError() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-shared-gl", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Class<?> glImplCls = host.load("TestGL3");
            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Class<?> gl2If = host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER);
            final Method uploadMethod = floatBufCls.getDeclaredMethod("b", gl2If, int.class);
            uploadMethod.setAccessible(true);

            final Object masterCtx = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx2 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctxDeadUnshared = ctxCls.getConstructor(boolean.class).newInstance(false);

            final List<Object> createdShares = new ArrayList<>();
            final List<Object> destroyedShares = new ArrayList<>();
            createdShares.add(masterCtx);
            createdShares.add(ctx1);
            createdShares.add(ctx2);

            for (final Object sharedCtx : List.of(masterCtx, ctx1, ctx2)) {
                ctxCls.getField("shared").setBoolean(sharedCtx, true);
                ctxCls.getField("sharedMaster").set(sharedCtx, masterCtx);
                ctxCls.getField("createdShares").set(sharedCtx, createdShares);
                ctxCls.getField("destroyedShares").set(sharedCtx, destroyedShares);
            }

            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Object gl2 = glImplCls.getConstructor(ctxCls).newInstance(ctx2);
            final Object glDeadUnshared = glImplCls.getConstructor(ctxCls).newInstance(ctxDeadUnshared);

            currentCtxField.set(null, ctx1);
            final List<Object> sharedVbos = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                final Object buf = floatBufCls.getConstructor().newInstance();
                uploadMethod.invoke(buf, gl1, 1);
                sharedVbos.add(buf);
            }
            // Queue one entity-owned VBO onto ctx1 while ctx2 is active before ctx1 dies.
            final Object queuedVbo = floatBufCls.getConstructor().newInstance();
            floatBufCls.getMethod("a", gl2If).invoke(queuedVbo, gl1);
            ((IntBuffer) floatBufCls.getMethod("i").invoke(queuedVbo)).put(0, 777);
            final Object queuedEntity = host.buildMeshEditorWithBuffer(queuedVbo);

            // Simulate Pprcut GLJPanelWrapper$c disposal and context destruction before ctx2 runs frames.
            createdShares.remove(ctx1);
            destroyedShares.add(ctx1);
            ctxCls.getField("created").setBoolean(ctx1, false);
            final Object jpanelListener = host.load(MemoryLeakMitigationTarget.GL_JPANEL_WRAPPER_LISTENER_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object drawable1 = host.load("TestDrawable")
                    .getConstructor(host.load("com/jogamp/opengl/GL"))
                    .newInstance(gl1);
            jpanelListener
                    .getClass()
                    .getMethod("dispose", host.load("com/jogamp/opengl/GLAutoDrawable"))
                    .invoke(jpanelListener, drawable1);

            currentCtxField.set(null, ctx2);
            host.load(MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER)
                    .getMethod("deactivateView")
                    .invoke(queuedEntity);

            // Prepare VBOs on active shared ctx2; ctx1's 4 migrated VBOs + 1 queued VBO must all delete on gl2.
            for (final Object buf : sharedVbos) {
                uploadMethod.invoke(buf, gl2, 1);
            }
            assertEquals(5, glImplCls.getField("deletes").getInt(gl2));

            // Dead unshared context must never delete its stale VBO ID on active gl2 (0 glError).
            final Object deadUnsharedBuf = floatBufCls.getConstructor().newInstance();
            floatBufCls.getMethod("a", gl2If).invoke(deadUnsharedBuf, glDeadUnshared);
            ((IntBuffer) floatBufCls.getMethod("i").invoke(deadUnsharedBuf)).put(0, 888);
            uploadMethod.invoke(deadUnsharedBuf, gl2, 1);
            assertEquals(5, glImplCls.getField("deletes").getInt(gl2));
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void partsTraversalRewritesDropTailrecToZeroAllocIndexedLoopWithParity() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-parts-traversal", ".jar");
        try {
            final SyntheticHost wovenHost = weaveAndBootBridge(fakeJar);
            final SyntheticHost refHost = new SyntheticHost(fakeJar);
            refHost.defineAll(null);

            final List<String> wovenSummary = runPartsTraversalScenario(wovenHost, true);
            final List<String> refSummary = runPartsTraversalScenario(refHost, false);
            assertEquals(refSummary, wovenSummary);

            // Woven traversal must invoke CollectionsKt.drop zero times, whereas reference uses drop(1) per element.
            final Class<?> wovenCollectionsKt = wovenHost.load("kotlin/collections/CollectionsKt");
            final Class<?> refCollectionsKt = refHost.load("kotlin/collections/CollectionsKt");
            assertEquals(0, wovenCollectionsKt.getField("dropCalls").getInt(null));
            assertEquals(5, refCollectionsKt.getField("dropCalls").getInt(null));
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> runPartsTraversalScenario(final SyntheticHost host, final boolean checkZeroAlloc)
            throws Exception {
        final Class<?> partSrcCls = host.load("com/live2d/cubism/doc/model/parts/CPartSource");
        final Class<?> artMeshSrcCls = host.load("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource");
        final Class<?> aliasSrcCls = host.load("com/live2d/cubism/doc/model/alias/CAliasSource");
        final Class<?> modelCls = host.load("com/live2d/cubism/doc/model/CModel");
        final Class<?> nodeQCls = host.load(modernTarget().partsNodeOwner());
        final Class<?> leafSCls = host.load("com/live2d/cubism/doc/model/parts/s");
        final Class<?> travCls = host.load(modernTarget().partsTraversalOwner());
        final Class<?> srcBaseCls = host.load("com/live2d/cubism/doc/model/ACParameterControllableSource");

        final Field localNameField = srcBaseCls.getField("localName");
        final Field visibleField = srcBaseCls.getField("visible");
        final Field childrenField = partSrcCls.getField("children");
        final Field drawGroupField = partSrcCls.getField("enableDrawOrderGroup");

        final Object rootSrc = partSrcCls.getConstructor().newInstance();
        localNameField.set(rootSrc, "Root");

        final Object groupPart = partSrcCls.getConstructor().newInstance();
        localNameField.set(groupPart, "GroupPart");
        drawGroupField.setBoolean(groupPart, true);

        final Object flatPart = partSrcCls.getConstructor().newInstance();
        localNameField.set(flatPart, "FlatPart");
        drawGroupField.setBoolean(flatPart, false);

        final Object visibleMesh = artMeshSrcCls.getConstructor().newInstance();
        localNameField.set(visibleMesh, "VisibleMesh");
        visibleField.setBoolean(visibleMesh, true);

        final Object hiddenMesh = artMeshSrcCls.getConstructor().newInstance();
        localNameField.set(hiddenMesh, "HiddenMesh");
        visibleField.setBoolean(hiddenMesh, false);

        final Object alias = aliasSrcCls.getConstructor().newInstance();
        localNameField.set(alias, "AliasNode");

        ((List<Object>) childrenField.get(groupPart)).addAll(List.of(visibleMesh, hiddenMesh));
        ((List<Object>) childrenField.get(flatPart)).add(alias);

        // Include non-RandomAccess LinkedList on flatPart to exercise one-time RandomAccess conversion.
        final java.util.LinkedList<Object> linkedChildren = new java.util.LinkedList<>();
        linkedChildren.add(alias);
        childrenField.set(flatPart, linkedChildren);

        ((List<Object>) childrenField.get(rootSrc)).addAll(List.of(groupPart, flatPart));

        final java.util.Set<Object> allowed = new java.util.HashSet<>();
        allowed.add(groupPart);
        allowed.add(flatPart);
        allowed.add(visibleMesh);
        allowed.add(hiddenMesh);
        allowed.add(alias);

        final Object model = modelCls.getConstructor().newInstance();
        final Object rootNode = nodeQCls.getConstructor(partSrcCls).newInstance(rootSrc);
        final Method invokeA = travCls.getMethod(
                "invokeA",
                boolean.class,
                java.util.Set.class,
                modelCls,
                boolean.class,
                boolean.class,
                List.class,
                nodeQCls);
        invokeA.invoke(null, true, allowed, model, true, false, childrenField.get(rootSrc), rootNode);

        if (checkZeroAlloc) {
            final List<Object> emptyPass = new ArrayList<>(500);
            for (int i = 0; i < 500; i++) {
                emptyPass.add(visibleMesh);
            }
            final Object scratchNode = nodeQCls.getConstructor(partSrcCls).newInstance(rootSrc);
            final java.util.Set<Object> emptyAllowed = java.util.Collections.emptySet();
            final var threadBean =
                    (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            final long tid = Thread.currentThread().getId();
            // Warm up before measuring steady-state filtered pass allocation.
            for (int w = 0; w < 5; w++) {
                invokeA.invoke(null, true, emptyAllowed, model, true, true, emptyPass, scratchNode);
            }
            final long beforeBytes = threadBean.getThreadAllocatedBytes(tid);
            invokeA.invoke(null, true, emptyAllowed, model, true, true, emptyPass, scratchNode);
            final long allocated = threadBean.getThreadAllocatedBytes(tid) - beforeBytes;
            // Reflection invoke overhead is small constant (< 2 KB); quadratic drop(1) over 500 elements is > 4 MB.
            assertTrue(allocated < 4_096, "expected zero drop(1) list copies, allocated " + allocated + " bytes");
        }

        final List<String> summary = new ArrayList<>();
        collectPartNodeSummary(rootNode, nodeQCls, leafSCls, localNameField, summary);
        return summary;
    }

    private static void collectPartNodeSummary(
            final Object node,
            final Class<?> nodeQCls,
            final Class<?> leafSCls,
            final Field localNameField,
            final List<String> out)
            throws Exception {
        if (nodeQCls.isInstance(node)) {
            final Object src = nodeQCls.getField("source").get(node);
            out.add("Q:" + localNameField.get(src));
            for (final Object child : (List<?>) nodeQCls.getMethod("c").invoke(node)) {
                collectPartNodeSummary(child, nodeQCls, leafSCls, localNameField, out);
            }
        } else if (leafSCls.isInstance(node)) {
            final Object src = leafSCls.getField("a").get(node);
            out.add("S:" + localNameField.get(src));
        }
    }

    @Test
    void offThreadDisposeAndResetDeferVboResetToGlThreadWithoutZeroingLiveHandles() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-offthread-gl", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);

            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx2 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Object gl2 = glImplCls.getConstructor(ctxCls).newInstance(ctx2);

            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Method uploadMethod =
                    floatBufCls.getDeclaredMethod("b", host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER), int.class);
            uploadMethod.setAccessible(true);
            final var getGlMethod = floatBufCls.getMethod("h");
            final var getReinitMethod = floatBufCls.getMethod("j");
            final var getIntBufMethod = floatBufCls.getMethod("i");

            final Class<?> entityCls = host.load(MemoryLeakMitigationTarget.G_ENTITY_OWNER);
            final Class<?> meshCls = host.load("com/live2d/graphics3d/mesh/GMesh2");
            final Class<?> meshContainerCls = host.load("com/live2d/graphics3d/component/GMeshContainer");
            final Class<?> meshArgCls = host.load("com/live2d/graphics3d/mesh/a");
            final Class<?> meshRendererCls = host.load(MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER);
            final Class<?> selectionCls = host.load(MemoryLeakMitigationTarget.EDITABLE_MESH_SEL_OWNER);

            // Prepare VBOs on active ctx1.
            currentCtxField.set(null, ctx1);
            final Object parentEntity = entityCls.getConstructor().newInstance();
            final Object childEntity = entityCls.getConstructor().newInstance();
            final Object childMesh = meshCls.getConstructor().newInstance();
            final Object childVbo = floatBufCls.getConstructor().newInstance();
            meshCls.getField("posBuffer").set(childMesh, childVbo);
            uploadMethod.invoke(childVbo, gl1, 1);
            final int childVboId = ((IntBuffer) getIntBufMethod.invoke(childVbo)).get(0);
            assertTrue(childVboId > 0);
            final Object childRend = meshRendererCls
                    .getConstructor(meshContainerCls)
                    .newInstance(meshContainerCls.getConstructor(meshArgCls).newInstance(childMesh));
            ((List<Object>) entityCls.getMethod("getComponents").invoke(childEntity)).add(childRend);
            ((List<Object>) entityCls.getMethod("getChildren").invoke(parentEntity)).add(childEntity);

            final Object selection = selectionCls.getConstructor().newInstance();
            final Object selEntity = entityCls.getConstructor().newInstance();
            final Object selMesh = meshCls.getConstructor().newInstance();
            final Object selVbo = floatBufCls.getConstructor().newInstance();
            meshCls.getField("posBuffer").set(selMesh, selVbo);
            uploadMethod.invoke(selVbo, gl1, 1);
            final int selVboId = ((IntBuffer) getIntBufMethod.invoke(selVbo)).get(0);
            assertTrue(selVboId > 0);
            final Object selRend = meshRendererCls
                    .getConstructor(meshContainerCls)
                    .newInstance(meshContainerCls.getConstructor(meshArgCls).newInstance(selMesh));
            ((List<Object>) entityCls.getMethod("getComponents").invoke(selEntity)).add(selRend);
            ((List<Object>) entityCls.getMethod("getChildren").invoke(selection)).add(selEntity);

            // Simulate EDT teardown (no current GLContext on calling thread).
            currentCtxField.set(null, null);
            final long queuedBefore = activeBridge.snapshot().get("vbosQueued");
            final long deletedBefore = activeBridge.snapshot().get("vbosDeleted");

            // Disposing parent alone must not release child entity VBOs prematurely.
            entityCls.getMethod("dispose").invoke(parentEntity);
            assertEquals(childVboId, ((IntBuffer) getIntBufMethod.invoke(childVbo)).get(0));
            assertSame(gl1, getGlMethod.invoke(childVbo));
            assertEquals(queuedBefore, activeBridge.snapshot().get("vbosQueued"));

            // Disposing child entity off-thread defers VBO reset/delete to ctx1 without zeroing live handles on EDT.
            entityCls.getMethod("dispose").invoke(childEntity);
            assertEquals(childVboId, ((IntBuffer) getIntBufMethod.invoke(childVbo)).get(0));
            assertSame(gl1, getGlMethod.invoke(childVbo));
            assertEquals(false, getReinitMethod.invoke(childVbo));
            assertEquals(queuedBefore + 1L, activeBridge.snapshot().get("vbosQueued"));
            assertEquals(deletedBefore, activeBridge.snapshot().get("vbosDeleted"));

            // Resetting EditableMeshSelectionEntity twice off-thread queues once and keeps selVboId valid until GL
            // drain.
            final Method resetMethod = selectionCls.getMethod("reset");
            resetMethod.invoke(selection);
            resetMethod.invoke(selection);
            assertEquals(selVboId, ((IntBuffer) getIntBufMethod.invoke(selVbo)).get(0));
            assertSame(gl1, getGlMethod.invoke(selVbo));
            assertEquals(false, getReinitMethod.invoke(selVbo));
            assertEquals(queuedBefore + 2L, activeBridge.snapshot().get("vbosQueued"));
            assertEquals(deletedBefore, activeBridge.snapshot().get("vbosDeleted"));
            assertEquals(0, glImplCls.getField("deletes").getInt(gl1));

            // Re-uploading selVbo on another context (ctx2) before ctx1 drains must not re-queue selVboId.
            currentCtxField.set(null, ctx2);
            uploadMethod.invoke(selVbo, gl2, 1);
            final int selVboIdOnGl2 = ((IntBuffer) getIntBufMethod.invoke(selVbo)).get(0);
            assertTrue(selVboIdOnGl2 > 0);
            assertSame(gl2, getGlMethod.invoke(selVbo));
            assertEquals(queuedBefore + 2L, activeBridge.snapshot().get("vbosQueued"));

            // Returning to ctx1 drains both queued releases via drainForGl before uploading childVbo,
            // deleting old IDs cleanly, re-initializing childVbo, and preserving selVbo's live gl2 state.
            currentCtxField.set(null, ctx1);
            uploadMethod.invoke(childVbo, gl1, 1);
            assertEquals(deletedBefore + 2L, activeBridge.snapshot().get("vbosDeleted"));
            assertEquals(1, glImplCls.getField("deletes").getInt(gl1));
            assertTrue(((IntBuffer) getIntBufMethod.invoke(childVbo)).get(0) > 0);
            assertTrue(((IntBuffer) getIntBufMethod.invoke(childVbo)).get(0) != childVboId);
            assertSame(gl1, getGlMethod.invoke(childVbo));
            assertEquals(false, getReinitMethod.invoke(childVbo));

            assertSame(gl2, getGlMethod.invoke(selVbo));
            assertEquals(selVboIdOnGl2, ((IntBuffer) getIntBufMethod.invoke(selVbo)).get(0));
            assertEquals(false, getReinitMethod.invoke(selVbo));
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void observeTextureAllocatesZeroBytesInSteadyStateAndUpdatesOnContextSwitch() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-observe-tex", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx2 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Object gl2 = glImplCls.getConstructor(ctxCls).newInstance(ctx2);

            final Object graphicsA = host.load("com/live2d/graphics3d/a")
                    .getConstructor(host.load("com/jogamp/opengl/GL3"))
                    .newInstance(gl1);
            assertNotNull(graphicsA);
            final Class<?> resCls = host.load(MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER);
            final Object res = resCls.getConstructor().newInstance();
            final Object tex2d = host.load(MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER)
                    .getConstructor(resCls)
                    .newInstance(res);
            final Field texNameField = tex2d.getClass().getField("glTextureName");
            final Field samplerNameField = tex2d.getClass().getField("glSamplerName");
            texNameField.setInt(tex2d, 101);
            samplerNameField.setInt(tex2d, 202);

            final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                    .orElseThrow();
            final java.util.concurrent.atomic.AtomicInteger texturesQueued =
                    new java.util.concurrent.atomic.AtomicInteger();
            final GlDeleteQueue.StatsRecorder countingRecorder = new GlDeleteQueue.StatsRecorder() {
                @Override
                public void onVboReused() {}

                @Override
                public void onVboQueued() {}

                @Override
                public void onVboDeleted(final int count) {}

                @Override
                public void onTextureQueued() {
                    texturesQueued.incrementAndGet();
                }

                @Override
                public void onContextPruned() {}
            };
            final GlDeleteQueue queue = new GlDeleteQueue(host.loader, target, countingRecorder);
            try {
                currentCtxField.set(null, ctx1);
                final com.sun.management.ThreadMXBean allocMx =
                        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                final long tid = Thread.currentThread().getId();
                for (int i = 0; i < 5_000; i++) {
                    queue.observeTexture(tex2d, gl1);
                }
                allocMx.getThreadAllocatedBytes(tid);
                long minAllocated = Long.MAX_VALUE;
                for (int pass = 0; pass < 3; pass++) {
                    final long before = allocMx.getThreadAllocatedBytes(tid);
                    for (int i = 0; i < 1_000; i++) {
                        queue.observeTexture(tex2d, gl1);
                    }
                    minAllocated = Math.min(minAllocated, allocMx.getThreadAllocatedBytes(tid) - before);
                }
                assertEquals(0L, minAllocated, "steady-state observeTexture must allocate zero bytes");

                // Context and handle updates still propagate into tracked texture deletion state.
                texNameField.setInt(tex2d, 303);
                samplerNameField.setInt(tex2d, 404);
                queue.observeTexture(tex2d, gl2);
                currentCtxField.set(null, null);
                queue.onTextureDisposing(tex2d);
                assertEquals(2, texturesQueued.get());
                currentCtxField.set(null, ctx1);
                queue.drainForGl(gl1);
                assertEquals(0, glImplCls.getField("texDeletes").getInt(gl1));
                currentCtxField.set(null, ctx2);
                queue.drainForGl(gl2);
                assertTrue(glImplCls.getField("texDeletes").getInt(gl2) > 0);
            } finally {
                currentCtxField.set(null, null);
                queue.close();
            }
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void prepareVboHandleReusesWeakReferenceClearsQueuedReleaseIdAndAllocatesZeroBytesInSteadyState() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-vbo-fastpath", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Object ctx2 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Object gl2 = glImplCls.getConstructor(ctxCls).newInstance(ctx2);
            final Object glNullCtx = glImplCls.getConstructor(ctxCls).newInstance((Object) null);

            final Class<?> gl2If = host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER);
            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Method setGlMethod = floatBufCls.getMethod("a", gl2If);
            final Method getIntBufMethod = floatBufCls.getMethod("i");
            final Object vbo = floatBufCls.getConstructor().newInstance();

            final Class<?> entityCls = host.load(MemoryLeakMitigationTarget.G_ENTITY_OWNER);
            final Class<?> meshCls = host.load("com/live2d/graphics3d/mesh/GMesh2");
            final Class<?> meshContainerCls = host.load("com/live2d/graphics3d/component/GMeshContainer");
            final Class<?> meshArgCls = host.load("com/live2d/graphics3d/mesh/a");
            final Class<?> meshRendererCls = host.load(MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER);
            final Object mesh = meshCls.getConstructor().newInstance();
            meshCls.getField("posBuffer").set(mesh, vbo);
            final Object entity = entityCls.getConstructor().newInstance();
            final Object renderer = meshRendererCls
                    .getConstructor(meshContainerCls)
                    .newInstance(meshContainerCls.getConstructor(meshArgCls).newInstance(mesh));
            @SuppressWarnings("unchecked")
            final List<Object> components =
                    (List<Object>) entityCls.getMethod("getComponents").invoke(entity);
            components.add(renderer);

            final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                    .orElseThrow();
            final AtomicInteger vbosReused = new AtomicInteger();
            final GlDeleteQueue.StatsRecorder countingRecorder = new GlDeleteQueue.StatsRecorder() {
                @Override
                public void onVboReused() {
                    vbosReused.incrementAndGet();
                }

                @Override
                public void onVboQueued() {}

                @Override
                public void onVboDeleted(final int count) {}

                @Override
                public void onTextureQueued() {}

                @Override
                public void onContextPruned() {}
            };
            final GlDeleteQueue queue = new GlDeleteQueue(host.loader, target, countingRecorder);
            try {
                final Field bufferSlotsField = GlDeleteQueue.class.getDeclaredField("bufferSlots");
                bufferSlotsField.setAccessible(true);
                final Object bufferSlotsMap = bufferSlotsField.get(queue);
                final Method mapGet = bufferSlotsMap.getClass().getDeclaredMethod("get", Object.class);
                mapGet.setAccessible(true);

                // Initial generation on gl1 creates BufferSlot and WeakReference for ctx1.
                currentCtxField.set(null, ctx1);
                assertTrue(queue.prepareVboHandle(vbo, gl1));
                setGlMethod.invoke(vbo, gl1);
                final int initialId = ((IntBuffer) getIntBufMethod.invoke(vbo)).get(0);
                assertTrue(initialId > 0);

                final Object slot = mapGet.invoke(bufferSlotsMap, vbo);
                assertNotNull(slot);
                final Field ctxRefField = slot.getClass().getDeclaredField("ctxRef");
                ctxRefField.setAccessible(true);
                final Field bufferIdField = slot.getClass().getDeclaredField("bufferId");
                bufferIdField.setAccessible(true);
                final Field queuedReleaseIdField = slot.getClass().getDeclaredField("queuedReleaseId");
                queuedReleaseIdField.setAccessible(true);

                @SuppressWarnings("unchecked")
                final AtomicReference<WeakReference<Object>> slotCtxRef =
                        (AtomicReference<WeakReference<Object>>) ctxRefField.get(slot);
                final AtomicInteger slotBufferId = (AtomicInteger) bufferIdField.get(slot);
                final WeakReference<Object> initialWeakRef = slotCtxRef.get();
                assertNotNull(initialWeakRef);
                assertSame(ctx1, initialWeakRef.get());
                assertEquals(initialId, slotBufferId.get());
                assertEquals(0, queuedReleaseIdField.getInt(slot));

                // Steady-state VBO reuse allocates zero bytes and preserves WeakReference identity.
                final com.sun.management.ThreadMXBean allocMx =
                        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                final long tid = Thread.currentThread().getId();
                for (int i = 0; i < 5_000; i++) {
                    assertTrue(queue.prepareVboHandle(vbo, gl1));
                }
                allocMx.getThreadAllocatedBytes(tid);
                long minAllocated = Long.MAX_VALUE;
                for (int pass = 0; pass < 3; pass++) {
                    final long before = allocMx.getThreadAllocatedBytes(tid);
                    for (int i = 0; i < 1_000; i++) {
                        assertTrue(queue.prepareVboHandle(vbo, gl1));
                    }
                    minAllocated = Math.min(minAllocated, allocMx.getThreadAllocatedBytes(tid) - before);
                }
                assertEquals(0L, minAllocated, "steady-state prepareVboHandle reuse must allocate zero bytes");
                assertSame(initialWeakRef, slotCtxRef.get());
                assertEquals(8_000, vbosReused.get());

                // Off-thread entity dispose sets bufferId=0 and queuedReleaseId=initialId;
                // subsequent reuse must bypass the fast path, clear queuedReleaseId, restore bufferId,
                // and preserve the existing WeakReference for ctx1.
                currentCtxField.set(null, null);
                queue.onEntityDisposing(entity);
                assertEquals(0, slotBufferId.get());
                assertEquals(initialId, queuedReleaseIdField.getInt(slot));

                assertTrue(queue.prepareVboHandle(vbo, gl1));
                assertEquals(initialId, slotBufferId.get());
                assertEquals(0, queuedReleaseIdField.getInt(slot));
                assertSame(initialWeakRef, slotCtxRef.get());
                assertEquals(8_001, vbosReused.get());

                // Null-context GL reuse remains null-safe and does not clear or replace existing ctxRef.
                setGlMethod.invoke(vbo, glNullCtx);
                assertTrue(queue.prepareVboHandle(vbo, glNullCtx));
                assertSame(initialWeakRef, slotCtxRef.get());
                assertEquals(initialId, slotBufferId.get());
                assertEquals(0, queuedReleaseIdField.getInt(slot));

                // Switching to a different GL/context replaces the WeakReference with ctx2.
                currentCtxField.set(null, ctx2);
                assertTrue(queue.prepareVboHandle(vbo, gl2));
                setGlMethod.invoke(vbo, gl2);
                final WeakReference<Object> switchedWeakRef = slotCtxRef.get();
                assertNotNull(switchedWeakRef);
                assertNotSame(initialWeakRef, switchedWeakRef);
                assertSame(ctx2, switchedWeakRef.get());
            } finally {
                currentCtxField.set(null, null);
                queue.close();
            }
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void prepareVboHandleReusesThreadLocalGenBufferScratchAndClearsOnClose() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-vbo-genscratch", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Method getIntBufMethod = floatBufCls.getMethod("i");

            final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                    .orElseThrow();
            final GlDeleteQueue.StatsRecorder noopRecorder = new GlDeleteQueue.StatsRecorder() {
                @Override
                public void onVboReused() {}

                @Override
                public void onVboQueued() {}

                @Override
                public void onVboDeleted(final int count) {}

                @Override
                public void onTextureQueued() {}

                @Override
                public void onContextPruned() {}
            };
            final GlDeleteQueue queue = new GlDeleteQueue(host.loader, target, noopRecorder);
            try {
                final Field scratchField = GlDeleteQueue.class.getDeclaredField("genBufferScratch");
                scratchField.setAccessible(true);
                @SuppressWarnings("unchecked")
                final ThreadLocal<int[]> genBufferScratch = (ThreadLocal<int[]>) scratchField.get(queue);

                currentCtxField.set(null, ctx1);
                final Object vbo1 = floatBufCls.getConstructor().newInstance();
                assertTrue(queue.prepareVboHandle(vbo1, gl1));
                final int id1 = ((IntBuffer) getIntBufMethod.invoke(vbo1)).get(0);
                final int[] firstScratch = genBufferScratch.get();
                assertNotNull(firstScratch);
                assertEquals(1, firstScratch.length);
                assertEquals(id1, firstScratch[0]);

                final Object vbo2 = floatBufCls.getConstructor().newInstance();
                assertTrue(queue.prepareVboHandle(vbo2, gl1));
                final int id2 = ((IntBuffer) getIntBufMethod.invoke(vbo2)).get(0);
                assertTrue(id2 > id1);
                assertSame(firstScratch, genBufferScratch.get(), "genBufferScratch array must be reused per thread");
                assertEquals(id2, firstScratch[0]);

                queue.close();
                final int[] afterCloseScratch = genBufferScratch.get();
                assertNotSame(firstScratch, afterCloseScratch, "close() must remove thread-local genBufferScratch");
                assertEquals(0, afterCloseScratch[0]);
                genBufferScratch.remove();
            } finally {
                currentCtxField.set(null, null);
                queue.close();
            }
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void snapshotCountersRemainAccurateUnderConcurrentVboReuse() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-concurrent-stats", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);
            final Class<?> ctxCls = host.load("com/jogamp/opengl/GLContext");
            final Field currentCtxField = ctxCls.getField("CURRENT");
            final Object ctx1 = ctxCls.getConstructor(boolean.class).newInstance(true);
            final Class<?> glImplCls = host.load("TestGL3");
            final Object gl1 = glImplCls.getConstructor(ctxCls).newInstance(ctx1);
            final Class<?> gl2If = host.load(MemoryLeakMitigationTarget.GL2ES2_OWNER);
            final Class<?> floatBufCls = host.load(MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER);
            final Method setGlMethod = floatBufCls.getMethod("a", gl2If);

            @SuppressWarnings("unchecked")
            final java.util.function.BiPredicate<Object, Object> prepareVboSlot =
                    (java.util.function.BiPredicate<Object, Object>)
                            System.getProperties().get(MemoryLeakMitigationBridge.PREPARE_VBO_SLOT);
            assertNotNull(prepareVboSlot);

            final int workerCount = 4;
            final int reusesPerWorker = 2_000;
            final List<Object> vbos = new ArrayList<>(workerCount);
            currentCtxField.set(null, ctx1);
            for (int i = 0; i < workerCount; i++) {
                final Object vbo = floatBufCls.getConstructor().newInstance();
                assertTrue(prepareVboSlot.test(vbo, gl1));
                setGlMethod.invoke(vbo, gl1);
                vbos.add(vbo);
            }

            final CountDownLatch startGate = new CountDownLatch(1);
            final CountDownLatch workersDone = new CountDownLatch(workerCount);
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final List<Thread> workers = new ArrayList<>(workerCount);
            for (int i = 0; i < workerCount; i++) {
                final Object workerVbo = vbos.get(i);
                final Thread worker = new Thread(
                        () -> {
                            try {
                                assertTrue(startGate.await(10L, TimeUnit.SECONDS));
                                for (int iter = 0; iter < reusesPerWorker; iter++) {
                                    assertTrue(prepareVboSlot.test(workerVbo, gl1));
                                }
                            } catch (final Throwable t) {
                                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(t);
                                failure.compareAndSet(null, t);
                            } finally {
                                workersDone.countDown();
                            }
                        },
                        "vbo-reuse-worker-" + i);
                workers.add(worker);
                worker.start();
            }

            startGate.countDown();
            long previousReused = 0L;
            while (!workersDone.await(1L, TimeUnit.MILLISECONDS)) {
                final Map<String, Long> snap = activeBridge.snapshot();
                assertEquals(19, snap.size());
                final long reused = snap.get("vbosReused");
                assertTrue(reused >= previousReused, "vbosReused must be monotonically non-decreasing");
                previousReused = reused;
            }
            for (final Thread worker : workers) {
                worker.join(10_000L);
                assertFalse(worker.isAlive(), "worker thread did not finish in time");
            }
            assertNull(failure.get(), () -> "worker failed: " + failure.get());

            final Map<String, Long> finalSnapshot = activeBridge.snapshot();
            assertEquals(19, finalSnapshot.size());
            assertEquals((long) workerCount * reusesPerWorker, finalSnapshot.get("vbosReused"));
            currentCtxField.set(null, null);
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void undoLimitDocumentCloseStaticHoldersImageCacheFlushInspectorAndAwtRenameAreFixed() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-lifecycle", ".jar");
        try {
            final SyntheticHost host = weaveAndBootBridge(fakeJar);

            // 1. Bounded CUndoManager enforces limit, calls die(), and shifts currentPos.
            final Class<?> undoCls = host.load(MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER);
            final Object undoMgr = undoCls.getConstructor().newInstance();
            undoCls.getField("limit").setInt(undoMgr, 2);
            final Class<?> undoableCls = host.load("com/live2d/undo/ACUndoable");
            final List<Object> added = new ArrayList<>();
            final Method addEdit = undoCls.getMethod("addEdit", undoableCls);
            for (int i = 0; i < 4; i++) {
                final Object item = undoableCls.getConstructor().newInstance();
                added.add(item);
                addEdit.invoke(undoMgr, item);
            }
            assertEquals(2, ((List<?>) undoCls.getField("_undoList").get(undoMgr)).size());
            assertEquals(2, undoCls.getField("currentPos").getInt(undoMgr));
            assertTrue(undoableCls.getField("died").getBoolean(added.get(0)));
            assertTrue(undoableCls.getField("died").getBoolean(added.get(1)));
            assertFalse(undoableCls.getField("died").getBoolean(added.get(2)));
            assertEquals(2L, activeBridge.snapshot().get("undoEntriesEvicted"));

            // Unbounded CUndoManager (limit <= 0, matching MeshEditor -1) falls back to DEFAULT_UNDO_LIMIT (100).
            final Object unboundedMgr = undoCls.getConstructor().newInstance();
            undoCls.getField("limit").setInt(unboundedMgr, -1);
            final List<Object> unboundedItems = new ArrayList<>();
            for (int i = 0; i < 103; i++) {
                final Object item = undoableCls.getConstructor().newInstance();
                unboundedItems.add(item);
                addEdit.invoke(unboundedMgr, item);
            }
            assertEquals(100, ((List<?>) undoCls.getField("_undoList").get(unboundedMgr)).size());
            assertEquals(100, undoCls.getField("currentPos").getInt(unboundedMgr));
            assertTrue(undoableCls.getField("died").getBoolean(unboundedItems.get(0)));
            assertTrue(undoableCls.getField("died").getBoolean(unboundedItems.get(2)));
            assertFalse(undoableCls.getField("died").getBoolean(unboundedItems.get(3)));
            assertEquals(5L, activeBridge.snapshot().get("undoEntriesEvicted"));

            // 2. Cancelled closeFile(false, false) keeps undo and holders; confirmed closeFile(true, false) clears
            // matching only.
            final Class<?> modelDocCls = host.load(MemoryLeakMitigationTarget.MODELING_DOC_OWNER);
            final Object doc1 = modelDocCls.getConstructor().newInstance();
            final Object doc2 = modelDocCls.getConstructor().newInstance();
            final Object editMode1 = host.load("com/live2d/cubism/doc/ACEditMode")
                    .getConstructor(undoCls)
                    .newInstance(undoMgr);
            ((List<Object>) doc1.getClass().getMethod("getAllEditModes").invoke(doc1)).add(editMode1);

            final Field holderField1 =
                    host.load("com/live2d/cubism/view/palette/parts/a/a").getField("d");
            final Field holderField2 =
                    host.load("com/live2d/cubism/appCtrlImpl/ui/a/a").getField("d");
            holderField1.set(null, modelDocCls.getMethod("getModelSource").invoke(doc1));
            holderField2.set(null, modelDocCls.getMethod("getModelSource").invoke(doc2));

            assertFalse((Boolean) modelDocCls
                    .getMethod("closeFile", boolean.class, boolean.class)
                    .invoke(doc1, false, false));
            assertEquals(2, ((List<?>) undoCls.getField("_undoList").get(undoMgr)).size());
            assertNotNull(holderField1.get(null));

            assertTrue((Boolean) modelDocCls
                    .getMethod("closeFile", boolean.class, boolean.class)
                    .invoke(doc1, true, false));
            assertTrue(((List<?>) undoCls.getField("_undoList").get(undoMgr)).isEmpty());
            assertNull(holderField1.get(null), "closed document static source holder must clear");
            assertNotNull(holderField2.get(null), "unrelated open document holder must stay intact");

            // 3. CImageResource: debug list not retained, CImageResource$a.f() drains ALL idle items,
            // CWritableImage.flush() fixed.
            final Class<?> imgResCls = host.load(MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER);
            final Object imgRes1 = imgResCls.getConstructor().newInstance();
            final Object imgRes2 = imgResCls.getConstructor().newInstance();
            final Class<?> userIf = host.load("com/live2d/graphics/ICImageResourceUser");
            final Object user = java.lang.reflect.Proxy.newProxyInstance(
                    host.loader, new Class<?>[] {userIf}, (proxy, method, args) -> null);
            imgResCls.getMethod("releaseResource", userIf).invoke(imgRes1, user);
            assertTrue(((List<?>) imgResCls
                            .getField("releasedRetainUserData_forDebug")
                            .get(imgRes1))
                    .isEmpty());

            final List<Object> cacheList =
                    (List<Object>) imgResCls.getMethod("access$getCacheList$cp").invoke(null);
            final Class<?> wrapperBCls = host.load("com/live2d/graphics/CImageResource$b");
            cacheList.add(wrapperBCls.getConstructor(imgResCls).newInstance(imgRes1));
            cacheList.add(wrapperBCls.getConstructor(imgResCls).newInstance(imgRes2));
            host.load(MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER)
                    .getMethod("f")
                    .invoke(imgResCls.getField("Companion").get(null));
            assertTrue(imgResCls.getField("archived").getBoolean(imgRes1));
            assertTrue(imgResCls.getField("archived").getBoolean(imgRes2));

            final Class<?> writableCls = host.load(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER);
            final Class<?> cImageCls = host.load("com/live2d/graphics/CImage");
            final AtomicBoolean sentinelFlushed = new AtomicBoolean();
            final AtomicBoolean realFlushed = new AtomicBoolean();
            final TrackedBufferedImage sentinelBuf = new TrackedBufferedImage(1, sentinelFlushed);
            cImageCls.getField("_INTERNAL_NOT_INITIALIZED_J_IMAGE_").set(null, sentinelBuf);
            final Object sentinelImg =
                    writableCls.getConstructor(java.awt.Image.class).newInstance(sentinelBuf);
            final Object realImg = writableCls
                    .getConstructor(java.awt.Image.class)
                    .newInstance(new TrackedBufferedImage(2, realFlushed));
            writableCls.getMethod("flush").invoke(realImg);
            assertTrue(realFlushed.get(), "real CWritableImage must be flushed after branch fix");
            writableCls.getMethod("flush").invoke(sentinelImg);
            assertFalse(sentinelFlushed.get(), "uninitialized sentinel must NOT be flushed after branch fix");

            // 4. palette/inspector/d.a(emptyList) clears h, i, j cached inspector targets.
            final Class<?> inspCtrlCls = host.load(MemoryLeakMitigationTarget.INSPECTOR_CTRL_OWNER);
            final Object inspCtrl = inspCtrlCls.getConstructor().newInstance();
            final Object ciInsp = host.load("com/live2d/inspector/simpleInspectors/ci")
                    .getConstructor()
                    .newInstance();
            inspCtrlCls.getField("h").set(inspCtrl, String.class);
            inspCtrlCls.getField("i").set(inspCtrl, List.of("retained"));
            ((Map<Object, Object>) inspCtrlCls.getField("j").get(inspCtrl)).put("k", ciInsp);
            inspCtrlCls.getMethod("a", List.class).invoke(inspCtrl, List.of());
            assertNull(inspCtrlCls.getField("h").get(inspCtrl));
            assertNull(inspCtrlCls.getField("i").get(inspCtrl));
            assertTrue((Boolean) ciInsp.getClass().getField("editModeCleared").get(ciInsp));
            assertTrue((Boolean) ciInsp.getClass().getField("valuesCleared").get(ciInsp));

            // 5. ParameterGroupRowWidget.renameFolder() cleans up Toolkit AWTEventListener on closeFile.
            final Class<?> rowWidgetCls = host.load(MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER);
            final Object rowWidget = rowWidgetCls.getConstructor().newInstance();
            rowWidgetCls.getMethod("renameFolder").invoke(rowWidget);
            registeredAwtGuard = true;
            assertTrue(activeBridge.snapshot().get("renameListenersCleaned") >= 0L);
            // Triggering doc close prunes the active listener from Toolkit safely.
            assertTrue((Boolean) modelDocCls
                    .getMethod("closeFile", boolean.class, boolean.class)
                    .invoke(doc2, true, false));
            assertTrue(activeBridge.snapshot().get("renameListenersCleaned") >= 1L);
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    @Test
    void lifecycleCleanupHelperFailsFastWhenEditModeClassIsMissing() throws Exception {
        final Path fakeJar = Files.createTempFile("memory-leak-missing-edit-mode", ".jar");
        try {
            final SyntheticHost host = new SyntheticHost(fakeJar);
            assertNotNull(host.rawClasses.remove("com/live2d/doc/IEditMode"));
            // Replace ACEditMode with a stub that does not implement IEditMode so editModeGetUndoManager
            // binds cleanly and construction specifically exercises binder.loadClass("editMode").
            final ClassWriter standaloneEditMode =
                    new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            standaloneEditMode.visit(
                    V17, ACC_PUBLIC, "com/live2d/cubism/doc/ACEditMode", null, "java/lang/Object", null);
            emitDefaultCtor(standaloneEditMode, "java/lang/Object");
            final MethodVisitor getUndo = standaloneEditMode.visitMethod(
                    ACC_PUBLIC,
                    "getUndoManager",
                    "()L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";",
                    null,
                    null);
            getUndo.visitCode();
            getUndo.visitInsn(ACONST_NULL);
            getUndo.visitInsn(ARETURN);
            getUndo.visitMaxs(0, 0);
            getUndo.visitEnd();
            standaloneEditMode.visitEnd();
            host.rawClasses.put("com/live2d/cubism/doc/ACEditMode", standaloneEditMode.toByteArray());
            host.defineAll(null);
            final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                    .orElseThrow();
            final LifecycleCleanupHelper.Listener noOpListener = new LifecycleCleanupHelper.Listener() {
                @Override
                public void onUndoEvicted(final int count) {}

                @Override
                public void onUndoManagersCleared(final int count) {}

                @Override
                public void onInspectorCleared() {}

                @Override
                public void onStaticHolderCleared() {}

                @Override
                public void onRenameListenerCleaned() {}
            };

            final HostHandles.HostMemberRefused refused = assertThrows(
                    HostHandles.HostMemberRefused.class,
                    () -> new LifecycleCleanupHelper(host.loader, target, noOpListener));
            assertTrue(
                    refused.getMessage().contains("com/live2d/doc/IEditMode"),
                    () -> "expected missing IEditMode refusal, got: " + refused.getMessage());
        } finally {
            Files.deleteIfExists(fakeJar);
        }
    }

    private WeakReference<Object> buildAndVerifyInitialPartsTree(
            final Object panel, final Class<?> panelCls, final Map<?, ?> keyRegistry) throws Exception {
        final Method updateMethod = panelCls.getMethod("b", boolean.class, boolean.class);
        final Field treeField = panelCls.getField("b");
        updateMethod.invoke(panel, false, false);
        final Object tree1 = treeField.get(panel);
        assertNotNull(tree1);
        assertEquals(1, keyRegistry.size());
        updateMethod.invoke(panel, false, false);
        updateMethod.invoke(panel, false, false);
        assertSame(tree1, treeField.get(panel));
        assertTrue(activeBridge.snapshot().get("partsTreesReused") >= 2L);
        return new WeakReference<>(tree1);
    }

    private static WeakReference<Object> toggleDeformerFilterAndSwitchDoc(
            final Object panel,
            final Class<?> panelCls,
            final Object previousTree,
            final Object nextDoc,
            final Method updateMethod,
            final Field treeField)
            throws Exception {
        panelCls.getField("k").setBoolean(panel, false);
        updateMethod.invoke(panel, true);
        final Object afterFilter = treeField.get(panel);
        assertFalse(afterFilter == previousTree);
        panelCls.getField("doc").set(panel, nextDoc);
        updateMethod.invoke(panel, true);
        final Object afterDocSwitch = treeField.get(panel);
        assertFalse(afterDocSwitch == afterFilter);
        return new WeakReference<>(afterFilter);
    }

    private SyntheticHost weaveAndBootBridge(final Path artifact) throws Exception {
        final SyntheticHost host = new SyntheticHost(artifact);
        final MemoryLeakMitigationTarget target = MemoryLeakMitigationTarget.of(ReviewedHostArtifacts.CUBISM_5_3_04)
                .orElseThrow();
        final MemoryLeakMitigationTransformer transformer =
                new MemoryLeakMitigationTransformer(host.loader, artifact, target);
        host.defineAll(transformer);
        assertEquals(EXPECTED_REWRITTEN_OWNERS, transformer.matches(), transformer.failure());
        assertEquals(MemoryLeakMitigationTransformer.EXPECTED_SITES, transformer.sites(), transformer.failure());
        assertNull(transformer.failure());
        activeBridge = new MemoryLeakMitigationBridge(host.loader, target);
        activeBridge.install();
        return host;
    }

    private static void assertParameterRefreshCallback(final byte[] classBytes, final String version) {
        final AtomicBoolean isKotlinLambda = new AtomicBoolean();
        final AtomicBoolean callsUpdatePartPalette = new AtomicBoolean();
        new ClassReader(classBytes)
                .accept(
                        new org.objectweb.asm.ClassVisitor(ASM9) {
                            @Override
                            public void visit(
                                    final int classVersion,
                                    final int access,
                                    final String name,
                                    final String signature,
                                    final String superName,
                                    final String[] interfaces) {
                                isKotlinLambda.set(KOTLIN_LAMBDA_SUPER.equals(superName));
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String methodName,
                                            final String methodDesc,
                                            final boolean isInterface) {
                                        if (COMPLETE_PACK_OWNER.equals(owner)
                                                && UPDATE_PART_PALETTE_METHOD.equals(methodName)
                                                && UPDATE_PART_PALETTE_DESC.equals(methodDesc)) {
                                            callsUpdatePartPalette.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertTrue(isKotlinLambda.get(), "parameterRefreshOwner is not a Kotlin Lambda in " + version);
        assertTrue(
                callsUpdatePartPalette.get(),
                "parameterRefreshOwner does not invoke CECompletePack.updatePartPalette(Z)V in " + version);
    }

    private static List<Path> findLocalCubismJars() throws IOException {
        final String prop = System.getProperty(
                "turboism.test.cubismRefDir", System.getenv().getOrDefault("TURBOISM_CUBISM_REF", ""));
        final Path root = !prop.isBlank() ? Path.of(prop) : DEFAULT_LOCAL_ARTIFACTS;
        final List<Path> jars = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try (var stream = Files.list(root)) {
                stream.filter(Files::isDirectory)
                        .sorted()
                        .map(dir -> dir.resolve("Live2D_Cubism.jar"))
                        .filter(Files::isRegularFile)
                        .forEach(jars::add);
            }
        }
        final Path win5305 = Path.of(
                System.getProperty("user.home"),
                ".local/share/cubism-reference/5.3.05/proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/Live2D_Cubism.jar");
        if (Files.isRegularFile(win5305) && !jars.contains(win5305)) {
            jars.add(win5305);
        }
        return List.copyOf(jars);
    }

    private static URLClassLoader openHostJarLoader(final Path jarPath) throws IOException {
        return openHostJarLoader(jarPath, null);
    }

    private static URLClassLoader openHostJarLoader(final Path jarPath, final Path patchRoot) throws IOException {
        final Path normalizedHostJar = jarPath.toAbsolutePath().normalize();
        final List<URL> urls = new ArrayList<>();
        try (var files = Files.walk(jarPath.getParent(), java.nio.file.FileVisitOption.FOLLOW_LINKS)) {
            files.filter(p -> p.toString().endsWith(".jar"))
                    .filter(p ->
                            patchRoot == null || !p.toAbsolutePath().normalize().equals(normalizedHostJar))
                    .map(MemoryLeakMitigationTest::toUrlUnchecked)
                    .forEach(urls::add);
        }
        for (final Path extra : List.of(
                jarPath.getParent().resolve("jogl-all.jar"),
                jarPath.getParent().resolve("jogl/jogl-all.jar"),
                jarPath.getParent().getParent().resolve("5.3.03/jogl-all.jar"),
                jarPath.getParent().resolve("gluegen-rt.jar"),
                jarPath.getParent().resolve("jogl/gluegen-rt.jar"),
                jarPath.getParent().getParent().resolve("5.3.03/gluegen-rt.jar"))) {
            if (Files.isRegularFile(extra)) {
                final URL url = toUrlUnchecked(extra);
                if (!urls.contains(url)) {
                    urls.add(url);
                }
            }
        }
        final JarFile unverifiedHostJar = patchRoot == null ? null : new JarFile(jarPath.toFile(), false);
        return new URLClassLoader(urls.toArray(URL[]::new), MemoryLeakMitigationTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                final String internal = name.replace('.', '/');
                if (patchRoot != null) {
                    final Path patched = patchRoot.resolve(internal + ".class");
                    if (Files.isRegularFile(patched)) {
                        try {
                            final byte[] bytes = Files.readAllBytes(patched);
                            return defineClass(name, bytes, 0, bytes.length);
                        } catch (final IOException failure) {
                            throw new ClassNotFoundException(name, failure);
                        }
                    }
                    final JarEntry entry = unverifiedHostJar.getJarEntry(internal + ".class");
                    if (entry != null) {
                        try (InputStream in = unverifiedHostJar.getInputStream(entry)) {
                            final byte[] bytes = in.readAllBytes();
                            return defineClass(name, bytes, 0, bytes.length);
                        } catch (final IOException failure) {
                            throw new ClassNotFoundException(name, failure);
                        }
                    }
                }
                try {
                    return super.findClass(name);
                } catch (final ClassNotFoundException missing) {
                    if (name.startsWith("com.jogamp.common.")
                            || "org.jdom.Element".equals(name)
                            || name.startsWith("com.formdev.flatlaf.")) {
                        final boolean isInterface = name.endsWith("WriteCloneable") || name.endsWith("Lock");
                        final String superOwner;
                        if ("com.jogamp.common.util.VersionNumberString".equals(name)) {
                            superOwner = "com/jogamp/common/util/VersionNumber";
                        } else if (name.endsWith("CheckBox")) {
                            superOwner = "javax/swing/JCheckBox";
                        } else {
                            superOwner = "java/lang/Object";
                        }
                        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                        final int acc = isInterface ? (ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT) : ACC_PUBLIC;
                        cw.visit(V17, acc, internal, null, superOwner, null);
                        if (!isInterface) {
                            emitDefaultCtor(cw, superOwner);
                        }
                        cw.visitEnd();
                        final byte[] stub = cw.toByteArray();
                        return defineClass(name, stub, 0, stub.length);
                    }
                    throw missing;
                }
            }

            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null && (name.startsWith("com.jogamp.") || name.startsWith("com.live2d."))) {
                        try {
                            loaded = findClass(name);
                        } catch (final ClassNotFoundException ignored) {
                            // Fall through to parent loader.
                        }
                    }
                    if (loaded != null) {
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }
                return super.loadClass(name, resolve);
            }

            @Override
            public void close() throws IOException {
                try {
                    if (unverifiedHostJar != null) {
                        unverifiedHostJar.close();
                    }
                } finally {
                    super.close();
                }
            }
        };
    }

    private static URL toUrlUnchecked(final Path path) {
        try {
            return path.toUri().toURL();
        } catch (final IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void writePatchedClass(final Path outDir, final String owner, final byte[] bytes)
            throws IOException {
        final Path outFile = outDir.resolve(owner + ".class");
        Files.createDirectories(outFile.getParent());
        Files.write(outFile, bytes);
    }

    private static void runStrictVerifySubprocess(final Path manifestFile, final int expectedCount) throws Exception {
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final Process process = new ProcessBuilder(
                        javaExe,
                        XVERIFY_ALL_FLAG,
                        "-cp",
                        System.getProperty("java.class.path"),
                        StrictVerifyChild.class.getName(),
                        manifestFile.toString(),
                        Integer.toString(expectedCount))
                .redirectErrorStream(true)
                .start();
        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Strict -Xverify:all timed out");
        assertEquals(0, process.exitValue(), "Strict -Xverify:all failed:\n" + output);
    }

    /** Child entrypoint launched under {@code -Xverify:all} to link all woven host classes. */
    public static final class StrictVerifyChild {
        private StrictVerifyChild() {}

        public static void main(final String[] args) throws Exception {
            final List<String> lines = Files.readAllLines(Path.of(args[0]));
            final int expectedCount = Integer.parseInt(args[1]);
            String currentTag = null;
            URLClassLoader currentLoader = null;
            int verifiedCount = 0;
            try {
                for (final String line : lines) {
                    if (line.isBlank()) {
                        continue;
                    }
                    final String[] parts = line.split("\t");
                    final String tag = parts[0];
                    final Path jarPath = Path.of(parts[1]);
                    final Path patchRoot = Path.of(parts[2]);
                    final String internalName = parts[3];
                    if (!tag.equals(currentTag)) {
                        if (currentLoader != null) {
                            currentLoader.close();
                        }
                        currentTag = tag;
                        currentLoader = openHostJarLoader(jarPath, patchRoot);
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
                throw new IllegalStateException("Unexpected verified count: " + verifiedCount + " != " + expectedCount);
            }
        }
    }

    private static byte[] readJarEntry(final JarFile jar, final String entryName) throws IOException {
        final JarEntry entry = jar.getJarEntry(entryName);
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static void forceGcUntilCollected(final WeakReference<Object> ref) {
        for (int attempt = 0; attempt < 20 && ref.get() != null; attempt++) {
            final byte[] scratch = new byte[2 * 1024 * 1024];
            if (scratch.length == 0) {
                throw new AssertionError();
            }
            System.gc();
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static byte[] buildSimpleVoidClass(final String owner, final String methodName) {
        final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        w.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
        emitDefaultCtor(w, "java/lang/Object");
        final MethodVisitor m = w.visitMethod(ACC_PUBLIC, methodName, "()V", null, null);
        m.visitCode();
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    private static void emitDefaultCtor(final ClassWriter w, final String superOwner) {
        final MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, superOwner, "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    private static final class TrackedBufferedImage extends BufferedImage {
        private final AtomicBoolean flushed;

        private TrackedBufferedImage(final int size, final AtomicBoolean flushed) {
            super(size, size, BufferedImage.TYPE_INT_ARGB);
            this.flushed = flushed;
        }

        @Override
        public void flush() {
            super.flush();
            if (flushed != null) {
                flushed.set(true);
            }
        }
    }

    private static final class StubLoader extends URLClassLoader {
        private final ProtectionDomain domain;
        private final Map<String, byte[]> classes = new HashMap<>();

        private StubLoader(final Path artifact) throws IOException {
            super(new URL[0], MemoryLeakMitigationTest.class.getClassLoader());
            this.domain = new ProtectionDomain(
                    new CodeSource(artifact.toUri().toURL(), (java.security.CodeSigner[]) null), new Permissions());
        }

        private void registerAll(final Map<String, byte[]> defs) {
            classes.putAll(defs);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null && classes.containsKey(name.replace('.', '/'))) {
                    loaded = findClass(name);
                }
                if (loaded != null) {
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] bytes = classes.remove(internal);
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length, domain);
            }
            return super.findClass(name);
        }
    }

    private static final class SyntheticHost {
        private final StubLoader loader;
        private final Map<String, byte[]> rawClasses = new HashMap<>();

        private SyntheticHost(final Path artifact) throws IOException {
            this.loader = new StubLoader(artifact);
            buildAll();
        }

        private void defineAll(final MemoryLeakMitigationTransformer transformer) {
            final Map<String, byte[]> finalDefs = new HashMap<>();
            for (final Map.Entry<String, byte[]> entry : rawClasses.entrySet()) {
                final byte[] woven = transformer == null
                        ? null
                        : transformer.transform(null, loader, entry.getKey(), null, loader.domain, entry.getValue());
                finalDefs.put(entry.getKey(), woven != null ? woven : entry.getValue());
            }
            loader.registerAll(finalDefs);
        }

        private Class<?> load(final String internalName) throws ClassNotFoundException {
            return loader.loadClass(internalName.replace('/', '.'));
        }

        private void renameFirstPart(final Object panel, final String newName) throws Exception {
            final List<?> parts = (List<?>) panel.getClass().getMethod("t").invoke(panel);
            final Object part = parts.get(0);
            part.getClass().getMethod("setLocalName", String.class).invoke(part, newName);
        }

        private Object buildMeshEditorWithBuffer(final Object vbo) throws Exception {
            final Class<?> vcCls = load(MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER);
            final Object vc = vcCls.getConstructor().newInstance();
            final Object root = load(MemoryLeakMitigationTarget.G_ENTITY_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object child = load(MemoryLeakMitigationTarget.G_ENTITY_OWNER)
                    .getConstructor()
                    .newInstance();
            final Object mesh =
                    load("com/live2d/graphics3d/mesh/GMesh2").getConstructor().newInstance();
            mesh.getClass().getField("posBuffer").set(mesh, vbo);
            final Object container = load("com/live2d/graphics3d/component/GMeshContainer")
                    .getConstructor(load("com/live2d/graphics3d/mesh/a"))
                    .newInstance(mesh);
            final Object renderer = load(MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER)
                    .getConstructor(container.getClass())
                    .newInstance(container);
            ((List<Object>) child.getClass().getMethod("getComponents").invoke(child)).add(renderer);
            ((List<Object>) root.getClass().getMethod("getChildren").invoke(root)).add(child);
            vcCls.getField("parentOfMeshes_entity").set(vc, root);
            return vc;
        }

        private void buildAll() {
            addSimpleArrayList("com/live2d/type/CArrayList");
            addSimpleInterface("com/live2d/core/a");
            addSimpleInterface("com/live2d/core/ICopyable");
            addSimpleInterface("com/live2d/doc/IEditMode");
            addSimpleInterface("com/live2d/graphics/ICImageResourceUser");
            addSimpleClass("com/live2d/util/f/n", null, new String[] {"e:Ljava/util/HashMap;:S"}, true);
            addSimpleClass(
                    "com/live2d/graphics3d/rendering/b",
                    null,
                    new String[] {"b:Ljava/lang/Object;:S", "c:Ljava/util/HashMap;:S"},
                    true);
            addSimpleClass("com/live2d/type/CGuid", null, new String[0], false);
            addSimpleClass("com/live2d/type/CPartGuid", "com/live2d/type/CGuid", new String[0], false);
            addSimpleClass("com/live2d/type/CDeformerGuid", "com/live2d/type/CGuid", new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/id/CPartId", null, new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/id/CDrawableId", null, new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/id/CDeformerId", null, new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/drawable/ColorComposition", null, new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/drawable/AlphaComposition", null, new String[0], false);
            addSimpleClass("com/live2d/cubism/doc/model/interpolator/KeyformGridSource", null, new String[0], false);
            addDrawableAndFormTypes();
            addSimpleClass(
                    "com/live2d/cubism/doc/model/parts/CPart",
                    null,
                    new String[] {"drawOrder:I:I"},
                    false,
                    "getDrawOrder:()I:field:drawOrder");
            addSimpleClass(
                    "com/live2d/cubism/doc/model/alias/CAlias",
                    null,
                    new String[] {"drawOrder:I:I"},
                    false,
                    "getDrawOrder:()I:field:drawOrder");
            addControllableMethods();
            addPartsHierarchyTypes();
            addDeformerHierarchyAndPanelTypes();
            addGlTypes();
            addEntityAndMeshTypes();
            addTextureTypes();
            addWrapperAndContextTypes();
            addUndoAndDocumentTypes();
            addImageTypes();
            addInspectorAndParamWidgetTypes();
            addParameterRefreshCallbackType();
        }

        private void addDrawableAndFormTypes() {
            final ClassWriter dw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            dw.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.DRAWABLE_OWNER, null, "java/lang/Object", null);
            dw.visitField(ACC_PUBLIC, "drawOrder", "I", null, null).visitEnd();
            dw.visitField(ACC_PUBLIC, "clipper", "Z", null, null).visitEnd();
            emitDefaultCtor(dw, "java/lang/Object");
            emitIntFieldGetter(dw, MemoryLeakMitigationTarget.DRAWABLE_OWNER, "getDrawOrder", "drawOrder");
            emitBooleanFieldGetter(dw, MemoryLeakMitigationTarget.DRAWABLE_OWNER, "isClipper", "clipper");
            emitBooleanFieldSetter(dw, MemoryLeakMitigationTarget.DRAWABLE_OWNER, "setClipper", "clipper");
            dw.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.DRAWABLE_OWNER, dw.toByteArray());

            final ClassWriter df = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            df.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER, null, "java/lang/Object", null);
            df.visitField(ACC_PUBLIC, "drawOrder", "I", null, null).visitEnd();
            emitDefaultCtor(df, "java/lang/Object");
            emitIntFieldGetter(df, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER, "getDrawOrder", "drawOrder");
            emitIntFieldSetter(df, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER, "setDrawOrder", "drawOrder");
            final MethodVisitor sz = df.visitMethod(ACC_PUBLIC, "setZero", "()V", null, null);
            sz.visitCode();
            sz.visitVarInsn(ALOAD, 0);
            sz.visitInsn(ICONST_0);
            sz.visitMethodInsn(
                    INVOKEVIRTUAL, MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER, "setDrawOrder", "(I)V", false);
            sz.visitInsn(RETURN);
            sz.visitMaxs(0, 0);
            sz.visitEnd();
            df.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.DRAWABLE_FORM_OWNER, df.toByteArray());

            final ClassWriter pf = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            pf.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.PART_FORM_OWNER, null, "java/lang/Object", null);
            pf.visitField(ACC_PUBLIC, "drawOrder", "I", null, null).visitEnd();
            emitDefaultCtor(pf, "java/lang/Object");
            emitIntFieldGetter(pf, MemoryLeakMitigationTarget.PART_FORM_OWNER, "getDrawOrder", "drawOrder");
            emitIntFieldSetter(pf, MemoryLeakMitigationTarget.PART_FORM_OWNER, "setDrawOrder", "drawOrder");
            final MethodVisitor interp = pf.visitMethod(
                    ACC_PUBLIC, "interpolate", MemoryLeakMitigationTarget.PART_FORM_INTERPOLATE_DESCRIPTOR, null, null);
            interp.visitCode();
            interp.visitVarInsn(ALOAD, 0);
            interp.visitInsn(ICONST_0);
            interp.visitMethodInsn(
                    INVOKEVIRTUAL, MemoryLeakMitigationTarget.PART_FORM_OWNER, "setDrawOrder", "(I)V", false);
            interp.visitInsn(RETURN);
            interp.visitMaxs(0, 0);
            interp.visitEnd();
            pf.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.PART_FORM_OWNER, pf.toByteArray());
        }

        private void addParameterRefreshCallbackType() {
            final String owner = modernTarget().parameterRefreshOwner();
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC, "action", "Ljava/lang/Runnable;", null, null)
                    .visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "invoke", "()Ljava/lang/Object;", null, null);
            mv.visitCode();
            final Label done = new Label();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, owner, "action", "Ljava/lang/Runnable;");
            mv.visitJumpInsn(IFNULL, done);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, owner, "action", "Ljava/lang/Runnable;");
            mv.visitMethodInsn(INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
            mv.visitLabel(done);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            rawClasses.put(owner, cw.toByteArray());
        }

        private void addControllableMethods() {

            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(ACC_PUBLIC, "id", "Lcom/live2d/type/CGuid;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC, "guid", "Lcom/live2d/type/CGuid;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC, "targetDeformerGuid", "Lcom/live2d/type/CGuid;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC, "localName", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC, "visible", "Z", null, null).visitEnd();
            cw.visitField(ACC_PUBLIC, "locked", "Z", null, null).visitEnd();
            cw.visitField(ACC_PUBLIC, "lockedInHierarchy", "Z", null, null).visitEnd();
            cw.visitField(ACC_PUBLIC, "getLocalNameCalls", "I", null, null).visitEnd();
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "com/live2d/type/CGuid");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CGuid", "<init>", "()V", false);
            ctor.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "id",
                    "Lcom/live2d/type/CGuid;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "com/live2d/type/CGuid");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CGuid", "<init>", "()V", false);
            ctor.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "guid",
                    "Lcom/live2d/type/CGuid;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "com/live2d/type/CGuid");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CGuid", "<init>", "()V", false);
            ctor.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "targetDeformerGuid",
                    "Lcom/live2d/type/CGuid;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitLdcInsn("PartA");
            ctor.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "localName",
                    "Ljava/lang/String;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitInsn(ICONST_1);
            ctor.visitFieldInsn(PUTFIELD, "com/live2d/cubism/doc/model/ACParameterControllableSource", "visible", "Z");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            emitFieldGetter(
                    cw,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "getId",
                    "()Lcom/live2d/type/CGuid;",
                    "id");
            emitFieldGetter(
                    cw,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "getGuid",
                    "()Lcom/live2d/type/CGuid;",
                    "guid");
            emitFieldGetter(
                    cw,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "getTargetDeformerGuid",
                    "()Lcom/live2d/type/CGuid;",
                    "targetDeformerGuid");
            final MethodVisitor gln = cw.visitMethod(ACC_PUBLIC, "getLocalName", "()Ljava/lang/String;", null, null);
            gln.visitCode();
            gln.visitVarInsn(ALOAD, 0);
            gln.visitInsn(DUP);
            gln.visitFieldInsn(
                    GETFIELD, "com/live2d/cubism/doc/model/ACParameterControllableSource", "getLocalNameCalls", "I");
            gln.visitInsn(ICONST_1);
            gln.visitInsn(IADD);
            gln.visitFieldInsn(
                    PUTFIELD, "com/live2d/cubism/doc/model/ACParameterControllableSource", "getLocalNameCalls", "I");
            gln.visitVarInsn(ALOAD, 0);
            gln.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "localName",
                    "Ljava/lang/String;");
            gln.visitInsn(ARETURN);
            gln.visitMaxs(0, 0);
            gln.visitEnd();
            emitBooleanFieldGetter(
                    cw, "com/live2d/cubism/doc/model/ACParameterControllableSource", "isVisible", "visible");
            emitBooleanFieldGetter(
                    cw, "com/live2d/cubism/doc/model/ACParameterControllableSource", "isLocked", "locked");
            emitBooleanFieldGetter(
                    cw,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "isLockedInHierarchy",
                    "lockedInHierarchy");
            emitBooleanFieldGetter(
                    cw, "com/live2d/cubism/doc/model/ACParameterControllableSource", "isVisibleInHierarchy", "visible");
            emitFieldSetter(
                    cw,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "setLocalName",
                    "(Ljava/lang/String;)V",
                    "localName",
                    "Ljava/lang/String;");
            emitBooleanFieldSetter(
                    cw, "com/live2d/cubism/doc/model/ACParameterControllableSource", "setVisible", "visible");
            emitBooleanFieldSetter(
                    cw, "com/live2d/cubism/doc/model/ACParameterControllableSource", "setLocked", "locked");
            emitVoidMethod(cw, "setParentGuid", MemoryLeakMitigationTarget.SET_PARENT_GUID_DESCRIPTOR);
            emitVoidMethod(cw, "internal_setParent", MemoryLeakMitigationTarget.INTERNAL_SET_PARENT_DESCRIPTOR);
            emitVoidMethod(
                    cw,
                    MemoryLeakMitigationTarget.INTERNAL_SET_VIS_LOCK_METHOD,
                    MemoryLeakMitigationTarget.PARTS_BOOLEAN_PAIR_DESCRIPTOR);
            emitVoidMethod(cw, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            cw.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/ACParameterControllableSource", cw.toByteArray());

            // CGuid hashCode/equals delegates to idStr so value updates invalidate hashes deterministically.
            final ClassWriter gw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gw.visit(V17, ACC_PUBLIC, "com/live2d/type/CGuid", null, "java/lang/Object", null);
            gw.visitField(ACC_PUBLIC, "idStr", "Ljava/lang/String;", null, null).visitEnd();
            final MethodVisitor gc = gw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            gc.visitCode();
            gc.visitVarInsn(ALOAD, 0);
            gc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gc.visitVarInsn(ALOAD, 0);
            gc.visitLdcInsn("id-1");
            gc.visitFieldInsn(PUTFIELD, "com/live2d/type/CGuid", "idStr", "Ljava/lang/String;");
            gc.visitInsn(RETURN);
            gc.visitMaxs(0, 0);
            gc.visitEnd();
            emitFieldGetter(gw, "com/live2d/type/CGuid", "getIdString", "()Ljava/lang/String;", "idStr");
            final MethodVisitor gh = gw.visitMethod(ACC_PUBLIC, "hashCode", "()I", null, null);
            gh.visitCode();
            gh.visitVarInsn(ALOAD, 0);
            gh.visitFieldInsn(GETFIELD, "com/live2d/type/CGuid", "idStr", "Ljava/lang/String;");
            gh.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "hashCode", "()I", false);
            gh.visitInsn(IRETURN);
            gh.visitMaxs(0, 0);
            gh.visitEnd();
            gw.visitEnd();
            rawClasses.put("com/live2d/type/CGuid", gw.toByteArray());
        }

        private void addPartsHierarchyTypes() {
            addSimpleInterface("com/live2d/cubism/doc/model/parts/m");

            final ClassWriter acDrawableSrc = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            acDrawableSrc.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/drawable/ACDrawableSource",
                    null,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null);
            emitDefaultCtor(acDrawableSrc, "com/live2d/cubism/doc/model/ACParameterControllableSource");
            emitVoidMethod(acDrawableSrc, "setId", MemoryLeakMitigationTarget.SET_DRAWABLE_ID_DESCRIPTOR);
            emitFieldSetter(
                    acDrawableSrc,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "setTargetDeformerGuid",
                    MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR,
                    "targetDeformerGuid",
                    "Lcom/live2d/type/CGuid;");
            emitVoidMethod(acDrawableSrc, "setClipGuidList", MemoryLeakMitigationTarget.SET_CLIP_GUID_LIST_DESCRIPTOR);
            emitVoidMethod(
                    acDrawableSrc, "setInvertClippingMask", MemoryLeakMitigationTarget.BOOLEAN_SETTER_DESCRIPTOR);
            emitVoidMethod(acDrawableSrc, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            acDrawableSrc.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/drawable/ACDrawableSource", acDrawableSrc.toByteArray());

            final ClassWriter aliasSrc = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            aliasSrc.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/alias/CAliasSource",
                    null,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null);
            emitDefaultCtor(aliasSrc, "com/live2d/cubism/doc/model/ACParameterControllableSource");
            aliasSrc.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/alias/CAliasSource", aliasSrc.toByteArray());

            final ClassWriter ps = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ps.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    null,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    null);
            ps.visitField(ACC_PUBLIC, "children", "Ljava/util/List;", null, null)
                    .visitEnd();
            ps.visitField(ACC_PUBLIC, "childGuids", "Ljava/util/List;", null, null)
                    .visitEnd();
            ps.visitField(ACC_PUBLIC, "enableDrawOrderGroup", "Z", null, null).visitEnd();
            final MethodVisitor psCtor = ps.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            psCtor.visitCode();
            psCtor.visitVarInsn(ALOAD, 0);
            psCtor.visitMethodInsn(
                    INVOKESPECIAL, "com/live2d/cubism/doc/model/ACParameterControllableSource", "<init>", "()V", false);
            psCtor.visitVarInsn(ALOAD, 0);
            psCtor.visitTypeInsn(NEW, "java/util/ArrayList");
            psCtor.visitInsn(DUP);
            psCtor.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            psCtor.visitFieldInsn(
                    PUTFIELD, "com/live2d/cubism/doc/model/parts/CPartSource", "children", "Ljava/util/List;");
            psCtor.visitVarInsn(ALOAD, 0);
            psCtor.visitTypeInsn(NEW, "java/util/ArrayList");
            psCtor.visitInsn(DUP);
            psCtor.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            psCtor.visitFieldInsn(
                    PUTFIELD, "com/live2d/cubism/doc/model/parts/CPartSource", "childGuids", "Ljava/util/List;");
            psCtor.visitInsn(RETURN);
            psCtor.visitMaxs(0, 0);
            psCtor.visitEnd();
            emitFieldGetter(
                    ps,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getChildren",
                    "()Ljava/util/List;",
                    "children");
            emitFieldGetter(
                    ps,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getChildGuids",
                    "()Ljava/util/List;",
                    "childGuids");
            emitBooleanFieldGetter(
                    ps,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getEnableDrawOrderGroup",
                    "enableDrawOrderGroup");
            emitVoidMethod(ps, "setId", MemoryLeakMitigationTarget.SET_PART_ID_DESCRIPTOR);
            emitFieldSetter(
                    ps,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "setTargetDeformerGuid",
                    MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR,
                    "targetDeformerGuid",
                    "Lcom/live2d/type/CGuid;");
            final MethodVisitor ac =
                    ps.visitMethod(ACC_PUBLIC, "addChild", MemoryLeakMitigationTarget.ADD_CHILD_DESCRIPTOR, null, null);
            ac.visitCode();
            ac.visitVarInsn(ALOAD, 0);
            ac.visitFieldInsn(
                    GETFIELD, "com/live2d/cubism/doc/model/parts/CPartSource", "children", "Ljava/util/List;");
            ac.visitVarInsn(ALOAD, 1);
            ac.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            ac.visitInsn(POP);
            ac.visitInsn(RETURN);
            ac.visitMaxs(0, 0);
            ac.visitEnd();
            emitVoidMethod(ps, "removeChild", MemoryLeakMitigationTarget.REMOVE_CHILD_DESCRIPTOR);
            emitVoidMethod(ps, "removeChildAt", MemoryLeakMitigationTarget.INT_SETTER_DESCRIPTOR);
            emitVoidMethod(ps, "removeAllChildren", "()V");
            emitVoidMethod(
                    ps,
                    MemoryLeakMitigationTarget.SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD,
                    MemoryLeakMitigationTarget.VOID_METHOD_DESCRIPTOR);
            emitVoidMethod(ps, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            ps.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/parts/CPartSource", ps.toByteArray());

            addPartsTraversalTypes();

            final ClassWriter am = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            am.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource",
                    null,
                    "com/live2d/cubism/doc/model/drawable/ACDrawableSource",
                    null);
            emitDefaultCtor(am, "com/live2d/cubism/doc/model/drawable/ACDrawableSource");
            emitReturnNull(am, "getAlphaComposition", "()Ljava/lang/Object;");
            emitReturnNewList(am, "getClipGuidList");
            emitBooleanGetter(am, "getInvertClippingMask", false);
            emitVoidMethod(am, "setColorComposition", MemoryLeakMitigationTarget.SET_COLOR_COMP_DESCRIPTOR);
            emitVoidMethod(am, "setAlphaComposition", MemoryLeakMitigationTarget.SET_ALPHA_COMP_DESCRIPTOR);
            emitVoidMethod(am, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            am.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource", am.toByteArray());

            final ClassWriter cm = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cm.visit(V17, ACC_PUBLIC, "com/live2d/cubism/doc/model/CModel", null, "java/lang/Object", null);
            cm.visitField(ACC_PUBLIC, "deformers", "Ljava/util/List;", null, null)
                    .visitEnd();
            cm.visitField(ACC_PUBLIC, "artMeshes", "Ljava/util/List;", null, null)
                    .visitEnd();
            cm.visitField(ACC_PUBLIC, "artPaths", "Ljava/util/List;", null, null)
                    .visitEnd();
            cm.visitField(ACC_PUBLIC, "drawableByGuid", "Ljava/util/Map;", null, null)
                    .visitEnd();
            cm.visitField(ACC_PUBLIC, "partByGuid", "Ljava/util/Map;", null, null)
                    .visitEnd();
            cm.visitField(ACC_PUBLIC, "aliasByGuid", "Ljava/util/Map;", null, null)
                    .visitEnd();
            final MethodVisitor cmc = cm.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            cmc.visitCode();
            cmc.visitVarInsn(ALOAD, 0);
            cmc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            for (final String lst : List.of("deformers", "artMeshes", "artPaths")) {
                cmc.visitVarInsn(ALOAD, 0);
                cmc.visitTypeInsn(NEW, "java/util/ArrayList");
                cmc.visitInsn(DUP);
                cmc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
                cmc.visitFieldInsn(PUTFIELD, "com/live2d/cubism/doc/model/CModel", lst, "Ljava/util/List;");
            }
            for (final String mapField : List.of("drawableByGuid", "partByGuid", "aliasByGuid")) {
                cmc.visitVarInsn(ALOAD, 0);
                cmc.visitTypeInsn(NEW, "java/util/HashMap");
                cmc.visitInsn(DUP);
                cmc.visitMethodInsn(INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
                cmc.visitFieldInsn(PUTFIELD, "com/live2d/cubism/doc/model/CModel", mapField, "Ljava/util/Map;");
            }
            cmc.visitInsn(RETURN);
            cmc.visitMaxs(0, 0);
            cmc.visitEnd();
            emitFieldGetter(
                    cm, "com/live2d/cubism/doc/model/CModel", "getAllDeformers", "()Ljava/util/List;", "deformers");
            emitFieldGetter(
                    cm, "com/live2d/cubism/doc/model/CModel", "getAllArtMeshes", "()Ljava/util/List;", "artMeshes");
            emitFieldGetter(
                    cm, "com/live2d/cubism/doc/model/CModel", "getAllArtPaths", "()Ljava/util/List;", "artPaths");
            final MethodVisitor gd = cm.visitMethod(
                    ACC_PUBLIC,
                    "getDrawable",
                    "(Lcom/live2d/type/CGuid;)Lcom/live2d/cubism/doc/model/drawable/ACDrawable;",
                    null,
                    null);
            gd.visitCode();
            gd.visitVarInsn(ALOAD, 0);
            gd.visitFieldInsn(GETFIELD, "com/live2d/cubism/doc/model/CModel", "drawableByGuid", "Ljava/util/Map;");
            gd.visitVarInsn(ALOAD, 1);
            gd.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            gd.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/drawable/ACDrawable");
            gd.visitInsn(ARETURN);
            gd.visitMaxs(0, 0);
            gd.visitEnd();
            final MethodVisitor gp = cm.visitMethod(
                    ACC_PUBLIC,
                    "getPart",
                    "(Lcom/live2d/type/CGuid;)Lcom/live2d/cubism/doc/model/parts/CPart;",
                    null,
                    null);
            gp.visitCode();
            gp.visitVarInsn(ALOAD, 0);
            gp.visitFieldInsn(GETFIELD, "com/live2d/cubism/doc/model/CModel", "partByGuid", "Ljava/util/Map;");
            gp.visitVarInsn(ALOAD, 1);
            gp.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            gp.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/parts/CPart");
            gp.visitInsn(ARETURN);
            gp.visitMaxs(0, 0);
            gp.visitEnd();
            final MethodVisitor ga = cm.visitMethod(
                    ACC_PUBLIC,
                    "getAlias",
                    "(Lcom/live2d/type/CGuid;)Lcom/live2d/cubism/doc/model/alias/CAlias;",
                    null,
                    null);
            ga.visitCode();
            ga.visitVarInsn(ALOAD, 0);
            ga.visitFieldInsn(GETFIELD, "com/live2d/cubism/doc/model/CModel", "aliasByGuid", "Ljava/util/Map;");
            ga.visitVarInsn(ALOAD, 1);
            ga.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            ga.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/alias/CAlias");
            ga.visitInsn(ARETURN);
            ga.visitMaxs(0, 0);
            ga.visitEnd();
            cm.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/CModel", cm.toByteArray());

            final ClassWriter ms = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ms.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER, null, "java/lang/Object", null);
            ms.visitField(ACC_PUBLIC, "rootPart", "Lcom/live2d/cubism/doc/model/parts/CPartSource;", null, null)
                    .visitEnd();
            ms.visitField(ACC_PUBLIC, "parts", "Ljava/util/List;", null, null).visitEnd();
            final MethodVisitor msc = ms.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            msc.visitCode();
            msc.visitVarInsn(ALOAD, 0);
            msc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            msc.visitVarInsn(ALOAD, 0);
            msc.visitTypeInsn(NEW, "com/live2d/cubism/doc/model/parts/CPartSource");
            msc.visitInsn(DUP);
            msc.visitMethodInsn(INVOKESPECIAL, "com/live2d/cubism/doc/model/parts/CPartSource", "<init>", "()V", false);
            msc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER,
                    "rootPart",
                    "Lcom/live2d/cubism/doc/model/parts/CPartSource;");
            msc.visitVarInsn(ALOAD, 0);
            msc.visitTypeInsn(NEW, "java/util/ArrayList");
            msc.visitInsn(DUP);
            msc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            msc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER, "parts", "Ljava/util/List;");
            msc.visitInsn(RETURN);
            msc.visitMaxs(0, 0);
            msc.visitEnd();
            emitFieldGetter(
                    ms,
                    MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER,
                    "getRootPart",
                    "()Lcom/live2d/cubism/doc/model/parts/CPartSource;",
                    "rootPart");
            emitFieldGetter(
                    ms, MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER, "getAllParts", "()Ljava/util/List;", "parts");
            emitVoidMethod(ms, "updateModelInstances", "()V");
            emitVoidMethod(ms, "updateVisibleAndLockHierarchy", "()V");
            emitVoidMethod(
                    ms,
                    "addParameterControllableSource",
                    MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_CONSUMER_DESCRIPTOR);
            emitVoidMethod(
                    ms,
                    "removeParameterControllableSource",
                    MemoryLeakMitigationTarget.CONTROLLABLE_SOURCE_CONSUMER_DESCRIPTOR);
            emitVoidMethod(ms, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            ms.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER, ms.toByteArray());

            final ClassWriter rt = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            rt.visit(V17, ACC_PUBLIC, "com/live2d/cubism/CEUpdateManager$b", null, "java/lang/Object", null);
            rt.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/cubism/CEUpdateManager$b;", null, null)
                    .visitEnd();
            rt.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "b", "Lcom/live2d/cubism/CEUpdateManager$b;", null, null)
                    .visitEnd();
            emitDefaultCtor(rt, "java/lang/Object");
            final MethodVisitor clinit = rt.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(NEW, "com/live2d/cubism/CEUpdateManager$b");
            clinit.visitInsn(DUP);
            clinit.visitMethodInsn(INVOKESPECIAL, "com/live2d/cubism/CEUpdateManager$b", "<init>", "()V", false);
            clinit.visitFieldInsn(
                    PUTSTATIC, "com/live2d/cubism/CEUpdateManager$b", "a", "Lcom/live2d/cubism/CEUpdateManager$b;");
            clinit.visitTypeInsn(NEW, "com/live2d/cubism/CEUpdateManager$b");
            clinit.visitInsn(DUP);
            clinit.visitMethodInsn(INVOKESPECIAL, "com/live2d/cubism/CEUpdateManager$b", "<init>", "()V", false);
            clinit.visitFieldInsn(
                    PUTSTATIC, "com/live2d/cubism/CEUpdateManager$b", "b", "Lcom/live2d/cubism/CEUpdateManager$b;");
            clinit.visitInsn(RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();
            rt.visitEnd();
            rawClasses.put("com/live2d/cubism/CEUpdateManager$b", rt.toByteArray());

            final ClassWriter um = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            um.visit(V17, ACC_PUBLIC, "com/live2d/cubism/CEUpdateManager", null, "java/lang/Object", null);
            emitDefaultCtor(um, "java/lang/Object");
            emitReturnNewList(um, "getSelectionGuidList");
            emitVoidMethod(um, "expandByObjectGuidPartsPalette", "(Ljava/util/List;)V");
            emitVoidMethod(um, "expandByObjectGuidDeformerPalette", "(Ljava/util/List;)V");
            um.visitEnd();
            rawClasses.put("com/live2d/cubism/CEUpdateManager", um.toByteArray());

            final ClassWriter pk = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            pk.visit(V17, ACC_PUBLIC, "com/live2d/cubism/pack/CECompletePack", null, "java/lang/Object", null);
            pk.visitField(ACC_PUBLIC, "um", "Lcom/live2d/cubism/CEUpdateManager;", null, null)
                    .visitEnd();
            final MethodVisitor pkc = pk.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            pkc.visitCode();
            pkc.visitVarInsn(ALOAD, 0);
            pkc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            pkc.visitVarInsn(ALOAD, 0);
            pkc.visitTypeInsn(NEW, "com/live2d/cubism/CEUpdateManager");
            pkc.visitInsn(DUP);
            pkc.visitMethodInsn(INVOKESPECIAL, "com/live2d/cubism/CEUpdateManager", "<init>", "()V", false);
            pkc.visitFieldInsn(
                    PUTFIELD, "com/live2d/cubism/pack/CECompletePack", "um", "Lcom/live2d/cubism/CEUpdateManager;");
            pkc.visitInsn(RETURN);
            pkc.visitMaxs(0, 0);
            pkc.visitEnd();
            emitFieldGetter(
                    pk,
                    "com/live2d/cubism/pack/CECompletePack",
                    "getUpdateManager",
                    "()Lcom/live2d/cubism/CEUpdateManager;",
                    "um");
            emitVoidMethod(pk, "repaintCanvas", "(Lcom/live2d/cubism/CEUpdateManager$b;)V");
            pk.visitEnd();
            rawClasses.put("com/live2d/cubism/pack/CECompletePack", pk.toByteArray());

            addUiWidgetAndPartsPanel();
        }

        private void addPartsTraversalTypes() {
            // kotlin/collections/CollectionsKt (first, drop, reverse)
            final ClassWriter kt = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            kt.visit(V17, ACC_PUBLIC | ACC_FINAL, "kotlin/collections/CollectionsKt", null, "java/lang/Object", null);
            kt.visitField(ACC_PUBLIC | ACC_STATIC, "dropCalls", "I", null, 0).visitEnd();
            final MethodVisitor ktFirst = kt.visitMethod(
                    ACC_PUBLIC | ACC_STATIC, "first", "(Ljava/util/List;)Ljava/lang/Object;", null, null);
            ktFirst.visitCode();
            ktFirst.visitVarInsn(ALOAD, 0);
            ktFirst.visitInsn(ICONST_0);
            ktFirst.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "get", "(I)Ljava/lang/Object;", true);
            ktFirst.visitInsn(ARETURN);
            ktFirst.visitMaxs(0, 0);
            ktFirst.visitEnd();

            final MethodVisitor ktDrop = kt.visitMethod(
                    ACC_PUBLIC | ACC_STATIC, "drop", "(Ljava/lang/Iterable;I)Ljava/util/List;", null, null);
            ktDrop.visitCode();
            ktDrop.visitFieldInsn(GETSTATIC, "kotlin/collections/CollectionsKt", "dropCalls", "I");
            ktDrop.visitInsn(ICONST_1);
            ktDrop.visitInsn(IADD);
            ktDrop.visitFieldInsn(PUTSTATIC, "kotlin/collections/CollectionsKt", "dropCalls", "I");
            ktDrop.visitTypeInsn(NEW, "java/util/ArrayList");
            ktDrop.visitInsn(DUP);
            ktDrop.visitVarInsn(ALOAD, 0);
            ktDrop.visitTypeInsn(CHECKCAST, "java/util/List");
            ktDrop.visitVarInsn(ILOAD, 1);
            ktDrop.visitVarInsn(ALOAD, 0);
            ktDrop.visitTypeInsn(CHECKCAST, "java/util/List");
            ktDrop.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "size", "()I", true);
            ktDrop.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "subList", "(II)Ljava/util/List;", true);
            ktDrop.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "(Ljava/util/Collection;)V", false);
            ktDrop.visitInsn(ARETURN);
            ktDrop.visitMaxs(0, 0);
            ktDrop.visitEnd();

            final MethodVisitor ktRev =
                    kt.visitMethod(ACC_PUBLIC | ACC_STATIC, "reverse", "(Ljava/util/List;)V", null, null);
            ktRev.visitCode();
            ktRev.visitVarInsn(ALOAD, 0);
            ktRev.visitMethodInsn(INVOKESTATIC, "java/util/Collections", "reverse", "(Ljava/util/List;)V", false);
            ktRev.visitInsn(RETURN);
            ktRev.visitMaxs(0, 0);
            ktRev.visitEnd();
            kt.visitEnd();
            rawClasses.put("kotlin/collections/CollectionsKt", kt.toByteArray());

            // parts/s
            final ClassWriter sCls = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            sCls.visit(V17, ACC_PUBLIC, "com/live2d/cubism/doc/model/parts/s", null, "java/lang/Object", new String[] {
                "com/live2d/cubism/doc/model/parts/m"
            });
            sCls.visitField(
                            ACC_PUBLIC | ACC_FINAL,
                            "a",
                            "Lcom/live2d/cubism/doc/model/ACParameterControllableSource;",
                            null,
                            null)
                    .visitEnd();
            sCls.visitField(ACC_PUBLIC, "order", "I", null, 0).visitEnd();
            final MethodVisitor sc = sCls.visitMethod(
                    ACC_PUBLIC, "<init>", "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;)V", null, null);
            sc.visitCode();
            sc.visitVarInsn(ALOAD, 0);
            sc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            sc.visitVarInsn(ALOAD, 0);
            sc.visitVarInsn(ALOAD, 1);
            sc.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/parts/s",
                    "a",
                    "Lcom/live2d/cubism/doc/model/ACParameterControllableSource;");
            sc.visitInsn(RETURN);
            sc.visitMaxs(0, 0);
            sc.visitEnd();
            sCls.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/parts/s", sCls.toByteArray());

            // parts/q
            final String qOwner = modernTarget().partsNodeOwner();
            final ClassWriter qCls = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            qCls.visit(V17, ACC_PUBLIC, qOwner, null, "java/lang/Object", new String[] {
                "com/live2d/cubism/doc/model/parts/m"
            });
            qCls.visitField(
                            ACC_PUBLIC | ACC_FINAL,
                            "source",
                            "Lcom/live2d/cubism/doc/model/parts/CPartSource;",
                            null,
                            null)
                    .visitEnd();
            qCls.visitField(ACC_PUBLIC | ACC_FINAL, "c", "Ljava/util/ArrayList;", null, null)
                    .visitEnd();
            final MethodVisitor qc = qCls.visitMethod(
                    ACC_PUBLIC, "<init>", "(Lcom/live2d/cubism/doc/model/parts/CPartSource;)V", null, null);
            qc.visitCode();
            qc.visitVarInsn(ALOAD, 0);
            qc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            qc.visitVarInsn(ALOAD, 0);
            qc.visitVarInsn(ALOAD, 1);
            qc.visitFieldInsn(PUTFIELD, qOwner, "source", "Lcom/live2d/cubism/doc/model/parts/CPartSource;");
            qc.visitVarInsn(ALOAD, 0);
            qc.visitTypeInsn(NEW, "java/util/ArrayList");
            qc.visitInsn(DUP);
            qc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            qc.visitFieldInsn(PUTFIELD, qOwner, "c", "Ljava/util/ArrayList;");
            qc.visitInsn(RETURN);
            qc.visitMaxs(0, 0);
            qc.visitEnd();
            emitFieldGetter(qCls, qOwner, "c", "()Ljava/util/ArrayList;", "c");
            qCls.visitEnd();
            rawClasses.put(qOwner, qCls.toByteArray());

            // parts/r with exact tailrec CollectionsKt.drop(1) shape
            final String rOwner = modernTarget().partsTraversalOwner();
            final String rDesc =
                    "(ZLjava/util/Set;Lcom/live2d/cubism/doc/model/CModel;ZZLjava/util/List;L" + qOwner + ";)V";
            final ClassWriter rCls = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            rCls.visit(V17, ACC_PUBLIC | ACC_FINAL, rOwner, null, "java/lang/Object", null);
            emitDefaultCtor(rCls, "java/lang/Object");

            final MethodVisitor inv = rCls.visitMethod(ACC_PUBLIC | ACC_STATIC, "invokeA", rDesc, null, null);
            inv.visitCode();
            inv.visitVarInsn(ILOAD, 0);
            inv.visitVarInsn(ALOAD, 1);
            inv.visitVarInsn(ALOAD, 2);
            inv.visitVarInsn(ILOAD, 3);
            inv.visitVarInsn(ILOAD, 4);
            inv.visitVarInsn(ALOAD, 5);
            inv.visitVarInsn(ALOAD, 6);
            inv.visitMethodInsn(INVOKESTATIC, rOwner, "a", rDesc, false);
            inv.visitInsn(RETURN);
            inv.visitMaxs(0, 0);
            inv.visitEnd();

            final MethodVisitor m = rCls.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "a", rDesc, null, null);
            m.visitCode();
            final Label loopStart = new Label();
            final Label nonEmpty = new Label();
            final Label checkType = new Label();
            final Label checkDrawable = new Label();
            final Label checkAlias = new Label();
            final Label addLeaf = new Label();
            final Label flatPart = new Label();
            final Label contDrop = new Label();

            m.visitLabel(loopStart);
            m.visitVarInsn(ALOAD, 5);
            m.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "isEmpty", "()Z", true);
            m.visitJumpInsn(IFEQ, nonEmpty);
            m.visitInsn(RETURN);

            m.visitLabel(nonEmpty);
            m.visitVarInsn(ALOAD, 5);
            m.visitMethodInsn(
                    INVOKESTATIC,
                    "kotlin/collections/CollectionsKt",
                    "first",
                    "(Ljava/util/List;)Ljava/lang/Object;",
                    false);
            m.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/ACParameterControllableSource");
            m.visitVarInsn(ASTORE, 8);

            m.visitVarInsn(ILOAD, 0);
            m.visitJumpInsn(IFEQ, contDrop);
            m.visitVarInsn(ALOAD, 1);
            m.visitVarInsn(ALOAD, 8);
            m.visitMethodInsn(INVOKEINTERFACE, "java/util/Set", "contains", "(Ljava/lang/Object;)Z", true);
            m.visitJumpInsn(IFEQ, contDrop);

            m.visitLabel(checkType);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(INSTANCEOF, "com/live2d/cubism/doc/model/parts/CPartSource");
            m.visitJumpInsn(IFEQ, checkDrawable);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/parts/CPartSource");
            m.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getEnableDrawOrderGroup",
                    "()Z",
                    false);
            m.visitJumpInsn(IFEQ, flatPart);

            m.visitTypeInsn(NEW, qOwner);
            m.visitInsn(DUP);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/parts/CPartSource");
            m.visitMethodInsn(
                    INVOKESPECIAL, qOwner, "<init>", "(Lcom/live2d/cubism/doc/model/parts/CPartSource;)V", false);
            m.visitVarInsn(ASTORE, 11);
            m.visitVarInsn(ALOAD, 6);
            m.visitMethodInsn(INVOKEVIRTUAL, qOwner, "c", "()Ljava/util/ArrayList;", false);
            m.visitVarInsn(ALOAD, 11);
            m.visitMethodInsn(INVOKEVIRTUAL, "java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", false);
            m.visitInsn(POP);
            m.visitVarInsn(ILOAD, 0);
            m.visitVarInsn(ALOAD, 1);
            m.visitVarInsn(ALOAD, 2);
            m.visitVarInsn(ILOAD, 3);
            m.visitVarInsn(ILOAD, 4);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/parts/CPartSource");
            m.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getChildren",
                    "()Ljava/util/List;",
                    false);
            m.visitVarInsn(ALOAD, 11);
            m.visitMethodInsn(INVOKESTATIC, rOwner, "a", rDesc, false);
            m.visitVarInsn(ILOAD, 4);
            m.visitJumpInsn(IFNE, contDrop);
            m.visitVarInsn(ALOAD, 11);
            m.visitMethodInsn(INVOKEVIRTUAL, qOwner, "c", "()Ljava/util/ArrayList;", false);
            m.visitTypeInsn(CHECKCAST, "java/util/List");
            m.visitMethodInsn(
                    INVOKESTATIC, "kotlin/collections/CollectionsKt", "reverse", "(Ljava/util/List;)V", false);
            m.visitJumpInsn(GOTO, contDrop);

            m.visitLabel(flatPart);
            m.visitVarInsn(ILOAD, 0);
            m.visitVarInsn(ALOAD, 1);
            m.visitVarInsn(ALOAD, 2);
            m.visitVarInsn(ILOAD, 3);
            m.visitVarInsn(ILOAD, 4);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/parts/CPartSource");
            m.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/cubism/doc/model/parts/CPartSource",
                    "getChildren",
                    "()Ljava/util/List;",
                    false);
            m.visitVarInsn(ALOAD, 6);
            m.visitMethodInsn(INVOKESTATIC, rOwner, "a", rDesc, false);
            m.visitJumpInsn(GOTO, contDrop);

            m.visitLabel(checkDrawable);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(INSTANCEOF, "com/live2d/cubism/doc/model/drawable/ACDrawableSource");
            m.visitJumpInsn(IFEQ, checkAlias);
            m.visitVarInsn(ILOAD, 3);
            m.visitJumpInsn(IFEQ, addLeaf);
            m.visitVarInsn(ALOAD, 8);
            m.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/cubism/doc/model/ACParameterControllableSource",
                    "isVisibleInHierarchy",
                    "()Z",
                    false);
            m.visitJumpInsn(IFEQ, contDrop);

            m.visitLabel(addLeaf);
            m.visitVarInsn(ALOAD, 6);
            m.visitMethodInsn(INVOKEVIRTUAL, qOwner, "c", "()Ljava/util/ArrayList;", false);
            m.visitTypeInsn(NEW, "com/live2d/cubism/doc/model/parts/s");
            m.visitInsn(DUP);
            m.visitVarInsn(ALOAD, 8);
            m.visitMethodInsn(
                    INVOKESPECIAL,
                    "com/live2d/cubism/doc/model/parts/s",
                    "<init>",
                    "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;)V",
                    false);
            m.visitMethodInsn(INVOKEVIRTUAL, "java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", false);
            m.visitInsn(POP);
            m.visitJumpInsn(GOTO, contDrop);

            m.visitLabel(checkAlias);
            m.visitVarInsn(ALOAD, 8);
            m.visitTypeInsn(INSTANCEOF, "com/live2d/cubism/doc/model/alias/CAliasSource");
            m.visitJumpInsn(IFEQ, contDrop);
            m.visitVarInsn(ALOAD, 6);
            m.visitMethodInsn(INVOKEVIRTUAL, qOwner, "c", "()Ljava/util/ArrayList;", false);
            m.visitTypeInsn(NEW, "com/live2d/cubism/doc/model/parts/s");
            m.visitInsn(DUP);
            m.visitVarInsn(ALOAD, 8);
            m.visitMethodInsn(
                    INVOKESPECIAL,
                    "com/live2d/cubism/doc/model/parts/s",
                    "<init>",
                    "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;)V",
                    false);
            m.visitMethodInsn(INVOKEVIRTUAL, "java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", false);
            m.visitInsn(POP);

            m.visitLabel(contDrop);
            m.visitVarInsn(ALOAD, 5);
            m.visitTypeInsn(CHECKCAST, "java/lang/Iterable");
            m.visitInsn(ICONST_1);
            m.visitMethodInsn(
                    INVOKESTATIC,
                    "kotlin/collections/CollectionsKt",
                    "drop",
                    "(Ljava/lang/Iterable;I)Ljava/util/List;",
                    false);
            m.visitVarInsn(ASTORE, 7);
            m.visitVarInsn(ALOAD, 6);
            m.visitVarInsn(ASTORE, 8);
            m.visitVarInsn(ALOAD, 7);
            m.visitVarInsn(ASTORE, 5);
            m.visitVarInsn(ALOAD, 8);
            m.visitVarInsn(ASTORE, 6);
            m.visitJumpInsn(GOTO, loopStart);
            m.visitMaxs(0, 0);
            m.visitEnd();

            rCls.visitEnd();
            rawClasses.put(rOwner, rCls.toByteArray());
        }

        private void addUiWidgetAndPartsPanel() {
            // Controls extending simple stubs for PartsPaletteHelper.
            for (final String ctrl : List.of(
                    "com/live2d/ui/control/CTextField",
                    "com/live2d/ui/control/CTwoStateIconButton",
                    "com/live2d/ui/control/CCheckBox")) {
                final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                w.visit(V17, ACC_PUBLIC, ctrl, null, "com/live2d/ui/CWidget", null);
                emitDefaultCtor(w, "com/live2d/ui/CWidget");
                if (ctrl.endsWith("CTextField")) {
                    final MethodVisitor gt = w.visitMethod(ACC_PUBLIC, "getText", "()Ljava/lang/String;", null, null);
                    gt.visitCode();
                    gt.visitLdcInsn("");
                    gt.visitInsn(ARETURN);
                    gt.visitMaxs(0, 0);
                    gt.visitEnd();
                } else if (ctrl.endsWith("CTwoStateIconButton")) {
                    final MethodVisitor gs = w.visitMethod(ACC_PUBLIC, "getState", "()Ljava/lang/Object;", null, null);
                    gs.visitCode();
                    gs.visitLdcInsn("A");
                    gs.visitInsn(ARETURN);
                    gs.visitMaxs(0, 0);
                    gs.visitEnd();
                } else {
                    emitBooleanGetter(w, "isSelected", false);
                }
                w.visitEnd();
                rawClasses.put(ctrl, w.toByteArray());
            }

            // com/live2d/ui/m holding KeyListener & FocusListener
            final ClassWriter uim = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            uim.visit(
                    V17, ACC_PUBLIC, MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER, null, "java/lang/Object", null);
            uim.visitField(ACC_PUBLIC, "kl", "Ljava/awt/event/KeyListener;", null, null)
                    .visitEnd();
            uim.visitField(ACC_PUBLIC, "fl", "Ljava/awt/event/FocusListener;", null, null)
                    .visitEnd();
            emitDefaultCtor(uim, "java/lang/Object");
            uim.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER, uim.toByteArray());

            // com/live2d/ui/CWidget
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.C_WIDGET_OWNER, null, "java/lang/Object", null);
            cw.visitField(
                            ACC_PUBLIC,
                            "eventImpl",
                            "L" + MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC, "comp", "Ljavax/swing/JComponent;", null, null)
                    .visitEnd();
            final MethodVisitor cwc = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            cwc.visitCode();
            cwc.visitVarInsn(ALOAD, 0);
            cwc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            cwc.visitVarInsn(ALOAD, 0);
            cwc.visitTypeInsn(NEW, MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER);
            cwc.visitInsn(DUP);
            cwc.visitMethodInsn(
                    INVOKESPECIAL, MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER, "<init>", "()V", false);
            cwc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.C_WIDGET_OWNER,
                    "eventImpl",
                    "L" + MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER + ";");
            cwc.visitVarInsn(ALOAD, 0);
            cwc.visitTypeInsn(NEW, "javax/swing/JPanel");
            cwc.visitInsn(DUP);
            cwc.visitMethodInsn(INVOKESPECIAL, "javax/swing/JPanel", "<init>", "()V", false);
            cwc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.C_WIDGET_OWNER, "comp", "Ljavax/swing/JComponent;");
            cwc.visitInsn(RETURN);
            cwc.visitMaxs(0, 0);
            cwc.visitEnd();
            emitFieldGetter(
                    cw,
                    MemoryLeakMitigationTarget.C_WIDGET_OWNER,
                    "getJComponent",
                    "()Ljavax/swing/JComponent;",
                    "comp");
            cw.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.C_WIDGET_OWNER, cw.toByteArray());

            final ClassWriter vbox = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            vbox.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.CVBOX_OWNER, null, "com/live2d/ui/CWidget", null);
            emitDefaultCtor(vbox, "com/live2d/ui/CWidget");
            emitVoidMethod(vbox, MemoryLeakMitigationTarget.REMOVE_ALL_METHOD, "()V");
            vbox.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.CVBOX_OWNER, vbox.toByteArray());

            // CTreeTable extends CWidget
            // com/live2d/ui/treeTable/g (subclass of javax/swing/JTree)
            final ClassWriter ttg = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ttg.visit(V17, ACC_PUBLIC, "com/live2d/ui/treeTable/g", null, "javax/swing/JTree", null);
            emitDefaultCtor(ttg, "javax/swing/JTree");
            ttg.visitEnd();
            rawClasses.put("com/live2d/ui/treeTable/g", ttg.toByteArray());

            final ClassWriter tt = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            tt.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.TREE_TABLE_OWNER,
                    null,
                    MemoryLeakMitigationTarget.C_WIDGET_OWNER,
                    null);
            tt.visitField(ACC_PUBLIC, "jTree", "Lcom/live2d/ui/treeTable/g;", null, null)
                    .visitEnd();
            tt.visitField(ACC_PUBLIC, "table", "Ljavax/swing/JTable;", null, null)
                    .visitEnd();
            final MethodVisitor ttc = tt.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ttc.visitCode();
            ttc.visitVarInsn(ALOAD, 0);
            ttc.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.C_WIDGET_OWNER, "<init>", "()V", false);
            ttc.visitVarInsn(ALOAD, 0);
            ttc.visitTypeInsn(NEW, "com/live2d/ui/treeTable/g");
            ttc.visitInsn(DUP);
            ttc.visitMethodInsn(INVOKESPECIAL, "com/live2d/ui/treeTable/g", "<init>", "()V", false);
            ttc.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.TREE_TABLE_OWNER, "jTree", "Lcom/live2d/ui/treeTable/g;");
            ttc.visitVarInsn(ALOAD, 0);
            ttc.visitTypeInsn(NEW, "javax/swing/JTable");
            ttc.visitInsn(DUP);
            ttc.visitMethodInsn(INVOKESPECIAL, "javax/swing/JTable", "<init>", "()V", false);
            ttc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.TREE_TABLE_OWNER, "table", "Ljavax/swing/JTable;");
            ttc.visitInsn(RETURN);
            ttc.visitMaxs(0, 0);
            ttc.visitEnd();
            emitFieldGetter(
                    tt, MemoryLeakMitigationTarget.TREE_TABLE_OWNER, "getJTable", "()Ljavax/swing/JTable;", "table");
            tt.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.TREE_TABLE_OWNER, tt.toByteArray());

            addPartsPanelClass();
        }

        private void addPartsPanelClass() {
            final String owner = MemoryLeakMitigationTarget.PARTS_PANEL_OWNER;
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
            w.visitField(ACC_PUBLIC, "c", "Lcom/live2d/cubism/pack/CECompletePack;", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "doc", "Lcom/live2d/cubism/doc/modeling/CModelingDocument;", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "model", "Lcom/live2d/cubism/doc/model/CModel;", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "vc", "Lcom/live2d/cubism/view/context/CEViewContext;", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "b", "L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";", null, null)
                    .visitEnd();
            w.visitField(ACC_PUBLIC, "topParts", "Ljava/util/List;", null, null).visitEnd();
            w.visitField(ACC_PUBLIC, "B", "Z", null, null).visitEnd(); // Last boolean field = init flag

            final MethodVisitor ctor = w.visitMethod(
                    ACC_PUBLIC,
                    "<init>",
                    "(Lcom/live2d/cubism/pack/CECompletePack;Lcom/live2d/cubism/doc/modeling/CModelingDocument;"
                            + "Lcom/live2d/cubism/doc/model/CModel;Lcom/live2d/cubism/view/context/CEViewContext;)V",
                    null,
                    null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, owner, "c", "Lcom/live2d/cubism/pack/CECompletePack;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 2);
            ctor.visitFieldInsn(PUTFIELD, owner, "doc", "Lcom/live2d/cubism/doc/modeling/CModelingDocument;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 3);
            ctor.visitFieldInsn(PUTFIELD, owner, "model", "Lcom/live2d/cubism/doc/model/CModel;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 4);
            ctor.visitFieldInsn(PUTFIELD, owner, "vc", "Lcom/live2d/cubism/view/context/CEViewContext;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, MemoryLeakMitigationTarget.CVBOX_OWNER);
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.CVBOX_OWNER, "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, owner, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "java/util/ArrayList");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, owner, "topParts", "Ljava/util/List;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitFieldInsn(GETFIELD, owner, "topParts", "Ljava/util/List;");
            ctor.visitTypeInsn(NEW, "com/live2d/cubism/doc/model/parts/CPartSource");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(
                    INVOKESPECIAL, "com/live2d/cubism/doc/model/parts/CPartSource", "<init>", "()V", false);
            ctor.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            ctor.visitInsn(POP);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            emitFieldGetter(w, owner, "p", "()Lcom/live2d/cubism/doc/modeling/CModelingDocument;", "doc");
            emitFieldGetter(w, owner, "s", "()Lcom/live2d/cubism/doc/model/CModel;", "model");
            emitFieldGetter(w, owner, "v", "()Lcom/live2d/cubism/view/context/CEViewContext;", "vc");
            emitFieldGetter(w, owner, "t", "()Ljava/util/List;", "topParts");

            // a(CTreeTable)
            final MethodVisitor setTree =
                    w.visitMethod(ACC_PUBLIC, "a", MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR, null, null);
            setTree.visitCode();
            setTree.visitVarInsn(ALOAD, 0);
            setTree.visitVarInsn(ALOAD, 1);
            setTree.visitFieldInsn(PUTFIELD, owner, "b", "L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";");
            setTree.visitInsn(RETURN);
            setTree.visitMaxs(0, 0);
            setTree.visitEnd();

            // k(): Kotlin lateinit getter throwing when b is null.
            final MethodVisitor getTree = w.visitMethod(
                    ACC_PUBLIC, "k", "()L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";", null, null);
            getTree.visitCode();
            final Label nonNullTree = new Label();
            getTree.visitVarInsn(ALOAD, 0);
            getTree.visitFieldInsn(GETFIELD, owner, "b", "L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";");
            getTree.visitInsn(DUP);
            getTree.visitJumpInsn(IFNONNULL, nonNullTree);
            getTree.visitInsn(POP);
            getTree.visitTypeInsn(NEW, "java/lang/IllegalStateException");
            getTree.visitInsn(DUP);
            getTree.visitLdcInsn("lateinit property b has not been initialized");
            getTree.visitMethodInsn(
                    INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
            getTree.visitInsn(ATHROW);
            getTree.visitLabel(nonNullTree);
            getTree.visitInsn(ARETURN);
            getTree.visitMaxs(0, 0);
            getTree.visitEnd();

            // b(ZZ): checks k() when B is already true (matching Cubism x()->k()), then builds a new CTreeTable.
            final MethodVisitor upd = w.visitMethod(ACC_PUBLIC, "b", "(ZZ)V", null, null);
            upd.visitCode();
            final Label skipSnapshot = new Label();
            upd.visitVarInsn(ALOAD, 0);
            upd.visitFieldInsn(GETFIELD, owner, "B", "Z");
            upd.visitJumpInsn(IFEQ, skipSnapshot);
            upd.visitVarInsn(ALOAD, 0);
            upd.visitMethodInsn(
                    INVOKEVIRTUAL, owner, "k", "()L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";", false);
            upd.visitInsn(POP);
            upd.visitLabel(skipSnapshot);
            upd.visitTypeInsn(NEW, MemoryLeakMitigationTarget.TREE_TABLE_OWNER);
            upd.visitInsn(DUP);
            upd.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.TREE_TABLE_OWNER, "<init>", "()V", false);
            upd.visitVarInsn(ASTORE, 3);
            upd.visitMethodInsn(INVOKESTATIC, "TestKeyListener", "create", "()Ljava/awt/event/KeyListener;", false);
            upd.visitVarInsn(ASTORE, 4);
            upd.visitVarInsn(ALOAD, 3);
            upd.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.TREE_TABLE_OWNER,
                    "eventImpl",
                    "L" + MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER + ";");
            upd.visitVarInsn(ALOAD, 4);
            upd.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER, "kl", "Ljava/awt/event/KeyListener;");
            upd.visitFieldInsn(GETSTATIC, modernTarget().keyRegistryOwner(), "e", "Ljava/util/HashMap;");
            upd.visitVarInsn(ALOAD, 4);
            upd.visitVarInsn(ALOAD, 4);
            upd.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "java/util/HashMap",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    false);
            upd.visitInsn(POP);
            upd.visitVarInsn(ALOAD, 0);
            upd.visitVarInsn(ALOAD, 3);
            upd.visitMethodInsn(INVOKEVIRTUAL, owner, "a", MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR, false);
            upd.visitVarInsn(ALOAD, 0);
            upd.visitInsn(ICONST_1);
            upd.visitFieldInsn(PUTFIELD, owner, "B", "Z");
            upd.visitInsn(RETURN);
            upd.visitMaxs(0, 0);
            upd.visitEnd();

            // y() calls CVBox.removeAll()
            final MethodVisitor closeM =
                    w.visitMethod(ACC_PUBLIC, modernTarget().partsCloseMethod(), "()V", null, null);
            closeM.visitCode();
            closeM.visitVarInsn(ALOAD, 0);
            closeM.visitFieldInsn(GETFIELD, owner, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";");
            closeM.visitMethodInsn(
                    INVOKEVIRTUAL,
                    MemoryLeakMitigationTarget.CVBOX_OWNER,
                    MemoryLeakMitigationTarget.REMOVE_ALL_METHOD,
                    "()V",
                    false);
            closeM.visitInsn(RETURN);
            closeM.visitMaxs(0, 0);
            closeM.visitEnd();

            w.visitEnd();
            rawClasses.put(owner, w.toByteArray());

            // TestKeyListener factory
            final ClassWriter tkl = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            tkl.visit(V17, ACC_PUBLIC, "TestKeyListener", null, "java/lang/Object", new String[] {
                "java/awt/event/KeyListener"
            });
            emitDefaultCtor(tkl, "java/lang/Object");
            for (final String mName : List.of("keyTyped", "keyPressed", "keyReleased")) {
                emitVoidMethod(tkl, mName, "(Ljava/awt/event/KeyEvent;)V");
            }
            final MethodVisitor cr =
                    tkl.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "()Ljava/awt/event/KeyListener;", null, null);
            cr.visitCode();
            cr.visitTypeInsn(NEW, "TestKeyListener");
            cr.visitInsn(DUP);
            cr.visitMethodInsn(INVOKESPECIAL, "TestKeyListener", "<init>", "()V", false);
            cr.visitInsn(ARETURN);
            cr.visitMaxs(0, 0);
            cr.visitEnd();
            tkl.visitEnd();
            rawClasses.put("TestKeyListener", tkl.toByteArray());
        }

        private void addDeformerHierarchyAndPanelTypes() {
            addSimpleClass(
                    "com/live2d/cubism/view/context/CEViewContext_ModelingView",
                    MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER,
                    new String[0],
                    false);

            final String srcType = "com/live2d/cubism/doc/model/ACParameterControllableSource";
            final String ctrlOwner = "com/live2d/cubism/doc/model/ACParameterControllable";
            final ClassWriter ctrl = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ctrl.visit(V17, ACC_PUBLIC, ctrlOwner, null, "java/lang/Object", null);
            ctrl.visitField(ACC_PUBLIC, "source", "L" + srcType + ";", null, null)
                    .visitEnd();
            final MethodVisitor ctrlCtor = ctrl.visitMethod(ACC_PUBLIC, "<init>", "(L" + srcType + ";)V", null, null);
            ctrlCtor.visitCode();
            ctrlCtor.visitVarInsn(ALOAD, 0);
            ctrlCtor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctrlCtor.visitVarInsn(ALOAD, 0);
            ctrlCtor.visitVarInsn(ALOAD, 1);
            ctrlCtor.visitFieldInsn(PUTFIELD, ctrlOwner, "source", "L" + srcType + ";");
            ctrlCtor.visitInsn(RETURN);
            ctrlCtor.visitMaxs(0, 0);
            ctrlCtor.visitEnd();
            emitFieldGetter(ctrl, ctrlOwner, "get_source", "()L" + srcType + ";", "source");
            ctrl.visitEnd();
            rawClasses.put(ctrlOwner, ctrl.toByteArray());

            final ClassWriter defSrcCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            defSrcCw.visit(
                    V17, ACC_PUBLIC, "com/live2d/cubism/doc/model/deformer/ACDeformerSource", null, srcType, null);
            emitDefaultCtor(defSrcCw, srcType);
            emitVoidMethod(defSrcCw, "setId", MemoryLeakMitigationTarget.SET_DEFORMER_ID_DESCRIPTOR);
            emitFieldSetter(
                    defSrcCw,
                    srcType,
                    "setTargetDeformerGuid",
                    MemoryLeakMitigationTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR,
                    "targetDeformerGuid",
                    "Lcom/live2d/type/CGuid;");
            emitVoidMethod(defSrcCw, "reinit", MemoryLeakMitigationTarget.REINIT_DESCRIPTOR);
            defSrcCw.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/model/deformer/ACDeformerSource", defSrcCw.toByteArray());
            addSimpleClass(
                    "com/live2d/cubism/doc/model/drawable/artPath/CArtPathSource", srcType, new String[0], false);

            for (final String[] pair : new String[][] {
                {
                    "com/live2d/cubism/doc/model/deformer/ACDeformer",
                    "com/live2d/cubism/doc/model/deformer/ACDeformerSource"
                },
                {
                    "com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh",
                    "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource"
                },
                {
                    "com/live2d/cubism/doc/model/drawable/artPath/CArtPath",
                    "com/live2d/cubism/doc/model/drawable/artPath/CArtPathSource"
                }
            }) {
                final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                cw.visit(V17, ACC_PUBLIC, pair[0], null, ctrlOwner, null);
                final MethodVisitor c = cw.visitMethod(ACC_PUBLIC, "<init>", "(L" + pair[1] + ";)V", null, null);
                c.visitCode();
                c.visitVarInsn(ALOAD, 0);
                c.visitVarInsn(ALOAD, 1);
                c.visitMethodInsn(INVOKESPECIAL, ctrlOwner, "<init>", "(L" + srcType + ";)V", false);
                c.visitInsn(RETURN);
                c.visitMaxs(0, 0);
                c.visitEnd();
                cw.visitEnd();
                rawClasses.put(pair[0], cw.toByteArray());
            }

            final ClassWriter dh = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            dh.visit(
                    V17, ACC_PUBLIC, MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER, null, "java/lang/Object", null);
            dh.visitField(ACC_PUBLIC, "nodes", "Ljava/util/ArrayList;", null, null)
                    .visitEnd();
            final MethodVisitor dhc = dh.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            dhc.visitCode();
            dhc.visitVarInsn(ALOAD, 0);
            dhc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            dhc.visitVarInsn(ALOAD, 0);
            dhc.visitTypeInsn(NEW, "java/util/ArrayList");
            dhc.visitInsn(DUP);
            dhc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            dhc.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER, "nodes", "Ljava/util/ArrayList;");
            dhc.visitInsn(RETURN);
            dhc.visitMaxs(0, 0);
            dhc.visitEnd();
            emitFieldGetter(
                    dh, MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER, "e", "()Ljava/util/ArrayList;", "nodes");
            emitVoidMethod(dh, "h", "()V");
            dh.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER, dh.toByteArray());

            final String owner = modernTarget().deformerPanelOwner();
            final ClassWriter dp = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            dp.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
            dp.visitField(ACC_PUBLIC, "d", "Lcom/live2d/cubism/pack/CECompletePack;", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "doc", "L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "model", "Lcom/live2d/cubism/doc/model/CModel;", null, null)
                    .visitEnd();
            dp.visitField(
                            ACC_PUBLIC,
                            "modelSource",
                            "L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "vc", "L" + MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER + ";", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "b", "L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "c", "L" + MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER + ";", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";", null, null)
                    .visitEnd();
            dp.visitField(ACC_PUBLIC, "k", "Z", null, null).visitEnd();
            dp.visitField(ACC_PUBLIC, "q", "Z", null, null).visitEnd();
            dp.visitField(ACC_PUBLIC, "rebuildCount", "I", null, null).visitEnd();

            final MethodVisitor ctor = dp.visitMethod(
                    ACC_PUBLIC,
                    "<init>",
                    "(Lcom/live2d/cubism/pack/CECompletePack;L"
                            + MemoryLeakMitigationTarget.MODELING_DOC_OWNER
                            + ";Lcom/live2d/cubism/doc/model/CModel;L"
                            + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER
                            + ";L"
                            + MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER
                            + ";)V",
                    null,
                    null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, owner, "d", "Lcom/live2d/cubism/pack/CECompletePack;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 2);
            ctor.visitFieldInsn(PUTFIELD, owner, "doc", "L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 3);
            ctor.visitFieldInsn(PUTFIELD, owner, "model", "Lcom/live2d/cubism/doc/model/CModel;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 4);
            ctor.visitFieldInsn(
                    PUTFIELD, owner, "modelSource", "L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 5);
            ctor.visitFieldInsn(PUTFIELD, owner, "vc", "L" + MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, MemoryLeakMitigationTarget.CVBOX_OWNER);
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.CVBOX_OWNER, "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, owner, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER);
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(
                    INVOKESPECIAL, MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER, "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, owner, "c", "L" + MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER + ";");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitInsn(ICONST_1);
            ctor.visitFieldInsn(PUTFIELD, owner, "k", "Z");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            emitFieldGetter(dp, owner, "h", "()L" + MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER + ";", "vc");
            emitFieldGetter(dp, owner, "i", "()L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";", "doc");
            emitFieldGetter(dp, owner, "j", "()L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";", "modelSource");
            emitFieldGetter(dp, owner, "k", "()Lcom/live2d/cubism/doc/model/CModel;", "model");
            emitFieldGetter(dp, owner, "d", "()L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";", "b");
            emitFieldGetter(dp, owner, "e", "()L" + MemoryLeakMitigationTarget.DEFORMER_HANDLER_OWNER + ";", "c");

            final MethodVisitor setTree =
                    dp.visitMethod(ACC_PUBLIC, "a", MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR, null, null);
            setTree.visitCode();
            setTree.visitVarInsn(ALOAD, 0);
            setTree.visitVarInsn(ALOAD, 1);
            setTree.visitFieldInsn(PUTFIELD, owner, "b", "L" + MemoryLeakMitigationTarget.TREE_TABLE_OWNER + ";");
            setTree.visitInsn(RETURN);
            setTree.visitMaxs(0, 0);
            setTree.visitEnd();

            final MethodVisitor upd =
                    dp.visitMethod(ACC_PUBLIC, "a", MemoryLeakMitigationTarget.DEFORMER_UPDATE_DESCRIPTOR, null, null);
            upd.visitCode();
            upd.visitVarInsn(ALOAD, 0);
            upd.visitInsn(DUP);
            upd.visitFieldInsn(GETFIELD, owner, "rebuildCount", "I");
            upd.visitInsn(ICONST_1);
            upd.visitInsn(IADD);
            upd.visitFieldInsn(PUTFIELD, owner, "rebuildCount", "I");
            upd.visitTypeInsn(NEW, MemoryLeakMitigationTarget.TREE_TABLE_OWNER);
            upd.visitInsn(DUP);
            upd.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.TREE_TABLE_OWNER, "<init>", "()V", false);
            upd.visitVarInsn(ASTORE, 2);
            upd.visitMethodInsn(INVOKESTATIC, "TestKeyListener", "create", "()Ljava/awt/event/KeyListener;", false);
            upd.visitVarInsn(ASTORE, 3);
            upd.visitVarInsn(ALOAD, 2);
            upd.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.TREE_TABLE_OWNER,
                    "eventImpl",
                    "L" + MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER + ";");
            upd.visitVarInsn(ALOAD, 3);
            upd.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.UI_EVENT_HANDLER_OWNER, "kl", "Ljava/awt/event/KeyListener;");
            upd.visitFieldInsn(GETSTATIC, modernTarget().keyRegistryOwner(), "e", "Ljava/util/HashMap;");
            upd.visitVarInsn(ALOAD, 3);
            upd.visitVarInsn(ALOAD, 3);
            upd.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "java/util/HashMap",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    false);
            upd.visitInsn(POP);
            upd.visitVarInsn(ALOAD, 0);
            upd.visitVarInsn(ALOAD, 2);
            upd.visitMethodInsn(INVOKEVIRTUAL, owner, "a", MemoryLeakMitigationTarget.PARTS_SET_TREE_DESCRIPTOR, false);
            upd.visitVarInsn(ALOAD, 0);
            upd.visitInsn(ICONST_1);
            upd.visitFieldInsn(PUTFIELD, owner, "q", "Z");
            upd.visitInsn(RETURN);
            upd.visitMaxs(0, 0);
            upd.visitEnd();

            final MethodVisitor closeM =
                    dp.visitMethod(ACC_PUBLIC, modernTarget().deformerCloseMethod(), "()V", null, null);
            closeM.visitCode();
            closeM.visitVarInsn(ALOAD, 0);
            closeM.visitFieldInsn(GETFIELD, owner, "f", "L" + MemoryLeakMitigationTarget.CVBOX_OWNER + ";");
            closeM.visitMethodInsn(
                    INVOKEVIRTUAL,
                    MemoryLeakMitigationTarget.CVBOX_OWNER,
                    MemoryLeakMitigationTarget.REMOVE_ALL_METHOD,
                    "()V",
                    false);
            closeM.visitInsn(RETURN);
            closeM.visitMaxs(0, 0);
            closeM.visitEnd();

            dp.visitEnd();
            rawClasses.put(owner, dp.toByteArray());
        }

        private void addGlTypes() {
            // GLContext
            final ClassWriter ctx = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ctx.visit(V17, ACC_PUBLIC, "com/jogamp/opengl/GLContext", null, "java/lang/Object", null);
            ctx.visitField(ACC_PUBLIC | ACC_STATIC, "CURRENT", "Lcom/jogamp/opengl/GLContext;", null, null)
                    .visitEnd();
            ctx.visitField(ACC_PUBLIC, "created", "Z", null, null).visitEnd();
            ctx.visitField(ACC_PUBLIC, "shared", "Z", null, null).visitEnd();
            ctx.visitField(ACC_PUBLIC, "sharedMaster", "Lcom/jogamp/opengl/GLContext;", null, null)
                    .visitEnd();
            ctx.visitField(ACC_PUBLIC, "createdShares", "Ljava/util/List;", null, null)
                    .visitEnd();
            ctx.visitField(ACC_PUBLIC, "destroyedShares", "Ljava/util/List;", null, null)
                    .visitEnd();
            final MethodVisitor cc = ctx.visitMethod(ACC_PUBLIC, "<init>", "(Z)V", null, null);
            cc.visitCode();
            cc.visitVarInsn(ALOAD, 0);
            cc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            cc.visitVarInsn(ALOAD, 0);
            cc.visitVarInsn(ILOAD, 1);
            cc.visitFieldInsn(PUTFIELD, "com/jogamp/opengl/GLContext", "created", "Z");
            cc.visitInsn(RETURN);
            cc.visitMaxs(0, 0);
            cc.visitEnd();
            final MethodVisitor gc = ctx.visitMethod(
                    ACC_PUBLIC | ACC_STATIC, "getCurrent", "()Lcom/jogamp/opengl/GLContext;", null, null);
            gc.visitCode();
            gc.visitFieldInsn(GETSTATIC, "com/jogamp/opengl/GLContext", "CURRENT", "Lcom/jogamp/opengl/GLContext;");
            gc.visitInsn(ARETURN);
            gc.visitMaxs(0, 0);
            gc.visitEnd();
            final MethodVisitor ic = ctx.visitMethod(ACC_PUBLIC, "isCreated", "()Z", null, null);
            ic.visitCode();
            ic.visitVarInsn(ALOAD, 0);
            ic.visitFieldInsn(GETFIELD, "com/jogamp/opengl/GLContext", "created", "Z");
            ic.visitInsn(IRETURN);
            ic.visitMaxs(0, 0);
            ic.visitEnd();
            emitBooleanFieldGetter(ctx, "com/jogamp/opengl/GLContext", "isShared", "shared");
            emitFieldGetter(
                    ctx,
                    "com/jogamp/opengl/GLContext",
                    "getSharedMaster",
                    "()Lcom/jogamp/opengl/GLContext;",
                    "sharedMaster");
            emitFieldGetter(
                    ctx, "com/jogamp/opengl/GLContext", "getCreatedShares", "()Ljava/util/List;", "createdShares");
            emitFieldGetter(
                    ctx, "com/jogamp/opengl/GLContext", "getDestroyedShares", "()Ljava/util/List;", "destroyedShares");
            ctx.visitEnd();
            rawClasses.put("com/jogamp/opengl/GLContext", ctx.toByteArray());

            // GL / GL2ES2 / GL3 / GLAutoDrawable interfaces
            final ClassWriter glIf = new ClassWriter(0);
            glIf.visit(
                    V17,
                    ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            glIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getContext", "()Lcom/jogamp/opengl/GLContext;", null, null)
                    .visitEnd();
            glIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getRootGL", "()Lcom/jogamp/opengl/GL;", null, null)
                    .visitEnd();
            glIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "isGL3", "()Z", null, null)
                    .visitEnd();
            glIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getGL3", "()Lcom/jogamp/opengl/GL3;", null, null)
                    .visitEnd();
            glIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glDeleteTextures", "(I[II)V", null, null)
                    .visitEnd();
            glIf.visitEnd();
            rawClasses.put("com/jogamp/opengl/GL", glIf.toByteArray());

            final ClassWriter gl2 = new ClassWriter(0);
            gl2.visit(
                    V17,
                    ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                    MemoryLeakMitigationTarget.GL2ES2_OWNER,
                    null,
                    "java/lang/Object",
                    new String[] {"com/jogamp/opengl/GL"});
            gl2.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glDeleteBuffers", "(I[II)V", null, null)
                    .visitEnd();
            gl2.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glGenBuffers", "(I[II)V", null, null)
                    .visitEnd();
            gl2.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glDeleteBuffers", "(ILjava/nio/IntBuffer;)V", null, null)
                    .visitEnd();
            gl2.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glGenBuffers", "(ILjava/nio/IntBuffer;)V", null, null)
                    .visitEnd();
            gl2.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.GL2ES2_OWNER, gl2.toByteArray());

            final ClassWriter gl3 = new ClassWriter(0);
            gl3.visit(
                    V17,
                    ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                    "com/jogamp/opengl/GL3",
                    null,
                    "java/lang/Object",
                    new String[] {MemoryLeakMitigationTarget.GL2ES2_OWNER});
            gl3.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "glDeleteSamplers", "(I[II)V", null, null)
                    .visitEnd();
            gl3.visitEnd();
            rawClasses.put("com/jogamp/opengl/GL3", gl3.toByteArray());

            final ClassWriter drwIf = new ClassWriter(0);
            drwIf.visit(
                    V17,
                    ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                    "com/jogamp/opengl/GLAutoDrawable",
                    null,
                    "java/lang/Object",
                    null);
            drwIf.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "getGL", "()Lcom/jogamp/opengl/GL;", null, null)
                    .visitEnd();
            drwIf.visitEnd();
            rawClasses.put("com/jogamp/opengl/GLAutoDrawable", drwIf.toByteArray());

            // TestGL3 implementation
            final ClassWriter impl = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            impl.visit(V17, ACC_PUBLIC, "TestGL3", null, "java/lang/Object", new String[] {"com/jogamp/opengl/GL3"});
            impl.visitField(ACC_PUBLIC, "ctx", "Lcom/jogamp/opengl/GLContext;", null, null)
                    .visitEnd();
            impl.visitField(ACC_PUBLIC, "gens", "I", null, null).visitEnd();
            impl.visitField(ACC_PUBLIC, "deletes", "I", null, null).visitEnd();
            impl.visitField(ACC_PUBLIC, "texDeletes", "I", null, null).visitEnd();
            impl.visitField(ACC_PUBLIC, "nextId", "I", null, 1).visitEnd();
            final MethodVisitor ic2 =
                    impl.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/jogamp/opengl/GLContext;)V", null, null);
            ic2.visitCode();
            ic2.visitVarInsn(ALOAD, 0);
            ic2.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ic2.visitVarInsn(ALOAD, 0);
            ic2.visitVarInsn(ALOAD, 1);
            ic2.visitFieldInsn(PUTFIELD, "TestGL3", "ctx", "Lcom/jogamp/opengl/GLContext;");
            ic2.visitVarInsn(ALOAD, 0);
            ic2.visitInsn(ICONST_1);
            ic2.visitFieldInsn(PUTFIELD, "TestGL3", "nextId", "I");
            ic2.visitInsn(RETURN);
            ic2.visitMaxs(0, 0);
            ic2.visitEnd();
            emitFieldGetter(impl, "TestGL3", "getContext", "()Lcom/jogamp/opengl/GLContext;", "ctx");
            final MethodVisitor gr = impl.visitMethod(ACC_PUBLIC, "getRootGL", "()Lcom/jogamp/opengl/GL;", null, null);
            gr.visitCode();
            gr.visitVarInsn(ALOAD, 0);
            gr.visitInsn(ARETURN);
            gr.visitMaxs(0, 0);
            gr.visitEnd();
            emitBooleanGetter(impl, "isGL3", true);
            final MethodVisitor g3 = impl.visitMethod(ACC_PUBLIC, "getGL3", "()Lcom/jogamp/opengl/GL3;", null, null);
            g3.visitCode();
            g3.visitVarInsn(ALOAD, 0);
            g3.visitInsn(ARETURN);
            g3.visitMaxs(0, 0);
            g3.visitEnd();
            // glDeleteTextures(I[II)V -> texDeletes++
            final MethodVisitor dtArr = impl.visitMethod(ACC_PUBLIC, "glDeleteTextures", "(I[II)V", null, null);
            dtArr.visitCode();
            dtArr.visitVarInsn(ALOAD, 0);
            dtArr.visitInsn(DUP);
            dtArr.visitFieldInsn(GETFIELD, "TestGL3", "texDeletes", "I");
            dtArr.visitInsn(ICONST_1);
            dtArr.visitInsn(IADD);
            dtArr.visitFieldInsn(PUTFIELD, "TestGL3", "texDeletes", "I");
            dtArr.visitInsn(RETURN);
            dtArr.visitMaxs(0, 0);
            dtArr.visitEnd();
            emitVoidMethod(impl, "glDeleteSamplers", "(I[II)V");
            // glDeleteBuffers(I[II)V -> deletes++
            final MethodVisitor dbArr = impl.visitMethod(ACC_PUBLIC, "glDeleteBuffers", "(I[II)V", null, null);
            dbArr.visitCode();
            dbArr.visitVarInsn(ALOAD, 0);
            dbArr.visitInsn(DUP);
            dbArr.visitFieldInsn(GETFIELD, "TestGL3", "deletes", "I");
            dbArr.visitInsn(ICONST_1);
            dbArr.visitInsn(IADD);
            dbArr.visitFieldInsn(PUTFIELD, "TestGL3", "deletes", "I");
            dbArr.visitInsn(RETURN);
            dbArr.visitMaxs(0, 0);
            dbArr.visitEnd();
            final MethodVisitor dbBuf =
                    impl.visitMethod(ACC_PUBLIC, "glDeleteBuffers", "(ILjava/nio/IntBuffer;)V", null, null);
            dbBuf.visitCode();
            dbBuf.visitVarInsn(ALOAD, 0);
            dbBuf.visitInsn(DUP);
            dbBuf.visitFieldInsn(GETFIELD, "TestGL3", "deletes", "I");
            dbBuf.visitInsn(ICONST_1);
            dbBuf.visitInsn(IADD);
            dbBuf.visitFieldInsn(PUTFIELD, "TestGL3", "deletes", "I");
            dbBuf.visitInsn(RETURN);
            dbBuf.visitMaxs(0, 0);
            dbBuf.visitEnd();
            // glGenBuffers(I[II)V -> arr[off] = nextId++; gens++
            final MethodVisitor gbArr = impl.visitMethod(ACC_PUBLIC, "glGenBuffers", "(I[II)V", null, null);
            gbArr.visitCode();
            gbArr.visitVarInsn(ALOAD, 2);
            gbArr.visitVarInsn(ILOAD, 3);
            gbArr.visitVarInsn(ALOAD, 0);
            gbArr.visitFieldInsn(GETFIELD, "TestGL3", "nextId", "I");
            gbArr.visitInsn(DUP);
            gbArr.visitInsn(ICONST_1);
            gbArr.visitInsn(IADD);
            gbArr.visitVarInsn(ALOAD, 0);
            gbArr.visitInsn(SWAP);
            gbArr.visitFieldInsn(PUTFIELD, "TestGL3", "nextId", "I");
            gbArr.visitInsn(IASTORE);
            gbArr.visitVarInsn(ALOAD, 0);
            gbArr.visitInsn(DUP);
            gbArr.visitFieldInsn(GETFIELD, "TestGL3", "gens", "I");
            gbArr.visitInsn(ICONST_1);
            gbArr.visitInsn(IADD);
            gbArr.visitFieldInsn(PUTFIELD, "TestGL3", "gens", "I");
            gbArr.visitInsn(RETURN);
            gbArr.visitMaxs(0, 0);
            gbArr.visitEnd();
            // glGenBuffers(I, IntBuffer)
            final MethodVisitor gbBuf =
                    impl.visitMethod(ACC_PUBLIC, "glGenBuffers", "(ILjava/nio/IntBuffer;)V", null, null);
            gbBuf.visitCode();
            gbBuf.visitVarInsn(ALOAD, 2);
            gbBuf.visitInsn(ICONST_0);
            gbBuf.visitVarInsn(ALOAD, 0);
            gbBuf.visitFieldInsn(GETFIELD, "TestGL3", "nextId", "I");
            gbBuf.visitInsn(DUP);
            gbBuf.visitInsn(ICONST_1);
            gbBuf.visitInsn(IADD);
            gbBuf.visitVarInsn(ALOAD, 0);
            gbBuf.visitInsn(SWAP);
            gbBuf.visitFieldInsn(PUTFIELD, "TestGL3", "nextId", "I");
            gbBuf.visitMethodInsn(INVOKEVIRTUAL, "java/nio/IntBuffer", "put", "(II)Ljava/nio/IntBuffer;", false);
            gbBuf.visitInsn(POP);
            gbBuf.visitVarInsn(ALOAD, 0);
            gbBuf.visitInsn(DUP);
            gbBuf.visitFieldInsn(GETFIELD, "TestGL3", "gens", "I");
            gbBuf.visitInsn(ICONST_1);
            gbBuf.visitInsn(IADD);
            gbBuf.visitFieldInsn(PUTFIELD, "TestGL3", "gens", "I");
            gbBuf.visitInsn(RETURN);
            gbBuf.visitMaxs(0, 0);
            gbBuf.visitEnd();
            impl.visitEnd();
            rawClasses.put("TestGL3", impl.toByteArray());

            // TestDrawable
            final ClassWriter td = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            td.visit(V17, ACC_PUBLIC, "TestDrawable", null, "java/lang/Object", new String[] {
                "com/jogamp/opengl/GLAutoDrawable"
            });
            td.visitField(ACC_PUBLIC, "gl", "Lcom/jogamp/opengl/GL;", null, null)
                    .visitEnd();
            final MethodVisitor tdc = td.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/jogamp/opengl/GL;)V", null, null);
            tdc.visitCode();
            tdc.visitVarInsn(ALOAD, 0);
            tdc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            tdc.visitVarInsn(ALOAD, 0);
            tdc.visitVarInsn(ALOAD, 1);
            tdc.visitFieldInsn(PUTFIELD, "TestDrawable", "gl", "Lcom/jogamp/opengl/GL;");
            tdc.visitInsn(RETURN);
            tdc.visitMaxs(0, 0);
            tdc.visitEnd();
            emitFieldGetter(td, "TestDrawable", "getGL", "()Lcom/jogamp/opengl/GL;", "gl");
            td.visitEnd();
            rawClasses.put("TestDrawable", td.toByteArray());

            // graphics3d/a
            final ClassWriter ga = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ga.visit(V17, ACC_PUBLIC, "com/live2d/graphics3d/a", null, "java/lang/Object", null);
            ga.visitField(ACC_PUBLIC, "gl3", "Lcom/jogamp/opengl/GL3;", null, null)
                    .visitEnd();
            final MethodVisitor gac = ga.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/jogamp/opengl/GL3;)V", null, null);
            gac.visitCode();
            gac.visitVarInsn(ALOAD, 0);
            gac.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gac.visitVarInsn(ALOAD, 0);
            gac.visitVarInsn(ALOAD, 1);
            gac.visitFieldInsn(PUTFIELD, "com/live2d/graphics3d/a", "gl3", "Lcom/jogamp/opengl/GL3;");
            gac.visitInsn(RETURN);
            gac.visitMaxs(0, 0);
            gac.visitEnd();
            emitFieldGetter(ga, "com/live2d/graphics3d/a", "a", "()Lcom/jogamp/opengl/GL3;", "gl3");
            ga.visitEnd();
            rawClasses.put("com/live2d/graphics3d/a", ga.toByteArray());
        }

        private void addEntityAndMeshTypes() {
            // mesh/a/a base
            final ClassWriter mba = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            mba.visit(
                    V17,
                    ACC_PUBLIC | ACC_ABSTRACT,
                    MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER,
                    null,
                    "java/lang/Object",
                    null);
            mba.visitField(ACC_PUBLIC, "gl", "Lcom/jogamp/opengl/GL2ES2;", null, null)
                    .visitEnd();
            mba.visitField(ACC_PUBLIC, "buf", "Ljava/nio/IntBuffer;", null, null)
                    .visitEnd();
            mba.visitField(ACC_PUBLIC, "reinit", "Z", null, null).visitEnd();
            mba.visitField(ACC_PUBLIC, "dirty", "Z", null, null).visitEnd();
            final MethodVisitor mbc = mba.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mbc.visitCode();
            mbc.visitVarInsn(ALOAD, 0);
            mbc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mbc.visitVarInsn(ALOAD, 0);
            mbc.visitInsn(ICONST_1);
            mbc.visitMethodInsn(INVOKESTATIC, "java/nio/IntBuffer", "allocate", "(I)Ljava/nio/IntBuffer;", false);
            mbc.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "buf", "Ljava/nio/IntBuffer;");
            mbc.visitInsn(RETURN);
            mbc.visitMaxs(0, 0);
            mbc.visitEnd();
            emitFieldGetter(
                    mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "h", "()Lcom/jogamp/opengl/GL2ES2;", "gl");
            emitFieldSetter(
                    mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "a", "(Lcom/jogamp/opengl/GL2ES2;)V", "gl");
            emitFieldGetter(mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "i", "()Ljava/nio/IntBuffer;", "buf");
            emitBooleanFieldSetter(mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "c", "(Z)V", "reinit");
            emitBooleanFieldSetter(mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "d", "(Z)V", "dirty");
            emitBooleanFieldGetter(mba, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, "j", "reinit");
            mba.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, mba.toByteArray());

            for (final String vboSub : List.of(
                    MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER, MemoryLeakMitigationTarget.GL_BUFFER_INT_OWNER)) {
                final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                w.visit(V17, ACC_PUBLIC, vboSub, null, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER, null);
                emitDefaultCtor(w, MemoryLeakMitigationTarget.GL_BUFFER_BASE_OWNER);
                // b(GL2ES2, int): if (h()!=gl || j()) { gl.glDeleteBuffers(1, i()); gl.glGenBuffers(1, i()); } a(gl);
                // c(false);
                final MethodVisitor m =
                        w.visitMethod(ACC_PRIVATE | ACC_FINAL, "b", "(Lcom/jogamp/opengl/GL2ES2;I)V", null, null);
                m.visitCode();
                final Label lSkip = new Label();
                final Label lDo = new Label();
                m.visitVarInsn(ALOAD, 0);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "h", "()Lcom/jogamp/opengl/GL2ES2;", false);
                m.visitVarInsn(ALOAD, 1);
                m.visitJumpInsn(IF_ACMPNE, lDo);
                m.visitVarInsn(ALOAD, 0);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "j", "()Z", false);
                m.visitJumpInsn(IFEQ, lSkip);
                m.visitLabel(lDo);
                m.visitVarInsn(ALOAD, 1);
                m.visitInsn(ICONST_1);
                m.visitVarInsn(ALOAD, 0);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "i", "()Ljava/nio/IntBuffer;", false);
                m.visitMethodInsn(
                        INVOKEINTERFACE,
                        MemoryLeakMitigationTarget.GL2ES2_OWNER,
                        "glDeleteBuffers",
                        "(ILjava/nio/IntBuffer;)V",
                        true);
                m.visitVarInsn(ALOAD, 1);
                m.visitInsn(ICONST_1);
                m.visitVarInsn(ALOAD, 0);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "i", "()Ljava/nio/IntBuffer;", false);
                m.visitMethodInsn(
                        INVOKEINTERFACE,
                        MemoryLeakMitigationTarget.GL2ES2_OWNER,
                        "glGenBuffers",
                        "(ILjava/nio/IntBuffer;)V",
                        true);
                m.visitLabel(lSkip);
                m.visitVarInsn(ALOAD, 0);
                m.visitVarInsn(ALOAD, 1);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "a", "(Lcom/jogamp/opengl/GL2ES2;)V", false);
                m.visitVarInsn(ALOAD, 0);
                m.visitInsn(ICONST_0);
                m.visitMethodInsn(INVOKEVIRTUAL, vboSub, "c", "(Z)V", false);
                m.visitInsn(RETURN);
                m.visitMaxs(0, 0);
                m.visitEnd();
                w.visitEnd();
                rawClasses.put(vboSub, w.toByteArray());
            }

            addSimpleArrayList("com/live2d/graphics3d/entity/Components");

            // Entities (extends ArrayList, has removeAll()V)
            final ClassWriter ents = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ents.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.ENTITIES_OWNER, null, "java/util/ArrayList", null);
            emitDefaultCtor(ents, "java/util/ArrayList");
            final MethodVisitor ra = ents.visitMethod(ACC_PUBLIC, "removeAll", "()V", null, null);
            ra.visitCode();
            ra.visitVarInsn(ALOAD, 0);
            ra.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "clear", "()V", false);
            ra.visitInsn(RETURN);
            ra.visitMaxs(0, 0);
            ra.visitEnd();
            ents.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.ENTITIES_OWNER, ents.toByteArray());

            // GEntity
            final ClassWriter ge = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ge.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.G_ENTITY_OWNER, null, "java/lang/Object", null);
            ge.visitField(ACC_PUBLIC, "children", "L" + MemoryLeakMitigationTarget.ENTITIES_OWNER + ";", null, null)
                    .visitEnd();
            ge.visitField(ACC_PUBLIC, "components", "Lcom/live2d/graphics3d/entity/Components;", null, null)
                    .visitEnd();
            final MethodVisitor gec = ge.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            gec.visitCode();
            gec.visitVarInsn(ALOAD, 0);
            gec.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gec.visitVarInsn(ALOAD, 0);
            gec.visitTypeInsn(NEW, MemoryLeakMitigationTarget.ENTITIES_OWNER);
            gec.visitInsn(DUP);
            gec.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.ENTITIES_OWNER, "<init>", "()V", false);
            gec.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.G_ENTITY_OWNER,
                    "children",
                    "L" + MemoryLeakMitigationTarget.ENTITIES_OWNER + ";");
            gec.visitVarInsn(ALOAD, 0);
            gec.visitTypeInsn(NEW, "com/live2d/graphics3d/entity/Components");
            gec.visitInsn(DUP);
            gec.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics3d/entity/Components", "<init>", "()V", false);
            gec.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.G_ENTITY_OWNER,
                    "components",
                    "Lcom/live2d/graphics3d/entity/Components;");
            gec.visitInsn(RETURN);
            gecMax(gec);
            emitFieldGetter(
                    ge,
                    MemoryLeakMitigationTarget.G_ENTITY_OWNER,
                    "getChildren",
                    "()L" + MemoryLeakMitigationTarget.ENTITIES_OWNER + ";",
                    "children");
            emitFieldGetter(
                    ge,
                    MemoryLeakMitigationTarget.G_ENTITY_OWNER,
                    "getComponents",
                    "()Lcom/live2d/graphics3d/entity/Components;",
                    "components");
            emitVoidMethod(ge, "dispose", "()V");
            ge.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.G_ENTITY_OWNER, ge.toByteArray());

            // mesh/a, GMesh2, GMeshContainer, GMeshRenderer, EditableMeshSelectionEntity
            final ClassWriter gma = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gma.visit(V17, ACC_PUBLIC | ACC_ABSTRACT, "com/live2d/graphics3d/mesh/a", null, "java/lang/Object", null);
            emitDefaultCtor(gma, "java/lang/Object");
            gma.visitEnd();
            rawClasses.put("com/live2d/graphics3d/mesh/a", gma.toByteArray());

            final ClassWriter gm2 = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gm2.visit(V17, ACC_PUBLIC, "com/live2d/graphics3d/mesh/GMesh2", null, "com/live2d/graphics3d/mesh/a", null);
            gm2.visitField(
                            ACC_PUBLIC,
                            "posBuffer",
                            "L" + MemoryLeakMitigationTarget.GL_BUFFER_FLOAT_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            emitDefaultCtor(gm2, "com/live2d/graphics3d/mesh/a");
            gm2.visitEnd();
            rawClasses.put("com/live2d/graphics3d/mesh/GMesh2", gm2.toByteArray());

            final ClassWriter gmc = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gmc.visit(
                    V17, ACC_PUBLIC, "com/live2d/graphics3d/component/GMeshContainer", null, "java/lang/Object", null);
            gmc.visitField(ACC_PUBLIC, "mesh", "Lcom/live2d/graphics3d/mesh/a;", null, null)
                    .visitEnd();
            final MethodVisitor gmcc =
                    gmc.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/live2d/graphics3d/mesh/a;)V", null, null);
            gmcc.visitCode();
            gmcc.visitVarInsn(ALOAD, 0);
            gmcc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gmcc.visitVarInsn(ALOAD, 0);
            gmcc.visitVarInsn(ALOAD, 1);
            gmcc.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/graphics3d/component/GMeshContainer",
                    "mesh",
                    "Lcom/live2d/graphics3d/mesh/a;");
            gmcc.visitInsn(RETURN);
            gmcc.visitMaxs(0, 0);
            gmcc.visitEnd();
            emitFieldGetter(
                    gmc,
                    "com/live2d/graphics3d/component/GMeshContainer",
                    "getMesh",
                    "()Lcom/live2d/graphics3d/mesh/a;",
                    "mesh");
            gmc.visitEnd();
            rawClasses.put("com/live2d/graphics3d/component/GMeshContainer", gmc.toByteArray());

            final ClassWriter gmr = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gmr.visit(
                    V17, ACC_PUBLIC, MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER, null, "java/lang/Object", null);
            gmr.visitField(ACC_PUBLIC, "container", "Lcom/live2d/graphics3d/component/GMeshContainer;", null, null)
                    .visitEnd();
            final MethodVisitor gmrc = gmr.visitMethod(
                    ACC_PUBLIC, "<init>", "(Lcom/live2d/graphics3d/component/GMeshContainer;)V", null, null);
            gmrc.visitCode();
            gmrc.visitVarInsn(ALOAD, 0);
            gmrc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gmrc.visitVarInsn(ALOAD, 0);
            gmrc.visitVarInsn(ALOAD, 1);
            gmrc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER,
                    "container",
                    "Lcom/live2d/graphics3d/component/GMeshContainer;");
            gmrc.visitInsn(RETURN);
            gmrc.visitMaxs(0, 0);
            gmrc.visitEnd();
            emitFieldGetter(
                    gmr,
                    MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER,
                    "getMeshContainer",
                    "()Lcom/live2d/graphics3d/component/GMeshContainer;",
                    "container");
            gmr.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.G_MESH_RENDERER_OWNER, gmr.toByteArray());

            final ClassWriter ems = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ems.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.EDITABLE_MESH_SEL_OWNER,
                    null,
                    MemoryLeakMitigationTarget.G_ENTITY_OWNER,
                    null);
            emitDefaultCtor(ems, MemoryLeakMitigationTarget.G_ENTITY_OWNER);
            emitVoidMethod(ems, "reset", "()V");
            ems.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.EDITABLE_MESH_SEL_OWNER, ems.toByteArray());
        }

        private void addTextureTypes() {
            final ClassWriter gt = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gt.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.G_TEXTURE_OWNER, null, "java/lang/Object", null);
            gt.visitField(ACC_PUBLIC, "glTextureName", "I", null, null).visitEnd();
            gt.visitField(ACC_PUBLIC, "glSamplerName", "I", null, null).visitEnd();
            gt.visitField(ACC_PUBLIC, "reinitTextureLater", "Z", null, null).visitEnd();
            gt.visitField(ACC_PUBLIC, "reinitSamplerLater", "Z", null, null).visitEnd();
            emitDefaultCtor(gt, "java/lang/Object");
            emitVoidMethod(
                    gt,
                    MemoryLeakMitigationTarget.TEXTURE_RELEASE_GL_METHOD,
                    MemoryLeakMitigationTarget.TEXTURE_RELEASE_GL_DESCRIPTOR);
            emitVoidMethod(gt, "dispose", "()V");
            gt.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.G_TEXTURE_OWNER, gt.toByteArray());

            final ClassWriter g2 = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            g2.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER,
                    null,
                    MemoryLeakMitigationTarget.G_TEXTURE_OWNER,
                    new String[] {"com/live2d/graphics/ICImageResourceUser"});
            g2.visitField(ACC_PUBLIC, "initializedGl", "Lcom/jogamp/opengl/GL3;", null, null)
                    .visitEnd();
            g2.visitField(ACC_PUBLIC, "_preBuffer", "Ljava/nio/IntBuffer;", null, null)
                    .visitEnd();
            g2.visitField(
                            ACC_PUBLIC,
                            "srcImageResource",
                            "L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            final MethodVisitor g2c = g2.visitMethod(
                    ACC_PUBLIC, "<init>", "(L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER + ";)V", null, null);
            g2c.visitCode();
            g2c.visitVarInsn(ALOAD, 0);
            g2c.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.G_TEXTURE_OWNER, "<init>", "()V", false);
            g2c.visitVarInsn(ALOAD, 0);
            g2c.visitVarInsn(ALOAD, 1);
            g2c.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER,
                    "srcImageResource",
                    "L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER + ";");
            g2c.visitInsn(RETURN);
            g2c.visitMaxs(0, 0);
            g2c.visitEnd();
            emitVoidMethod(
                    g2,
                    MemoryLeakMitigationTarget.TEXTURE_SETUP_EXE_METHOD,
                    MemoryLeakMitigationTarget.TEXTURE_SETUP_EXE_DESCRIPTOR);
            final MethodVisitor disp = g2.visitMethod(ACC_PUBLIC, "dispose", "()V", null, null);
            disp.visitCode();
            final Label lNull = new Label();
            disp.visitVarInsn(ALOAD, 0);
            disp.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER,
                    "srcImageResource",
                    "L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER + ";");
            disp.visitInsn(DUP);
            disp.visitJumpInsn(IFNULL, lNull);
            disp.visitVarInsn(ALOAD, 0);
            disp.visitMethodInsn(
                    INVOKEVIRTUAL,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "releaseResource",
                    MemoryLeakMitigationTarget.RELEASE_RESOURCE_DESCRIPTOR,
                    false);
            final Label lEnd = new Label();
            disp.visitJumpInsn(GOTO, lEnd);
            disp.visitLabel(lNull);
            disp.visitInsn(POP);
            disp.visitLabel(lEnd);
            disp.visitInsn(RETURN);
            disp.visitMaxs(0, 0);
            disp.visitEnd();
            g2.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.G_TEXTURE_2D_OWNER, g2.toByteArray());
        }

        private void addWrapperAndContextTypes() {
            final ClassWriter gw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gw.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.GL_WRAPPER_OWNER, null, "java/lang/Object", null);
            gw.visitField(ACC_PUBLIC, "k", "Ljava/util/ArrayList;", null, null).visitEnd();
            gw.visitField(ACC_PUBLIC, "o", "Lcom/live2d/graphics/CWritableImage;", null, null)
                    .visitEnd();
            final MethodVisitor gwc = gw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            gwc.visitCode();
            gwc.visitVarInsn(ALOAD, 0);
            gwc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gwc.visitVarInsn(ALOAD, 0);
            gwc.visitTypeInsn(NEW, "java/util/ArrayList");
            gwc.visitInsn(DUP);
            gwc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            gwc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.GL_WRAPPER_OWNER, "k", "Ljava/util/ArrayList;");
            gwc.visitInsn(RETURN);
            gwc.visitMaxs(0, 0);
            gwc.visitEnd();
            emitVoidMethod(gw, "c", "()V");
            gw.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.GL_WRAPPER_OWNER, gw.toByteArray());

            final ClassWriter gwl = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gwl.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.GL_WRAPPER_LISTENER_OWNER,
                    null,
                    "java/lang/Object",
                    null);
            gwl.visitField(ACC_PUBLIC, "a", "L" + MemoryLeakMitigationTarget.GL_WRAPPER_OWNER + ";", null, null)
                    .visitEnd();
            final MethodVisitor gwlc = gwl.visitMethod(
                    ACC_PUBLIC, "<init>", "(L" + MemoryLeakMitigationTarget.GL_WRAPPER_OWNER + ";)V", null, null);
            gwlc.visitCode();
            gwlc.visitVarInsn(ALOAD, 0);
            gwlc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            gwlc.visitVarInsn(ALOAD, 0);
            gwlc.visitVarInsn(ALOAD, 1);
            gwlc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.GL_WRAPPER_LISTENER_OWNER,
                    "a",
                    "L" + MemoryLeakMitigationTarget.GL_WRAPPER_OWNER + ";");
            gwlc.visitInsn(RETURN);
            gwlc.visitMaxs(0, 0);
            gwlc.visitEnd();
            emitVoidMethod(gwl, "dispose", MemoryLeakMitigationTarget.GL_EVENT_DISPOSE_DESCRIPTOR);
            gwl.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.GL_WRAPPER_LISTENER_OWNER, gwl.toByteArray());

            final ClassWriter gjl = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            gjl.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.GL_JPANEL_WRAPPER_LISTENER_OWNER,
                    null,
                    "java/lang/Object",
                    null);
            emitDefaultCtor(gjl, "java/lang/Object");
            emitVoidMethod(gjl, "dispose", MemoryLeakMitigationTarget.GL_EVENT_DISPOSE_DESCRIPTOR);
            gjl.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.GL_JPANEL_WRAPPER_LISTENER_OWNER, gjl.toByteArray());

            final ClassWriter vc = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            vc.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER, null, "java/lang/Object", null);
            emitDefaultCtor(vc, "java/lang/Object");
            emitVoidMethod(vc, "closeView", "()V");
            vc.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER, vc.toByteArray());

            final ClassWriter mvc = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            mvc.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER,
                    null,
                    MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER,
                    null);
            mvc.visitField(
                            ACC_PUBLIC,
                            "parentOfMeshes_entity",
                            "L" + MemoryLeakMitigationTarget.G_ENTITY_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            emitDefaultCtor(mvc, MemoryLeakMitigationTarget.VIEW_CONTEXT_OWNER);
            emitVoidMethod(mvc, "deactivateView", "()V");
            mvc.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.MESH_EDITOR_VC_OWNER, mvc.toByteArray());

            final ClassWriter mem = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            mem.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.MESH_EDITOR_EM_OWNER,
                    null,
                    "com/live2d/cubism/doc/ACEditMode",
                    null);
            mem.visitField(ACC_PUBLIC, "doc", "L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";", null, null)
                    .visitEnd();
            final MethodVisitor memc = mem.visitMethod(
                    ACC_PUBLIC, "<init>", "(L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";)V", null, null);
            memc.visitCode();
            memc.visitVarInsn(ALOAD, 0);
            memc.visitVarInsn(ALOAD, 1);
            memc.visitMethodInsn(
                    INVOKESPECIAL,
                    "com/live2d/cubism/doc/ACEditMode",
                    "<init>",
                    "(L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";)V",
                    false);
            memc.visitInsn(RETURN);
            memc.visitMaxs(0, 0);
            memc.visitEnd();
            emitFieldGetter(
                    mem,
                    MemoryLeakMitigationTarget.MESH_EDITOR_EM_OWNER,
                    "getDoc",
                    "()L" + MemoryLeakMitigationTarget.MODELING_DOC_OWNER + ";",
                    "doc");
            emitVoidMethod(mem, "endMode", "()V");
            mem.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.MESH_EDITOR_EM_OWNER, mem.toByteArray());
        }

        private void addUndoAndDocumentTypes() {
            // ACUndoable
            final ClassWriter ua = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ua.visit(V17, ACC_PUBLIC, "com/live2d/undo/ACUndoable", null, "java/lang/Object", null);
            ua.visitField(ACC_PUBLIC, "died", "Z", null, null).visitEnd();
            emitDefaultCtor(ua, "java/lang/Object");
            final MethodVisitor dieM = ua.visitMethod(ACC_PUBLIC, "die", "()V", null, null);
            dieM.visitCode();
            dieM.visitVarInsn(ALOAD, 0);
            dieM.visitInsn(ICONST_1);
            dieM.visitFieldInsn(PUTFIELD, "com/live2d/undo/ACUndoable", "died", "Z");
            dieM.visitInsn(RETURN);
            dieM.visitMaxs(0, 0);
            dieM.visitEnd();
            ua.visitEnd();
            rawClasses.put("com/live2d/undo/ACUndoable", ua.toByteArray());

            // CUndoManager
            final ClassWriter um = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            um.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, null, "java/lang/Object", null);
            um.visitField(ACC_PUBLIC, "_undoList", "Lcom/live2d/type/CArrayList;", null, null)
                    .visitEnd();
            um.visitField(ACC_PUBLIC, "currentPos", "I", null, null).visitEnd();
            um.visitField(ACC_PUBLIC, "limit", "I", null, 100).visitEnd();
            final MethodVisitor umc = um.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            umc.visitCode();
            umc.visitVarInsn(ALOAD, 0);
            umc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            umc.visitVarInsn(ALOAD, 0);
            umc.visitTypeInsn(NEW, "com/live2d/type/CArrayList");
            umc.visitInsn(DUP);
            umc.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CArrayList", "<init>", "()V", false);
            umc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER,
                    "_undoList",
                    "Lcom/live2d/type/CArrayList;");
            umc.visitVarInsn(ALOAD, 0);
            umc.visitIntInsn(BIPUSH, 100);
            umc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, "limit", "I");
            umc.visitInsn(RETURN);
            umc.visitMaxs(0, 0);
            umc.visitEnd();
            final MethodVisitor cl = um.visitMethod(ACC_PUBLIC, "clear", "()V", null, null);
            cl.visitCode();
            cl.visitVarInsn(ALOAD, 0);
            cl.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER,
                    "_undoList",
                    "Lcom/live2d/type/CArrayList;");
            cl.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/type/CArrayList", "clear", "()V", false);
            cl.visitVarInsn(ALOAD, 0);
            cl.visitInsn(ICONST_0);
            cl.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, "currentPos", "I");
            cl.visitInsn(RETURN);
            cl.visitMaxs(0, 0);
            cl.visitEnd();
            emitVoidMethod(um, "cleanup", "()V");
            emitVoidMethod(um, "undo", "()V");
            emitVoidMethod(um, "redo", "()V");
            emitVoidMethod(um, "revert", "()V");
            final MethodVisitor ae =
                    um.visitMethod(ACC_PUBLIC, "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", null, null);
            ae.visitCode();
            ae.visitVarInsn(ALOAD, 0);
            ae.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER,
                    "_undoList",
                    "Lcom/live2d/type/CArrayList;");
            ae.visitVarInsn(ALOAD, 1);
            ae.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/type/CArrayList", "add", "(Ljava/lang/Object;)Z", false);
            ae.visitInsn(POP);
            ae.visitVarInsn(ALOAD, 0);
            ae.visitInsn(DUP);
            ae.visitFieldInsn(GETFIELD, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, "currentPos", "I");
            ae.visitInsn(ICONST_1);
            ae.visitInsn(IADD);
            ae.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, "currentPos", "I");
            ae.visitVarInsn(ALOAD, 0);
            ae.visitMethodInsn(INVOKEVIRTUAL, MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, "cleanup", "()V", false);
            ae.visitInsn(ICONST_1);
            ae.visitInsn(IRETURN);
            ae.visitMaxs(0, 0);
            ae.visitEnd();
            um.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER, um.toByteArray());

            // ACEditMode
            final ClassWriter em = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            em.visit(V17, ACC_PUBLIC, "com/live2d/cubism/doc/ACEditMode", null, "java/lang/Object", new String[] {
                "com/live2d/doc/IEditMode"
            });
            em.visitField(ACC_PUBLIC, "um", "L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";", null, null)
                    .visitEnd();
            final MethodVisitor emc = em.visitMethod(
                    ACC_PUBLIC, "<init>", "(L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";)V", null, null);
            emc.visitCode();
            emc.visitVarInsn(ALOAD, 0);
            emc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            emc.visitVarInsn(ALOAD, 0);
            emc.visitVarInsn(ALOAD, 1);
            emc.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/ACEditMode",
                    "um",
                    "L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";");
            emc.visitInsn(RETURN);
            emc.visitMaxs(0, 0);
            emc.visitEnd();
            emitFieldGetter(
                    em,
                    "com/live2d/cubism/doc/ACEditMode",
                    "getUndoManager",
                    "()L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";",
                    "um");
            emitVoidMethod(em, "updateLastModifiedTime", "()V");
            em.visitEnd();
            rawClasses.put("com/live2d/cubism/doc/ACEditMode", em.toByteArray());

            // CModelingDocument
            final ClassWriter md = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            md.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.MODELING_DOC_OWNER, null, "java/lang/Object", null);
            md.visitField(ACC_PUBLIC, "src", "L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";", null, null)
                    .visitEnd();
            md.visitField(ACC_PUBLIC, "modes", "Ljava/util/List;", null, null).visitEnd();
            md.visitField(ACC_PUBLIC, "vcs", "Lcom/live2d/type/CArrayList;", null, null)
                    .visitEnd();
            final MethodVisitor mdc = md.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mdc.visitCode();
            mdc.visitVarInsn(ALOAD, 0);
            mdc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mdc.visitVarInsn(ALOAD, 0);
            mdc.visitTypeInsn(NEW, MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER);
            mdc.visitInsn(DUP);
            mdc.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER, "<init>", "()V", false);
            mdc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.MODELING_DOC_OWNER,
                    "src",
                    "L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";");
            mdc.visitVarInsn(ALOAD, 0);
            mdc.visitTypeInsn(NEW, "java/util/ArrayList");
            mdc.visitInsn(DUP);
            mdc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            mdc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.MODELING_DOC_OWNER, "modes", "Ljava/util/List;");
            mdc.visitVarInsn(ALOAD, 0);
            mdc.visitTypeInsn(NEW, "com/live2d/type/CArrayList");
            mdc.visitInsn(DUP);
            mdc.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CArrayList", "<init>", "()V", false);
            mdc.visitFieldInsn(
                    PUTFIELD, MemoryLeakMitigationTarget.MODELING_DOC_OWNER, "vcs", "Lcom/live2d/type/CArrayList;");
            mdc.visitInsn(RETURN);
            mdc.visitMaxs(0, 0);
            mdc.visitEnd();
            emitFieldGetter(
                    md,
                    MemoryLeakMitigationTarget.MODELING_DOC_OWNER,
                    "getModelSource",
                    "()L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";",
                    "src");
            emitFieldGetter(
                    md,
                    MemoryLeakMitigationTarget.MODELING_DOC_OWNER,
                    "getAllEditModes",
                    "()Ljava/util/List;",
                    "modes");
            emitFieldGetter(
                    md,
                    MemoryLeakMitigationTarget.MODELING_DOC_OWNER,
                    "getViewContexts",
                    "()Lcom/live2d/type/CArrayList;",
                    "vcs");
            final MethodVisitor cf = md.visitMethod(ACC_PUBLIC, "closeFile", "(ZZ)Z", null, null);
            cf.visitCode();
            final Label ok = new Label();
            cf.visitVarInsn(ILOAD, 1);
            cf.visitJumpInsn(IFNE, ok);
            cf.visitInsn(ICONST_0);
            cf.visitInsn(IRETURN);
            cf.visitLabel(ok);
            cf.visitInsn(ICONST_1);
            cf.visitInsn(IRETURN);
            cf.visitMaxs(0, 0);
            cf.visitEnd();
            md.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.MODELING_DOC_OWNER, md.toByteArray());

            // CSceneSource & CSceneDocument & static holders
            final ClassWriter ss = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ss.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER, null, "java/lang/Object", null);
            emitDefaultCtor(ss, "java/lang/Object");
            ss.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER, ss.toByteArray());

            final ClassWriter sd = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            sd.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.SCENE_DOC_OWNER, null, "java/lang/Object", null);
            sd.visitField(ACC_PUBLIC, "um", "L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";", null, null)
                    .visitEnd();
            sd.visitField(ACC_PUBLIC, "src", "L" + MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER + ";", null, null)
                    .visitEnd();
            emitDefaultCtor(sd, "java/lang/Object");
            emitFieldGetter(
                    sd,
                    MemoryLeakMitigationTarget.SCENE_DOC_OWNER,
                    "getUndoManager",
                    "()L" + MemoryLeakMitigationTarget.UNDO_MANAGER_OWNER + ";",
                    "um");
            emitFieldGetter(
                    sd,
                    MemoryLeakMitigationTarget.SCENE_DOC_OWNER,
                    "getSceneSource",
                    "()L" + MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER + ";",
                    "src");
            emitVoidMethod(sd, "closeDocument", "()V");
            sd.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.SCENE_DOC_OWNER, sd.toByteArray());

            for (final String owner : List.of(
                    "com/live2d/cubism/view/palette/parts/a/a",
                    "com/live2d/cubism/appCtrlImpl/ui/a/a",
                    "com/live2d/cubism/view/palette/parameter/dialog/G",
                    "com/live2d/cubism/view/palette/parameter/dialog/af")) {
                addSimpleClass(
                        owner,
                        null,
                        new String[] {
                            "d:L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";:S",
                            "i:L" + MemoryLeakMitigationTarget.MODEL_SOURCE_OWNER + ";:S"
                        },
                        false);
            }
            addSimpleClass(
                    "com/live2d/cubism/doc/animation/ui/a",
                    null,
                    new String[] {"u:L" + MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER + ";:S"},
                    false);
            addSimpleClass(
                    "com/live2d/cubism/view/palette/timeline/Utils/v",
                    null,
                    new String[] {"k:L" + MemoryLeakMitigationTarget.SCENE_SOURCE_OWNER + ";:S"},
                    false);
        }

        private void addImageTypes() {
            // CImageResource$b (holds SoftReference)
            final ClassWriter irb = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            irb.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImageResource$b", null, "java/lang/Object", null);
            irb.visitField(ACC_PUBLIC, "ref", "Ljava/lang/ref/SoftReference;", null, null)
                    .visitEnd();
            final MethodVisitor irbc = irb.visitMethod(
                    ACC_PUBLIC, "<init>", "(L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER + ";)V", null, null);
            irbc.visitCode();
            irbc.visitVarInsn(ALOAD, 0);
            irbc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            irbc.visitVarInsn(ALOAD, 0);
            irbc.visitTypeInsn(NEW, "java/lang/ref/SoftReference");
            irbc.visitInsn(DUP);
            irbc.visitVarInsn(ALOAD, 1);
            irbc.visitMethodInsn(
                    INVOKESPECIAL, "java/lang/ref/SoftReference", "<init>", "(Ljava/lang/Object;)V", false);
            irbc.visitFieldInsn(
                    PUTFIELD, "com/live2d/graphics/CImageResource$b", "ref", "Ljava/lang/ref/SoftReference;");
            irbc.visitInsn(RETURN);
            irbc.visitMaxs(0, 0);
            irbc.visitEnd();
            emitFieldGetter(irb, "com/live2d/graphics/CImageResource$b", "a", "()Ljava/lang/ref/SoftReference;", "ref");
            irb.visitEnd();
            rawClasses.put("com/live2d/graphics/CImageResource$b", irb.toByteArray());

            // CImageResource$a matching exact loop pattern (archiveIfIdle()Z -> IOR -> ISTORE 1 -> ILOAD 1 -> IFEQ loop
            // -> GOTO after)
            final ClassWriter ira = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ira.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER,
                    null,
                    "java/lang/Object",
                    null);
            emitDefaultCtor(ira, "java/lang/Object");
            final MethodVisitor fm = ira.visitMethod(ACC_PUBLIC | ACC_FINAL, "f", "()V", null, null);
            fm.visitCode();
            final Label lLoop = new Label();
            final Label lAfter = new Label();
            fm.visitInsn(ICONST_0);
            fm.visitVarInsn(ISTORE, 1);
            fm.visitMethodInsn(
                    INVOKESTATIC,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "access$getCacheList$cp",
                    "()Lcom/live2d/type/CArrayList;",
                    false);
            fm.visitMethodInsn(
                    INVOKEVIRTUAL, "com/live2d/type/CArrayList", "iterator", "()Ljava/util/Iterator;", false);
            fm.visitVarInsn(ASTORE, 2);
            fm.visitLabel(lLoop);
            fm.visitVarInsn(ALOAD, 2);
            fm.visitMethodInsn(INVOKEINTERFACE, "java/util/Iterator", "hasNext", "()Z", true);
            fm.visitJumpInsn(IFEQ, lAfter);
            fm.visitVarInsn(ALOAD, 2);
            fm.visitMethodInsn(INVOKEINTERFACE, "java/util/Iterator", "next", "()Ljava/lang/Object;", true);
            fm.visitTypeInsn(CHECKCAST, "com/live2d/graphics/CImageResource$b");
            fm.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CImageResource$b",
                    "a",
                    "()Ljava/lang/ref/SoftReference;",
                    false);
            fm.visitMethodInsn(INVOKEVIRTUAL, "java/lang/ref/SoftReference", "get", "()Ljava/lang/Object;", false);
            fm.visitTypeInsn(CHECKCAST, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER);
            fm.visitVarInsn(ASTORE, 4);
            fm.visitVarInsn(ALOAD, 4);
            fm.visitJumpInsn(IFNULL, lLoop);
            fm.visitVarInsn(ILOAD, 1);
            fm.visitVarInsn(ALOAD, 4);
            fm.visitMethodInsn(
                    INVOKEVIRTUAL, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, "archiveIfIdle", "()Z", false);
            fm.visitInsn(IOR);
            fm.visitVarInsn(ISTORE, 1);
            fm.visitVarInsn(ILOAD, 1);
            fm.visitJumpInsn(IFEQ, lLoop);
            fm.visitJumpInsn(GOTO, lAfter);
            fm.visitLabel(lAfter);
            fm.visitInsn(RETURN);
            fm.visitMaxs(0, 0);
            fm.visitEnd();
            ira.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER, ira.toByteArray());

            // CImageResource
            final ClassWriter ir = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ir.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, null, "java/lang/Object", null);
            ir.visitField(
                            ACC_PUBLIC | ACC_STATIC | ACC_FINAL,
                            "Companion",
                            "L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER + ";",
                            null,
                            null)
                    .visitEnd();
            ir.visitField(ACC_PRIVATE | ACC_STATIC, "cacheList", "Lcom/live2d/type/CArrayList;", null, null)
                    .visitEnd();
            ir.visitField(ACC_PUBLIC, "releasedRetainUserData_forDebug", "Ljava/util/ArrayList;", null, null)
                    .visitEnd();
            ir.visitField(ACC_PUBLIC, "releasedCalls", "I", null, null).visitEnd();
            ir.visitField(ACC_PUBLIC, "archived", "Z", null, null).visitEnd();
            final MethodVisitor ircl = ir.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            ircl.visitCode();
            ircl.visitTypeInsn(NEW, MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER);
            ircl.visitInsn(DUP);
            ircl.visitMethodInsn(
                    INVOKESPECIAL, MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER, "<init>", "()V", false);
            ircl.visitFieldInsn(
                    PUTSTATIC,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "Companion",
                    "L" + MemoryLeakMitigationTarget.IMAGE_RESOURCE_COMPANION_OWNER + ";");
            ircl.visitTypeInsn(NEW, "com/live2d/type/CArrayList");
            ircl.visitInsn(DUP);
            ircl.visitMethodInsn(INVOKESPECIAL, "com/live2d/type/CArrayList", "<init>", "()V", false);
            ircl.visitFieldInsn(
                    PUTSTATIC,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "cacheList",
                    "Lcom/live2d/type/CArrayList;");
            ircl.visitInsn(RETURN);
            ircl.visitMaxs(0, 0);
            ircl.visitEnd();
            final MethodVisitor irc = ir.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            irc.visitCode();
            irc.visitVarInsn(ALOAD, 0);
            irc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            irc.visitVarInsn(ALOAD, 0);
            irc.visitTypeInsn(NEW, "java/util/ArrayList");
            irc.visitInsn(DUP);
            irc.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            irc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "releasedRetainUserData_forDebug",
                    "Ljava/util/ArrayList;");
            irc.visitInsn(RETURN);
            irc.visitMaxs(0, 0);
            irc.visitEnd();
            final MethodVisitor acc = ir.visitMethod(
                    ACC_PUBLIC | ACC_STATIC, "access$getCacheList$cp", "()Lcom/live2d/type/CArrayList;", null, null);
            acc.visitCode();
            acc.visitFieldInsn(
                    GETSTATIC,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "cacheList",
                    "Lcom/live2d/type/CArrayList;");
            acc.visitInsn(ARETURN);
            acc.visitMaxs(0, 0);
            acc.visitEnd();
            final MethodVisitor aii = ir.visitMethod(ACC_PUBLIC, "archiveIfIdle", "()Z", null, null);
            aii.visitCode();
            aii.visitVarInsn(ALOAD, 0);
            aii.visitInsn(ICONST_1);
            aii.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, "archived", "Z");
            aii.visitInsn(ICONST_1);
            aii.visitInsn(IRETURN);
            aii.visitMaxs(0, 0);
            aii.visitEnd();
            final MethodVisitor rr = ir.visitMethod(
                    ACC_PUBLIC, "releaseResource", MemoryLeakMitigationTarget.RELEASE_RESOURCE_DESCRIPTOR, null, null);
            rr.visitCode();
            rr.visitVarInsn(ALOAD, 0);
            rr.visitInsn(DUP);
            rr.visitFieldInsn(GETFIELD, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, "releasedCalls", "I");
            rr.visitInsn(ICONST_1);
            rr.visitInsn(IADD);
            rr.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, "releasedCalls", "I");
            rr.visitVarInsn(ALOAD, 1);
            rr.visitVarInsn(ASTORE, 4);
            rr.visitVarInsn(ALOAD, 0);
            rr.visitFieldInsn(
                    GETFIELD,
                    MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                    "releasedRetainUserData_forDebug",
                    "Ljava/util/ArrayList;");
            rr.visitVarInsn(ALOAD, 4);
            rr.visitMethodInsn(INVOKEVIRTUAL, "java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", false);
            rr.visitInsn(POP);
            rr.visitInsn(RETURN);
            rr.visitMaxs(0, 0);
            rr.visitEnd();
            ir.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER, ir.toByteArray());

            // CImage$a & CImage & CWritableImage
            final ClassWriter cia = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cia.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImage$a", null, "java/lang/Object", null);
            emitDefaultCtor(cia, "java/lang/Object");
            final MethodVisitor ca = cia.visitMethod(ACC_PUBLIC, "a", "()Ljava/awt/image/BufferedImage;", null, null);
            ca.visitCode();
            ca.visitMethodInsn(
                    INVOKESTATIC,
                    "com/live2d/graphics/CImage",
                    "access$get_INTERNAL_NOT_INITIALIZED_J_IMAGE_$cp",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            ca.visitInsn(ARETURN);
            ca.visitMaxs(0, 0);
            ca.visitEnd();
            cia.visitEnd();
            rawClasses.put("com/live2d/graphics/CImage$a", cia.toByteArray());

            final ClassWriter ci = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ci.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImage", null, "java/lang/Object", null);
            ci.visitField(
                            ACC_PUBLIC | ACC_STATIC | ACC_FINAL,
                            "Companion",
                            "Lcom/live2d/graphics/CImage$a;",
                            null,
                            null)
                    .visitEnd();
            ci.visitField(
                            ACC_PUBLIC | ACC_STATIC,
                            "_INTERNAL_NOT_INITIALIZED_J_IMAGE_",
                            "Ljava/awt/image/BufferedImage;",
                            null,
                            null)
                    .visitEnd();
            ci.visitField(ACC_PUBLIC, "jImage", "Ljava/awt/Image;", null, null).visitEnd();
            final MethodVisitor cicl = ci.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            cicl.visitCode();
            cicl.visitTypeInsn(NEW, "com/live2d/graphics/CImage$a");
            cicl.visitInsn(DUP);
            cicl.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage$a", "<init>", "()V", false);
            cicl.visitFieldInsn(PUTSTATIC, "com/live2d/graphics/CImage", "Companion", "Lcom/live2d/graphics/CImage$a;");
            cicl.visitTypeInsn(NEW, "java/awt/image/BufferedImage");
            cicl.visitInsn(DUP);
            cicl.visitInsn(ICONST_1);
            cicl.visitInsn(ICONST_1);
            cicl.visitInsn(ICONST_2);
            cicl.visitMethodInsn(INVOKESPECIAL, "java/awt/image/BufferedImage", "<init>", "(III)V", false);
            cicl.visitFieldInsn(
                    PUTSTATIC,
                    "com/live2d/graphics/CImage",
                    "_INTERNAL_NOT_INITIALIZED_J_IMAGE_",
                    "Ljava/awt/image/BufferedImage;");
            cicl.visitInsn(RETURN);
            cicl.visitMaxs(0, 0);
            cicl.visitEnd();
            final MethodVisitor cic = ci.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/Image;)V", null, null);
            cic.visitCode();
            cic.visitVarInsn(ALOAD, 0);
            cic.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            cic.visitVarInsn(ALOAD, 0);
            cic.visitVarInsn(ALOAD, 1);
            cic.visitFieldInsn(PUTFIELD, "com/live2d/graphics/CImage", "jImage", "Ljava/awt/Image;");
            cic.visitInsn(RETURN);
            cic.visitMaxs(0, 0);
            cic.visitEnd();
            emitFieldGetter(ci, "com/live2d/graphics/CImage", "getJImage", "()Ljava/awt/Image;", "jImage");
            final MethodVisitor snt = ci.visitMethod(
                    ACC_PUBLIC | ACC_STATIC,
                    "access$get_INTERNAL_NOT_INITIALIZED_J_IMAGE_$cp",
                    "()Ljava/awt/image/BufferedImage;",
                    null,
                    null);
            snt.visitCode();
            snt.visitFieldInsn(
                    GETSTATIC,
                    "com/live2d/graphics/CImage",
                    "_INTERNAL_NOT_INITIALIZED_J_IMAGE_",
                    "Ljava/awt/image/BufferedImage;");
            snt.visitInsn(ARETURN);
            snt.visitMaxs(0, 0);
            snt.visitEnd();
            ci.visitEnd();
            rawClasses.put("com/live2d/graphics/CImage", ci.toByteArray());

            final ClassWriter wi = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            wi.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER,
                    null,
                    "com/live2d/graphics/CImage",
                    null);
            final MethodVisitor wic = wi.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/Image;)V", null, null);
            wic.visitCode();
            wic.visitVarInsn(ALOAD, 0);
            wic.visitVarInsn(ALOAD, 1);
            wic.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage", "<init>", "(Ljava/awt/Image;)V", false);
            wic.visitInsn(RETURN);
            wic.visitMaxs(0, 0);
            wic.visitEnd();
            final MethodVisitor fl = wi.visitMethod(ACC_PUBLIC, "flush", "()V", null, null);
            fl.visitCode();
            final Label lSkip = new Label();
            fl.visitVarInsn(ALOAD, 0);
            fl.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/graphics/CImage", "getJImage", "()Ljava/awt/Image;", false);
            fl.visitFieldInsn(GETSTATIC, "com/live2d/graphics/CImage", "Companion", "Lcom/live2d/graphics/CImage$a;");
            fl.visitMethodInsn(
                    INVOKEVIRTUAL, "com/live2d/graphics/CImage$a", "a", "()Ljava/awt/image/BufferedImage;", false);
            fl.visitJumpInsn(IF_ACMPNE, lSkip); // Exact stock bug! Transformer flips to IF_ACMPEQ.
            fl.visitVarInsn(ALOAD, 0);
            fl.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/graphics/CImage", "getJImage", "()Ljava/awt/Image;", false);
            fl.visitMethodInsn(INVOKEVIRTUAL, "java/awt/Image", "flush", "()V", false);
            fl.visitLabel(lSkip);
            fl.visitInsn(RETURN);
            fl.visitMaxs(0, 0);
            fl.visitEnd();
            wi.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.WRITABLE_IMAGE_OWNER, wi.toByteArray());
        }

        private void addInspectorAndParamWidgetTypes() {
            final ClassWriter ici = new ClassWriter(0);
            ici.visit(
                    V17,
                    ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                    "com/live2d/inspector/ICInspector",
                    null,
                    "java/lang/Object",
                    null);
            ici.visitMethod(
                            ACC_PUBLIC | ACC_ABSTRACT,
                            "setValueList",
                            "(Ljava/util/List;Lcom/live2d/core/a;ZZ)V",
                            null,
                            null)
                    .visitEnd();
            ici.visitEnd();
            rawClasses.put("com/live2d/inspector/ICInspector", ici.toByteArray());

            final ClassWriter ci = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            ci.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/inspector/simpleInspectors/ci",
                    null,
                    "java/lang/Object",
                    new String[] {"com/live2d/inspector/ICInspector"});
            ci.visitField(ACC_PUBLIC, "valuesCleared", "Z", null, null).visitEnd();
            ci.visitField(ACC_PUBLIC, "editModeCleared", "Z", null, null).visitEnd();
            emitDefaultCtor(ci, "java/lang/Object");
            final MethodVisitor svl =
                    ci.visitMethod(ACC_PUBLIC, "setValueList", "(Ljava/util/List;Lcom/live2d/core/a;ZZ)V", null, null);
            svl.visitCode();
            svl.visitVarInsn(ALOAD, 0);
            svl.visitInsn(ICONST_1);
            svl.visitFieldInsn(PUTFIELD, "com/live2d/inspector/simpleInspectors/ci", "valuesCleared", "Z");
            svl.visitInsn(RETURN);
            svl.visitMaxs(0, 0);
            svl.visitEnd();
            final MethodVisitor sem =
                    ci.visitMethod(ACC_PUBLIC, "setEditMode", "(Lcom/live2d/doc/IEditMode;)V", null, null);
            sem.visitCode();
            sem.visitVarInsn(ALOAD, 0);
            sem.visitInsn(ICONST_1);
            sem.visitFieldInsn(PUTFIELD, "com/live2d/inspector/simpleInspectors/ci", "editModeCleared", "Z");
            sem.visitInsn(RETURN);
            sem.visitMaxs(0, 0);
            sem.visitEnd();
            ci.visitEnd();
            rawClasses.put("com/live2d/inspector/simpleInspectors/ci", ci.toByteArray());

            final ClassWriter id = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            id.visit(V17, ACC_PUBLIC, MemoryLeakMitigationTarget.INSPECTOR_CTRL_OWNER, null, "java/lang/Object", null);
            id.visitField(ACC_PUBLIC, "h", "Ljava/lang/Class;", null, null).visitEnd();
            id.visitField(ACC_PUBLIC, "i", "Ljava/util/List;", null, null).visitEnd();
            id.visitField(ACC_PUBLIC, "j", "Ljava/util/HashMap;", null, null).visitEnd();
            final MethodVisitor idc = id.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            idc.visitCode();
            idc.visitVarInsn(ALOAD, 0);
            idc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            idc.visitVarInsn(ALOAD, 0);
            idc.visitTypeInsn(NEW, "java/util/HashMap");
            idc.visitInsn(DUP);
            idc.visitMethodInsn(INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
            idc.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.INSPECTOR_CTRL_OWNER, "j", "Ljava/util/HashMap;");
            idc.visitInsn(RETURN);
            idc.visitMaxs(0, 0);
            idc.visitEnd();
            final MethodVisitor upd = id.visitMethod(ACC_PUBLIC, "a", "(Ljava/util/List;)V", null, null);
            upd.visitCode();
            final Label lNonEmpty = new Label();
            upd.visitVarInsn(ALOAD, 1);
            upd.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "isEmpty", "()Z", true);
            upd.visitJumpInsn(IFEQ, lNonEmpty);
            upd.visitInsn(RETURN);
            upd.visitLabel(lNonEmpty);
            upd.visitInsn(RETURN);
            upd.visitMaxs(0, 0);
            upd.visitEnd();
            id.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.INSPECTOR_CTRL_OWNER, id.toByteArray());

            // TestAwtListener & ParameterGroupRowWidget
            final ClassWriter tal = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            tal.visit(V17, ACC_PUBLIC, "TestAwtListener", null, "java/lang/Object", new String[] {
                "java/awt/event/AWTEventListener"
            });
            emitDefaultCtor(tal, "java/lang/Object");
            emitVoidMethod(tal, "eventDispatched", "(Ljava/awt/AWTEvent;)V");
            tal.visitEnd();
            rawClasses.put("TestAwtListener", tal.toByteArray());

            final ClassWriter pr = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            pr.visit(
                    V17,
                    ACC_PUBLIC,
                    MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER,
                    null,
                    "java/lang/Object",
                    null);
            pr.visitField(ACC_PUBLIC, "mainWidget", "L" + MemoryLeakMitigationTarget.C_WIDGET_OWNER + ";", null, null)
                    .visitEnd();
            pr.visitField(ACC_PUBLIC, "textFieldListener", "Ljava/awt/event/AWTEventListener;", null, null)
                    .visitEnd();
            pr.visitField(ACC_PUBLIC, "rename", "Z", null, null).visitEnd();
            final MethodVisitor prc = pr.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            prc.visitCode();
            prc.visitVarInsn(ALOAD, 0);
            prc.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            prc.visitVarInsn(ALOAD, 0);
            prc.visitTypeInsn(NEW, MemoryLeakMitigationTarget.C_WIDGET_OWNER);
            prc.visitInsn(DUP);
            prc.visitMethodInsn(INVOKESPECIAL, MemoryLeakMitigationTarget.C_WIDGET_OWNER, "<init>", "()V", false);
            prc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER,
                    "mainWidget",
                    "L" + MemoryLeakMitigationTarget.C_WIDGET_OWNER + ";");
            prc.visitVarInsn(ALOAD, 0);
            prc.visitTypeInsn(NEW, "TestAwtListener");
            prc.visitInsn(DUP);
            prc.visitMethodInsn(INVOKESPECIAL, "TestAwtListener", "<init>", "()V", false);
            prc.visitFieldInsn(
                    PUTFIELD,
                    MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER,
                    "textFieldListener",
                    "Ljava/awt/event/AWTEventListener;");
            prc.visitInsn(RETURN);
            prc.visitMaxs(0, 0);
            prc.visitEnd();
            final MethodVisitor rnf = pr.visitMethod(ACC_PUBLIC, "renameFolder", "()V", null, null);
            rnf.visitCode();
            rnf.visitVarInsn(ALOAD, 0);
            rnf.visitInsn(ICONST_1);
            rnf.visitFieldInsn(PUTFIELD, MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER, "rename", "Z");
            rnf.visitInsn(RETURN);
            rnf.visitMaxs(0, 0);
            rnf.visitEnd();
            pr.visitEnd();
            rawClasses.put(MemoryLeakMitigationTarget.PARAM_GROUP_ROW_WIDGET_OWNER, pr.toByteArray());
        }

        private void addSimpleInterface(final String owner) {
            final ClassWriter w = new ClassWriter(0);
            w.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, owner, null, "java/lang/Object", null);
            w.visitEnd();
            rawClasses.put(owner, w.toByteArray());
        }

        private void addSimpleArrayList(final String owner) {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(V17, ACC_PUBLIC, owner, null, "java/util/ArrayList", null);
            emitDefaultCtor(w, "java/util/ArrayList");
            w.visitEnd();
            rawClasses.put(owner, w.toByteArray());
        }

        private void addSimpleClass(
                final String owner,
                final String superName,
                final String[] fields,
                final boolean initMaps,
                final String... extra) {
            final String sup = superName == null ? "java/lang/Object" : superName;
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(V17, ACC_PUBLIC, owner, null, sup, null);
            for (final String spec : fields) {
                final String[] parts = spec.split(":");
                final int acc = ACC_PUBLIC | ("S".equals(parts[2]) ? ACC_STATIC : 0);
                w.visitField(acc, parts[0], parts[1], null, null).visitEnd();
            }
            emitDefaultCtor(w, sup);
            if (initMaps) {
                final MethodVisitor cl = w.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
                cl.visitCode();
                for (final String spec : fields) {
                    final String[] parts = spec.split(":");
                    if ("S".equals(parts[2])) {
                        final String typeOwner = parts[1].substring(1, parts[1].length() - 1);
                        cl.visitTypeInsn(NEW, typeOwner);
                        cl.visitInsn(DUP);
                        cl.visitMethodInsn(INVOKESPECIAL, typeOwner, "<init>", "()V", false);
                        cl.visitFieldInsn(PUTSTATIC, owner, parts[0], parts[1]);
                    }
                }
                cl.visitInsn(RETURN);
                cl.visitMaxs(0, 0);
                cl.visitEnd();
            }
            for (final String mSpec : extra) {
                if ("isClipper:()Z:false".equals(mSpec)) {
                    emitBooleanGetter(w, "isClipper", false);
                } else if ("getDrawOrder:()I:field:drawOrder".equals(mSpec)) {
                    final MethodVisitor gm = w.visitMethod(ACC_PUBLIC, "getDrawOrder", "()I", null, null);
                    gm.visitCode();
                    gm.visitVarInsn(ALOAD, 0);
                    gm.visitFieldInsn(GETFIELD, owner, "drawOrder", "I");
                    gm.visitInsn(IRETURN);
                    gm.visitMaxs(0, 0);
                    gm.visitEnd();
                }
            }
            w.visitEnd();
            rawClasses.put(owner, w.toByteArray());
        }

        private static void gecMax(final MethodVisitor m) {
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitFieldGetter(
                final ClassWriter w, final String owner, final String method, final String desc, final String field) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, desc, null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, owner, field, desc.substring(2));
            m.visitInsn(ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitFieldSetter(
                final ClassWriter w, final String owner, final String method, final String desc, final String field) {
            emitFieldSetter(w, owner, method, desc, field, desc.substring(1, desc.length() - 2));
        }

        private static void emitFieldSetter(
                final ClassWriter w,
                final String owner,
                final String method,
                final String desc,
                final String field,
                final String fieldDesc) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, desc, null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitVarInsn(ALOAD, 1);
            m.visitFieldInsn(PUTFIELD, owner, field, fieldDesc);
            m.visitInsn(RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitBooleanFieldSetter(
                final ClassWriter w, final String owner, final String method, final String field) {
            emitBooleanFieldSetter(w, owner, method, "(Z)V", field);
        }

        private static void emitBooleanFieldSetter(
                final ClassWriter w, final String owner, final String method, final String desc, final String field) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, desc, null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitVarInsn(ILOAD, 1);
            m.visitFieldInsn(PUTFIELD, owner, field, "Z");
            m.visitInsn(RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitIntFieldGetter(
                final ClassWriter w, final String owner, final String method, final String field) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, "()I", null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, owner, field, "I");
            m.visitInsn(IRETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitIntFieldSetter(
                final ClassWriter w, final String owner, final String method, final String field) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, "(I)V", null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitVarInsn(ILOAD, 1);
            m.visitFieldInsn(PUTFIELD, owner, field, "I");
            m.visitInsn(RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitBooleanFieldGetter(
                final ClassWriter w, final String owner, final String method, final String field) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, "()Z", null, null);
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, owner, field, "Z");
            m.visitInsn(IRETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitBooleanGetter(final ClassWriter w, final String method, final boolean value) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, "()Z", null, null);
            m.visitCode();
            m.visitInsn(value ? ICONST_1 : ICONST_0);
            m.visitInsn(IRETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitVoidMethod(final ClassWriter w, final String method, final String desc) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, desc, null, null);
            m.visitCode();
            m.visitInsn(RETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitReturnNull(final ClassWriter w, final String method, final String desc) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, desc, null, null);
            m.visitCode();
            m.visitInsn(ACONST_NULL);
            m.visitInsn(ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }

        private static void emitReturnNewList(final ClassWriter w, final String method) {
            final MethodVisitor m = w.visitMethod(ACC_PUBLIC, method, "()Ljava/util/List;", null, null);
            m.visitCode();
            m.visitTypeInsn(NEW, "java/util/ArrayList");
            m.visitInsn(DUP);
            m.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            m.visitInsn(ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
    }
}
