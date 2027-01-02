package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.GeneratedEditorObjectCallSites;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.parameter.GeneratedEditorParameterCallSites;
import dev.turboism.adapter.cubism.editor.texture.GeneratedEditorTextureCallSites;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorCallSitesLazyBindingTest {

    private static final String OWNER = SampleHost.class.getName().replace('.', '/');

    @Test
    void generatedEditorCoreCallSitesPrebindsCachesAndRejectsAfterClose() {
        final VerifiedMemberResolver resolver = createResolver();
        final GeneratedEditorCoreCallSites callSites = GeneratedEditorCoreCallSites.bind(resolver);
        assertFalse(callSites.isClosed());

        final SampleHost host = new SampleHost();
        final VerifiedMethodCallSite first = callSites.appControllerInstance();
        assertSame(first, callSites.appControllerInstance());
        assertEquals("app", first.invokeStatic());

        final VerifiedMethodCallSite instanceMethod = callSites.appControllerCurrentDocument();
        assertEquals("doc", instanceMethod.invoke(host));

        assertThrows(VerifiedAccessException.class, callSites::animationName);

        callSites.close();
        assertTrue(callSites.isClosed());
        assertThrows(VerifiedAccessException.class, first::invokeStatic);
        assertThrows(VerifiedAccessException.class, () -> instanceMethod.invoke(host));
    }

    @Test
    void parameterObjectAndTextureCallSitesBindAndCloseCleanly() {
        final VerifiedMemberResolver resolver = createResolver();
        try (GeneratedEditorParameterCallSites parameterCallSites = GeneratedEditorParameterCallSites.bind(resolver);
                GeneratedEditorObjectCallSites objectCallSites = GeneratedEditorObjectCallSites.bind(resolver);
                GeneratedEditorTextureCallSites textureCallSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            assertFalse(parameterCallSites.isClosed());
            assertFalse(objectCallSites.isClosed());
            assertFalse(textureCallSites.isClosed());
        }
    }

    @Test
    void editorObjectReadAccessReusesSharedCoreAndObjectCallSitesWithoutClosingThem() {
        final VerifiedMemberResolver resolver = createResolver();
        final GeneratedEditorCoreCallSites sharedCore = GeneratedEditorCoreCallSites.bind(resolver);
        final GeneratedEditorObjectCallSites sharedObject = GeneratedEditorObjectCallSites.bind(resolver);
        final GeneratedEditorParameterCallSites parameterCallSites = GeneratedEditorParameterCallSites.bind(resolver);
        try {
            final EditorMorphTargetAccess morphTargetAccess =
                    new EditorMorphTargetAccess(resolver, (id, model) -> {}, null, parameterCallSites);
            final EditorObjectReadAccess readAccess = new EditorObjectReadAccess(
                    resolver, (id, model) -> {}, morphTargetAccess, null, null, null, null, sharedObject, sharedCore);

            assertFalse(sharedCore.isClosed());
            assertFalse(sharedObject.isClosed());
            assertSame(sharedCore, readAccess.coreCallSites);
            assertSame(sharedObject, readAccess.objectCallSites);
            assertFalse(readAccess.ownsCoreCallSites);
            assertFalse(readAccess.ownsObjectCallSites);

            readAccess.close();

            assertFalse(
                    sharedCore.isClosed(),
                    "Closing EditorObjectReadAccess must not close shared GeneratedEditorCoreCallSites");
            assertFalse(
                    sharedObject.isClosed(),
                    "Closing EditorObjectReadAccess must not close shared GeneratedEditorObjectCallSites");
            assertEquals("app", sharedCore.appControllerInstance().invokeStatic());
            assertEquals("app", sharedObject.appControllerInstanceStatic().invokeStatic());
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
