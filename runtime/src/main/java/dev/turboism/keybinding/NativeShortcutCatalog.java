package dev.turboism.keybinding;

import java.awt.Component;
import java.awt.Frame;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;

/**
 * Enumerates the host's native shortcuts by walking the menu bars of every open frame and
 * collecting the {@link JMenuItem#getAccelerator() accelerators} the host itself declares.
 * Reading live menus keeps the catalog correct for whichever Cubism version is running and
 * reflects shortcuts the user already customized inside the host — no per-version key tables
 * are maintained.
 *
 * <p>Row ids derive from the menu path so the same command keeps a stable identity across
 * restarts (within one UI language); labels follow the host's own localized menu text.
 * Commands whose shortcuts are not exposed through menu accelerators (tool keys, canvas
 * gestures) are not discoverable this way — users can still add them through the
 * key-forwarding rows.</p>
 *
 * <p>{@link #scan()} touches Swing components and must run on the EDT.</p>
 */
final class NativeShortcutCatalog {

    private static final Function<String, String> NO_EDITOR_COMMAND_RESOLVER = nativeId -> "";

    private NativeShortcutCatalog() {}

    /** Scans the menu bar of every known frame. Must be called on the EDT. */
    static List<KeybindingTable.NativeRow> scan() {
        return scan(NO_EDITOR_COMMAND_RESOLVER);
    }

    /**
     * Scans the menu bar of every known frame, resolving each menu item's action command to a
     * canonical {@code EditorCommand} identifier via {@code editorCommandIdResolver}. Must be
     * called on the EDT.
     */
    static List<KeybindingTable.NativeRow> scan(final Function<String, String> editorCommandIdResolver) {
        return collect(
                editorCommandIdResolver,
                Arrays.stream(Frame.getFrames())
                        .filter(frame -> frame instanceof JFrame)
                        .map(frame -> ((JFrame) frame).getJMenuBar())
                        .filter(Objects::nonNull)
                        .toArray(JMenuBar[]::new));
    }

    /** Collects shared commands once across menu bars; also usable in headless tests. */
    static List<KeybindingTable.NativeRow> collect(final JMenuBar... bars) {
        return collect(NO_EDITOR_COMMAND_RESOLVER, bars);
    }

    /**
     * Collects shared commands once across menu bars, resolving each menu item's action command
     * to a canonical {@code EditorCommand} identifier via {@code editorCommandIdResolver}.
     */
    static List<KeybindingTable.NativeRow> collect(
            final Function<String, String> editorCommandIdResolver, final JMenuBar... bars) {
        final Function<String, String> resolver =
                Objects.requireNonNull(editorCommandIdResolver, "editorCommandIdResolver");
        final List<KeybindingTable.NativeRow> rows = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        final Set<Command> commands = new LinkedHashSet<>();
        for (JMenuBar bar : bars) {
            collect(bar, resolver, rows, seen, commands);
        }
        return rows;
    }

    /** Menu copies share a command only when both the full path and target stroke match. */
    private record Command(List<String> path, String stroke) {}

    private static void collect(
            final JMenuBar bar,
            final Function<String, String> editorCommandIdResolver,
            final List<KeybindingTable.NativeRow> rows,
            final Set<String> seen,
            final Set<Command> commands) {
        for (Component component : bar.getComponents()) {
            if (component instanceof JMenu menu) {
                walk(menu, editorCommandIdResolver, new ArrayList<>(), rows, seen, commands);
            }
        }
    }

    private static void walk(
            final JMenu menu,
            final Function<String, String> editorCommandIdResolver,
            final List<String> path,
            final List<KeybindingTable.NativeRow> rows,
            final Set<String> seen,
            final Set<Command> commands) {
        final List<String> deeper = new ArrayList<>(path);
        deeper.add(text(menu));
        for (Component component : menu.getMenuComponents()) {
            if (component instanceof JMenu submenu) {
                walk(submenu, editorCommandIdResolver, deeper, rows, seen, commands);
            } else if (component instanceof JMenuItem item) {
                final KeyStroke accelerator = item.getAccelerator();
                if (accelerator == null) {
                    continue;
                }
                final List<String> full = new ArrayList<>(deeper);
                full.add(text(item));
                final String stroke = KeyStrokeCodec.display(KeyStrokeCodec.encode(accelerator));
                if (!commands.add(new Command(List.copyOf(full), stroke))) {
                    continue;
                }
                final String label = String.join(" › ", full);
                final String id = uniqueId(full, seen);
                final String resolved = editorCommandIdResolver.apply(item.getActionCommand());
                final String editorCommandId = resolved == null ? "" : resolved;
                rows.add(new KeybindingTable.NativeRow(
                        id, label, stroke, KeybindingTable.State.UNSET, "", false, rows.size(), editorCommandId));
            }
        }
    }

    /**
     * Derives a stable row id from the menu path. Readable slugs keep the persisted file
     * inspectable; paths that sanitize to nothing fall back to a content hash. Collisions
     * (two menus sharing a leaf name) get a numeric suffix.
     */
    private static String uniqueId(final List<String> path, final Set<String> seen) {
        final String joined = String.join("/", path);
        String slug = joined.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-");
        slug = slug.replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            slug = Integer.toHexString(joined.hashCode());
        }
        String id = "menu/" + slug;
        int suffix = 2;
        while (seen.contains(id)) {
            id = "menu/" + slug + "-" + suffix++;
        }
        seen.add(id);
        return id;
    }

    /**
     * Merges a scanned native catalog into {@code table}, preserving user-set bindings and
     * forward-target overrides while updating labels, native strokes, and {@code editorCommandId}.
     *
     * @return {@code true} if any native row was added or modified
     */
    static boolean mergeRows(
            final KeybindingTable table,
            final List<KeybindingTable.NativeRow> catalog,
            final java.util.Map<String, String> catalogStrokes,
            final Set<String> nativeOverrides) {
        boolean changed = false;
        for (KeybindingTable.NativeRow row : catalog) {
            catalogStrokes.put(row.id(), row.nativeStroke());
            final KeybindingTable.NativeRow existing = table.nativeRows().get(row.id());
            if (existing == null) {
                table.putNativeRow(row);
                changed = true;
            } else if (!existing.custom()) {
                final String stroke = nativeOverrides.contains(row.id()) ? existing.nativeStroke() : row.nativeStroke();
                final String commandId =
                        row.editorCommandId().isBlank() ? existing.editorCommandId() : row.editorCommandId();
                if (!existing.label().equals(row.label())
                        || !existing.nativeStroke().equals(stroke)
                        || !existing.editorCommandId().equals(commandId)) {
                    table.putNativeRow(new KeybindingTable.NativeRow(
                            row.id(),
                            row.label(),
                            stroke,
                            existing.state(),
                            existing.boundStroke(),
                            false,
                            existing.order(),
                            commandId));
                    changed = true;
                }
            }
        }
        return changed;
    }

    /** Menu text minus mnemonic markers; empty labels fall back to an em dash. */
    private static String text(final JMenuItem item) {
        final String raw = item.getText();
        if (raw == null || raw.isBlank()) {
            return "—";
        }
        return raw.replace("&", "").trim();
    }
}
