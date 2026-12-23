package dev.turboism.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CardWindowRequest;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.ProgressDialogRequest;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.UiThemeTokens;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RuntimeUiHostProgressThemeCardTest {

    private static final CardWindowRequest.NavigationLabels NAV =
            new CardWindowRequest.NavigationLabels("Close", "Previous", "Next", "Finish");

    @Test
    void openProgressDialogEnforcesDialogPermission() {
        final RuntimeUiHostCapabilityService denied = new RuntimeUiHostCapabilityService(
                deniedChecker(), "plugin.progress", UiHostStateSource.DEFAULT, new DisposableScope());
        final ProgressDialogRequest request = new ProgressDialogRequest("job.1", "Working", "Starting");
        assertThrows(CubismPermissionException.class, () -> denied.openProgressDialog(request));
    }

    @Test
    void openCardWindowEnforcesDialogPermission() {
        final RuntimeUiHostCapabilityService denied = new RuntimeUiHostCapabilityService(
                deniedChecker(), "plugin.card", UiHostStateSource.DEFAULT, new DisposableScope());
        final CardWindowRequest request = new CardWindowRequest(
                "guide.1", "Welcome", NAV, List.of(CardWindowRequest.Page.plain("Step 1", List.of("Hello"))));
        assertThrows(CubismPermissionException.class, () -> denied.openCardWindow(request));
    }

    @Test
    void themeTokensReflectActiveColorModeAndExplicitOverride() {
        final UiHostStateSource darkSource = new UiHostStateSource() {
            @Override
            public UiHostColorMode currentColorMode() {
                return UiHostColorMode.DARK;
            }
        };
        final RuntimeUiHostCapabilityService service =
                new RuntimeUiHostCapabilityService(deniedChecker(), "plugin.theme", darkSource, new DisposableScope());

        assertEquals(UiThemeTokens.DARK, service.themeTokens());
        assertEquals(UiThemeTokens.DARK, service.themeTokens(null));
        assertEquals(UiThemeTokens.LIGHT, service.themeTokens(UiHostColorMode.LIGHT));
        assertEquals(UiThemeTokens.DARK, service.themeTokens(UiHostColorMode.DARK));
    }

    @Test
    void progressDialogDelegatesToAdapterDispatchesCancelAndDisposesWithScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicInteger closeCount = new AtomicInteger();
        final AtomicInteger cancelCount = new AtomicInteger();
        final AtomicReference<String> lastMessage = new AtomicReference<>();
        final AtomicInteger lastValue = new AtomicInteger(-1);
        final AtomicInteger lastMax = new AtomicInteger(-1);
        final AtomicBoolean indeterminate = new AtomicBoolean(true);
        final AtomicBoolean focused = new AtomicBoolean();
        final AtomicReference<ProgressDialogRequest> capturedRequest = new AtomicReference<>();

        final UiSurfaceAdapter adapter = new StubUiSurfaceAdapter() {
            @Override
            public AdapterResult<ProgressDialogHandle> openProgressDialog(final ProgressDialogRequest request) {
                capturedRequest.set(request);
                return AdapterResult.available(new ProgressDialogHandle() {
                    private final AtomicBoolean cancelled = new AtomicBoolean();

                    @Override
                    public void setMessage(final String message) {
                        lastMessage.set(message);
                    }

                    @Override
                    public void setProgress(final int value, final int maximum) {
                        indeterminate.set(false);
                        lastValue.set(value);
                        lastMax.set(maximum);
                    }

                    @Override
                    public void setIndeterminate() {
                        indeterminate.set(true);
                    }

                    @Override
                    public void focus() {
                        focused.set(true);
                    }

                    @Override
                    public boolean isCancelled() {
                        return cancelled.get();
                    }

                    @Override
                    public void close() {
                        closeCount.incrementAndGet();
                    }
                });
            }
        };

        final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                allowDialogChecker(),
                "plugin.progress",
                UiHostStateSource.DEFAULT,
                scope,
                StatusToolbarAdapter.safeMode(),
                adapter);

        final ProgressDialogRequest request = new ProgressDialogRequest("batch", "Batch Job", "Preparing")
                .withCancel("Cancel", cancelCount::incrementAndGet);
        final ProgressDialogHandle handle = service.openProgressDialog(request);

        handle.setMessage("Step 1/4");
        handle.setProgress(1, 4);
        assertEquals("Step 1/4", lastMessage.get());
        assertEquals(1, lastValue.get());
        assertEquals(4, lastMax.get());
        assertFalse(indeterminate.get());

        handle.setIndeterminate();
        assertTrue(indeterminate.get());

        handle.focus();
        assertTrue(focused.get());

        assertThrows(IllegalArgumentException.class, () -> handle.setProgress(-1, 4));
        assertThrows(IllegalArgumentException.class, () -> handle.setProgress(5, 4));
        assertThrows(IllegalArgumentException.class, () -> handle.setProgress(0, 0));

        // Simulate user cancel via the scoped callback
        capturedRequest.get().onCancel().run();
        assertEquals(1, cancelCount.get());

        // Plugin teardown closes the handle exactly once
        scope.close();
        assertEquals(1, closeCount.get());

        // Subsequent explicit close is idempotent and updates are ignored
        handle.close();
        handle.setMessage("Ignored after close");
        assertEquals(1, closeCount.get());
        assertEquals("Step 1/4", lastMessage.get());

        // Sealed scope suppresses late callbacks
        capturedRequest.get().onCancel().run();
        assertEquals(1, cancelCount.get());
    }

    @Test
    void cardWindowDelegatesToAdapterDispatchesDismissalAndDisposesWithScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicInteger closeCount = new AtomicInteger();
        final AtomicInteger dismissedCount = new AtomicInteger();
        final AtomicReference<CardWindowRequest> captured = new AtomicReference<>();

        final UiSurfaceAdapter adapter = new StubUiSurfaceAdapter() {
            @Override
            public AdapterResult<Registration> openCardWindow(final CardWindowRequest request) {
                captured.set(request);
                return AdapterResult.available(closeCount::incrementAndGet);
            }
        };

        final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                allowDialogChecker(),
                "plugin.card",
                UiHostStateSource.DEFAULT,
                scope,
                StatusToolbarAdapter.safeMode(),
                adapter);

        final CardWindowRequest request = new CardWindowRequest(
                        "release.notes",
                        "What's New",
                        NAV,
                        List.of(CardWindowRequest.Page.markdown(
                                "Highlights",
                                "New features",
                                List.of("Now with **Markdown**."),
                                List.of("Open [docs](https://turboism.dev/docs)"))))
                .withOnDismissed(dismissedCount::incrementAndGet);

        final Registration registration = service.openCardWindow(request);
        captured.get().onDismissed().run();
        assertEquals(1, dismissedCount.get());

        scope.close();
        assertEquals(1, closeCount.get());

        // Idempotent close and sealed-scope callback suppression
        registration.close();
        assertEquals(1, closeCount.get());
        captured.get().onDismissed().run();
        assertEquals(1, dismissedCount.get());
    }

    @Test
    void fallbackSwingBridgesWorkSafelyUnderHeadlessOrXvfb() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                allowDialogChecker(), "plugin.live", UiHostStateSource.DEFAULT, scope);

        final ProgressDialogHandle progress = service.openProgressDialog(
                new ProgressDialogRequest("live.job", "Live Job", "Starting").withCancel("Cancel", () -> {}));
        progress.setMessage("Halfway");
        progress.setProgress(5, 10);
        progress.setIndeterminate();
        progress.focus();
        assertFalse(progress.isCancelled());
        progress.dismiss();
        progress.close();

        final Registration card = service.openCardWindow(new CardWindowRequest(
                "live.card",
                "Live Guide",
                NAV,
                List.of(
                        CardWindowRequest.Page.plain("Page 1", "Intro", List.of("Bullet 1")),
                        CardWindowRequest.Page.markdown(
                                "Page 2",
                                "Summary",
                                List.of("Paragraph with `code`."),
                                List.of("Item 1"),
                                List.of(new CardWindowRequest.CardLink("Docs", "https://turboism.dev")),
                                new CardWindowRequest.ClosingSection(
                                        "More",
                                        "Read more online.",
                                        new CardWindowRequest.CardLink("Site", "https://turboism.dev"))))));
        card.close();
        scope.close();
    }

    private static PermissionChecker allowDialogChecker() {
        return (permissionId, action) -> {
            if (!PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE.equals(permissionId)) {
                throw new CubismPermissionException("Denied: " + permissionId);
            }
        };
    }

    private static PermissionChecker deniedChecker() {
        return (permissionId, action) -> {
            throw new CubismPermissionException("Denied: " + permissionId);
        };
    }

    private abstract static class StubUiSurfaceAdapter implements UiSurfaceAdapter {
        @Override
        public AdapterResult<Registration> openDialog(final DialogRequest request) {
            return UiSurfaceAdapter.safeMode().openDialog(request);
        }

        @Override
        public AdapterResult<Boolean> confirmDialog(final DialogRequest request) {
            return UiSurfaceAdapter.safeMode().confirmDialog(request);
        }

        @Override
        public AdapterResult<Optional<String>> requestFile(final FileChooserRequest request) {
            return UiSurfaceAdapter.safeMode().requestFile(request);
        }
    }
}
