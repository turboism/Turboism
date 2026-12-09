package dev.turboism.plugin.protectedexport;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.export.ExportSettingsContribution;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.export.ExportSettingsDecision;
import dev.turboism.sdk.cubism.export.ProtectedExportCensus;
import dev.turboism.sdk.cubism.export.ProtectedExportContribution;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanResult;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.test.Stubs;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ProtectedExportPluginTest {

    private static final String DOCUMENT_ID = "document-1";
    private static final ModelId MODEL_ID = new ModelId("model-1");

    @Test
    void enableRegistersOneDefaultOffOptionAndRepeatedEnableIsIdempotent() {
        final RecordingService service = new RecordingService();
        final RecordingCubism cubism =
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);

        plugin.enable();
        plugin.enable();

        assertTrue(plugin.enabled());
        assertEquals(1, service.contributeCalls);
        assertEquals(1, service.activeRegistrations());
        final ProtectedExportContribution contribution = service.protectedContributions.get(0);
        assertEquals(ProtectedExportPlugin.OPTION_ID, contribution.optionId());
        assertEquals(ProtectedExportPlugin.OPTION_LABEL_KEY, contribution.labelKey());
        assertNotNull(contribution.callback());
        assertNotNull(contribution.planner(), "the option must carry the single protected-export planner");
    }

    @Test
    void contributedPlannerPlansTheCensusWithoutReadingTheLiveModel() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        final ProtectedExportPlanResult result = service.protectedContributions
                .get(0)
                .planner()
                .plan(new ProtectedExportCensus(
                        List.of(), Map.of(), List.of("guid-a"), List.of(), List.of(), Set.of(), Set.of(), Set.of()));

        assertTrue(result instanceof ProtectedExportPlanResult.Admitted, "expected an admitted plan: " + result);
        assertEquals(
                "ArtMesh_2b13a8de1741fb77",
                ((ProtectedExportPlanResult.Admitted) result)
                        .plan()
                        .artMeshTargets()
                        .get("guid-a")
                        .name());
        // Planning is pure: the contributed planner never touches the live model.
        assertEquals(0, model.partsReads);
        assertEquals(0, model.drawablesReads);
        assertEquals(0, model.updateCalls.get());
    }

    @Test
    void disableAndShutdownCloseRegistrationExactlyOnce() {
        final RecordingService service = new RecordingService();
        final ProtectedExportPlugin plugin = initialized(
                service,
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value())));
        plugin.enable();
        final RecordingRegistration registration = service.registrations.get(0);

        plugin.disable();
        plugin.disable();
        plugin.shutdown();
        plugin.shutdown();

        assertFalse(plugin.enabled());
        assertEquals(1, registration.closeCalls);
        assertEquals(0, service.activeRegistrations());
    }

    @Test
    void disableThenEnableCreatesOneFreshRegistration() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);

        plugin.enable();
        final ProtectedExportContribution first = service.protectedContributions.get(0);
        plugin.disable();
        plugin.enable();

        assertTrue(plugin.enabled());
        assertEquals(2, service.contributeCalls);
        assertEquals(1, service.activeRegistrations());
        assertEquals(
                ExportSettingsDecision.Outcome.REJECT,
                first.callback().decide(true, DOCUMENT_ID, MODEL_ID).outcome());
        assertEquals(0, model.partsReads);
    }

    @Test
    void shutdownThenInitAllowsASeparateFreshLifecycle() {
        final RecordingService firstService = new RecordingService();
        final ProtectedExportPlugin plugin = initialized(
                firstService,
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value())));
        plugin.enable();
        plugin.shutdown();

        final RecordingService secondService = new RecordingService();
        plugin.init(pluginContext(
                secondService,
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value())),
                new RecordingLogger()));
        plugin.enable();

        assertTrue(plugin.enabled());
        assertEquals(1, firstService.registrations.get(0).closeCalls);
        assertEquals(1, secondService.contributeCalls);
        assertEquals(1, secondService.activeRegistrations());
    }

    @Test
    void unavailableServiceFailsClosedWithoutARegistration() {
        final RecordingLogger logger = new RecordingLogger();
        final ProtectedExportPlugin plugin = new ProtectedExportPlugin();
        plugin.init(pluginContext(
                ExportSettingsContributionService.unavailable(),
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value())),
                logger));

        assertDoesNotThrow(plugin::enable);

        assertFalse(plugin.enabled());
        assertTrue(logger.warnings.stream().anyMatch(message -> message.contains("unavailable")));
    }

    @Test
    void contributionFailureLeavesPluginDisabledAndUnregistered() {
        final RecordingService service = new RecordingService();
        service.failure = new IllegalStateException("service unavailable");
        final ProtectedExportPlugin plugin = initialized(
                service,
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value())));

        assertDoesNotThrow(plugin::enable);

        assertFalse(plugin.enabled());
        assertEquals(1, service.contributeCalls);
        assertEquals(0, service.activeRegistrations());
        assertTrue(service.registrations.isEmpty());
    }

    @Test
    void lateSelectedCallbackAfterDisableRejectsWithoutReadingModel() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();
        final var callback = service.protectedContributions.get(0).callback();
        plugin.disable();

        final ExportSettingsDecision decision = callback.decide(true, DOCUMENT_ID, MODEL_ID);

        assertUnavailable(decision);
        assertEquals(0, cubism.activeDocumentReads);
        assertEquals(0, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
    }

    @Test
    void lateSelectedCallbackAfterShutdownRejectsWithoutContext() {
        final RecordingService service = new RecordingService();
        final RecordingCubism cubism =
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();
        final var callback = service.protectedContributions.get(0).callback();
        plugin.shutdown();

        assertUnavailable(callback.decide(true, DOCUMENT_ID, MODEL_ID));
        assertEquals(0, cubism.activeDocumentReads);
        assertEquals(0, cubism.modelAccessReads);
    }

    @Test
    void uncheckedCallbackIsNativePassthroughWithoutAnyRead() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        final ExportSettingsDecision decision =
                service.protectedContributions.get(0).callback().decide(false, null, null);

        assertEquals(ExportSettingsDecision.Outcome.PROCEED_UNCHANGED, decision.outcome());
        assertEquals(0, cubism.activeDocumentReads);
        assertEquals(0, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
        assertEquals(0, model.updateCalls.get());
    }

    @Test
    void checkedCallbackRejectsWhenDocumentIdentityDoesNotMatchBeforePlanner() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        final ExportSettingsDecision decision =
                service.protectedContributions.get(0).callback().decide(true, "different-document", MODEL_ID);

        assertUnavailable(decision);
        assertEquals(1, cubism.activeDocumentReads);
        assertEquals(0, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
    }

    @Test
    void checkedCallbackRejectsWhenActiveModelIdentityDoesNotMatchBeforePlanner() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(new ModelId("actual-model"));
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, "callback-model"));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        final ExportSettingsDecision decision = service.protectedContributions
                .get(0)
                .callback()
                .decide(true, DOCUMENT_ID, new ModelId("callback-model"));

        assertUnavailable(decision);
        assertEquals(1, cubism.activeDocumentReads);
        assertEquals(1, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
    }

    @Test
    void checkedCallbackRejectsWhenDocumentModelProofIsUnavailable() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(
                model, new DocumentSnapshot(DOCUMENT_ID, "Model", "model.cmo3", Optional.empty(), Optional.empty()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        assertUnavailable(service.protectedContributions.get(0).callback().decide(true, DOCUMENT_ID, MODEL_ID));
        assertEquals(0, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
    }

    @Test
    void enableRegistersHardeningSettingsSchemaAndInspectWatermarkAction() {
        final RecordingService service = new RecordingService();
        final List<ConfigSchema> registeredSchemas = new ArrayList<>();
        final List<SettingsContribution> contributedSettings = new ArrayList<>();
        final AtomicInteger closedSettings = new AtomicInteger();
        final List<String> registeredActions = new ArrayList<>();
        final AtomicInteger closedActions = new AtomicInteger();
        final List<MenuRegistry.MenuContribution> registeredMenus = new ArrayList<>();
        final AtomicInteger closedMenus = new AtomicInteger();

        final PluginConfigRegistry config = proxy(PluginConfigRegistry.class, (p, m, args) -> switch (m.getName()) {
            case "isAvailable" -> true;
            case "registerSchema" -> {
                registeredSchemas.add((ConfigSchema) args[0]);
                yield CompletableFuture.completedFuture(null);
            }
            default -> defaultValue(m.getReturnType());
        });
        final UiHostCapabilityService uiHost =
                proxy(UiHostCapabilityService.class, (p, m, args) -> switch (m.getName()) {
                    case "contributeSettings" -> {
                        contributedSettings.add((SettingsContribution) args[0]);
                        yield (Registration) closedSettings::incrementAndGet;
                    }
                    default -> defaultValue(m.getReturnType());
                });
        final ActionRegistry actions = proxy(ActionRegistry.class, (p, m, args) -> switch (m.getName()) {
            case "register" -> {
                registeredActions.add((String) args[0]);
                yield (Registration) closedActions::incrementAndGet;
            }
            default -> defaultValue(m.getReturnType());
        });
        final MenuRegistry menus = proxy(MenuRegistry.class, (p, m, args) -> switch (m.getName()) {
            case "contribute" -> {
                registeredMenus.add((MenuRegistry.MenuContribution) args[0]);
                yield (Registration) closedMenus::incrementAndGet;
            }
            default -> defaultValue(m.getReturnType());
        });
        final PluginLocalization i18n = proxy(PluginLocalization.class, (p, m, args) -> switch (m.getName()) {
            case "text" -> String.valueOf(args[0]);
            default -> defaultValue(m.getReturnType());
        });
        final RecordingCubism cubism =
                RecordingCubism.withDocument(RecordingModel.empty(MODEL_ID), document(DOCUMENT_ID, MODEL_ID.value()));
        final PluginContext base = pluginContext(service, cubism, new RecordingLogger());
        final PluginContext fullContext = proxy(PluginContext.class, (p, m, args) -> switch (m.getName()) {
            case "config" -> config;
            case "actions" -> actions;
            case "menus" -> menus;
            case "localization" -> i18n;
            case "services" ->
                dev.turboism.sdk.plugin.PluginServices.builder()
                        .install(ExportSettingsContributionService.class, service)
                        .install(UiHostCapabilityService.class, uiHost)
                        .fallback(dev.turboism.sdk.plugin.PluginServices.of((PluginContext) p))
                        .build();
            default -> m.invoke(base, args);
        });

        final ProtectedExportPlugin plugin = new ProtectedExportPlugin();
        plugin.init(fullContext);
        plugin.enable();

        assertEquals(1, registeredSchemas.size());
        assertEquals(ProtectedExportSettings.CONFIG_ID, registeredSchemas.get(0).configId());
        assertEquals(22, registeredSchemas.get(0).keys().size());
        assertEquals(28, contributedSettings.size());
        assertEquals(
                List.of(
                        ProtectedExportSettings.SECTION_HARDENING_ID,
                        "protected-export.obfuscate-parts",
                        "protected-export.flatten-part-hierarchy",
                        "protected-export.obfuscate-internal-parameters",
                        "protected-export.obfuscate-glue-ids",
                        "protected-export.merge-art-meshes",
                        "protected-export.scramble-texture-atlas",
                        "protected-export.cdi-mode",
                        "protected-export.deformer-mode",
                        "protected-export.max-keyforms-per-mesh",
                        ProtectedExportSettings.SECTION_VISIBLE_WATERMARK_ID,
                        "protected-export.visible-watermark-enabled",
                        "protected-export.visible-watermark-text",
                        "protected-export.visible-watermark-color",
                        "protected-export.visible-watermark-opacity",
                        ProtectedExportSettings.VISIBLE_WATERMARK_HINT_NOTE_ID,
                        ProtectedExportSettings.SECTION_WATERMARK_ID,
                        "protected-export.watermark-enabled",
                        "protected-export.watermark-prompt-on-export",
                        "protected-export.watermark-author",
                        "protected-export.watermark-recipient",
                        "protected-export.watermark-note",
                        "protected-export.watermark-payload",
                        "protected-export.watermark-secret",
                        ProtectedExportSettings.WATERMARK_HINT_NOTE_ID,
                        ProtectedExportSettings.SECTION_ALLOWLIST_ID,
                        "protected-export.preserve-part-ids",
                        "protected-export.preserve-parameter-ids"),
                contributedSettings.stream().map(SettingsContribution::id).toList());
        final SettingsControl.Text budgetControl =
                (SettingsControl.Text) contributedSettings.get(9).control();
        assertTrue(budgetControl.validator().validate("128", "256").accepted());
        assertFalse(budgetControl.validator().validate("128", "0").accepted());
        assertFalse(budgetControl.validator().validate("128", "not-a-number").accepted());
        final SettingsControl.Text colorControl =
                (SettingsControl.Text) contributedSettings.get(13).control();
        assertTrue(colorControl.validator().validate("#E02424", "#2255EE").accepted());
        assertTrue(colorControl.validator().validate("#E02424", "2255ee").accepted());
        assertFalse(colorControl.validator().validate("#E02424", "#ZZZZZZ").accepted());
        assertFalse(colorControl.validator().validate("#E02424", "red").accepted());
        final SettingsControl.Text opacityControl =
                (SettingsControl.Text) contributedSettings.get(14).control();
        assertTrue(opacityControl.validator().validate("85", "1").accepted());
        assertTrue(opacityControl.validator().validate("85", "100").accepted());
        assertFalse(opacityControl.validator().validate("85", "0").accepted());
        assertFalse(opacityControl.validator().validate("85", "101").accepted());
        assertEquals(
                ProtectedExportSettings.DEFORMER_HYBRID_OBFUSCATE,
                ProtectedExportSettings.DEFORMER_MODE.defaultValue());
        assertEquals(
                ProtectedExportSettings.DEFAULT_WATERMARK_PAYLOAD,
                ProtectedExportSettings.WATERMARK_PAYLOAD.defaultValue());
        assertEquals(Boolean.FALSE, ProtectedExportSettings.VISIBLE_WATERMARK_ENABLED.defaultValue());
        assertEquals(
                ProtectedExportSettings.DEFAULT_VISIBLE_WATERMARK_COLOR,
                ProtectedExportSettings.VISIBLE_WATERMARK_COLOR.defaultValue());
        assertEquals(85, ProtectedExportSettings.VISIBLE_WATERMARK_OPACITY.defaultValue());
        assertEquals(Boolean.FALSE, ProtectedExportSettings.WATERMARK_ENABLED.defaultValue());
        assertEquals(Boolean.FALSE, ProtectedExportSettings.WATERMARK_PROMPT_ON_EXPORT.defaultValue());
        assertEquals(List.of(ProtectedExportPlugin.INSPECT_WATERMARK_ACTION_ID), registeredActions);
        assertEquals(1, registeredMenus.size());
        assertEquals("Turboism/action.inspect-watermark", registeredMenus.get(0).menuPath());
        assertEquals(
                ProtectedExportPlugin.INSPECT_WATERMARK_ACTION_ID,
                registeredMenus.get(0).actionId());

        plugin.disable();
        assertEquals(1, closedActions.get());
        assertEquals(1, closedMenus.get());
        assertEquals(28, closedSettings.get());
    }

    @Test
    void multiControlSettingsSaveAdvancesRevisionAndPersistsAllModifiedKeys() {
        final java.util.Map<String, Object> stored = new java.util.LinkedHashMap<>();
        final long[] revision = {0L};
        final PluginConfigRegistry statefulConfig =
                proxy(PluginConfigRegistry.class, (p, m, args) -> switch (m.getName()) {
                    case "isAvailable" -> true;
                    case "registerSchema" -> CompletableFuture.completedFuture(null);
                    case "read" -> {
                        @SuppressWarnings("unchecked")
                        final dev.turboism.sdk.config.ConfigKey<Object> key =
                                (dev.turboism.sdk.config.ConfigKey<Object>) args[0];
                        final Object val = stored.getOrDefault(key.name(), key.defaultValue());
                        yield CompletableFuture.completedFuture(new dev.turboism.sdk.config.ConfigReadResult<>(
                                new dev.turboism.sdk.config.ConfigValue<>(
                                        val, dev.turboism.sdk.config.ConfigValueSource.STORED, revision[0]),
                                Optional.empty()));
                    }
                    case "write" -> {
                        final dev.turboism.sdk.config.ConfigKey<?> key = (dev.turboism.sdk.config.ConfigKey<?>) args[0];
                        final Object val = args[1];
                        final long expectedRev = (Long) args[2];
                        if (expectedRev != revision[0]) {
                            yield CompletableFuture.completedFuture(new dev.turboism.sdk.config.ConfigWriteResult(
                                    false,
                                    revision[0],
                                    Optional.of(new dev.turboism.sdk.config.ConfigError(
                                            dev.turboism.sdk.config.ConfigErrorCode.REVISION_CONFLICT,
                                            key.name(),
                                            "conflict"))));
                        }
                        stored.put(key.name(), val);
                        revision[0]++;
                        yield CompletableFuture.completedFuture(
                                new dev.turboism.sdk.config.ConfigWriteResult(true, revision[0], Optional.empty()));
                    }
                    default -> defaultValue(m.getReturnType());
                });
        final PluginLocalization i18n = proxy(PluginLocalization.class, (p, m, args) -> switch (m.getName()) {
            case "text" -> String.valueOf(args[0]);
            default -> defaultValue(m.getReturnType());
        });
        final ProtectedExportSettings settings = new ProtectedExportSettings(statefulConfig);
        final List<SettingsContribution> contributions = settings.buildContributions(i18n);
        final SettingsControl.Choice deformerControl = (SettingsControl.Choice) contributions.stream()
                .filter(c -> "protected-export.deformer-mode".equals(c.id()))
                .findFirst()
                .orElseThrow()
                .control();
        final SettingsControl.Toggle visibleToggle = (SettingsControl.Toggle) contributions.stream()
                .filter(c -> "protected-export.visible-watermark-enabled".equals(c.id()))
                .findFirst()
                .orElseThrow()
                .control();
        final SettingsControl.Text visibleText = (SettingsControl.Text) contributions.stream()
                .filter(c -> "protected-export.visible-watermark-text".equals(c.id()))
                .findFirst()
                .orElseThrow()
                .control();

        // Simulate dialog load (reads all initial values at revision 0), then single-click OK saving three controls.
        assertEquals(
                ProtectedExportSettings.DEFORMER_HYBRID_OBFUSCATE,
                deformerControl.binding().read());
        assertEquals(Boolean.FALSE, visibleToggle.binding().read());
        assertEquals(
                ProtectedExportSettings.DEFAULT_VISIBLE_WATERMARK_TEXT,
                visibleText.binding().read());

        deformerControl.binding().write(ProtectedExportSettings.DEFORMER_STRICT_FLATTEN);
        visibleToggle.binding().write(Boolean.TRUE);
        visibleText.binding().write("DO NOT STEAL");

        assertEquals(3L, revision[0], "each modified setting must advance document revision cleanly");
        assertEquals(ProtectedExportSettings.DEFORMER_STRICT_FLATTEN, stored.get("deformer-mode"));
        assertEquals(Boolean.TRUE, stored.get("visible-watermark-enabled"));
        assertEquals("DO NOT STEAL", stored.get("visible-watermark-text"));
    }

    @Test
    void watermarkInspectorDetectsValidPngWatermarkAndRejectsCleanImage() throws Exception {
        final int size = 64;
        final BufferedImage clean = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                clean.setRGB(x, y, 0xFF204060);
            }
        }
        final ByteArrayOutputStream cleanOut = new ByteArrayOutputStream();
        ImageIO.write(clean, "png", cleanOut);
        assertFalse(ProtectedExportWatermarkInspector.inspectBytes(cleanOut.toByteArray())
                .detected());

        // Embed the exact 96-bit frame (magic 0x5457 | FLAG_RECIPIENT | 48-bit tag | CRC-24) in tiled Blue LSB.
        final String payload = "buyer:bob";
        final String secret = "key-1";
        final String expectedTag = ProtectedExportWatermarkInspector.computeTagHex(payload, secret);
        assertEquals(12, expectedTag.length());
        final byte[] frame = new byte[12];
        frame[0] = 0x54;
        frame[1] = 0x57;
        frame[2] = (byte) ProtectedExportWatermarkInspector.FLAG_RECIPIENT;
        for (int i = 0; i < 6; i++) {
            frame[3 + i] = (byte) Integer.parseInt(expectedTag.substring(i * 2, i * 2 + 2), 16);
        }
        int crc = 0xB704CE;
        for (int i = 0; i < 9; i++) {
            crc ^= (frame[i] & 0xFF) << 16;
            for (int b = 0; b < 8; b++) {
                crc <<= 1;
                if ((crc & 0x1000000) != 0) {
                    crc ^= 0x1864CFB;
                }
            }
        }
        crc &= 0xFFFFFF;
        frame[9] = (byte) ((crc >>> 16) & 0xFF);
        frame[10] = (byte) ((crc >>> 8) & 0xFF);
        frame[11] = (byte) (crc & 0xFF);

        final BufferedImage marked = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final int slot = (((y % 16) * 16 + (x % 16)) * 37 + 11) % 96;
                final int bit = (frame[slot >>> 3] >>> (7 - (slot & 7))) & 1;
                marked.setRGB(x, y, (0xFF204060 & ~1) | bit);
            }
        }
        final ByteArrayOutputStream markedOut = new ByteArrayOutputStream();
        ImageIO.write(marked, "png", markedOut);

        final ProtectedExportWatermarkInspector.Inspection inspection =
                ProtectedExportWatermarkInspector.inspectBytes(markedOut.toByteArray());
        assertTrue(inspection.detected());
        assertEquals("png", inspection.channel());
        assertEquals(expectedTag, inspection.tagHex());
        assertTrue(inspection.matches(payload, secret));
        assertFalse(inspection.matches(payload, "wrong"));

        final PluginLocalization i18n = proxy(PluginLocalization.class, (p, m, args) -> switch (m.getName()) {
            case "text" -> String.valueOf(args[0]);
            default -> defaultValue(m.getReturnType());
        });
        assertTrue(ProtectedExportPlugin.formatInspectionReport(i18n, inspection, payload, secret)
                .contains("inspect.watermark.payload-match"));
        assertTrue(ProtectedExportPlugin.formatInspectionReport(i18n, inspection, payload, "wrong")
                .contains("inspect.watermark.payload-mismatch"));

        // Local ledger parsing and report formatting resolve dynamic timestamped watermarks cleanly.
        final String jsonl = "{\"tag\":\"" + expectedTag + "\",\"flags\":2,\"exportedAt\":\"2026-12-09T04:15:30Z\","
                + "\"modelName\":\"Hero\",\"modelGuid\":\"guid-1\",\"author\":\"Studio \\\"A\\\"\","
                + "\"recipient\":\"Order#77\",\"note\":\"release\",\"template\":\"%author%-%time%\","
                + "\"resolvedPayload\":\"Studio \\\"A\\\"-2026-12-09T04:15:30Z\"}\n"
                + "{\"tag\":\"000000000000\",\"flags\":1}\n";
        final List<ProtectedExportWatermarkInspector.LedgerMatch> matches =
                ProtectedExportWatermarkInspector.parseLedgerMatches(jsonl, expectedTag);
        assertEquals(1, matches.size());
        assertEquals("Studio \"A\"", matches.get(0).author());
        assertEquals("Order#77", matches.get(0).recipient());

        final String ledgerReport = ProtectedExportPlugin.formatInspectionReport(
                i18n, inspection, ProtectedExportSettings.DEFAULT_WATERMARK_PAYLOAD, secret, matches);
        assertTrue(ledgerReport.contains("inspect.watermark.ledger-matched"));
        assertTrue(ledgerReport.contains("exportedAt=2026-12-09T04:15:30Z"));
        assertTrue(ledgerReport.contains("recipient=Order#77"));
        assertFalse(ledgerReport.contains("inspect.watermark.payload-mismatch"));

        // Dynamic template with no local ledger match reports ledger-not-found rather than false mismatch.
        final String remoteReport = ProtectedExportPlugin.formatInspectionReport(
                i18n, inspection, ProtectedExportSettings.DEFAULT_WATERMARK_PAYLOAD, secret, List.of());
        assertTrue(remoteReport.contains("inspect.watermark.ledger-not-found"));
        assertFalse(remoteReport.contains("inspect.watermark.payload-mismatch"));

        // Incomplete .moc3 inspection appends the actionable hint directing users to texture .png or .zip.
        final ProtectedExportWatermarkInspector.Inspection incompleteMoc =
                new ProtectedExportWatermarkInspector.Inspection(
                        "moc3", false, 0, "", 30, 48, 1.0, ProtectedExportWatermarkInspector.REASON_INCOMPLETE_BITS);
        assertTrue(ProtectedExportPlugin.formatInspectionReport(i18n, incompleteMoc, "", "", List.of())
                .contains("inspect.watermark.moc3-incomplete-hint"));

        // Runtime .zip archive inspection scans nested .moc3 and .png entries and resolves the matched tag.
        final ByteArrayOutputStream zipBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipBytes)) {
            zos.putNextEntry(new ZipEntry("Model/Model.moc3"));
            zos.write(new byte[] {'M', 'O', 'C', '3', 4, 0, 0, 0});
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("Model/Model.1024/texture_00.png"));
            zos.write(markedOut.toByteArray());
            zos.closeEntry();
        }
        assertTrue(ProtectedExportWatermarkInspector.isZipArchive(zipBytes.toByteArray()));
        final ProtectedExportWatermarkInspector.ArchiveInspection archive =
                ProtectedExportWatermarkInspector.inspectZipArchive(zipBytes.toByteArray());
        assertTrue(archive.detected());
        assertTrue(archive.channelsAgree());
        assertEquals(2, archive.entries().size());
        assertEquals(expectedTag, archive.primaryMatch().tagHex());
        final String archiveReport = ProtectedExportPlugin.formatArchiveInspectionReport(
                i18n, archive, ProtectedExportSettings.DEFAULT_WATERMARK_PAYLOAD, secret, matches);
        assertTrue(archiveReport.contains("inspect.watermark.ledger-matched"));
        assertTrue(archiveReport.contains("Model/Model.1024/texture_00.png"));
    }

    @Test
    void checkedCallbackVetoesTheNativeFlowWithoutPlanningOnTheLiveModel() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, document(DOCUMENT_ID, MODEL_ID.value()));
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        final ExportSettingsDecision decision =
                service.protectedContributions.get(0).callback().decide(true, DOCUMENT_ID, MODEL_ID);

        // The veto is the handoff: the runtime owns the census and the published plan, so
        // this callback never walks the live model (the deleted duplicate planner did).
        assertUnavailable(decision);
        assertEquals(0, model.partsReads);
        assertEquals(0, model.parametersReads);
        assertEquals(0, model.deformersReads);
        assertEquals(0, model.drawablesReads);
        assertEquals(0, model.gluesReads);
        assertEquals(0, model.updateCalls.get());
    }

    @Test
    void checkedCallbackRejectsMissingIdentityWithoutReadingHostState() {
        final RecordingService service = new RecordingService();
        final RecordingModel model = RecordingModel.empty(MODEL_ID);
        final RecordingCubism cubism = RecordingCubism.withDocument(model, Optional.empty());
        final ProtectedExportPlugin plugin = initialized(service, cubism);
        plugin.enable();

        assertUnavailable(service.protectedContributions.get(0).callback().decide(true, null, null));
        assertEquals(0, cubism.activeDocumentReads);
        assertEquals(0, cubism.modelAccessReads);
        assertEquals(0, model.partsReads);
    }

    private static ProtectedExportPlugin initialized(
            final ExportSettingsContributionService exportSettings, final RecordingCubism cubism) {
        final ProtectedExportPlugin plugin = new ProtectedExportPlugin();
        plugin.init(pluginContext(exportSettings, cubism, new RecordingLogger()));
        return plugin;
    }

    private static PluginContext pluginContext(
            final ExportSettingsContributionService exportSettings,
            final RecordingCubism cubism,
            final RecordingLogger logger) {
        return proxy(PluginContext.class, (proxy, method, arguments) -> switch (method.getName()) {
            case "cubism" -> cubism.facade;
            case "logger" -> logger;
            case "permissions" -> List.of();
            case "services" ->
                dev.turboism.sdk.plugin.PluginServices.builder()
                        .install(ExportSettingsContributionService.class, exportSettings)
                        .fallback(dev.turboism.sdk.plugin.PluginServices.of((PluginContext) proxy))
                        .build();
            default -> defaultValue(method.getReturnType());
        });
    }

    private static DocumentSnapshot document(final String documentId, final String modelId) {
        return new DocumentSnapshot(
                documentId,
                "Model",
                "model.cmo3",
                Optional.empty(),
                Optional.of(new ModelSnapshot(modelId, "Model", List.of(), List.of(), List.of(), List.of())));
    }

    private static void assertUnavailable(final ExportSettingsDecision decision) {
        assertEquals(ExportSettingsDecision.Outcome.REJECT, decision.outcome());
        assertEquals(ProtectedExportPlugin.UNAVAILABLE_KEY, decision.messageKey());
    }

    private static <T> T proxy(final Class<T> type, final InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static Object defaultValue(final Class<?> type) {
        return Stubs.defaultValue(type);
    }

    private static final class RecordingService implements ExportSettingsContributionService {
        private final List<ExportSettingsContribution> contributions = new ArrayList<>();
        private final List<ProtectedExportContribution> protectedContributions = new ArrayList<>();
        private final List<RecordingRegistration> registrations = new ArrayList<>();
        private int contributeCalls;
        private RuntimeException failure;

        @Override
        public Registration contribute(final ExportSettingsContribution contribution) {
            contributeCalls++;
            if (failure != null) {
                throw failure;
            }
            contributions.add(contribution);
            final RecordingRegistration registration = new RecordingRegistration();
            registrations.add(registration);
            return registration;
        }

        @Override
        public Registration contributeProtectedExport(final ProtectedExportContribution contribution) {
            contributeCalls++;
            if (failure != null) {
                throw failure;
            }
            protectedContributions.add(contribution);
            final RecordingRegistration registration = new RecordingRegistration();
            registrations.add(registration);
            return registration;
        }

        int activeRegistrations() {
            return (int) registrations.stream()
                    .filter(registration -> !registration.closed)
                    .count();
        }
    }

    private static final class RecordingRegistration implements Registration {
        private boolean closed;
        private int closeCalls;

        @Override
        public void close() {
            closeCalls++;
            if (!closed) {
                closed = true;
            }
        }
    }

    private static final class RecordingLogger implements PluginLogger {
        private final List<String> warnings = new ArrayList<>();

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {
            warnings.add(message);
        }

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {}
    }

    private static final class RecordingCubism {
        private final CubismModel model;
        private final CubismFacade facade;
        private int activeDocumentReads;
        private int modelAccessReads;

        private RecordingCubism(final CubismModel model, final Optional<DocumentSnapshot> document) {
            this.model = model;
            final CubismModelAccess modelAccess = proxy(CubismModelAccess.class, (proxy, method, arguments) -> {
                if (method.getName().equals("active")) {
                    modelAccessReads++;
                    return this.model;
                }
                return defaultValue(method.getReturnType());
            });
            this.facade = proxy(CubismFacade.class, (proxy, method, arguments) -> {
                if (method.getName().equals("activeDocument")) {
                    activeDocumentReads++;
                    return document;
                }
                if (method.getName().equals("model")) {
                    return modelAccess;
                }
                return defaultValue(method.getReturnType());
            });
        }

        static RecordingCubism withDocument(final RecordingModel model, final DocumentSnapshot document) {
            return new RecordingCubism(model.model, Optional.of(document));
        }

        static RecordingCubism withDocument(final RecordingModel model, final Optional<DocumentSnapshot> document) {
            return new RecordingCubism(model.model, document);
        }
    }

    private static final class RecordingModel {
        private final CubismModel model;
        private int partsReads;
        private int parametersReads;
        private int deformersReads;
        private int drawablesReads;
        private int gluesReads;
        private final AtomicInteger updateCalls = new AtomicInteger();

        private RecordingModel(final ModelId modelId) {
            this.model = proxy(CubismModel.class, (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "id" -> {
                        return modelId;
                    }
                    case "parts" -> {
                        partsReads++;
                        return emptyCollection(Parts.class);
                    }
                    case "parameters" -> {
                        parametersReads++;
                        return emptyCollection(Parameters.class);
                    }
                    case "deformers" -> {
                        deformersReads++;
                        return emptyCollection(Deformers.class);
                    }
                    case "drawables" -> {
                        drawablesReads++;
                        return emptyCollection(Drawables.class);
                    }
                    case "glues" -> {
                        gluesReads++;
                        return emptyCollection(Glues.class);
                    }
                    case "modelInstances" -> {
                        return List.of();
                    }
                    case "update" -> {
                        updateCalls.incrementAndGet();
                        return null;
                    }
                    default -> {
                        return defaultValue(method.getReturnType());
                    }
                }
            });
        }

        static RecordingModel empty(final ModelId modelId) {
            return new RecordingModel(modelId);
        }
    }

    private static <T> T emptyCollection(final Class<T> type) {
        return proxy(type, (proxy, method, arguments) -> {
            if (method.getName().equals("all")) {
                return List.of();
            }
            return defaultValue(method.getReturnType());
        });
    }
}
