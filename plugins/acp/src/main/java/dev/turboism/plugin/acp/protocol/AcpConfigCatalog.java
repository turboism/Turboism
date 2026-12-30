package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpConfigOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parses ACP configuration catalogs and legacy session model lists into one option shape. */
final class AcpConfigCatalog {

    static final String MODEL_OPTION_ID = "model";
    static final int MAX_MODEL_ID_CHARS = 256;
    static final String MODEL_CATEGORY = "model";
    private static final String MODEL_OPTION_NAME = "Model";
    private static final String CONFIG_CHOICES_KEY = "options";
    private static final String CONFIG_CHOICE_GROUP_KEY = "group";
    private static final String CONFIG_OPTIONS_KEY = "configOptions";
    private static final String AVAILABLE_MODELS_KEY = "availableModels";
    private static final String CURRENT_MODEL_ID_KEY = "currentModelId";
    private static final String MODEL_ID_KEY = "modelId";
    private static final String MODELS_KEY = "models";
    private static final String NAME_KEY = "name";
    private static final String DESCRIPTION_KEY = "description";
    private static final String VALUE_KEY = "value";
    private static final String TYPE_KEY = "type";
    private static final String CATEGORY_KEY = "category";
    private static final String CONFIG_ID_KEY = "configId";
    private static final String ID_KEY = "id";
    private static final String SELECT_TYPE = "select";
    private static final int MAX_CONFIG_VALUE_CHARS = 8192;

    private AcpConfigCatalog() {}

    static SessionCatalog parseSession(final Object configValue, final Object modelsValue) {
        final List<AcpConfigOption> options = parseConfigOptions(configValue);
        if (AcpClient.modelOption(options) != null) {
            return new SessionCatalog(options, null);
        }
        final LegacyModels legacy = parseLegacyModels(modelsValue);
        if (legacy == null) {
            return new SessionCatalog(options, null);
        }
        final ArrayList<AcpConfigOption> merged = new ArrayList<>(options);
        merged.add(legacy.option(legacy.currentModelId()));
        return new SessionCatalog(List.copyOf(merged), legacy.withOtherOptions(options));
    }

    static List<AcpConfigOption> parseConfigOptions(final Object value) {
        final List<Object> entries = AcpClient.list(value);
        final ArrayList<AcpConfigOption> options = new ArrayList<>();
        for (Object entry : entries) {
            final Map<String, Object> option = AcpClient.object(entry);
            if (!SELECT_TYPE.equals(AcpClient.string(option.get(TYPE_KEY)))) continue;
            final String id = configId(option);
            final String name = AcpClient.string(option.get(NAME_KEY));
            final String current = AcpClient.string(option.get("currentValue"));
            if (id == null
                    || id.isBlank()
                    || id.length() > MAX_CONFIG_VALUE_CHARS
                    || name == null
                    || name.isBlank()
                    || name.length() > MAX_CONFIG_VALUE_CHARS
                    || current == null
                    || current.isBlank()
                    || current.length() > MAX_CONFIG_VALUE_CHARS) continue;
            final ArrayList<AcpConfigOption.Choice> choices = new ArrayList<>();
            for (Object rawChoice : AcpClient.list(option.get(CONFIG_CHOICES_KEY))) {
                final Map<String, Object> choice = AcpClient.object(rawChoice);
                if (AcpClient.string(choice.get(CONFIG_CHOICE_GROUP_KEY)) == null) {
                    addConfigChoice(choices, choice);
                    continue;
                }
                for (Object item : AcpClient.list(choice.get(CONFIG_CHOICES_KEY))) {
                    addConfigChoice(choices, AcpClient.object(item));
                }
            }
            if (!choices.isEmpty()) {
                options.add(new AcpConfigOption(
                        id,
                        AcpClient.redactedUi(name, AcpClient.MAX_UI_METADATA_CHARS),
                        AcpClient.redactedUi(
                                AcpClient.display(option.get("category")), AcpClient.MAX_UI_METADATA_CHARS),
                        AcpClient.redactedUi(
                                AcpClient.display(option.get("description")), AcpClient.MAX_UI_METADATA_CHARS),
                        current,
                        choices));
            }
        }
        return List.copyOf(options);
    }

    static LegacyUpdate updateLegacy(
            final LegacyModels current, final String selectedModelId, final Map<String, Object> response) {
        final Object modelsValue = response.get(MODELS_KEY);
        if (modelsValue instanceof Map<?, ?>) {
            final LegacyModels parsed = parseLegacyModels(modelsValue);
            if (parsed != null) {
                final LegacyModels state = parsed.withCurrent(selectedModelId).withOtherOptions(current.otherOptions());
                return new LegacyUpdate(state.options(selectedModelId), state);
            }
        }
        final Object configValue = response.get(CONFIG_OPTIONS_KEY);
        if (configValue != null) {
            final List<AcpConfigOption> parsedOptions = parseConfigOptions(configValue);
            if (!parsedOptions.isEmpty()) {
                final AcpConfigOption model = AcpClient.modelOption(parsedOptions);
                if (model != null) {
                    final ArrayList<AcpConfigOption> others = new ArrayList<>(parsedOptions);
                    others.remove(model);
                    final LegacyModels state = new LegacyModels(model.choices(), selectedModelId, List.copyOf(others));
                    return new LegacyUpdate(parsedOptions, state);
                }
                final LegacyModels state = current.withCurrent(selectedModelId).withOtherOptions(parsedOptions);
                return new LegacyUpdate(state.options(selectedModelId), state);
            }
        }
        final LegacyModels state = current.withCurrent(selectedModelId);
        return new LegacyUpdate(state.options(selectedModelId), state);
    }

