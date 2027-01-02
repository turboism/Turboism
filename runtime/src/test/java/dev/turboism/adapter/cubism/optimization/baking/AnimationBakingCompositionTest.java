package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationAnimationHostNames;
import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTarget;
import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTransformer;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies deterministic bytecode composition of {@link EditDragResponsivenessTransformer},
 * {@link AnimationAccelerationTransformer}, and {@link AnimationBakingTransformer} in manifest
 * order across all four shared host classes, independent weaving, runtime execution order, and
 * fail-closed rejection on tampered or out-of-order bytecode.
 */
@ExtendWith(SyntheticReferenceShapeExtension.class)
final class AnimationBakingCompositionTest {

    private static final String HEADER_OWNER = AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER;
    private static final String GRAPH_OWNER = AnimationBakingTarget.GRAPH_EDITOR_OWNER;
    private static final String DISPLAY_OWNER = AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER;
    private static final String GROUP_OWNER = AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER;

    private static final Handle STRING_CONCAT_BSM = new Handle(
            Opcodes.H_INVOKESTATIC,
            "java/lang/invoke/StringConcatFactory",
            "makeConcatWithConstants",
            MethodType.methodType(
                            java.lang.invoke.CallSite.class,
                            java.lang.invoke.MethodHandles.Lookup.class,
                            String.class,
                            MethodType.class,
                            String.class,
                            Object[].class)
                    .toMethodDescriptorString(),
            false);

    @TempDir
    Path tempDir;

    @AfterEach
    void tearDown() {
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void allThreeTransformersComposeInManifestOrderAcrossAllReviewedVersions() throws Exception {
        final Path fakeArtifact = createFakeArtifact("cubism-composed.jar");
        final ProtectionDomain domain = domainFor(fakeArtifact);
        int testedVersions = 0;

        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final var dragOpt = EditDragResponsivenessTarget.forReviewedVersion(version);
            final var animOpt = AnimationAccelerationTarget.forReviewedVersion(version);
            final var bakingOpt = AnimationBakingTarget.forReviewedVersion(version);
            if (dragOpt.isEmpty() || animOpt.isEmpty() || bakingOpt.isEmpty()) {
                continue;
            }
            testedVersions++;

            final EditDragResponsivenessTarget dragTarget = dragOpt.get();
            final AnimationAccelerationTarget animTarget = animOpt.get();
            final AnimationBakingTarget bakingTarget = bakingOpt.get();

            final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
            final Map<String, byte[]> official = buildSyntheticOfficialClasses(animTarget, bakingTarget);

            final EditDragResponsivenessTransformer drag = new EditDragResponsivenessTransformer(
                    loader, fakeArtifact, subset(official, dragTarget.targetClasses()), dragTarget);
            final AnimationAccelerationTransformer anim = new AnimationAccelerationTransformer(
                    loader, fakeArtifact, subset(official, animTarget.rewrittenOwners()), animTarget);
            final Map<String, byte[]> bakingRefs = subset(official, bakingTarget.rewrittenOwners());
            final AnimationBakingTransformer baking = new AnimationBakingTransformer(
                    loader, fakeArtifact, bakingRefs, bakingTarget, composedShapesFor(bakingRefs, bakingTarget));

            // 1. Upstream: EditDragResponsivenessTransformer weaves GLJPanelWrapper$c on official bytes.
            final byte[] composedDisplay =
                    drag.transform(null, loader, DISPLAY_OWNER, null, domain, official.get(DISPLAY_OWNER));
            assertNotNull(composedDisplay, "drag transformer must weave GLJPanelWrapper$c for " + version);
            assertNull(drag.failure(), "drag transformer failure for " + version);
            assertEquals(1, drag.matchesFor(DISPLAY_OWNER));

            // 2. Upstream: AnimationAccelerationTransformer weaves HeaderRowEditPanel, GraphEditor, and
            // CMvTrack_Group_Instance on official bytes.
            final byte[] composedHeader =
                    anim.transform(null, loader, HEADER_OWNER, null, domain, official.get(HEADER_OWNER));
            final byte[] composedGraph =
                    anim.transform(null, loader, GRAPH_OWNER, null, domain, official.get(GRAPH_OWNER));
            final byte[] composedGroup =
                    anim.transform(null, loader, GROUP_OWNER, null, domain, official.get(GROUP_OWNER));
            assertNotNull(composedHeader, "anim transformer must weave HeaderRowEditPanel for " + version);
            assertNotNull(composedGraph, "anim transformer must weave GraphEditor for " + version);
            assertNotNull(composedGroup, "anim transformer must weave CMvTrack_Group_Instance for " + version);
            assertNull(anim.failure(), "anim transformer failure for " + version);
            assertEquals(1, anim.matchesFor(HEADER_OWNER));
            assertEquals(1, anim.matchesFor(GRAPH_OWNER));
            assertEquals(1, anim.matchesFor(GROUP_OWNER));

            // 3. Downstream: AnimationBakingTransformer weaves all 5 verified owners — receiving upstream composed
            // bytes for the 4 shared classes and official bytes for the baking-only command dispatcher.
            final Map<String, byte[]> bakingInput = new LinkedHashMap<>();
            for (final String owner : bakingTarget.rewrittenOwners()) {
                bakingInput.put(owner, official.get(owner));
            }
            bakingInput.put(DISPLAY_OWNER, composedDisplay);
            bakingInput.put(HEADER_OWNER, composedHeader);
            bakingInput.put(GRAPH_OWNER, composedGraph);
            bakingInput.put(GROUP_OWNER, composedGroup);

            for (final Map.Entry<String, byte[]> entry : bakingInput.entrySet()) {
                final byte[] doublyWoven =
                        baking.transform(null, loader, entry.getKey(), null, domain, entry.getValue());
                assertNotNull(
                        doublyWoven,
                        "baking transformer must compose on " + entry.getKey() + " for " + version + " (diagnostic="
                                + baking.diagnostic() + ")");
                assertEquals(1, baking.matchesFor(entry.getKey()), "match count for " + entry.getKey());
            }

            assertNull(baking.failure(), "baking transformer must record no failure for " + version);
            assertEquals(AnimationBakingTransformer.Outcome.PATCHED, baking.outcome());
            assertEquals(8, baking.transformedClasses());
            assertEquals(11, baking.expectedTotalSites());
            assertEquals(baking.expectedTotalSites(), baking.transformedSites());
        }

        assertTrue(testedVersions >= 3, "expected to test multiple reviewed Cubism versions, tested=" + testedVersions);
    }

