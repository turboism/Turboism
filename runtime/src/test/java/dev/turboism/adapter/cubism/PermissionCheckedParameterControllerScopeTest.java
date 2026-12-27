package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/**
 * Verifies permission gating and semantic event emission for scene-level and track-level Parameter
 * Controller APIs and nested {@link AnimationAttribute} handles returned by
 * {@link AnimationTrack#paramCtrlGroupsEffect()}.
 */
final class PermissionCheckedParameterControllerScopeTest {

    @Test
    void enforcesReadWritePermissionsAndWrapsBlendAttributes() {
        final List<CubismOperationEvent> events = new CopyOnWriteArrayList<>();

        final AnimationAttribute rawBlendAttr =
                proxy(AnimationAttribute.class, (method, args) -> switch (method.getName()) {
                    case "id" -> "paramCtrlGroupBlend_head-1";
                    case "keyframes" -> List.of();
                    case "setKeyframe" -> null;
                    default -> defaultValue(method.getReturnType());
                });

        final ParameterControllers rawPc =
                proxy(ParameterControllers.class, (method, args) -> switch (method.getName()) {
                    case "controllers" -> List.of();
                    case "upsertController" -> null;
                    case "previewBake" -> new ParameterControllers.PreviewBakeResult(1, List.of("head-1"), true);
                    default -> defaultValue(method.getReturnType());
                });

        final AnimationParamCtrlGroupsEffect rawEffect = new AnimationParamCtrlGroupsEffect(
                true,
                "ParamCtrlGroups",
                List.of(new AnimationParamCtrlGroupsEffect.Group(
                        "head-1", List.of("head-1"), true, Optional.of(rawBlendAttr))),
                List.of());

        final AnimationTrack rawTrack = proxy(AnimationTrack.class, (method, args) -> switch (method.getName()) {
            case "guid" -> "track-1";
            case "parameterControllers" -> Optional.of(rawPc);
            case "paramCtrlGroupsEffect" -> Optional.of(rawEffect);
            default -> defaultValue(method.getReturnType());
        });

        final AnimationScene rawScene = proxy(AnimationScene.class, (method, args) -> switch (method.getName()) {
            case "guid" -> "scene-1";
            case "parameterControllerTracks" -> List.of(rawTrack);
            case "parameterControllerCalculationOrder" ->
                List.of(new ParameterControllers.CalculationOrderEntry("track-1", "head-1", List.of("head-1"), true));
            case "setParameterControllerCalculationOrder" -> null;
            case "previewBakeParameterControllers" ->
                new ParameterControllers.PreviewBakeResult(1, List.of("head-1"), true);
            default -> defaultValue(method.getReturnType());
        });

        // Read-only facade: reads succeed, all writes fail with CubismPermissionException
        final CubismFacadeImpl readOnlyFacade = facade(List.of(readPermission(true)), events);
        final AnimationScene roScene = new PermissionCheckedAnimationScene(readOnlyFacade, rawScene);
        assertEquals(1, roScene.parameterControllerTracks().size());
        assertEquals(1, roScene.parameterControllerCalculationOrder().size());
        assertThrows(CubismPermissionException.class, () -> roScene.setParameterControllerCalculationOrder(List.of()));
        assertThrows(CubismPermissionException.class, roScene::previewBakeParameterControllers);

        final AnimationTrack roTrack = roScene.parameterControllerTracks().get(0);
        assertTrue(roTrack.parameterControllers().isPresent());
        assertEquals(List.of(), roTrack.parameterControllers().orElseThrow().controllers());
        assertThrows(
                CubismPermissionException.class,
                () -> roTrack.parameterControllers()
                        .orElseThrow()
                        .upsertController(new ParameterControllers.ControllerSpec(
                                null, "C1", ParameterControllerKind.SINGLE_POINT, true, List.of(), null)));

        final AnimationParamCtrlGroupsEffect roEffect =
                roTrack.paramCtrlGroupsEffect().orElseThrow();
        final AnimationAttribute roBlendAttr =
                roEffect.groups().get(0).blendAttribute().orElseThrow();
        assertEquals(List.of(), roBlendAttr.keyframes());
        assertThrows(CubismPermissionException.class, () -> roBlendAttr.setKeyframe(5, 0.5));

        // Read+write facade: writes succeed and emit expected semantic operations
        final CubismFacadeImpl rwFacade = facade(List.of(readPermission(true), writePermission(true)), events);
        final AnimationScene rwScene = new PermissionCheckedAnimationScene(rwFacade, rawScene);
        rwScene.setParameterControllerCalculationOrder(
                List.of(new ParameterControllers.CalculationOrderUpdate("head-1", false)));
        final ParameterControllers.PreviewBakeResult bakeResult = rwScene.previewBakeParameterControllers();
        assertTrue(bakeResult.succeeded());

        final AnimationTrack rwTrack = rwScene.parameterControllerTracks().get(0);
        rwTrack.parameterControllers()
                .orElseThrow()
                .upsertController(new ParameterControllers.ControllerSpec(
                        null, "C1", ParameterControllerKind.SINGLE_POINT, true, List.of(), null));

        final List<CubismOperation> ops =
                events.stream().map(CubismOperationEvent::operation).toList();
        assertTrue(ops.contains(CubismOperation.MANAGE_PARAMETER_CONTROLLERS));
        assertTrue(ops.contains(CubismOperation.BAKE_PARAMETER_CONTROLLERS));
    }

    private static CubismFacadeImpl facade(
            final List<dev.turboism.sdk.permission.PluginPermission> permissions,
            final List<CubismOperationEvent> sink) {
        final dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator lifecycle =
                new dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("test.paramctrl"),
                        List.of(new dev.turboism.sdk.cubism.hook.SemanticOperationHooks() {
                            @Override
                            public void beforeCubismOperation(final CubismOperationEvent event) {
                                sink.add(event);
                            }
                        }),
                        CubismFacadeTestFixtures.logger()));
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate("test.paramctrl", permissions, ignored -> {}, FIXED_CLOCK))
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build();
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(
            final Class<T> iface,
            final java.util.function.BiFunction<java.lang.reflect.Method, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> handler.apply(m, a));
    }

    private static Object defaultValue(final Class<?> returnType) {
        if (returnType == boolean.class) return false;
        if (returnType == int.class) return 0;
        if (returnType == double.class) return 0.0;
        if (returnType == Optional.class) return Optional.empty();
        if (returnType == List.class) return List.of();
        return null;
    }
}
