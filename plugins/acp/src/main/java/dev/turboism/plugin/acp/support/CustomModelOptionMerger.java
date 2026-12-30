package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Expands ACP model options with persisted and discovered custom model choices. */
public final class CustomModelOptionMerger {

    private static final String MODEL_OPTION_ID = "model";
    private static final String MODEL_CATEGORY = "model";
    private static final int DEEPSEEK_PAIR_SIZE = 2;

    private CustomModelOptionMerger() {}

    /**
     * Returns model choices with persisted and discovered custom entries appended once.
     *
     * @param option agent-owned model option
     * @param customModels persisted custom model identifiers
     * @param discoveredModels locally discovered provider models
     * @return immutable merged choice list
     */
    public static List<AcpConfigOption.Choice> modelChoices(
            final AcpConfigOption option,
            final List<String> customModels,
            final List<NativeCustomModelDiscovery.DiscoveredModel> discoveredModels) {
        final ArrayList<AcpConfigOption.Choice> choices = new ArrayList<>(option.choices());
        final Set<String> seen = new LinkedHashSet<>();
        for (AcpConfigOption.Choice choice : choices) seen.add(choice.value());
        final boolean deepSeekEncoding = usesDeepSeekModelEncoding(option);
        if (discoveredModels != null) {
            for (NativeCustomModelDiscovery.DiscoveredModel discovered : discoveredModels) {
                addDiscoveredModelChoice(choices, seen, discovered, deepSeekEncoding);
            }
        }
        if (customModels != null) {
            for (String model : customModels) addCustomModelChoice(choices, seen, model, deepSeekEncoding);
        }
        addCustomModelChoice(choices, seen, option.currentValue(), deepSeekEncoding);
        return List.copyOf(choices);
    }

    /**
     * Returns options with custom choices merged into the model option only.
     *
     * @param options agent-owned configuration options
     * @param customModels persisted custom model identifiers
     * @param discoveredModels locally discovered provider models
     * @return immutable option list
     */
    public static List<AcpConfigOption> mergeOptions(
            final List<AcpConfigOption> options,
            final List<String> customModels,
            final List<NativeCustomModelDiscovery.DiscoveredModel> discoveredModels) {
        final List<AcpConfigOption> source = Objects.requireNonNullElse(options, List.of());
        if ((customModels == null || customModels.isEmpty())
                && (discoveredModels == null || discoveredModels.isEmpty())) {
            return List.copyOf(source);
        }
        final ArrayList<AcpConfigOption> merged = new ArrayList<>(source.size());
        boolean changed = false;
        for (AcpConfigOption option : source) {
            if (!isModelOption(option)) {
                merged.add(option);
                continue;
            }
            final List<AcpConfigOption.Choice> choices = modelChoices(option, customModels, discoveredModels);
            if (choices.equals(option.choices())) {
                merged.add(option);
                continue;
            }
            merged.add(new AcpConfigOption(
                    option.id(),
                    option.name(),
                    option.category(),
                    option.description(),
                    option.currentValue(),
                    choices));
            changed = true;
        }
        return changed ? List.copyOf(merged) : List.copyOf(source);
    }

    /**
     * Converts a user-entered model identifier into the value the agent model option expects.
     *
     * @param option agent-owned model option
     * @param modelId user-entered or discovered model identifier
     * @return outbound ACP config value, or {@code null} when invalid
     */
    public static String configValue(final AcpConfigOption option, final String modelId) {
        if (!NativeCustomModelDiscovery.isValidModelId(modelId)) return null;
        return usesDeepSeekModelEncoding(option) ? encodeDeepSeekValue(modelId) : modelId;
    }

    /**
     * Reports whether an ACP configuration option represents model selection.
     *
     * @param option configuration option to inspect
     * @return {@code true} when the option selects a model
     */
    public static boolean isModelOption(final AcpConfigOption option) {
        return option != null
                && (MODEL_OPTION_ID.equalsIgnoreCase(option.id())
                        || MODEL_CATEGORY.equalsIgnoreCase(option.category()));
    }

