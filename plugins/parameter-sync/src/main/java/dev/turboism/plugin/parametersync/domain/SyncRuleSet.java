package dev.turboism.plugin.parametersync.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Manages the set of parameters synchronized together for an active model.
 */
public final class SyncRuleSet {

    private final Set<String> synchronizedIds = new LinkedHashSet<>();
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
     * Creates a new {@code SyncRuleSet} instance.
     *
     * @param initialIds the initial ids
     * @param globalEnabled whether global enabled is enabled
     */
    public SyncRuleSet(final Set<String> initialIds, final boolean globalEnabled) {
        if (initialIds != null) {
            for (final String id : initialIds) {
                if (id != null && !id.isBlank()) {
                    synchronizedIds.add(id.strip());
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
     * Applies a completed load unless the operator already edited this model.
     *
     * <p>The check and the write must be one atomic step: a load that lands between a separate
     * check and write would otherwise discard the parameters the operator just checked, which is
     * the exact race this guard exists to prevent.
     *
     * @param ids the loaded parameter selection
     * @param globalEnabled the loaded model-wide enabled state
     * @return true when the loaded state was applied
     */
    public synchronized boolean applyLoadedState(final Set<String> ids, final boolean globalEnabled) {
        if (locallyModified) {
            return false;
        }
        synchronizedIds.clear();
        if (ids != null) {
            for (final String id : ids) {
                if (id != null && !id.isBlank()) {
                    synchronizedIds.add(id.strip());
                }
            }
        }
        this.globalEnabled = globalEnabled;
        return true;
    }

    /** Marks this model's settings as operator-edited so a late load cannot overwrite them. */
    public void markLocallyModified() {
        locallyModified = true;
    }

    /**
     * Returns an immutable snapshot of selected parameter IDs.
     *
     * @return the synchronized ids
     */
    public synchronized Set<String> synchronizedIds() {
        return Set.copyOf(synchronizedIds);
    }

    /**
     * Returns the number of selected parameters.
     *
     * @return the synchronized count
     */
    public synchronized int synchronizedCount() {
        return synchronizedIds.size();
    }

    /**
     * Returns whether the parameter is selected and global synchronization is enabled.
     *
     * @param parameterId the parameter id
     * @return {@code true} if is synchronized
     */
    public synchronized boolean isSynchronized(final String parameterId) {
        if (parameterId == null || !globalEnabled) {
            return false;
        }
        return synchronizedIds.contains(parameterId.strip());
    }

    /**
     * Adds or removes the parameter from the selected set.
     *
     * @param parameterId the parameter id
     * @param sync whether sync is enabled
     */
    public synchronized void setSynchronized(final String parameterId, final boolean sync) {
        Objects.requireNonNull(parameterId, "parameterId");
        locallyModified = true;
        final String clean = parameterId.strip();
        if (sync) {
            synchronizedIds.add(clean);
        } else {
            synchronizedIds.remove(clean);
        }
    }

    /**
     * Replaces selected IDs, discarding null and blank entries.
     *
     * @param ids the ids
     */
    public synchronized void setAllSynchronized(final Set<String> ids) {
        locallyModified = true;
        synchronizedIds.clear();
        if (ids != null) {
            for (final String id : ids) {
                if (id != null && !id.isBlank()) {
                    synchronizedIds.add(id.strip());
                }
            }
        }
    }

    /** Clears the stored synchronization entries. */
    public synchronized void clear() {
        locallyModified = true;
        synchronizedIds.clear();
    }

    /**
     * Returns whether this set contains no selected parameters.
     *
     * @return {@code true} if is empty
     */
    public synchronized boolean isEmpty() {
        return synchronizedIds.isEmpty();
    }

    // ── Backward Compatibility Accessors ──

    /**
     * Projects all selected parameters as one legacy rule when at least two exist.
     *
     * @return the all rules
     */
    public synchronized List<SyncRule> allRules() {
        if (synchronizedIds.size() < 2) {
            return List.of();
        }
        return List.of(SyncRule.of(new ArrayList<>(synchronizedIds)).withEnabled(globalEnabled));
    }

    /**
     * Merges legacy rule members into the selected set and preserves enabled rules.
     *
     * @param rule the rule
     */
    public synchronized void addOrUpdate(final SyncRule rule) {
        if (rule != null) {
            synchronizedIds.addAll(rule.memberIds());
            if (rule.enabled()) {
                globalEnabled = true;
            }
        }
    }

    /**
     * Clears all selected parameters; the legacy rule ID is ignored.
     *
     * @param ruleId the rule id
     * @return {@code true} if remove rule succeeds
     */
    public synchronized boolean removeRule(final String ruleId) {
        clear();
        return true;
    }

    /**
     * Returns the selected parameter count for legacy callers.
     *
     * @return the size
     */
    public synchronized int size() {
        return synchronizedIds.size();
    }

    /**
     * Returns the shared compatibility rule when this parameter is actively synchronized.
     *
     * @param parameterId the parameter id
     * @return the active rules for parameter
     */
    public List<SyncRule> findActiveRulesForParameter(final String parameterId) {
        if (isSynchronized(parameterId) && synchronizedIds.size() >= 2) {
            return allRules();
        }
        return List.of();
    }

    /**
     * Returns active compatibility rules for the supplied member parameter.
     *
     * @param parameterId the parameter id
     * @return the active rules for source
     */
    public List<SyncRule> findActiveRulesForSource(final String parameterId) {
        return findActiveRulesForParameter(parameterId);
    }
}
