package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/** Control-level coverage: every WebDAV setting maps to one typed key of the shared schema. */
final class WebDavSettingsContributionTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void buildContributesSectionsAndControlsInDialogOrder() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final List<SettingsContribution> contributions = WebDavSettingsContribution.build(I18N, registry);

        assertEquals(
                List.of(
                        "webdav-backup.section.connection",
                        "webdav-backup.enabled",
                        "webdav-backup.url",
                        "webdav-backup.username",
                        "webdav-backup.password",
                        "webdav-backup.password-hint",
                        "webdav-backup.remote.path",
                        "webdav-backup.verify.tls",
                        "webdav-backup.verify-tls-hint",
                        "webdav-backup.section.sync",
                        "webdav-backup.retry.max",
                        "webdav-backup.retry.base-delay-ms",
                        "webdav-backup.timeout.seconds",
                        "webdav-backup.remote.trigger",
                        "webdav-backup.storage-hint"),
                contributions.stream().map(SettingsContribution::id).toList());
        assertEquals(
                contributions.size(),
                contributions.stream()
                        .mapToInt(value -> value.index().orElseThrow())
                        .distinct()
                        .count(),
                "every control keeps its own explicit order");
        assertEquals(
                contributions.stream()
                        .mapToInt(value -> value.index().orElseThrow())
                        .sorted()
                        .boxed()
                        .toList(),
                contributions.stream()
                        .mapToInt(value -> value.index().orElseThrow())
                        .boxed()
                        .toList(),
                "orders are already ascending");
        assertEquals(
                WebDavSettingsContribution.TAB_ID, contributions.get(0).tab().id());
    }

    @Test
    void togglesRenderTheStoredStateAndPersistTheSelection() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry().set(WebDavConfigSchema.VERIFY_TLS, false);
        final SettingsControl.Toggle verifyTls = toggle(registry, "webdav-backup.verify.tls");
        final SettingsControl.Toggle enabled = toggle(registry, "webdav-backup.enabled");

        assertFalse(verifyTls.binding().read());
        assertFalse(enabled.binding().read(), "sync is opt-in");

        enabled.binding().write(true);

        assertEquals(Boolean.TRUE, registry.get(WebDavConfigSchema.ENABLED).orElseThrow());
    }

    @Test
    void urlControlRejectsUnsupportedEndpoints() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final SettingsControl.Text url = text(registry, "webdav-backup.url");
        final String initial = url.binding().read();

        assertTrue(url.validator()
                .validate(initial, "https://dav.example/remote.php/webdav")
                .accepted());
        assertRejected(url.validator().validate(initial, "ftp://dav.example"));
        assertRejected(url.validator().validate(initial, "https://alice:s3cret@dav.example"));
        assertRejected(url.validator().validate(initial, "not a url"));
        assertRejected(url.validator().validate(initial, ""));
    }

    @Test
    void remotePathControlRejectsEscapesAndPersistsTheNormalizedPath() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final SettingsControl.Text remotePath = text(registry, "webdav-backup.remote.path");
        final String initial = remotePath.binding().read();

        assertRejected(remotePath.validator().validate(initial, "/../outside"));
        assertTrue(remotePath.validator().validate(initial, "backup/./models").accepted());

        remotePath.binding().write("/backup//models/");

        assertEquals(
                "/backup/models",
                registry.get(WebDavConfigSchema.REMOTE_PATH).orElseThrow(),
                "the stored path is the normalized collection path");
    }

    @Test
    void boundedIntegerControlsRejectOutOfRangeValues() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final SettingsControl.Text retryMax = text(registry, "webdav-backup.retry.max");
        final SettingsControl.Text timeout = text(registry, "webdav-backup.timeout.seconds");
        final String retryInitial = retryMax.binding().read();
        final String timeoutInitial = timeout.binding().read();

        assertEquals("3", retryInitial, "the control renders the schema default");
        assertRejected(retryMax.validator().validate(retryInitial, "11"));
        assertRejected(retryMax.validator().validate(retryInitial, "-1"));
        assertRejected(retryMax.validator().validate(retryInitial, "many"));
        assertTrue(retryMax.validator().validate(retryInitial, "5").accepted());
        assertRejected(timeout.validator().validate(timeoutInitial, "0"));
        assertRejected(timeout.validator().validate(timeoutInitial, "301"));

        retryMax.binding().write("5");

        assertEquals(5, registry.get(WebDavConfigSchema.RETRY_MAX).orElseThrow());
    }

    @Test
    void buildIncludesInlineTestConnectionActionInsideConnectionSection() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final SettingsAction probeAction = () -> new SettingsActionHandle() {
            @Override
            public SettingsActionProgress progress() {
                return SettingsActionProgress.indeterminate("Testing...");
            }

            @Override
            public CompletionStage<SettingsActionResult> completion() {
                return CompletableFuture.completedFuture(SettingsActionResult.succeeded("Test", "Connected"));
            }

            @Override
            public boolean cancel() {
                return false;
            }
        };
        final List<SettingsContribution> contributions = WebDavSettingsContribution.build(I18N, registry, probeAction);
        final List<String> ids =
                contributions.stream().map(SettingsContribution::id).toList();

        assertEquals(
                List.of(
                        "webdav-backup.section.connection",
                        "webdav-backup.enabled",
                        "webdav-backup.url",
                        "webdav-backup.username",
                        "webdav-backup.password",
                        "webdav-backup.password-hint",
                        "webdav-backup.remote.path",
                        "webdav-backup.verify.tls",
                        "webdav-backup.verify-tls-hint",
                        "webdav-backup.test-connection",
                        "webdav-backup.section.sync",
                        "webdav-backup.retry.max",
                        "webdav-backup.retry.base-delay-ms",
                        "webdav-backup.timeout.seconds",
                        "webdav-backup.remote.trigger",
                        "webdav-backup.storage-hint"),
                ids);
        final SettingsControl.Action action = (SettingsControl.Action) contributions.stream()
                .filter(c -> WebDavSettingsContribution.TEST_CONNECTION_CONTROL_ID.equals(c.id()))
                .map(SettingsContribution::control)
                .findFirst()
                .orElseThrow();
        assertEquals("settings.test-connection", action.label());
    }

    @Test
    void passwordControlHidesTheStoredCredentialKeepsPlaceholderAndAllowsExplicitClear() {
        final InMemoryConfigRegistry registry =
                new InMemoryConfigRegistry().set(WebDavConfigSchema.PASSWORD, "s3cret!");
        final SettingsControl.Password password = password(registry, "webdav-backup.password");

        assertEquals("settings.password.clear", password.clearLabel().orElseThrow());
        assertEquals(
                WebDavSettingsContribution.PASSWORD_PLACEHOLDER,
                password.binding().read());

        password.binding().write(WebDavSettingsContribution.PASSWORD_PLACEHOLDER);

        assertEquals(
                "s3cret!",
                registry.get(WebDavConfigSchema.PASSWORD).orElseThrow(),
                "an unchanged placeholder must never overwrite the stored password");

        password.binding().write("n3w-secret");
        assertEquals("n3w-secret", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
        assertEquals(
                WebDavSettingsContribution.PASSWORD_PLACEHOLDER,
                password.binding().read(),
                "the new password is shown as a placeholder, never in plain text");

        password.binding().write("");
        assertEquals(
                "",
                registry.get(WebDavConfigSchema.PASSWORD).orElseThrow(),
                "an explicit clear must persist an empty password");
        assertEquals("", password.binding().read());
    }

    @Test
    void choiceControlMapsTheStoredTriggerMode() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry()
                .set(WebDavConfigSchema.REMOTE_TRIGGER, WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name());
        final SettingsControl.Choice trigger = choice(registry, "webdav-backup.remote.trigger");

        assertEquals(
                WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name(),
                trigger.binding().read());

        trigger.binding().write(WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name());

        assertEquals(
                WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name(),
                registry.get(WebDavConfigSchema.REMOTE_TRIGGER).orElseThrow());
    }

    private static void assertRejected(final SettingsChangeDecision decision) {
        assertFalse(decision.accepted(), "the validator must reject this value");
        assertFalse(decision.message().isBlank(), "a rejection carries a message for the settings window");
    }

    private static SettingsControl.Toggle toggle(final InMemoryConfigRegistry registry, final String id) {
        return (SettingsControl.Toggle) control(registry, id);
    }

    private static SettingsControl.Text text(final InMemoryConfigRegistry registry, final String id) {
        return (SettingsControl.Text) control(registry, id);
    }

    private static SettingsControl.Password password(final InMemoryConfigRegistry registry, final String id) {
        return (SettingsControl.Password) control(registry, id);
    }

    private static SettingsControl.Choice choice(final InMemoryConfigRegistry registry, final String id) {
        return (SettingsControl.Choice) control(registry, id);
    }

    private static SettingsControl control(final InMemoryConfigRegistry registry, final String id) {
        return WebDavSettingsContribution.build(I18N, registry).stream()
                .filter(contribution -> contribution.id().equals(id))
                .map(SettingsContribution::control)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing settings control " + id));
    }
}
