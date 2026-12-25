package dev.turboism.sdk.cubism.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HistoryVocabularyTest {

    @Test
    void standardVocabularyLoadsAllDeclaredCategoriesAndIsCached() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        assertSame(vocabulary, HistoryVocabulary.standard());

        assertTrue(vocabulary.targets().size() >= 68, "expected at least 68 targets (53+ structured and 15 SWING.*)");
        assertTrue(vocabulary.properties().size() >= 64, "expected at least 64 properties");
        assertTrue(vocabulary.degradations().size() >= 47, "expected at least 47 degradation codes");

        final long swingTier1Count = vocabulary.targets().values().stream()
                .filter(entry -> "SWING_TIER1".equals(entry.category()))
                .count();
        assertEquals(16, swingTier1Count, "expected all 16 SWING.* Tier-1 domain targets");

        final long swingDegradationCount = vocabulary.degradations().keySet().stream()
                .filter(code -> code.startsWith("history.swing."))
                .count();
        assertEquals(42, swingDegradationCount, "expected all 42 history.swing.* degradation codes");

        assertTrue(vocabulary.target("ROTATE_3D").isPresent());
        assertTrue(vocabulary.target("SWING.PHYSICS").isPresent());
        assertTrue(vocabulary.target("SWING.MANAGER").isPresent());
        assertTrue(
                vocabulary.degradation("history.swing.legacy-ui.opaque-value").isPresent());
        assertTrue(vocabulary.property("atlasIndex").isPresent());
        assertTrue(vocabulary.property("trackIndex").isPresent());
        assertTrue(vocabulary
                .degradation("history.swing.tier1-projected")
                .map(HistoryVocabulary.DegradationEntry::preferDomainTarget)
                .orElse(false));
        assertFalse(vocabulary.requiredI18nKeys().isEmpty());
    }

    @Test
    void viewsAreUnmodifiable() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        assertThrows(
                UnsupportedOperationException.class, () -> vocabulary.targets().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.properties().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.degradations().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.requiredI18nKeys().clear());
    }

    @Test
    void rejectsMalformedOrUnsupportedVocabularyJson() {
        assertThrows(IllegalArgumentException.class, () -> HistoryVocabulary.parse("{}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HistoryVocabulary.parse(
                        "{\"format\":\"wrong\",\"schemaVersion\":1,\"targets\":[],\"properties\":[],\"degradations\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HistoryVocabulary.parse(
                        "{\"format\":\"turboism.history-vocabulary/v1\",\"schemaVersion\":2,\"targets\":[],\"properties\":[],\"degradations\":[]}"));
    }
}
