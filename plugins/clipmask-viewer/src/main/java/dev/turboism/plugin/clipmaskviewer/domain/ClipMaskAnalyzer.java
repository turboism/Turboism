package dev.turboism.plugin.clipmaskviewer.domain;

import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure logic layer for clip-mask duplicate detection and grouping, with no Swing dependency.
 *
 * <p>It consumes only the SDK {@link ClipMaskRecord} snapshot and computes the statistics, the
 * indexes, and the duplicate buckets.</p>
 */
public final class ClipMaskAnalyzer {

    private ClipMaskAnalyzer() {}

    /**
     * Fast index keyed by GUID, which keeps the first-seen order.
     *
     * @param records the records
     * @return the index by guid
     */
    public static Map<String, ClipMaskRecord> indexByGuid(final List<ClipMaskRecord> records) {
        final Map<String, ClipMaskRecord> map = new LinkedHashMap<>();
        if (records == null) {
            return map;
        }
        for (ClipMaskRecord record : records) {
            if (record != null) {
                map.put(record.guid(), record);
            }
        }
        return map;
    }

    /**
     * Counts the distinct masking ArtMeshes, which is the number of unique GUIDs used as a mask.
     *
     * @param records the records
     * @return the count unique masks
     */
    public static int countUniqueMasks(final List<ClipMaskRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        final Set<String> set = new HashSet<>();
        for (ClipMaskRecord record : records) {
            if (record != null) {
                set.addAll(record.orderedMaskGuids());
            }
        }
        return set.size();
    }

    /**
     * Reverse index from a mask GUID to the ArtMeshes that use it, in the original record order.
     *
     * @param records the records
     * @return the built mask users
     */
    public static Map<String, List<ClipMaskRecord>> buildMaskUsers(final List<ClipMaskRecord> records) {
        final Map<String, List<ClipMaskRecord>> out = new LinkedHashMap<>();
        if (records == null) {
            return out;
        }
        for (ClipMaskRecord user : records) {
            if (user == null) {
                continue;
            }
            for (String maskGuid : user.orderedMaskGuids()) {
                out.computeIfAbsent(maskGuid, key -> new ArrayList<>()).add(user);
            }
        }
        return out;
    }

    /**
     * Computes the duplicate buckets of unordered mask combinations, so ArtMeshes with the same
     * mask set in a different original order land in one bucket.
     *
     * @return key = the sorted GUID list joined with ";" plus the inverted flag; value = the users
     *     that hit that key, where a size of 2 or more counts as a suspected duplicate
     * @param records the records
     */
    public static Map<String, List<ClipMaskRecord>> groupByUnorderedMaskSet(final List<ClipMaskRecord> records) {
        final Map<String, List<ClipMaskRecord>> groups = new LinkedHashMap<>();
        if (records == null) {
            return groups;
        }
        for (ClipMaskRecord record : records) {
            if (record == null || record.orderedMaskGuids().isEmpty()) {
                continue;
            }
            final List<String> sorted = new ArrayList<>(record.orderedMaskGuids());
            Collections.sort(sorted);
            final String key = (record.inverted() ? "INV|" : "NOR|") + String.join(";", sorted);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(record);
        }
        final Map<String, List<ClipMaskRecord>> dupes = new LinkedHashMap<>();
        for (Map.Entry<String, List<ClipMaskRecord>> entry : groups.entrySet()) {
            if (entry.getValue().size() >= 2) {
                dupes.put(entry.getKey(), entry.getValue());
            }
        }
        return dupes;
    }

    /**
     * Counts the users whose mask set agrees but whose order differs, for the window header hint.
     *
     * @param records the records
     * @return the count order conflicts
     */
    public static int countOrderConflicts(final List<ClipMaskRecord> records) {
        return buildNormalizationPlan(records).affectedCount();
    }

    /**
     * Finds all suspected duplicate buckets that contain at least one ArtMesh whose mask order
     * differs from the bucket's canonical order (the first member's {@code orderedMaskGuids}).
     *
     * @param records the clip-mask records
     * @return immutable list of order-conflict groups in first-seen bucket order
     */
    public static List<OrderConflictGroup> findOrderConflictGroups(final List<ClipMaskRecord> records) {
        return findOrderConflictGroups(groupByUnorderedMaskSet(records));
    }

