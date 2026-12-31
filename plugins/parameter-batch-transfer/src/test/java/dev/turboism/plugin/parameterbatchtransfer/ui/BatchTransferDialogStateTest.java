package dev.turboism.plugin.parameterbatchtransfer.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.plugin.parameterbatchtransfer.service.ParameterBatchTransferService;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

class BatchTransferDialogStateTest {

    private static final List<String> I18N_FILES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private final ParameterBatchTransferService service = new ParameterBatchTransferService();
    private final PluginLocalization localization = stubLocalization();

    @Test
    void countActiveChangesDetectsTargetAndInvertChanges() {
        final ParameterBatchTransferService.Session session =
                multiOwnerSession().root();
        final List<ParameterId> defaults = List.of(new ParameterId("a"), new ParameterId("b"), new ParameterId("c"));

        assertEquals(0, BatchTransferDialog.countActiveChanges(session, defaults, List.of(false, false, false)));
        assertEquals(1, BatchTransferDialog.countActiveChanges(session, defaults, List.of(false, true, false)));
        assertEquals(
                1,
                BatchTransferDialog.countActiveChanges(
                        session,
                        List.of(new ParameterId("d"), new ParameterId("b"), new ParameterId("c")),
                        List.of(true, false, false)));
        assertEquals(
                2,
                BatchTransferDialog.countActiveChanges(
                        session,
                        List.of(new ParameterId("d"), new ParameterId("b"), new ParameterId("c")),
                        List.of(false, true, false)));
    }

    @Test
    void pendingAndMirrorFeedbackMessagesDistinguishZeroAndPositiveCounts() {
        assertEquals("dialog.status.noChanges", BatchTransferDialog.pendingStatusMessage(localization, 0));
        assertEquals("dialog.status.pendingChanges[2]", BatchTransferDialog.pendingStatusMessage(localization, 2));
        assertEquals("dialog.status.mirrorNone", BatchTransferDialog.mirrorFeedbackMessage(localization, 0));
        assertEquals("dialog.status.mirrorMatched[3]", BatchTransferDialog.mirrorFeedbackMessage(localization, 3));
    }

    @Test
    void resolveDraftsPreservesEditsAcrossScopeSwitchesAndRestoresHiddenDrafts() {
        final MultiOwnerFixture fixture = multiOwnerSession();
        final Map<ParameterId, BatchTransferDialog.RowDraft> drafts = new LinkedHashMap<>();
        drafts.put(new ParameterId("a"), new BatchTransferDialog.RowDraft(new ParameterId("d"), false));
        drafts.put(new ParameterId("b"), new BatchTransferDialog.RowDraft(new ParameterId("e"), true));

        // Switch from All -> owner1 (binds a and c; b is hidden).
        final ParameterBatchTransferService.Session owner1Session =
                BatchTransferDialog.resolveScopeSession(fixture.root(), fixture.owner1());
        final BatchTransferDialog.ResolvedDrafts owner1Resolved =
                BatchTransferDialog.resolveDrafts(service, owner1Session, drafts);

        assertEquals(List.of(new ParameterId("d"), new ParameterId("c")), owner1Resolved.targets());
        assertEquals(List.of(false, false), owner1Resolved.inverts());
        assertEquals(1, owner1Resolved.preservedCount());
        assertEquals(0, owner1Resolved.conflictResetCount());
        assertEquals(1, owner1Resolved.hiddenCount());
        assertEquals(
                "dialog.status.scopePreservedHidden[1,1]",
                BatchTransferDialog.scopeFeedbackMessage(localization, owner1Resolved));

        // Edit c while in owner1; hidden draft b remains untouched.
        drafts.put(new ParameterId("c"), new BatchTransferDialog.RowDraft(new ParameterId("f"), true));

        // Switch back to All -> a, b, c all restored losslessly.
        final BatchTransferDialog.ResolvedDrafts restoredAll =
                BatchTransferDialog.resolveDrafts(service, fixture.root(), drafts);
        assertEquals(List.of(new ParameterId("d"), new ParameterId("e"), new ParameterId("f")), restoredAll.targets());
        assertEquals(List.of(false, true, true), restoredAll.inverts());
        assertEquals(3, restoredAll.preservedCount());
        assertEquals(0, restoredAll.conflictResetCount());
        assertEquals(0, restoredAll.hiddenCount());
        assertEquals(
                "dialog.status.scopePreserved[3]", BatchTransferDialog.scopeFeedbackMessage(localization, restoredAll));
    }

