package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartBasicSettingsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditorPartOpacityAccessTest {

    @Test
    void writes5302AuthoringOpacityWithNativeUndoDirtyAndRefresh() {
        final Fixture fixture = new Fixture();
        final PartSource childSource = new PartSource("PartChild");
        childSource.parent = fixture.partSource;
        fixture.source.sources.add(childSource);
        fixture.source.model.parts.add(new HostPart("PartChild", childSource));
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(resolver(true, "5.3.02"), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));
        final var child = access.active().parts().find(new PartId("PartChild"));

        assertEquals(1.0F, part.getOpacity());
        assertEquals(-1, part.parentIndex());
        assertEquals(0, part.index());
        assertTrue(part.parentId().isEmpty());
        assertEquals(List.of(new PartId("PartChild")), part.childIds());
        assertEquals(1, child.index());
        assertEquals(new PartId("PartClip"), child.parentId().orElseThrow());
        assertTrue(child.childIds().isEmpty());
        part.setOpacity(0.625F);

        assertEquals(0.625F, fixture.part.form.opacity);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.pack.partRefreshCount);
        assertEquals(1, fixture.pack.repaintCount);
        assertFalse(fixture.editMode.aborted);
    }

    @Test
    void exact5203ExposesEvaluationOpacityReadButRejectsAuthoringWrite() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(resolver(true, "5.2.03"), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertEquals(1.0F, part.getOpacity());
        assertThrows(UnsupportedOperationException.class, () -> part.setOpacity(0.625F));
        assertEquals(1.0F, fixture.part.partsOpacity);
        assertEquals(0, fixture.editMode.edits.size());
        assertFalse(fixture.document.dirty);
    }

    @Test
    void noChangeSkipsUndoAndDetachedSameIdReferenceFailsClosed() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        part.setOpacity(1.0F);
        assertEquals(0, fixture.editMode.edits.size());
        assertFalse(fixture.document.dirty);

        fixture.replacePartWithSameId();
        assertThrows(IllegalStateException.class, part::getOpacity);
        assertThrows(IllegalStateException.class, () -> part.setOpacity(0.5F));
        assertEquals(0, fixture.editMode.edits.size());
    }

    @Test
    void retainedPartsFindChecksCurrentDocumentBeforeReadingSavedSource() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
        final var parts = access.active().parts();
        Host.install(new Fixture());

        assertThrows(IllegalStateException.class, () -> parts.find(new PartId("PartClip")));
    }

    /**
     * A successor reviewed generation must keep the authoring generation's part-opacity contract.
     *
     * <p>Its record carries {@code cubism.editor-model.part-opacity.write} and not the 5.2
     * evaluation-read capability, so the generation decision has to come from the verified record
     * rather than from a {@code 5.3.} version prefix.</p>
     */
    @Test
    void successorGenerationReadsOpacityThroughItsOwnRecordedCapability() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(resolver(true, "5.4.00"), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertEquals(1.0F, part.getOpacity());
        part.setOpacity(0.5F);
        assertEquals(0.5F, fixture.part.form.opacity);
    }

    @Test
    void writes5302ExtendedPartCompositingBooleansWithUndoNoOpAndStaleGuards() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(extendedPartResolver("5.3.02", true), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertFalse(part.useOffscreen());
        assertFalse(part.invertClippingMask());
        assertFalse(part.enableDrawOrderGroup());

        part.setUseOffscreen(true);
        assertTrue(part.useOffscreen());
        assertTrue(fixture.partSource.useOffscreen);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        // No-op write skips Undo.
        part.setUseOffscreen(true);
        assertEquals(1, fixture.editMode.edits.size());

        part.setInvertClippingMask(true);
        assertTrue(part.invertClippingMask());
        assertTrue(fixture.partSource.invertClippingMask);
        assertEquals(2, fixture.editMode.edits.size());

        part.setEnableDrawOrderGroup(true);
        assertTrue(part.enableDrawOrderGroup());
        assertTrue(fixture.partSource.enableDrawOrderGroup);
        assertEquals(3, fixture.editMode.edits.size());

        // Undo / Redo on the last edit restores and reapplies enableDrawOrderGroup.
        fixture.editMode.edits.get(2).undo();
        assertFalse(fixture.partSource.enableDrawOrderGroup);
        fixture.editMode.edits.get(2).redo();
        assertTrue(fixture.partSource.enableDrawOrderGroup);

        // Stale Part handle is rejected before any write.
        fixture.replacePartWithSameId();
        assertThrows(IllegalStateException.class, () -> part.setUseOffscreen(false));
        assertThrows(IllegalStateException.class, () -> part.setInvertClippingMask(false));
        assertThrows(IllegalStateException.class, () -> part.setEnableDrawOrderGroup(false));
        assertEquals(3, fixture.editMode.edits.size());
    }

    @Test
    void rejectsExtendedPartCompositingSettersOn5203WithoutExtendedContract() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(extendedPartResolver("5.2.03", false), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertThrows(UnsupportedOperationException.class, () -> part.setUseOffscreen(true));
        assertThrows(UnsupportedOperationException.class, () -> part.setInvertClippingMask(true));
        assertFalse(fixture.partSource.useOffscreen);
        assertFalse(fixture.partSource.invertClippingMask);
        assertEquals(0, fixture.editMode.edits.size());
        assertFalse(fixture.document.dirty);

        // Draw-order group belongs to part-basic-settings and works on 5.2.03 without the 5.3+ extended contract.
        assertFalse(part.enableDrawOrderGroup());
        part.setEnableDrawOrderGroup(true);
        assertTrue(part.enableDrawOrderGroup());
        assertTrue(fixture.partSource.enableDrawOrderGroup);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        // No-op write skips Undo.
        part.setEnableDrawOrderGroup(true);
        assertEquals(1, fixture.editMode.edits.size());

        // Native Undo / Redo restores and reapplies enableDrawOrderGroup.
        fixture.editMode.edits.get(0).undo();
        assertFalse(fixture.partSource.enableDrawOrderGroup);
        fixture.editMode.edits.get(0).redo();
        assertTrue(fixture.partSource.enableDrawOrderGroup);

        // Stale Part handle is rejected before any write.
        fixture.replacePartWithSameId();
        assertThrows(IllegalStateException.class, () -> part.setEnableDrawOrderGroup(false));
        assertEquals(1, fixture.editMode.edits.size());
    }

    @Test
    void failsClosedForDrawOrderGroupWhenBasicSettingsCapabilityIsMissing() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access =
                new EditorBackedCubismModelAccess(extendedPartResolver("5.2.03", false, false), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertThrows(UnsupportedOperationException.class, part::enableDrawOrderGroup);
        assertThrows(UnsupportedOperationException.class, () -> part.setEnableDrawOrderGroup(true));
        assertFalse(fixture.partSource.enableDrawOrderGroup);
        assertEquals(0, fixture.editMode.edits.size());
        assertFalse(fixture.document.dirty);
    }

    @Test
    void exactResolverWithoutPartCapabilityFailsClosedBeforeSelectorUse() {
        final Fixture fixture = new Fixture();
        Host.install(fixture);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(false), "session-a");

        assertThrows(UnsupportedOperationException.class, () -> access.active().parts());
    }

    private static VerifiedMemberResolver extendedPartResolver(
            final String cubismVersion, final boolean includeExtendedContract) {
        return extendedPartResolver(cubismVersion, includeExtendedContract, true);
    }

    private static VerifiedMemberResolver extendedPartResolver(
            final String cubismVersion, final boolean includeExtendedContract, final boolean includeBasicSettings) {
        final var selectors = new java.util.ArrayList<>(hierarchySelectors());
        final var existingAliases = selectors.stream()
                .map(dev.turboism.mapping.verification.StaticSelector::alias)
                .collect(java.util.stream.Collectors.toSet());
        if (includeExtendedContract) {
            final var required = new java.util.HashSet<String>();
            required.addAll(
                    dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract
                            .EDIT_PART_EXTENDED_ALIASES);
            required.addAll(
                    dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract.REQUIRED_ALIASES);
            for (final String alias : required) {
                if (!existingAliases.contains(alias)) {
                    selectors.add(
                            dev.turboism.mapping.verification.StaticSelector.classSelector(alias, "java/lang/Object"));
                }
            }
        }
        final var capabilities = new java.util.HashSet<String>();
        capabilities.add("cubism.editor-model.read");
        capabilities.add("cubism.editor-history.read");
        capabilities.add(opacityCapability(cubismVersion));
        capabilities.add(EditorPartTreeSelectorContract.CAPABILITY_ID);
        if (includeBasicSettings) {
            capabilities.add(EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID);
            capabilities.add(EditorPartBasicSettingsSelectorContract.WRITE_CAPABILITY_ID);
        }
        if (includeExtendedContract) {
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract.CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract
                            .GET_OBJECT_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract
                            .EDIT_PART_CAPABILITY_ID);
        }
        return TestVerifiedResolvers.create(
                cubismVersion, "adapter.editor-model.readwrite", capabilities, selectors, Host.class.getClassLoader());
    }

    private static VerifiedMemberResolver resolver(final boolean includePartCapability) {
        return resolver(includePartCapability, "5.3.02");
    }

    private static VerifiedMemberResolver resolver(final boolean includePartCapability, final String cubismVersion) {
        return TestVerifiedResolvers.create(
                cubismVersion,
                "adapter.editor-model.readwrite",
                includePartCapability
                        ? java.util.Set.of(
                                "cubism.editor-model.read",
                                "cubism.editor-history.read",
                                opacityCapability(cubismVersion),
                                EditorPartTreeSelectorContract.CAPABILITY_ID)
                        : java.util.Set.of("cubism.editor-model.read"),
                hierarchySelectors(),
                Host.class.getClassLoader());
    }

    private static String opacityCapability(final String cubismVersion) {
        return "5.2.03".equals(cubismVersion)
                ? dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract.CAPABILITY_ID
                : EditorPartOpacitySelectorContract.CAPABILITY_ID;
    }

    private static final class Fixture {
        final ModelSource source = new ModelSource();
        final PartSource partSource = new PartSource("PartClip");
        HostPart part = new HostPart("PartClip", partSource);
        final Document document;
        final EditMode editMode;
        final CompletePack pack;

        Fixture() {
            source.sources.add(partSource);
            source.model = new Model();
            source.model.parts.add(part);
            document = new Document(source);
            editMode = document.editMode;
            pack = document.pack;
        }

        void replacePartWithSameId() {
            final PartSource replacementSource = new PartSource("PartClip");
            final HostPart replacement = new HostPart("PartClip", replacementSource);
            source.sources.clear();
            source.sources.add(replacementSource);
            source.model.parts.clear();
            source.model.parts.add(replacement);
        }
    }
}
