package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.HierarchyEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies exact-artifact admission, fail-closed rejection, {@code f$c.c} bake preservation,
 * and interactive overlay/drag/camera bridge behavior across all reviewed Cubism releases.
 */
@ReviewedCubismArtifactTest
public class AtlasInteractiveRenderArtifactTest {

    /**
     * Reviewed generation matrix captured from the pre-refactor Java enum rows. Every reviewed
     * version must keep resolving exactly these names now that the target-class table owns them.
     */
    private static final String[][] RECORDED_GENERATIONS = {
        // version, canvas, unit panel, camera, scroll drag, inspector sync, inspector table sync,
        // inspector icon timer, wheel zoom method, wheel zoom descriptor, camera canvas field,
        // camera scroll field, robot move method, robot move descriptor, HiDPI robot, static colors
        row(
                "5.0.00",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/P",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "r",
                null,
                "s",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D;Ljava/awt/event/MouseWheelEvent;)V",
                "g",
                "h",
                "a",
                "(II)V",
                "false",
                "true"),
        row(
                "5.0.01",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/P",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "r",
                null,
                "s",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D;Ljava/awt/event/MouseWheelEvent;)V",
                "g",
                "h",
                "a",
                "(II)V",
                "false",
                "true"),
        row(
                "5.0.02",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/P",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "r",
                null,
                "s",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D;Ljava/awt/event/MouseWheelEvent;)V",
                "g",
                "h",
                "a",
                "(II)V",
                "false",
                "true"),
        row(
                "5.0.03",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/P",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "r",
                null,
                "s",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D;Ljava/awt/event/MouseWheelEvent;)V",
                "g",
                "h",
                "a",
                "(II)V",
                "false",
                "true"),
        row(
                "5.0.04",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/P",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "r",
                null,
                "s",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/D;Ljava/awt/event/MouseWheelEvent;)V",
                "g",
                "h",
                "a",
                "(II)V",
                "false",
                "true"),
        row(
                "5.0.05",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.0.06",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.1.00",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.1.01",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.1.02",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.1.03",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/R",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "t",
                null,
                "u",
                "a",
                "(Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/F;Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.2.00",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.2.01",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.2.02",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.2.03",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.3.00",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.3.01",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.3.02",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(II)V",
                "false",
                "false"),
        row(
                "5.3.03",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(IILjava/lang/Float;)V",
                "true",
                "false"),
        row(
                "5.3.04",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(IILjava/lang/Float;)V",
                "true",
                "false"),
        row(
                "5.3.05",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/T",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/V",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/H",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/J",
                "x",
                "j",
                "y",
                "a",
                "(Ljava/awt/event/MouseWheelEvent;)V",
                "h",
                "i",
                "a",
                "(IILjava/lang/Float;)V",
                "true",
                "false"),
    };

    private static final String TEST_CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String TEST_CLASS_SUFFIX = ".class";
    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_DIR_ENV = "TURBOISM_CUBISM_REF";
    private static final String USER_HOME = System.getProperty("user.home");
    private static final Path LOCAL_ARTIFACTS_ROOT = Path.of(USER_HOME, "cubism-host-artifacts");
    private static final Path LOCAL_REFERENCE_ROOT = Path.of(USER_HOME, ".local", "share", "cubism-reference");
    private static final Path PROTON_CUBISM_JAR_REL =
            Path.of("proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/Live2D_Cubism.jar");

    private static final int MUTATION_OPCODE = Opcodes.NOP;
    private static final int CANVAS_WIDTH = 256;
    private static final int CANVAS_HEIGHT = 256;
    private static final int DEEP_ZOOM_SCALE = 128;
    private static final double WHEEL_ZOOM_RATIO = 1.25d;
    private static final double WHEEL_ZOOM_RATIO_SECOND = 1.5d;
    private static final double LINKED_ZOOM_TARGET = 1.5d;
    private static final double LINKED_ZOOM_TARGET_SECOND = 2.0d;
    private static final int LINKED_PAN_X = 42;
    private static final int LINKED_PAN_Y = 64;
    private static final int LINKED_PAN_X_SECOND = 84;
    private static final int LINKED_PAN_Y_SECOND = 96;
    private static final int PAN_OFFSET_X = 24;
    private static final int PAN_OFFSET_Y = 18;
    private static final int OFFSCREEN_SHIFT_X = 4096;
    private static final int OFFSCREEN_SHIFT_Y = 4096;
    private static final int TEXT_THROTTLE_WAIT_MS = 65;

    private static final int TRI_SIZE = 48;
    private static final int GRID_COLS = 3;
    private static final int GRID_ROWS = 3;
    private static final int FILL_ARGB = 0x4001FFFF;
    private static final int STROKE_ARGB = 0x20FF0000;
    private static final int BG_PIXEL_RGB = 0xFF336699;

    @Test
    void everyConfiguredReviewedArtifactRewritesVerifiesAndPreservesBakePath() throws Exception {
        int rewritten = 0;
        for (final String version : new java.util.TreeSet<>(ReviewedHostArtifacts.reviewedCubismVersions())) {
            if (!AtlasInteractiveRenderTarget.SUPPORTED_VERSIONS.contains(version)) {
                continue;
            }
            final Path artifact = locateArtifact(version);
            if (artifact == null) {
                continue;
            }
            final HostArtifactDigest digest = HostArtifactDigest.from(artifact);
            final AtlasInteractiveRenderTarget target =
                    AtlasInteractiveRenderTarget.of(digest).orElseThrow();
            assertEquals(version, target.version());

            try (HostArtifactTestLoader loader = HostArtifactTestLoader.open(artifact.getParent(), null)) {
                for (final AtlasInteractiveRenderTarget.MethodDep dep : target.methodDependencies()) {
                    verifyMethodPresent(
                            Class.forName(dep.owner().replace('/', '.'), false, loader), dep.name(), dep.descriptor());
                }
                for (final AtlasInteractiveRenderTarget.FieldDep dep : target.fieldDependencies()) {
                    verifyFieldPresent(
                            Class.forName(dep.owner().replace('/', '.'), false, loader), dep.name(), dep.descriptor());
                }

                final List<String> owners = target.targetOwners();
                final List<byte[]> references = new ArrayList<>(owners.size());
                final List<Class<?>> hostClasses = new ArrayList<>(owners.size());
                for (final String owner : owners) {
                    references.add(readClassBytes(artifact, owner));
                    hostClasses.add(Class.forName(owner.replace('/', '.'), false, loader));
                }

                final AtlasInteractiveRenderTransformer transformer = new AtlasInteractiveRenderTransformer(
                        loader,
                        artifact,
                        target,
                        references.get(0),
                        references.get(1),
                        references.get(2),
                        references.get(3),
                        references.get(4),
                        references.get(5));
                final ProtectionDomain domain = domain(artifact);

                final Map<String, byte[]> transformedByBinary = new LinkedHashMap<>();
                for (int i = 0; i < owners.size(); i++) {
                    final String owner = owners.get(i);
                    final byte[] transformed =
                            transformer.transform(null, loader, owner, hostClasses.get(i), domain, references.get(i));
                    assertNotNull(
                            transformed, version + " failed transform on " + owner + ": " + transformer.failure());
                    transformedByBinary.put(owner.replace('/', '.'), transformed);
                }

                assertEquals(AtlasInteractiveRenderTarget.EXPECTED_MATCHES, transformer.matches(), version);
                assertEquals(AtlasInteractiveRenderTarget.EXPECTED_SITES, transformer.sites(), version);
                assertNull(transformer.failure(), version);

                // Force JVM verifier execution on every rewritten class in an isolated child loader.
                final InMemoryDefiningLoader frameCheck = new InMemoryDefiningLoader(loader, transformedByBinary);
                for (final String binaryName : transformedByBinary.keySet()) {
                    final Class<?> checked = Class.forName(binaryName, false, frameCheck);
                    assertNotNull(checked.getDeclaredMethods(), version + ": " + binaryName);
                }

                // Confirm f$c.c bake path in draw_exe stays directly wired without overlay property consultation.
                final byte[] rewrittenEditLayer =
                        transformedByBinary.get(AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'));
                assertBakePathUntouched(rewrittenEditLayer, version);

                assertFailClosedRejections(loader, artifact, references, target, domain);

                try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(loader, target)) {
                    assertNotNull(bridge.snapshot(), version);
                }
            }
            rewritten++;
            System.out.println("ATLAS_INTERACTIVE_RENDER artifact PASS version=" + version);
        }
        assumeTrue(rewritten > 0, "no reviewed Cubism artifact found locally");
    }

    @Test
    @SuppressWarnings("unchecked")
    void overlaySpriteCachePreservesPixelsAndReusesDuringZoomAndPan() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object[]> wheelSlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.WHEEL_ZERO_ROBOT_PROPERTY);
            assertNotNull(overlaySlot);
            assertNotNull(wheelSlot);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object editLayer = editLayerClass.getDeclaredConstructor().newInstance();
            final ArrayList<Path2D> shapes = buildTriangleGridShapes();
            setField(editLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, shapes);

            final AffineTransform txBase = AffineTransform.getTranslateInstance(16.0d, 16.0d);
            final BufferedImage expectedImg =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedImg, shapes, txBase);

            final BufferedImage cachedImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2d = cachedImg.createGraphics();
            g2d.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            g2d.setTransform(txBase);
            assertTrue(overlaySlot.test(new Object[] {editLayer, g2d, new AffineTransform(txBase), Boolean.FALSE}));
            g2d.dispose();

            assertEquals(1L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertTrue(countOpaquePixels(expectedImg) > 0);
            assertImagesSimilar(expectedImg, cachedImg);

            // Pan translation reuses compiled raster sprite without rebuilding.
            final AffineTransform txPan =
                    AffineTransform.getTranslateInstance(16.0d + PAN_OFFSET_X, 16.0d + PAN_OFFSET_Y);
            final BufferedImage panImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gPan = panImg.createGraphics();
            gPan.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gPan.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            gPan.setTransform(txPan);
            assertTrue(overlaySlot.test(new Object[] {editLayer, gPan, new AffineTransform(txPan), Boolean.FALSE}));
            gPan.dispose();
            assertEquals(1L, bridge.snapshot().get("overlaySpriteHits"));
            assertEquals(1L, bridge.snapshot().get("overlaySpriteBuilds"));

            // Wheel zoom immediately builds and caches a crisp exact sprite without scaled fallback.
            final Class<?> cameraClass =
                    Class.forName(target.generation().cameraOwner().replace('/', '.'), true, syntheticLoader);
            final Object camera = cameraClass.getDeclaredConstructor().newInstance();
            assertTrue(wheelSlot.test(new Object[] {camera, 0, 0, WHEEL_ZOOM_RATIO}));

            final AffineTransform txZoom = AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO);
            final BufferedImage expectedZoomImg =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedZoomImg, shapes, txZoom);

            final BufferedImage zoomImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gZoom = zoomImg.createGraphics();
            gZoom.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gZoom.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            gZoom.setTransform(txZoom);
            assertTrue(overlaySlot.test(new Object[] {editLayer, gZoom, new AffineTransform(txZoom), Boolean.FALSE}));
            gZoom.dispose();
            assertEquals(2L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertFalse(bridge.snapshot().containsKey("overlayZoomScaledHits"));
            assertImagesSimilar(expectedZoomImg, zoomImg);

            // Icon pass uses direct frustum-culled vector drawing instead of caching UI sprites.
            final BufferedImage iconImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gIcon = iconImg.createGraphics();
            gIcon.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gIcon.setTransform(txBase);
            assertTrue(overlaySlot.test(new Object[] {editLayer, gIcon, new AffineTransform(txBase), Boolean.TRUE}));
            gIcon.dispose();
            assertEquals(1L, bridge.snapshot().get("overlayDirectDrawn"));

            // Extreme deep zoom exceeds max sprite dimensions and falls back to frustum-culled direct draw.
            final AffineTransform txDeep = AffineTransform.getScaleInstance(DEEP_ZOOM_SCALE, DEEP_ZOOM_SCALE);
            final BufferedImage deepImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gDeep = deepImg.createGraphics();
            gDeep.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gDeep.setTransform(txDeep);
            assertTrue(overlaySlot.test(new Object[] {editLayer, gDeep, new AffineTransform(txDeep), Boolean.FALSE}));
            gDeep.dispose();
            assertEquals(2L, bridge.snapshot().get("overlayDirectDrawn"));

            // Offscreen layer is frustum-culled completely.
            final AffineTransform txOffscreen =
                    AffineTransform.getTranslateInstance(OFFSCREEN_SHIFT_X, OFFSCREEN_SHIFT_Y);
            final BufferedImage offImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gOff = offImg.createGraphics();
            gOff.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gOff.setTransform(txOffscreen);
            assertTrue(
                    overlaySlot.test(new Object[] {editLayer, gOff, new AffineTransform(txOffscreen), Boolean.FALSE}));
            gOff.dispose();
            assertEquals(1L, bridge.snapshot().get("overlayFrustumCulled"));

            // Kill switch disables overlay interception cleanly.
            final String prior = System.getProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY);
            try {
                System.setProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY, "false");
                assertFalse(
                        overlaySlot.test(new Object[] {editLayer, gOff, new AffineTransform(txBase), Boolean.FALSE}));
            } finally {
                restoreProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY, prior);
            }
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    void translucentStrokeDoesNotAccumulateIntoOpaqueRedAtThumbnailScale() {
        final int thumbnailSize = 48;
        final int denseGridCells = 24;
        final float cellSize = 40.0f;
        final double thumbnailScale = 0.02d;
        final int maxChannelDelta = 2;

        final Path2D.Float denseMesh = new Path2D.Float();
        for (int row = 0; row < denseGridCells; row++) {
            for (int col = 0; col < denseGridCells; col++) {
                final float x0 = col * cellSize;
                final float y0 = row * cellSize;
                final float x1 = x0 + cellSize;
                final float y1 = y0 + cellSize;
                denseMesh.moveTo(x0, y0);
                denseMesh.lineTo(x1, y0);
                denseMesh.lineTo(x1, y1);
                denseMesh.closePath();
                denseMesh.moveTo(x0, y0);
                denseMesh.lineTo(x1, y1);
                denseMesh.lineTo(x0, y1);
                denseMesh.closePath();
            }
        }
        final ArrayList<Path2D> shapes = new ArrayList<>(List.of(denseMesh));
        final AffineTransform thumbTx = AffineTransform.getScaleInstance(thumbnailScale, thumbnailScale);
        thumbTx.preConcatenate(AffineTransform.getTranslateInstance(4.0d, 4.0d));

        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);

        final BufferedImage expected = new BufferedImage(thumbnailSize, thumbnailSize, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D gExp = expected.createGraphics();
        gExp.setColor(Color.WHITE);
        gExp.fillRect(0, 0, thumbnailSize, thumbnailSize);
        gExp.setStroke(new BasicStroke(1.0f));
        gExp.setColor(fill);
        gExp.fill(thumbTx.createTransformedShape(denseMesh));
        gExp.setColor(stroke);
        gExp.draw(thumbTx.createTransformedShape(denseMesh));
        gExp.dispose();

        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        for (final boolean isIconPass : new boolean[] {true, false}) {
            final BufferedImage actual = new BufferedImage(thumbnailSize, thumbnailSize, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gAct = actual.createGraphics();
            gAct.setColor(Color.WHITE);
            gAct.fillRect(0, 0, thumbnailSize, thumbnailSize);
            gAct.setClip(0, 0, thumbnailSize, thumbnailSize);
            gAct.setStroke(new BasicStroke(1.0f));
            gAct.setTransform(thumbTx);
            assertTrue(cache.renderOverlay(gAct, shapes, new AffineTransform(thumbTx), fill, stroke, isIconPass, null));
            gAct.dispose();

            int maxDiff = 0;
            for (int y = 0; y < thumbnailSize; y++) {
                for (int x = 0; x < thumbnailSize; x++) {
                    final int expRgb = expected.getRGB(x, y);
                    final int actRgb = actual.getRGB(x, y);
                    for (int shift = 0; shift <= 24; shift += 8) {
                        final int diff = Math.abs(((expRgb >>> shift) & 0xFF) - ((actRgb >>> shift) & 0xFF));
                        maxDiff = Math.max(maxDiff, diff);
                    }
                }
            }
            assertTrue(
                    maxDiff <= maxChannelDelta,
                    "translucent stroke diverged from single-pass reference: maxChannelDiff=" + maxDiff
                            + " (isIconPass=" + isIconPass + ")");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void trailingRepaintClipAndDragCoalescingBehaveCorrectly() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(true));
        final AtlasInteractiveRenderTarget target = syntheticTarget(true);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object> elideTrailing = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.ELIDE_TRAILING_REPAINT_PROPERTY);
            final BiPredicate<Object, Object> clipBg = (BiPredicate<Object, Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.CLIP_BG_PROPERTY);
            final Predicate<Object> enterDrag = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.ENTER_DRAG_SYNC_PROPERTY);
            final Predicate<Object> exitDrag = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.EXIT_DRAG_SYNC_PROPERTY);
            final Predicate<Object> skipTransform = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.SKIP_DRAG_TRANSFORM_PROPERTY);
            final Predicate<Object> skipIcon = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.SKIP_DRAG_ICON_PROPERTY);
            final Predicate<Object> skipTable = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.SKIP_DRAG_TABLE_PROPERTY);
            final BiPredicate<Object, Object> applyText = (BiPredicate<Object, Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.APPLY_TEXT_PROPERTY);

            // Trailing 500 ms redundant repaint elides cleanly.
            assertTrue(elideTrailing.test(new JPanel()));
            assertEquals(1L, bridge.snapshot().get("trailingRepaintsElided"));

            // Viewport clip skips disjoint draws and sub-blits partial background draws.
            final BufferedImage bgAtlas = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gFill = bgAtlas.createGraphics();
            gFill.setColor(new Color(BG_PIXEL_RGB, true));
            gFill.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gFill.dispose();

            final BufferedImage dest = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gPartial = dest.createGraphics();
            gPartial.setClip(16, 16, 64, 64);
            assertTrue(clipBg.test(gPartial, bgAtlas));
            gPartial.setClip(OFFSCREEN_SHIFT_X, OFFSCREEN_SHIFT_Y, 32, 32);
            assertTrue(clipBg.test(gPartial, bgAtlas));
            gPartial.dispose();
            assertEquals(1L, bridge.snapshot().get("backgroundDrawsClipped"));
            assertEquals(1L, bridge.snapshot().get("backgroundDrawsSkipped"));
            assertEquals(BG_PIXEL_RGB, dest.getRGB(32, 32));
            assertEquals(0, dest.getRGB(0, 0));

            // Drag coalescing defers table/icon/transform work mid-drag and flushes cleanly on release.
            final Class<?> eventClass = Class.forName(
                    AtlasInteractiveRenderTarget.LAYER_UPDATE_EVENT_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object dragEvent = eventClass.getDeclaredConstructor().newInstance();
            final Object unitPanel = new Object();
            final Object inspector = new Object();
            // Warm up Swing text-field components before Pass 1 so L&F initialization does not skew the throttle
            // window.
            final JTextField xField = new JTextField("0.0");
            final JTextField yField = new JTextField("0.0");

            // Active drag pass 1 allows text fields once, while blocking table/icon/transform work.
            setField(dragEvent, AtlasInteractiveRenderTarget.EVENT_DRAGGING_FIELD, true);
            assertTrue(enterDrag.test(dragEvent));
            assertTrue(skipTransform.test(inspector));
            assertTrue(skipIcon.test(inspector));
            assertTrue(skipTable.test(inspector));

            assertFalse(applyText.test(xField, "10.0"), "first drag pass allows changed text");
            assertTrue(applyText.test(yField, "0.0"), "identical field value is deduplicated");
            assertTrue(exitDrag.test(unitPanel));

            // Immediate active drag pass 2 within throttle window elides all text updates.
            assertTrue(enterDrag.test(dragEvent));
            assertTrue(skipTransform.test(inspector));
            assertTrue(skipIcon.test(inspector));
            assertTrue(skipTable.test(inspector));
            assertTrue(applyText.test(xField, "11.0"), "rapid drag pass throttles text");
            assertTrue(exitDrag.test(unitPanel));

            // Drag pass after throttle interval allows text again.
            Thread.sleep(TEXT_THROTTLE_WAIT_MS);
            assertTrue(enterDrag.test(dragEvent));
            assertFalse(applyText.test(xField, "12.0"), "expired throttle interval admits text update");
            assertTrue(exitDrag.test(unitPanel));

            // Mouse release / undo-redo sets dragging=false so every sync step executes cleanly.
            setField(dragEvent, AtlasInteractiveRenderTarget.EVENT_DRAGGING_FIELD, false);
            assertFalse(enterDrag.test(dragEvent));
            assertFalse(skipTransform.test(inspector));
            assertFalse(skipIcon.test(inspector));
            assertFalse(skipTable.test(inspector));
            assertFalse(applyText.test(xField, "13.0"));
            assertFalse(applyText.test(yField, "20.0"));
            assertTrue(exitDrag.test(unitPanel));

            assertEquals(2L, bridge.snapshot().get("dragTransformsSkipped"));
            assertEquals(2L, bridge.snapshot().get("dragIconsSkipped"));
            assertEquals(2L, bridge.snapshot().get("dragTableSyncsSkipped"));
            assertTrue(bridge.snapshot().get("dragTextUpdatesElided") >= 2L);
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void wheelRobotZeroDeltaAndHiddenLinkedCameraDeferralFlushOnShow() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(true));
        final AtlasInteractiveRenderTarget target = syntheticTarget(true);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> wheelRobot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.WHEEL_ZERO_ROBOT_PROPERTY);
            final Predicate<Object[]> deferLinkedZoom = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.DEFER_LINKED_ZOOM_PROPERTY);
            final Predicate<Object> repaintViewport = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.REPAINT_VIEWPORT_ONLY_PROPERTY);
            final Predicate<Object[]> deferLinkedPan = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.DEFER_LINKED_PAN_PROPERTY);

            final Class<?> cameraClass =
                    Class.forName(target.generation().cameraOwner().replace('/', '.'), true, syntheticLoader);
            final Object linkedCamera = cameraClass.getDeclaredConstructor().newInstance();
            final JComponent viewportCanvas = (JComponent) cameraClass
                    .getMethod(AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_GETTER_METHOD)
                    .invoke(linkedCamera);
            viewportCanvas.setPreferredSize(new Dimension(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4));
            viewportCanvas.setSize(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4);
            final ShowableScrollPane scrollPane = new ShowableScrollPane();
            scrollPane.setViewportView(viewportCanvas);
            scrollPane.setSize(CANVAS_WIDTH, CANVAS_HEIGHT);
            scrollPane.getViewport().setSize(CANVAS_WIDTH, CANVAS_HEIGHT);
            setField(linkedCamera, target.generation().cameraScrollField(), scrollPane);

            // Zero cursor delta elides Robot allocation and Toolkit.sync.
            assertTrue(wheelRobot.test(new Object[] {linkedCamera, 0, 0, WHEEL_ZOOM_RATIO}));
            // Sub-pixel moveDx/moveDy truncating to zero also elides Robot warp.
            assertTrue(wheelRobot.test(new Object[] {linkedCamera, 1, 0, 0.5d}));
            // Non-zero pixel delta permits Robot warp.
            assertFalse(wheelRobot.test(new Object[] {linkedCamera, 10, 10, 1.0d}));
            assertEquals(2L, bridge.snapshot().get("robotWarpsElided"));

            // Viewport-only pan repaint targets only the inner canvas component.
            assertTrue(repaintViewport.test(linkedCamera));
            assertEquals(1L, bridge.snapshot().get("viewportRepaintsTargeted"));

            // Non-showing linked scroll pane defers both zoom and pan updates without invoking setZoom immediately.
            scrollPane.setShowingState(false);
            assertFalse(scrollPane.isShowing());
            assertEquals(0, scrollPane.getHierarchyListeners().length);
            assertTrue(deferLinkedZoom.test(new Object[] {linkedCamera, new Point(12, 24), LINKED_ZOOM_TARGET}));
            assertTrue(deferLinkedPan.test(new Object[] {linkedCamera, new Point(LINKED_PAN_X, LINKED_PAN_Y)}));
            assertEquals(1, scrollPane.getHierarchyListeners().length);
            assertEquals(1L, bridge.snapshot().get("linkedZoomsDeferred"));
            assertEquals(1L, bridge.snapshot().get("linkedPansDeferred"));
            assertEquals(1.0d, (double) getField(viewportCanvas, "lastZoom"), 1.0e-6d);

            // Deliver SHOWING_CHANGED on a deterministic showing-capable pane without host window layout.
            scrollPane.setShowingState(true);
            scrollPane.fireShowingChanged();
            assertEquals(LINKED_ZOOM_TARGET, (double) getField(viewportCanvas, "lastZoom"), 1.0e-6d);
            assertEquals(
                    new Point(LINKED_PAN_X, LINKED_PAN_Y),
                    scrollPane.getViewport().getViewPosition());
            assertEquals(0, scrollPane.getHierarchyListeners().length, "flush must detach HierarchyListener");
            assertEquals(1L, bridge.snapshot().get("linkedFlushes"));
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void linkedCameraDetachesHierarchyListenersOnRepeatedHideShowScrollPaneSwapAndClose() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(true));
        final AtlasInteractiveRenderTarget target = syntheticTarget(true);

        final Class<?> cameraClass =
                Class.forName(target.generation().cameraOwner().replace('/', '.'), true, syntheticLoader);
        final Object linkedCamera = cameraClass.getDeclaredConstructor().newInstance();
        final JComponent viewportCanvas = (JComponent) cameraClass
                .getMethod(AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_GETTER_METHOD)
                .invoke(linkedCamera);
        viewportCanvas.setPreferredSize(new Dimension(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4));
        viewportCanvas.setSize(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4);

        final ShowableScrollPane scrollPaneA = new ShowableScrollPane();
        scrollPaneA.setViewportView(viewportCanvas);
        scrollPaneA.setSize(CANVAS_WIDTH, CANVAS_HEIGHT);
        scrollPaneA.getViewport().setSize(CANVAS_WIDTH, CANVAS_HEIGHT);
        setField(linkedCamera, target.generation().cameraScrollField(), scrollPaneA);

        final ShowableScrollPane scrollPaneB = new ShowableScrollPane();
        scrollPaneB.setViewportView(new JPanel());
        scrollPaneB.getViewport().getView().setPreferredSize(new Dimension(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4));
        scrollPaneB.getViewport().getView().setSize(CANVAS_WIDTH * 4, CANVAS_HEIGHT * 4);
        scrollPaneB.setSize(CANVAS_WIDTH, CANVAS_HEIGHT);
        scrollPaneB.getViewport().setSize(CANVAS_WIDTH, CANVAS_HEIGHT);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> deferLinkedZoom = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.DEFER_LINKED_ZOOM_PROPERTY);
            final Predicate<Object[]> deferLinkedPan = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.DEFER_LINKED_PAN_PROPERTY);

            // Cycle 1: hide -> defer -> show/flush -> listener detached.
            scrollPaneA.setShowingState(false);
            assertTrue(deferLinkedZoom.test(new Object[] {linkedCamera, new Point(12, 24), LINKED_ZOOM_TARGET}));
            assertTrue(deferLinkedPan.test(new Object[] {linkedCamera, new Point(LINKED_PAN_X, LINKED_PAN_Y)}));
            assertEquals(1, scrollPaneA.getHierarchyListeners().length);

            scrollPaneA.setShowingState(true);
            scrollPaneA.fireShowingChanged();
            assertEquals(0, scrollPaneA.getHierarchyListeners().length);
            assertEquals(1L, bridge.snapshot().get("linkedFlushes"));
            assertEquals(LINKED_ZOOM_TARGET, (double) getField(viewportCanvas, "lastZoom"), 1.0e-6d);

            // Cycle 2: hide again -> fresh listener attached -> show/flush -> detached again.
            scrollPaneA.setShowingState(false);
            assertTrue(deferLinkedZoom.test(new Object[] {linkedCamera, new Point(18, 36), LINKED_ZOOM_TARGET_SECOND}));
            assertTrue(deferLinkedPan.test(
                    new Object[] {linkedCamera, new Point(LINKED_PAN_X_SECOND, LINKED_PAN_Y_SECOND)}));
            assertEquals(1, scrollPaneA.getHierarchyListeners().length);

            scrollPaneA.setShowingState(true);
            scrollPaneA.fireShowingChanged();
            assertEquals(0, scrollPaneA.getHierarchyListeners().length);
            assertEquals(2L, bridge.snapshot().get("linkedFlushes"));
            assertEquals(LINKED_ZOOM_TARGET_SECOND, (double) getField(viewportCanvas, "lastZoom"), 1.0e-6d);
            assertEquals(
                    new Point(LINKED_PAN_X_SECOND, LINKED_PAN_Y_SECOND),
                    scrollPaneA.getViewport().getViewPosition());

            // Swapping JScrollPane on the same camera must detach the prior pane's listener before attaching new one.
            scrollPaneA.setShowingState(false);
            scrollPaneB.setShowingState(false);
            assertTrue(deferLinkedZoom.test(new Object[] {linkedCamera, new Point(4, 8), LINKED_ZOOM_TARGET}));
            assertEquals(1, scrollPaneA.getHierarchyListeners().length);
            assertEquals(0, scrollPaneB.getHierarchyListeners().length);

            setField(linkedCamera, target.generation().cameraScrollField(), scrollPaneB);
            assertTrue(deferLinkedPan.test(new Object[] {linkedCamera, new Point(LINKED_PAN_X, LINKED_PAN_Y)}));
            assertEquals(
                    0,
                    scrollPaneA.getHierarchyListeners().length,
                    "prior scroll pane listener must detach when camera switches scroll panes");
            assertEquals(1, scrollPaneB.getHierarchyListeners().length);

            // Closing the bridge without flushing must detach all remaining listeners.
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
        assertEquals(0, scrollPaneA.getHierarchyListeners().length, "close() must leave zero listeners on pane A");
        assertEquals(0, scrollPaneB.getHierarchyListeners().length, "close() must detach unflushed listener on pane B");
    }

    @Test
    @SuppressWarnings("unchecked")
    void wheelZoomRendersCrispExactSpriteImmediatelyWithoutTimer() throws Exception {
        for (final Field field : AtlasInteractiveRenderBridge.class.getDeclaredFields()) {
            assertFalse(
                    javax.swing.Timer.class.isAssignableFrom(field.getType()),
                    "AtlasInteractiveRenderBridge must not declare javax.swing.Timer fields: " + field.getName());
        }

        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object[]> wheelSlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.WHEEL_ZERO_ROBOT_PROPERTY);
            assertNotNull(overlaySlot);
            assertNotNull(wheelSlot);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object editLayer = editLayerClass.getDeclaredConstructor().newInstance();
            final ArrayList<Path2D> shapes = buildTriangleGridShapes();
            setField(editLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, shapes);

            final Class<?> cameraClass =
                    Class.forName(target.generation().cameraOwner().replace('/', '.'), true, syntheticLoader);
            final Object camera = cameraClass.getDeclaredConstructor().newInstance();
            final JComponent viewportCanvas = (JComponent) cameraClass
                    .getMethod(AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_GETTER_METHOD)
                    .invoke(camera);
            setField(viewportCanvas, "showingOverride", true);

            final AtomicInteger timerRepaintCount = new AtomicInteger();
            setField(viewportCanvas, "onRepaint", (Runnable) timerRepaintCount::incrementAndGet);

            // Seed initial crisp sprite at base transform.
            final AffineTransform txBase = AffineTransform.getTranslateInstance(16.0d, 16.0d);
            renderSyntheticOverlay(overlaySlot, editLayer, txBase);
            assertEquals(1L, bridge.snapshot().get("overlaySpriteBuilds"));

            // First wheel zoom renders a crisp exact sprite immediately without scheduling any settle repaint.
            final AffineTransform txZoom = AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO);
            assertTrue(wheelSlot.test(new Object[] {camera, 0, 0, WHEEL_ZOOM_RATIO}));
            final BufferedImage firstZoomImg = renderSyntheticOverlay(overlaySlot, editLayer, txZoom);
            assertEquals(2L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertFalse(bridge.snapshot().containsKey("overlayZoomScaledHits"));
            assertEquals(0, timerRepaintCount.get(), "wheel zoom must not schedule timer-driven settle repaints");

            final BufferedImage expectedZoomImg =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedZoomImg, shapes, txZoom);
            assertImagesSimilar(expectedZoomImg, firstZoomImg);

            // Second wheel zoom also renders a crisp exact sprite immediately.
            final AffineTransform txZoom2 =
                    AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO_SECOND, WHEEL_ZOOM_RATIO_SECOND);
            assertTrue(wheelSlot.test(new Object[] {camera, 0, 0, WHEEL_ZOOM_RATIO_SECOND}));
            final BufferedImage secondZoomImg = renderSyntheticOverlay(overlaySlot, editLayer, txZoom2);
            assertEquals(3L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertEquals(0, timerRepaintCount.get(), "subsequent wheel zoom must not schedule settle repaints");

            final BufferedImage expectedZoomImg2 =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedZoomImg2, shapes, txZoom2);
            assertImagesSimilar(expectedZoomImg2, secondZoomImg);
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    void overlayCacheRecompilesOnInteriorShapeReplacement() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform identity = new AffineTransform();

        final ArrayList<Path2D> shapes = new ArrayList<>();
        shapes.add(buildRectPath(10.0f, 10.0f, 30.0f, 30.0f));
        shapes.add(buildRectPath(70.0f, 10.0f, 30.0f, 30.0f));
        shapes.add(buildRectPath(130.0f, 10.0f, 30.0f, 30.0f));

        final BufferedImage first = renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(1L, metrics.spriteBuilds);
        assertEquals(0L, metrics.spriteHits);
        assertTrue((first.getRGB(85, 25) >>> 24) > 0, "original interior shape should be rendered");
        assertEquals(0, first.getRGB(85, 115) >>> 24, "new interior target should initially be empty");

        // Replace only the interior element while keeping list size and endpoint identities unchanged.
        shapes.set(1, buildRectPath(70.0f, 100.0f, 30.0f, 30.0f));
        final BufferedImage second = renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(2L, metrics.spriteBuilds);
        assertEquals(0L, metrics.spriteHits);
        assertEquals(0, second.getRGB(85, 25) >>> 24, "superseded interior shape must not be drawn");
        assertTrue((second.getRGB(85, 115) >>> 24) > 0, "replacement interior shape must be rendered");

        // Replacing an interior shape at a zoomed transform must immediately compile and build an exact sprite.
        shapes.set(1, buildRectPath(70.0f, 160.0f, 30.0f, 30.0f));
        final AffineTransform zoomTx = AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO);
        renderCacheOverlay(cache, shapes, zoomTx, fill, stroke, metrics);
        assertEquals(3L, metrics.spriteBuilds);
    }

    @Test
    void overlayCacheRecompilesOnInPlacePathMutationAndNormalizesNegativeZero() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform identity = new AffineTransform();

        final Path2D.Float mutablePath = buildRectPath(10.0f, 10.0f, 40.0f, 40.0f);
        final ArrayList<Path2D> shapes = new ArrayList<>(List.of(mutablePath));

        final BufferedImage first = renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(1L, metrics.spriteBuilds);
        assertTrue((first.getRGB(30, 30) >>> 24) > 0);
        assertEquals(0, first.getRGB(130, 130) >>> 24);

        // Mutate the exact same Path2D instance in place.
        mutablePath.reset();
        mutablePath.moveTo(110.0f, 110.0f);
        mutablePath.lineTo(150.0f, 110.0f);
        mutablePath.lineTo(150.0f, 150.0f);
        mutablePath.lineTo(110.0f, 150.0f);
        mutablePath.closePath();

        final BufferedImage mutated = renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(2L, metrics.spriteBuilds);
        assertEquals(0L, metrics.spriteHits);
        assertEquals(0, mutated.getRGB(30, 30) >>> 24, "old geometry must not be reused after in-place mutation");
        assertTrue((mutated.getRGB(130, 130) >>> 24) > 0, "mutated geometry must be rendered");

        // Negative zero coordinates must normalize to +0.0f and avoid redundant recompiles.
        mutablePath.reset();
        mutablePath.moveTo(0.0f, 0.0f);
        mutablePath.lineTo(40.0f, 0.0f);
        mutablePath.lineTo(40.0f, 40.0f);
        mutablePath.lineTo(0.0f, 40.0f);
        mutablePath.closePath();
        renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(3L, metrics.spriteBuilds);

        mutablePath.reset();
        mutablePath.moveTo(-0.0f, -0.0f);
        mutablePath.lineTo(40.0f, -0.0f);
        mutablePath.lineTo(40.0f, 40.0f);
        mutablePath.lineTo(-0.0f, 40.0f);
        mutablePath.closePath();
        renderCacheOverlay(cache, shapes, identity, fill, stroke, metrics);
        assertEquals(3L, metrics.spriteBuilds);
        assertEquals(1L, metrics.spriteHits);
    }

    @Test
    void overlayCacheEvictsSupersededEntriesAndSpritesOnInPlaceListEdits() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform identity = new AffineTransform();
        final AffineTransform scaled = AffineTransform.getScaleInstance(1.5d, 1.5d);

        final ArrayList<Object> shapes = new ArrayList<>();
        shapes.add(buildRectPath(10.0f, 10.0f, 30.0f, 30.0f));
        shapes.add(buildRectPath(70.0f, 10.0f, 30.0f, 30.0f));
        shapes.add(buildRectPath(130.0f, 10.0f, 30.0f, 30.0f));

        renderRawCacheOverlay(cache, shapes, identity, fill, stroke, metrics, true);
        final long firstSpriteBytes = cache.totalEstimatedBytesForTest();
        assertTrue(firstSpriteBytes > 0L);
        renderRawCacheOverlay(cache, shapes, scaled, fill, stroke, metrics, true);
        assertEquals(1, cache.compiledListCountForTest(), "single list identity should hold one compiled entry");
        assertEquals(2, cache.cachedSpriteCountForTest(), "two transforms should cache two sprites");
        final long twoSpriteBytes = cache.totalEstimatedBytesForTest();
        assertTrue(twoSpriteBytes > firstSpriteBytes);

        // Mutate list in place (changing ArrayList.hashCode()): must replace in place and evict both prior sprites.
        shapes.set(1, buildRectPath(75.0f, 10.0f, 30.0f, 30.0f));
        renderRawCacheOverlay(cache, shapes, identity, fill, stroke, metrics, true);
        assertEquals(1, cache.compiledListCountForTest(), "in-place edit must replace compiledByList entry");
        assertEquals(
                1, cache.cachedSpriteCountForTest(), "superseded overlay sprites must be evicted from spritesByKey");
        assertEquals(
                firstSpriteBytes,
                cache.totalEstimatedBytesForTest(),
                "evicting superseded sprites must reset totalEstimatedBytes to the new sprite byte cost");

        // Replacing contents with only non-Shape items must remove the list entry and evict all sprites.
        shapes.clear();
        shapes.add("not-a-shape");
        renderRawCacheOverlay(cache, shapes, identity, fill, stroke, metrics, false);
        assertEquals(0, cache.compiledListCountForTest());
        assertEquals(0, cache.cachedSpriteCountForTest());
        assertEquals(0L, cache.totalEstimatedBytesForTest());

        // Emptying a cached list must also remove the list entry and evict all sprites.
        shapes.clear();
        shapes.add(buildRectPath(20.0f, 20.0f, 30.0f, 30.0f));
        renderRawCacheOverlay(cache, shapes, identity, fill, stroke, metrics, true);
        assertEquals(1, cache.compiledListCountForTest());
        assertEquals(1, cache.cachedSpriteCountForTest());

        shapes.clear();
        renderRawCacheOverlay(cache, shapes, identity, fill, stroke, metrics, false);
        assertEquals(0, cache.compiledListCountForTest());
        assertEquals(0, cache.cachedSpriteCountForTest());
        assertEquals(0L, cache.totalEstimatedBytesForTest());
    }

    @Test
    void overlayCacheFingerprintsOnZoomAndSkipsPathIteratorForPrimitivesAndSinglePassMiss() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform identity = new AffineTransform();
        final AffineTransform zoomTx = AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO);

        final AtomicInteger firstPathCalls = new AtomicInteger();
        final CountingShape firstShape = new CountingShape(buildRectPath(10.0f, 10.0f, 40.0f, 40.0f), firstPathCalls);
        final ArrayList<Object> shapes = new ArrayList<>();
        shapes.add(firstShape);

        // Cold miss must walk PathIterator only once (combined compile + fingerprint pass).
        renderRawCacheOverlay(cache, shapes, identity, null, stroke, metrics, true);
        assertEquals(1L, metrics.spriteBuilds);
        assertEquals(
                1,
                firstPathCalls.get(),
                "cold miss must compute fingerprint and compile in a single PathIterator pass");

        // Zoom scale change verifies geometry fingerprint and builds an exact sprite immediately.
        renderRawCacheOverlay(cache, shapes, zoomTx, null, stroke, metrics, true);
        assertEquals(2L, metrics.spriteBuilds);
        assertEquals(2, firstPathCalls.get(), "zoom scale change must verify fingerprint without recompiling geometry");

        // Replacing an element must still recompile in a single PathIterator pass.
        final AtomicInteger secondPathCalls = new AtomicInteger();
        final CountingShape secondShape = new CountingShape(buildRectPath(80.0f, 80.0f, 40.0f, 40.0f), secondPathCalls);
        shapes.set(0, secondShape);
        renderRawCacheOverlay(cache, shapes, zoomTx, null, stroke, metrics, true);
        assertEquals(3L, metrics.spriteBuilds);
        assertEquals(2, firstPathCalls.get());
        assertEquals(1, secondPathCalls.get(), "reference replacement must compile in a single PathIterator pass");

        // Primitive shapes must fingerprint via public coordinate getters without calling PathIterator on cache hits.
        final AtomicInteger rectCalls = new AtomicInteger();
        final AtomicInteger lineCalls = new AtomicInteger();
        final AtomicInteger ellipseCalls = new AtomicInteger();
        final AtomicInteger roundRectCalls = new AtomicInteger();
        final CountingRect rect = new CountingRect(0.0d, 0.0d, 30.0d, 30.0d, rectCalls);
        final CountingLine line = new CountingLine(40.0d, 10.0d, 70.0d, 40.0d, lineCalls);
        final CountingEllipse ellipse = new CountingEllipse(80.0d, 10.0d, 30.0d, 30.0d, ellipseCalls);
        final CountingRoundRect roundRect =
                new CountingRoundRect(120.0d, 10.0d, 30.0d, 30.0d, 6.0d, 6.0d, roundRectCalls);

        final ArrayList<Object> primitives = new ArrayList<>(List.of(rect, line, ellipse, roundRect));
        renderRawCacheOverlay(cache, primitives, identity, fill, stroke, metrics, true);
        assertEquals(4L, metrics.spriteBuilds);
        final int rectAfterMiss = rectCalls.get();
        final int lineAfterMiss = lineCalls.get();
        final int ellipseAfterMiss = ellipseCalls.get();
        final int roundRectAfterMiss = roundRectCalls.get();

        // Cache hit must not walk PathIterator on any primitive shape.
        renderRawCacheOverlay(cache, primitives, identity, fill, stroke, metrics, true);
        assertEquals(1L, metrics.spriteHits);
        assertEquals(rectAfterMiss, rectCalls.get());
        assertEquals(lineAfterMiss, lineCalls.get());
        assertEquals(ellipseAfterMiss, ellipseCalls.get());
        assertEquals(roundRectAfterMiss, roundRectCalls.get());

        // -0.0d normalization on primitive getters must avoid spurious recompiles.
        rect.setRect(-0.0d, -0.0d, 30.0d, 30.0d);
        renderRawCacheOverlay(cache, primitives, identity, fill, stroke, metrics, true);
        assertEquals(2L, metrics.spriteHits);
        assertEquals(4L, metrics.spriteBuilds);
        assertEquals(rectAfterMiss, rectCalls.get());

        // In-place primitive coordinate mutation must be detected via getters and recompile.
        rect.setRect(15.0d, 55.0d, 30.0d, 30.0d);
        renderRawCacheOverlay(cache, primitives, identity, fill, stroke, metrics, true);
        assertEquals(5L, metrics.spriteBuilds);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bridgeEpochGatingSkipsPathIteratorAndEarlyFrustumCullsDuringPanAndZoom() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            assertNotNull(overlaySlot);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object visibleLayer = editLayerClass.getDeclaredConstructor().newInstance();
            final Object offscreenLayer =
                    editLayerClass.getDeclaredConstructor().newInstance();

            final AtomicInteger visiblePathCalls = new AtomicInteger();
            final AtomicInteger offscreenPathCalls = new AtomicInteger();
            final ArrayList<Object> visibleShapes = new ArrayList<>(
                    List.of(new CountingShape(buildRectPath(10.0f, 10.0f, 40.0f, 40.0f), visiblePathCalls)));
            final ArrayList<Object> offscreenShapes = new ArrayList<>(List.of(new CountingShape(
                    buildRectPath(OFFSCREEN_SHIFT_X, OFFSCREEN_SHIFT_Y, 40.0f, 40.0f), offscreenPathCalls)));
            setField(visibleLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, visibleShapes);
            setField(offscreenLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, offscreenShapes);

            final AffineTransform baseTx = AffineTransform.getTranslateInstance(8.0d, 8.0d);
            // Cold frame compiles each layer once; visible layer also rasterizes fill once into its sprite.
            renderSyntheticOverlay(overlaySlot, visibleLayer, baseTx);
            renderSyntheticOverlay(overlaySlot, offscreenLayer, baseTx);
            assertEquals(2, visiblePathCalls.get(), "cold visible layer: 1 compile + 1 sprite fill rasterization");
            assertEquals(1, offscreenPathCalls.get(), "cold offscreen layer must walk PathIterator once");
            assertEquals(1L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertEquals(1L, bridge.snapshot().get("overlayFrustumCulled"));
            assertEquals(0L, bridge.snapshot().get("overlayFingerprintSkips"));
            assertEquals(0L, bridge.snapshot().get("overlayDirtyRevalidations"));

            // Continuous pan frames with unchanged epoch must never invoke Shape.getPathIterator.
            for (int step = 1; step <= 3; step++) {
                final AffineTransform panTx =
                        AffineTransform.getTranslateInstance(8.0d + step * 12.0d, 8.0d + step * 6.0d);
                renderSyntheticOverlay(overlaySlot, visibleLayer, panTx);
                renderSyntheticOverlay(overlaySlot, offscreenLayer, panTx);
            }
            assertEquals(2, visiblePathCalls.get(), "pan frames must not call getPathIterator on visible layer");
            assertEquals(1, offscreenPathCalls.get(), "pan frames must not call getPathIterator on offscreen layer");
            assertEquals(3L, bridge.snapshot().get("overlaySpriteHits"));
            assertEquals(4L, bridge.snapshot().get("overlayFrustumCulled"));
            assertEquals(6L, bridge.snapshot().get("overlayFingerprintSkips"));
            assertEquals(0L, bridge.snapshot().get("overlayDirtyRevalidations"));

            // Wheel zoom frames with unchanged epoch skip fingerprinting for both layers:
            // offscreen layer makes 0 PathIterator calls; visible layer only rasterizes fill once per new scale
            // and 0 calls when panning at that zoomed scale.
            for (final double scale : new double[] {WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO_SECOND}) {
                final int callsBeforeZoom = visiblePathCalls.get();
                final AffineTransform zoomTx = AffineTransform.getScaleInstance(scale, scale);
                renderSyntheticOverlay(overlaySlot, visibleLayer, zoomTx);
                renderSyntheticOverlay(overlaySlot, offscreenLayer, zoomTx);
                assertEquals(
                        callsBeforeZoom + 1,
                        visiblePathCalls.get(),
                        "new zoom scale should only rasterize sprite fill, skipping fingerprint PathIterator");
                final AffineTransform zoomedPanTx = new AffineTransform(zoomTx);
                zoomedPanTx.preConcatenate(AffineTransform.getTranslateInstance(16.0d, 12.0d));
                renderSyntheticOverlay(overlaySlot, visibleLayer, zoomedPanTx);
                renderSyntheticOverlay(overlaySlot, offscreenLayer, zoomedPanTx);
                assertEquals(
                        callsBeforeZoom + 1,
                        visiblePathCalls.get(),
                        "panning at zoomed scale must make 0 PathIterator calls");
            }
            assertEquals(1, offscreenPathCalls.get(), "zoom frames must not call getPathIterator on offscreen layer");
            assertEquals(3L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertEquals(5L, bridge.snapshot().get("overlaySpriteHits"));
            assertEquals(8L, bridge.snapshot().get("overlayFrustumCulled"));
            assertEquals(14L, bridge.snapshot().get("overlayFingerprintSkips"));
            assertEquals(0L, bridge.snapshot().get("overlayDirtyRevalidations"));
            assertEquals(0L, bridge.snapshot().get("failures"));

            // Stroke-only epoch-gated zoom verifies literally zero Shape.getPathIterator calls across scale changes.
            final AtlasInteractiveRenderSpriteCache.RenderMetrics strokeMetrics =
                    new AtlasInteractiveRenderSpriteCache.RenderMetrics();
            final AtomicInteger strokeOnlyCalls = new AtomicInteger();
            final ArrayList<Object> strokeOnlyShapes = new ArrayList<>(
                    List.of(new CountingShape(buildRectPath(10.0f, 10.0f, 40.0f, 40.0f), strokeOnlyCalls)));
            final Color stroke = new Color(STROKE_ARGB, true);
            final BufferedImage tmp = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D gTmp = tmp.createGraphics();
            gTmp.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
            gTmp.setTransform(baseTx);
            assertTrue(bridge.spriteCache()
                    .renderOverlay(
                            gTmp,
                            strokeOnlyShapes,
                            new AffineTransform(baseTx),
                            null,
                            stroke,
                            false,
                            strokeMetrics,
                            true));
            assertEquals(1, strokeOnlyCalls.get());
            final AffineTransform zoomTx = AffineTransform.getScaleInstance(WHEEL_ZOOM_RATIO, WHEEL_ZOOM_RATIO);
            gTmp.setTransform(zoomTx);
            assertTrue(bridge.spriteCache()
                    .renderOverlay(
                            gTmp,
                            strokeOnlyShapes,
                            new AffineTransform(zoomTx),
                            null,
                            stroke,
                            false,
                            strokeMetrics,
                            true));
            gTmp.dispose();
            assertEquals(
                    1, strokeOnlyCalls.get(), "epoch-gated zoom must not walk PathIterator when epoch is unchanged");
            assertEquals(1L, strokeMetrics.fingerprintSkips);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void bridgeDirtyEventsRevalidateInPlaceMutationOffscreenEntryAndListReplacement() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object> enterDragSlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.ENTER_DRAG_SYNC_PROPERTY);
            final Predicate<Object> exitDragSlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.EXIT_DRAG_SYNC_PROPERTY);
            final Predicate<Object> geometryDirtySlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.GEOMETRY_DIRTY_PROPERTY);
            assertNotNull(overlaySlot);
            assertNotNull(enterDragSlot);
            assertNotNull(exitDragSlot);
            assertNotNull(geometryDirtySlot);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Class<?> eventClass = Class.forName(
                    AtlasInteractiveRenderTarget.LAYER_UPDATE_EVENT_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object visibleLayer = editLayerClass.getDeclaredConstructor().newInstance();
            final Object offscreenLayer =
                    editLayerClass.getDeclaredConstructor().newInstance();
            final Object layerEvent = eventClass.getDeclaredConstructor().newInstance();

            final Path2D.Float visiblePath = buildRectPath(10.0f, 10.0f, 40.0f, 40.0f);
            final Path2D.Float offscreenPath = buildRectPath(OFFSCREEN_SHIFT_X, OFFSCREEN_SHIFT_Y, 40.0f, 40.0f);
            final AtomicInteger visiblePathCalls = new AtomicInteger();
            final AtomicInteger offscreenPathCalls = new AtomicInteger();
            final ArrayList<Object> visibleShapes =
                    new ArrayList<>(List.of(new CountingShape(visiblePath, visiblePathCalls)));
            final ArrayList<Object> offscreenShapes =
                    new ArrayList<>(List.of(new CountingShape(offscreenPath, offscreenPathCalls)));
            setField(visibleLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, visibleShapes);
            setField(offscreenLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, offscreenShapes);

            final AffineTransform identity = new AffineTransform();
            final BufferedImage initialVisible = renderSyntheticOverlay(overlaySlot, visibleLayer, identity);
            final BufferedImage initialOffscreen = renderSyntheticOverlay(overlaySlot, offscreenLayer, identity);
            assertTrue((initialVisible.getRGB(30, 30) >>> 24) > 0);
            assertEquals(0, initialOffscreen.getRGB(40, 160) >>> 24);
            assertEquals(1L, bridge.snapshot().get("overlayFrustumCulled"));

            // Mutate both Path2D objects in place (moving the offscreen layer into the viewport)
            // and signal a host unitLayerUpdated event via enterDragSync.
            visiblePath.reset();
            visiblePath.moveTo(120.0f, 120.0f);
            visiblePath.lineTo(160.0f, 120.0f);
            visiblePath.lineTo(160.0f, 160.0f);
            visiblePath.lineTo(120.0f, 160.0f);
            visiblePath.closePath();

            offscreenPath.reset();
            offscreenPath.moveTo(20.0f, 140.0f);
            offscreenPath.lineTo(60.0f, 140.0f);
            offscreenPath.lineTo(60.0f, 180.0f);
            offscreenPath.lineTo(20.0f, 180.0f);
            offscreenPath.closePath();

            final long epochBeforeDrag = bridge.spriteCache().geometryEpochForTest();
            assertFalse(enterDragSlot.test(layerEvent));
            assertTrue(exitDragSlot.test(new Object()));
            assertEquals(epochBeforeDrag + 1L, bridge.spriteCache().geometryEpochForTest());

            final BufferedImage updatedVisible = renderSyntheticOverlay(overlaySlot, visibleLayer, identity);
            final BufferedImage updatedOffscreen = renderSyntheticOverlay(overlaySlot, offscreenLayer, identity);
            assertEquals(0, updatedVisible.getRGB(30, 30) >>> 24, "old visible geometry must not remain");
            assertTrue((updatedVisible.getRGB(140, 140) >>> 24) > 0, "mutated visible geometry must render");
            assertTrue(
                    (updatedOffscreen.getRGB(40, 160) >>> 24) > 0,
                    "edited offscreen layer entering viewport must render");
            assertEquals(2L, bridge.snapshot().get("overlayDirtyRevalidations"));

            final BufferedImage expectedVisible =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedVisible, new ArrayList<>(List.of(visiblePath)), identity);
            assertImagesSimilar(expectedVisible, updatedVisible);

            final BufferedImage expectedOffscreen =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedOffscreen, new ArrayList<>(List.of(offscreenPath)), identity);
            assertImagesSimilar(expectedOffscreen, updatedOffscreen);

            // Subsequent pan frame without further edits returns to O(1) epoch-matched reuse.
            final int visibleCallsAfterRecompile = visiblePathCalls.get();
            final int offscreenCallsAfterRecompile = offscreenPathCalls.get();
            final AffineTransform panTx = AffineTransform.getTranslateInstance(10.0d, 10.0d);
            renderSyntheticOverlay(overlaySlot, visibleLayer, panTx);
            renderSyntheticOverlay(overlaySlot, offscreenLayer, panTx);
            assertEquals(visibleCallsAfterRecompile, visiblePathCalls.get());
            assertEquals(offscreenCallsAfterRecompile, offscreenPathCalls.get());
            assertEquals(2L, bridge.snapshot().get("overlayFingerprintSkips"));

            // Triggering GEOMETRY_DIRTY_PROPERTY (setupEditLayer / setDrawDataShapes$cubism) advances epoch
            // and detects both in-place Path2D mutation and list element replacement.
            visiblePath.reset();
            visiblePath.moveTo(160.0f, 20.0f);
            visiblePath.lineTo(200.0f, 20.0f);
            visiblePath.lineTo(200.0f, 60.0f);
            visiblePath.lineTo(160.0f, 60.0f);
            visiblePath.closePath();

            assertTrue(geometryDirtySlot.test(visibleLayer));
            final BufferedImage rebuiltImg = renderSyntheticOverlay(overlaySlot, visibleLayer, identity);
            assertEquals(0, rebuiltImg.getRGB(140, 140) >>> 24);
            assertTrue((rebuiltImg.getRGB(180, 40) >>> 24) > 0);
            assertEquals(3L, bridge.snapshot().get("overlayDirtyRevalidations"));

            final Path2D.Float replacedPath = buildRectPath(70.0f, 70.0f, 40.0f, 40.0f);
            visibleShapes.set(0, replacedPath);
            assertTrue(geometryDirtySlot.test(visibleLayer));
            final BufferedImage replacedImg = renderSyntheticOverlay(overlaySlot, visibleLayer, identity);
            assertEquals(0, replacedImg.getRGB(180, 40) >>> 24);
            assertTrue((replacedImg.getRGB(90, 90) >>> 24) > 0);

            final BufferedImage expectedReplaced =
                    new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            drawReferenceOverlay(expectedReplaced, new ArrayList<>(List.of(replacedPath)), identity);
            assertImagesSimilar(expectedReplaced, replacedImg);

            // releaseRetainedState clears caches and advances epoch cleanly.
            final long epochBeforeRelease = bridge.spriteCache().geometryEpochForTest();
            AtlasInteractiveRenderBridge.releaseRetainedState();
            assertEquals(0, bridge.spriteCache().compiledOverlayCount());
            assertEquals(0, bridge.spriteCache().cachedSpriteCount());
            assertTrue(bridge.spriteCache().geometryEpochForTest() > epochBeforeRelease);
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    void clearedSoftReferencesDrainViaQueueAndKeepEstimatedBytesExact() throws Exception {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final ArrayList<Path2D> shapes = new ArrayList<>(List.of(buildRectPath(10.0f, 10.0f, 100.0f, 100.0f)));

        final AffineTransform tx1 = AffineTransform.getScaleInstance(1.0d, 1.0d);
        final AffineTransform tx2 = AffineTransform.getScaleInstance(1.25d, 1.25d);
        final AffineTransform tx3 = AffineTransform.getScaleInstance(1.5d, 1.5d);

        renderCacheOverlay(cache, shapes, tx1, fill, stroke, metrics);
        final long cost1 = cache.estimatedBytes();
        renderCacheOverlay(cache, shapes, tx2, fill, stroke, metrics);
        final long cost2 = cache.estimatedBytes() - cost1;
        renderCacheOverlay(cache, shapes, tx3, fill, stroke, metrics);
        final long cost3 = cache.estimatedBytes() - cost1 - cost2;

        assertEquals(3, cache.cachedSpriteCount());
        assertEquals(cost1 + cost2 + cost3, cache.estimatedBytes());

        // Simulate GC clearing and enqueuing the first two sprites.
        final List<SoftReference<?>> refs = snapshotSpriteRefs(cache);
        assertEquals(3, refs.size());
        refs.get(0).clear();
        assertTrue(refs.get(0).enqueue(), "first sprite ref should enqueue onto ReferenceQueue");
        refs.get(1).clear();
        assertTrue(refs.get(1).enqueue(), "second sprite ref should enqueue onto ReferenceQueue");

        // Next lookup on the remaining live sprite must drain the queue and subtract cleared bytes.
        renderCacheOverlay(cache, shapes, tx3, fill, stroke, metrics);
        assertEquals(1L, metrics.spriteHits);
        assertEquals(1, cache.cachedSpriteCount());
        assertEquals(cost3, cache.estimatedBytes());

        // Clear and enqueue the remaining sprite, then insert a new sprite; bytes must match only the new sprite.
        refs.get(2).clear();
        assertTrue(refs.get(2).enqueue(), "third sprite ref should enqueue onto ReferenceQueue");
        final AffineTransform tx4 = AffineTransform.getScaleInstance(1.75d, 1.75d);
        renderCacheOverlay(cache, shapes, tx4, fill, stroke, metrics);
        assertEquals(1, cache.cachedSpriteCount());
        final List<SoftReference<?>> afterInsertRefs = snapshotSpriteRefs(cache);
        assertEquals(1, afterInsertRefs.size());
        assertEquals(spriteRefByteCost(afterInsertRefs.get(0)), cache.estimatedBytes());
    }

    @Test
    void insertingAfterSoftReferenceClearsDoesNotTriggerSpuriousLruEviction() throws Exception {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        // 1900x1900 shape => ~14.5 MiB per sprite; 4 sprites (~58 MiB) fit under 64 MiB, 5 (~72.5 MiB) exceed it.
        // Use distinct stroke colors at 1.0x scale so each sprite occupies its own cache entry within 2048x2048.
        final ArrayList<Path2D> shapes = new ArrayList<>(List.of(buildRectPath(0.0f, 0.0f, 1900.0f, 1900.0f)));
        final AffineTransform identity = AffineTransform.getScaleInstance(1.0d, 1.0d);
        final Color stroke1 = new Color(0x20FF0001, true);
        final Color stroke2 = new Color(0x20FF0002, true);
        final Color stroke3 = new Color(0x20FF0003, true);
        final Color stroke4 = new Color(0x20FF0004, true);

        renderCacheOverlay(cache, shapes, identity, fill, stroke1, metrics);
        renderCacheOverlay(cache, shapes, identity, fill, stroke2, metrics);
        renderCacheOverlay(cache, shapes, identity, fill, stroke3, metrics);
        renderCacheOverlay(cache, shapes, identity, fill, stroke4, metrics);
        assertEquals(4, cache.cachedSpriteCount());
        assertEquals(4L, metrics.spriteBuilds);

        // Clear and enqueue the two oldest sprites, then insert two new ~14.5 MiB sprites.
        final List<SoftReference<?>> initialRefs = snapshotSpriteRefs(cache);
        assertEquals(4, initialRefs.size());
        initialRefs.get(0).clear();
        assertTrue(initialRefs.get(0).enqueue());
        initialRefs.get(1).clear();
        assertTrue(initialRefs.get(1).enqueue());

        final Color stroke5 = new Color(0x20FF0005, true);
        final Color stroke6 = new Color(0x20FF0006, true);
        renderCacheOverlay(cache, shapes, identity, fill, stroke5, metrics);
        renderCacheOverlay(cache, shapes, identity, fill, stroke6, metrics);

        assertEquals(4, cache.cachedSpriteCount());
        assertEquals(sumLiveSpriteRefBytes(cache), cache.estimatedBytes());

        // Both previously live sprites (stroke3, stroke4) must still hit without spurious LRU eviction.
        renderCacheOverlay(cache, shapes, identity, fill, stroke3, metrics);
        renderCacheOverlay(cache, shapes, identity, fill, stroke4, metrics);
        assertEquals(2L, metrics.spriteHits, "live sprites must not be evicted after queued soft-ref clears");
        assertEquals(6L, metrics.spriteBuilds);

        // Now simulate a cleared soft reference that has not yet been enqueued when evictIfNeeded() runs.
        final List<SoftReference<?>> midRefs = snapshotSpriteRefs(cache);
        final SoftReference<?> unenqueuedCleared = midRefs.get(0);
        unenqueuedCleared.clear();

        final Color stroke7 = new Color(0x20FF0007, true);
        renderCacheOverlay(cache, shapes, identity, fill, stroke7, metrics);

        assertEquals(4, cache.cachedSpriteCount());
        assertEquals(sumLiveSpriteRefBytes(cache), cache.estimatedBytes());

        // Enqueuing the already-evicted reference afterwards must not double-subtract from totalEstimatedBytes.
        assertTrue(unenqueuedCleared.enqueue());
        final long expectedBytes = cache.estimatedBytes();
        renderCacheOverlay(cache, shapes, identity, fill, stroke3, metrics);
        assertEquals(expectedBytes, cache.estimatedBytes());
        assertEquals(4, cache.cachedSpriteCount());
    }

    @Test
    void releaseRetainedStateClearsSpriteCacheAndRebuildsCleanly() throws Exception {
        try (SyntheticBridgeSession session = openSyntheticBridge()) {
            session.renderOverlay();
            assertEquals(1L, session.spriteBuilds());
            assertEquals(0L, session.spriteHits());
            assertEquals(1, session.compiledOverlayCount());
            assertEquals(1, session.cachedSpriteCount());
            assertTrue(session.estimatedBytes() > 0L);

            AtlasInteractiveRenderBridge.releaseRetainedState();

            assertEquals(0, session.compiledOverlayCount());
            assertEquals(0, session.cachedSpriteCount());
            assertEquals(0L, session.estimatedBytes());

            // Subsequent renders rebuild cleanly and resume cache hits.
            session.renderOverlay();
            assertEquals(2L, session.spriteBuilds());
            assertEquals(0L, session.spriteHits());
            session.renderOverlay();
            assertEquals(2L, session.spriteBuilds());
            assertEquals(1L, session.spriteHits());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void singleLayerActiveDragInvalidatesOnlyTargetLayerAndPreservesCleanNeighbors() throws Exception {
        for (final Field field : AtlasInteractiveRenderBridge.class.getDeclaredFields()) {
            assertFalse(
                    "statsLock".equals(field.getName()),
                    "AtlasInteractiveRenderBridge must use lock-free counters instead of statsLock");
        }

        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object> enterDragSlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.ENTER_DRAG_SYNC_PROPERTY);
            final Predicate<Object> exitDragSlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.EXIT_DRAG_SYNC_PROPERTY);
            final Predicate<Object> geometryDirtySlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.GEOMETRY_DIRTY_PROPERTY);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Class<?> eventClass = Class.forName(
                    AtlasInteractiveRenderTarget.LAYER_UPDATE_EVENT_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object dragEvent = eventClass.getDeclaredConstructor().newInstance();
            setField(dragEvent, AtlasInteractiveRenderTarget.EVENT_DRAGGING_FIELD, true);

            final Object draggedLayer = editLayerClass.getDeclaredConstructor().newInstance();
            final Path2D.Float draggedPath = buildRectPath(10.0f, 10.0f, 30.0f, 30.0f);
            final AtomicInteger draggedPathCalls = new AtomicInteger();
            setField(
                    draggedLayer,
                    AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD,
                    new ArrayList<>(List.of(new CountingShape(draggedPath, draggedPathCalls))));

            final int neighborCount = 4;
            final Object[] neighbors = new Object[neighborCount];
            final AtomicInteger[] neighborPathCalls = new AtomicInteger[neighborCount];
            for (int i = 0; i < neighborCount; i++) {
                neighbors[i] = editLayerClass.getDeclaredConstructor().newInstance();
                neighborPathCalls[i] = new AtomicInteger();
                final Path2D.Float p = buildRectPath(60.0f + i * 35.0f, 10.0f, 25.0f, 25.0f);
                setField(
                        neighbors[i],
                        AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD,
                        new ArrayList<>(List.of(new CountingShape(p, neighborPathCalls[i]))));
            }

            final AffineTransform identity = new AffineTransform();
            // Warm up all layers on frame 1.
            renderSyntheticOverlay(overlaySlot, draggedLayer, identity);
            for (int i = 0; i < neighborCount; i++) {
                renderSyntheticOverlay(overlaySlot, neighbors[i], identity);
            }
            assertEquals(1 + neighborCount, bridge.snapshot().get("overlaySpriteBuilds"));
            final int[] neighborCallsAfterWarmup = new int[neighborCount];
            for (int i = 0; i < neighborCount; i++) {
                neighborCallsAfterWarmup[i] = neighborPathCalls[i].get();
            }

            // Active drag updates only draggedLayer and fires targeted GEOMETRY_DIRTY_PROPERTY.
            final long epochBeforeDrag = bridge.spriteCache().geometryEpochForTest();
            assertTrue(enterDragSlot.test(dragEvent));
            draggedPath.reset();
            draggedPath.moveTo(10.0f, 120.0f);
            draggedPath.lineTo(40.0f, 120.0f);
            draggedPath.lineTo(40.0f, 150.0f);
            draggedPath.lineTo(10.0f, 150.0f);
            draggedPath.closePath();
            assertTrue(geometryDirtySlot.test(draggedLayer));
            assertTrue(exitDragSlot.test(new Object()));

            assertEquals(
                    epochBeforeDrag,
                    bridge.spriteCache().geometryEpochForTest(),
                    "active drag must not globally advance geometryEpoch");

            final BufferedImage updatedDragged = renderSyntheticOverlay(overlaySlot, draggedLayer, identity);
            for (int i = 0; i < neighborCount; i++) {
                renderSyntheticOverlay(overlaySlot, neighbors[i], identity);
                assertEquals(
                        neighborCallsAfterWarmup[i],
                        neighborPathCalls[i].get(),
                        "unchanged neighbor layer must not invoke PathIterator during single-layer drag");
            }

            assertEquals(0, updatedDragged.getRGB(25, 25) >>> 24, "old dragged geometry must not remain");
            assertTrue((updatedDragged.getRGB(25, 135) >>> 24) > 0, "new dragged geometry must render");
            assertEquals(
                    1L,
                    bridge.snapshot().get("overlayDirtyRevalidations"),
                    "only the single dragged layer should revalidate");
            assertEquals(
                    (long) neighborCount,
                    bridge.snapshot().get("overlayFingerprintSkips"),
                    "all unchanged neighbor layers must skip fingerprinting");
            assertEquals(
                    (long) neighborCount,
                    bridge.snapshot().get("overlaySpriteHits"),
                    "all unchanged neighbor layers must hit cached sprites");

            // Fallback: passing null or non-EditLayer to GEOMETRY_DIRTY_PROPERTY advances global epoch.
            assertTrue(geometryDirtySlot.test(null));
            assertEquals(epochBeforeDrag + 1L, bridge.spriteCache().geometryEpochForTest());
            assertTrue(geometryDirtySlot.test(new Object()));
            assertEquals(epochBeforeDrag + 2L, bridge.spriteCache().geometryEpochForTest());
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void dirtyOffscreenLayerDefersFingerprintUntilEnteringViewport() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object> geometryDirtySlot = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.GEOMETRY_DIRTY_PROPERTY);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object layer = editLayerClass.getDeclaredConstructor().newInstance();
            final Path2D.Float path = buildRectPath(OFFSCREEN_SHIFT_X, OFFSCREEN_SHIFT_Y, 40.0f, 40.0f);
            final AtomicInteger pathCalls = new AtomicInteger();
            setField(
                    layer,
                    AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD,
                    new ArrayList<>(List.of(new CountingShape(path, pathCalls))));

            final AffineTransform identity = new AffineTransform();
            // Cold offscreen compile once.
            renderSyntheticOverlay(overlaySlot, layer, identity);
            assertEquals(1, pathCalls.get());
            assertEquals(1L, bridge.snapshot().get("overlayFrustumCulled"));
            assertEquals(0L, bridge.snapshot().get("overlayDirtyRevalidations"));

            // Mutate while remaining offscreen and mark dirty.
            path.reset();
            path.moveTo(OFFSCREEN_SHIFT_X + 100.0f, OFFSCREEN_SHIFT_Y + 100.0f);
            path.lineTo(OFFSCREEN_SHIFT_X + 140.0f, OFFSCREEN_SHIFT_Y + 100.0f);
            path.lineTo(OFFSCREEN_SHIFT_X + 140.0f, OFFSCREEN_SHIFT_Y + 140.0f);
            path.lineTo(OFFSCREEN_SHIFT_X + 100.0f, OFFSCREEN_SHIFT_Y + 140.0f);
            path.closePath();
            assertTrue(geometryDirtySlot.test(layer));

            // Render while still offscreen: must frustum-cull without calling computeFingerprint() or PathIterator.
            renderSyntheticOverlay(overlaySlot, layer, identity);
            assertEquals(
                    1,
                    pathCalls.get(),
                    "offscreen dirty layer must not invoke PathIterator/computeFingerprint while culled");
            assertEquals(2L, bridge.snapshot().get("overlayFrustumCulled"));
            assertEquals(0L, bridge.snapshot().get("overlayDirtyRevalidations"));

            // Pan viewport so the mutated offscreen layer enters view: must immediately revalidate and render.
            final AffineTransform panIntoView =
                    AffineTransform.getTranslateInstance(-(OFFSCREEN_SHIFT_X + 60.0d), -(OFFSCREEN_SHIFT_Y + 60.0d));
            final BufferedImage enteredView = renderSyntheticOverlay(overlaySlot, layer, panIntoView);
            assertTrue(
                    (enteredView.getRGB(60, 60) >>> 24) > 0,
                    "deferred dirty layer must immediately recompile and render upon entering viewport");
            assertEquals(1L, bridge.snapshot().get("overlayDirtyRevalidations"));
            assertEquals(1L, bridge.snapshot().get("overlaySpriteBuilds"));
            assertEquals(0L, bridge.snapshot().get("failures"));
        }
    }

    @Test
    void perOverlayEvictionRemovesOnlyTargetSpritesAndPreservesOtherOverlays() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform tx1 = new AffineTransform();
        final AffineTransform tx2 = AffineTransform.getScaleInstance(1.25d, 1.25d);

        final ArrayList<Path2D> shapesA = new ArrayList<>(List.of(buildRectPath(10.0f, 10.0f, 40.0f, 40.0f)));
        final ArrayList<Path2D> shapesB = new ArrayList<>(List.of(buildRectPath(80.0f, 10.0f, 50.0f, 50.0f)));

        renderCacheOverlay(cache, shapesA, tx1, fill, stroke, metrics);
        renderCacheOverlay(cache, shapesA, tx2, fill, stroke, metrics);
        final long bytesA = cache.estimatedBytes();
        renderCacheOverlay(cache, shapesB, tx1, fill, stroke, metrics);
        renderCacheOverlay(cache, shapesB, tx2, fill, stroke, metrics);
        final long bytesB = cache.estimatedBytes() - bytesA;
        assertEquals(4, cache.cachedSpriteCount());

        // Replace shapesA to trigger evictOverlaySprites(overlayA): both sprites of A evicted, B untouched.
        shapesA.set(0, buildRectPath(15.0f, 15.0f, 40.0f, 40.0f));
        renderCacheOverlay(cache, shapesA, tx1, fill, stroke, metrics);
        assertEquals(3, cache.cachedSpriteCount());

        // B's sprites must still be cache hits without rebuilding.
        final long buildsBeforeB = metrics.spriteBuilds;
        final long hitsBeforeB = metrics.spriteHits;
        renderCacheOverlay(cache, shapesB, tx2, fill, stroke, metrics);
        renderCacheOverlay(cache, shapesB, tx1, fill, stroke, metrics);
        assertEquals(buildsBeforeB, metrics.spriteBuilds);
        assertEquals(hitsBeforeB + 2L, metrics.spriteHits);

        // Clearing shapesA must leave exactly B's two sprites and exact byte cost.
        shapesA.clear();
        renderRawCacheOverlay(cache, shapesA, tx1, fill, stroke, metrics, false);
        assertEquals(2, cache.cachedSpriteCount());
        assertEquals(bytesB, cache.estimatedBytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    void paintPassEnableCacheClearsOnTrailingRepaintAndRespectsDynamicSwitch() throws Exception {
        final InMemoryDefiningLoader syntheticLoader =
                new InMemoryDefiningLoader(getClass().getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);

        try (AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target)) {
            bridge.install();
            final BiPredicate<Object, Object> clipBg = (BiPredicate<Object, Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.CLIP_BG_PROPERTY);
            final Predicate<Object[]> overlaySlot = (Predicate<Object[]>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
            final Predicate<Object> elideTrailing = (Predicate<Object>)
                    System.getProperties().get(AtlasInteractiveRenderBridge.ELIDE_TRAILING_REPAINT_PROPERTY);

            final Class<?> editLayerClass = Class.forName(
                    AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
            final Object editLayer = editLayerClass.getDeclaredConstructor().newInstance();
            setField(editLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, buildTriangleGridShapes());

            final BufferedImage bgAtlas = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage canvas = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2d = canvas.createGraphics();
            g2d.setClip(0, 0, 128, 128);
            final AffineTransform identity = new AffineTransform();

            final String prior = System.getProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY);
            try {
                // Start paint pass with enabled=true via clipBackgroundDraw.
                assertTrue(clipBg.test(g2d, bgAtlas));
                assertTrue(
                        overlaySlot.test(new Object[] {editLayer, g2d, new AffineTransform(identity), Boolean.FALSE}));

                // End paint pass clears cached enable state so subsequent dynamic disable takes effect immediately.
                assertTrue(elideTrailing.test(new JPanel()));
                System.setProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY, "false");
                assertFalse(
                        overlaySlot.test(new Object[] {editLayer, g2d, new AffineTransform(identity), Boolean.FALSE}));
            } finally {
                g2d.dispose();
                restoreProperty(AtlasInteractiveRenderTarget.ENABLE_PROPERTY, prior);
            }
        }
    }

    @Test
    void unboxedEdgeDeduplicationMatchesReferenceSetAcrossEdgeCasesAndLargeMeshes() {
        for (final Class<?> nested : AtlasInteractiveRenderSpriteCache.class.getDeclaredClasses()) {
            assertFalse(
                    "EdgeKey".equals(nested.getSimpleName()),
                    "AtlasInteractiveRenderSpriteCache must not retain boxed EdgeKey record");
        }

        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color stroke = new Color(STROKE_ARGB, true);
        final AffineTransform identity = new AffineTransform();

        // Edge cases: duplicate reversed edges, -0.0f/+0.0f normalization, zero-length degenerate edge,
        // and edges touching the origin (0.0f, 0.0f) -> (x, y).
        final Path2D.Float edgeCasePath = new Path2D.Float();
        edgeCasePath.moveTo(0.0f, 0.0f);
        edgeCasePath.lineTo(0.0f, 0.0f); // zero-length degenerate edge
        edgeCasePath.lineTo(10.0f, 0.0f);
        edgeCasePath.lineTo(10.0f, 20.0f);
        edgeCasePath.lineTo(-0.0f, -0.0f); // normalized to (0.0f, 0.0f)
        // Reversed duplicate of (0,0)-(10,0) and (10,20)-(0,0)
        edgeCasePath.moveTo(10.0f, -0.0f);
        edgeCasePath.lineTo(-0.0f, 0.0f);
        edgeCasePath.moveTo(-0.0f, 0.0f);
        edgeCasePath.lineTo(10.0f, 20.0f);

        final ArrayList<Path2D> edgeCaseShapes = new ArrayList<>(List.of(edgeCasePath));
        renderCacheOverlay(cache, edgeCaseShapes, identity, null, stroke, metrics);
        final float[] actualEdgeCaseCoords = cache.compiledEdgeCoordsForTest(edgeCaseShapes);
        assertEquals(
                3 * 4, actualEdgeCaseCoords.length, "must deduplicate reversed and -0.0f edges into 3 unique edges");

        // Large multi-ArtMesh workload (~120k raw triangle edges -> ~40k+ unique edges) to exercise table growth &
        // reset.
        final ArrayList<Path2D> largeShapes = new ArrayList<>(200);
        final java.util.HashSet<String> referenceUniqueEdges = new java.util.HashSet<>();
        final int meshCount = 200;
        final int cols = 10;
        final int rows = 10;
        for (int m = 0; m < meshCount; m++) {
            final float ox = (m % 20) * 10.0f;
            final float oy = (m / 20) * 10.0f;
            final Path2D.Float mesh = new Path2D.Float();
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    final float x0 = ox + c;
                    final float y0 = oy + r;
                    final float x1 = x0 + 1.0f;
                    final float y1 = y0 + 1.0f;
                    mesh.moveTo(x0, y0);
                    mesh.lineTo(x1, y0);
                    mesh.lineTo(x1, y1);
                    mesh.closePath();
                    mesh.moveTo(x0, y0);
                    mesh.lineTo(x1, y1);
                    mesh.lineTo(x0, y1);
                    mesh.closePath();
                    recordCanonicalEdge(referenceUniqueEdges, x0, y0, x1, y0);
                    recordCanonicalEdge(referenceUniqueEdges, x1, y0, x1, y1);
                    recordCanonicalEdge(referenceUniqueEdges, x1, y1, x0, y0);
                    recordCanonicalEdge(referenceUniqueEdges, x0, y0, x1, y1);
                    recordCanonicalEdge(referenceUniqueEdges, x1, y1, x0, y1);
                    recordCanonicalEdge(referenceUniqueEdges, x0, y1, x0, y0);
                }
            }
            largeShapes.add(mesh);
        }

        renderCacheOverlay(cache, largeShapes, identity, null, stroke, metrics);
        final float[] largeActual = cache.compiledEdgeCoordsForTest(largeShapes);
        assertEquals(
                referenceUniqueEdges.size(),
                largeActual.length / 4,
                "large mesh unboxed edge deduplication must match reference HashSet cardinality exactly");
        final java.util.HashSet<String> actualEdgeSet = new java.util.HashSet<>(largeActual.length / 4);
        for (int i = 0; i < largeActual.length; i += 4) {
            assertTrue(
                    recordCanonicalEdge(
                            actualEdgeSet, largeActual[i], largeActual[i + 1], largeActual[i + 2], largeActual[i + 3]),
                    "compiled edge array must not contain duplicate edges");
        }
        assertEquals(referenceUniqueEdges, actualEdgeSet, "unboxed edge set must be 100% set-equivalent to HashSet");

        // Subsequent compile on the same thread must start from a cleanly reset PrimitiveEdgeSet.
        final ArrayList<Path2D> followUpShapes = new ArrayList<>(List.of(buildRectPath(5.0f, 5.0f, 20.0f, 20.0f)));
        renderCacheOverlay(cache, followUpShapes, identity, null, stroke, metrics);
        assertEquals(4 * 4, cache.compiledEdgeCoordsForTest(followUpShapes).length);
    }

    @Test
    void continuousWheelZoomReusesQuantizedScaleTiersAndAvoidsEvictionThrashing() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color stroke = new Color(STROKE_ARGB, true);
        final ArrayList<Path2D> shapes = buildTriangleGridShapes();

        // 30-step smooth zoom from 0.80x to ~1.64x (2.5% per step).
        final int steps = 30;
        double scale = 0.80d;
        for (int i = 0; i < steps; i++) {
            final AffineTransform tx = AffineTransform.getScaleInstance(scale, scale);
            tx.preConcatenate(AffineTransform.getTranslateInstance(16.0d, 16.0d));
            final BufferedImage actual = renderCacheOverlay(cache, shapes, tx, fill, stroke, metrics);
            if (i == 0 || i == 2 || i == 15 || i == steps - 1) {
                final BufferedImage expected =
                        new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
                drawReferenceOverlay(expected, shapes, tx);
                assertImagesSimilar(expected, actual);
            }
            scale *= 1.025d;
        }
        assertTrue(
                metrics.spriteBuilds <= 12L,
                "quantized scale tiers must drastically reduce spriteBuilds during continuous zoom: builds="
                        + metrics.spriteBuilds);
        assertTrue(
                metrics.spriteHits >= 18L,
                "continuous zoom must hit quantized scale tiers frequently: hits=" + metrics.spriteHits);
        assertEquals(0L, cache.spriteEvictionCountForTest(), "quantized zoom must avoid cache eviction thrashing");

        // Non-uniform scaling (scaleX != scaleY) and sheared transforms must keep distinct keys and render accurately.
        final AffineTransform nonUniformTx = AffineTransform.getScaleInstance(1.0d, 1.5d);
        final long buildsBeforeNonUniform = metrics.spriteBuilds;
        final BufferedImage nonUniformImg = renderCacheOverlay(cache, shapes, nonUniformTx, fill, stroke, metrics);
        assertEquals(buildsBeforeNonUniform + 1L, metrics.spriteBuilds, "non-uniform scale must use distinct tier key");
        final BufferedImage expectedNonUniform =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawReferenceOverlay(expectedNonUniform, shapes, nonUniformTx);
        assertImagesSimilar(expectedNonUniform, nonUniformImg);

        final AffineTransform shearedTx = new AffineTransform(1.0d, 0.15d, 0.10d, 1.0d, 16.0d, 16.0d);
        final long buildsBeforeShear = metrics.spriteBuilds;
        final BufferedImage shearedImg = renderCacheOverlay(cache, shapes, shearedTx, fill, stroke, metrics);
        assertEquals(buildsBeforeShear + 1L, metrics.spriteBuilds, "sheared transform must bypass quantized key");
        final BufferedImage expectedSheared =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawReferenceOverlay(expectedSheared, shapes, shearedTx);
        assertImagesSimilar(expectedSheared, shearedImg);
    }

    @Test
    void directDrawPathsPreserveVisualsAndResetReusableScratchPathAfterException() {
        final AtlasInteractiveRenderSpriteCache cache = new AtlasInteractiveRenderSpriteCache();
        final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics =
                new AtlasInteractiveRenderSpriteCache.RenderMetrics();
        final Color fill = new Color(FILL_ARGB, true);
        final Color translucentStroke = new Color(STROKE_ARGB, true);
        final Color opaqueStroke = new Color(0xFFFF0000, true);

        final ArrayList<Object> mixedShapes = new ArrayList<>();
        mixedShapes.add(buildRectPath(10.0f, 10.0f, 80.0f, 80.0f));
        mixedShapes.add(new Ellipse2D.Double(110.0d, 20.0d, 60.0d, 60.0d));

        final AffineTransform tx = AffineTransform.getScaleInstance(1.1d, 1.1d);
        tx.preConcatenate(AffineTransform.getTranslateInstance(8.0d, 8.0d));

        // Exercise direct culled translucent stroke + non-segment curve (isIconPass = true) with partial clip.
        final BufferedImage expectedTranslucent =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D ge1 = expectedTranslucent.createGraphics();
        ge1.setClip(0, 0, 140, 140);
        ge1.setStroke(new BasicStroke(2.5f));
        ge1.setColor(fill);
        ge1.fill(tx.createTransformedShape((Shape) mixedShapes.get(0)));
        ge1.fill(tx.createTransformedShape((Shape) mixedShapes.get(1)));
        ge1.setColor(translucentStroke);
        ge1.draw(tx.createTransformedShape((Shape) mixedShapes.get(0)));
        ge1.draw(tx.createTransformedShape((Shape) mixedShapes.get(1)));
        ge1.dispose();

        final BufferedImage directTranslucent =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g1 = directTranslucent.createGraphics();
        g1.setClip(0, 0, 140, 140);
        g1.setStroke(new BasicStroke(2.5f));
        g1.setTransform(tx);
        assertTrue(
                cache.renderOverlay(g1, mixedShapes, new AffineTransform(tx), fill, translucentStroke, true, metrics));
        g1.dispose();
        assertImagesSimilar(expectedTranslucent, directTranslucent);

        // Exercise direct opaque thick-stroke drawEdgesRange path (strokeWidth > 1.25f).
        final BufferedImage expectedThickOpaque =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D ge2 = expectedThickOpaque.createGraphics();
        ge2.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        ge2.setStroke(new BasicStroke(3.0f));
        ge2.setColor(opaqueStroke);
        ge2.draw(tx.createTransformedShape((Shape) mixedShapes.get(0)));
        ge2.draw(tx.createTransformedShape((Shape) mixedShapes.get(1)));
        ge2.dispose();

        final BufferedImage directThickOpaque =
                new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = directThickOpaque.createGraphics();
        g2.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        g2.setStroke(new BasicStroke(3.0f));
        g2.setTransform(tx);
        assertTrue(cache.renderOverlay(g2, mixedShapes, new AffineTransform(tx), null, opaqueStroke, true, metrics));
        g2.dispose();
        assertImagesSimilar(expectedThickOpaque, directThickOpaque);

        // Verify scratch Path2D is reset in finally even if a non-segment shape throws during path iteration:
        // render a failing curve at (10,10)-(60,60), then render a disjoint rect at (160,160)-(200,200).
        final AtomicInteger curveIterCalls = new AtomicInteger();
        final Shape failingCurve = new Ellipse2D.Double(10.0d, 10.0d, 50.0d, 50.0d) {
            @Override
            public PathIterator getPathIterator(final AffineTransform at) {
                if (curveIterCalls.incrementAndGet() >= 2 && at != null) {
                    throw new IllegalStateException("simulated draw failure");
                }
                return super.getPathIterator(at);
            }
        };
        final ArrayList<Object> failingLayer = new ArrayList<>(List.of(failingCurve));
        final BufferedImage failImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D gFail = failImg.createGraphics();
        gFail.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        gFail.setTransform(tx);
        boolean threw = false;
        try {
            cache.renderOverlay(gFail, failingLayer, new AffineTransform(tx), null, opaqueStroke, true, metrics);
        } catch (final IllegalStateException expected) {
            threw = true;
        } finally {
            gFail.dispose();
        }
        assertTrue(threw, "simulated shape iteration failure must propagate");

        final ArrayList<Path2D> cleanLayer = new ArrayList<>(List.of(buildRectPath(160.0f, 160.0f, 40.0f, 40.0f)));
        final BufferedImage cleanImg = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D gClean = cleanImg.createGraphics();
        gClean.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        gClean.setStroke(new BasicStroke(3.0f));
        gClean.setTransform(new AffineTransform());
        assertTrue(cache.renderOverlay(gClean, cleanLayer, new AffineTransform(), null, opaqueStroke, true, metrics));
        gClean.dispose();
        assertEquals(0, cleanImg.getRGB(35, 10) >>> 24, "failed prior layer must not leak geometry into scratch path");
        assertTrue((cleanImg.getRGB(160, 180) >>> 24) > 0, "subsequent layer must still render cleanly");
    }

    private static boolean recordCanonicalEdge(
            final java.util.Set<String> set, final float x0, final float y0, final float x1, final float y1) {
        if (x0 == x1 && y0 == y1) {
            return false;
        }
        final int ix0 = Float.floatToIntBits(x0 == 0.0f ? 0.0f : x0);
        final int iy0 = Float.floatToIntBits(y0 == 0.0f ? 0.0f : y0);
        final int ix1 = Float.floatToIntBits(x1 == 0.0f ? 0.0f : x1);
        final int iy1 = Float.floatToIntBits(y1 == 0.0f ? 0.0f : y1);
        final boolean firstLess = ix0 < ix1 || (ix0 == ix1 && iy0 <= iy1);
        final String key =
                firstLess ? ix0 + ":" + iy0 + ":" + ix1 + ":" + iy1 : ix1 + ":" + iy1 + ":" + ix0 + ":" + iy0;
        return set.add(key);
    }

    /** Opens an installed synthetic {@link AtlasInteractiveRenderBridge} for cross-package lifecycle tests. */
    @SuppressWarnings("unchecked")
    public static SyntheticBridgeSession openSyntheticBridge() throws Exception {
        final InMemoryDefiningLoader syntheticLoader = new InMemoryDefiningLoader(
                AtlasInteractiveRenderArtifactTest.class.getClassLoader(), buildSyntheticHostClasses(false));
        final AtlasInteractiveRenderTarget target = syntheticTarget(false);
        final AtlasInteractiveRenderBridge bridge = new AtlasInteractiveRenderBridge(syntheticLoader, target);
        bridge.install();
        final Predicate<Object[]> overlaySlot =
                (Predicate<Object[]>) System.getProperties().get(AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY);
        final Class<?> editLayerClass =
                Class.forName(AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), true, syntheticLoader);
        final Object editLayer = editLayerClass.getDeclaredConstructor().newInstance();
        setField(editLayer, AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD, buildTriangleGridShapes());
        return new SyntheticBridgeSession(bridge, overlaySlot, editLayer);
    }

    /** Test handle for an installed synthetic {@link AtlasInteractiveRenderBridge}. */
    public static final class SyntheticBridgeSession implements AutoCloseable {
        private final AtlasInteractiveRenderBridge bridge;
        private final Predicate<Object[]> overlaySlot;
        private final Object editLayer;
        private final AffineTransform transform = AffineTransform.getTranslateInstance(16.0d, 16.0d);

        private SyntheticBridgeSession(
                final AtlasInteractiveRenderBridge bridge,
                final Predicate<Object[]> overlaySlot,
                final Object editLayer) {
            this.bridge = bridge;
            this.overlaySlot = overlaySlot;
            this.editLayer = editLayer;
        }

        /** Renders the synthetic overlay through the installed bridge slot. */
        public void renderOverlay() {
            renderSyntheticOverlay(overlaySlot, editLayer, transform);
        }

        /** Returns the number of sprite builds recorded by the bridge. */
        public long spriteBuilds() {
            return bridge.snapshot().get("overlaySpriteBuilds");
        }

        /** Returns the number of sprite cache hits recorded by the bridge. */
        public long spriteHits() {
            return bridge.snapshot().get("overlaySpriteHits");
        }

        /** Returns the number of live compiled overlays in the bridge sprite cache. */
        public int compiledOverlayCount() {
            return bridge.spriteCache().compiledOverlayCount();
        }

        /** Returns the number of entries in the bridge sprite map. */
        public int cachedSpriteCount() {
            return bridge.spriteCache().cachedSpriteCount();
        }

        /** Returns the tracked estimated byte total in the bridge sprite cache. */
        public long estimatedBytes() {
            return bridge.spriteCache().estimatedBytes();
        }

        @Override
        public void close() {
            bridge.close();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<SoftReference<?>> snapshotSpriteRefs(final AtlasInteractiveRenderSpriteCache cache)
            throws Exception {
        final Field mapField = AtlasInteractiveRenderSpriteCache.class.getDeclaredField("spritesByKey");
        mapField.setAccessible(true);
        final Map<?, SoftReference<?>> map = (Map<?, SoftReference<?>>) mapField.get(cache);
        synchronized (map) {
            return new ArrayList<>(map.values());
        }
    }

    private static long spriteRefByteCost(final SoftReference<?> ref) throws Exception {
        final Field costField = ref.getClass().getDeclaredField("byteCost");
        costField.setAccessible(true);
        return costField.getLong(ref);
    }

    private static long sumLiveSpriteRefBytes(final AtlasInteractiveRenderSpriteCache cache) throws Exception {
        long sum = 0L;
        for (final SoftReference<?> ref : snapshotSpriteRefs(cache)) {
            if (ref.get() != null) {
                sum += spriteRefByteCost(ref);
            }
        }
        return sum;
    }

    private static BufferedImage renderRawCacheOverlay(
            final AtlasInteractiveRenderSpriteCache cache,
            final ArrayList<?> shapes,
            final AffineTransform tx,
            final Color fill,
            final Color stroke,
            final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics,
            final boolean expectedHandled) {
        final BufferedImage img = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = img.createGraphics();
        g.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setTransform(tx);
        assertEquals(
                expectedHandled, cache.renderOverlay(g, shapes, new AffineTransform(tx), fill, stroke, false, metrics));
        g.dispose();
        return img;
    }

    private static final class CountingShape implements Shape {
        private final Shape delegate;
        private final AtomicInteger pathIteratorCalls;

        private CountingShape(final Shape delegate, final AtomicInteger pathIteratorCalls) {
            this.delegate = delegate;
            this.pathIteratorCalls = pathIteratorCalls;
        }

        @Override
        public Rectangle getBounds() {
            return delegate.getBounds();
        }

        @Override
        public Rectangle2D getBounds2D() {
            return delegate.getBounds2D();
        }

        @Override
        public boolean contains(final double x, final double y) {
            return delegate.contains(x, y);
        }

        @Override
        public boolean contains(final Point2D p) {
            return delegate.contains(p);
        }

        @Override
        public boolean intersects(final double x, final double y, final double w, final double h) {
            return delegate.intersects(x, y, w, h);
        }

        @Override
        public boolean intersects(final Rectangle2D r) {
            return delegate.intersects(r);
        }

        @Override
        public boolean contains(final double x, final double y, final double w, final double h) {
            return delegate.contains(x, y, w, h);
        }

        @Override
        public boolean contains(final Rectangle2D r) {
            return delegate.contains(r);
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at) {
            pathIteratorCalls.incrementAndGet();
            return delegate.getPathIterator(at);
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at, final double flatness) {
            pathIteratorCalls.incrementAndGet();
            return delegate.getPathIterator(at, flatness);
        }
    }

    private static final class CountingRect extends Rectangle2D.Double {
        private final AtomicInteger pathIteratorCalls;

        private CountingRect(
                final double x, final double y, final double w, final double h, final AtomicInteger pathIteratorCalls) {
            super(x, y, w, h);
            this.pathIteratorCalls = pathIteratorCalls;
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at) {
            pathIteratorCalls.incrementAndGet();
            return super.getPathIterator(at);
        }
    }

    private static final class CountingLine extends Line2D.Double {
        private final AtomicInteger pathIteratorCalls;

        private CountingLine(
                final double x1,
                final double y1,
                final double x2,
                final double y2,
                final AtomicInteger pathIteratorCalls) {
            super(x1, y1, x2, y2);
            this.pathIteratorCalls = pathIteratorCalls;
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at) {
            pathIteratorCalls.incrementAndGet();
            return super.getPathIterator(at);
        }
    }

    private static final class CountingEllipse extends Ellipse2D.Double {
        private final AtomicInteger pathIteratorCalls;

        private CountingEllipse(
                final double x, final double y, final double w, final double h, final AtomicInteger pathIteratorCalls) {
            super(x, y, w, h);
            this.pathIteratorCalls = pathIteratorCalls;
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at) {
            pathIteratorCalls.incrementAndGet();
            return super.getPathIterator(at);
        }
    }

    private static final class CountingRoundRect extends RoundRectangle2D.Double {
        private final AtomicInteger pathIteratorCalls;

        private CountingRoundRect(
                final double x,
                final double y,
                final double w,
                final double h,
                final double arcw,
                final double arch,
                final AtomicInteger pathIteratorCalls) {
            super(x, y, w, h, arcw, arch);
            this.pathIteratorCalls = pathIteratorCalls;
        }

        @Override
        public PathIterator getPathIterator(final AffineTransform at) {
            pathIteratorCalls.incrementAndGet();
            return super.getPathIterator(at);
        }
    }

    private static BufferedImage renderSyntheticOverlay(
            final Predicate<Object[]> overlaySlot, final Object editLayer, final AffineTransform tx) {
        final BufferedImage img = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = img.createGraphics();
        g.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setTransform(tx);
        assertTrue(overlaySlot.test(new Object[] {editLayer, g, new AffineTransform(tx), Boolean.FALSE}));
        g.dispose();
        return img;
    }

    private static BufferedImage renderCacheOverlay(
            final AtlasInteractiveRenderSpriteCache cache,
            final ArrayList<Path2D> shapes,
            final AffineTransform tx,
            final Color fill,
            final Color stroke,
            final AtlasInteractiveRenderSpriteCache.RenderMetrics metrics) {
        final BufferedImage img = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = img.createGraphics();
        g.setClip(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setTransform(tx);
        assertTrue(cache.renderOverlay(g, shapes, new AffineTransform(tx), fill, stroke, false, metrics));
        g.dispose();
        return img;
    }

    private static Path2D.Float buildRectPath(final float x, final float y, final float width, final float height) {
        final Path2D.Float path = new Path2D.Float();
        path.moveTo(x, y);
        path.lineTo(x + width, y);
        path.lineTo(x + width, y + height);
        path.lineTo(x, y + height);
        path.closePath();
        return path;
    }

    private static void assertBakePathUntouched(final byte[] rewrittenEditLayer, final String version) {
        final ClassReader reader = new ClassReader(rewrittenEditLayer);
        final boolean[] sawBakeCopy = {false};
        final boolean[] sawOverlayInBakeCopy = {false};
        final boolean[] sawOverlayInNonBakeGuard = {false};
        final boolean[] sawFallbackFill = {false};
        final boolean[] sawFallbackDraw = {false};
        final boolean[] sawOverlayOutsideGuard = {false};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!AtlasInteractiveRenderTarget.DRAW_EXE_METHOD.equals(name)
                                || !AtlasInteractiveRenderTarget.DRAW_EXE_DESCRIPTOR.equals(descriptor)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            private boolean sawRenderModeC;
                            private org.objectweb.asm.Label afterBakeCopyLabel;
                            private org.objectweb.asm.Label afterNonBakeGuardLabel;
                            private boolean inBakeCopy;
                            private boolean inNonBakeGuard;

                            @Override
                            public void visitFieldInsn(
                                    final int opcode, final String owner, final String fName, final String fDesc) {
                                sawRenderModeC = opcode == Opcodes.GETSTATIC
                                        && AtlasInteractiveRenderTarget.RENDER_MODE_OWNER.equals(owner)
                                        && "c".equals(fName);
                            }

                            @Override
                            public void visitJumpInsn(final int opcode, final org.objectweb.asm.Label label) {
                                if (sawRenderModeC) {
                                    sawRenderModeC = false;
                                    if (opcode == Opcodes.IF_ACMPNE) {
                                        afterBakeCopyLabel = label;
                                        inBakeCopy = true;
                                    } else if (opcode == Opcodes.IF_ACMPEQ && afterNonBakeGuardLabel == null) {
                                        afterNonBakeGuardLabel = label;
                                        inNonBakeGuard = true;
                                    }
                                }
                            }

                            @Override
                            public void visitLabel(final org.objectweb.asm.Label label) {
                                if (label == afterBakeCopyLabel) {
                                    inBakeCopy = false;
                                }
                                if (label == afterNonBakeGuardLabel) {
                                    inNonBakeGuard = false;
                                }
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (referencesOverlaySlot(value)) {
                                    if (inBakeCopy) {
                                        sawOverlayInBakeCopy[0] = true;
                                    } else if (inNonBakeGuard) {
                                        sawOverlayInNonBakeGuard[0] = true;
                                    } else {
                                        sawOverlayOutsideGuard[0] = true;
                                    }
                                }
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                sawRenderModeC = false;
                                if (inBakeCopy
                                        && "jp/noids/graphics/g".equals(owner)
                                        && "a".equals(mName)
                                        && "(Ljava/awt/Graphics;Ljava/awt/Rectangle;Ljava/awt/image/BufferedImage;ZI)V"
                                                .equals(mDesc)) {
                                    sawBakeCopy[0] = true;
                                }
                                if (inNonBakeGuard
                                        && "jp/noids/graphics/a".equals(owner)
                                        && "(Ljava/awt/Shape;)V".equals(mDesc)) {
                                    if ("fill".equals(mName)) {
                                        sawFallbackFill[0] = true;
                                    } else if ("draw".equals(mName)) {
                                        sawFallbackDraw[0] = true;
                                    }
                                }
                            }
                        };
                    }
                },
                0);
        assertTrue(sawBakeCopy[0], version + ": f$c.c bake path must preserve direct g.a image bake");
        assertFalse(sawOverlayInBakeCopy[0], version + ": f$c.c bake path must not consult overlay cache");
        assertTrue(
                sawOverlayInNonBakeGuard[0],
                version + ": overlay cache must stay strictly inside mode != f$c.c branch");
        assertTrue(sawFallbackFill[0] && sawFallbackDraw[0], version + ": fallback fill/draw must remain intact");
        assertFalse(sawOverlayOutsideGuard[0], version + ": overlay cache must not leak past mode != f$c.c guard");
    }

    private static boolean referencesOverlaySlot(final Object value) {
        if (AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY.equals(value)) {
            return true;
        }
        if (value instanceof org.objectweb.asm.ConstantDynamic condy) {
            for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
                if (AtlasInteractiveRenderBridge.OVERLAY_RENDER_PROPERTY.equals(condy.getBootstrapMethodArgument(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertFailClosedRejections(
            final ClassLoader loader,
            final Path artifact,
            final List<byte[]> references,
            final AtlasInteractiveRenderTarget target,
            final ProtectionDomain domain)
            throws Exception {
        final AtlasInteractiveRenderTransformer transformer = new AtlasInteractiveRenderTransformer(
                loader,
                artifact,
                target,
                references.get(0),
                references.get(1),
                references.get(2),
                references.get(3),
                references.get(4),
                references.get(5));
        final String primaryOwner = target.targetOwners().get(0);
        final Class<?> primaryClass = Class.forName(primaryOwner.replace('/', '.'), false, loader);

        // Wrong classloader must fail closed without rewriting bytes.
        assertNull(transformer.transform(
                null, new URLClassLoader(new URL[0], loader), primaryOwner, primaryClass, domain, references.get(0)));

        // Null or mismatched CodeSource must reject transformation.
        assertNull(transformer.transform(null, loader, primaryOwner, primaryClass, null, references.get(0)));
        final ProtectionDomain wrongDomain = new ProtectionDomain(
                new CodeSource(Path.of("/tmp/wrong-cubism.jar").toUri().toURL(), (Certificate[]) null), null);
        assertNull(transformer.transform(null, loader, primaryOwner, primaryClass, wrongDomain, references.get(0)));

        // Mutating draw_exe method bytecode must reject transformation and record a failure message.
        final byte[] mutated = prependNoop(
                references.get(0),
                AtlasInteractiveRenderTarget.DRAW_EXE_METHOD,
                AtlasInteractiveRenderTarget.DRAW_EXE_DESCRIPTOR);
        assertNull(transformer.transform(null, loader, primaryOwner, primaryClass, domain, mutated));
        assertNotNull(transformer.failure());

        // Mutating setupEditLayer or setDrawDataShapes$cubism must also fail closed.
        final byte[] mutatedSetup = prependNoop(
                references.get(0),
                target.generation().editLayerShapeRebuildMethod(),
                target.generation().editLayerShapeRebuildDescriptor());
        assertNull(transformer.transform(null, loader, primaryOwner, primaryClass, domain, mutatedSetup));
        assertNotNull(transformer.failure());

        final byte[] mutatedSetter = prependNoop(
                references.get(0),
                target.generation().editLayerShapeSetterMethod(),
                target.generation().editLayerShapeSetterDescriptor());
        assertNull(transformer.transform(null, loader, primaryOwner, primaryClass, domain, mutatedSetter));
        assertNotNull(transformer.failure());
    }

    @Test
    void everyReviewedVersionResolvesTheRecordedGeneration() {
        final Map<String, String[]> expected = new LinkedHashMap<>();
        for (final String[] entry : RECORDED_GENERATIONS) {
            expected.put(entry[0], entry);
        }
        assertEquals(ReviewedHostArtifacts.all().size(), expected.size());
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final String[] entry = expected.get(version);
            assertNotNull(entry, "no recorded generation for " + version);
            final AtlasInteractiveRenderTarget target =
                    AtlasInteractiveRenderTarget.of(artifact).orElseThrow();
            final AtlasInteractiveRenderTarget.Generation generation = target.generation();
            assertEquals(entry[1], generation.canvasOwner(), version);
            assertEquals(entry[2], generation.unitPanelOwner(), version);
            assertEquals(entry[3], generation.cameraOwner(), version);
            assertEquals(entry[4], generation.scrollDragOwner(), version);
            assertEquals(entry[5], generation.inspectorSyncMethod(), version);
            assertEquals(entry[6], generation.inspectorTableSyncMethod(), version);
            assertEquals(entry[7], generation.inspectorIconTimerMethod(), version);
            assertEquals(entry[8], generation.wheelZoomMethod(), version);
            assertEquals(entry[9], generation.wheelZoomDescriptor(), version);
            assertEquals(entry[10], generation.cameraCanvasField(), version);
            assertEquals(entry[11], generation.cameraScrollField(), version);
            assertEquals(entry[12], generation.robotMoveMethod(), version);
            assertEquals(entry[13], generation.robotMoveDescriptor(), version);
            assertEquals("true".equals(entry[14]), generation.hiDpiRobotHelper(), version);
            assertEquals("true".equals(entry[15]), generation.staticOverlayColors(), version);
            assertEquals("setupEditLayer", generation.editLayerShapeRebuildMethod(), version);
            assertEquals("()V", generation.editLayerShapeRebuildDescriptor(), version);
            assertEquals("setDrawDataShapes$cubism", generation.editLayerShapeSetterMethod(), version);
            assertEquals("(Ljava/util/ArrayList;)V", generation.editLayerShapeSetterDescriptor(), version);
            assertEquals(6, target.targetOwners().size(), version);
        }
    }

    private static String[] row(final String... values) {
        return values;
    }

    /**
     * The reviewed generation the synthetic host models: the oldest for a legacy host, the newest
     * otherwise.
     */
    private static AtlasInteractiveRenderTarget.Generation generation(final boolean legacy) {
        return AtlasInteractiveRenderTarget.Generation.of(legacy ? "5.0.00" : "5.3.03");
    }

    private static AtlasInteractiveRenderTarget syntheticTarget(final boolean staticColors) {
        return new AtlasInteractiveRenderTarget(
                ReviewedHostArtifacts.CUBISM_5_3_05,
                ReviewedHostArtifacts.CUBISM_5_3_05_VERSION,
                generation(staticColors));
    }

    private static Map<String, byte[]> buildSyntheticHostClasses(final boolean legacyCamera) {
        final Map<String, byte[]> classes = new HashMap<>();
        final AtlasInteractiveRenderTarget.Generation generation = generation(legacyCamera);
        final String cameraOwner = generation.cameraOwner();
        final String canvasField = generation.cameraCanvasField();
        final String scrollField = generation.cameraScrollField();

        classes.put(
                AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER.replace('/', '.'), generateEditLayerBytes(legacyCamera));
        classes.put(AtlasInteractiveRenderTarget.LAYER_UPDATE_EVENT_OWNER.replace('/', '.'), generateEventBytes());
        classes.put(
                AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER.replace('/', '.'), generateViewportCanvasBytes());
        classes.put(cameraOwner.replace('/', '.'), generateCameraBytes(cameraOwner, canvasField, scrollField));

        if (!legacyCamera) {
            classes.put(AtlasInteractiveRenderTarget.COLOR_OWNER.replace('/', '.'), generateColorBytes());
            classes.put(
                    AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER.replace('/', '.'),
                    generateDataModelCompanionBytes());
            classes.put(AtlasInteractiveRenderTarget.DATA_MODEL_OWNER.replace('/', '.'), generateDataModelBytes());
        }
        return classes;
    }

    private static byte[] generateEditLayerBytes(final boolean legacy) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.EDIT_LAYER_OWNER,
                null,
                "java/lang/Object",
                null);
        cw.visitField(
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.DRAW_DATA_SHAPES_FIELD,
                AtlasInteractiveRenderTarget.ARRAY_LIST_DESCRIPTOR,
                null,
                null);
        if (!legacy) {
            cw.visitField(
                    Opcodes.ACC_PUBLIC,
                    AtlasInteractiveRenderTarget.TEX_RELOC_MODEL_FIELD,
                    AtlasInteractiveRenderTarget.TEX_RELOC_MODEL_DESCRIPTOR,
                    null,
                    null);
        }
        emitDefaultConstructor(cw, "java/lang/Object");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateEventBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.LAYER_UPDATE_EVENT_OWNER,
                null,
                "java/lang/Object",
                null);
        cw.visitField(
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.EVENT_DRAGGING_FIELD,
                AtlasInteractiveRenderTarget.BOOLEAN_DESCRIPTOR,
                null,
                null);
        emitDefaultConstructor(cw, "java/lang/Object");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateViewportCanvasBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER,
                null,
                "javax/swing/JPanel",
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "lastZoom", "D", null, null);
        cw.visitField(Opcodes.ACC_PUBLIC, "showingOverride", "Z", null, null);
        cw.visitField(Opcodes.ACC_PUBLIC, "onRepaint", "Ljava/lang/Runnable;", null, null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/JPanel", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.DCONST_1);
        init.visitFieldInsn(Opcodes.PUTFIELD, AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER, "lastZoom", "D");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor isShowing = cw.visitMethod(Opcodes.ACC_PUBLIC, "isShowing", "()Z", null, null);
        final org.objectweb.asm.Label superShowing = new org.objectweb.asm.Label();
        isShowing.visitCode();
        isShowing.visitVarInsn(Opcodes.ALOAD, 0);
        isShowing.visitFieldInsn(
                Opcodes.GETFIELD, AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER, "showingOverride", "Z");
        isShowing.visitJumpInsn(Opcodes.IFEQ, superShowing);
        isShowing.visitInsn(Opcodes.ICONST_1);
        isShowing.visitInsn(Opcodes.IRETURN);
        isShowing.visitLabel(superShowing);
        isShowing.visitVarInsn(Opcodes.ALOAD, 0);
        isShowing.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/JPanel", "isShowing", "()Z", false);
        isShowing.visitInsn(Opcodes.IRETURN);
        isShowing.visitMaxs(0, 0);
        isShowing.visitEnd();

        final MethodVisitor repaint = cw.visitMethod(Opcodes.ACC_PUBLIC, "repaint", "()V", null, null);
        final org.objectweb.asm.Label doneRepaint = new org.objectweb.asm.Label();
        repaint.visitCode();
        repaint.visitVarInsn(Opcodes.ALOAD, 0);
        repaint.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/JPanel", "repaint", "()V", false);
        repaint.visitVarInsn(Opcodes.ALOAD, 0);
        repaint.visitFieldInsn(
                Opcodes.GETFIELD,
                AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER,
                "onRepaint",
                "Ljava/lang/Runnable;");
        repaint.visitInsn(Opcodes.DUP);
        repaint.visitJumpInsn(Opcodes.IFNULL, doneRepaint);
        repaint.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
        repaint.visitInsn(Opcodes.RETURN);
        repaint.visitLabel(doneRepaint);
        repaint.visitInsn(Opcodes.POP);
        repaint.visitInsn(Opcodes.RETURN);
        repaint.visitMaxs(0, 0);
        repaint.visitEnd();

        final MethodVisitor zoom = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.VIEWPORT_SET_ZOOM_METHOD,
                AtlasInteractiveRenderTarget.VIEWPORT_SET_ZOOM_DESCRIPTOR,
                null,
                null);
        zoom.visitCode();
        zoom.visitVarInsn(Opcodes.ALOAD, 0);
        zoom.visitVarInsn(Opcodes.DLOAD, 2);
        zoom.visitFieldInsn(Opcodes.PUTFIELD, AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER, "lastZoom", "D");
        zoom.visitVarInsn(Opcodes.DLOAD, 2);
        zoom.visitInsn(Opcodes.DRETURN);
        zoom.visitMaxs(0, 0);
        zoom.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateCameraBytes(
            final String cameraOwner, final String canvasField, final String scrollField) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cameraOwner, null, "java/lang/Object", null);
        cw.visitField(
                Opcodes.ACC_PUBLIC,
                canvasField,
                "L" + AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER + ";",
                null,
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, scrollField, "Ljavax/swing/JScrollPane;", null, null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER);
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(
                Opcodes.INVOKESPECIAL, AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER, "<init>", "()V", false);
        init.visitFieldInsn(
                Opcodes.PUTFIELD,
                cameraOwner,
                canvasField,
                "L" + AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER + ";");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, "javax/swing/JScrollPane");
        init.visitInsn(Opcodes.DUP);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitFieldInsn(
                Opcodes.GETFIELD,
                cameraOwner,
                canvasField,
                "L" + AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER + ";");
        init.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "javax/swing/JScrollPane", "<init>", "(Ljava/awt/Component;)V", false);
        init.visitFieldInsn(Opcodes.PUTFIELD, cameraOwner, scrollField, "Ljavax/swing/JScrollPane;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getCanvas = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_GETTER_METHOD,
                AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_GETTER_DESCRIPTOR,
                null,
                null);
        getCanvas.visitCode();
        getCanvas.visitVarInsn(Opcodes.ALOAD, 0);
        getCanvas.visitFieldInsn(
                Opcodes.GETFIELD,
                cameraOwner,
                canvasField,
                "L" + AtlasInteractiveRenderTarget.VIEWPORT_CANVAS_OWNER + ";");
        getCanvas.visitInsn(Opcodes.ARETURN);
        getCanvas.visitMaxs(0, 0);
        getCanvas.visitEnd();

        final MethodVisitor getScroll = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.SCROLL_PANE_GETTER_METHOD,
                AtlasInteractiveRenderTarget.SCROLL_PANE_GETTER_DESCRIPTOR,
                null,
                null);
        getScroll.visitCode();
        getScroll.visitVarInsn(Opcodes.ALOAD, 0);
        getScroll.visitFieldInsn(Opcodes.GETFIELD, cameraOwner, scrollField, "Ljavax/swing/JScrollPane;");
        getScroll.visitInsn(Opcodes.ARETURN);
        getScroll.visitMaxs(0, 0);
        getScroll.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateColorBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.COLOR_OWNER,
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PRIVATE, "argb", "I", null, null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ILOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, AtlasInteractiveRenderTarget.COLOR_OWNER, "argb", "I");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getJColor =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getJColor", "()Ljava/awt/Color;", null, null);
        getJColor.visitCode();
        getJColor.visitTypeInsn(Opcodes.NEW, "java/awt/Color");
        getJColor.visitInsn(Opcodes.DUP);
        getJColor.visitVarInsn(Opcodes.ALOAD, 0);
        getJColor.visitFieldInsn(Opcodes.GETFIELD, AtlasInteractiveRenderTarget.COLOR_OWNER, "argb", "I");
        getJColor.visitInsn(Opcodes.ICONST_1);
        getJColor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/awt/Color", "<init>", "(IZ)V", false);
        getJColor.visitInsn(Opcodes.ARETURN);
        getJColor.visitMaxs(0, 0);
        getJColor.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateDataModelCompanionBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultConstructor(cw, "java/lang/Object");
        emitColorFactoryMethod(cw, "b", FILL_ARGB);
        emitColorFactoryMethod(cw, "c", STROKE_ARGB);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateDataModelBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AtlasInteractiveRenderTarget.DATA_MODEL_OWNER,
                null,
                "java/lang/Object",
                null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "a",
                "L" + AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER + ";",
                null,
                null);
        final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(Opcodes.NEW, AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER);
        clinit.visitInsn(Opcodes.DUP);
        clinit.visitMethodInsn(
                Opcodes.INVOKESPECIAL, AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER, "<init>", "()V", false);
        clinit.visitFieldInsn(
                Opcodes.PUTSTATIC,
                AtlasInteractiveRenderTarget.DATA_MODEL_OWNER,
                "a",
                "L" + AtlasInteractiveRenderTarget.DATA_MODEL_COMPANION_OWNER + ";");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        emitDefaultConstructor(cw, "java/lang/Object");
        emitColorFactoryMethod(cw, "i", FILL_ARGB);
        emitColorFactoryMethod(cw, "j", STROKE_ARGB);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitColorFactoryMethod(final ClassWriter cw, final String name, final int argb) {
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, name, "()L" + AtlasInteractiveRenderTarget.COLOR_OWNER + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, AtlasInteractiveRenderTarget.COLOR_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn(argb);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, AtlasInteractiveRenderTarget.COLOR_OWNER, "<init>", "(I)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitDefaultConstructor(final ClassWriter cw, final String superOwner) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superOwner, "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ArrayList<Path2D> buildTriangleGridShapes() {
        final ArrayList<Path2D> list = new ArrayList<>();
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int col = 0; col < GRID_COLS; col++) {
                final float x0 = col * TRI_SIZE;
                final float y0 = row * TRI_SIZE;
                final float x1 = x0 + TRI_SIZE;
                final float y1 = y0 + TRI_SIZE;
                final Path2D.Float triA = new Path2D.Float();
                triA.moveTo(x0, y0);
                triA.lineTo(x1, y0);
                triA.lineTo(x1, y1);
                triA.closePath();
                list.add(triA);

                final Path2D.Float triB = new Path2D.Float();
                triB.moveTo(x0, y0);
                triB.lineTo(x1, y1);
                triB.lineTo(x0, y1);
                triB.closePath();
                list.add(triB);
            }
        }
        return list;
    }

    private static void drawReferenceOverlay(
            final BufferedImage img, final ArrayList<Path2D> shapes, final AffineTransform tx) {
        final Graphics2D g = img.createGraphics();
        g.setComposite(AlphaComposite.SrcOver);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setStroke(new BasicStroke(1.0f));
        for (final Path2D path : shapes) {
            final java.awt.Shape world = tx.createTransformedShape(path);
            g.setColor(new Color(FILL_ARGB, true));
            g.fill(world);
            g.setColor(new Color(STROKE_ARGB, true));
            g.draw(world);
        }
        g.dispose();
    }

    private static int countOpaquePixels(final BufferedImage img) {
        int count = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) != 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertImagesSimilar(final BufferedImage expected, final BufferedImage actual) {
        int expectedNonZero = 0;
        int actualNonZero = 0;
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                if ((expected.getRGB(x, y) >>> 24) > 0) {
                    expectedNonZero++;
                }
                if ((actual.getRGB(x, y) >>> 24) > 0) {
                    actualNonZero++;
                }
            }
        }
        assertTrue(
                Math.abs(expectedNonZero - actualNonZero) <= expectedNonZero * 0.15d,
                "coverage mismatch expected=" + expectedNonZero + " actual=" + actualNonZero);
    }

    private static byte[] prependNoop(final byte[] bytes, final String methodName, final String methodDesc) {
        final ClassReader reader = new ClassReader(bytes);
        final ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor downstream =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!methodName.equals(name) || !methodDesc.equals(descriptor)) {
                            return downstream;
                        }
                        return new MethodVisitor(Opcodes.ASM9, downstream) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                super.visitInsn(MUTATION_OPCODE);
                            }
                        };
                    }
                },
                0);
        return writer.toByteArray();
    }

    private static Path locateArtifact(final String version) {
        final String configuredProp = System.getProperty(REF_DIR_PROPERTY);
        if (configuredProp != null && !configuredProp.isBlank()) {
            final Path p = Path.of(configuredProp).resolve(version).resolve(TEST_CUBISM_JAR);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        final String configuredEnv = System.getenv(REF_DIR_ENV);
        if (configuredEnv != null && !configuredEnv.isBlank()) {
            final Path p = Path.of(configuredEnv).resolve(version).resolve(TEST_CUBISM_JAR);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        final Path direct = LOCAL_ARTIFACTS_ROOT.resolve(version).resolve(TEST_CUBISM_JAR);
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        final Path proton = LOCAL_REFERENCE_ROOT.resolve(version).resolve(PROTON_CUBISM_JAR_REL);
        return Files.isRegularFile(proton) ? proton : null;
    }

    private static byte[] readClassBytes(final Path jarPath, final String owner) throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            final JarEntry entry = jar.getJarEntry(owner + TEST_CLASS_SUFFIX);
            assertNotNull(entry, "missing entry " + owner + TEST_CLASS_SUFFIX + " in " + jarPath);
            try (InputStream in = jar.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static void verifyMethodPresent(final Class<?> owner, final String name, final String descriptor)
            throws Exception {
        final org.objectweb.asm.Type[] argTypes = org.objectweb.asm.Type.getArgumentTypes(descriptor);
        final Class<?>[] params = new Class<?>[argTypes.length];
        for (int i = 0; i < argTypes.length; i++) {
            params[i] = toClass(argTypes[i], owner.getClassLoader());
        }
        assertNotNull(owner.getDeclaredMethod(name, params), owner.getName() + "#" + name + descriptor);
    }

    private static void verifyFieldPresent(final Class<?> owner, final String name, final String descriptor)
            throws Exception {
        final Field field = owner.getDeclaredField(name);
        assertEquals(descriptor, org.objectweb.asm.Type.getDescriptor(field.getType()));
    }

    private static Class<?> toClass(final org.objectweb.asm.Type type, final ClassLoader loader)
            throws ClassNotFoundException {
        return switch (type.getSort()) {
            case org.objectweb.asm.Type.BOOLEAN -> boolean.class;
            case org.objectweb.asm.Type.BYTE -> byte.class;
            case org.objectweb.asm.Type.CHAR -> char.class;
            case org.objectweb.asm.Type.SHORT -> short.class;
            case org.objectweb.asm.Type.INT -> int.class;
            case org.objectweb.asm.Type.FLOAT -> float.class;
            case org.objectweb.asm.Type.LONG -> long.class;
            case org.objectweb.asm.Type.DOUBLE -> double.class;
            case org.objectweb.asm.Type.VOID -> void.class;
            case org.objectweb.asm.Type.ARRAY ->
                Class.forName(type.getDescriptor().replace('/', '.'), false, loader);
            default -> Class.forName(type.getClassName(), false, loader);
        };
    }

    private static ProtectionDomain domain(final Path jar) throws Exception {
        return new ProtectionDomain(new CodeSource(jar.toUri().toURL(), (Certificate[]) null), null);
    }

    private static void setField(final Object target, final String name, final Object value) throws Exception {
        final Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Object getField(final Object target, final String name) throws Exception {
        final Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void restoreProperty(final String key, final String prior) {
        if (prior == null) {
            System.getProperties().remove(key);
        } else {
            System.getProperties().put(key, prior);
        }
    }

    private static final class ShowableScrollPane extends JScrollPane {
        private boolean showingState;

        private void setShowingState(final boolean showingState) {
            this.showingState = showingState;
        }

        @Override
        public boolean isShowing() {
            return showingState;
        }

        private void fireShowingChanged() {
            final HierarchyEvent event = new HierarchyEvent(
                    this, HierarchyEvent.HIERARCHY_CHANGED, this, null, HierarchyEvent.SHOWING_CHANGED);
            for (final java.awt.event.HierarchyListener l : getHierarchyListeners()) {
                l.hierarchyChanged(event);
            }
        }
    }

    private static final class InMemoryDefiningLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        private InMemoryDefiningLoader(final ClassLoader parent, final Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (classes.containsKey(name)) {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        loaded = findClass(name);
                    }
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
            final byte[] bytes = classes.get(name);
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            throw new ClassNotFoundException(name);
        }
    }
}
