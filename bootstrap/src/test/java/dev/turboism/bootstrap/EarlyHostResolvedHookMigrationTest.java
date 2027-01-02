package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.filechooser.NativeFileChooserHistoryBridge;
import dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge;
import dev.turboism.adapter.cubism.physics.NativePhysicsEditorBridge;
import dev.turboism.automesh.host.AutoMeshFunnel;
import dev.turboism.automesh.host.NativeAutoMeshBridge;
import dev.turboism.bootstrap.contributor.export.ExportSettingsHookContributor;
import dev.turboism.bootstrap.contributor.lifecycle.ProjectLifecycleHookContributor;
import dev.turboism.bootstrap.contributor.mesh.AutoMeshGuardHookContributor;
import dev.turboism.bootstrap.contributor.modeling.DeformerColorHookContributor;
import dev.turboism.bootstrap.contributor.modeling.ModelingGuideHookContributor;
import dev.turboism.bootstrap.contributor.physics.PhysicsEditorHookContributor;
import dev.turboism.bootstrap.contributor.physics.PhysicsOpenHookContributor;
import dev.turboism.bootstrap.contributor.ui.ControlAppearanceHookContributor;
import dev.turboism.bootstrap.contributor.ui.DockTabPopupHookContributor;
import dev.turboism.bootstrap.contributor.ui.FileChooserHistoryHookContributor;
import dev.turboism.bootstrap.contributor.ui.FloatingFrameDisposeHookContributor;
import dev.turboism.bootstrap.contributor.ui.FloatingTabCloseHookContributor;
import dev.turboism.bootstrap.contributor.ui.ObjectContextMenuHookContributor;
import dev.turboism.bootstrap.contributor.ui.SlidableIntDragHookContributor;
import dev.turboism.bootstrap.pipeline.HookManifest;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.exportsettings.host.NativeExportSettingsDialogBridge;
import dev.turboism.ui.appearance.control.NativeDeformerControlRowAppearanceBridge;
import dev.turboism.ui.appearance.control.NativeDeformerTreeAppearanceBridge;
import dev.turboism.ui.appearance.control.NativeParameterAppearanceBridge;
import dev.turboism.ui.appearance.control.NativePartTreeAppearanceBridge;
import dev.turboism.ui.context.NativeObjectContextMenuBridge;
import dev.turboism.ui.context.NativeParameterPointContextMenuBridge;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import org.junit.jupiter.api.Test;

/**
 * Verifies the migration of runtime-independent contributors to {@link HookContributor.Phase#HOST_RESOLVED},
 * explicit {@link HookContributor#hasPrecaptureTargets()} opt-out across in-tree non-declarative contributors,
 * and strict no-op passthrough semantics for all Group B native bridges while unbound.
 */
final class EarlyHostResolvedHookMigrationTest {

    private static final Set<Class<? extends HookContributor>> MIGRATED_HOST_RESOLVED = Set.of(
            DeformerColorHookContributor.class,
            DockTabPopupHookContributor.class,
            FloatingFrameDisposeHookContributor.class,
            FloatingTabCloseHookContributor.class,
            ModelingGuideHookContributor.class,
            PhysicsOpenHookContributor.class,
            SlidableIntDragHookContributor.class,
            ControlAppearanceHookContributor.class,
            FileChooserHistoryHookContributor.class,
            ObjectContextMenuHookContributor.class,
            PhysicsEditorHookContributor.class,
            ProjectLifecycleHookContributor.class,
            AutoMeshGuardHookContributor.class,
            ExportSettingsHookContributor.class);

    @Test
    void migratedContributorsDeclareHostResolvedPhaseAndPreserveLifecycleContracts() throws Exception {
        final List<HookContributor> discovered = HookManifest.load(HookManifest.class.getClassLoader());
        final Map<Class<?>, HookContributor> byClass = discovered.stream()
                .filter(contributor -> !(contributor instanceof DeclarativeHookContributor))
                .collect(Collectors.toMap(Object::getClass, Function.identity()));

        for (final Class<? extends HookContributor> migratedClass : MIGRATED_HOST_RESOLVED) {
            final HookContributor contributor = byClass.get(migratedClass);
            assertTrue(contributor != null, "Expected manifest contributor: " + migratedClass.getSimpleName());
            assertEquals(
                    HookContributor.Phase.HOST_RESOLVED,
                    contributor.phase(),
                    migratedClass.getSimpleName() + " must install in HOST_RESOLVED");
            assertTrue(
                    contributor.defersWeave(),
                    migratedClass.getSimpleName() + " must participate in deferred weave batching");
            assertFalse(
                    contributor.hasPrecaptureTargets(),
                    migratedClass.getSimpleName() + " must not opt into precapture spin");
        }

        // Verify preserved safe-mode, process-exit cleanup, and capability revocation contracts.
        final HookContributor projectLifecycle = byClass.get(ProjectLifecycleHookContributor.class);
        assertTrue(
                projectLifecycle.requiredInSafeMode(),
                "ProjectLifecycleHookContributor must remain requiredInSafeMode");
        assertTrue(
                projectLifecycle.closesOnProcessExit(), "ProjectLifecycleHookContributor must close on process exit");

        final HookContributor autoMesh = byClass.get(AutoMeshGuardHookContributor.class);
        assertTrue(autoMesh.closesOnProcessExit(), "AutoMeshGuardHookContributor must close on process exit");
        assertFalse(autoMesh.requiredInSafeMode());

        final HookContributor fileChooser = byClass.get(FileChooserHistoryHookContributor.class);
        assertTrue(fileChooser.closesOnProcessExit(), "FileChooserHistoryHookContributor must close on process exit");

        final HookContributor exportSettings = byClass.get(ExportSettingsHookContributor.class);
        assertTrue(exportSettings.closesOnProcessExit(), "ExportSettingsHookContributor must close on process exit");
        assertEquals(Set.of("protected-export"), exportSettings.runtimeHookIds());

        final HookContributor controlAppearance = byClass.get(ControlAppearanceHookContributor.class);
        assertEquals(Set.of("control-appearance"), controlAppearance.runtimeHookIds());

        final HookContributor objectContextMenu = byClass.get(ObjectContextMenuHookContributor.class);
        assertEquals(Set.of("object-context-menu"), objectContextMenu.runtimeHookIds());

        final HookContributor physicsEditor = byClass.get(PhysicsEditorHookContributor.class);
        assertEquals(Set.of("physics-editor"), physicsEditor.runtimeHookIds());
    }

