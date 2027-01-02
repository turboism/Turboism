package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.texture.EditorTextureAccess;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Editor texture-library projection: CTextureManager reads and
 * HostTextureManagerHandler undo-enveloped writes (add/remove model image groups,
 * model images, texture atlases, raw images).
 */
class EditorTextureAccessTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void readsTextureLibraryProjection(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        final List<RawTexture> rawImages = textures.rawImages();
        assertEquals(1, rawImages.size());
        assertEquals(new RawImageId("raw-1"), rawImages.get(0).id());
        assertEquals("Raw A", rawImages.get(0).name());
        assertEquals(1024, rawImages.get(0).width());
        assertEquals(512, rawImages.get(0).height());

        final List<dev.turboism.sdk.cubism.model.ModelImageGroup> groups = textures.modelImageGroups();
        assertEquals(1, groups.size());
        assertEquals("Group A", groups.get(0).groupName());
        assertEquals("memo A", groups.get(0).memo());
        final ModelImageEntry image = groups.get(0).modelImages().get(0);
        assertEquals(new ModelImageId("image-1"), image.id());
        assertEquals("Image A", image.name());
        assertEquals(256, image.width());
        assertEquals(128, image.height());

        final List<AtlasTexture> atlases = textures.textureAtlases();
        assertEquals(1, atlases.size());
        assertEquals(new TextureAtlasId("atlas-1"), atlases.get(0).id());
        assertEquals("Atlas A", atlases.get(0).name());
        assertEquals(2048, atlases.get(0).width());
        assertEquals(1024, atlases.get(0).height());
        assertEquals(3, atlases.get(0).atlasVersion());
        assertEquals(1, atlases.get(0).modelImageCount());
        assertEquals(TextureRelationsSnapshot.unavailable(), textures.relations());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void addsModelImageGroupInsideUndoEnvelope(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        textures.addModelImageGroup("New Group");
        assertEquals(2, fixture.manager.modelImageGroups.size());
        assertEquals("New Group", fixture.manager.modelImageGroups.get(1).groupName());
        assertEquals(List.of("Turboism: Add Model Image Group"), fixture.editMode.labels);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertTrue(fixture.source.instancesUpdated);
        assertTrue(fixture.pack.repainted);

        fixture.editMode.undo();
        assertEquals(1, fixture.manager.modelImageGroups.size());

        fixture.editMode.redo();
        assertEquals(2, fixture.manager.modelImageGroups.size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void addsTextureAtlasInsideUndoEnvelope(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        final TextureAtlasId id = textures.addTextureAtlas("Atlas B", 512, 256);
        assertEquals("atlas-new", id.value());
        assertEquals(2, fixture.manager.textureAtlases.size());
        assertEquals("Atlas B", fixture.manager.textureAtlases.get(1).name());
        assertEquals(512, fixture.manager.textureAtlases.get(1).width());
        assertEquals(256, fixture.manager.textureAtlases.get(1).height());

        fixture.editMode.undo();
        assertEquals(1, fixture.manager.textureAtlases.size());

        fixture.editMode.redo();
        assertEquals(2, fixture.manager.textureAtlases.size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void removesModelImageInsideUndoEnvelope(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        textures.removeModelImage(new ModelImageId("image-1"));
        assertTrue(fixture.manager.allModelImages.isEmpty());

        fixture.editMode.undo();
        assertEquals(1, fixture.manager.allModelImages.size());

        fixture.editMode.redo();
        assertTrue(fixture.manager.allModelImages.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void removesTextureAtlasInsideUndoEnvelope(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        textures.removeTextureAtlas(new TextureAtlasId("atlas-1"));
        assertTrue(fixture.manager.textureAtlases.isEmpty());

        fixture.editMode.undo();
        assertEquals(1, fixture.manager.textureAtlases.size());
    }

    @Test
    void addAndRemoveTextureAtlasEmitFourPhaseLifecycleAndHonorVetoAndFailure() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("texture.library.lifecycle.test");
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

        final EditorTextureAccess textureAccess = access("5.3.04", true);
        textureAccess.bindTextureAtlasLifecycleEvents(lifecycleEvents);
        final ModelTextures textures = textureAccess.textures("session-a", fixture.source, fixture.model);

        // 1. Admitted ADD_TEXTURE_ATLAS
        final TextureAtlasId addedId = textures.addTextureAtlas("Atlas Lifecycle", 512, 256);
        assertEquals("atlas-new", addedId.value());
        assertEquals(
                List.of(
                        "BeforeVeto:ADD_TEXTURE_ATLAS",
                        "Before:ADD_TEXTURE_ATLAS",
                        "On:ADD_TEXTURE_ATLAS",
                        "After:ADD_TEXTURE_ATLAS:true"),
                phases);

        // 2. Admitted REMOVE_TEXTURE_ATLAS
        phases.clear();
        textures.removeTextureAtlas(addedId);
        assertEquals(
                List.of(
                        "BeforeVeto:REMOVE_TEXTURE_ATLAS",
                        "Before:REMOVE_TEXTURE_ATLAS",
                        "On:REMOVE_TEXTURE_ATLAS",
                        "After:REMOVE_TEXTURE_ATLAS:true"),
                phases);

        // 3. Vetoed paths perform zero host mutations and emit no Before/On/After
        shouldVeto.set(true);
        final int atlasesBeforeVeto = fixture.manager.textureAtlases.size();
        final int editsBeforeVeto = fixture.editMode.edits.size();

        phases.clear();
        final IllegalStateException addVeto =
                assertThrows(IllegalStateException.class, () -> textures.addTextureAtlas("Vetoed", 256, 256));
        assertTrue(addVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:ADD_TEXTURE_ATLAS"), phases);
        assertEquals(atlasesBeforeVeto, fixture.manager.textureAtlases.size());
        assertEquals(editsBeforeVeto, fixture.editMode.edits.size());

        phases.clear();
        final IllegalStateException removeVeto = assertThrows(
                IllegalStateException.class, () -> textures.removeTextureAtlas(new TextureAtlasId("atlas-1")));
        assertTrue(removeVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:REMOVE_TEXTURE_ATLAS"), phases);
        assertEquals(atlasesBeforeVeto, fixture.manager.textureAtlases.size());
        assertEquals(editsBeforeVeto, fixture.editMode.edits.size());

        // 4. Pre-validation failure emits no lifecycle events; host Undo rejection after admission emits After(false)
        shouldVeto.set(false);
        phases.clear();
        assertThrows(NoSuchElementException.class, () -> textures.removeTextureAtlas(new TextureAtlasId("missing")));
        assertTrue(phases.isEmpty());

        fixture.editMode.rejectUndo = true;
        phases.clear();
        assertThrows(IllegalStateException.class, () -> textures.removeTextureAtlas(new TextureAtlasId("atlas-1")));
        assertEquals(
                List.of(
                        "BeforeVeto:REMOVE_TEXTURE_ATLAS",
                        "Before:REMOVE_TEXTURE_ATLAS",
                        "After:REMOVE_TEXTURE_ATLAS:false"),
                phases);
    }

    @Test
    void modelImageLibraryWritesEmitFourPhaseLifecycleAndHonorVetoAndFailure() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final ModelImageLifecycleEvents lifecycleEvents = new ModelImageLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("model.image.library.lifecycle.test");
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final List<String> phases = new ArrayList<>();
        final List<ModelImageLifecycleEvent> observed = new ArrayList<>();
        broker.subscribe(owner.key(), ModelImageLifecycleEvent.BeforeVeto.class, event -> {
            phases.add("BeforeVeto:" + event.operation());
            if (shouldVeto.get()) {
                event.cancel("blocked by policy");
            }
        });
        broker.subscribe(owner.key(), ModelImageLifecycleEvent.Before.class, event -> {
            phases.add("Before:" + event.operation());
            observed.add(event);
        });
        broker.subscribe(owner.key(), ModelImageLifecycleEvent.On.class, event -> {
            phases.add("On:" + event.operation());
            observed.add(event);
        });
        broker.subscribe(owner.key(), ModelImageLifecycleEvent.After.class, event -> {
            phases.add("After:" + event.operation() + ":" + event.succeeded());
            observed.add(event);
        });
        owner.activate();

        final EditorTextureAccess textureAccess = access("5.3.04", true);
        textureAccess.bindModelImageLifecycleEvents(lifecycleEvents);
        final ModelTextures textures = textureAccess.textures("session-a", fixture.source, fixture.model);

        // 1. Vetoed ADD_MODEL_IMAGE_GROUP, REMOVE_MODEL_IMAGE, REMOVE_RAW_IMAGE
        shouldVeto.set(true);
        final int groupsBefore = fixture.manager.modelImageGroups.size();
        final int imagesBefore =
                fixture.manager.modelImageGroups.get(0).modelImages.size();
        final int rawBefore = fixture.manager.rawImages.size();
        final int editsBefore = fixture.editMode.edits.size();

        final IllegalStateException addGroupVeto =
                assertThrows(IllegalStateException.class, () -> textures.addModelImageGroup("Vetoed Group"));
        assertTrue(addGroupVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:ADD_MODEL_IMAGE_GROUP"), phases);
        assertEquals(groupsBefore, fixture.manager.modelImageGroups.size());
        assertEquals(editsBefore, fixture.editMode.edits.size());

        phases.clear();
        final IllegalStateException removeImgVeto =
                assertThrows(IllegalStateException.class, () -> textures.removeModelImage(new ModelImageId("image-1")));
        assertTrue(removeImgVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:REMOVE_MODEL_IMAGE"), phases);
        assertEquals(
                imagesBefore,
                fixture.manager.modelImageGroups.get(0).modelImages.size());
        assertEquals(editsBefore, fixture.editMode.edits.size());

        phases.clear();
        final IllegalStateException removeRawVeto =
                assertThrows(IllegalStateException.class, () -> textures.removeRawImage(new RawImageId("raw-1")));
        assertTrue(removeRawVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:REMOVE_RAW_IMAGE"), phases);
        assertEquals(rawBefore, fixture.manager.rawImages.size());
        assertEquals(editsBefore, fixture.editMode.edits.size());

        // 2. Admitted ADD_MODEL_IMAGE_GROUP, REMOVE_MODEL_IMAGE, REMOVE_RAW_IMAGE
        shouldVeto.set(false);
        phases.clear();
        observed.clear();
        textures.addModelImageGroup("Lifecycle Group");
        assertEquals(
                List.of(
                        "BeforeVeto:ADD_MODEL_IMAGE_GROUP",
                        "Before:ADD_MODEL_IMAGE_GROUP",
                        "On:ADD_MODEL_IMAGE_GROUP",
                        "After:ADD_MODEL_IMAGE_GROUP:true"),
                phases);
        assertEquals("session-a", observed.get(0).modelIdentity());
        assertEquals(java.util.Optional.of("Lifecycle Group"), observed.get(0).groupName());

        phases.clear();
        observed.clear();
        textures.removeModelImage(new ModelImageId("image-1"));
        assertEquals(
                List.of(
                        "BeforeVeto:REMOVE_MODEL_IMAGE",
                        "Before:REMOVE_MODEL_IMAGE",
                        "On:REMOVE_MODEL_IMAGE",
                        "After:REMOVE_MODEL_IMAGE:true"),
                phases);
        assertEquals(
                java.util.Optional.of(new ModelImageId("image-1")),
                observed.get(0).modelImageId());

        phases.clear();
        observed.clear();
        textures.removeRawImage(new RawImageId("raw-1"));
        assertEquals(
                List.of(
                        "BeforeVeto:REMOVE_RAW_IMAGE",
                        "Before:REMOVE_RAW_IMAGE",
                        "On:REMOVE_RAW_IMAGE",
                        "After:REMOVE_RAW_IMAGE:true"),
                phases);
        assertEquals(
                java.util.Optional.of(new RawImageId("raw-1")), observed.get(0).rawImageId());

        // 3. Pre-validation failure emits zero events; Undo rejection after admission emits After(false)
        phases.clear();
        assertThrows(NoSuchElementException.class, () -> textures.removeModelImage(new ModelImageId("missing")));
        assertThrows(NoSuchElementException.class, () -> textures.removeRawImage(new RawImageId("missing")));
        assertTrue(phases.isEmpty());

        fixture.editMode.rejectUndo = true;
        phases.clear();
        assertThrows(IllegalStateException.class, () -> textures.addModelImageGroup("Failing Group"));
        assertEquals(
                List.of(
                        "BeforeVeto:ADD_MODEL_IMAGE_GROUP",
                        "Before:ADD_MODEL_IMAGE_GROUP",
                        "After:ADD_MODEL_IMAGE_GROUP:false"),
                phases);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void absentTextureIdsFailClosed(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        assertThrows(NoSuchElementException.class, () -> textures.removeModelImage(new ModelImageId("missing")));
        assertThrows(NoSuchElementException.class, () -> textures.removeTextureAtlas(new TextureAtlasId("missing")));
        assertThrows(NoSuchElementException.class, () -> textures.removeRawImage(new RawImageId("missing")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void textureReadsFailClosedWithoutCapability(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorTextureAccess access = access(version, false);
        assertThrows(
                UnsupportedOperationException.class, () -> access.textures("session-a", fixture.source, fixture.model));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void textureWritesFailClosedWithoutWriteCapability(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = readOnly(version).textures("session-a", fixture.source, fixture.model);
        assertThrows(UnsupportedOperationException.class, () -> textures.addModelImageGroup("Blocked"));
        assertThrows(UnsupportedOperationException.class, () -> textures.addTextureAtlas("Blocked", 64, 64));
        assertThrows(UnsupportedOperationException.class, () -> textures.removeModelImage(new ModelImageId("image-1")));
        assertThrows(
                UnsupportedOperationException.class, () -> textures.removeTextureAtlas(new TextureAtlasId("atlas-1")));
        assertThrows(UnsupportedOperationException.class, () -> textures.removeRawImage(new RawImageId("raw-1")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void rejectedUndoEntryRollsBackAndReportsFailure(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.editMode.rejectUndo = true;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        assertThrows(IllegalStateException.class, () -> textures.addModelImageGroup("Rejected"));
        assertEquals(1, fixture.manager.modelImageGroups.size(), "no partial state survives");
        assertTrue(fixture.editMode.finished, "edit must be closed");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03"
            })
    void removeRawImageFailsClosedWithoutThe52NativeUndoSelectors(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = new EditorTextureAccess(
                        resolver(
                                version,
                                true,
                                java.util.Set.of(
                                        EditorTextureSelectorContract.READ_CAPABILITY_ID,
                                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID),
                                false),
                        (identity, model) -> {})
                .textures("session-a", fixture.source, fixture.model);
        assertThrows(UnsupportedOperationException.class, () -> textures.removeRawImage(new RawImageId("raw-1")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void removeRawImageUsesUndoEnvelope(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);

        textures.removeRawImage(new RawImageId("raw-1"));
        assertTrue(fixture.manager.rawImages.isEmpty());
        assertTrue(fixture.manager.rawImageRemoved);

        fixture.editMode.undo();
        assertEquals(1, fixture.manager.rawImages.size());
        assertTrue(fixture.manager.rawImageRestored);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03"
            })
    void rawRemoval52PreservesOtherInputsImagesAndAtlasesAndIsReversible(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final HostLayerSelectorMap inputs = fixture.manager.allModelImages.get(0).filterEnv.inputs;
        inputs.entries.put("raw-1", List.of("layer-a", "layer-b"));
        inputs.entries.put("other-raw", List.of("unrelated-layer"));
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);
        textures.removeRawImage(new RawImageId("raw-1"));
        assertEquals(null, inputs.entries.get("raw-1"));
        assertEquals(List.of("unrelated-layer"), inputs.entries.get("other-raw"));
        assertEquals(1, fixture.manager.allModelImages.size());
        assertEquals(1, fixture.manager.textureAtlases.size());
        assertEquals(1, fixture.editMode.edits.size());
        fixture.editMode.undo();
        assertEquals(List.of("layer-a", "layer-b"), inputs.entries.get("raw-1"));
        assertEquals(1, fixture.manager.rawImages.size());
        fixture.editMode.redo();
        assertEquals(null, inputs.entries.get("raw-1"));
        assertTrue(fixture.manager.rawImages.isEmpty());
        fixture.editMode.undo();
        assertEquals(List.of("layer-a", "layer-b"), inputs.entries.get("raw-1"));
        assertEquals(1, fixture.manager.rawImages.size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03"
            })
    void rawRemoval52DoesNotMutateWhenUndoAdmissionIsRejected(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.editMode.rejectUndo = true;
        final HostLayerSelectorMap inputs = fixture.manager.allModelImages.get(0).filterEnv.inputs;
        inputs.entries.put("raw-1", List.of("layer-a"));
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);
        assertThrows(IllegalStateException.class, () -> textures.removeRawImage(new RawImageId("raw-1")));
        assertEquals(1, fixture.manager.rawImages.size());
        assertEquals(List.of("layer-a"), inputs.entries.get("raw-1"));
        assertTrue(fixture.editMode.edits.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03"
            })
    void missing52LayerInputMapRejectsBeforeRemoval(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.manager.allModelImages.get(0).filterEnv.inputs = null;
        final ModelTextures textures = access(version, true).textures("session-a", fixture.source, fixture.model);
        assertThrows(IllegalStateException.class, () -> textures.removeRawImage(new RawImageId("raw-1")));
        assertEquals(1, fixture.manager.rawImages.size());
        assertTrue(fixture.editMode.edits.isEmpty());
        assertTrue(fixture.editMode.labels.isEmpty());
    }

    private static EditorTextureAccess access(final String version, final boolean includeCapability) {
        return writeAccess(resolver(version, includeCapability));
    }

    /**
     * Composes the texture families over the authoring coordinator, so every texture write runs the
     * production envelope: one root edit, verified history, coalesced refresh and dirty marking.
     */
    private static EditorTextureAccess writeAccess(final VerifiedMemberResolver resolver) {
        final Document document = Host.document;
        return new EditorTextureAccess(
                resolver,
                (identity, model) -> {},
                new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator(
                        new TxHost(document)),
                () -> new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding(
                        "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread()));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"
            })
    void compatibleHostUsesItsMatchedTextureUndoRoute(final String sourceVersion) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final VerifiedMemberResolver resolver = resolver(
                sourceVersion,
                true,
                java.util.Set.of(
                        EditorTextureSelectorContract.READ_CAPABILITY_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID),
                true,
                "5.3.99");
        final ModelTextures textures =
                writeAccess(resolver).textures("compatible-session", fixture.source, fixture.model);

        assertEquals("5.3.99", resolver.cubismVersion());
        assertEquals(sourceVersion, resolver.admittedCubismVersion());
        textures.removeRawImage(new RawImageId("raw-1"));
        assertTrue(fixture.manager.rawImages.isEmpty());
        fixture.editMode.undo();
        assertEquals(1, fixture.manager.rawImages.size());
        fixture.editMode.redo();
        assertTrue(fixture.manager.rawImages.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "cubism.editor-model.edit-mode.begin",
                "cubism.editor-model.edit-mode.end",
                "cubism.editor-model.undo.add",
                "cubism.editor-model.texture-undo.undo",
                "cubism.editor-model.model-source.update-instances",
                "cubism.editor-model.app-controller.current-document"
            })
    void compatibleWriteRequiresEveryTransactionDependency(final String omittedAlias) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final VerifiedMemberResolver resolver = resolver(
                "5.3.02",
                true,
                java.util.Set.of(
                        EditorTextureSelectorContract.READ_CAPABILITY_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID),
                true,
                "5.3.99",
                omittedAlias);
        final ModelTextures textures = new EditorTextureAccess(resolver, (identity, model) -> {})
                .textures("compatible-session", fixture.source, fixture.model);

        assertThrows(UnsupportedOperationException.class, () -> textures.addModelImageGroup("blocked"));
        assertEquals(1, fixture.manager.modelImageGroups.size());
        assertTrue(fixture.editMode.labels.isEmpty(), "missing dependencies must reject before beginEdit");
    }

    private static EditorTextureAccess readOnly(final String version) {
        return new EditorTextureAccess(
                resolver(version, true, java.util.Set.of(EditorTextureSelectorContract.READ_CAPABILITY_ID)),
                (identity, model) -> {});
    }

    private static VerifiedMemberResolver resolver(final String version, final boolean includeCapability) {
        final java.util.Set<String> capabilities = includeCapability
                ? java.util.Set.of(
                        EditorTextureSelectorContract.READ_CAPABILITY_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID)
                : java.util.Set.of("cubism.editor-model.read");
        return resolver(version, includeCapability, capabilities);
    }

    private static VerifiedMemberResolver resolver(
            final String version, final boolean includeCapability, final java.util.Set<String> capabilities) {
        return resolver(version, includeCapability, capabilities, true);
    }

    private static VerifiedMemberResolver resolver(
            final String version,
            final boolean includeCapability,
            final java.util.Set<String> capabilities,
            final boolean include52Removal) {
        return resolver(version, includeCapability, capabilities, include52Removal, version);
    }

    private static VerifiedMemberResolver resolver(
            final String version,
            final boolean includeCapability,
            final java.util.Set<String> capabilities,
            final boolean include52Removal,
            final String declaredVersion) {
        return resolver(version, includeCapability, capabilities, include52Removal, declaredVersion, "");
    }

    private static VerifiedMemberResolver resolver(
            final String version,
            final boolean includeCapability,
            final java.util.Set<String> capabilities,
            final boolean include52Removal,
            final String declaredVersion,
            final String omittedAlias) {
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
                "cubism.editor-model.undo.add-listener", Undo.class, "addListener", "(" + type(Listener.class) + ")Z"));
        values.add(method("cubism.editor-model.texture-undo.undo", Undo.class, "undo", "()V"));
        values.add(StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(Listener.class)));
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
        values.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.model-image-group.create",
                internal(HostModelImageGroup.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.texture-atlas.create",
                internal(HostTextureAtlas.class),
                "(L" + internal(ModelSource.class) + ";Ljava/lang/String;II)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.texture-handler.add-model-image-group",
                HostTextureManagerHandler.class,
                "addGroup",
                "(" + type(HostModelImageGroup.class) + "I)" + type(Undo.class)));
        values.add(method(
                "cubism.editor-model.texture-handler.remove-model-image",
                HostTextureManagerHandler.class,
                "removeImage",
                "(" + type(Id.class) + ")" + type(Undo.class)));
        values.add(method(
                "cubism.editor-model.texture-handler.add-texture-atlas",
                HostTextureManagerHandler.class,
                "addAtlas",
                "(" + type(HostTextureAtlas.class) + "I)" + type(Undo.class)));
        values.add(method(
                "cubism.editor-model.texture-handler.remove-texture-atlas",
                HostTextureManagerHandler.class,
                "removeAtlas",
                "(" + type(HostTextureAtlas.class) + ")" + type(Undo.class)));
        if (!EditorTextureSelectorContract.LEGACY_RAW_IMAGE_REMOVAL_VERSIONS.contains(version)) {
            values.add(method(
                    "cubism.editor-model.texture-handler.remove-raw-image",
                    HostTextureManagerHandler.class,
                    "removeRawImage",
                    "(" + type(Id.class) + "Z)" + type(Undo.class)));
        }
        if (EditorTextureSelectorContract.LEGACY_RAW_IMAGE_REMOVAL_VERSIONS.contains(version) && include52Removal) {
            values.add(method(
                    "cubism.editor-model.model-image.input-filter-env",
                    HostModelImage.class,
                    "inputFilterEnv",
                    desc(HostFilterEnv.class)));
            values.add(method(
                    "cubism.editor-model.model-image-filter-env.layer-input-data",
                    HostFilterEnv.class,
                    "layerInputData",
                    desc(HostLayerSelectorMap.class)));
            values.add(method(
                    "cubism.editor-model.layer-selector-map.get",
                    HostLayerSelectorMap.class,
                    "get",
                    "(" + type(Id.class) + ")Ljava/util/List;"));
            values.add(StaticSelector.constructor(
                    "cubism.editor-model.texture-undo.layer-input.create",
                    internal(PreparedLayerInputUndo.class),
                    "(" + type(HostLayerSelectorMap.class) + type(Id.class) + "Ljava/util/List;Z)V",
                    StaticSelector.ACCESS_PUBLIC));
            values.add(StaticSelector.constructor(
                    "cubism.editor-model.texture-undo.raw-image.create",
                    internal(PreparedRawImageUndo.class),
                    "(" + type(ModelSource.class) + type(HostLayeredImage.class) + "IZ)V",
                    StaticSelector.ACCESS_PUBLIC));
            values.add(
                    method("cubism.editor-model.texture-undo.force-redo", Undo.class, "forceRedo", desc(Undo.class)));
        }
        values.removeIf(selector -> selector.alias().equals(omittedAlias));
        if (!version.equals(declaredVersion)) {
            return TestVerifiedResolvers.createCompatible(
                    version,
                    declaredVersion,
                    "adapter.editor-model.readwrite",
                    capabilities,
                    values,
                    Host.class.getClassLoader());
        }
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
    }

    /**
     * Minimal verified authoring host over the fixture document: it opens the native edit, projects
     * one committed history entry, rewinds on recovery and publishes the coalesced refresh.
     */
    public static final class TxHost
            implements dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Host {
        private final Document document;
        private final ModelSource source;

        TxHost(final Document document) {
            this.document = document;
            this.source = document.source;
        }

        @Override
        public boolean isCurrent(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding) {
            return true;
        }

        @Override
        public dev.turboism.sdk.cubism.history.HistorySnapshot history(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding) {
            return new dev.turboism.sdk.cubism.history.HistorySnapshot(
                    dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                    1,
                    1L,
                    0,
                    List.of(),
                    false,
                    false,
                    "doc-1",
                    "model-1");
        }

        @Override
        public java.util.Optional<String> committedHistoryEntryId(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding,
                final dev.turboism.sdk.cubism.history.HistorySnapshot before,
                final dev.turboism.sdk.cubism.history.HistorySnapshot after,
                final String transactionId,
                final String label) {
            return java.util.Optional.of("entry-1");
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            final String value = failure == null ? code : code + ": " + failure;
            return value.length() > 128 ? value.substring(0, 128) : value;
        }

        @Override
        public Object beginEdit(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding,
                final String label) {
            return document.editMode.begin(label);
        }

        @Override
        public void endEdit(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding,
                final Object edit,
                final boolean abort) {
            document.editMode.end(abort, null);
        }

        @Override
        public void undoEditGroup(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding,
                final Object edit) {
            if (edit instanceof GroupUndo group) group.undo();
        }

        @Override
        public void refresh(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        binding,
                final java.util.Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement>
                        requirements) {
            if (requirements.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.MODEL_INSTANCES)) {
                source.updateInstances();
            }
            if (requirements.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.PART_PALETTE)) {
                document.pack.updateParts(true);
            }
            if (requirements.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.PROJECT_PALETTE)) {
                document.pack.updateProject();
            }
            if (requirements.contains(dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.CANVAS)) {
                document.pack.repaint(true);
            }
            if (requirements.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.MARK_DIRTY)) {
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
        boolean instancesUpdated;

        public TextureManager textureManager() {
            return manager;
        }

        public Model currentInstance() {
            return model;
        }

        public void updateInstances() {
            instancesUpdated = true;
        }
    }

    public static final class Model {}

    public static final class TextureManager {
        final List<HostLayeredImageWrapper> rawImages = new ArrayList<>();
        final List<HostModelImageGroup> modelImageGroups = new ArrayList<>();
        final List<HostModelImage> allModelImages = new ArrayList<>();
        final List<HostTextureAtlas> textureAtlases = new ArrayList<>();
        final HostTextureManagerHandler handler = new HostTextureManagerHandler(this);
        boolean rawImageRemoved;
        boolean rawImageRestored;

        TextureManager() {
            final HostModelImage image = new HostModelImage("image-1", "Image A", 256, 128);
            allModelImages.add(image);
            modelImageGroups.add(new HostModelImageGroup("Group A", "memo A", new ArrayList<>(List.of(image))));
            rawImages.add(new HostLayeredImageWrapper(new HostLayeredImage("raw-1", "Raw A", 1024, 512)));
            textureAtlases.add(
                    new HostTextureAtlas("atlas-1", "Atlas A", 2048, 1024, 3, new ArrayList<>(List.of(image))));
        }

        public List<HostLayeredImageWrapper> rawImages() {
            return rawImages;
        }

        public List<HostModelImageGroup> modelImageGroups() {
            return modelImageGroups;
        }

        public List<HostModelImage> allModelImages() {
            return allModelImages;
        }

        public List<HostTextureAtlas> textureAtlases() {
            return textureAtlases;
        }

        public HostTextureManagerHandler handler() {
            return handler;
        }
    }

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
        final List<HostModelImage> modelImages;

        public HostModelImageGroup(final String groupName) {
            this.groupName = groupName;
            this.memo = "";
            this.modelImages = new ArrayList<>();
        }

        public HostModelImageGroup(final String groupName, final String memo, final List<HostModelImage> modelImages) {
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

        public List<HostModelImage> modelImages() {
            return modelImages;
        }
    }

    public static final class HostModelImage {
        final HostFilterEnv filterEnv = new HostFilterEnv();

        public HostFilterEnv inputFilterEnv() {
            return filterEnv;
        }

        final Id guid;
        final String name;
        final int width;
        final int height;

        HostModelImage(final String guid, final String name, final int width, final int height) {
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

    public static final class HostFilterEnv {
        HostLayerSelectorMap inputs = new HostLayerSelectorMap();

        public HostLayerSelectorMap layerInputData() {
            return inputs;
        }
    }

    public static final class HostLayerSelectorMap {
        final java.util.Map<String, List<String>> entries = new java.util.LinkedHashMap<>();

        public List<String> get(final Id id) {
            return entries.get(id.value());
        }
    }

    public static final class PreparedLayerInputUndo extends Undo {
        public PreparedLayerInputUndo(
                final HostLayerSelectorMap inputs, final Id id, final List<?> ignored, final boolean add) {
            this(inputs, id.value(), inputs.entries.get(id.value()));
            if (add) throw new IllegalArgumentException("expected removal");
        }

        private PreparedLayerInputUndo(
                final HostLayerSelectorMap inputs, final String id, final List<String> previous) {
            super(() -> inputs.entries.remove(id), () -> inputs.entries.put(id, previous));
        }
    }

    public static final class PreparedRawImageUndo extends Undo {
        public PreparedRawImageUndo(
                final ModelSource source, final HostLayeredImage image, final int ignoredIndex, final boolean add) {
            this(
                    source.manager,
                    source.manager.rawImages.stream()
                            .filter(wrapper -> wrapper.image == image)
                            .findFirst()
                            .orElseThrow());
            if (add) throw new IllegalArgumentException("expected removal");
        }

        private PreparedRawImageUndo(final TextureManager manager, final HostLayeredImageWrapper wrapper) {
            super(
                    () -> {
                        manager.rawImages.remove(wrapper);
                        manager.rawImageRemoved = true;
                    },
                    () -> {
                        manager.rawImages.add(wrapper);
                        manager.rawImageRestored = true;
                    });
        }
    }

    public static final class HostTextureAtlas {
        final Id guid;
        final String name;
        final int width;
        final int height;
        final int atlasVersion;
        final List<?> modelImages;

        public HostTextureAtlas(final ModelSource source, final String name, final int width, final int height) {
            this.guid = new Id("atlas-new");
            this.name = name;
            this.width = width;
            this.height = height;
            this.atlasVersion = 0;
            this.modelImages = List.of();
        }

        HostTextureAtlas(
                final String guid,
                final String name,
                final int width,
                final int height,
                final int atlasVersion,
                final List<?> modelImages) {
            this.guid = new Id(guid);
            this.name = name;
            this.width = width;
            this.height = height;
            this.atlasVersion = atlasVersion;
            this.modelImages = modelImages;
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

        public List<?> modelImages() {
            return modelImages;
        }
    }

    public static final class Id {
        final String value;

        public Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class EditMode {
        final List<String> labels = new ArrayList<>();
        final List<GroupUndo> edits = new ArrayList<>();
        boolean rejectUndo;
        boolean finished;
        GroupUndo current;

        public GroupUndo begin(final String label) {
            labels.add(label);
            current = new GroupUndo(rejectUndo);
            return current;
        }

        public void end(final boolean rollback, final Object callback) {
            if (rollback && current != null) {
                current.discard();
            } else if (current != null) {
                edits.add(current);
            }
            current = null;
            finished = true;
        }

        public void undo() {
            for (int i = edits.size() - 1; i >= 0; i--) edits.get(i).undo();
        }

        public void redo() {
            for (GroupUndo edit : edits) edit.redo();
        }
    }

    public static final class GroupUndo extends Undo {
        final List<Undo> entries = new ArrayList<>();
        final boolean reject;
        boolean discarded;

        GroupUndo() {
            this(false);
        }

        GroupUndo(final boolean reject) {
            super(() -> {}, () -> {});
            this.reject = reject;
        }

        public boolean add(final Undo undo, final boolean force) {
            if (undo == this) throw new IllegalArgumentException("a group cannot contain itself");
            if (discarded || reject) return false;
            // Native GroupUndo.addEdit(..., true) registers; it does NOT execute redo.
            entries.add(undo);
            return true;
        }

        void discard() {
            undo();
            discarded = true;
        }

        @Override
        public void undo() {
            for (int i = entries.size() - 1; i >= 0; i--) entries.get(i).undo();
        }

        @Override
        public void redo() {
            for (Undo entry : entries) entry.redo();
        }
    }

    /** Native factories explicitly forceRedo before returning; registration never replays it. */
    public static class Undo {
        final Runnable apply;
        final Runnable revert;

        Undo(final Runnable apply, final Runnable revert) {
            this.apply = apply;
            this.revert = revert;
        }

        public boolean addListener(final Listener listener) {
            return true;
        }

        public Undo forceRedo() {
            redo();
            return this;
        }

        public void redo() {
            apply.run();
        }

        public void undo() {
            revert.run();
        }
    }

    @FunctionalInterface
    public interface Listener {
        void onEvent();
    }

    public static final class HostTextureManagerHandler {
        final TextureManager manager;

        HostTextureManagerHandler(final TextureManager manager) {
            this.manager = manager;
        }

        public Undo addGroup(final HostModelImageGroup group, final int index) {
            return new Undo(
                            () -> manager.modelImageGroups.add(index, group),
                            () -> manager.modelImageGroups.remove(group))
                    .forceRedo();
        }

        public Undo removeImage(final Id guid) {
            final HostModelImage target = manager.allModelImages.stream()
                    .filter(image -> image.guid.value.equals(guid.value))
                    .findFirst()
                    .orElseThrow();
            return new Undo(
                            () -> {
                                manager.allModelImages.remove(target);
                                manager.modelImageGroups.forEach(group -> group.modelImages.remove(target));
                            },
                            () -> {
                                manager.allModelImages.add(target);
                                manager.modelImageGroups.forEach(group -> {
                                    if (!group.modelImages.contains(target)) group.modelImages.add(target);
                                });
                            })
                    .forceRedo();
        }

        public Undo addAtlas(final HostTextureAtlas atlas, final int index) {
            return new Undo(() -> manager.textureAtlases.add(index, atlas), () -> manager.textureAtlases.remove(atlas))
                    .forceRedo();
        }

        public Undo removeAtlas(final HostTextureAtlas atlas) {
            return new Undo(() -> manager.textureAtlases.remove(atlas), () -> manager.textureAtlases.add(atlas))
                    .forceRedo();
        }

        public Undo removeRawImage(final Id guid, final boolean flag) {
            final HostLayeredImageWrapper wrapper = manager.rawImages.stream()
                    .filter(value -> value.image.guid.value.equals(guid.value))
                    .findFirst()
                    .orElseThrow();
            return new Undo(
                            () -> {
                                manager.rawImages.remove(wrapper);
                                manager.rawImageRemoved = true;
                            },
                            () -> {
                                manager.rawImages.add(wrapper);
                                manager.rawImageRestored = true;
                            })
                    .forceRedo();
        }
    }
}
