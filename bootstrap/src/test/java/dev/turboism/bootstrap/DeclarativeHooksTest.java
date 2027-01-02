package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.animation.AnimationAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskDeduplicationBridge;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTransformer;
import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessBridge;
import dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupBridge;
import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTransformer;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;
import dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassBridge;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionBridge;
import dev.turboism.adapter.cubism.optimization.physics.PhysicsAccelerationBridge;
import dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerBridge;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTransformer;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeMethodTransformer;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pins the launch gate and the refusal containment of every declarative entry. A migrated hook must
 * keep the behaviour its hand-written contributor had.
 *
 * <p>The table below states each migrated hook's variation once. It covers the validation switch that
 * overrides the persisted preference, the switch that can only force it on, the probe that is its own
 * switch, and the probe whose default derives from other entries. {@link NativeOptimizationPolicy} is
 * the only resolver, so this table is the whole truth table of the gate.</p>
 */
final class DeclarativeHooksTest {

    private static final String MESH_SETUP_ELISION = "verified-mesh-setup-elision";
    private static final String UPLOAD_ELISION = "verified-upload-elision";
    private static final String LINE_RENDERER_UPLOAD_SPLIT = "verified-line-renderer-upload-split";
    private static final String SORTING_INFO_CACHE = "verified-sorting-info-cache";
    private static final String CLIP_MASK_PROBE = "verified-clip-mask-probe";

    @TempDir
    Path home;

    /** Previous value of every property this test touched; {@code null} means it was not set. */
    private final Map<String, String> previousProperties = new LinkedHashMap<>();

    @AfterEach
    void restoreOverrides() {
        previousProperties.forEach((property, previous) -> {
            if (previous == null) System.clearProperty(property);
            else System.setProperty(property, previous);
        });
        previousProperties.clear();
        NativeOptimizationDiagnostics.resetForTesting();
    }

    /**
     * One gate case: the persisted decision, the validation switch that may override it, and the
     * verdict the hand-written contributor produced.
     *
     * @param key the manifest token of the entry
     * @param override the validation switch, or {@code null} when the entry reads none
     * @param persisted whether the persisted preference was on
     * @param overrideValue the switch value, or {@code null} when it was not set
     * @param expected the gate verdict
     */
    private record GateCase(String key, String override, boolean persisted, String overrideValue, boolean expected) {}

