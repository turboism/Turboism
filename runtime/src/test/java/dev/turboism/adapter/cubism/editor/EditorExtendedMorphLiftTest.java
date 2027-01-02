package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorExtendedMorphSnapshot;
import dev.turboism.adapter.cubism.editor.object.ExtendedInterpolationSync;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Verifies Requirement 6: EditorExtendedMorphSnapshot and ExtendedInterpolationSync verified rebuild/undo. */
final class EditorExtendedMorphLiftTest {
    private static final String M = "cubism.editor-model.";

    public static final class FakeGuid {
        final String value;

        FakeGuid(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FakeGuid g && value.equals(g.value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }
    }

    public static final class FakeSetting {
        String type;
        int inserts;
        float scale;
        boolean illegal;

        FakeSetting(String type, int inserts, float scale, boolean illegal) {
            this.type = type;
            this.inserts = inserts;
            this.scale = scale;
            this.illegal = illegal;
        }

        public String type() {
            return type;
        }

        public int inserts() {
            return inserts;
        }

        public float scale() {
            return scale;
        }

        public boolean illegal() {
            return illegal;
        }
    }

    public static final class FakeForm {
        final FakeGuid guid;
        float[] positions;

        FakeForm(String guid, float... positions) {
            this.guid = new FakeGuid(guid);
            this.positions = positions;
        }

        public FakeGuid guid() {
            return guid;
        }

        public float[] positions() {
            return positions;
        }
    }

    public static final class FakeMorphTarget {
        final FakeGuid paramGuid;

        FakeMorphTarget(String paramGuid) {
            this.paramGuid = new FakeGuid(paramGuid);
        }

        public FakeGuid paramGuid() {
            return paramGuid;
        }
    }

    public static final class FakeMorphSet {
        final List<FakeMorphTarget> targets = new ArrayList<>();

        public List<FakeMorphTarget> targets() {
            return targets;
        }
    }

    public static final class FakeExtendedMorphSet {
        boolean enabled = true;
        boolean needsSetup = false;
        boolean containsIllegal = false;
        final Map<FakeGuid, FakeSetting> settings = new LinkedHashMap<>();

        public boolean enabled() {
            return enabled;
        }

        public boolean needsSetup() {
            return needsSetup;
        }

        public boolean containsIllegal() {
            return containsIllegal;
        }

        public FakeSetting setting(FakeGuid guid) {
            return settings.get(guid);
        }
    }

    public static final class FakeExtension {
        final FakeExtendedMorphSet morphSet;
        final List<FakeForm> morphForms = new ArrayList<>();
        int setupCalls;
        int updateCalls;

        FakeExtension(FakeExtendedMorphSet morphSet) {
            this.morphSet = morphSet;
        }

        public FakeExtendedMorphSet morphSet() {
            return morphSet;
        }

        public List<FakeForm> morphForms() {
            return morphForms;
        }

        public void setup(boolean reset, boolean ignore) {
            setupCalls++;
        }

        public boolean update(boolean force) {
            updateCalls++;
            return true;
        }
    }

    public static final class FakeSource {
        final FakeMorphSet morphSet = new FakeMorphSet();
        final FakeExtendedMorphSet extendedMorphSet = new FakeExtendedMorphSet();
        final List<Object> extensions = new ArrayList<>();

        public FakeMorphSet morphSet() {
            return morphSet;
        }

        public FakeExtendedMorphSet extendedMorphSet() {
            return extendedMorphSet;
        }

        public List<Object> extensions() {
            return extensions;
        }
    }