    /**
     * Finds all order-conflict groups from precomputed duplicate buckets.
     *
     * @param duplicateBuckets buckets produced by {@link #groupByUnorderedMaskSet(List)}
     * @return immutable list of order-conflict groups in bucket iteration order
     */
    public static List<OrderConflictGroup> findOrderConflictGroups(
            final Map<String, List<ClipMaskRecord>> duplicateBuckets) {
        if (duplicateBuckets == null || duplicateBuckets.isEmpty()) {
            return List.of();
        }
        final List<OrderConflictGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<ClipMaskRecord>> entry : duplicateBuckets.entrySet()) {
            final List<ClipMaskRecord> bucket = entry.getValue();
            if (bucket == null || bucket.size() < 2) {
                continue;
            }
            final ClipMaskRecord anchor = bucket.get(0);
            final List<String> canonical = anchor.orderedMaskGuids();
            final List<ClipMaskRecord> conflicting = new ArrayList<>();
            for (int index = 1; index < bucket.size(); index++) {
                final ClipMaskRecord member = bucket.get(index);
                if (!member.orderedMaskGuids().equals(canonical)) {
                    conflicting.add(member);
                }
            }
            if (!conflicting.isEmpty()) {
                groups.add(new OrderConflictGroup(entry.getKey(), anchor.inverted(), canonical, bucket, conflicting));
            }
        }
        return List.copyOf(groups);
    }

    /**
     * Builds an immutable order-normalization plan for all order-conflicting ArtMeshes.
     *
     * @param records the clip-mask records
     * @return the normalization plan
     */
    public static NormalizationPlan buildNormalizationPlan(final List<ClipMaskRecord> records) {
        return buildNormalizationPlan(groupByUnorderedMaskSet(records));
    }

    /**
     * Builds an immutable order-normalization plan from precomputed duplicate buckets.
     *
     * @param duplicateBuckets buckets produced by {@link #groupByUnorderedMaskSet(List)}
     * @return the normalization plan
     */
    public static NormalizationPlan buildNormalizationPlan(final Map<String, List<ClipMaskRecord>> duplicateBuckets) {
        final List<OrderConflictGroup> conflictGroups = findOrderConflictGroups(duplicateBuckets);
        if (conflictGroups.isEmpty()) {
            return NormalizationPlan.empty();
        }
        final List<NormalizationEntry> entries = new ArrayList<>();
        for (OrderConflictGroup group : conflictGroups) {
            for (ClipMaskRecord target : group.conflictingMembers()) {
                entries.add(new NormalizationEntry(target, group.canonicalMaskGuids()));
            }
        }
        return new NormalizationPlan(conflictGroups, entries);
    }

    /**
     * One unordered mask-set bucket whose members disagree on mask order.
     *
     * @param bucketKey key from {@link #groupByUnorderedMaskSet(List)}
     * @param inverted whether all members in this bucket use inverted masks
     * @param canonicalMaskGuids canonical mask GUID order chosen from the bucket's anchor record
     * @param members all ArtMeshes sharing this unordered mask set (size &gt;= 2)
     * @param conflictingMembers only the members whose current order differs from {@code canonicalMaskGuids}
     */
    public record OrderConflictGroup(
            String bucketKey,
            boolean inverted,
            List<String> canonicalMaskGuids,
            List<ClipMaskRecord> members,
            List<ClipMaskRecord> conflictingMembers) {
        /**
         * Creates a validated {@code OrderConflictGroup}.
         *
         * @param bucketKey key from {@link #groupByUnorderedMaskSet(List)}
         * @param inverted whether all members in this bucket use inverted masks
         * @param canonicalMaskGuids canonical mask GUID order chosen from the bucket's anchor
         * @param members all ArtMeshes sharing this unordered mask set
         * @param conflictingMembers only the members whose order differs from canonical
         */
        public OrderConflictGroup {
            bucketKey = Objects.requireNonNull(bucketKey, "bucketKey");
            canonicalMaskGuids = List.copyOf(Objects.requireNonNull(canonicalMaskGuids, "canonicalMaskGuids"));
            members = List.copyOf(Objects.requireNonNull(members, "members"));
            conflictingMembers = List.copyOf(Objects.requireNonNull(conflictingMembers, "conflictingMembers"));
        }
    }

    /**
     * One ArtMesh update required to align its mask order with its conflict bucket's canonical order.
     *
     * @param target the ArtMesh record to update
     * @param canonicalMaskGuids the target canonical mask GUID order
     */
    public record NormalizationEntry(ClipMaskRecord target, List<String> canonicalMaskGuids) {
        /**
         * Creates a validated {@code NormalizationEntry}.
         *
         * @param target the ArtMesh record to update
         * @param canonicalMaskGuids the target canonical mask GUID order
         */
        public NormalizationEntry {
            target = Objects.requireNonNull(target, "target");
            canonicalMaskGuids = List.copyOf(Objects.requireNonNull(canonicalMaskGuids, "canonicalMaskGuids"));
        }
    }

    /**
     * Complete immutable plan describing all order-conflict groups and the ArtMesh updates needed
     * to unify them.
     *
     * @param conflictGroups all buckets with order conflicts
     * @param entries all ArtMesh updates required to eliminate order conflicts
     */
    public record NormalizationPlan(List<OrderConflictGroup> conflictGroups, List<NormalizationEntry> entries) {
        /**
         * Creates a validated {@code NormalizationPlan}.
         *
         * @param conflictGroups all buckets with order conflicts
         * @param entries all ArtMesh updates required to eliminate order conflicts
         */
        public NormalizationPlan {
            conflictGroups = List.copyOf(Objects.requireNonNull(conflictGroups, "conflictGroups"));
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }

        /** @return an empty normalization plan with no conflicts or updates */
        public static NormalizationPlan empty() {
            return new NormalizationPlan(List.of(), List.of());
        }

        /** @return {@code true} when no ArtMeshes require normalization */
        public boolean isEmpty() {
            return entries.isEmpty();
        }

        /** @return number of ArtMeshes whose mask order will be updated */
        public int affectedCount() {
            return entries.size();
        }

        /**
         * @return all distinct ArtMesh records participating in any order-conflict group, in
         *     first-seen order
         */
        public List<ClipMaskRecord> allConflictMembers() {
            if (conflictGroups.isEmpty()) {
                return List.of();
            }
            final Map<String, ClipMaskRecord> distinct = new LinkedHashMap<>();
            for (OrderConflictGroup group : conflictGroups) {
                for (ClipMaskRecord member : group.members()) {
                    distinct.putIfAbsent(member.guid(), member);
                }
            }
            return List.copyOf(distinct.values());
        }

        /**
         * @return distinct GUIDs of all ArtMeshes participating in any order-conflict group
         */
        public Set<String> allConflictMemberGuids() {
            if (conflictGroups.isEmpty()) {
                return Set.of();
            }
            final Set<String> guids = new LinkedHashSet<>();
            for (OrderConflictGroup group : conflictGroups) {
                for (ClipMaskRecord member : group.members()) {
                    guids.add(member.guid());
                }
            }
            return Set.copyOf(guids);
        }
    }
}
