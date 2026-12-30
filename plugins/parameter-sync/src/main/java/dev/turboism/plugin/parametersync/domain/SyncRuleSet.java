package dev.turboism.plugin.parametersync.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Manages ordered named synchronization groups for an active model.
 */
public final class SyncRuleSet {

    /** Default rule name used when flat compatibility APIs create a rule. */
    public static final String DEFAULT_GROUP_NAME = "Default";

    private final Map<String, SyncRule> rulesById = new LinkedHashMap<>();
    private volatile boolean globalEnabled = true;
    /**
     * Set once the operator edits this model's settings. A load that completes afterwards must not
     * overwrite the newer in-memory state, which is exactly what happens when a dialog opens and the
     * operator starts checking parameters before the asynchronous read returns.
     */
    private volatile boolean locallyModified;

    /** Creates a new {@code SyncRuleSet} instance. */
    public SyncRuleSet() {}

    /**
     * Creates a new {@code SyncRuleSet} instance from flat parameter IDs.
     *
     * @param initialIds the initial ids
     * @param globalEnabled whether global enabled is enabled
     */
    public SyncRuleSet(final Set<String> initialIds, final boolean globalEnabled) {
        final List<SyncGroupMember> members = toMembers(initialIds);
        if (!members.isEmpty()) {
            final SyncRule defaultRule = new SyncRule(UUID.randomUUID().toString(), DEFAULT_GROUP_NAME, members, true);
            rulesById.put(defaultRule.id(), defaultRule);
        }
        this.globalEnabled = globalEnabled;
    }

    /**
     * Creates a new {@code SyncRuleSet} instance from ordered named synchronization rules.
     *
     * @param initialRules the initial rules
     * @param globalEnabled whether global enabled is enabled
     */
    public SyncRuleSet(final List<SyncRule> initialRules, final boolean globalEnabled) {
        if (initialRules != null) {
            for (final SyncRule rule : initialRules) {
                if (rule != null) {
                    rulesById.put(rule.id(), rule);
                }
            }
        }
        this.globalEnabled = globalEnabled;
    }

    /**
     * Returns whether synchronization is globally enabled for this model.
     *
     * @return {@code true} if is global enabled
     */
    public synchronized boolean isGlobalEnabled() {
        return globalEnabled;
    }

    /**
     * Sets the model-wide synchronization enabled state.
     *
     * @param enabled whether enabled is enabled
     */
    public synchronized void setGlobalEnabled(final boolean enabled) {
        this.locallyModified = true;
        this.globalEnabled = enabled;
    }

    /**
     * Returns whether the operator changed this model's settings since it was created.
     *
     * @return {@code true} if is locally modified
     */
    public boolean isLocallyModified() {
        return locallyModified;
    }

    /**
     * Applies a completed multi-group load unless the operator already edited this model.
     *
     * <p>The check and the write must be one atomic step: a load that lands between a separate
     * check and write would otherwise discard edits the operator just made, which is the exact
     * race this guard exists to prevent.
     *
     * @param rules the loaded ordered synchronization rules
     * @param globalEnabled the loaded model-wide enabled state
     * @return {@code true} when the loaded state was applied
     */
    public synchronized boolean applyLoadedState(final List<SyncRule> rules, final boolean globalEnabled) {
        if (locallyModified) {
            return false;
        }
        rulesById.clear();
        if (rules != null) {
            for (final SyncRule rule : rules) {
                if (rule != null) {
                    rulesById.put(rule.id(), rule);
                }
            }
        }
        this.globalEnabled = globalEnabled;
        return true;
    }

