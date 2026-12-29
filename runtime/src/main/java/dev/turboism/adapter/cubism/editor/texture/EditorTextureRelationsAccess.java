package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureRelationsSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImageGroupRelation;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.RawImageDetails;
import dev.turboism.sdk.cubism.model.RawLayerBinding;
import dev.turboism.sdk.cubism.model.RawLayerDetails;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.model.TextureSourceQuery;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Read-only projection of the verified 5.3.02 raw/model-image/ArtMesh relation graph.
 *
 * <p>One call is synchronously marshalled to {@link EditorHostThread}; the before/after model
 * guard runs inside that same host-thread boundary. The observation revision is not a native
 * model revision and cannot detect an in-place mutation that the host does not serialize.</p>
 *
 * <p>The projection deliberately keeps host objects inside this package. SDK values contain only
 * copied scalars, SDK identifiers, and immutable collections. A missing relation capability is a
 * typed unavailable result; it is never represented as an available empty graph.</p>
 */
final class EditorTextureRelationsAccess {
    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String MODEL_IMAGE_GROUPS = "cubism.editor-model.texture-manager.model-image-groups";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";
    private static final String ART_MESH_USABLE_GROUPS =
            "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups";
    private static final String WRAPPER_IMAGE = "cubism.editor-model.layered-image-wrapper.image";
    private static final String WRAPPER_IMPORT_TIME = "cubism.editor-model.layered-image-wrapper.import-time";
    private static final String WRAPPER_MODIFIED_TIME = "cubism.editor-model.layered-image-wrapper.modified-time";
    private static final String WRAPPER_REPLACED = "cubism.editor-model.layered-image-wrapper.replaced";
    private static final String LAYERED_IMAGE_CLASS = "cubism.editor-model.layered-image.class";
    private static final String LAYERED_IMAGE_GUID = "cubism.editor-model.layered-image.guid";
    private static final String LAYERED_IMAGE_NAME = "cubism.editor-model.layered-image.name";
    private static final String LAYERED_IMAGE_WIDTH = "cubism.editor-model.layered-image.width";
    private static final String LAYERED_IMAGE_HEIGHT = "cubism.editor-model.layered-image.height";
    private static final String LAYERED_IMAGE_PSD_DOC = "cubism.editor-model.layered-image.psd-doc";
    private static final String LAYERED_IMAGE_CHILDREN = "cubism.editor-model.layered-image.children";
    private static final String LAYER_ENTRY_CLASS = "cubism.editor-model.layer-entry.class";
    private static final String LAYER_ENTRY_GUID = "cubism.editor-model.layer-entry.guid";
    private static final String LAYER_ENTRY_NAME = "cubism.editor-model.layer-entry.name";
    private static final String LAYER_GROUP_CLASS = "cubism.editor-model.layer-group.class";
    private static final String LAYER_GROUP_CHILDREN = "cubism.editor-model.layer-group.children";
    private static final String MODEL_IMAGE_CLASS = "cubism.editor-model.model-image.class";
    private static final String MODEL_IMAGE_GUID = "cubism.editor-model.model-image.guid";
    private static final String MODEL_IMAGE_NAME = "cubism.editor-model.model-image.name";
    private static final String MODEL_IMAGE_WIDTH = "cubism.editor-model.model-image.width";
    private static final String MODEL_IMAGE_HEIGHT = "cubism.editor-model.model-image.height";
    private static final String MODEL_IMAGE_MEMO = "cubism.editor-model.model-image.memo";
    private static final String MODEL_IMAGE_LINKED_RAW = "cubism.editor-model.model-image.linked-raw-image-guids";
    private static final String MODEL_IMAGE_INPUT_FILTER_ENV = "cubism.editor-model.model-image.input-filter-env";
    private static final String FILTER_ENV_CLASS = "cubism.editor-model.model-image-filter-env.class";
    private static final String FILTER_ENV_HAS_LAYER_INPUT =
            "cubism.editor-model.model-image-filter-env.has-layer-input-data";
    private static final String FILTER_ENV_LAYER_INPUT = "cubism.editor-model.model-image-filter-env.layer-input-data";
    private static final String FILTER_ENV_HAS_CURRENT =
            "cubism.editor-model.model-image-filter-env.has-current-image-guid";
    private static final String FILTER_ENV_CURRENT = "cubism.editor-model.model-image-filter-env.current-image-guid";
    private static final String SELECTOR_MAP_CLASS = "cubism.editor-model.layer-selector-map.class";
    private static final String SELECTOR_MAP_IMAGE_INPUTS =
            "cubism.editor-model.layer-selector-map.image-to-layer-input";
    private static final String LAYER_INPUT_CLASS = "cubism.editor-model.layer-input-data.class";
    private static final String LAYER_INPUT_LAYER = "cubism.editor-model.layer-input-data.layer";
    private static final String LAYER_INPUT_AFFINE = "cubism.editor-model.layer-input-data.affine";
    private static final String LAYER_INPUT_CLIPPING = "cubism.editor-model.layer-input-data.clipping-on-texture-px";
    private static final String GROUP_CLASS = "cubism.editor-model.model-image-group.class";
    private static final String GROUP_NAME = "cubism.editor-model.model-image-group.group-name";
    private static final String GROUP_MEMO = "cubism.editor-model.model-image-group.memo";
    private static final String GROUP_IMAGES = "cubism.editor-model.model-image-group.model-images";
    private static final String GROUP_LINKED_RAW = "cubism.editor-model.model-image-group.linked-raw-image-guids";
    private static final String ATLAS_CLASS = "cubism.editor-model.texture-atlas.class";
    private static final String ATLAS_GUID = "cubism.editor-model.texture-atlas.guid";
    private static final String EXTENSION_CLASS = "cubism.editor-model.texture-input-extension.class";
    private static final String EXTENSION_INPUTS = "cubism.editor-model.texture-input-extension.texture-inputs";
    private static final String EXTENSION_CURRENT =
            "cubism.editor-model.texture-input-extension.current-texture-input-data";
    private static final String MODEL_INPUT_CLASS = "cubism.editor-model.texture-input-model-image.class";
    private static final String MODEL_INPUT_GUID = "cubism.editor-model.texture-input-model-image.model-image-guid";
    private static final String ATLAS_INPUT_CLASS = "cubism.editor-model.texture-input-texture-atlas-region.class";
    private static final String ATLAS_INPUT_GUID =
            "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid";
    private static final String ALL_ART_MESH_SOURCES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ALL_ART_MESHES = "cubism.editor-model.model.all-art-meshes";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String ART_MESH_CLASS = "cubism.editor-model.art-mesh.class";
    private static final String ART_MESH_SOURCE = "cubism.editor-model.art-mesh.source";
    private static final String OBJECT_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String OBJECT_ID_VALUE = "cubism.editor-model.id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final LongSupplier generationSupplier;
    /** Local observation sequence; it is not a native Cubism revision. */
    private final AtomicLong revision = new AtomicLong();

    EditorTextureRelationsAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier) {
        this(resolver, modelGuard, generationSupplier, null);
    }

    EditorTextureRelationsAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.generationSupplier = Objects.requireNonNull(generationSupplier, "generationSupplier");
    }

    TextureRelationsSnapshot relations(final String identity, final Object source, final Object model) {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(model, "model");
        if (!isAvailable()) {
            return TextureRelationsSnapshot.unavailable();
        }
        return EditorHostThread.dispatch(
                "Cubism texture relations", () -> relationsOnHostThread(identity, source, model));
    }

    /** Scoped identity reads only: no layer tree, selector map, group or pixel observation. */
    TextureSourcesSnapshot sources(
            final String identity, final Object source, final Object model, final TextureSourceQuery query) {
        Objects.requireNonNull(query, "query");
        if (!isAvailable()) return TextureSourcesSnapshot.unavailable();
        return EditorHostThread.dispatch("Cubism texture sources", () -> {
            modelGuard.requireCurrent(identity, model);
            final List<ArtMeshTextureInputs> inputs = new ArrayList<>();
            final List<TextureSourcesSnapshot.ModelImageSource> images = new ArrayList<>();
            final List<RawTexture> raws = new ArrayList<>();
            if (!query.artMeshes().isEmpty() || !query.modelImages().isEmpty()) {
                final Object manager =
                        requireObject(callSites.modelSourceTextureManager().invoke(source), "texture manager");
                final Map<ModelImageId, Object> imageIndex = new LinkedHashMap<>();
                for (final Object image :
                        list(callSites.textureManagerAllModelImages().invoke(manager), "model images")) {
                    requireInstance(MODEL_IMAGE_CLASS, image, "model image");
                    final ModelImageId id = new ModelImageId(
                            guidValue(callSites.modelImageGuid().invoke(image), "model image"));
                    if (imageIndex.put(id, image) != null) throw unavailable("Duplicate model image identity.");
                }
                final Set<ModelImageId> requested = new LinkedHashSet<>(query.modelImages());
                final List<ArtMeshRead> meshes = readSelectedArtMeshes(source, model, query.artMeshes());
                final Set<String> atlasIds = meshes.isEmpty() ? Set.of() : readAtlasIds(manager);
                for (final ArtMeshRead mesh : meshes) {
                    final ArtMeshTextureInputs value =
                            readArtMeshInputs(mesh, imageIndex.keySet(), atlasIds, new LinkedHashMap<>());
                    inputs.add(value);
                    if (value.currentInputIndex().isEmpty()) continue;
                    final TextureInputBinding current =
                            value.inputs().get(value.currentInputIndex().getAsInt());
                    if (current.kind() == TextureInputBinding.Kind.MODEL_IMAGE) {
                        current.modelImageId().ifPresent(requested::add);
                    } else if (current.kind() == TextureInputBinding.Kind.ATLAS) {
                        value.inputs().forEach(input -> input.modelImageId().ifPresent(requested::add));
                    }
                }
                final Set<RawImageId> rawIds = new LinkedHashSet<>();
                for (final ModelImageId id : requested) {
                    final Object image = imageIndex.get(id);
                    if (image == null) continue;
                    final Object env = callSites.modelImageInputFilterEnv().invoke(image);
                    if (env != null) requireInstance(FILTER_ENV_CLASS, env, "model image filter environment");
                    final Optional<RawImageId> raw = env == null ? Optional.empty() : readCurrentRawImage(env);
                    images.add(new TextureSourcesSnapshot.ModelImageSource(id, raw));
                    raw.ifPresent(rawIds::add);
                }
                if (!rawIds.isEmpty()) {
                    final Set<RawImageId> seen = new HashSet<>();
                    for (final Object wrapper :
                            list(callSites.textureManagerRawImages().invoke(manager), "raw images")) {
                        final Object raw = requireObject(
                                callSites.layeredImageWrapperImage().invoke(wrapper), "raw image");
                        requireInstance(LAYERED_IMAGE_CLASS, raw, "raw image");
                        final RawImageId id = new RawImageId(
                                guidValue(callSites.layeredImageGuid().invoke(raw), "raw image"));
                        if (!rawIds.contains(id)) continue;
                        if (!seen.add(id)) throw unavailable("Duplicate requested raw image identity.");
                        raws.add(immutableRawTexture(id, raw));
                    }
                }
            }
            modelGuard.requireCurrent(identity, model);
            return new TextureSourcesSnapshot(
                    TextureSourcesSnapshot.Availability.AVAILABLE,
                    identity,
                    generationSupplier.getAsLong(),
                    revision.incrementAndGet(),
                    raws,
                    images,
                    inputs);
        });
    }

    private List<ArtMeshRead> readSelectedArtMeshes(
            final Object source, final Object model, final Set<ArtMeshId> requested) {
        if (requested.isEmpty()) return List.of();
        final List<ArtMeshRead> selected = new ArrayList<>();
        final Set<ArtMeshId> ids = new HashSet<>();
        final Set<Object> selectedSources = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object candidate : list(callSites.modelSourceAllArtMeshes().invoke(source), "ArtMesh sources")) {
            final ArtMeshId id = new ArtMeshId(stringValue(
                    callSites
                            .idValue()
                            .invoke(callSites.parameterControllableSourceId().invoke(candidate)),
                    "ArtMesh ID"));
            if (!requested.contains(id)) continue;
            requireInstance(ART_MESH_SOURCE_CLASS, candidate, "ArtMesh source");
            if (!ids.add(id) || !selectedSources.add(candidate)) throw unavailable("Duplicate selected ArtMesh.");
            selected.add(new ArtMeshRead(candidate, id));
        }
        if (selected.isEmpty()) return List.of();
        final Set<Object> matched = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object instance : list(callSites.modelAllArtMeshes().invoke(model), "ArtMesh instances")) {
            final Object candidate = callSites.artMeshSource().invoke(instance);
            if (!selectedSources.contains(candidate)) continue;
            requireInstance(ART_MESH_CLASS, instance, "ArtMesh instance");
            if (!matched.add(candidate)) throw unavailable("Duplicate selected ArtMesh instance.");
        }
        if (matched.size() != selectedSources.size()) throw unavailable("Selected ArtMesh has no active instance.");
        return List.copyOf(selected);
    }

    /** All native relation selectors run in one synchronous host-thread read boundary. */
    private TextureRelationsSnapshot relationsOnHostThread(
            final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);

        final Object textureManager =
                requireObject(callSites.modelSourceTextureManager().invoke(source), "Editor texture manager");
        final RawRead rawRead = readRawImages(textureManager);
        final ModelImageRead modelImageRead = readModelImages(textureManager);
        final Set<String> atlasIds = readAtlasIds(textureManager);
        final List<ModelImageGroupRelation> groups = readGroups(textureManager, modelImageRead);
        final List<ArtMeshRead> meshes = readArtMeshes(source, model);
        final Map<ModelImageId, LinkedHashSet<ArtMeshId>> users = new LinkedHashMap<>();
        final List<ArtMeshTextureInputs> artMeshInputs = new ArrayList<>(meshes.size());
        for (final ArtMeshRead mesh : meshes) {
            final ArtMeshTextureInputs inputs = readArtMeshInputs(mesh, modelImageRead.byId.keySet(), atlasIds, users);
            artMeshInputs.add(inputs);
        }

        final List<ModelImageRelation> modelImages = new ArrayList<>(modelImageRead.values.size());
        for (final ModelImageData image : modelImageRead.values) {
            final LinkedHashSet<ArtMeshId> using = users.getOrDefault(image.id, new LinkedHashSet<>());
            modelImages.add(readModelImageRelation(image, using));
        }

        // The same guard closes the boundary: a replacement with the same binding/model ID
        // must not publish a projection assembled from an older native object graph.
        modelGuard.requireCurrent(identity, model);
        final long generation = generationSupplier.getAsLong();
        final long observedRevision = revision.incrementAndGet();
        return new TextureRelationsSnapshot(
                TextureRelationsSnapshot.Availability.AVAILABLE,
                identity,
                generation,
                observedRevision,
                rawRead.values,
                modelImages,
                groups,
                artMeshInputs);
    }

    private boolean isAvailable() {
        return EditorTextureRelationsSelectorContract.SUPPORTED_CUBISM_VERSIONS.stream()
                        .anyMatch(resolver::isExactCubismVersion)
                && resolver.authorizesFeature(
                        EditorTextureRelationsSelectorContract.ADAPTER_SLICE_ID,
                        EditorTextureRelationsSelectorContract.CAPABILITY_ID,
                        EditorTextureRelationsSelectorContract.REQUIRED_ALIASES);
    }

    private RawRead readRawImages(final Object textureManager) {
        final List<RawImageDetails> values = new ArrayList<>();
        final Map<RawImageId, RawImageDetails> byId = new LinkedHashMap<>();
        for (final Object wrapper : list(callSites.textureManagerRawImages().invoke(textureManager), "raw image")) {
            final Object image =
                    requireObject(callSites.layeredImageWrapperImage().invoke(wrapper), "raw layered image");
            requireInstance(LAYERED_IMAGE_CLASS, image, "raw layered image");
            final RawImageId id =
                    new RawImageId(guidValue(callSites.layeredImageGuid().invoke(image), "raw image"));
            final RawTexture rawTexture = immutableRawTexture(id, image);
            final List<RawLayerDetails> layers =
                    readLayers(callSites.layeredImageChildren().invoke(image), id, new HashSet<>());
            // CLayeredImage.psdFile is shared by the ordinary CImageResource constructor and the
            // CPsdDocument constructor. Only a non-null, typed getPsdDoc result is positive PSD
            // evidence; a reopened document with a missing psdDoc remains UNKNOWN.
            final Object psdDocument = callSites.layeredImagePsdDoc().invoke(image);
            final RawImageDetails.SourceKind sourceKind =
                    psdDocument != null ? RawImageDetails.SourceKind.PSD : RawImageDetails.SourceKind.UNKNOWN;
            final RawImageDetails details = new RawImageDetails(
                    rawTexture,
                    sourceKind,
                    layers,
                    booleanValue(callSites.layeredImageWrapperReplaced().invoke(wrapper), "raw image replaced"),
                    optionalString(callSites.layeredImageWrapperImportTime().invoke(wrapper), "raw image import time"),
                    optionalString(
                            callSites.layeredImageWrapperModifiedTime().invoke(wrapper), "raw image modified time"),
                    Optional.empty());
            if (byId.put(id, details) != null) {
                throw unavailable("Editor raw image identifiers are not unique.");
            }
            values.add(details);
        }
        return new RawRead(List.copyOf(values), Map.copyOf(byId));
    }

    private RawTexture immutableRawTexture(final RawImageId id, final Object image) {
        final String name = stringValue(callSites.layeredImageName().invoke(image), "raw image name");
        final int width = dimension(callSites.layeredImageWidth().invoke(image), "raw image width");
        final int height = dimension(callSites.layeredImageHeight().invoke(image), "raw image height");
        return new RawTexture() {
            @Override
            public RawImageId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int width() {
                return width;
            }

            @Override
            public int height() {
                return height;
            }
        };
    }

    private List<RawLayerDetails> readLayers(
            final Object rawEntries, final RawImageId ownerRawImageId, final Set<String> seenIds) {
        final List<RawLayerDetails> values = new ArrayList<>();
        for (final Object entry : list(rawEntries, "raw layer")) {
            requireInstance(LAYER_ENTRY_CLASS, entry, "raw layer entry");
            final String idValue = guidValue(callSites.layerEntryGuid().invoke(entry), "raw layer");
            if (!seenIds.add(idValue)) {
                throw unavailable("Editor raw layer identifiers are not unique within a raw image.");
            }
            final RawLayerDetails.EntryKind kind;
            final List<RawLayerDetails> children;
            if (callSites.layerGroupClass().isInstance(entry)) {
                kind = RawLayerDetails.EntryKind.GROUP;
                children = readLayers(callSites.layerGroupChildren().invoke(entry), ownerRawImageId, seenIds);
            } else {
                kind = RawLayerDetails.EntryKind.PIXEL;
                children = List.of();
            }
            values.add(new RawLayerDetails(
                    new RawLayerId(idValue),
                    ownerRawImageId,
                    kind,
                    stringValue(callSites.layerEntryName().invoke(entry), "raw layer name"),
                    Optional.empty(),
                    children));
        }
        return List.copyOf(values);
    }

    private ModelImageRead readModelImages(final Object textureManager) {
        final List<ModelImageData> values = new ArrayList<>();
        final Map<ModelImageId, ModelImageData> byId = new LinkedHashMap<>();
        final IdentityHashMap<Object, ModelImageData> byHost = new IdentityHashMap<>();
        for (final Object image :
                list(callSites.textureManagerAllModelImages().invoke(textureManager), "model image")) {
            requireInstance(MODEL_IMAGE_CLASS, image, "model image");
            final ModelImageId id =
                    new ModelImageId(guidValue(callSites.modelImageGuid().invoke(image), "model image"));
            final ModelImageEntry entry = immutableModelImageEntry(id, image);
            final ModelImageData data = new ModelImageData(image, id, entry);
            if (byId.put(id, data) != null || byHost.put(image, data) != null) {
                throw unavailable("Editor model image identifiers are not unique.");
            }
            values.add(data);
        }
        return new ModelImageRead(List.copyOf(values), Map.copyOf(byId), byHost);
    }

    private ModelImageEntry immutableModelImageEntry(final ModelImageId id, final Object image) {
        final String name = stringValue(callSites.modelImageName().invoke(image), "model image name");
        final int width = dimension(callSites.modelImageWidth().invoke(image), "model image width");
        final int height = dimension(callSites.modelImageHeight().invoke(image), "model image height");
        final boolean canReadMemo = resolver.authorizesFeature(
                EditorTextureRelationsSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureRelationsSelectorContract.CAPABILITY_ID,
                Set.of(MODEL_IMAGE_MEMO));
        final Object rawMemo = canReadMemo ? callSites.modelImageMemo().invoke(image) : null;
        final String memo = rawMemo instanceof String value ? value : "";
        return new ModelImageEntry() {
            @Override
            public ModelImageId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int width() {
                return width;
            }

            @Override
            public int height() {
                return height;
            }

            @Override
            public String memo() {
                return memo;
            }
        };
    }

    private Set<String> readAtlasIds(final Object textureManager) {
        final Set<String> ids = new LinkedHashSet<>();
        for (final Object atlas :
                list(callSites.textureManagerTextureAtlases().invoke(textureManager), "texture atlas")) {
            requireInstance(ATLAS_CLASS, atlas, "texture atlas");
            final String id = guidValue(callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas");
            if (!ids.add(id)) {
                throw unavailable("Editor texture atlas identifiers are not unique.");
            }
        }
        return Set.copyOf(ids);
    }

    private List<ModelImageGroupRelation> readGroups(final Object textureManager, final ModelImageRead modelImages) {
        final Set<Object> usableGroups = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object group : list(
                callSites.textureManagerArtMeshUsableModelImageGroups().invoke(textureManager),
                "art-mesh-usable model image group")) {
            requireInstance(GROUP_CLASS, group, "art-mesh-usable model image group");
            usableGroups.add(group);
        }

        final List<ModelImageGroupRelation> values = new ArrayList<>();
        for (final Object group :
                list(callSites.textureManagerModelImageGroups().invoke(textureManager), "model image group")) {
            requireInstance(GROUP_CLASS, group, "model image group");
            final String groupName =
                    stringValue(callSites.modelImageGroupGroupName().invoke(group), "model image group name");
            final Object rawMemo = callSites.modelImageGroupMemo().invoke(group);
            final String memo = rawMemo == null ? "" : stringValue(rawMemo, "model image group memo");
            final List<ModelImageEntry> entries = new ArrayList<>();
            final List<ModelImageId> modelImageIds = new ArrayList<>();
            for (final Object image :
                    list(callSites.modelImageGroupModelImages().invoke(group), "model image group images")) {
                final ModelImageData data = modelImageData(image, modelImages);
                entries.add(data.entry);
                modelImageIds.add(data.id);
            }
            final ModelImageGroup groupValue = new ModelImageGroup() {
                @Override
                public String groupName() {
                    return groupName;
                }

                @Override
                public String memo() {
                    return memo;
                }

                @Override
                public List<ModelImageEntry> modelImages() {
                    return List.copyOf(entries);
                }
            };
            values.add(new ModelImageGroupRelation(
                    groupValue,
                    modelImageIds,
                    rawImageIds(
                            callSites.modelImageGroupLinkedRawImageGuids().invoke(group),
                            "model image group linked raw images"),
                    Optional.of(usableGroups.contains(group))));
        }
        return List.copyOf(values);
    }

    private List<ArtMeshRead> readArtMeshes(final Object source, final Object model) {
        final List<?> sources = list(callSites.modelSourceAllArtMeshes().invoke(source), "ArtMesh source");
        final List<?> instances = list(callSites.modelAllArtMeshes().invoke(model), "ArtMesh instance");
        final IdentityHashMap<Object, Object> instanceBySource = new IdentityHashMap<>();
        for (final Object instance : instances) {
            requireInstance(ART_MESH_CLASS, instance, "ArtMesh instance");
            final Object objectSource = callSites.artMeshSource().invoke(instance);
            requireInstance(ART_MESH_SOURCE_CLASS, objectSource, "ArtMesh source");
            if (!containsIdentity(sources, objectSource) || instanceBySource.put(objectSource, instance) != null) {
                throw unavailable("Editor ArtMesh source/instance binding is invalid.");
            }
        }
        final List<ArtMeshRead> values = new ArrayList<>(sources.size());
        final Set<String> ids = new HashSet<>();
        for (final Object objectSource : sources) {
            requireInstance(ART_MESH_SOURCE_CLASS, objectSource, "ArtMesh source");
            final Object instance = instanceBySource.remove(objectSource);
            if (instance == null) {
                throw unavailable("Editor ArtMesh source has no active instance.");
            }
            final String id = stringValue(
                    callSites
                            .idValue()
                            .invoke(callSites.parameterControllableSourceId().invoke(objectSource)),
                    "ArtMesh ID");
            if (!ids.add(id)) {
                throw unavailable("Editor ArtMesh identifiers are not unique.");
            }
            values.add(new ArtMeshRead(objectSource, new ArtMeshId(id)));
        }
        if (!instanceBySource.isEmpty()) {
            throw unavailable("Editor ArtMesh instance has no source.");
        }
        return List.copyOf(values);
    }

    private ArtMeshTextureInputs readArtMeshInputs(
            final ArtMeshRead mesh,
            final Set<ModelImageId> modelImages,
            final Set<String> atlasIds,
            final Map<ModelImageId, LinkedHashSet<ArtMeshId>> users) {
        final Object extension = callSites.artMeshSourceTextureInputExtension().invoke(mesh.source);
        if (extension == null) {
            return new ArtMeshTextureInputs(mesh.id, List.of(), OptionalInt.empty());
        }
        requireInstance(EXTENSION_CLASS, extension, "ArtMesh texture-input extension");
        final List<?> inputs =
                list(callSites.textureInputExtensionTextureInputs().invoke(extension), "ArtMesh texture input");
        final List<TextureInputBinding> values = new ArrayList<>(inputs.size());
        final IdentityHashMap<Object, Integer> indices = new IdentityHashMap<>();
        for (int index = 0; index < inputs.size(); index++) {
            final Object input = inputs.get(index);
            indices.put(input, index);
            final TextureInputBinding binding = textureInput(input, modelImages, atlasIds);
            values.add(binding);
            binding.modelImageId().ifPresent(id -> {
                if (modelImages.contains(id)) {
                    users.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(mesh.id);
                }
            });
        }
        final Object current =
                callSites.textureInputExtensionCurrentTextureInputData().invoke(extension);
        final OptionalInt currentIndex;
        if (current == null) {
            currentIndex = OptionalInt.empty();
        } else {
            final Integer index = indices.get(current);
            if (index == null) {
                throw unavailable("ArtMesh current texture input is not in its input list.");
            }
            currentIndex = OptionalInt.of(index);
        }
        return new ArtMeshTextureInputs(mesh.id, values, currentIndex);
    }

    private TextureInputBinding textureInput(
            final Object input, final Set<ModelImageId> modelImages, final Set<String> atlasIds) {
        if (callSites.textureInputModelImageClass().isInstance(input)) {
            final Object guid = callSites.textureInputModelImageModelImageGuid().invoke(input);
            if (guid == null) {
                return TextureInputBinding.modelImage(null, TextureInputBinding.ResolutionState.UNAVAILABLE);
            }
            final ModelImageId id = new ModelImageId(guidValue(guid, "model image texture input"));
            return TextureInputBinding.modelImage(
                    id,
                    modelImages.contains(id)
                            ? TextureInputBinding.ResolutionState.RESOLVED
                            : TextureInputBinding.ResolutionState.UNAVAILABLE);
        }
        if (callSites.textureInputTextureAtlasRegionClass().isInstance(input)) {
            final Object guid =
                    callSites.textureInputTextureAtlasRegionTextureAtlasGuid().invoke(input);
            if (guid == null) {
                return TextureInputBinding.atlas(null, TextureInputBinding.ResolutionState.UNAVAILABLE);
            }
            final TextureAtlasId id = new TextureAtlasId(guidValue(guid, "texture atlas texture input"));
            return TextureInputBinding.atlas(
                    id,
                    atlasIds.contains(id.value())
                            ? TextureInputBinding.ResolutionState.RESOLVED
                            : TextureInputBinding.ResolutionState.UNAVAILABLE);
        }
        return TextureInputBinding.unknown();
    }

    private ModelImageRelation readModelImageRelation(
            final ModelImageData image, final Set<ArtMeshId> usingArtMeshIds) {
        final List<RawImageId> linkedRawImageIds = rawImageIds(
                callSites.modelImageLinkedRawImageGuids().invoke(image.host), "model image linked raw images");
        final Object filterEnv = callSites.modelImageInputFilterEnv().invoke(image.host);
        final Optional<RawImageId> currentRawImageId;
        final Map<RawImageId, List<RawLayerBinding>> inputsByRawImage;
        if (filterEnv == null) {
            currentRawImageId = Optional.empty();
            inputsByRawImage = Map.of();
        } else {
            requireInstance(FILTER_ENV_CLASS, filterEnv, "model image filter environment");
            currentRawImageId = readCurrentRawImage(filterEnv);
            inputsByRawImage = readLayerInputs(filterEnv);
        }
        return new ModelImageRelation(
                image.id,
                image.entry,
                linkedRawImageIds,
                currentRawImageId,
                inputsByRawImage,
                List.copyOf(usingArtMeshIds));
    }

    private Optional<RawImageId> readCurrentRawImage(final Object filterEnv) {
        final boolean hasCurrent = booleanValue(
                callSites.modelImageFilterEnvHasCurrentImageGuid().invoke(filterEnv),
                "model image current raw-image flag");
        if (!hasCurrent) {
            return Optional.empty();
        }
        final Object guid = callSites.modelImageFilterEnvCurrentImageGuid().invoke(filterEnv);
        return guid == null
                ? Optional.empty()
                : Optional.of(new RawImageId(guidValue(guid, "model image current raw image")));
    }

    private Map<RawImageId, List<RawLayerBinding>> readLayerInputs(final Object filterEnv) {
        final boolean hasLayerInputData = booleanValue(
                callSites.modelImageFilterEnvHasLayerInputData().invoke(filterEnv), "model image layer-input flag");
        if (!hasLayerInputData) {
            return Map.of();
        }
        final Object selectorMap = callSites.modelImageFilterEnvLayerInputData().invoke(filterEnv);
        requireInstance(SELECTOR_MAP_CLASS, selectorMap, "model image layer selector map");
        final Object rawMap = callSites.layerSelectorMapImageToLayerInput().invoke(selectorMap);
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw unavailable("Model image layer selector map is not a map.");
        }
        final Map<RawImageId, List<RawLayerBinding>> values = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            final RawImageId rawImageId = new RawImageId(guidValue(entry.getKey(), "layer selector raw image"));
            final List<RawLayerBinding> bindings = new ArrayList<>();
            final List<?> layerInputs = list(entry.getValue(), "model image layer inputs");
            for (int inputOrder = 0; inputOrder < layerInputs.size(); inputOrder++) {
                final Object layerInput = layerInputs.get(inputOrder);
                requireInstance(LAYER_INPUT_CLASS, layerInput, "model image layer input");
                final Object layer = callSites.layerInputDataLayer().invoke(layerInput);
                requireInstance(LAYER_ENTRY_CLASS, layer, "model image layer entry");
                final RawLayerId rawLayerId =
                        new RawLayerId(guidValue(callSites.layerEntryGuid().invoke(layer), "model image raw layer"));
                bindings.add(new RawLayerBinding(
                        rawImageId,
                        rawLayerId,
                        inputOrder,
                        detailAvailability(callSites.layerInputDataAffine().invoke(layerInput)),
                        detailAvailability(
                                callSites.layerInputDataClippingOnTexturePx().invoke(layerInput))));
            }
            if (values.put(rawImageId, List.copyOf(bindings)) != null) {
                throw unavailable("Model image layer selector map repeats a raw image identifier.");
            }
        }
        return Map.copyOf(values);
    }

    private RawLayerBinding.DetailAvailability detailAvailability(final Object value) {
        return value == null
                ? RawLayerBinding.DetailAvailability.UNAVAILABLE
                : RawLayerBinding.DetailAvailability.AVAILABLE;
    }

    private ModelImageData modelImageData(final Object image, final ModelImageRead modelImages) {
        final ModelImageData byHost = modelImages.byHost.get(image);
        if (byHost != null) {
            return byHost;
        }
        requireInstance(MODEL_IMAGE_CLASS, image, "model image group member");
        final ModelImageId id =
                new ModelImageId(guidValue(callSites.modelImageGuid().invoke(image), "model image group member"));
        final ModelImageData byId = modelImages.byId.get(id);
        if (byId == null) {
            throw unavailable("Model image group references an unenumerated model image.");
        }
        return byId;
    }

    private List<RawImageId> rawImageIds(final Object value, final String label) {
        final List<RawImageId> ids = new ArrayList<>();
        for (final Object guid : list(value, label)) {
            ids.add(new RawImageId(guidValue(guid, label)));
        }
        return List.copyOf(ids);
    }

    private void requireInstance(final String alias, final Object value, final String label) {
        if (!callSites.classCheck(alias).isInstance(value)) {
            throw unavailable("" + label + " has an invalid verified host type.");
        }
    }

    private static Object requireObject(final Object value, final String label) {
        if (value == null) {
            throw unavailable(label + " is unavailable.");
        }
        return value;
    }

    private String guidValue(final Object guid, final String label) {
        final Object value = requireObject(guid, label + " GUID");
        final Object raw = callSites.guidValue().invoke(value);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw unavailable(label + " GUID is invalid.");
        }
        return text;
    }

    private static String stringValue(final Object value, final String label) {
        if (!(value instanceof String text)) {
            throw unavailable(label + " is invalid.");
        }
        return text;
    }

    private static Optional<String> optionalString(final Object value, final String label) {
        return value == null ? Optional.empty() : Optional.of(stringValue(value, label));
    }

    private static int dimension(final Object value, final String label) {
        if (!(value instanceof Integer number) || number < 0) {
            throw unavailable(label + " is invalid.");
        }
        return number;
    }

    private static boolean booleanValue(final Object value, final String label) {
        if (value instanceof Boolean result) {
            return result;
        }
        throw unavailable(label + " is invalid.");
    }

    private static List<?> list(final Object value, final String label) {
        if (value == null || !(value instanceof Iterable<?> iterable)) {
            throw unavailable(label + " collection is unavailable.");
        }
        final List<Object> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    private static boolean containsIdentity(final List<?> values, final Object expected) {
        for (final Object value : values) {
            if (value == expected) return true;
        }
        return false;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    private record RawRead(List<RawImageDetails> values, Map<RawImageId, RawImageDetails> byId) {}

    private record ModelImageRead(
            List<ModelImageData> values,
            Map<ModelImageId, ModelImageData> byId,
            IdentityHashMap<Object, ModelImageData> byHost) {}

    private record ModelImageData(Object host, ModelImageId id, ModelImageEntry entry) {}

    private record ArtMeshRead(Object source, ArtMeshId id) {}

    void closeCallSites() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
