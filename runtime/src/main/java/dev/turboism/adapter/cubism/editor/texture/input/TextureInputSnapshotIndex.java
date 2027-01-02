package dev.turboism.adapter.cubism.editor.texture.input;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Single-pass synchronous index of native ArtMesh, ModelImage, and TextureAtlas collections
 * scoped strictly to one EDT read or verification closure. Never cached across mutations or
 * separate EDT dispatches.
 */
public final class TextureInputSnapshotIndex {

    /**
     * Narrow host-access callbacks backed by the verified generated texture call-site bundle.
     * Keeps this sub-package decoupled from package-private call-site internals.
     */
    public interface HostOps {
        /**
         * Returns the host ArtMesh source list for {@code source}.
         *
         * @param source the host model source object
         * @return the host ArtMesh source list
         */
        List<?> allArtMeshes(Object source);

        /**
         * Returns whether {@code value} is an instance of the verified ArtMesh source class.
         *
         * @param value candidate host object
         * @return {@code true} if {@code value} is an ArtMesh source
         */
        boolean isArtMeshSource(Object value);

        /**
         * Returns the raw identifier string object for {@code meshSource}.
         *
         * @param meshSource the host ArtMesh source
         * @return the raw identifier string object
         */
        Object artMeshIdText(Object meshSource);

        /**
         * Returns the texture-input extension attached to {@code meshSource}, or {@code null}.
         *
         * @param meshSource the host ArtMesh source
         * @return the texture-input extension, or {@code null}
         */
        Object artMeshTextureInputExtension(Object meshSource);

        /**
         * Returns the active input object on {@code extension}, or {@code null}.
         *
         * @param extension the host texture-input extension
         * @return the active input object, or {@code null}
         */
        Object extensionCurrentInput(Object extension);

        /**
         * Returns whether {@code currentInput} is a model-image texture input.
         *
         * @param currentInput candidate texture input object
         * @return {@code true} if {@code currentInput} is a model-image input
         */
        boolean isModelImageInput(Object currentInput);

        /**
         * Extracts the bound model image object from {@code currentInput}.
         *
         * @param currentInput the host model-image texture input
         * @return the bound model image object
         */
        Object modelImageFromInput(Object currentInput);

        /**
         * Returns whether {@code value} is an instance of the verified model-image class.
         *
         * @param value candidate host object
         * @return {@code true} if {@code value} is a model image
         */
        boolean isModelImage(Object value);

        /**
         * Returns the verified GUID string for {@code modelImage}.
         *
         * @param modelImage the host model image
         * @return the non-blank model-image GUID string
         */
        String modelImageGuid(Object modelImage);

        /**
         * Returns whether {@code currentInput} is a texture-atlas-region input.
         *
         * @param currentInput candidate texture input object
         * @return {@code true} if {@code currentInput} is a texture-atlas-region input
         */
        boolean isTextureAtlasRegionInput(Object currentInput);

        /**
         * Returns the verified texture-atlas GUID string from {@code currentInput}.
         *
         * @param currentInput the host texture-atlas-region input
         * @return the non-blank texture-atlas GUID string
         */
        String textureAtlasRegionGuid(Object currentInput);

        /**
         * Resolves the texture manager for {@code source}.
         *
         * @param source the host model source object
         * @return the host texture manager
         */
        Object textureManager(Object source);

        /**
         * Returns the host model-image list for {@code textureManager}.
         *
         * @param textureManager the host texture manager
         * @return the host model-image list
         */
        List<?> allModelImages(Object textureManager);

        /**
         * Returns the host texture-atlas list for {@code textureManager}.
         *
         * @param textureManager the host texture manager
         * @return the host texture-atlas list
         */
        List<?> textureAtlases(Object textureManager);

        /**
         * Returns whether {@code value} is an instance of the verified texture-atlas class.
         *
         * @param value candidate host object
         * @return {@code true} if {@code value} is a texture atlas
         */
        boolean isTextureAtlas(Object value);

        /**
         * Returns the verified GUID string for {@code textureAtlas}.
         *
         * @param textureAtlas the host texture atlas
         * @return the non-blank texture-atlas GUID string
         */
        String textureAtlasGuid(Object textureAtlas);
    }

    private final HostOps ops;
    private final Object source;
    private final long generation;
    private final ModelId modelId;
    private final Map<String, Object> artMeshesById;
    private final Set<String> duplicateArtMeshIds;
    private Object cachedTextureManager;
    private Map<String, ModelImageEntry> modelImagesByGuid;
    private Map<String, Integer> atlasCountsByGuid;

    private TextureInputSnapshotIndex(
            final HostOps ops,
            final Object source,
            final long generation,
            final ModelId modelId,
            final Map<String, Object> artMeshesById,
            final Set<String> duplicateArtMeshIds) {
        this.ops = ops;
        this.source = source;
        this.generation = generation;
        this.modelId = modelId;
        this.artMeshesById = artMeshesById;
        this.duplicateArtMeshIds = duplicateArtMeshIds;
    }

