package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.CubismJvmSettingsService.GcMode;
import dev.turboism.internal.core.CubismJvmSettingsService.MemoryProfile;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MemoryProfileSettingsContributionTest {

    private static class Settings implements CubismJvmSettingsService {
        final AtomicReference<MemoryProfile> stored = new AtomicReference<>(MemoryProfile.SYSTEM);
        final AtomicReference<GcMode> storedGc = new AtomicReference<>(GcMode.G1);

        @Override
        public CubismJvm read() {
            return CubismJvm.BUNDLED;
        }

        @Override
        public CubismJvm save(CubismJvm value) {
            return value;
        }

        @Override
        public GcMode gcMode() {
            return storedGc.get();
        }

        @Override
        public GcMode saveGcMode(GcMode value) {
            storedGc.set(value);
            return value;
        }

        @Override
        public MemoryProfile memoryProfile() {
            return stored.get();
        }

        @Override
        public MemoryProfile saveMemoryProfile(MemoryProfile value) {
            stored.set(value);
            return value;
        }
    }

    @Test
    void choiceExposesEveryTierAndPersistsSelections() {
        Settings settings = new Settings();
        var contribution = CubismJvmSettingsContribution.createMemoryProfile(i18n(), settings);
        assertEquals("cubism-memory-profile", contribution.id());
        assertEquals("performance", contribution.tab().id());
        var choice = assertInstanceOf(SettingsControl.Choice.class, contribution.control());
        assertEquals(
                java.util.List.of("system", "balanced4g", "balanced4gFastSoft"),
                choice.options().stream().map(SettingsControl.Option::value).toList());
        assertEquals("system", choice.binding().read());
        choice.binding().write("balanced4gFastSoft");
        assertEquals(MemoryProfile.BALANCED_4G_FAST_SOFT, settings.stored.get());
        choice.binding().write("system");
        assertEquals(MemoryProfile.SYSTEM, settings.stored.get());
    }

    @Test
    void labelUsesCleanUnifiedTextWithoutParentheticalRestartSuffix() {
        var choice = (SettingsControl.Choice) CubismJvmSettingsContribution.createMemoryProfile(i18n(), new Settings())
                .control();
        assertEquals("settings.cubism-jvm.memory-profile", choice.label());
    }

    @Test
    void noteExplainsCompositionAndExplicitXmxPrecedence() {
        var contribution = CubismJvmSettingsContribution.createMemoryProfileNote(i18n());
        assertEquals("cubism-memory-profile-note", contribution.id());
        assertEquals("performance", contribution.tab().id());
        var note = assertInstanceOf(SettingsControl.Note.class, contribution.control());
        assertEquals("settings.cubism-jvm.memory-profile-note", note.label());
    }

    @Test
    void gcChoiceDefaultsToG1AndExposesZgcAndShenandoah() {
        Settings settings = new Settings();
        var contribution = CubismJvmSettingsContribution.createGcMode(i18n(), settings);
        assertEquals("cubism-gc", contribution.id());
        assertEquals("performance", contribution.tab().id());
        var choice = assertInstanceOf(SettingsControl.Choice.class, contribution.control());
        assertEquals(
                java.util.List.of("g1", "zgc", "shenandoah"),
                choice.options().stream().map(SettingsControl.Option::value).toList());
        assertEquals("g1", choice.binding().read());
        choice.binding().write("shenandoah");
        assertEquals(GcMode.SHENANDOAH, settings.storedGc.get());
        choice.binding().write("zgc");
        assertEquals(GcMode.ZGC, settings.storedGc.get());
    }

    private static PluginLocalization i18n() {
        return FakePluginContext.passThroughLocalization(Locale.ENGLISH);
    }
}
