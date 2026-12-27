package dev.turboism.plugin.atlasdalsoo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.atlasdalsoo.layout.PolygonLayoutLockPreset;
import dev.turboism.plugin.atlasdalsoo.layout.PolygonLayoutSettings;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Dialog bridge state: publish seeds the runtime properties from persisted
 * settings and sync merges dialog edits back into the confirmed policy.
 */
class TextureAtlasDalsooPluginDialogStateTest {

    private static final String LEGACY_CALLBACK_KEY = "dev.turboism.texture-atlas.auto-layout.callback";

    private static final String[] BRIDGE_KEYS = {
        TextureAtlasDalsooPlugin.DIALOG_ALGORITHM_KEY,
        TextureAtlasDalsooPlugin.DIALOG_PARALLEL_KEY,
        TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY,
        TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY,
        TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY,
        TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_KEY,
        TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY,
        TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_TOLERANCE_KEY,
        TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY,
        TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY,
        LEGACY_CALLBACK_KEY
    };

    @AfterEach
    void clearBridge() {
        for (final String key : BRIDGE_KEYS) {
            System.getProperties().remove(key);
        }
    }

    @Test
    void enableSelectsDalsooAndSeedsDialogOptionsWithoutPublishingSystemProperties() {
        final var context = new ShellPluginContext();
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            assertEquals(
                    new TextureAtlasLayoutSelection(TextureAtlasDalsooPlugin.ALGORITHM_DALSOO, false),
                    context.algorithms.selection());
            assertEquals(
                    Map.of(
                            TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY,
                            "BALANCED",
                            TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY,
                            "QUARTER",
                            TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY,
                            "NONE",
                            TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_KEY,
                            "true",
                            TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY,
                            "100",
                            TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_TOLERANCE_KEY,
                            "5",
                            TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY,
                            "0",
                            TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY,
                            "abey"),
                    context.algorithms.dialogOptions());
            for (final String key : BRIDGE_KEYS) {
                assertNull(System.getProperty(key), "enable() must not write global property " + key);
                assertNull(System.getProperties().get(key), "enable() must not write global property " + key);
            }
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void enableSeedsAllEightPersistedPolygonDialogOptionsIntoRegistryWithoutTouchingSystemProperties() {
        final var context = new ShellPluginContext();
        final var persisted = new PolygonLayoutSettings(
                TextureAtlasLayoutBackend.DALSOO_POLYGON,
                TextureAtlasRotationMode.FREE,
                TextureAtlasLayoutQuality.DENSE,
                false,
                1.5,
                false,
                true,
                PolygonLayoutLockPreset.ANGLE_SCALE,
                0.02,
                7,
                Map.of());
        final var writer = new PolygonLayoutSettingsBinding();
        writer.init(context.config).toCompletableFuture().join();
        assertTrue(writer.enable().toCompletableFuture().join());
        writer.update(persisted).toCompletableFuture().join();
        writer.shutdown();

        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            assertEquals(
                    new TextureAtlasLayoutSelection(TextureAtlasDalsooPlugin.ALGORITHM_DALSOO, true),
                    context.algorithms.selection());
            final Map<String, String> dialogOptions = context.algorithms.dialogOptions();
            assertEquals("FREE", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY));
            assertEquals("DENSE", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY));
            assertEquals("ANGLE_SCALE", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY));
            assertEquals("false", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_KEY));
            assertEquals("150", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY));
            assertEquals("20", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_TOLERANCE_KEY));
            assertEquals("7", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY));
            assertEquals("dalalah", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY));
            assertEquals(8, dialogOptions.size());
            for (final String key : BRIDGE_KEYS) {
                assertNull(System.getProperty(key), "enable() must not write global property " + key);
                assertNull(System.getProperties().get(key), "enable() must not write global property " + key);
            }
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void enablePreservesPreexistingDialogOptionsInRegistry() {
        final var context = new ShellPluginContext();
        context.algorithms.seedDialogOptions(Map.of(
                TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY, "NONE",
                TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY, "dalalah"));
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            final Map<String, String> dialogOptions = context.algorithms.dialogOptions();
            assertEquals("NONE", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY));
            assertEquals("dalalah", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY));
            assertEquals("BALANCED", dialogOptions.get(TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY));
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void syncReadsDialogOptionsFromRegistryWhenSystemPropertiesAreUnset() {
        final var context = new ShellPluginContext();
        context.algorithms.seedDialogOptions(Map.of(
                TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY,
                "FREE",
                TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY,
                "DENSE",
                TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY,
                "ANGLE_SCALE",
                TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_KEY,
                "false",
                TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY,
                "150",
                TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_TOLERANCE_KEY,
                "20",
                TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY,
                "7",
                TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY,
                "dalalah"));
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            invokeRegisteredPlanner(context);
            final PolygonLayoutSettings confirmed = plugin.confirmedSettings();
            assertEquals(TextureAtlasRotationMode.FREE, confirmed.rotation());
            assertEquals(TextureAtlasLayoutQuality.DENSE, confirmed.quality());
            assertEquals(PolygonLayoutLockPreset.ANGLE_SCALE, confirmed.lockPreset());
            assertFalse(confirmed.automaticScale());
            assertEquals(1.5, confirmed.fixedScale(), 1e-9);
            assertEquals(0.02, confirmed.autoScaleTolerance(), 1e-9);
            assertEquals(7, confirmed.autoScaleMaxTry());
            assertFalse(confirmed.useAbey());
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void enablePreservesExistingAlgorithmSelection() {
        final var context = new ShellPluginContext();
        final var prior = new TextureAtlasLayoutSelection("other-algorithm", true);
        context.algorithms.select(prior);
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            assertEquals(prior, context.algorithms.selection());
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void registeredPlannerReadsDialogSettingsAndRealPolygonSnapshot() {
        final var context = new ShellPluginContext();
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            System.setProperty(TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY, "FREE");
            System.setProperty(TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY, "dalalah");
            final var planner = context.algorithms.find("dalsoo").orElseThrow().planner();
            assertTrue(planner instanceof TextureAtlasPolygonLayoutPlanner);
            final var snapshot = new TextureAtlasPolygonLayoutSnapshot(
                    new TextureAtlasLayoutTarget() {},
                    "doc",
                    "model",
                    "atlas",
                    new TextureAtlasPolygonConstraints(
                            40,
                            40,
                            0,
                            TextureAtlasRotationMode.FREE,
                            1,
                            TextureAtlasLayoutBackend.DALSOO_POLYGON,
                            TextureAtlasLayoutQuality.FAST),
                    List.of(new TextureAtlasPolygonItem(
                            "thin",
                            42,
                            10,
                            TextureAtlasOutline.rect(42, 10),
                            TextureAtlasItemLayoutPolicy.participating("thin"),
                            TextureAtlasOutlineSource.DRAW_DATA_SHAPES,
                            null,
                            false)),
                    null);
            final var plan = ((TextureAtlasPolygonLayoutPlanner) planner).planPolygon(snapshot, false);
            assertEquals(
                    TextureAtlasRotationMode.FREE, plugin.confirmedSettings().rotation());
            assertEquals(1, plan.scale(), 1e-9, "issued fixed scale must win over automatic plugin scale");
            assertTrue(plan.overflowTextureIds().isEmpty());
            final double angle =
                    Math.abs(plan.placementFor("thin").orElseThrow().angleDeg() % 90);
            assertTrue(angle > 1e-6 && angle < 90 - 1e-6);
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void syncPersistsDialogValuesIntoConfirmedSettings() {
        final var context = new ShellPluginContext();
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY, "FREE");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_QUALITY_KEY, "DENSE");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY, "ANGLE_SCALE");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_KEY, "false");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY, "150");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_TOLERANCE_KEY, "20");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY, "7");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY, "dalalah");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_PARALLEL_KEY, "true");

            invokeRegisteredPlanner(context);

            final PolygonLayoutSettings confirmed = plugin.confirmedSettings();
            assertEquals(TextureAtlasRotationMode.FREE, confirmed.rotation());
            assertEquals(TextureAtlasLayoutQuality.DENSE, confirmed.quality());
            assertEquals(PolygonLayoutLockPreset.ANGLE_SCALE, confirmed.lockPreset());
            assertFalse(confirmed.automaticScale());
            assertEquals(1.5, confirmed.fixedScale(), 1e-9);
            assertEquals(0.02, confirmed.autoScaleTolerance(), 1e-9);
            assertEquals(7, confirmed.autoScaleMaxTry());
            assertFalse(confirmed.useAbey());
            assertTrue(confirmed.parallel());

            // persisted: a fresh binding over the same registry reloads them
            final var reloaded = new PolygonLayoutSettingsBinding();
            reloaded.init(context.config).toCompletableFuture().join();
            assertTrue(reloaded.enable().toCompletableFuture().join());
            assertEquals(confirmed, reloaded.confirmed());
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void malformedDialogValuesKeepConfirmedSettings() {
        final var context = new ShellPluginContext();
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            final PolygonLayoutSettings before = plugin.confirmedSettings();
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_ROTATION_KEY, "SIDEWAYS");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_LOCK_PRESET_KEY, "EVERYTHING");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_FIXED_SCALE_PERCENT_KEY, "9999");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_AUTO_SCALE_MAX_TRY_KEY, "-3");
            System.getProperties().put(TextureAtlasDalsooPlugin.DIALOG_KERNEL_KEY, "bogus");

            invokeRegisteredPlanner(context);

            assertEquals(before, plugin.confirmedSettings());
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void enableDoesNotPublishLegacyAutoLayoutCallback() {
        final var context = new ShellPluginContext();
        final var plugin = new TextureAtlasDalsooPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            assertTrue(context.algorithms
                    .find(TextureAtlasDalsooPlugin.ALGORITHM_DALSOO)
                    .isPresent());
            assertNull(System.getProperties().get(LEGACY_CALLBACK_KEY));
            assertNull(System.getProperty(LEGACY_CALLBACK_KEY));
        } finally {
            plugin.shutdown();
        }
    }

    private static void invokeRegisteredPlanner(final ShellPluginContext context) {
        final var planner = context.algorithms
                .find(TextureAtlasDalsooPlugin.ALGORITHM_DALSOO)
                .orElseThrow()
                .planner();
        assertTrue(planner instanceof TextureAtlasPolygonLayoutPlanner);
        final var snapshot = new TextureAtlasPolygonLayoutSnapshot(
                new TextureAtlasLayoutTarget() {},
                "doc",
                "model",
                "atlas",
                new TextureAtlasPolygonConstraints(
                        40,
                        40,
                        0,
                        TextureAtlasRotationMode.QUARTER,
                        1,
                        TextureAtlasLayoutBackend.DALSOO_POLYGON,
                        TextureAtlasLayoutQuality.FAST),
                List.of(new TextureAtlasPolygonItem(
                        "item",
                        10,
                        10,
                        TextureAtlasOutline.rect(10, 10),
                        TextureAtlasItemLayoutPolicy.participating("item"),
                        TextureAtlasOutlineSource.DRAW_DATA_SHAPES,
                        null,
                        false)),
                null);
        ((TextureAtlasPolygonLayoutPlanner) planner).planPolygon(snapshot, false);
    }

    private static final class ShellPluginContext extends FakePluginContext {
        private final List<String> infoMessages = new ArrayList<>();
        private final PluginLogger logger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {
                infoMessages.add(message);
            }

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {}

            @Override
            public void error(final String message, final Throwable throwable) {}
        };
        private final InMemoryConfigRegistry config = new InMemoryConfigRegistry();
        private final TextureAtlasLayoutAlgorithmRegistry algorithms = new TestAlgorithmRegistry();
        private final DisposableScope scope = new DisposableScope();

        ShellPluginContext() {
            super(FakePluginContext.builder().localization(passThroughLocalization()));
        }

        @Override
        public PluginLogger logger() {
            return logger;
        }

        @Override
        public InMemoryConfigRegistry config() {
            return config;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public CubismFacade cubism() {
            return new CubismFacade() {
                @Override
                public dev.turboism.sdk.cubism.CubismRuntimeSnapshot runtime() {
                    throw unused();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.ProjectSnapshot> activeProject() {
                    return Optional.empty();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.DocumentSnapshot> activeDocument() {
                    return Optional.empty();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.ModelSnapshot> activeModel() {
                    return Optional.empty();
                }

                @Override
                public boolean isHostPresent() {
                    return false;
                }

                @Override
                public TextureAtlasLayoutService textureAtlasLayouts() {
                    return new TextureAtlasLayoutService() {
                        @Override
                        public Optional<TextureAtlasLayoutSnapshot> current() {
                            return Optional.empty();
                        }

                        @Override
                        public TextureAtlasLayoutApplyResult apply(
                                final TextureAtlasLayoutTarget target, final TextureAtlasLayoutPlan plan) {
                            return TextureAtlasLayoutApplyResult.failed(
                                    TextureAtlasLayoutFailureCode.PLAN_INVALID, "no snapshot");
                        }
                    };
                }

                @Override
                public TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
                    return new TextureAtlasPolygonLayoutService() {
                        @Override
                        public Optional<TextureAtlasPolygonLayoutSnapshot> currentPolygon() {
                            return Optional.empty();
                        }

                        @Override
                        public TextureAtlasLayoutApplyResult apply(
                                final TextureAtlasLayoutTarget target, final TextureAtlasPolygonPlan plan) {
                            return TextureAtlasLayoutApplyResult.failed(
                                    TextureAtlasLayoutFailureCode.PLAN_INVALID, "no snapshot");
                        }
                    };
                }

                @Override
                public TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
                    return algorithms;
                }
            };
        }

        private static UnsupportedOperationException unused() {
            return new UnsupportedOperationException("not used by this test");
        }
    }

    private static final class TestAlgorithmRegistry implements TextureAtlasLayoutAlgorithmRegistry {
        private final Map<String, TextureAtlasLayoutAlgorithm> algorithms = new LinkedHashMap<>();
        private final Map<String, String> dialogOptions = new LinkedHashMap<>();
        private TextureAtlasLayoutSelection selection = TextureAtlasLayoutSelection.nativeDefault();
        private boolean selectionSet;

        @Override
        public Registration register(final TextureAtlasLayoutAlgorithm algorithm) {
            algorithms.put(algorithm.id(), algorithm);
            return () -> algorithms.remove(algorithm.id(), algorithm);
        }

        @Override
        public Optional<TextureAtlasLayoutAlgorithm> find(final String id) {
            return Optional.ofNullable(algorithms.get(id));
        }

        @Override
        public List<TextureAtlasLayoutAlgorithm> algorithms() {
            return List.copyOf(algorithms.values());
        }

        @Override
        public TextureAtlasLayoutSelection selection() {
            return selection;
        }

        @Override
        public void select(final TextureAtlasLayoutSelection selection) {
            this.selection = selection;
            this.selectionSet = true;
        }

        @Override
        public boolean selectIfUnset(final TextureAtlasLayoutSelection selection) {
            if (selectionSet) {
                return false;
            }
            this.selection = selection;
            this.selectionSet = true;
            return true;
        }

        @Override
        public Map<String, String> dialogOptions() {
            return Map.copyOf(dialogOptions);
        }

        @Override
        public void seedDialogOptions(final Map<String, String> options) {
            for (final Map.Entry<String, String> entry : options.entrySet()) {
                dialogOptions.putIfAbsent(entry.getKey(), entry.getValue());
            }
        }
    }
}