    /**
     * Captures a single-pass synchronous index of the active model's ArtMeshes on the EDT.
     *
     * @param ops verified host call-site callbacks
     * @param modelGuard guard verifying the active model generation
     * @param documentValidator callback validating the bound modeling document
     * @param identity the bound model identity string
     * @param source the host model source object
     * @param model the host model object
     * @param generation the model generation number
     * @param modelId the SDK model identifier
     * @return a fresh EDT-scoped snapshot index
     */
    public static TextureInputSnapshotIndex capture(
            final HostOps ops,
            final EditorModelGuard modelGuard,
            final Runnable documentValidator,
            final String identity,
            final Object source,
            final Object model,
            final long generation,
            final ModelId modelId) {
        modelGuard.requireCurrent(identity, model);
        documentValidator.run();
        final List<?> rawMeshes = ops.allArtMeshes(source);
        final Map<String, Object> meshesById = new LinkedHashMap<>(Math.max(16, rawMeshes.size() * 2));
        final Set<String> duplicates = new HashSet<>();
        for (final Object meshSource : rawMeshes) {
            if (!ops.isArtMeshSource(meshSource)) {
                throw new IllegalStateException("Editor art mesh collection contains an invalid value.");
            }
            final Object text = ops.artMeshIdText(meshSource);
            if (text instanceof String idText) {
                if (meshesById.putIfAbsent(idText, meshSource) != null) {
                    duplicates.add(idText);
                }
            }
        }
        return new TextureInputSnapshotIndex(ops, source, generation, modelId, meshesById, duplicates);
    }

