package dev.turboism.plugin.scenepalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.table.SceneTableService;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link LoopPhaseOffsetDialog} dry-run preview, atomic apply, and
 * {@link ScenePaletteEnhancerPlugin} action/menu registration and {@code runUiTeardown} disposal.
 */
final class LoopPhaseOffsetDialogTest {

    @Test
    void dialogPreviewsCascadeAppliesAndDisposesCleanly() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display (xvfb-run)");

        final Properties bundle = new Properties();
        try (var in =
                LoopPhaseOffsetDialog.class.getResourceAsStream("/META-INF/turboism/i18n/messages_en.properties")) {
            assertNotNull(in, "messages_en.properties must be on classpath");
            bundle.load(in);
        }

        final AtomicInteger planCalls = new AtomicInteger();
        final AtomicInteger applyCalls = new AtomicInteger();
        final AnimationScene scene = fakeScene(planCalls, applyCalls);

        final AtomicReference<LoopPhaseOffsetDialog> dialogRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final LoopPhaseOffsetDialog dialog =
                    new LoopPhaseOffsetDialog(null, scene, key -> bundle.getProperty(key, key), () -> {});
            dialog.setParameters(
                    0, 60, 8, 4, AnimationLoopUnclosedPolicy.FAIL, AnimationCurveTools.LoopAnchor.MATCH_START);
            assertFalse(dialog.isApplyEnabled());

            final AnimationCyclicPhaseOffsetPlan plan = dialog.previewNow();
            assertNotNull(plan);
            assertTrue(plan.isValid());
            assertTrue(dialog.isApplyEnabled());
            assertEquals(1, planCalls.get());
            assertEquals(0, applyCalls.get());
            assertTrue(dialog.previewText().contains("+8f"));
            assertTrue(dialog.previewText().contains("+12f"));
            assertTrue(dialog.previewText().contains("+16f"));
            assertTrue(dialog.previewText().contains("C0=OK  C1=OK"));