    /**
     * Applies a completed flat-selection load unless the operator already edited this model.
     *
     * @param ids the loaded parameter selection
     * @param globalEnabled the loaded model-wide enabled state
     * @return {@code true} when the loaded state was applied
     */
    public synchronized boolean applyLoadedState(final Set<String> ids, final boolean globalEnabled) {
        if (locallyModified) {
            return false;
        }
        rulesById.clear();
        final List<SyncGroupMember> members = toMembers(ids);
        if (!members.isEmpty()) {
            final SyncRule defaultRule = new SyncRule(UUID.randomUUID().toString(), DEFAULT_GROUP_NAME, members, true);
            rulesById.put(defaultRule.id(), defaultRule);
        }
        this.globalEnabled = globalEnabled;
        return true;
    }

    /** Marks this model's settings as operator-edited so a late load cannot overwrite them. */
    public void markLocallyModified() {
        locallyModified = true;
    }

    // ── Named Multi-Group Management ──

    /**
     * Returns an immutable ordered snapshot of all synchronization rules.
     *
     * @return the ordered list of rules
     */
    public synchronized List<SyncRule> allRules() {
        return List.copyOf(rulesById.values());
    }

    /**
     * Returns the number of configured synchronization groups.
     *
     * @return the rule count
     */
    public synchronized int ruleCount() {
        return rulesById.size();
    }

    /**
     * Finds a synchronization rule by its identifier.
     *
     * @param ruleId the rule id
     * @return the matching rule, if present
     */
    public synchronized Optional<SyncRule> findRule(final String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(rulesById.get(ruleId.strip()));
    }

    /**
     * Creates and appends a new enabled synchronization group with the given name.
     *
     * @param name optional group display name; falls back to a numbered default when blank
     * @return the created rule
     */
    public synchronized SyncRule createRule(final String name) {
        locallyModified = true;
        final String resolvedName =
                name != null && !name.isBlank() ? name.strip() : DEFAULT_GROUP_NAME + " " + (rulesById.size() + 1);
        final SyncRule rule = new SyncRule(UUID.randomUUID().toString(), resolvedName, List.of(), true);
        rulesById.put(rule.id(), rule);
        return rule;
    }

    /**
     * Adds a new synchronization rule or replaces an existing rule with the same ID in place.
     *
     * @param rule the rule to add or update
     */
    public synchronized void addOrUpdate(final SyncRule rule) {
        if (rule != null) {
            locallyModified = true;
            rulesById.put(rule.id(), rule);
        }
    }

    /**
     * Renames an existing synchronization group in place.
     *
     * @param ruleId the rule id
     * @param newName the new group name
     * @return the updated rule, or empty when the rule ID is not found or the name is blank
     */
    public synchronized Optional<SyncRule> renameRule(final String ruleId, final String newName) {
        if (ruleId == null || ruleId.isBlank() || newName == null || newName.isBlank()) {
            return Optional.empty();
        }
        final String cleanId = ruleId.strip();
        final SyncRule existing = rulesById.get(cleanId);
        if (existing == null) {
            return Optional.empty();
        }
        locallyModified = true;
        final SyncRule updated = existing.withName(newName.strip());
        rulesById.put(cleanId, updated);
        return Optional.of(updated);
    }

    /**
     * Enables or disables a single synchronization group independently of other groups.
     *
     * @param ruleId the rule id
     * @param enabled whether the group is enabled
     * @return the updated rule, or empty when the rule ID is not found
     */
    public synchronized Optional<SyncRule> setRuleEnabled(final String ruleId, final boolean enabled) {
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        final String cleanId = ruleId.strip();
        final SyncRule existing = rulesById.get(cleanId);
        if (existing == null) {
            return Optional.empty();
        }
        locallyModified = true;
        final SyncRule updated = existing.withEnabled(enabled);
        rulesById.put(cleanId, updated);
        return Optional.of(updated);
    }

    /**
     * Replaces the member list of an existing synchronization group in place.
     *
     * @param ruleId the rule id
     * @param members the updated member list
     * @return the updated rule, or empty when the rule ID is not found
     */
    public synchronized Optional<SyncRule> updateRuleMembers(final String ruleId, final List<SyncGroupMember> members) {
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        final String cleanId = ruleId.strip();
        final SyncRule existing = rulesById.get(cleanId);
        if (existing == null) {
            return Optional.empty();
        }
        locallyModified = true;
        final SyncRule updated = existing.withMembers(members != null ? members : List.of());
        rulesById.put(cleanId, updated);
        return Optional.of(updated);
    }

