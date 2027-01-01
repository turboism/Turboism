package dev.turboism.adapter.cubism.editor.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorSharedModelCallSitesTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void prebindsCachesAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorSharedModelCallSites shared = EditorSharedModelCallSites.bind(resolver);

        assertFalse(shared.isClosed());

        final SampleHost host = new SampleHost("part-1");
        final VerifiedMethodCallSite floatColorAlpha = shared.floatColorAlpha();
        assertSame(floatColorAlpha, shared.floatColorAlpha());
        assertEquals(0.75f, floatColorAlpha.invoke(host));

        final VerifiedMethodCallSite partIdValue = shared.partIdValue();
        assertEquals("part-1", partIdValue.invoke(host));

        final VerifiedMethodCallSite appInstance = shared.appControllerInstance();
        assertEquals("app", appInstance.invokeStatic());

        final VerifiedClassCheck artMeshSourceClass = shared.artMeshSourceClass();
        assertTrue(artMeshSourceClass.isInstance(host));

        final VerifiedConstructorCallSite simpleUndoCtor = shared.newSimpleUndoCreate();
        final Object created = simpleUndoCtor.construct("created");
        assertTrue(created instanceof SampleHost);
        assertEquals("created", ((SampleHost) created).partId());

        final VerifiedAccessException missing = assertThrows(VerifiedAccessException.class, shared::vectorX);
        assertEquals("cubism.editor-model.vector.x", missing.alias());

        shared.close();
        assertTrue(shared.isClosed());

        assertThrows(VerifiedAccessException.class, () -> floatColorAlpha.invoke(host));
        assertThrows(VerifiedAccessException.class, appInstance::invokeStatic);
    }

    @Test
    void bindCreatesStandaloneLifecycleManagedSharedBundle() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorSharedModelCallSites shared = EditorSharedModelCallSites.bind(resolver);
        final VerifiedMethodCallSite appInstance;
        try {
            assertFalse(shared.isClosed());
            appInstance = shared.appControllerInstance();
            assertEquals("app", appInstance.invokeStatic());
        } finally {
            shared.close();
        }
        assertTrue(shared.isClosed());
        assertThrows(VerifiedAccessException.class, appInstance::invokeStatic);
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
