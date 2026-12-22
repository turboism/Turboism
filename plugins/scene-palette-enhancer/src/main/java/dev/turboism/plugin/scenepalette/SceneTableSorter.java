package dev.turboism.plugin.scenepalette;

import dev.turboism.sdk.ui.table.SceneTableService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Plugin-owned Scene palette temporary sorting policy.
 *
 * <p>Column sorting is strictly a view-only overlay on the Scene palette table. Clearing the
 * active sort column restores the authoritative Cubism document order and re-enables manual
 * drag-and-drop reordering, which commits directly to the document.</p>
 */
final class SceneTableSorter implements AutoCloseable {

    private final SceneTableService service;
    private final Map<String, String> baseHeaders = new HashMap<>();
    private SceneTableService.TableSnapshot snapshot;
    private boolean closed;
    private String sortColumn;
    private boolean ascending;
    private boolean temporaryOrderActive;

    SceneTableSorter(final SceneTableService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    synchronized void onSnapshot(final SceneTableService.TableSnapshot next) {
        if (closed) return;
        snapshot = Objects.requireNonNull(next, "next");
        next.columns().forEach(column -> baseHeaders.put(column.id(), stripMarker(column.label())));
        apply();
    }

    synchronized void onItemOrderChanged(final SceneTableService.ItemOrderChanged changed) {
        // Authoritative scene order is owned by the Cubism animation document; no sidecar store is written.
        if (closed || !Objects.equals(SceneTableService.SCENE_TABLE_ID, changed.tableId())) {
            return;
        }
        if (sortColumn != null || temporaryOrderActive) {
            sortColumn = null;
            ascending = false;
            temporaryOrderActive = false;
            applyHeadersAndReordering();
        }
    }

    synchronized void onHeaderClick(final SceneTableService.HeaderClick click) {
        if (closed || snapshot == null || !Objects.equals(snapshot.tableId(), click.tableId())) return;
        if (!Objects.equals(sortColumn, click.columnId())) {
            sortColumn = click.columnId();
            ascending = false;
        } else if (!ascending) {
            ascending = true;
        } else {
            sortColumn = null;
            ascending = false;
        }
        apply();
    }

    private void apply() {
        final SceneTableService.TableSnapshot current = snapshot;
        if (closed || current == null) {
            return;
        }
        applyHeadersAndReordering();
        if (sortColumn == null) {
            if (temporaryOrderActive) {
                temporaryOrderActive = false;
                service.setItemOrder(current.tableId(), List.of());
            }
            return;
        }
        final List<SceneTableService.Item> sorted = new ArrayList<>(current.items());
        final int direction = ascending ? 1 : -1;
        sorted.sort((left, right) -> direction
                * compareNatural(
                        left.cells().getOrDefault(sortColumn, ""), right.cells().getOrDefault(sortColumn, "")));
        temporaryOrderActive = true;
        service.setItemOrder(
                current.tableId(),
                sorted.stream().map(SceneTableService.Item::id).toList());
    }

    private void applyHeadersAndReordering() {
        final SceneTableService.TableSnapshot current = snapshot;
        if (closed || current == null) {
            return;
        }
        service.setManualReordering(current.tableId(), sortColumn == null);
        current.columns()
                .forEach(column -> service.setHeader(
                        current.tableId(),
                        column.id(),
                        baseHeaders.getOrDefault(column.id(), stripMarker(column.label())) + marker(column.id())));
    }

    private String marker(final String columnId) {
        if (!Objects.equals(sortColumn, columnId)) {
            return "";
        }
        return ascending ? " ↑" : " ↓";
    }

    private static String stripMarker(final String label) {
        if (label == null) return "";
        return label.replaceFirst(" [↑↓]$", "");
    }

    static int compareNatural(final String left, final String right) {
        final String a = Objects.requireNonNullElse(left, "");
        final String b = Objects.requireNonNullElse(right, "");
        int ai = 0;
        int bi = 0;
        while (ai < a.length() && bi < b.length()) {
            final char ac = a.charAt(ai);
            final char bc = b.charAt(bi);
            if (Character.isDigit(ac) && Character.isDigit(bc)) {
                int aEnd = ai;
                int bEnd = bi;
                while (aEnd < a.length() && Character.isDigit(a.charAt(aEnd))) aEnd++;
                while (bEnd < b.length() && Character.isDigit(b.charAt(bEnd))) bEnd++;
                final String aNumber = stripLeadingZeroes(a.substring(ai, aEnd));
                final String bNumber = stripLeadingZeroes(b.substring(bi, bEnd));
                final int numberOrder = Comparator.comparingInt(String::length)
                        .thenComparing(String::compareTo)
                        .compare(aNumber, bNumber);
                if (numberOrder != 0) return numberOrder;
                ai = aEnd;
                bi = bEnd;
                continue;
            }
            final int characterOrder = Character.compare(Character.toLowerCase(ac), Character.toLowerCase(bc));
            if (characterOrder != 0) return characterOrder;
            ai++;
            bi++;
        }
        return Integer.compare(a.length(), b.length());
    }

    private static String stripLeadingZeroes(final String value) {
        final String stripped = value.replaceFirst("^0+(?!$)", "");
        return stripped.toLowerCase(Locale.ROOT);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        final String tableId = snapshot == null ? SceneTableService.SCENE_TABLE_ID : snapshot.tableId();
        baseHeaders.forEach((columnId, base) -> service.setHeader(tableId, columnId, stripMarker(base)));
        service.setManualReordering(tableId, false);
        service.setItemOrder(tableId, List.of());
        snapshot = null;
        sortColumn = null;
        ascending = false;
        baseHeaders.clear();
    }
}