    /** Every gate shape the migration had to keep: override, force-on, own switch, derived default. */
    private static final List<GateCase> GATE_CASES = List.of(
            // A set validation switch overrides the persisted decision in both directions.
            new GateCase(
                    "verified-animation-acceleration",
                    AnimationAccelerationBridge.VALIDATION_PROPERTY,
                    false,
                    "true",
                    true),
            new GateCase(
                    "verified-animation-acceleration",
                    AnimationAccelerationBridge.VALIDATION_PROPERTY,
                    true,
                    "false",
                    false),
            new GateCase("verified-animation-baking", AnimationBakingBridge.VALIDATION_PROPERTY, false, "true", true),
            new GateCase("verified-animation-baking", AnimationBakingBridge.VALIDATION_PROPERTY, true, "false", false),
            new GateCase(
                    "verified-edit-drag-responsiveness",
                    EditDragResponsivenessBridge.VALIDATION_PROPERTY,
                    false,
                    "true",
                    true),
            new GateCase(
                    "verified-edit-drag-responsiveness",
                    EditDragResponsivenessBridge.VALIDATION_PROPERTY,
                    true,
                    "false",
                    false),
            new GateCase(
                    "verified-physics-acceleration",
                    PhysicsAccelerationBridge.VALIDATION_PROPERTY,
                    false,
                    "true",
                    true),
            new GateCase(
                    "verified-physics-acceleration",
                    PhysicsAccelerationBridge.VALIDATION_PROPERTY,
                    true,
                    "false",
                    false),
            new GateCase("verified-physics-viewer", PhysicsViewerBridge.VALIDATION_PROPERTY, false, "true", true),
            new GateCase("verified-physics-viewer", PhysicsViewerBridge.VALIDATION_PROPERTY, true, "false", false),
            new GateCase(
                    LINE_RENDERER_UPLOAD_SPLIT,
                    NativeOptimizationPolicy.LINE_RENDERER_UPLOAD_SPLIT_OVERRIDE,
                    false,
                    "true",
                    true),
            new GateCase(
                    LINE_RENDERER_UPLOAD_SPLIT,
                    NativeOptimizationPolicy.LINE_RENDERER_UPLOAD_SPLIT_OVERRIDE,
                    true,
                    "false",
                    false),
            // A validation switch only forces a hook on; it never turns a persisted preference off.
            new GateCase(UPLOAD_ELISION, SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY, false, "true", true),
            new GateCase(UPLOAD_ELISION, SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY, true, "false", true),
            new GateCase(MESH_SETUP_ELISION, NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE, false, "true", true),
            new GateCase(MESH_SETUP_ELISION, NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE, true, "false", true),
            new GateCase("verified-input-path", InputPathElisionTransformer.ENABLE_PROPERTY, false, "true", true),
            new GateCase("verified-input-path", InputPathElisionTransformer.ENABLE_PROPERTY, true, "false", true),
            new GateCase(
                    "verified-clip-mask-dedupe", ClipMaskDeduplicationBridge.VALIDATION_PROPERTY, false, "true", true),
            new GateCase(
                    "verified-extended-interpolation-incremental-setup",
                    ExtendedInterpolationSetupBridge.VALIDATION_PROPERTY,
                    false,
                    null,
                    false),
            new GateCase(
                    "verified-extended-interpolation-incremental-setup",
                    ExtendedInterpolationSetupBridge.VALIDATION_PROPERTY,
                    false,
                    "true",
                    true),
            new GateCase(
                    "verified-inspector-property-bypass",
                    InspectorPropertyBypassBridge.VALIDATION_PROPERTY,
                    false,
                    "true",
                    true),
            // A diagnostic probe is its own switch, so no persisted preference applies to it.
            new GateCase(
                    "verified-canvas-composite", CanvasCompositeElisionTransformer.ENABLE_PROPERTY, false, null, false),
            new GateCase(
                    "verified-canvas-composite",
                    CanvasCompositeElisionTransformer.ENABLE_PROPERTY,
                    false,
                    "true",
                    true),
            new GateCase("verified-gl-error-elision", GlGetErrorElisionTransformer.ENABLE_PROPERTY, false, null, false),
            new GateCase(
                    "verified-state-elision", RedundantStateElisionTransformer.ENABLE_PROPERTY, false, "true", true),
            // The sorting-info probe derives its default from the elisions whose state it reuses.
            new GateCase(SORTING_INFO_CACHE, null, true, null, true),
            new GateCase(SORTING_INFO_CACHE, null, false, null, false),
            // The clip-mask probe starts from a JVM property or a home marker, never a preference.
            new GateCase(CLIP_MASK_PROBE, ClipMaskProbeMethodTransformer.ENABLE_PROPERTY, true, null, false),
            new GateCase(CLIP_MASK_PROBE, ClipMaskProbeMethodTransformer.ENABLE_PROPERTY, true, "true", true));

    @Test
    void everyEntryKeepsTheGateOfTheContributorItReplaced() throws Exception {
        for (final GateCase gateCase : GATE_CASES) {
            setProperty(gateCase.override(), gateCase.overrideValue());
            final HookEnvironment environment = environment(gateCase.persisted());
            assertEquals(
                    gateCase.expected(),
                    entry(gateCase.key()).preference().test(environment),
                    gateCase.key() + " persisted=" + gateCase.persisted() + " override=" + gateCase.override() + "="
                            + gateCase.overrideValue());
            clearProperty(gateCase.override());
        }
    }

