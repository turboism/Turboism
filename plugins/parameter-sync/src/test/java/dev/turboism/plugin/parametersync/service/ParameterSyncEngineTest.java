package dev.turboism.plugin.parametersync.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParameterSyncEngineTest {

    private ParameterSyncEngine engine;
    private SyncRuleSet ruleSet;
    private Map<String, SimpleParameter> params;

    @BeforeEach
    void setUp() {
        engine = new ParameterSyncEngine();
        ruleSet = new SyncRuleSet();
        params = new HashMap<>();
    }

    private SimpleParameter createParam(final String id, final float min, final float max, final float initial) {
        final SimpleParameter param = new SimpleParameter(id, min, max, initial);
        params.put(id, param);
        return param;
    }

    private Optional<Parameter> lookup(final String id) {
        return Optional.ofNullable(params.get(id));
    }

    @Test
    void forwardSyncUpdatesTargetParameter() {
        createParam("ParamEyeL", 0.0f, 1.0f, 0.0f);
        final SimpleParameter eyeR = createParam("ParamEyeR", 0.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("ParamEyeL", true);
        ruleSet.setSynchronized("ParamEyeR", true);

        final Map<String, Float> writes = engine.executeSync("ParamEyeL", 0.8f, ruleSet, this::lookup);

        assertEquals(1, writes.size());
        assertEquals(0.8f, writes.get("ParamEyeR"), 1e-4f);
        assertEquals(0.8f, eyeR.getValue(), 1e-4f);
        assertTrue(engine.suppressionGuard().shouldSuppress("ParamEyeR", 0.8f));
    }

    @Test
    void bidirectionalSyncUpdatesPartnerWhenTargetChanges() {
        final SimpleParameter eyeL = createParam("ParamEyeL", 0.0f, 1.0f, 0.0f);
        createParam("ParamEyeR", 0.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("ParamEyeL", true);
        ruleSet.setSynchronized("ParamEyeR", true);

        final Map<String, Float> writes = engine.executeSync("ParamEyeR", 0.65f, ruleSet, this::lookup);

        assertEquals(1, writes.size());
        assertEquals(0.65f, writes.get("ParamEyeL"), 1e-4f);
        assertEquals(0.65f, eyeL.getValue(), 1e-4f);
        assertTrue(engine.suppressionGuard().shouldSuppress("ParamEyeL", 0.65f));
    }

    @Test
    void multiTargetSyncDrivesAllSynchronizedParametersSimultaneously() {
        createParam("MasterAngleX", -30.0f, 30.0f, 0.0f);
        final SimpleParameter followerBody = createParam("ParamBodyAngleX", -10.0f, 10.0f, 0.0f);
        final SimpleParameter followerEye = createParam("ParamEyeBallX", -1.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("MasterAngleX", true);
        ruleSet.setSynchronized("ParamBodyAngleX", true);
        ruleSet.setSynchronized("ParamEyeBallX", true);

        // Move MasterAngleX to 15 (75% in [-30, 30])
        final Map<String, Float> writes = engine.executeSync("MasterAngleX", 15.0f, ruleSet, this::lookup);

        assertEquals(2, writes.size());
        // BodyAngleX 75% in [-10, 10] is 5.0
        assertEquals(5.0f, followerBody.getValue(), 1e-4f);
        // EyeBallX 75% in [-1, 1] is 0.5
        assertEquals(0.5f, followerEye.getValue(), 1e-4f);

        assertTrue(engine.suppressionGuard().shouldSuppress("ParamBodyAngleX", 5.0f));
        assertTrue(engine.suppressionGuard().shouldSuppress("ParamEyeBallX", 0.5f));
    }

    @Test
    void movingAnyParameterInSynchronizedGroupUpdatesAllOthers() {
        final SimpleParameter master = createParam("MasterAngleX", -30.0f, 30.0f, 0.0f);
        createParam("ParamBodyAngleX", -10.0f, 10.0f, 0.0f);
        final SimpleParameter followerEye = createParam("ParamEyeBallX", -1.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("MasterAngleX", true);
        ruleSet.setSynchronized("ParamBodyAngleX", true);
        ruleSet.setSynchronized("ParamEyeBallX", true);

        // User drags ParamBodyAngleX to 5.0 (75%)
        final Map<String, Float> writes = engine.executeSync("ParamBodyAngleX", 5.0f, ruleSet, this::lookup);

        assertEquals(2, writes.size());
        assertEquals(15.0f, master.getValue(), 1e-4f);
        assertEquals(0.5f, followerEye.getValue(), 1e-4f);
    }

    @Test
    void globalDisableSuppressesAllSyncing() {
        createParam("A", 0.0f, 1.0f, 0.0f);
        final SimpleParameter b = createParam("B", 0.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("A", true);
        ruleSet.setSynchronized("B", true);
        ruleSet.setGlobalEnabled(false);

        final Map<String, Float> writes = engine.executeSync("A", 0.9f, ruleSet, this::lookup);

        assertTrue(writes.isEmpty());
        assertEquals(0.0f, b.getValue());
    }

    @Test
    void unselectedParameterIsNotSynchronized() {
        createParam("A", 0.0f, 1.0f, 0.0f);
        final SimpleParameter b = createParam("B", 0.0f, 1.0f, 0.0f);

        ruleSet.setSynchronized("A", true);
        // B is not checked into sync

        final Map<String, Float> writes = engine.executeSync("A", 0.9f, ruleSet, this::lookup);

        assertTrue(writes.isEmpty());
        assertEquals(0.0f, b.getValue());
    }

    @Test
    void normalizedInvertedMapsBidirectionally() {
        final SimpleParameter handL = createParam("ParamHandL", -1.0f, 1.0f, 0.0f);
        final SimpleParameter handR = createParam("ParamHandR", -1.0f, 1.0f, 0.0f);

        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "hands",
                "Hands Mirror",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamHandL", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_RANGE),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamHandR", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED)),
                true));

        // Forward: HandL = 0.75 -> HandR = -0.75
        engine.executeSync("ParamHandL", 0.75f, ruleSet, this::lookup);
        assertEquals(-0.75f, handR.getValue(), 1e-4f);

        // Reverse: HandR = 0.4 -> HandL = -0.4
        engine.executeSync("ParamHandR", 0.4f, ruleSet, this::lookup);
        assertEquals(-0.4f, handL.getValue(), 1e-4f);
    }

    @Test
    void directModeCopiesAndClampsBidirectionally() {
        final SimpleParameter src = createParam("ParamA", -2.0f, 2.0f, 0.0f);
        final SimpleParameter tgt = createParam("ParamB", 0.0f, 1.0f, 0.0f);

        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "direct-group",
                "Direct Link",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamA"),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamB", dev.turboism.plugin.parametersync.domain.SyncMode.DIRECT)),
                true));

        // Forward clamped to target [0, 1]
        engine.executeSync("ParamA", 1.8f, ruleSet, this::lookup);
        assertEquals(1.0f, tgt.getValue(), 1e-4f);

        // Reverse copies target directly to source
        engine.executeSync("ParamB", 0.65f, ruleSet, this::lookup);
        assertEquals(0.65f, src.getValue(), 1e-4f);
    }

    @Test
    void ratioModeAppliesLinearScaleAndOffsetBidirectionally() {
        final SimpleParameter head = createParam("ParamAngleX", -30.0f, 30.0f, 0.0f);
        final SimpleParameter body = createParam("ParamBodyAngleX", -10.0f, 10.0f, 0.0f);

        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "head-body",
                "Head Body",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamAngleX"),
                        new dev.turboism.plugin.parametersync.domain.SyncGroupMember(
                                "ParamBodyAngleX",
                                dev.turboism.plugin.parametersync.domain.SyncMode.RATIO,
                                0.5f,
                                1.0f)),
                true));

        // Forward: 10 * 0.5 + 1.0 = 6.0
        engine.executeSync("ParamAngleX", 10.0f, ruleSet, this::lookup);
        assertEquals(6.0f, body.getValue(), 1e-4f);

        // Reverse: (6.0 - 1.0) / 0.5 = 10.0; try body = -3.0 -> (-3.0 - 1.0) / 0.5 = -8.0
        engine.executeSync("ParamBodyAngleX", -3.0f, ruleSet, this::lookup);
        assertEquals(-8.0f, head.getValue(), 1e-4f);
    }

    @Test
    void multipleIndependentGroupsDoNotInterfereAndRespectGroupEnableFlag() {
        createParam("ParamHandL", -1.0f, 1.0f, 0.0f);
        final SimpleParameter handR = createParam("ParamHandR", -1.0f, 1.0f, 0.0f);
        createParam("ParamAngleX", -30.0f, 30.0f, 0.0f);
        final SimpleParameter bodyX = createParam("ParamBodyAngleX", -10.0f, 10.0f, 0.0f);

        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "hands",
                "Hands Mirror",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamHandL"),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamHandR", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED)),
                true));
        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "head-body",
                "Head Body",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamAngleX"),
                        new dev.turboism.plugin.parametersync.domain.SyncGroupMember(
                                "ParamBodyAngleX",
                                dev.turboism.plugin.parametersync.domain.SyncMode.RATIO,
                                0.5f,
                                0.0f)),
                true));

        // Dragging HandL only moves HandR, leaving BodyAngleX untouched
        engine.executeSync("ParamHandL", 0.6f, ruleSet, this::lookup);
        assertEquals(-0.6f, handR.getValue(), 1e-4f);
        assertEquals(0.0f, bodyX.getValue(), 1e-4f);

        // Dragging AngleX only moves BodyAngleX
        engine.executeSync("ParamAngleX", 12.0f, ruleSet, this::lookup);
        assertEquals(6.0f, bodyX.getValue(), 1e-4f);
        assertEquals(-0.6f, handR.getValue(), 1e-4f);

        // Disabling hands group stops HandL->HandR while Head Body remains active
        ruleSet.setRuleEnabled("hands", false);
        assertTrue(
                engine.executeSync("ParamHandL", -1.0f, ruleSet, this::lookup).isEmpty());
        engine.executeSync("ParamAngleX", -8.0f, ruleSet, this::lookup);
        assertEquals(-4.0f, bodyX.getValue(), 1e-4f);
    }

    @Test
    void sharedParametersAcrossGroupsUseSingleHopGroupOrderWithoutCascading() {
        createParam("ParamA", 0.0f, 1.0f, 0.0f);
        final SimpleParameter paramB = createParam("ParamB", 0.0f, 1.0f, 0.0f);
        final SimpleParameter paramC = createParam("ParamC", 0.0f, 1.0f, 0.0f);
        final SimpleParameter paramD = createParam("ParamD", 0.0f, 1.0f, 0.0f);

        // Group 1: A <-> B (NORMALIZED_RANGE)
        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "g1",
                "Group 1",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamA"),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamB")),
                true));
        // Group 2: A <-> B (INVERTED, conflicts with Group 1 -> Group 1 wins) and A <-> C (INVERTED)
        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "g2",
                "Group 2",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamA"),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamB", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                "ParamC", dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED)),
                true));
        // Group 3: B <-> D (must NOT be cascaded in a second hop when A changes)
        ruleSet.addOrUpdate(new dev.turboism.plugin.parametersync.domain.SyncRule(
                "g3",
                "Group 3",
                java.util.List.of(
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamB"),
                        dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamD")),
                true));

        final Map<String, Float> writes = engine.executeSync("ParamA", 0.8f, ruleSet, this::lookup);

        assertEquals(2, writes.size());
        assertEquals(0.8f, paramB.getValue(), 1e-4f, "first matching group in order wins for shared target ParamB");
        assertEquals(0.2f, paramC.getValue(), 1e-4f, "second group target ParamC is merged in single hop");
        assertEquals(0.0f, paramD.getValue(), 1e-4f, "Group 3 must not cascade in a second hop");
        assertTrue(engine.suppressionGuard().shouldSuppress("ParamB", 0.8f));
        assertTrue(engine.suppressionGuard().shouldSuppress("ParamC", 0.2f));
    }

    private static final class SimpleParameter implements Parameter {
        private final String id;
        private final float min;
        private final float max;
        private float value;

        SimpleParameter(final String id, final float min, final float max, final float initial) {
            this.id = id;
            this.min = min;
            this.max = max;
            this.value = initial;
        }

        @Override
        public ParameterId id() {
            return new ParameterId(id);
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float value) {
            this.value = value;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return min;
        }
    }
}
