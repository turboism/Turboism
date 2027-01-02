package dev.turboism.adapter.cubism.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocLoader;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.core.OwnedDrawable;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.core.OwnedOffscreenRendering;
import dev.turboism.sdk.cubism.core.OwnedPartialUpdateRequest;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OwnedMocRuntimeTest {

    @BeforeEach
    void resetSyntheticCore() {
        TestCoreApiFixture.resetVersion();
        TestCoreApiFixture.Moc.prepare(null, 0L);
    }

    private MocLoader loader(final String artifactProfile) {
        final VerifiedMemberResolver resolver = TestCoreApiFixture.resolverWithExtras(
                artifactProfile, TestCoreApiFixture.ownedMocSelectors(), TestCoreApiFixture.ownedMocCapability());
        return new CoreRuntimeMetadata(
                        CorePublicApiProviderFactory.admitForTesting(resolver, CoreVersionExpectation.exact(11, 12, 13))
                                .value()
                                .orElseThrow(),
                        resolver,
                        () -> {},
                        1024)
                .mocLoader();
    }

    @Test
    void legacyOwnedModelReadsBasicFamiliesWithoutExtendedSelectors() {
        final var resolver = TestCoreApiFixture.resolverWithExtras(
                "5.1.03", TestCoreApiFixture.ownedMocSelectors(), TestCoreApiFixture.ownedMocCapability());
        final var backend = RuntimeCoreModelBackend.admit(resolver, CoreVersionExpectation.exact(11, 12, 13))
                .value()
                .orElseThrow();
        assertTrue(backend.completeGeometryAvailable());
        final var borrowedModel = modelWithCanvas();
        backend.publishBorrowedModel(borrowedModel, "legacy");
        final var borrowedAccess = backend.modelAccess().active();
        assertEquals("DrawableA", borrowedAccess.drawables().all().get(0).id().value());
        assertThrows(UnsupportedOperationException.class, borrowedAccess::deformers);
        assertThrows(UnsupportedOperationException.class, borrowedAccess::glues);
        final var nativeModel = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(nativeModel, 42L);
        final OwnedMoc parent = backend.coreRuntimeInfo().mocLoader().load(MocData.copyOf(new byte[] {5, 1}));
        final OwnedModel owned = parent.instantiateModel();
        assertEquals(512f, owned.canvasInfo().widthPixels());
        assertEquals("ParamA", owned.parameters().get(0).id());
        assertTrue(owned.parameters().get(0).repeat().isEmpty());
        assertEquals("PartA", owned.parts().get(0).id());
        final var savedParameters = owned.parameters();
        assertThrows(UnsupportedOperationException.class, savedParameters::clear);
        nativeModel.getParameters().getValues()[0] = 7f;
        assertEquals(1.5f, savedParameters.get(0).currentValue());
        assertEquals(7f, owned.parameters().get(0).currentValue());
        assertEquals("DrawableA", owned.drawables().get(0).id());
        assertThrows(UnsupportedOperationException.class, owned::glues);
        assertThrows(UnsupportedOperationException.class, owned::deformers);
        owned.update();
        parent.close();
        assertThrows(IllegalStateException.class, owned::canvasInfo);
        assertThrows(IllegalStateException.class, owned::parameters);
        assertThrows(IllegalStateException.class, owned::parts);
        assertThrows(IllegalStateException.class, owned::drawables);
        assertThrows(IllegalStateException.class, owned::glues);
        assertThrows(IllegalStateException.class, owned::deformers);
        backend.close();
        assertThrows(
                IllegalStateException.class, () -> backend.coreRuntimeInfo().version());
    }

    @Test
    void loadsOwnedMocWithByteLevelDiagnostics() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.Model model = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model, 42L);

        final OwnedMoc moc = loader.load(MocData.copyOf(new byte[] {6, 1}));

        assertEquals(MocVersion.V5_3, moc.version());
        assertEquals(MocConsistency.CONSISTENT, moc.consistency());
        assertEquals(42L, moc.nativeHandle());
    }

    @Test
    void routesVersionByBytesOnThe52Profile() {
        final MocLoader loader = loader("5.2.03");
        TestCoreApiFixture.Moc.prepare(modelWithCanvas(), 7L);

        final OwnedMoc moc = loader.load(MocData.copyOf(new byte[] {5, 0}));

        assertEquals(MocVersion.V5_0, moc.version());
        assertEquals(MocConsistency.INCONSISTENT, moc.consistency());
        assertEquals(7L, moc.nativeHandle());
    }

    @Test
    void instantiatesModelAndReadsEvaluatedSurface() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.Model model = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model, 42L);

        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();

        assertEquals(42L, owned.nativeHandle());
        assertEquals(512f, owned.canvasInfo().widthPixels());
        assertEquals(512f, owned.canvasInfo().heightPixels());
        assertEquals(1f, owned.canvasInfo().pixelsPerUnit());

        final var parameter = owned.parameters().get(0);
        assertEquals("ParamA", parameter.id());
        assertEquals(0, parameter.typeNumber());
        assertEquals(-30f, parameter.minimumValue());
        assertEquals(30f, parameter.maximumValue());
        assertEquals(1.5f, parameter.currentValue());
        assertTrue(parameter.repeat().orElseThrow());

        final var part = owned.parts().get(0);
        assertEquals("PartA", part.id());
        assertEquals(1f, part.opacity());

        final OwnedDrawable drawable = owned.drawables().get(0);
        assertEquals("DrawableA", drawable.id());
        assertEquals(BlendMode.ADDITIVE, drawable.blendMode());
        assertEquals(2, drawable.textureIndex());
        assertEquals(0.5f, drawable.opacity());
        assertEquals(8, drawable.vertexPositions().size());
        assertEquals(0f, drawable.vertexPositions().get(0));
        assertEquals(1f, drawable.vertexPositions().get(1));
        assertEquals(7f, drawable.vertexPositions().get(7));
        assertEquals(1f, drawable.multiplyColor().red());
        assertEquals(0f, drawable.multiplyColor().green());
        assertEquals(0f, drawable.multiplyColor().blue());
        assertEquals(1f, drawable.screenColor().alpha());
        assertEquals(0, drawable.parentPartIndex());
        assertEquals(-1, drawable.parentDeformerIndex());

        final var deformer = owned.deformers().get(0);
        assertEquals("DeformerA", deformer.id());
        assertEquals(List.of(0), deformer.parameters());

        final var glue = owned.glues().get(0);
        assertEquals("GlueA", glue.id());
        assertEquals(0, glue.drawableA());
        assertEquals(0, glue.drawableB());
    }

    @Test
    void fiveTwoDerivesBlendModesFromConstantFlags() {
        final MocLoader loader = loader("5.2.03");
        final TestCoreApiFixture.Model model = model(new TestCoreApiFixture.Drawables(
                new String[] {"A", "B", "C"},
                new byte[] {1, 2, 0}, // ADDITIVE, MULTIPLICATIVE, NORMAL
                new byte[] {0, 0, 0},
                new int[0], // 5.2 has no getBlendModes
                new int[] {0, 0, 0},
                new int[] {0, 1, 2},
                new int[] {0, 1, 2},
                new float[] {1, 1, 1},
                new int[3],
                new int[3][0],
                new int[3],
                new float[3][0],
                new float[3][0],
                new int[3],
                new short[3][0],
                new float[3][4],
                new float[3][4],
                new int[] {-1, -1, -1},
                new int[] {-1, -1, -1},
                new int[3],
                new int[3][0]));
        TestCoreApiFixture.Moc.prepare(model, 1L);

        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {5, 1})).instantiateModel();

        final List<OwnedDrawable> drawables = owned.drawables();
        assertEquals(BlendMode.ADDITIVE, drawables.get(0).blendMode());
        assertEquals(BlendMode.MULTIPLICATIVE, drawables.get(1).blendMode());
        assertEquals(BlendMode.NORMAL, drawables.get(2).blendMode());
    }

    @Test
    void contradictoryFiveTwoBlendFlagsFailClosed() {
        final MocLoader loader = loader("5.2.03");
        final TestCoreApiFixture.Model model = model(new TestCoreApiFixture.Drawables(
                new String[] {"A"},
                new byte[] {3}, // ADDITIVE|MULTIPLICATIVE is contradictory
                new byte[] {0},
                new int[0],
                new int[] {0},
                new int[] {0},
                new int[] {0},
                new float[] {1},
                new int[1],
                new int[1][0],
                new int[1],
                new float[1][0],
                new float[1][0],
                new int[1],
                new short[1][0],
                new float[1][4],
                new float[1][4],
                new int[] {-1},
                new int[] {-1},
                new int[1],
                new int[1][0]));
        TestCoreApiFixture.Moc.prepare(model, 1L);

        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {5, 1})).instantiateModel();

        assertThrows(IllegalStateException.class, owned::drawables);
    }

    @Test
    void fiveThreeReadsBlendModesDirectly() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.Model model = model(new TestCoreApiFixture.Drawables(
                new String[] {"A", "B", "C"},
                new byte[] {0, 0, 0},
                new byte[] {0, 0, 0},
                new int[] {0, 1, 2}, // NORMAL, ADDITIVE, MULTIPLICATIVE
                new int[] {0, 0, 0},
                new int[] {0, 1, 2},
                new int[] {0, 1, 2},
                new float[] {1, 1, 1},
                new int[3],
                new int[3][0],
                new int[3],
                new float[3][0],
                new float[3][0],
                new int[3],
                new short[3][0],
                new float[3][4],
                new float[3][4],
                new int[] {-1, -1, -1},
                new int[] {-1, -1, -1},
                new int[3],
                new int[3][0]));
        TestCoreApiFixture.Moc.prepare(model, 1L);

        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();

        final List<OwnedDrawable> drawables = owned.drawables();
        assertEquals(BlendMode.NORMAL, drawables.get(0).blendMode());
        assertEquals(ColorComposition.NORMAL, drawables.get(0).colorComposition());
        assertEquals(AlphaComposition.OVER, drawables.get(0).alphaComposition());
        assertEquals(BlendMode.ADDITIVE, drawables.get(1).blendMode());
        assertEquals(ColorComposition.ADD, drawables.get(1).colorComposition());
        assertEquals(AlphaComposition.OVER, drawables.get(1).alphaComposition());
        assertEquals(BlendMode.MULTIPLICATIVE, drawables.get(2).blendMode());
        assertEquals(ColorComposition.MULTIPLY, drawables.get(2).colorComposition());
        assertEquals(AlphaComposition.OVER, drawables.get(2).alphaComposition());
    }

    @Test
    void fiveThreeDecodesPackedBlendModesAndOffscreenRenderings() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.OffscreenRendering offscreen = new TestCoreApiFixture.OffscreenRendering(
                new int[] {10 | (1 << 8), 17 | (4 << 8)}, // SCREEN+ATOP, HSL_COLOR+DISJOINT
                new float[] {0.75f, 0.25f},
                new int[] {0, -1},
                new float[][] {{1f, 0.5f, 0.25f, 1f}, {0.9f, 0.8f, 0.7f, 1f}},
                new float[][] {{0.1f, 0.2f, 0.3f, 1f}, {0f, 0f, 0f, 1f}},
                new int[] {1, 0},
                new int[][] {{0}, {}},
                new byte[] {8, 0});
        final TestCoreApiFixture.Model model = modelWithOffscreen(offscreen);
        TestCoreApiFixture.Moc.prepare(model, 42L);

        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();
        final List<OwnedOffscreenRendering> renderings = owned.offscreenRenderings();
        assertEquals(2, renderings.size());

        final OwnedOffscreenRendering first = renderings.get(0);
        assertEquals(0, first.index());
        assertEquals((byte) 8, first.constantFlag());
        assertEquals(BlendMode.ADVANCED, first.blendMode());
        assertEquals(ColorComposition.SCREEN, first.colorComposition());
        assertEquals(AlphaComposition.ATOP, first.alphaComposition());
        assertEquals(0.75f, first.opacity());
        assertEquals(0, first.ownerIndex());
        assertEquals(new Color(1f, 0.5f, 0.25f, 1f), first.multiplyColor());
        assertEquals(new Color(0.1f, 0.2f, 0.3f, 1f), first.screenColor());
        assertEquals(List.of(0), first.masks());

        final OwnedOffscreenRendering second = renderings.get(1);
        assertEquals(1, second.index());
        assertEquals(BlendMode.ADVANCED, second.blendMode());
        assertEquals(ColorComposition.HSL_COLOR, second.colorComposition());
        assertEquals(AlphaComposition.DISJOINT, second.alphaComposition());
        assertEquals(-1, second.ownerIndex());
        assertTrue(second.masks().isEmpty());

        // Returned list and masks are immutable defensive copies.
        assertThrows(UnsupportedOperationException.class, renderings::clear);
        assertThrows(UnsupportedOperationException.class, () -> first.masks().add(1));
        offscreen.opacities()[0] = 0.1f;
        assertEquals(0.75f, first.opacity());
        assertEquals(0.1f, owned.offscreenRenderings().get(0).opacity());

        owned.close();
        assertThrows(IllegalStateException.class, owned::offscreenRenderings);
    }

    @Test
    void preFiveThreeRejectsOffscreenRenderingsWithUnsupportedOperation() {
        for (final String profile : List.of("5.1.03", "5.2.03")) {
            final MocLoader loader = loader(profile);
            TestCoreApiFixture.Moc.prepare(modelWithCanvas(), 7L);
            final OwnedModel owned =
                    loader.load(MocData.copyOf(new byte[] {5, 1})).instantiateModel();
            assertThrows(UnsupportedOperationException.class, owned::offscreenRenderings, profile);
            owned.close();
        }
    }

    @Test
    void partialUpdateEvaluatesFourFactorsOnFiveTwoAndFiveFactorsOnFiveThree() {
        // 5.1.03 does not support partial update.
        final MocLoader loader51 = loader("5.1.03");
        TestCoreApiFixture.Moc.prepare(modelWithCanvas(), 1L);
        final OwnedModel owned51 =
                loader51.load(MocData.copyOf(new byte[] {5, 1})).instantiateModel();
        assertThrows(
                UnsupportedOperationException.class,
                () -> owned51.partialUpdate(
                        new OwnedPartialUpdateRequest(List.of(0), List.of(), List.of(), List.of())));
        owned51.close();

        // 5.2.03 supports four-factor partial update and rejects non-empty offscreen indices.
        final MocLoader loader52 = loader("5.2.03");
        final TestCoreApiFixture.Model model52 = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model52, 2L);
        final OwnedModel owned52 =
                loader52.load(MocData.copyOf(new byte[] {5, 1})).instantiateModel();
        owned52.partialUpdate(new OwnedPartialUpdateRequest(List.of(0), List.of(0), List.of(0), List.of(0)));
        assertEquals(1, model52.partialUpdateCount());
        assertEquals(1, model52.lastPartialUpdateFactor().getParts()[0]);
        assertEquals(1, model52.lastPartialUpdateFactor().getDrawables()[0]);
        assertEquals(1, model52.lastPartialUpdateFactor().getDeformers()[0]);
        assertEquals(1, model52.lastPartialUpdateFactor().getGlues()[0]);

        assertThrows(
                IllegalArgumentException.class,
                () -> owned52.partialUpdate(
                        new OwnedPartialUpdateRequest(List.of(), List.of(), List.of(), List.of(), List.of(0))));
        assertThrows(
                IllegalArgumentException.class,
                () -> owned52.partialUpdate(
                        new OwnedPartialUpdateRequest(List.of(5), List.of(), List.of(), List.of())));
        assertEquals(1, model52.partialUpdateCount());
        owned52.close();
        assertThrows(
                IllegalStateException.class,
                () -> owned52.partialUpdate(new OwnedPartialUpdateRequest(List.of(), List.of(), List.of(), List.of())));

        // 5.3.02 supports five-factor partial update including offscreen rendering.
        final MocLoader loader53 = loader("5.3.02");
        final TestCoreApiFixture.OffscreenRendering offscreen = new TestCoreApiFixture.OffscreenRendering(
                new int[] {0},
                new float[] {1f},
                new int[] {0},
                new float[][] {{1f, 1f, 1f, 1f}},
                new float[][] {{0f, 0f, 0f, 1f}},
                new int[] {0},
                new int[][] {{}},
                new byte[] {0});
        final TestCoreApiFixture.Model model53 = modelWithOffscreen(offscreen);
        TestCoreApiFixture.Moc.prepare(model53, 3L);
        final OwnedModel owned53 =
                loader53.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();
        owned53.partialUpdate(new OwnedPartialUpdateRequest(List.of(0), List.of(), List.of(), List.of(), List.of(0)));
        assertEquals(1, model53.partialUpdateCount());
        assertEquals(1, model53.lastPartialUpdateFactor().getParts()[0]);
        assertEquals(0, model53.lastPartialUpdateFactor().getDrawables()[0]);
        assertEquals(1, model53.lastPartialUpdateFactor().getOffscreenRendering()[0]);
        assertThrows(
                IllegalArgumentException.class,
                () -> owned53.partialUpdate(
                        new OwnedPartialUpdateRequest(List.of(), List.of(), List.of(), List.of(), List.of(1))));
        assertEquals(1, model53.partialUpdateCount());
        owned53.close();
    }

    @Test
    void updateRunsCoreEvaluationAndCloseReleasesBothInstances() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.Model model = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model, 42L);

        final OwnedMoc moc = loader.load(MocData.copyOf(new byte[] {6, 1}));
        final OwnedModel owned = moc.instantiateModel();

        assertEquals(0, model.updateCount());
        owned.update();
        assertEquals(1, model.updateCount());
        owned.update();
        assertEquals(2, model.updateCount());

        assertEquals(0, model.closeCount());
        owned.close();
        assertEquals(1, model.closeCount());

        final TestCoreApiFixture.Moc rawMoc = TestCoreApiFixture.Moc.lastInstantiated();
        assertEquals(0, rawMoc.closeCount());
        moc.close();
        assertEquals(1, rawMoc.closeCount());
        // Double close is idempotent.
        owned.close();
        moc.close();
        assertEquals(1, model.closeCount());
        assertEquals(1, rawMoc.closeCount());

        // Reads after close fail closed.
        assertThrows(IllegalStateException.class, owned::drawables);
        assertThrows(IllegalStateException.class, owned::update);
    }

    @Test
    void loadFailsClosedWithoutOwnedMocEvidence() {
        final VerifiedMemberResolver resolver = TestCoreApiFixture.resolverWithoutOwnedMoc("5.3.02");
        final CoreRuntimeMetadata metadata = new CoreRuntimeMetadata(
                CorePublicApiProviderFactory.admitForTesting(resolver, CoreVersionExpectation.exact(11, 12, 13))
                        .value()
                        .orElseThrow(),
                resolver,
                () -> {},
                1024);

        assertThrows(UnsupportedOperationException.class, metadata::mocLoader);
    }

    @Test
    void parentCloseReleasesLiveChildrenAndRejectsTheirFurtherReads() {
        for (String profile : java.util.List.of("5.2.03", "5.3.02")) {
            final TestCoreApiFixture.Model model = modelWithCanvas();
            TestCoreApiFixture.Moc.prepare(model, 42L);
            final OwnedMoc moc = loader(profile).load(MocData.copyOf(new byte[] {5, 1}));
            final OwnedModel child = moc.instantiateModel();
            final TestCoreApiFixture.Moc nativeMoc = TestCoreApiFixture.Moc.lastInstantiated();
            moc.close();
            assertEquals(1, model.closeCount(), "The live child must be released with its parent");
            assertEquals(1, nativeMoc.closeCount());
            assertThrows(IllegalStateException.class, child::nativeHandle);
            assertThrows(IllegalStateException.class, child::parameters);
            assertThrows(IllegalStateException.class, child::update);
            child.close();
            moc.close();
            assertEquals(1, model.closeCount());
            assertEquals(1, nativeMoc.closeCount());
        }
    }

    @Test
    void parentCloseWaitsForAnInFlightNativeRead() throws Exception {
        verifyParentCloseWaitsForRead("5.3.02");
    }

    @Test
    void legacyParentCloseWaitsForAnInFlightBasicRead() throws Exception {
        verifyParentCloseWaitsForRead("5.1.03");
    }

    private void verifyParentCloseWaitsForRead(final String profile) throws Exception {
        final var reading = new java.util.concurrent.CountDownLatch(1);
        final var release = new java.util.concurrent.CountDownLatch(1);
        final var closing = new java.util.concurrent.CountDownLatch(1);
        final TestCoreApiFixture.Model template = modelWithCanvas();
        final TestCoreApiFixture.Model model =
                new TestCoreApiFixture.Model(template.getCanvasInfo(), template.getParameters(), () -> {
                    reading.countDown();
                    try {
                        if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                            throw new IllegalStateException("Timed out waiting for simulated native read");
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                });
        TestCoreApiFixture.Moc.prepare(model, 42L);
        final OwnedMoc moc = loader(profile).load(MocData.copyOf(new byte[] {6, 1}));
        final OwnedModel child = moc.instantiateModel();
        final var threads = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            final var read = threads.submit(child::canvasInfo);
            assertTrue(reading.await(5, java.util.concurrent.TimeUnit.SECONDS));
            final var close = threads.submit(() -> {
                closing.countDown();
                moc.close();
            });
            assertTrue(closing.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertThrows(
                    java.util.concurrent.TimeoutException.class,
                    () -> close.get(100, java.util.concurrent.TimeUnit.MILLISECONDS));
            assertEquals(0, model.closeCount(), "Native memory must remain live during the read");
            release.countDown();
            assertEquals(
                    512f, read.get(5, java.util.concurrent.TimeUnit.SECONDS).widthPixels());
            close.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, model.closeCount());
            assertThrows(IllegalStateException.class, child::parameters);
        } finally {
            release.countDown();
            threads.shutdownNow();
            child.close();
            moc.close();
        }
    }

    @Test
    void loadFailsClosedWithoutResolver() {
        final CoreRuntimeMetadata metadata = new CoreRuntimeMetadata(CorePublicApiProvider.safeMode());
        assertThrows(UnsupportedOperationException.class, metadata::mocLoader);
    }

    @Test
    void oversizedMocDataFailsBeforeProviderCalls() {
        final VerifiedMemberResolver resolver = TestCoreApiFixture.resolverWithExtras(
                "5.3.02", TestCoreApiFixture.ownedMocSelectors(), TestCoreApiFixture.ownedMocCapability());
        final CoreRuntimeMetadata metadata = new CoreRuntimeMetadata(
                CorePublicApiProviderFactory.admitForTesting(resolver, CoreVersionExpectation.exact(11, 12, 13))
                        .value()
                        .orElseThrow(),
                resolver,
                () -> {},
                2);

        assertThrows(
                IllegalArgumentException.class, () -> metadata.mocLoader().load(MocData.copyOf(new byte[] {6, 1, 2})));
    }

    @Test
    void writerWritesThroughLiveCoreValuesArray() {
        final MocLoader loader = loader("5.3.02");
        final TestCoreApiFixture.Model model = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model, 42L);
        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();
        assertEquals(1.5f, owned.parameters().get(0).currentValue());

        assertTrue(loader instanceof OwnedModelParameterWriter);
        final OwnedModelParameterWriter writer = (OwnedModelParameterWriter) loader;
        writer.writeParameterValue(owned, "ParamA", 7.25f);

        // The write lands on the live values array the read projection uses.
        assertEquals(7.25f, owned.parameters().get(0).currentValue());
        // And remains visible across a Core update cycle.
        owned.update();
        assertEquals(1, model.updateCount());
        assertEquals(7.25f, owned.parameters().get(0).currentValue());
    }

    @Test
    void writerRejectsModelOwnedByAnotherRuntime() {
        final MocLoader loaderA = loader("5.3.02");
        final MocLoader loaderB = loader("5.3.02");
        final TestCoreApiFixture.Model model = modelWithCanvas();
        TestCoreApiFixture.Moc.prepare(model, 42L);
        final OwnedModel ownedByB =
                loaderB.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();

        final OwnedModelParameterWriter writerA = (OwnedModelParameterWriter) loaderA;
        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> writerA.writeParameterValue(ownedByB, "ParamA", 1f));
        assertTrue(failure.getMessage().contains("not owned"));
        // A model that is not an owned-runtime model at all rejects identically.
        assertThrows(IllegalStateException.class, () -> writerA.writeParameterValue(null, "ParamA", 1f));
    }

    @Test
    void writerRejectsClosedModelAndAbsentParameter() {
        final MocLoader loader = loader("5.3.02");
        TestCoreApiFixture.Moc.prepare(modelWithCanvas(), 42L);
        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();
        final OwnedModelParameterWriter writer = (OwnedModelParameterWriter) loader;

        owned.close();
        assertThrows(IllegalStateException.class, () -> writer.writeParameterValue(owned, "ParamA", 1f));
    }

    @Test
    void writerRejectsAbsentParameterAndNonFiniteValues() {
        final MocLoader loader = loader("5.3.02");
        TestCoreApiFixture.Moc.prepare(modelWithCanvas(), 42L);
        final OwnedModel owned = loader.load(MocData.copyOf(new byte[] {6, 1})).instantiateModel();
        final OwnedModelParameterWriter writer = (OwnedModelParameterWriter) loader;

        final IllegalStateException absent =
                assertThrows(IllegalStateException.class, () -> writer.writeParameterValue(owned, "ParamAbsent", 1f));
        assertTrue(absent.getMessage().contains("ParamAbsent"));
        assertThrows(IllegalArgumentException.class, () -> writer.writeParameterValue(owned, "ParamA", Float.NaN));
        assertThrows(
                IllegalArgumentException.class,
                () -> writer.writeParameterValue(owned, "ParamA", Float.POSITIVE_INFINITY));
        // Rejections must not have disturbed the live value.
        assertEquals(1.5f, owned.parameters().get(0).currentValue());
    }

    @Test
    void ownedSurfaceNeverExposesCoreWrites() {
        final Class<?> ownedModel = OwnedModel.class;
        final Class<?> ownedMoc = OwnedMoc.class;
        for (var method : ownedModel.getMethods()) {
            assertFalse(method.getName().startsWith("set"), "OwnedModel must not expose Core writes: " + method);
        }
        for (var method : ownedMoc.getMethods()) {
            assertFalse(method.getName().startsWith("set"), "OwnedMoc must not expose Core writes: " + method);
        }
    }

    private static TestCoreApiFixture.Model modelWithCanvas() {
        return model(new TestCoreApiFixture.Drawables(
                new String[] {"DrawableA"},
                new byte[] {1},
                new byte[] {0},
                new int[] {1},
                new int[] {2},
                new int[] {0},
                new int[] {0},
                new float[] {0.5f},
                new int[] {0},
                new int[1][0],
                new int[] {4},
                new float[][] {{0, 1, 2, 3, 4, 5, 6, 7}},
                new float[][] {{0, 0, 0, 0, 0, 0, 0, 0}},
                new int[] {6},
                new short[][] {{0, 1, 2, 0, 2, 3}},
                new float[][] {{1, 0, 0, 1}},
                new float[][] {{0, 0, 0, 1}},
                new int[] {0},
                new int[] {-1},
                new int[] {1},
                new int[][] {{0}}));
    }

    private static TestCoreApiFixture.Model modelWithOffscreen(final TestCoreApiFixture.OffscreenRendering offscreen) {
        final TestCoreApiFixture.Model base = modelWithCanvas();
        return new TestCoreApiFixture.Model(
                base.getCanvasInfo(),
                base.getParameters(),
                base.getParts(),
                base.getDrawables(),
                base.getDeformers(),
                base.getGlues(),
                offscreen,
                null,
                () -> {},
                42L);
    }

    private static TestCoreApiFixture.Model model(final TestCoreApiFixture.Drawables drawables) {
        return new TestCoreApiFixture.Model(
                new TestCoreApiFixture.CanvasInfo(new float[] {512f, 512f}, new float[] {256f, 256f}, 1f),
                new TestCoreApiFixture.Parameters(
                        new String[] {"ParamA"},
                        new TestCoreApiFixture.ParameterType[] {new TestCoreApiFixture.ParameterType(0)},
                        new float[] {-30f},
                        new float[] {30f},
                        new float[] {0f},
                        new float[] {1.5f},
                        new int[] {0},
                        new float[1][0],
                        new boolean[] {true}),
                new TestCoreApiFixture.Parts(new String[] {"PartA"}, new float[] {1f}, new int[] {-1}),
                drawables,
                new TestCoreApiFixture.Deformers(
                        new String[] {"DeformerA"}, new int[] {-1}, new int[] {1}, new int[][] {{0}}),
                new TestCoreApiFixture.Glues(
                        new String[] {"GlueA"}, new int[] {0}, new int[] {0}, new int[] {1}, new int[][] {{0}}),
                null,
                () -> {},
                42L);
    }
}
