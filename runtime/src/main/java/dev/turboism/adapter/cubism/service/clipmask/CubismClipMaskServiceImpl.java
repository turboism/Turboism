package dev.turboism.adapter.cubism.service.clipmask;

import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Runtime implementation of {@link CubismClipMaskService} over the verified
 * {@link CubismReadCapabilityService} clip-mask and mesh reads.
 */
public final class CubismClipMaskServiceImpl implements CubismClipMaskService {

    private final CubismReadCapabilityService readService;

    private final CubismModelAccess modelAccess;

    /**
     * Creates a new {@code CubismClipMaskServiceImpl} instance.
     *
     * @param readService the read service
     * @param modelAccess the model access
     */
    public CubismClipMaskServiceImpl(
            final CubismReadCapabilityService readService, final CubismModelAccess modelAccess) {
        this.readService = Objects.requireNonNull(readService, "readService");
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
    }

    @Override
    public boolean isAvailable() {
        return readService.isAvailable() && modelAccess.isAvailable();
    }

    @Override
    public List<ClipMaskRecord> collectClipMaskRecords() {
        final List<ClipMaskSnapshot> snapshots = readService.clipMasks();
        if (snapshots == null || snapshots.isEmpty()) {
            return List.of();
        }
        final MeshIndex meshIndex = nameIndex();
        final Map<String, InternalClipMaskRecord> byGuid = new LinkedHashMap<>();
        for (ClipMaskSnapshot snapshot : snapshots) {
            if (snapshot == null || byGuid.containsKey(snapshot.targetMeshId())) {
                continue;
            }
            final String guid = snapshot.targetMeshId();
            final String id = meshIndex.resolveId(guid);
            final String displayName = meshIndex.resolveDisplayName(guid);
            final ClipMaskRecord record = new ClipMaskRecord(
                    guid, id, displayName, snapshot.inverted(), snapshot.orderedMaskSourceIds(), snapshot.targetKind());
            byGuid.put(guid, new InternalClipMaskRecord(guid, record));
        }
        final List<ClipMaskRecord> records = new ArrayList<>(byGuid.size());
        for (InternalClipMaskRecord internal : byGuid.values()) {
            records.add(internal.record());
        }
        // Referenced pure masks: every mask guid referenced by a target record but
        // not itself a target gets a placeholder record (hasMasks=false) so
        // table-mask rows resolve name/ID through the same index. Target records
        // stay first; appended records keep first-seen union order.
        final Set<String> referencedMaskGuids = new LinkedHashSet<>();
        for (ClipMaskRecord record : records) {
            referencedMaskGuids.addAll(record.orderedMaskGuids());
        }
        for (String maskGuid : referencedMaskGuids) {
            if (!byGuid.containsKey(maskGuid)) {
                records.add(new ClipMaskRecord(
                        maskGuid,
                        meshIndex.resolveId(maskGuid),
                        meshIndex.resolveDisplayName(maskGuid),
                        false,
                        List.of(),
                        meshIndex.resolveTargetKind(maskGuid)));
            }
        }
        return records;
    }

    /**
     * Best-effort display-name, ID, and target-kind index across drawables (ArtMesh), ArtPaths,
     * Parts, Aliases, and the legacy mesh snapshot join; each branch fails closed independently so
     * an unavailable surface (such as Aliases on Cubism 5.0–5.2) never blocks other targets.
     */
    private MeshIndex nameIndex() {
        final Map<String, String> namesByGuid = new LinkedHashMap<>();
        final Map<String, String> idsByGuid = new LinkedHashMap<>();
        final Map<String, ClipMaskTargetKind> kindsByGuid = new LinkedHashMap<>();
        final Set<String> meshIds = new HashSet<>();
        final dev.turboism.sdk.cubism.model.CubismModel model = activeModelOrNull();
        if (model != null) {
            indexDrawables(model, namesByGuid, idsByGuid, kindsByGuid);
            indexArtPaths(model, namesByGuid, idsByGuid, kindsByGuid);
            indexParts(model, namesByGuid, idsByGuid, kindsByGuid);
            indexAliases(model, namesByGuid, idsByGuid, kindsByGuid);
        }
        indexMeshes(namesByGuid, meshIds, kindsByGuid);
        return new MeshIndex(namesByGuid, idsByGuid, kindsByGuid, meshIds);
    }

