package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorFileCommandsVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Contract guards ensuring that scene-context selector kinds, receiver-owner chains, and manifest
 * requirements stay aligned across all 21 reviewed Cubism Editor versions, and that
 * {@link ActiveSceneContextResolver} fails closed on non-scene or unwrapped contexts.
 */
final class SceneContextSelectorContractTest {

    private static final String APP_INSTANCE_ALIAS = "test.scene.app.instance";

    @Test
    void manifestsRequireSceneViewAndSceneDocSelectors() {
        assertTrue(EditorFileCommandsVerificationManifest.REQUIRED_ALIASES.contains(Aliases.CANVAS_SCENE_VIEW));
        assertTrue(EditorFileCommandsVerificationManifest.REQUIRED_ALIASES.contains(Aliases.CANVAS_SCENE_DOC));
        assertTrue(EditorFileCommandsVerificationManifest.REQUIRED_ALIASES.contains(Aliases.FILE_SCENE_DOCUMENT));
        assertTrue(EditorFileCommandsVerificationManifest.REQUIRED_ALIASES.contains(Aliases.FILE_SCENE_CONTENT));
        assertTrue(EditorFileCommandsVerificationManifest.REQUIRED_ALIASES.contains(
                VerifiedEditorFileCommandOperations.SCENE_ANIMATION));

        assertTrue(TopMenuVerificationManifest.REQUIRED_ALIASES.contains(Aliases.CANVAS_SCENE_VIEW));
        assertTrue(TopMenuVerificationManifest.REQUIRED_ALIASES.contains(Aliases.CANVAS_SCENE_DOC));
        assertTrue(TopMenuVerificationManifest.REQUIRED_ALIASES.contains(Aliases.FILE_SCENE_DOCUMENT));
        assertTrue(TopMenuVerificationManifest.REQUIRED_ALIASES.contains(Aliases.FILE_SCENE_CONTENT));
    }

    @Test
    void allTwentyOneReviewedVersionsEnforceSceneSelectorKindsAndReceiverOwners() throws IOException {
        final Path verificationDir = resolveVerificationDir();
        final Set<String> versions = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!versions.isEmpty(), "expected reviewed Cubism releases");

