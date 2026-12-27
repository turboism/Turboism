package dev.turboism.plugin.atlasdalsoo;

import dev.turboism.plugin.atlasdalsoo.layout.PolygonLayoutLockPreset;
import dev.turboism.plugin.atlasdalsoo.layout.PolygonLayoutSettings;
import dev.turboism.plugin.atlasdalsoo.layout.RectPathPolygonPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Polygon-aware texture-atlas packing on the ported MIT Dalsoo kernel.
 *
 * <p>Registers the {@code dalsoo} algorithm (polygon packing) in the shared
 * algorithm registry. The runtime dispatches native invocations through its
 * polygon entry with real outlines and owns validated writeback. Explicit
 * rectangle-only SDK calls use bounding-box outlines as a degraded mode.</p>
 */
public final class TextureAtlasDalsooPlugin implements TurboismPlugin {

    static final String DIALOG_ALGORITHM_KEY = "dev.turboism.texture-atlas.dialog.algorithm";
    static final String DIALOG_PARALLEL_KEY = "dev.turboism.texture-atlas.dialog.parallel";
    static final String DIALOG_QUALITY_KEY = "dev.turboism.texture-atlas.dialog.quality";
    static final String DIALOG_ROTATION_KEY = "dev.turboism.texture-atlas.dialog.rotation";
    static final String DIALOG_LOCK_PRESET_KEY = "dev.turboism.texture-atlas.dialog.lock-preset";
    static final String DIALOG_AUTO_SCALE_KEY = "dev.turboism.texture-atlas.dialog.auto-scale";
    static final String DIALOG_FIXED_SCALE_PERCENT_KEY = "dev.turboism.texture-atlas.dialog.fixed-scale-percent";
    static final String DIALOG_AUTO_SCALE_TOLERANCE_KEY = "dev.turboism.texture-atlas.dialog.auto-scale-tolerance";
    static final String DIALOG_AUTO_SCALE_MAX_TRY_KEY = "dev.turboism.texture-atlas.dialog.auto-scale-max-try";
    static final String DIALOG_KERNEL_KEY = "dev.turboism.texture-atlas.dialog.kernel";
    static final String ALGORITHM_DALSOO = "dalsoo";

