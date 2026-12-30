package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Shared factory helpers for building {@link SettingsContribution} controls backed either by a
 * {@link ConfigRevisionBridge} or by explicit {@link SettingsBinding} callbacks.
 */
public final class SettingsContributionSupport {

    /** Default visible column width for bounded integer text controls. */
    public static final int DEFAULT_BOUNDED_INT_COLUMNS = 10;

    private final SettingsTab tab;
    private final String controlIdPrefix;
    private final ConfigRevisionBridge bridge;

    /**
     * Creates a helper bound to a target settings tab and control ID prefix for direct
     * {@link SettingsBinding}-backed controls.
     *
     * @param tab target settings tab for generated contributions
     * @param controlIdPrefix prefix prepended to control suffixes by {@link #controlId(String)}
     */
    public SettingsContributionSupport(final SettingsTab tab, final String controlIdPrefix) {
        this.tab = Objects.requireNonNull(tab, "tab");
        this.controlIdPrefix = Objects.requireNonNull(controlIdPrefix, "controlIdPrefix");
        this.bridge = null;
    }

    /**
     * Creates a helper bound to a target settings tab, control ID prefix, and revision bridge.
     *
     * @param tab target settings tab for generated contributions
     * @param controlIdPrefix prefix prepended to configuration key names to form control IDs
     * @param bridge revision-chained bridge backing control reads and writes
     */
    public SettingsContributionSupport(
            final SettingsTab tab, final String controlIdPrefix, final ConfigRevisionBridge bridge) {
        this.tab = Objects.requireNonNull(tab, "tab");
        this.controlIdPrefix = Objects.requireNonNull(controlIdPrefix, "controlIdPrefix");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
    }

    /**
     * Returns the stable control identifier derived from the configured prefix and key name.
     *
     * @param key typed configuration key
     * @return control identifier composed of the configured prefix and {@link ConfigKey#name()}
     */
    public String controlId(final ConfigKey<?> key) {
        return controlIdPrefix + Objects.requireNonNull(key, "key").name();
    }

    /**
     * Returns the stable control identifier derived from the configured prefix and suffix.
     *
     * @param suffix control identifier suffix
     * @return control identifier composed of the configured prefix and {@code suffix}
     */
    public String controlId(final String suffix) {
        return controlIdPrefix + Objects.requireNonNull(suffix, "suffix");
    }