            // Optional screenshot capture when requested via system property or env var
            final String capturePath = System.getProperty(
                    "turboism.captureDialogScreenshot", System.getenv("TURBOISM_CAPTURE_DIALOG_SCREENSHOT"));
            if (capturePath != null && !capturePath.isBlank()) {
                dialog.setVisible(true);
                dialog.validate();
                final int w = dialog.getContentPane().getWidth();
                final int h = dialog.getContentPane().getHeight();
                if (w > 0 && h > 0) {
                    final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    final Graphics2D g2 = img.createGraphics();
                    try {
                        dialog.getContentPane().paint(g2);
                    } finally {
                        g2.dispose();
                    }
                    try {
                        ImageIO.write(img, "png", new File(capturePath));
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                }
            }

            final AnimationCyclicPhaseOffsetResult result = dialog.applyNow();
            assertNotNull(result);
            assertEquals(1, applyCalls.get());
            assertTrue(dialog.previewText().contains("Applied in 1 Undo step"));
            dialog.dispose();
            dialogRef.set(dialog);
        });
        assertNotNull(dialogRef.get());
        assertFalse(dialogRef.get().isDisplayable());
    }

    @Test
    void pluginRegistersMenuActionAndDisposesDialogViaUiTeardownOnDisable() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires a display");

        final AtomicInteger planCalls = new AtomicInteger();
        final AtomicInteger applyCalls = new AtomicInteger();
        final AnimationScene scene = fakeScene(planCalls, applyCalls);

        final AtomicReference<ActionRegistry.Action> registeredAction = new AtomicReference<>();
        final AtomicInteger actionClosed = new AtomicInteger();
        final AtomicInteger menuClosed = new AtomicInteger();
        final AtomicInteger teardownCalls = new AtomicInteger();

        final ActionRegistry actions = (id, action) -> {
            registeredAction.set(action);
            return actionClosed::incrementAndGet;
        };
        final MenuRegistry menus = contribution -> menuClosed::incrementAndGet;
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                try {
                    if (SwingUtilities.isEventDispatchThread()) {
                        work.run();
                    } else {
                        SwingUtilities.invokeAndWait(work);
                    }
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                return runOnUiThread(work);
            }

            @Override
            public boolean runUiTeardown(final Runnable work, final Duration timeout) {
                teardownCalls.incrementAndGet();
                runOnUiThread(work);
                return true;
            }
        };
        final SceneTableService tableService = new SceneTableService() {
            @Override
            public void setHeader(final String tableId, final String columnId, final String label) {}

            @Override
            public void setItemPosition(final String tableId, final String itemId, final int position) {}

            @Override
            public void setItemOrder(final String tableId, final List<String> itemIds) {}
        };
        final CubismFacade cubism = fakeCubism(scene);
        final var services = PluginServices.builder()
                .install(SceneTableService.class, tableService)
                .install(ActionRegistry.class, actions)
                .install(MenuRegistry.class, menus)
                .install(UiScheduler.class, scheduler)
                .install(CubismFacade.class, cubism)
                .build();
        final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" -> services;
                    case "toString" -> "LifecycleTestContext";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final ScenePaletteEnhancerPlugin plugin = new ScenePaletteEnhancerPlugin();
        plugin.init(context);
        plugin.enable();
        assertNotNull(registeredAction.get(), "Action must be registered on enable");

        // Trigger action to open dialog, then disable plugin to verify runUiTeardown disposal
        registeredAction.get().handler().accept(null);
        plugin.disable();

        assertEquals(1, actionClosed.get());
        assertEquals(1, menuClosed.get());
        assertEquals(1, teardownCalls.get());
        plugin.shutdown();
    }

    private static AnimationScene fakeScene(final AtomicInteger planCalls, final AtomicInteger applyCalls) {
        final AnimationAttribute hairFront = fakeAttr("attr-hair-front", "ParamHairFront");
        final AnimationAttribute hairSide = fakeAttr("attr-hair-side", "ParamHairSide");
        final AnimationAttribute skirt = fakeAttr("attr-skirt", "ParamSkirt");
        final AnimationTrack track = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> "track-1";
                    case "name" -> "ModelTrack1";
                    case "attributes" -> List.of(hairFront, hairSide, skirt);
                    case "children" -> List.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final AnimationCurveTools.LoopSeamContinuity c1 = new AnimationCurveTools.LoopSeamContinuity(
                0.0, 0.0, 0.0, OptionalDouble.of(0.5), OptionalDouble.of(0.5), OptionalDouble.of(0.0), true, true);
        return (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> "scene-1";
                    case "name" -> "IdleLoop_60f";
                    case "startFrame" -> 0;
                    case "durationFrames" -> 60;
                    case "framesPerSecond" -> 30.0;
                    case "workspaceStartFrame" -> 0;
                    case "workspaceEndFrame" -> 60;
                    case "tracks" -> List.of(track);
                    case "planCyclicPhaseOffset" -> {
                        planCalls.incrementAndGet();
                        final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                        final List<AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan> plans = new ArrayList<>();
                        for (int i = 0; i < req.attributeGuids().size(); i++) {
                            plans.add(new AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan(
                                    "track-1",
                                    req.attributeGuids().get(i),
                                    AnimationAttributeKind.FLOAT,
                                    req.basePhaseOffsetFrames() + i * req.cascadeStepFrames(),
                                    3,
                                    2,
                                    List.of(),
                                    List.of(),
                                    Optional.of(c1),
                                    Optional.of(c1)));
                        }
                        yield new AnimationCyclicPhaseOffsetPlan(
                                req.loopStartFrame(),
                                req.loopEndFrame(),
                                req.basePhaseOffsetFrames(),
                                req.cascadeStepFrames(),
                                plans,
                                List.of());
                    }
                    case "applyCyclicPhaseOffset" -> {
                        applyCalls.incrementAndGet();
                        final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                        final List<AnimationCyclicPhaseOffsetResult.AttributeSummary> summaries = new ArrayList<>();
                        for (int i = 0; i < req.attributeGuids().size(); i++) {
                            summaries.add(new AnimationCyclicPhaseOffsetResult.AttributeSummary(
                                    "track-1",
                                    req.attributeGuids().get(i),
                                    req.basePhaseOffsetFrames() + i * req.cascadeStepFrames(),
                                    3,
                                    2,
                                    Optional.of(c1),
                                    Optional.of(c1)));
                        }
                        yield new AnimationCyclicPhaseOffsetResult(
                                req.loopStartFrame(),
                                req.loopEndFrame(),
                                req.basePhaseOffsetFrames(),
                                req.cascadeStepFrames(),
                                summaries.size(),
                                summaries.size() * 3,
                                summaries.size() * 2,
                                summaries);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static AnimationAttribute fakeAttr(final String guid, final String name) {
        final List<AnimationKeyframe> keys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.BEZIER, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 1.0, AnimationCurveType.BEZIER, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(60, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        return (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "editable" -> true;
                    case "keyframes" -> keys;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismFacade fakeCubism(final AnimationScene scene) {
        final AnimationDocument doc = (AnimationDocument) Proxy.newProxyInstance(
                AnimationDocument.class.getClassLoader(),
                new Class<?>[] {AnimationDocument.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "currentSceneName" -> Optional.of(scene.name());
                    case "scenes" -> List.of(scene);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "animationDocuments" -> List.of(doc);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final CubismModelAccess access = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "active" -> model;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> access;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
