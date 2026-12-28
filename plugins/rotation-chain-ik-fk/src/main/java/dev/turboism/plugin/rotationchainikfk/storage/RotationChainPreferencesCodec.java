package dev.turboism.plugin.rotationchainikfk.storage;

import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.StorageBackend;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Pure-JDK deterministic UTF-8 JSON serializer and parser for {@link RotationChainPreferences}. */
public final class RotationChainPreferencesCodec {

    private static final int SCHEMA_VERSION = 1;

    private RotationChainPreferencesCodec() {}

    /**
     * Serializes {@code preferences} to deterministic UTF-8 JSON.
     *
     * @param preferences preferences snapshot to serialize
     * @return UTF-8 JSON text
     */
    public static String serialize(final RotationChainPreferences preferences) {
        final RotationChainPreferences p = Objects.requireNonNull(preferences, "preferences");
        final StringBuilder sb = new StringBuilder(256);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n");
        sb.append("  \"bendAuto\": ").append(p.bendAuto()).append(",\n");
        sb.append("  \"bendPositive\": ").append(p.bendPositive()).append(",\n");
        sb.append("  \"softness\": ").append(p.softness()).append(",\n");
        sb.append("  \"stretch\": ").append(p.stretch()).append(",\n");
        sb.append("  \"compress\": ").append(p.compress()).append(",\n");
        sb.append("  \"mix\": ").append(p.mix()).append(",\n");
        sb.append("  \"fkSpace\": ").append(quote(p.fkSpace().name())).append(",\n");
        sb.append("  \"writeTargetKind\": ")
                .append(quote(p.writeTargetKind().name()))
                .append(",\n");
        sb.append("  \"storageBackend\": ")
                .append(quote(p.storageBackend().name()))
                .append(",\n");
        sb.append("  \"bookmarks\": [");
        for (int i = 0; i < p.bookmarks().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final ChainBookmark bookmark = p.bookmarks().get(i);
            sb.append("\n    {\"name\": ").append(quote(bookmark.name())).append(", \"chainDeformerIds\": [");
            for (int j = 0; j < bookmark.chainDeformerIds().size(); j++) {
                if (j > 0) {
                    sb.append(", ");
                }
                sb.append(quote(bookmark.chainDeformerIds().get(j)));
            }
            sb.append("]}");
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    /**
     * Parses UTF-8 JSON into {@link RotationChainPreferences}, returning empty when absent or malformed.
     *
     * @param json raw UTF-8 JSON text
     * @return parsed preferences, or empty when invalid
     */
    public static Optional<RotationChainPreferences> parse(final String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            final Map<String, ?> root = Json.parseObject(json);
            final boolean bendAuto = boolOf(root, "bendAuto", true);
            final boolean bendPositive = boolOf(root, "bendPositive", true);
            final float softness = floatOf(root, "softness", 0.0f);
            final boolean stretch = boolOf(root, "stretch", false);
            final boolean compress = boolOf(root, "compress", false);
            final float mix = floatOf(root, "mix", 1.0f);
            final CoordinateSpace fkSpace = enumOf(root, "fkSpace", CoordinateSpace.class, CoordinateSpace.LOCAL);
            final WriteTargetKind writeTarget =
                    enumOf(root, "writeTargetKind", WriteTargetKind.class, WriteTargetKind.CURRENT_POSE);
            final StorageBackend backend =
                    enumOf(root, "storageBackend", StorageBackend.class, StorageBackend.EXTERNAL_DATA);
            final List<ChainBookmark> bookmarks = parseBookmarks(root.get("bookmarks"));
            return Optional.of(new RotationChainPreferences(
                    bendAuto,
                    bendPositive,
                    softness,
                    stretch,
                    compress,
                    mix,
                    fkSpace,
                    writeTarget,
                    backend,
                    bookmarks));
        } catch (final RuntimeException malformed) {
            return Optional.empty();
        }
    }

    private static List<ChainBookmark> parseBookmarks(final Object raw) {
        if (!(raw instanceof List<?> items)) {
            return List.of();
        }
        final List<ChainBookmark> out = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            final Object rawName = map.get("name");
            final Object rawIds = map.get("chainDeformerIds");
            if (!(rawName instanceof String name) || name.isBlank() || !(rawIds instanceof List<?> idList)) {
                continue;
            }
            final List<String> ids = new ArrayList<>(idList.size());
            for (final Object idObj : idList) {
                if (idObj instanceof String s && !s.isBlank()) {
                    ids.add(s);
                }
            }
            if (!ids.isEmpty()) {
                out.add(new ChainBookmark(name, ids));
            }
        }
        return List.copyOf(out);
    }

    private static boolean boolOf(final Map<String, ?> map, final String key, final boolean fallback) {
        final Object v = map.get(key);
        return v instanceof Boolean b ? b : fallback;
    }

    private static float floatOf(final Map<String, ?> map, final String key, final float fallback) {
        final Object v = map.get(key);
        if (v instanceof Number n) {
            final float f = n.floatValue();
            return Float.isFinite(f) ? f : fallback;
        }
        return fallback;
    }

    private static <E extends Enum<E>> E enumOf(
            final Map<String, ?> map, final String key, final Class<E> enumType, final E fallback) {
        final Object v = map.get(key);
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Enum.valueOf(enumType, s);
            } catch (final IllegalArgumentException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String quote(final String value) {
        final StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