    /**
     * Adds a member to an existing synchronization group or replaces the matching member in place.
     *
     * @param ruleId the rule id
     * @param member the member to insert or update
     * @return the updated rule, or empty when the rule ID is not found
     */
    public synchronized Optional<SyncRule> upsertRuleMember(final String ruleId, final SyncGroupMember member) {
        Objects.requireNonNull(member, "member");
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        final String cleanId = ruleId.strip();
        final SyncRule existing = rulesById.get(cleanId);
        if (existing == null) {
            return Optional.empty();
        }
        locallyModified = true;
        final List<SyncGroupMember> updatedMembers = new ArrayList<>();
        boolean replaced = false;
        for (final SyncGroupMember current : existing.members()) {
            if (current.parameterId().equals(member.parameterId())) {
                updatedMembers.add(member);
                replaced = true;
            } else {
                updatedMembers.add(current);
            }
        }
        if (!replaced) {
            updatedMembers.add(member);
        }
        final SyncRule updated = existing.withMembers(updatedMembers);
        rulesById.put(cleanId, updated);
        return Optional.of(updated);
    }

    /**
     * Removes a parameter member from an existing synchronization group.
     *
     * @param ruleId the rule id
     * @param parameterId the parameter id to remove
     * @return the updated rule, or empty when the rule ID is not found
     */
    public synchronized Optional<SyncRule> removeRuleMember(final String ruleId, final String parameterId) {
        if (ruleId == null || ruleId.isBlank() || parameterId == null || parameterId.isBlank()) {
            return Optional.empty();
        }
        final String cleanId = ruleId.strip();
        final SyncRule existing = rulesById.get(cleanId);
        if (existing == null) {
            return Optional.empty();
        }
        final String cleanParamId = parameterId.strip();
        final List<SyncGroupMember> updatedMembers = existing.members().stream()
                .filter(m -> !m.parameterId().equals(cleanParamId))
                .toList();
        locallyModified = true;
        final SyncRule updated = existing.withMembers(updatedMembers);
        rulesById.put(cleanId, updated);
        return Optional.of(updated);
    }