    @Test
    void independentWeavingWorksForBakingAloneAndUpstreamAlone() throws Exception {
        final String version = "5.3.03";
        final EditDragResponsivenessTarget dragTarget =
                EditDragResponsivenessTarget.forReviewedVersion(version).orElseThrow();
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(version).orElseThrow();
        final AnimationBakingTarget bakingTarget =
                AnimationBakingTarget.forReviewedVersion(version).orElseThrow();

        final Path fakeArtifact = createFakeArtifact("cubism-independent.jar");
        final ProtectionDomain domain = domainFor(fakeArtifact);
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final Map<String, byte[]> official = buildSyntheticOfficialClasses(animTarget, bakingTarget);

        // Case A: AnimationBakingTransformer alone against unmodified official bytes.
        final AnimationBakingTransformer bakingOnly = new AnimationBakingTransformer(
                loader, fakeArtifact, subset(official, bakingTarget.rewrittenOwners()), bakingTarget);
        for (final String owner : bakingTarget.rewrittenOwners()) {
            assertNotNull(
                    bakingOnly.transform(null, loader, owner, null, domain, official.get(owner)),
                    "baking-only must weave official " + owner);
            assertEquals(1, bakingOnly.matchesFor(owner));
        }
        assertNull(bakingOnly.failure());
        assertEquals(8, bakingOnly.transformedClasses());
        assertEquals(11, bakingOnly.expectedTotalSites());
        assertEquals(bakingOnly.expectedTotalSites(), bakingOnly.transformedSites());

        // Case B: Upstream transformers alone against unmodified official bytes.
        final EditDragResponsivenessTransformer dragOnly = new EditDragResponsivenessTransformer(
                loader, fakeArtifact, subset(official, dragTarget.targetClasses()), dragTarget);
        final AnimationAccelerationTransformer animOnly = new AnimationAccelerationTransformer(
                loader, fakeArtifact, subset(official, animTarget.rewrittenOwners()), animTarget);
        assertNotNull(dragOnly.transform(null, loader, DISPLAY_OWNER, null, domain, official.get(DISPLAY_OWNER)));
        assertNotNull(animOnly.transform(null, loader, HEADER_OWNER, null, domain, official.get(HEADER_OWNER)));
        assertNotNull(animOnly.transform(null, loader, GRAPH_OWNER, null, domain, official.get(GRAPH_OWNER)));
        assertNotNull(animOnly.transform(null, loader, GROUP_OWNER, null, domain, official.get(GROUP_OWNER)));
        assertNull(dragOnly.failure());
        assertNull(animOnly.failure());
    }

    @Test
    void allFiveVerifiedOwnersExpectRewritesWithSixTotalSites() throws Exception {
        final String version = "5.3.04";
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(version).orElseThrow();
        final AnimationBakingTarget bakingTarget =
                AnimationBakingTarget.forReviewedVersion(version).orElseThrow();

        final Path fakeArtifact = createFakeArtifact("cubism-real-shape.jar");
        final ProtectionDomain domain = domainFor(fakeArtifact);
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final Map<String, byte[]> official = buildSyntheticOfficialClasses(animTarget, bakingTarget);

        final AnimationBakingTransformer baking = new AnimationBakingTransformer(
                loader, fakeArtifact, subset(official, bakingTarget.rewrittenOwners()), bakingTarget);
        assertEquals(8, bakingTarget.rewrittenOwners().size());
        assertEquals(11, baking.expectedTotalSites());

        for (final String owner : bakingTarget.rewrittenOwners()) {
            assertTrue(baking.expectsRewriteFor(owner), "expected rewrite for verified owner " + owner);
            assertNotNull(baking.transform(null, loader, owner, null, domain, official.get(owner)), owner);
            assertEquals(1, baking.matchesFor(owner), owner);
        }
        assertNull(baking.failure());
        assertEquals(8, baking.transformedClasses());
        assertEquals(baking.expectedTotalSites(), baking.transformedSites());
    }

