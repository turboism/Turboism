package dev.turboism.plugin.scenepalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.table.SceneTableService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class SceneTableSorterTest {

    private static final String SCOPE_A = "a".repeat(64);
    private static final String SCOPE_B = "b".repeat(64);

    @Test
    void cyclesDescendingAscendingAndRestoresAuthoritativeOrder() {
        final FakeService service = new FakeService();
        final SceneTableSorter sorter = new SceneTableSorter(service);
        sorter.onSnapshot(snapshot());

        sorter.onHeaderClick(click("name"));
        assertEquals(List.of("scene-10", "scene-2", "scene-1"), service.order);
        assertEquals("Name ↓", service.headers.get("name"));

        sorter.onHeaderClick(click("name"));
        assertEquals(List.of("scene-1", "scene-2", "scene-10"), service.order);
        assertEquals("Name ↑", service.headers.get("name"));

        sorter.onHeaderClick(click("name"));
        assertEquals(List.of(), service.order, "clearing sort must clear the temporary view order");
        assertEquals("Name", service.headers.get("name"));
        assertTrue(service.manualReordering, "manual reordering must stay enabled for authoritative moves");
    }

    @Test
    void doesNotOverrideAuthoritativeOrderOnSnapshotWhenUnsorted() {
        final FakeService service = new FakeService();
        final SceneTableSorter sorter = new SceneTableSorter(service);

        sorter.onSnapshot(snapshot(SCOPE_A));
        assertTrue(service.setItemOrderCalls.isEmpty(), "unsorted snapshot must not overwrite authoritative order");
        assertTrue(service.manualReordering);

        sorter.onSnapshot(new SceneTableService.TableSnapshot(
                SceneTableService.SCENE_TABLE_ID,
                SCOPE_B,
                snapshot().columns(),
                List.of(item("other-2", "Other 2"), item("other-1", "Other 1"))));
        assertTrue(service.setItemOrderCalls.isEmpty());
    }

    @Test
    void reappliesActiveSortOnUpdatedSnapshotAndClearsOnManualOrderChange() {
        final FakeService service = new FakeService();
        final SceneTableSorter sorter = new SceneTableSorter(service);
        sorter.onSnapshot(snapshot(SCOPE_A));

        sorter.onHeaderClick(click("name"));
        assertEquals(List.of("scene-10", "scene-2", "scene-1"), service.order);

        sorter.onSnapshot(new SceneTableService.TableSnapshot(
                SceneTableService.SCENE_TABLE_ID,
                SCOPE_A,
                snapshot().columns(),
                List.of(item("scene-1", "Scene 1"), item("scene-20", "Scene 20"), item("scene-2", "Scene 2"))));
        assertEquals(List.of("scene-20", "scene-2", "scene-1"), service.order);

        sorter.onItemOrderChanged(new SceneTableService.ItemOrderChanged(
                SceneTableService.SCENE_TABLE_ID, SCOPE_A, List.of("scene-2", "scene-1", "scene-20")));
        assertEquals("Name", service.headers.get("name"));
    }

    @Test
    void closeRestoresHeaderClearsTemporaryOrderAndDisablesManualReordering() {
        final FakeService service = new FakeService();
        final SceneTableSorter sorter = new SceneTableSorter(service);
        sorter.onSnapshot(snapshot(SCOPE_A));
        sorter.onHeaderClick(click("name"));
        assertEquals("Name ↓", service.headers.get("name"));
        assertEquals(List.of("scene-10", "scene-2", "scene-1"), service.order);

        sorter.close();
        assertEquals("Name", service.headers.get("name"));
        assertEquals(List.of(), service.order);
        assertFalse(service.manualReordering);
    }

    @Test
    void comparesNumericRunsNaturallyWithoutOverflow() {
        assertTrue(SceneTableSorter.compareNatural("Scene 2", "Scene 10") < 0);
        assertTrue(SceneTableSorter.compareNatural("Scene 99999999999999999999", "Scene 10") > 0);
    }

    private static SceneTableService.HeaderClick click(final String columnId) {
        return new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, columnId);
    }

    private static SceneTableService.TableSnapshot snapshot() {
        return new SceneTableService.TableSnapshot(
                SceneTableService.SCENE_TABLE_ID,
                List.of(new SceneTableService.Column("name", "Name")),
                List.of(item("scene-2", "Scene 2"), item("scene-10", "Scene 10"), item("scene-1", "Scene 1")));
    }

    private static SceneTableService.TableSnapshot snapshot(final String scopeId) {
        return new SceneTableService.TableSnapshot(
                SceneTableService.SCENE_TABLE_ID,
                scopeId,
                snapshot().columns(),
                snapshot().items());
    }

    private static SceneTableService.Item item(final String id, final String name) {
        return new SceneTableService.Item(id, Map.of("name", name));
    }

    private static final class FakeService implements SceneTableService {
        private final Map<String, String> headers = new LinkedHashMap<>();
        private final List<String> positions = new ArrayList<>();
        private final List<List<String>> setItemOrderCalls = new ArrayList<>();
        private List<String> order = List.of();
        private boolean manualReordering;

        @Override
        public void setHeader(final String tableId, final String columnId, final String label) {
            headers.put(columnId, label);
        }

        @Override
        public void setItemPosition(final String tableId, final String itemId, final int position) {
            while (positions.size() <= position) positions.add(null);
            positions.set(position, itemId);
            order = List.copyOf(positions);
        }

        @Override
        public void setItemOrder(final String tableId, final List<String> itemIds) {
            positions.clear();
            positions.addAll(itemIds);
            order = List.copyOf(itemIds);
            setItemOrderCalls.add(order);
        }

        @Override
        public void setManualReordering(final String tableId, final boolean enabled) {
            manualReordering = enabled;
        }
    }
}
