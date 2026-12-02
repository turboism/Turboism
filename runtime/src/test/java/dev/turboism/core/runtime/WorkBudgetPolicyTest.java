package dev.turboism.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.sdk.plugin.WorkBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WorkBudgetPolicyTest {

    private final WorkBudgetPolicy policy = new DefaultWorkBudgetPolicy();

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    lifecycle.init          | init                        | none                                         | LIGHTWEIGHT
                    lifecycle.disable       | disable                     | none                                         | LIGHTWEIGHT
                    lifecycle.shutdown      | shutdown                    | none                                         | LIGHTWEIGHT
                    event.subscribe         | onModelLoaded               | none                                         | LIGHTWEIGHT
                    action.handle           | executeQuickAction          | none                                         | LIGHTWEIGHT
                    ui.schedule             | schedulePanelUpdate         | none                                         | LIGHTWEIGHT
                    ui.overlay-button.click | bounding-box-overlay:mirror | cubism.editor-ui.bounding-box-overlay-button | LIGHTWEIGHT
                    sidecar.complete        | applySidecarResult          | sidecar                                      | LIGHTWEIGHT
                    network                 | fetchRemote                 | sidecar                                      | SIDECAR
                    ai                      | runInference                | sidecar                                      | SIDECAR
                    file-scan               | scanWorkspace               | sidecar                                      | SIDECAR
                    heavy-analysis          | computeStatistics           | sidecar                                      | SIDECAR
                    network                 | fetchRemote                 | none                                         | REJECTED
                    ai                      | runInference                | none                                         | REJECTED
                    file-scan               | scanWorkspace               | none                                         | REJECTED
                    heavy-analysis          | computeStatistics           | none                                         | REJECTED
                    """)
    void classifiesTaskKindByCapability(
            final String kind, final String subject, final String capability, final WorkBudget expected) {
        assertEquals(expected, policy.classify(new PluginTask(kind, "demo.plugin", subject, capability)));
    }

    @Test
    void parameterCsvActionsAreHeavy() {
        assertEquals(
                WorkBudget.HEAVY,
                policy.classify(new PluginTask("action.handle", "demo.plugin", "action:parameter.csv.import", "none")));
        assertEquals(
                WorkBudget.HEAVY,
                policy.classify(new PluginTask("action.handle", "demo.plugin", "action:parameter.csv.export", "none")));
    }

    @Test
    void pluginLongTasksAreHeavy() {
        assertEquals(
                WorkBudget.HEAVY,
                policy.classify(new PluginTask("plugin.long.normal", "demo.plugin", "long work", "none")));
        assertEquals(
                WorkBudget.HEAVY,
                policy.classify(new PluginTask("plugin.long.low", "demo.plugin", "long work", "none")));
    }
}
