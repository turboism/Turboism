package dev.turboism.adapter.cubism.editor.texture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EditorTextureRebindTest {
    private static final ArtMeshId MESH = new ArtMeshId("mesh");
    private static final ArtMeshId MESH2 = new ArtMeshId("mesh2");

    @Test
    void rebindsModelImageWithUvSyncAndRemovePreviousInputsAndSupportsUndoRedo() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding first = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final ModelImageBinding second = f.textures().registerImageAndBind(png("second", 32, 32), MESH2);

            final var ext = f.meshSource.textureInputExtension();
            final Object initialInput = ext.current();
            final Object initialTexture = f.meshSource.texture();
            final Object initialState = f.meshSource.textureState();
            final float[] initialUvs = f.meshSource.uvs().clone();
            final int historyBefore = f.history.size();

            final ArtMeshTextureInputs rebound = f.textures().rebindModelImage(MESH, second.modelImageId(), true, true);

            assertEquals(MESH, rebound.artMeshId());
            assertEquals(1, rebound.inputs().size());
            assertEquals(OptionalInt.of(0), rebound.currentIndex());
            assertEquals(
                    TextureInputBinding.Kind.MODEL_IMAGE,
                    rebound.inputs().get(0).kind());
            assertEquals(
                    Optional.of(second.modelImageId()), rebound.inputs().get(0).modelImageId());
            assertEquals(
                    TextureInputBinding.ResolutionState.RESOLVED,
                    rebound.inputs().get(0).resolutionState());
            assertEquals(1, ext.updateUvsCalls);
            assertEquals(historyBefore + 1, f.history.size());
            assertSame(EditorTextureRegistrationFixture.TextureState.MODEL_IMAGE, f.meshSource.textureState());
            final float[] reboundUvs = f.meshSource.uvs().clone();
            assertNotEquals(initialUvs[0], reboundUvs[0]);
            final Object reboundInput = ext.current();
            final Object reboundTexture = f.meshSource.texture();

            // Single Undo restores inputs list, currentInput, texture, textureState, and UVs.
            f.undo();
            assertEquals(1, ext.inputs.size());
            assertSame(initialInput, ext.inputs.get(0));
            assertSame(initialInput, ext.current());
            assertSame(initialTexture, f.meshSource.texture());
            assertSame(initialState, f.meshSource.textureState());
            assertArrayEquals(initialUvs, f.meshSource.uvs());

            // Single Redo reproduces rebind.
            f.redo();
            assertEquals(1, ext.inputs.size());
            assertSame(reboundInput, ext.inputs.get(0));
            assertSame(reboundInput, ext.current());
            assertEquals(reboundTexture, f.meshSource.texture());
            assertSame(EditorTextureRegistrationFixture.TextureState.MODEL_IMAGE, f.meshSource.textureState());
            assertArrayEquals(reboundUvs, f.meshSource.uvs());
        });
    }

    @Test
    void rebindsModelImageWithoutUvSyncOrRemovingPreviousInputs() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding first = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final ModelImageBinding second = f.textures().registerImageAndBind(png("second", 32, 32), MESH2);

            final var ext = f.meshSource.textureInputExtension();
            final float[] initialUvs = f.meshSource.uvs().clone();

            final ArtMeshTextureInputs rebound =
                    f.textures().rebindModelImage(MESH, second.modelImageId(), false, false);

            assertEquals(2, rebound.inputs().size());
            assertEquals(OptionalInt.of(1), rebound.currentIndex());
            assertEquals(
                    Optional.of(first.modelImageId()), rebound.inputs().get(0).modelImageId());
            assertEquals(
                    Optional.of(second.modelImageId()), rebound.inputs().get(1).modelImageId());
            assertEquals(0, ext.updateUvsCalls);
            assertArrayEquals(initialUvs, f.meshSource.uvs());

            f.undo();
            assertEquals(1, ext.inputs.size());
            assertArrayEquals(initialUvs, f.meshSource.uvs());
        });
    }

    @Test
    void rebindsToTextureAtlasRegionWithUvSyncAndRemovePreviousInputsAndSupportsUndoRedo() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding first = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final var atlas =
                    new EditorTextureRegistrationFixture.Atlas(new EditorTextureRegistrationFixture.Guid("atlas-01"));
            f.manager.textureAtlases.add(atlas);

            final var ext = f.meshSource.textureInputExtension();
            final Object initialInput = ext.current();
            final Object initialTexture = f.meshSource.texture();
            final float[] initialUvs = f.meshSource.uvs().clone();

            final ArtMeshTextureInputs rebound =
                    f.textures().rebindTextureAtlasRegion(MESH, new TextureAtlasId("atlas-01"), true, true);

            assertEquals(MESH, rebound.artMeshId());
            assertEquals(1, rebound.inputs().size());
            assertEquals(OptionalInt.of(0), rebound.currentIndex());
            assertEquals(TextureInputBinding.Kind.ATLAS, rebound.inputs().get(0).kind());
            assertEquals(
                    Optional.of(new TextureAtlasId("atlas-01")),
                    rebound.inputs().get(0).textureAtlasId());
            assertEquals(
                    TextureInputBinding.ResolutionState.RESOLVED,
                    rebound.inputs().get(0).resolutionState());
            assertEquals(1, ext.updateUvsCalls);
            assertSame(EditorTextureRegistrationFixture.TextureState.TEXTURE_ATLAS, f.meshSource.textureState());
            final var atlasChange = f.recordedHistoryDetails
                    .get(f.recordedHistoryDetails.size() - 1)
                    .changes()
                    .get(0);
            assertEquals(
                    Optional.of("@hv:TEXTURE_INPUT_MODEL_IMAGE_ID("
                            + first.modelImageId().value() + ")"),
                    atlasChange.before());
            assertEquals(Optional.of("@hv:TEXTURE_INPUT_ATLAS_ID(atlas-01)"), atlasChange.after());
            final float[] atlasUvs = f.meshSource.uvs().clone();
            assertArrayEquals(new float[] {0.25f, 0.25f, 0.75f, 0.25f, 0.75f, 0.75f, 0.25f, 0.75f}, atlasUvs);

            f.undo();
            assertEquals(1, ext.inputs.size());
            assertSame(initialInput, ext.current());
            assertSame(initialTexture, f.meshSource.texture());
            assertSame(EditorTextureRegistrationFixture.TextureState.MODEL_IMAGE, f.meshSource.textureState());
            assertArrayEquals(initialUvs, f.meshSource.uvs());

            f.redo();
            assertEquals(1, ext.inputs.size());
            assertTrue(ext.current() instanceof EditorTextureRegistrationFixture.AtlasInput);
            assertSame(EditorTextureRegistrationFixture.TextureState.TEXTURE_ATLAS, f.meshSource.textureState());
            assertArrayEquals(atlasUvs, f.meshSource.uvs());
        });
    }

    @Test
    void preValidationRejectsBeforeOpeningUndoGroup() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding first = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final var atlas =
                    new EditorTextureRegistrationFixture.Atlas(new EditorTextureRegistrationFixture.Guid("atlas-01"));
            f.manager.textureAtlases.add(atlas);

            final int beginsBefore = f.begins;
            final int historyBefore = f.history.size();

            // Absent ArtMesh
            assertThrows(
                    NoSuchElementException.class,
                    () -> f.textures().rebindModelImage(new ArtMeshId("missing"), first.modelImageId(), true, true));

            // ArtMesh without texture-input extension (MESH2 is unbound)
            assertThrows(
                    IllegalStateException.class,
                    () -> f.textures().rebindModelImage(MESH2, first.modelImageId(), true, true));

            // Absent ModelImageId
            assertThrows(
                    NoSuchElementException.class,
                    () -> f.textures().rebindModelImage(MESH, new ModelImageId("absent"), true, true));

            // Absent TextureAtlasId
            assertThrows(
                    NoSuchElementException.class,
                    () -> f.textures().rebindTextureAtlasRegion(MESH, new TextureAtlasId("absent"), true, true));

            // Locked ArtMesh
            f.meshSource.locked = true;
            assertThrows(
                    IllegalStateException.class,
                    () -> f.textures().rebindModelImage(MESH, first.modelImageId(), true, true));
            assertThrows(
                    IllegalStateException.class,
                    () -> f.textures().rebindTextureAtlasRegion(MESH, new TextureAtlasId("atlas-01"), true, true));

            assertEquals(beginsBefore, f.begins, "pre-validation must reject before opening an Undo group");
            assertEquals(historyBefore, f.history.size());
        });
    }

    @Test
    void rollsBackOriginalInputsTextureAndUvsWhenApplyFails() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding first = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final ModelImageBinding second = f.textures().registerImageAndBind(png("second", 32, 32), MESH2);

            final var ext = f.meshSource.textureInputExtension();
            final Object initialInput = ext.current();
            final Object initialTexture = f.meshSource.texture();
            final Object initialState = f.meshSource.textureState();
            final float[] initialUvs = f.meshSource.uvs().clone();
            final int historyBefore = f.history.size();

            f.failCachedImage = true;
            assertThrows(
                    IllegalStateException.class,
                    () -> f.textures().rebindModelImage(MESH, second.modelImageId(), true, true));

            assertEquals(historyBefore, f.history.size());
            assertEquals(1, ext.inputs.size());
            assertSame(initialInput, ext.inputs.get(0));
            assertSame(initialInput, ext.current());
            assertSame(initialTexture, f.meshSource.texture());
            assertSame(initialState, f.meshSource.textureState());
            assertArrayEquals(initialUvs, f.meshSource.uvs());
        });
    }

    @Test
    void bindModelImageStillRejectsAlreadyBoundMesh() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final ModelImageBinding second = f.textures().registerImageAndBind(png("second", 32, 32), MESH2);

            assertThrows(IllegalStateException.class, () -> f.textures().bindModelImage(second.modelImageId(), MESH));
        });
    }

    @Test
    void rebindTextureAtlasRegionEmitsFourPhaseLifecycleAndHonorsVetoAndFailure() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("texture.rebind.lifecycle.test");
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

            final var textures = f.textures();
            f.lastAccess().bindTextureAtlasLifecycleEvents(lifecycleEvents);
            textures.registerImageAndBind(png("first", 16, 16), MESH);
            final var atlas =
                    new EditorTextureRegistrationFixture.Atlas(new EditorTextureRegistrationFixture.Guid("atlas-01"));
            f.manager.textureAtlases.add(atlas);

            // 1. Admitted REBIND_TEXTURE_ATLAS_REGION
            textures.rebindTextureAtlasRegion(MESH, new TextureAtlasId("atlas-01"), true, true);
            assertEquals(
                    List.of(
                            "BeforeVeto:REBIND_TEXTURE_ATLAS_REGION",
                            "Before:REBIND_TEXTURE_ATLAS_REGION",
                            "On:REBIND_TEXTURE_ATLAS_REGION",
                            "After:REBIND_TEXTURE_ATLAS_REGION:true"),
                    phases);

            // 2. Vetoed REBIND_TEXTURE_ATLAS_REGION performs zero host mutations
            shouldVeto.set(true);
            final int historyBeforeVeto = f.history.size();
            phases.clear();
            final IllegalStateException vetoError = assertThrows(
                    IllegalStateException.class,
                    () -> textures.rebindTextureAtlasRegion(MESH, new TextureAtlasId("atlas-01"), true, true));
            assertTrue(vetoError.getMessage().contains("blocked by policy"));
            assertEquals(List.of("BeforeVeto:REBIND_TEXTURE_ATLAS_REGION"), phases);
            assertEquals(historyBeforeVeto, f.history.size());

            // 3. Failure after admission emits BeforeVeto -> Before -> After(succeeded=false)
            shouldVeto.set(false);
            f.failCachedImage = true;
            phases.clear();
            assertThrows(
                    IllegalStateException.class,
                    () -> textures.rebindTextureAtlasRegion(MESH, new TextureAtlasId("atlas-01"), true, true));
            assertEquals(
                    List.of(
                            "BeforeVeto:REBIND_TEXTURE_ATLAS_REGION",
                            "Before:REBIND_TEXTURE_ATLAS_REGION",
                            "After:REBIND_TEXTURE_ATLAS_REGION:false"),
                    phases);
        });
    }

    @Test
    void registerImageAndRebindReplacesBoundMeshUnderParentDeformerWithSingleUndoRedo() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            final ModelImageBinding initial = f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            // Put MESH under a parent deformer to confirm registerImageAndRebind allows parent deformers.
            f.meshSource.parents.add(new Object());

            final var ext = f.meshSource.textureInputExtension();
            final Object initialInput = ext.current();
            final Object initialTexture = f.meshSource.texture();
            final float[] initialUvs = f.meshSource.uvs().clone();
            final int rawCountBefore = f.manager.rawImages.size();
            final int groupCountBefore = f.manager.modelImageGroups.size();
            final int historyBefore = f.history.size();

            final AuthorizedImageContent replacement = png("replacement", 32, 32);
            final ModelImageBinding rebound = f.textures().registerImageAndRebind(replacement, MESH, true, true);

            assertTrue(replacement.consumed());
            assertTrue(rebound.bound());
            assertEquals(Optional.of(MESH), rebound.artMeshId());
            assertNotEquals(initial.rawImageId(), rebound.rawImageId());
            assertNotEquals(initial.modelImageId(), rebound.modelImageId());
            assertEquals(rawCountBefore + 1, f.manager.rawImages.size());
            assertEquals(groupCountBefore + 1, f.manager.modelImageGroups.size());
            assertEquals(1, ext.inputs.size());
            assertEquals(1, ext.updateUvsCalls);
            assertEquals(historyBefore + 1, f.history.size(), "must commit in a single Undo group");
            final Object reboundInput = ext.current();
            final Object reboundTexture = f.meshSource.texture();
            final float[] reboundUvs = f.meshSource.uvs().clone();

            // Single Undo restores prior binding and removes the newly registered RawImage + ModelImageGroup.
            f.undo();
            assertEquals(rawCountBefore, f.manager.rawImages.size());
            assertEquals(groupCountBefore, f.manager.modelImageGroups.size());
            assertEquals(1, ext.inputs.size());
            assertSame(initialInput, ext.current());
            assertSame(initialTexture, f.meshSource.texture());
            assertArrayEquals(initialUvs, f.meshSource.uvs());

            // Single Redo restores the registered image and rebinding.
            f.redo();
            assertEquals(rawCountBefore + 1, f.manager.rawImages.size());
            assertEquals(groupCountBefore + 1, f.manager.modelImageGroups.size());
            assertSame(reboundInput, ext.current());
            assertEquals(reboundTexture, f.meshSource.texture());
            assertArrayEquals(reboundUvs, f.meshSource.uvs());
        });
    }

    @Test
    void registerImageAndRebindPreValidationRejectsBeforeClaimingGrantOrOpeningUndoGroup() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            f.textures().registerImageAndBind(png("first", 16, 16), MESH);
            final int beginsBefore = f.begins;
            final int historyBefore = f.history.size();

            // Absent ArtMesh
            final AuthorizedImageContent g1 = png("missing", 16, 16);
            assertThrows(
                    NoSuchElementException.class,
                    () -> f.textures().registerImageAndRebind(g1, new ArtMeshId("missing"), true, true));
            assertTrue(!g1.consumed(), "absent target must not consume grant");

            // Unbound ArtMesh (MESH2 has no CTextureInputExtension)
            final AuthorizedImageContent g2 = png("unbound", 16, 16);
            assertThrows(IllegalStateException.class, () -> f.textures().registerImageAndRebind(g2, MESH2, true, true));
            assertTrue(!g2.consumed(), "unbound target must not consume grant");

            // Locked ArtMesh
            f.meshSource.locked = true;
            final AuthorizedImageContent g3 = png("locked", 16, 16);
            assertThrows(IllegalStateException.class, () -> f.textures().registerImageAndRebind(g3, MESH, true, true));
            assertTrue(!g3.consumed(), "locked target must not consume grant");

            assertEquals(beginsBefore, f.begins, "pre-validation must reject before opening an Undo group");
            assertEquals(historyBefore, f.history.size());
        });
    }

    @Test
    void registerImageAndRebindRollsBackRegistrationAndBindingAtomicallyOnFailure() throws Exception {
        onEdt(() -> {
            final var f = new EditorTextureRegistrationFixture();
            f.textures().registerImageAndBind(png("first", 16, 16), MESH);

            final var ext = f.meshSource.textureInputExtension();
            final Object initialInput = ext.current();
            final Object initialTexture = f.meshSource.texture();
            final float[] initialUvs = f.meshSource.uvs().clone();
            final int rawCountBefore = f.manager.rawImages.size();
            final int groupCountBefore = f.manager.modelImageGroups.size();
            final int historyBefore = f.history.size();

            // Force rebind step to fail after registration has created RawImage + ModelImage.
            f.failCachedImage = true;
            assertThrows(
                    IllegalStateException.class,
                    () -> f.textures().registerImageAndRebind(png("failing", 32, 32), MESH, true, true));

            assertEquals(historyBefore, f.history.size());
            assertEquals(rawCountBefore, f.manager.rawImages.size(), "must leave no orphan RawImage");
            assertEquals(groupCountBefore, f.manager.modelImageGroups.size(), "must leave no orphan ModelImageGroup");
            assertEquals(1, ext.inputs.size());
            assertSame(initialInput, ext.current());
            assertSame(initialTexture, f.meshSource.texture());
            assertArrayEquals(initialUvs, f.meshSource.uvs());
        });
    }

    private static AuthorizedImageContent png(final String label, final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
        return AuthorizedImageContent.ofDimensions(out.toByteArray(), label, width, height);
    }

    private static void onEdt(final Runnable action) throws Exception {
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable caught) {
                failure[0] = caught;
            }
        });
        if (failure[0] instanceof Exception exception) throw exception;
        if (failure[0] instanceof Error error) throw error;
    }
}
