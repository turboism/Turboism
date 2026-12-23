package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared factory helpers for building typed {@link SettingsContribution} controls backed by a
 * {@link ConfigRevisionBridge}.
 */
public final class SettingsContributionSupport {

    public static final int DEFAULT_BOUNDED_INT_COLUMNS = 10;

    private final SettingsTab tab;
    private final String controlIdPrefix;
    private final ConfigRevisionBridge bridge;

    public SettingsContributionSupport(
            final SettingsTab tab, final String controlIdPrefix, final ConfigRevisionBridge bridge) {
        this.tab = Objects.requireNonNull(tab, "tab");
        this.controlIdPrefix = Objects.requireNonNull(controlIdPrefix, "controlIdPrefix");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
    }

    /** Returns the stable control identifier derived from the configured prefix and key name. */
    public String controlId(final ConfigKey<?> key) {
        return controlIdPrefix + Objects.requireNonNull(key, "key").name();
    }

    /** Builds a section heading note contribution. */
    public SettingsContribution section(final int order, final String id, final String title) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, title));
    }

    /** Builds a supporting note contribution. */
    public SettingsContribution note(final int order, final String id, final String text) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, text));
    }

    /** Builds a boolean toggle control bound to {@code key}. */
    public SettingsContribution toggle(final int order, final ConfigKey<Boolean> key, final String label) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Toggle(
                        id, label, new ConfigKeyBinding<>(key, bridge, Function.identity(), Boolean.TRUE::equals)));
    }

    /** Builds a single-select choice control bound to {@code key}, falling back to {@code key.defaultValue()}. */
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
                                bridge,
                                value -> allowed.contains(value) ? value : fallback,
                                value -> allowed.contains(value) ? value : fallback)));
    }

    /** Builds a free-text control clamped to {@code maxLength} characters on write. */
    public SettingsContribution text(
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final int maxLength) {
        return text(
                order,
                key,
                label,
                columns,
                value -> clampString(value, maxLength),
                SettingsChangeValidator.acceptAll());
    }

    /** Builds a validated text control using {@code ""} for null stored values and {@code parse} on write. */
    public SettingsContribution text(
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final Function<? super String, ? extends String> parse,
            final SettingsChangeValidator<String> validator) {
        return text(order, key, label, columns, value -> value == null ? "" : value, parse, validator);
    }

    /** Builds a validated text control with explicit {@code display} and {@code parse} transformations. */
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
                        id, label, columns, new ConfigKeyBinding<>(key, bridge, display, parse), validator));
    }

    /** Builds a validated integer text control bounded to {@code [min, max]}. */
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
                                bridge,
                                value -> Integer.toString(value == null ? key.defaultValue() : value),
                                value -> {
                                    final Integer parsed = parseBoundedIntOrNull(value, min, max);
                                    return parsed != null ? parsed : key.defaultValue();
                                }),
                        validator));
    }

    /** Parses an integer within {@code [min, max]}, returning {@code null} when blank or invalid. */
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

    /** Truncates {@code raw} to at most {@code maxLength} characters, returning {@code ""} for {@code null}. */
    public static String clampString(final String raw, final int maxLength) {
        if (raw == null) {
            return "";
        }
        return raw.length() > maxLength ? raw.substring(0, maxLength) : raw;
    }
}
