package dev.turboism.plugin.clipmaskviewer.domain;

import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only data state of the viewer window. It collects the records from the SDK service and
 * builds the index, the reverse index, and the duplicate buckets.
 *
 * <p>The expensive service read and index computation produce an immutable {@link Snapshot}
 * first, and the window applies a finished snapshot atomically on the EDT only, so the analysis
 * of a large model never blocks Swing.</p>
 */
public final class ClipMaskViewerState {

    private List<ClipMaskRecord> records = Collections.emptyList();
    private Map<String, ClipMaskRecord> byGuid = Collections.emptyMap();
    private Map<String, List<ClipMaskRecord>> maskUsers = Collections.emptyMap();
    private Map<String, List<ClipMaskRecord>> dupeBuckets = Collections.emptyMap();
    private ClipMaskAnalyzer.NormalizationPlan normalizationPlan = ClipMaskAnalyzer.NormalizationPlan.empty();
    private List<ClipMaskRecord> relatedRecords = Collections.emptyList();
    private int countWithMasks;
    private int countUniqueMasks;
    private int countOrderConflicts;

    /**
     * @return every clip-mask record collected by the last refresh, in the order the service
     *     returned them. The list is empty before a refresh or after {@link #clear} and is never
     *     {@code null}
     */
    public List<ClipMaskRecord> records() {
        return records;
    }

    /** @return the record index keyed by GUID. */
    public Map<String, ClipMaskRecord> byGuid() {
        return byGuid;
    }

    /** @return the reverse index from a mask GUID to the records that use it. */
    public Map<String, List<ClipMaskRecord>> maskUsers() {
        return maskUsers;
    }

    /** @return the suspected duplicate buckets grouped by unordered mask set. */
    public Map<String, List<ClipMaskRecord>> dupeBuckets() {
        return dupeBuckets;
    }

    /** Empty state for an unavailable service, which the window applies after a failed result. */
    public void clear() {
        apply(Snapshot.empty());
    }

    /**
     * Re-reads the SDK service and rebuilds every index. It is kept mainly for pure logic tests and non-Swing consumers.
     *
     * @param service the service
     */
    public void refreshData(final CubismClipMaskService service) {
        apply(load(service));
    }

    /**
     * Reads the SDK service and fully analyzes one immutable snapshot. The method holds and
     * modifies no Swing component, so it runs on the plugin task thread, and the service
     * implementation owns its host read boundary.
     *
     * @param service the service
     * @return the load
     */
    public static Snapshot load(final CubismClipMaskService service) {
        final List<ClipMaskRecord> collected = service.collectClipMaskRecords();
        return analyze(collected);
    }

    /**
     * Analyzes immutable records already detached from the host, so it runs safely on the plugin task thread.
     *
     * @param collected the collected
     * @return the analyze
     */
    public static Snapshot analyze(final List<ClipMaskRecord> collected) {
        final List<ClipMaskRecord> records = collected == null ? List.of() : List.copyOf(collected);
        final Map<String, ClipMaskRecord> byGuid = ClipMaskAnalyzer.indexByGuid(records);
        final Map<String, List<ClipMaskRecord>> maskUsers = ClipMaskAnalyzer.buildMaskUsers(records);
        final Map<String, List<ClipMaskRecord>> dupeBuckets = ClipMaskAnalyzer.groupByUnorderedMaskSet(records);
        final List<ClipMaskRecord> related = new ArrayList<>();
        int withMasks = 0;
        for (ClipMaskRecord record : records) {
            if (record == null) {
                continue;
            }
            if (record.hasMasks()) {
                withMasks++;
            }
            if (record.hasMasks() || maskUsers.containsKey(record.guid())) {
                related.add(record);
            }
        }
        return new Snapshot(
                records,
                byGuid,
                maskUsers,
                dupeBuckets,
                related,
                withMasks,
                ClipMaskAnalyzer.countUniqueMasks(records),
                countOrderConflicts(dupeBuckets));
    }

    /**
     * Atomically replaces every derived datum the window consumes. The window must call it on the EDT.
     *
     * @param snapshot the snapshot
     */
    public void apply(final Snapshot snapshot) {
        final Snapshot value = java.util.Objects.requireNonNull(snapshot, "snapshot");
        records = value.records();
        byGuid = value.byGuid();
        maskUsers = value.maskUsers();
        dupeBuckets = value.dupeBuckets();
        normalizationPlan = value.normalizationPlan();
        relatedRecords = value.relatedRecords();
        countWithMasks = value.countWithMasks();
        countUniqueMasks = value.countUniqueMasks();
        countOrderConflicts = value.countOrderConflicts();
    }

    /**
     * Keeps only the nodes that take part in a mask relation, either as a mask or as a masked node.
     *
     * @return the filter related
     */
    public List<ClipMaskRecord> filterRelated() {
        return relatedRecords;
    }