    private PluginContext context;
    private boolean enabled;
    private final PolygonLayoutSettingsBinding settings = new PolygonLayoutSettingsBinding();
    private TextureAtlasPolygonAutoLayoutService polygonService;
    private RectPathPolygonPlanner rectPlanner;

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        if (!settings.init(context.config()).toCompletableFuture().join()) {
            throw new IllegalStateException("Atlas Dalsoo configuration schema registration failed.");
        }
        context.logger().info("Atlas Dalsoo polygon packing initialized");
    }

    @Override
    public void enable() {
        requireContext();
        if (!settings.enable().toCompletableFuture().join()) {
            throw new IllegalStateException("Atlas Dalsoo configuration could not be loaded.");
        }
        enabled = true;
        registerAlgorithm();
        publishDialogState();
        context.logger().info("Atlas Dalsoo polygon packing enabled");
    }

    private void registerAlgorithm() {
        try {
            final TextureAtlasLayoutAlgorithmRegistry registry =
                    context.cubism().textureAtlasAlgorithms();
            context.disposableScope()
                    .register(registry.register(new TextureAtlasLayoutAlgorithm(
                            ALGORITHM_DALSOO,
                            context.localization().text("texture-atlas.algorithm.dalsoo"),
                            true,
                            true,
                            registeredPlanner())));
        } catch (RuntimeException failure) {
            context.logger().warn("Atlas Dalsoo algorithm registration failed safely: " + failure);
        }
    }

    private TextureAtlasPolygonLayoutPlanner registeredPlanner() {
        return new TextureAtlasPolygonLayoutPlanner() {
            @Override
            public TextureAtlasPolygonPlan planPolygon(
                    final TextureAtlasPolygonLayoutSnapshot snapshot, final boolean parallel) {
                syncDialogState();
                return polygonService().planAutomaticLayout(snapshot, parallel);
            }

            @Override
            public TextureAtlasLayoutPlan plan(
                    final List<TextureAtlasLayoutItem> items, final TextureAtlasLayoutConstraints constraints) {
                return plan(items, constraints, false);
            }

            @Override
            public TextureAtlasLayoutPlan plan(
                    final List<TextureAtlasLayoutItem> items,
                    final TextureAtlasLayoutConstraints constraints,
                    final boolean parallel) {
                syncDialogState();
                return rectPlanner().plan(items, constraints, parallel);
            }
        };
    }

    private synchronized TextureAtlasPolygonAutoLayoutService polygonService() {
        requireContext();
        if (polygonService == null) {
            polygonService = new TextureAtlasPolygonAutoLayoutService(
                    context.cubism().textureAtlasPolygonLayouts(),
                    () -> settings.confirmed(),
                    message -> context.logger().info(message));
        }
        return polygonService;
    }

    private synchronized RectPathPolygonPlanner rectPlanner() {
        requireContext();
        if (rectPlanner == null) {
            rectPlanner = new RectPathPolygonPlanner(() -> settings.confirmed());
        }
        return rectPlanner;
    }

    private synchronized void clearServices() {
        polygonService = null;
        rectPlanner = null;
    }

    /**
     * Seeds the runtime-owned algorithm selection and connection-scoped dialog
     * options from persisted {@link PolygonLayoutSettings} without mutating
     * JVM-wide {@link System#getProperties()}.
     */
    private void publishDialogState() {
        final PolygonLayoutSettings confirmed = settings.confirmed();
        try {
            final TextureAtlasLayoutAlgorithmRegistry registry =
                    context.cubism().textureAtlasAlgorithms();
            registry.selectIfUnset(new TextureAtlasLayoutSelection(ALGORITHM_DALSOO, confirmed.parallel()));
            registry.seedDialogOptions(dialogOptionsFor(confirmed));
        } catch (RuntimeException failure) {
            context.logger().warn("Atlas Dalsoo selection hand-off skipped safely: " + failure);
        }
    }

    private static Map<String, String> dialogOptionsFor(final PolygonLayoutSettings confirmed) {
        final Map<String, String> options = new LinkedHashMap<>();
        options.put(DIALOG_QUALITY_KEY, confirmed.quality().name());
        options.put(DIALOG_ROTATION_KEY, confirmed.rotation().name());
        options.put(DIALOG_LOCK_PRESET_KEY, confirmed.lockPreset().name());
        options.put(DIALOG_AUTO_SCALE_KEY, String.valueOf(confirmed.automaticScale()));
        options.put(DIALOG_FIXED_SCALE_PERCENT_KEY, String.valueOf((int) Math.round(confirmed.fixedScale() * 100)));
        options.put(DIALOG_AUTO_SCALE_TOLERANCE_KEY, String.valueOf((int)
                Math.round(confirmed.autoScaleTolerance() * 1000)));
        options.put(DIALOG_AUTO_SCALE_MAX_TRY_KEY, String.valueOf(confirmed.autoScaleMaxTry()));
        options.put(DIALOG_KERNEL_KEY, confirmed.useAbey() ? "abey" : "dalalah");
        return Map.copyOf(options);
    }

    /**
     * Reads the dialog bridge values (malformed values fall back to the
     * confirmed setting) and persists the merged policy.
     */
    private void syncDialogState() {
        final PolygonLayoutSettings confirmed = settings.confirmed();
        final Map<String, String> dialogOptions = currentDialogOptions();
        final String kernel = optionValue(dialogOptions, DIALOG_KERNEL_KEY);
        final int tolerancePermille = intProperty(dialogOptions, DIALOG_AUTO_SCALE_TOLERANCE_KEY, 0, 1000, (int)
                Math.round(confirmed.autoScaleTolerance() * 1000));
        final PolygonLayoutSettings merged = new PolygonLayoutSettings(
                confirmed.backend(),
                enumProperty(dialogOptions, DIALOG_ROTATION_KEY, TextureAtlasRotationMode.class, confirmed.rotation()),
                enumProperty(
                        dialogOptions,
                        DIALOG_QUALITY_KEY,
                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality.class,
                        confirmed.quality()),
                booleanProperty(dialogOptions, DIALOG_AUTO_SCALE_KEY, confirmed.automaticScale()),
                intProperty(dialogOptions, DIALOG_FIXED_SCALE_PERCENT_KEY, 1, 800, (int)
                                Math.round(confirmed.fixedScale() * 100))
                        / 100.0,
                "abey".equalsIgnoreCase(kernel)
                        ? true
                        : "dalalah".equalsIgnoreCase(kernel) ? false : confirmed.useAbey(),
                booleanProperty(dialogOptions, DIALOG_PARALLEL_KEY, confirmed.parallel()),
                enumProperty(
                        dialogOptions, DIALOG_LOCK_PRESET_KEY, PolygonLayoutLockPreset.class, confirmed.lockPreset()),
                tolerancePermille <= 0
                        ? PolygonLayoutSettings.DEFAULT_AUTO_SCALE_TOLERANCE
                        : tolerancePermille / 1000.0,
                intProperty(dialogOptions, DIALOG_AUTO_SCALE_MAX_TRY_KEY, 0, 64, confirmed.autoScaleMaxTry()),
                confirmed.itemPolicies());
        // join so the layout below observes the merged policy
        settings.update(merged).toCompletableFuture().join();
        if (context != null && context.localization().contains("texture-atlas.dalsoo.policy")) {
            context.logger()
                    .info(context.localization()
                            .format(
                                    "texture-atlas.dalsoo.policy",
                                    merged.rotation().name(),
                                    merged.lockPreset().name(),
                                    merged.automaticScale() ? "auto" : String.valueOf(merged.fixedScale()),
                                    merged.useAbey() ? "abey" : "dalalah",
                                    String.valueOf(merged.parallel())));
        }
    }

    private Map<String, String> currentDialogOptions() {
        if (context == null) {
            return Map.of();
        }
        try {
            final Map<String, String> options =
                    context.cubism().textureAtlasAlgorithms().dialogOptions();
            return options == null ? Map.of() : options;
        } catch (RuntimeException failure) {
            return Map.of();
        }
    }

    private static String optionValue(final Map<String, String> dialogOptions, final String key) {
        final String systemValue = System.getProperty(key);
        return systemValue != null ? systemValue : dialogOptions.get(key);
    }

    private static boolean booleanProperty(
            final Map<String, String> dialogOptions, final String key, final boolean fallback) {
        final String value = optionValue(dialogOptions, key);
        if (value == null) {
            return fallback;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    private static int intProperty(
            final Map<String, String> dialogOptions,
            final String key,
            final int min,
            final int max,
            final int fallback) {
        final String value = optionValue(dialogOptions, key);
        if (value == null) {
            return fallback;
        }
        try {
            final int parsed = Integer.parseInt(value.trim());
            return parsed >= min && parsed <= max ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static <E extends Enum<E>> E enumProperty(
            final Map<String, String> dialogOptions, final String key, final Class<E> type, final E fallback) {
        final String value = optionValue(dialogOptions, key);
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    /** Persists an externally produced policy update. */
    void updateSettings(final PolygonLayoutSettings value) {
        settings.update(value);
    }

    /** The last confirmed (persisted or defaulted) layout policy. */
    PolygonLayoutSettings confirmedSettings() {
        return settings.confirmed();
    }

    @Override
    public void disable() {
        enabled = false;
        settings.disable();
        clearServices();
    }

    @Override
    public void shutdown() {
        enabled = false;
        settings.shutdown();
        context = null;
        clearServices();
    }

    boolean isEnabled() {
        return enabled;
    }

    private void requireContext() {
        if (context == null) {
            throw new IllegalStateException("Atlas Dalsoo plugin must be initialized before enable.");
        }
    }
}
