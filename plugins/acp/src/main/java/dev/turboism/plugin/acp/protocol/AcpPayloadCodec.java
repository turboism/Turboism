package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpDigests;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure JSON payload decoding, validation, credential redaction, and UI-bounding helpers shared by
 * {@link AcpClient} and {@link AcpInteractiveRequestRouter}.
 */
final class AcpPayloadCodec {

    static final int MAX_PERMISSION_DETAILS_CHARS = 32 * 1024;
    static final int MAX_UI_METADATA_CHARS = 8 * 1024;
    static final int MAX_UI_CONTENT_CHARS = 256 * 1024;
    static final int MAX_SESSION_ID_CHARS = 512;

    private static final String CONFIG_CHOICES_KEY = "options";
    private static final String CONFIG_CHOICE_GROUP_KEY = "group";
    private static final Pattern GRAPHEME = Pattern.compile("\\X");
    private static final Pattern CREDENTIAL_ASSIGNMENT = Pattern.compile(
            "(?i)(\\b(?:authorization|token|secret|credential|password)\\s*[:=]\\s*)" + "(?:bearer\\s+)?[^\\s,;]+");
    private static final Pattern BEARER_VALUE = Pattern.compile("(?i)\\bbearer\\s+[^\\s,;]+");

    private AcpPayloadCodec() {}

    static List<AcpConfigOption> configOptions(final Object value) {
        final List<Object> entries = list(value);
        final ArrayList<AcpConfigOption> options = new ArrayList<>();
        for (Object entry : entries) {
            final Map<String, Object> option = object(entry);
            if (!"select".equals(string(option.get("type")))) continue;
            final String id = configId(option);
            final String name = string(option.get("name"));
            final String current = string(option.get("currentValue"));
            if (id == null || name == null || current == null) continue;
            final ArrayList<AcpConfigOption.Choice> choices = new ArrayList<>();
            for (Object rawChoice : list(option.get(CONFIG_CHOICES_KEY))) {
                final Map<String, Object> choice = object(rawChoice);
                if (string(choice.get(CONFIG_CHOICE_GROUP_KEY)) == null) {
                    addConfigChoice(choices, choice);
                    continue;
                }
                for (Object item : list(choice.get(CONFIG_CHOICES_KEY))) {
                    addConfigChoice(choices, object(item));
                }
            }
            if (!choices.isEmpty()) {
                options.add(new AcpConfigOption(
                        id,
                        redactedUi(name, MAX_UI_METADATA_CHARS),
                        redactedUi(display(option.get("category")), MAX_UI_METADATA_CHARS),
                        redactedUi(display(option.get("description")), MAX_UI_METADATA_CHARS),
                        current,
                        choices));
            }
        }
        return List.copyOf(options);
    }

    private static void addConfigChoice(final List<AcpConfigOption.Choice> choices, final Map<String, Object> choice) {
        final String value = string(choice.get("value"));
        final String name = string(choice.get("name"));
        if (value != null && name != null) {
            choices.add(new AcpConfigOption.Choice(
                    value,
                    redactedUi(name, MAX_UI_METADATA_CHARS),
                    redactedUi(display(choice.get("description")), MAX_UI_METADATA_CHARS)));
        }
    }

    private static String configId(final Map<String, Object> option) {
        // The ACP v1 schema used "id" while later revisions renamed the field to "configId".
        final String renamed = string(option.get("configId"));
        return renamed == null ? string(option.get("id")) : renamed;
    }

    static List<AcpAuthMethod> authMethods(final Object value) {
        final ArrayList<AcpAuthMethod> methods = new ArrayList<>();
        for (Object entry : list(value)) {
            final Map<String, Object> method = object(entry);
            final String id = string(method.get("id"));
            if (id == null) continue;
            final ArrayList<String> args = new ArrayList<>();
            for (Object arg : list(method.get("args"))) {
                final String argument = string(arg);
                if (argument != null) args.add(argument);
            }
            final LinkedHashMap<String, String> env = new LinkedHashMap<>();
            final Object environment = method.get("env");
            if (environment instanceof Map<?, ?> map) {
                map.forEach((key, val) -> {
                    if (key instanceof String name && val instanceof String text) {
                        env.put(name, text);
                    }
                });
            }
            methods.add(new AcpAuthMethod(
                    id,
                    redactedUi(display(method.get("name")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(method.get("description")), MAX_UI_METADATA_CHARS),
                    "terminal".equals(string(method.get("type")))
                            ? AcpAuthMethod.Kind.TERMINAL
                            : AcpAuthMethod.Kind.AGENT,
                    args,
                    env));
        }
        return List.copyOf(methods);
    }

    static List<String> commandNames(final Object value) {
        final ArrayList<String> names = new ArrayList<>();
        for (Object entry : list(value)) {
            final Map<String, Object> command = object(entry);
            final String name = string(command.get("name"));
            if (name != null) names.add(name);
        }
        return List.copyOf(names);
    }

    /**
     * Maps the agent's advertised permission option ids to the client's fixed decisions.
     *
     * <p>ACP v1 agents offer per-kind option sets whose ids are not fully fixed by the schema;
     * well-known ids are preferred and the first available option of each polarity is used as a
     * fallback so mainstream agents remain usable.</p>
     */
    static AcpClient.PermissionOptionSet permissionOptions(final Object value) {
        String allowOnce = null;
        String allowAlways = null;
        String rejectOnce = null;
        for (Object entry : list(value)) {
            final Map<String, Object> option = object(entry);
            final String optionId = string(option.get("optionId"));
            final String kind = string(option.get("kind"));
            if (optionId == null) continue;
            if ("allow_once".equals(optionId) || "allow".equals(optionId)) {
                allowOnce = optionId;
            } else if ("allow_always".equals(optionId)) {
                allowAlways = optionId;
            } else if ("reject_once".equals(optionId) || "reject".equals(optionId)) {
                rejectOnce = optionId;
            } else if (kind != null) {
                if (allowOnce == null && kind.startsWith("allow")) allowOnce = optionId;
                if (allowAlways == null && "allow_always".equals(kind)) allowAlways = optionId;
                if (rejectOnce == null && kind.startsWith("reject")) rejectOnce = optionId;
            }
        }
        if (allowOnce == null && rejectOnce == null) return null;
        return new AcpClient.PermissionOptionSet(allowOnce, allowAlways, rejectOnce);
    }

    static String permissionDetails(final Object rawInput) {
        final String json;
        try {
            json = redact(
                    rawInput instanceof String text
                            ? text
                            : rawInput instanceof List<?> items
                                    ? Json.stringify(items)
                                    : Json.stringify(objectOrEmpty(rawInput)));
        } catch (RuntimeException failure) {
            return "<unavailable>";
        }
        return bounded(json, MAX_PERMISSION_DETAILS_CHARS);
    }

    static String redact(final String text) {
        final String assignments = CREDENTIAL_ASSIGNMENT.matcher(text).replaceAll("$1<redacted>");
        return BEARER_VALUE.matcher(assignments).replaceAll("<redacted>");
    }

    static boolean unsafeTruncatedSecret(final String redacted, final boolean truncated) {
        return truncated && redacted.contains("<redacted>");
    }

    static String redactedUi(final String text, final int maximum) {
        return bounded(redact(text), maximum);
    }

    static String toolCallKey(final Object value) {
        return AcpDigests.sha256Hex(display(value));
    }

    static String bounded(final String text, final int maximum) {
        if (text.length() <= maximum) return text;
        final int limit = maximum - 1;
        final Matcher graphemes = GRAPHEME.matcher(text);
        int end = 0;
        while (graphemes.find() && graphemes.end() <= limit) end = graphemes.end();
        return text.substring(0, end) + "…";
    }

    // ACP JSON object maps parsed by Json always have String keys.
    @SuppressWarnings("unchecked")
    static Map<String, Object> object(final Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("ACP value must be an object");
        }
        return (Map<String, Object>) map;
    }

