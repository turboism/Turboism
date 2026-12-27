package dev.turboism.ui.contribution;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class KeyedUiContributionStoreTest {

    private static final String PLUGIN_ID = "dev.turboism.plugin.test";
    private static final String AUTHORITY_IN_USE = "test contribution authority is already in use";
    private static final String UNREGISTERED = "test contribution registration is not bound";

    @Test
    void bindContributionAuthorityAllowsRebindWhenEmptyOrSameInstanceAndRefusesDifferentWhenInUse() {
        EditorUiContributionAuthority first = new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        EditorUiContributionAuthority second = new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        EditorUiContributionAuthority third = new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        KeyedUiContributionStore<String> store = new KeyedUiContributionStore<>(
                PLUGIN_ID, EditorUiFamily.MAIN_TOOLBAR, first, AUTHORITY_IN_USE, UNREGISTERED);

        assertThrows(NullPointerException.class, () -> store.bindContributionAuthority(null));
        assertDoesNotThrow(() -> store.bindContributionAuthority(second));

        Registration registration = store.contribute("item.one", 10, "payload-1", () -> {});
        assertDoesNotThrow(() -> store.bindContributionAuthority(second));
        IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> store.bindContributionAuthority(third));
        assertEquals(AUTHORITY_IN_USE, error.getMessage());

        registration.close();
        assertDoesNotThrow(() -> store.bindContributionAuthority(third));
        Registration routed = store.contribute("item.two", 20, "payload-2", () -> {});
        assertEquals(1, third.contributions(EditorUiFamily.MAIN_TOOLBAR).size());
        assertEquals(0, second.contributions(EditorUiFamily.MAIN_TOOLBAR).size());
        routed.close();
    }

    @Test
    void replaceByKeyClosesPreviousAuthorityRegistrationAndProtectsReplacementFromStaleClose() {
        EditorUiContributionAuthority authority = new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        KeyedUiContributionStore<String> store = new KeyedUiContributionStore<>(
                PLUGIN_ID, EditorUiFamily.PALETTE_TOOLBAR, authority, AUTHORITY_IN_USE, UNREGISTERED);
        AtomicInteger changes = new AtomicInteger();

        Registration first = store.contribute("item.dup", 1, "v1", changes::incrementAndGet);
        assertEquals(List.of("v1"), store.snapshotValues());
        assertEquals(1, changes.get());

        Registration second = store.contribute("item.dup", 2, "v2", changes::incrementAndGet);
        assertEquals(1, store.size());
        assertTrue(store.containsKey("item.dup"));
        assertEquals(List.of("v2"), store.snapshotValues());
        assertEquals(2, changes.get());
        assertEquals(
                "v2",
                authority.contributions(EditorUiFamily.PALETTE_TOOLBAR).get(0).descriptor());

        first.close();
        first.close();
        assertEquals(1, store.size());
        assertTrue(store.containsKey("item.dup"));
        assertEquals(List.of("v2"), store.snapshotValues());
        assertEquals(1, authority.contributions(EditorUiFamily.PALETTE_TOOLBAR).size());
        assertEquals(3, changes.get());

        second.close();
        second.close();
        assertEquals(0, store.size());
        assertFalse(store.containsKey("item.dup"));
        assertTrue(store.snapshotValues().isEmpty());
        assertTrue(authority.contributions(EditorUiFamily.PALETTE_TOOLBAR).isEmpty());
        assertEquals(4, changes.get());
    }

    @Test
    void rollsBackPendingEntryWhenAuthorityThrowsRuntimeException() {
        EditorUiContributionAuthority authority = new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        authority.close();
        KeyedUiContributionStore<String> store = new KeyedUiContributionStore<>(
                PLUGIN_ID, EditorUiFamily.MENU, authority, AUTHORITY_IN_USE, UNREGISTERED);
        AtomicInteger changes = new AtomicInteger();

        assertThrows(
                IllegalStateException.class,
                () -> store.contribute("item.fail", 1, "payload", changes::incrementAndGet));

        assertFalse(store.containsKey("item.fail"));
        assertEquals(0, store.size());
        assertTrue(store.snapshotValues().isEmpty());
        assertEquals(0, changes.get());
    }

    @Test
    void rollsBackPendingEntryWhenAuthorityThrowsError() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        long generation = lifecycle.connecting().generation();
        lifecycle.ready(generation, Set.of(EditorUiFamily.PALETTE_FILTER));
        EditorUiContributionAuthority authority = new EditorUiContributionAuthority(lifecycle);
        authority.installProvider(new ErrorOnNonEmptyProvider(EditorUiFamily.PALETTE_FILTER, generation));
        KeyedUiContributionStore<String> store = new KeyedUiContributionStore<>(
                PLUGIN_ID, EditorUiFamily.PALETTE_FILTER, authority, AUTHORITY_IN_USE, UNREGISTERED);
        AtomicInteger changes = new AtomicInteger();

        AssertionError error = assertThrows(
                AssertionError.class, () -> store.contribute("item.error", 1, "payload", changes::incrementAndGet));
        assertEquals("simulated host error", error.getMessage());

        assertFalse(store.containsKey("item.error"));
        assertEquals(0, store.size());
        assertTrue(store.snapshotValues().isEmpty());
        assertEquals(0, changes.get());
    }

    private static final class ErrorOnNonEmptyProvider implements EditorUiContributionProvider {
        private final EditorUiFamily family;
        private final EditorUiProviderAdmission admission;

        private ErrorOnNonEmptyProvider(final EditorUiFamily family, final long generation) {
            this.family = family;
            this.admission = EditorUiProviderAdmission.admitted(
                    family,
                    generation,
                    new EditorUiProviderAdmission.VerificationEvidence(
                            "5.3.02", 42, "a".repeat(64), "adapter.editor-ui.palette-filter"));
        }

        @Override
        public EditorUiFamily family() {
            return family;
        }

        @Override
        public EditorUiProviderAdmission admission() {
            return admission;
        }

        @Override
        public Registration apply(final long hostGeneration, final List<EditorUiContribution<?>> contributions) {
            if (!contributions.isEmpty()) {
                throw new AssertionError("simulated host error");
            }
            return () -> {};
        }
    }
}
