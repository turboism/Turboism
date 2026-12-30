package dev.turboism.keybinding;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Captures immutable persistence snapshots from a {@link KeybindingTable}. */
final class KeybindingSnapshotter {

    private KeybindingSnapshotter() {}

    static KeybindingStore.Snapshot capture(final KeybindingTable table, final Map<String, String> catalogStrokes) {
        final Map<String, String> pluginStates = new TreeMap<>(table.pluginBindingStates());
        final Map<String, String> nativeStates = new TreeMap<>();
        final Map<String, String> nativeKeys = new TreeMap<>();
        final List<KeybindingStore.CustomNative> customs = new ArrayList<>();
        for (final KeybindingTable.NativeRow row : table.nativeRows().values()) {
            if (row.state() != KeybindingTable.State.UNSET) {
                nativeStates.put(row.id(), encodeState(row.state(), row.boundStroke()));
            }
            if (row.custom()) {
                customs.add(new KeybindingStore.CustomNative(row.id(), row.label(), row.nativeStroke(), row.order()));
            } else if (!row.nativeStroke().equals(catalogStrokes.get(row.id()))) {
                // Persisted only when a row's forward target diverges from what the host
                // itself reported (e.g. a setNativeStroke override or a stale catalog).
                nativeKeys.put(row.id(), row.nativeStroke());
            }
        }
        return new KeybindingStore.Snapshot(
                Map.copyOf(pluginStates), Map.copyOf(nativeStates), Map.copyOf(nativeKeys), customs, List.of());
    }

    static String encodeState(final KeybindingTable.State state, final String stroke) {
        return switch (state) {
            case BOUND -> "BOUND:" + stroke;
            case DISABLED -> "DISABLED";
            case UNSET -> "";
        };
    }

    record ProfileDocument(
            Integer version,
            Map<String, String> pluginStates,
            Map<String, String> nativeStates,
            Map<String, String> nativeKeyOverrides,
            List<ProfileCustomNative> customs) {}

    record ProfileCustomNative(String id, String label, String nativeStroke, int order) {}
}