    @Test
    void everyEntryIsAdmittedOnlyAfterFullRuntimeAdmission() {
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            final DeclarativeHookContributor contributor = DeclarativeHookContributor.of(entry);
            assertTrue(contributor.admitted(HookEnvironments.admitted(true)), entry.key());
            assertFalse(contributor.admitted(HookEnvironments.admitted(false)), entry.key());
        }
    }

    @Test
    void aRefusedPreferenceNeverTouchesTheHost() throws Exception {
        final AtomicInteger instrumentationCalls = new AtomicInteger();
        final HookEnvironment environment = environment(instrumentationCalls, false);
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            assertNotNull(
                    DeclarativeHookContributor.of(entry).install(environment.forHook(entry.hookId())), entry.key());
            assertEquals(0, instrumentationCalls.get(), entry.key() + " read the host before its preference");
        }
    }

    @Test
    void aRequestedHookWithoutALocatedHostFailsClosed() throws Exception {
        setEveryValidationSwitch();
        final HookEnvironment environment = environment(new AtomicInteger(), true);
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            assertNotNull(
                    DeclarativeHookContributor.of(entry).install(environment.forHook(entry.hookId())), entry.key());
        }
        assertFalse(
                NativeOptimizationDiagnostics.snapshot().values().stream()
                        .anyMatch(status -> "installed".equals(status.state())),
                "no hook can prove an installation without a located host");
    }

    @Test
    void aDeclaredRelationRefusesWithItsOwnCode() throws Exception {
        final Map<String, Boolean> meshes = Map.of(
                OptimizationCatalog.MESH_SETUP_ELISION.key(), true,
                OptimizationCatalog.MODEL_UPDATE_SKIP.key(), false);
        install(MESH_SETUP_ELISION, meshes);
        assertEquals("modelUpdateSkip-disabled", reason(OptimizationCatalog.MESH_SETUP_ELISION));
        assertFalse(
                System.getProperties().containsKey(SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY),
                "a refused relation must not arm the bridge");

        final Map<String, Boolean> uploads = Map.of(
                OptimizationCatalog.UPLOAD_ELISION.key(), true,
                OptimizationCatalog.MODEL_UPDATE_SKIP.key(), true,
                OptimizationCatalog.UNIFORM_LOCATION_CACHE.key(), true);
        install(UPLOAD_ELISION, uploads);
        assertEquals("uniformLocationCache-enabled", reason(OptimizationCatalog.UPLOAD_ELISION));

        final Map<String, Boolean> collidingLegacy = Map.of(
                OptimizationCatalog.MODEL_OPEN_ACCELERATION.key(), true,
                OptimizationCatalog.RUNTIME_EXPORT_ACCELERATION.key(), true,
                OptimizationCatalog.IMAGE_ARCHIVE_REUSE.key(), true,
                OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE.key(), true,
                OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION.key(), true);
        install("verified-image-archive-reuse", collidingLegacy);
        assertEquals("modelOpenAcceleration-enabled", reason(OptimizationCatalog.IMAGE_ARCHIVE_REUSE));
        assertFalse(dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseBridge.enabledByPreference());

        install("verified-float-array-parse-cache", collidingLegacy);
        assertEquals("modelOpenAcceleration-enabled", reason(OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE));
        assertFalse(dev.turboism.adapter.cubism.optimization.serialization.FloatArrayParseBridge.enabledByPreference());

        install("verified-texture-upload-preparation", collidingLegacy);
        assertEquals("modelOpenAcceleration-enabled", reason(OptimizationCatalog.TEXTURE_UPLOAD_PREPARATION));
        assertFalse(
                dev.turboism.adapter.cubism.optimization.image.TextureUploadPreparationBridge.enabledByPreference());

        final Map<String, Boolean> exportOnlyLegacy = Map.of(
                OptimizationCatalog.MODEL_OPEN_ACCELERATION.key(), false,
                OptimizationCatalog.RUNTIME_EXPORT_ACCELERATION.key(), true,
                OptimizationCatalog.IMAGE_ARCHIVE_REUSE.key(), true,
                OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE.key(), true);
        install("verified-image-archive-reuse", exportOnlyLegacy);
        assertEquals("runtimeExportAcceleration-enabled", reason(OptimizationCatalog.IMAGE_ARCHIVE_REUSE));
        assertFalse(dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseBridge.enabledByPreference());

        install("verified-float-array-parse-cache", exportOnlyLegacy);
        assertEquals("runtimeExportAcceleration-enabled", reason(OptimizationCatalog.FLOAT_ARRAY_PARSE_CACHE));
        assertFalse(dev.turboism.adapter.cubism.optimization.serialization.FloatArrayParseBridge.enabledByPreference());
    }

    private static DeclarativeHooks.DeclarativeHook entry(final String key) {
        return DeclarativeHooks.byKey(key).orElseThrow(() -> new AssertionError("no entry declares " + key));
    }

    private void install(final String key, final Map<String, Boolean> choices) throws Exception {
        writeChoices(choices);
        final HookEnvironment environment = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .fullRuntimeAdmission(true)
                .instrumentation(failingInstrumentation(new AtomicInteger()))
                .build();
        // The handle is not closed: a close rewrites the reported reason with "closed", and the
        // refusal code is the behaviour this test pins.
        assertNotNull(DeclarativeHookContributor.of(entry(key)).install(environment));
    }

    private static String reason(final Optimization optimization) {
        return NativeOptimizationDiagnostics.snapshot().get(optimization).reason();
    }

    /** Every validation switch on, so each entry's gate decides without the persisted preference. */
    private void setEveryValidationSwitch() {
        for (final String property : List.of(
                AnimationAccelerationBridge.VALIDATION_PROPERTY,
                EditDragResponsivenessBridge.VALIDATION_PROPERTY,
                PhysicsAccelerationBridge.VALIDATION_PROPERTY,
                NativeOptimizationPolicy.LINE_RENDERER_UPLOAD_SPLIT_OVERRIDE,
                SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY,
                NativeOptimizationPolicy.MESH_SETUP_ELISION_OVERRIDE,
                InputPathElisionTransformer.ENABLE_PROPERTY,
                ClipMaskDeduplicationBridge.VALIDATION_PROPERTY,
                ExtendedInterpolationSetupBridge.VALIDATION_PROPERTY,
                InspectorPropertyBypassBridge.VALIDATION_PROPERTY,
                CanvasCompositeElisionTransformer.ENABLE_PROPERTY,
                GlGetErrorElisionTransformer.ENABLE_PROPERTY,
                RedundantStateElisionTransformer.ENABLE_PROPERTY,
                ClipMaskProbeMethodTransformer.ENABLE_PROPERTY)) {
            setProperty(property, "true");
        }
    }

    @Test
    void defaultEnabledHostResolvedHooksDeclareZeroPrecaptureTargets() throws Exception {
        final HookEnvironment defaultEnv = HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .fullRuntimeAdmission(true)
                .build();
        final List<String> offenders = new java.util.ArrayList<>();
        for (final DeclarativeHooks.DeclarativeHook entry : DeclarativeHooks.all()) {
            final HookContributor contributor = DeclarativeHookContributor.of(entry);
            assertEquals(
                    entry.hasPrecapture(),
                    contributor.hasPrecaptureTargets(),
                    "contributor.hasPrecaptureTargets() must match DeclarativeHook.hasPrecapture() for "
                            + entry.reportId());
            if (entry.preference().test(defaultEnv) && entry.hasPrecapture()) {
                offenders.add(entry.reportId());
            }
        }
        assertEquals(
                List.of(),
                offenders,
                "default-enabled HOST_RESOLVED hooks must use static JAR verification and load-time lazy weaving "
                        + "instead of withPrecapture/withValidatedPrecapture");
    }

    private HookEnvironment environment(final boolean persistedEnabled) throws Exception {
        return environment(new AtomicInteger(), persistedEnabled);
    }

    private HookEnvironment environment(final AtomicInteger instrumentationCalls, final boolean persistedEnabled)
            throws Exception {
        writeChoices(persistedEnabled);
        return HookEnvironment.builder()
                .options(AgentOptions.parse("home=" + home, home))
                .fullRuntimeAdmission(true)
                .instrumentation(failingInstrumentation(instrumentationCalls))
                .build();
    }

    /**
     * @param calls counts every instrumentation call, so a test can prove a refused hook never
     *     touched the host
     * @return an instrumentation that fails the test when a hook uses it
     */
    private Instrumentation failingInstrumentation(final AtomicInteger calls) {
        return (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {Instrumentation.class}, (proxy, method, args) -> {
                    calls.incrementAndGet();
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private void writeChoices(final boolean enabled) throws Exception {
        writeChoices(OptimizationCatalog.persisted().stream()
                .collect(Collectors.toMap(Optimization::key, optimization -> enabled)));
    }

    private void writeChoices(final Map<String, Boolean> overrides) throws Exception {
        final boolean fallback = false;
        final String launcher = OptimizationCatalog.persisted().stream()
                .filter(optimization -> optimization.access() == Optimization.Access.PERSISTED_LAUNCHER)
                .map(optimization ->
                        "\"" + optimization.key() + "\":" + overrides.getOrDefault(optimization.key(), fallback))
                .collect(Collectors.joining(","));
        final String root = OptimizationCatalog.persisted().stream()
                .filter(optimization -> optimization.access() == Optimization.Access.PERSISTED_ROOT)
                .map(optimization ->
                        "\"" + optimization.key() + "\":" + overrides.getOrDefault(optimization.key(), fallback))
                .collect(Collectors.joining(","));
        java.nio.file.Files.writeString(
                home.resolve("config.json"),
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,\"worktreeId\":\"declarative-hooks\","
                        + root + ",\"launcher\":{" + launcher + "}}");
    }

    private void setProperty(final String name, final String value) {
        if (name == null) return;
        previousProperties.putIfAbsent(name, System.getProperty(name));
        if (value == null) System.clearProperty(name);
        else System.setProperty(name, value);
    }

    private void clearProperty(final String name) {
        if (name == null) return;
        System.clearProperty(name);
    }
}
