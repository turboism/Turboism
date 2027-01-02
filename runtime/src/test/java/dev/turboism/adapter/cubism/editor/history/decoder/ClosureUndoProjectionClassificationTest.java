package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.compatibility.policy.CubismVersion;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Tests Stage 1 declarative domain {@code targetData} projection and Stage 2 passive closure
 * metadata classification for {@code LambdaUndo} and {@code UUUndo$LocalSimpleUndoImpl}.
 */
class ClosureUndoProjectionClassificationTest {

    @Test
    void stage1ProjectsAllSixTexturePsdClassesAndAutoYureWithTypedPropertiesAndZeroCallbackInvocations() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(), "5.3.05");
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // 1. CAutoYureConfigExtension -> AUTO_YURE / binding -> UPDATE_AUTO_YURE_BINDING
        final HistoryEntryDetail autoYure = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new AutoYureExtensionDouble(new WarpDeformerDouble("def-auto-1", "HairDeformer")),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Auto-yure edit");
        assertStage1Projected(
                autoYure,
                "AUTO_YURE",
                "def-auto-1",
                "HairDeformer",
                "binding",
                CubismOperation.UPDATE_AUTO_YURE_BINDING);

        // 2. CTextureAtlas -> TEXTURE_ATLAS / atlasLayout -> UPDATE_MODEL_TEXTURES
        final HistoryEntryDetail atlas = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new TextureAtlasDouble("atlas-guid-1", "MainAtlas"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Texture atlas edit");
        assertStage1Projected(
                atlas,
                "TEXTURE_ATLAS",
                "atlas-guid-1",
                "MainAtlas",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 3. LayeredImageWrapper -> RAW_IMAGE_WRAPPER / rawImage -> UPDATE_MODEL_TEXTURES
        final HistoryEntryDetail layeredWrapper = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new LayeredImageWrapperDouble(new LayeredImageDouble("psd-guid-2", "Character.psd")),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "PSD wrapper edit");
        assertStage1Projected(
                layeredWrapper,
                "RAW_IMAGE_WRAPPER",
                "psd-guid-2",
                "Character.psd",
                "rawImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 4. CLayerSelectorMap -> MODEL_IMAGE_INPUT / textureInput -> UPDATE_MODEL_TEXTURES
        final HistoryEntryDetail selectorMap = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new LayerSelectorMapDouble(),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Layer selector map edit");
        assertStage1Projected(
                selectorMap,
                "MODEL_IMAGE_INPUT",
                "layer-selector-map",
                null,
                "textureInput",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 5. CTextureInput_ModelImage -> MODEL_IMAGE_INPUT / textureInputBinding -> REBIND_ARTMESH_TEXTURE_INPUT
        final HistoryEntryDetail textureInputModelImage = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new TextureInputModelImageDouble("img-guid-5"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Texture input rebind");
        assertStage1Projected(
                textureInputModelImage,
                "MODEL_IMAGE_INPUT",
                "img-guid-5",
                null,
                "textureInputBinding",
                CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT);

        // 6. ModelImageFilterEnv -> MODEL_IMAGE_INPUT / textureInput -> UPDATE_MODEL_TEXTURES
        final HistoryEntryDetail filterEnv = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new ModelImageFilterEnvDouble("img-guid-6"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Model image filter edit");
        assertStage1Projected(
                filterEnv,
                "MODEL_IMAGE_INPUT",
                "img-guid-6",
                null,
                "textureInput",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 7. CModelImage -> MODEL_IMAGE / textureImage -> UPDATE_MODEL_TEXTURES
        final HistoryEntryDetail modelImage = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        new ModelImageDouble("img-guid-7", "FaceTexture"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations)),
                "Model image edit");
        assertStage1Projected(
                modelImage,
                "MODEL_IMAGE",
                "img-guid-7",
                "FaceTexture",
                "textureImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        assertEquals(0, invocations.get(), "No closure callback may ever be invoked during Stage 1 projection");
    }

    @Test
    void stage2ClassifiesAllFourLocalSimpleUndoSitesWithDepthOneCaptureAndZeroInvocations() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(), "5.3.05");
        final NativeHistoryClosureRuleCatalog testCatalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(
                        rule(
                                "deform-path-controller-local-simple",
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                DeformPathLocalClosure.class,
                                null,
                                "DEFORM_PATH",
                                "controller",
                                CubismOperation.UPDATE_DEFORM_PATH),
                        rule(
                                "texture-model-image-local-simple",
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                TextureModelImageLocalClosure.class,
                                "a",
                                "MODEL_IMAGE",
                                "textureImage",
                                CubismOperation.UPDATE_MODEL_TEXTURES),
                        rule(
                                "atlas-editor-layout-local-simple",
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                AtlasLayoutLocalClosure.class,
                                "a",
                                "TEXTURE_ATLAS",
                                "atlasLayout",
                                CubismOperation.UPDATE_MODEL_TEXTURES),
                        rule(
                                "project-tree-model-image-local-simple",
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                ProjectTreeModelImageLocalClosure.class,
                                "a",
                                "MODEL_IMAGE",
                                "textureImage",
                                CubismOperation.UPDATE_MODEL_TEXTURES)));
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // 1. DeformPath controller (no capture field)
        final HistoryEntryDetail deformPath = decode(
                decoder,
                registry,
                resolver,
                new LocalSimpleUndoDouble(
                        invocations, new DeformPathLocalClosure(invocations), new SafeClosureDouble(invocations)),
                "Deform path local undo");
        assertStage2Classified(
                deformPath,
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "DEFORM_PATH",
                "deform-path",
                null,
                "controller",
                CubismOperation.UPDATE_DEFORM_PATH);

        // 2. Texture CModelImage with 1-level capture field 'a'
        final HistoryEntryDetail textureImg = decode(
                decoder,
                registry,
                resolver,
                new LocalSimpleUndoDouble(
                        invocations,
                        new TextureModelImageLocalClosure(invocations, new ModelImageDouble("tex-img-1", "BodyTex")),
                        new SafeClosureDouble(invocations)),
                "Texture model image undo");
        assertStage2Classified(
                textureImg,
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "MODEL_IMAGE",
                "tex-img-1",
                "BodyTex",
                "textureImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 3. Atlas editor CTextureAtlas with 1-level capture field 'a'
        final HistoryEntryDetail atlasLayout = decode(
                decoder,
                registry,
                resolver,
                new LocalSimpleUndoDouble(
                        invocations,
                        new AtlasLayoutLocalClosure(invocations, new TextureAtlasDouble("atlas-99", "Atlas_01")),
                        new SafeClosureDouble(invocations)),
                "Atlas layout undo");
        assertStage2Classified(
                atlasLayout,
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "TEXTURE_ATLAS",
                "atlas-99",
                "Atlas_01",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 4. Project tree CModelImage with 1-level capture field 'a'
        final HistoryEntryDetail projectTreeImg = decode(
                decoder,
                registry,
                resolver,
                new LocalSimpleUndoDouble(
                        invocations,
                        new ProjectTreeModelImageLocalClosure(
                                invocations, new ModelImageDouble("tree-img-2", "EyeTex")),
                        new SafeClosureDouble(invocations)),
                "Project tree model image undo");
        assertStage2Classified(
                projectTreeImg,
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "MODEL_IMAGE",
                "tree-img-2",
                "EyeTex",
                "textureImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        assertEquals(0, invocations.get(), "No LocalSimpleUndoImpl closure callback may ever be invoked");
    }

    @Test
    void stage2ClassifiesAllFiveNonDomainLambdaUndoSitesWithZeroInvocations() {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(), "5.3.05");
        final NativeHistoryClosureRuleCatalog testCatalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(
                        rule(
                                "animation-scene-handler-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                SceneHandlerLambdaClosure.class,
                                null,
                                "ANIMATION_SCENE",
                                "scene",
                                CubismOperation.UPDATE_ANIMATION_SCENE),
                        rule(
                                "parameter-controllable-label-color-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                LabelColorLambdaClosure.class,
                                null,
                                "EDITOR_OBJECT",
                                "labelColor",
                                CubismOperation.EXECUTE_EDITOR_COMMAND),
                        rule(
                                "auto-yure-edit-manager-config-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                AutoYureConfigLambdaClosure.class,
                                null,
                                "AUTO_YURE",
                                "config",
                                CubismOperation.UPDATE_AUTO_YURE_BINDING),
                        rule(
                                "viewer-physics-group-list-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                PhysicsGroupListLambdaClosure.class,
                                null,
                                "PHYSICS_SETTINGS",
                                "settings",
                                CubismOperation.UPDATE_PHYSICS_SETTINGS),
                        rule(
                                "graph-editor-attribute-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                GraphEditorLambdaClosure.class,
                                null,
                                "ANIMATION_ATTRIBUTE",
                                "attribute",
                                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE)));
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        assertStage2Classified(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new LambdaUndoDouble(
                                invocations,
                                null,
                                new SceneHandlerLambdaClosure(invocations),
                                new SafeClosureDouble(invocations)),
                        "Scene edit"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "ANIMATION_SCENE",
                "animation-scene",
                null,
                "scene",
                CubismOperation.UPDATE_ANIMATION_SCENE);

        assertStage2Classified(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new LambdaUndoDouble(
                                invocations,
                                null,
                                new LabelColorLambdaClosure(invocations),
                                new SafeClosureDouble(invocations)),
                        "Label color edit"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "EDITOR_OBJECT",
                "editor-object",
                null,
                "labelColor",
                CubismOperation.EXECUTE_EDITOR_COMMAND);

        assertStage2Classified(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new LambdaUndoDouble(
                                invocations,
                                null,
                                new AutoYureConfigLambdaClosure(invocations),
                                new SafeClosureDouble(invocations)),
                        "Auto-yure config edit"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "AUTO_YURE",
                "auto-yure",
                null,
                "config",
                CubismOperation.UPDATE_AUTO_YURE_BINDING);

        assertStage2Classified(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new LambdaUndoDouble(
                                invocations,
                                null,
                                new PhysicsGroupListLambdaClosure(invocations),
                                new SafeClosureDouble(invocations)),
                        "Physics group list edit"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "PHYSICS_SETTINGS",
                "physics-settings",
                null,
                "settings",
                CubismOperation.UPDATE_PHYSICS_SETTINGS);

        assertStage2Classified(
                decode(
                        decoder,
                        registry,
                        resolver,
                        new LambdaUndoDouble(
                                invocations,
                                null,
                                new GraphEditorLambdaClosure(invocations),
                                new SafeClosureDouble(invocations)),
                        "Graph editor edit"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "ANIMATION_ATTRIBUTE",
                "animation-attribute",
                null,
                "attribute",
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);

        assertEquals(0, invocations.get(), "No LambdaUndo closure callback may ever be invoked during Stage 2");
    }

    @Test
    void bundledClosureRuleCatalogCoversAllNineSitesAcrossReviewedVersionsAndRejectsOutOfRangeVersions() {
        final NativeHistoryClosureRuleCatalog catalog = NativeHistoryClosureRuleCatalog.instance();
        assertTrue(catalog.isLoaded(), "Bundled editor-history-closure-rules.json must load cleanly");
        assertEquals(9, catalog.rules().size(), "Expected all 9 Stage 2 closure classification rules");

        // LocalSimpleUndoImpl (4 sites)
        final var deformPathCornerRule = matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.doc.model.extension.controller.n")
                .orElseThrow();
        assertEquals("local-simple.deform-path-corner", deformPathCornerRule.id());
        assertEquals("DEFORM_PATH", deformPathCornerRule.targetType());
        assertEquals("controller", deformPathCornerRule.property());
        assertEquals(CubismOperation.UPDATE_DEFORM_PATH, deformPathCornerRule.operation());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.doc.model.texture.s")
                .isPresent());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.0.00",
                        "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.T")
                .isPresent());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.1.00",
                        "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.V")
                .isPresent());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.X")
                .isPresent());
        assertFalse(
                matchRule(
                                catalog,
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                "5.0.00",
                                "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.X")
                        .isPresent(),
                "5.3.05 atlas class must not match on 5.0.00");
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.0.00",
                        "com.live2d.cubism.view.palette.project.projectTree.am")
                .isPresent());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.view.palette.project.projectTree.ak")
                .isPresent());

        // LambdaUndo (5 non-domain sites)
        for (final var versionAndClass : List.of(
                Map.entry("5.0.00", "com.live2d.cubism.doc.animation.K"),
                Map.entry("5.2.02", "com.live2d.cubism.doc.animation.L"),
                Map.entry("5.2.03", "com.live2d.cubism.doc.animation.M"),
                Map.entry("5.2.03", "com.live2d.cubism.doc.animation.N"),
                Map.entry("5.3.00", "com.live2d.cubism.doc.animation.L"),
                Map.entry("5.3.05", "com.live2d.cubism.doc.animation.L"),
                Map.entry("5.3.05", "com.live2d.cubism.doc.animation.M"))) {
            final var bookmarkRule = matchRule(
                            catalog,
                            NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                            versionAndClass.getKey(),
                            versionAndClass.getValue())
                    .orElseThrow();
            assertEquals("lambda.scene-parameter-bookmark-label", bookmarkRule.id());
            assertEquals("ANIMATION_SCENE", bookmarkRule.targetType());
            assertEquals("parameterBookmark", bookmarkRule.property());
            assertEquals(CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS, bookmarkRule.operation());
        }
        assertFalse(
                matchRule(
                                catalog,
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "5.3.05",
                                "com.live2d.cubism.doc.model.k")
                        .isPresent(),
                "Targetless redo closure com.live2d.cubism.doc.model.k must not match lambda.controllable-label-color");
        final var labelColorRule = matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.doc.model.l")
                .orElseThrow();
        assertEquals("lambda.controllable-label-color", labelColorRule.id());
        assertEquals("EDITOR_OBJECT", labelColorRule.targetType());
        assertEquals("editor-object", labelColorRule.fallbackId());
        assertEquals("labelColor", labelColorRule.property());
        assertEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, labelColorRule.operation());
        assertEquals(Optional.of("a"), labelColorRule.captureField());
        assertEquals(
                Set.of("ART_MESH", "ART_PATH", "ALIAS", "PART", "GLUE", "WARP_DEFORMER", "ROTATION_DEFORMER"),
                labelColorRule.allowedTargetTypes());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.2.05",
                        "com.live2d.cubism.doc.model.deformer.autoYure.M")
                .isPresent());
        assertFalse(
                matchRule(
                                catalog,
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "5.0.00",
                                "com.live2d.cubism.doc.model.deformer.autoYure.M")
                        .isPresent(),
                "AutoYure local config closure must not match on 5.0.00");
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.doc.modeling.ui.viewer.physics.fG")
                .isPresent());
        assertTrue(matchRule(
                        catalog,
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.3.05",
                        "com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor.x")
                .isPresent());
    }

    @Test
    void failClosedPathsFallbackSafelyToOpaqueDocumentAndGenericOperation() {
        final VerifiedMemberResolver fullResolver = resolver(fullSelectors(), "5.3.05");
        final NativeHistoryClosureRuleCatalog testCatalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(rule(
                        "texture-model-image-local-simple",
                        NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                        TextureModelImageLocalClosure.class,
                        "a",
                        "MODEL_IMAGE",
                        "textureImage",
                        CubismOperation.UPDATE_MODEL_TEXTURES)));
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // 1. Unmatched closure class fails closed to DOCUMENT / genericUndo / EXECUTE_EDITOR_COMMAND
        final HistoryEntryDetail unmatchedLambda = decode(
                decoder,
                registry,
                fullResolver,
                new LambdaUndoDouble(
                        invocations, null, new SafeClosureDouble(invocations), new SafeClosureDouble(invocations)),
                "Unmatched lambda");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unmatchedLambda.detailLevel());
        assertEquals("DOCUMENT", unmatchedLambda.targets().get(0).type());
        assertEquals("genericUndo", unmatchedLambda.changes().get(0).property().orElseThrow());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO,
                unmatchedLambda.degradationCode().orElseThrow());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(unmatchedLambda).operation());

        // 2. Null capture field on matched rule fails closed on target identity without throwing
        final HistoryEntryDetail nullCapture = decode(
                decoder,
                registry,
                fullResolver,
                new LocalSimpleUndoDouble(
                        invocations,
                        new TextureModelImageLocalClosure(invocations, null),
                        new SafeClosureDouble(invocations)),
                "Null capture");
        assertStage2Classified(
                nullCapture,
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "MODEL_IMAGE",
                "model-image",
                null,
                "textureImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 3. Unauthorized / missing closure getter aliases fail closed to opaque fallback
        final VerifiedMemberResolver withoutClosureGetters = resolver(selectorsWithoutClosureGetters(), "5.3.05");
        final HistoryEntryDetail unauthorizedLocal = decode(
                decoder,
                registry,
                withoutClosureGetters,
                new LocalSimpleUndoDouble(
                        invocations,
                        new TextureModelImageLocalClosure(invocations, new ModelImageDouble("tex-img-1", "BodyTex")),
                        new SafeClosureDouble(invocations)),
                "Unauthorized local");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unauthorizedLocal.detailLevel());
        assertEquals("DOCUMENT", unauthorizedLocal.targets().get(0).type());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO,
                unauthorizedLocal.degradationCode().orElseThrow());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(unauthorizedLocal).operation());

        assertEquals(0, invocations.get(), "No callback may ever be invoked on fail-closed paths");
    }

    @Test
    void selectionStatesDoNotOverrideStage1Stage2OrCoreTargetFallbackSemantics() {
        final VerifiedMemberResolver fullResolver = resolver(fullSelectors(), "5.3.05");
        final NativeHistoryClosureRuleCatalog testCatalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(
                        rule(
                                "texture-model-image-local-simple",
                                NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                                TextureModelImageLocalClosure.class,
                                "a",
                                "MODEL_IMAGE",
                                "textureImage",
                                CubismOperation.UPDATE_MODEL_TEXTURES),
                        rule(
                                "physics-settings-lambda",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                PhysicsGroupListLambdaClosure.class,
                                null,
                                "PHYSICS_SETTINGS",
                                "settings",
                                CubismOperation.UPDATE_PHYSICS_SETTINGS)));
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // 1. Stage 1 domain projection carrying changed non-empty selection lists keeps Stage 1 semantics
        final LambdaUndoDouble stage1ChangedSelection = new LambdaUndoDouble(
                        invocations,
                        new AutoYureExtensionDouble(new WarpDeformerDouble("def-auto-sel", "HairDeformer")),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations))
                .withSelection(List.of("sel-a"), List.of("sel-b"));
        assertStage1Projected(
                decode(decoder, registry, fullResolver, stage1ChangedSelection, "Auto-yure with selection"),
                "AUTO_YURE",
                "def-auto-sel",
                "HairDeformer",
                "binding",
                CubismOperation.UPDATE_AUTO_YURE_BINDING);

        // 2. Stage 1 domain projection carrying empty selection lists keeps Stage 1 semantics
        final LambdaUndoDouble stage1EmptySelection = new LambdaUndoDouble(
                        invocations,
                        new TextureAtlasDouble("atlas-sel-1", "MainAtlas"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations))
                .withSelection(List.of(), List.of());
        assertStage1Projected(
                decode(decoder, registry, fullResolver, stage1EmptySelection, "Atlas with empty selection"),
                "TEXTURE_ATLAS",
                "atlas-sel-1",
                "MainAtlas",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 3. Stage 2 LambdaUndo carrying changed selection lists keeps Stage 2 semantics
        final LambdaUndoDouble stage2LambdaSelection = new LambdaUndoDouble(
                        invocations,
                        null,
                        new SafeClosureDouble(invocations),
                        new PhysicsGroupListLambdaClosure(invocations))
                .withSelection(List.of(), List.of("sel-a"));
        assertStage2Classified(
                decode(decoder, registry, fullResolver, stage2LambdaSelection, "Physics lambda with selection"),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "PHYSICS_SETTINGS",
                "physics-settings",
                null,
                "settings",
                CubismOperation.UPDATE_PHYSICS_SETTINGS);

        // 4. Stage 2 LocalSimpleUndo carrying changed selection lists keeps Stage 2 semantics
        final LocalSimpleUndoDouble stage2LocalSelection = new LocalSimpleUndoDouble(
                        invocations,
                        new TextureModelImageLocalClosure(invocations, new ModelImageDouble("tex-sel-1", "FaceTex")),
                        new SafeClosureDouble(invocations))
                .withSelection(List.of("sel-a"), List.of());
        assertStage2Classified(
                decode(decoder, registry, fullResolver, stage2LocalSelection, "Local simple with selection"),
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
                "MODEL_IMAGE",
                "tex-sel-1",
                "FaceTex",
                "textureImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 5. Conservative coreTarget fallback (resolvedTarget present, semanticProperty empty)
        // must NOT overwrite property to "selection" when selection lists are present
        final LambdaUndoDouble coreTargetWithSelection = new LambdaUndoDouble(
                        invocations,
                        new WarpDeformerDouble("warp-core-1", "CoreWarp"),
                        new SafeClosureDouble(invocations),
                        new SafeClosureDouble(invocations))
                .withSelection(List.of("sel-a"), List.of("sel-b"));
        final HistoryEntryDetail coreTargetDetail =
                decode(decoder, registry, fullResolver, coreTargetWithSelection, "Core target with selection");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, coreTargetDetail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO,
                coreTargetDetail.degradationCode().orElseThrow());
        assertEquals("WARP_DEFORMER", coreTargetDetail.targets().get(0).type());
        assertEquals(
                Optional.of("warp-core-1"), coreTargetDetail.targets().get(0).id());
        assertEquals("genericUndo", coreTargetDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.DOCUMENT,
                coreTargetDetail.changes().get(0).context().kind());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(coreTargetDetail).operation());

        assertEquals(0, invocations.get(), "No callback may ever be invoked when selection states are present");
    }

    @Test
    void indexedClosureLookupPreservesDeclarationOrderAcrossRulesAndVariants() {
        final String sharedClass = SceneHandlerLambdaClosure.class.getName();
        final NativeHistoryClosureRuleCatalog catalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(
                        new NativeHistoryClosureRuleCatalog.ClosureRule(
                                "first-rule",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "ANIMATION_SCENE",
                                "first-scene",
                                "scene",
                                CubismOperation.UPDATE_ANIMATION_SCENE,
                                Optional.empty(),
                                List.of(
                                        new NativeHistoryClosureRuleCatalog.VersionVariant(
                                                NativeHistoryClosureRuleCatalog.VersionRange.parse("5.0.00-5.1.03"),
                                                Set.of(sharedClass)),
                                        new NativeHistoryClosureRuleCatalog.VersionVariant(
                                                NativeHistoryClosureRuleCatalog.VersionRange.parse("5.2.00-5.2.03"),
                                                Set.of(sharedClass)))),
                        new NativeHistoryClosureRuleCatalog.ClosureRule(
                                "second-overlapping-rule",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "ANIMATION_SCENE",
                                "second-scene",
                                "scene",
                                CubismOperation.UPDATE_ANIMATION_SCENE,
                                Optional.empty(),
                                List.of(new NativeHistoryClosureRuleCatalog.VersionVariant(
                                        NativeHistoryClosureRuleCatalog.VersionRange.parse("5.0.00-5.3.05"),
                                        Set.of(sharedClass))))));

        assertEquals(
                "first-rule",
                matchRule(catalog, NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, "5.1.00", sharedClass)
                        .orElseThrow()
                        .id());
        assertEquals(
                "first-rule",
                matchRule(catalog, NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, "5.2.03", sharedClass)
                        .orElseThrow()
                        .id());
        assertEquals(
                "second-overlapping-rule",
                matchRule(catalog, NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, "5.3.00", sharedClass)
                        .orElseThrow()
                        .id());
        assertTrue(
                matchRule(catalog, NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO, "5.3.00", sharedClass)
                        .isEmpty());
        assertTrue(catalog.matchRule(null, CubismVersion.parse("5.3.00"), sharedClass)
                .isEmpty());
        assertTrue(catalog.matchRule(NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, null, sharedClass)
                .isEmpty());
        assertTrue(catalog.matchRule(
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, CubismVersion.parse("5.3.00"), null)
                .isEmpty());
    }

    @Test
    void versionTupleTryParseAndVersionCacheHandleEdgeCasesCrossVersionSwitchAndSecondaryClosure() {
        // Valid versions (including surrounding whitespace and leading zeros)
        assertEquals(
                Optional.of(CubismVersion.parse("5.3.05")), NativeHistoryClosureRuleCatalog.tryParseVersion("5.3.05"));
        assertEquals(
                Optional.of(CubismVersion.parse("5.0.00")),
                NativeHistoryClosureRuleCatalog.tryParseVersion("  5.0.00 \t"));

        // Invalid versions: null, blank, missing/extra segments, trailing dot, non-numeric
        for (final String invalid : List.of(
                "", "   ", "5", "5.3", "5.3.", "5.3.05.", "5.3.05.1", ".3.05", "5..05", "5.3.x", "5. 3.05", "abc")) {
            assertTrue(
                    NativeHistoryClosureRuleCatalog.tryParseVersion(invalid).isEmpty(),
                    "Expected invalid version to be rejected: '" + invalid + "'");
        }
        assertTrue(NativeHistoryClosureRuleCatalog.tryParseVersion(null).isEmpty());

        // Cross-version switching on the same catalog instance + secondaryClosure fallback
        final NativeHistoryClosureRuleCatalog catalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(
                        new NativeHistoryClosureRuleCatalog.ClosureRule(
                                "v50-rule",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "ANIMATION_SCENE",
                                "v50-scene",
                                "scene",
                                CubismOperation.UPDATE_ANIMATION_SCENE,
                                Optional.empty(),
                                List.of(new NativeHistoryClosureRuleCatalog.VersionVariant(
                                        NativeHistoryClosureRuleCatalog.VersionRange.parse("5.0.00-5.0.06"),
                                        Set.of(SceneHandlerLambdaClosure.class.getName())))),
                        new NativeHistoryClosureRuleCatalog.ClosureRule(
                                "v53-rule",
                                NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                                "ANIMATION_SCENE",
                                "v53-scene",
                                "scene",
                                CubismOperation.UPDATE_ANIMATION_SCENE,
                                Optional.empty(),
                                List.of(new NativeHistoryClosureRuleCatalog.VersionVariant(
                                        NativeHistoryClosureRuleCatalog.VersionRange.parse("5.3.00-5.3.05"),
                                        Set.of(SceneHandlerLambdaClosure.class.getName()))))));

        final AtomicInteger invocations = new AtomicInteger();
        final SceneHandlerLambdaClosure matching = new SceneHandlerLambdaClosure(invocations);
        final SafeClosureDouble unmatched = new SafeClosureDouble(invocations);

        final VerifiedMemberResolver resolver50 = resolver(fullSelectors(), "5.0.04");
        final VerifiedMemberResolver resolver53 = resolver(fullSelectors(), "5.3.05");
        final VerifiedMemberResolver resolverInvalid = resolver(fullSelectors(), "5.3.05.");

        // 5.0.04 matches v50-rule via primaryClosure
        assertEquals(
                "v50-rule",
                catalog.classify(NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, resolver50, matching, unmatched)
                        .orElseThrow()
                        .ruleId());
        // Switch to 5.3.05 and match via secondaryClosure when primaryClosure is unmatched
        assertEquals(
                "v53-rule",
                catalog.classify(NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, resolver53, unmatched, matching)
                        .orElseThrow()
                        .ruleId());
        // Switch to invalid version (trailing dot) -> must fail closed
        assertTrue(
                catalog.classify(NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, resolverInvalid, matching, null)
                        .isEmpty());
        // Switch back to 5.0.04 with null primaryClosure -> matches v50-rule via secondaryClosure
        assertEquals(
                "v50-rule",
                catalog.classify(NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, resolver50, null, matching)
                        .orElseThrow()
                        .ruleId());
        assertEquals(0, invocations.get(), "No closure callback may ever be invoked");
    }

    @Test
    void stage2LabelColorLambdaProjectsAllSevenControllableTypesFromSecondaryUndoClosureAndFallsBackSafely()
            throws Exception {
        final VerifiedMemberResolver resolver = resolver(fullSelectors(), "5.3.05");
        final Set<String> controllableTypes =
                Set.of("ART_MESH", "ART_PATH", "ALIAS", "PART", "GLUE", "WARP_DEFORMER", "ROTATION_DEFORMER");
        final NativeHistoryClosureRuleCatalog testCatalog = new NativeHistoryClosureRuleCatalog(
                true,
                List.of(new NativeHistoryClosureRuleCatalog.ClosureRule(
                        "lambda.controllable-label-color",
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "EDITOR_OBJECT",
                        "editor-object",
                        "labelColor",
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        Optional.of("a"),
                        controllableTypes,
                        List.of(new NativeHistoryClosureRuleCatalog.VersionVariant(
                                NativeHistoryClosureRuleCatalog.VersionRange.parse("5.0.00-5.3.05"),
                                Set.of(LabelColorUndoLambdaClosure.class.getName()))))));
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        record LabelColorCase(
                Object captured,
                String expectedType,
                String expectedId,
                String expectedName,
                CubismOperation expectedOp) {}

        final List<LabelColorCase> cases = List.of(
                new LabelColorCase(
                        new ArtMeshDouble("ArtMesh1", "FaceMesh"),
                        "ART_MESH",
                        "ArtMesh1",
                        "FaceMesh",
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES),
                new LabelColorCase(
                        new ArtPathDouble("ArtPath1", "HairLine"),
                        "ART_PATH",
                        "ArtPath1",
                        "HairLine",
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES),
                new LabelColorCase(
                        new AliasDouble("Alias1", "HairAlias"),
                        "ALIAS",
                        "Alias1",
                        "HairAlias",
                        CubismOperation.UPDATE_ALIAS_PROPERTIES),
                new LabelColorCase(
                        new PartDouble("Part1", "HeadPart"),
                        "PART",
                        "Part1",
                        "HeadPart",
                        CubismOperation.UPDATE_PART_PROPERTIES),
                new LabelColorCase(
                        new GlueDouble("Glue1", "NeckGlue"),
                        "GLUE",
                        "Glue1",
                        "NeckGlue",
                        CubismOperation.UPDATE_GLUE_PROPERTIES),
                new LabelColorCase(
                        new WarpDeformerDouble("Warp1", "HeadWarp"),
                        "WARP_DEFORMER",
                        "Warp1",
                        "HeadWarp",
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES),
                new LabelColorCase(
                        new RotationDeformerDouble("Rot1", "ArmRot"),
                        "ROTATION_DEFORMER",
                        "Rot1",
                        "ArmRot",
                        CubismOperation.UPDATE_DEFORMER_PROPERTIES));

        // Realistic LambdaUndo structure: redoFunc (primaryClosure) is targetless, undoFunc (secondaryClosure)
        // carries the ACParameterControllableHandler subclass in field 'a'.
        for (final LabelColorCase tc : cases) {
            final HistoryEntryDetail detail = decode(
                    decoder,
                    registry,
                    resolver,
                    new LambdaUndoDouble(
                            invocations,
                            null,
                            new LabelColorUndoLambdaClosure(invocations, tc.captured()),
                            new LabelColorRedoLambdaClosure(invocations)),
                    "Label color edit");
            assertStage2Classified(
                    detail,
                    GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                    tc.expectedType(),
                    tc.expectedId(),
                    tc.expectedName(),
                    "labelColor",
                    tc.expectedOp());
            assertEquals(
                    Optional.of(tc.expectedId()),
                    NativeHistoryOperations.resolve(detail).subjectId(),
                    "Expected real subjectId for " + tc.expectedType());
        }

        // Fail-closed fallback 1: captured field 'a' is null -> EDITOR_OBJECT / editor-object
        final HistoryEntryDetail nullCapture = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        null,
                        new LabelColorUndoLambdaClosure(invocations, null),
                        new LabelColorRedoLambdaClosure(invocations)),
                "Label color null capture");
        assertStage2Classified(
                nullCapture,
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "EDITOR_OBJECT",
                "editor-object",
                null,
                "labelColor",
                CubismOperation.EXECUTE_EDITOR_COMMAND);

        // Fail-closed fallback 2: captured field 'a' projects to a valid type NOT in allowedTargetTypes (MODEL_IMAGE)
        final HistoryEntryDetail disallowedTarget = decode(
                decoder,
                registry,
                resolver,
                new LambdaUndoDouble(
                        invocations,
                        null,
                        new LabelColorUndoLambdaClosure(invocations, new ModelImageDouble("img-disallowed", "Tex")),
                        new LabelColorRedoLambdaClosure(invocations)),
                "Label color disallowed target");
        assertStage2Classified(
                disallowedTarget,
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                "EDITOR_OBJECT",
                "editor-object",
                null,
                "labelColor",
                CubismOperation.EXECUTE_EDITOR_COMMAND);

        assertEquals(0, invocations.get(), "No closure callback may ever be invoked during label-color decoding");

        // Verify parse() supports allowedTargetTypes and rejects invalid/empty definitions
        final String validJson = """
                {
                  "format": "turboism.editor-history-closure-rules/v1",
                  "schemaVersion": 1,
                  "rules": [
                    {
                      "id": "lambda.test-allowlist",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "EDITOR_OBJECT",
                      "fallbackId": "editor-object",
                      "property": "labelColor",
                      "operation": "EXECUTE_EDITOR_COMMAND",
                      "captureField": "a",
                      "allowedTargetTypes": [ "ART_MESH", "PART" ],
                      "variants": [
                        { "versions": "5.0.00-5.3.05", "closureClasses": [ "com.example.UndoClosure" ] }
                      ]
                    }
                  ]
                }
                """;
        final NativeHistoryClosureRuleCatalog parsed = NativeHistoryClosureRuleCatalog.parse(
                new ByteArrayInputStream(validJson.getBytes(StandardCharsets.UTF_8)));
        assertEquals(Set.of("ART_MESH", "PART"), parsed.rules().get(0).allowedTargetTypes());

        final String emptyAllowlistJson = validJson.replace("[ \"ART_MESH\", \"PART\" ]", "[]");
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeHistoryClosureRuleCatalog.parse(
                        new ByteArrayInputStream(emptyAllowlistJson.getBytes(StandardCharsets.UTF_8))));

        final String nonArrayAllowlistJson = validJson.replace("[ \"ART_MESH\", \"PART\" ]", "\"ART_MESH\"");
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeHistoryClosureRuleCatalog.parse(
                        new ByteArrayInputStream(nonArrayAllowlistJson.getBytes(StandardCharsets.UTF_8))));

        final String withoutCaptureFieldJson = validJson.replace("\"captureField\": \"a\",", "");
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeHistoryClosureRuleCatalog.parse(
                        new ByteArrayInputStream(withoutCaptureFieldJson.getBytes(StandardCharsets.UTF_8))));
    }

    private static Optional<NativeHistoryClosureRuleCatalog.ClosureRule> matchRule(
            final NativeHistoryClosureRuleCatalog catalog,
            final NativeHistoryClosureRuleCatalog.EntryKind kind,
            final String version,
            final String closureClassName) {
        return catalog.matchRule(
                kind, NativeHistoryClosureRuleCatalog.tryParseVersion(version).orElseThrow(), closureClassName);
    }

    private static NativeHistoryClosureRuleCatalog.ClosureRule rule(
            final String id,
            final NativeHistoryClosureRuleCatalog.EntryKind kind,
            final Class<?> closureClass,
            final String captureField,
            final String targetType,
            final String property,
            final CubismOperation operation) {
        final String fallbackId = targetType.toLowerCase().replace('_', '-');
        return new NativeHistoryClosureRuleCatalog.ClosureRule(
                id,
                kind,
                targetType,
                fallbackId,
                property,
                operation,
                Optional.ofNullable(captureField),
                List.of(new NativeHistoryClosureRuleCatalog.VersionVariant(
                        NativeHistoryClosureRuleCatalog.VersionRange.parse("5.0.00-5.3.05"),
                        Set.of(closureClass.getName()))));
    }

    private static HistoryEntryDetail decode(
            final GenericUndoableDecoder decoder,
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label) {
        final NativeHistoryDecodeResult result =
                decoder.decode(entry, label, new NativeHistoryDecodeContext(resolver), 0, registry);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        return result.detail().orElseThrow();
    }

    private static void assertStage1Projected(
            final HistoryEntryDetail detail,
            final String expectedTargetType,
            final String expectedId,
            final String expectedName,
            final String expectedProperty,
            final CubismOperation expectedOperation) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_PROJECTED,
                detail.degradationCode().orElseThrow());
        final HistoryTarget target = detail.targets().get(0);
        assertEquals(expectedTargetType, target.type());
        assertEquals(Optional.ofNullable(expectedId), target.id());
        assertEquals(Optional.ofNullable(expectedName), target.displayName());
        assertEquals(1, detail.changes().size());
        assertEquals(expectedProperty, detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                detail.changes().get(0).context().kind());
        assertEquals(expectedOperation, NativeHistoryOperations.resolve(detail).operation());
    }

    private static void assertStage2Classified(
            final HistoryEntryDetail detail,
            final String expectedDiagnostic,
            final String expectedTargetType,
            final String expectedId,
            final String expectedName,
            final String expectedProperty,
            final CubismOperation expectedOperation) {
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(expectedDiagnostic, detail.degradationCode().orElseThrow());
        final HistoryTarget target = detail.targets().get(0);
        assertEquals(expectedTargetType, target.type());
        assertEquals(Optional.ofNullable(expectedId), target.id());
        assertEquals(Optional.ofNullable(expectedName), target.displayName());
        assertEquals(1, detail.changes().size());
        assertEquals(expectedProperty, detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                detail.changes().get(0).context().kind());
        assertEquals(expectedOperation, NativeHistoryOperations.resolve(detail).operation());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors, final String version) {
        return TestVerifiedResolvers.create(
                version,
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                ClosureUndoProjectionClassificationTest.class.getClassLoader());
    }

    private static List<StaticSelector> selectorsWithoutClosureGetters() {
        final List<StaticSelector> s = new ArrayList<>();
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.undoable.class", internal(BaseUndoable.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.selection.class", internal(SelectionUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.entry.pre-selection",
                BaseUndoable.class,
                "getPreSelectionState",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.entry.post-selection",
                BaseUndoable.class,
                "getPostSelectionState",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.lambda-undo.class", internal(LambdaUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.target-data",
                LambdaUndoDouble.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.local-simple-undo.class", internal(LocalSimpleUndoDouble.class)));
        // Core ID/GUID/controllable sources
        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.part-id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartDouble.class)));
        s.add(method("cubism.editor-model.part-source.id", PartDouble.class, "getPartId", desc(IdDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(ArtPathDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.alias-source.class", internal(AliasDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationDeformerDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.deformer-source.class", internal(WarpDeformerDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-source.class", internal(WarpDeformerDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-deformer-source.class", internal(WarpDeformerDouble.class)));
        s.add(method(
                "cubism.editor-model.deformer-source.id", WarpDeformerDouble.class, "getId", desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableDouble.class,
                "getId",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.deformer-source.name",
                WarpDeformerDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        // Auto-yure extension
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.auto-yure-config-extension.class", internal(AutoYureExtensionDouble.class)));
        s.add(method(
                "cubism.editor-model.editable-mesh-extension.owner",
                AutoYureExtensionDouble.class,
                "getOwner",
                "()Ljava/lang/Object;"));
        // 6 texture / PSD classes
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-atlas.class", internal(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.guid", TextureAtlasDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.name", TextureAtlasDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.guid", ModelImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.name", ModelImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-wrapper.class",
                internal(ProjectTreeModelImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.guid",
                ProjectTreeModelImageWrapperDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.name",
                ProjectTreeModelImageWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-group-wrapper.class",
                internal(ProjectTreeModelImageGroupWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-group-wrapper.name",
                ProjectTreeModelImageGroupWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layered-image-wrapper.class", internal(LayeredImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                LayeredImageWrapperDouble.class,
                "getImage",
                desc(LayeredImageDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.guid", LayeredImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.name", LayeredImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layer-selector-map.class", internal(LayerSelectorMapDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.model-image-filter-env.class", internal(ModelImageFilterEnvDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image-filter-env.current-image-guid",
                ModelImageFilterEnvDouble.class,
                "getCurrentImageGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-model-image.class", internal(TextureInputModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                TextureInputModelImageDouble.class,
                "getModelImageGuid",
                desc(GuidDouble.class)));
        return s;
    }

    private static List<StaticSelector> fullSelectors() {
        final List<StaticSelector> s = new ArrayList<>(selectorsWithoutClosureGetters());
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.undo-func",
                LambdaUndoDouble.class,
                "getUndoFunc",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.redo-func",
                LambdaUndoDouble.class,
                "getRedoFunc",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.local-simple-undo.on-undo",
                LocalSimpleUndoDouble.class,
                "getOnUndo",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.local-simple-undo.on-redo",
                LocalSimpleUndoDouble.class,
                "getOnRedo",
                "()Ljava/lang/Object;"));
        return s;
    }

    static class BaseUndoable {
        private List<?> preSelectionState;
        private List<?> postSelectionState;

        public List<?> getPreSelectionState() {
            return preSelectionState;
        }

        public List<?> getPostSelectionState() {
            return postSelectionState;
        }

        void setSelectionState(final List<?> preSelectionState, final List<?> postSelectionState) {
            this.preSelectionState = preSelectionState;
            this.postSelectionState = postSelectionState;
        }
    }

    public static final class SelectionUndoDouble extends BaseUndoable {}

    public static final class LambdaUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;
        private final Object targetData;
        private final Object undoFunc;
        private final Object redoFunc;

        LambdaUndoDouble(
                final AtomicInteger invocations,
                final Object targetData,
                final Object undoFunc,
                final Object redoFunc) {
            this.invocations = invocations;
            this.targetData = targetData;
            this.undoFunc = undoFunc;
            this.redoFunc = redoFunc;
        }

        LambdaUndoDouble withSelection(final List<?> preSelection, final List<?> postSelection) {
            setSelectionState(preSelection, postSelection);
            return this;
        }

        public Object getTargetData() {
            return targetData;
        }

        public Object getUndoFunc() {
            return undoFunc;
        }

        public Object getRedoFunc() {
            return redoFunc;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("LambdaUndo.undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("LambdaUndo.redo() must never be invoked");
        }
    }

    public static final class LocalSimpleUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;
        private final Object onUndo;
        private final Object onRedo;

        LocalSimpleUndoDouble(final AtomicInteger invocations, final Object onUndo, final Object onRedo) {
            this.invocations = invocations;
            this.onUndo = onUndo;
            this.onRedo = onRedo;
        }

        LocalSimpleUndoDouble withSelection(final List<?> preSelection, final List<?> postSelection) {
            setSelectionState(preSelection, postSelection);
            return this;
        }

        public Object getOnUndo() {
            return onUndo;
        }

        public Object getOnRedo() {
            return onRedo;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("LocalSimpleUndoImpl.undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("LocalSimpleUndoImpl.redo() must never be invoked");
        }
    }

    public static class SafeClosureDouble {
        private final AtomicInteger invocations;

        SafeClosureDouble(final AtomicInteger invocations) {
            this.invocations = invocations;
        }

        public Object invoke() {
            invocations.incrementAndGet();
            throw new AssertionError("Closure.invoke() must never be invoked");
        }
    }

    public static final class DeformPathLocalClosure extends SafeClosureDouble {
        DeformPathLocalClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class TextureModelImageLocalClosure extends SafeClosureDouble {
        private final Object a;

        TextureModelImageLocalClosure(final AtomicInteger invocations, final Object captured) {
            super(invocations);
            this.a = captured;
        }
    }

    public static final class AtlasLayoutLocalClosure extends SafeClosureDouble {
        private final Object a;

        AtlasLayoutLocalClosure(final AtomicInteger invocations, final Object captured) {
            super(invocations);
            this.a = captured;
        }
    }

    public static final class ProjectTreeModelImageLocalClosure extends SafeClosureDouble {
        private final Object a;

        ProjectTreeModelImageLocalClosure(final AtomicInteger invocations, final Object captured) {
            super(invocations);
            this.a = captured;
        }
    }

    public static final class SceneHandlerLambdaClosure extends SafeClosureDouble {
        SceneHandlerLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class LabelColorLambdaClosure extends SafeClosureDouble {
        LabelColorLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class LabelColorRedoLambdaClosure extends SafeClosureDouble {
        LabelColorRedoLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class LabelColorUndoLambdaClosure extends SafeClosureDouble {
        private final Object a;

        LabelColorUndoLambdaClosure(final AtomicInteger invocations, final Object captured) {
            super(invocations);
            this.a = captured;
        }
    }

    public static final class AutoYureConfigLambdaClosure extends SafeClosureDouble {
        AutoYureConfigLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class PhysicsGroupListLambdaClosure extends SafeClosureDouble {
        PhysicsGroupListLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class GraphEditorLambdaClosure extends SafeClosureDouble {
        GraphEditorLambdaClosure(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class GuidDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class IdDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public abstract static class ControllableDouble {
        private final IdDouble id;
        private final String name;

        ControllableDouble(final String id, final String name) {
            this.id = new IdDouble(id);
            this.name = name;
        }

        public IdDouble getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static final class WarpDeformerDouble extends ControllableDouble {
        WarpDeformerDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class RotationDeformerDouble extends ControllableDouble {
        RotationDeformerDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class ArtMeshDouble extends ControllableDouble {
        ArtMeshDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class ArtPathDouble extends ControllableDouble {
        ArtPathDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class AliasDouble extends ControllableDouble {
        AliasDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class GlueDouble extends ControllableDouble {
        GlueDouble(final String id, final String name) {
            super(id, name);
        }
    }

    public static final class PartDouble extends ControllableDouble {
        PartDouble(final String id, final String name) {
            super(id, name);
        }

        public IdDouble getPartId() {
            return getId();
        }
    }

    public static final class AutoYureExtensionDouble {
        private final Object owner;

        AutoYureExtensionDouble(final Object owner) {
            this.owner = owner;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class TextureAtlasDouble {
        private final GuidDouble guid;
        private final String name;

        TextureAtlasDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ModelImageDouble {
        private final GuidDouble guid;
        private final String name;

        ModelImageDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayeredImageDouble {
        private final GuidDouble guid;
        private final String name;

        LayeredImageDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayeredImageWrapperDouble {
        private final LayeredImageDouble image;

        LayeredImageWrapperDouble(final LayeredImageDouble image) {
            this.image = image;
        }

        public LayeredImageDouble getImage() {
            return image;
        }
    }

    public static final class LayerSelectorMapDouble {}

    public static final class ModelImageFilterEnvDouble {
        private final GuidDouble guid;

        ModelImageFilterEnvDouble(final String guid) {
            this.guid = new GuidDouble(guid);
        }

        public GuidDouble getCurrentImageGuid() {
            return guid;
        }
    }

    public static final class TextureInputModelImageDouble {
        private final GuidDouble guid;

        TextureInputModelImageDouble(final String guid) {
            this.guid = new GuidDouble(guid);
        }

        public GuidDouble getModelImageGuid() {
            return guid;
        }
    }

    public static final class ProjectTreeModelImageWrapperDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("img-1");
        }

        public String getName() {
            return "Image";
        }

        public String getMemo() {
            return "";
        }
    }

    public static final class ProjectTreeModelImageGroupWrapperDouble {
        public String getName() {
            return "Group";
        }
    }
}