    @Test
    void composedUiMethodsExecuteBakingRepaintSuppressionFirstAtRuntime() throws Exception {
        final String version = "5.3.03";
        final EditDragResponsivenessTarget dragTarget =
                EditDragResponsivenessTarget.forReviewedVersion(version).orElseThrow();
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(version).orElseThrow();
        final AnimationBakingTarget bakingTarget =
                AnimationBakingTarget.forReviewedVersion(version).orElseThrow();

        final Path fakeArtifact = createFakeArtifact("cubism-runtime.jar");
        final ProtectionDomain domain = domainFor(fakeArtifact);
        final Map<String, byte[]> official = buildSyntheticOfficialClasses(animTarget, bakingTarget);
        final ByteArrayLoader loader = new ByteArrayLoader(getClass().getClassLoader());

        final EditDragResponsivenessTransformer drag = new EditDragResponsivenessTransformer(
                loader, fakeArtifact, subset(official, dragTarget.targetClasses()), dragTarget);
        final AnimationAccelerationTransformer anim = new AnimationAccelerationTransformer(
                loader, fakeArtifact, subset(official, animTarget.rewrittenOwners()), animTarget);
        final Map<String, byte[]> bakingRefs = subset(official, bakingTarget.rewrittenOwners());
        final AnimationBakingTransformer baking = new AnimationBakingTransformer(
                loader, fakeArtifact, bakingRefs, bakingTarget, composedShapesFor(bakingRefs, bakingTarget));

        final byte[] doublyWovenDisplay = baking.transform(
                null,
                loader,
                DISPLAY_OWNER,
                null,
                domain,
                drag.transform(null, loader, DISPLAY_OWNER, null, domain, official.get(DISPLAY_OWNER)));
        final byte[] doublyWovenHeader = baking.transform(
                null,
                loader,
                HEADER_OWNER,
                null,
                domain,
                anim.transform(null, loader, HEADER_OWNER, null, domain, official.get(HEADER_OWNER)));
        final byte[] doublyWovenGraph = baking.transform(
                null,
                loader,
                GRAPH_OWNER,
                null,
                domain,
                anim.transform(null, loader, GRAPH_OWNER, null, domain, official.get(GRAPH_OWNER)));

        assertNotNull(doublyWovenDisplay);
        assertNotNull(doublyWovenHeader);
        assertNotNull(doublyWovenGraph);

        // Define helper stub classes needed by the composed methods at runtime.
        loader.register(
                EditDragResponsivenessTarget.CANVAS_WIDGET_OWNER,
                buildSimpleClass(EditDragResponsivenessTarget.CANVAS_WIDGET_OWNER));
        loader.register("com/jogamp/opengl/GLAutoDrawable", buildSimpleInterface("com/jogamp/opengl/GLAutoDrawable"));
        loader.register("com/live2d/ui/g", buildSimpleInterface("com/live2d/ui/g"));
        loader.register(
                AnimationAccelerationTarget.MUTABLE_SEQUENCE_OWNER,
                buildSimpleClass(AnimationAccelerationTarget.MUTABLE_SEQUENCE_OWNER));
        loader.register(
                AnimationAccelerationTarget.CCOLOR_OWNER, buildSimpleClass(AnimationAccelerationTarget.CCOLOR_OWNER));
        loader.register(
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                official.get(AnimationAccelerationTarget.MOVIE_INFO_OWNER));
        loader.register(DISPLAY_OWNER, doublyWovenDisplay);
        loader.register(HEADER_OWNER, doublyWovenHeader);
        loader.register(GRAPH_OWNER, doublyWovenGraph);

        final Class<?> displayClass = loader.loadClass(DISPLAY_OWNER.replace('/', '.'));
        final Class<?> headerClass = loader.loadClass(HEADER_OWNER.replace('/', '.'));
        final Class<?> graphClass = loader.loadClass(GRAPH_OWNER.replace('/', '.'));
        final Class<?> uiGraphicsClass = loader.loadClass("com.live2d.ui.g");

        final Object displayObj = displayClass.getDeclaredConstructor().newInstance();
        final Object headerObj = headerClass.getDeclaredConstructor().newInstance();
        final Object graphObj = graphClass.getDeclaredConstructor().newInstance();

        final Method displayMethod =
                displayClass.getDeclaredMethod("display", loader.loadClass("com.jogamp.opengl.GLAutoDrawable"));
        final Method headerPaint = headerClass.getDeclaredMethod("paint_exe", uiGraphicsClass);
        final Method graphPaint = graphClass.getDeclaredMethod("paint_exe", uiGraphicsClass);

        AnimationBakingBridge.publish(true);
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(this, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            // During active baking, baking's guard runs at method entry before upstream drag/paint logic.
            displayMethod.invoke(displayObj, new Object[] {null});
            headerPaint.invoke(headerObj, new Object[] {null});
            graphPaint.invoke(graphObj, new Object[] {null});

            assertEquals(0, displayClass.getField("bodyCalls").getInt(displayObj));
            assertEquals(0, headerClass.getField("bodyCalls").getInt(headerObj));
            assertEquals(0, graphClass.getField("bodyCalls").getInt(graphObj));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        // After baking exits, all three composed methods execute their bodies normally.
        displayMethod.invoke(displayObj, new Object[] {null});
        headerPaint.invoke(headerObj, new Object[] {null});
        graphPaint.invoke(graphObj, new Object[] {null});

        assertEquals(1, displayClass.getField("bodyCalls").getInt(displayObj));
        assertEquals(1, headerClass.getField("bodyCalls").getInt(headerObj));
        assertEquals(1, graphClass.getField("bodyCalls").getInt(graphObj));
    }

    @Test
    void failClosedOnTamperedBytesWrongLoaderWrongCodeSourceAndReversedOrder() throws Exception {
        final String version = "5.3.03";
        final EditDragResponsivenessTarget dragTarget =
                EditDragResponsivenessTarget.forReviewedVersion(version).orElseThrow();
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(version).orElseThrow();
        final AnimationBakingTarget bakingTarget =
                AnimationBakingTarget.forReviewedVersion(version).orElseThrow();

        final Path fakeArtifact = createFakeArtifact("cubism-failclosed.jar");
        final Path wrongArtifact = createFakeArtifact("cubism-wrong.jar");
        final ProtectionDomain domain = domainFor(fakeArtifact);
        final ProtectionDomain wrongDomain = domainFor(wrongArtifact);
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final ClassLoader wrongLoader = new ClassLoader(getClass().getClassLoader()) {};
        final Map<String, byte[]> official = buildSyntheticOfficialClasses(animTarget, bakingTarget);

        final Map<String, byte[]> bakingRefs = subset(official, bakingTarget.rewrittenOwners());
        final AnimationBakingTransformer baking = new AnimationBakingTransformer(
                loader, fakeArtifact, bakingRefs, bakingTarget, composedShapesFor(bakingRefs, bakingTarget));

        // Tampered HeaderRowEditPanel matches neither official nor composed shape.
        final byte[] tamperedHeader = buildTamperedHeaderPanel();
        assertNull(baking.transform(null, loader, HEADER_OWNER, null, domain, tamperedHeader));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, baking.outcome());
        assertNotNull(baking.failure());

        // Wrong loader rejected.
        final AnimationBakingTransformer bakingLoaderCheck = new AnimationBakingTransformer(
                loader, fakeArtifact, subset(official, bakingTarget.rewrittenOwners()), bakingTarget);
        assertNull(
                bakingLoaderCheck.transform(null, wrongLoader, HEADER_OWNER, null, domain, official.get(HEADER_OWNER)));
        assertEquals(AnimationBakingTransformer.Outcome.SOURCE_REJECTED, bakingLoaderCheck.outcome());
        assertNotNull(bakingLoaderCheck.failure());

        // Wrong code source rejected.
        final AnimationBakingTransformer bakingSourceCheck = new AnimationBakingTransformer(
                loader, fakeArtifact, subset(official, bakingTarget.rewrittenOwners()), bakingTarget);
        assertNull(
                bakingSourceCheck.transform(null, loader, HEADER_OWNER, null, wrongDomain, official.get(HEADER_OWNER)));
        assertEquals(AnimationBakingTransformer.Outcome.SOURCE_REJECTED, bakingSourceCheck.outcome());
        assertNotNull(bakingSourceCheck.failure());

        // Reversed order: if baking ran BEFORE drag or animation acceleration, upstream transformers
        // remain decoupled and fail closed on baking-modified bytes.
        final AnimationBakingTransformer bakingFirst = new AnimationBakingTransformer(
                loader, fakeArtifact, subset(official, bakingTarget.rewrittenOwners()), bakingTarget);
        final byte[] bakingWovenDisplay =
                bakingFirst.transform(null, loader, DISPLAY_OWNER, null, domain, official.get(DISPLAY_OWNER));
        final byte[] bakingWovenHeader =
                bakingFirst.transform(null, loader, HEADER_OWNER, null, domain, official.get(HEADER_OWNER));
        assertNotNull(bakingWovenDisplay);
        assertNotNull(bakingWovenHeader);

        final EditDragResponsivenessTransformer dragAfter = new EditDragResponsivenessTransformer(
                loader, fakeArtifact, subset(official, dragTarget.targetClasses()), dragTarget);
        assertNull(dragAfter.transform(null, loader, DISPLAY_OWNER, null, domain, bakingWovenDisplay));
        assertNotNull(dragAfter.failure(), "upstream drag transformer must fail closed on baking-mutated bytes");

        final AnimationAccelerationTransformer animAfter = new AnimationAccelerationTransformer(
                loader, fakeArtifact, subset(official, animTarget.rewrittenOwners()), animTarget);
        assertNull(animAfter.transform(null, loader, HEADER_OWNER, null, domain, bakingWovenHeader));
        assertNotNull(animAfter.failure(), "upstream animation transformer must fail closed on baking-mutated bytes");
    }

