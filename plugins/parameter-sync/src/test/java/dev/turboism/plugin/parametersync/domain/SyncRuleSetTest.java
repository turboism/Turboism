package dev.turboism.plugin.parametersync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class SyncRuleSetTest {

    /**
     * A load that completes after the operator checked parameters must not discard that edit.
     * The check and the write are one step, so a concurrent load cannot land between them.
     */
    @Test
    void aLateLoadDoesNotDiscardAnOperatorEdit() {
        final SyncRuleSet ruleSet = new SyncRuleSet();
        ruleSet.setSynchronized("ParamA", true);

        final boolean applied = ruleSet.applyLoadedState(Set.of(), true);

        assertFalse(applied, "a load must not win over an operator edit");
        assertEquals(Set.of("ParamA"), ruleSet.synchronizedIds());
    }

    /** A load applies when the operator has not edited the model in this session. */
    @Test
    void aLoadAppliesWhenNothingWasEdited() {
        final SyncRuleSet ruleSet = new SyncRuleSet();

        final boolean applied = ruleSet.applyLoadedState(Set.of("ParamB", "ParamC"), false);

        assertTrue(applied);
        assertEquals(Set.of("ParamB", "ParamC"), ruleSet.synchronizedIds());
        assertFalse(ruleSet.isGlobalEnabled(), "the loaded enabled state must apply too");
    }

    /** A persisted paused state survives a restart even with no selected parameters. */
    @Test
    void anEmptyPausedLoadStillApplies() {
        final SyncRuleSet ruleSet = new SyncRuleSet(Set.of("ParamA"), true);

        assertTrue(ruleSet.applyLoadedState(Set.of(), false));
        assertTrue(ruleSet.synchronizedIds().isEmpty());
        assertFalse(ruleSet.isGlobalEnabled());
    }

    @Test
    void multiGroupCrudPreservesOrderAndIndependentEnablement() {
        final SyncRuleSet ruleSet = new SyncRuleSet();
        final SyncRule hands = ruleSet.createRule("Hands Mirror");
        final SyncRule headBody = ruleSet.createRule("Head Body Link");

        ruleSet.upsertRuleMember(hands.id(), SyncGroupMember.of("ParamHandL", SyncMode.NORMALIZED_RANGE));
        ruleSet.upsertRuleMember(hands.id(), SyncGroupMember.of("ParamHandR", SyncMode.NORMALIZED_INVERTED));
        ruleSet.upsertRuleMember(headBody.id(), SyncGroupMember.of("ParamAngleX", SyncMode.NORMALIZED_RANGE));
        ruleSet.upsertRuleMember(headBody.id(), new SyncGroupMember("ParamBodyAngleX", SyncMode.RATIO, 0.5f, 0.25f));

        assertEquals(2, ruleSet.ruleCount());
        assertEquals(
                java.util.List.of(hands.id(), headBody.id()),
                ruleSet.allRules().stream().map(SyncRule::id).toList());

        // Rename preserves group order
        assertTrue(ruleSet.renameRule(hands.id(), "Left-Right Hands").isPresent());
        assertEquals("Left-Right Hands", ruleSet.allRules().get(0).name());
        assertEquals(headBody.id(), ruleSet.allRules().get(1).id());

        // Independent per-group enable toggle
        assertTrue(ruleSet.setRuleEnabled(hands.id(), false).isPresent());
        assertTrue(ruleSet.findActiveRulesForParameter("ParamHandL").isEmpty());
        assertEquals(1, ruleSet.findActiveRulesForParameter("ParamAngleX").size());
        assertEquals(
                headBody.id(),
                ruleSet.findActiveRulesForParameter("ParamAngleX").get(0).id());

        // Member-level mode update replaces member in place
        ruleSet.upsertRuleMember(headBody.id(), new SyncGroupMember("ParamBodyAngleX", SyncMode.DIRECT, 1.0f, 0.0f));
        final SyncGroupMember updatedBody = ruleSet.findRule(headBody.id())
                .orElseThrow()
                .member("ParamBodyAngleX")
                .orElseThrow();
        assertEquals(SyncMode.DIRECT, updatedBody.mode());

        // Remove group
        assertTrue(ruleSet.removeRule(hands.id()));
        assertFalse(ruleSet.removeRule("non-existent"));
        assertEquals(1, ruleSet.ruleCount());
        assertEquals(headBody.id(), ruleSet.allRules().get(0).id());
    }

    @Test
    void multiGroupApplyLoadedStateRespectsLocallyModifiedGuard() {
        final SyncRuleSet ruleSet = new SyncRuleSet();
        final SyncRule persistedA = new SyncRule(
                "g1",
                "Group A",
                java.util.List.of(
                        SyncGroupMember.of("ParamA"), SyncGroupMember.of("ParamB", SyncMode.NORMALIZED_INVERTED)),
                true);
        final SyncRule persistedB = new SyncRule(
                "g2",
                "Group B",
                java.util.List.of(
                        SyncGroupMember.of("ParamC"), new SyncGroupMember("ParamD", SyncMode.RATIO, 0.5f, 0.1f)),
                false);

        assertTrue(ruleSet.applyLoadedState(java.util.List.of(persistedA, persistedB), true));
        assertEquals(2, ruleSet.ruleCount());
        assertFalse(ruleSet.isLocallyModified());

        // Operator edits one group; subsequent late load must be rejected
        ruleSet.setRuleEnabled("g2", true);
        assertTrue(ruleSet.isLocallyModified());
        assertFalse(ruleSet.applyLoadedState(java.util.List.of(), false));
        assertEquals(2, ruleSet.ruleCount());
        assertTrue(ruleSet.findRule("g2").orElseThrow().enabled());
    }
}