    private static LegacyModels parseLegacyModels(final Object value) {
        if (!(value instanceof Map<?, ?>)) return null;
        final Map<String, Object> models = AcpClient.object(value);
        final Object rawAvailable = models.get(AVAILABLE_MODELS_KEY);
        if (!(rawAvailable instanceof List<?>)) return null;
        final ArrayList<AcpConfigOption.Choice> choices = new ArrayList<>();
        final LinkedHashMap<String, AcpConfigOption.Choice> unique = new LinkedHashMap<>();
        for (Object raw : AcpClient.list(rawAvailable)) {
            if (!(raw instanceof Map<?, ?>)) continue;
            final Map<String, Object> entry = AcpClient.object(raw);
            final String modelId = AcpClient.string(entry.get(MODEL_ID_KEY));
            if (modelId == null
                    || modelId.isBlank()
                    || modelId.length() > MAX_CONFIG_VALUE_CHARS
                    || modelId.indexOf('\0') >= 0) {
                continue;
            }
            final String rawName = AcpClient.string(entry.get(NAME_KEY));
            final String name = rawName == null || rawName.isBlank() ? modelId : rawName;
            final AcpConfigOption.Choice choice = new AcpConfigOption.Choice(
                    modelId,
                    AcpClient.redactedUi(name, AcpClient.MAX_UI_METADATA_CHARS),
                    AcpClient.redactedUi(
                            AcpClient.display(entry.get(DESCRIPTION_KEY)), AcpClient.MAX_UI_METADATA_CHARS));
            if (unique.putIfAbsent(modelId, choice) == null) choices.add(choice);
        }
        if (choices.isEmpty()) return null;
        String current = AcpClient.string(models.get(CURRENT_MODEL_ID_KEY));
        if (current == null
                || current.isBlank()
                || current.length() > MAX_CONFIG_VALUE_CHARS
                || current.indexOf('\0') >= 0) {
            current = choices.get(0).value();
        }
        return new LegacyModels(List.copyOf(choices), current, List.of());
    }

    private static void addConfigChoice(final List<AcpConfigOption.Choice> choices, final Map<String, Object> choice) {
        final String value = AcpClient.string(choice.get(VALUE_KEY));
        final String rawName = AcpClient.string(choice.get(NAME_KEY));
        if (value == null || value.isBlank() || value.length() > MAX_CONFIG_VALUE_CHARS) return;
        final String name = rawName == null || rawName.isBlank() ? value : rawName;
        final String safeName = AcpClient.redactedUi(name, AcpClient.MAX_UI_METADATA_CHARS);
        if (safeName.isBlank()) return;
        choices.add(new AcpConfigOption.Choice(
                value,
                safeName,
                AcpClient.redactedUi(AcpClient.display(choice.get(DESCRIPTION_KEY)), AcpClient.MAX_UI_METADATA_CHARS)));
    }

    static void dispatchAgentChunk(
            final AcpClient client,
            final AcpListener listener,
            final String sessionId,
            final Map<String, Object> content) {
        if (isThoughtContentBlock(content)) {
            final String thought = thoughtBlockText(content);
            if (thought != null) {
                listener.agentThought(client, sessionId, AcpClient.redactedUi(thought, AcpClient.MAX_UI_CONTENT_CHARS));
            }
            return;
        }
        final String text = AcpClient.string(content.get("text"));
        if (text != null) {
            listener.agentText(client, sessionId, AcpClient.redactedUi(text, AcpClient.MAX_UI_CONTENT_CHARS));
        }
    }

    static boolean isThoughtContentBlock(final Map<String, Object> content) {
        final String type = AcpClient.string(content.get(TYPE_KEY));
        return "thinking".equalsIgnoreCase(type)
                || "thought".equalsIgnoreCase(type)
                || "reasoning".equalsIgnoreCase(type);
    }

    static String thoughtBlockText(final Map<String, Object> content) {
        for (String key : List.of("text", "thinking", "thought", "reasoning_content", "reasoning")) {
            final String value = AcpClient.string(content.get(key));
            if (value != null && !value.isEmpty()) return value;
        }
        return null;
    }

    private static String configId(final Map<String, Object> option) {
        // The ACP v1 schema used "id" while later revisions renamed the field to "configId".
        final String renamed = AcpClient.string(option.get(CONFIG_ID_KEY));
        return renamed == null ? AcpClient.string(option.get(ID_KEY)) : renamed;
    }

    record SessionCatalog(List<AcpConfigOption> options, LegacyModels legacy) {}

    record LegacyUpdate(List<AcpConfigOption> options, LegacyModels state) {}

    record LegacyModels(
            List<AcpConfigOption.Choice> choices, String currentModelId, List<AcpConfigOption> otherOptions) {
        LegacyModels {
            choices = List.copyOf(choices);
            otherOptions = List.copyOf(otherOptions);
        }

        LegacyModels withOtherOptions(final List<AcpConfigOption> options) {
            return new LegacyModels(choices, currentModelId, options);
        }

        LegacyModels withCurrent(final String current) {
            return new LegacyModels(choices, current, otherOptions);
        }

        AcpConfigOption option(final String current) {
            return new AcpConfigOption(MODEL_OPTION_ID, MODEL_OPTION_NAME, MODEL_CATEGORY, "", current, choices);
        }

        List<AcpConfigOption> options(final String current) {
            final ArrayList<AcpConfigOption> options = new ArrayList<>(otherOptions);
            options.add(option(current));
            return List.copyOf(options);
        }
    }
}
