package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.texture.EditorTextureAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.ModelTextures;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for model-level texture input mode control, preview reduction ratio control,
 * locked cached atlas projection, and headless raw-image restoration from locked cached atlases.
 */
class EditorTextureModeAndAtlasRestoreTest {

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void readsTextureInputModePreviewRatioLockedCachedAtlasAndCapabilities(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        assertTrue(textures.supportsTextureInputModeControl());
        assertTrue(textures.supportsPreviewReductionRatioControl());
        assertTrue(textures.supportsGenerateRawImagesFromTextureAtlas());

        fixture.manager.modelImageMode = Boolean.TRUE;
        assertEquals(ModelTextures.TextureInputMode.MODEL_IMAGE, textures.textureInputMode());

        fixture.manager.modelImageMode = Boolean.FALSE;
        assertEquals(ModelTextures.TextureInputMode.TEXTURE_ATLAS, textures.textureInputMode());

        fixture.manager.modelImageMode = null;
        assertEquals(ModelTextures.TextureInputMode.UNSET, textures.textureInputMode());

        fixture.manager.previewReductionRatio = 2;
        assertEquals(2, textures.previewReductionRatio());

        final List<AtlasTexture> atlases = textures.textureAtlases();
        assertEquals(2, atlases.size());
        assertTrue(atlases.get(0).lockedCachedAtlas());
        assertFalse(atlases.get(1).lockedCachedAtlas());

        // Atlas with lock flag true but null cached image must report lockedCachedAtlas == false
        fixture.lockedAtlas.cachedAtlasImage = null;
        assertFalse(textures.textureAtlases().get(0).lockedCachedAtlas());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void setsTextureInputModeInsideUndoEnvelopeAndRejectsInvalidModes(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        assertThrows(NullPointerException.class, () -> textures.setTextureInputMode(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> textures.setTextureInputMode(ModelTextures.TextureInputMode.UNSET));
        assertTrue(fixture.editMode.edits.isEmpty());

        // Switching out of UNSET is rejected explicitly to preserve Undo symmetry
        fixture.manager.modelImageMode = null;
        assertThrows(
                IllegalStateException.class,
                () -> textures.setTextureInputMode(ModelTextures.TextureInputMode.MODEL_IMAGE));
        assertTrue(fixture.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);

        // No-op write when already at target mode emits no Undo entry or dirty state
        fixture.manager.modelImageMode = Boolean.TRUE;
        textures.setTextureInputMode(ModelTextures.TextureInputMode.MODEL_IMAGE);
        assertTrue(fixture.editMode.edits.isEmpty());
        assertEquals(0, fixture.manager.changeToModelImageCalls);
        assertFalse(fixture.document.dirty);
        assertFalse(fixture.source.instancesUpdated);
        assertFalse(fixture.pack.repainted);

        fixture.manager.modelImageMode = Boolean.TRUE;
        textures.setTextureInputMode(ModelTextures.TextureInputMode.TEXTURE_ATLAS);

        assertEquals(ModelTextures.TextureInputMode.TEXTURE_ATLAS, textures.textureInputMode());
        assertEquals(1, fixture.manager.changeToAtlasCalls);
        assertEquals(List.of("Turboism: Set Texture Input Mode"), fixture.editMode.labels);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        fixture.source.instancesUpdated = false;
        fixture.pack.repainted = false;
        fixture.editMode.undo();
        assertEquals(ModelTextures.TextureInputMode.MODEL_IMAGE, textures.textureInputMode());
        assertEquals(1, fixture.manager.changeToModelImageCalls);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        fixture.editMode.redo();
        assertEquals(ModelTextures.TextureInputMode.TEXTURE_ATLAS, textures.textureInputMode());
        assertEquals(2, fixture.manager.changeToAtlasCalls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void setsPreviewReductionRatioInsideUndoEnvelopeAndValidatesAllowedValues(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        for (int invalid : new int[] {-1, 0, 3, 5, 6, 16}) {
            assertThrows(IllegalArgumentException.class, () -> textures.setPreviewReductionRatio(invalid));
        }
        assertTrue(fixture.editMode.edits.isEmpty());

        fixture.manager.previewReductionRatio = 1;
        // No-op write when already at target ratio emits no Undo entry or dirty state
        textures.setPreviewReductionRatio(1);
        assertTrue(fixture.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
        assertFalse(fixture.source.instancesUpdated);
        assertFalse(fixture.pack.repainted);

        for (int ratio : new int[] {2, 4, 8, 1}) {
            fixture.source.instancesUpdated = false;
            fixture.pack.repainted = false;
            textures.setPreviewReductionRatio(ratio);
            assertEquals(ratio, textures.previewReductionRatio());
            assertTrue(fixture.source.instancesUpdated);
            assertTrue(fixture.pack.repainted);
            assertTrue(fixture.document.dirty);
        }

        // Undo last change (8 -> 1) should restore 8 and refresh
        fixture.source.instancesUpdated = false;
        fixture.pack.repainted = false;
        fixture.editMode.undo();
        assertEquals(8, textures.previewReductionRatio());
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        fixture.editMode.redo();
        assertEquals(1, textures.previewReductionRatio());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void generatesRawImagesFromLockedCachedAtlasForDefaultAndTargetedMeshesWithUndo(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        // Empty targets selects all unlocked ArtMeshes bound to locked cached atlases (ArtMeshA only).
        final ModelTextures.RawImagesFromAtlasResult defaultResult =
                textures.generateRawImagesFromTextureAtlas(List.of());
        assertEquals(List.of(new RawImageId("raw-restored-1")), defaultResult.rawImageIds());
        assertEquals("Restored Group 1", defaultResult.modelImageGroupName());
        assertEquals(List.of(new ArtMeshId("ArtMeshA")), defaultResult.affectedArtMeshIds());
        assertEquals(1, fixture.manager.handler.generateCalls);
        assertEquals(List.of(fixture.meshLockedAtlasUnlocked), fixture.manager.handler.lastTargets);
        assertEquals(List.of("Turboism: Generate Raw Images From Texture Atlas"), fixture.editMode.labels);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        // Undo rolls back restored raw image and model image group.
        fixture.editMode.undo();
        assertEquals(1, fixture.manager.rawImages.size());
        assertEquals(1, fixture.manager.modelImageGroups.size());

        // Redo re-applies restored raw image and model image group.
        fixture.editMode.redo();
        assertEquals(2, fixture.manager.rawImages.size());
        assertEquals(2, fixture.manager.modelImageGroups.size());

        // Explicit target list passes the exact requested ArtMesh.
        final ModelTextures.RawImagesFromAtlasResult targetedResult =
                textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA")));
        assertEquals(List.of(new RawImageId("raw-restored-2")), targetedResult.rawImageIds());
        assertEquals("Restored Group 2", targetedResult.modelImageGroupName());
        assertEquals(List.of(new ArtMeshId("ArtMeshA")), targetedResult.affectedArtMeshIds());
        assertEquals(2, fixture.manager.handler.generateCalls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void generateRawImagesPreValidatesBeforeOpeningUndoOrCallingHandler(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        // 1. Unknown ArtMeshId -> NoSuchElementException
        assertThrows(
                NoSuchElementException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("MissingMesh"))));

        // 2. Locked ArtMeshId -> IllegalStateException
        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshLocked"))));

        // 3. Target bound to unlocked atlas -> IllegalStateException
        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshUnlockedAtlas"))));

        // 4. Target whose current input is MODEL_IMAGE (even with stored atlas input) -> IllegalStateException
        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshModelImageActive"))));

        // 5. Target bound to locked atlas with null cached image -> IllegalStateException
        fixture.lockedAtlas.cachedAtlasImage = null;
        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA"))));

        // 6. Empty targets when no eligible mesh exists -> IllegalStateException
        assertThrows(IllegalStateException.class, () -> textures.generateRawImagesFromTextureAtlas(List.of()));

        // Critically: none of the failed pre-validations opened an Undo envelope or invoked the host handler.
        assertTrue(fixture.editMode.edits.isEmpty());
        assertEquals(0, fixture.manager.handler.generateCalls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.03", "5.2.03", "5.3.05"})
    void generateRawImagesFailsVerificationWhenHandlerProducesNoNewRawImages(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.manager.handler.suppressCreation = true;
        final ModelTextures textures = access(version).textures("session-a", fixture.source, fixture.model);

        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA"))));
        assertEquals(1, fixture.manager.handler.generateCalls);
        assertTrue(fixture.editMode.edits.isEmpty());
    }

    @Test
    void textureInputModePreviewRatioAndAtlasRestoreEmitFourPhaseLifecycleAndHonorVeto() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("texture.lifecycle.test");
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BeforeVeto:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("blocked by policy");
            }
        });
        broker.subscribe(
                owner.key(),
                TextureAtlasLifecycleEvent.Before.class,
                event -> phases.add("Before:" + event.operation()));
        broker.subscribe(
                owner.key(), TextureAtlasLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
        broker.subscribe(
                owner.key(),
                TextureAtlasLifecycleEvent.After.class,
                event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
        owner.activate();

        final EditorTextureAccess textureAccess = access("5.3.05");
        textureAccess.bindTextureAtlasLifecycleEvents(lifecycleEvents);
        final ModelTextures textures = textureAccess.textures("session-a", fixture.source, fixture.model);

        // 1. Admitted SET_TEXTURE_INPUT_MODE
        textures.setTextureInputMode(ModelTextures.TextureInputMode.TEXTURE_ATLAS);
        assertEquals(
                List.of(
                        "BeforeVeto:SET_TEXTURE_INPUT_MODE",
                        "Before:SET_TEXTURE_INPUT_MODE",
                        "On:SET_TEXTURE_INPUT_MODE",
                        "After:SET_TEXTURE_INPUT_MODE:true"),
                phases);

        // 2. Admitted SET_PREVIEW_REDUCTION_RATIO
        phases.clear();
        textures.setPreviewReductionRatio(2);
        assertEquals(
                List.of(
                        "BeforeVeto:SET_PREVIEW_REDUCTION_RATIO",
                        "Before:SET_PREVIEW_REDUCTION_RATIO",
                        "On:SET_PREVIEW_REDUCTION_RATIO",
                        "After:SET_PREVIEW_REDUCTION_RATIO:true"),
                phases);

        // 3. Admitted GENERATE_RAW_IMAGES_FROM_ATLAS
        phases.clear();
        textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA")));
        assertEquals(
                List.of(
                        "BeforeVeto:GENERATE_RAW_IMAGES_FROM_ATLAS",
                        "Before:GENERATE_RAW_IMAGES_FROM_ATLAS",
                        "On:GENERATE_RAW_IMAGES_FROM_ATLAS",
                        "After:GENERATE_RAW_IMAGES_FROM_ATLAS:true"),
                phases);

        // 4. Vetoed paths perform zero host mutations and emit no Before/On/After
        shouldVeto.set(true);
        final int editsBeforeVeto = fixture.editMode.edits.size();
        final int generateCallsBeforeVeto = fixture.manager.handler.generateCalls;
        final int toModelCallsBeforeVeto = fixture.manager.changeToModelImageCalls;

        phases.clear();
        final IllegalStateException modeVeto = assertThrows(
                IllegalStateException.class,
                () -> textures.setTextureInputMode(ModelTextures.TextureInputMode.MODEL_IMAGE));
        assertTrue(modeVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:SET_TEXTURE_INPUT_MODE"), phases);
        assertEquals(toModelCallsBeforeVeto, fixture.manager.changeToModelImageCalls);
        assertEquals(Boolean.FALSE, fixture.manager.modelImageMode);

        phases.clear();
        final IllegalStateException ratioVeto =
                assertThrows(IllegalStateException.class, () -> textures.setPreviewReductionRatio(4));
        assertTrue(ratioVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:SET_PREVIEW_REDUCTION_RATIO"), phases);
        assertEquals(2, fixture.manager.previewReductionRatio);

        phases.clear();
        final IllegalStateException restoreVeto = assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA"))));
        assertTrue(restoreVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:GENERATE_RAW_IMAGES_FROM_ATLAS"), phases);
        assertEquals(generateCallsBeforeVeto, fixture.manager.handler.generateCalls);
        assertEquals(editsBeforeVeto, fixture.editMode.edits.size());

        // 5. Host failure after admission emits BeforeVeto -> Before -> After(succeeded=false)
        shouldVeto.set(false);
        fixture.manager.handler.suppressCreation = true;
        phases.clear();
        assertThrows(
                IllegalStateException.class,
                () -> textures.generateRawImagesFromTextureAtlas(List.of(new ArtMeshId("ArtMeshA"))));
        assertEquals(
                List.of(
                        "BeforeVeto:GENERATE_RAW_IMAGES_FROM_ATLAS",
                        "Before:GENERATE_RAW_IMAGES_FROM_ATLAS",
                        "After:GENERATE_RAW_IMAGES_FROM_ATLAS:false"),
                phases);
    }

    private static EditorTextureAccess access(final String version) {
        final VerifiedMemberResolver resolver = resolver(version);
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new TxHost(Host.document));
        return new EditorTextureAccess(
                resolver,
                (identity, model) -> {},
                coordinator,
                () -> new EditorAuthoringTransactionCoordinator.Binding(
                        "doc-1", "model-1", 1L, "session-a", 1L, Thread.currentThread()));
    }

    private static VerifiedMemberResolver resolver(final String version) {
        final Set<String> capabilities = Set.of(
                EditorTextureSelectorContract.READ_CAPABILITY_ID, EditorTextureSelectorContract.WRITE_CAPABILITY_ID);
        final List<StaticSelector> values = new ArrayList<>();
        values.add(StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)));
        values.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                "()L" + internal(Host.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                desc(Document.class)));
        values.add(method(
                "cubism.editor-model.app-controller.complete-pack",
                Host.class,
                "completePack",
                desc(CompletePack.class)));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        values.add(method(
                "cubism.editor-model.modeling-document.edit-mode", Document.class, "editMode", desc(EditMode.class)));
        values.add(method("cubism.editor-model.modeling-document.mark-dirty", Document.class, "markDirty", "()V"));
        values.add(method(
                "cubism.editor-model.edit-mode.begin",
                EditMode.class,
                "begin",
                "(Ljava/lang/String;)" + type(GroupUndo.class)));
        values.add(method("cubism.editor-model.edit-mode.end", EditMode.class, "end", "(ZLjava/lang/Object;)V"));
        values.add(method("cubism.editor-model.undo.add", GroupUndo.class, "add", "(" + type(Undo.class) + "Z)Z"));
        values.add(method(
                "cubism.editor-model.undo.add-listener",
                Undo.class,
                "addListener",
                "(" + type(UndoListener.class) + ")Z"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(UndoListener.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.uu-undo.instance",
                internal(UuUndo.class),
                "INSTANCE",
                type(UuUndo.class),
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.uu-undo.local-simple-create",
                UuUndo.class,
                "create",
                "(Ljava/lang/String;Z" + type(HostAction.class) + type(HostAction.class) + "Ljava/lang/Object;)"
                        + type(Undo.class)));
        values.add(method(
                "cubism.editor-model.model-source.update-instances", ModelSource.class, "updateInstances", "()V"));
        values.add(method(
                "cubism.editor-model.complete-pack.update-part-palette", CompletePack.class, "updateParts", "(Z)V"));
        values.add(
                method("cubism.editor-model.complete-pack.update-project", CompletePack.class, "updateProject", "()V"));
        values.add(method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaint", "(Z)V"));
        values.add(method(
                "cubism.editor-model.model-source.texture-manager",
                ModelSource.class,
                "textureManager",
                desc(TextureManager.class)));
        values.add(method(
                "cubism.editor-model.model-source.all-art-meshes",
                ModelSource.class,
                "allArtMeshes",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.texture-manager.raw-images",
                TextureManager.class,
                "rawImages",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.texture-manager.model-image-groups",
                TextureManager.class,
                "modelImageGroups",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.texture-manager.all-model-images",
                TextureManager.class,
                "allModelImages",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.texture-manager.texture-atlases",
                TextureManager.class,
                "textureAtlases",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.texture-manager.handler",
                TextureManager.class,
                "handler",
                desc(HostTextureManagerHandler.class)));
        values.add(method(
                "cubism.editor-model.texture-manager.is-model-image-mode",
                TextureManager.class,
                "isTextureInputModelImageMode",
                "()Ljava/lang/Boolean;"));
        values.add(method(
                "cubism.editor-model.texture-manager.preview-reduction-ratio",
                TextureManager.class,
                "getPreviewReductionRatio",
                "()I"));
        values.add(method(
                "cubism.editor-model.texture-manager.set-preview-reduction-ratio",
                TextureManager.class,
                "setPreviewReductionRatio",
                "(I)V"));
        values.add(method(
                "cubism.editor-model.texture-manager.change-input-to-model-image",
                TextureManager.class,
                "changeModelTextureInput_toModelImage",
                "()V"));
        values.add(method(
                "cubism.editor-model.texture-manager.change-input-to-atlas",
                TextureManager.class,
                "changeModelTextureInput_toAtlas",
                "()V"));
        values.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                HostLayeredImageWrapper.class,
                "image",
                desc(HostLayeredImage.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.layered-image.class", internal(HostLayeredImage.class)));
        values.add(method("cubism.editor-model.layered-image.guid", HostLayeredImage.class, "guid", desc(Id.class)));
        values.add(method(
                "cubism.editor-model.layered-image.name", HostLayeredImage.class, "name", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.layered-image.width", HostLayeredImage.class, "width", "()I"));
        values.add(method("cubism.editor-model.layered-image.height", HostLayeredImage.class, "height", "()I"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.model-image-group.class", internal(HostModelImageGroup.class)));
        values.add(method(
                "cubism.editor-model.model-image-group.group-name",
                HostModelImageGroup.class,
                "groupName",
                "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.model-image-group.memo",
                HostModelImageGroup.class,
                "memo",
                "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.model-image-group.model-images",
                HostModelImageGroup.class,
                "modelImages",
                "()Ljava/util/List;"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(HostModelImage.class)));
        values.add(method("cubism.editor-model.model-image.guid", HostModelImage.class, "guid", desc(Id.class)));
        values.add(
                method("cubism.editor-model.model-image.name", HostModelImage.class, "name", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.model-image.width", HostModelImage.class, "width", "()I"));
        values.add(method("cubism.editor-model.model-image.height", HostModelImage.class, "height", "()I"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-atlas.class", internal(HostTextureAtlas.class)));
        values.add(method("cubism.editor-model.texture-atlas.guid", HostTextureAtlas.class, "guid", desc(Id.class)));
        values.add(method(
                "cubism.editor-model.texture-atlas.name", HostTextureAtlas.class, "name", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.texture-atlas.width", HostTextureAtlas.class, "width", "()I"));
        values.add(method("cubism.editor-model.texture-atlas.height", HostTextureAtlas.class, "height", "()I"));
        values.add(method(
                "cubism.editor-model.texture-atlas.atlas-version", HostTextureAtlas.class, "atlasVersion", "()I"));
        values.add(method(
                "cubism.editor-model.texture-atlas.model-images",
                HostTextureAtlas.class,
                "modelImages",
                "()Ljava/util/List;"));
        values.add(method(
                EditorTextureSelectorContract.ATLAS_LOCK_CACHED_IMAGE_ALIAS,
                HostTextureAtlas.class,
                "getLockCachedAtlasImage",
                "()Z"));
        values.add(method(
                "cubism.editor-model.texture-atlas.cached-atlas-image",
                HostTextureAtlas.class,
                "getCachedAtlasImage",
                desc(HostCachedImage.class)));
        values.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(HostArtMeshSource.class)));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.id", HostArtMeshSource.class, "id", desc(Id.class)));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                HostArtMeshSource.class,
                "isLockedInHierarchy",
                "()Z"));
        values.add(method(
                "cubism.editor-model.art-mesh-source.texture-input-extension",
                HostArtMeshSource.class,
                "textureInputExtension",
                desc(HostTextureInputExtension.class)));
        values.add(method(
                "cubism.editor-model.texture-input-extension.current-input",
                HostTextureInputExtension.class,
                "currentTextureInputData",
                "()Ljava/lang/Object;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-texture-atlas-region.class", internal(HostTextureAtlasInput.class)));
        values.add(method(
                "cubism.editor-model.texture-atlas-guid",
                HostTextureAtlasInput.class,
                "textureAtlasGuid",
                desc(Id.class)));
        values.add(method(
                "cubism.editor-model.texture-handler.generate-raw-images-from-atlas",
                HostTextureManagerHandler.class,
                "generateRawImagesFromAtlas",
                "(" + type(Host.class) + type(Document.class) + "Ljava/util/List;" + type(GroupUndo.class) + ")V"));
        return TestVerifiedResolvers.create(
                version, "adapter.editor-model.readwrite", capabilities, values, Host.class.getClassLoader());
    }

    private static final class Fixture {
        final Document document = new Document();
        final ModelSource source = document.source;
        final Model model = source.model;
        final TextureManager manager = source.manager;
        final EditMode editMode = document.editMode;
        final CompletePack pack = document.pack;
        final HostTextureAtlas lockedAtlas = manager.lockedAtlas;
        final HostArtMeshSource meshLockedAtlasUnlocked = source.meshLockedAtlasUnlocked;
    }

    private static final class TxHost implements EditorAuthoringTransactionCoordinator.Host {
        private final Document document;
        private final ModelSource source;

        TxHost(final Document document) {
            this.document = document;
            this.source = document.source;
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, 1L, 0, List.of(), false, false, "doc-1", "model-1");
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-1");
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            final String value = failure == null ? code : code + ": " + failure;
            return value.length() > 128 ? value.substring(0, 128) : value;
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return document.editMode.begin(label);
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            document.editMode.end(abort, null);
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            if (edit instanceof GroupUndo group) group.undo();
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {
            if (requirements.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
                source.updateInstances();
            }
            if (requirements.contains(EditorRefreshRequirement.PART_PALETTE)) {
                document.pack.updateParts(true);
            }
            if (requirements.contains(EditorRefreshRequirement.PROJECT_PALETTE)) {
                document.pack.updateProject();
            }
            if (requirements.contains(EditorRefreshRequirement.CANVAS)) {
                document.pack.repaint(true);
            }
            if (requirements.contains(EditorRefreshRequirement.MARK_DIRTY)) {
                document.markDirty();
            }
        }
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public CompletePack completePack() {
            return document.pack;
        }
    }

    public static final class Document {
        final ModelSource source = new ModelSource();
        final EditMode editMode = new EditMode();
        final CompletePack pack = new CompletePack();
        boolean dirty;

        public ModelSource modelSource() {
            return source;
        }

        public EditMode editMode() {
            return editMode;
        }

        public void markDirty() {
            dirty = true;
        }
    }

    public static final class CompletePack {
        boolean repainted;

        public void updateParts(final boolean value) {}

        public void updateProject() {}

        public void repaint(final boolean value) {
            repainted = true;
        }
    }

    public static final class ModelSource {
        final TextureManager manager = new TextureManager();
        final Model model = new Model();
        final HostArtMeshSource meshLockedAtlasUnlocked =
                new HostArtMeshSource("ArtMeshA", false, new Id("atlas-locked"));
        final HostArtMeshSource meshLockedAtlasLocked =
                new HostArtMeshSource("ArtMeshLocked", true, new Id("atlas-locked"));
        final HostArtMeshSource meshUnlockedAtlas =
                new HostArtMeshSource("ArtMeshUnlockedAtlas", false, new Id("atlas-unlocked"));
        final HostArtMeshSource meshModelImageActive = new HostArtMeshSource(
                "ArtMeshModelImageActive",
                false,
                new HostModelImageInput(),
                new HostTextureAtlasInput(new Id("atlas-locked")));
        final List<HostArtMeshSource> artMeshes =
                List.of(meshLockedAtlasUnlocked, meshLockedAtlasLocked, meshUnlockedAtlas, meshModelImageActive);
        boolean instancesUpdated;

        public TextureManager textureManager() {
            return manager;
        }

        public Model currentInstance() {
            return model;
        }

        public List<HostArtMeshSource> allArtMeshes() {
            return artMeshes;
        }

        public void updateInstances() {
            instancesUpdated = true;
        }
    }

    public static final class Model {}

    public static final class TextureManager {
        final List<HostLayeredImageWrapper> rawImages = new ArrayList<>();
        final List<HostModelImageGroup> modelImageGroups = new ArrayList<>();
        final List<HostTextureAtlas> textureAtlases = new ArrayList<>();
        final HostTextureAtlas lockedAtlas =
                new HostTextureAtlas("atlas-locked", "Locked Atlas", 2048, 2048, 1, true, new HostCachedImage());
        final HostTextureAtlas unlockedAtlas =
                new HostTextureAtlas("atlas-unlocked", "Unlocked Atlas", 1024, 1024, 1, false, new HostCachedImage());
        final HostTextureManagerHandler handler = new HostTextureManagerHandler(this);
        Boolean modelImageMode = Boolean.TRUE;
        int previewReductionRatio = 1;
        int changeToModelImageCalls;
        int changeToAtlasCalls;

        TextureManager() {
            rawImages.add(new HostLayeredImageWrapper(new HostLayeredImage("raw-1", "Raw 1", 1024, 1024)));
            modelImageGroups.add(new HostModelImageGroup("Group 1", "", List.of()));
            textureAtlases.add(lockedAtlas);
            textureAtlases.add(unlockedAtlas);
        }

        public List<HostLayeredImageWrapper> rawImages() {
            return rawImages;
        }

        public List<HostModelImageGroup> modelImageGroups() {
            return modelImageGroups;
        }

        public List<HostModelImage> allModelImages() {
            return List.of();
        }

        public List<HostTextureAtlas> textureAtlases() {
            return textureAtlases;
        }

        public HostTextureManagerHandler handler() {
            return handler;
        }

        public Boolean isTextureInputModelImageMode() {
            return modelImageMode;
        }

        public int getPreviewReductionRatio() {
            return previewReductionRatio;
        }

        public void setPreviewReductionRatio(final int ratio) {
            this.previewReductionRatio = ratio;
        }

        public void changeModelTextureInput_toModelImage() {
            this.changeToModelImageCalls++;
            this.modelImageMode = Boolean.TRUE;
        }

        public void changeModelTextureInput_toAtlas() {
            this.changeToAtlasCalls++;
            this.modelImageMode = Boolean.FALSE;
        }

        public void internal_setTextureInputMode_ModelImageMode(final boolean value) {
            this.modelImageMode = value;
        }

        public void reinitModelTextureInput() {}
    }

    public static final class HostTextureManagerHandler {
        private final TextureManager manager;
        int generateCalls;
        List<?> lastTargets;

        boolean suppressCreation;

        HostTextureManagerHandler(final TextureManager manager) {
            this.manager = manager;
        }

        public void generateRawImagesFromAtlas(
                final Host app, final Document doc, final List<?> targets, final GroupUndo groupUndo) {
            generateCalls++;
            lastTargets = List.copyOf(targets);
            if (suppressCreation) {
                return;
            }
            final int seq = generateCalls;
            final HostLayeredImageWrapper newRaw = new HostLayeredImageWrapper(
                    new HostLayeredImage("raw-restored-" + seq, "Restored " + seq, 2048, 2048));
            final HostModelImageGroup newGroup = new HostModelImageGroup("Restored Group " + seq, "", List.of());
            final Runnable doAction = () -> {
                manager.rawImages.add(newRaw);
                manager.modelImageGroups.add(newGroup);
            };
            final Runnable undoAction = () -> {
                manager.rawImages.remove(newRaw);
                manager.modelImageGroups.remove(newGroup);
            };
            doAction.run();
            groupUndo.add(new Undo(doAction, undoAction), true);
        }
    }

    public static final class HostArtMeshSource {
        private final Id id;
        private final boolean locked;
        private final HostTextureInputExtension extension;

        HostArtMeshSource(final String id, final boolean locked, final Id atlasGuid) {
            this(id, locked, new HostTextureAtlasInput(atlasGuid), new HostTextureAtlasInput(atlasGuid));
        }

        HostArtMeshSource(
                final String id,
                final boolean locked,
                final Object currentInput,
                final HostTextureAtlasInput storedAtlasInput) {
            this.id = new Id(id);
            this.locked = locked;
            this.extension = new HostTextureInputExtension(currentInput, storedAtlasInput);
        }

        public Id id() {
            return id;
        }

        public boolean isLockedInHierarchy() {
            return locked;
        }

        public HostTextureInputExtension textureInputExtension() {
            return extension;
        }
    }

    public static final class HostTextureInputExtension {
        private final Object currentInput;
        private final HostTextureAtlasInput atlasInput;

        HostTextureInputExtension(final Object currentInput, final HostTextureAtlasInput atlasInput) {
            this.currentInput = currentInput;
            this.atlasInput = atlasInput;
        }

        public Object currentTextureInputData() {
            return currentInput;
        }

        public HostTextureAtlasInput textureAtlasInput() {
            return atlasInput;
        }
    }

    public static final class HostModelImageInput {}

    public static final class HostTextureAtlasInput {
        private final Id atlasGuid;

        HostTextureAtlasInput(final Id atlasGuid) {
            this.atlasGuid = atlasGuid;
        }

        public Id textureAtlasGuid() {
            return atlasGuid;
        }
    }

    public static final class HostCachedImage {}

    public static final class HostLayeredImageWrapper {
        final HostLayeredImage image;

        HostLayeredImageWrapper(final HostLayeredImage image) {
            this.image = image;
        }

        public HostLayeredImage image() {
            return image;
        }
    }

    public static final class HostLayeredImage {
        final Id guid;
        final String name;
        final int width;
        final int height;

        HostLayeredImage(final String guid, final String name, final int width, final int height) {
            this.guid = new Id(guid);
            this.name = name;
            this.width = width;
            this.height = height;
        }

        public Id guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }
    }

    public static final class HostModelImageGroup {
        final String groupName;
        final String memo;
        final List<Object> modelImages;

        HostModelImageGroup(final String groupName, final String memo, final List<Object> modelImages) {
            this.groupName = groupName;
            this.memo = memo;
            this.modelImages = modelImages;
        }

        public String groupName() {
            return groupName;
        }

        public String memo() {
            return memo;
        }

        public List<Object> modelImages() {
            return modelImages;
        }
    }

    public static final class HostModelImage {
        public Id guid() {
            return new Id("image-1");
        }

        public String name() {
            return "Image 1";
        }

        public int width() {
            return 64;
        }

        public int height() {
            return 64;
        }
    }

    public static final class HostTextureAtlas {
        final Id guid;
        final String name;
        final int width;
        final int height;
        final int atlasVersion;
        final boolean lockCachedAtlasImage;
        HostCachedImage cachedAtlasImage;

        HostTextureAtlas(
                final String guid,
                final String name,
                final int width,
                final int height,
                final int atlasVersion,
                final boolean lockCachedAtlasImage,
                final HostCachedImage cachedAtlasImage) {
            this.guid = new Id(guid);
            this.name = name;
            this.width = width;
            this.height = height;
            this.atlasVersion = atlasVersion;
            this.lockCachedAtlasImage = lockCachedAtlasImage;
            this.cachedAtlasImage = cachedAtlasImage;
        }

        public Id guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public int atlasVersion() {
            return atlasVersion;
        }

        public List<Object> modelImages() {
            return List.of();
        }

        public boolean getLockCachedAtlasImage() {
            return lockCachedAtlasImage;
        }

        public HostCachedImage getCachedAtlasImage() {
            return cachedAtlasImage;
        }
    }

    public static final class Id {
        private final String value;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class EditMode {
        final List<String> labels = new ArrayList<>();
        final List<GroupUndo> edits = new ArrayList<>();
        private GroupUndo active;

        public GroupUndo begin(final String label) {
            labels.add(label);
            active = new GroupUndo(label);
            return active;
        }

        public void end(final boolean abort, final Object ignored) {
            if (!abort && active != null) {
                edits.add(active);
            }
            active = null;
        }

        void undo() {
            edits.get(edits.size() - 1).undo();
        }

        void redo() {
            edits.get(edits.size() - 1).redo();
        }
    }

    public static final class GroupUndo extends Undo {
        final String label;
        final List<Undo> children = new ArrayList<>();

        GroupUndo(final String label) {
            super(() -> {}, () -> {});
            this.label = label;
        }

        public boolean add(final Undo undo, final boolean ignored) {
            children.add(undo);
            return true;
        }

        @Override
        void undo() {
            for (int i = children.size() - 1; i >= 0; i--) {
                children.get(i).undo();
            }
            fireListeners();
        }

        @Override
        void redo() {
            for (Undo child : children) {
                child.redo();
            }
            fireListeners();
        }
    }

    public interface UndoListener {
        void onEvent();
    }

    public static class Undo {
        private final Runnable redo;
        private final Runnable undo;
        private final List<UndoListener> listeners = new ArrayList<>();

        Undo(final Runnable redo, final Runnable undo) {
            this.redo = redo;
            this.undo = undo;
        }

        public boolean addListener(final UndoListener listener) {
            listeners.add(listener);
            return true;
        }

        void fireListeners() {
            for (UndoListener listener : listeners) {
                listener.onEvent();
            }
        }

        void undo() {
            undo.run();
            fireListeners();
        }

        void redo() {
            redo.run();
            fireListeners();
        }
    }

    public interface HostAction {
        void invoke();
    }

    public static final class UuUndo {
        public static final UuUndo INSTANCE = new UuUndo();

        public Undo create(
                final String label,
                final boolean ignored,
                final HostAction redo,
                final HostAction undo,
                final Object unused) {
            return new Undo(redo::invoke, undo::invoke);
        }
    }
}
