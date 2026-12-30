package dev.turboism.adapter.cubism.editor.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorSharedModelCallSitesTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void bindsLazilyCachesAcrossSharedAndBackingTableAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorDynamicCallSiteTable backing = new EditorDynamicCallSiteTable(resolver, "CustomOwnerCallSites");
        final EditorSharedModelCallSites shared = new EditorSharedModelCallSites(backing);

        assertEquals(0, shared.boundHandleCount());
        assertFalse(shared.isClosed());
        assertSame(backing, shared.table());

        final SampleHost host = new SampleHost("part-1");
        final VerifiedMethodCallSite floatColorAlpha = shared.floatColorAlpha();
        assertEquals(1, shared.boundHandleCount());
        assertSame(floatColorAlpha, shared.floatColorAlpha());
        assertSame(floatColorAlpha, backing.requireMethod("cubism.editor-model.float-color.alpha"));
        assertEquals(0.75f, floatColorAlpha.invoke(host));

        final VerifiedMethodCallSite partIdValue = shared.partIdValue();
        assertEquals(2, shared.boundHandleCount());
        assertSame(partIdValue, backing.requireMethod("cubism.editor-model.part-id.value"));
        assertEquals("part-1", partIdValue.invoke(host));

        final VerifiedMethodCallSite appInstance = shared.appControllerInstance();
        assertEquals(3, shared.boundHandleCount());
        assertEquals("app", appInstance.invokeStatic());

        final VerifiedClassCheck artMeshSourceClass = shared.artMeshSourceClass();
        assertEquals(4, shared.boundHandleCount());
        assertTrue(artMeshSourceClass.isInstance(host));

        final VerifiedConstructorCallSite simpleUndoCtor = shared.newSimpleUndoCreate();
        assertEquals(5, shared.boundHandleCount());
        final Object created = simpleUndoCtor.construct("created");
        assertTrue(created instanceof SampleHost);
        assertEquals("created", ((SampleHost) created).partId());

        final VerifiedAccessException missing = assertThrows(VerifiedAccessException.class, shared::vectorX);
        assertEquals("cubism.editor-model.vector.x", missing.alias());

        shared.close();
        assertTrue(shared.isClosed());
        assertTrue(backing.isClosed());
        assertEquals(0, shared.boundHandleCount());

        final VerifiedAccessException closed = assertThrows(VerifiedAccessException.class, shared::floatColorAlpha);
        assertTrue(closed.getMessage().contains("CustomOwnerCallSites"));
    }

    @Test
    void openCreatesStandaloneLifecycleManagedSharedTable() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorSharedModelCallSites shared = EditorSharedModelCallSites.open(resolver);
        try {
            assertEquals(0, shared.boundHandleCount());
            assertEquals("app", shared.appControllerInstance().invokeStatic());
            assertEquals(1, shared.boundHandleCount());
        } finally {
            shared.close();
        }
        assertTrue(shared.isClosed());
        assertThrows(VerifiedAccessException.class, shared::appControllerInstance);
    }

    private static VerifiedMemberResolver createResolver() {
        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "cubism.editor-model.float-color.alpha",
                        "cubism.editor-model.float-color.alpha",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "alpha",
                        "()F",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "cubism.editor-model.part-id.value",
                        "cubism.editor-model.part-id.value",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "partId",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "cubism.editor-model.app-controller.instance",
                        "cubism.editor-model.app-controller.instance",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "appInstance",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0),
                new StaticSelector(
                        "cubism.editor-model.art-mesh-source.class",
                        "cubism.editor-model.art-mesh-source.class",
                        StaticSelector.Kind.CLASS,
                        OWNER,
                        "",
                        "",
                        StaticSelector.ACCESS_PUBLIC,
                        0),
                new StaticSelector(
                        "cubism.editor-model.simple-undo.create",
                        "cubism.editor-model.simple-undo.create",
                        StaticSelector.Kind.CONSTRUCTOR,
                        OWNER,
                        "<init>",
                        "(Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC));
        return TestVerifiedResolvers.create(
                "editor-model",
                Set.of("editor.host.shared"),
                selectors,
                EditorSharedModelCallSitesTest.class.getClassLoader());
    }

    public static final class SampleHost {
        private final String partId;

        public SampleHost(final String partId) {
            this.partId = partId;
        }

        public static String appInstance() {
            return "app";
        }

        public float alpha() {
            return 0.75f;
        }

        public String partId() {
            return partId;
        }
    }
}
