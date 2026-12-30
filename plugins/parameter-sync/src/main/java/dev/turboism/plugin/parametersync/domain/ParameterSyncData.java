package dev.turboism.plugin.parametersync.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Serializable snapshot of parameter synchronization configuration for a model.
 *
 * @param version the schema version
 * @param modelGuid the model guid
 * @param globalEnabled whether global synchronization is enabled
 * @param rules the ordered synchronization groups
 * @param savedAt the ISO-8601 save timestamp
 */
public record ParameterSyncData(
        int version, String modelGuid, boolean globalEnabled, List<SyncRule> rules, String savedAt) {

    /** Current schema version (v5: multi-group named rules with member-level mapping modes). */
    public static final int CURRENT_VERSION = 5;

    private static final String MIGRATED_DEFAULT_ID = "default";

    /**
     * Creates a new {@code ParameterSyncData} instance.
     *
     * @param version the schema version
     * @param modelGuid the model guid
     * @param globalEnabled whether global synchronization is enabled
     * @param rules the ordered synchronization groups
     * @param savedAt the ISO-8601 save timestamp
     */
    public ParameterSyncData {
        modelGuid = Objects.requireNonNull(modelGuid, "modelGuid").strip();
        if (modelGuid.isEmpty()) {
            throw new IllegalArgumentException("modelGuid must not be blank");
        }
        rules = List.copyOf(rules != null ? rules : List.of());
        savedAt = savedAt == null || savedAt.isBlank() ? Instant.now().toString() : savedAt;
    }

    /**
     * Creates enabled synchronization settings with no configured rules.
     *
     * @param modelGuid the model guid
     * @return the empty configuration snapshot
     */
    public static ParameterSyncData empty(final String modelGuid) {
        return new ParameterSyncData(
                CURRENT_VERSION, modelGuid, true, List.of(), Instant.now().toString());
    }

    /**
     * Creates a timestamped v5 snapshot of the supplied model rules.
     *
     * @param modelGuid the model guid
     * @param globalEnabled whether global synchronization is enabled
     * @param rules the ordered synchronization rules
     * @return the resulting parameter sync data
     */
    public static ParameterSyncData ofRules(
            final String modelGuid, final boolean globalEnabled, final List<SyncRule> rules) {
        return new ParameterSyncData(
                CURRENT_VERSION,
                modelGuid,
                globalEnabled,
                rules != null ? rules : List.of(),
                Instant.now().toString());
    }

    /**
     * Creates a timestamped v5 snapshot from a flat set of synchronized parameter IDs.
     *
     * @param modelGuid the model guid
     * @param globalEnabled whether global synchronization is enabled
     * @param synchronizedIds the synchronized parameter IDs
     * @return the resulting parameter sync data
     */
    public static ParameterSyncData of(
            final String modelGuid, final boolean globalEnabled, final Set<String> synchronizedIds) {
        final List<SyncGroupMember> members = new ArrayList<>();
        if (synchronizedIds != null) {
            for (final String id : synchronizedIds) {
                if (id != null && !id.isBlank()) {
                    final String clean = id.strip();
                    if (members.stream().noneMatch(m -> m.parameterId().equals(clean))) {
                        members.add(SyncGroupMember.of(clean));
                    }
                }
            }
        }
        final List<SyncRule> rules = members.isEmpty()
                ? List.of()
                : List.of(new SyncRule(MIGRATED_DEFAULT_ID, SyncRuleSet.DEFAULT_GROUP_NAME, members, true));
        return new ParameterSyncData(
                CURRENT_VERSION, modelGuid, globalEnabled, rules, Instant.now().toString());
    }

    /**
     * Returns the union of all member parameter IDs across all rules.
     *
     * @return the synchronized parameter ids
     */
    public Set<String> synchronizedParameterIds() {
        final Set<String> ids = new LinkedHashSet<>();
        for (final SyncRule rule : rules) {
            for (final SyncGroupMember member : rule.members()) {
                ids.add(member.parameterId());
            }
        }
        return Set.copyOf(ids);
    }

    /**
     * Returns the serialized v5 configuration fields for storage.
     *
     * @return the map representation
     */
    public Map<String, Object> toMap() {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", (long) version);
        map.put("modelGuid", modelGuid);
        map.put("globalEnabled", globalEnabled);
        final List<Map<String, Object>> serializedRules = new ArrayList<>(rules.size());
        for (final SyncRule rule : rules) {
            final Map<String, Object> ruleMap = new LinkedHashMap<>();
            ruleMap.put("id", rule.id());
            ruleMap.put("name", rule.name());
            ruleMap.put("enabled", rule.enabled());
            final List<Map<String, Object>> serializedMembers =
                    new ArrayList<>(rule.members().size());
            for (final SyncGroupMember member : rule.members()) {
                serializedMembers.add(member.toMap());
            }
            ruleMap.put("members", serializedMembers);
            serializedRules.add(ruleMap);
        }
        map.put("rules", serializedRules);
        map.put("savedAt", savedAt);
        return map;
    }

    /**
     * Reads a serialized configuration (v5, v4 flat, or v1–v3 legacy rules); returns {@code null}
     * when required identity fields are missing.
     *
     * @param map the serialized JSON object map
     * @return the parsed {@code ParameterSyncData}, or {@code null} if invalid
     */
    public static ParameterSyncData fromMap(final Map<String, ?> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        final Number verNum = map.get("version") instanceof Number n ? n : CURRENT_VERSION;
        final int ver = verNum.intValue();
        final String guid = map.get("modelGuid") instanceof String s ? s.strip() : "";
        if (guid.isEmpty()) {
            return null;
        }
        final boolean enabled = !(map.get("globalEnabled") instanceof Boolean b) || b;
        final List<SyncRule> parsedRules = new ArrayList<>();

        // Format v5 and legacy v1-v3: structured rules list
        if (map.get("rules") instanceof List<?> rulesList) {
            for (final Object ruleObj : rulesList) {
                if (ruleObj instanceof Map<?, ?> rawRule) {
                    final SyncRule parsed = parseRuleMap(rawRule, ver);
                    if (parsed != null) {
                        parsedRules.add(parsed);
                    }
                }
            }
        }

        // Format v4 fallback: flat synchronizedParameterIds migrated into a single default group
        if (parsedRules.isEmpty() && map.get("synchronizedParameterIds") instanceof List<?> idList) {
            final List<SyncGroupMember> members = new ArrayList<>();
            for (final Object item : idList) {
                if (item instanceof String id && !id.isBlank()) {
                    final String clean = id.strip();
                    if (members.stream().noneMatch(m -> m.parameterId().equals(clean))) {
                        members.add(SyncGroupMember.of(clean));
                    }
                }
            }
            if (!members.isEmpty()) {
                parsedRules.add(new SyncRule(MIGRATED_DEFAULT_ID, SyncRuleSet.DEFAULT_GROUP_NAME, members, true));
            }
        }

        final String timestamp =
                map.get("savedAt") instanceof String s ? s : Instant.now().toString();
        return new ParameterSyncData(ver, guid, enabled, parsedRules, timestamp);
    }

    private static SyncRule parseRuleMap(final Map<?, ?> rawRule, final int schemaVersion) {
        final String ruleId = rawRule.get("id") instanceof String s && !s.isBlank()
                ? s.strip()
                : UUID.randomUUID().toString();
        final String ruleName = rawRule.get("name") instanceof String s && !s.isBlank() ? s.strip() : null;
        final boolean ruleEnabled = !(rawRule.get("enabled") instanceof Boolean b) || b;
        final List<SyncGroupMember> members = new ArrayList<>();

        // v5 / v3 format: members list
        if (rawRule.get("members") instanceof List<?> memberList) {
            for (final Object memberObj : memberList) {
                if (memberObj instanceof Map<?, ?> rawMember) {
                    final SyncGroupMember member = SyncGroupMember.fromMap(toStringKeyMap(rawMember));
                    addDistinctMember(members, member);
                }
            }
        }

        // v2 format: sourceId + targets list
        if (members.isEmpty() && rawRule.get("targets") instanceof List<?> targetList) {
            if (rawRule.get("sourceId") instanceof String src && !src.isBlank()) {
                addDistinctMember(members, SyncGroupMember.of(src.strip()));
            }
            for (final Object targetObj : targetList) {
                if (targetObj instanceof Map<?, ?> rawTarget) {
                    final SyncTarget target = SyncTarget.fromMap(toStringKeyMap(rawTarget));
                    if (target != null) {
                        addDistinctMember(
                                members,
                                new SyncGroupMember(target.targetId(), target.mode(), target.ratio(), target.offset()));
                    }
                }
            }
        }

        // v1 format: sourceId + targetId (+ optional mode, ratio, offset)
        if (members.isEmpty()
                && rawRule.get("sourceId") instanceof String src
                && !src.isBlank()
                && rawRule.get("targetId") instanceof String tgt
                && !tgt.isBlank()) {
            addDistinctMember(members, SyncGroupMember.of(src.strip()));
            final SyncMode mode = parseMode(rawRule.get("mode"));
            final float ratio = rawRule.get("ratio") instanceof Number n ? n.floatValue() : 1.0f;
            final float offset = rawRule.get("offset") instanceof Number n ? n.floatValue() : 0.0f;
            addDistinctMember(members, new SyncGroupMember(tgt.strip(), mode, ratio, offset));
        }

        if (schemaVersion < CURRENT_VERSION && members.isEmpty()) {
            return null;
        }
        return new SyncRule(ruleId, ruleName, members, ruleEnabled);
    }

    private static void addDistinctMember(final List<SyncGroupMember> members, final SyncGroupMember candidate) {
        if (candidate == null) {
            return;
        }
        if (members.stream().noneMatch(m -> m.parameterId().equals(candidate.parameterId()))) {
            members.add(candidate);
        }
    }

    private static SyncMode parseMode(final Object rawMode) {
        if (rawMode instanceof String s) {
            try {
                return SyncMode.valueOf(s.strip());
            } catch (IllegalArgumentException ignored) {
                return SyncMode.NORMALIZED_RANGE;
            }
        }
        return SyncMode.NORMALIZED_RANGE;
    }

    private static Map<String, Object> toStringKeyMap(final Map<?, ?> raw) {
        final Map<String, Object> converted = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() instanceof String key) {
                converted.put(key, entry.getValue());
            }
        }
        return converted;
    }
}
