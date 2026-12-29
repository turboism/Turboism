package dev.turboism.internal.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement.Author;
import dev.turboism.internal.core.CorePluginManagement.Dependency;
import dev.turboism.internal.core.CorePluginManagement.EventExport;
import dev.turboism.internal.core.CorePluginManagement.EventImport;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.Permission;
import dev.turboism.internal.core.CorePluginManagement.PluginDetails;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CorePluginManagementTest {

    private static PluginInfo info(final String id) {
        return new PluginInfo(id, "Name " + id, "1.0.0", null, null, null, false, null, null, null, null);
    }

    @Test
    void pluginInfoRejectsBlankIdentity() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginInfo(" ", "n", "1", "", "", "", false, Optional.empty(), "", List.of(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginInfo("id", null, "1", "", "", "", false, Optional.empty(), "", List.of(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginInfo("id", "n", "", "", "", "", false, Optional.empty(), "", List.of(), List.of()));
    }

    @Test
    void pluginInfoNormalizesOptionalFields() {
        final PluginInfo plugin = info("a");
        assertEquals("", plugin.description());
        assertEquals("DISCOVERED", plugin.effectiveState());
        assertEquals("DISCOVERED", plugin.desiredState());
        assertEquals(Optional.empty(), plugin.pendingOperation());
        assertEquals("other", plugin.category());
        assertEquals(List.of(), plugin.tags());
        assertEquals(List.of(), plugin.authors());
    }

    @Test
    void pluginInfoDesiredStateFollowsEffectiveState() {
        final PluginInfo plugin = new PluginInfo("a", "n", "1", "", "ENABLED", null, false, null, " ", null, null);
        assertEquals("ENABLED", plugin.desiredState());
        assertEquals("other", plugin.category());
    }

    @Test
    void pluginInfoDefensivelyCopiesLists() {
        final List<String> tags = new ArrayList<>(List.of("x"));
        final PluginInfo plugin = new PluginInfo("a", "n", "1", "", "", "", false, null, "c", tags, null);
        tags.add("y");
        assertEquals(List.of("x"), plugin.tags());
        assertThrows(UnsupportedOperationException.class, () -> plugin.tags().add("z"));
    }

    @Test
    void shortPluginInfoConstructorHasNoAuthors() {
        final PluginInfo plugin =
                new PluginInfo("a", "n", "1", "d", "E", "E", true, Optional.empty(), "c", List.of("t"));
        assertEquals(List.of(), plugin.authors());
        assertEquals(Optional.empty(), plugin.startupMetrics());
        assertTrue(plugin.core());
    }

    @Test
    void startupMetricsAndSummaryValidateNonNegativeAndNormalizePhaseTimeline() {
        final var metrics = new CorePluginManagement.StartupMetrics(
                142L, 3L, 18L, " queue=0 classloader=4 construct=20 init=90 enable=25 commit=3 ");
        assertEquals(142L, metrics.loadMillis());
        assertEquals(3L, metrics.edtCalls());
        assertEquals(18L, metrics.edtWaitMillis());
        assertEquals("queue=0 classloader=4 construct=20 init=90 enable=25 commit=3", metrics.phaseTimeline());

        final var zero = new CorePluginManagement.StartupMetrics(0L, 0L, 0L, null);
        assertEquals(0L, zero.loadMillis());
        assertEquals("", zero.phaseTimeline());

        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupMetrics(-1L, 0L, 0L, ""));
        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupMetrics(0L, -1L, 0L, ""));
        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupMetrics(0L, 0L, -1L, ""));

        final var summary = new CorePluginManagement.StartupSummary(320L, 540L, 45L);
        assertEquals(320L, summary.loadWindowMillis());
        assertEquals(540L, summary.workerBusyMillis());
        assertEquals(45L, summary.edtWaitMillis());
        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupSummary(-1L, 0L, 0L));
        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupSummary(0L, -1L, 0L));
        assertThrows(IllegalArgumentException.class, () -> new CorePluginManagement.StartupSummary(0L, 0L, -1L));

        final PluginInfo withMetrics = new PluginInfo(
                "a",
                "n",
                "1",
                "d",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "c",
                List.of("t"),
                List.of(),
                Optional.of(metrics));
        assertEquals(Optional.of(metrics), withMetrics.startupMetrics());

        final PluginInfo nullMetrics = new PluginInfo(
                "a", "n", "1", "d", "ENABLED", "ENABLED", false, Optional.empty(), "c", List.of(), List.of(), null);
        assertEquals(Optional.empty(), nullMetrics.startupMetrics());
        assertEquals(Optional.empty(), nullMetrics.failureDiagnostic());

        assertEquals(Optional.empty(), new Stub(List.of()).startupSummary());
    }

    @Test
    void failureDiagnosticValidatesNormalizesAndProjectsIntoPluginInfo() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new CorePluginManagement.FailureDiagnostic(" ", "summary", Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CorePluginManagement.FailureDiagnostic(null, "summary", Optional.empty()));

        final var compact = new CorePluginManagement.FailureDiagnostic(" DEPENDENCY_FAILED ", "  ", null);
        assertEquals("DEPENDENCY_FAILED", compact.code());
        assertEquals("DEPENDENCY_FAILED", compact.summary());
        assertEquals(Optional.empty(), compact.detail());

        final var fromMultiline = CorePluginManagement.FailureDiagnostic.from(
                "WORKER_CRASHED", "\n  Python worker exited with code 1\nstderr: ImportError: no module foo  \n");
        assertEquals("WORKER_CRASHED", fromMultiline.code());
        assertEquals("Python worker exited with code 1", fromMultiline.summary());
        assertEquals(
                Optional.of("Python worker exited with code 1\nstderr: ImportError: no module foo"),
                fromMultiline.detail());

        final var fromBlank = CorePluginManagement.FailureDiagnostic.from("LOAD_FAILED", "   ");
        assertEquals("LOAD_FAILED", fromBlank.code());
        assertEquals("LOAD_FAILED", fromBlank.summary());
        assertEquals(Optional.empty(), fromBlank.detail());

        final PluginInfo withDiagnostic = new PluginInfo(
                "broken.plugin",
                "Broken",
                "1.0.0",
                "desc",
                "WORKER_CRASHED",
                "ENABLED",
                false,
                Optional.empty(),
                "other",
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.of(fromMultiline));
        assertEquals(Optional.of(fromMultiline), withDiagnostic.failureDiagnostic());

        final PluginInfo nullDiagnostic = new PluginInfo(
                "broken.plugin",
                "Broken",
                "1.0.0",
                "desc",
                "LOAD_FAILED",
                "ENABLED",
                false,
                Optional.empty(),
                "other",
                List.of(),
                List.of(),
                Optional.empty(),
                null);
        assertEquals(Optional.empty(), nullDiagnostic.failureDiagnostic());
    }

    @Test
    void legacyImplementationsCannotDiscardIntentThroughDefaultRecoveryApi() {
        final CorePluginManagement management = new Stub(List.of());
        assertEquals("PLUGIN_PENDING_UNAVAILABLE", management.pendingChanges().code());
        assertTrue(management.pendingChanges().changes().isEmpty());
        assertFalse(management.discardPendingChanges("untrusted").accepted());
    }

    @Test
    void pendingReviewDefensivelyCopiesTheExactDisplayedChanges() {
        final List<CorePluginManagement.PendingChange> mutable = new ArrayList<>();
        mutable.add(new CorePluginManagement.PendingChange("example.plugin", "INSTALL", "2.0.0"));
        final var review = new CorePluginManagement.PendingChanges("opaque", "PLUGIN_PENDING_READY", mutable);
        mutable.clear();
        assertEquals(1, review.changes().size());
        assertThrows(UnsupportedOperationException.class, () -> review.changes().clear());
    }

    @Test
    void detailsDefaultsToSummaryOfMatchingPlugin() {
        final PluginInfo first = info("first");
        final PluginInfo second = info("second");
        final CorePluginManagement management = new Stub(List.of(first, second));

        final PluginDetails details = management.details("second").orElseThrow();
        assertEquals(second, details.plugin());
        assertEquals("none", details.ui());
        assertFalse(details.hotReload());
        assertEquals(Optional.empty(), management.details("missing"));
    }

    @Test
    void detailsNormalizesNullsAndRejectsMissingPlugin() {
        final PluginDetails details = new PluginDetails(
                info("a"), null, null, null, null, null, null, null, true, null, null, null, null, null, null, null,
                null, true);
        assertEquals("", details.turboismApi());
        assertEquals("", details.license());
        assertEquals("none", details.ui());
        assertEquals("", details.i18nBaseName());
        assertEquals(Optional.empty(), details.website());
        assertEquals(Optional.empty(), details.readme());
        assertEquals(List.of(), details.dependencies());
        assertEquals(List.of(), details.eventImports());
        assertTrue(details.requiresCubism());
        assertTrue(details.hotReload());
        assertThrows(IllegalArgumentException.class, () -> PluginDetails.summary(null));
    }

    @Test
    void auxiliaryRecordsValidateIdentifiers() {
        assertThrows(IllegalArgumentException.class, () -> new Author(" ", null));
        assertEquals(Optional.empty(), new Author("n", null).email());
        assertThrows(IllegalArgumentException.class, () -> new Dependency("", null, null, null, null));
        assertEquals("", new Dependency("d", null, null, null, null).ordering());
        assertThrows(IllegalArgumentException.class, () -> new Permission(null, null, null));
        assertEquals("", new Permission("p", null, null).scope());
        assertThrows(IllegalArgumentException.class, () -> new EventExport(" ", null, null));
        assertEquals("", new EventExport("e", null, null).contractVersion());
        assertThrows(IllegalArgumentException.class, () -> new EventImport("", "e", null, null, true));
        assertThrows(IllegalArgumentException.class, () -> new EventImport("p", null, null, null, true));
        assertEquals("", new EventImport("p", "e", null, null, false).eventType());
    }

    @Test
    void operationResultFactoriesAndValidation() {
        assertTrue(OperationResult.accepted("OK", "done").accepted());
        final OperationResult rejected = OperationResult.rejected("nope");
        assertFalse(rejected.accepted());
        assertEquals("PLUGIN_OPERATION_REJECTED", rejected.code());
        assertThrows(IllegalArgumentException.class, () -> new OperationResult(true, " ", "m"));
        assertThrows(IllegalArgumentException.class, () -> new OperationResult(true, "c", null));
    }

    @Test
    void requestInstallDefaultRunsInstallSynchronously() {
        final Stub management = new Stub(List.of());
        final List<OperationResult> seen = new ArrayList<>();
        management.requestInstall(seen::add);
        assertEquals(List.of(management.installResult), seen);
        assertEquals(1, management.installs);
        management.close();
    }

    @Test
    void batchOperationsDefaultToUnavailable() {
        final CorePluginManagement management = new Stub(List.of());
        final OperationResult enableBatch = management.setEnabledBatch(List.of("a.plugin", "b.plugin"), true);
        assertFalse(enableBatch.accepted());
        assertEquals("PLUGIN_OPERATION_UNAVAILABLE", enableBatch.code());

        final OperationResult uninstallBatch = management.uninstallBatch(List.of("a.plugin", "b.plugin"));
        assertFalse(uninstallBatch.accepted());
        assertEquals("PLUGIN_OPERATION_UNAVAILABLE", uninstallBatch.code());
    }

    private static final class Stub implements CorePluginManagement {
        private final List<PluginInfo> plugins;
        private final OperationResult installResult = OperationResult.accepted("INSTALLED", "ok");
        private int installs;

        private Stub(final List<PluginInfo> plugins) {
            this.plugins = plugins;
        }

        @Override
        public List<PluginInfo> plugins() {
            return plugins;
        }

        @Override
        public OperationResult install() {
            installs++;
            return installResult;
        }

        @Override
        public OperationResult uninstall(final String pluginId) {
            return OperationResult.rejected("x");
        }

        @Override
        public OperationResult setEnabled(final String pluginId, final boolean enabled) {
            return OperationResult.rejected("x");
        }
    }
}