        for (String version : versions) {
            final Map<String, SelectorEntry> fileSelectors =
                    loadSelectors(verificationDir.resolve("cubism-" + version + "-editor-file-commands.json"));
            final Map<String, SelectorEntry> topMenuSelectors =
                    loadSelectors(verificationDir.resolve("cubism-" + version + "-ui-top-menu.json"));

            verifySceneSelectorChain(version + " editor-file-commands", fileSelectors, true);
            verifySceneSelectorChain(version + " ui-top-menu", topMenuSelectors, false);

            for (String sharedAlias : List.of(
                    Aliases.CANVAS_SCENE_VIEW,
                    Aliases.CANVAS_SCENE_DOC,
                    Aliases.FILE_SCENE_DOCUMENT,
                    Aliases.FILE_SCENE_CONTENT,
                    Aliases.FILE_SAVE_SCENE)) {
                final SelectorEntry fileSel = fileSelectors.get(sharedAlias);
                final SelectorEntry menuSel = topMenuSelectors.get(sharedAlias);
                assertEquals(fileSel.kind(), menuSel.kind(), version + " kind mismatch for " + sharedAlias);
                assertEquals(
                        fileSel.ownerInternalName(),
                        menuSel.ownerInternalName(),
                        version + " owner mismatch for " + sharedAlias);
                assertEquals(
                        fileSel.memberName(), menuSel.memberName(), version + " member mismatch for " + sharedAlias);
                assertEquals(
                        fileSel.descriptor(),
                        menuSel.descriptor(),
                        version + " descriptor mismatch for " + sharedAlias);
            }
        }
    }

    @Test
    void resolverUnwrapsSceneViewToSceneDocumentAndRejectsRawSceneDocument() {
        final FakeAnimation animation = new FakeAnimation();
        final FakeAnimationContent content = new FakeAnimationContent();
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(content, animation);
        final FakeSceneViewContext sceneView = new FakeSceneViewContext(sceneDoc);
        final FakeSceneViewContext badDocSceneView = new FakeSceneViewContext(new Object());
        final FakeApp app = new FakeApp();
        FakeApp.current = app;

        final ActiveSceneContextResolver contextResolver =
                new ActiveSceneContextResolver(buildFakeResolver(), APP_INSTANCE_ALIAS);
        assertTrue(contextResolver.hasSceneDocumentAliases());
        assertTrue(contextResolver.hasSceneContentAliases());
        assertTrue(contextResolver.hasSceneAnimationAliases());
        contextResolver.requireSceneContentSelectors();

        // Happy path: CEViewContext_SceneView -> getDoc() -> CSceneDocument -> content / animation.
        app.viewContext = sceneView;
        final Object resolvedDoc = contextResolver.activeSceneDocument();
        assertSame(sceneDoc, resolvedDoc);
        assertSame(content, contextResolver.animationContent(resolvedDoc));
        assertSame(animation, contextResolver.animation(resolvedDoc));
        assertSame(animation, contextResolver.activeAnimation());

        // Negative: null or non-scene view context.
        app.viewContext = null;
        assertNull(contextResolver.activeSceneDocument());
        assertNull(contextResolver.activeAnimation());

        app.viewContext = new FakeModelingViewContext();
        assertNull(contextResolver.activeSceneDocument());
        assertNull(contextResolver.activeAnimation());

        // Regression guard: passing raw FakeSceneDocument as viewContext must NOT match CANVAS_SCENE_VIEW.
        app.viewContext = sceneDoc;
        assertNull(contextResolver.activeSceneDocument());
        assertNull(contextResolver.activeAnimation());

        // Negative: scene view returning non-scene-document object fails closed.
        app.viewContext = badDocSceneView;
        assertNull(contextResolver.activeSceneDocument());
        assertNull(contextResolver.animationContent(new Object()));
        assertNull(contextResolver.animation(new Object()));
    }

    private static void verifySceneSelectorChain(
            final String label, final Map<String, SelectorEntry> selectors, final boolean requireSceneAnimation) {
        final SelectorEntry sceneView = selectors.get(Aliases.CANVAS_SCENE_VIEW);
        final SelectorEntry sceneDocGetter = selectors.get(Aliases.CANVAS_SCENE_DOC);
        final SelectorEntry sceneDocument = selectors.get(Aliases.FILE_SCENE_DOCUMENT);
        final SelectorEntry sceneContentGetter = selectors.get(Aliases.FILE_SCENE_CONTENT);
        final SelectorEntry saveScene = selectors.get(Aliases.FILE_SAVE_SCENE);

        assertNotNull(sceneView, label + " missing " + Aliases.CANVAS_SCENE_VIEW);
        assertNotNull(sceneDocGetter, label + " missing " + Aliases.CANVAS_SCENE_DOC);
        assertNotNull(sceneDocument, label + " missing " + Aliases.FILE_SCENE_DOCUMENT);
        assertNotNull(sceneContentGetter, label + " missing " + Aliases.FILE_SCENE_CONTENT);
        assertNotNull(saveScene, label + " missing " + Aliases.FILE_SAVE_SCENE);

        assertEquals("class", sceneView.kind(), label + " scene-view must be class");
        assertEquals("class", sceneDocument.kind(), label + " scene-document must be class");
        assertNotEquals(
                sceneView.ownerInternalName(),
                sceneDocument.ownerInternalName(),
                label + " scene-view and scene-document must be distinct host types");

        assertEquals("method", sceneDocGetter.kind(), label + " scene-doc must be method");
        assertEquals(
                sceneView.ownerInternalName(),
                sceneDocGetter.ownerInternalName(),
                label + " scene-doc owner must match scene-view");
        assertEquals(
                "()L" + sceneDocument.ownerInternalName() + ";",
                sceneDocGetter.descriptor(),
                label + " scene-doc return type must match scene-document");

        assertEquals("method", sceneContentGetter.kind(), label + " scene-content must be method");
        assertEquals(
                sceneDocument.ownerInternalName(),
                sceneContentGetter.ownerInternalName(),
                label + " scene-content owner must match scene-document");
        final String contentReturnInternal = extractReturnInternalName(sceneContentGetter.descriptor());
        assertNotNull(contentReturnInternal, label + " scene-content must return a reference type");
        assertFalse(contentReturnInternal.isBlank());
        assertEquals(
                contentReturnInternal,
                saveScene.ownerInternalName(),
                label + " save-scene owner must match scene-content return type");

        if (requireSceneAnimation) {
            final SelectorEntry sceneAnimation = selectors.get(VerifiedEditorFileCommandOperations.SCENE_ANIMATION);
            assertNotNull(sceneAnimation, label + " missing " + VerifiedEditorFileCommandOperations.SCENE_ANIMATION);
            assertEquals("method", sceneAnimation.kind(), label + " scene.animation must be method");
            assertEquals(
                    sceneDocument.ownerInternalName(),
                    sceneAnimation.ownerInternalName(),
                    label + " scene.animation owner must match scene-document (never scene-content)");
            assertNotEquals(
                    contentReturnInternal,
                    sceneAnimation.ownerInternalName(),
                    label + " scene.animation must not be bound to scene-content");
        }
    }

    private static String extractReturnInternalName(final String descriptor) {
        if (descriptor == null) {
            return null;
        }
        final int closeParen = descriptor.indexOf(')');
        if (closeParen < 0 || closeParen + 2 >= descriptor.length()) {
            return null;
        }
        final String ret = descriptor.substring(closeParen + 1);
        if (ret.startsWith("L") && ret.endsWith(";")) {
            return ret.substring(1, ret.length() - 1);
        }
        return null;
    }

    private static Map<String, SelectorEntry> loadSelectors(final Path recordPath) throws IOException {
        assertTrue(Files.isRegularFile(recordPath), "missing materialized verification record: " + recordPath);
        final JsonNode root = RuntimeJson.standard().readTree(recordPath.toFile());
        final JsonNode selectorsNode = root.path("selectors");
        assertTrue(selectorsNode.isArray(), "selectors must be an array in " + recordPath);
        final Map<String, SelectorEntry> byAlias = new LinkedHashMap<>();
        for (JsonNode node : selectorsNode) {
            final SelectorEntry entry = new SelectorEntry(
                    node.path("alias").asText(),
                    node.path("kind").asText(),
                    node.path("ownerInternalName").asText(),
                    node.path("memberName").asText(""),
                    node.path("descriptor").asText(""));
            byAlias.put(entry.alias(), entry);
        }
        return byAlias;
    }

    private record SelectorEntry(
            String alias, String kind, String ownerInternalName, String memberName, String descriptor) {}

    private static Path resolveVerificationDir() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            final Path candidate = dir.resolve("build/generated/verification");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Could not locate build/generated/verification from working directory");
    }

    private static VerifiedMemberResolver buildFakeResolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "test.scene-context",
                Set.of("test.scene-context"),
                List.of(
                        StaticSelector.staticMethod(
                                APP_INSTANCE_ALIAS,
                                internal(FakeApp.class),
                                "getInstance",
                                "()L" + internal(FakeApp.class) + ";",
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        StaticSelector.method(
                                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                                internal(FakeApp.class),
                                "getCurrentViewContext",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(Aliases.CANVAS_SCENE_VIEW, internal(FakeSceneViewContext.class)),
                        StaticSelector.method(
                                Aliases.CANVAS_SCENE_DOC,
                                internal(FakeSceneViewContext.class),
                                "getDoc",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(Aliases.FILE_SCENE_DOCUMENT, internal(FakeSceneDocument.class)),
                        StaticSelector.method(
                                Aliases.FILE_SCENE_CONTENT,
                                internal(FakeSceneDocument.class),
                                "getAnimationContent",
                                "()L" + internal(FakeAnimationContent.class) + ";"),
                        StaticSelector.method(
                                VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                                internal(FakeSceneDocument.class),
                                "getAnimation",
                                "()L" + internal(FakeAnimation.class) + ";")),
                SceneContextSelectorContractTest.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class FakeApp {
        static FakeApp current;
        Object viewContext;

        public static FakeApp getInstance() {
            return current;
        }

        public Object getCurrentViewContext() {
            return viewContext;
        }
    }

    public static final class FakeModelingViewContext {}

    public static final class FakeSceneViewContext {
        private final Object doc;

        FakeSceneViewContext(final Object doc) {
            this.doc = doc;
        }

        public Object getDoc() {
            return doc;
        }
    }

    public static final class FakeSceneDocument {
        private final FakeAnimationContent content;
        private final FakeAnimation animation;

        FakeSceneDocument(final FakeAnimationContent content, final FakeAnimation animation) {
            this.content = content;
            this.animation = animation;
        }

        public FakeAnimationContent getAnimationContent() {
            return content;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }
    }

    public static final class FakeAnimationContent {}

    public static final class FakeAnimation {}
}
