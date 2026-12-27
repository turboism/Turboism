package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Version-specific regression tests verifying cross-version declarative host bindings discovered
 * during the 21-JAR audit (Cubism Editor 5.0.00 through 5.3.05).
 */
final class HostBindingVersionCompatibilityTest {

    @Test
    void deformerSelectorInspectorIsEnabledGatedTo5300AndLater() {
        final HostBindingTable.Table table = HostBindingTable.load("deformer-selector-accelerator");

        for (final String version : new String[] {
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03"
        }) {
            assertTrue(
                    table.optionalBinding(version, "inspectorIsEnabled").isEmpty(),
                    "inspectorIsEnabled must be absent on Cubism " + version);
            assertTrue(
                    table.optionalBinding(version, "inspectorIsEditable").isPresent(),
                    "inspectorIsEditable must be present on Cubism " + version);
        }

        for (final String version : new String[] {"5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"}) {
            final HostBindingTable.BindingSpec spec = table.requireBinding(version, "inspectorIsEnabled");
            assertEquals("isEnabled", spec.member());
            assertEquals("()Z", spec.descriptor());
            assertTrue(spec.optional());
        }
    }

    @Test
    void cubismMirrorMorphTargetUses5000FallbackOn5000AndSetParamAndKeyOn5001Plus() {
        final HostBindingTable.Table table = HostBindingTable.load("cubism-mirror");

        assertTrue(table.optionalBinding("5.0.00", "morphTargetSetParamAndKey").isEmpty());
        final HostBindingTable.BindingSpec bind5000 = table.requireBinding("5.0.00", "morphTargetBind5000");
        assertEquals("bind", bind5000.member());
        assertEquals(
                "(Lcom/live2d/type/CParameterGuid;Ljava/lang/Float;Lcom/live2d/cubism/doc/model/ACForm;)V",
                bind5000.descriptor());

        for (final String version : new String[] {"5.0.01", "5.1.00", "5.2.00", "5.3.00", "5.3.05"}) {
            assertTrue(
                    table.optionalBinding(version, "morphTargetBind5000").isEmpty(),
                    "morphTargetBind5000 must be absent on Cubism " + version);
            final HostBindingTable.BindingSpec setParamAndKey =
                    table.requireBinding(version, "morphTargetSetParamAndKey");
            assertEquals("setParameterAndKeyValue", setParamAndKey.member());
            assertEquals("(Lcom/live2d/type/CParameterGuid;Ljava/lang/Float;)V", setParamAndKey.descriptor());
        }
    }

    @Test
    void editSubtreeVersionGatedBindingsMatchReviewedIntroductionReleases() {
        final HostBindingTable.Table table = HostBindingTable.load("edit-subtree");

        assertTrue(table.optionalBinding("5.0.06", "artMeshSettingGetShowPoint").isEmpty());
        assertTrue(table.optionalBinding("5.1.00", "artMeshSettingGetShowPoint").isPresent());

        assertTrue(table.optionalBinding("5.2.02", "canvasSettingGetShowPopupHovering")
                .isEmpty());
        assertTrue(table.optionalBinding("5.2.03", "canvasSettingGetShowPopupHovering")
                .isPresent());

        assertTrue(table.optionalClass("5.2.03", "warningSetting").isEmpty());
        assertTrue(table.optionalClass("5.3.00", "warningSetting").isPresent());
        assertTrue(table.optionalBinding("5.2.03", "guiSettingGetWarning").isEmpty());
        assertTrue(table.optionalBinding("5.3.00", "guiSettingGetWarning").isPresent());
        assertTrue(table.optionalBinding("5.2.03", "updCtxGetSubParam").isEmpty());
        assertTrue(table.optionalBinding("5.3.00", "updCtxGetSubParam").isPresent());
        assertTrue(table.optionalBinding("5.2.03", "modelGetAllAliases").isEmpty());
        assertTrue(table.optionalBinding("5.3.00", "modelGetAllAliases").isPresent());

        assertTrue(table.optionalBinding("5.3.03", "actionPackGetDeformers").isEmpty());
        assertTrue(table.optionalBinding("5.3.04", "actionPackGetDeformers").isPresent());
    }
}