    static Map<String, Object> objectOrEmpty(final Object value) {
        return value == null ? Map.of() : object(value);
    }

    // instanceof List<?> verifies the ACP JSON array before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    static List<Object> list(final Object value) {
        if (value == null) return List.of();
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("ACP value must be an array");
        }
        return (List<Object>) list;
    }

    static long longValue(final Object value) {
        if (value instanceof Long number) return number;
        if (value instanceof Integer number) return number.longValue();
        if (value instanceof BigDecimal number) return number.longValueExact();
        throw new IllegalArgumentException("ACP id must be an integer");
    }

    static String string(final Object value) {
        return value instanceof String text ? text : null;
    }

    static String display(final Object value) {
        final String text = string(value);
        return text == null ? "" : text;
    }

    static String contentText(final Object value) {
        final StringBuilder text = new StringBuilder();
        for (Object entry : list(value)) {
            final Map<String, Object> wrapper = object(entry);
            final Map<String, Object> content = objectOrEmpty(wrapper.get("content"));
            final String chunk = string(content.get("text"));
            if (chunk != null) text.append(chunk);
        }
        return text.toString();
    }

    static Long errorCode(final Object value) {
        if (value instanceof Long number) return number;
        if (value instanceof Integer number) return number.longValue();
        if (value instanceof BigDecimal number) return number.longValueExact();
        return null;
    }

    static String absolute(final Path path) {
        return Objects.requireNonNull(path, "cwd").toAbsolutePath().normalize().toString();
    }

    static String protocolLineHint(final String line) {
        if (line.startsWith("Picked up JAVA_TOOL_OPTIONS")) {
            return "the selected Java launcher wrote JAVA_TOOL_OPTIONS text to ACP stdout";
        }
        if (line.startsWith("Error:") || line.startsWith("Usage:")) {
            return "the configured executable wrote launcher text to ACP stdout";
        }
        return "the configured executable wrote non-JSON text to ACP stdout";
    }

    static String protocolLinePreview(final String line) {
        final String lower = line.toLowerCase(Locale.ROOT);
        if (lower.contains("bearer ")
                || containsCredentialAssignment(lower)
                || lower.contains("authorization:")
                || lower.contains("password=")) {
            return "<redacted>";
        }
        final int maximum = Math.min(line.length(), 160);
        final StringBuilder preview = new StringBuilder(maximum);
        for (int index = 0; index < maximum; index++) {
            final char value = line.charAt(index);
            preview.append(value >= 0x20 && value <= 0x7e ? value : '?');
        }
        return preview.toString();
    }

    private static boolean containsCredentialAssignment(final String lower) {
        return lower.contains("token=")
                || lower.contains("token:")
                || lower.contains("credential=")
                || lower.contains("credential:")
                || lower.contains("secret=")
                || lower.contains("secret:")
                || lower.contains("authorization=");
    }

    static String safeSessionId(final Object value) {
        final String sessionId = string(value);
        if (sessionId == null
                || sessionId.isBlank()
                || sessionId.length() > MAX_SESSION_ID_CHARS
                || sessionId.indexOf('\0') >= 0) {
            return null;
        }
        final String redacted = redact(sessionId);
        if (!redacted.equals(sessionId) || sessionId.regionMatches(true, 0, "Bearer ", 0, "Bearer ".length())) {
            throw new IllegalArgumentException("ACP sessionId contained authorization material");
        }
        return sessionId;
    }

    static String requireText(final String value, final String name, final int maximum) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank() || text.length() > maximum || text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return text;
    }
}
