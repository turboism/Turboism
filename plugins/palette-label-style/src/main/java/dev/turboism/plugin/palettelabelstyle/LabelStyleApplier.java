package dev.turboism.plugin.palettelabelstyle;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.appearance.model.DeformerAppearance;
import dev.turboism.sdk.ui.appearance.model.DrawableAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import dev.turboism.sdk.ui.appearance.model.PartAppearance;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Applies label text/background colors to palette objects selected in context menus.
 *
 * <p>Overrides flow through {@link PaletteEntry} and are tracked per
 * {@code (palette, objectId, property)} so {@code none} can close the active
 * registration. Deformer label backgrounds on the Deformer tab use the native
 * {@code setNativeLabelColor} mechanism (host-persisted, untracked).</p>
 */
public final class LabelStyleApplier {

    /**
     * One user color choice: a preset key ({@code none} included) or a custom color.
     *
     * @param key the key
     * @param color the color
     */
    public record ColorChoice(String key, Optional<UiColor> color) {

        /**
         * Creates a new {@code ColorChoice} instance.
         *
         * @param key the key
         * @param color the color
         */
        public ColorChoice {
            Objects.requireNonNull(key, "key");
            color = Objects.requireNonNull(color, "color");
        }

        /**
         * @return the choice meaning "no override"; applying it closes any active
         *     registration for the property rather than setting a color
         */
        public static ColorChoice none() {
            return new ColorChoice(LabelStylePresets.NONE_KEY, Optional.empty());
        }

        /**
         * @param key preset identifier from {@link LabelStylePresets}
         * @return a choice carrying the preset's color, or no color when the key is
         *     unknown, which applies as a clear
         */
        public static ColorChoice preset(final String key) {
            return new ColorChoice(key, LabelStylePresets.colorFor(key));
        }

        /**
         * @param color color the user picked directly
         * @return a choice keyed as custom, carrying that exact color
         */
        public static ColorChoice custom(final UiColor color) {
            return new ColorChoice(LabelStylePresets.CUSTOM_KEY, Optional.of(color));
        }
    }

    /** Persistence callback: empty hex clears the entry. */
    public interface ColorSink {
        /**
         * Persists the override applied to one palette object.
         *
         * @param palette the palette tab the object was styled in
         * @param objectId the styled object's id
         * @param property the styled property ({@code text} or {@code background})
         * @param hex the applied color as hex text, or empty to clear the persisted entry
         */
        void save(Location palette, String objectId, String property, Optional<String> hex);
    }

    /** Noop sink. */
    public static final ColorSink NOOP_SINK = (palette, objectId, property, hex) -> {};

    private final Map<String, Registration> active = new HashMap<>();

    /**
     * Active override registrations keyed by {@code <PALETTE>:<objectId>:<property>}.
     *
     * @return the active registrations
     */
    public Map<String, Registration> activeRegistrations() {
        return Map.copyOf(active);
    }