    private dev.turboism.sdk.cubism.model.CubismModel activeModelOrNull() {
        try {
            return modelAccess.active();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void indexDrawables(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final Map<String, String> namesByGuid,
            final Map<String, String> idsByGuid,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        try {
            final List<Drawable> drawables = model.drawables().all();
            for (Drawable drawable : drawables) {
                indexEntry(
                        drawable::guid,
                        drawable::name,
                        () -> drawable.id() == null ? "" : drawable.id().value(),
                        ClipMaskTargetKind.ART_MESH,
                        namesByGuid,
                        idsByGuid,
                        kindsByGuid);
            }
        } catch (RuntimeException unavailable) {
            // drawables read unavailable -> continue with remaining target kinds and mesh join fallback
        }
    }

    private void indexArtPaths(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final Map<String, String> namesByGuid,
            final Map<String, String> idsByGuid,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        try {
            final List<ArtPath> artPaths = model.artPaths().all();
            for (ArtPath artPath : artPaths) {
                indexEntry(
                        artPath::guid,
                        artPath::name,
                        () -> artPath.id() == null ? "" : artPath.id().value(),
                        ClipMaskTargetKind.ART_PATH,
                        namesByGuid,
                        idsByGuid,
                        kindsByGuid);
            }
        } catch (RuntimeException unavailable) {
            // artPaths read unavailable -> continue with remaining target kinds
        }
    }

    private void indexParts(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final Map<String, String> namesByGuid,
            final Map<String, String> idsByGuid,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        try {
            final List<Part> parts = model.parts().all();
            for (Part part : parts) {
                indexEntry(
                        part::guid,
                        part::name,
                        () -> part.id() == null ? "" : part.id().value(),
                        ClipMaskTargetKind.PART,
                        namesByGuid,
                        idsByGuid,
                        kindsByGuid);
            }
        } catch (RuntimeException unavailable) {
            // parts read unavailable -> continue with remaining target kinds
        }
    }

    private void indexAliases(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final Map<String, String> namesByGuid,
            final Map<String, String> idsByGuid,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        try {
            final List<Alias> aliases = model.aliases().all();
            for (Alias alias : aliases) {
                indexEntry(
                        alias::guid,
                        alias::name,
                        () -> alias.id() == null ? "" : alias.id().value(),
                        ClipMaskTargetKind.ALIAS,
                        namesByGuid,
                        idsByGuid,
                        kindsByGuid);
            }
        } catch (RuntimeException unavailable) {
            // aliases read unavailable (e.g. Cubism 5.0-5.2) -> degrade safely
        }
    }

    private static void indexEntry(
            final Supplier<String> guidSupplier,
            final Supplier<String> nameSupplier,
            final Supplier<String> idSupplier,
            final ClipMaskTargetKind targetKind,
            final Map<String, String> namesByGuid,
            final Map<String, String> idsByGuid,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        final String guid;
        try {
            guid = guidSupplier.get();
        } catch (RuntimeException unavailable) {
            return;
        }
        if (guid == null || guid.isBlank()) {
            return;
        }
        kindsByGuid.putIfAbsent(guid, targetKind);
        String name;
        try {
            name = nameSupplier.get();
        } catch (RuntimeException unavailable) {
            name = "";
        }
        if (name != null && !name.isBlank()) {
            namesByGuid.putIfAbsent(guid, name);
        }
        String id;
        try {
            id = idSupplier.get();
        } catch (RuntimeException unavailable) {
            id = "";
        }
        if (id != null && !id.isBlank()) {
            idsByGuid.putIfAbsent(guid, id);
        }
    }

    private void indexMeshes(
            final Map<String, String> namesByGuid,
            final Set<String> meshIds,
            final Map<String, ClipMaskTargetKind> kindsByGuid) {
        try {
            final List<ArtMeshSnapshot> meshes = readService.meshes();
            if (meshes != null) {
                for (ArtMeshSnapshot mesh : meshes) {
                    if (mesh != null && mesh.id() != null && !mesh.id().isBlank()) {
                        namesByGuid.putIfAbsent(mesh.id(), mesh.name() == null ? "" : mesh.name());
                        kindsByGuid.putIfAbsent(mesh.id(), ClipMaskTargetKind.ART_MESH);
                        meshIds.add(mesh.id());
                    }
                }
            }
        } catch (RuntimeException unavailable) {
            // mesh read unavailable -> short-GUID fallback, matching legacy behavior
        }
    }

    /** Package-private dedup carrier: first-seen {@link ClipMaskRecord} per stable GUID. */
    record InternalClipMaskRecord(String guid, ClipMaskRecord record) {}

    private static final class MeshIndex {
        private final Map<String, String> namesByGuid;
        private final Map<String, String> idsByGuid;
        private final Map<String, ClipMaskTargetKind> kindsByGuid;
        private final Set<String> meshIds;

        MeshIndex(
                final Map<String, String> namesByGuid,
                final Map<String, String> idsByGuid,
                final Map<String, ClipMaskTargetKind> kindsByGuid,
                final Set<String> meshIds) {
            this.namesByGuid = namesByGuid;
            this.idsByGuid = idsByGuid;
            this.kindsByGuid = kindsByGuid;
            this.meshIds = meshIds;
        }

        /**
         * Real object id from the model index, then the legacy unit path (id==guid when the
         * guid is a joined mesh id), then empty.
         */
        String resolveId(final String guid) {
            final String objectId = idsByGuid.get(guid);
            if (objectId != null && !objectId.isBlank()) {
                return objectId;
            }
            return meshIds.contains(guid) ? guid : "";
        }

        String resolveDisplayName(final String guid) {
            final String name = namesByGuid.get(guid);
            if (name != null && !name.isBlank()) {
                return name;
            }
            return guid.length() <= 8 ? guid : guid.substring(0, 8);
        }

        ClipMaskTargetKind resolveTargetKind(final String guid) {
            return kindsByGuid.getOrDefault(guid, ClipMaskTargetKind.ART_MESH);
        }
    }
}
