package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class VerifiedCommandAdapterLazyInitTest {

    private static final String OWNER = SampleCommandHost.class.getName().replace('.', '/');

    @Test
    void verifiedCommandCallSitesBindsLazilyAndEnforcesClose() {
        final VerifiedMemberResolver resolver = createResolver();
        try (VerifiedCommandCallSites sites =
                VerifiedCommandCallSites.open(resolver, "cubism.ui-top-menu.app-controller.instance")) {
            assertEquals(0, sites.boundHandleCount());
            assertFalse(sites.isClosed());

            final VerifiedMethodCallSite app = sites.appInstance();
            assertEquals(1, sites.boundHandleCount());
            assertSame(app, sites.appInstance());
            assertEquals("cmd-app", app.invokeStatic());

            final SampleCommandHost host = new SampleCommandHost();
            final VerifiedFieldHandle writable = sites.animationLipsyncSyncTrackGuidWritableField();
            assertEquals(2, sites.boundHandleCount());
            writable.write(host, "guid-updated");
            assertEquals("guid-updated", host.syncTrackGuid);

            sites.close();
            assertTrue(sites.isClosed());
            assertEquals(0, sites.boundHandleCount());
            assertThrows(VerifiedAccessException.class, sites::appInstance);
            assertThrows(VerifiedAccessException.class, sites::animationLipsyncSyncTrackGuidWritableField);
        }
    }

    @Test
    void verifiedCommandCallSitesThrowsWhenAppInstanceAliasIsNull() {
        final VerifiedMemberResolver resolver = createResolver();
        try (VerifiedCommandCallSites sites = VerifiedCommandCallSites.open(resolver)) {
            assertEquals(0, sites.boundHandleCount());
            final VerifiedAccessException ex = assertThrows(VerifiedAccessException.class, sites::appInstance);
            assertEquals("app-controller.instance", ex.alias());
            assertEquals(0, sites.boundHandleCount());
        }
    }

    @Test
    void commandAdapterDefersInitializationUntilFirstInvocationAndBuffersLifecycleBindings() {
        final VerifiedMemberResolver resolver = createResolver();
        try (VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(resolver)) {
            assertFalse(adapter.isCallSitesInitialized());
            assertFalse(adapter.isTypedInitialized());
            assertFalse(adapter.isTypedFileCommandsInitialized());

            adapter.bindPsdTextureReplaceLifecycleEvents(new PsdTextureReplaceLifecycleEvents(), () -> "model-1");
            adapter.bindExternalAppStartDelegate(config -> ExternalAppOperationResult.unavailable("test"));
            adapter.bindMeshEditCommandLifecycle((op, commandId, action) -> action.get());
            adapter.bindParameterStructureLifecycleEvents(new ParameterStructureLifecycleEvents(), () -> "model-1");

            assertFalse(adapter.isCallSitesInitialized(), "Lifecycle binding must not trigger eager init");
            assertFalse(adapter.isTypedInitialized(), "Lifecycle binding must not trigger eager init");
            assertFalse(adapter.isTypedFileCommandsInitialized(), "Lifecycle binding must not trigger eager init");

            // Closing an unused adapter must succeed cleanly without initializing anything.
            adapter.close();
            assertFalse(adapter.isCallSitesInitialized());
            assertFalse(adapter.isTypedInitialized());
            assertFalse(adapter.isTypedFileCommandsInitialized());

            // Post-close execution fails safely without re-initializing.
            final EditorCommandResult result = adapter.execute(EditorCommand.UNDO);
            assertEquals(EditorCommandResult.Status.FAILED, result.status());
            assertFalse(adapter.isCallSitesInitialized());
        }
    }

    @Test
    void typedCommandOperationsDefersSupportAndExecutorInitialization() {
        final VerifiedMemberResolver resolver = createResolver();
        try (VerifiedTypedEditorCommandOperations ops = new VerifiedTypedEditorCommandOperations(resolver)) {
            assertFalse(ops.isSupportInitialized());
            ops.bindExternalAppStartDelegate(config -> ExternalAppOperationResult.unavailable("test"));
            ops.bindMeshEditCommandLifecycle((op, commandId, action) -> action.get());
            ops.bindParameterStructureLifecycleEvents(new ParameterStructureLifecycleEvents(), () -> "model-1");
            assertFalse(ops.isSupportInitialized());
            ops.close();
            assertFalse(ops.isSupportInitialized());
        }
    }

    private static VerifiedMemberResolver createResolver() {
        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "cubism.ui-top-menu.app-controller.instance",
                        "cubism.ui-top-menu.app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "appInstance",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0),
                new StaticSelector(
                        "cubism.editor-command.animation.lipsync.sync-track-guid",
                        "cubism.editor-command.animation.lipsync.sync-track-guid",
                        StaticSelector.Kind.FIELD,
                        OWNER,
                        "syncTrackGuid",
                        "Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC | java.lang.reflect.Modifier.FINAL));
        return TestVerifiedResolvers.create(
                "ui-top-menu",
                Set.of("command.lazy"),
                selectors,
                VerifiedCommandAdapterLazyInitTest.class.getClassLoader());
    }

    public static final class SampleCommandHost {
        public String syncTrackGuid = "guid-initial";

        public static String appInstance() {
            return "cmd-app";
        }
    }
}
