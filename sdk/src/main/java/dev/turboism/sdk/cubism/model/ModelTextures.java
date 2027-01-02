package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Editor-backed projection of the active model's texture library.
 *
 * <p>Reads reflect the Editor's {@code CTextureManager} document state. Writes are
 * Editor-authoring operations executed inside the native Undo envelope
 * (edit-mode begin/end with a registered {@code GroupUndo}); every write is
 * undoable through the Editor's Undo history. Common texture-library operations
 * require the corresponding read or write capability from an admitted texture
 * contract. On later versions the write contract must also match the native
 * edit, Undo, rollback and refresh dependencies. Raw-image removal requires an
 * admitted non-dialog native route selected from the matched mapping.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ModelTextures {

    /**
     * Raw layered images registered on the model.
     *
     * @return the raw images
     */
    List<RawTexture> rawImages();

    /**
     * Model image groups (texture slots used by art meshes).
     *
     * @return the model image groups
     */
    List<ModelImageGroup> modelImageGroups();

    /**
     * Texture atlas documents.
     *
     * @return the texture atlases
     */
    List<AtlasTexture> textureAtlases();

    /**
     * Reads the ARGB pixel raster for one texture atlas page directly from its cached image.
     *
     * @param id texture atlas identifier
     * @return atlas raster, or empty when no readable cached image is available
     */
    @CubismEditor(from = "5.0.00")
    default Optional<TexturePixels> atlasPixels(final TextureAtlasId id) {
        Objects.requireNonNull(id, "id");
        return Optional.empty();
    }

    /**
     * Reads the immutable raw-image/model-image/ArtMesh texture relation graph when the exact
     * Editor relationship selectors are available. Unsupported implementations return a typed
     * unavailable value rather than an available empty graph.
     *
     * @return the relations
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default TextureRelationsSnapshot relations() {
        return TextureRelationsSnapshot.unavailable();
    }

    /**
     * Resolves only requested source identities, without loading layer trees or the complete
     * relation graph. Empty queries read binding metadata only. Providers may enumerate shallow
     * identity indexes; this is not a constant-time guarantee. Unsupported providers never fall
     * back to {@link #relations()}.
     *
     * @param query the query
     * @return the sources
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default TextureSourcesSnapshot sources(final TextureSourceQuery query) {
        Objects.requireNonNull(query, "query");
        return TextureSourcesSnapshot.unavailable();
    }

    /**
     * Exports one explicitly identified raw image to a runtime-owned PSD handle.
     *
     * <p>The export is Cubism's native layered-image rebuild of its current resources, not a
     * byte copy of the originally imported file. Only saves of the issued handle are
     * observable to {@link PsdEditFile#observeSaves}; saving under a different name or path
     * in the external application is not tracked.</p>
     *
     * <p>Implementations that do not own the native PSD service return a completed typed
     * {@link PsdExportResult.Status#UNAVAILABLE} result. The default never invokes a file
     * handle or accepts a caller-supplied path.</p>
     *
     * @param source the source
     * @return the export raw image PSD
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default CompletionStage<PsdExportResult> exportRawImagePsd(final RawImageId source) {
        Objects.requireNonNull(source, "source");
        return CompletableFuture.completedFuture(new PsdExportResult(
                PsdExportResult.Status.UNAVAILABLE,
                "PSD raw-image export is unavailable.",
                source,
                Optional.empty(),
                Optional.empty()));
    }

    /**
     * Replaces one explicitly identified raw image from a runtime-issued PSD revision.
     *
     * <p>A raw image shared by several model images or ArtMeshes is replaced once and every
     * dependent object observes the new content; the native matcher performs the merge, not
     * the caller.</p>
     *
     * <p>Implementations that do not own the native PSD service return a completed typed
     * {@link PsdReplaceResult.Status#UNAVAILABLE} result. The default does not inspect or
     * invoke either opaque argument.</p>
     *
     * @param target the target
     * @param file the file
     * @param revision the revision
     * @return the replace raw image PSD
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default CompletionStage<PsdReplaceResult> replaceRawImagePsd(
            final RawImageId target, final PsdEditFile file, final PsdFileRevision revision) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(revision, "revision");
        return CompletableFuture.completedFuture(new PsdReplaceResult(
                PsdReplaceResult.Status.UNAVAILABLE,
                "PSD raw-image replacement is unavailable.",
                target,
                Optional.empty(),
                Optional.empty(),
                Optional.empty()));
    }

    /**
     * Creates a new empty model image group.
     *
     * <p>Editor {@code CModelImageGroup} carries no stable guid, so the group is
     * located afterwards through {@link #modelImageGroups()} by group name.</p>
     *
     * @param name the name
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    void addModelImageGroup(String name);

    /**
     * Removes one model image by id.
     *
     * @param id the ID
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    void removeModelImage(ModelImageId id);

    /**
     * Creates a new texture atlas with the given canvas size and returns its id.
     *
     * @param name the name
     * @param widthPixels the width pixels
     * @param heightPixels the height pixels
     * @return the add texture atlas
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    TextureAtlasId addTextureAtlas(String name, int widthPixels, int heightPixels);

    /**
     * Removes one texture atlas by id.
     *
     * @param id the ID
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    void removeTextureAtlas(TextureAtlasId id);

    /**
     * Resizes an existing texture atlas page in place while preserving its identity and existing
     * placements.
     *
     * <p>When called inside an active authoring transaction, this mutation joins the ambient
     * transaction scope and rolls back atomically on failure. Outside a transaction, it executes in
     * a standalone native Undo envelope. Existing placements that would fall outside the new page
     * dimensions are rejected before mutating native state.</p>
     *
     * @param id the stable ID of the texture atlas page to resize
     * @param widthPixels the new page width in pixels (positive)
     * @param heightPixels the new page height in pixels (positive)
     */
    @CubismEditor(from = "5.0.00")
    default void resizeTextureAtlas(final TextureAtlasId id, final int widthPixels, final int heightPixels) {
        Objects.requireNonNull(id, "id");
        throw unavailable("Resize texture atlas");
    }

    /**
     * Removes one raw layered image and its layer inputs by id, retaining the model images,
     * ArtMeshes and texture atlases. The 5.0–5.2 routes compose exact native Undo factories;
     * the 5.3 routes use the native non-cascading handler. No confirmation dialog is opened.
     *
     * @param id the ID
     */
    @CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    void removeRawImage(RawImageId id);

    /**
     * Registers one authorized image as a raw layered image plus model image and
     * binds it to an unbound ArtMesh inside a single Editor authoring
     * transaction (registration contribution before the binding contribution).
     *
     * <p>The image grant is consumed by the call. The target must be an
     * existing, unlocked, unbound ArtMesh with no extension and no parent
     * deformer. On any rejection or partial failure the model is left
     * untouched.</p>
     *
     * @return the detached registration/binding handle
     * @param image the image
     * @param target the target
     */
    @CubismEditor(from = "5.0.00")
    default ModelImageBinding registerImageAndBind(final AuthorizedImageContent image, final ArtMeshId target) {
        throw unavailable("Model image registration and binding");
    }

    /**
     * Registers one authorized image as a raw layered image plus model image and
     * rebinds an already-bound ArtMesh (carrying a {@code CTextureInputExtension})
     * to the newly registered model image inside a single Editor authoring
     * transaction and native Undo group.
     *
     * <p>Unlike {@link #registerImageAndBind(AuthorizedImageContent, ArtMeshId)},
     * this method explicitly targets ArtMeshes that already hold a
     * {@code CTextureInputExtension} and may sit under parent deformers, preserving
     * existing mesh topology, deformer hierarchy, and parameter keyframes. Pre-validation
     * failures (absent, locked, or unbound ArtMesh without a texture-input extension)
     * are rejected before consuming the image grant or opening an Undo group. On any
     * in-transaction failure, both registration and rebinding roll back atomically
     * leaving no orphan raw image or model image.</p>
     *
     * @param image the authorized image content to register
     * @param target the already-bound target ArtMesh identifier
     * @param syncSourceUvs whether to recompute and synchronize the ArtMesh source UVs
     * @param removePreviousInputs whether to remove previous non-target texture inputs from the extension
     * @return the detached registration/binding handle referencing the newly registered image and target ArtMesh
     */
    @CubismEditor(from = "5.0.00")
    default ModelImageBinding registerImageAndRebind(
            final AuthorizedImageContent image,
            final ArtMeshId target,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(target, "target");
        throw unavailable("Model image registration and rebinding");
    }

    /**
     * Groups image registrations in one authoring transaction. Hosts without grouping support register images separately.
     * Only registration consumes a grant.
     *
     * @param groupName project folder name for both raw and model images
     * @param images grants in registration order
     * @param work synchronous registration work on the editor thread
     */
    @CubismEditor(from = "5.0.00")
    default void withImageGroup(
            final String groupName, final List<AuthorizedImageContent> images, final Runnable work) {
        Objects.requireNonNull(groupName);
        Objects.requireNonNull(images);
        work.run();
    }

    /**
     * Binds an already-registered model image to an unbound ArtMesh.
     *
     * <p>Binding the same image to the same ArtMesh again is a no-change
     * operation that touches no native state. Binding a different image to an
     * ArtMesh that already carries a texture-input extension, or any extension
     * not created by this slice, is rejected.</p>
     *
     * @return the detached binding handle
     * @param image the image
     * @param target the target
     */
    @CubismEditor(from = "5.0.00")
    default ModelImageBinding bindModelImage(final ModelImageId image, final ArtMeshId target) {
        throw unavailable("Model image binding");
    }

    /**
     * Rebinds an existing ArtMesh that already carries a texture-input extension to another
     * registered model image inside a single native Undo group.
     *
     * <p>Unlike {@link #bindModelImage(ModelImageId, ArtMeshId)}, this method explicitly targets
     * meshes that already have a {@code CTextureInputExtension}, switches the current texture input
     * to the requested model image, optionally synchronizes the ArtMesh source UVs, and optionally
     * removes previous non-target texture inputs. Pre-validation failures (absent or locked ArtMesh,
     * missing texture-input extension, or model image outside the active model) are rejected before
     * opening an Undo group.</p>
     *
     * @param target the target ArtMesh identifier
     * @param image the target model image identifier registered on the active model
     * @param syncSourceUvs whether to recompute and synchronize the ArtMesh source UVs
     * @param removePreviousInputs whether to remove previous non-target texture inputs from the extension
     * @return the updated ordered texture-input snapshot for {@code target}
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshTextureInputs rebindModelImage(
            final ArtMeshId target,
            final ModelImageId image,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(image, "image");
        throw unavailable("ArtMesh model-image rebinding");
    }

    /**
     * Rebinds an existing ArtMesh that already carries a texture-input extension to a texture
     * atlas region on the active model inside a single native Undo group.
     *
     * <p>Switches the extension's current texture input to the requested texture atlas, optionally
     * synchronizes the ArtMesh source UVs, and optionally removes previous non-target texture
     * inputs. Pre-validation failures (absent or locked ArtMesh, missing texture-input extension,
     * or texture atlas outside the active model) are rejected before opening an Undo group.</p>
     *
     * @param target the target ArtMesh identifier
     * @param atlas the target texture atlas identifier registered on the active model
     * @param syncSourceUvs whether to recompute and synchronize the ArtMesh source UVs
     * @param removePreviousInputs whether to remove previous non-target texture inputs from the extension
     * @return the updated ordered texture-input snapshot for {@code target}
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshTextureInputs rebindTextureAtlasRegion(
            final ArtMeshId target,
            final TextureAtlasId atlas,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(atlas, "atlas");
        throw unavailable("ArtMesh texture-atlas region rebinding");
    }

    /**
     * Observes the native texture input currently bound to one ArtMesh.
     *
     * <p>Reads the mesh's texture-input extension and reports the authored resource
     * it resolves to — a model image or a texture atlas region — under the active
     * model generation. The observation is detached: it never exposes host objects
     * and is not a write token. An empty result means the mesh genuinely carries no
     * extension or no current input; a missing target, an unresolvable or foreign
     * resource, or an unknown input kind fails instead of reporting unbound. This
     * is authoring binding identity, not a render texture index and not proof of
     * sampling.</p>
     *
     * @param target the target
     * @return an optional texture input
     */
    @CubismEditor(from = "5.0.00")
    default Optional<ArtMeshTextureInput> textureInput(final ArtMeshId target) {
        throw unavailable("ArtMesh texture input observation");
    }

    /**
     * Observes the native texture inputs currently bound to a collection of ArtMeshes
     * in a single synchronous snapshot.
     *
     * <p>Each unique target in {@code targets} is resolved against the active model generation
     * with the same fail-closed semantics as {@link #textureInput(ArtMeshId)}: an empty
     * {@link Optional} means the mesh genuinely carries no extension or no current input,
     * while a missing target, duplicate target ID, unresolvable or foreign resource, or
     * unknown input kind fails instead of reporting unbound.</p>
     *
     * <p>The returned map is unmodifiable and preserves the first-seen iteration order of
     * {@code targets}. Implementations may override this method to index host collections in
     * a single pass; the default implementation delegates to {@link #textureInput(ArtMeshId)}
     * for each unique target.</p>
     *
     * @param targets the target ArtMesh identifiers to observe
     * @return an unmodifiable ordered map from each unique target to its observed texture input
     */
    @CubismEditor(from = "5.0.00")
    default Map<ArtMeshId, Optional<ArtMeshTextureInput>> textureInputs(final Collection<ArtMeshId> targets) {
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            return Map.of();
        }
        final Map<ArtMeshId, Optional<ArtMeshTextureInput>> results = new LinkedHashMap<>();
        for (final ArtMeshId target : targets) {
            Objects.requireNonNull(target, "target");
            if (!results.containsKey(target)) {
                results.put(target, textureInput(target));
            }
        }
        return Collections.unmodifiableMap(results);
    }

    /**
     * Reports whether append-only texture atlas authoring is available in the active runtime.
     *
     * <p>Callers should query this capability before opening an authoring transaction so that
     * unsupported environments fail early before creating meshes or parameters.</p>
     *
     * @return {@code true} if append-only atlas creation and layout is supported
     */
    @CubismEditor(from = "5.0.00")
    default boolean supportsAppendTextureAtlasPages() {
        return false;
    }

    /**
     * Appends new texture-atlas pages with the given placements to the model's texture
     * atlas library, preserving all existing atlas pages, entries, IDs, and UVs.
     *
     * <p>When called inside an active authoring transaction, this mutation joins the
     * ambient transaction scope and rolls back atomically on failure. Outside a
     * transaction, it executes in a standalone native Undo envelope.</p>
     *
     * @param plan the append-only layout plan specifying page dimensions, page count,
     *             and model-image placements
     * @return the list of stable IDs for the newly created and appended atlas pages
     */
    @CubismEditor(from = "5.0.00")
    default List<TextureAtlasId> appendTextureAtlasPages(final AtlasPageAppendPlan plan) {
        Objects.requireNonNull(plan, "plan");
        throw unavailable("Append texture atlas pages");
    }

    /**
     * Model-level texture input mode controlling whether ArtMeshes render from
     * individual model images or baked texture atlases.
     */
    @CubismEditor(from = "5.0.00")
    enum TextureInputMode {
        /** Render and edit using individual model images (raw image workflow). */
        MODEL_IMAGE,
        /** Render using baked texture atlas pages. */
        TEXTURE_ATLAS,
        /** Mode has not yet been initialized on the underlying texture manager. */
        UNSET
    }

    /**
     * Result of headless raw-image restoration from locked cached texture atlases.
     *
     * @param rawImageIds newly created raw layered image identifiers
     * @param modelImageGroupName name of the newly created model image group (may be empty if none was added)
     * @param affectedArtMeshIds identifiers of the ArtMeshes processed by the restore
     */
    @CubismEditor(from = "5.0.00")
    record RawImagesFromAtlasResult(
            List<RawImageId> rawImageIds, String modelImageGroupName, List<ArtMeshId> affectedArtMeshIds) {
        /**
         * Validates and defensively copies result lists and model image group name.
         *
         * @param rawImageIds newly created raw layered image identifiers
         * @param modelImageGroupName name of the newly created model image group
         * @param affectedArtMeshIds identifiers of the ArtMeshes processed by the restore
         */
        public RawImagesFromAtlasResult {
            rawImageIds = List.copyOf(Objects.requireNonNull(rawImageIds, "rawImageIds"));
            modelImageGroupName = Objects.requireNonNull(modelImageGroupName, "modelImageGroupName");
            affectedArtMeshIds = List.copyOf(Objects.requireNonNull(affectedArtMeshIds, "affectedArtMeshIds"));
        }
    }

    /**
     * Reports whether reading and switching the model-level texture input mode is supported
     * by the active runtime.
     *
     * @return {@code true} if texture input mode control is supported
     */
    @CubismEditor(from = "5.0.00")
    default boolean supportsTextureInputModeControl() {
        return false;
    }

    /**
     * Reads the active model's texture input mode.
     *
     * @return the current texture input mode, or {@link TextureInputMode#UNSET} when unset or unavailable
     */
    @CubismEditor(from = "5.0.00")
    default TextureInputMode textureInputMode() {
        return TextureInputMode.UNSET;
    }

    /**
     * Switches the active model's texture input mode to {@link TextureInputMode#MODEL_IMAGE}
     * or {@link TextureInputMode#TEXTURE_ATLAS} inside the native Undo envelope and refreshes
     * model instances and canvas.
     *
     * @param mode the target texture input mode (must not be {@code null} or {@link TextureInputMode#UNSET})
     */
    @CubismEditor(from = "5.0.00")
    default void setTextureInputMode(final TextureInputMode mode) {
        Objects.requireNonNull(mode, "mode");
        throw unavailable("Set texture input mode");
    }

    /**
     * Reports whether reading and setting the preview reduction ratio is supported
     * by the active runtime.
     *
     * @return {@code true} if preview reduction ratio control is supported
     */
    @CubismEditor(from = "5.0.00")
    default boolean supportsPreviewReductionRatioControl() {
        return false;
    }

    /**
     * Reads the active model's texture preview reduction ratio (e.g. {@code 1}, {@code 2}, {@code 4}, or {@code 8}).
     *
     * @return the current preview reduction ratio
     */
    @CubismEditor(from = "5.0.00")
    default int previewReductionRatio() {
        throw unavailable("Preview reduction ratio");
    }

    /**
     * Sets the active model's texture preview reduction ratio to {@code 1}, {@code 2}, {@code 4},
     * or {@code 8} inside the native Undo envelope and refreshes model instances and canvas.
     *
     * @param ratio the preview reduction ratio ({@code 1}, {@code 2}, {@code 4}, or {@code 8})
     */
    @CubismEditor(from = "5.0.00")
    default void setPreviewReductionRatio(final int ratio) {
        throw unavailable("Set preview reduction ratio");
    }

    /**
     * Reports whether headless raw-image restoration from locked cached texture atlases is supported
     * by the active runtime.
     *
     * @return {@code true} if headless atlas-to-raw-image restoration is supported
     */
    @CubismEditor(from = "5.0.00")
    default boolean supportsGenerateRawImagesFromTextureAtlas() {
        return false;
    }

    /**
     * Generates editable raw images and a new model image group from locked cached texture atlases
     * without displaying modal dialogs, inside a single native {@code GroupUndo} transaction.
     *
     * <p>Passing an empty list targets all eligible unlocked ArtMeshes bound to a locked cached
     * texture atlas. Passing a non-empty list validates that every specified ArtMesh exists, is
     * unlocked, and references a locked cached texture atlas before mutating host state.</p>
     *
     * @param targets target ArtMesh identifiers, or an empty list for all eligible ArtMeshes
     * @return the newly created raw image identifiers, model image group name, and affected ArtMesh identifiers
     */
    @CubismEditor(from = "5.0.00")
    default RawImagesFromAtlasResult generateRawImagesFromTextureAtlas(final List<ArtMeshId> targets) {
        Objects.requireNonNull(targets, "targets");
        throw unavailable("Generate raw images from texture atlas");
    }

    /**
     * Reports whether switching a model image's active raw image source, editing its layer inputs,
     * and writing its memo text are supported by the active runtime.
     *
     * @return {@code true} if model-image input and memo authoring is supported
     */
    @CubismEditor(from = "5.0.00")
    default boolean supportsModelImageInputAuthoring() {
        return false;
    }

    /**
     * Switches the active raw image source ({@code currentRawImageId}) of a registered model image
     * inside a native Undo transaction without altering ArtMesh topology, deformer hierarchy, or UVs.
     *
     * <p>When called inside an active authoring transaction, this mutation joins the ambient
     * transaction scope and rolls back atomically on failure. Outside a transaction, it executes in
     * a standalone native Undo envelope. Switching to the already-active raw image is a no-change
     * operation.</p>
     *
     * @param modelImageId the target model image identifier registered on the active model
     * @param rawImageId the target raw image identifier registered on the active model
     * @return the updated relation snapshot for {@code modelImageId}
     */
    @CubismEditor(from = "5.0.00")
    default ModelImageRelation switchModelImageRawSource(final ModelImageId modelImageId, final RawImageId rawImageId) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(rawImageId, "rawImageId");
        throw unavailable("Switch model image raw source");
    }

    /**
     * Replaces the ordered layer inputs mapped to a specific raw image on a model image inside a
     * native Undo transaction.
     *
     * <p>Unchanged layers retain their existing affine transform and clipping metadata. Passing an
     * empty {@code layerIds} list removes the layer-input mapping for {@code rawImageId}. All
     * target identifiers and layer ownership are validated before opening an Undo group.</p>
     *
     * @param modelImageId the target model image identifier registered on the active model
     * @param rawImageId the raw image identifier whose layer inputs are being updated
     * @param layerIds the ordered list of distinct pixel layer identifiers belonging to {@code rawImageId},
     *                 or an empty list to clear the mapping
     * @return the updated relation snapshot for {@code modelImageId}
     */
    @CubismEditor(from = "5.0.00")
    default ModelImageRelation updateModelImageLayerInputs(
            final ModelImageId modelImageId, final RawImageId rawImageId, final List<RawLayerId> layerIds) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(rawImageId, "rawImageId");
        Objects.requireNonNull(layerIds, "layerIds");
        throw unavailable("Update model image layer inputs");
    }

    /**
     * Sets the memo text of a registered model image inside a native Undo transaction.
     *
     * <p>Setting the same memo text as the current value is a no-change operation that emits no
     * Undo entry and does not mark the document dirty.</p>
     *
     * @param modelImageId the target model image identifier registered on the active model
     * @param memo the new memo text (must not be {@code null})
     */
    @CubismEditor(from = "5.0.00")
    default void setModelImageMemo(final ModelImageId modelImageId, final String memo) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(memo, "memo");
        throw unavailable("Set model image memo");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