    /**
     * Returns records whose {@link ClipMaskTargetKind} is contained in {@code allowedKinds}.
     * When {@code allowedKinds} is {@code null}, all records are returned.
     *
     * @param allowedKinds the allowed target kinds, or {@code null} for all
     * @return matching records in their original order
     */
    public List<ClipMaskRecord> filterByTargetKinds(final Set<ClipMaskTargetKind> allowedKinds) {
        if (allowedKinds == null) {
            return records;
        }
        if (allowedKinds.isEmpty()) {
            return List.of();
        }
        final List<ClipMaskRecord> filtered = new ArrayList<>();
        for (ClipMaskRecord record : records) {
            if (record != null && allowedKinds.contains(record.targetKind())) {
                filtered.add(record);
            }
        }
        return List.copyOf(filtered);
    }

    /**
     * Number of ArtMeshes that hold a clip-mask reference.
     *
     * @return the count with masks
     */
    public int countWithMasks() {
        return countWithMasks;
    }

    /**
     * Number of distinct masking ArtMeshes.
     *
     * @return the count unique masks
     */
    public int countUniqueMasks() {
        return countUniqueMasks;
    }

    /**
     * Number of suspected duplicates whose mask set agrees but whose order differs.
     *
     * @return the count order conflicts
     */
    public int countOrderConflicts() {
        return countOrderConflicts;
    }

    /**
     * Detailed list of duplicate buckets whose members disagree on mask order.
     *
     * @return immutable list of order-conflict groups
     */
    public List<ClipMaskAnalyzer.OrderConflictGroup> orderConflictGroups() {
        return normalizationPlan.conflictGroups();
    }

    /**
     * Normalization plan unifying every order-conflict group to its canonical mask order.
     *
     * @return the normalization plan
     */
    public ClipMaskAnalyzer.NormalizationPlan normalizationPlan() {
        return normalizationPlan;
    }

    private static int countOrderConflicts(final Map<String, List<ClipMaskRecord>> duplicateBuckets) {
        return ClipMaskAnalyzer.buildNormalizationPlan(duplicateBuckets).affectedCount();
    }

    /**
     * Complete immutable viewer data that crosses a thread boundary safely.
     *
     * @param records the records
     * @param byGuid the by guid
     * @param maskUsers the mask users
     * @param dupeBuckets the dupe buckets
     * @param relatedRecords the related records
     * @param countWithMasks the count with masks
     * @param countUniqueMasks the count unique masks
     * @param countOrderConflicts the count order conflicts
     */
    public record Snapshot(
            List<ClipMaskRecord> records,
            Map<String, ClipMaskRecord> byGuid,
            Map<String, List<ClipMaskRecord>> maskUsers,
            Map<String, List<ClipMaskRecord>> dupeBuckets,
            List<ClipMaskRecord> relatedRecords,
            int countWithMasks,
            int countUniqueMasks,
            int countOrderConflicts) {
        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param records the records
         * @param byGuid the by guid
         * @param maskUsers the mask users
         * @param dupeBuckets the dupe buckets
         * @param relatedRecords the related records
         * @param countWithMasks the count with masks
         * @param countUniqueMasks the count unique masks
         * @param countOrderConflicts the count order conflicts
         */
        public Snapshot {
            records = List.copyOf(records);
            byGuid = Collections.unmodifiableMap(new LinkedHashMap<>(byGuid));
            maskUsers = immutableLists(maskUsers);
            dupeBuckets = immutableLists(dupeBuckets);
            relatedRecords = List.copyOf(relatedRecords);
            if (countWithMasks < 0 || countUniqueMasks < 0 || countOrderConflicts < 0) {
                throw new IllegalArgumentException("clip-mask counts must not be negative");
            }
        }

        /** @return an immutable snapshot with no clip-mask records or derived relationships */
        public static Snapshot empty() {
            return new Snapshot(List.of(), Map.of(), Map.of(), Map.of(), List.of(), 0, 0, 0);
        }

        /** @return all order-conflict groups derived from {@link #dupeBuckets()} */
        public List<ClipMaskAnalyzer.OrderConflictGroup> orderConflictGroups() {
            return ClipMaskAnalyzer.findOrderConflictGroups(dupeBuckets);
        }

        /** @return the order-normalization plan derived from {@link #dupeBuckets()} */
        public ClipMaskAnalyzer.NormalizationPlan normalizationPlan() {
            return ClipMaskAnalyzer.buildNormalizationPlan(dupeBuckets);
        }

        private static Map<String, List<ClipMaskRecord>> immutableLists(
                final Map<String, List<ClipMaskRecord>> source) {
            final Map<String, List<ClipMaskRecord>> copy = new LinkedHashMap<>();
            source.forEach((key, value) -> copy.put(key, List.copyOf(value)));
            return Collections.unmodifiableMap(copy);
        }
    }
}
