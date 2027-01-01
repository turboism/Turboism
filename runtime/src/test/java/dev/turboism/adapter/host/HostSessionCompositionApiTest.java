package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.ingress.HostRuntimeIngress;
import dev.turboism.kernel.context.CorePluginContext;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HostSessionCompositionApiTest {

    @Test
    void publicCompositionCannotInjectArbitraryConnectorOrAdapterBundle() throws ReflectiveOperationException {
        assertEquals(
                Set.of(
                        signature(HostInstanceSource.class),
                        signature(HostInstanceSource.class, java.util.Locale.class),
                        signature(HostInstanceSource.class, java.util.function.Supplier.class),
                        signature(
                                HostInstanceSource.class,
                                java.util.Locale.class,
                                dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection.Persistence
                                        .class),
                        signature(
                                HostInstanceSource.class,
                                java.util.function.Supplier.class,
                                dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection.Persistence
                                        .class)),
                publicConstructorSignatures(HostSession.class));
        assertEquals(
                Set.of(
                        signature(),
                        signature(java.util.Locale.class),
                        signature(java.util.function.Supplier.class),
                        signature(
                                java.util.Locale.class,
                                dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection.Persistence
                                        .class),
                        signature(
                                java.util.function.Supplier.class,
                                dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection.Persistence
                                        .class)),
                publicConstructorSignatures(HostRuntimeIngress.class));
        assertConstructorIsNonPublic(
                HostSession.class.getDeclaredConstructor(HostInstanceSource.class, HostAdapterConnector.class));
        assertConstructorIsNonPublic(HostRuntimeIngress.class.getDeclaredConstructor(Function.class));
        for (Constructor<?> constructor : VerifiedHostAdapterConnector.class.getDeclaredConstructors()) {
            assertConstructorIsNonPublic(constructor);
        }
        assertFalse(hasPublicConstructor(
                CorePluginContext.class, CorePluginContext.Dependencies.class, RuntimeHostAdapters.class));
        assertFalse(Modifier.isPublic(HostAdapterConnector.class.getModifiers()));
        assertFalse(Modifier.isPublic(HostAdapterConnection.class.getModifiers()));
        assertTrue(RuntimeHostAdapterAccess.class.isSealed());
        assertFalse(AutoCloseable.class.isAssignableFrom(RuntimeHostAdapterAccess.class));
        assertEquals(
                Set.of(HostSession.class, SessionRuntimeHostAdapterAccess.class),
                Set.of(RuntimeHostAdapterAccess.class.getPermittedSubclasses()));
        assertEquals(
                1,
                Arrays.stream(RuntimeHostAdapterAccess.class.getPermittedSubclasses())
                        .filter(AutoCloseable.class::isAssignableFrom)
                        .count());
        assertTrue(AutoCloseable.class.isAssignableFrom(HostSession.class));
        assertFalse(Modifier.isPublic(SessionRuntimeHostAdapterAccess.class.getModifiers()));

        assertEquals(
                Set.of(
                        "refresh():dev.turboism.adapter.host.HostSession$State",
                        "state():dev.turboism.adapter.host.HostSession$State",
                        "lastFailure():java.util.Optional",
                        "adapters():dev.turboism.adapter.RuntimeHostAdapters",
                        "cubismEditorVersion():java.util.Optional",
                        "admittedCubismGeneration():java.util.Optional",
                        "admittedCubismCapabilities():java.util.Set",
                        "modelAccess():dev.turboism.sdk.cubism.model.CubismModelAccess",
                        "currentHostSelection():dev.turboism.adapter.cubism.HostSnapshotSource$HostSelection",
                        "history():dev.turboism.sdk.cubism.history.CubismHistory",
                        "coreRuntimeInfo():dev.turboism.sdk.cubism.core.CoreRuntimeInfo",
                        "modelAppearanceSource():dev.turboism.adapter.cubism.HostSnapshotSource",
                        "parameterLifecycle():dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator",
                        "partLifecycle():dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator",
                        "textureAtlasLayouts():dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator",
                        "textureAtlasNativeInvocations():dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator",
                        "editorObjectLifecycle():dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator",
                        "nativeEditIngress():dev.turboism.adapter.cubism.editor.history.NativeEditIngressSession",
                        "projectFileLifecycle():dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator",
                        "editorLifecycleEvents():dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator",
                        "physicsEditorCoordinator():dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator",
                        "meshMirrorAxisService():dev.turboism.adapter.cubism.mesh.RuntimeMeshMirrorAxisService",
                        "meshEditUiService():dev.turboism.adapter.cubism.mesh.RuntimeMeshEditUiService",
                        "meshToolCoordinator():dev.turboism.adapter.cubism.mesh.MeshToolCoordinator",
                        "modelingSoloCoordinator():dev.turboism.adapter.cubism.modeling.ModelingSoloCoordinator",
                        "modelingToolCoordinator():dev.turboism.adapter.cubism.modeling.ModelingToolCoordinator",
                        "temporaryDeformCoordinator():dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinator",
                        "paletteAppearanceCoordinator():dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator",
                        "partsTreeCustomObjects():dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator",
                        "deformerTreeCustomObjects():dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator",
                        "mirrorRelations():dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinator",
                        "editorUiLifecycle():dev.turboism.ui.host.EditorUiHostLifecycle",
                        "editorUiContributions():dev.turboism.ui.contribution.EditorUiContributionAuthority",
                        "canvasOverlayResolver():java.util.Optional",
                        "embeddedPanelActivation():dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator",
                        "editorUiActionRouter():dev.turboism.ui.action.RuntimeEditorUiActionRouter",
                        "editorUiPluginResources():dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry",
                        "editorCommands():dev.turboism.adapter.cubism.command.EditorCommandAdapter",
                        "externalAppLink():dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService",
                        "dockMaintenance():dev.turboism.ui.panel.RuntimeDockMaintenanceCoordinator",
                        "appearanceCoordinator():dev.turboism.ui.appearance.AppearanceCoordinator",
                        "sceneTable():dev.turboism.sdk.ui.table.SceneTableService",
                        "paletteFilterSink():dev.turboism.ui.filter.PaletteFilterVisibilitySink",
                        "cubismLog():dev.turboism.sdk.runtime.CubismLogService",
                        "workspaceCoordinator():dev.turboism.ui.workspace.WorkspaceCoordinator",
                        "workspaceLayoutCoordinator():dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator",
                        "editorModelResolver():dev.turboism.mapping.verification.resolver.VerifiedMemberResolver",
                        "textureAtlasDataModelCapture():dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture",
                        "textureAtlasEditorUi():dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi",
                        "hostViewPanels():dev.turboism.ui.panel.RuntimeHostViewPanelRegistry",
                        "previewSurfaces():dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry",
                        "textureAtlasEditorSession():dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession",
                        "textureAtlasAlgorithms():dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry",
                        "textureAtlasSelection():dev.turboism.adapter.cubism.textureatlas.TextureAtlasAutoLayoutSelection",
                        "textureAtlasAutoLayoutDispatch():java.util.function.BooleanSupplier",
                        "modelObjectLifecycleEvents():dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents",
                        "meshEditLifecycleEvents():dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents",
                        "mirrorRelationLifecycleEvents():dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents",
                        "deformBrushLifecycleEvents():dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents",
                        "modelingGuideLifecycleEvents():dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents",
                        "artMeshMirrorLifecycleEvents():dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents",
                        "modelingTempSnapshotLifecycleEvents():dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents",
                        "modelingSoloLifecycleEvents():dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents",
                        "animationParameterBookmarkLifecycleEvents():dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents",
                        "boundingBoxOverlayResolver():java.util.Optional",
                        "adapterAccess():dev.turboism.adapter.host.RuntimeHostAdapterAccess",
                        "objectContextMenuHandler():dev.turboism.ui.context.NativeObjectContextMenuBridge$Handler",
                        "parameterPointMenuHandler():dev.turboism.ui.context.NativeParameterPointContextMenuBridge$Handler",
                        "attachEventBroker(dev.turboism.core.event.RuntimeEventBroker):void",
                        "close():void"),
                publicMethodSignatures(HostSession.class));
        assertEquals(
                Set.of(
                        "publish(dev.turboism.adapter.host.HostInstanceDescriptor):dev.turboism.adapter.host.HostSession$State",
                        "clear():dev.turboism.adapter.host.HostSession$State",
                        "state():dev.turboism.adapter.host.HostSession$State",
                        "lastFailure():java.util.Optional",
                        "adapters():dev.turboism.adapter.RuntimeHostAdapters",
                        "modelAccess():dev.turboism.sdk.cubism.model.CubismModelAccess",
                        "editorModelResolver():dev.turboism.mapping.verification.resolver.VerifiedMemberResolver",
                        "textureAtlasDataModelCapture():dev.turboism.adapter.cubism.textureatlas.TextureAtlasDataModelCapture",
                        "adapterAccess():dev.turboism.adapter.host.RuntimeHostAdapterAccess",
                        "close():void"),
                publicMethodSignatures(HostRuntimeIngress.class));
        assertExactAdapterAccessReturn(HostSession.class);
        assertExactAdapterAccessReturn(HostRuntimeIngress.class);
    }

    @Test
    void productionCompositionSharesSingleCoordinatorInstancesWithVerifiedConnector() throws Exception {
        try (HostSession session = new HostSession(java.util.Optional::empty)) {
            final java.lang.reflect.Field connectorField = HostSession.class.getDeclaredField("connector");
            connectorField.setAccessible(true);
            final Object connector = connectorField.get(session);

            assertSameField(connector, "editorUiPluginResources", session.editorUiPluginResources());
            assertSameField(connector, "editorUiActionRouter", session.editorUiActionRouter());
            assertSameField(connector, "embeddedPanelActivation", session.embeddedPanelActivation());
            assertSameField(connector, "dockMaintenance", session.dockMaintenance());
            assertSameField(connector, "meshToolCoordinator", session.meshToolCoordinator());
            assertSameField(connector, "modelingToolCoordinator", session.modelingToolCoordinator());
        }
    }

    private static void assertSameField(final Object owner, final String fieldName, final Object expected)
            throws ReflectiveOperationException {
        final java.lang.reflect.Field field = owner.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        org.junit.jupiter.api.Assertions.assertSame(expected, field.get(owner), () -> "Mismatched " + fieldName);
    }

    private static Set<String> publicConstructorSignatures(final Class<?> owner) {
        return Arrays.stream(owner.getConstructors())
                .map(Constructor::getParameterTypes)
                .map(HostSessionCompositionApiTest::signature)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> publicMethodSignatures(final Class<?> owner) {
        return Arrays.stream(owner.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName() + signature(method.getParameterTypes()) + ":"
                        + method.getReturnType().getName())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static String signature(final Class<?>... parameterTypes) {
        return Arrays.stream(parameterTypes).map(Class::getName).collect(Collectors.joining(",", "(", ")"));
    }

    private static void assertExactAdapterAccessReturn(final Class<?> owner) throws NoSuchMethodException {
        final Method method = owner.getDeclaredMethod("adapterAccess");
        assertEquals(RuntimeHostAdapterAccess.class, method.getReturnType());
    }

    private static void assertConstructorIsNonPublic(final Constructor<?> constructor) {
        assertFalse(Modifier.isPublic(constructor.getModifiers()), () -> constructor + " must not be public");
    }

    private static boolean hasPublicConstructor(final Class<?> type, final Class<?>... parameterTypes) {
        return Arrays.stream(type.getConstructors())
                .map(Constructor::getParameterTypes)
                .anyMatch(parameters -> Arrays.equals(parameters, parameterTypes));
    }
}
