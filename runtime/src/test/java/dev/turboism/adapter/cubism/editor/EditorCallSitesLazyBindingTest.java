package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectCallSites;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterCallSites;
import dev.turboism.adapter.cubism.editor.texture.EditorTextureCallSites;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorCallSitesLazyBindingTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void editorCoreCallSitesBindsLazilyCachesAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorCoreCallSites callSites = EditorCoreCallSites.open(resolver);
        assertEquals(0, callSites.boundHandleCount());
        assertFalse(callSites.isClosed());

        final SampleHost host = new SampleHost();
        final VerifiedMethodCallSite first = callSites.appControllerInstance();
        assertEquals(1, callSites.boundHandleCount());
        assertSame(first, callSites.appControllerInstance());
        assertSame(first, callSites.methodByAlias("cubism.editor-model.app-controller.instance"));
        assertEquals("app", first.invokeStatic());

        final VerifiedFieldHandle staticField = callSites.fieldByAlias("cubism.editor-model.document.static-flag");
        assertEquals(2, callSites.boundHandleCount());
        assertEquals("flag-value", staticField.readStatic());

        final VerifiedMethodCallSite instanceMethod = callSites.appControllerCurrentDocument();
        assertEquals(3, callSites.boundHandleCount());
        assertEquals("doc", instanceMethod.invoke(host));

        assertThrows(VerifiedAccessException.class, callSites::animationName);

        callSites.close();
        assertTrue(callSites.isClosed());
        assertEquals(0, callSites.boundHandleCount());
        assertThrows(VerifiedAccessException.class, callSites::appControllerInstance);
        assertThrows(
                VerifiedAccessException.class,
                () -> callSites.fieldByAlias("cubism.editor-model.document.static-flag"));
    }

    @Test
    void parameterObjectAndTextureCallSitesBindZeroHandlesAtConstruction() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorParameterCallSites parameterCallSites = EditorParameterCallSites.open(resolver);
                EditorObjectCallSites objectCallSites = EditorObjectCallSites.open(resolver);
                EditorTextureCallSites textureCallSites = EditorTextureCallSites.open(resolver)) {
            assertEquals(0, objectCallSites.boundHandleCount());
        }
    }

    @Test
    void editorObjectReadAccessReusesSharedCoreAndObjectCallSitesWithoutClosingThem() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorCoreCallSites sharedCore = EditorCoreCallSites.open(resolver);
        final EditorObjectCallSites sharedObject = EditorObjectCallSites.open(resolver);
        final EditorParameterCallSites parameterCallSites = EditorParameterCallSites.open(resolver);
        try {
            final EditorMorphTargetAccess morphTargetAccess =
                    new EditorMorphTargetAccess(resolver, (id, model) -> {}, null, parameterCallSites);
            final EditorObjectReadAccess readAccess = new EditorObjectReadAccess(
                    resolver, (id, model) -> {}, morphTargetAccess, null, null, null, null, sharedObject, sharedCore);

            assertEquals(0, sharedCore.boundHandleCount());
            assertEquals(0, sharedObject.boundHandleCount());
            assertSame(sharedCore, readAccess.coreCallSites);
            assertSame(sharedObject, readAccess.objectCallSites);
            assertFalse(readAccess.ownsCoreCallSites);
            assertFalse(readAccess.ownsObjectCallSites);

            readAccess.close();

            assertFalse(
                    sharedCore.isClosed(), "Closing EditorObjectReadAccess must not close shared EditorCoreCallSites");
            assertEquals("app", sharedCore.appControllerInstance().invokeStatic());
            assertEquals(0, sharedObject.boundHandleCount());
        } finally {
            parameterCallSites.close();
            sharedObject.close();
            sharedCore.close();
        }
    }

    private static VerifiedMemberResolver createResolver() {
        final List<StaticSelector> selectors = List.of(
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
                        "cubism.editor-model.app-controller.current-document",
                        "cubism.editor-model.app-controller.current-document",
                        StaticSelector.Kind.METHOD,
                        OWNER,
                        "currentDocument",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "cubism.editor-model.document.static-flag",
                        "cubism.editor-model.document.static-flag",
                        StaticSelector.Kind.FIELD,
                        OWNER,
                        "STATIC_FLAG",
                        "Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                        0));
        return TestVerifiedResolvers.create(
                "editor-model",
                Set.of("editor.lazy"),
                selectors,
                EditorCallSitesLazyBindingTest.class.getClassLoader());
    }

    public static final class SampleHost {
        public static final String STATIC_FLAG = "flag-value";

        public static String appInstance() {
            return "app";
        }

        public String currentDocument() {
            return "doc";
        }
    }
}