    /**
     * Resolves the display name of the currently selected model from session config options.
     *
     * @param options session configuration options
     * @return active model display name, or empty string when absent
     */
    public static String activeModelDisplayName(final List<AcpConfigOption> options) {
        if (options == null) return "";
        for (AcpConfigOption option : options) {
            if (!isModelOption(option)) continue;
            final String currentValue = option.currentValue();
            for (AcpConfigOption.Choice choice : option.choices()) {
                if (currentValue.equals(choice.value()) && !choice.name().isBlank()) {
                    return choice.name().strip();
                }
            }
            return displayModelId(currentValue).strip();
        }
        return "";
    }

    /**
     * Normalizes an outbound model value into its persisted display identifier.
     *
     * @param value outbound ACP model value
     * @return normalized model identifier
     */
    public static String displayModelId(final String value) {
        return deepSeekDisplayName(value);
    }

    private static void addDiscoveredModelChoice(
            final List<AcpConfigOption.Choice> choices,
            final Set<String> seen,
            final NativeCustomModelDiscovery.DiscoveredModel discovered,
            final boolean deepSeekEncoding) {
        final String rawId = discovered.id();
        if (!NativeCustomModelDiscovery.isValidModelId(rawId)) return;
        final String choiceValue = deepSeekEncoding ? encodeDeepSeekValue(rawId) : rawId;
        if (choiceValue == null || !seen.add(choiceValue)) return;
        choices.add(new AcpConfigOption.Choice(choiceValue, discovered.name(), discovered.description()));
    }

    private static void addCustomModelChoice(
            final List<AcpConfigOption.Choice> choices,
            final Set<String> seen,
            final String model,
            final boolean deepSeekEncoding) {
        if (!NativeCustomModelDiscovery.isValidModelId(model)) return;
        final String choiceValue = deepSeekEncoding ? encodeDeepSeekValue(model) : model;
        if (choiceValue == null || !seen.add(choiceValue)) return;
        final String display = deepSeekDisplayName(model);
        choices.add(new AcpConfigOption.Choice(choiceValue, display, display));
    }

    private static String deepSeekDisplayName(final String model) {
        final List<String> pair = parseDeepSeekPair(model);
        return pair == null ? model : pair.get(0) + "/" + pair.get(1);
    }

    private static String encodeDeepSeekValue(final String model) {
        final List<String> pair = parseDeepSeekPair(model);
        if (pair != null) return Json.stringify(pair);
        final int separator = model.indexOf('/');
        if (separator <= 0 || separator >= model.length() - 1) return model;
        final String provider = model.substring(0, separator);
        final String modelId = model.substring(separator + 1);
        if (!NativeCustomModelDiscovery.isValidModelId(provider) || !NativeCustomModelDiscovery.isValidModelId(modelId))
            return null;
        return Json.stringify(List.of(provider, modelId));
    }

    private static List<String> parseDeepSeekPair(final String value) {
        if (value == null || !value.startsWith("[") || !value.endsWith("]")) return null;
        try {
            final List<?> parsed = Json.parseArray(value);
            if (parsed.size() == DEEPSEEK_PAIR_SIZE
                    && parsed.get(0) instanceof String provider
                    && parsed.get(1) instanceof String model
                    && NativeCustomModelDiscovery.isValidModelId(provider)
                    && NativeCustomModelDiscovery.isValidModelId(model)) {
                return List.of(provider, model);
            }
        } catch (RuntimeException invalid) {
            return null;
        }
        return null;
    }

    private static boolean usesDeepSeekModelEncoding(final AcpConfigOption option) {
        if (parseDeepSeekPair(option.currentValue()) != null) return true;
        for (AcpConfigOption.Choice choice : option.choices()) {
            if (parseDeepSeekPair(choice.value()) != null) return true;
        }
        return false;
    }
}