    /**
     * Removes a synchronization group by its identifier.
     *
     * @param ruleId the rule id
     * @return {@code true} if a rule with the given ID was removed
     */
    public synchronized boolean removeRule(final String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return false;
        }
        final SyncRule removed = rulesById.remove(ruleId.strip());
        if (removed != null) {
            locallyModified = true;
            return true;
        }
        return false;
    }

    /**
     * Returns all enabled rules with at least two members that contain the supplied parameter,
     * preserving group order.
     *
     * @param parameterId the parameter id
     * @return ordered active rules containing the parameter
     */
    public synchronized List<SyncRule> findActiveRulesForParameter(final String parameterId) {
        if (!globalEnabled || parameterId == null || parameterId.isBlank()) {
            return List.of();
        }
        final String clean = parameterId.strip();
        final List<SyncRule> active = new ArrayList<>();
        for (final SyncRule rule : rulesById.values()) {
            if (rule.enabled() && rule.members().size() >= 2 && rule.contains(clean)) {
                active.add(rule);
            }
        }
        return List.copyOf(active);
    }

    /**
     * Returns active rules for the supplied member parameter.
     *
     * @param parameterId the parameter id
     * @return the active rules for source
     */
    public List<SyncRule> findActiveRulesForSource(final String parameterId) {
        return findActiveRulesForParameter(parameterId);
    }

    // ── Backward Compatibility Flat Accessors ──

    /**
     * Returns an immutable union of all parameter IDs across all configured groups.
     *
     * @return the synchronized ids
     */
    public synchronized Set<String> synchronizedIds() {
        final Set<String> union = new LinkedHashSet<>();
        for (final SyncRule rule : rulesById.values()) {
            for (final SyncGroupMember member : rule.members()) {
                union.add(member.parameterId());
            }
        }
        return Set.copyOf(union);
    }

    /**
     * Returns the number of distinct parameters across all configured groups.
     *
     * @return the synchronized count
     */
    public synchronized int synchronizedCount() {
        return synchronizedIds().size();
    }

    /**
     * Returns whether the parameter belongs to at least one enabled group while global sync is enabled.
     *
     * @param parameterId the parameter id
     * @return {@code true} if is synchronized
     */
    public synchronized boolean isSynchronized(final String parameterId) {
        if (parameterId == null || parameterId.isBlank() || !globalEnabled) {
            return false;
        }
        final String clean = parameterId.strip();
        for (final SyncRule rule : rulesById.values()) {
            if (rule.enabled() && rule.contains(clean)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds or removes a parameter using the primary group (creating a default group when needed).
     *
     * @param parameterId the parameter id
     * @param sync whether sync is enabled
     */
    public synchronized void setSynchronized(final String parameterId, final boolean sync) {
        Objects.requireNonNull(parameterId, "parameterId");
        final String clean = parameterId.strip();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
        locallyModified = true;
        if (sync) {
            final SyncRule primary = ensurePrimaryRule();
            if (!primary.contains(clean)) {
                final List<SyncGroupMember> updated = new ArrayList<>(primary.members());
                updated.add(SyncGroupMember.of(clean));
                rulesById.put(primary.id(), primary.withMembers(updated));
            }
        } else {
            for (final String id : new ArrayList<>(rulesById.keySet())) {
                final SyncRule rule = rulesById.get(id);
                if (rule.contains(clean)) {
                    final List<SyncGroupMember> remaining = rule.members().stream()
                            .filter(m -> !m.parameterId().equals(clean))
                            .toList();
                    rulesById.put(id, rule.withMembers(remaining));
                }
            }
        }
    }

    /**
     * Replaces all groups with a single default group containing the supplied IDs.
     *
     * @param ids the ids
     */
    public synchronized void setAllSynchronized(final Set<String> ids) {
        locallyModified = true;
        rulesById.clear();
        final List<SyncGroupMember> members = toMembers(ids);
        if (!members.isEmpty()) {
            final SyncRule defaultRule = new SyncRule(UUID.randomUUID().toString(), DEFAULT_GROUP_NAME, members, true);
            rulesById.put(defaultRule.id(), defaultRule);
        }
    }

    /** Clears all synchronization groups. */
    public synchronized void clear() {
        locallyModified = true;
        rulesById.clear();
    }

    /**
     * Returns whether no groups contain any parameters.
     *
     * @return {@code true} if is empty
     */
    public synchronized boolean isEmpty() {
        return synchronizedIds().isEmpty();
    }

    /**
     * Returns the distinct parameter count for legacy callers.
     *
     * @return the size
     */
    public synchronized int size() {
        return synchronizedCount();
    }

    private SyncRule ensurePrimaryRule() {
        if (!rulesById.isEmpty()) {
            return rulesById.values().iterator().next();
        }
        final SyncRule defaultRule = new SyncRule(UUID.randomUUID().toString(), DEFAULT_GROUP_NAME, List.of(), true);
        rulesById.put(defaultRule.id(), defaultRule);
        return defaultRule;
    }

    private static List<SyncGroupMember> toMembers(final Set<String> ids) {
        final List<SyncGroupMember> members = new ArrayList<>();
        if (ids != null) {
            for (final String id : ids) {
                if (id != null && !id.isBlank()) {
                    final String clean = id.strip();
                    if (members.stream().noneMatch(m -> m.parameterId().equals(clean))) {
                        members.add(SyncGroupMember.of(clean));
                    }
                }
            }
        }
        return members;
    }
}