    @Test
    void nonDeclarativeContributorsOptOutOfPrecaptureTargets() throws Exception {
        for (final HookContributor contributor : HookManifest.load(HookManifest.class.getClassLoader())) {
            if (!(contributor instanceof DeclarativeHookContributor)) {
                assertFalse(
                        contributor.hasPrecaptureTargets(),
                        "In-tree non-declarative contributor "
                                + contributor.id()
                                + " must explicitly return false from hasPrecaptureTargets()");
            }
        }
    }

    @Test
    void unboundGroupBBridgesActAsStrictNoOpPassthroughs() {
        // Control appearance bridges
        final JLabel label = new JLabel("native");
        assertSame(label, NativeDeformerTreeAppearanceBridge.afterRender(label, new Object(), false, false));
        assertSame(label, NativeDeformerControlRowAppearanceBridge.afterRender(label, new Object(), 0));
        assertSame(label, NativePartTreeAppearanceBridge.afterRender(label, new Object()));
        assertDoesNotThrow(() -> NativeParameterAppearanceBridge.afterParameterRow(new Object()));
        assertDoesNotThrow(() -> NativeParameterAppearanceBridge.afterParameterFolder(new Object()));

        // Context menu bridges
        final JPopupMenu menu = new JPopupMenu();
        assertSame(menu, NativeObjectContextMenuBridge.augment(menu, "DEFORMER_TAB", new Object()));
        assertDoesNotThrow(() -> NativeParameterPointContextMenuBridge.shown(menu, null, new Object()));

        // File chooser history bridge
        assertDoesNotThrow(() -> NativeFileChooserHistoryBridge.onSaveDialogPreparing(new Object()));
        assertDoesNotThrow(() -> NativeFileChooserHistoryBridge.onSaveDialogFinished(new Object()));

        // Physics editor bridge
        assertDoesNotThrow(() -> NativePhysicsEditorBridge.afterConstructed(new Object()));

        // Project lifecycle bridge: must allow native open/close/exit without vetoing
        assertTrue(NativeProjectLifecycleBridge.beginModelOpen("test.cmo3", new File("test.cmo3")));
        assertTrue(NativeProjectLifecycleBridge.beginAnimationOpen(new Object(), new File("test.can3")));
        assertTrue(NativeProjectLifecycleBridge.beginContent(new Object(), 0, 0));
        assertDoesNotThrow(() -> NativeProjectLifecycleBridge.completeObject(new Object()));
        assertDoesNotThrow(() -> NativeProjectLifecycleBridge.completeBoolean(true));
        assertDoesNotThrow(() -> NativeProjectLifecycleBridge.failedFile(new RuntimeException("noop")));
        assertTrue(NativeProjectLifecycleBridge.beforeEditorExit());
        assertDoesNotThrow(() -> NativeProjectLifecycleBridge.completeEditorExit(true));
        assertDoesNotThrow(() -> NativeProjectLifecycleBridge.failedEditorExit(new RuntimeException("noop")));

        // Auto mesh & export settings bridges: system-property callback slots remain absent when unbound
        for (final AutoMeshFunnel funnel : AutoMeshFunnel.values()) {
            assertNull(System.getProperties().get(NativeAutoMeshBridge.callbackKey(funnel)));
        }
        assertNull(System.getProperties().get(NativeAutoMeshBridge.ATTACH_KEY));
        assertNull(System.getProperties().get(NativeExportSettingsDialogBridge.ATTACH_KEY));
        assertNull(System.getProperties().get(NativeExportSettingsDialogBridge.DECIDE_KEY));
        assertNull(System.getProperties().get(NativeExportSettingsDialogBridge.CANCEL_KEY));
        assertNull(System.getProperties().get(NativeExportSettingsDialogBridge.REDIRECT_KEY));
        assertNull(System.getProperties().get(NativeExportSettingsDialogBridge.SETTLE_KEY));
    }
}