    @Test
    void resolveDraftsReportsConflictsAndHiddenOnlyScopes() {
        final MultiOwnerFixture fixture = multiOwnerSession();

        // Empty drafts yield no scope override message.
        final BatchTransferDialog.ResolvedDrafts emptyResolved =
                BatchTransferDialog.resolveDrafts(service, fixture.root(), Map.of());
        assertNull(BatchTransferDialog.scopeFeedbackMessage(localization, emptyResolved));

        // Draft only on owner2 (b -> e), then switch to owner1 (a, c): hidden only.
        final ParameterBatchTransferService.Session owner1Session =
                BatchTransferDialog.resolveScopeSession(fixture.root(), fixture.owner1());
        final BatchTransferDialog.ResolvedDrafts hiddenOnly = BatchTransferDialog.resolveDrafts(
                service,
                owner1Session,
                Map.of(new ParameterId("b"), new BatchTransferDialog.RowDraft(new ParameterId("e"), false)));
        assertEquals(0, hiddenOnly.preservedCount());
        assertEquals(0, hiddenOnly.conflictResetCount());
        assertEquals(1, hiddenOnly.hiddenCount());
        assertEquals(
                0, BatchTransferDialog.countActiveChanges(owner1Session, hiddenOnly.targets(), hiddenOnly.inverts()));
        assertEquals(
                "dialog.status.scopeHidden[1]", BatchTransferDialog.scopeFeedbackMessage(localization, hiddenOnly));

        // Conflicting drafts: a (owner1) -> d and c (owner1, owner2) -> d collide in rootSession.
        final Map<ParameterId, BatchTransferDialog.RowDraft> conflictingDrafts = new LinkedHashMap<>();
        conflictingDrafts.put(new ParameterId("a"), new BatchTransferDialog.RowDraft(new ParameterId("d"), false));
        conflictingDrafts.put(new ParameterId("c"), new BatchTransferDialog.RowDraft(new ParameterId("d"), false));
        final BatchTransferDialog.ResolvedDrafts conflictResolved =
                BatchTransferDialog.resolveDrafts(service, fixture.root(), conflictingDrafts);
        assertEquals(
                List.of(new ParameterId("d"), new ParameterId("b"), new ParameterId("c")), conflictResolved.targets());
        assertEquals(1, conflictResolved.preservedCount());
        assertEquals(1, conflictResolved.conflictResetCount());
        assertEquals(0, conflictResolved.hiddenCount());
        assertEquals(
                "dialog.status.scopeConflicts[1,1]",
                BatchTransferDialog.scopeFeedbackMessage(localization, conflictResolved));
    }

    @Test
    void buildSimilarChangesViewCapsScrollHeightAndWiresButtons() {
        final List<ParameterBatchTransferService.SimilarChange> suggestions = new ArrayList<>();
        for (int index = 0; index < 15; index++) {
            suggestions.add(new ParameterBatchTransferService.SimilarChange(
                    index,
                    bound("ParamEyeL" + index, "Eye L " + index),
                    candidate("ParamEyeR" + index, "Eye R " + index)));
        }
        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        final BatchTransferDialog.SimilarChangesView view = BatchTransferDialog.buildSimilarChangesView(
                localization, suggestions, () -> confirmed.set(true), () -> cancelled.set(true));

        assertTrue(view.scrollPane().getPreferredSize().height <= 240);
        assertEquals("dialog.similarChange.yes", view.confirmButton().getText());
        assertEquals("dialog.similarChange.no", view.cancelButton().getText());
        assertEquals("Eye L 0 => Eye R 0", BatchTransferDialog.formatSimilarChangeLine(suggestions.get(0)));

        final JPanel wrapper = (JPanel) view.scrollPane().getViewport().getView();
        final JPanel listPanel = (JPanel) wrapper.getComponent(0);
        assertEquals(15, listPanel.getComponentCount());
        assertEquals("Eye L 14 => Eye R 14", ((JLabel) listPanel.getComponent(14)).getText());

        assertFalse(confirmed.get());
        assertFalse(cancelled.get());
        view.confirmButton().doClick();
        assertTrue(confirmed.get());
        view.cancelButton().doClick();
        assertTrue(cancelled.get());
    }