    /**
     * Applies a choice to every item of the selection.
     *
     * @param model the model
     * @param selection the selection
     * @param property the property
     * @param choice the choice
     * @param sink the sink
     */
    public void apply(
            final CubismModel model,
            final ContextMenuSelection selection,
            final String property,
            final ColorChoice choice,
            final ColorSink sink) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(selection, "selection");
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final ModelIndex index = index(model);
            for (final ContextMenuSelection.Item item : selection.items()) {
                applyOne(index, selection.location(), item.kind(), item.id(), property, choice, sink);
            }
        }
    }

    /**
     * Replays one persisted entry, resolving the object kind by model membership.
     *
     * @param model the model
     * @param palette the palette
     * @param objectId the object id
     * @param property the property
     * @param color the color
     * @param sink the sink
     */
    public void replay(
            final CubismModel model,
            final Location palette,
            final String objectId,
            final String property,
            final UiColor color,
            final ColorSink sink) {
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            replay(index(model), palette, objectId, property, color, sink);
        }
    }

    /** Replays one persisted entry using a shared per-family ID lookup index. */
    void replay(
            final ModelIndex index,
            final Location palette,
            final String objectId,
            final String property,
            final UiColor color,
            final ColorSink sink) {
        final ObjectKind kind = resolveKind(index, palette, objectId);
        if (kind != null) {
            applyOne(index, palette, kind, objectId, property, ColorChoice.custom(color), sink);
        }
    }

    /** Creates a lazy per-family ID lookup index for one replay or apply batch. */
    static ModelIndex index(final CubismModel model) {
        return new ModelIndex(Objects.requireNonNull(model, "model"));
    }

    /** Closes every tracked override registration (model/project switch). */
    public void clearAll() {
        for (final Registration registration : active.values()) {
            closeQuietly(registration);
        }
        active.clear();
    }

    private void applyOne(
            final ModelIndex index,
            final Location location,
            final ObjectKind kind,
            final String objectId,
            final String property,
            final ColorChoice choice,
            final ColorSink sink) {
        switch (location) {
            case DEFORMER_TAB -> {
                switch (kind) {
                    case WARP_DEFORMER, ROTATION_DEFORMER -> {
                        final Optional<Deformer> deformer = index.deformer(objectId);
                        if (deformer.isPresent()) {
                            if (LabelStylePersistence.PROPERTY_TEXT.equals(property)) {
                                // The Deformer tab's tree column renders Palette.DEFORMER_PART
                                // (partPaletteEntry); Palette.DEFORMER only colors control cells.
                                override(
                                        deformer.orElseThrow().ui().partPaletteEntry(),
                                        location,
                                        objectId,
                                        property,
                                        choice,
                                        sink);
                            } else {
                                // Label color: native label color only (shows as the left color
                                // indicator in the Parts palette, host-persisted). It must not
                                // paint the row's text background in the Deformer tab.
                                setNativeLabelColor(deformer.orElseThrow(), choice);
                            }
                        }
                    }
                    case ART_MESH -> {
                        final Optional<Drawable> drawable = index.drawable(objectId);
                        if (drawable.isPresent()) {
                            if (LabelStylePersistence.PROPERTY_TEXT.equals(property)) {
                                // The Deformer tab's tree column renders Palette.DEFORMER_PART
                                // (partPaletteEntry), shared with the Parts tab for the same object.
                                override(
                                        drawable.orElseThrow().ui().partPaletteEntry(),
                                        location,
                                        objectId,
                                        property,
                                        choice,
                                        sink);
                            } else {
                                // Label color: native label color only (leftmost control column,
                                // same semantics as the Parts tab's native label-color menu).
                                setNativeLabelColor(drawable.orElseThrow(), choice);
                            }
                        }
                    }
                    default -> {}
                }
            }
            case PART_TAB -> {
                final Optional<PaletteEntry> entry;
                switch (kind) {
                    case PART, PART_FOLDER ->
                        entry = index.part(objectId).map(Part::ui).flatMap(PartAppearance::partPaletteEntry);
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        entry = index.deformer(objectId)
                                .map(Deformer::ui)
                                .flatMap(DeformerAppearance::partPaletteEntry);
                    case ART_MESH ->
                        entry = index.drawable(objectId)
                                .map(Drawable::ui)
                                .flatMap(DrawableAppearance::partPaletteEntry);
                    default -> entry = Optional.empty();
                }
                override(entry, location, objectId, property, choice, sink);
            }
            case PARAMETER_TAB -> {
                final Optional<PaletteEntry> entry;
                switch (kind) {
                    case PARAMETER ->
                        entry = index.parameter(objectId)
                                .map(Parameter::ui)
                                .flatMap(ParameterAppearance::parameterPaletteEntry);
                    case PARAMETER_FOLDER ->
                        entry = index.parameterGroup(objectId)
                                .map(ParameterGroup::ui)
                                .flatMap(ParameterGroupAppearance::parameterPaletteEntry);
                    default -> entry = Optional.empty();
                }
                override(entry, location, objectId, property, choice, sink);
            }
            default -> {}
        }
    }

    private void override(
            final Optional<PaletteEntry> entry,
            final Location palette,
            final String objectId,
            final String property,
            final ColorChoice choice,
            final ColorSink sink) {
        if (entry.isEmpty()) {
            return;
        }
        final String key = LabelStylePersistence.key(palette, objectId, property);
        closeActive(key);
        if (choice.color().isEmpty()) {
            sink.save(palette, objectId, property, Optional.empty());
            return;
        }
        final UiColor color = choice.color().orElseThrow();
        final Registration registration = LabelStylePersistence.PROPERTY_TEXT.equals(property)
                ? entry.orElseThrow().overrideTextColor(color)
                : entry.orElseThrow().overrideBackgroundColor(color);
        active.put(key, registration);
        sink.save(palette, objectId, property, Optional.of(LabelStylePresets.toHex(color)));
    }

    private void setNativeLabelColor(final Deformer deformer, final ColorChoice choice) {
        deformer.ui().setNativeLabelColor(nativeLabelColor(choice));
    }

    private void setNativeLabelColor(final Drawable drawable, final ColorChoice choice) {
        drawable.ui().setNativeLabelColor(nativeLabelColor(choice));
    }

    private static NativeLabelColor nativeLabelColor(final ColorChoice choice) {
        if (LabelStylePresets.CUSTOM_KEY.equals(choice.key())) {
            return new NativeLabelColor.Custom(choice.color().orElseThrow());
        }
        if (choice.color().isPresent()) {
            return new NativeLabelColor.Preset(
                    LabelStylePresets.nativePresetFor(choice.key()).orElseThrow());
        }
        return new NativeLabelColor.Default();
    }

    private void closeActive(final String key) {
        final Registration previous = active.remove(key);
        if (previous != null) {
            closeQuietly(previous);
        }
    }

    private static void closeQuietly(final Registration registration) {
        try {
            registration.close();
        } catch (Exception ignored) {
        }
    }

    private static ObjectKind resolveKind(final ModelIndex index, final Location palette, final String objectId) {
        return switch (palette) {
            case DEFORMER_TAB ->
                index.hasDeformer(objectId)
                        ? ObjectKind.WARP_DEFORMER
                        : index.hasDrawable(objectId) ? ObjectKind.ART_MESH : null;
            case PART_TAB ->
                index.hasPart(objectId)
                        ? ObjectKind.PART
                        : index.hasDeformer(objectId)
                                ? ObjectKind.WARP_DEFORMER
                                : index.hasDrawable(objectId) ? ObjectKind.ART_MESH : null;
            case PARAMETER_TAB ->
                index.hasParameterGroup(objectId)
                        ? ObjectKind.PARAMETER_FOLDER
                        : index.hasParameter(objectId) ? ObjectKind.PARAMETER : null;
            default -> null;
        };
    }

    /** Lazy per-family ID lookup maps so batch replay scans each model collection at most once. */
    static final class ModelIndex {
        private final CubismModel model;
        private Map<String, Part> parts;
        private Map<String, Deformer> deformers;
        private Map<String, Drawable> drawables;
        private Map<String, Parameter> parameters;
        private Map<String, ParameterGroup> parameterGroups;

        private ModelIndex(final CubismModel model) {
            this.model = model;
        }

        private boolean hasPart(final String id) {
            return parts().containsKey(id);
        }

        private Optional<Part> part(final String id) {
            return Optional.ofNullable(parts().get(id));
        }

        private boolean hasDeformer(final String id) {
            return deformers().containsKey(id);
        }

        private Optional<Deformer> deformer(final String id) {
            return Optional.ofNullable(deformers().get(id));
        }

        private boolean hasDrawable(final String id) {
            return drawables().containsKey(id);
        }

        private Optional<Drawable> drawable(final String id) {
            return Optional.ofNullable(drawables().get(id));
        }

        private boolean hasParameter(final String id) {
            return parameters().containsKey(id);
        }

        private Optional<Parameter> parameter(final String id) {
            return Optional.ofNullable(parameters().get(id));
        }

        private boolean hasParameterGroup(final String id) {
            return parameterGroups().containsKey(id);
        }

        private Optional<ParameterGroup> parameterGroup(final String id) {
            return Optional.ofNullable(parameterGroups().get(id));
        }

        private Map<String, Part> parts() {
            if (parts == null) {
                parts = indexById(model.parts().all(), part -> part.id().value());
            }
            return parts;
        }

        private Map<String, Deformer> deformers() {
            if (deformers == null) {
                deformers = indexById(
                        model.deformers().all(), deformer -> deformer.id().value());
            }
            return deformers;
        }

        private Map<String, Drawable> drawables() {
            if (drawables == null) {
                drawables = indexById(
                        model.drawables().all(), drawable -> drawable.id().value());
            }
            return drawables;
        }

        private Map<String, Parameter> parameters() {
            if (parameters == null) {
                parameters = indexById(
                        model.parameters().all(), parameter -> parameter.id().value());
            }
            return parameters;
        }

        private Map<String, ParameterGroup> parameterGroups() {
            if (parameterGroups == null) {
                parameterGroups = indexById(
                        model.parameterGroups().all(), group -> group.id().value());
            }
            return parameterGroups;
        }

        private static <T> Map<String, T> indexById(
                final List<T> objects, final java.util.function.Function<T, String> idExtractor) {
            final Map<String, T> map = new HashMap<>(objects.size());
            for (final T object : objects) {
                map.putIfAbsent(idExtractor.apply(object), object);
            }
            return map;
        }
    }
}
