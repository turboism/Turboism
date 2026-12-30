package dev.turboism.plugin.psdclipmaskimport.ui;

import dev.turboism.plugin.psdclipmaskimport.model.PsdClipMaskPlan;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.*;

/** Preserves PSD layer order and folder paths even for relationships without an ArtMesh binding. */
public final class PsdRelationshipRows {
    private static final String PATH = " / ", ARROW = "  →  ", MISSING = "—", NOTE = "     ·  ";
    private static final String OVERWRITE = "psd.clip-mask-import.sources.overwrite";
    private static final String INVERTED = "psd.clip-mask-import.preview.inverted";
    private static final String NORMAL = "psd.clip-mask-import.preview.not-inverted";
    private static final String UNBOUND = "psd.clip-mask-import.skip.target-unresolved";

    /**
     * One displayable PSD clipping relationship row.
     *
     * @param ref source document and layer reference
     * @param target formatted target layer path
     * @param base formatted base layer path
     * @param targets target ArtMesh identifiers
     * @param bases base ArtMesh identifiers
     */
    public record Row(
            PsdClipMaskPlan.SourceRef ref, String target, String base, List<ArtMeshId> targets, List<ArtMeshId> bases) {
        /**
         * Formats the target-to-base relationship label.
         *
         * @return formatted relationship string
         */
        public String relation() {
            return target + ARROW + base;
        }

        /**
         * Formats the full row text including any conflict or skip notes.
         *
         * @param notes localized notes keyed by source reference
         * @param i18n localization bundle
         * @return formatted row display string
         */
        public String display(Map<PsdClipMaskPlan.SourceRef, Set<String>> notes, PluginLocalization i18n) {
            return relation() + detail(notes, i18n);
        }

        String detail(Map<PsdClipMaskPlan.SourceRef, Set<String>> notes, PluginLocalization i18n) {
            var details = notes.getOrDefault(ref, Set.of());
            if (targets.isEmpty()) return NOTE + i18n.text(UNBOUND);
            return details.isEmpty() ? "" : NOTE + String.join(NOTE, details);
        }
    }

    private PsdRelationshipRows() {}

    /**
     * Builds display rows for every clipping layer in {@code document}.
     *
     * @param document PSD document snapshot
     * @return ordered list of relationship rows
     */
    public static List<Row> rows(PsdClipMaskDocumentSnapshot document) {
        var paths = new LinkedHashMap<String, String>();
        var bindings = new HashMap<String, List<ArtMeshId>>();
        var clipped = new ArrayList<PsdLayerSnapshot>();
        index(document.layers(), new ArrayDeque<>(), paths, bindings, clipped);
        return clipped.stream()
                .map(layer -> new Row(
                        new PsdClipMaskPlan.SourceRef(document.documentId(), layer.layerId()),
                        paths.get(layer.layerId()),
                        layer.clippingBaseLayerId().map(paths::get).orElse(MISSING),
                        layer.artMeshIds(),
                        layer.clippingBaseLayerId().map(bindings::get).orElse(List.of())))
                .toList();
    }

    private static void index(
            List<PsdLayerSnapshot> layers,
            Deque<String> path,
            Map<String, String> paths,
            Map<String, List<ArtMeshId>> bindings,
            List<PsdLayerSnapshot> clipped) {
        for (var layer : layers) {
            path.addLast(layer.name());
            paths.put(layer.layerId(), String.join(PATH, path));
            bindings.put(layer.layerId(), layer.artMeshIds());
            if (layer.clipping()) clipped.add(layer);
            index(layer.children(), path, paths, bindings, clipped);
            path.removeLast();
        }
    }

    /**
     * Builds localized conflict and skip note sets keyed by source layer reference.
     *
     * @param plan computed clip-mask plan
     * @param i18n localization bundle
     * @return map from source reference to localized notes
     */
    public static Map<PsdClipMaskPlan.SourceRef, Set<String>> notes(PsdClipMaskPlan plan, PluginLocalization i18n) {
        var result = new HashMap<PsdClipMaskPlan.SourceRef, Set<String>>();
        for (var conflict : plan.conflicts()) {
            var message = i18n.format(
                    OVERWRITE,
                    conflict.targetArtMeshId().value(),
                    PsdClipMaskPlan.formatIds(conflict.existingMaskArtMeshIds()),
                    i18n.text(conflict.existingInverted() ? INVERTED : NORMAL),
                    PsdClipMaskPlan.formatIds(conflict.plannedMaskArtMeshIds()));
            for (var ref : conflict.sourceLayers())
                result.computeIfAbsent(ref, key -> new LinkedHashSet<>()).add(message);
        }
        for (var skip : plan.skips()) {
            var reason = i18n.text(PsdClipMaskPlan.skipReasonKey(skip.reason()));
            for (var ref : skip.sourceLayers())
                result.computeIfAbsent(ref, key -> new LinkedHashSet<>()).add(reason);
        }
        return result;
    }
}
