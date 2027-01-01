package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE;
import static dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class TextureAtlasNativeInvocationCoordinatorTest {

    @Test
    void persistsScaleLocksOnlyWhenTheirModelSaves(@TempDir final Path home) {
        final var locks = new TextureAtlasScaleLocks(home);
        final var model = new TextureAtlasScaleLocks.Document("document-a", "model-a");
        final var other = new TextureAtlasScaleLocks.Document("document-b", "model-b");
        final var reopened = new TextureAtlasScaleLocks.Document("reopened-a", model.modelGuid());
        final var savedScales = Map.of("skirt", 0.8D, "sleeve", 0.9D);
        try (var lifecycle = new ProjectFileLifecycleCoordinator()) {
            lifecycle.registerCompletionListener(locks::projectFileCompleted);
            locks.update(model, savedScales, Set.of());
            locks.update(other, Map.of("skirt", 1D), Set.of());

            assertEquals(savedScales, locks.snapshot(model));
            assertEquals(Map.of(), locks.snapshot(reopened));
            complete(lifecycle, other, SAVE, true);
            complete(lifecycle, model, SAVE, false);
            assertEquals(Map.of(), new TextureAtlasScaleLocks(home).snapshot(reopened));

            complete(lifecycle, model, SAVE, true);
            assertEquals(savedScales, new TextureAtlasScaleLocks(home).snapshot(reopened));

            locks.update(model, Map.of(), Set.of("skirt"));
            assertEquals(Map.of("sleeve", 0.9D), locks.snapshot(model));
            complete(lifecycle, model, CLOSE, true);
            assertEquals(savedScales, locks.snapshot(model));
            assertEquals(savedScales, new TextureAtlasScaleLocks(home).snapshot(reopened));

            locks.update(reopened, Map.of(), Set.of("skirt"));
            complete(lifecycle, reopened, SAVE, true);
            final var stored = new TextureAtlasScaleLocks(home);
            assertEquals(Map.of("sleeve", 0.9D), stored.snapshot(reopened));
            assertEquals(Map.of("skirt", 1D), stored.snapshot(other));
        }
    }

    private static void complete(
            final ProjectFileLifecycleCoordinator lifecycle,
            final TextureAtlasScaleLocks.Document model,
            final ProjectFileOperationType type,
            final boolean success) {
        final var kind = ProjectContentKind.MODEL;
        final var request = new ProjectFileOperation(
                kind, type, Optional.of(model.contentId()), model.modelGuid(), Optional.empty());
        final var content =
                new ProjectContentSnapshot(model.contentId(), model.modelGuid(), kind, Optional.empty(), List.of());
        lifecycle.complete(lifecycle.begin(request), content, success, null);
    }

    @Test
    void writesLockedAndOriginalScalesFromOneRectanglePlan(@TempDir final Path home) {
        final var fixture = new Fixture();
        fixture.first.rect = new Rect(0, 0, 10, 10);
        fixture.receiver.b.scale = 0.5D;
        final var locks = new TextureAtlasScaleLocks(home);
        final var resolver = resolver();
        locks.update(
                TextureAtlasScaleLockEditor.lockDocument(resolver, fixture.first.layer),
                Map.of(fixture.first.layer.image().value(), 0.8D),
                Set.of());
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver, locks);
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);

        assertTrue(coordinator
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertEquals(8, snapshot.items().get(0).width());
                    assertEquals(1D, snapshot.constraints().singlePageOptions().requestedScale());
                    final var locked = new TextureAtlasPlacement("native-item-0", 0, 1, 1, 8, 8, false);
                    final var unlocked = new TextureAtlasPlacement("native-item-1", 0, 12, 1, 2, 2, false);
                    final var partial = TextureAtlasLayoutPlan.currentPage(32, 16, List.of(locked), 1D);
                    assertTrue(service.apply(snapshot.target(), partial)
                            .failureCode()
                            .isPresent());
                    final var plan = TextureAtlasLayoutPlan.currentPage(32, 16, List.of(locked, unlocked), 1D);
                    return service.apply(snapshot.target(), plan).status().isPresent();
                })
                .test(fixture.receiver));
        assertEquals(0.8D, fixture.firstRef.transform.getScaleX(), 1e-8);
        assertEquals(1D, fixture.secondRef.transform.getScaleX(), 1e-8);
        assertTrue(fixture.receiver.i.isEmpty());
    }

    @Test
    void degenerateMeshBoundsDoNotForceTheWholePageBackToNativePacking() {
        for (Rect rect : List.of(new Rect(5, 7, 0, 3), new Rect(5, 7, 4, 0), new Rect(5, 7, 0, 0))) {
            final Fixture fixture = new Fixture();
            fixture.first.rect = rect;
            final var coordinator = new TextureAtlasNativeInvocationCoordinator();
            coordinator.connect(resolver());
            final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
            final var callbacks = new AtomicInteger();
            assertTrue(coordinator
                    .ingress(() -> {
                        callbacks.incrementAndGet();
                        final var snapshot = service.currentPolygon().orElseThrow();
                        assertEquals(2, snapshot.items().size());
                        assertEquals(
                                Math.max(1, (int) rect.width),
                                snapshot.items().get(0).width());
                        assertEquals(
                                Math.max(1, (int) rect.height),
                                snapshot.items().get(0).height());
                        final var plan = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                                32,
                                16,
                                1,
                                List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                                        "native-item-0", 2, 2, 0, 1)),
                                List.of("native-item-1"),
                                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.AUTO,
                                java.util.Map.of());
                        return service.apply(snapshot.target(), plan).status().isPresent();
                    })
                    .test(fixture.receiver));
            assertEquals(1, callbacks.get());
            assertEquals(List.of(fixture.second), fixture.receiver.i);
            assertEquals(fixture.first.f, fixture.firstRef.transform);
        }
    }

    @Test
    void negativeAndNonFiniteMeshDimensionsStillDeclineBeforeCallback() {
        for (float dimension : new float[] {-1, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            for (Rect rect : List.of(new Rect(0, 0, dimension, 3), new Rect(0, 0, 4, dimension))) {
                final Fixture fixture = new Fixture();
                fixture.first.rect = rect;
                final var before = new AffineTransform(fixture.first.f);
                final var coordinator = new TextureAtlasNativeInvocationCoordinator();
                coordinator.connect(resolver());
                final var callbacks = new AtomicInteger();
                assertFalse(coordinator
                        .ingress(() -> {
                            callbacks.incrementAndGet();
                            return true;
                        })
                        .test(fixture.receiver));
                assertEquals(0, callbacks.get());
                assertEquals(before, fixture.first.f);
                assertEquals(before, fixture.firstRef.transform);
            }
        }
    }

    @Test
    void unsupportedPerItemScaleDeclinesBeforeCallbackAndLeavesNativeStateUntouched() {
        // Exact comparison is deliberate: near-one q is still outside the reviewed contract.
        for (double q : new double[] {
            0,
            -0D,
            -1,
            0.5,
            2,
            Math.nextUp(1D),
            Math.nextDown(1D),
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
        }) {
            final Fixture fixture = new Fixture();
            fixture.second.q = q; // First item is valid: no partial preparation may mutate it.
            fixture.receiver.i.add(fixture.first);
            final var firstBefore = new AffineTransform(fixture.first.f);
            final var secondBefore = new AffineTransform(fixture.second.f);
            final var coordinator = new TextureAtlasNativeInvocationCoordinator();
            coordinator.connect(resolver());
            final var callbacks = new AtomicInteger();
            assertFalse(coordinator
                    .ingress(() -> {
                        callbacks.incrementAndGet();
                        return true;
                    })
                    .test(fixture.receiver));
            assertEquals(0, callbacks.get());
            assertTrue(coordinator.current().isEmpty());
            assertEquals(firstBefore, fixture.first.f);
            assertEquals(secondBefore, fixture.second.f);
            assertEquals(firstBefore, fixture.firstRef.transform);
            assertEquals(secondBefore, fixture.secondRef.transform);
            assertEquals(0.75, fixture.data.b);
            assertEquals(List.of(fixture.first), fixture.receiver.i);
        }
    }

    @Test
    void restorationAttemptsEveryOutputEvenWhenTwoLayerSettersFail() {
        final Fixture fixture = new Fixture();
        fixture.receiver.i.add(fixture.second);
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final var invocation = new VerifiedTextureAtlasNativeInvocationAdapter(resolver())
                .open(new Object(), 1, fixture.receiver, Thread.currentThread());
        assertEquals(
                TextureAtlasLayoutProvider.ApplyOutcome.APPLIED,
                invocation.session().apply(plan()));
        fixture.firstRef.failNextWrite = true;
        fixture.secondRef.failNextWrite = true;
        final var failure = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, invocation::restore);
        assertEquals(1, failure.getSuppressed().length);
        assertFalse(fixture.firstRef.failNextWrite);
        assertFalse(fixture.secondRef.failNextWrite);
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(secondBefore, fixture.second.f);
        assertEquals(0.75, fixture.data.b);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
        // An incomplete restoration must remain retryable, not clear its mutation marker.
        invocation.restore();
        assertEquals(firstBefore, fixture.firstRef.transform);
        assertEquals(secondBefore, fixture.secondRef.transform);
    }

    @Test
    void allOverflowIsHandledWithoutChangingAnyLayer() {
        final Fixture fixture = new Fixture();
        final AffineTransform before = new AffineTransform(fixture.first.f);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        assertTrue(coordinator
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    return service.apply(snapshot.target(), TextureAtlasLayoutPlan.currentPage(32, 16, List.of(), 1))
                            .status()
                            .isPresent();
                })
                .test(fixture.receiver));
        assertEquals(List.of(fixture.first, fixture.second), fixture.receiver.i);
        assertEquals(before, fixture.first.f);
        assertEquals(before, fixture.firstRef.transform);
        assertEquals(1, fixture.data.b);
    }

    @Test
    void oneShotLayerSetterFailureRollsBackAllOutputs() {
        final Fixture fixture = new Fixture();
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        fixture.firstRef.failNextWrite = true;
        fixture.receiver.i.add(fixture.second);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        assertFalse(coordinator
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    return service.apply(snapshot.target(), plan()).status().isPresent();
                })
                .test(fixture.receiver));
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(firstBefore, fixture.firstRef.transform);
        assertEquals(secondBefore, fixture.second.f);
        assertEquals(secondBefore, fixture.secondRef.transform);
        assertEquals(0.75, fixture.data.b);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
    }

    @Test
    void largeSourceOriginDoesNotPermitPixelScaleVisualWriteErrors() {
        final Fixture fixture = new Fixture();
        fixture.first.rect = new Rect(100_000_000f, 0, 4, 3);
        fixture.firstRef.shiftNextWrite = true;
        final AffineTransform before = new AffineTransform(fixture.first.f);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        assertFalse(
                coordinator
                        .ingress(() -> {
                            final var snapshot = service.current().orElseThrow();
                            return service.apply(snapshot.target(), plan())
                                    .status()
                                    .isPresent();
                        })
                        .test(fixture.receiver),
                "half-pixel corruption must not be hidden by relative translation tolerance");
        assertEquals(before, fixture.first.f);
        assertEquals(before, fixture.firstRef.transform);
        assertEquals(0.75, fixture.data.b);
    }

    @Test
    void fullModelImageModeUsesOriginalImageBoundsAndTheSameIssuedInputCollection() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.modelImage = true;
        fixture.first.failMeshRead = true;
        fixture.second.failMeshRead = true;
        final TextureAtlasNativeInvocationCoordinator coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        final var projected = new java.util.concurrent.atomic.AtomicReference<
                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot>();
        final boolean handled = coordinator
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    projected.set(snapshot);
                    return service.apply(
                                    snapshot.target(),
                                    TextureAtlasLayoutPlan.currentPage(
                                            32,
                                            16,
                                            List.of(new TextureAtlasPlacement("native-item-0", 0, 1, 1, 12, 10, false)),
                                            1))
                            .status()
                            .isPresent();
                })
                .test(fixture.receiver);
        assertTrue(handled, () -> "snapshot=" + projected.get());
        assertEquals(2, projected.get().items().size());
        assertEquals(12, projected.get().items().get(0).width());
        assertEquals(AffineTransform.getTranslateInstance(1, 1), fixture.first.f);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
    }

    @Test
    void polygonLayoutUnionsMeshContoursAndImageAlphaAndFallsBackWhenBothEmpty() {
        final Fixture fixture = new Fixture();
        final int contourInset = 1;
        final int contourExtent = 3;
        final int overhangTop = -6;
        final int overhangHeight = 22;
        fixture.first
                .layer
                .shapes()
                .add(new Rectangle2D.Double(contourInset, contourInset, contourExtent, contourExtent));
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        final List<TextureAtlasPolygonItem> items = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem> rectItems = new ArrayList<>();
        final var capture = coordinator.ingress(() -> {
            items.add(service.currentPolygon().orElseThrow().items().get(0));
            rectItems.add(service.current().orElseThrow().items().get(0));
            return false;
        });

        // Mesh-only with transparent image uses drawDataShapes.
        capture.test(fixture.receiver);

        // Symmetrical/extra visible pixels outside the mesh are included even in mesh mode.
        final BufferedImage pixels = fixture.first.layer.pixels();
        final int faintPixel = 0x01000000;
        final int edge = pixels.getWidth() - 1;
        final int bottom = pixels.getHeight() - 1;
        pixels.setRGB(edge, bottom, faintPixel);
        pixels.setRGB(edge - 1, bottom, faintPixel);
        pixels.setRGB(edge, bottom - 1, faintPixel);
        capture.test(fixture.receiver);

        // Stretched mesh overhanging the image is included even in modelImage mode.
        fixture.receiver.b.modelImage = true;
        fixture.first.layer.shapes().clear();
        fixture.first
                .layer
                .shapes()
                .add(new Rectangle2D.Double(contourInset, overhangTop, contourExtent, overhangHeight));
        fixture.first.rect = new Rect(contourInset, overhangTop, contourExtent, overhangHeight);
        capture.test(fixture.receiver);

        // Empty mesh and transparent image fall back to full image bounds.
        fixture.first.layer.shapes().clear();
        fixture.first.rect = new Rect(0, 0, fixture.first.fullWidth, fixture.first.fullHeight);
        pixels.setRGB(edge, bottom, 0);
        pixels.setRGB(edge - 1, bottom, 0);
        pixels.setRGB(edge, bottom - 1, 0);
        capture.test(fixture.receiver);

        assertEquals(TextureAtlasOutlineSource.DRAW_DATA_SHAPES, items.get(0).outlineSource());

        final var meshAndPixels = items.get(1);
        assertEquals(TextureAtlasOutlineSource.DRAW_DATA_SHAPES, meshAndPixels.outlineSource());
        assertEquals(2, meshAndPixels.outline().rings().size());
        assertEquals(
                edge + 1,
                meshAndPixels.outline().rings().stream()
                        .flatMap(java.util.Arrays::stream)
                        .mapToDouble(point -> point[0])
                        .max()
                        .orElseThrow());
        assertEquals(
                bottom + 1,
                meshAndPixels.outline().rings().stream()
                        .flatMap(java.util.Arrays::stream)
                        .mapToDouble(point -> point[1])
                        .max()
                        .orElseThrow());
        assertTrue(rectItems.get(1).width() >= edge + 1 - fixture.first.rect.x);

        final var overhangingMesh = items.get(2);
        assertEquals(TextureAtlasOutlineSource.EXPLICIT, overhangingMesh.outlineSource());
        assertEquals(
                overhangTop,
                overhangingMesh.outline().rings().stream()
                        .flatMap(java.util.Arrays::stream)
                        .mapToDouble(point -> point[1])
                        .min()
                        .orElseThrow());
        assertEquals(overhangHeight, rectItems.get(2).height());

        final var emptyFallback = items.get(3);
        assertEquals(TextureAtlasOutlineSource.BOUNDS_FALLBACK, emptyFallback.outlineSource());
        assertEquals(
                TextureAtlasOutline.rect(fixture.first.fullWidth, fixture.first.fullHeight), emptyFallback.outline());
    }

    @Test
    void visualWriteReadbackFailureRestoresItemScaleAndOverflowBeforeNativeFallback() {
        final Fixture fixture = new Fixture();
        fixture.firstRef.ignoreWrites = true;
        fixture.receiver.i.add(fixture.second);
        final AffineTransform original = new AffineTransform(fixture.first.f);
        final TextureAtlasNativeInvocationCoordinator coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);
        final boolean handled = coordinator
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    return service.apply(snapshot.target(), plan()).status().isPresent();
                })
                .test(fixture.receiver);
        assertFalse(handled, "item write alone must not report APPLIED when the visual layer did not change");
        assertEquals(original, fixture.first.f);
        assertEquals(original, fixture.firstRef.transform);
        assertEquals(0.75D, fixture.data.b);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
    }

    @Test
    void fixedScaleAndRotationUseRawSourcePivotAndReplaceRatherThanMultiplyOldTransforms() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.scale = 0.5;
        fixture.receiver.b.rotate = true;
        fixture.first.rect = new Rect(10.25f, -3.5f, 8.25f, 4.5f);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);
        final var observed = new java.util.concurrent.atomic.AtomicReference<
                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot>();
        final var applied = new java.util.concurrent.atomic.AtomicReference<
                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult>();
        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    observed.set(snapshot);
                    applied.set(service.apply(
                            snapshot.target(),
                            TextureAtlasLayoutPlan.currentPage(
                                    32,
                                    16,
                                    List.of(new TextureAtlasPlacement("native-item-0", 0, 1, 1, 3, 5, true)),
                                    0.5)));
                    return applied.get().status().isPresent();
                })
                .test(fixture.receiver);
        assertTrue(handled, () -> "snapshot=" + observed.get() + " result=" + applied.get());
        assertEquals(0.5, observed.get().constraints().singlePageOptions().requestedScale());
        assertTrue(observed.get().constraints().allowRotation());
        assertEquals(new AffineTransform(0, 0.5, -0.5, 0, 1.5, -4.125), fixture.first.f);
        assertEquals(fixture.first.f, fixture.firstRef.transform);
        assertEquals(0.5, fixture.data.b);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
    }

    @Test
    void currentPageAcceptsPartialPlacementAndReturnsUnplacedInputsWithoutPlanningOtherPages() {
        final Fixture fixture = new Fixture();
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final AffineTransform secondLayerBefore = new AffineTransform(fixture.secondRef.transform);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);
        final AtomicInteger submitted = new AtomicInteger();
        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertEquals(1, snapshot.constraints().maxPages());
                    final var partial = new TextureAtlasLayoutPlan(
                            32, 16, 1, List.of(new TextureAtlasPlacement("native-item-0", 0, 1, 1, 4, 3, false)));
                    final var result = service.apply(snapshot.target(), partial);
                    assertTrue(result.status().isPresent(), () -> result.toString());
                    submitted.incrementAndGet();
                    return true;
                })
                .test(fixture.receiver);
        assertTrue(handled);
        assertEquals(1, submitted.get());
        assertEquals(List.of(fixture.second), fixture.receiver.i);
        assertEquals(secondBefore, fixture.second.f);
        assertEquals(secondLayerBefore, fixture.secondRef.transform);
        assertEquals(fixture.first.f, fixture.firstRef.transform);
    }

    @Test
    void nativeScopeProjectsAndWritesTemporaryStateWithoutCallingProvider() {
        final Fixture fixture = new Fixture();
        final RecordingProvider provider = new RecordingProvider();
        final TextureAtlasLayoutCoordinator persistent = new TextureAtlasLayoutCoordinator();
        persistent.connect(provider);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service = service(persistent, nativeInvocations);

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertEquals(
                            List.of("native-item-0", "native-item-1"),
                            snapshot.items().stream()
                                    .map(item -> item.textureId())
                                    .toList());
                    final var result = service.apply(snapshot.target(), plan());
                    assertTrue(result.status().isPresent());
                    return true;
                })
                .test(fixture.receiver);

        assertTrue(handled);
        assertEquals(0, provider.currentCount.get());
        assertEquals(0, provider.applyCount.get());
        assertEquals(AffineTransform.getTranslateInstance(1, 1), fixture.first.f);
        assertEquals(AffineTransform.getTranslateInstance(7, 1), fixture.second.f);
        assertEquals(fixture.first.f, fixture.firstRef.transform);
        assertEquals(fixture.second.f, fixture.secondRef.transform);
        assertTrue(fixture.receiver.i.isEmpty());
    }

    @Test
    void callbackFailureAfterApplyRestoresEveryTemporaryOutput() {
        final Fixture fixture = new Fixture();
        fixture.receiver.i.add(fixture.second);
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final AffineTransform firstRefBefore = new AffineTransform(fixture.firstRef.transform);
        final AffineTransform secondRefBefore = new AffineTransform(fixture.secondRef.transform);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertTrue(service.apply(snapshot.target(), plan()).status().isPresent());
                    return false;
                })
                .test(fixture.receiver);

        assertFalse(handled);
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(secondBefore, fixture.second.f);
        assertEquals(firstRefBefore, fixture.firstRef.transform);
        assertEquals(secondRefBefore, fixture.secondRef.transform);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
        assertEquals(0.75D, fixture.data.b);
        assertTrue(service.current().isEmpty());
    }

    @Test
    void connectionReplacementDuringCallbackCancelsAndRestoresHandledOutput() {
        final Fixture fixture = new Fixture();
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertTrue(service.apply(snapshot.target(), plan()).status().isPresent());
                    nativeInvocations.connect(resolver());
                    return true;
                })
                .test(fixture.receiver);

        assertFalse(handled);
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(secondBefore, fixture.second.f);
        assertTrue(service.current().isEmpty());
    }

    @Test
    void callbackThrowableFallsBackAndRestoresHandledOutput() {
        final Fixture fixture = new Fixture();
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.current().orElseThrow();
                    assertTrue(service.apply(snapshot.target(), plan()).status().isPresent());
                    throw new AssertionError("callback failed");
                })
                .test(fixture.receiver);

        assertFalse(handled);
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(secondBefore, fixture.second.f);
        assertTrue(service.current().isEmpty());
    }

    @Test
    void polygonSessionGrantsFreeRotationAndWritesArbitraryAnglesWithUndo() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.rotate = true;
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);
        final var observed = new java.util.concurrent.atomic.AtomicReference<
                dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot>();

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.currentPolygon().orElseThrow();
                    observed.set(snapshot);
                    // the host dialog granted rotation: the issued polygon bound is FREE
                    assertEquals(
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.FREE,
                            snapshot.constraints().rotationMode());
                    // a 15° placement: only valid under FREE; overflow the second item
                    final var plan = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                            32,
                            16,
                            1.0,
                            List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                                    "native-item-0", 2, 2, 15, 1.0)),
                            List.of("native-item-1"),
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.DALSOO_POLYGON,
                            java.util.Map.of("rotationMode", "FREE"));
                    final var result = service.apply(snapshot.target(), plan);
                    assertTrue(result.status().isPresent(), () -> result.toString());
                    // arbitrary angle written through the full affine path
                    assertEquals(-Math.sin(Math.toRadians(15)), fixture.first.f.getShearX(), 1e-9);
                    assertEquals(Math.cos(Math.toRadians(15)), fixture.first.f.getScaleX(), 1e-9);
                    assertEquals(List.of(fixture.second), fixture.receiver.i);
                    return false; // unhandled: everything must restore (undo)
                })
                .test(fixture.receiver);

        assertFalse(handled);
        assertEquals(firstBefore, fixture.first.f);
        assertEquals(firstBefore, fixture.firstRef.transform);
        assertTrue(fixture.receiver.i.isEmpty());
        assertTrue(service.currentPolygon().isEmpty());
    }

    @Test
    void polygonSessionForbidsRotationWhenNativeDialogDisallowsIt() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.rotate = false;
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());
        final RuntimeTextureAtlasLayoutService service =
                service(new TextureAtlasLayoutCoordinator(), nativeInvocations);

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final var snapshot = service.currentPolygon().orElseThrow();
                    assertEquals(
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.NONE,
                            snapshot.constraints().rotationMode());
                    // a rotated placement must be rejected before any host write
                    final var plan = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                            32,
                            16,
                            1.0,
                            List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                                    "native-item-0", 2, 2, 15, 1.0)),
                            List.of("native-item-1"),
                            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.DALSOO_POLYGON,
                            java.util.Map.of("rotationMode", "FREE"));
                    final var result = service.apply(snapshot.target(), plan);
                    assertTrue(result.failureCode().isPresent());
                    assertEquals(
                            "PLAN_INVALID", result.failureCode().orElseThrow().name());
                    return true;
                })
                .test(fixture.receiver);

        // nothing was applied: the invocation is unhandled and the native
        // fallback runs - the invalid plan never reached the host
        assertFalse(handled);
        assertTrue(fixture.receiver.i.isEmpty());
    }

    @Test
    void nestedInvocationDeclinesWithoutRunningNestedCallback() {
        final Fixture fixture = new Fixture();
        final AtomicInteger nestedCalls = new AtomicInteger();
        final TextureAtlasNativeInvocationCoordinator nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
        nativeInvocations.connect(resolver());

        final boolean handled = nativeInvocations
                .ingress(() -> {
                    final boolean nested = nativeInvocations
                            .ingress(() -> {
                                nestedCalls.incrementAndGet();
                                return true;
                            })
                            .test(fixture.receiver);
                    assertFalse(nested);
                    return false;
                })
                .test(fixture.receiver);

        assertFalse(handled);
        assertEquals(0, nestedCalls.get());
    }

    @Test
    void nativeRectangleAndPolygonApplyUseCoordinatorBrokerForVetoLifecycleAndRejection() {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker = new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.test.texture-atlas.native.lifecycle");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final var vetoApply = new java.util.concurrent.atomic.AtomicBoolean(false);
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                        phases.add("veto:" + event.operation());
                        if (vetoApply.get()) {
                            event.cancel("locked");
                        }
                    });
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            final var layoutCoordinator = new TextureAtlasLayoutCoordinator();
            // Production path: attach broker only on coordinator, never on service.
            layoutCoordinator.attachEventBroker(broker);
            final var nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
            nativeInvocations.connect(resolver());
            final var service = service(layoutCoordinator, nativeInvocations);

            final var polygonPlan = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                    32,
                    16,
                    1.0,
                    List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                            "native-item-0", 2, 2, 0, 1.0)),
                    List.of("native-item-1"),
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.DALSOO_POLYGON,
                    Map.of("rotationMode", "NONE"));

            // 1. Validation failures must not trigger BeforeVeto or lifecycle events.
            final Fixture invalidFixture = new Fixture();
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var rectSnap = service.current().orElseThrow();
                        final var badRect = new TextureAtlasLayoutPlan(
                                16, 16, 1, List.of(new TextureAtlasPlacement("native-item-0", 0, 1, 1, 4, 3, false)));
                        assertEquals(
                                Optional.of(
                                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode
                                                .PLAN_INVALID),
                                service.apply(rectSnap.target(), badRect).failureCode());
                        final var polySnap = service.currentPolygon().orElseThrow();
                        final var badPoly = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                                32,
                                16,
                                1.0,
                                List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                                        "native-item-0", 2, 2, 45, 1.0)),
                                List.of("native-item-1"),
                                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.DALSOO_POLYGON,
                                Map.of());
                        assertEquals(
                                Optional.of(
                                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode
                                                .PLAN_INVALID),
                                service.apply(polySnap.target(), badPoly).failureCode());
                        return true;
                    })
                    .test(invalidFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(List.of(), List.copyOf(phases));

            // 2. Vetoed rectangle and polygon native applies leave state untouched and publish no Before/On/After.
            vetoApply.set(true);
            final Fixture vetoRectFixture = new Fixture();
            final AffineTransform rectBefore = new AffineTransform(vetoRectFixture.first.f);
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.current().orElseThrow();
                        final var result = service.apply(snap.target(), plan());
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode.VETOED),
                                result.failureCode());
                        return true;
                    })
                    .test(vetoRectFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(rectBefore, vetoRectFixture.first.f);
            assertEquals(List.of("veto:APPLY_LAYOUT"), List.copyOf(phases));

            phases.clear();
            final Fixture vetoPolyFixture = new Fixture();
            final AffineTransform polyBefore = new AffineTransform(vetoPolyFixture.first.f);
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.currentPolygon().orElseThrow();
                        final var result = service.apply(snap.target(), polygonPlan);
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode.VETOED),
                                result.failureCode());
                        return true;
                    })
                    .test(vetoPolyFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(polyBefore, vetoPolyFixture.first.f);
            assertEquals(List.of("veto:APPLY_LAYOUT"), List.copyOf(phases));

            // 3. Successful rectangle and polygon native applies publish Before -> On -> After(true).
            vetoApply.set(false);
            phases.clear();
            final Fixture okRectFixture = new Fixture();
            assertTrue(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.current().orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus.APPLIED),
                                service.apply(snap.target(), plan()).status());
                        return true;
                    })
                    .test(okRectFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));

            phases.clear();
            final Fixture okPolyFixture = new Fixture();
            assertTrue(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.currentPolygon().orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus.APPLIED),
                                service.apply(snap.target(), polygonPlan).status());
                        return true;
                    })
                    .test(okPolyFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));

            // 4. Native rejection (readback mismatch) skips On and publishes After(false).
            phases.clear();
            final Fixture rejectedRectFixture = new Fixture();
            rejectedRectFixture.firstRef.ignoreWrites = true;
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.current().orElseThrow();
                        assertEquals(
                                Optional.of(
                                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode
                                                .PROVIDER_REJECTED),
                                service.apply(snap.target(), plan()).failureCode());
                        return true;
                    })
                    .test(rejectedRectFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "after:APPLY_LAYOUT:false"),
                    List.copyOf(phases));

            phases.clear();
            final Fixture rejectedPolyFixture = new Fixture();
            rejectedPolyFixture.firstRef.ignoreWrites = true;
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = service.currentPolygon().orElseThrow();
                        assertEquals(
                                Optional.of(
                                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode
                                                .PROVIDER_REJECTED),
                                service.apply(snap.target(), polygonPlan).failureCode());
                        return true;
                    })
                    .test(rejectedPolyFixture.receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "after:APPLY_LAYOUT:false"),
                    List.copyOf(phases));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void cubismFacadeAssembledServicePublishesNativeRectangleAndPolygonLifecycleViaCoordinatorBroker() {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker = new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.test.texture-atlas.facade.lifecycle");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final var vetoApply = new java.util.concurrent.atomic.AtomicBoolean(false);
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                        phases.add("veto:" + event.operation());
                        if (vetoApply.get()) {
                            event.cancel("facade-locked");
                        }
                    });
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            final var layoutCoordinator = new TextureAtlasLayoutCoordinator();
            layoutCoordinator.attachEventBroker(broker);
            final var nativeInvocations = new TextureAtlasNativeInvocationCoordinator();
            nativeInvocations.connect(resolver());
            final var gate = new CubismPermissionGate(
                    "plugin.facade-atlas",
                    List.of(
                            permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION),
                            permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION)),
                    ignored -> {},
                    Clock.systemUTC());
            final var facade = dev.turboism.adapter.cubism.CubismFacadeImpl.builder(
                            dev.turboism.testkit.RecordingHostSnapshotSource.empty(), gate)
                    .textureAtlasLayouts(layoutCoordinator)
                    .nativeInvocations(nativeInvocations)
                    .build();

            final var polygonPlan = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan(
                    32,
                    16,
                    1.0,
                    List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement(
                            "native-item-0", 2, 2, 0, 1.0)),
                    List.of("native-item-1"),
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend.DALSOO_POLYGON,
                    Map.of("rotationMode", "NONE"));

            // Vetoed rectangle and polygon applies through CubismFacadeImpl.
            vetoApply.set(true);
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = facade.textureAtlasLayouts().current().orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode.VETOED),
                                facade.textureAtlasLayouts()
                                        .apply(snap.target(), plan())
                                        .failureCode());
                        return true;
                    })
                    .test(new Fixture().receiver));
            assertFalse(nativeInvocations
                    .ingress(() -> {
                        final var snap = facade.textureAtlasPolygonLayouts()
                                .currentPolygon()
                                .orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode.VETOED),
                                facade.textureAtlasPolygonLayouts()
                                        .apply(snap.target(), polygonPlan)
                                        .failureCode());
                        return true;
                    })
                    .test(new Fixture().receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(List.of("veto:APPLY_LAYOUT", "veto:APPLY_LAYOUT"), List.copyOf(phases));

            // Allowed rectangle and polygon applies through CubismFacadeImpl.
            vetoApply.set(false);
            phases.clear();
            assertTrue(nativeInvocations
                    .ingress(() -> {
                        final var snap = facade.textureAtlasLayouts().current().orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus.APPLIED),
                                facade.textureAtlasLayouts()
                                        .apply(snap.target(), plan())
                                        .status());
                        return true;
                    })
                    .test(new Fixture().receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));

            phases.clear();
            assertTrue(nativeInvocations
                    .ingress(() -> {
                        final var snap = facade.textureAtlasPolygonLayouts()
                                .currentPolygon()
                                .orElseThrow();
                        assertEquals(
                                Optional.of(dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus.APPLIED),
                                facade.textureAtlasPolygonLayouts()
                                        .apply(snap.target(), polygonPlan)
                                        .status());
                        return true;
                    })
                    .test(new Fixture().receiver));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));
        } finally {
            scheduler.shutdown();
        }
    }

    private static TextureAtlasLayoutPlan plan() {
        return new TextureAtlasLayoutPlan(
                32,
                16,
                1,
                List.of(
                        new TextureAtlasPlacement("native-item-0", 0, 1, 1, 4, 3, false),
                        new TextureAtlasPlacement("native-item-1", 0, 7, 1, 2, 2, false)));
    }

    private static RuntimeTextureAtlasLayoutService service(
            final TextureAtlasLayoutCoordinator persistent,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations) {
        final List<CubismFacadeAuditEvent> audit = new ArrayList<>();
        final List<PluginPermission> permissions = List.of(
                permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION),
                permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION));
        return new RuntimeTextureAtlasLayoutService(
                persistent,
                new CubismPermissionGate("plugin.texture-atlas", permissions, audit::add, Clock.systemUTC()),
                nativeInvocations);
    }

    private static PluginPermission permission(final String id) {
        return Stubs.permission(id, "test", "test");
    }

    public static dev.turboism.mapping.verification.resolver.VerifiedMemberResolver nativeResolver() {
        return resolver();
    }

    public static Fixture createFixture() {
        return new Fixture();
    }

    private static dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver() {
        final String receiver = internal(Receiver.class);
        final String settings = internal(Settings.class);
        final String data = internal(Data.class);
        final String item = internal(Item.class);
        final String rect = internal(Rect.class);
        final String affine = internal(Affine.class);
        final String impl = internal(Impl.class);
        final String container = internal(Container.class);
        final String layerRef = internal(LayerRef.class);
        final String editorAffine = internal(EditorAffine.class);
        final String layerIdentity = internal(LayerIdentity.class);
        final String guid = internal(Guid.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector(VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_CLASS, receiver),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_SETTINGS,
                        receiver,
                        "b",
                        "L" + settings + ";",
                        0),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_DATA, receiver, "c", "L" + data + ";", 0),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_OVERFLOW,
                        receiver,
                        "i",
                        "Ljava/util/ArrayList;",
                        0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_MARGIN, settings, "a", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_ROTATE, settings, "b", "()Z"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_MODEL_IMAGE, settings, "c", "()Z"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_SCALE, settings, "d", "()D"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_ITEMS, data, "b", "()Ljava/util/ArrayList;"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_WIDTH, data, "c", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_HEIGHT, data, "d", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_SCALE, data, "a", "(D)V"),
                StaticSelector.field(VerifiedTextureAtlasNativeInvocationAdapter.DATA_CURRENT_SCALE, data, "b", "D", 0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_IMPL, data, "a", "()L" + impl + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.IMPL_CONTAINER, impl, "b", "()L" + container + ";"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.CONTAINER_CHILDREN,
                        container,
                        "getChildren",
                        "()[L" + layerRef + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_SCALE, item, "c", "()D"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_RECT, item, "h", "()L" + rect + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_MODEL_RECT, item, "e", "()L" + rect + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_WIDTH, item, "f", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_HEIGHT, item, "g", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_TRANSFORM, item, "a", "(L" + affine + ";)V"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_EDIT_LAYER, item, "a", "()Ljava/lang/Object;"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.EDIT_LAYER_DRAW_DATA_SHAPES,
                        layerIdentity,
                        "shapes",
                        "()Ljava/util/List;"),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.ITEM_CURRENT_TRANSFORM,
                        item,
                        "f",
                        "L" + affine + ";",
                        0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_X, rect, "getX", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_Y, rect, "getY", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_WIDTH, rect, "getWidth", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_HEIGHT, rect, "getHeight", "()F"),
                StaticSelector.constructor(
                        VerifiedTextureAtlasNativeInvocationAdapter.AFFINE_CREATE,
                        affine,
                        "(Ljava/awt/geom/AffineTransform;)V",
                        StaticSelector.ACCESS_PUBLIC),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_LAYER,
                        layerRef,
                        "getLayer",
                        "()Ljava/lang/Object;"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_TRANSFORM,
                        layerRef,
                        "getTransformToParent",
                        "()L" + editorAffine + ";"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_SET_TRANSFORM,
                        layerRef,
                        "setTransformToParent",
                        "(L" + editorAffine + ";)V"),
                method(
                        "cubism.texture-atlas.scale-lock.edit-layer-data",
                        layerIdentity,
                        "data",
                        "()L" + layerIdentity + ";"),
                method(
                        "cubism.texture-atlas.data-model.model-source",
                        layerIdentity,
                        "data",
                        "()L" + layerIdentity + ";"),
                method(
                        TextureAtlasScaleLockEditor.DATA_MODEL_DOCUMENT,
                        layerIdentity,
                        "data",
                        "()L" + layerIdentity + ";"),
                method("cubism.editor-model.model-source.guid", layerIdentity, "model", "()L" + guid + ";"),
                method(
                        TextureAtlasModelImageOutline.EDIT_LAYER_IMAGE,
                        layerIdentity,
                        "data",
                        "()L" + layerIdentity + ";"),
                method("cubism.texture-atlas.image.guid", layerIdentity, "image", "()L" + guid + ";"),
                method("cubism.editor-model.guid.value", guid, "value", "()Ljava/lang/String;"),
                StaticSelector.constructor(
                        VerifiedTextureAtlasNativeInvocationAdapter.EDITOR_AFFINE_CREATE,
                        editorAffine,
                        "(Ljava/awt/geom/AffineTransform;)V",
                        StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasNativeInvocationAdapter.CAPABILITY_ID),
                selectors,
                Receiver.class.getClassLoader());
    }

    private static StaticSelector method(String alias, String owner, String name, String descriptor) {
        return StaticSelector.method(alias, owner, name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static final class RecordingProvider implements TextureAtlasLayoutProvider {
        final AtomicInteger currentCount = new AtomicInteger();
        final AtomicInteger applyCount = new AtomicInteger();

        @Override
        public Optional<TextureAtlasAuthoringState> current() {
            currentCount.incrementAndGet();
            return Optional.empty();
        }

        @Override
        public ApplyOutcome apply(TextureAtlasAuthoringState expected, TextureAtlasLayoutPlan plan) {
            applyCount.incrementAndGet();
            return ApplyOutcome.REJECTED;
        }
    }

    public static final class Receiver {
        private final Settings b;
        private final Data c;
        private final ArrayList<Item> i = new ArrayList<>();

        Receiver(Settings settings, Data data) {
            b = settings;
            c = data;
        }
    }

    public static final class Settings {
        double scale = 1D;
        boolean rotate;
        boolean modelImage;

        public int a() {
            return 1;
        }

        public boolean b() {
            return rotate;
        }

        public boolean c() {
            return modelImage;
        }

        public double d() {
            return scale;
        }
    }

    public static final class Data {
        private double b = 0.75D;
        private final ArrayList<Item> items;
        private final Impl impl;

        Data(ArrayList<Item> items, Impl impl) {
            this.items = items;
            this.impl = impl;
        }

        public Impl a() {
            return impl;
        }

        public void a(double value) {
            b = value;
        }

        public ArrayList<Item> b() {
            return items;
        }

        public int c() {
            return 32;
        }

        public int d() {
            return 16;
        }
    }

    public static final class Item {
        private Affine f;
        private double q = 1D;

        public double c() {
            return q;
        }

        private Rect rect;
        private boolean failMeshRead;
        private int fullWidth = 12, fullHeight = 10;
        private final LayerIdentity layer;

        Item(float width, float height, double x) {
            rect = new Rect(0, 0, width, height);
            f = new Affine(AffineTransform.getTranslateInstance(x, 0));
            layer = new LayerIdentity(
                    new Guid(Double.toString(x)),
                    new ArrayList<>(),
                    new BufferedImage(fullWidth, fullHeight, BufferedImage.TYPE_INT_ARGB));
        }

        public Object a() {
            return layer;
        }

        public void a(Affine value) {
            f = value;
        }

        public Rect e() {
            return rect;
        }

        public int f() {
            return fullWidth;
        }

        public int g() {
            return fullHeight;
        }

        public Rect h() {
            if (failMeshRead) throw new IllegalStateException("mesh rect must not be read for full-image layout");
            return rect;
        }
    }

    public record LayerIdentity(Guid image, List<Shape> shapes, BufferedImage pixels, AtomicInteger imageReads) {
        private static final String MODEL_GUID = "model-guid";

        LayerIdentity(Guid image, List<Shape> shapes, BufferedImage pixels) {
            this(image, shapes, pixels, new AtomicInteger());
        }

        public Guid model() {
            return new Guid(MODEL_GUID);
        }

        public LayerIdentity data() {
            return this;
        }

        public LayerIdentity getFilteredImage() {
            return this;
        }

        public LayerIdentity getImage() {
            return this;
        }

        public BufferedImage getJBufferedImage() {
            imageReads.incrementAndGet();
            return pixels;
        }
    }

    public record Guid(String value) {}

    public static final class Rect {
        final float x, y, width, height;

        Rect(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }

        public float getWidth() {
            return width;
        }

        public float getHeight() {
            return height;
        }
    }

    public static final class Affine extends AffineTransform {
        public Affine(AffineTransform value) {
            super(value);
        }
    }

    public static final class EditorAffine extends AffineTransform {
        public EditorAffine(AffineTransform value) {
            super(value);
        }
    }

    public static final class LayerRef {
        private final Object layer;
        private EditorAffine transform;
        private boolean ignoreWrites;
        private boolean failNextWrite;
        private boolean shiftNextWrite;

        LayerRef(Object layer, EditorAffine transform) {
            this.layer = layer;
            this.transform = transform;
        }

        public Object getLayer() {
            return layer;
        }

        public EditorAffine getTransformToParent() {
            return transform;
        }

        public void setTransformToParent(EditorAffine value) {
            if (failNextWrite) {
                failNextWrite = false;
                throw new IllegalStateException("injected write failure");
            }
            if (ignoreWrites) return;
            try {
                // Native LayerRef stores the inverse; its getter inverts it again.
                transform = new EditorAffine(value.createInverse().createInverse());
            } catch (java.awt.geom.NoninvertibleTransformException failure) {
                throw new IllegalArgumentException(failure);
            }
            if (shiftNextWrite) {
                shiftNextWrite = false;
                transform.preConcatenate(AffineTransform.getTranslateInstance(0.5, 0));
            }
        }
    }

    public static final class Container {
        private final LayerRef[] children;

        Container(LayerRef[] children) {
            this.children = children;
        }

        public LayerRef[] getChildren() {
            return children;
        }
    }

    public static final class Impl {
        private final Container container;

        Impl(Container container) {
            this.container = container;
        }

        public Container b() {
            return container;
        }
    }

    public static final class Fixture {
        final Item first = new Item(4, 3, 3);
        final Item second = new Item(2, 2, 9);
        final LayerRef firstRef = new LayerRef(first.layer, new EditorAffine(first.f));
        final LayerRef secondRef = new LayerRef(second.layer, new EditorAffine(second.f));
        final Data data = new Data(
                new ArrayList<>(List.of(first, second)), new Impl(new Container(new LayerRef[] {firstRef, secondRef})));
        final Receiver receiver = new Receiver(new Settings(), data);

        public Receiver receiver() {
            return receiver;
        }

        public AffineTransform firstTransform() {
            return new AffineTransform(first.f);
        }

        public void setIgnoreWrites(final boolean ignore) {
            firstRef.ignoreWrites = ignore;
        }
    }

    @Test
    void callbackFatalErrorPropagatesAndRestoresNativeSession() {
        final Fixture fixture = new Fixture();
        fixture.receiver.i.add(fixture.second);
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);

        final OutOfMemoryError oom = new OutOfMemoryError("synthetic OOM in callback");
        final OutOfMemoryError thrownOom = org.junit.jupiter.api.Assertions.assertThrows(
                OutOfMemoryError.class,
                () -> coordinator
                        .ingress(() -> {
                            final var snapshot = service.current().orElseThrow();
                            service.apply(snapshot.target(), plan());
                            org.junit.jupiter.api.Assertions.assertNotEquals(
                                    firstBefore, fixture.first.f, "State must be mutated before failure");
                            throw oom;
                        })
                        .test(fixture.receiver));
        org.junit.jupiter.api.Assertions.assertSame(oom, thrownOom);
        assertEquals(firstBefore, fixture.first.f, "first must be restored after fatal");
        assertEquals(firstBefore, fixture.firstRef.transform, "firstRef must be restored after fatal");
        assertEquals(secondBefore, fixture.second.f, "second must be restored after fatal");
        assertEquals(secondBefore, fixture.secondRef.transform, "secondRef must be restored after fatal");
        assertTrue(coordinator.current().isEmpty(), "active invocation must be empty after fatal");

        final ThreadDeath death = new ThreadDeath();
        final ThreadDeath thrownDeath = org.junit.jupiter.api.Assertions.assertThrows(
                ThreadDeath.class,
                () -> coordinator
                        .ingress(() -> {
                            final var snapshot = service.current().orElseThrow();
                            service.apply(snapshot.target(), plan());
                            throw death;
                        })
                        .test(fixture.receiver));
        org.junit.jupiter.api.Assertions.assertSame(death, thrownDeath);
        assertEquals(firstBefore, fixture.first.f);
        assertTrue(coordinator.current().isEmpty(), "active invocation must be empty after fatal");
    }

    @Test
    void callbackFatalWithRestoreFailureKeepsFatalPrimaryAndAttemptsRestore() {
        final Fixture fixture = new Fixture();
        fixture.receiver.i.add(fixture.second);
        final AffineTransform firstBefore = new AffineTransform(fixture.first.f);
        final AffineTransform secondBefore = new AffineTransform(fixture.second.f);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);

        final OutOfMemoryError oom = new OutOfMemoryError("callback fatal");
        final OutOfMemoryError thrown = org.junit.jupiter.api.Assertions.assertThrows(
                OutOfMemoryError.class,
                () -> coordinator
                        .ingress(() -> {
                            final var snapshot = service.current().orElseThrow();
                            service.apply(snapshot.target(), plan());
                            org.junit.jupiter.api.Assertions.assertNotEquals(
                                    firstBefore, fixture.first.f, "State must be mutated before failure");
                            // Now cause restore of firstRef to throw RuntimeException
                            fixture.firstRef.failNextWrite = true;
                            throw oom;
                        })
                        .test(fixture.receiver));

        org.junit.jupiter.api.Assertions.assertSame(oom, thrown, "Fatal error must remain primary when restore fails");
        assertEquals(1, thrown.getSuppressed().length, "Restore failure must be suppressed onto fatal");
        assertTrue(thrown.getSuppressed()[0] instanceof RuntimeException);
        assertFalse(fixture.firstRef.failNextWrite, "Restore must have been attempted on firstRef");
        assertEquals(secondBefore, fixture.second.f, "second must be restored despite firstRef failure");
        assertEquals(secondBefore, fixture.secondRef.transform, "secondRef must be restored despite firstRef failure");
        assertTrue(coordinator.current().isEmpty(), "active invocation must be empty after fatal");
    }

    @Test
    void callbackContainableFailuresFallBackToFalseAndRestore() {
        final Fixture fixture = new Fixture();
        final AffineTransform before = new AffineTransform(fixture.first.f);
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());

        // Ordinary RuntimeException
        assertFalse(coordinator
                .ingress(() -> {
                    throw new IllegalStateException("normal callback exception");
                })
                .test(fixture.receiver));
        assertEquals(before, fixture.first.f);

        // Containable LinkageError
        assertFalse(coordinator
                .ingress(() -> {
                    throw new NoClassDefFoundError("simulated linkage failure");
                })
                .test(fixture.receiver));
        assertEquals(before, fixture.first.f);
    }

    @Test
    void modelImageModeSkipsImageScanInOpenAndScansOnDemandInPolygonState() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.modelImage = true;
        fixture.first.layer.pixels().setRGB(2, 2, 0xFF00FF00);
        fixture.second.layer.pixels().setRGB(1, 1, 0xFF00FF00);

        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);

        final var readsBeforePolygon = new ArrayList<Integer>();
        final var readsAfterFirstPolygon = new ArrayList<Integer>();
        final var readsAfterSecondPolygon = new ArrayList<Integer>();
        coordinator
                .ingress(() -> {
                    service.current().orElseThrow();
                    readsBeforePolygon.add(fixture.first.layer.imageReads().get());
                    readsBeforePolygon.add(fixture.second.layer.imageReads().get());

                    final var polygon = service.currentPolygon().orElseThrow();
                    assertEquals(2, polygon.items().size());
                    readsAfterFirstPolygon.add(fixture.first.layer.imageReads().get());
                    readsAfterFirstPolygon.add(fixture.second.layer.imageReads().get());

                    // Calling currentPolygon again within the same session must reuse cached outlines.
                    service.currentPolygon().orElseThrow();
                    readsAfterSecondPolygon.add(fixture.first.layer.imageReads().get());
                    readsAfterSecondPolygon.add(
                            fixture.second.layer.imageReads().get());
                    return false;
                })
                .test(fixture.receiver);

        assertEquals(List.of(0, 0), readsBeforePolygon, "modelImage=true must not read images during open()");
        assertEquals(List.of(1, 1), readsAfterFirstPolygon, "polygonState() must scan images once on demand");
        assertEquals(List.of(1, 1), readsAfterSecondPolygon, "repeated polygonState() must not rescan images");
    }

    @Test
    void meshModeReusesScannedOccupancyGridWithoutRescanningInPolygonState() {
        final Fixture fixture = new Fixture();
        fixture.receiver.b.modelImage = false;
        // Shrink meshRect inside the full image so open() must scan for pixels outside meshRect
        fixture.first.rect = new Rect(1, 1, 3, 3);
        fixture.first.layer.shapes().add(new Rectangle2D.Double(1, 1, 3, 3));
        final BufferedImage pixels = fixture.first.layer.pixels();
        final int edge = pixels.getWidth() - 1;
        final int bottom = pixels.getHeight() - 1;
        pixels.setRGB(edge, bottom, 0x01000000);

        // Give second item a meshRect that already covers the full image -> open() should skip scanning it
        fixture.second.rect = new Rect(0, 0, fixture.second.fullWidth, fixture.second.fullHeight);

        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var service = service(new TextureAtlasLayoutCoordinator(), coordinator);

        final var readsAfterOpen = new ArrayList<Integer>();
        final var readsAfterPolygon = new ArrayList<Integer>();
        final var rectItemRef = new java.util.concurrent.atomic.AtomicReference<
                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem>();
        final var polygonItemRef = new java.util.concurrent.atomic.AtomicReference<TextureAtlasPolygonItem>();

        coordinator
                .ingress(() -> {
                    rectItemRef.set(service.current().orElseThrow().items().get(0));
                    readsAfterOpen.add(fixture.first.layer.imageReads().get());
                    readsAfterOpen.add(fixture.second.layer.imageReads().get());

                    polygonItemRef.set(
                            service.currentPolygon().orElseThrow().items().get(0));
                    readsAfterPolygon.add(fixture.first.layer.imageReads().get());
                    readsAfterPolygon.add(fixture.second.layer.imageReads().get());
                    return false;
                })
                .test(fixture.receiver);

        assertEquals(List.of(1, 0), readsAfterOpen, "open() scans only items whose meshRect does not cover full image");
        assertEquals(
                List.of(1, 1),
                readsAfterPolygon,
                "polygonState() reuses cached grid for first item and scans second item on demand");
        assertEquals(edge + 1 - 1, rectItemRef.get().width(), "sourceRect must include faint pixel outside meshRect");
        assertEquals(
                bottom + 1 - 1, rectItemRef.get().height(), "sourceRect must include faint pixel outside meshRect");
        assertEquals(2, polygonItemRef.get().outline().rings().size());
    }
}