    /**
     * Deduplicates {@code targets} in encounter order while rejecting null collections or elements.
     *
     * @param targets target ArtMesh identifiers
     * @return an immutable deduplicated list in encounter order
     */
    public static List<ArtMeshId> uniqueTargets(final Collection<ArtMeshId> targets) {
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            return List.of();
        }
        final LinkedHashSet<ArtMeshId> unique = new LinkedHashSet<>(Math.max(16, targets.size() * 2));
        for (final ArtMeshId target : targets) {
            unique.add(Objects.requireNonNull(target, "target"));
        }
        return List.copyOf(unique);
    }

    /**
     * Observes the native texture input for a single {@code target}, failing closed if absent or duplicated.
     *
     * @param target the ArtMesh identifier to observe
     * @return the observed texture input, or {@link Optional#empty()} if unbound
     */
    public Optional<ArtMeshTextureInput> observeSingle(final ArtMeshId target) {
        Objects.requireNonNull(target, "target");
        return observeArtMesh(target, resolveArtMeshSource(target));
    }

    /**
     * Observes native texture inputs for every target in {@code orderedTargets}, failing closed if any is absent.
     *
     * @param orderedTargets deduplicated ArtMesh identifiers to observe
     * @return unmodifiable map of each target to its observed texture input
     */
    public Map<ArtMeshId, Optional<ArtMeshTextureInput>> observeTargets(final List<ArtMeshId> orderedTargets) {
        if (orderedTargets.isEmpty()) {
            return Map.of();
        }
        final Map<ArtMeshId, Optional<ArtMeshTextureInput>> results =
                new LinkedHashMap<>(Math.max(16, orderedTargets.size() * 2));
        for (final ArtMeshId target : orderedTargets) {
            results.put(target, observeArtMesh(target, resolveArtMeshSource(target)));
        }
        return Collections.unmodifiableMap(results);
    }

    /**
     * Observes native texture inputs for all non-blank ArtMeshes in this snapshot.
     *
     * @return unmodifiable map of all ArtMeshes in encounter order to their observed texture inputs
     */
    public Map<ArtMeshId, Optional<ArtMeshTextureInput>> observeAll() {
        final List<ArtMeshId> allIds = artMeshIds();
        if (allIds.isEmpty()) {
            return Map.of();
        }
        final Map<ArtMeshId, Optional<ArtMeshTextureInput>> results =
                new LinkedHashMap<>(Math.max(16, allIds.size() * 2));
        for (final ArtMeshId target : allIds) {
            results.put(target, observeArtMesh(target, resolveArtMeshSource(target)));
        }
        return Collections.unmodifiableMap(results);
    }

    /**
     * Observes native texture inputs for targets present in this snapshot, skipping absent targets.
     *
     * @param orderedTargets deduplicated ArtMesh identifiers to check
     * @return unmodifiable map of present targets to their observed texture inputs
     */
    public Map<ArtMeshId, Optional<ArtMeshTextureInput>> observeExisting(final List<ArtMeshId> orderedTargets) {
        if (orderedTargets.isEmpty()) {
            return Map.of();
        }
        final Map<ArtMeshId, Optional<ArtMeshTextureInput>> results =
                new LinkedHashMap<>(Math.max(16, orderedTargets.size() * 2));
        for (final ArtMeshId target : orderedTargets) {
            final Object meshSource = findArtMeshSourceOrNull(target);
            if (meshSource != null) {
                results.put(target, observeArtMesh(target, meshSource));
            }
        }
        return Collections.unmodifiableMap(results);
    }

    private List<ArtMeshId> artMeshIds() {
        final List<ArtMeshId> ids = new ArrayList<>(artMeshesById.size());
        for (final String key : artMeshesById.keySet()) {
            if (!key.isBlank()) {
                ids.add(new ArtMeshId(key));
            }
        }
        return ids;
    }

    private Object resolveArtMeshSource(final ArtMeshId target) {
        final String key = target.value();
        if (duplicateArtMeshIds.contains(key)) {
            throw new IllegalStateException("Cubism art mesh id resolves to multiple sources: " + key);
        }
        final Object match = artMeshesById.get(key);
        if (match == null) {
            throw new NoSuchElementException("Cubism art mesh is absent: " + key);
        }
        return match;
    }

    private Object findArtMeshSourceOrNull(final ArtMeshId target) {
        final String key = target.value();
        if (duplicateArtMeshIds.contains(key)) {
            throw new IllegalStateException("Cubism art mesh id resolves to multiple sources: " + key);
        }
        return artMeshesById.get(key);
    }

    private Optional<ArtMeshTextureInput> observeArtMesh(final ArtMeshId target, final Object meshSource) {
        final Object extension = ops.artMeshTextureInputExtension(meshSource);
        if (extension == null) {
            return Optional.empty();
        }
        final Object current = ops.extensionCurrentInput(extension);
        if (current == null) {
            return Optional.empty();
        }
        if (ops.isModelImageInput(current)) {
            final Object modelImage = ops.modelImageFromInput(current);
            if (modelImage == null) {
                throw new IllegalStateException("Cubism model-image texture input resolves to no model image.");
            }
            if (!ops.isModelImage(modelImage)) {
                throw new IllegalStateException("Cubism model-image texture input carries an invalid model image.");
            }
            final String imageGuid = ops.modelImageGuid(modelImage);
            requireUniqueModelImageMembership(imageGuid, modelImage);
            return Optional.of(new ArtMeshTextureInput(
                    target,
                    modelId,
                    generation,
                    ArtMeshTextureInput.Kind.MODEL_IMAGE,
                    Optional.of(new ModelImageId(imageGuid)),
                    Optional.empty()));
        }
        if (ops.isTextureAtlasRegionInput(current)) {
            final String atlasGuid = ops.textureAtlasRegionGuid(current);
            requireUniqueAtlasMembership(atlasGuid);
            return Optional.of(new ArtMeshTextureInput(
                    target,
                    modelId,
                    generation,
                    ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                    Optional.empty(),
                    Optional.of(new TextureAtlasId(atlasGuid))));
        }
        throw new IllegalStateException("Cubism art mesh carries an unknown texture input type: "
                + current.getClass().getName());
    }

    private void requireUniqueModelImageMembership(final String imageGuid, final Object boundImage) {
        final Map<String, ModelImageEntry> index = ensureModelImagesIndexed();
        final ModelImageEntry entry = index.get(imageGuid);
        if (entry == null || entry.count() != 1 || entry.modelImage() != boundImage) {
            throw new IllegalStateException(
                    "Cubism texture input references a model image outside the active model's manager.");
        }
    }

    private void requireUniqueAtlasMembership(final String atlasGuid) {
        final Map<String, Integer> index = ensureAtlasesIndexed();
        if (index.getOrDefault(atlasGuid, 0) != 1) {
            throw new IllegalStateException(
                    "Cubism texture input references a texture atlas outside the active model's manager.");
        }
    }

    private Object resolveTextureManager() {
        if (cachedTextureManager == null) {
            cachedTextureManager = ops.textureManager(source);
        }
        return cachedTextureManager;
    }

    private Map<String, ModelImageEntry> ensureModelImagesIndexed() {
        if (modelImagesByGuid != null) {
            return modelImagesByGuid;
        }
        final List<?> rawImages = ops.allModelImages(resolveTextureManager());
        final Map<String, ModelImageEntry> indexed = new HashMap<>(Math.max(16, rawImages.size() * 2));
        for (final Object image : rawImages) {
            if (!ops.isModelImage(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final String guidStr = ops.modelImageGuid(image);
            final ModelImageEntry existing = indexed.get(guidStr);
            if (existing == null) {
                indexed.put(guidStr, new ModelImageEntry(image, 1));
            } else {
                indexed.put(guidStr, new ModelImageEntry(existing.modelImage(), existing.count() + 1));
            }
        }
        modelImagesByGuid = indexed;
        return indexed;
    }

    private Map<String, Integer> ensureAtlasesIndexed() {
        if (atlasCountsByGuid != null) {
            return atlasCountsByGuid;
        }
        final List<?> rawAtlases = ops.textureAtlases(resolveTextureManager());
        final Map<String, Integer> indexed = new HashMap<>(Math.max(16, rawAtlases.size() * 2));
        for (final Object atlas : rawAtlases) {
            if (!ops.isTextureAtlas(atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final String guidStr = ops.textureAtlasGuid(atlas);
            indexed.merge(guidStr, 1, Integer::sum);
        }
        atlasCountsByGuid = indexed;
        return indexed;
    }

    private record ModelImageEntry(Object modelImage, int count) {}
}
