package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Pure-JDK UTF-8 JSON persistence store for custom {@link ShapePastePreset} definitions and the
 * last-used preset ID inside plugin storage ({@link StorageRoot#DATA}).
 */
public final class ShapePastePresetStore {

    /** Sandboxed plugin storage path for persisted custom presets. */
    public static final StoragePath STORAGE_PATH =
            new StoragePath(StorageRoot.DATA, "shape-paste-workbench/presets.json");

    /** Maximum byte size read from the preset JSON store (512 KiB). */
    public static final int MAX_STORE_BYTES = 512 * 1024;

    private static final int SCHEMA_VERSION = 1;
    private static final long IO_TIMEOUT_SECONDS = 2L;

    private final Object lock = new Object();
    private final List<ShapePastePreset> customPresets = new ArrayList<>();
    private String lastUsedPresetId = ShapePastePreset.BUILTIN_FULL_OVERWRITE;

    /** Creates an empty preset store initialized with built-in defaults. */
    public ShapePastePresetStore() {}

    /**
     * Loads custom presets and last-used preset ID from {@link PluginStorage}.
     *
     * @param storage plugin storage service (may be unavailable or null)
     */
    public void load(final PluginStorage storage) {
        if (storage == null || !storage.isAvailable()) {
            return;
        }
        try {
            final StorageReadResult<String> result = storage.readUtf8(STORAGE_PATH, MAX_STORE_BYTES)
                    .toCompletableFuture()
                    .get(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (result != null && result.value().isPresent()) {
                final StoredCatalog parsed = parse(result.value().get());
                synchronized (lock) {
                    customPresets.clear();
                    customPresets.addAll(parsed.customPresets());
                    if (!parsed.lastUsedPresetId().isBlank()) {
                        lastUsedPresetId = parsed.lastUsedPresetId();
                    }
                }
            }
        } catch (final Exception ignored) {
            // Keep defaults when store does not yet exist or is unreadable.
        }
    }

    /**
     * Persists the current custom presets and last-used preset ID to {@link PluginStorage}.
     *
     * @param storage plugin storage service
     * @return {@code true} when written cleanly
     */
    public boolean save(final PluginStorage storage) {
        if (storage == null || !storage.isAvailable()) {
            return false;
        }
        final String json;
        synchronized (lock) {
            json = serialize(customPresets, lastUsedPresetId);
        }
        try {
            final StorageWriteResult result = storage.writeUtf8Atomic(STORAGE_PATH, json)
                    .toCompletableFuture()
                    .get(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return result != null && result.written();
        } catch (final Exception ignored) {
            return false;
        }
    }

    /**
     * Returns all presets: immutable built-in presets followed by user-defined custom presets.
     *
     * @return ordered list of all presets
     */
    public List<ShapePastePreset> allPresets() {
        final List<ShapePastePreset> out = new ArrayList<>(ShapePastePreset.builtInPresets());
        synchronized (lock) {
            out.addAll(customPresets);
        }
        return List.copyOf(out);
    }

    /**
     * Returns only user-defined custom presets.
     *
     * @return custom presets
     */
    public List<ShapePastePreset> customPresets() {
        synchronized (lock) {
            return List.copyOf(customPresets);
        }
    }

    /**
     * Finds a preset by ID across built-in and custom presets.
     *
     * @param presetId preset identifier
     * @return matching preset, or empty when absent
     */
    public Optional<ShapePastePreset> findById(final String presetId) {
        if (presetId == null || presetId.isBlank()) {
            return Optional.empty();
        }
        for (final ShapePastePreset preset : allPresets()) {
            if (preset.id().equals(presetId)) {
                return Optional.of(preset);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the last-used preset, falling back to {@link ShapePastePreset#FULL_OVERWRITE} if it
     * no longer exists.
     *
     * @return active last-used preset
     */
    public ShapePastePreset lastUsedPreset() {
        final String id;
        synchronized (lock) {
            id = lastUsedPresetId;
        }
        return findById(id).orElse(ShapePastePreset.FULL_OVERWRITE);
    }

    /**
     * Updates the last-used preset ID and persists when storage is available.
     *
     * @param presetId preset ID
     * @param storage optional plugin storage
     */
    public void setLastUsedPresetId(final String presetId, final PluginStorage storage) {
        if (presetId == null || presetId.isBlank()) {
            return;
        }
        synchronized (lock) {
            lastUsedPresetId = presetId;
        }
        save(storage);
    }

    /**
     * Saves a new custom preset and persists it.
     *
     * @param name custom preset display name
     * @param blendWeight blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform overwrite flag
     * @param attributeFilter selective attribute filter
     * @param mirrorConfig mirror configuration
     * @param storage optional plugin storage
     * @return created custom preset
     */
    public ShapePastePreset createCustomPreset(
            final String name,
            final float blendWeight,
            final boolean overwriteKeyform,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig,
            final PluginStorage storage) {
        final String trimmed = Objects.requireNonNull(name, "name").trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Preset name must not be blank");
        }
        final String id = "custom." + UUID.randomUUID().toString().substring(0, 8);
        final ShapePastePreset created =
                new ShapePastePreset(id, trimmed, false, blendWeight, overwriteKeyform, attributeFilter, mirrorConfig);
        synchronized (lock) {
            customPresets.add(created);
            lastUsedPresetId = created.id();
        }
        save(storage);
        return created;
    }

    /**
     * Renames an existing custom preset and persists the change.
     *
     * @param presetId custom preset ID
     * @param newName new non-blank display name
     * @param storage optional plugin storage
     * @return updated preset, or empty if not found or built-in
     */
    public Optional<ShapePastePreset> renameCustomPreset(
            final String presetId, final String newName, final PluginStorage storage) {
        if (presetId == null || presetId.isBlank() || newName == null || newName.isBlank()) {
            return Optional.empty();
        }
        final String trimmed = newName.trim();
        ShapePastePreset updated = null;
        synchronized (lock) {
            for (int i = 0; i < customPresets.size(); i++) {
                final ShapePastePreset existing = customPresets.get(i);
                if (existing.id().equals(presetId) && !existing.builtIn()) {
                    updated = existing.withName(trimmed);
                    customPresets.set(i, updated);
                    break;
                }
            }
        }
        if (updated != null) {
            save(storage);
        }
        return Optional.ofNullable(updated);
    }

    /**
     * Deletes an existing custom preset and persists the change.
     *
     * @param presetId custom preset ID
     * @param storage optional plugin storage
     * @return {@code true} if deleted
     */
    public boolean deleteCustomPreset(final String presetId, final PluginStorage storage) {
        if (presetId == null || presetId.isBlank()) {
            return false;
        }
        boolean removed = false;
        synchronized (lock) {
            for (int i = 0; i < customPresets.size(); i++) {
                if (customPresets.get(i).id().equals(presetId)) {
                    customPresets.remove(i);
                    removed = true;
                    if (presetId.equals(lastUsedPresetId)) {
                        lastUsedPresetId = ShapePastePreset.BUILTIN_FULL_OVERWRITE;
                    }
                    break;
                }
            }
        }
        if (removed) {
            save(storage);
        }
        return removed;
    }

    /**
     * Serializes custom presets and last-used preset ID to deterministic UTF-8 JSON.
     *
     * @param presets custom presets to serialize
     * @param lastUsedId last-used preset ID
     * @return formatted JSON text
     */
    public static String serialize(final List<ShapePastePreset> presets, final String lastUsedId) {
        Objects.requireNonNull(presets, "presets");
        final StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n");
        sb.append("  \"lastUsedPresetId\": ")
                .append(quote(lastUsedId == null ? ShapePastePreset.BUILTIN_FULL_OVERWRITE : lastUsedId))
                .append(",\n");
        sb.append("  \"customPresets\": [");
        boolean first = true;
        for (final ShapePastePreset p : presets) {
            if (p.builtIn()) {
                continue;
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('\n');
            appendPreset(sb, p);
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    /**
     * Parses a persisted JSON payload into custom presets and last-used preset ID.
     *
     * @param json UTF-8 JSON text
     * @return parsed catalog
     */
    public static StoredCatalog parse(final String json) {
        if (json == null || json.isBlank()) {
            return new StoredCatalog(List.of(), ShapePastePreset.BUILTIN_FULL_OVERWRITE);
        }
        final Map<String, ?> root = Json.parseObject(json);
        final String lastUsed = asString(root.get("lastUsedPresetId"), ShapePastePreset.BUILTIN_FULL_OVERWRITE);
        final Object rawPresets = root.get("customPresets");
        if (!(rawPresets instanceof List<?> items)) {
            return new StoredCatalog(List.of(), lastUsed);
        }
        final Map<String, ShapePastePreset> unique = new LinkedHashMap<>();
        for (final Object item : items) {
            if (item instanceof Map<?, ?> map) {
                final ShapePastePreset parsed = decodePreset(map);
                if (parsed != null) {
                    unique.put(parsed.id(), parsed);
                }
            }
        }
        return new StoredCatalog(List.copyOf(unique.values()), lastUsed);
    }

    /**
     * Parsed representation of the persisted preset catalog.
     *
     * @param customPresets loaded custom presets
     * @param lastUsedPresetId loaded last-used preset ID
     */
    public record StoredCatalog(List<ShapePastePreset> customPresets, String lastUsedPresetId) {
        /**
         * Creates a validated stored catalog.
         *
         * @param customPresets loaded custom presets
         * @param lastUsedPresetId loaded last-used preset ID
         */
        public StoredCatalog {
            customPresets = List.copyOf(Objects.requireNonNull(customPresets, "customPresets"));
            lastUsedPresetId = lastUsedPresetId == null ? "" : lastUsedPresetId.trim();
        }
    }

    private static void appendPreset(final StringBuilder sb, final ShapePastePreset p) {
        final ShapePasteAttributeFilter f = p.attributeFilter();
        final ShapeMirrorPasteConfig m = p.mirrorConfig();
        sb.append("    {\n");
        sb.append("      \"id\": ").append(quote(p.id())).append(",\n");
        sb.append("      \"name\": ").append(quote(p.name())).append(",\n");
        sb.append("      \"blendWeight\": ")
                .append(String.format(Locale.ROOT, "%.4f", p.blendWeight()))
                .append(",\n");
        sb.append("      \"overwriteKeyform\": ").append(p.overwriteKeyform()).append(",\n");
        sb.append("      \"attributes\": {")
                .append("\"positions\": ")
                .append(f.positions())
                .append(", \"opacity\": ")
                .append(f.opacity())
                .append(", \"drawOrder\": ")
                .append(f.drawOrder())
                .append(", \"multiplyColor\": ")
                .append(f.multiplyColor())
                .append(", \"screenColor\": ")
                .append(f.screenColor())
                .append(", \"rotationAngle\": ")
                .append(f.rotationAngle())
                .append(", \"rotationScale\": ")
                .append(f.rotationScale())
                .append(", \"artPathWidth\": ")
                .append(f.artPathWidth())
                .append(", \"artPathColor\": ")
                .append(f.artPathColor())
                .append(", \"artPathOpacity\": ")
                .append(f.artPathOpacity())
                .append(", \"artPathCorner\": ")
                .append(f.artPathCorner())
                .append("},\n");
        sb.append("      \"mirror\": {")
                .append("\"enabled\": ")
                .append(m.enabled())
                .append(", \"axis\": ")
                .append(quote(m.axis().name()))
                .append(", \"axisPosition\": ")
                .append(String.format(Locale.ROOT, "%.4f", m.axisPosition()))
                .append(", \"adjustPointOrder\": ")
                .append(m.adjustPointOrder())
                .append(", \"reflectAngle\": ")
                .append(m.reflectAngle())
                .append("}\n");
        sb.append("    }");
    }

    private static ShapePastePreset decodePreset(final Map<?, ?> map) {
        final String id = asString(map.get("id"), "");
        final String name = asString(map.get("name"), "");
        if (id.isBlank() || name.isBlank()) {
            return null;
        }
        final float weight = clampWeight(asFloat(map.get("blendWeight"), 1.0f));
        final boolean overwrite = asBoolean(map.get("overwriteKeyform"), true);
        final ShapePasteAttributeFilter filter = decodeFilter(map.get("attributes"));
        final ShapeMirrorPasteConfig mirror = decodeMirror(map.get("mirror"));
        return new ShapePastePreset(id, name, false, weight, overwrite, filter, mirror);
    }

    private static ShapePasteAttributeFilter decodeFilter(final Object raw) {
        if (!(raw instanceof Map<?, ?> m)) {
            return ShapePasteAttributeFilter.all();
        }
        return new ShapePasteAttributeFilter(
                asBoolean(m.get("positions"), true),
                asBoolean(m.get("opacity"), true),
                asBoolean(m.get("drawOrder"), true),
                asBoolean(m.get("multiplyColor"), true),
                asBoolean(m.get("screenColor"), true),
                asBoolean(m.get("rotationAngle"), true),
                asBoolean(m.get("rotationScale"), true),
                asBoolean(m.get("artPathWidth"), true),
                asBoolean(m.get("artPathColor"), true),
                asBoolean(m.get("artPathOpacity"), true),
                asBoolean(m.get("artPathCorner"), true));
    }

    private static ShapeMirrorPasteConfig decodeMirror(final Object raw) {
        if (!(raw instanceof Map<?, ?> m)) {
            return ShapeMirrorPasteConfig.disabled();
        }
        final boolean enabled = asBoolean(m.get("enabled"), false);
        final MirrorAxis axis = parseAxis(asString(m.get("axis"), "NONE"));
        final float axisPosition = asFloat(m.get("axisPosition"), 0.0f);
        final boolean adjustPointOrder = asBoolean(m.get("adjustPointOrder"), false);
        final boolean reflectAngle = asBoolean(m.get("reflectAngle"), false);
        if (!enabled || axis == MirrorAxis.NONE) {
            return ShapeMirrorPasteConfig.disabled();
        }
        return new ShapeMirrorPasteConfig(
                true, axis, Float.isFinite(axisPosition) ? axisPosition : 0.0f, adjustPointOrder, reflectAngle);
    }

    private static MirrorAxis parseAxis(final String raw) {
        try {
            return MirrorAxis.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ex) {
            return MirrorAxis.NONE;
        }
    }

    private static float clampWeight(final float value) {
        if (!Float.isFinite(value)) {
            return 1.0f;
        }
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private static String asString(final Object raw, final String fallback) {
        return raw instanceof String s && !s.isBlank() ? s.trim() : fallback;
    }

    private static boolean asBoolean(final Object raw, final boolean fallback) {
        return raw instanceof Boolean b ? b : fallback;
    }

    private static float asFloat(final Object raw, final float fallback) {
        if (raw instanceof Number n) {
            return n.floatValue();
        }
        if (raw instanceof String s) {
            try {
                return Float.parseFloat(s.trim());
            } catch (final NumberFormatException ignored) {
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
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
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
