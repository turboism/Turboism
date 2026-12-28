package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import java.util.*;
import java.util.function.Supplier;

/** Exact live observation of a retained source/stored snapshot, not write admission or parent evaluation. */
public final class McpStoredSnapshotVerification {
    /**
     * Handles verify.
     *
     * @param entry entry
     * @param initial initial
     * @param context context
     */
    public static void verify(
            McpAuthoringSnapshotStore.Entry entry,
            McpStoredAuthoringDomain.Context initial,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        verify(entry, initial, context, false);
    }

    /**
     * Handles verify.
     *
     * @param entry entry
     * @param initial initial
     * @param context context
     * @param allowHistoryAdvance allow history advance
     */
    public static void verify(
            McpAuthoringSnapshotStore.Entry entry,
            McpStoredAuthoringDomain.Context initial,
            Supplier<McpStoredAuthoringDomain.Context> context,
            boolean allowHistoryAdvance) {
        var now = context.get();
        if (!matchesBinding(initial.binding(), now.binding(), allowHistoryAdvance)
                || (!allowHistoryAdvance && !entry.binding().equals(now.binding()))) throw new McpDomainSupport.Stale();
        Object actual;
        String source;
        String id;
        Optional<PartId> part;
        Optional<DeformerId> parent;
        if (entry.kind().equals("art_mesh")) {
            var mesh = now.model().drawables().find(new ArtMeshId(entry.objectId()));
            var s = mesh.authoringSnapshot();
            actual = s;
            source = s.sourceGuid();
            id = s.artMeshId().value();
            part = mesh.parentPartId();
            parent = mesh.parentDeformerId();
        } else if (entry.kind().equals("glue")) {
            var glue = now.model().glues().find(new GlueId(entry.objectId()));
            var s = glue.authoringSnapshot();
            actual = s;
            source = s.sourceGuid();
            id = s.glueId().value();
            part = Optional.empty();
            parent = Optional.empty();
        } else if (entry.kind().equals("part")) {
            var partObj = now.model().parts().find(new PartId(entry.objectId()));
            var s = partObj.authoringSnapshot();
            actual = s;
            source = s.sourceGuid();
            id = s.partId().value();
            part = partObj.parentId();
            parent = Optional.empty();
        } else if (entry.kind().equals("alias")) {
            var aliasObj = now.model().aliases().find(new AliasId(entry.objectId()));
            var s = aliasObj.authoringSnapshot();
            actual = s;
            source = s.sourceGuid();
            id = s.aliasId().value();
            part = aliasObj.parentPartId();
            parent = Optional.empty();
        } else {
            var deformer = now.model().deformers().find(new DeformerId(entry.objectId()));
            if (entry.kind().equals("warp_deformer") && deformer instanceof WarpDeformer warp) {
                var s = warp.authoringSnapshot();
                actual = s;
                source = s.sourceGuid();
                id = s.deformerId().value();
            } else if (entry.kind().equals("rotation_deformer") && deformer instanceof RotationDeformer rotation) {
                var s = rotation.authoringSnapshot();
                actual = s;
                source = s.sourceGuid();
                id = s.deformerId().value();
            } else throw new McpDomainSupport.Stale();
            part = deformer.parentPartId();
            parent = deformer.parentDeformerId();
        }
        if (!entry.kind().equals("glue")) {
            verifyParentSpace(
                    entry,
                    part.map(PartId::value).orElse(null),
                    parent.map(DeformerId::value).orElse(null));
        }
        if (!entry.nativeSnapshot().equals(actual)
                || !entry.sourceGuid().equals(source)
                || !entry.objectId().equals(id)
                || !matchesBinding(initial.binding(), context.get().binding(), allowHistoryAdvance))
            throw new McpDomainSupport.Stale();
    }

    /**
     * Handles parent space.
     *
     * @param entry entry
     * @return result of parent space
     */
    public static Map<String, Object> parentSpace(McpAuthoringSnapshotStore.Entry entry) {
        return entry.rows().stream()
                .filter(r -> "parent_space".equals(r.get("kind")))
                .findFirst()
                .orElseThrow(McpDomainSupport.Stale::new);
    }

    /**
     * Handles verify parent space.
     *
     * @param entry entry
     * @param parentPartId parent part id
     * @param parentDeformerId parent deformer id
     */
    public static void verifyParentSpace(
            McpAuthoringSnapshotStore.Entry entry, Object parentPartId, Object parentDeformerId) {
        var row = parentSpace(entry);
        if (!Objects.equals(row.get("parentPartId"), parentPartId)
                || !Objects.equals(row.get("parentDeformerId"), parentDeformerId)) throw new McpDomainSupport.Stale();
    }

    private static boolean matchesBinding(
            Map<String, Object> expected, Map<String, Object> actual, boolean allowHistoryAdvance) {
        return allowHistoryAdvance ? McpDomainSupport.sameScope(expected, actual) : expected.equals(actual);
    }
}
