package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostBindingTable;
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

    @Test
    void temporaryDeformVersionGatedAndObfuscatedBindingsMatchReviewedReleases() {
        final HostBindingTable.Table table = HostBindingTable.load("temporary-deform");

        // GMaterial.setColor / setVector4 changed from 2-arg to 3-arg in 5.3.00
        assertTrue(table.optionalBinding("5.2.03", "materialSetColor2").isPresent());
        assertTrue(table.optionalBinding("5.2.03", "materialSetColor3").isEmpty());
        assertTrue(table.optionalBinding("5.2.03", "materialSetVector4_2").isPresent());
        assertTrue(table.optionalBinding("5.2.03", "materialSetVector4_3").isEmpty());

        assertTrue(table.optionalBinding("5.3.00", "materialSetColor2").isEmpty());
        assertTrue(table.optionalBinding("5.3.00", "materialSetColor3").isPresent());
        assertTrue(table.optionalBinding("5.3.00", "materialSetVector4_2").isEmpty());
        assertTrue(table.optionalBinding("5.3.00", "materialSetVector4_3").isPresent());

        // Bezier controller cache class & method names across 5.0.00..5.1.01, 5.1.02..5.2.03, 5.3.00..5.3.05
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/d",
                table.requireClass("5.0.00", "bezierCache").internalName());
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/d",
                table.requireClass("5.1.01", "bezierCache").internalName());
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/f",
                table.requireClass("5.1.02", "bezierCache").internalName());
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/f",
                table.requireClass("5.2.03", "bezierCache").internalName());
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/g",
                table.requireClass("5.3.00", "bezierCache").internalName());
        assertEquals(
                "com/live2d/cubism/doc/model/extension/warpBezier/g",
                table.requireClass("5.3.05", "bezierCache").internalName());
        assertEquals("a", table.requireBinding("5.2.03", "bezierCacheGetGrid").member());
        assertEquals("b", table.requireBinding("5.3.00", "bezierCacheGetGrid").member());

        // Mouse/hit-radius methods shifted in 5.3.04
        assertEquals("aB", table.requireBinding("5.3.03", "shiftMethodName").member());
        assertEquals("az", table.requireBinding("5.3.03", "ctrlMethodName").member());
        assertEquals("aM", table.requireBinding("5.3.03", "hitRadiusMethodName").member());
        assertEquals("aE", table.requireBinding("5.3.04", "shiftMethodName").member());
        assertEquals("aC", table.requireBinding("5.3.04", "ctrlMethodName").member());
        assertEquals("aP", table.requireBinding("5.3.04", "hitRadiusMethodName").member());

        // TemporaryHandlerManager obfuscated in 5.3.00 and shifted again in 5.3.02
        assertEquals(
                "com/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager",
                table.requireClass("5.2.03", "handlerManager").internalName());
        assertEquals(
                "com/live2d/cubism/view/context/temporaryHandler/g",
                table.requireClass("5.3.00", "handlerManager").internalName());
        assertEquals(
                "com/live2d/cubism/view/context/temporaryHandler/g",
                table.requireClass("5.3.01", "handlerManager").internalName());
        assertEquals(
                "com/live2d/cubism/view/context/temporaryHandler/f",
                table.requireClass("5.3.02", "handlerManager").internalName());
        assertEquals(
                "com/live2d/cubism/view/context/temporaryHandler/f",
                table.requireClass("5.3.05", "handlerManager").internalName());
        assertEquals(
                "()Lcom/live2d/cubism/view/context/temporaryHandler/TemporaryHandlerManager;",
                table.requireBinding("5.2.03", "modelingViewGetTemporaryHandlerManager")
                        .descriptor());
        assertEquals(
                "()Lcom/live2d/cubism/view/context/temporaryHandler/g;",
                table.requireBinding("5.3.00", "modelingViewGetTemporaryHandlerManager")
                        .descriptor());
        assertEquals(
                "()Lcom/live2d/cubism/view/context/temporaryHandler/g;",
                table.requireBinding("5.3.01", "modelingViewGetTemporaryHandlerManager")
                        .descriptor());
        assertEquals(
                "()Lcom/live2d/cubism/view/context/temporaryHandler/f;",
                table.requireBinding("5.3.02", "modelingViewGetTemporaryHandlerManager")
                        .descriptor());
        assertEquals(
                "()Lcom/live2d/cubism/view/context/temporaryHandler/f;",
                table.requireBinding("5.3.05", "modelingViewGetTemporaryHandlerManager")
                        .descriptor());

        // Lock/unlock and point shader methods shifted in 5.3.00
        assertEquals("c", table.requireBinding("5.2.03", "lockMethodName").member());
        assertEquals("d", table.requireBinding("5.2.03", "unlockMethodName").member());
        assertEquals("d", table.requireBinding("5.3.00", "lockMethodName").member());
        assertEquals("e", table.requireBinding("5.3.00", "unlockMethodName").member());
        assertEquals(
                "j", table.requireBinding("5.2.03", "pointShaderMethodName").member());
        assertEquals(
                "p", table.requireBinding("5.3.00", "pointShaderMethodName").member());
    }
}
