package dev.turboism.sdk.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CardWindowRequestContractTest {

    private static final CardWindowRequest.NavigationLabels NAV =
            new CardWindowRequest.NavigationLabels("Close", "Previous", "Next", "Finish");

    @Test
    void constructsPlainAndMarkdownPagesWithValidatedLinks() {
        final CardWindowRequest.CardLink docs = new CardWindowRequest.CardLink("Docs", "https://turboism.dev/docs");
        final CardWindowRequest.ClosingSection closing =
                new CardWindowRequest.ClosingSection("Need help?", "Visit our docs.", docs);
        final CardWindowRequest.Page page1 =
                CardWindowRequest.Page.plain("Welcome", "Intro text", List.of("Step 1"), List.of(docs), closing);
        final CardWindowRequest.Page page2 = CardWindowRequest.Page.markdown(
                "What's New",
                "Release summary",
                List.of("Use **bold** and `code`."),
                List.of("See [guide](https://turboism.dev/guide)"),
                List.of(docs),
                null);

        final CardWindowRequest request = new CardWindowRequest("onboarding", "Welcome", NAV, List.of(page1, page2));
        assertEquals(2, request.pages().size());
        assertFalse(request.pages().get(0).markdown());
        assertTrue(request.pages().get(1).markdown());
    }

    @Test
    void validatesLinkSchemesAndHosts() {
        assertTrue(CardWindowRequest.CardLink.isAllowedHttpUrl("https://turboism.dev/docs"));
        assertTrue(CardWindowRequest.CardLink.isAllowedHttpUrl("http://localhost:8080/help"));
        assertFalse(CardWindowRequest.CardLink.isAllowedHttpUrl("javascript:alert(1)"));
        assertFalse(CardWindowRequest.CardLink.isAllowedHttpUrl("file:///etc/passwd"));
        assertFalse(CardWindowRequest.CardLink.isAllowedHttpUrl("https:///no-host"));
        assertFalse(CardWindowRequest.CardLink.isAllowedHttpUrl("not a uri"));

        assertThrows(
                IllegalArgumentException.class, () -> new CardWindowRequest.CardLink("Bad", "javascript:alert(1)"));
        assertThrows(IllegalArgumentException.class, () -> new CardWindowRequest.CardLink("Bad", "file:///tmp/a"));
        assertThrows(
                IllegalArgumentException.class, () -> new CardWindowRequest.CardLink("Bad", "https:///missing-host"));
    }

    @Test
    void rejectsEmptyPagesAndFailsClosedOnUnavailableService() {
        assertThrows(IllegalArgumentException.class, () -> new CardWindowRequest("guide", "Guide", NAV, List.of()));

        final CardWindowRequest valid = new CardWindowRequest(
                "guide", "Guide", NAV, List.of(CardWindowRequest.Page.plain("Page 1", List.of("Line 1"))));
        assertThrows(
                UnsupportedOperationException.class,
                () -> UiHostCapabilityService.unavailable().openCardWindow(valid));
        assertThrows(
                NullPointerException.class,
                () -> UiHostCapabilityService.unavailable().openCardWindow(null));
    }

    @Test
    void withModalExcludedTogglesFlagAndPreservesStateAcrossCopyHelpers() {
        final CardWindowRequest base = new CardWindowRequest(
                "physics-guide",
                "Physics Guide",
                NAV,
                List.of(CardWindowRequest.Page.plain("Page 1", List.of("Line 1"))));
        assertFalse(base.modalExcluded());

        final CardWindowRequest excluded = base.withModalExcluded(true);
        assertTrue(excluded.modalExcluded());

        final CardWindowRequest withDismiss = excluded.withOnDismissed(() -> {});
        assertTrue(withDismiss.modalExcluded(), "withOnDismissed must preserve modalExcluded");
        assertFalse(withDismiss.withModalExcluded(false).modalExcluded());
    }
}