    private Path createFakeArtifact(final String name) throws Exception {
        final Path jar = tempDir.resolve(name);
        Files.write(jar, new byte[] {0x50, 0x4B, 0x05, 0x06});
        return jar;
    }

    private static ProtectionDomain domainFor(final Path jar) throws Exception {
        return new ProtectionDomain(new CodeSource(jar.toUri().toURL(), (Certificate[]) null), null);
    }

    private static Map<AnimationBakingTransformer.MethodKey, List<String>> composedShapesFor(
            final Map<String, byte[]> references, final AnimationBakingTarget target) {
        final Map<AnimationBakingTransformer.MethodKey, List<String>> composed = new LinkedHashMap<>();
        final List<String> composedDisplay = EditDragResponsivenessTransformer.composedCanvasDisplayShape(
                references.get(AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER));
        if (composedDisplay != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER,
                            EditDragResponsivenessTarget.DISPLAY_METHOD,
                            EditDragResponsivenessTarget.DISPLAY_DESCRIPTOR),
                    composedDisplay);
        }
        final List<String> composedHeader = AnimationAccelerationTransformer.composedHeaderPaintShape(
                references.get(AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER));
        if (composedHeader != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER,
                            AnimationAccelerationTarget.paintExeMethod(),
                            AnimationAccelerationTarget.paintExeDescriptor()),
                    composedHeader);
        }
        final List<String> composedGraph = AnimationAccelerationTransformer.composedGraphPaintShape(
                references.get(AnimationBakingTarget.GRAPH_EDITOR_OWNER));
        if (composedGraph != null) {
            composed.put(
                    new AnimationBakingTransformer.MethodKey(
                            AnimationBakingTarget.GRAPH_EDITOR_OWNER,
                            AnimationAccelerationTarget.paintExeMethod(),
                            AnimationAccelerationTarget.paintExeDescriptor()),
                    composedGraph);
        }
        final AnimationAccelerationTarget animTarget =
                AnimationAccelerationTarget.forReviewedVersion(target.version()).orElse(null);
        if (animTarget != null) {
            final List<String> composedGroup = AnimationAccelerationTransformer.composedGroupForFaShape(
                    references.get(AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER), animTarget);
            if (composedGroup != null) {
                composed.put(
                        new AnimationBakingTransformer.MethodKey(
                                AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER,
                                AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                                animTarget.updateTrackInstanceForFaDescriptor()),
                        composedGroup);
            }
        }
        return Map.copyOf(composed);
    }

    private static Map<String, byte[]> subset(final Map<String, byte[]> all, final List<String> owners) {
        final Map<String, byte[]> map = new LinkedHashMap<>();
        for (final String owner : owners) {
            final byte[] bytes = all.get(owner);
            assertNotNull(bytes, "missing synthetic class bytes for " + owner);
            map.put(owner, bytes);
        }
        return map;
    }

    private static Map<String, byte[]> buildSyntheticOfficialClasses(
            final AnimationAccelerationTarget animTarget, final AnimationBakingTarget bakingTarget) {
        final Map<String, byte[]> classes = new LinkedHashMap<>();

        // Shared 1: GLJPanelWrapper$c (EditDragResponsiveness + AnimationBaking)
        classes.put(DISPLAY_OWNER, buildDisplayOwner(bakingTarget.viewportDisplayMethod()));
        // Shared 2: HeaderRowEditPanel (AnimationAcceleration + AnimationBaking)
        classes.put(HEADER_OWNER, buildHeaderPanel());
        // Shared 3: GraphEditor (AnimationAcceleration + AnimationBaking)
        classes.put(GRAPH_OWNER, buildGraphEditor());
        // Shared 4: CMvTrack_Group_Instance (AnimationAcceleration + AnimationBaking)
        classes.put(GROUP_OWNER, buildTrackGroupInstance(animTarget));

        // Baking-only owners (4)
        classes.put(
                AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER,
                buildAppCtrlCommands(bakingTarget.bakePhysicsMethod(), bakingTarget.bakeMotionSyncMethod()));
        classes.put(AnimationBakingTarget.PARAMETER_EFFECT_OWNER, buildParameterEffect());
        classes.put(AnimationBakingTarget.EFFECT_MANAGER_OWNER, buildEffectManager());
        classes.put(AnimationBakingTarget.PARAMETER_SET_OWNER, buildParameterSet());

        // EditDragResponsiveness non-shared owners (6)
        classes.put(EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER, buildMouseListener());
        classes.put(EditDragResponsivenessTarget.WIDGET_OWNER, buildWidget());
        classes.put(
                EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER,
                buildSimpleVoidMethodClass(
                        EditDragResponsivenessTarget.INSPECTOR_VIEW_CTRL_OWNER,
                        EditDragResponsivenessTarget.UPDATE_METHOD,
                        EditDragResponsivenessTarget.UPDATE_DELAY_DESCRIPTOR));
        classes.put(
                EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER,
                buildSimpleVoidMethodClass(
                        EditDragResponsivenessTarget.INSPECTOR_INTERNAL_OWNER,
                        EditDragResponsivenessTarget.INSPECTOR_INTERNAL_METHOD,
                        EditDragResponsivenessTarget.INSPECTOR_APPLY_DESCRIPTOR));
        classes.put(
                EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER,
                buildSimpleVoidMethodClass(
                        EditDragResponsivenessTarget.DEFORMER_SELECTOR_OWNER,
                        EditDragResponsivenessTarget.UPDATE_WIDGET_METHOD,
                        EditDragResponsivenessTarget.VOID_DESCRIPTOR));
        classes.put(
                EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER,
                buildSimpleVoidMethodClass(
                        EditDragResponsivenessTarget.DEFORMER_VIEW_CTRL_OWNER,
                        EditDragResponsivenessTarget.UPDATE_METHOD,
                        EditDragResponsivenessTarget.UPDATE_DEFORMER_DESCRIPTOR));

        // AnimationAcceleration non-shared owners (2)
        classes.put(AnimationAccelerationTarget.MOVIE_INFO_OWNER, buildMovieInfo());
        classes.put(animTarget.timelineUtilsOwner(), buildTimelineUtils(animTarget));

        return classes;
    }

    private static byte[] buildDisplayOwner(final String displayMethod) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, DISPLAY_OWNER, null, "java/lang/Object", null);
        cw.visitField(
                Opcodes.ACC_PUBLIC,
                EditDragResponsivenessTarget.DISPLAY_CANVAS_FIELD,
                EditDragResponsivenessTarget.DISPLAY_CANVAS_FIELD_DESCRIPTOR,
                null,
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "bodyCalls", "I", null, null);
        emitDefaultCtor(cw);

        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, displayMethod, EditDragResponsivenessTarget.DISPLAY_DESCRIPTOR, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETFIELD, DISPLAY_OWNER, "bodyCalls", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTFIELD, DISPLAY_OWNER, "bodyCalls", "I");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildHeaderPanel() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HEADER_OWNER, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "bodyCalls", "I", null, null);
        emitDefaultCtor(cw);

        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.PAINT_EXE_METHOD,
                AnimationAccelerationTarget.paintExeDescriptor(),
                null,
                null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETFIELD, HEADER_OWNER, "bodyCalls", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTFIELD, HEADER_OWNER, "bodyCalls", "I");
        // Emit the ruler frame concat sequence that AnimationAccelerationTransformer rewrites.
        mv.visitTypeInsn(Opcodes.NEW, AnimationAccelerationTarget.MOVIE_INFO_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, AnimationAccelerationTarget.MOVIE_INFO_OWNER, "<init>", "()V", false);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.MOVIE_INFO_OWNER, "getDisplayFrame", "(I)I", false);
        mv.visitInvokeDynamicInsn("makeConcatWithConstants", "(I)Ljava/lang/String;", STRING_CONCAT_BSM, "\u0001");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildTamperedHeaderPanel() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HEADER_OWNER, null, "java/lang/Object", null);
        emitDefaultCtor(cw);
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.PAINT_EXE_METHOD,
                AnimationAccelerationTarget.paintExeDescriptor(),
                null,
                null);
        mv.visitCode();
        mv.visitLdcInsn("tampered");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildGraphEditor() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, GRAPH_OWNER, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "bodyCalls", "I", null, null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "color_BezierHandle",
                "L" + AnimationAccelerationTarget.CCOLOR_OWNER + ";",
                null,
                null);
        emitDefaultCtor(cw);

        // paint_exe(g)V with a DecimalFormat.format(double) call for AnimationAccelerationTransformer.
        final MethodVisitor paint = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.PAINT_EXE_METHOD,
                AnimationAccelerationTarget.paintExeDescriptor(),
                null,
                null);
        paint.visitCode();
        paint.visitVarInsn(Opcodes.ALOAD, 0);
        paint.visitInsn(Opcodes.DUP);
        paint.visitFieldInsn(Opcodes.GETFIELD, GRAPH_OWNER, "bodyCalls", "I");
        paint.visitInsn(Opcodes.ICONST_1);
        paint.visitInsn(Opcodes.IADD);
        paint.visitFieldInsn(Opcodes.PUTFIELD, GRAPH_OWNER, "bodyCalls", "I");
        paint.visitTypeInsn(Opcodes.NEW, "java/text/DecimalFormat");
        paint.visitInsn(Opcodes.DUP);
        paint.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/text/DecimalFormat", "<init>", "()V", false);
        paint.visitInsn(Opcodes.DCONST_0);
        paint.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/text/DecimalFormat", "format", "(D)Ljava/lang/String;", false);
        paint.visitInsn(Opcodes.POP);
        paint.visitInsn(Opcodes.RETURN);
        paint.visitMaxs(0, 0);
        paint.visitEnd();

        // drawCurve matching AnimationAccelerationTransformer's detector and GraphDrawCurveMethodVisitor.
        final MethodVisitor draw = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AnimationAccelerationTarget.drawCurveMethod(),
                AnimationAccelerationTarget.drawCurveDescriptor(),
                null,
                null);
        draw.visitCode();
        // Initialize local slots read by AnimationMethodEmitters.emitGraphCurveCulledFastPath.
        for (int loc = 4; loc <= 7; loc++) {
            draw.visitInsn(Opcodes.ACONST_NULL);
            draw.visitVarInsn(Opcodes.ASTORE, loc);
        }
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitVarInsn(Opcodes.ISTORE, 8);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitVarInsn(Opcodes.ASTORE, 9);
        draw.visitInsn(Opcodes.FCONST_0);
        draw.visitVarInsn(Opcodes.FSTORE, 10);
        for (int loc = 11; loc <= 28; loc++) {
            if (loc == 22) {
                draw.visitInsn(Opcodes.ICONST_0);
                draw.visitVarInsn(Opcodes.ISTORE, loc);
            } else {
                draw.visitInsn(Opcodes.ACONST_NULL);
                draw.visitVarInsn(Opcodes.ASTORE, loc);
            }
        }
        // Color helper references for detectGraphDrawCurveShape.
        final String pointColorDesc = TargetClassTable.baselineValue(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "getPointColorDescriptor");
        final String textColorDesc = TargetClassTable.baselineValue(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "getPointTextColorDescriptor");
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitMethodInsn(Opcodes.INVOKESTATIC, GRAPH_OWNER, "drawCurve$getPointColor", pointColorDesc, false);
        draw.visitInsn(Opcodes.POP);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitMethodInsn(Opcodes.INVOKESTATIC, GRAPH_OWNER, "drawCurve$getPointTextColor", textColorDesc, false);
        draw.visitInsn(Opcodes.POP);
        // Trigger GETSTATIC color_BezierHandle + NEW java/util/ArrayList + two List.size() + IF_ICMPGE.
        draw.visitFieldInsn(
                Opcodes.GETSTATIC,
                GRAPH_OWNER,
                "color_BezierHandle",
                "L" + AnimationAccelerationTarget.CCOLOR_OWNER + ";");
        draw.visitInsn(Opcodes.POP);
        draw.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
        draw.visitInsn(Opcodes.DUP);
        draw.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        draw.visitVarInsn(Opcodes.ASTORE, 29);
        draw.visitVarInsn(Opcodes.ALOAD, 29);
        draw.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "size", "()I", true);
        draw.visitInsn(Opcodes.POP);
        final Label exitLabel = new Label();
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitVarInsn(Opcodes.ALOAD, 29);
        draw.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "size", "()I", true);
        draw.visitJumpInsn(Opcodes.IF_ICMPGE, exitLabel);
        draw.visitLabel(exitLabel);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildTrackGroupInstance(final AnimationAccelerationTarget animTarget) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, GROUP_OWNER, null, "java/lang/Object", null);
        cw.visitField(
                Opcodes.ACC_PUBLIC,
                "trackChildren",
                "L" + AnimationAccelerationTarget.ARRAY_LIST_OWNER + ";",
                null,
                null);
        emitDefaultCtor(cw);

        emitTrackGroupMethod(
                cw,
                AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                animTarget.updateTrackInstanceTestImplDescriptor());
        emitTrackGroupMethod(
                cw,
                AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                animTarget.updateTrackInstanceForFaDescriptor());

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitTrackGroupMethod(final ClassWriter cw, final String methodName, final String descriptor) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, descriptor, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(
                Opcodes.GETFIELD,
                GROUP_OWNER,
                "trackChildren",
                "L" + AnimationAccelerationTarget.ARRAY_LIST_OWNER + ";");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.ARRAY_LIST_OWNER,
                "iterator",
                "()Ljava/util/Iterator;",
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 8);
        final Label loopStart = new Label();
        final Label loopExit = new Label();
        mv.visitLabel(loopStart);
        mv.visitVarInsn(Opcodes.ALOAD, 8);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Iterator", "hasNext", "()Z", true);
        mv.visitJumpInsn(Opcodes.IFEQ, loopExit);
        mv.visitVarInsn(Opcodes.ALOAD, 8);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Iterator", "next", "()Ljava/lang/Object;", true);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, loopStart);
        mv.visitLabel(loopExit);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] buildAppCtrlCommands(final String bakePhysicsMethod, final String bakeMotionSyncMethod) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitEmptyVoidMethod(cw, bakePhysicsMethod, AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR);
        emitEmptyVoidMethod(cw, bakeMotionSyncMethod, AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildMouseListener() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                EditDragResponsivenessTarget.MOUSE_LISTENER_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitEmptyVoidMethod(
                cw,
                EditDragResponsivenessTarget.MOUSE_PRESSED_METHOD,
                EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR);
        emitEmptyVoidMethod(
                cw,
                EditDragResponsivenessTarget.MOUSE_DRAGGED_METHOD,
                EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR);
        emitEmptyVoidMethod(
                cw,
                EditDragResponsivenessTarget.MOUSE_RELEASED_METHOD,
                EditDragResponsivenessTarget.MOUSE_EVENT_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildWidget() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                EditDragResponsivenessTarget.WIDGET_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitEmptyVoidMethod(
                cw, EditDragResponsivenessTarget.SET_CURSOR_METHOD, EditDragResponsivenessTarget.SET_CURSOR_DESCRIPTOR);
        emitEmptyVoidMethod(
                cw, EditDragResponsivenessTarget.REPAINT_METHOD, EditDragResponsivenessTarget.VOID_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildMovieInfo() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        final MethodVisitor sub = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                AnimationAccelerationTarget.getDisplaySubframeMethod(),
                AnimationAccelerationTarget.getDisplaySubframeDescriptor(),
                null,
                null);
        sub.visitCode();
        sub.visitLdcInsn("00");
        sub.visitInsn(Opcodes.ARETURN);
        sub.visitMaxs(0, 0);
        sub.visitEnd();

        final MethodVisitor df = cw.visitMethod(Opcodes.ACC_PUBLIC, "getDisplayFrame", "(I)I", null, null);
        df.visitCode();
        df.visitVarInsn(Opcodes.ILOAD, 1);
        df.visitInsn(Opcodes.IRETURN);
        df.visitMaxs(0, 0);
        df.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildTimelineUtils(final AnimationAccelerationTarget animTarget) {
        final String utilsOwner = animTarget.timelineUtilsOwner();
        final String timecodeMethod = BytecodeContractTable.load("animation-acceleration")
                .method("timelineStatusTimecode", animTarget.version())
                .method();
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, utilsOwner, null, "java/lang/Object", null);
        emitDefaultCtor(cw);

        final String utilsLambdaOwner = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, animTarget.version(), "utilsLambdaOwner");
        final String utilsLogOwner = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, animTarget.version(), "utilsLogOwner");
        final String utilsLogFieldDesc = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, animTarget.version(), "utilsLogFieldDesc");
        final String utilsSceneMethod =
                TargetClassTable.baselineValue(AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "utilsSceneMethod");
        final String timelineFrameMethod = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, animTarget.version(), "timelineFrameMethod");

        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, timecodeMethod, "()V", null, null);
        mv.visitCode();
        mv.visitLdcInsn("%05d");
        mv.visitInsn(Opcodes.POP);
        mv.visitTypeInsn(Opcodes.NEW, utilsLambdaOwner);
        mv.visitInsn(Opcodes.POP);
        mv.visitFieldInsn(Opcodes.GETSTATIC, utilsLogOwner, "LOG", utilsLogFieldDesc);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                utilsOwner,
                utilsSceneMethod,
                "()Lcom/live2d/cubism/doc/animation/CSceneSource;",
                false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                AnimationAccelerationTarget.getDisplaySubframeMethod(),
                AnimationAccelerationTarget.getDisplaySubframeDescriptor(),
                false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                OptimizationAnimationHostNames.CORE_TIMELINE_OWNER,
                timelineFrameMethod,
                "()I",
                false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSimpleVoidMethodClass(
            final String owner, final String methodName, final String descriptor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        emitDefaultCtor(cw);
        emitEmptyVoidMethod(cw, methodName, descriptor);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildParameterEffect() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.PARAMETER_EFFECT_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitNullReturnMethod(
                cw,
                AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_METHOD,
                AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_DESCRIPTOR);
        emitNullReturnMethod(
                cw, AnimationBakingTarget.PARAM_TRACK_BY_ID_METHOD, AnimationBakingTarget.PARAM_TRACK_BY_ID_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildEffectManager() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.EFFECT_MANAGER_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitNullReturnMethod(
                cw,
                AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_METHOD,
                AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildParameterSet() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                AnimationBakingTarget.PARAMETER_SET_OWNER,
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(cw);
        emitParameterSetCopyMethod(
                cw,
                AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD,
                AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR);
        emitParameterSetCopyMethod(
                cw, AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD, AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitParameterSetCopyMethod(final ClassWriter cw, final String name, final String descriptor) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, descriptor, null, null);
        mv.visitCode();
        final Label skip = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.IFNONNULL, skip);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.FCONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationBakingTarget.PARAMETER_OWNER,
                AnimationBakingTarget.PARAM_SET_VALUE_METHOD,
                AnimationBakingTarget.PARAM_SET_VALUE_DESCRIPTOR,
                false);
        mv.visitLabel(skip);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitNullReturnMethod(final ClassWriter cw, final String name, final String descriptor) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, descriptor, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] buildSimpleClass(final String owner) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        emitDefaultCtor(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSimpleInterface(final String owner) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                owner,
                null,
                "java/lang/Object",
                null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitDefaultCtor(final ClassWriter cw) {
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
    }

    private static void emitEmptyVoidMethod(final ClassWriter cw, final String name, final String descriptor) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, descriptor, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class ByteArrayLoader extends ClassLoader {
        private final Map<String, byte[]> definitions = new LinkedHashMap<>();

        ByteArrayLoader(final ClassLoader parent) {
            super(parent);
        }

        void register(final String internalName, final byte[] bytes) {
            definitions.put(internalName.replace('/', '.'), bytes);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = definitions.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