    /**
     * Builds a section heading note contribution.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param title localized section heading text
     * @return note contribution representing the section heading
     */
    public SettingsContribution section(final int order, final String id, final String title) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, title));
    }

    /**
     * Builds an unordered supporting note contribution.
     *
     * @param id stable contribution and control identifier
     * @param text localized note text
     * @return unordered note contribution
     */
    public SettingsContribution note(final String id, final String text) {
        return new SettingsContribution(id, tab, new SettingsControl.Note(id, text));
    }

    /**
     * Builds a supporting note contribution.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param text localized note text
     * @return note contribution
     */
    public SettingsContribution note(final int order, final String id, final String text) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, text));
    }

    /**
     * Builds an unordered boolean toggle control backed by an explicit {@link SettingsBinding}.
     *
     * @param id stable contribution and control identifier
     * @param label localized toggle label
     * @param binding live binding reading and writing the boolean preference
     * @return unordered toggle contribution
     */
    public SettingsContribution toggle(final String id, final String label, final SettingsBinding<Boolean> binding) {
        return new SettingsContribution(id, tab, new SettingsControl.Toggle(id, label, binding));
    }

    /**
     * Builds an ordered boolean toggle control backed by an explicit {@link SettingsBinding}.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param label localized toggle label
     * @param binding live binding reading and writing the boolean preference
     * @return ordered toggle contribution
     */
    public SettingsContribution toggle(
            final int order, final String id, final String label, final SettingsBinding<Boolean> binding) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Toggle(id, label, binding));
    }

    /**
     * Builds a boolean toggle control bound to {@code key}.
     *
     * @param order display order within the settings tab
     * @param key boolean configuration key
     * @param label localized toggle label
     * @return toggle contribution backed by {@link ConfigKeyBinding}
     */
    public SettingsContribution toggle(final int order, final ConfigKey<Boolean> key, final String label) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Toggle(
                        id,
                        label,
                        new ConfigKeyBinding<>(key, requireBridge(), Function.identity(), Boolean.TRUE::equals)));
    }

    /**
     * Builds an unordered single-select choice control backed by an explicit {@link SettingsBinding}.
     *
     * @param id stable contribution and control identifier
     * @param label localized choice label
     * @param options selectable choice options
     * @param binding live binding reading and writing the selected option value
     * @return unordered choice contribution
     */
    public SettingsContribution choice(
            final String id,
            final String label,
            final List<SettingsControl.Option> options,
            final SettingsBinding<String> binding) {
        return new SettingsContribution(id, tab, new SettingsControl.Choice(id, label, options, binding));
    }

    /**
     * Builds an ordered single-select choice control backed by an explicit {@link SettingsBinding}.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param label localized choice label
     * @param options selectable choice options
     * @param binding live binding reading and writing the selected option value
     * @return ordered choice contribution
     */
    public SettingsContribution choice(
            final int order,
            final String id,
            final String label,
            final List<SettingsControl.Option> options,
            final SettingsBinding<String> binding) {
        return new SettingsContribution(
                id, tab, OptionalInt.of(order), new SettingsControl.Choice(id, label, options, binding));
    }

    /**
     * Builds a single-select choice control bound to {@code key}, falling back to {@code key.defaultValue()}.
     *
     * @param order display order within the settings tab
     * @param key string configuration key
     * @param label localized choice label
     * @param options selectable choice options
     * @return choice contribution backed by {@link ConfigKeyBinding}
     */
    public SettingsContribution choice(
            final int order,
            final ConfigKey<String> key,
            final String label,
            final List<SettingsControl.Option> options) {
        final String id = controlId(key);
        final Set<String> allowed =
                options.stream().map(SettingsControl.Option::value).collect(Collectors.toUnmodifiableSet());
        final String fallback = key.defaultValue();
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Choice(
                        id,
                        label,
                        options,
                        new ConfigKeyBinding<>(
                                key,
                                requireBridge(),
                                value -> allowed.contains(value) ? value : fallback,
                                value -> allowed.contains(value) ? value : fallback)));
    }

    /**
     * Builds an unordered editable file-path control with an explicit browse action.
     *
     * @param id stable contribution and control identifier
     * @param label localized field label
     * @param columns visible text field column width
     * @param binding live binding reading and writing the path string
     * @param browseLabel localized browse button label
     * @param browse chooser callback returning the selected path when confirmed
     * @return unordered file-path contribution
     */
    public SettingsContribution filePath(
            final String id,
            final String label,
            final int columns,
            final SettingsBinding<String> binding,
            final String browseLabel,
            final Supplier<Optional<String>> browse) {
        return new SettingsContribution(
                id, tab, new SettingsControl.FilePath(id, label, columns, binding, browseLabel, browse));
    }

    /**
     * Builds a free-text control clamped to {@code maxLength} characters on write.
     *
     * @param order display order within the settings tab
     * @param key string configuration key
     * @param label localized field label
     * @param columns visible text field column width
     * @param maxLength maximum character length persisted on write
     * @return text contribution accepting any input and clamping on write
     */
    public SettingsContribution text(
            final int order, final ConfigKey<String> key, final String label, final int columns, final int maxLength) {
        return text(
                order,
                key,
                label,
                columns,
                value -> clampString(value, maxLength),
                SettingsChangeValidator.acceptAll());
    }

    /**
     * Builds a validated text control using {@code ""} for null stored values and {@code parse} on write.
     *
     * @param order display order within the settings tab
     * @param key string configuration key
     * @param label localized field label
     * @param columns visible text field column width
     * @param parse transforms the edited text before persisting
     * @param validator validates proposed text changes before persisting
     * @return validated text contribution
     */
    public SettingsContribution text(
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final Function<? super String, ? extends String> parse,
            final SettingsChangeValidator<String> validator) {
        return text(order, key, label, columns, value -> value == null ? "" : value, parse, validator);
    }

    /**
     * Builds a validated text control with explicit {@code display} and {@code parse} transformations.
     *
     * @param order display order within the settings tab
     * @param key string configuration key
     * @param label localized field label
     * @param columns visible text field column width
     * @param display transforms the stored value for display
     * @param parse transforms the edited text before persisting
     * @param validator validates proposed text changes before persisting
     * @return validated text contribution
     */
    public SettingsContribution text(
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final Function<? super String, ? extends String> display,
            final Function<? super String, ? extends String> parse,
            final SettingsChangeValidator<String> validator) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id, label, columns, new ConfigKeyBinding<>(key, requireBridge(), display, parse), validator));
    }

    /**
     * Builds a validated integer text control bounded to {@code [min, max]} backed by explicit callbacks.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param label localized field label
     * @param columns visible text field column width
     * @param min inclusive minimum allowed value
     * @param max inclusive maximum allowed value
     * @param errorTitle localized validation error dialog title
     * @param errorMessage localized validation error dialog message
     * @param getter reads the current integer value
     * @param setter persists a validated integer value
     * @return validated text contribution for a bounded integer setting
     */
    public SettingsContribution boundedIntText(
            final int order,
            final String id,
            final String label,
            final int columns,
            final int min,
            final int max,
            final String errorTitle,
            final String errorMessage,
            final IntSupplier getter,
            final IntConsumer setter) {
        Objects.requireNonNull(getter, "getter");
        Objects.requireNonNull(setter, "setter");
        return buildBoundedIntText(
                order,
                id,
                label,
                columns,
                min,
                max,
                errorTitle,
                errorMessage,
                SettingsBinding.of(() -> Integer.toString(getter.getAsInt()), boundedIntWriter(min, max, setter)));
    }

    /**
     * Builds a validated integer text control bounded to {@code [min, max]} backed by explicit callbacks and a
     * declared default value.
     *
     * @param order display order within the settings tab
     * @param id stable contribution and control identifier
     * @param label localized field label
     * @param columns visible text field column width
     * @param min inclusive minimum allowed value
     * @param max inclusive maximum allowed value
     * @param defaultValue default integer value used for reset-to-default actions
     * @param errorTitle localized validation error dialog title
     * @param errorMessage localized validation error dialog message
     * @param getter reads the current integer value
     * @param setter persists a validated integer value
     * @return validated text contribution for a bounded integer setting
     */
    public SettingsContribution boundedIntText(
            final int order,
            final String id,
            final String label,
            final int columns,
            final int min,
            final int max,
            final int defaultValue,
            final String errorTitle,
            final String errorMessage,
            final IntSupplier getter,
            final IntConsumer setter) {
        Objects.requireNonNull(getter, "getter");
        Objects.requireNonNull(setter, "setter");
        return buildBoundedIntText(
                order,
                id,
                label,
                columns,
                min,
                max,
                errorTitle,
                errorMessage,
                SettingsBinding.of(
                        () -> Integer.toString(getter.getAsInt()),
                        boundedIntWriter(min, max, setter),
                        Integer.toString(defaultValue)));
    }

    private SettingsContribution buildBoundedIntText(
            final int order,
            final String id,
            final String label,
            final int columns,
            final int min,
            final int max,
            final String errorTitle,
            final String errorMessage,
            final SettingsBinding<String> binding) {
        final SettingsChangeValidator<String> validator =
                (previous, proposed) -> parseBoundedIntOrNull(proposed, min, max) != null
                        ? SettingsChangeDecision.allow()
                        : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        return new SettingsContribution(
                id, tab, OptionalInt.of(order), new SettingsControl.Text(id, label, columns, binding, validator));
    }

    private static java.util.function.Consumer<String> boundedIntWriter(
            final int min, final int max, final IntConsumer setter) {
        return raw -> {
            final Integer parsed = parseBoundedIntOrNull(raw, min, max);
            if (parsed != null) {
                setter.accept(parsed);
            }
        };
    }

    /**
     * Builds a validated integer text control bounded to {@code [min, max]}.
     *
     * @param order display order within the settings tab
     * @param key integer configuration key
     * @param min inclusive minimum allowed value
     * @param max inclusive maximum allowed value
     * @param label localized field label
     * @param errorTitle localized validation error dialog title
     * @param errorMessage localized validation error dialog message
     * @return validated text contribution for a bounded integer setting
     */
    public SettingsContribution boundedIntText(
            final int order,
            final ConfigKey<Integer> key,
            final int min,
            final int max,
            final String label,
            final String errorTitle,
            final String errorMessage) {
        final String id = controlId(key);
        final SettingsChangeValidator<String> validator =
                (previous, proposed) -> parseBoundedIntOrNull(proposed, min, max) != null
                        ? SettingsChangeDecision.allow()
                        : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        DEFAULT_BOUNDED_INT_COLUMNS,
                        new ConfigKeyBinding<>(
                                key,
                                requireBridge(),
                                value -> Integer.toString(value == null ? key.defaultValue() : value),
                                value -> {
                                    final Integer parsed = parseBoundedIntOrNull(value, min, max);
                                    return parsed != null ? parsed : key.defaultValue();
                                }),
                        validator));
    }

    private ConfigRevisionBridge requireBridge() {
        if (bridge == null) {
            throw new IllegalStateException("ConfigRevisionBridge is required for ConfigKey-backed controls");
        }
        return bridge;
    }

    /**
     * Parses an integer within {@code [min, max]}, returning {@code null} when blank or invalid.
     *
     * @param raw raw string input to parse
     * @param min inclusive minimum allowed value
     * @param max inclusive maximum allowed value
     * @return parsed integer within {@code [min, max]}, or {@code null} when blank, non-numeric, or out of range
     */
    public static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final int parsed = Integer.parseInt(raw.strip());
            return (parsed >= min && parsed <= max) ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    /**
     * Truncates {@code raw} to at most {@code maxLength} characters, returning {@code ""} for {@code null}.
     *
     * @param raw raw string input, may be {@code null}
     * @param maxLength maximum allowed character length
     * @return {@code ""} if {@code raw} is {@code null}, otherwise {@code raw} truncated to {@code maxLength}
     */
    public static String clampString(final String raw, final int maxLength) {
        if (raw == null) {
            return "";
        }
        return raw.length() > maxLength ? raw.substring(0, maxLength) : raw;
    }
}