    @Test
    void allI18nBundlesMatchBaselineKeysExactly() throws IOException {
        final Set<String> baselineKeys = loadBaselineKeys();
        assertFalse(baselineKeys.isEmpty());
        for (final String resourcePath : I18N_FILES) {
            final Set<String> bundleKeys = loadPropertiesKeys(resourcePath);
            assertEquals(baselineKeys, bundleKeys, "Key mismatch in " + resourcePath);
        }
    }

    private static Set<String> loadBaselineKeys() throws IOException {
        final ClassLoader loader = BatchTransferDialogStateTest.class.getClassLoader();
        try (InputStream stream = loader.getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertTrue(stream != null, "baseline-keys.txt must exist on classpath");
            final String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            final Set<String> keys = new TreeSet<>();
            for (final String line : text.split("\\R")) {
                final String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    keys.add(trimmed);
                }
            }
            return keys;
        }
    }

    private static Set<String> loadPropertiesKeys(final String resourcePath) throws IOException {
        final ClassLoader loader = BatchTransferDialogStateTest.class.getClassLoader();
        try (InputStream stream = loader.getResourceAsStream(resourcePath)) {
            assertTrue(stream != null, resourcePath + " must exist on classpath");
            final Properties properties = new Properties();
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return new TreeSet<>(properties.stringPropertyNames());
        }
    }

    private static PluginLocalization stubLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ROOT;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... args) {
                if (args == null || args.length == 0) {
                    return key;
                }
                final StringBuilder builder = new StringBuilder(key).append('[');
                for (int index = 0; index < args.length; index++) {
                    if (index > 0) {
                        builder.append(',');
                    }
                    builder.append(MessageFormat.format("{0}", args[index]));
                }
                return builder.append(']').toString();
            }
        };
    }

    private record MultiOwnerFixture(
            ParameterBatchTransferService.Session root, ParameterBindingTarget owner1, ParameterBindingTarget owner2) {}

    private static MultiOwnerFixture multiOwnerSession() {
        final ParameterBindingTarget owner1 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-1"));
        final ParameterBindingTarget owner2 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-2"));
        final ParameterBatchTransferService.Session root = new ParameterBatchTransferService.Session(
                List.of(bound("a", "A"), bound("b", "B"), bound("c", "C")),
                List.of(
                        candidate("a", "A"),
                        candidate("b", "B"),
                        candidate("c", "C"),
                        candidate("d", "D"),
                        candidate("e", "E"),
                        candidate("f", "F")),
                List.of(owner1, owner2),
                Map.of(
                        new ParameterId("a"), List.of(owner1),
                        new ParameterId("b"), List.of(owner2),
                        new ParameterId("c"), List.of(owner1, owner2)));
        return new MultiOwnerFixture(root, owner1, owner2);
    }

    private static BoundParameterSnapshot bound(final String id, final String label) {
        return new BoundParameterSnapshot(
                new ParameterId(id), label, label, "", false, false, ParameterBindingFamily.KEYFORM_GRID, null);
    }

    private static BoundParameterSnapshot candidate(final String id, final String label) {
        return new BoundParameterSnapshot(new ParameterId(id), label, label, "", false, false, null, null);
    }
}