    private static StaticSelector method(String alias, Class<?> owner, String name, Class<?>... params) {
        try {
            var m = owner.getMethod(name, params);
            return StaticSelector.method(
                    alias,
                    owner.getName().replace('.', '/'),
                    name,
                    java.lang.invoke.MethodType.methodType(m.getReturnType(), m.getParameterTypes())
                            .toMethodDescriptorString(),
                    1);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static VerifiedMemberResolver resolver(boolean includeSyncAliases) {
        List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(method(M + "guid.value", FakeGuid.class, "value"));
        selectors.add(method(M + "parameter-controllable.morph-target-set", FakeSource.class, "morphSet"));
        selectors.add(method(M + "morph-target-set.morph-targets", FakeMorphSet.class, "targets"));
        selectors.add(method(M + "morph-target.parameter-guid", FakeMorphTarget.class, "paramGuid"));
        selectors.add(
                method(M + "parameter-controllable-source.extended-morph-set", FakeSource.class, "extendedMorphSet"));
        selectors.add(method(M + "parameter-controllable-source.extensions", FakeSource.class, "extensions"));
        selectors.add(StaticSelector.classSelector(
                M + "extended-interpolation.class",
                FakeExtension.class.getName().replace('.', '/')));
        selectors.add(method(M + "extended-interpolation.morph-set", FakeExtension.class, "morphSet"));
        selectors.add(method(M + "extended-interpolation.morph-forms", FakeExtension.class, "morphForms"));
        selectors.add(method(M + "extended-morph-set.enabled", FakeExtendedMorphSet.class, "enabled"));
        selectors.add(method(M + "extended-morph-set.needs-setup", FakeExtendedMorphSet.class, "needsSetup"));
        selectors.add(method(M + "extended-morph-set.contains-illegal", FakeExtendedMorphSet.class, "containsIllegal"));
        selectors.add(method(M + "extended-morph-set.setting", FakeExtendedMorphSet.class, "setting", FakeGuid.class));
        selectors.add(method(M + "extended-morph-setting.type", FakeSetting.class, "type"));
        selectors.add(method(M + "extended-morph-setting.insert-count", FakeSetting.class, "inserts"));
        selectors.add(method(M + "extended-morph-setting.scale", FakeSetting.class, "scale"));
        selectors.add(method(M + "extended-morph-setting.illegal", FakeSetting.class, "illegal"));
        selectors.add(method(M + "art-mesh-form.positions", FakeForm.class, "positions"));
        selectors.add(method("cubism.editor-history.semantic.form.guid", FakeForm.class, "guid"));
        if (includeSyncAliases) {
            selectors.add(method(
                    M + "extended-interpolation.setup-forms",
                    FakeExtension.class,
                    "setup",
                    boolean.class,
                    boolean.class));
            selectors.add(
                    method(M + "extended-interpolation.update-forms", FakeExtension.class, "update", boolean.class));
        }
        return TestVerifiedResolvers.create(
                "5.3.02",
                EditorParameterInterpolationSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorParameterInterpolationSelectorContract.READ_CAPABILITY_ID,
                        EditorParameterInterpolationSelectorContract.CAPABILITY_ID),
                selectors,
                EditorExtendedMorphLiftTest.class.getClassLoader());
    }

    @Test
    void extendedMorphSnapshotTracksSettingsAndCacheAndExtendedSyncRebuilds() {
        EditorHostThread.dispatch("extended morph lift", () -> {
            final FakeSource source = new FakeSource();
            final FakeExtension extension = new FakeExtension(source.extendedMorphSet);
            source.extensions.add(extension);
            source.morphSet.targets.add(new FakeMorphTarget("p-blend"));
            source.extendedMorphSet.settings.put(new FakeGuid("p-blend"), new FakeSetting("ELLIPSE", 2, 1.0f, false));
            extension.morphForms.add(new FakeForm("mf-0", 1.0f, 2.0f, 3.0f, 4.0f));

            final VerifiedMemberResolver fullResolver = resolver(true);
            assertTrue(ExtendedInterpolationSync.isSupported(fullResolver, source));

            final EditorExtendedMorphSnapshot before =
                    EditorExtendedMorphSnapshot.capture(fullResolver, source, source.extendedMorphSet);
            assertTrue(before.present());
            assertTrue(before.enabled());
            assertEquals(1, before.settings().size());

            // Identical re-capture equals before
            assertEquals(before, EditorExtendedMorphSnapshot.capture(fullResolver, source, source.extendedMorphSet));

            // Mutating a setting changes the snapshot
            source.extendedMorphSet.settings.put(new FakeGuid("p-blend"), new FakeSetting("SNS_CURVE", 3, 1.5f, false));
            assertNotEquals(before, EditorExtendedMorphSnapshot.capture(fullResolver, source, source.extendedMorphSet));

            // Restoring setting and mutating cached morph form count changes the snapshot
            source.extendedMorphSet.settings.put(new FakeGuid("p-blend"), new FakeSetting("ELLIPSE", 2, 1.0f, false));
            extension.morphForms.add(new FakeForm("mf-1", 5.0f, 6.0f, 7.0f, 8.0f));
            assertNotEquals(before, EditorExtendedMorphSnapshot.capture(fullResolver, source, source.extendedMorphSet));

            // ExtendedInterpolationSync.rebuild invokes verified setup-forms + update-forms
            ExtendedInterpolationSync.rebuild(fullResolver, source);
            assertEquals(1, extension.setupCalls);
            assertEquals(1, extension.updateCalls);

            // Without a registered CExtendedInterpolationExtension, isSupported fails closed
            source.extensions.clear();
            assertFalse(ExtendedInterpolationSync.isSupported(fullResolver, source));
            return null;
        });
    }
}
