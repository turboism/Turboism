package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.geom.Point2D;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CompoundEdit;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SwingUndoDecoderRegistryTest {

    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    private final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.0.05", "5.0.06", "5.1.00", "5.1.02", "5.2.00", "5.3.00", "5.3.05"})
    void tier1ClassifiesAll82ConcreteSwingUndoEditClassesAcrossRotatedReleases(final String version) {
        final VerifiedMemberResolver resolver = EditorSwingHistorySliceLoader.loadForVersion(
                        version, getClass().getClassLoader())
                .orElseThrow();
        final Map<String, String> domainIndex = SwingUndoDomainClassifier.domainIndex(resolver);

        // Collect all concrete UndoableEdit class selectors (81 edit subclasses + non-edit host classes)
        final Set<String> nonEditClassAliases = Set.of(
                EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.ALT_MANAGER_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.TABLE_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.TABLE_CELL_EDITOR_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.TABLE_CHECKBOX_EDITOR_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_CHECK_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_UNCHECK_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.BASE_EDIT_CLASS_ALIAS);
        final Set<String> concreteEditOwners = resolver.verifiedSelectors().stream()
                .filter(s -> s.kind() == StaticSelector.Kind.CLASS)
                .filter(s -> !nonEditClassAliases.contains(s.alias()))
                .map(StaticSelector::ownerInternalName)
                .collect(Collectors.toSet());

        assertEquals(
                81,
                concreteEditOwners.size(),
                "must cover all 81 concrete UndoableEdit subclasses (+1 manager = 82) on " + version);
        assertTrue(resolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS));
        for (final String owner : concreteEditOwners) {
            final String domain = SwingUndoDomainClassifier.classifyInternalName(resolver, owner);
            assertNotEquals(
                    SwingUndoDomainClassifier.UNKNOWN_DOMAIN,
                    domain,
                    "class " + owner + " on " + version + " must map to a known domain");
            assertTrue(domain.startsWith("SWING."), "domain must use SWING.* prefix: " + domain);
            assertTrue(domainIndex.containsKey(owner));
        }

        // Verify Tier-1 baseline projection on a synthetic edit instance
        final AbstractUndoableEdit genericEdit = new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Generic Sub-Editor Action";
            }

            @Override
            public boolean isSignificant() {
                return false;
            }
        };
        final SwingUndoDecoderRegistry.SwingDecodeResult result = registry.decode(resolver, genericEdit);
        assertEquals("SWING.UNKNOWN", result.label());
        assertFalse(
                result.label().contains("Generic Sub-Editor Action"),
                "raw getPresentationName() must not leak into decoded summary");
        assertFalse(result.significant());
        assertFalse(result.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, result.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.tier1-projected"), result.detail().degradationCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.0.05", "5.2.00", "5.3.05"})
    void physicsTier2DecoderWorksAcrossAllRotatedClassMappings(final String version) throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(version, loader).orElseThrow();

        // 1) CPhysicsSettingsSource edit
        final StaticSelector settingsClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS);
        final StaticSelector guidFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS);
        final StaticSelector beforeFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS);
        final StaticSelector afterFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS);
        final StaticSelector getNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);

        final String guidInternal = internalFromDescriptor(guidFieldSel.descriptor());
        final Class<?> guidType = defineToStringBean(loader, guidInternal, "PhysHair1");
        final Class<?> settingsType = defineSimpleBean(
                loader, getNameSel.ownerInternalName(), Map.of(getNameSel.memberName(), "Ljava/lang/String;"));
        final Object guidVal = guidType.getDeclaredConstructor().newInstance();
        final Object beforeVal = instantiateBean(settingsType, Map.of(getNameSel.memberName(), "HairOld"));
        final Object afterVal = instantiateBean(settingsType, Map.of(getNameSel.memberName(), "HairNew"));

        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                settingsClassSel.ownerInternalName(),
                "Edit Physics Settings",
                List.of(guidFieldSel, beforeFieldSel, afterFieldSel));
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, guidFieldSel.memberName(), guidVal);
        setField(edit, beforeFieldSel.memberName(), beforeVal);
        setField(edit, afterFieldSel.memberName(), afterVal);

        final SwingUndoDecoderRegistry.SwingDecodeResult result = registry.decode(resolver, edit);
        assertTrue(result.tier2());
        assertEquals("SWING.PHYSICS", result.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, result.detail().detailLevel());
        assertEquals("PHYSICS_SETTINGS", result.detail().targets().get(0).type());
        assertEquals(Optional.empty(), result.detail().targets().get(0).id());
        assertEquals(Optional.of("HairNew"), result.detail().targets().get(0).displayName());
        assertEquals(Optional.of("name"), result.detail().changes().get(0).property());
        assertEquals(Optional.of("HairOld"), result.detail().changes().get(0).before());
        assertEquals(Optional.of("HairNew"), result.detail().changes().get(0).after());

        // 2) CPhysicsPreset edit
        final StaticSelector presetEditSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS);
        final StaticSelector presetBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_BEFORE_ALIAS);
        final StaticSelector presetAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_AFTER_ALIAS);
        final StaticSelector modelGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_MODEL_GROUP_ALIAS);
        final StaticSelector inputGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_INPUT_GROUP_ALIAS);
        final StaticSelector outputGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_OUTPUT_GROUP_ALIAS);

        final Class<?> presetType = defineSimpleBean(
                loader,
                modelGroupSel.ownerInternalName(),
                Map.of(
                        modelGroupSel.memberName(), "Ljava/util/ArrayList;",
                        inputGroupSel.memberName(), "Ljava/util/ArrayList;",
                        outputGroupSel.memberName(), "Ljava/util/ArrayList;"));
        final Object beforePreset = instantiateBean(
                presetType,
                Map.of(
                        modelGroupSel.memberName(), new ArrayList<>(List.of("m1")),
                        inputGroupSel.memberName(), new ArrayList<>(List.of("i1", "i2")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("o1"))));
        final Object afterPreset = instantiateBean(
                presetType,
                Map.of(
                        modelGroupSel.memberName(), new ArrayList<>(List.of("m1", "m2")),
                        inputGroupSel.memberName(), new ArrayList<>(List.of("i1", "i2", "i3")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("o1", "o2"))));

        final Class<?> presetEditClass = defineUndoEditWithFields(
                loader, presetEditSel.ownerInternalName(), "Change Preset", List.of(presetBeforeSel, presetAfterSel));
        final Object presetEdit = presetEditClass.getDeclaredConstructor().newInstance();
        setField(presetEdit, presetBeforeSel.memberName(), beforePreset);
        setField(presetEdit, presetAfterSel.memberName(), afterPreset);

        final SwingUndoDecoderRegistry.SwingDecodeResult presetResult = registry.decode(resolver, presetEdit);
        assertTrue(presetResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, presetResult.detail().detailLevel());
        assertEquals("PHYSICS_PRESET", presetResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_SUMMARY", "1", "2", "1")),
                presetResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_SUMMARY", "2", "3", "2")),
                presetResult.detail().changes().get(0).after());

        // 3) Same group counts with a renamed input-group entry -> FULL through an element-wise
        //    group change instead of an identical PHYSICS_PRESET_SUMMARY before/after pair
        final Object renamedPreset = instantiateBean(
                presetType,
                Map.of(
                        modelGroupSel.memberName(), new ArrayList<>(List.of("m1")),
                        inputGroupSel.memberName(), new ArrayList<>(List.of("i1", "i2-renamed")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("o1"))));
        final Object renamedPresetEdit =
                presetEditClass.getDeclaredConstructor().newInstance();
        setField(renamedPresetEdit, presetBeforeSel.memberName(), beforePreset);
        setField(renamedPresetEdit, presetAfterSel.memberName(), renamedPreset);

        final SwingUndoDecoderRegistry.SwingDecodeResult renamedPresetResult =
                registry.decode(resolver, renamedPresetEdit);
        assertEquals(
                HistoryAction.DetailLevel.FULL, renamedPresetResult.detail().detailLevel());
        assertEquals(1, renamedPresetResult.detail().changes().size());
        assertEquals(
                Optional.of("physicsPreset"),
                renamedPresetResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_GROUP_ITEM", "INPUT", "2", "i2")),
                renamedPresetResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_GROUP_ITEM", "INPUT", "2", "i2-renamed")),
                renamedPresetResult.detail().changes().get(0).after());

        // 4) Group reorder with identical counts -> FULL reporting both moved positions
        final Object reorderedPreset = instantiateBean(
                presetType,
                Map.of(
                        modelGroupSel.memberName(), new ArrayList<>(List.of("m1")),
                        inputGroupSel.memberName(), new ArrayList<>(List.of("i2", "i1")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("o1"))));
        final Object reorderedPresetEdit =
                presetEditClass.getDeclaredConstructor().newInstance();
        setField(reorderedPresetEdit, presetBeforeSel.memberName(), beforePreset);
        setField(reorderedPresetEdit, presetAfterSel.memberName(), reorderedPreset);

        final SwingUndoDecoderRegistry.SwingDecodeResult reorderedPresetResult =
                registry.decode(resolver, reorderedPresetEdit);
        assertEquals(
                HistoryAction.DetailLevel.FULL, reorderedPresetResult.detail().detailLevel());
        assertEquals(2, reorderedPresetResult.detail().changes().size());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_GROUP_ITEM", "INPUT", "1", "i1")),
                reorderedPresetResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_PRESET_GROUP_ITEM", "INPUT", "1", "i2")),
                reorderedPresetResult.detail().changes().get(0).after());

        // 5) Identical group lists decode as PARTIAL instead of a FULL row with equal before/after
        final Object unchangedPreset = instantiateBean(
                presetType,
                Map.of(
                        modelGroupSel.memberName(), new ArrayList<>(List.of("m1")),
                        inputGroupSel.memberName(), new ArrayList<>(List.of("i1", "i2")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("o1"))));
        final Object unchangedPresetEdit =
                presetEditClass.getDeclaredConstructor().newInstance();
        setField(unchangedPresetEdit, presetBeforeSel.memberName(), beforePreset);
        setField(unchangedPresetEdit, presetAfterSel.memberName(), unchangedPreset);

        final SwingUndoDecoderRegistry.SwingDecodeResult unchangedPresetResult =
                registry.decode(resolver, unchangedPresetEdit);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                unchangedPresetResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.physics.preset-partial"),
                unchangedPresetResult.detail().degradationCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.0.05", "5.2.00", "5.3.05"})
    void physicsSettingEditStructuredDiffAndPartialDegradationAcrossRotatedReleases(final String version)
            throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(version, loader).orElseThrow();

        final StaticSelector settingsClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS);
        final StaticSelector guidFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS);
        final StaticSelector beforeFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS);
        final StaticSelector afterFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS);
        final StaticSelector sourceSetFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS);
        final StaticSelector getByGuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SOURCE_SET_GET_BY_GUID_ALIAS);

        final StaticSelector nameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);
        final StaticSelector enableSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_ENABLE_ALIAS);
        final StaticSelector inputsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_INPUTS_ALIAS);
        final StaticSelector outputsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_OUTPUTS_ALIAS);
        final StaticSelector verticesSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_VERTICES_ALIAS);
        final StaticSelector totalAngleSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_TOTAL_ANGLE_ALIAS);
        final StaticSelector posMinSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MIN_ALIAS);
        final StaticSelector posDefSel = resolver.verifiedSelector(
                EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_DEFAULT_ALIAS);
        final StaticSelector posMaxSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MAX_ALIAS);
        final StaticSelector angMinSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MIN_ALIAS);
        final StaticSelector angDefSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_DEFAULT_ALIAS);
        final StaticSelector angMaxSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MAX_ALIAS);

        final Class<?> cArrayListType = defineSubclassBean(loader, "com/live2d/type/CArrayList", "java/util/ArrayList");
        final Class<?> guidType = defineToStringBean(loader, internalFromDescriptor(guidFieldSel.descriptor()), "G1");
        final Map<String, String> settingsGetters = new java.util.LinkedHashMap<>();
        settingsGetters.put(nameSel.memberName(), nameSel.descriptor());
        settingsGetters.put(enableSel.memberName(), enableSel.descriptor());
        settingsGetters.put(inputsSel.memberName(), inputsSel.descriptor());
        settingsGetters.put(outputsSel.memberName(), outputsSel.descriptor());
        settingsGetters.put(verticesSel.memberName(), verticesSel.descriptor());
        settingsGetters.put(totalAngleSel.memberName(), totalAngleSel.descriptor());
        settingsGetters.put(posMinSel.memberName(), posMinSel.descriptor());
        settingsGetters.put(posDefSel.memberName(), posDefSel.descriptor());
        settingsGetters.put(posMaxSel.memberName(), posMaxSel.descriptor());
        settingsGetters.put(angMinSel.memberName(), angMinSel.descriptor());
        settingsGetters.put(angDefSel.memberName(), angDefSel.descriptor());
        settingsGetters.put(angMaxSel.memberName(), angMaxSel.descriptor());
        final Class<?> settingsType =
                defineSubclassBeanWithGetters(loader, nameSel.ownerInternalName(), "java/lang/Object", settingsGetters);

        final Class<?> sourceSetType = defineSingleMethodBean(
                loader,
                getByGuidSel.ownerInternalName(),
                getByGuidSel.memberName(),
                getByGuidSel.descriptor(),
                "liveResult");

        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                settingsClassSel.ownerInternalName(),
                "Edit Physics Settings",
                List.of(guidFieldSel, beforeFieldSel, afterFieldSel, sourceSetFieldSel));

        @SuppressWarnings("unchecked")
        final java.util.function.IntFunction<Object> listOfSize = count -> {
            try {
                final java.util.List<Object> list = (java.util.List<Object>)
                        cArrayListType.getDeclaredConstructor().newInstance();
                for (int i = 0; i < count; i++) {
                    list.add("item-" + i);
                }
                return list;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        @SuppressWarnings("unchecked")
        final java.util.function.Function<List<String>, Object> cListOf = values -> {
            try {
                final java.util.List<Object> list = (java.util.List<Object>)
                        cArrayListType.getDeclaredConstructor().newInstance();
                list.addAll(values);
                return list;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        final java.util.function.Function<Object[], Object> makeSetting = args -> {
            try {
                final Map<String, Object> values = new java.util.LinkedHashMap<>();
                values.put(nameSel.memberName(), args[0]);
                values.put(enableSel.memberName(), args[1]);
                values.put(inputsSel.memberName(), listOfSize.apply((Integer) args[2]));
                values.put(outputsSel.memberName(), listOfSize.apply((Integer) args[3]));
                values.put(verticesSel.memberName(), listOfSize.apply((Integer) args[4]));
                values.put(totalAngleSel.memberName(), args[5]);
                values.put(posMinSel.memberName(), args[6]);
                values.put(posDefSel.memberName(), args[7]);
                values.put(posMaxSel.memberName(), args[8]);
                values.put(angMinSel.memberName(), args[9]);
                values.put(angDefSel.memberName(), args[10]);
                values.put(angMaxSel.memberName(), args[11]);
                return instantiateBean(settingsType, values);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        final Object guidVal = guidType.getDeclaredConstructor().newInstance();
        final Object baseBefore =
                makeSetting.apply(new Object[] {"Hair", true, 1, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});

        // 1) Pure rename -> FULL with single `name` change
        final Object renamedAfter = makeSetting.apply(
                new Object[] {"HairFront", true, 1, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object renameEdit = editClass.getDeclaredConstructor().newInstance();
        setField(renameEdit, guidFieldSel.memberName(), guidVal);
        setField(renameEdit, beforeFieldSel.memberName(), baseBefore);
        setField(renameEdit, afterFieldSel.memberName(), renamedAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult renameResult = registry.decode(resolver, renameEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, renameResult.detail().detailLevel());
        assertFalse(renameResult.lazyPostStatePending());
        assertEquals(
                Optional.of("HairFront"), renameResult.detail().targets().get(0).displayName());
        assertEquals(1, renameResult.detail().changes().size());
        assertEquals(Optional.of("name"), renameResult.detail().changes().get(0).property());
        assertEquals(Optional.of("Hair"), renameResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("HairFront"), renameResult.detail().changes().get(0).after());

        // 2) Same-name non-rename edits across all 7 structured properties
        final Object paramAfter =
                makeSetting.apply(new Object[] {"Hair", false, 2, 1, 4, 22.5f, -2.0f, 0.5f, 2.0f, -15.0f, 0.0f, 15.0f});
        final Object paramEdit = editClass.getDeclaredConstructor().newInstance();
        setField(paramEdit, guidFieldSel.memberName(), guidVal);
        setField(paramEdit, beforeFieldSel.memberName(), baseBefore);
        setField(paramEdit, afterFieldSel.memberName(), paramAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult paramResult = registry.decode(resolver, paramEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, paramResult.detail().detailLevel());
        assertFalse(paramResult.lazyPostStatePending());
        assertEquals(Optional.of("Hair"), paramResult.detail().targets().get(0).displayName());
        final List<HistoryChange> paramChanges = paramResult.detail().changes();
        assertEquals(7, paramChanges.size());
        assertEquals(Optional.of("physicsEnabled"), paramChanges.get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                paramChanges.get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                paramChanges.get(0).after());
        assertEquals(Optional.of("physicsInputs"), paramChanges.get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                paramChanges.get(1).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                paramChanges.get(1).after());
        assertEquals(Optional.of("physicsOutputs"), paramChanges.get(2).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                paramChanges.get(2).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                paramChanges.get(2).after());
        assertEquals(Optional.of("physicsVertices"), paramChanges.get(3).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")),
                paramChanges.get(3).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "4")),
                paramChanges.get(3).after());
        assertEquals(Optional.of("physicsTotalAngle"), paramChanges.get(4).property());
        assertEquals(Optional.of("15.0"), paramChanges.get(4).before());
        assertEquals(Optional.of("22.5"), paramChanges.get(4).after());
        assertEquals(
                Optional.of("physicsPositionNormalization"), paramChanges.get(5).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-1.0", "0.0", "1.0")),
                paramChanges.get(5).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-2.0", "0.5", "2.0")),
                paramChanges.get(5).after());
        assertEquals(
                Optional.of("physicsAngleNormalization"), paramChanges.get(6).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-10.0", "0.0", "10.0")),
                paramChanges.get(6).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-15.0", "0.0", "15.0")),
                paramChanges.get(6).after());

        // 3) Combined rename + parameter edit -> FULL with multiple changes
        final Object comboAfter = makeSetting.apply(
                new Object[] {"HairBack", false, 1, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object comboEdit = editClass.getDeclaredConstructor().newInstance();
        setField(comboEdit, guidFieldSel.memberName(), guidVal);
        setField(comboEdit, beforeFieldSel.memberName(), baseBefore);
        setField(comboEdit, afterFieldSel.memberName(), comboAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult comboResult = registry.decode(resolver, comboEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, comboResult.detail().detailLevel());
        assertEquals(2, comboResult.detail().changes().size());
        assertEquals(Optional.of("name"), comboResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of("physicsEnabled"),
                comboResult.detail().changes().get(1).property());

        // 4) Identical top-level fields (including -0.0f vs 0.0f and NaN) -> PARTIAL, no Hair -> Hair FULL
        final Object identicalAfter = makeSetting.apply(
                new Object[] {"Hair", true, 1, 2, 3, 15.0f, -1.0f, -0.0f, 1.0f, -10.0f, -0.0f, 10.0f});
        final Object identicalEdit = editClass.getDeclaredConstructor().newInstance();
        setField(identicalEdit, guidFieldSel.memberName(), guidVal);
        setField(identicalEdit, beforeFieldSel.memberName(), baseBefore);
        setField(identicalEdit, afterFieldSel.memberName(), identicalAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult identicalResult = registry.decode(resolver, identicalEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, identicalResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.physics.settings-partial"),
                identicalResult.detail().degradationCode());
        assertEquals(1, identicalResult.detail().changes().size());
        assertEquals(
                Optional.of("physicsSettings"),
                identicalResult.detail().changes().get(0).property());
        assertEquals(Optional.empty(), identicalResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), identicalResult.detail().changes().get(0).after());
        assertFalse(identicalResult.lazyPostStatePending());
        assertEquals(
                Optional.of("Hair"), identicalResult.detail().targets().get(0).displayName());

        final Object nanBefore = makeSetting.apply(
                new Object[] {"Hair", true, 1, 2, 3, Float.NaN, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object nanAfter = makeSetting.apply(
                new Object[] {"Hair", true, 1, 2, 3, Float.NaN, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object nanEdit = editClass.getDeclaredConstructor().newInstance();
        setField(nanEdit, guidFieldSel.memberName(), guidVal);
        setField(nanEdit, beforeFieldSel.memberName(), nanBefore);
        setField(nanEdit, afterFieldSel.memberName(), nanAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult nanResult = registry.decode(resolver, nanEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nanResult.detail().detailLevel());
        assertEquals(1, nanResult.detail().changes().size());
        assertEquals(
                Optional.of("physicsSettings"),
                nanResult.detail().changes().get(0).property());
        assertEquals(Optional.empty(), nanResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), nanResult.detail().changes().get(0).after());
        assertFalse(nanResult.lazyPostStatePending());

        // 5) Missing afterObj: the host pushes the edit before mutating the settings source, so the
        //    live target still holds this edit's pre-state. Both contexts must defer the post-state
        //    and keep the entry re-decodable instead of projecting an identical before/after.
        final Object sourceSet = sourceSetType.getDeclaredConstructor().newInstance();
        setField(sourceSet, "liveResult", paramAfter);
        final Object lazyEdit = editClass.getDeclaredConstructor().newInstance();
        setField(lazyEdit, guidFieldSel.memberName(), guidVal);
        setField(lazyEdit, beforeFieldSel.memberName(), baseBefore);
        setField(lazyEdit, sourceSetFieldSel.memberName(), sourceSet);

        for (final SwingUndoDecoderRegistry.SwingUndoDecodeContext context : List.of(
                SwingUndoDecoderRegistry.SwingUndoDecodeContext.SNAPSHOT_PROJECTION,
                SwingUndoDecoderRegistry.SwingUndoDecodeContext.ADD_EDIT_TIP)) {
            final SwingUndoDecoderRegistry.SwingDecodeResult lazyResult = registry.decode(resolver, lazyEdit, context);
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    lazyResult.detail().detailLevel(),
                    context + " must not diff a live target that still holds the pre-state");
            assertEquals(
                    Optional.of("history.swing.physics.settings-partial"),
                    lazyResult.detail().degradationCode());
            assertTrue(lazyResult.lazyPostStatePending(), context + " must defer the host post-state field");
            assertEquals(
                    Optional.of("Hair"), lazyResult.detail().changes().get(0).before());
            assertEquals(Optional.empty(), lazyResult.detail().changes().get(0).after());
        }

        // 6) Same-size in-place input rename -> FULL with an indexed element change
        final Object elementBefore =
                makeSetting.apply(new Object[] {"Hair", true, 2, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object elementAfter =
                makeSetting.apply(new Object[] {"Hair", true, 2, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        setField(elementBefore, "f_" + inputsSel.memberName(), cListOf.apply(List.of("hair-a", "hair-b")));
        setField(elementAfter, "f_" + inputsSel.memberName(), cListOf.apply(List.of("hair-a", "hair-c")));
        final Object elementEdit = editClass.getDeclaredConstructor().newInstance();
        setField(elementEdit, guidFieldSel.memberName(), guidVal);
        setField(elementEdit, beforeFieldSel.memberName(), elementBefore);
        setField(elementEdit, afterFieldSel.memberName(), elementAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult elementResult = registry.decode(resolver, elementEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, elementResult.detail().detailLevel());
        assertEquals(1, elementResult.detail().changes().size());
        assertEquals(
                Optional.of("physicsInputs"),
                elementResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "2", "hair-b")),
                elementResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "2", "hair-c")),
                elementResult.detail().changes().get(0).after());

        // 7) Reordered vertices with unchanged size -> FULL reporting both moved positions
        final Object orderBefore =
                makeSetting.apply(new Object[] {"Hair", true, 1, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        final Object orderAfter =
                makeSetting.apply(new Object[] {"Hair", true, 1, 2, 3, 15.0f, -1.0f, 0.0f, 1.0f, -10.0f, 0.0f, 10.0f});
        setField(orderBefore, "f_" + verticesSel.memberName(), cListOf.apply(List.of("v-0", "v-1", "v-2")));
        setField(orderAfter, "f_" + verticesSel.memberName(), cListOf.apply(List.of("v-2", "v-1", "v-0")));
        final Object orderEdit = editClass.getDeclaredConstructor().newInstance();
        setField(orderEdit, guidFieldSel.memberName(), guidVal);
        setField(orderEdit, beforeFieldSel.memberName(), orderBefore);
        setField(orderEdit, afterFieldSel.memberName(), orderAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult orderResult = registry.decode(resolver, orderEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, orderResult.detail().detailLevel());
        assertEquals(2, orderResult.detail().changes().size());
        assertEquals(
                Optional.of("physicsVertices"),
                orderResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "1", "v-0")),
                orderResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "1", "v-2")),
                orderResult.detail().changes().get(0).after());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "3", "v-2")),
                orderResult.detail().changes().get(1).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", "3", "v-0")),
                orderResult.detail().changes().get(1).after());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.1.00", "5.1.02", "5.2.00", "5.3.05"})
    void templateTier2DecoderWorksAcrossAllRotatedClassMappings(final String version) throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(version, loader).orElseThrow();

        final StaticSelector editSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS);
        final StaticSelector beforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS);
        final StaticSelector afterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS);
        final StaticSelector m00Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M00_ALIAS);
        final StaticSelector m01Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M01_ALIAS);
        final StaticSelector m02Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M02_ALIAS);
        final StaticSelector m10Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M10_ALIAS);
        final StaticSelector m11Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M11_ALIAS);
        final StaticSelector m12Sel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M12_ALIAS);

        final Class<?> affineType = defineFloatGettersBean(
                loader,
                m00Sel.ownerInternalName(),
                List.of(
                        m00Sel.memberName(),
                        m01Sel.memberName(),
                        m02Sel.memberName(),
                        m10Sel.memberName(),
                        m11Sel.memberName(),
                        m12Sel.memberName()));
        final Object beforeAffine = instantiateFloatBean(
                affineType,
                Map.of(
                        m00Sel.memberName(), 1.0f,
                        m01Sel.memberName(), 0.0f,
                        m02Sel.memberName(), 0.0f,
                        m10Sel.memberName(), 0.0f,
                        m11Sel.memberName(), 1.0f,
                        m12Sel.memberName(), 0.0f));
        final Object afterAffine = instantiateFloatBean(
                affineType,
                Map.of(
                        m00Sel.memberName(), 1.25f,
                        m01Sel.memberName(), 0.0f,
                        m02Sel.memberName(), 10.0f,
                        m10Sel.memberName(), 0.0f,
                        m11Sel.memberName(), 1.25f,
                        m12Sel.memberName(), -5.5f));

        final Class<?> editClass = defineUndoEditWithFields(
                loader, editSel.ownerInternalName(), "Transform Template", List.of(beforeSel, afterSel));
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, beforeSel.memberName(), beforeAffine);
        setField(edit, afterSel.memberName(), afterAffine);

        final SwingUndoDecoderRegistry.SwingDecodeResult result = registry.decode(resolver, edit);
        assertTrue(result.tier2());
        assertEquals("SWING.TEMPLATE", result.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, result.detail().detailLevel());
        assertEquals("TEMPLATE_TRANSFORM", result.detail().targets().get(0).type());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                result.detail().changes().get(0).before());
        assertEquals(
                Optional.of("[1.25,0.0,10.0;0.0,1.25,-5.5]"),
                result.detail().changes().get(0).after());
    }

    @Test
    void sceneBlendingAtlasMovieAndCompoundDecodersProduceStructuredPayloads() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) Scene Blending
        final StaticSelector sbEditSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS);
        final StaticSelector sbTargetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS);
        final StaticSelector sbBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS);
        final StaticSelector sbAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS);
        final StaticSelector sbGuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS);
        final StaticSelector sbPlaylistsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS);
        final StaticSelector sbGroupsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS);

        final String sbGuidRet = returnDescriptor(sbGuidSel.descriptor());
        final String sbListRet = returnDescriptor(sbPlaylistsSel.descriptor());
        final Class<?> sbGuidType =
                defineThrowingToStringHostGuidSubclass(loader, resolver, internalFromDescriptor(sbGuidRet));
        final Class<?> sbListType = defineArrayListSubclass(loader, internalFromDescriptor(sbListRet));
        final Class<?> sbType = defineSimpleBean(
                loader,
                sbGuidSel.ownerInternalName(),
                Map.of(
                        sbGuidSel.memberName(), sbGuidRet,
                        sbPlaylistsSel.memberName(), sbListRet,
                        sbGroupsSel.memberName(), sbListRet));
        final Class<?> sbEditClass = defineUndoEditWithFields(
                loader,
                sbEditSel.ownerInternalName(),
                "Edit Scene Blending",
                List.of(sbTargetSel, sbBeforeSel, sbAfterSel));
        final Object sbEdit = sbEditClass.getDeclaredConstructor().newInstance();
        final Object sbGuid = instantiateHostGuid(sbGuidType, resolver, "SceneGuid_1");
        final List<Object> plBefore = instantiateList(sbListType, 1);
        final List<Object> plAfter = instantiateList(sbListType, 2);
        final List<Object> grpBefore = instantiateList(sbListType, 3);
        final List<Object> grpAfter = instantiateList(sbListType, 4);
        setField(
                sbEdit,
                sbTargetSel.memberName(),
                instantiateBean(
                        sbType,
                        Map.of(
                                sbGuidSel.memberName(), sbGuid,
                                sbPlaylistsSel.memberName(), plAfter,
                                sbGroupsSel.memberName(), grpAfter)));
        setField(
                sbEdit,
                sbBeforeSel.memberName(),
                instantiateBean(
                        sbType,
                        Map.of(
                                sbGuidSel.memberName(), sbGuid,
                                sbPlaylistsSel.memberName(), plBefore,
                                sbGroupsSel.memberName(), grpBefore)));
        setField(
                sbEdit,
                sbAfterSel.memberName(),
                instantiateBean(
                        sbType,
                        Map.of(
                                sbGuidSel.memberName(), sbGuid,
                                sbPlaylistsSel.memberName(), plAfter,
                                sbGroupsSel.memberName(), grpAfter)));

        final SwingUndoDecoderRegistry.SwingDecodeResult sbResult = registry.decode(resolver, sbEdit);
        assertTrue(sbResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, sbResult.detail().detailLevel());
        assertEquals(
                "SCENE_BLENDING_SETTINGS", sbResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("SceneGuid_1"), sbResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SCENE_BLENDING_SETTINGS_SUMMARY", "1", "3")),
                sbResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SCENE_BLENDING_SETTINGS_SUMMARY", "2", "4")),
                sbResult.detail().changes().get(0).after());

        // 2) Atlas Editor (Resize Canvas)
        final StaticSelector atlasResizeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_CLASS_ALIAS);
        final StaticSelector bwSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS);
        final StaticSelector bhSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS);
        final StaticSelector awSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS);
        final StaticSelector ahSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS);

        final Class<?> atlasResizeClass = defineUndoEditWithFields(
                loader,
                atlasResizeSel.ownerInternalName(),
                "Resize Texture Atlas",
                List.of(bwSel, bhSel, awSel, ahSel));
        final Object atlasResizeEdit = atlasResizeClass.getDeclaredConstructor().newInstance();
        setField(atlasResizeEdit, bwSel.memberName(), 2048);
        setField(atlasResizeEdit, bhSel.memberName(), 2048);
        setField(atlasResizeEdit, awSel.memberName(), 4096);
        setField(atlasResizeEdit, ahSel.memberName(), 4096);

        final SwingUndoDecoderRegistry.SwingDecodeResult atlasResult = registry.decode(resolver, atlasResizeEdit);
        assertTrue(atlasResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, atlasResult.detail().detailLevel());
        assertEquals("ATLAS_CANVAS", atlasResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("2048x2048"), atlasResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("4096x4096"), atlasResult.detail().changes().get(0).after());

        // 3) Movie Timeline Track (Bounds Edit)
        final StaticSelector movieBoundsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS);
        final StaticSelector movieTrackFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS);
        final StaticSelector beforeStartSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS);
        final StaticSelector beforeOffsetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS);
        final StaticSelector beforeDurSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS);
        final StaticSelector afterStartSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS);
        final StaticSelector afterOffsetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS);
        final StaticSelector afterDurSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS);
        final StaticSelector movieTrackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final StaticSelector movieTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);

        final String trackIdRet = returnDescriptor(movieTrackIdSel.descriptor());
        final Class<?> trackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(trackIdRet));
        final Class<?> movieTrackType = defineSimpleBean(
                loader,
                movieTrackNameSel.ownerInternalName(),
                Map.of(movieTrackNameSel.memberName(), "Ljava/lang/String;", movieTrackIdSel.memberName(), trackIdRet));
        final Class<?> movieBoundsClass = defineUndoEditWithFields(
                loader,
                movieBoundsSel.ownerInternalName(),
                "Trim Track Bounds",
                List.of(
                        movieTrackFieldSel,
                        beforeStartSel,
                        beforeOffsetSel,
                        beforeDurSel,
                        afterStartSel,
                        afterOffsetSel,
                        afterDurSel));
        final Object movieEdit = movieBoundsClass.getDeclaredConstructor().newInstance();
        setField(
                movieEdit,
                movieTrackFieldSel.memberName(),
                instantiateBean(
                        movieTrackType,
                        Map.of(
                                movieTrackNameSel.memberName(),
                                "BGM Track",
                                movieTrackIdSel.memberName(),
                                instantiateHostId(trackIdType, resolver, "Track_7"))));
        setField(movieEdit, beforeStartSel.memberName(), 0);
        setField(movieEdit, beforeOffsetSel.memberName(), 0);
        setField(movieEdit, beforeDurSel.memberName(), 120);
        setField(movieEdit, afterStartSel.memberName(), 10);
        setField(movieEdit, afterOffsetSel.memberName(), 5);
        setField(movieEdit, afterDurSel.memberName(), 100);
        ((javax.swing.undo.UndoableEdit) movieEdit).undo();

        final SwingUndoDecoderRegistry.SwingDecodeResult movieResult = registry.decode(resolver, movieEdit);
        assertTrue(movieResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, movieResult.detail().detailLevel());
        assertEquals("MOVIE_TRACK", movieResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Track_7"), movieResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("BGM Track"), movieResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "0", "0", "120")),
                movieResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "10", "5", "100")),
                movieResult.detail().changes().get(0).after());

        // 4) Compound Edit traversal (jp/noids/ui/l/a) containing sbEdit + atlasResizeEdit + movieEdit
        final StaticSelector compoundSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS);
        final StaticSelector compoundEditsFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS);
        final Class<?> compoundClass = defineUndoEditWithFields(
                loader, compoundSel.ownerInternalName(), "Batch Sub-Editor Edit", List.of(compoundEditsFieldSel));
        final Object compound = compoundClass.getDeclaredConstructor().newInstance();
        final ArrayList<Object> children = new ArrayList<>();
        children.add(sbEdit);
        children.add(atlasResizeEdit);
        children.add(movieEdit);
        setField(compound, compoundEditsFieldSel.memberName(), children);

        final SwingUndoDecoderRegistry.SwingDecodeResult compoundResult = registry.decode(resolver, compound);
        assertTrue(compoundResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, compoundResult.detail().detailLevel());
        assertTrue(compoundResult.detail().group().isPresent());
        assertEquals(3, compoundResult.detail().group().orElseThrow().observedChildCount());
        assertEquals(3, compoundResult.detail().group().orElseThrow().children().size());
        assertFalse(compoundResult.detail().group().orElseThrow().truncated());
        for (final HistoryEntryDetail child :
                compoundResult.detail().group().orElseThrow().children()) {
            assertEquals(HistoryAction.DetailLevel.FULL, child.detailLevel());
        }
    }

    @Test
    void allSixNewTier2DecodersProduceStructuredFullAndPartialPayloads() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) SwingMovieEditorUndoDecoder: Group Reorder (FULL + PARTIAL when indices are null/unpopulated? int is
        // primitive, so test Text Track for FULL & PARTIAL)
        final StaticSelector textTrackClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.class");
        final StaticSelector textTrackTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.track");
        final StaticSelector textTrackBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.before");
        final StaticSelector textTrackAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.after");
        final StaticSelector movieEditorTrackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final StaticSelector movieEditorTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);
        final String movieEditorTrackIdRet = returnDescriptor(movieEditorTrackIdSel.descriptor());
        final Class<?> movieEditorTrackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(movieEditorTrackIdRet));
        final String movieEditorTrackBaseInternal = movieEditorTrackNameSel.ownerInternalName();
        if (!loader.hasDefined(movieEditorTrackBaseInternal)) {
            defineThrowingToStringBeanWithGetters(
                    loader,
                    movieEditorTrackBaseInternal,
                    Map.of(
                            movieEditorTrackNameSel.memberName(),
                            "Ljava/lang/String;",
                            movieEditorTrackIdSel.memberName(),
                            movieEditorTrackIdRet));
        }
        final Class<?> movieEditorTrackType = defineSubclassBean(
                loader, internalFromDescriptor(textTrackTargetSel.descriptor()), movieEditorTrackBaseInternal);
        final StaticSelector textLayerTextSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.text");
        final StaticSelector textLayerFontSizeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.font-size");
        final StaticSelector textLayerStrokeWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.stroke-width");
        final StaticSelector textLayerTextAlignSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.text-align");
        final StaticSelector textLayerVerticalSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.vertical-line");
        final StaticSelector textLayerDrawColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.draw-color");
        final StaticSelector textLayerFillColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.fill-color");
        final StaticSelector ldColorRedSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector ldColorGreenSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector ldColorBlueSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector ldColorAlphaSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");
        final Class<?> ldColorType = loader.hasDefined(ldColorRedSel.ownerInternalName())
                ? loadDefinedClass(loader, ldColorRedSel.ownerInternalName())
                : defineThrowingToStringBeanWithTypedGetters(
                        loader,
                        ldColorRedSel.ownerInternalName(),
                        Map.of(
                                ldColorRedSel.memberName(), "F",
                                ldColorGreenSel.memberName(), "F",
                                ldColorBlueSel.memberName(), "F",
                                ldColorAlphaSel.memberName(), "F"));
        final Class<?> textLayerType = defineThrowingToStringBeanWithTypedGetters(
                loader,
                internalFromDescriptor(textTrackBeforeSel.descriptor()),
                Map.of(
                        textLayerTextSel.memberName(), returnDescriptor(textLayerTextSel.descriptor()),
                        textLayerFontSizeSel.memberName(), returnDescriptor(textLayerFontSizeSel.descriptor()),
                        textLayerStrokeWidthSel.memberName(), returnDescriptor(textLayerStrokeWidthSel.descriptor()),
                        textLayerTextAlignSel.memberName(), returnDescriptor(textLayerTextAlignSel.descriptor()),
                        textLayerVerticalSel.memberName(), returnDescriptor(textLayerVerticalSel.descriptor()),
                        textLayerDrawColorSel.memberName(), returnDescriptor(textLayerDrawColorSel.descriptor()),
                        textLayerFillColorSel.memberName(), returnDescriptor(textLayerFillColorSel.descriptor())));
        final Class<?> textTrackEditClass = defineUndoEditWithFields(
                loader,
                textTrackClassSel.ownerInternalName(),
                "Raw Japanese Text Edit",
                List.of(textTrackTargetSel, textTrackBeforeSel, textTrackAfterSel));
        final Object textTrackFull = textTrackEditClass.getDeclaredConstructor().newInstance();
        final Object movieEditorTrack =
                movieEditorTrackType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(movieEditorTrack, "f_" + movieEditorTrackNameSel.memberName(), "Title Track");
        setDeclaredFieldInHierarchy(
                movieEditorTrack,
                "f_" + movieEditorTrackIdSel.memberName(),
                instantiateHostId(movieEditorTrackIdType, resolver, "EditorTrack_9"));
        final Object fillColor = ldColorType.getDeclaredConstructor().newInstance();
        setField(fillColor, "f_" + ldColorRedSel.memberName(), 1.0f);
        setField(fillColor, "f_" + ldColorGreenSel.memberName(), 1.0f);
        setField(fillColor, "f_" + ldColorBlueSel.memberName(), 1.0f);
        setField(fillColor, "f_" + ldColorAlphaSel.memberName(), 1.0f);
        final Object drawColor = ldColorType.getDeclaredConstructor().newInstance();
        setField(drawColor, "f_" + ldColorRedSel.memberName(), 0.0f);
        setField(drawColor, "f_" + ldColorGreenSel.memberName(), 0.0f);
        setField(drawColor, "f_" + ldColorBlueSel.memberName(), 0.0f);
        setField(drawColor, "f_" + ldColorAlphaSel.memberName(), 1.0f);
        final Object beforeTextLayer = textLayerType.getDeclaredConstructor().newInstance();
        setField(beforeTextLayer, "f_" + textLayerTextSel.memberName(), "Hello");
        setField(beforeTextLayer, "f_" + textLayerFontSizeSel.memberName(), 24.0f);
        setField(beforeTextLayer, "f_" + textLayerStrokeWidthSel.memberName(), 2.0f);
        setField(beforeTextLayer, "f_" + textLayerTextAlignSel.memberName(), 1);
        setField(beforeTextLayer, "f_" + textLayerVerticalSel.memberName(), false);
        setField(beforeTextLayer, "f_" + textLayerFillColorSel.memberName(), fillColor);
        setField(beforeTextLayer, "f_" + textLayerDrawColorSel.memberName(), drawColor);
        final Object afterTextLayer = textLayerType.getDeclaredConstructor().newInstance();
        setField(afterTextLayer, "f_" + textLayerTextSel.memberName(), "World");
        setField(afterTextLayer, "f_" + textLayerFontSizeSel.memberName(), 32.0f);
        setField(afterTextLayer, "f_" + textLayerStrokeWidthSel.memberName(), 0.0f);
        setField(afterTextLayer, "f_" + textLayerTextAlignSel.memberName(), 2);
        setField(afterTextLayer, "f_" + textLayerVerticalSel.memberName(), true);
        setField(textTrackFull, textTrackTargetSel.memberName(), movieEditorTrack);
        setField(textTrackFull, textTrackBeforeSel.memberName(), beforeTextLayer);
        setField(textTrackFull, textTrackAfterSel.memberName(), afterTextLayer);
        final SwingUndoDecoderRegistry.SwingDecodeResult movieFull = registry.decode(resolver, textTrackFull);
        assertTrue(movieFull.tier2());
        assertEquals("SWING.MOVIE_EDITOR", movieFull.domain());
        assertEquals("SWING.MOVIE_EDITOR", movieFull.label());
        assertEquals(HistoryAction.DetailLevel.FULL, movieFull.detail().detailLevel());
        assertFalse(movieFull.lazyPostStatePending());
        assertEquals("MOVIE_TRACK", movieFull.detail().targets().get(0).type());
        assertEquals(
                Optional.of("EditorTrack_9"),
                movieFull.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Title Track"), movieFull.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("textLayer"), movieFull.detail().changes().get(0).property());
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "TEXT_LAYER_SUMMARY",
                        "Hello",
                        "24.0",
                        "2.0",
                        "1",
                        HistoryVocabulary.encodeBoolean(false),
                        "rgba(1.0,1.0,1.0,1.0)",
                        "rgba(0.0,0.0,0.0,1.0)")),
                movieFull.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "TEXT_LAYER_SUMMARY",
                        "World",
                        "32.0",
                        "0.0",
                        "2",
                        HistoryVocabulary.encodeBoolean(true),
                        unknown,
                        unknown)),
                movieFull.detail().changes().get(0).after());

        final Object textTrackPartial =
                textTrackEditClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult moviePartial = registry.decode(resolver, textTrackPartial);
        assertTrue(moviePartial.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, moviePartial.detail().detailLevel());
        assertFalse(moviePartial.lazyPostStatePending());
        assertEquals(
                Optional.of("textLayer"), moviePartial.detail().changes().get(0).property());
        assertEquals(Optional.empty(), moviePartial.detail().changes().get(0).before());
        assertEquals(Optional.empty(), moviePartial.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.movie-editor.text-partial"),
                moviePartial.detail().degradationCode());

        // 2) SwingMorphEditorUndoDecoder: Texture Create (FULL) & Texture Membership (PARTIAL on null)
        final StaticSelector morphReorderClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.class");
        final StaticSelector morphReorderTexSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.texture");
        final StaticSelector morphReorderBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.before-index");
        final StaticSelector morphReorderAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.after-index");
        final Class<?> morphReorderClass = defineUndoEditWithFields(
                loader,
                morphReorderClassSel.ownerInternalName(),
                "Raw Morph Reorder",
                List.of(morphReorderTexSel, morphReorderBeforeSel, morphReorderAfterSel));
        final Object morphEdit = morphReorderClass.getDeclaredConstructor().newInstance();
        setField(morphEdit, morphReorderBeforeSel.memberName(), 0);
        setField(morphEdit, morphReorderAfterSel.memberName(), 2);
        final SwingUndoDecoderRegistry.SwingDecodeResult morphResult = registry.decode(resolver, morphEdit);
        assertTrue(morphResult.tier2());
        assertEquals("SWING.MORPH_EDITOR", morphResult.domain());
        assertEquals("SWING.MORPH_EDITOR", morphResult.label());
        assertEquals(HistoryAction.DetailLevel.FULL, morphResult.detail().detailLevel());
        assertEquals("MORPH_TEXTURE", morphResult.detail().targets().get(0).type());
        assertEquals(Optional.of("0"), morphResult.detail().changes().get(0).before());
        assertEquals(Optional.of("2"), morphResult.detail().changes().get(0).after());

        // 3) SwingDesignLayerUndoDecoder: Layer State Change (FULL + PARTIAL on null)
        final StaticSelector dlClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.class");
        final StaticSelector dlTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.target");
        final StaticSelector dlBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.before");
        final StaticSelector dlAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.after");
        final Class<?> dlStateType =
                defineToStringBean(loader, internalFromDescriptor(dlBeforeSel.descriptor()), "LayerState");
        final Class<?> dlClass = defineUndoEditWithFields(
                loader,
                dlClassSel.ownerInternalName(),
                "Raw Design Layer Edit",
                List.of(dlTargetSel, dlBeforeSel, dlAfterSel));
        final Object dlFull = dlClass.getDeclaredConstructor().newInstance();
        setField(
                dlFull,
                dlBeforeSel.memberName(),
                dlStateType.getDeclaredConstructor().newInstance());
        setField(
                dlFull,
                dlAfterSel.memberName(),
                dlStateType.getDeclaredConstructor().newInstance());
        final SwingUndoDecoderRegistry.SwingDecodeResult dlFullResult = registry.decode(resolver, dlFull);
        assertTrue(dlFullResult.tier2());
        assertEquals("SWING.DESIGN_LAYER", dlFullResult.domain());
        // Non-scalar design layer state object must not leak Object.toString()
        assertEquals(HistoryAction.DetailLevel.PARTIAL, dlFullResult.detail().detailLevel());
        assertEquals("DESIGN_LAYER", dlFullResult.detail().targets().get(0).type());

        final Object dlPartial = dlClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult dlPartialResult = registry.decode(resolver, dlPartial);
        assertTrue(dlPartialResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, dlPartialResult.detail().detailLevel());

        // 4) SwingAnimeUndoDecoder: Scene Fade-In / Fade-Out (FULL)
        final StaticSelector animeSceneClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class");
        final StaticSelector animeSceneTargetSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.scene");
        final StaticSelector animeBeforeFadeInSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-in-msec");
        final StaticSelector animeBeforeFadeOutSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-out-msec");
        final StaticSelector animeAfterFadeInSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-in-msec");
        final StaticSelector animeAfterFadeOutSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-out-msec");
        final Class<?> animeSceneClass = defineUndoEditWithFields(
                loader,
                animeSceneClassSel.ownerInternalName(),
                "Raw Anime Scene Fade",
                List.of(
                        animeSceneTargetSel,
                        animeBeforeFadeInSel,
                        animeBeforeFadeOutSel,
                        animeAfterFadeInSel,
                        animeAfterFadeOutSel));
        final Object animeEdit = animeSceneClass.getDeclaredConstructor().newInstance();
        setField(animeEdit, animeBeforeFadeInSel.memberName(), 0);
        setField(animeEdit, animeBeforeFadeOutSel.memberName(), 60);
        setField(animeEdit, animeAfterFadeInSel.memberName(), 10);
        setField(animeEdit, animeAfterFadeOutSel.memberName(), 120);
        final SwingUndoDecoderRegistry.SwingDecodeResult animeResult = registry.decode(resolver, animeEdit);
        assertTrue(animeResult.tier2());
        assertEquals("SWING.ANIME", animeResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, animeResult.detail().detailLevel());
        assertEquals("ANIME_SCENE", animeResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("sceneFade"), animeResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "0", "60")),
                animeResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "10", "120")),
                animeResult.detail().changes().get(0).after());

        // 5) SwingUiCoreUndoDecoder: Table Cell Edit (FULL + PARTIAL on null)
        final StaticSelector cellClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class");
        final StaticSelector cellRowSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row");
        final StaticSelector cellColSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column");
        final StaticSelector cellBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before");
        final StaticSelector cellAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after");
        final Class<?> cellClass = defineUndoEditWithFields(
                loader,
                cellClassSel.ownerInternalName(),
                "Raw Table Cell",
                List.of(cellRowSel, cellColSel, cellBeforeSel, cellAfterSel));
        final Object cellFull = cellClass.getDeclaredConstructor().newInstance();
        setField(cellFull, cellRowSel.memberName(), 3);
        setField(cellFull, cellColSel.memberName(), 1);
        setField(cellFull, cellBeforeSel.memberName(), "OldVal");
        setField(cellFull, cellAfterSel.memberName(), "NewVal");
        final SwingUndoDecoderRegistry.SwingDecodeResult cellResult = registry.decode(resolver, cellFull);
        assertTrue(cellResult.tier2());
        assertEquals("SWING.SWING_UI", cellResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, cellResult.detail().detailLevel());
        assertEquals("SWING_TABLE_CELL", cellResult.detail().targets().get(0).type());
        assertEquals(Optional.of("3:1"), cellResult.detail().targets().get(0).id());
        assertEquals(Optional.of("OldVal"), cellResult.detail().changes().get(0).before());
        assertEquals(Optional.of("NewVal"), cellResult.detail().changes().get(0).after());

        final Object cellPartial = cellClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult cellPartialResult = registry.decode(resolver, cellPartial);
        assertTrue(cellPartialResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, cellPartialResult.detail().detailLevel());
        assertTrue(cellPartialResult.lazyPostStatePending());

        final String unsetToken = HistoryVocabulary.encodeValueToken("UNSET");
        final Object cellUndoneNullAfter = cellClass.getDeclaredConstructor().newInstance();
        setField(cellUndoneNullAfter, cellRowSel.memberName(), 3);
        setField(cellUndoneNullAfter, cellColSel.memberName(), 1);
        setField(cellUndoneNullAfter, cellBeforeSel.memberName(), "OldVal");
        setField(cellUndoneNullAfter, cellAfterSel.memberName(), null);
        ((AbstractUndoableEdit) cellUndoneNullAfter).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult cellUndoneResult =
                registry.decode(resolver, cellUndoneNullAfter);
        assertTrue(cellUndoneResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, cellUndoneResult.detail().detailLevel());
        assertFalse(cellUndoneResult.lazyPostStatePending());
        assertEquals(
                Optional.of("OldVal"),
                cellUndoneResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unsetToken),
                cellUndoneResult.detail().changes().get(0).after());

        final Object cellBlankBefore = cellClass.getDeclaredConstructor().newInstance();
        setField(cellBlankBefore, cellRowSel.memberName(), 3);
        setField(cellBlankBefore, cellColSel.memberName(), 1);
        setField(cellBlankBefore, cellBeforeSel.memberName(), "");
        setField(cellBlankBefore, cellAfterSel.memberName(), "NewVal");
        final SwingUndoDecoderRegistry.SwingDecodeResult cellBlankBeforeResult =
                registry.decode(resolver, cellBlankBefore);
        assertEquals(
                HistoryAction.DetailLevel.FULL, cellBlankBeforeResult.detail().detailLevel());
        assertEquals(
                Optional.of(unsetToken),
                cellBlankBeforeResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("NewVal"),
                cellBlankBeforeResult.detail().changes().get(0).after());

        final Object cellDead = cellClass.getDeclaredConstructor().newInstance();
        ((AbstractUndoableEdit) cellDead).die();
        final SwingUndoDecoderRegistry.SwingDecodeResult cellDeadResult = registry.decode(resolver, cellDead);
        assertTrue(cellDeadResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cellDeadResult.detail().detailLevel());
        assertFalse(cellDeadResult.lazyPostStatePending());

        // 6) SwingLegacyUiUndoDecoder: verify all 41 legacy-ui edit classes have verified field selectors
        // and decode cleanly to Tier-2 (FULL when populated, PARTIAL when all reference fields are null)
        final List<StaticSelector> legacyClassSelectors = resolver.verifiedSelectors().stream()
                .filter(s -> s.kind() == StaticSelector.Kind.CLASS)
                .filter(s -> s.alias().startsWith("cubism.editor-swing-history.domain.legacy-ui."))
                .toList();
        assertEquals(41, legacyClassSelectors.size(), "must have all 41 legacy-ui edit classes");
        for (final StaticSelector legacyClassSel : legacyClassSelectors) {
            final String prefix =
                    legacyClassSel.alias().substring(0, legacyClassSel.alias().length() - ".class".length()) + ".slot-";
            final List<StaticSelector> fieldSels = resolver.verifiedSelectors().stream()
                    .filter(s ->
                            s.kind() == StaticSelector.Kind.FIELD && s.alias().startsWith(prefix))
                    .toList();
            assertFalse(
                    fieldSels.isEmpty(),
                    "legacy-ui class must have verified field selectors: " + legacyClassSel.alias());
            final Class<?> legacyEditClass =
                    defineUndoEditWithFields(loader, legacyClassSel.ownerInternalName(), "Raw Legacy Edit", fieldSels);
            final Object legacyInstance =
                    legacyEditClass.getDeclaredConstructor().newInstance();
            final SwingUndoDecoderRegistry.SwingDecodeResult legacyResult = registry.decode(resolver, legacyInstance);
            assertTrue(legacyResult.tier2(), "legacy-ui class must decode via Tier-2: " + legacyClassSel.alias());
            assertEquals("SWING.LEGACY_UI", legacyResult.domain());
            assertEquals("SWING.LEGACY_UI", legacyResult.label());
            assertEquals(
                    "LEGACY_UI_EDIT", legacyResult.detail().targets().get(0).type());
        }
    }

    @Test
    void nestedUndoManagerClassifiesAsSwingManagerAndProjectsBoundedHistoryGroup() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector managerClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS);
        final StaticSelector managerEditsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS);

        assertEquals(
                SwingUndoDomainClassifier.MANAGER_DOMAIN,
                SwingUndoDomainClassifier.classifyInternalName(resolver, managerClassSel.ownerInternalName()));

        final Class<?> managerClass = defineUndoManagerWithEditsMethod(
                loader, managerClassSel.ownerInternalName(), managerEditsSel.memberName());

        // 1) Empty nested UndoManager still projects as a HistoryGroup (never tier1-projected)
        final Object emptyManager = managerClass.getDeclaredConstructor().newInstance();
        setField(emptyManager, "f_edits", new ArrayList<>());
        final SwingUndoDecoderRegistry.SwingDecodeResult emptyResult = registry.decode(resolver, emptyManager);
        assertTrue(emptyResult.tier2());
        assertEquals(SwingUndoDomainClassifier.MANAGER_DOMAIN, emptyResult.domain());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, emptyResult.detail().detailLevel());
        assertTrue(emptyResult.detail().group().isPresent());
        assertEquals(0, emptyResult.detail().group().orElseThrow().observedChildCount());
        assertEquals(
                Optional.of("history.swing.compound-partial"),
                emptyResult.detail().degradationCode());

        // 2) Populated nested UndoManager projects children recursively
        final StaticSelector cellClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class");
        final StaticSelector cellRowSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row");
        final StaticSelector cellColSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column");
        final StaticSelector cellBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before");
        final StaticSelector cellAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after");
        final Class<?> cellClass = defineUndoEditWithFields(
                loader,
                cellClassSel.ownerInternalName(),
                "Cell Edit",
                List.of(cellRowSel, cellColSel, cellBeforeSel, cellAfterSel));
        final Object cellEdit = cellClass.getDeclaredConstructor().newInstance();
        setField(cellEdit, cellRowSel.memberName(), 1);
        setField(cellEdit, cellColSel.memberName(), 2);
        setField(cellEdit, cellBeforeSel.memberName(), "A");
        setField(cellEdit, cellAfterSel.memberName(), "B");

        final Object populatedManager = managerClass.getDeclaredConstructor().newInstance();
        setField(populatedManager, "f_edits", new ArrayList<>(List.of(cellEdit)));
        final SwingUndoDecoderRegistry.SwingDecodeResult populatedResult = registry.decode(resolver, populatedManager);
        assertTrue(populatedResult.tier2());
        assertEquals(SwingUndoDomainClassifier.MANAGER_DOMAIN, populatedResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, populatedResult.detail().detailLevel());
        assertTrue(populatedResult.detail().group().isPresent());
        assertEquals(
                1, populatedResult.detail().group().orElseThrow().children().size());
        assertEquals(
                "SWING_TABLE_CELL",
                populatedResult
                        .detail()
                        .group()
                        .orElseThrow()
                        .children()
                        .get(0)
                        .targets()
                        .get(0)
                        .type());

        // 3) Cyclic nested UndoManager terminates safely with depth-or-node-limit
        final Object cyclicManager = managerClass.getDeclaredConstructor().newInstance();
        final List<Object> cycleList = new ArrayList<>();
        cycleList.add(cyclicManager);
        setField(cyclicManager, "f_edits", cycleList);
        final SwingUndoDecoderRegistry.SwingDecodeResult cycleResult = registry.decode(resolver, cyclicManager);
        assertTrue(cycleResult.detail().group().isPresent());
        assertEquals(
                Optional.of("history.swing.depth-or-node-limit"),
                cycleResult.detail().group().orElseThrow().children().get(0).degradationCode());
    }

    @Test
    void legacyUiRoleDrivenDecoderAndHostObjectSummariesAvoidMemoryAddressLeaks() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) jp/live2d/cubism/f/K (Update Canvas): target=Model, before=(int,int), after=(int,int) -> FULL
        final StaticSelector canvasClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.class");
        final StaticSelector canvasModelSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-0.target");
        final StaticSelector canvasBeforeWSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-1.before");
        final StaticSelector canvasBeforeHSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-2.before");
        final StaticSelector canvasAfterWSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-3.after");
        final StaticSelector canvasAfterHSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-4.after");
        final StaticSelector modelNameSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.model.name");

        final Class<?> modelType = defineSimpleBean(
                loader, modelNameSel.ownerInternalName(), Map.of(modelNameSel.memberName(), "Ljava/lang/String;"));
        final Object modelInstance = instantiateBean(modelType, Map.of(modelNameSel.memberName(), "MainModel"));

        final Class<?> canvasEditClass = defineUndoEditWithFields(
                loader,
                canvasClassSel.ownerInternalName(),
                "Update Canvas",
                List.of(canvasModelSel, canvasBeforeWSel, canvasBeforeHSel, canvasAfterWSel, canvasAfterHSel));
        final Object canvasEdit = canvasEditClass.getDeclaredConstructor().newInstance();
        setField(canvasEdit, canvasModelSel.memberName(), modelInstance);
        setField(canvasEdit, canvasBeforeWSel.memberName(), 512);
        setField(canvasEdit, canvasBeforeHSel.memberName(), 512);
        setField(canvasEdit, canvasAfterWSel.memberName(), 1024);
        setField(canvasEdit, canvasAfterHSel.memberName(), 2048);

        final SwingUndoDecoderRegistry.SwingDecodeResult canvasResult = registry.decode(resolver, canvasEdit);
        assertTrue(canvasResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, canvasResult.detail().detailLevel());
        assertEquals(
                Optional.of("MainModel"), canvasResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST", "512", "512")),
                canvasResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST", "1024", "2048")),
                canvasResult.detail().changes().get(0).after());

        // 2) <3-slot legacy-ui classes (jp/live2d/cubism/f/c and jp/live2d/cubism/f/x) must NEVER falsely
        // report history.swing.legacy-ui.before-unavailable
        for (final String slug : List.of("jp-live2d-cubism-f-c", "jp-live2d-cubism-f-x")) {
            final String aliasPrefix = "cubism.editor-swing-history.domain.legacy-ui." + slug;
            final StaticSelector classSel = resolver.verifiedSelector(aliasPrefix + ".class");
            final List<StaticSelector> slotSels = resolver.verifiedSelectors().stream()
                    .filter(s ->
                            s.kind() == StaticSelector.Kind.FIELD && s.alias().startsWith(aliasPrefix + ".slot-"))
                    .toList();
            assertTrue(slotSels.size() < 3, "expected <3 slots for " + slug);
            final Class<?> editClass = defineUndoEditWithFields(loader, classSel.ownerInternalName(), slug, slotSels);
            final Object instance = editClass.getDeclaredConstructor().newInstance();
            final SwingUndoDecoderRegistry.SwingDecodeResult res = registry.decode(resolver, instance);
            assertTrue(res.tier2());
            assertNotEquals(
                    Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_BEFORE_UNAVAILABLE),
                    res.detail().degradationCode(),
                    slug + " must never falsely report before-unavailable");
        }

        // 3) jp/live2d/cubism/a/u$c: target=ID$Param (inherits ID.id), before/after=LDColor -> FULL with rgba(...)
        final StaticSelector colorClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class");
        final StaticSelector colorAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after");
        final StaticSelector colorBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before");
        final StaticSelector colorTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target");
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineClassWithFields(loader, idValueSel.ownerInternalName(), "java/lang/Object", List.of(idValueSel));
        final Class<?> paramIdClass = defineClassWithFields(
                loader, internalFromDescriptor(colorTargetSel.descriptor()), idValueSel.ownerInternalName(), List.of());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        final Field idField = paramIdClass.getSuperclass().getDeclaredField(idValueSel.memberName());
        idField.setAccessible(true);
        idField.set(paramId, "ParamAngleX");

        final Class<?> colorType = defineFloatGettersBean(
                loader,
                redSel.ownerInternalName(),
                List.of(redSel.memberName(), greenSel.memberName(), blueSel.memberName(), alphaSel.memberName()));
        final Object beforeColor = instantiateFloatBean(
                colorType,
                Map.of(
                        redSel.memberName(), 1.0f,
                        greenSel.memberName(), 0.0f,
                        blueSel.memberName(), 0.0f,
                        alphaSel.memberName(), 1.0f));
        final Object afterColor = instantiateFloatBean(
                colorType,
                Map.of(
                        redSel.memberName(), 0.0f,
                        greenSel.memberName(), 1.0f,
                        blueSel.memberName(), 0.5f,
                        alphaSel.memberName(), 1.0f));

        final Class<?> colorEditClass = defineUndoEditWithFields(
                loader,
                colorClassSel.ownerInternalName(),
                "Set Param Color",
                List.of(colorTargetSel, colorBeforeSel, colorAfterSel));
        final Object colorEdit = colorEditClass.getDeclaredConstructor().newInstance();
        setField(colorEdit, colorTargetSel.memberName(), paramId);
        setField(colorEdit, colorBeforeSel.memberName(), beforeColor);
        setField(colorEdit, colorAfterSel.memberName(), afterColor);

        final SwingUndoDecoderRegistry.SwingDecodeResult colorResult = registry.decode(resolver, colorEdit);
        assertTrue(colorResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, colorResult.detail().detailLevel());
        assertEquals(
                Optional.of("ParamAngleX"),
                colorResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("rgba(1.0,0.0,0.0,1.0)"),
                colorResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("rgba(0.0,1.0,0.5,1.0)"),
                colorResult.detail().changes().get(0).after());

        // 4) BufferedImage and File safe formatting, plus opaque host object honest PARTIAL degradation
        final java.awt.image.BufferedImage bufferedImage =
                new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        assertEquals(
                Optional.of(
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "64", "32")),
                SwingUndoDecoderSupport.formatValue(resolver, bufferedImage));
        assertEquals(
                Optional.of("texture.png"),
                SwingUndoDecoderSupport.formatValue(resolver, new java.io.File("/tmp/texture.png")));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.formatScalar(new Object()));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.formatValue(resolver, new Object()));

        // Opaque value in legacy-ui edit degrades honestly to PARTIAL with opaque-value and zero @hex leaks
        final StaticSelector opaqueEditClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.class");
        final List<StaticSelector> opaqueEditSlots = resolver.verifiedSelectors().stream()
                .filter(s -> s.kind() == StaticSelector.Kind.FIELD
                        && s.alias()
                                .startsWith(
                                        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-"))
                .toList();
        final StaticSelector opaqueSlot = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-3.opaque");
        final Class<?> opaqueEditClass = defineUndoEditWithFields(
                loader, opaqueEditClassSel.ownerInternalName(), "Opaque Edit", opaqueEditSlots);
        final Class<?> opaqueFieldType =
                loader.loadClass(internalFromDescriptor(opaqueSlot.descriptor()).replace('/', '.'));
        final Object opaqueEdit = opaqueEditClass.getDeclaredConstructor().newInstance();
        setField(
                opaqueEdit,
                opaqueSlot.memberName(),
                opaqueFieldType.getDeclaredConstructor().newInstance());

        final SwingUndoDecoderRegistry.SwingDecodeResult opaqueResult = registry.decode(resolver, opaqueEdit);
        assertTrue(opaqueResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, opaqueResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_OPAQUE_VALUE),
                opaqueResult.detail().degradationCode());
        assertFalse(opaqueResult.detail().toString().contains("@"), "must not leak Object@hex address");
    }

    @Test
    void legacyUiDelegateUnwrappingAndDeclarativeNonReplacementRolesDecodeToFull() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // Shared summary-backed host stubs
        final StaticSelector partsLocalNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.parts-data.local-name");
        final Class<?> partsDataType = defineSimpleBean(
                loader,
                partsLocalNameSel.ownerInternalName(),
                Map.of(partsLocalNameSel.memberName(), "Ljava/lang/String;"));
        final Object partsData = instantiateBean(partsDataType, Map.of(partsLocalNameSel.memberName(), "PartHead"));

        final StaticSelector baseCreatorNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.base-data-creator.local-name");
        final Class<?> baseCreatorType = defineSimpleBean(
                loader,
                baseCreatorNameSel.ownerInternalName(),
                Map.of(baseCreatorNameSel.memberName(), "Ljava/lang/String;"));
        final Object baseCreator =
                instantiateBean(baseCreatorType, Map.of(baseCreatorNameSel.memberName(), "BaseWarp"));

        final StaticSelector drawCreatorNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data-creator.local-name");
        final Class<?> drawCreatorType = defineSimpleBean(
                loader,
                drawCreatorNameSel.ownerInternalName(),
                Map.of(drawCreatorNameSel.memberName(), "Ljava/lang/String;"));
        final Object drawCreator =
                instantiateBean(drawCreatorType, Map.of(drawCreatorNameSel.memberName(), "ArtMeshEye"));

        final StaticSelector modelNameSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.model.name");
        final Class<?> modelType = defineSimpleBean(
                loader, modelNameSel.ownerInternalName(), Map.of(modelNameSel.memberName(), "Ljava/lang/String;"));
        final Object modelInstance = instantiateBean(modelType, Map.of(modelNameSel.memberName(), "MainModel"));

        final StaticSelector texMgrCountSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-manager.count");
        final Class<?> texMgrType =
                defineIntGettersBean(loader, texMgrCountSel.ownerInternalName(), List.of(texMgrCountSel.memberName()));
        final Object texMgr = texMgrType.getDeclaredConstructor().newInstance();
        setField(texMgr, "f_" + texMgrCountSel.memberName(), 4);

        final StaticSelector texImgNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.name");
        final StaticSelector texImgWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.width");
        final StaticSelector texImgHeightSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.height");
        final Class<?> texImgType = defineTextureImageBean(
                loader,
                texImgNameSel.ownerInternalName(),
                texImgNameSel.memberName(),
                texImgWidthSel.memberName(),
                texImgHeightSel.memberName());
        final Object texImg = texImgType.getDeclaredConstructor().newInstance();
        setField(texImg, "f_" + texImgNameSel.memberName(), "Atlas0");
        setField(texImg, "f_" + texImgWidthSel.memberName(), 2048);
        setField(texImg, "f_" + texImgHeightSel.memberName(), 2048);

        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        defineClassWithFields(loader, idValueSel.ownerInternalName(), "java/lang/Object", List.of(idValueSel));

        // 1) jp/live2d/cubism/f/c: delegate unwrapping to f/e and f/f, plus cycle, depth, null, and unmapped fallback
        final StaticSelector fcClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.class");
        final StaticSelector fcDelegateSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.slot-0.delegate");
        final String delegateBaseInternal = internalFromDescriptor(fcDelegateSel.descriptor());
        defineClassWithFields(loader, delegateBaseInternal, "javax/swing/undo/AbstractUndoableEdit", List.of());

        final Class<?> fcClass = defineClassWithFields(
                loader, fcClassSel.ownerInternalName(), delegateBaseInternal, List.of(fcDelegateSel));

        final StaticSelector feAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-1.after");
        final StaticSelector feBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-2.before");
        final Class<?> baseDataIdClass = defineClassWithFields(
                loader, internalFromDescriptor(feBeforeSel.descriptor()), idValueSel.ownerInternalName(), List.of());
        final Object baseDataIdOld = baseDataIdClass.getDeclaredConstructor().newInstance();
        final Field baseIdField = baseDataIdClass.getSuperclass().getDeclaredField(idValueSel.memberName());
        baseIdField.setAccessible(true);
        baseIdField.set(baseDataIdOld, "DeformerOld");
        final Object baseDataIdNew = baseDataIdClass.getDeclaredConstructor().newInstance();
        baseIdField.set(baseDataIdNew, "DeformerNew");

        final StaticSelector feClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.class");
        final List<StaticSelector> feSlots = legacySlots(resolver, "jp-live2d-cubism-f-e");
        for (final StaticSelector slot : feSlots) {
            ensureDescriptorTypeDefined(loader, slot.descriptor());
        }
        final Class<?> feClass =
                defineClassWithFields(loader, feClassSel.ownerInternalName(), delegateBaseInternal, feSlots);
        final Object feEdit = feClass.getDeclaredConstructor().newInstance();
        setField(
                feEdit,
                resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-0.target")
                        .memberName(),
                baseCreator);
        setField(feEdit, feAfterSel.memberName(), baseDataIdNew);
        setField(feEdit, feBeforeSel.memberName(), baseDataIdOld);

        final Object fcWrappedFe = fcClass.getDeclaredConstructor().newInstance();
        setField(fcWrappedFe, fcDelegateSel.memberName(), feEdit);
        final SwingUndoDecoderRegistry.SwingDecodeResult fcFeResult = registry.decode(resolver, fcWrappedFe);
        assertTrue(fcFeResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fcFeResult.detail().detailLevel());
        assertEquals(
                Optional.of("BaseWarp"), fcFeResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("DeformerOld"), fcFeResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("DeformerNew"), fcFeResult.detail().changes().get(0).after());

        final StaticSelector ffClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.class");
        final List<StaticSelector> ffSlots = legacySlots(resolver, "jp-live2d-cubism-f-f");
        for (final StaticSelector slot : ffSlots) {
            ensureDescriptorTypeDefined(loader, slot.descriptor());
        }
        final Class<?> ffClass =
                defineClassWithFields(loader, ffClassSel.ownerInternalName(), delegateBaseInternal, ffSlots);
        final Object ffEdit = ffClass.getDeclaredConstructor().newInstance();
        setField(
                ffEdit,
                resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-0.target")
                        .memberName(),
                drawCreator);
        setField(
                ffEdit,
                resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-1.after")
                        .memberName(),
                baseDataIdNew);
        setField(
                ffEdit,
                resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-2.before")
                        .memberName(),
                baseDataIdOld);
        final Object fcWrappedFf = fcClass.getDeclaredConstructor().newInstance();
        setField(fcWrappedFf, fcDelegateSel.memberName(), ffEdit);
        final SwingUndoDecoderRegistry.SwingDecodeResult fcFfResult = registry.decode(resolver, fcWrappedFf);
        assertTrue(fcFfResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fcFfResult.detail().detailLevel());
        assertEquals(
                Optional.of("ArtMeshEye"), fcFfResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("DeformerOld"), fcFfResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("DeformerNew"), fcFfResult.detail().changes().get(0).after());

        // f/c null delegate -> PARTIAL with fields-unavailable
        final Object fcNull = fcClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult fcNullResult = registry.decode(resolver, fcNull);
        assertTrue(fcNullResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fcNullResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_FIELDS_UNAVAILABLE),
                fcNullResult.detail().degradationCode());

        // f/c self-cycle -> LABEL_ONLY with depth-or-node-limit
        final Object fcCycle = fcClass.getDeclaredConstructor().newInstance();
        setField(fcCycle, fcDelegateSel.memberName(), fcCycle);
        final SwingUndoDecoderRegistry.SwingDecodeResult fcCycleResult = registry.decode(resolver, fcCycle);
        assertFalse(fcCycleResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.LABEL_ONLY, fcCycleResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.depth-or-node-limit"),
                fcCycleResult.detail().degradationCode());

        // f/c depth limit exceeded -> LABEL_ONLY with depth-or-node-limit
        Object deepChain = feEdit;
        for (int i = 0; i <= SwingUndoDecoderRegistry.MAX_DEPTH; i++) {
            final Object wrapper = fcClass.getDeclaredConstructor().newInstance();
            setField(wrapper, fcDelegateSel.memberName(), deepChain);
            deepChain = wrapper;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult fcDepthResult = registry.decode(resolver, deepChain);
        assertFalse(fcDepthResult.tier2());
        assertEquals(
                Optional.of("history.swing.depth-or-node-limit"),
                fcDepthResult.detail().degradationCode());

        // f/c unmapped delegate subclass -> Tier-1 PARTIAL, zero @hex leaks
        final Class<?> unmappedDelegateClass =
                defineClassWithFields(loader, delegateBaseInternal + "$Unmapped", delegateBaseInternal, List.of());
        final Object fcUnmapped = fcClass.getDeclaredConstructor().newInstance();
        setField(
                fcUnmapped,
                fcDelegateSel.memberName(),
                unmappedDelegateClass.getDeclaredConstructor().newInstance());
        final SwingUndoDecoderRegistry.SwingDecodeResult fcUnmappedResult = registry.decode(resolver, fcUnmapped);
        assertFalse(fcUnmappedResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, fcUnmappedResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.tier1-projected"),
                fcUnmappedResult.detail().degradationCode());
        assertFalse(fcUnmappedResult.detail().toString().contains("@"));

        // 2) jp/live2d/cubism/f/s: ADD_FLAG true -> ADD, false -> REMOVE
        final StaticSelector fsClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.class");
        final Class<?> fsClass = defineUndoEditWithFields(
                loader, fsClassSel.ownerInternalName(), "BaseData Edit", legacySlots(resolver, "jp-live2d-cubism-f-s"));
        final Object fsAdd = fsClass.getDeclaredConstructor().newInstance();
        setField(fsAdd, "a", partsData);
        setField(fsAdd, "b", baseCreator);
        setField(fsAdd, "c", 2);
        setField(fsAdd, "d", true);
        final SwingUndoDecoderRegistry.SwingDecodeResult fsAddResult = registry.decode(resolver, fsAdd);
        assertTrue(fsAddResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fsAddResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                fsAddResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("PartHead"), fsAddResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("BaseWarp"), fsAddResult.detail().targets().get(0).displayName());
        assertEquals(Optional.of("2"), fsAddResult.detail().changes().get(0).after());

        setField(fsAdd, "d", false);
        final SwingUndoDecoderRegistry.SwingDecodeResult fsRemoveResult = registry.decode(resolver, fsAdd);
        assertEquals(HistoryAction.DetailLevel.FULL, fsRemoveResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                fsRemoveResult.detail().changes().get(0).operation());
        assertEquals(Optional.of("2"), fsRemoveResult.detail().changes().get(0).before());

        // 3) jp/live2d/cubism/f/t: ADD_FLAG true -> ADD, false -> REMOVE
        final StaticSelector ftClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.class");
        final Class<?> ftClass = defineUndoEditWithFields(
                loader, ftClassSel.ownerInternalName(), "DrawData Edit", legacySlots(resolver, "jp-live2d-cubism-f-t"));
        final Object ftEdit = ftClass.getDeclaredConstructor().newInstance();
        setField(ftEdit, "a", partsData);
        setField(ftEdit, "b", drawCreator);
        setField(ftEdit, "c", 1);
        setField(ftEdit, "d", true);
        final SwingUndoDecoderRegistry.SwingDecodeResult ftAddResult = registry.decode(resolver, ftEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, ftAddResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                ftAddResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("ArtMeshEye"), ftAddResult.detail().targets().get(0).displayName());

        setField(ftEdit, "d", false);
        final SwingUndoDecoderRegistry.SwingDecodeResult ftRemoveResult = registry.decode(resolver, ftEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, ftRemoveResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                ftRemoveResult.detail().changes().get(0).operation());

        // 4) jp/live2d/cubism/f/u: ADD_FLAG true -> ADD, false -> REMOVE with array count
        final StaticSelector fuClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.class");
        final StaticSelector fuArraySel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.slot-1.count");
        final Class<?> fuClass = defineUndoEditWithFields(
                loader,
                fuClassSel.ownerInternalName(),
                "SourceImage Edit",
                legacySlots(resolver, "jp-live2d-cubism-f-u"));
        final Class<?> fuElemType = loader.loadClass(
                internalFromDescriptor(fuArraySel.descriptor().substring(1)).replace('/', '.'));
        final Object fuEdit = fuClass.getDeclaredConstructor().newInstance();
        setField(fuEdit, "a", modelInstance);
        setField(fuEdit, "b", java.lang.reflect.Array.newInstance(fuElemType, 2));
        setField(fuEdit, "c", true);
        final SwingUndoDecoderRegistry.SwingDecodeResult fuAddResult = registry.decode(resolver, fuEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fuAddResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                fuAddResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                fuAddResult.detail().changes().get(0).after());

        setField(fuEdit, "c", false);
        final SwingUndoDecoderRegistry.SwingDecodeResult fuRemoveResult = registry.decode(resolver, fuEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fuRemoveResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                fuRemoveResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                fuRemoveResult.detail().changes().get(0).before());

        // 5) jp/live2d/cubism/f/v: unconditional ADD_TARGET
        final StaticSelector fvClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.class");
        final Class<?> fvClass = defineUndoEditWithFields(
                loader, fvClassSel.ownerInternalName(), "Add PartsData", legacySlots(resolver, "jp-live2d-cubism-f-v"));
        final Object fvEdit = fvClass.getDeclaredConstructor().newInstance();
        setField(fvEdit, "a", modelInstance);
        setField(fvEdit, "b", partsData);
        setField(fvEdit, "c", 3);
        final SwingUndoDecoderRegistry.SwingDecodeResult fvResult = registry.decode(resolver, fvEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fvResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD, fvResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("MainModel"), fvResult.detail().targets().get(0).id());
        assertEquals(Optional.of("PartHead"), fvResult.detail().targets().get(0).displayName());
        assertEquals(Optional.of("3"), fvResult.detail().changes().get(0).after());

        // 6) jp/live2d/cubism/f/w: ADD_ONLY_FLAG true -> ADD FULL, false or null target -> PARTIAL
        final StaticSelector fwClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.class");
        final Class<?> fwClass = defineUndoEditWithFields(
                loader, fwClassSel.ownerInternalName(), "Texture Edit", legacySlots(resolver, "jp-live2d-cubism-f-w"));
        final Object fwEdit = fwClass.getDeclaredConstructor().newInstance();
        setField(fwEdit, "a", texMgr);
        setField(fwEdit, "b", texImg);
        setField(fwEdit, "c", 0);
        setField(fwEdit, "d", true);
        final SwingUndoDecoderRegistry.SwingDecodeResult fwTrueResult = registry.decode(resolver, fwEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fwTrueResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                fwTrueResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("TEXTURE_COUNT", "4")),
                fwTrueResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Atlas0 (2048x2048)"),
                fwTrueResult.detail().targets().get(0).displayName());

        setField(fwEdit, "d", false);
        final SwingUndoDecoderRegistry.SwingDecodeResult fwFalseResult = registry.decode(resolver, fwEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fwFalseResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_FIELDS_UNAVAILABLE),
                fwFalseResult.detail().degradationCode());

        setField(fwEdit, "d", true);
        setField(fwEdit, "b", null);
        final SwingUndoDecoderRegistry.SwingDecodeResult fwNullTargetResult = registry.decode(resolver, fwEdit);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, fwNullTargetResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_FIELDS_UNAVAILABLE),
                fwNullTargetResult.detail().degradationCode());

        // 7) jp/live2d/cubism/f/x: unconditional ADD_TARGET
        final StaticSelector fxClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.class");
        final Class<?> fxClass = defineUndoEditWithFields(
                loader, fxClassSel.ownerInternalName(), "Add BaseData", legacySlots(resolver, "jp-live2d-cubism-f-x"));
        final Object fxEdit = fxClass.getDeclaredConstructor().newInstance();
        setField(fxEdit, "a", partsData);
        setField(fxEdit, "b", baseCreator);
        final SwingUndoDecoderRegistry.SwingDecodeResult fxResult = registry.decode(resolver, fxEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fxResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD, fxResult.detail().changes().get(0).operation());
        assertEquals(Optional.of("PartHead"), fxResult.detail().targets().get(0).id());
        assertEquals(Optional.of("BaseWarp"), fxResult.detail().targets().get(0).displayName());

        // 8) jp/live2d/cubism/f/m: RESET_FALSE boolean reset to "false" (unblocked by opaque handle, empty -> PARTIAL)
        final StaticSelector fmClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.class");
        final List<StaticSelector> fmSlots = legacySlots(resolver, "jp-live2d-cubism-f-m");
        final Class<?> fmClass =
                defineUndoEditWithFields(loader, fmClassSel.ownerInternalName(), "Reset Fill Flag", fmSlots);
        final Object fmEmpty = fmClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult fmEmptyResult = registry.decode(resolver, fmEmpty);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fmEmptyResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_FIELDS_UNAVAILABLE),
                fmEmptyResult.detail().degradationCode());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                fmEmptyResult.detail().changes().get(0).before());
        assertTrue(fmEmptyResult.detail().changes().get(0).after().isEmpty());

        final StaticSelector fmOpaqueSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.slot-0.opaque");
        final StaticSelector fmTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.slot-2.target");
        final Object fmPopulated = fmClass.getDeclaredConstructor().newInstance();
        setField(
                fmPopulated,
                "a",
                loader.loadClass(
                                internalFromDescriptor(fmOpaqueSel.descriptor()).replace('/', '.'))
                        .getDeclaredConstructor()
                        .newInstance());
        setField(fmPopulated, "b", true);
        setField(
                fmPopulated,
                "c",
                loader.loadClass(
                                internalFromDescriptor(fmTargetSel.descriptor()).replace('/', '.'))
                        .getDeclaredConstructor()
                        .newInstance());
        final SwingUndoDecoderRegistry.SwingDecodeResult fmFullResult = registry.decode(resolver, fmPopulated);
        assertEquals(HistoryAction.DetailLevel.FULL, fmFullResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.SET,
                fmFullResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                fmFullResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                fmFullResult.detail().changes().get(0).after());

        // 9) jp/live2d/cubism/f/y: INVOLUTION pivot reversal
        final StaticSelector fyClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.class");
        final StaticSelector fyInvolutionSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-0.involution");
        final StaticSelector fyParamSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-3.target");
        final Class<?> paramIdClass = defineClassWithFields(
                loader, internalFromDescriptor(fyParamSel.descriptor()), idValueSel.ownerInternalName(), List.of());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        final Field idField = paramIdClass.getSuperclass().getDeclaredField(idValueSel.memberName());
        idField.setAccessible(true);
        idField.set(paramId, "ParamAngleX");

        final Class<?> fyClass = defineUndoEditWithFields(
                loader,
                fyClassSel.ownerInternalName(),
                "Reverse Pivots",
                legacySlots(resolver, "jp-live2d-cubism-f-y"));
        final Class<?> fyElemType = loader.loadClass(
                internalFromDescriptor(fyInvolutionSel.descriptor().substring(1))
                        .replace('/', '.'));
        final Object fyEdit = fyClass.getDeclaredConstructor().newInstance();
        setField(fyEdit, "a", java.lang.reflect.Array.newInstance(fyElemType, 3));
        setField(fyEdit, "b", drawCreator);
        setField(fyEdit, "d", paramId);
        final SwingUndoDecoderRegistry.SwingDecodeResult fyResult = registry.decode(resolver, fyEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, fyResult.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.SET, fyResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")),
                fyResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "REVERSED",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3"))),
                fyResult.detail().changes().get(0).after());
        assertEquals(
                Optional.of("ArtMeshEye"), fyResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("ParamAngleX"), fyResult.detail().targets().get(0).displayName());

        // f/y with all targets null -> PARTIAL with fields-unavailable
        final Object fyNoTarget = fyClass.getDeclaredConstructor().newInstance();
        setField(fyNoTarget, "a", java.lang.reflect.Array.newInstance(fyElemType, 3));
        final SwingUndoDecoderRegistry.SwingDecodeResult fyNoTargetResult = registry.decode(resolver, fyNoTarget);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, fyNoTargetResult.detail().detailLevel());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_FIELDS_UNAVAILABLE),
                fyNoTargetResult.detail().degradationCode());
    }

    private static List<StaticSelector> legacySlots(final VerifiedMemberResolver resolver, final String slug) {
        final String prefix = "cubism.editor-swing-history.domain.legacy-ui." + slug + ".slot-";
        return resolver.verifiedSelectors().stream()
                .filter(s -> s.kind() == StaticSelector.Kind.FIELD && s.alias().startsWith(prefix))
                .toList();
    }

    private static Class<?> defineIntGettersBean(
            final DynamicClassLoader loader, final String internalName, final List<String> getters) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        for (final String methodName : getters) {
            final String fieldName = "f_" + methodName;
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, "I", null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, "I");
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineTextureImageBean(
            final DynamicClassLoader loader,
            final String internalName,
            final String nameGetter,
            final String widthGetter,
            final String heightGetter) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "f_" + nameGetter, "Ljava/lang/String;", null, null)
                .visitEnd();
        final MethodVisitor nameMv = cw.visitMethod(Opcodes.ACC_PUBLIC, nameGetter, "()Ljava/lang/String;", null, null);
        nameMv.visitCode();
        nameMv.visitVarInsn(Opcodes.ALOAD, 0);
        nameMv.visitFieldInsn(Opcodes.GETFIELD, internalName, "f_" + nameGetter, "Ljava/lang/String;");
        nameMv.visitInsn(Opcodes.ARETURN);
        nameMv.visitMaxs(1, 1);
        nameMv.visitEnd();
        for (final String intGetter : List.of(widthGetter, heightGetter)) {
            cw.visitField(Opcodes.ACC_PUBLIC, "f_" + intGetter, "I", null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, intGetter, "()I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "f_" + intGetter, "I");
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @Test
    void nativeBridgeWrapperUnwrapsToNativeDecoderAndGuardsCyclesAndFallback() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector bridgeClassSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS);
        final StaticSelector wrappedFieldSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS);
        final String wrappedInternal = internalFromDescriptor(wrappedFieldSel.descriptor());

        final Class<?> nativeBaseClass =
                defineSimpleBean(loader, wrappedInternal, Map.of("getName", "Ljava/lang/String;"));
        final Class<?> bridgeClass = defineUndoEditWithFields(
                loader, bridgeClassSel.ownerInternalName(), "Native Bridge Edit", List.of(wrappedFieldSel));

        final Object nativeUndoable = instantiateBean(nativeBaseClass, Map.of("getName", "NativeWrappedAction"));
        final Object bridgeEdit = bridgeClass.getDeclaredConstructor().newInstance();
        setField(bridgeEdit, wrappedFieldSel.memberName(), nativeUndoable);

        // 1) Without native resolver: falls back cleanly to SWING.BRIDGE PARTIAL and masks raw label
        final SwingUndoDecoderRegistry.SwingDecodeResult fallback = registry.decode(swingResolver, bridgeEdit);
        assertFalse(fallback.tier2());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, fallback.domain());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, fallback.label());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, fallback.detail().summary());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fallback.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.tier1-projected"), fallback.detail().degradationCode());

        // 2) With native resolver + NativeHistoryDecoderRegistry: unwraps, delegates to native decoder, and passes
        // through sanitized presentationName()
        final StaticSelector acUndoableClassSel = new StaticSelector(
                "test.ac-undoable",
                "cubism.editor-history.semantic.undoable.class",
                StaticSelector.Kind.CLASS,
                wrappedInternal,
                "",
                "",
                0,
                0);
        final VerifiedMemberResolver nativeResolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                Map.of(
                        dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.CAPABILITY_ID,
                        List.of()),
                List.of(acUndoableClassSel),
                loader);
        final SwingUndoDecoderRegistry bridgingRegistry =
                new SwingUndoDecoderRegistry(new NativeHistoryDecoderRegistry(), () -> Optional.of(nativeResolver));

        final SwingUndoDecoderRegistry.SwingDecodeResult unwrapped = bridgingRegistry.decode(swingResolver, bridgeEdit);
        assertTrue(unwrapped.tier2(), "bridge wrapper with native resolver must unwrap via native decoder");
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, unwrapped.domain());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, unwrapped.label());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, unwrapped.detail().summary());
        assertNotEquals(
                Optional.of("history.swing.tier1-projected"), unwrapped.detail().degradationCode());
        assertEquals("DOCUMENT", unwrapped.detail().targets().get(0).type());

        // 2b) Japanese host presentationName must NOT leak into bridge wrapper labels or summaries;
        // both non-blank and blank bridge wrappers normalize to SWING.BRIDGE.
        final Class<?> jpBridgeClass = defineUndoEditWithFields(
                loader,
                bridgeClassSel.ownerInternalName() + "$JpLabelTest",
                "  \u4e0d\u900f\u660e\u5ea6\u3092\u5909\u66f4\n",
                List.of(new StaticSelector(
                        "jp.wrapped",
                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                        StaticSelector.Kind.FIELD,
                        bridgeClassSel.ownerInternalName() + "$JpLabelTest",
                        wrappedFieldSel.memberName(),
                        wrappedFieldSel.descriptor(),
                        0,
                        0)));
        final VerifiedMemberResolver jpSwingResolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        new StaticSelector(
                                "jp.class",
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                StaticSelector.Kind.CLASS,
                                bridgeClassSel.ownerInternalName() + "$JpLabelTest",
                                "",
                                "",
                                0,
                                0),
                        new StaticSelector(
                                "jp.wrapped",
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                StaticSelector.Kind.FIELD,
                                bridgeClassSel.ownerInternalName() + "$JpLabelTest",
                                wrappedFieldSel.memberName(),
                                wrappedFieldSel.descriptor(),
                                0,
                                0)),
                loader);
        final Object jpBridgeEdit = jpBridgeClass.getDeclaredConstructor().newInstance();
        setField(jpBridgeEdit, wrappedFieldSel.memberName(), nativeUndoable);
        final SwingUndoDecoderRegistry.SwingDecodeResult jpUnwrapped =
                bridgingRegistry.decode(jpSwingResolver, jpBridgeEdit);
        assertTrue(jpUnwrapped.tier2());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, jpUnwrapped.label());
        assertEquals(
                SwingUndoDomainClassifier.BRIDGE_DOMAIN, jpUnwrapped.detail().summary());

        final Class<?> blankBridgeClass = defineUndoEditWithFields(
                loader,
                bridgeClassSel.ownerInternalName() + "$BlankLabelTest",
                "   ",
                List.of(new StaticSelector(
                        "blank.wrapped",
                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                        StaticSelector.Kind.FIELD,
                        bridgeClassSel.ownerInternalName() + "$BlankLabelTest",
                        wrappedFieldSel.memberName(),
                        wrappedFieldSel.descriptor(),
                        0,
                        0)));
        final VerifiedMemberResolver blankSwingResolver =
                dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                        "5.3.05",
                        EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                        Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                        Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                        List.of(
                                new StaticSelector(
                                        "blank.class",
                                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                        StaticSelector.Kind.CLASS,
                                        bridgeClassSel.ownerInternalName() + "$BlankLabelTest",
                                        "",
                                        "",
                                        0,
                                        0),
                                new StaticSelector(
                                        "blank.wrapped",
                                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                        StaticSelector.Kind.FIELD,
                                        bridgeClassSel.ownerInternalName() + "$BlankLabelTest",
                                        wrappedFieldSel.memberName(),
                                        wrappedFieldSel.descriptor(),
                                        0,
                                        0)),
                        loader);
        final Object blankBridgeEdit = blankBridgeClass.getDeclaredConstructor().newInstance();
        setField(blankBridgeEdit, wrappedFieldSel.memberName(), nativeUndoable);
        final SwingUndoDecoderRegistry.SwingDecodeResult blankUnwrapped =
                bridgingRegistry.decode(blankSwingResolver, blankBridgeEdit);
        assertTrue(blankUnwrapped.tier2());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, blankUnwrapped.label());
        assertEquals(
                SwingUndoDomainClassifier.BRIDGE_DOMAIN, blankUnwrapped.detail().summary());

        // 2c) Non-bridge Swing edits continue to mask raw getPresentationName()
        final javax.swing.undo.UndoableEdit nonBridgeEdit = new javax.swing.undo.AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Secret Raw Swing Name";
            }
        };
        final SwingUndoDecoderRegistry.SwingDecodeResult nonBridgeResult =
                bridgingRegistry.decode(swingResolver, nonBridgeEdit);
        assertEquals(SwingUndoDomainClassifier.UNKNOWN_DOMAIN, nonBridgeResult.label());
        assertFalse(nonBridgeResult.label().contains("Secret Raw Swing Name"));
        assertFalse(nonBridgeResult.detail().summary().contains("Secret Raw Swing Name"));

        // 3) Self-cycle on bridge wrapper field is bounded by DecodeBudget and keeps SWING.BRIDGE label
        final Class<?> cyclicBridgeClass = defineUndoEditWithFields(
                loader,
                bridgeClassSel.ownerInternalName() + "$CycleTest",
                "Cyclic Bridge",
                List.of(new StaticSelector(
                        "cycle.wrapped",
                        EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                        StaticSelector.Kind.FIELD,
                        bridgeClassSel.ownerInternalName() + "$CycleTest",
                        wrappedFieldSel.memberName(),
                        "Ljava/lang/Object;",
                        0,
                        0)));
        final VerifiedMemberResolver cyclicResolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        new StaticSelector(
                                "cycle.class",
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                StaticSelector.Kind.CLASS,
                                bridgeClassSel.ownerInternalName() + "$CycleTest",
                                "",
                                "",
                                0,
                                0),
                        new StaticSelector(
                                "cycle.wrapped",
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                StaticSelector.Kind.FIELD,
                                bridgeClassSel.ownerInternalName() + "$CycleTest",
                                wrappedFieldSel.memberName(),
                                "Ljava/lang/Object;",
                                0,
                                0)),
                loader);
        final Object cyclicBridge = cyclicBridgeClass.getDeclaredConstructor().newInstance();
        setField(cyclicBridge, wrappedFieldSel.memberName(), cyclicBridge);
        final SwingUndoDecoderRegistry.SwingDecodeResult cycleResult =
                bridgingRegistry.decode(cyclicResolver, cyclicBridge);
        assertFalse(cycleResult.tier2());
        assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, cycleResult.label());
        assertEquals(
                SwingUndoDomainClassifier.BRIDGE_DOMAIN, cycleResult.detail().summary());
        assertEquals(
                Optional.of("history.swing.depth-or-node-limit"),
                cycleResult.detail().degradationCode());
    }

    private static Class<?> defineUndoManagerWithEditsMethod(
            final DynamicClassLoader loader, final String internalName, final String editsMethodName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "f_edits", "Ljava/util/List;", null, null)
                .visitEnd();
        emitDefaultCtor(cw, "javax/swing/undo/AbstractUndoableEdit");
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, editsMethodName, "()Ljava/util/List;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "f_edits", "Ljava/util/List;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineClassWithFields(
            final DynamicClassLoader loader,
            final String internalName,
            final String superInternalName,
            final List<StaticSelector> fieldSelectors) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        for (final StaticSelector fieldSel : fieldSelectors) {
            cw.visitField(Opcodes.ACC_PUBLIC, fieldSel.memberName(), fieldSel.descriptor(), null, null)
                    .visitEnd();
        }
        emitDefaultCtor(cw, superInternalName);
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static String returnDescriptor(final String methodDescriptor) {
        return methodDescriptor.substring(methodDescriptor.indexOf(')') + 1);
    }

    private static String internalFromDescriptor(final String objectDescriptor) {
        return objectDescriptor.substring(1, objectDescriptor.length() - 1);
    }

    private static Class<?> defineToStringBean(
            final DynamicClassLoader loader, final String internalName, final String text) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitLdcInsn(text);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineArrayListSubclass(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/util/ArrayList", null);
        emitDefaultCtor(cw, "java/util/ArrayList");
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @SuppressWarnings("unchecked")
    private static List<Object> instantiateList(final Class<?> listType, final int size) throws Exception {
        final List<Object> list =
                (List<Object>) listType.getDeclaredConstructor().newInstance();
        for (int i = 0; i < size; i++) {
            list.add("item-" + i);
        }
        return list;
    }

    private static Class<?> defineSimpleBean(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> getters) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        for (final Map.Entry<String, String> entry : getters.entrySet()) {
            final String methodName = entry.getKey();
            final String returnDesc = entry.getValue();
            final String fieldName = "f_" + methodName;
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, returnDesc, null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()" + returnDesc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, returnDesc);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineFloatGettersBean(
            final DynamicClassLoader loader, final String internalName, final List<String> getters) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        for (final String methodName : getters) {
            final String fieldName = "f_" + methodName;
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, "F", null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()F", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, "F");
            mv.visitInsn(Opcodes.FRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineUndoEditWithFields(
            final DynamicClassLoader loader,
            final String internalName,
            final String presentationName,
            final List<StaticSelector> fields) {
        for (final StaticSelector field : fields) {
            ensureDescriptorTypeDefined(loader, field.descriptor());
        }
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        emitDefaultCtor(cw, "javax/swing/undo/AbstractUndoableEdit");
        for (final StaticSelector field : fields) {
            final int access = field.requiredAccessFlags() != 0 ? field.requiredAccessFlags() : Opcodes.ACC_PUBLIC;
            cw.visitField(access, field.memberName(), field.descriptor(), null, null)
                    .visitEnd();
        }
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getPresentationName", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitLdcInsn(presentationName);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static void ensureDescriptorTypeDefined(final DynamicClassLoader loader, final String descriptor) {
        String desc = descriptor;
        while (desc.startsWith("[")) {
            desc = desc.substring(1);
        }
        if (!desc.startsWith("L") || !desc.endsWith(";")) {
            return;
        }
        final String internalName = desc.substring(1, desc.length() - 1);
        if (internalName.startsWith("java/") || internalName.startsWith("javax/")) {
            return;
        }
        final String binaryName = internalName.replace('/', '.');
        try {
            loader.loadClass(binaryName);
        } catch (ClassNotFoundException missing) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            cw.visitEnd();
            loader.define(binaryName, cw.toByteArray());
        }
    }

    private static void emitDefaultCtor(final ClassWriter cw, final String superName) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
    }

    private static Object instantiateBean(final Class<?> type, final Map<String, Object> values) throws Exception {
        final Object instance = type.getDeclaredConstructor().newInstance();
        for (final Map.Entry<String, Object> entry : values.entrySet()) {
            setField(instance, "f_" + entry.getKey(), entry.getValue());
        }
        return instance;
    }

    private static Object instantiateFloatBean(final Class<?> type, final Map<String, Float> values) throws Exception {
        final Object instance = type.getDeclaredConstructor().newInstance();
        for (final Map.Entry<String, Float> entry : values.entrySet()) {
            final Field field = type.getDeclaredField("f_" + entry.getKey());
            field.setFloat(instance, entry.getValue());
        }
        return instance;
    }

    private static void setField(final Object target, final String name, final Object value) throws Exception {
        final Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    void tier2IndexedDispatchAvoidsLoadingUnmatchedCandidatesAndRespectsClassLoaderAndCapabilities() throws Exception {
        final TrackingDynamicClassLoader loader = new TrackingDynamicClassLoader();
        final VerifiedMemberResolver baseResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final VerifiedMemberResolver resolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of("hook:swing-hook")),
                baseResolver.verifiedSelectors(),
                loader);

        final StaticSelector settingsClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS);
        final StaticSelector guidFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS);
        final StaticSelector beforeFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS);
        final StaticSelector afterFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS);
        final StaticSelector getNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);

        final String guidInternal = internalFromDescriptor(guidFieldSel.descriptor());
        final Class<?> guidType = defineToStringBean(loader, guidInternal, "PhysHair1");
        final Class<?> settingsType = defineSimpleBean(
                loader, getNameSel.ownerInternalName(), Map.of(getNameSel.memberName(), "Ljava/lang/String;"));
        final Object guidVal = guidType.getDeclaredConstructor().newInstance();
        final Object beforeVal = instantiateBean(settingsType, Map.of(getNameSel.memberName(), "HairOld"));
        final Object afterVal = instantiateBean(settingsType, Map.of(getNameSel.memberName(), "HairNew"));

        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                settingsClassSel.ownerInternalName(),
                "Edit Physics Settings",
                List.of(guidFieldSel, beforeFieldSel, afterFieldSel));
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, guidFieldSel.memberName(), guidVal);
        setField(edit, beforeFieldSel.memberName(), beforeVal);
        setField(edit, afterFieldSel.memberName(), afterVal);

        loader.clearRequested();
        final SwingUndoDecoderRegistry.SwingDecodeResult matched = registry.decode(resolver, edit);
        assertTrue(matched.tier2());
        assertEquals("SWING.PHYSICS", matched.domain());

        final String matchedBinaryName = settingsClassSel.ownerInternalName().replace('/', '.');
        final Set<String> unmatchedConcreteEditNames = resolver.verifiedSelectors().stream()
                .filter(s -> s.kind() == StaticSelector.Kind.CLASS)
                .filter(s -> !EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS.equals(s.alias()))
                .filter(s -> !EditorSwingHistorySliceLoader.BASE_EDIT_CLASS_ALIAS.equals(s.alias()))
                .map(s -> s.ownerInternalName().replace('/', '.'))
                .filter(name -> !name.equals(matchedBinaryName))
                .collect(Collectors.toSet());
        for (final String unmatched : unmatchedConcreteEditNames) {
            assertFalse(
                    loader.requestedClasses().contains(unmatched),
                    "Unmatched Swing Tier-2 candidate class must not be loaded: " + unmatched);
        }

        // Tier-1 fallback on an unmapped edit must not load any host classes.
        loader.clearRequested();
        final AbstractUndoableEdit genericEdit = new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Generic";
            }
        };
        final SwingUndoDecoderRegistry.SwingDecodeResult tier1 = registry.decode(resolver, genericEdit);
        assertFalse(tier1.tier2());
        assertTrue(
                loader.requestedClasses().isEmpty(),
                "Tier-1 fallback must not trigger host class loads: " + loader.requestedClasses());

        // Same-named class defined in a non-host ClassLoader must be rejected from Tier-2 dispatch.
        final DynamicClassLoader foreignLoader = new DynamicClassLoader();
        final Class<?> foreignEditClass = defineUndoEditWithFields(
                foreignLoader,
                settingsClassSel.ownerInternalName(),
                "Edit Physics Settings",
                List.of(guidFieldSel, beforeFieldSel, afterFieldSel));
        final Object foreignEdit = foreignEditClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult foreignResult = registry.decode(resolver, foreignEdit);
        assertFalse(foreignResult.tier2(), "Foreign ClassLoader edit must not match Tier-2 indexed route");

        // Dynamic capability toggles must take effect immediately on the cached Tier-2 dispatch table.
        resolver.deferCapabilitiesRequiringHook("swing-hook");
        assertFalse(registry.decode(resolver, edit).tier2());

        resolver.completeHookBinding("swing-hook");
        assertTrue(registry.decode(resolver, edit).tier2());

        resolver.disableCapabilitiesRequiringHook("swing-hook");
        assertFalse(registry.decode(resolver, edit).tier2());
    }

    @Test
    void hoistsSingleChildCompoundWrappersForNamelessTier2EditsAndPreservesAuditGroup() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector compoundSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS);
        final StaticSelector compoundEditsFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS);
        final Class<?> compoundClass = defineUndoEditWithFields(
                loader, compoundSel.ownerInternalName(), "Auto Wrapper", List.of(compoundEditsFieldSel));

        // 1) Atlas resize edit (displayName = Optional.empty()) wrapped in single-child SWING.COMPOUND
        final StaticSelector atlasResizeClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_CLASS_ALIAS);
        final StaticSelector beforeWidthSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS);
        final StaticSelector beforeHeightSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS);
        final StaticSelector afterWidthSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS);
        final StaticSelector afterHeightSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS);
        final Class<?> atlasResizeClass = defineUndoEditWithFields(
                loader,
                atlasResizeClassSel.ownerInternalName(),
                "Resize Atlas",
                List.of(beforeWidthSel, beforeHeightSel, afterWidthSel, afterHeightSel));
        final Object atlasResize = atlasResizeClass.getDeclaredConstructor().newInstance();
        setField(atlasResize, beforeWidthSel.memberName(), 1024);
        setField(atlasResize, beforeHeightSel.memberName(), 1024);
        setField(atlasResize, afterWidthSel.memberName(), 2048);
        setField(atlasResize, afterHeightSel.memberName(), 2048);

        final Object atlasWrapper = compoundClass.getDeclaredConstructor().newInstance();
        setField(atlasWrapper, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(atlasResize)));

        final SwingUndoDecoderRegistry.SwingDecodeResult atlasHoisted = registry.decode(resolver, atlasWrapper);
        assertTrue(atlasHoisted.tier2());
        assertEquals("SWING.ATLAS_EDITOR", atlasHoisted.domain());
        assertEquals("SWING.ATLAS_EDITOR", atlasHoisted.label());
        assertEquals(HistoryAction.DetailLevel.FULL, atlasHoisted.detail().detailLevel());
        assertEquals(Optional.empty(), atlasHoisted.detail().degradationCode());
        assertEquals(1, atlasHoisted.detail().targets().size());
        assertEquals("ATLAS_CANVAS", atlasHoisted.detail().targets().get(0).type());
        assertEquals(Optional.empty(), atlasHoisted.detail().targets().get(0).displayName());
        assertEquals(1, atlasHoisted.detail().changes().size());
        assertEquals(
                Optional.of("atlasSize"), atlasHoisted.detail().changes().get(0).property());
        assertEquals(
                Optional.of("1024x1024"), atlasHoisted.detail().changes().get(0).before());
        assertEquals(
                Optional.of("2048x2048"), atlasHoisted.detail().changes().get(0).after());
        assertTrue(atlasHoisted.detail().group().isPresent(), "audit HistoryGroup must be retained");
        assertEquals(1, atlasHoisted.detail().group().orElseThrow().observedChildCount());
        assertEquals(1, atlasHoisted.detail().group().orElseThrow().children().size());

        // 2) Design Layer reorder edit (displayName = Optional.empty()) wrapped in single-child SWING.COMPOUND
        final StaticSelector dlReorderClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.class");
        final StaticSelector dlLayerRefSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.layer-ref");
        final StaticSelector dlBeforeIdxSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.before-index");
        final StaticSelector dlAfterIdxSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.after-index");
        final Class<?> dlReorderClass = defineUndoEditWithFields(
                loader,
                dlReorderClassSel.ownerInternalName(),
                "Reorder Layer",
                List.of(dlLayerRefSel, dlBeforeIdxSel, dlAfterIdxSel));
        final Object dlReorder = dlReorderClass.getDeclaredConstructor().newInstance();
        setField(dlReorder, dlBeforeIdxSel.memberName(), 0);
        setField(dlReorder, dlAfterIdxSel.memberName(), 2);

        final Object dlWrapper = compoundClass.getDeclaredConstructor().newInstance();
        setField(dlWrapper, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(dlReorder)));

        final SwingUndoDecoderRegistry.SwingDecodeResult dlHoisted = registry.decode(resolver, dlWrapper);
        assertTrue(dlHoisted.tier2());
        assertEquals("SWING.DESIGN_LAYER", dlHoisted.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, dlHoisted.detail().detailLevel());
        assertEquals("DESIGN_LAYER", dlHoisted.detail().targets().get(0).type());
        assertEquals(Optional.empty(), dlHoisted.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("layerOrder"), dlHoisted.detail().changes().get(0).property());
        assertEquals(Optional.of("0"), dlHoisted.detail().changes().get(0).before());
        assertEquals(Optional.of("2"), dlHoisted.detail().changes().get(0).after());
        assertTrue(dlHoisted.detail().group().isPresent());

        // 3) Physics settings set edit (displayName = Optional.empty()) wrapped in single-child SWING.COMPOUND
        final StaticSelector physSetClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS);
        final StaticSelector physSetBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS);
        final StaticSelector physSetAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS);
        final StaticSelector physSetFpsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_FPS_ALIAS);
        final StaticSelector physSetSourcesSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_SOURCES_ALIAS);
        final Class<?> physSetType = defineSimpleBean(
                loader,
                physSetFpsSel.ownerInternalName(),
                Map.of(
                        physSetFpsSel.memberName(),
                        physSetFpsSel
                                .descriptor()
                                .substring(physSetFpsSel.descriptor().indexOf(')') + 1),
                        physSetSourcesSel.memberName(),
                        physSetSourcesSel
                                .descriptor()
                                .substring(physSetSourcesSel.descriptor().indexOf(')') + 1)));
        final Object beforeSet = instantiateBean(
                physSetType,
                Map.of(physSetFpsSel.memberName(), 30, physSetSourcesSel.memberName(), new ArrayList<>(List.of("s1"))));
        final Object afterSet = instantiateBean(
                physSetType,
                Map.of(
                        physSetFpsSel.memberName(),
                        60,
                        physSetSourcesSel.memberName(),
                        new ArrayList<>(List.of("s1", "s2"))));
        final Class<?> physSetEditClass = defineUndoEditWithFields(
                loader,
                physSetClassSel.ownerInternalName(),
                "Edit Settings Set",
                List.of(physSetBeforeSel, physSetAfterSel));
        final Object physSetEdit = physSetEditClass.getDeclaredConstructor().newInstance();
        setField(physSetEdit, physSetBeforeSel.memberName(), beforeSet);
        setField(physSetEdit, physSetAfterSel.memberName(), afterSet);

        final Object physWrapper = compoundClass.getDeclaredConstructor().newInstance();
        setField(physWrapper, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(physSetEdit)));

        final SwingUndoDecoderRegistry.SwingDecodeResult physHoisted = registry.decode(resolver, physWrapper);
        assertTrue(physHoisted.tier2());
        assertEquals("SWING.PHYSICS", physHoisted.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, physHoisted.detail().detailLevel());
        assertEquals(
                "PHYSICS_SETTINGS_SET", physHoisted.detail().targets().get(0).type());
        assertEquals(Optional.empty(), physHoisted.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("physicsSettingsSet"),
                physHoisted.detail().changes().get(0).property());
        assertTrue(physHoisted.detail().changes().get(0).before().isPresent());
        assertTrue(physHoisted.detail().changes().get(0).after().isPresent());
        assertTrue(physHoisted.detail().group().isPresent());

        // 4) Recursive nested single-child SWING.COMPOUND propagates hoisted semantics upward
        final Object nestedOuter = compoundClass.getDeclaredConstructor().newInstance();
        setField(nestedOuter, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(atlasWrapper)));
        final SwingUndoDecoderRegistry.SwingDecodeResult nestedHoisted = registry.decode(resolver, nestedOuter);
        assertTrue(nestedHoisted.tier2());
        assertEquals("SWING.ATLAS_EDITOR", nestedHoisted.domain());
        assertEquals("ATLAS_CANVAS", nestedHoisted.detail().targets().get(0).type());
        assertEquals(
                Optional.of("1024x1024"),
                nestedHoisted.detail().changes().get(0).before());
        assertEquals(
                Optional.of("2048x2048"),
                nestedHoisted.detail().changes().get(0).after());
        assertTrue(nestedHoisted.detail().group().isPresent());

        // 5) Negative: multi-child SWING.COMPOUND must NOT hoist
        final Object multiCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(multiCompound, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(atlasResize, dlReorder)));
        final SwingUndoDecoderRegistry.SwingDecodeResult multiResult = registry.decode(resolver, multiCompound);
        assertEquals("SWING.COMPOUND", multiResult.domain());
        assertTrue(multiResult.detail().targets().isEmpty(), "multi-child compound must not hoist root targets");
        assertTrue(multiResult.detail().changes().isEmpty(), "multi-child compound must not hoist root changes");
        assertEquals(2, multiResult.detail().group().orElseThrow().observedChildCount());

        // 6) Negative: truncated single-child (null child) must NOT hoist
        final Object truncatedCompound = compoundClass.getDeclaredConstructor().newInstance();
        final ArrayList<Object> nullChild = new ArrayList<>();
        nullChild.add(null);
        setField(truncatedCompound, compoundEditsFieldSel.memberName(), nullChild);
        final SwingUndoDecoderRegistry.SwingDecodeResult truncatedResult = registry.decode(resolver, truncatedCompound);
        assertEquals("SWING.COMPOUND", truncatedResult.domain());
        assertTrue(truncatedResult.detail().targets().isEmpty());
        assertTrue(truncatedResult.detail().changes().isEmpty());
        assertTrue(truncatedResult.detail().group().orElseThrow().truncated());

        // 7) Negative: single-child Tier-1 edit (no structured changes) must NOT hoist
        final AbstractUndoableEdit tier1Child = new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Tier1 Only";
            }
        };
        final Object tier1Wrapper = compoundClass.getDeclaredConstructor().newInstance();
        setField(tier1Wrapper, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(tier1Child)));
        final SwingUndoDecoderRegistry.SwingDecodeResult tier1Result = registry.decode(resolver, tier1Wrapper);
        assertEquals("SWING.COMPOUND", tier1Result.domain());
        assertTrue(tier1Result.detail().targets().isEmpty());
        assertTrue(tier1Result.detail().changes().isEmpty());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, tier1Result.detail().detailLevel());

        // 8) Negative: depth-exceeded nested single-child compound (LABEL_ONLY leaf) must NOT hoist
        Object deepChain = atlasResize;
        for (int i = 0; i <= SwingUndoDecoderRegistry.MAX_DEPTH; i++) {
            final Object wrap = compoundClass.getDeclaredConstructor().newInstance();
            setField(wrap, compoundEditsFieldSel.memberName(), new ArrayList<>(List.of(deepChain)));
            deepChain = wrap;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult deepResult = registry.decode(resolver, deepChain);
        assertEquals("SWING.COMPOUND", deepResult.domain());
        assertTrue(deepResult.detail().targets().isEmpty());
        assertTrue(deepResult.detail().changes().isEmpty());

        // 9) Negative: decodeNestedManager with single child must NOT hoist
        final StaticSelector managerClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS);
        final StaticSelector managerEditsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS);
        final Class<?> managerClass = defineSimpleBean(
                loader, managerClassSel.ownerInternalName(), Map.of(managerEditsSel.memberName(), "Ljava/util/List;"));
        final Object nestedManager = instantiateBean(
                managerClass, Map.of(managerEditsSel.memberName(), new ArrayList<>(List.of(atlasResize))));
        final SwingUndoDecoderRegistry.SwingDecodeResult managerResult = registry.decode(resolver, nestedManager);
        assertTrue(managerResult.detail().targets().isEmpty(), "nested manager must not hoist root targets");
        assertTrue(managerResult.detail().changes().isEmpty(), "nested manager must not hoist root changes");
        assertEquals(1, managerResult.detail().group().orElseThrow().observedChildCount());
    }

    @Test
    void extendedHostSummariesEliminateOpaqueValuesAcrossNineLegacyUiEditClasses() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) jp/live2d/type_editor/a (extends java.awt.geom.AffineTransform)
        final StaticSelector affineSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.affine-transform.create-inverse");
        final Class<?> affineType = defineAffineTransformSubclass(loader, affineSel.ownerInternalName());
        final Object affineBefore = affineType.getDeclaredConstructor().newInstance();
        final Object affineAfter = affineType.getDeclaredConstructor().newInstance();
        ((java.awt.geom.AffineTransform) affineAfter).setTransform(2.0, 0.0, 0.0, 3.0, 10.0, 20.0);
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"), SwingUndoDecoderSupport.formatValue(resolver, affineBefore));
        assertEquals(
                Optional.of("[2.0,0.0,10.0;0.0,3.0,20.0]"), SwingUndoDecoderSupport.formatValue(resolver, affineAfter));

        // 2) jp/noids/grid/paint/IPaintXs (interface with getPaint(Ljp/noids/framework/range/b;)Ljava/awt/Paint;)
        final StaticSelector paintSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.paint-xs.get-paint");
        final Class<?> paintType = definePaintXsClass(loader, paintSel.ownerInternalName());
        final Object paintBefore = paintType.getDeclaredConstructor().newInstance();
        setField(paintBefore, "paintValue", new java.awt.Color(255, 0, 0, 255));
        final Object paintAfter = paintType.getDeclaredConstructor().newInstance();
        setField(
                paintAfter,
                "paintValue",
                new java.awt.GradientPaint(
                        0f, 0f, new java.awt.Color(0, 255, 0, 255), 1f, 1f, new java.awt.Color(0, 0, 255, 255)));
        assertEquals(Optional.of("rgba(1.0,0.0,0.0,1.0)"), SwingUndoDecoderSupport.formatValue(resolver, paintBefore));
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "PAINT_GRADIENT", "rgba(0.0,1.0,0.0,1.0)", "rgba(0.0,0.0,1.0,1.0)")),
                SwingUndoDecoderSupport.formatValue(resolver, paintAfter));

        // 2b) jp/noids/design/color/IColor (interface with
        // getColor(Ljp/noids/framework/range/b;)Ljp/live2d/type_editor/LDColor;)
        final StaticSelector iColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.i-color.get-color");
        final StaticSelector ldRedSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector ldGreenSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector ldBlueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector ldAlphaSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");
        final Class<?> ldColorType = defineThrowingToStringBeanWithTypedGetters(
                loader,
                ldRedSel.ownerInternalName(),
                Map.of(
                        ldRedSel.memberName(), "F",
                        ldGreenSel.memberName(), "F",
                        ldBlueSel.memberName(), "F",
                        ldAlphaSel.memberName(), "F"));
        final Object ldColorBefore = ldColorType.getDeclaredConstructor().newInstance();
        setField(ldColorBefore, "f_" + ldRedSel.memberName(), 0.25f);
        setField(ldColorBefore, "f_" + ldGreenSel.memberName(), 0.5f);
        setField(ldColorBefore, "f_" + ldBlueSel.memberName(), 0.75f);
        setField(ldColorBefore, "f_" + ldAlphaSel.memberName(), 1.0f);
        final Object ldColorAfter = ldColorType.getDeclaredConstructor().newInstance();
        setField(ldColorAfter, "f_" + ldRedSel.memberName(), 0.0f);
        setField(ldColorAfter, "f_" + ldGreenSel.memberName(), 0.0f);
        setField(ldColorAfter, "f_" + ldBlueSel.memberName(), 0.0f);
        setField(ldColorAfter, "f_" + ldAlphaSel.memberName(), 0.5f);
        final Class<?> iColorType =
                defineIColorClass(loader, iColorSel.ownerInternalName(), returnDescriptor(iColorSel.descriptor()));
        final Object strokeBefore = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeBefore, "colorValue", ldColorBefore);
        final Object strokeAfter = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeAfter, "colorValue", ldColorAfter);
        assertEquals(
                Optional.of("rgba(0.25,0.5,0.75,1.0)"), SwingUndoDecoderSupport.formatValue(resolver, strokeBefore));
        assertEquals(Optional.of("rgba(0.0,0.0,0.0,0.5)"), SwingUndoDecoderSupport.formatValue(resolver, strokeAfter));

        // 3) jp/noids/model3Dp/param/ParamDefSet (field paramDefList:Ljava/util/ArrayList;)
        final StaticSelector paramDefListSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.param-def-set.param-def-list");
        final Class<?> paramDefSetType = defineClassWithFields(
                loader, paramDefListSel.ownerInternalName(), "java/lang/Object", List.of(paramDefListSel));
        final Object paramSetBefore = paramDefSetType.getDeclaredConstructor().newInstance();
        setField(paramSetBefore, paramDefListSel.memberName(), new ArrayList<>(List.of("p1")));
        final Object paramSetAfter = paramDefSetType.getDeclaredConstructor().newInstance();
        setField(paramSetAfter, paramDefListSel.memberName(), new ArrayList<>(List.of("p1", "p2", "p3")));
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PARAM_COUNT", "1")),
                SwingUndoDecoderSupport.formatValue(resolver, paramSetBefore));
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PARAM_COUNT", "3")),
                SwingUndoDecoderSupport.formatValue(resolver, paramSetAfter));

        // 4) jp/noids/model3Dp/parts/base/creatorEnt/IBaseCreatorEnt
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        defineClassWithFields(loader, idValueSel.ownerInternalName(), "java/lang/Object", List.of(idValueSel));
        final StaticSelector baseCreatorIdSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.base-creator-ent.base-data-id");
        final StaticSelector baseCreatorCreatorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.base-creator-ent.base-data-creator");
        final StaticSelector baseCreatorOpacitySel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.base-creator-ent.opacity");
        final Class<?> baseDataIdType = defineClassWithFields(
                loader,
                internalFromDescriptor(returnDescriptor(baseCreatorIdSel.descriptor())),
                idValueSel.ownerInternalName(),
                List.of());
        final Object baseId1 = baseDataIdType.getDeclaredConstructor().newInstance();
        final Field idField = baseDataIdType.getSuperclass().getDeclaredField(idValueSel.memberName());
        idField.setAccessible(true);
        idField.set(baseId1, "Deformer_Head");
        final Object baseId2 = baseDataIdType.getDeclaredConstructor().newInstance();
        idField.set(baseId2, "Deformer_Body");
        final Class<?> baseCreatorEntType = defineBaseCreatorEntClass(
                loader,
                baseCreatorIdSel.ownerInternalName(),
                returnDescriptor(baseCreatorIdSel.descriptor()),
                returnDescriptor(baseCreatorCreatorSel.descriptor()));
        final Object entTarget = instantiateBaseCreatorEnt(baseCreatorEntType, baseId1, 1.0f);
        final Object entBefore = instantiateBaseCreatorEnt(baseCreatorEntType, baseId1, 0.5f);
        final Object entAfter = instantiateBaseCreatorEnt(baseCreatorEntType, baseId2, 0.8f);
        final Object entOpacityOnly = instantiateBaseCreatorEnt(baseCreatorEntType, null, 0.75f);
        assertEquals(Optional.of("Deformer_Head"), SwingUndoDecoderSupport.formatValue(resolver, entTarget));
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("OPACITY_VALUE", "0.75")),
                SwingUndoDecoderSupport.formatValue(resolver, entOpacityOnly));

        // 5) DDPointShapeFill and DDPointShapeFill$a
        final StaticSelector fillToStringSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill.to-string");
        final StaticSelector fillStrokeOpacitySel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill.stroke-opacity");
        final StaticSelector fillPointParentSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill-point.parent");
        final StaticSelector fillPointWeightSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill-point.weight");
        final String parentInternal = internalFromDescriptor(returnDescriptor(fillPointParentSel.descriptor()));
        defineInterface(loader, parentInternal);
        final Class<?> fillType = definePointShapeFillClass(
                loader, fillToStringSel.ownerInternalName(), fillStrokeOpacitySel.memberName(), parentInternal);
        final Object fillInstance = fillType.getDeclaredConstructor().newInstance();
        setField(fillInstance, "text", "DdPointShapeFill :Draw_1");
        setField(fillInstance, "strokeOpacity", 0.9f);
        final String expectedFillSummary = HistoryVocabulary.encodeValueToken("STROKE_OPACITY_VALUE", "0.9");
        assertEquals(Optional.of(expectedFillSummary), SwingUndoDecoderSupport.formatValue(resolver, fillInstance));

        final Class<?> fillPointType = definePointShapeFillPointClass(
                loader,
                fillPointParentSel.ownerInternalName(),
                returnDescriptor(fillPointParentSel.descriptor()),
                fillPointParentSel.memberName(),
                fillPointWeightSel.memberName());
        final Object ptBefore = fillPointType.getDeclaredConstructor().newInstance();
        setField(ptBefore, "parent", fillInstance);
        setField(ptBefore, "weight", 1.5d);
        final Object ptAfter = fillPointType.getDeclaredConstructor().newInstance();
        setField(ptAfter, "parent", fillInstance);
        setField(ptAfter, "weight", 2.5d);
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("NAMED_POINT_WEIGHT", expectedFillSummary, "1.5")),
                SwingUndoDecoderSupport.formatValue(resolver, ptBefore));

        // 6) SourceRegion_PSDLayer and shared Model / ISourceImage stubs
        final StaticSelector psdToStringSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.to-string");
        final StaticSelector psdSourceImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.source-image");
        final StaticSelector psdLayerImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.layer-image");
        final StaticSelector sourceImageTextSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-image.combo-box-text");
        final Class<?> sourceImageIface = defineSimpleBean(
                loader,
                sourceImageTextSel.ownerInternalName(),
                Map.of(sourceImageTextSel.memberName(), "Ljava/lang/String;"));
        final Class<?> sourceImagePsdType = defineSubclassBean(
                loader,
                "jp/live2d/cubism/ui/morphEditor/source/SourceImage_PSD",
                sourceImageTextSel.ownerInternalName());
        final Object srcImgBefore = sourceImagePsdType.getDeclaredConstructor().newInstance();
        final Field srcImgTextField = sourceImageIface.getDeclaredField("f_" + sourceImageTextSel.memberName());
        srcImgTextField.setAccessible(true);
        srcImgTextField.set(srcImgBefore, "PSD_A");
        final Object srcImgAfter = sourceImagePsdType.getDeclaredConstructor().newInstance();
        srcImgTextField.set(srcImgAfter, "PSD_B");
        final Class<?> psdRegionType = defineSourceRegionPsdLayerClass(
                loader,
                psdToStringSel.ownerInternalName(),
                returnDescriptor(psdSourceImgSel.descriptor()),
                returnDescriptor(psdLayerImgSel.descriptor()));
        final Object psdRegion = psdRegionType.getDeclaredConstructor().newInstance();
        setField(psdRegion, "text", "PSDLayer [Hair //12]");
        setField(psdRegion, "sourceImage", srcImgBefore);
        assertEquals(Optional.of("PSD_A"), SwingUndoDecoderSupport.formatValue(resolver, psdRegion));

        final StaticSelector modelNameSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.model.name");
        final Class<?> modelType = defineSimpleBean(
                loader, modelNameSel.ownerInternalName(), Map.of(modelNameSel.memberName(), "Ljava/lang/String;"));
        final Object modelObj = instantiateBean(modelType, Map.of(modelNameSel.memberName(), "HeroModel"));

        // Verify all 9 legacy-ui edit classes decode cleanly with zero opaque-value degradation:
        // f/B: target=DDPointShapeFill, before/after=(IPaintXs, IColor)
        final SwingUndoDecoderRegistry.SwingDecodeResult fBResult = decodeLegacyWithSlots(
                loader,
                resolver,
                "jp-live2d-cubism-f-cap-b",
                Map.of(
                        "a", fillInstance,
                        "b", paintBefore,
                        "c", paintAfter,
                        "d", strokeBefore,
                        "e", strokeAfter));
        assertEquals(HistoryAction.DetailLevel.FULL, fBResult.detail().detailLevel());
        assertEquals(
                Optional.of(expectedFillSummary),
                fBResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST", "rgba(1.0,0.0,0.0,1.0)", "rgba(0.25,0.5,0.75,1.0)")),
                fBResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "PAINT_GRADIENT", "rgba(0.0,1.0,0.0,1.0)", "rgba(0.0,0.0,1.0,1.0)"),
                        "rgba(0.0,0.0,0.0,0.5)")),
                fBResult.detail().changes().get(0).after());
        assertTrue(fBResult.detail().degradationCode().isEmpty());

        // f/G: target=ISourceImage, before/after=jp/live2d/type_editor/a
        final SwingUndoDecoderRegistry.SwingDecodeResult fGResult = decodeLegacyWithSlots(
                loader,
                resolver,
                "jp-live2d-cubism-f-cap-g",
                Map.of("a", srcImgBefore, "b", affineBefore, "c", affineAfter));
        assertEquals(HistoryAction.DetailLevel.FULL, fGResult.detail().detailLevel());
        assertEquals(Optional.of("PSD_A"), fGResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("[2.0,0.0,10.0;0.0,3.0,20.0]"),
                fGResult.detail().changes().get(0).after());

        // f/H and f/I: target/before/after=IBaseCreatorEnt
        for (final String slug : List.of("jp-live2d-cubism-f-cap-h", "jp-live2d-cubism-f-cap-i")) {
            final SwingUndoDecoderRegistry.SwingDecodeResult res = decodeLegacyWithSlots(
                    loader, resolver, slug, Map.of("a", entTarget, "b", entBefore, "c", entAfter));
            assertEquals(HistoryAction.DetailLevel.FULL, res.detail().detailLevel(), slug);
            assertEquals(
                    Optional.of("Deformer_Head"), res.detail().targets().get(0).id(), slug);
            assertEquals(
                    Optional.of("Deformer_Body"), res.detail().changes().get(0).after(), slug);
            assertTrue(res.detail().degradationCode().isEmpty(), slug);
        }

        // f/h: target=Model, before/after=ParamDefSet
        final SwingUndoDecoderRegistry.SwingDecodeResult fLowerHResult = decodeLegacyWithSlots(
                loader,
                resolver,
                "jp-live2d-cubism-f-h",
                Map.of("a", modelObj, "b", paramSetBefore, "c", paramSetAfter));
        assertEquals(HistoryAction.DetailLevel.FULL, fLowerHResult.detail().detailLevel());
        assertEquals(
                Optional.of("HeroModel"),
                fLowerHResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PARAM_COUNT", "1")),
                fLowerHResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("PARAM_COUNT", "3")),
                fLowerHResult.detail().changes().get(0).after());

        // f/l: before/after=SourceImage_PSD, target=SourceRegion_PSDLayer
        final SwingUndoDecoderRegistry.SwingDecodeResult fLResult = decodeLegacyWithSlots(
                loader, resolver, "jp-live2d-cubism-f-l", Map.of("a", srcImgBefore, "b", srcImgAfter, "c", psdRegion));
        assertEquals(HistoryAction.DetailLevel.FULL, fLResult.detail().detailLevel());
        assertEquals(Optional.of("PSD_A"), fLResult.detail().targets().get(0).id());
        assertEquals(Optional.of("PSD_A"), fLResult.detail().changes().get(0).before());
        assertEquals(Optional.of("PSD_B"), fLResult.detail().changes().get(0).after());

        // f/m: reset-false=boolean, target=DDPointShapeFill
        final SwingUndoDecoderRegistry.SwingDecodeResult fMResult =
                decodeLegacyWithSlots(loader, resolver, "jp-live2d-cubism-f-m", Map.of("b", true, "c", fillInstance));
        assertEquals(HistoryAction.DetailLevel.FULL, fMResult.detail().detailLevel());
        assertEquals(
                Optional.of(expectedFillSummary),
                fMResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                fMResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                fMResult.detail().changes().get(0).after());

        // ui/A/g$g: target=a, before=b, after=c (jp/live2d/type_editor/a)
        final SwingUndoDecoderRegistry.SwingDecodeResult uiAGResult = decodeLegacyWithSlots(
                loader,
                resolver,
                "jp-live2d-cubism-ui-cap-a-g-g",
                Map.of("a", affineAfter, "b", affineBefore, "c", affineAfter));
        assertEquals(HistoryAction.DetailLevel.FULL, uiAGResult.detail().detailLevel());
        assertEquals(
                Optional.of("[2.0,0.0,10.0;0.0,3.0,20.0]"),
                uiAGResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                uiAGResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("[2.0,0.0,10.0;0.0,3.0,20.0]"),
                uiAGResult.detail().changes().get(0).after());

        // f/z: before=a, after=b, target=c (Model)
        final Object modelBefore = instantiateBean(modelType, Map.of(modelNameSel.memberName(), "ModelBefore"));
        final Object modelAfter = instantiateBean(modelType, Map.of(modelNameSel.memberName(), "ModelAfter"));
        final SwingUndoDecoderRegistry.SwingDecodeResult fZResult = decodeLegacyWithSlots(
                loader, resolver, "jp-live2d-cubism-f-z", Map.of("a", modelBefore, "b", modelAfter, "c", modelObj));
        assertEquals(HistoryAction.DetailLevel.FULL, fZResult.detail().detailLevel());
        assertEquals(
                Optional.of("HeroModel"), fZResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("ModelBefore"), fZResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("ModelAfter"), fZResult.detail().changes().get(0).after());

        // f/a: before=a ([D), after=b ([D)
        final SwingUndoDecoderRegistry.SwingDecodeResult fAResult = decodeLegacyWithSlots(
                loader, resolver, "jp-live2d-cubism-f-a", Map.of("a", new double[] {0.0, 0.5}, "b", new double[] {
                    0.0, 1.0
                }));
        assertEquals(HistoryAction.DetailLevel.FULL, fAResult.detail().detailLevel());
        assertEquals(
                SwingUndoDecoderSupport.formatValue(resolver, new double[] {0.0, 0.5}),
                fAResult.detail().changes().get(0).before());
        assertEquals(
                SwingUndoDecoderSupport.formatValue(resolver, new double[] {0.0, 1.0}),
                fAResult.detail().changes().get(0).after());

        // view/event/aj$a: target=DDPointShapeFill + DDPointShapeFill$a, count=anchor/Point2D/weight, add-flag=g
        final StaticSelector ajClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class");
        final StaticSelector ajCoordSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-3.count");
        final Class<?> ajCoordType =
                defineThrowingToStringPoint2DSubclass(loader, internalFromDescriptor(ajCoordSel.descriptor()));
        final Point2D.Double ajCoord =
                (Point2D.Double) ajCoordType.getDeclaredConstructor().newInstance();
        ajCoord.setLocation(12.5, -3.25);
        assertEquals(Optional.of("(12.5,-3.25)"), SwingUndoDecoderSupport.formatValue(resolver, ajCoord));
        assertEquals(Optional.of("(1.0,2.5)"), SwingUndoDecoderSupport.formatValue(null, new Point2D.Double(1.0, 2.5)));

        final List<StaticSelector> ajSlots = legacySlots(resolver, "jp-live2d-cubism-view-event-aj-a");
        final Class<?> ajClass =
                defineUndoEditWithFields(loader, ajClassSel.ownerInternalName(), "Point Shape Edit", ajSlots);
        final String expectedPointBefore =
                HistoryVocabulary.encodeValueToken("NAMED_POINT_WEIGHT", expectedFillSummary, "1.5");
        final String expectedPointAfter =
                HistoryVocabulary.encodeValueToken("NAMED_POINT_WEIGHT", expectedFillSummary, "2.5");

        // 1) g=true (ADD) with non-null anchor c
        final Object ajAddWithAnchor = ajClass.getDeclaredConstructor().newInstance();
        setField(ajAddWithAnchor, "a", fillInstance);
        setField(ajAddWithAnchor, "b", ptBefore);
        setField(ajAddWithAnchor, "c", ptAfter);
        setField(ajAddWithAnchor, "d", ajCoord);
        setField(ajAddWithAnchor, "e", true);
        setField(ajAddWithAnchor, "f", false);
        setField(ajAddWithAnchor, "g", true);
        setField(ajAddWithAnchor, "h", 1.5f);
        final SwingUndoDecoderRegistry.SwingDecodeResult ajAddAnchorRes = registry.decode(resolver, ajAddWithAnchor);
        assertEquals(HistoryAction.DetailLevel.FULL, ajAddAnchorRes.detail().detailLevel());
        assertEquals(
                Optional.of(expectedFillSummary),
                ajAddAnchorRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of(expectedPointBefore),
                ajAddAnchorRes.detail().targets().get(0).displayName());
        assertEquals(
                HistoryChange.Operation.ADD,
                ajAddAnchorRes.detail().changes().get(0).operation());
        assertEquals(Optional.empty(), ajAddAnchorRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                expectedPointAfter,
                                "(12.5,-3.25)",
                                HistoryVocabulary.encodeBoolean(true),
                                HistoryVocabulary.encodeBoolean(false),
                                "1.5"))),
                ajAddAnchorRes.detail().changes().get(0).after());
        assertTrue(ajAddAnchorRes.detail().degradationCode().isEmpty());

        // 2) g=true (ADD) with null anchor c (boundary point) -> still FULL
        final Object ajAddNullAnchor = ajClass.getDeclaredConstructor().newInstance();
        setField(ajAddNullAnchor, "a", fillInstance);
        setField(ajAddNullAnchor, "b", ptBefore);
        setField(ajAddNullAnchor, "c", null);
        setField(ajAddNullAnchor, "d", ajCoord);
        setField(ajAddNullAnchor, "e", false);
        setField(ajAddNullAnchor, "f", false);
        setField(ajAddNullAnchor, "g", true);
        setField(ajAddNullAnchor, "h", 1.5f);
        final SwingUndoDecoderRegistry.SwingDecodeResult ajAddNullRes = registry.decode(resolver, ajAddNullAnchor);
        assertEquals(HistoryAction.DetailLevel.FULL, ajAddNullRes.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                ajAddNullRes.detail().changes().get(0).operation());
        assertEquals(Optional.empty(), ajAddNullRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                "(12.5,-3.25)",
                                HistoryVocabulary.encodeBoolean(false),
                                HistoryVocabulary.encodeBoolean(false),
                                "1.5"))),
                ajAddNullRes.detail().changes().get(0).after());
        assertTrue(ajAddNullRes.detail().degradationCode().isEmpty());

        // 3) g=false (REMOVE) with non-null anchor c
        final Object ajRemoveWithAnchor = ajClass.getDeclaredConstructor().newInstance();
        setField(ajRemoveWithAnchor, "a", fillInstance);
        setField(ajRemoveWithAnchor, "b", ptBefore);
        setField(ajRemoveWithAnchor, "c", ptAfter);
        setField(ajRemoveWithAnchor, "d", ajCoord);
        setField(ajRemoveWithAnchor, "e", true);
        setField(ajRemoveWithAnchor, "f", false);
        setField(ajRemoveWithAnchor, "g", false);
        setField(ajRemoveWithAnchor, "h", 0.0f);
        final SwingUndoDecoderRegistry.SwingDecodeResult ajRemoveAnchorRes =
                registry.decode(resolver, ajRemoveWithAnchor);
        assertEquals(HistoryAction.DetailLevel.FULL, ajRemoveAnchorRes.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                ajRemoveAnchorRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                expectedPointAfter,
                                "(12.5,-3.25)",
                                HistoryVocabulary.encodeBoolean(true),
                                HistoryVocabulary.encodeBoolean(false),
                                "0.0"))),
                ajRemoveAnchorRes.detail().changes().get(0).before());
        assertEquals(
                Optional.empty(), ajRemoveAnchorRes.detail().changes().get(0).after());
        assertTrue(ajRemoveAnchorRes.detail().degradationCode().isEmpty());

        // 4) g=false (REMOVE) with null anchor c (deleting last point) -> still FULL
        final Object ajRemoveNullAnchor = ajClass.getDeclaredConstructor().newInstance();
        setField(ajRemoveNullAnchor, "a", fillInstance);
        setField(ajRemoveNullAnchor, "b", ptBefore);
        setField(ajRemoveNullAnchor, "c", null);
        setField(ajRemoveNullAnchor, "d", ajCoord);
        setField(ajRemoveNullAnchor, "e", false);
        setField(ajRemoveNullAnchor, "f", false);
        setField(ajRemoveNullAnchor, "g", false);
        setField(ajRemoveNullAnchor, "h", 0.0f);
        final SwingUndoDecoderRegistry.SwingDecodeResult ajRemoveNullRes =
                registry.decode(resolver, ajRemoveNullAnchor);
        assertEquals(HistoryAction.DetailLevel.FULL, ajRemoveNullRes.detail().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                ajRemoveNullRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                "(12.5,-3.25)",
                                HistoryVocabulary.encodeBoolean(false),
                                HistoryVocabulary.encodeBoolean(false),
                                "0.0"))),
                ajRemoveNullRes.detail().changes().get(0).before());
        assertEquals(Optional.empty(), ajRemoveNullRes.detail().changes().get(0).after());
        assertTrue(ajRemoveNullRes.detail().degradationCode().isEmpty());
    }

    @Test
    void swingDecodersAndSummaryFormattersNeverInvokeHostToStringAndValidateAnimeProperties() throws Exception {
        // 0) optionalText strictly rejects any non-CharSequence without invoking Object.toString()
        final Object throwingSentinel = new Object() {
            @Override
            public String toString() {
                throw new AssertionError("Host Object.toString() must never be invoked");
            }
        };
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalText(throwingSentinel, 256));
        assertEquals(Optional.of("ok"), SwingUndoDecoderSupport.optionalText(new StringBuilder(" ok "), 256));

        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) SwingMorphEditorUndoDecoder: TextureImage with throwing toString() uses verified texture-image summary
        final StaticSelector texNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.name");
        final StaticSelector texWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.width");
        final StaticSelector texHeightSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.height");
        final Class<?> texImgType = defineThrowingToStringTextureImageBean(
                loader,
                texNameSel.ownerInternalName(),
                texNameSel.memberName(),
                texWidthSel.memberName(),
                texHeightSel.memberName());
        final Object texImg = texImgType.getDeclaredConstructor().newInstance();
        setField(texImg, "name", "AtlasMain");
        setField(texImg, "width", 1024);
        setField(texImg, "height", 512);

        final StaticSelector morphMemClass = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class");
        final StaticSelector morphMemTex = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture");
        final StaticSelector morphMemIdx = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index");
        final Class<?> morphMemClassType = defineUndoEditWithFields(
                loader, morphMemClass.ownerInternalName(), "Delete Texture", List.of(morphMemTex, morphMemIdx));
        final Object morphMemEdit = morphMemClassType.getDeclaredConstructor().newInstance();
        setField(morphMemEdit, morphMemTex.memberName(), texImg);
        setField(morphMemEdit, morphMemIdx.memberName(), 1);
        final SwingUndoDecoderRegistry.SwingDecodeResult morphMemResult = registry.decode(resolver, morphMemEdit);
        assertTrue(morphMemResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, morphMemResult.detail().detailLevel());
        assertEquals("MORPH_TEXTURE", morphMemResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("AtlasMain (1024x512)"),
                morphMemResult.detail().targets().get(0).id());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                morphMemResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("textureIndex"),
                morphMemResult.detail().changes().get(0).property());
        assertEquals(Optional.of("1"), morphMemResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), morphMemResult.detail().changes().get(0).after());
        assertTrue(morphMemResult.detail().degradationCode().isEmpty());

        // 2) SwingMovieTrackUndoDecoder.decodeAttr: IMvAttr with throwing toString() uses MOVIE_ATTR_NAME_ALIAS
        final StaticSelector movieAttrEditClass =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS);
        final StaticSelector movieAttrTargetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS);
        final StaticSelector movieAttrBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS);
        final StaticSelector movieAttrAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS);
        final StaticSelector movieAttrNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS);
        final StaticSelector movieAttrIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS);
        final String attrIdRet = returnDescriptor(movieAttrIdSel.descriptor());
        final Class<?> attrIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(attrIdRet));
        final Class<?> mvAttrType = defineThrowingToStringBeanWithGetters(
                loader,
                movieAttrNameSel.ownerInternalName(),
                Map.of(movieAttrNameSel.memberName(), "Ljava/lang/String;", movieAttrIdSel.memberName(), attrIdRet));
        final Object attrBefore = instantiateBean(
                mvAttrType,
                Map.of(
                        movieAttrNameSel.memberName(),
                        "OpacityOld",
                        movieAttrIdSel.memberName(),
                        instantiateHostId(attrIdType, resolver, "Attr_41")));
        final Object attrAfter = instantiateBean(
                mvAttrType,
                Map.of(
                        movieAttrNameSel.memberName(),
                        "OpacityNew",
                        movieAttrIdSel.memberName(),
                        instantiateHostId(attrIdType, resolver, "Attr_42")));
        final Class<?> movieAttrEditType = defineUndoEditWithFields(
                loader,
                movieAttrEditClass.ownerInternalName(),
                "Edit Attr",
                List.of(movieAttrTargetSel, movieAttrBeforeSel, movieAttrAfterSel));
        final Object movieAttrEdit = movieAttrEditType.getDeclaredConstructor().newInstance();
        setField(movieAttrEdit, movieAttrTargetSel.memberName(), attrAfter);
        setField(movieAttrEdit, movieAttrBeforeSel.memberName(), attrBefore);
        setField(movieAttrEdit, movieAttrAfterSel.memberName(), attrAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult movieAttrResult = registry.decode(resolver, movieAttrEdit);
        assertTrue(movieAttrResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, movieAttrResult.detail().detailLevel());
        assertEquals(
                Optional.of("Attr_42"),
                movieAttrResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("OpacityNew"),
                movieAttrResult.detail().targets().get(0).displayName());
        final String unknownToken = HistoryVocabulary.encodeValueToken("UNKNOWN");
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "OpacityOld", "Attr_41", unknownToken)),
                movieAttrResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "OpacityNew", "Attr_42", unknownToken)),
                movieAttrResult.detail().changes().get(0).after());

        // formatAttrValue still delegates to MV_ATTR_SUMMARY when MOVIE_ATTR_NAME_ALIAS is blank
        final Object unnamedAttrBefore = instantiateBean(
                mvAttrType,
                Map.of(
                        movieAttrNameSel.memberName(),
                        "   ",
                        movieAttrIdSel.memberName(),
                        instantiateHostId(attrIdType, resolver, "AttrFallback_1")));
        final Object unnamedAttrAfter = instantiateBean(
                mvAttrType,
                Map.of(
                        movieAttrNameSel.memberName(),
                        "",
                        movieAttrIdSel.memberName(),
                        instantiateHostId(attrIdType, resolver, "AttrFallback_2")));
        final Object unnamedAttrEdit =
                movieAttrEditType.getDeclaredConstructor().newInstance();
        setField(unnamedAttrEdit, movieAttrTargetSel.memberName(), unnamedAttrAfter);
        setField(unnamedAttrEdit, movieAttrBeforeSel.memberName(), unnamedAttrBefore);
        setField(unnamedAttrEdit, movieAttrAfterSel.memberName(), unnamedAttrAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult unnamedAttrResult = registry.decode(resolver, unnamedAttrEdit);
        assertTrue(unnamedAttrResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, unnamedAttrResult.detail().detailLevel());
        assertEquals(
                Optional.of("AttrFallback_2"),
                unnamedAttrResult.detail().targets().get(0).id());
        assertEquals(
                Optional.empty(), unnamedAttrResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "MV_ATTR_SUMMARY", unknownToken, "AttrFallback_1", unknownToken)),
                unnamedAttrResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "MV_ATTR_SUMMARY", unknownToken, "AttrFallback_2", unknownToken)),
                unnamedAttrResult.detail().changes().get(0).after());

        // 3) SwingPhysicsUndoDecoder: CPhysicsSettingsGuid & non-Collection group with throwing toString()
        final StaticSelector physEditClass =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS);
        final StaticSelector physGuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS);
        final StaticSelector physBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS);
        final StaticSelector physAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS);
        final StaticSelector physNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);
        final Class<?> physGuidType =
                defineThrowingToStringBean(loader, internalFromDescriptor(physGuidSel.descriptor()));
        final Class<?> physSettingType = defineThrowingToStringBeanWithGetters(
                loader, physNameSel.ownerInternalName(), Map.of(physNameSel.memberName(), "Ljava/lang/String;"));
        final Class<?> physEditType = defineUndoEditWithFields(
                loader,
                physEditClass.ownerInternalName(),
                "Edit Physics",
                List.of(physGuidSel, physBeforeSel, physAfterSel));
        final Object physEdit = physEditType.getDeclaredConstructor().newInstance();
        setField(
                physEdit,
                physGuidSel.memberName(),
                physGuidType.getDeclaredConstructor().newInstance());
        setField(
                physEdit,
                physBeforeSel.memberName(),
                instantiateBean(physSettingType, Map.of(physNameSel.memberName(), "HairA")));
        setField(
                physEdit,
                physAfterSel.memberName(),
                instantiateBean(physSettingType, Map.of(physNameSel.memberName(), "HairB")));
        final SwingUndoDecoderRegistry.SwingDecodeResult physResult = registry.decode(resolver, physEdit);
        assertTrue(physResult.tier2());
        assertEquals(Optional.empty(), physResult.detail().targets().get(0).id());
        assertEquals(Optional.of("HairB"), physResult.detail().targets().get(0).displayName());

        final StaticSelector presetEditClass =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS);
        final StaticSelector presetBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_BEFORE_ALIAS);
        final StaticSelector presetAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_AFTER_ALIAS);
        final StaticSelector modelGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_MODEL_GROUP_ALIAS);
        final StaticSelector inputGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_INPUT_GROUP_ALIAS);
        final StaticSelector outputGroupSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.PHYSICS_PRESET_OUTPUT_GROUP_ALIAS);
        final Class<?> presetType = defineThrowingToStringBeanWithGetters(
                loader,
                modelGroupSel.ownerInternalName(),
                Map.of(
                        modelGroupSel.memberName(), "Ljava/util/ArrayList;",
                        inputGroupSel.memberName(), "Ljava/util/ArrayList;",
                        outputGroupSel.memberName(), "Ljava/util/ArrayList;"));
        final Object presetWithOpaqueGroup = instantiateBean(
                presetType,
                Map.of(
                        inputGroupSel.memberName(), new ArrayList<>(List.of("in1")),
                        outputGroupSel.memberName(), new ArrayList<>(List.of("out1"))));
        final Class<?> presetEditType = defineUndoEditWithFields(
                loader, presetEditClass.ownerInternalName(), "Edit Preset", List.of(presetBeforeSel, presetAfterSel));
        final Object presetEdit = presetEditType.getDeclaredConstructor().newInstance();
        setField(presetEdit, presetBeforeSel.memberName(), presetWithOpaqueGroup);
        setField(presetEdit, presetAfterSel.memberName(), presetWithOpaqueGroup);
        final SwingUndoDecoderRegistry.SwingDecodeResult presetResult = registry.decode(resolver, presetEdit);
        assertTrue(presetResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                presetResult.detail().detailLevel(),
                "identical opaque preset groups must not be reported as a FULL before/after pair");
        assertEquals(
                Optional.of("history.swing.physics.preset-partial"),
                presetResult.detail().degradationCode());
        assertEquals(Optional.empty(), presetResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), presetResult.detail().changes().get(0).after());
        assertEquals(Optional.empty(), SwingPhysicsUndoDecoder.formatGroupSummary(throwingSentinel));

        // 4) SwingAnimeUndoDecoder: MvScene throwing toString() + ATTR_PROPERTY vocabulary validation
        final StaticSelector animeSceneClass =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class");
        final StaticSelector animeSceneTarget =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.scene");
        final StaticSelector animeBeforeFadeIn = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-in-msec");
        final StaticSelector animeBeforeFadeOut = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-out-msec");
        final StaticSelector animeAfterFadeIn = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-in-msec");
        final StaticSelector animeAfterFadeOut = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-out-msec");
        final Class<?> mvSceneType =
                defineThrowingToStringBean(loader, internalFromDescriptor(animeSceneTarget.descriptor()));
        final Object mvScene = mvSceneType.getDeclaredConstructor().newInstance();
        final Class<?> animeSceneEditType = defineUndoEditWithFields(
                loader,
                animeSceneClass.ownerInternalName(),
                "Anime Scene",
                List.of(animeSceneTarget, animeBeforeFadeIn, animeBeforeFadeOut, animeAfterFadeIn, animeAfterFadeOut));
        final Object animeSceneEdit =
                animeSceneEditType.getDeclaredConstructor().newInstance();
        setField(animeSceneEdit, animeSceneTarget.memberName(), mvScene);
        setField(animeSceneEdit, animeBeforeFadeIn.memberName(), 0);
        setField(animeSceneEdit, animeBeforeFadeOut.memberName(), 30);
        setField(animeSceneEdit, animeAfterFadeIn.memberName(), 5);
        setField(animeSceneEdit, animeAfterFadeOut.memberName(), 60);
        final SwingUndoDecoderRegistry.SwingDecodeResult animeSceneRes = registry.decode(resolver, animeSceneEdit);
        assertTrue(animeSceneRes.tier2());
        assertEquals(Optional.empty(), animeSceneRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("sceneFade"),
                animeSceneRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "0", "30")),
                animeSceneRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "5", "60")),
                animeSceneRes.detail().changes().get(0).after());

        final StaticSelector animeAttrClass =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.class");
        final StaticSelector animeAttrTarget =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.attr");
        final StaticSelector animeAttrProp =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.property");
        final StaticSelector animeAttrBefore =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.before");
        final StaticSelector animeAttrAfter =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.after");
        final Class<?> animeAttrEditType = defineUndoEditWithFields(
                loader,
                animeAttrClass.ownerInternalName(),
                "Anime Attr",
                List.of(animeAttrTarget, animeAttrProp, animeAttrBefore, animeAttrAfter));

        final Object animeAttrUnknown =
                animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(animeAttrUnknown, animeAttrTarget.memberName(), attrAfter);
        setField(animeAttrUnknown, animeAttrProp.memberName(), "unregisteredHostPropXyz");
        setField(animeAttrUnknown, animeAttrBefore.memberName(), 0.2f);
        setField(animeAttrUnknown, animeAttrAfter.memberName(), 0.8f);
        final SwingUndoDecoderRegistry.SwingDecodeResult animeAttrUnknownRes =
                registry.decode(resolver, animeAttrUnknown);
        assertTrue(animeAttrUnknownRes.tier2());
        assertEquals("ANIME_ATTR", animeAttrUnknownRes.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Attr_42"),
                animeAttrUnknownRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("OpacityNew"),
                animeAttrUnknownRes.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("attrValue"),
                animeAttrUnknownRes.detail().changes().get(0).property());
        assertTrue(HistoryVocabulary.standard()
                .property(
                        animeAttrUnknownRes.detail().changes().get(0).property().orElseThrow())
                .isPresent());

        final Object animeAttrKnown = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(animeAttrKnown, animeAttrTarget.memberName(), attrAfter);
        setField(animeAttrKnown, animeAttrProp.memberName(), "opacity");
        setField(animeAttrKnown, animeAttrBefore.memberName(), 0.2f);
        setField(animeAttrKnown, animeAttrAfter.memberName(), 0.8f);
        final SwingUndoDecoderRegistry.SwingDecodeResult animeAttrKnownRes = registry.decode(resolver, animeAttrKnown);
        assertTrue(animeAttrKnownRes.tier2());
        assertEquals(
                Optional.of("Attr_42"),
                animeAttrKnownRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("opacity"),
                animeAttrKnownRes.detail().changes().get(0).property());

        // 5) SwingMovieEditorUndoDecoder: MvScene with throwing toString()
        final StaticSelector movieSceneClass = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.class");
        final StaticSelector movieSceneTarget = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.scene");
        final StaticSelector mB1 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-first");
        final StaticSelector mB2 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-second");
        final StaticSelector mB3 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-third");
        final StaticSelector mA1 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-first");
        final StaticSelector mA2 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-second");
        final StaticSelector mA3 = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-third");
        final Class<?> movieSceneEditType = defineUndoEditWithFields(
                loader,
                movieSceneClass.ownerInternalName(),
                "Movie Scene",
                List.of(movieSceneTarget, mB1, mB2, mB3, mA1, mA2, mA3));
        final Object movieSceneEdit =
                movieSceneEditType.getDeclaredConstructor().newInstance();
        setField(movieSceneEdit, movieSceneTarget.memberName(), mvScene);
        setField(movieSceneEdit, mB1.memberName(), 0);
        setField(movieSceneEdit, mB2.memberName(), 10);
        setField(movieSceneEdit, mB3.memberName(), 20);
        setField(movieSceneEdit, mA1.memberName(), 1);
        setField(movieSceneEdit, mA2.memberName(), 11);
        setField(movieSceneEdit, mA3.memberName(), 21);
        final SwingUndoDecoderRegistry.SwingDecodeResult movieSceneRes = registry.decode(resolver, movieSceneEdit);
        assertTrue(movieSceneRes.tier2());
        assertEquals(Optional.empty(), movieSceneRes.detail().targets().get(0).id());

        // 6) SwingDesignLayerUndoDecoder: LayerRef & ILayer with throwing toString()
        final StaticSelector dlReorderClass = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.class");
        final StaticSelector dlReorderRef = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.layer-ref");
        final StaticSelector dlReorderBefore = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.before-index");
        final StaticSelector dlReorderAfter = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.after-index");
        final Class<?> layerRefType =
                defineThrowingToStringBean(loader, internalFromDescriptor(dlReorderRef.descriptor()));
        final Class<?> dlReorderType = defineUndoEditWithFields(
                loader,
                dlReorderClass.ownerInternalName(),
                "Reorder Layer",
                List.of(dlReorderRef, dlReorderBefore, dlReorderAfter));
        final Object dlReorderEdit = dlReorderType.getDeclaredConstructor().newInstance();
        setField(
                dlReorderEdit,
                dlReorderRef.memberName(),
                layerRefType.getDeclaredConstructor().newInstance());
        setField(dlReorderEdit, dlReorderBefore.memberName(), 0);
        setField(dlReorderEdit, dlReorderAfter.memberName(), 2);
        final SwingUndoDecoderRegistry.SwingDecodeResult dlReorderRes = registry.decode(resolver, dlReorderEdit);
        assertTrue(dlReorderRes.tier2());
        assertEquals(Optional.empty(), dlReorderRes.detail().targets().get(0).id());

        // 7) formatPointShapeFill & formatSourceRegionPsdLayer with throwing toString()
        final StaticSelector fillToStringSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill.to-string");
        final StaticSelector fillStrokeOpacitySel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill.stroke-opacity");
        final Class<?> throwingFillType = defineThrowingToStringPointShapeFillClass(
                loader, fillToStringSel.ownerInternalName(), fillStrokeOpacitySel.memberName());
        final Object throwingFill = throwingFillType.getDeclaredConstructor().newInstance();
        setField(throwingFill, "strokeOpacity", 0.75f);
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("STROKE_OPACITY_VALUE", "0.75")),
                SwingUndoDecoderSupport.formatValue(resolver, throwingFill));

        final StaticSelector psdToStringSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.to-string");
        final StaticSelector psdSourceImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.source-image");
        final StaticSelector psdLayerImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region-psd-layer.layer-image");
        final StaticSelector sourceImageTextSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-image.combo-box-text");
        final Class<?> sourceImageType = defineThrowingToStringBeanWithGetters(
                loader,
                sourceImageTextSel.ownerInternalName(),
                Map.of(sourceImageTextSel.memberName(), "Ljava/lang/String;"));
        final Object srcImage = instantiateBean(sourceImageType, Map.of(sourceImageTextSel.memberName(), "PSD_Safe"));
        final Class<?> throwingPsdType = defineThrowingToStringSourceRegionPsdLayerClass(
                loader,
                psdToStringSel.ownerInternalName(),
                returnDescriptor(psdSourceImgSel.descriptor()),
                returnDescriptor(psdLayerImgSel.descriptor()));
        final Object throwingPsd = throwingPsdType.getDeclaredConstructor().newInstance();
        setField(throwingPsd, "sourceImage", srcImage);
        assertEquals(Optional.of("PSD_Safe"), SwingUndoDecoderSupport.formatValue(resolver, throwingPsd));
    }

    @Test
    void movieTrackAndAnimeFadeDecodersMatchLiteralHostBytecodeLayout() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // Construct synthetic host classes directly from literal obfuscated class and field names
        // (no resolver.verifiedSelector reverse-lookup) to prevent circular verification.
        final StaticSelector movieTrackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final StaticSelector movieTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);
        final String trackIdRet = returnDescriptor(movieTrackIdSel.descriptor());
        final Class<?> trackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(trackIdRet));
        final Class<?> movieTrackType = defineSimpleBean(
                loader,
                "jp/noids/movie/track/IMvTrack",
                Map.of(movieTrackNameSel.memberName(), "Ljava/lang/String;", movieTrackIdSel.memberName(), trackIdRet));
        final Object trackObj = instantiateBean(
                movieTrackType,
                Map.of(
                        movieTrackNameSel.memberName(),
                        "Voice Track",
                        movieTrackIdSel.memberName(),
                        instantiateHostId(trackIdType, resolver, "Track_42")));

        // 1) jp/noids/movie/ui/track/edit/a/g -> trackStart (IMvTrack.getStart/setStart)
        final Class<?> literalStartEditClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/movie/ui/track/edit/a/g",
                "Move Track Start",
                Map.of("a", "Ljp/noids/movie/track/IMvTrack;", "b", "I", "c", "I"));
        final Object startEdit = literalStartEditClass.getDeclaredConstructor().newInstance();
        setField(startEdit, "a", trackObj);
        setField(startEdit, "b", 12);
        setField(startEdit, "c", 48);
        ((javax.swing.undo.UndoableEdit) startEdit).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult startRes = registry.decode(resolver, startEdit);
        assertTrue(startRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, startRes.detail().detailLevel());
        assertEquals("MOVIE_TRACK", startRes.detail().targets().get(0).type());
        assertEquals(
                HistoryChange.Operation.MOVE, startRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("trackStart"), startRes.detail().changes().get(0).property());
        assertEquals(Optional.of("12"), startRes.detail().changes().get(0).before());
        assertEquals(Optional.of("48"), startRes.detail().changes().get(0).after());

        // 2) jp/noids/movie/ui/track/edit/a/a -> trackDuration (IMvTrack.getDuration/setDuration)
        final Class<?> literalDurationEditClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/movie/ui/track/edit/a/a",
                "Resize Track Duration",
                Map.of("a", "Ljp/noids/movie/track/IMvTrack;", "b", "I", "c", "I"));
        final Object durationEdit =
                literalDurationEditClass.getDeclaredConstructor().newInstance();
        setField(durationEdit, "a", trackObj);
        setField(durationEdit, "b", 90);
        setField(durationEdit, "c", 180);
        ((javax.swing.undo.UndoableEdit) durationEdit).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult durationRes = registry.decode(resolver, durationEdit);
        assertTrue(durationRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, durationRes.detail().detailLevel());
        assertEquals("MOVIE_TRACK", durationRes.detail().targets().get(0).type());
        assertEquals(
                HistoryChange.Operation.SET,
                durationRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("trackDuration"),
                durationRes.detail().changes().get(0).property());
        assertEquals(Optional.of("90"), durationRes.detail().changes().get(0).before());
        assertEquals(Optional.of("180"), durationRes.detail().changes().get(0).after());

        // 3) jp/noids/movie/ui/track/edit/a/c -> trackBounds interleaved pairs:
        //    b=beforeStart, c=afterStart, d=beforeDuration, e=afterDuration, f=beforeOffset, g=afterOffset
        final Class<?> literalBoundsEditClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/movie/ui/track/edit/a/c",
                "Adjust Track Bounds",
                Map.of(
                        "a", "Ljp/noids/movie/track/IMvTrack;",
                        "b", "I",
                        "c", "I",
                        "d", "I",
                        "e", "I",
                        "f", "I",
                        "g", "I"));
        final Object boundsEdit =
                literalBoundsEditClass.getDeclaredConstructor().newInstance();
        setField(boundsEdit, "a", trackObj);
        setField(boundsEdit, "b", 10);
        setField(boundsEdit, "c", 20);
        setField(boundsEdit, "d", 100);
        setField(boundsEdit, "e", 150);
        setField(boundsEdit, "f", 5);
        setField(boundsEdit, "g", 15);
        ((javax.swing.undo.UndoableEdit) boundsEdit).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult boundsRes = registry.decode(resolver, boundsEdit);
        assertTrue(boundsRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, boundsRes.detail().detailLevel());
        assertEquals(
                Optional.of("trackBounds"), boundsRes.detail().changes().get(0).property());
        // MOVIE_TRACK_BOUNDS token argument order is (start, offset, duration)
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "10", "5", "100")),
                boundsRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "20", "15", "150")),
                boundsRes.detail().changes().get(0).after());

        // 4) jp/live2d/anime/ctrl/a/f -> sceneFade (b=beforeFadeIn, c=beforeFadeOut, d=afterFadeIn, e=afterFadeOut)
        final Class<?> literalAnimeFadeClass = defineLiteralUndoEdit(
                loader,
                "jp/live2d/anime/ctrl/a/f",
                "Edit Scene Fade",
                Map.of("a", "Ljp/noids/movie/scene/MvScene;", "b", "I", "c", "I", "d", "I", "e", "I"));
        final Object animeFadeEdit =
                literalAnimeFadeClass.getDeclaredConstructor().newInstance();
        setField(animeFadeEdit, "b", 100);
        setField(animeFadeEdit, "c", 200);
        setField(animeFadeEdit, "d", 300);
        setField(animeFadeEdit, "e", 400);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeRes = registry.decode(resolver, animeFadeEdit);
        assertTrue(fadeRes.tier2());
        assertEquals("SWING.ANIME", fadeRes.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeRes.detail().detailLevel());
        assertEquals("ANIME_SCENE", fadeRes.detail().targets().get(0).type());
        assertEquals(Optional.of("sceneFade"), fadeRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "100", "200")),
                fadeRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_SCENE_FADE", "300", "400")),
                fadeRes.detail().changes().get(0).after());
    }

    @Test
    void movieTrackStateEditSplitsVisibleAndEditableAndHandlesEdgeCases() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector movieTrackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final StaticSelector movieTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);
        final StaticSelector snapVisibleSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS);
        final StaticSelector snapEditableSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS);

        final String trackIdRet = returnDescriptor(movieTrackIdSel.descriptor());
        final Class<?> trackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(trackIdRet));
        final Class<?> movieTrackType = defineSimpleBean(
                loader,
                "jp/noids/movie/track/IMvTrack",
                Map.of(movieTrackNameSel.memberName(), "Ljava/lang/String;", movieTrackIdSel.memberName(), trackIdRet));
        final Object trackObj = instantiateBean(
                movieTrackType,
                Map.of(
                        movieTrackNameSel.memberName(),
                        "Voice Track",
                        movieTrackIdSel.memberName(),
                        instantiateHostId(trackIdType, resolver, "Track_42")));

        final Class<?> snapshotClass = defineClassWithFields(
                loader,
                "jp/noids/movie/ui/track/edit/a/f$a",
                "java/lang/Object",
                List.of(snapVisibleSel, snapEditableSel));
        final Class<?> markerEditClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/movie/ui/track/edit/a/f",
                "Track State",
                Map.of(
                        "a", "Ljp/noids/movie/track/IMvTrack;",
                        "b", "Ljp/noids/movie/ui/track/edit/a/f$a;",
                        "c", "Ljp/noids/movie/ui/track/edit/a/f$a;"));

        final String boolTrue = HistoryVocabulary.encodeBoolean(true);
        final String boolFalse = HistoryVocabulary.encodeBoolean(false);

        // 1) Visible-only toggle -> single structured "visible" change
        final Object visEdit = markerEditClass.getDeclaredConstructor().newInstance();
        final Object visBefore = snapshotClass.getDeclaredConstructor().newInstance();
        setField(visBefore, "a", true);
        setField(visBefore, "b", true);
        final Object visAfter = snapshotClass.getDeclaredConstructor().newInstance();
        setField(visAfter, "a", false);
        setField(visAfter, "b", true);
        setField(visEdit, "a", trackObj);
        setField(visEdit, "b", visBefore);
        setField(visEdit, "c", visAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult visRes = registry.decode(resolver, visEdit);
        assertTrue(visRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, visRes.detail().detailLevel());
        assertTrue(visRes.detail().degradationCode().isEmpty());
        assertEquals("MOVIE_TRACK", visRes.detail().targets().get(0).type());
        assertEquals(1, visRes.detail().changes().size());
        assertEquals(
                HistoryChange.Operation.SET, visRes.detail().changes().get(0).operation());
        assertEquals(Optional.of("visible"), visRes.detail().changes().get(0).property());
        assertEquals(Optional.of(boolTrue), visRes.detail().changes().get(0).before());
        assertEquals(Optional.of(boolFalse), visRes.detail().changes().get(0).after());

        // 2) Editable-only toggle -> single structured "editable" change
        final Object editOnly = markerEditClass.getDeclaredConstructor().newInstance();
        final Object edBefore = snapshotClass.getDeclaredConstructor().newInstance();
        setField(edBefore, "a", true);
        setField(edBefore, "b", false);
        final Object edAfter = snapshotClass.getDeclaredConstructor().newInstance();
        setField(edAfter, "a", true);
        setField(edAfter, "b", true);
        setField(editOnly, "a", trackObj);
        setField(editOnly, "b", edBefore);
        setField(editOnly, "c", edAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult edRes = registry.decode(resolver, editOnly);
        assertTrue(edRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, edRes.detail().detailLevel());
        assertEquals(1, edRes.detail().changes().size());
        assertEquals(Optional.of("editable"), edRes.detail().changes().get(0).property());
        assertEquals(Optional.of(boolFalse), edRes.detail().changes().get(0).before());
        assertEquals(Optional.of(boolTrue), edRes.detail().changes().get(0).after());

        // 3) Both visible and editable changed -> two structured changes
        final Object bothEdit = markerEditClass.getDeclaredConstructor().newInstance();
        final Object bothAfter = snapshotClass.getDeclaredConstructor().newInstance();
        setField(bothAfter, "a", false);
        setField(bothAfter, "b", false);
        setField(bothEdit, "a", trackObj);
        setField(bothEdit, "b", visBefore);
        setField(bothEdit, "c", bothAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult bothRes = registry.decode(resolver, bothEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, bothRes.detail().detailLevel());
        assertEquals(2, bothRes.detail().changes().size());
        assertEquals(Optional.of("visible"), bothRes.detail().changes().get(0).property());
        assertEquals(Optional.of(boolTrue), bothRes.detail().changes().get(0).before());
        assertEquals(Optional.of(boolFalse), bothRes.detail().changes().get(0).after());
        assertEquals(Optional.of("editable"), bothRes.detail().changes().get(1).property());
        assertEquals(Optional.of(boolTrue), bothRes.detail().changes().get(1).before());
        assertEquals(Optional.of(boolFalse), bothRes.detail().changes().get(1).after());

        // 4) Unchanged snapshot -> fallback to both visible and editable to avoid empty changes
        final Object sameEdit = markerEditClass.getDeclaredConstructor().newInstance();
        setField(sameEdit, "a", trackObj);
        setField(sameEdit, "b", visBefore);
        setField(sameEdit, "c", visBefore);

        final SwingUndoDecoderRegistry.SwingDecodeResult sameRes = registry.decode(resolver, sameEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, sameRes.detail().detailLevel());
        assertEquals(2, sameRes.detail().changes().size());
        assertEquals(Optional.of("visible"), sameRes.detail().changes().get(0).property());
        assertEquals(Optional.of("editable"), sameRes.detail().changes().get(1).property());

        // 5) Missing after snapshot -> PARTIAL with diagnostic code and before-only changes
        final Object partialEdit = markerEditClass.getDeclaredConstructor().newInstance();
        setField(partialEdit, "a", trackObj);
        setField(partialEdit, "b", visBefore);

        final SwingUndoDecoderRegistry.SwingDecodeResult partialRes = registry.decode(resolver, partialEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, partialRes.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.movie.marker-partial"),
                partialRes.detail().degradationCode());
        assertEquals(2, partialRes.detail().changes().size());
        assertEquals(
                Optional.of("visible"), partialRes.detail().changes().get(0).property());
        assertEquals(Optional.of(boolTrue), partialRes.detail().changes().get(0).before());
        assertTrue(partialRes.detail().changes().get(0).after().isEmpty());
        assertEquals(
                Optional.of("editable"), partialRes.detail().changes().get(1).property());
        assertEquals(Optional.of(boolTrue), partialRes.detail().changes().get(1).before());
        assertTrue(partialRes.detail().changes().get(1).after().isEmpty());
    }

    @Test
    void swingReorderDecodersMatchLiteralHostBytecodeLayout() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // Construct synthetic host reorder edits directly from literal obfuscated class and field
        // names (d = before-index, c = after-index, matching host <init>/redo()/undo() bytecode)
        // without resolver.verifiedSelector reverse-lookup to prevent circular verification.

        // 1) SwingAtlasEditorUndoDecoder: com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m$a
        final Class<?> literalAtlasReorderClass = defineLiteralUndoEdit(
                loader,
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m$a",
                "Reorder Atlas Layer",
                Map.of(
                        "a", "Ljp/noids/design/layer/core/ContainerLayer;",
                        "b", "Ljp/noids/design/layer/core/LayerRef;",
                        "c", "I",
                        "d", "I"));
        final Object atlasReorderEdit =
                literalAtlasReorderClass.getDeclaredConstructor().newInstance();
        setField(atlasReorderEdit, "d", 1);
        setField(atlasReorderEdit, "c", 4);
        final SwingUndoDecoderRegistry.SwingDecodeResult atlasRes = registry.decode(resolver, atlasReorderEdit);
        assertTrue(atlasRes.tier2());
        assertEquals("SWING.ATLAS_EDITOR", atlasRes.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, atlasRes.detail().detailLevel());
        assertEquals("ATLAS_LAYER", atlasRes.detail().targets().get(0).type());
        assertEquals(Optional.of("4"), atlasRes.detail().targets().get(0).id());
        assertEquals(
                HistoryChange.Operation.MOVE, atlasRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("layerIndex"), atlasRes.detail().changes().get(0).property());
        assertEquals(Optional.of("1"), atlasRes.detail().changes().get(0).before());
        assertEquals(Optional.of("4"), atlasRes.detail().changes().get(0).after());

        // 2) SwingDesignLayerUndoDecoder: jp/noids/design/layer/b/m$a
        final Class<?> literalDesignLayerReorderClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/design/layer/b/m$a",
                "Reorder Design Layer",
                Map.of(
                        "a", "Ljp/noids/design/layer/core/ContainerLayer;",
                        "b", "Ljp/noids/design/layer/core/LayerRef;",
                        "c", "I",
                        "d", "I"));
        final Object designLayerReorderEdit =
                literalDesignLayerReorderClass.getDeclaredConstructor().newInstance();
        setField(designLayerReorderEdit, "d", 1);
        setField(designLayerReorderEdit, "c", 3);
        final SwingUndoDecoderRegistry.SwingDecodeResult dlRes = registry.decode(resolver, designLayerReorderEdit);
        assertTrue(dlRes.tier2());
        assertEquals("SWING.DESIGN_LAYER", dlRes.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, dlRes.detail().detailLevel());
        assertEquals("DESIGN_LAYER", dlRes.detail().targets().get(0).type());
        assertEquals(
                HistoryChange.Operation.SET, dlRes.detail().changes().get(0).operation());
        assertEquals(Optional.of("layerOrder"), dlRes.detail().changes().get(0).property());
        assertEquals(Optional.of("1"), dlRes.detail().changes().get(0).before());
        assertEquals(Optional.of("3"), dlRes.detail().changes().get(0).after());

        // 3) SwingMovieEditorUndoDecoder: jp/noids/movie/ui/g/p$a
        final StaticSelector movieTrackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final StaticSelector movieTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);
        final String trackIdRet = returnDescriptor(movieTrackIdSel.descriptor());
        final Class<?> trackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(trackIdRet));
        final Class<?> movieTrackType = defineSimpleBean(
                loader,
                "jp/noids/movie/track/IMvTrack",
                Map.of(movieTrackNameSel.memberName(), "Ljava/lang/String;", movieTrackIdSel.memberName(), trackIdRet));
        final Object trackObj = instantiateBean(
                movieTrackType,
                Map.of(
                        movieTrackNameSel.memberName(),
                        "Voice Track",
                        movieTrackIdSel.memberName(),
                        instantiateHostId(trackIdType, resolver, "Track_42")));
        final Class<?> literalMovieReorderClass = defineLiteralUndoEdit(
                loader,
                "jp/noids/movie/ui/g/p$a",
                "Reorder Movie Track",
                Map.of(
                        "a", "Ljp/noids/movie/track/MvTrack_Group;",
                        "b", "Ljp/noids/movie/track/IMvTrack;",
                        "c", "I",
                        "d", "I"));
        final Object movieReorderEdit =
                literalMovieReorderClass.getDeclaredConstructor().newInstance();
        setField(movieReorderEdit, "b", trackObj);
        setField(movieReorderEdit, "d", 2);
        setField(movieReorderEdit, "c", 5);
        final SwingUndoDecoderRegistry.SwingDecodeResult movieRes = registry.decode(resolver, movieReorderEdit);
        assertTrue(movieRes.tier2());
        assertEquals("SWING.MOVIE_EDITOR", movieRes.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, movieRes.detail().detailLevel());
        assertEquals("MOVIE_TRACK", movieRes.detail().targets().get(0).type());
        assertEquals(Optional.of("Track_42"), movieRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Voice Track"), movieRes.detail().targets().get(0).displayName());
        assertEquals(
                HistoryChange.Operation.SET, movieRes.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("trackOrder"), movieRes.detail().changes().get(0).property());
        assertEquals(Optional.of("2"), movieRes.detail().changes().get(0).before());
        assertEquals(Optional.of("5"), movieRes.detail().changes().get(0).after());
    }

    private static Class<?> defineLiteralUndoEdit(
            final DynamicClassLoader loader,
            final String internalName,
            final String presentationName,
            final Map<String, String> fields) {
        for (final String desc : fields.values()) {
            ensureDescriptorTypeDefined(loader, desc);
        }
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        emitDefaultCtor(cw, "javax/swing/undo/AbstractUndoableEdit");
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            cw.visitField(Opcodes.ACC_PUBLIC, field.getKey(), field.getValue(), null, null)
                    .visitEnd();
        }
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getPresentationName", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitLdcInsn(presentationName);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @Test
    void swingUiCoreDecodesNonScalarCellsCoreStateAndBoundedTableBatchGroups() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1) Non-scalar table cell (E$c) with File and LDColor host summary
        final StaticSelector cellClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class");
        final StaticSelector cellRowSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row");
        final StaticSelector cellColSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column");
        final StaticSelector cellBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before");
        final StaticSelector cellAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after");
        final Class<?> cellClass = defineUndoEditWithFields(
                loader,
                cellClassSel.ownerInternalName(),
                "Table Cell",
                List.of(cellRowSel, cellColSel, cellBeforeSel, cellAfterSel));

        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");
        final Class<?> colorType = defineFloatGettersBean(
                loader,
                redSel.ownerInternalName(),
                List.of(redSel.memberName(), greenSel.memberName(), blueSel.memberName(), alphaSel.memberName()));
        final Object colorVal = instantiateFloatBean(
                colorType,
                Map.of(
                        redSel.memberName(), 0.25f,
                        greenSel.memberName(), 0.5f,
                        blueSel.memberName(), 1.0f,
                        alphaSel.memberName(), 1.0f));

        final Object nonScalarCell = cellClass.getDeclaredConstructor().newInstance();
        setField(nonScalarCell, cellRowSel.memberName(), 2);
        setField(nonScalarCell, cellColSel.memberName(), 4);
        setField(nonScalarCell, cellBeforeSel.memberName(), new java.io.File("/tmp/before.png"));
        setField(nonScalarCell, cellAfterSel.memberName(), colorVal);

        final SwingUndoDecoderRegistry.SwingDecodeResult cellRes = registry.decode(resolver, nonScalarCell);
        assertTrue(cellRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, cellRes.detail().detailLevel());
        assertEquals(Optional.of("2:4"), cellRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("before.png"), cellRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of("rgba(0.25,0.5,1.0,1.0)"),
                cellRes.detail().changes().get(0).after());

        // 2) Core state (jp/noids/ui/l/e) with jp/noids/ui/l/d host summary target and before/after values
        final StaticSelector stateClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class");
        final StaticSelector stateTargetSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target");
        final StaticSelector stateBeforeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before");
        final StaticSelector stateAfterSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after");
        defineInterface(loader, internalFromDescriptor(stateTargetSel.descriptor()));
        final Class<?> stateClass = defineUndoEditWithFields(
                loader,
                stateClassSel.ownerInternalName(),
                "Core State",
                List.of(stateTargetSel, stateBeforeSel, stateAfterSel));
        final StaticSelector affineSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.affine-transform.create-inverse");
        final Class<?> affineType = defineAffineTransformSubclass(
                loader, affineSel.ownerInternalName(), internalFromDescriptor(stateTargetSel.descriptor()));
        final Object stateTarget = affineType.getDeclaredConstructor().newInstance();
        final Object stateBefore = affineType.getDeclaredConstructor().newInstance();
        final Object stateAfter = affineType.getDeclaredConstructor().newInstance();
        ((java.awt.geom.AffineTransform) stateAfter).setToTranslation(5.0, 6.0);

        final Object coreStateEdit = stateClass.getDeclaredConstructor().newInstance();
        setField(coreStateEdit, stateTargetSel.memberName(), stateTarget);
        setField(coreStateEdit, stateBeforeSel.memberName(), stateBefore);
        setField(coreStateEdit, stateAfterSel.memberName(), stateAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult stateRes = registry.decode(resolver, coreStateEdit);
        assertTrue(stateRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, stateRes.detail().detailLevel());
        assertEquals("SWING_STATE", stateRes.detail().targets().get(0).type());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                stateRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of("[1.0,0.0,5.0;0.0,1.0,6.0]"),
                stateRes.detail().changes().get(0).after());

        // 3) Table batch (E$e): populated -> HistoryGroup; empty -> PARTIAL; oversized/cyclic -> truncated PARTIAL
        final StaticSelector batchClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.class");
        final StaticSelector batchEditsSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.edits");
        final Class<?> batchClass = defineUndoEditWithFields(
                loader, batchClassSel.ownerInternalName(), "Table Batch", List.of(batchEditsSel));

        final Object cellTwo = cellClass.getDeclaredConstructor().newInstance();
        setField(cellTwo, cellRowSel.memberName(), 0);
        setField(cellTwo, cellColSel.memberName(), 1);
        setField(cellTwo, cellBeforeSel.memberName(), "x");
        setField(cellTwo, cellAfterSel.memberName(), "y");

        final Object populatedBatch = batchClass.getDeclaredConstructor().newInstance();
        setField(populatedBatch, batchEditsSel.memberName(), new ArrayList<>(List.of(nonScalarCell, cellTwo)));
        final SwingUndoDecoderRegistry.SwingDecodeResult batchRes = registry.decode(resolver, populatedBatch);
        assertTrue(batchRes.tier2());
        assertEquals("SWING.SWING_UI", batchRes.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, batchRes.detail().detailLevel());
        assertTrue(batchRes.detail().group().isPresent());
        final HistoryGroup batchGroup = batchRes.detail().group().orElseThrow();
        assertEquals(2, batchGroup.observedChildCount());
        assertEquals(2, batchGroup.children().size());
        assertFalse(batchGroup.truncated());
        assertEquals(
                "SWING_TABLE_CELL",
                batchGroup.children().get(0).targets().get(0).type());
        assertEquals(
                Optional.of("0:1"),
                batchGroup.children().get(1).targets().get(0).id());

        // Empty batch preserves PARTIAL degradation
        final Object emptyBatch = batchClass.getDeclaredConstructor().newInstance();
        setField(emptyBatch, batchEditsSel.memberName(), new ArrayList<>());
        final SwingUndoDecoderRegistry.SwingDecodeResult emptyBatchRes = registry.decode(resolver, emptyBatch);
        assertTrue(emptyBatchRes.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, emptyBatchRes.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.swing-ui.batch-partial"),
                emptyBatchRes.detail().degradationCode());

        // Oversized batch (> MAX_CHILDREN) sets truncated=true and compound-partial
        final List<Object> oversized = new ArrayList<>();
        for (int i = 0; i < SwingUndoDecoderRegistry.MAX_CHILDREN + 5; i++) {
            final Object c = cellClass.getDeclaredConstructor().newInstance();
            setField(c, cellRowSel.memberName(), i);
            setField(c, cellColSel.memberName(), 0);
            setField(c, cellBeforeSel.memberName(), i);
            setField(c, cellAfterSel.memberName(), i + 1);
            oversized.add(c);
        }
        final Object oversizedBatch = batchClass.getDeclaredConstructor().newInstance();
        setField(oversizedBatch, batchEditsSel.memberName(), oversized);
        final SwingUndoDecoderRegistry.SwingDecodeResult oversizedRes = registry.decode(resolver, oversizedBatch);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, oversizedRes.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.compound-partial"),
                oversizedRes.detail().degradationCode());
        assertTrue(oversizedRes.detail().group().orElseThrow().truncated());
        assertEquals(
                SwingUndoDecoderRegistry.MAX_CHILDREN,
                oversizedRes.detail().group().orElseThrow().children().size());

        // Cyclic batch terminates with depth-or-node-limit and truncated=true
        final Object cyclicBatch = batchClass.getDeclaredConstructor().newInstance();
        final List<Object> cycle = new ArrayList<>();
        cycle.add(cyclicBatch);
        setField(cyclicBatch, batchEditsSel.memberName(), cycle);
        final SwingUndoDecoderRegistry.SwingDecodeResult cyclicRes = registry.decode(resolver, cyclicBatch);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cyclicRes.detail().detailLevel());
        assertTrue(cyclicRes.detail().group().orElseThrow().truncated());
        assertEquals(
                Optional.of("history.swing.depth-or-node-limit"),
                cyclicRes.detail().group().orElseThrow().children().get(0).degradationCode());
    }

    private SwingUndoDecoderRegistry.SwingDecodeResult decodeLegacyWithSlots(
            final DynamicClassLoader loader,
            final VerifiedMemberResolver resolver,
            final String slug,
            final Map<String, Object> fieldValues)
            throws Exception {
        final String prefix = "cubism.editor-swing-history.domain.legacy-ui." + slug;
        final StaticSelector classSel = resolver.verifiedSelector(prefix + ".class");
        final List<StaticSelector> slots = legacySlots(resolver, slug);
        final Class<?> editClass = defineUndoEditWithFields(loader, classSel.ownerInternalName(), slug, slots);
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        for (final Map.Entry<String, Object> entry : fieldValues.entrySet()) {
            setField(edit, entry.getKey(), entry.getValue());
        }
        return registry.decode(resolver, edit);
    }

    private static Class<?> defineAffineTransformSubclass(
            final DynamicClassLoader loader, final String internalName, final String... interfaces) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/awt/geom/AffineTransform", interfaces);
        emitDefaultCtor(cw, "java/awt/geom/AffineTransform");
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "createInverse", "()Ljava/awt/geom/AffineTransform;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringPoint2DSubclass(
            final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/awt/geom/Point2D$Double", null);
        emitDefaultCtor(cw, "java/awt/geom/Point2D$Double");
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/AssertionError");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("Host Object.toString() must never be invoked");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/AssertionError", "<init>", "(Ljava/lang/Object;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineIColorClass(
            final DynamicClassLoader loader, final String internalName, final String colorDesc) {
        ensureDescriptorTypeDefined(loader, "Ljp/noids/framework/range/b;");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "colorValue", colorDesc, null, null).visitEnd();
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "getColor", "(Ljp/noids/framework/range/b;)" + colorDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "colorValue", colorDesc);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> definePaintXsClass(final DynamicClassLoader loader, final String internalName) {
        ensureDescriptorTypeDefined(loader, "Ljp/noids/framework/range/b;");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "paintValue", "Ljava/awt/Paint;", null, null)
                .visitEnd();
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "getPaint", "(Ljp/noids/framework/range/b;)Ljava/awt/Paint;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "paintValue", "Ljava/awt/Paint;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBaseCreatorEntClass(
            final DynamicClassLoader loader,
            final String internalName,
            final String baseIdDesc,
            final String creatorDesc) {
        ensureDescriptorTypeDefined(loader, baseIdDesc);
        ensureDescriptorTypeDefined(loader, creatorDesc);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "baseId", baseIdDesc, null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "creator", creatorDesc, null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "opacity", "F", null, null).visitEnd();

        final MethodVisitor mvId = cw.visitMethod(Opcodes.ACC_PUBLIC, "getBaseDataID", "()" + baseIdDesc, null, null);
        mvId.visitCode();
        mvId.visitVarInsn(Opcodes.ALOAD, 0);
        mvId.visitFieldInsn(Opcodes.GETFIELD, internalName, "baseId", baseIdDesc);
        mvId.visitInsn(Opcodes.ARETURN);
        mvId.visitMaxs(0, 0);
        mvId.visitEnd();

        final MethodVisitor mvCreator =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getBaseDataCreator", "()" + creatorDesc, null, null);
        mvCreator.visitCode();
        mvCreator.visitVarInsn(Opcodes.ALOAD, 0);
        mvCreator.visitFieldInsn(Opcodes.GETFIELD, internalName, "creator", creatorDesc);
        mvCreator.visitInsn(Opcodes.ARETURN);
        mvCreator.visitMaxs(0, 0);
        mvCreator.visitEnd();

        final MethodVisitor mvOpacity = cw.visitMethod(Opcodes.ACC_PUBLIC, "getOpacity", "()F", null, null);
        mvOpacity.visitCode();
        mvOpacity.visitVarInsn(Opcodes.ALOAD, 0);
        mvOpacity.visitFieldInsn(Opcodes.GETFIELD, internalName, "opacity", "F");
        mvOpacity.visitInsn(Opcodes.FRETURN);
        mvOpacity.visitMaxs(0, 0);
        mvOpacity.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Object instantiateBaseCreatorEnt(final Class<?> type, final Object baseId, final float opacity)
            throws Exception {
        final Object instance = type.getDeclaredConstructor().newInstance();
        setField(instance, "baseId", baseId);
        setField(instance, "opacity", opacity);
        return instance;
    }

    private static Class<?> defineInterface(final DynamicClassLoader loader, final String internalName) {
        final String binaryName = internalName.replace('/', '.');
        try {
            return loader.loadClass(binaryName);
        } catch (ClassNotFoundException ignored) {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    internalName,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitEnd();
            return loader.define(binaryName, cw.toByteArray());
        }
    }

    private static Class<?> definePointShapeFillClass(
            final DynamicClassLoader loader,
            final String internalName,
            final String strokeOpacityGetter,
            final String... interfaces) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", interfaces);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "text", "Ljava/lang/String;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "strokeOpacity", "F", null, null).visitEnd();

        final MethodVisitor mvStr = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        mvStr.visitCode();
        mvStr.visitVarInsn(Opcodes.ALOAD, 0);
        mvStr.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        mvStr.visitInsn(Opcodes.ARETURN);
        mvStr.visitMaxs(0, 0);
        mvStr.visitEnd();

        final MethodVisitor mvOp = cw.visitMethod(Opcodes.ACC_PUBLIC, strokeOpacityGetter, "()F", null, null);
        mvOp.visitCode();
        mvOp.visitVarInsn(Opcodes.ALOAD, 0);
        mvOp.visitFieldInsn(Opcodes.GETFIELD, internalName, "strokeOpacity", "F");
        mvOp.visitInsn(Opcodes.FRETURN);
        mvOp.visitMaxs(0, 0);
        mvOp.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> definePointShapeFillPointClass(
            final DynamicClassLoader loader,
            final String internalName,
            final String parentDesc,
            final String parentGetter,
            final String weightGetter) {
        ensureDescriptorTypeDefined(loader, parentDesc);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "parent", "Ljava/lang/Object;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "weight", "D", null, null).visitEnd();

        final MethodVisitor mvParent = cw.visitMethod(Opcodes.ACC_PUBLIC, parentGetter, "()" + parentDesc, null, null);
        mvParent.visitCode();
        mvParent.visitVarInsn(Opcodes.ALOAD, 0);
        mvParent.visitFieldInsn(Opcodes.GETFIELD, internalName, "parent", "Ljava/lang/Object;");
        mvParent.visitTypeInsn(Opcodes.CHECKCAST, internalFromDescriptor(parentDesc));
        mvParent.visitInsn(Opcodes.ARETURN);
        mvParent.visitMaxs(0, 0);
        mvParent.visitEnd();

        final MethodVisitor mvWeight = cw.visitMethod(Opcodes.ACC_PUBLIC, weightGetter, "()D", null, null);
        mvWeight.visitCode();
        mvWeight.visitVarInsn(Opcodes.ALOAD, 0);
        mvWeight.visitFieldInsn(Opcodes.GETFIELD, internalName, "weight", "D");
        mvWeight.visitInsn(Opcodes.DRETURN);
        mvWeight.visitMaxs(0, 0);
        mvWeight.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineSourceRegionPsdLayerClass(
            final DynamicClassLoader loader,
            final String internalName,
            final String sourceImageDesc,
            final String layerImageDesc) {
        ensureDescriptorTypeDefined(loader, sourceImageDesc);
        ensureDescriptorTypeDefined(loader, layerImageDesc);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, "text", "Ljava/lang/String;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "sourceImage", sourceImageDesc, null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "layerImage", layerImageDesc, null, null)
                .visitEnd();

        final MethodVisitor mvStr = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        mvStr.visitCode();
        mvStr.visitVarInsn(Opcodes.ALOAD, 0);
        mvStr.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        mvStr.visitInsn(Opcodes.ARETURN);
        mvStr.visitMaxs(0, 0);
        mvStr.visitEnd();

        final MethodVisitor mvSrc =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getSourceImage", "()" + sourceImageDesc, null, null);
        mvSrc.visitCode();
        mvSrc.visitVarInsn(Opcodes.ALOAD, 0);
        mvSrc.visitFieldInsn(Opcodes.GETFIELD, internalName, "sourceImage", sourceImageDesc);
        mvSrc.visitInsn(Opcodes.ARETURN);
        mvSrc.visitMaxs(0, 0);
        mvSrc.visitEnd();

        final MethodVisitor mvImg =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getSourceRegionImage", "()" + layerImageDesc, null, null);
        mvImg.visitCode();
        mvImg.visitVarInsn(Opcodes.ALOAD, 0);
        mvImg.visitFieldInsn(Opcodes.GETFIELD, internalName, "layerImage", layerImageDesc);
        mvImg.visitInsn(Opcodes.ARETURN);
        mvImg.visitMaxs(0, 0);
        mvImg.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineSubclassBean(
            final DynamicClassLoader loader, final String internalName, final String superInternalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        emitDefaultCtor(cw, superInternalName);
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static void emitThrowingToString(final ClassWriter cw) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/AssertionError");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("Host Object.toString() must not be invoked");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/AssertionError", "<init>", "(Ljava/lang/Object;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static Class<?> defineThrowingToStringBean(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringBeanWithGetters(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> getters) {
        for (final String desc : getters.values()) {
            ensureDescriptorTypeDefined(loader, desc);
        }
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        for (final Map.Entry<String, String> entry : getters.entrySet()) {
            final String fieldName = "f_" + entry.getKey();
            final String desc = entry.getValue();
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, desc, null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, entry.getKey(), "()" + desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, desc);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingGettersSubclass(
            final DynamicClassLoader loader,
            final String internalName,
            final String superInternalName,
            final Map<String, String> throwingGetters) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        emitDefaultCtor(cw, superInternalName);
        emitThrowingToString(cw);
        for (final Map.Entry<String, String> entry : throwingGetters.entrySet()) {
            final MethodVisitor mv =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, entry.getKey(), "()" + entry.getValue(), null, null);
            mv.visitCode();
            mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn(entry.getKey() + " exploded");
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @Test
    void movieEditorEffectMembershipDecodesEffectIdentityAndParentTrackContext() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector effectEditClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.class");
        final StaticSelector effectTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.track");
        final StaticSelector effectObjSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.effect");
        final StaticSelector effectIndexSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.index");
        final StaticSelector effectAddedSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.added");

        final StaticSelector trackIdSel = resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);
        final StaticSelector trackNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);
        final String trackIdRet = returnDescriptor(trackIdSel.descriptor());
        final Class<?> trackIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(trackIdRet));
        final Class<?> trackType = defineThrowingToStringBeanWithGetters(
                loader,
                trackNameSel.ownerInternalName(),
                Map.of(trackNameSel.memberName(), "Ljava/lang/String;", trackIdSel.memberName(), trackIdRet));

        final StaticSelector effectIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EFFECT_ID_ALIAS);
        final StaticSelector effectNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EFFECT_NAME_ALIAS);
        final String effectIdRet = returnDescriptor(effectIdSel.descriptor());
        final Class<?> effectIdType =
                defineThrowingToStringHostIdSubclass(loader, resolver, internalFromDescriptor(effectIdRet));
        final Class<?> effectType = defineThrowingToStringBeanWithGetters(
                loader,
                effectNameSel.ownerInternalName(),
                Map.of(effectNameSel.memberName(), "Ljava/lang/String;", effectIdSel.memberName(), effectIdRet));
        final Class<?> throwingEffectType = defineThrowingGettersSubclass(
                loader,
                effectNameSel.ownerInternalName() + "$Throwing",
                effectNameSel.ownerInternalName(),
                Map.of(effectNameSel.memberName(), "Ljava/lang/String;", effectIdSel.memberName(), effectIdRet));

        final Class<?> effectEditClass = defineUndoEditWithFields(
                loader,
                effectEditClassSel.ownerInternalName(),
                "Raw Effect Membership Edit",
                List.of(effectTrackSel, effectObjSel, effectIndexSel, effectAddedSel));

        final Object parentTrack = trackType.getDeclaredConstructor().newInstance();
        setField(parentTrack, "f_" + trackNameSel.memberName(), "Main Video Track");
        setField(parentTrack, "f_" + trackIdSel.memberName(), instantiateHostId(trackIdType, resolver, "Track_42"));

        final Object effect = effectType.getDeclaredConstructor().newInstance();
        setField(effect, "f_" + effectNameSel.memberName(), "Gaussian Blur");
        setField(effect, "f_" + effectIdSel.memberName(), instantiateHostId(effectIdType, resolver, "Effect_7"));

        // 1) ADD effect with parent track context (throwing toString on all host objects)
        final Object addEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(addEdit, effectTrackSel.memberName(), parentTrack);
        setField(addEdit, effectObjSel.memberName(), effect);
        setField(addEdit, effectIndexSel.memberName(), 2);
        setField(addEdit, effectAddedSel.memberName(), true);

        final SwingUndoDecoderRegistry.SwingDecodeResult addResult = registry.decode(resolver, addEdit);
        assertTrue(addResult.tier2());
        assertEquals("SWING.MOVIE_EDITOR", addResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, addResult.detail().detailLevel());
        assertEquals(2, addResult.detail().targets().size());
        assertEquals("MOVIE_EFFECT", addResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Effect_7"), addResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Gaussian Blur"),
                addResult.detail().targets().get(0).displayName());
        assertEquals("MOVIE_TRACK", addResult.detail().targets().get(1).type());
        assertEquals(
                Optional.of("Track_42"), addResult.detail().targets().get(1).id());
        assertEquals(
                Optional.of("Main Video Track"),
                addResult.detail().targets().get(1).displayName());
        assertEquals(1, addResult.detail().changes().size());
        assertEquals(
                HistoryChange.Operation.ADD, addResult.detail().changes().get(0).operation());
        assertEquals(Optional.of(0), addResult.detail().changes().get(0).targetIndex());
        assertEquals(
                Optional.of("effectIndex"), addResult.detail().changes().get(0).property());
        assertEquals(Optional.empty(), addResult.detail().changes().get(0).before());
        assertEquals(Optional.of("2"), addResult.detail().changes().get(0).after());

        // 2) REMOVE effect with parent track context
        final Object removeEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(removeEdit, effectTrackSel.memberName(), parentTrack);
        setField(removeEdit, effectObjSel.memberName(), effect);
        setField(removeEdit, effectIndexSel.memberName(), 2);
        setField(removeEdit, effectAddedSel.memberName(), false);

        final SwingUndoDecoderRegistry.SwingDecodeResult removeResult = registry.decode(resolver, removeEdit);
        assertTrue(removeResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, removeResult.detail().detailLevel());
        assertEquals(2, removeResult.detail().targets().size());
        assertEquals("MOVIE_EFFECT", removeResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Effect_7"), removeResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Gaussian Blur"),
                removeResult.detail().targets().get(0).displayName());
        assertEquals("MOVIE_TRACK", removeResult.detail().targets().get(1).type());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                removeResult.detail().changes().get(0).operation());
        assertEquals(Optional.of("2"), removeResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), removeResult.detail().changes().get(0).after());

        // 3) Valid effect with null parent track -> FULL with only primary MOVIE_EFFECT target
        final Object noTrackEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(noTrackEdit, effectObjSel.memberName(), effect);
        setField(noTrackEdit, effectIndexSel.memberName(), 0);
        setField(noTrackEdit, effectAddedSel.memberName(), true);

        final SwingUndoDecoderRegistry.SwingDecodeResult noTrackResult = registry.decode(resolver, noTrackEdit);
        assertTrue(noTrackResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, noTrackResult.detail().detailLevel());
        assertEquals(1, noTrackResult.detail().targets().size());
        assertEquals("MOVIE_EFFECT", noTrackResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Effect_7"), noTrackResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Gaussian Blur"),
                noTrackResult.detail().targets().get(0).displayName());

        // 4) Null EFFECT_EFFECT with non-null parent track -> PARTIAL without copying parent track identity
        final Object nullEffectEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(nullEffectEdit, effectTrackSel.memberName(), parentTrack);
        setField(nullEffectEdit, effectIndexSel.memberName(), 1);
        setField(nullEffectEdit, effectAddedSel.memberName(), true);

        final SwingUndoDecoderRegistry.SwingDecodeResult nullEffectResult = registry.decode(resolver, nullEffectEdit);
        assertTrue(nullEffectResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, nullEffectResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.movie-editor.effect-partial"),
                nullEffectResult.detail().degradationCode());
        assertEquals(2, nullEffectResult.detail().targets().size());
        assertEquals("MOVIE_EFFECT", nullEffectResult.detail().targets().get(0).type());
        assertEquals(
                Optional.empty(), nullEffectResult.detail().targets().get(0).id());
        assertEquals(
                Optional.empty(), nullEffectResult.detail().targets().get(0).displayName());
        assertEquals("MOVIE_TRACK", nullEffectResult.detail().targets().get(1).type());
        assertEquals(
                Optional.of("Track_42"),
                nullEffectResult.detail().targets().get(1).id());

        // 5) Throwing effect getters -> PARTIAL without copying parent track identity
        final Object throwingEffectEdit =
                effectEditClass.getDeclaredConstructor().newInstance();
        setField(throwingEffectEdit, effectTrackSel.memberName(), parentTrack);
        setField(
                throwingEffectEdit,
                effectObjSel.memberName(),
                throwingEffectType.getDeclaredConstructor().newInstance());
        setField(throwingEffectEdit, effectIndexSel.memberName(), 1);
        setField(throwingEffectEdit, effectAddedSel.memberName(), false);

        final SwingUndoDecoderRegistry.SwingDecodeResult throwingEffectResult =
                registry.decode(resolver, throwingEffectEdit);
        assertTrue(throwingEffectResult.tier2());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, throwingEffectResult.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.movie-editor.effect-partial"),
                throwingEffectResult.detail().degradationCode());
        assertEquals(
                "MOVIE_EFFECT", throwingEffectResult.detail().targets().get(0).type());
        assertEquals(
                Optional.empty(), throwingEffectResult.detail().targets().get(0).id());
        assertEquals(
                Optional.empty(), throwingEffectResult.detail().targets().get(0).displayName());
    }

    @Test
    void movieEditorEffectSettingsDecodesFullAndPartialWithoutLeakingToString() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector effectClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.class");
        final StaticSelector effectTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.track");
        final StaticSelector effectBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.before");
        final StaticSelector effectAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.after");

        final StaticSelector xyFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.xy");
        final StaticSelector scaleXFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.scale-x");
        final StaticSelector scaleYFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.scale-y");
        final StaticSelector rotateFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.rotate");
        final StaticSelector anchorXyFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.anchor-xy");
        final StaticSelector shearFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.shear");

        final StaticSelector ptMinXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-x");
        final StaticSelector ptMaxXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-x");
        final StaticSelector ptMinYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-y");
        final StaticSelector ptMaxYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-y");
        final StaticSelector ptKeyFramesSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.key-frames");

        final StaticSelector fMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector fMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector fKeyFramesSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");

        final Class<?> mvAttrPtType = defineThrowingToStringBeanWithTypedGetters(
                loader,
                ptMinXSel.ownerInternalName(),
                Map.of(
                        ptMinXSel.memberName(), "D",
                        ptMaxXSel.memberName(), "D",
                        ptMinYSel.memberName(), "D",
                        ptMaxYSel.memberName(), "D",
                        ptKeyFramesSel.memberName(), "[I"));
        final Class<?> mvAttrFType = defineThrowingToStringBeanWithTypedGetters(
                loader,
                fMinSel.ownerInternalName(),
                Map.of(
                        fMinSel.memberName(), "D",
                        fMaxSel.memberName(), "D",
                        fKeyFramesSel.memberName(), "[I"));
        final Class<?> visualStateType = defineClassWithFields(
                loader,
                xyFieldSel.ownerInternalName(),
                "java/lang/Object",
                List.of(xyFieldSel, scaleXFieldSel, scaleYFieldSel, rotateFieldSel, anchorXyFieldSel, shearFieldSel));
        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                effectClassSel.ownerInternalName(),
                "Effect Settings",
                List.of(effectTrackSel, effectBeforeSel, effectAfterSel));

        final Object xyBefore = mvAttrPtType.getDeclaredConstructor().newInstance();
        setField(xyBefore, "f_" + ptMinXSel.memberName(), 0.0);
        setField(xyBefore, "f_" + ptMaxXSel.memberName(), 10.0);
        setField(xyBefore, "f_" + ptMinYSel.memberName(), 5.0);
        setField(xyBefore, "f_" + ptMaxYSel.memberName(), 5.0);
        setField(xyBefore, "f_" + ptKeyFramesSel.memberName(), new int[] {0, 30});

        final Object scaleXBefore = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(scaleXBefore, "f_" + fMinSel.memberName(), 1.0);
        setField(scaleXBefore, "f_" + fMaxSel.memberName(), 1.0);
        setField(scaleXBefore, "f_" + fKeyFramesSel.memberName(), new int[0]);

        final Object beforeState = visualStateType.getDeclaredConstructor().newInstance();
        setField(beforeState, xyFieldSel.memberName(), xyBefore);
        setField(beforeState, scaleXFieldSel.memberName(), scaleXBefore);

        final Object rotateAfter = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(rotateAfter, "f_" + fMinSel.memberName(), 15.0);
        setField(rotateAfter, "f_" + fMaxSel.memberName(), 45.0);
        setField(rotateAfter, "f_" + fKeyFramesSel.memberName(), new int[] {0, 15, 30});

        final Object afterState = visualStateType.getDeclaredConstructor().newInstance();
        setField(afterState, rotateFieldSel.memberName(), rotateAfter);

        final Object fullEdit = editClass.getDeclaredConstructor().newInstance();
        setField(fullEdit, effectBeforeSel.memberName(), beforeState);
        setField(fullEdit, effectAfterSel.memberName(), afterState);

        final SwingUndoDecoderRegistry.SwingDecodeResult fullResult = registry.decode(resolver, fullEdit);
        assertTrue(fullResult.tier2());
        assertEquals("SWING.MOVIE_EDITOR", fullResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, fullResult.detail().detailLevel());
        assertFalse(fullResult.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                fullResult.detail().changes().get(0).property());
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        final String expectedBefore = HistoryVocabulary.encodeValueToken(
                "MOVIE_EFFECT_VISUAL_SUMMARY", "(0.0..10.0,5.0) [2]", "1.0", unknown, unknown, unknown, unknown);
        final String expectedAfter = HistoryVocabulary.encodeValueToken(
                "MOVIE_EFFECT_VISUAL_SUMMARY", unknown, unknown, unknown, "15.0..45.0 [3]", unknown, unknown);
        assertEquals(
                Optional.of(expectedBefore),
                fullResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedAfter), fullResult.detail().changes().get(0).after());

        // PARTIAL with before present and after null preserves before, canonical property, and sets pending=true
        final Object beforeOnlyEdit = editClass.getDeclaredConstructor().newInstance();
        setField(beforeOnlyEdit, effectBeforeSel.memberName(), beforeState);
        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnlyResult = registry.decode(resolver, beforeOnlyEdit);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, beforeOnlyResult.detail().detailLevel());
        assertTrue(beforeOnlyResult.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                beforeOnlyResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(expectedBefore),
                beforeOnlyResult.detail().changes().get(0).before());
        assertEquals(
                Optional.empty(), beforeOnlyResult.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.movie-editor.effect-settings-partial"),
                beforeOnlyResult.detail().degradationCode());

        // PARTIAL with empty visualState (all 6 fields null) produces empty before/after and pending=false
        final Object emptyState = visualStateType.getDeclaredConstructor().newInstance();
        final Object emptyEdit = editClass.getDeclaredConstructor().newInstance();
        setField(emptyEdit, effectBeforeSel.memberName(), emptyState);
        final SwingUndoDecoderRegistry.SwingDecodeResult emptyResult = registry.decode(resolver, emptyEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, emptyResult.detail().detailLevel());
        assertFalse(emptyResult.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                emptyResult.detail().changes().get(0).property());
        assertEquals(Optional.empty(), emptyResult.detail().changes().get(0).before());
        assertEquals(Optional.empty(), emptyResult.detail().changes().get(0).after());
    }

    private static Class<?> defineThrowingToStringBeanWithTypedGetters(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> getters) {
        for (final String desc : getters.values()) {
            if (desc.startsWith("L")) {
                ensureDescriptorTypeDefined(loader, desc);
            }
        }
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        for (final Map.Entry<String, String> entry : getters.entrySet()) {
            final String fieldName = "f_" + entry.getKey();
            final String desc = entry.getValue();
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, desc, null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, entry.getKey(), "()" + desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, desc);
            if ("I".equals(desc) || "Z".equals(desc)) {
                mv.visitInsn(Opcodes.IRETURN);
            } else if ("F".equals(desc)) {
                mv.visitInsn(Opcodes.FRETURN);
            } else if ("D".equals(desc)) {
                mv.visitInsn(Opcodes.DRETURN);
            } else {
                mv.visitInsn(Opcodes.ARETURN);
            }
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringTextureImageBean(
            final DynamicClassLoader loader,
            final String internalName,
            final String nameGetter,
            final String widthGetter,
            final String heightGetter) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        cw.visitField(Opcodes.ACC_PUBLIC, "name", "Ljava/lang/String;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "width", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "height", "I", null, null).visitEnd();

        final MethodVisitor mvName = cw.visitMethod(Opcodes.ACC_PUBLIC, nameGetter, "()Ljava/lang/String;", null, null);
        mvName.visitCode();
        mvName.visitVarInsn(Opcodes.ALOAD, 0);
        mvName.visitFieldInsn(Opcodes.GETFIELD, internalName, "name", "Ljava/lang/String;");
        mvName.visitInsn(Opcodes.ARETURN);
        mvName.visitMaxs(0, 0);
        mvName.visitEnd();

        final MethodVisitor mvW = cw.visitMethod(Opcodes.ACC_PUBLIC, widthGetter, "()I", null, null);
        mvW.visitCode();
        mvW.visitVarInsn(Opcodes.ALOAD, 0);
        mvW.visitFieldInsn(Opcodes.GETFIELD, internalName, "width", "I");
        mvW.visitInsn(Opcodes.IRETURN);
        mvW.visitMaxs(0, 0);
        mvW.visitEnd();

        final MethodVisitor mvH = cw.visitMethod(Opcodes.ACC_PUBLIC, heightGetter, "()I", null, null);
        mvH.visitCode();
        mvH.visitVarInsn(Opcodes.ALOAD, 0);
        mvH.visitFieldInsn(Opcodes.GETFIELD, internalName, "height", "I");
        mvH.visitInsn(Opcodes.IRETURN);
        mvH.visitMaxs(0, 0);
        mvH.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringPointShapeFillClass(
            final DynamicClassLoader loader, final String internalName, final String strokeOpacityGetter) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        cw.visitField(Opcodes.ACC_PUBLIC, "strokeOpacity", "F", null, null).visitEnd();

        final MethodVisitor mvOp = cw.visitMethod(Opcodes.ACC_PUBLIC, strokeOpacityGetter, "()F", null, null);
        mvOp.visitCode();
        mvOp.visitVarInsn(Opcodes.ALOAD, 0);
        mvOp.visitFieldInsn(Opcodes.GETFIELD, internalName, "strokeOpacity", "F");
        mvOp.visitInsn(Opcodes.FRETURN);
        mvOp.visitMaxs(0, 0);
        mvOp.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringSourceRegionPsdLayerClass(
            final DynamicClassLoader loader,
            final String internalName,
            final String sourceImageDesc,
            final String layerImageDesc) {
        ensureDescriptorTypeDefined(loader, sourceImageDesc);
        ensureDescriptorTypeDefined(loader, layerImageDesc);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        cw.visitField(Opcodes.ACC_PUBLIC, "sourceImage", sourceImageDesc, null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "layerImage", layerImageDesc, null, null)
                .visitEnd();

        final MethodVisitor mvSrc =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getSourceImage", "()" + sourceImageDesc, null, null);
        mvSrc.visitCode();
        mvSrc.visitVarInsn(Opcodes.ALOAD, 0);
        mvSrc.visitFieldInsn(Opcodes.GETFIELD, internalName, "sourceImage", sourceImageDesc);
        mvSrc.visitInsn(Opcodes.ARETURN);
        mvSrc.visitMaxs(0, 0);
        mvSrc.visitEnd();

        final MethodVisitor mvImg =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getSourceRegionImage", "()" + layerImageDesc, null, null);
        mvImg.visitCode();
        mvImg.visitVarInsn(Opcodes.ALOAD, 0);
        mvImg.visitFieldInsn(Opcodes.GETFIELD, internalName, "layerImage", layerImageDesc);
        mvImg.visitInsn(Opcodes.ARETURN);
        mvImg.visitMaxs(0, 0);
        mvImg.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @Test
    void hostIdUnwrapHelpersSanitizeAndFailClosedOnNullBlankOrUnauthorizedSelectors() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final StaticSelector sbGuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS);
        final StaticSelector movieTrackIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS);

        final Class<?> sbGuidType = defineThrowingToStringHostGuidSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(sbGuidSel.descriptor())));
        final Class<?> trackIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(movieTrackIdSel.descriptor())));

        final Object dirtyGuid = instantiateHostGuid(sbGuidType, resolver, "  guid\t123\n456  ");
        final Object blankGuid = instantiateHostGuid(sbGuidType, resolver, "   ");
        final Object nullGuid = instantiateHostGuid(sbGuidType, resolver, null);
        assertEquals(Optional.of("guid 123 4"), SwingUndoDecoderSupport.optionalHostGuid(resolver, dirtyGuid, 10));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostGuid(resolver, blankGuid, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostGuid(resolver, nullGuid, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostGuid(null, dirtyGuid, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostGuid(resolver, null, 256));

        final Object dirtyId = instantiateHostId(trackIdType, resolver, "\nTrack\t99\r");
        final Object blankId = instantiateHostId(trackIdType, resolver, " \t ");
        final Object nullId = instantiateHostId(trackIdType, resolver, null);
        assertEquals(Optional.of("Track 9"), SwingUndoDecoderSupport.optionalHostId(resolver, dirtyId, 7));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostId(resolver, blankId, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostId(resolver, nullId, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostId(null, dirtyId, 256));
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.optionalHostId(resolver, null, 256));
    }

    @Test
    void morphRelocatorDecoderResolvesNonScalarTargetsSourceRegionMigrationAndRemoveIndex() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector relocatorClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.class");
        final StaticSelector relocatorDrawSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.draw-layer");
        final StaticSelector relocatorSourceSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-layer");
        final StaticSelector relocatorSourceRegionSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-region");
        final StaticSelector relocatorIndexSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.index");

        final StaticSelector drawLayerDdcSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.relocator-draw-layer.ddc");
        final StaticSelector drawDataCreatorNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data-creator.local-name");
        final StaticSelector sourceLayerRegionSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.relocator-source-layer.source-region");
        final StaticSelector sourceLayerTexSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.relocator-source-layer.src-tex-image");
        final StaticSelector sourceRegionImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region.source-image");
        final StaticSelector sourceRegionLdImgSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-region.region-image");
        final StaticSelector sourceImageTextSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.source-image.combo-box-text");
        final StaticSelector ldImageWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-image.width");
        final StaticSelector ldImageHeightSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-image.height");
        final StaticSelector texNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.name");
        final StaticSelector texWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.width");
        final StaticSelector texHeightSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.texture-image.height");

        final Class<?> drawDataCreatorType = defineThrowingToStringBeanWithGetters(
                loader,
                drawDataCreatorNameSel.ownerInternalName(),
                Map.of(drawDataCreatorNameSel.memberName(), returnDescriptor(drawDataCreatorNameSel.descriptor())));
        final Class<?> sourceImageType = defineThrowingToStringBeanWithGetters(
                loader,
                sourceImageTextSel.ownerInternalName(),
                Map.of(sourceImageTextSel.memberName(), returnDescriptor(sourceImageTextSel.descriptor())));
        final ClassWriter ldImgCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        ldImgCw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC, ldImageWidthSel.ownerInternalName(), null, "java/lang/Object", null);
        emitDefaultCtor(ldImgCw, "java/lang/Object");
        emitThrowingToString(ldImgCw);
        for (final StaticSelector dimSel : List.of(ldImageWidthSel, ldImageHeightSel)) {
            final String fieldName = "f_" + dimSel.memberName();
            ldImgCw.visitField(Opcodes.ACC_PUBLIC, fieldName, "I", null, null).visitEnd();
            final MethodVisitor mv = ldImgCw.visitMethod(Opcodes.ACC_PUBLIC, dimSel.memberName(), "()I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, ldImageWidthSel.ownerInternalName(), fieldName, "I");
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        ldImgCw.visitEnd();
        final Class<?> ldImageType =
                loader.define(ldImageWidthSel.ownerInternalName().replace('/', '.'), ldImgCw.toByteArray());
        final Class<?> texImageType = defineThrowingToStringTextureImageBean(
                loader,
                texNameSel.ownerInternalName(),
                texNameSel.memberName(),
                texWidthSel.memberName(),
                texHeightSel.memberName());
        final Class<?> sourceRegionType = defineThrowingToStringBeanWithGetters(
                loader,
                sourceRegionImgSel.ownerInternalName(),
                Map.of(
                        sourceRegionImgSel.memberName(),
                        returnDescriptor(sourceRegionImgSel.descriptor()),
                        sourceRegionLdImgSel.memberName(),
                        returnDescriptor(sourceRegionLdImgSel.descriptor())));
        final Class<?> drawLayerType = defineThrowingToStringBeanWithGetters(
                loader,
                drawLayerDdcSel.ownerInternalName(),
                Map.of(drawLayerDdcSel.memberName(), returnDescriptor(drawLayerDdcSel.descriptor())));

        // Define _TR3_EditLayer_SourceRegion with both getSourceRegion() method and srcTexImage field
        final ClassWriter srcLayerCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        srcLayerCw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                sourceLayerRegionSel.ownerInternalName(),
                null,
                "java/lang/Object",
                null);
        emitDefaultCtor(srcLayerCw, "java/lang/Object");
        emitThrowingToString(srcLayerCw);
        final String regionFieldName = "f_" + sourceLayerRegionSel.memberName();
        final String regionDesc = returnDescriptor(sourceLayerRegionSel.descriptor());
        srcLayerCw
                .visitField(Opcodes.ACC_PUBLIC, regionFieldName, regionDesc, null, null)
                .visitEnd();
        srcLayerCw
                .visitField(
                        Opcodes.ACC_PUBLIC, sourceLayerTexSel.memberName(), sourceLayerTexSel.descriptor(), null, null)
                .visitEnd();
        final MethodVisitor regionGetter = srcLayerCw.visitMethod(
                Opcodes.ACC_PUBLIC, sourceLayerRegionSel.memberName(), sourceLayerRegionSel.descriptor(), null, null);
        regionGetter.visitCode();
        regionGetter.visitVarInsn(Opcodes.ALOAD, 0);
        regionGetter.visitFieldInsn(
                Opcodes.GETFIELD, sourceLayerRegionSel.ownerInternalName(), regionFieldName, regionDesc);
        regionGetter.visitInsn(Opcodes.ARETURN);
        regionGetter.visitMaxs(0, 0);
        regionGetter.visitEnd();
        srcLayerCw.visitEnd();
        final Class<?> sourceLayerType =
                loader.define(sourceLayerRegionSel.ownerInternalName().replace('/', '.'), srcLayerCw.toByteArray());

        final Class<?> relocatorEditClass = defineUndoEditWithFields(
                loader,
                relocatorClassSel.ownerInternalName(),
                "Raw Morph Relocator",
                List.of(relocatorDrawSel, relocatorSourceSel, relocatorSourceRegionSel, relocatorIndexSel));

        // 1) Full path: draw-layer -> DrawDataCreator, source-layer -> ISourceRegion -> ISourceImage, old source-region
        // -> ISourceImage, index = 3
        final Object ddc = drawDataCreatorType.getDeclaredConstructor().newInstance();
        setField(ddc, "f_" + drawDataCreatorNameSel.memberName(), "ArtMesh_EyeL");
        final Object drawLayer = drawLayerType.getDeclaredConstructor().newInstance();
        setField(drawLayer, "f_" + drawLayerDdcSel.memberName(), ddc);

        final Object oldSourceImage = sourceImageType.getDeclaredConstructor().newInstance();
        setField(oldSourceImage, "f_" + sourceImageTextSel.memberName(), "Old_PSD_Layer");
        final Object oldSourceRegion = sourceRegionType.getDeclaredConstructor().newInstance();
        setField(oldSourceRegion, "f_" + sourceRegionImgSel.memberName(), oldSourceImage);

        final Object newSourceImage = sourceImageType.getDeclaredConstructor().newInstance();
        setField(newSourceImage, "f_" + sourceImageTextSel.memberName(), "Target_PSD_Layer");
        final Object newSourceRegion = sourceRegionType.getDeclaredConstructor().newInstance();
        setField(newSourceRegion, "f_" + sourceRegionImgSel.memberName(), newSourceImage);
        final Object sourceLayer = sourceLayerType.getDeclaredConstructor().newInstance();
        setField(sourceLayer, regionFieldName, newSourceRegion);

        final Object fullEdit = relocatorEditClass.getDeclaredConstructor().newInstance();
        setField(fullEdit, relocatorDrawSel.memberName(), drawLayer);
        setField(fullEdit, relocatorSourceSel.memberName(), sourceLayer);
        setField(fullEdit, relocatorSourceRegionSel.memberName(), oldSourceRegion);
        setField(fullEdit, relocatorIndexSel.memberName(), 3);

        final SwingUndoDecoderRegistry.SwingDecodeResult fullResult = registry.decode(resolver, fullEdit);
        assertTrue(fullResult.tier2());
        assertEquals("SWING.MORPH_EDITOR", fullResult.domain());
        assertEquals(HistoryAction.DetailLevel.FULL, fullResult.detail().detailLevel());
        assertEquals("MORPH_RELOCATOR", fullResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("ArtMesh_EyeL"),
                fullResult.detail().targets().get(0).id());
        assertTrue(fullResult.detail().degradationCode().isEmpty());
        assertEquals(2, fullResult.detail().changes().size());
        final HistoryChange regionChange = fullResult.detail().changes().get(0);
        assertEquals(HistoryChange.Operation.SET, regionChange.operation());
        assertEquals(Optional.of("sourceRegion"), regionChange.property());
        assertEquals(Optional.of("Old_PSD_Layer"), regionChange.before());
        assertEquals(Optional.of("Target_PSD_Layer"), regionChange.after());
        final HistoryChange indexChange = fullResult.detail().changes().get(1);
        assertEquals(HistoryChange.Operation.REMOVE, indexChange.operation());
        assertEquals(Optional.of("relocatorIndex"), indexChange.property());
        assertEquals(Optional.of("3"), indexChange.before());
        assertEquals(Optional.empty(), indexChange.after());

        // 2) Fallback path: null draw-layer falls back target.id to source-layer.srcTexImage;
        //    old source-region falls back to LDImage dimensions; d = -1 skips relocatorIndex
        final Object fallbackTex = texImageType.getDeclaredConstructor().newInstance();
        setField(fallbackTex, "name", "Atlas_01");
        setField(fallbackTex, "width", 2048);
        setField(fallbackTex, "height", 2048);
        final Object fallbackSourceLayer =
                sourceLayerType.getDeclaredConstructor().newInstance();
        setField(fallbackSourceLayer, sourceLayerTexSel.memberName(), fallbackTex);

        final Object fallbackLdImg = ldImageType.getDeclaredConstructor().newInstance();
        setField(fallbackLdImg, "f_" + ldImageWidthSel.memberName(), 512);
        setField(fallbackLdImg, "f_" + ldImageHeightSel.memberName(), 256);
        final Object fallbackOldRegion =
                sourceRegionType.getDeclaredConstructor().newInstance();
        setField(fallbackOldRegion, "f_" + sourceRegionLdImgSel.memberName(), fallbackLdImg);

        final Object uninitIndexEdit =
                relocatorEditClass.getDeclaredConstructor().newInstance();
        setField(uninitIndexEdit, relocatorSourceSel.memberName(), fallbackSourceLayer);
        setField(uninitIndexEdit, relocatorSourceRegionSel.memberName(), fallbackOldRegion);
        setField(uninitIndexEdit, relocatorIndexSel.memberName(), -1);

        final SwingUndoDecoderRegistry.SwingDecodeResult fallbackResult = registry.decode(resolver, uninitIndexEdit);
        assertTrue(fallbackResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fallbackResult.detail().detailLevel());
        assertEquals("MORPH_RELOCATOR", fallbackResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Atlas_01 (2048x2048)"),
                fallbackResult.detail().targets().get(0).id());
        assertEquals(1, fallbackResult.detail().changes().size());
        assertEquals(
                HistoryChange.Operation.SET,
                fallbackResult.detail().changes().get(0).operation());
        assertEquals(
                Optional.of("sourceRegion"),
                fallbackResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "512", "256")),
                fallbackResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("Atlas_01 (2048x2048)"),
                fallbackResult.detail().changes().get(0).after());

        // 3) Partial degradation path: empty/unresolvable non-scalar draw/source layers and d = -1
        final Object emptyDrawLayer = drawLayerType.getDeclaredConstructor().newInstance();
        final Object emptySourceLayer = sourceLayerType.getDeclaredConstructor().newInstance();
        final Object partialEdit = relocatorEditClass.getDeclaredConstructor().newInstance();
        setField(partialEdit, relocatorDrawSel.memberName(), emptyDrawLayer);
        setField(partialEdit, relocatorSourceSel.memberName(), emptySourceLayer);
        setField(partialEdit, relocatorIndexSel.memberName(), -1);

        final SwingUndoDecoderRegistry.SwingDecodeResult partialResult = registry.decode(resolver, partialEdit);
        assertTrue(partialResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, partialResult.detail().detailLevel());
        assertEquals("MORPH_RELOCATOR", partialResult.detail().targets().get(0).type());
        assertEquals(Optional.empty(), partialResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("history.swing.morph-editor.relocator-partial"),
                partialResult.detail().degradationCode());
        assertEquals(1, partialResult.detail().changes().size());
        assertEquals(
                Optional.of("morphEditorState"),
                partialResult.detail().changes().get(0).property());
    }

    @Test
    void animeAttrDecoderMapsFadeOptionKeysAndEncodesValidNullsWhileDegradingFailures() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector animeAttrClass =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.class");
        final StaticSelector animeAttrTarget =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.attr");
        final StaticSelector animeAttrProp =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.property");
        final StaticSelector animeAttrBefore =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.before");
        final StaticSelector animeAttrAfter =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.after");

        final StaticSelector movieAttrIdSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS);
        final StaticSelector movieAttrNameSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS);
        final Class<?> attrIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(movieAttrIdSel.descriptor())));
        final Class<?> mvAttrType = defineThrowingToStringBeanWithGetters(
                loader,
                internalFromDescriptor(animeAttrTarget.descriptor()),
                Map.of(
                        movieAttrIdSel.memberName(),
                        returnDescriptor(movieAttrIdSel.descriptor()),
                        movieAttrNameSel.memberName(),
                        returnDescriptor(movieAttrNameSel.descriptor())));
        final Object mvAttr = instantiateBean(
                mvAttrType,
                Map.of(
                        movieAttrIdSel.memberName(),
                        instantiateHostId(attrIdType, resolver, "ParamAngleX"),
                        movieAttrNameSel.memberName(),
                        "Angle X"));

        final Class<?> animeAttrEditType = defineUndoEditWithFields(
                loader,
                animeAttrClass.ownerInternalName(),
                "Anime Attr Fade",
                List.of(animeAttrTarget, animeAttrProp, animeAttrBefore, animeAttrAfter));

        final String unset = HistoryVocabulary.encodeValueToken("UNSET");

        // 1) OPTION_KEY_FADE_IN_MSEC: first-time set (null -> 500), modify (500 -> 1000), clear (1000 -> null)
        final Object fadeInSet = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeInSet, animeAttrTarget.memberName(), mvAttr);
        setField(fadeInSet, animeAttrProp.memberName(), "OPTION_KEY_FADE_IN_MSEC");
        setField(fadeInSet, animeAttrBefore.memberName(), null);
        setField(fadeInSet, animeAttrAfter.memberName(), 500);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeInSetRes = registry.decode(resolver, fadeInSet);
        assertTrue(fadeInSetRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeInSetRes.detail().detailLevel());
        assertEquals(Optional.empty(), fadeInSetRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeInMsec"),
                fadeInSetRes.detail().changes().get(0).property());
        assertEquals(Optional.of(unset), fadeInSetRes.detail().changes().get(0).before());
        assertEquals(Optional.of("500"), fadeInSetRes.detail().changes().get(0).after());

        final Object fadeInModify = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeInModify, animeAttrTarget.memberName(), mvAttr);
        setField(fadeInModify, animeAttrProp.memberName(), "OPTION_KEY_FADE_IN_MSEC");
        setField(fadeInModify, animeAttrBefore.memberName(), 500);
        setField(fadeInModify, animeAttrAfter.memberName(), 1000);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeInModifyRes = registry.decode(resolver, fadeInModify);
        assertTrue(fadeInModifyRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeInModifyRes.detail().detailLevel());
        assertEquals(Optional.empty(), fadeInModifyRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeInMsec"),
                fadeInModifyRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of("500"), fadeInModifyRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of("1000"), fadeInModifyRes.detail().changes().get(0).after());

        final Object fadeInClear = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeInClear, animeAttrTarget.memberName(), mvAttr);
        setField(fadeInClear, animeAttrProp.memberName(), "OPTION_KEY_FADE_IN_MSEC");
        setField(fadeInClear, animeAttrBefore.memberName(), 1000);
        setField(fadeInClear, animeAttrAfter.memberName(), null);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeInClearRes = registry.decode(resolver, fadeInClear);
        assertTrue(fadeInClearRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeInClearRes.detail().detailLevel());
        assertEquals(Optional.empty(), fadeInClearRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeInMsec"),
                fadeInClearRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of("1000"), fadeInClearRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unset), fadeInClearRes.detail().changes().get(0).after());

        // 2) OPTION_KEY_FADE_OUT_MSEC: first-time set, modify, clear, and both-unset (null -> null)
        final Object fadeOutSet = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeOutSet, animeAttrTarget.memberName(), mvAttr);
        setField(fadeOutSet, animeAttrProp.memberName(), "OPTION_KEY_FADE_OUT_MSEC");
        setField(fadeOutSet, animeAttrBefore.memberName(), null);
        setField(fadeOutSet, animeAttrAfter.memberName(), 250);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeOutSetRes = registry.decode(resolver, fadeOutSet);
        assertTrue(fadeOutSetRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeOutSetRes.detail().detailLevel());
        assertEquals(Optional.empty(), fadeOutSetRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeOutMsec"),
                fadeOutSetRes.detail().changes().get(0).property());
        assertEquals(Optional.of(unset), fadeOutSetRes.detail().changes().get(0).before());
        assertEquals(Optional.of("250"), fadeOutSetRes.detail().changes().get(0).after());

        final Object fadeOutModify = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeOutModify, animeAttrTarget.memberName(), mvAttr);
        setField(fadeOutModify, animeAttrProp.memberName(), "OPTION_KEY_FADE_OUT_MSEC");
        setField(fadeOutModify, animeAttrBefore.memberName(), 250);
        setField(fadeOutModify, animeAttrAfter.memberName(), 750);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeOutModifyRes = registry.decode(resolver, fadeOutModify);
        assertTrue(fadeOutModifyRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeOutModifyRes.detail().detailLevel());
        assertEquals(
                Optional.of("attrFadeOutMsec"),
                fadeOutModifyRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of("250"), fadeOutModifyRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of("750"), fadeOutModifyRes.detail().changes().get(0).after());

        final Object fadeOutClear = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeOutClear, animeAttrTarget.memberName(), mvAttr);
        setField(fadeOutClear, animeAttrProp.memberName(), "OPTION_KEY_FADE_OUT_MSEC");
        setField(fadeOutClear, animeAttrBefore.memberName(), 750);
        setField(fadeOutClear, animeAttrAfter.memberName(), null);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeOutClearRes = registry.decode(resolver, fadeOutClear);
        assertTrue(fadeOutClearRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fadeOutClearRes.detail().detailLevel());
        assertEquals(
                Optional.of("attrFadeOutMsec"),
                fadeOutClearRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of("750"), fadeOutClearRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unset), fadeOutClearRes.detail().changes().get(0).after());

        final Object fadeOutBothUnset =
                animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(fadeOutBothUnset, animeAttrTarget.memberName(), mvAttr);
        setField(fadeOutBothUnset, animeAttrProp.memberName(), "OPTION_KEY_FADE_OUT_MSEC");
        setField(fadeOutBothUnset, animeAttrBefore.memberName(), null);
        setField(fadeOutBothUnset, animeAttrAfter.memberName(), null);
        final SwingUndoDecoderRegistry.SwingDecodeResult fadeOutBothUnsetRes =
                registry.decode(resolver, fadeOutBothUnset);
        assertTrue(fadeOutBothUnsetRes.tier2());
        assertEquals(
                HistoryAction.DetailLevel.FULL, fadeOutBothUnsetRes.detail().detailLevel());
        assertEquals(
                Optional.of("attrFadeOutMsec"),
                fadeOutBothUnsetRes.detail().changes().get(0).property());
        assertEquals(
                Optional.of(unset),
                fadeOutBothUnsetRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unset),
                fadeOutBothUnsetRes.detail().changes().get(0).after());

        // 3) Unknown host option key falls back to attrValue
        final Object unknownKeyEdit = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(unknownKeyEdit, animeAttrTarget.memberName(), mvAttr);
        setField(unknownKeyEdit, animeAttrProp.memberName(), "OPTION_KEY_UNKNOWN_FUTURE");
        setField(unknownKeyEdit, animeAttrBefore.memberName(), null);
        setField(unknownKeyEdit, animeAttrAfter.memberName(), 42);
        final SwingUndoDecoderRegistry.SwingDecodeResult unknownKeyRes = registry.decode(resolver, unknownKeyEdit);
        assertTrue(unknownKeyRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, unknownKeyRes.detail().detailLevel());
        assertEquals(
                Optional.of("attrValue"),
                unknownKeyRes.detail().changes().get(0).property());
        assertEquals(Optional.of(unset), unknownKeyRes.detail().changes().get(0).before());
        assertEquals(Optional.of("42"), unknownKeyRes.detail().changes().get(0).after());

        // 4) Non-scalar opaque object degrades to PARTIAL with history.swing.anime.attr-partial
        final Object nonScalarEdit = animeAttrEditType.getDeclaredConstructor().newInstance();
        setField(nonScalarEdit, animeAttrTarget.memberName(), mvAttr);
        setField(nonScalarEdit, animeAttrProp.memberName(), "OPTION_KEY_FADE_IN_MSEC");
        setField(nonScalarEdit, animeAttrBefore.memberName(), null);
        setField(nonScalarEdit, animeAttrAfter.memberName(), new Object());
        final SwingUndoDecoderRegistry.SwingDecodeResult nonScalarRes = registry.decode(resolver, nonScalarEdit);
        assertTrue(nonScalarRes.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonScalarRes.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.anime.attr-partial"),
                nonScalarRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeInMsec"),
                nonScalarRes.detail().changes().get(0).property());
        assertEquals(Optional.of(unset), nonScalarRes.detail().changes().get(0).before());
        assertEquals(Optional.empty(), nonScalarRes.detail().changes().get(0).after());

        // 5) Field read failure (missing field on edit class) degrades to PARTIAL and never encodes UNSET
        final DynamicClassLoader brokenLoader = new DynamicClassLoader();
        final VerifiedMemberResolver brokenResolver = EditorSwingHistorySliceLoader.loadForVersion(
                        "5.3.05", brokenLoader)
                .orElseThrow();
        final Class<?> brokenAttrEditType = defineUndoEditWithFields(
                brokenLoader,
                animeAttrClass.ownerInternalName(),
                "Broken Anime Attr",
                List.of(animeAttrTarget, animeAttrProp));
        final Object brokenEdit = brokenAttrEditType.getDeclaredConstructor().newInstance();
        setField(brokenEdit, animeAttrProp.memberName(), "OPTION_KEY_FADE_IN_MSEC");
        final SwingUndoDecoderSupport.FieldReadResult failedRead =
                SwingUndoDecoderSupport.readFieldNullable(brokenResolver, animeAttrBefore.alias(), brokenEdit);
        assertFalse(failedRead.readable());
        final SwingUndoDecoderRegistry.SwingDecodeResult brokenRes = registry.decode(brokenResolver, brokenEdit);
        assertTrue(brokenRes.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, brokenRes.detail().detailLevel());
        assertEquals(
                Optional.of("history.swing.anime.attr-partial"),
                brokenRes.detail().degradationCode());
        assertEquals(
                Optional.of("attrFadeInMsec"),
                brokenRes.detail().changes().get(0).property());
        assertEquals(Optional.empty(), brokenRes.detail().changes().get(0).before());
        assertEquals(Optional.empty(), brokenRes.detail().changes().get(0).after());
    }

    @Test
    void coreStateDecoderFormatsCoreStateFamiliesAndRecursiveDefaultSummary() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector stateClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class");
        final StaticSelector stateTargetSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target");
        final StaticSelector stateBeforeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before");
        final StaticSelector stateAfterSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after");
        final String coreIfaceName = internalFromDescriptor(stateTargetSel.descriptor());
        defineInterface(loader, coreIfaceName);
        final Class<?> stateEditClass = defineUndoEditWithFields(
                loader,
                stateClassSel.ownerInternalName(),
                "Core State",
                List.of(stateTargetSel, stateBeforeSel, stateAfterSel));

        // 1) IDrawData (DDMorph/DDImage style concrete impl) + nested IDa$DrawData & IDa$BaseData
        final StaticSelector drawDataIdSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.draw-data-id");
        final StaticSelector drawOrderSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.draw-order");
        final StaticSelector targetBaseIdSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.target-base-data-id");
        final Class<?> drawDataIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(drawDataIdSel.descriptor())));
        final Class<?> baseDataIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(targetBaseIdSel.descriptor())));
        defineInterfaceWithMethods(
                loader,
                drawDataIdSel.ownerInternalName(),
                Map.of(
                        drawDataIdSel.memberName(),
                        drawDataIdSel.descriptor(),
                        drawOrderSel.memberName(),
                        drawOrderSel.descriptor(),
                        targetBaseIdSel.memberName(),
                        targetBaseIdSel.descriptor()));
        final Class<?> concreteDrawDataType = defineThrowingToStringBeanImplementingWithGetters(
                loader,
                "dev/turboism/test/ConcreteDrawDataStub",
                new String[] {drawDataIdSel.ownerInternalName(), coreIfaceName},
                Map.of(
                        drawDataIdSel.memberName(),
                        drawDataIdSel.descriptor(),
                        drawOrderSel.memberName(),
                        drawOrderSel.descriptor(),
                        targetBaseIdSel.memberName(),
                        targetBaseIdSel.descriptor()));

        final Object ddTarget = concreteDrawDataType.getDeclaredConstructor().newInstance();
        setField(ddTarget, "f_" + drawDataIdSel.memberName(), instantiateHostId(drawDataIdType, resolver, "ArtMesh_1"));
        setField(ddTarget, "f_" + drawOrderSel.memberName(), 500);
        setField(
                ddTarget,
                "f_" + targetBaseIdSel.memberName(),
                instantiateHostId(baseDataIdType, resolver, "Deformer_Root"));
        final Object ddBefore = concreteDrawDataType.getDeclaredConstructor().newInstance();
        setField(ddBefore, "f_" + drawDataIdSel.memberName(), instantiateHostId(drawDataIdType, resolver, "ArtMesh_1"));
        setField(ddBefore, "f_" + drawOrderSel.memberName(), 450);
        setField(
                ddBefore,
                "f_" + targetBaseIdSel.memberName(),
                instantiateHostId(baseDataIdType, resolver, "Deformer_Root"));
        final Object ddAfter = concreteDrawDataType.getDeclaredConstructor().newInstance();
        setField(ddAfter, "f_" + drawDataIdSel.memberName(), instantiateHostId(drawDataIdType, resolver, "ArtMesh_1"));
        setField(ddAfter, "f_" + drawOrderSel.memberName(), 500);
        setField(
                ddAfter,
                "f_" + targetBaseIdSel.memberName(),
                instantiateHostId(baseDataIdType, resolver, "Deformer_Face"));

        final Object ddEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(ddEdit, stateTargetSel.memberName(), ddTarget);
        setField(ddEdit, stateBeforeSel.memberName(), ddBefore);
        setField(ddEdit, stateAfterSel.memberName(), ddAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult ddRes = registry.decode(resolver, ddEdit);
        assertTrue(ddRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, ddRes.detail().detailLevel());
        assertEquals(Optional.empty(), ddRes.detail().degradationCode());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("DRAW_DATA_SUMMARY", "ArtMesh_1", "500", "Deformer_Root")),
                ddRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("DRAW_DATA_SUMMARY", "ArtMesh_1", "450", "Deformer_Root")),
                ddRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("DRAW_DATA_SUMMARY", "ArtMesh_1", "500", "Deformer_Face")),
                ddRes.detail().changes().get(0).after());

        // Specific subclass DDPointShapeFill implementing IDrawData must still prioritize point-shape-fill
        final StaticSelector fillStrokeOpacitySel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.point-shape-fill.stroke-opacity");
        final Class<?> fillSubclassType = defineThrowingToStringBeanImplementingWithGetters(
                loader,
                fillStrokeOpacitySel.ownerInternalName(),
                new String[] {drawDataIdSel.ownerInternalName(), coreIfaceName},
                Map.of(
                        fillStrokeOpacitySel.memberName(),
                        fillStrokeOpacitySel.descriptor(),
                        drawDataIdSel.memberName(),
                        drawDataIdSel.descriptor(),
                        drawOrderSel.memberName(),
                        drawOrderSel.descriptor(),
                        targetBaseIdSel.memberName(),
                        targetBaseIdSel.descriptor()));
        final Object fillObj = fillSubclassType.getDeclaredConstructor().newInstance();
        setField(fillObj, "f_" + fillStrokeOpacitySel.memberName(), 0.75f);
        setField(fillObj, "f_" + drawDataIdSel.memberName(), instantiateHostId(drawDataIdType, resolver, "ArtPath_1"));
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("STROKE_OPACITY_VALUE", "0.75")),
                SwingUndoDecoderSupport.formatValue(resolver, fillObj));

        // 2) IMvAttr + nested AttrID, and specific subclass MvAttrF still prioritizes mv-attr-f
        final StaticSelector attrIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.id");
        final StaticSelector attrNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.name");
        final StaticSelector attrKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.key-frames");
        final Class<?> attrIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(attrIdSel.descriptor())));
        defineThrowingToStringBeanImplementingWithGetters(
                loader,
                attrIdSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(
                        attrIdSel.memberName(),
                        attrIdSel.descriptor(),
                        attrNameSel.memberName(),
                        attrNameSel.descriptor(),
                        attrKeysSel.memberName(),
                        attrKeysSel.descriptor()));
        final Class<?> concreteAttrType =
                defineSubclassBean(loader, "dev/turboism/test/ConcreteMvAttrStub", attrIdSel.ownerInternalName());
        final Object attrTarget = concreteAttrType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                attrTarget, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Opacity"));
        setDeclaredFieldInHierarchy(attrTarget, "f_" + attrNameSel.memberName(), "Opacity");
        setDeclaredFieldInHierarchy(attrTarget, "f_" + attrKeysSel.memberName(), new int[] {0, 15, 30});
        final Object attrBefore = concreteAttrType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                attrBefore, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Opacity"));
        setDeclaredFieldInHierarchy(attrBefore, "f_" + attrNameSel.memberName(), "Opacity");
        setDeclaredFieldInHierarchy(attrBefore, "f_" + attrKeysSel.memberName(), new int[] {0, 15});

        final Object attrEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(attrEdit, stateTargetSel.memberName(), attrTarget);
        setField(attrEdit, stateBeforeSel.memberName(), attrBefore);
        setField(attrEdit, stateAfterSel.memberName(), attrTarget);
        final SwingUndoDecoderRegistry.SwingDecodeResult attrRes = registry.decode(resolver, attrEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, attrRes.detail().detailLevel());
        assertEquals(Optional.empty(), attrRes.detail().degradationCode());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Opacity", "Attr_Opacity", "3")),
                attrRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Opacity", "Attr_Opacity", "2")),
                attrRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Opacity", "Attr_Opacity", "3")),
                attrRes.detail().changes().get(0).after());

        final StaticSelector mvAttrFMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector mvAttrFMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector mvAttrFKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");
        final Class<?> mvAttrFType = defineSubclassBeanWithGetters(
                loader,
                mvAttrFMinSel.ownerInternalName(),
                attrIdSel.ownerInternalName(),
                Map.of(
                        mvAttrFMinSel.memberName(),
                        mvAttrFMinSel.descriptor(),
                        mvAttrFMaxSel.memberName(),
                        mvAttrFMaxSel.descriptor(),
                        mvAttrFKeysSel.memberName(),
                        mvAttrFKeysSel.descriptor()));
        final Object mvAttrFObj = mvAttrFType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(mvAttrFObj, "f_" + mvAttrFMinSel.memberName(), 0.25d);
        setDeclaredFieldInHierarchy(mvAttrFObj, "f_" + mvAttrFMaxSel.memberName(), 0.75d);
        setDeclaredFieldInHierarchy(mvAttrFObj, "f_" + mvAttrFKeysSel.memberName(), new int[] {0, 20});
        assertEquals(Optional.of("0.25..0.75 [2]"), SwingUndoDecoderSupport.formatValue(resolver, mvAttrFObj));

        // 3) IMvTrack + nested TrackID
        final StaticSelector trackIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.id");
        final StaticSelector trackNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.name");
        final StaticSelector trackStartSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.start");
        final StaticSelector trackDurationSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.duration");
        final Class<?> trackIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(trackIdSel.descriptor())));
        defineThrowingToStringBeanImplementingWithGetters(
                loader,
                trackIdSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(
                        trackIdSel.memberName(),
                        trackIdSel.descriptor(),
                        trackNameSel.memberName(),
                        trackNameSel.descriptor(),
                        trackStartSel.memberName(),
                        trackStartSel.descriptor(),
                        trackDurationSel.memberName(),
                        trackDurationSel.descriptor()));
        final Class<?> concreteTrackType =
                defineSubclassBean(loader, "dev/turboism/test/ConcreteMvTrackStub", trackIdSel.ownerInternalName());
        final Object trackBefore = concreteTrackType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                trackBefore, "f_" + trackIdSel.memberName(), instantiateHostId(trackIdType, resolver, "Track_7"));
        setDeclaredFieldInHierarchy(trackBefore, "f_" + trackNameSel.memberName(), "Main Track");
        setDeclaredFieldInHierarchy(trackBefore, "f_" + trackStartSel.memberName(), 10);
        setDeclaredFieldInHierarchy(trackBefore, "f_" + trackDurationSel.memberName(), 60);
        final Object trackAfter = concreteTrackType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                trackAfter, "f_" + trackIdSel.memberName(), instantiateHostId(trackIdType, resolver, "Track_7"));
        setDeclaredFieldInHierarchy(trackAfter, "f_" + trackNameSel.memberName(), "Main Track");
        setDeclaredFieldInHierarchy(trackAfter, "f_" + trackStartSel.memberName(), 20);
        setDeclaredFieldInHierarchy(trackAfter, "f_" + trackDurationSel.memberName(), 90);

        final Object trackEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(trackEdit, stateTargetSel.memberName(), trackAfter);
        setField(trackEdit, stateBeforeSel.memberName(), trackBefore);
        setField(trackEdit, stateAfterSel.memberName(), trackAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult trackRes = registry.decode(resolver, trackEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, trackRes.detail().detailLevel());
        assertEquals(Optional.empty(), trackRes.detail().degradationCode());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("MV_TRACK_SUMMARY", "Main Track", "Track_7", "20", "90")),
                trackRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("MV_TRACK_SUMMARY", "Main Track", "Track_7", "10", "60")),
                trackRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(
                        HistoryVocabulary.encodeValueToken("MV_TRACK_SUMMARY", "Main Track", "Track_7", "20", "90")),
                trackRes.detail().changes().get(0).after());

        // 4) BasicMorph
        final StaticSelector morphPointsSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.basic-morph.point-count");
        final Class<?> morphType = defineThrowingToStringBeanImplementingWithGetters(
                loader,
                morphPointsSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(morphPointsSel.memberName(), morphPointsSel.descriptor()));
        final Object morphBefore = morphType.getDeclaredConstructor().newInstance();
        setField(morphBefore, "f_" + morphPointsSel.memberName(), 12);
        final Object morphAfter = morphType.getDeclaredConstructor().newInstance();
        setField(morphAfter, "f_" + morphPointsSel.memberName(), 16);

        final Object morphEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(morphEdit, stateTargetSel.memberName(), morphAfter);
        setField(morphEdit, stateBeforeSel.memberName(), morphBefore);
        setField(morphEdit, stateAfterSel.memberName(), morphAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult morphRes = registry.decode(resolver, morphEdit);
        assertEquals(HistoryAction.DetailLevel.FULL, morphRes.detail().detailLevel());
        assertEquals(Optional.empty(), morphRes.detail().degradationCode());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", "16")),
                morphRes.detail().targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", "12")),
                morphRes.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", "16")),
                morphRes.detail().changes().get(0).after());

        // 5) Unknown unregistered host state remains fail-closed PARTIAL without calling toString()
        final Class<?> unknownStateType = defineThrowingToStringBeanImplementingWithGetters(
                loader, "dev/turboism/test/UnmappedCoreStateStub", new String[] {coreIfaceName}, Map.of());
        final Object unknownEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(
                unknownEdit,
                stateTargetSel.memberName(),
                unknownStateType.getDeclaredConstructor().newInstance());
        setField(
                unknownEdit,
                stateBeforeSel.memberName(),
                unknownStateType.getDeclaredConstructor().newInstance());
        setField(
                unknownEdit,
                stateAfterSel.memberName(),
                unknownStateType.getDeclaredConstructor().newInstance());
        final SwingUndoDecoderRegistry.SwingDecodeResult unknownRes = registry.decode(resolver, unknownEdit);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unknownRes.detail().detailLevel());
        assertFalse(unknownRes.lazyPostStatePending());
        assertEquals(Optional.empty(), unknownRes.detail().targets().get(0).id());
        assertEquals(Optional.empty(), unknownRes.detail().changes().get(0).before());
        assertEquals(Optional.empty(), unknownRes.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.swing-core.state-partial"),
                unknownRes.detail().degradationCode());

        // 6) Default branch recursive formatting for JSON-only nested summary members + cycle depth cap
        final StaticSelector idValueSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
        final String customNestedInternal = "dev/turboism/test/CustomNestedSummaryStub";
        final String customCycleInternal = "dev/turboism/test/CustomCycleSummaryStub";
        final Class<?> customNestedType = defineThrowingToStringBeanImplementingWithGetters(
                loader,
                customNestedInternal,
                new String[] {},
                Map.of("getNestedId", "()L" + idValueSel.ownerInternalName() + ";"));
        final Class<?> customCycleType = defineThrowingToStringBeanImplementingWithGetters(
                loader, customCycleInternal, new String[] {}, Map.of("getSelf", "()L" + customCycleInternal + ";"));
        final VerifiedMemberResolver customResolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                List.of(
                        idValueSel,
                        StaticSelector.method(
                                EditorSwingHistorySliceLoader.SUMMARY_ALIAS_PREFIX + "custom-nested.nested-id",
                                customNestedInternal,
                                "getNestedId",
                                "()L" + idValueSel.ownerInternalName() + ";"),
                        StaticSelector.method(
                                EditorSwingHistorySliceLoader.SUMMARY_ALIAS_PREFIX + "custom-cycle.self",
                                customCycleInternal,
                                "getSelf",
                                "()L" + customCycleInternal + ";")),
                loader);
        final Object nestedHost = customNestedType.getDeclaredConstructor().newInstance();
        final Class<?> baseIdType = loadDefinedClass(loader, idValueSel.ownerInternalName());
        setField(nestedHost, "f_getNestedId", instantiateHostId(baseIdType, resolver, "Nested_ID_7"));
        assertEquals(Optional.of("Nested_ID_7"), SwingUndoDecoderSupport.formatValue(customResolver, nestedHost));

        final Object cycleHost = customCycleType.getDeclaredConstructor().newInstance();
        setField(cycleHost, "f_getSelf", cycleHost);
        assertEquals(Optional.empty(), SwingUndoDecoderSupport.formatValue(customResolver, cycleHost));
    }

    @Test
    void movieAttrEditFormatsMvAttrSubclassesAndDegradesWithoutSummary() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final StaticSelector editClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS);
        final StaticSelector targetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS);
        final StaticSelector beforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS);
        final StaticSelector afterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS);
        final StaticSelector attrIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.id");
        final StaticSelector attrNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.name");
        final StaticSelector attrKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.key-frames");

        final StaticSelector fMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector fMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector fKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");

        final StaticSelector ptMinXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-x");
        final StaticSelector ptMaxXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-x");
        final StaticSelector ptMinYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-y");
        final StaticSelector ptMaxYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-y");
        final StaticSelector ptKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.key-frames");

        final Class<?> attrIdType = defineThrowingToStringHostIdSubclass(
                loader, resolver, internalFromDescriptor(returnDescriptor(attrIdSel.descriptor())));
        defineThrowingToStringBeanImplementingWithGetters(
                loader,
                attrIdSel.ownerInternalName(),
                new String[] {},
                Map.of(
                        attrIdSel.memberName(),
                        attrIdSel.descriptor(),
                        attrNameSel.memberName(),
                        attrNameSel.descriptor(),
                        attrKeysSel.memberName(),
                        attrKeysSel.descriptor()));

        final Class<?> mvAttrFType = defineSubclassBeanWithGetters(
                loader,
                fMinSel.ownerInternalName(),
                attrIdSel.ownerInternalName(),
                Map.of(
                        fMinSel.memberName(),
                        fMinSel.descriptor(),
                        fMaxSel.memberName(),
                        fMaxSel.descriptor(),
                        fKeysSel.memberName(),
                        fKeysSel.descriptor()));

        final Class<?> mvAttrPtType = defineSubclassBeanWithGetters(
                loader,
                ptMinXSel.ownerInternalName(),
                attrIdSel.ownerInternalName(),
                Map.of(
                        ptMinXSel.memberName(),
                        ptMinXSel.descriptor(),
                        ptMaxXSel.memberName(),
                        ptMaxXSel.descriptor(),
                        ptMinYSel.memberName(),
                        ptMinYSel.descriptor(),
                        ptMaxYSel.memberName(),
                        ptMaxYSel.descriptor(),
                        ptKeysSel.memberName(),
                        ptKeysSel.descriptor()));

        final Class<?> genericAttrType =
                defineSubclassBean(loader, "dev/turboism/test/GenericMovieAttrStub", attrIdSel.ownerInternalName());

        final Class<?> editClass = defineUndoEditWithFields(
                loader, editClassSel.ownerInternalName(), "Edit Movie Attr", List.of(targetSel, beforeSel, afterSel));

        // 1) MvAttrF: numeric range and keyframe count differ even though name/id are unchanged
        final Object fBefore = mvAttrFType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                fBefore, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Opacity"));
        setDeclaredFieldInHierarchy(fBefore, "f_" + attrNameSel.memberName(), "Opacity");
        setDeclaredFieldInHierarchy(fBefore, "f_" + fMinSel.memberName(), 0.25d);
        setDeclaredFieldInHierarchy(fBefore, "f_" + fMaxSel.memberName(), 0.75d);
        setDeclaredFieldInHierarchy(fBefore, "f_" + fKeysSel.memberName(), new int[] {0, 20});

        final Object fAfter = mvAttrFType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                fAfter, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Opacity"));
        setDeclaredFieldInHierarchy(fAfter, "f_" + attrNameSel.memberName(), "Opacity");
        setDeclaredFieldInHierarchy(fAfter, "f_" + fMinSel.memberName(), 0.5d);
        setDeclaredFieldInHierarchy(fAfter, "f_" + fMaxSel.memberName(), 1.0d);
        setDeclaredFieldInHierarchy(fAfter, "f_" + fKeysSel.memberName(), new int[] {0, 10, 20});

        final Object fEdit = editClass.getDeclaredConstructor().newInstance();
        setField(fEdit, targetSel.memberName(), fAfter);
        setField(fEdit, beforeSel.memberName(), fBefore);
        setField(fEdit, afterSel.memberName(), fAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult fResult = registry.decode(resolver, fEdit);
        assertTrue(fResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, fResult.detail().detailLevel());
        assertFalse(fResult.lazyPostStatePending());
        assertEquals(Optional.empty(), fResult.detail().degradationCode());
        assertEquals("MOVIE_ATTR", fResult.detail().targets().get(0).type());
        assertEquals(
                Optional.of("Attr_Opacity"), fResult.detail().targets().get(0).id());
        assertEquals(Optional.of("Opacity"), fResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("0.25..0.75 [2]"), fResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("0.5..1.0 [3]"), fResult.detail().changes().get(0).after());

        // 2) MvAttrPt: 2D coordinate range and keyframe count
        final Object ptBefore = mvAttrPtType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                ptBefore, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Pos"));
        setDeclaredFieldInHierarchy(ptBefore, "f_" + attrNameSel.memberName(), "Position");
        setDeclaredFieldInHierarchy(ptBefore, "f_" + ptMinXSel.memberName(), 0.0d);
        setDeclaredFieldInHierarchy(ptBefore, "f_" + ptMaxXSel.memberName(), 10.0d);
        setDeclaredFieldInHierarchy(ptBefore, "f_" + ptMinYSel.memberName(), 5.0d);
        setDeclaredFieldInHierarchy(ptBefore, "f_" + ptMaxYSel.memberName(), 5.0d);
        setDeclaredFieldInHierarchy(ptBefore, "f_" + ptKeysSel.memberName(), new int[] {0, 30});

        final Object ptAfter = mvAttrPtType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                ptAfter, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Pos"));
        setDeclaredFieldInHierarchy(ptAfter, "f_" + attrNameSel.memberName(), "Position");
        setDeclaredFieldInHierarchy(ptAfter, "f_" + ptMinXSel.memberName(), 2.0d);
        setDeclaredFieldInHierarchy(ptAfter, "f_" + ptMaxXSel.memberName(), 12.0d);
        setDeclaredFieldInHierarchy(ptAfter, "f_" + ptMinYSel.memberName(), 5.0d);
        setDeclaredFieldInHierarchy(ptAfter, "f_" + ptMaxYSel.memberName(), 8.0d);
        setDeclaredFieldInHierarchy(ptAfter, "f_" + ptKeysSel.memberName(), new int[] {0, 15, 30});

        final Object ptEdit = editClass.getDeclaredConstructor().newInstance();
        setField(ptEdit, targetSel.memberName(), ptAfter);
        setField(ptEdit, beforeSel.memberName(), ptBefore);
        setField(ptEdit, afterSel.memberName(), ptAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult ptResult = registry.decode(resolver, ptEdit);
        assertTrue(ptResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, ptResult.detail().detailLevel());
        assertFalse(ptResult.lazyPostStatePending());
        assertEquals(Optional.empty(), ptResult.detail().degradationCode());
        assertEquals(Optional.of("Attr_Pos"), ptResult.detail().targets().get(0).id());
        assertEquals(Optional.of("Position"), ptResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("(0.0..10.0,5.0) [2]"),
                ptResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("(2.0..12.0,5.0..8.0) [3]"),
                ptResult.detail().changes().get(0).after());

        // 3) Generic IMvAttr: MV_ATTR_SUMMARY captures keyframe count delta
        final Object genBefore = genericAttrType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                genBefore, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Vis"));
        setDeclaredFieldInHierarchy(genBefore, "f_" + attrNameSel.memberName(), "Visible");
        setDeclaredFieldInHierarchy(genBefore, "f_" + attrKeysSel.memberName(), new int[] {0});

        final Object genAfter = genericAttrType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                genAfter, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Vis"));
        setDeclaredFieldInHierarchy(genAfter, "f_" + attrNameSel.memberName(), "Visible");
        setDeclaredFieldInHierarchy(genAfter, "f_" + attrKeysSel.memberName(), new int[] {0, 15, 30});

        final Object genEdit = editClass.getDeclaredConstructor().newInstance();
        setField(genEdit, targetSel.memberName(), genAfter);
        setField(genEdit, beforeSel.memberName(), genBefore);
        setField(genEdit, afterSel.memberName(), genAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult genResult = registry.decode(resolver, genEdit);
        assertTrue(genResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, genResult.detail().detailLevel());
        assertFalse(genResult.lazyPostStatePending());
        assertEquals(Optional.empty(), genResult.detail().degradationCode());
        assertEquals(
                Optional.of("Attr_Vis"), genResult.detail().targets().get(0).id());
        assertEquals(Optional.of("Visible"), genResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Visible", "Attr_Vis", "1")),
                genResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Visible", "Attr_Vis", "3")),
                genResult.detail().changes().get(0).after());

        // 4) Edge case: MvAttrF without finite range and 0 keyframes degrades to PARTIAL instead of false FULL
        final Object emptyFBefore = mvAttrFType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                emptyFBefore, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Empty"));
        setDeclaredFieldInHierarchy(emptyFBefore, "f_" + attrNameSel.memberName(), "EmptyAttr");
        setDeclaredFieldInHierarchy(emptyFBefore, "f_" + fMinSel.memberName(), Double.NaN);
        setDeclaredFieldInHierarchy(emptyFBefore, "f_" + fMaxSel.memberName(), Double.NaN);
        setDeclaredFieldInHierarchy(emptyFBefore, "f_" + fKeysSel.memberName(), new int[0]);

        final Object emptyFAfter = mvAttrFType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(
                emptyFAfter, "f_" + attrIdSel.memberName(), instantiateHostId(attrIdType, resolver, "Attr_Empty"));
        setDeclaredFieldInHierarchy(emptyFAfter, "f_" + attrNameSel.memberName(), "EmptyAttr");
        setDeclaredFieldInHierarchy(emptyFAfter, "f_" + fMinSel.memberName(), Double.NaN);
        setDeclaredFieldInHierarchy(emptyFAfter, "f_" + fMaxSel.memberName(), Double.NaN);
        setDeclaredFieldInHierarchy(emptyFAfter, "f_" + fKeysSel.memberName(), new int[0]);

        final Object emptyFEdit = editClass.getDeclaredConstructor().newInstance();
        setField(emptyFEdit, targetSel.memberName(), emptyFAfter);
        setField(emptyFEdit, beforeSel.memberName(), emptyFBefore);
        setField(emptyFEdit, afterSel.memberName(), emptyFAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult emptyFResult = registry.decode(resolver, emptyFEdit);
        assertTrue(emptyFResult.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, emptyFResult.detail().detailLevel());
        assertFalse(emptyFResult.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.movie.attr-partial"),
                emptyFResult.detail().degradationCode());
        assertEquals(
                Optional.of("Attr_Empty"),
                emptyFResult.detail().targets().get(0).id());
        assertEquals(
                Optional.of("EmptyAttr"), emptyFResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("EmptyAttr"), emptyFResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("EmptyAttr"), emptyFResult.detail().changes().get(0).after());
    }

    private static Class<?> defineInterfaceWithMethods(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                internalName,
                null,
                "java/lang/Object",
                null);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, entry.getKey(), entry.getValue(), null, null)
                    .visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineThrowingToStringBeanImplementingWithGetters(
            final DynamicClassLoader loader,
            final String internalName,
            final String[] interfaces,
            final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                internalName,
                null,
                "java/lang/Object",
                interfaces.length == 0 ? null : interfaces);
        emitDefaultCtor(cw, "java/lang/Object");
        emitThrowingToString(cw);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            final String methodName = entry.getKey();
            final String desc = entry.getValue();
            final String retDesc = returnDescriptor(desc);
            final String fieldName = "f_" + methodName;
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, retDesc, null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, retDesc);
            mv.visitInsn(returnOpcodeFor(retDesc));
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineSubclassBeanWithGetters(
            final DynamicClassLoader loader,
            final String internalName,
            final String superInternalName,
            final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        emitDefaultCtor(cw, superInternalName);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            final String methodName = entry.getKey();
            final String desc = entry.getValue();
            final String retDesc = returnDescriptor(desc);
            final String fieldName = "f_" + methodName;
            cw.visitField(Opcodes.ACC_PUBLIC, fieldName, retDesc, null, null).visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, retDesc);
            mv.visitInsn(returnOpcodeFor(retDesc));
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineSingleMethodBean(
            final DynamicClassLoader loader,
            final String internalName,
            final String methodName,
            final String methodDescriptor,
            final String fieldName) {
        final String retDesc = returnDescriptor(methodDescriptor);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultCtor(cw, "java/lang/Object");
        cw.visitField(Opcodes.ACC_PUBLIC, fieldName, retDesc, null, null).visitEnd();
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, methodDescriptor, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, fieldName, retDesc);
        mv.visitInsn(returnOpcodeFor(retDesc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static int returnOpcodeFor(final String retDesc) {
        return switch (retDesc) {
            case "I", "Z", "B", "S", "C" -> Opcodes.IRETURN;
            case "J" -> Opcodes.LRETURN;
            case "F" -> Opcodes.FRETURN;
            case "D" -> Opcodes.DRETURN;
            default -> Opcodes.ARETURN;
        };
    }

    private static Class<?> defineThrowingToStringHostGuidSubclass(
            final DynamicClassLoader loader, final VerifiedMemberResolver resolver, final String subclassInternalName) {
        final StaticSelector guidUuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS);
        final String baseInternal = guidUuidSel.ownerInternalName();
        if (!loader.hasDefined(baseInternal)) {
            defineThrowingToStringBeanWithGetters(
                    loader, baseInternal, Map.of(guidUuidSel.memberName(), "Ljava/lang/String;"));
        }
        if (subclassInternalName.equals(baseInternal)) {
            return loadDefinedClass(loader, baseInternal);
        }
        if (loader.hasDefined(subclassInternalName)) {
            return loadDefinedClass(loader, subclassInternalName);
        }
        return defineSubclassBean(loader, subclassInternalName, baseInternal);
    }

    private static Object instantiateHostGuid(
            final Class<?> guidType, final VerifiedMemberResolver resolver, final String uuid) throws Exception {
        final StaticSelector guidUuidSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS);
        final Object instance = guidType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(instance, "f_" + guidUuidSel.memberName(), uuid);
        return instance;
    }

    private static Class<?> defineThrowingToStringHostIdSubclass(
            final DynamicClassLoader loader, final VerifiedMemberResolver resolver, final String subclassInternalName) {
        final StaticSelector idValueSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
        final String baseInternal = idValueSel.ownerInternalName();
        if (!loader.hasDefined(baseInternal)) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, baseInternal, null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            emitThrowingToString(cw);
            cw.visitField(Opcodes.ACC_PUBLIC, idValueSel.memberName(), idValueSel.descriptor(), null, null)
                    .visitEnd();
            cw.visitEnd();
            loader.define(baseInternal.replace('/', '.'), cw.toByteArray());
        }
        if (subclassInternalName.equals(baseInternal)) {
            return loadDefinedClass(loader, baseInternal);
        }
        if (loader.hasDefined(subclassInternalName)) {
            return loadDefinedClass(loader, subclassInternalName);
        }
        return defineSubclassBean(loader, subclassInternalName, baseInternal);
    }

    private static Object instantiateHostId(
            final Class<?> idType, final VerifiedMemberResolver resolver, final String idValue) throws Exception {
        final StaticSelector idValueSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
        final Object instance = idType.getDeclaredConstructor().newInstance();
        setDeclaredFieldInHierarchy(instance, idValueSel.memberName(), idValue);
        return instance;
    }

    private static void setDeclaredFieldInHierarchy(final Object instance, final String fieldName, final Object value)
            throws Exception {
        Class<?> cursor = instance.getClass();
        while (cursor != null && cursor != Object.class) {
            try {
                final Field field = cursor.getDeclaredField(fieldName);
                field.setAccessible(true);
                field.set(instance, value);
                return;
            } catch (NoSuchFieldException ignored) {
                cursor = cursor.getSuperclass();
            }
        }
        throw new NoSuchFieldException(fieldName);
    }

    private static Class<?> loadDefinedClass(final DynamicClassLoader loader, final String internalName) {
        try {
            return loader.loadClass(internalName.replace('/', '.'));
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Expected defined class " + internalName, e);
        }
    }

    private static class DynamicClassLoader extends ClassLoader {
        private final Set<String> definedBinaryNames = java.util.concurrent.ConcurrentHashMap.newKeySet();

        DynamicClassLoader() {
            super(SwingUndoDecoderRegistryTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            definedBinaryNames.add(binaryName);
            return defineClass(binaryName, bytes, 0, bytes.length);
        }

        boolean hasDefined(final String internalName) {
            return definedBinaryNames.contains(internalName.replace('/', '.'));
        }
    }

    private static final class TrackingDynamicClassLoader extends DynamicClassLoader {
        private final Set<String> requested = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            requested.add(name);
            return super.loadClass(name, resolve);
        }

        void clearRequested() {
            requested.clear();
        }

        Set<String> requestedClasses() {
            return Set.copyOf(requested);
        }
    }

    @Test
    void nativeBridgePropagatesDecodeContextAndRecursiveLazyPostStatePending() throws Exception {
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                EditorTestFixtures.internal(TestBridgeWrapperEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                EditorTestFixtures.internal(TestBridgeWrapperEdit.class),
                                "a",
                                "L" + EditorTestFixtures.internal(TestAcUndoable.class) + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS,
                                EditorTestFixtures.internal(TestCompoundEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS,
                                EditorTestFixtures.internal(TestCompoundEdit.class),
                                "children",
                                "Ljava/util/List;",
                                StaticSelector.ACCESS_PUBLIC)),
                SwingUndoDecoderRegistryTest.class.getClassLoader());

        final VerifiedMemberResolver nativeResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                Map.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.undoable.class",
                                EditorTestFixtures.internal(TestAcUndoable.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-history.entry.presentation-name",
                                TestAcUndoable.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.group.class",
                                EditorTestFixtures.internal(TestGroupUndo.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.group.edits",
                                TestGroupUndo.class,
                                "getEdits",
                                "()Ljava/util/List;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.group.count", TestGroupUndo.class, "getCount", "()I"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.property.class",
                                EditorTestFixtures.internal(TestPropertyUndo.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.name",
                                TestPropertyUndo.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.object",
                                TestPropertyUndo.class,
                                "getObj",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.property",
                                TestPropertyUndo.class,
                                "getProperty",
                                "()Lkotlin/reflect/KMutableProperty1;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.can-redo",
                                TestPropertyUndo.class,
                                "getCanRedo",
                                "()Z"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.previous",
                                TestPropertyUndo.class,
                                "getPrevValue",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.post",
                                TestPropertyUndo.class,
                                "getPostValue",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.parameter-source.class",
                                EditorTestFixtures.internal(TestParameterSource.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.id",
                                TestParameterSource.class,
                                "getId",
                                EditorTestFixtures.desc(TestHostId.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.name",
                                TestParameterSource.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-model.id.value", TestHostId.class, "getValue", "()Ljava/lang/String;")),
                SwingUndoDecoderRegistryTest.class.getClassLoader());

        try (NativeHistoryDecoderRegistry nativeDecoders = new NativeHistoryDecoderRegistry();
                SwingUndoDecoderRegistry bridgingRegistry =
                        new SwingUndoDecoderRegistry(nativeDecoders, () -> Optional.of(nativeResolver))) {
            final TestParameterSource param = new TestParameterSource(new TestHostId("ParamAngleX"), "RenamedParam");
            final KMutableProperty1<TestParameterSource, String> nameProp =
                    new TestKotlinMutableProperty<>("name", TestParameterSource::getName);
            final TestPropertyUndo lazyPropertyUndo = new TestPropertyUndo("Rename", param, nameProp, "InitialParam");
            final TestBridgeWrapperEdit bridgeEdit = new TestBridgeWrapperEdit(lazyPropertyUndo);

            // 1) ADD_EDIT_TIP reads live target post-state -> FULL with lazyPostStatePending == false
            final SwingUndoDecoderRegistry.SwingDecodeResult tipResult = bridgingRegistry.decode(
                    swingResolver, bridgeEdit, SwingUndoDecoderRegistry.SwingUndoDecodeContext.ADD_EDIT_TIP);
            assertTrue(tipResult.tier2());
            assertFalse(tipResult.lazyPostStatePending());
            assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, tipResult.domain());
            assertEquals(SwingUndoDomainClassifier.BRIDGE_DOMAIN, tipResult.label());
            assertEquals(HistoryAction.DetailLevel.FULL, tipResult.detail().detailLevel());
            assertTrue(tipResult.detail().degradationCode().isEmpty());
            assertEquals(
                    Optional.of("InitialParam"),
                    tipResult.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("RenamedParam"),
                    tipResult.detail().changes().get(0).after());

            // 2) SNAPSHOT_PROJECTION withholds live target -> PARTIAL + post-state-unavailable + lazyPostStatePending
            final SwingUndoDecoderRegistry.SwingDecodeResult snapshotResult = bridgingRegistry.decode(
                    swingResolver, bridgeEdit, SwingUndoDecoderRegistry.SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
            assertTrue(snapshotResult.tier2());
            assertTrue(snapshotResult.lazyPostStatePending());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL, snapshotResult.detail().detailLevel());
            assertEquals(
                    Optional.of("history.detail.post-state-unavailable"),
                    snapshotResult.detail().degradationCode());
            assertEquals(
                    Optional.of("InitialParam"),
                    snapshotResult.detail().changes().get(0).before());
            assertTrue(snapshotResult.detail().changes().get(0).after().isEmpty());

            // 3) Nested GroupUndo inside bridge propagates lazyPostStatePending recursively
            final TestParameterSource secondParam =
                    new TestParameterSource(new TestHostId("ParamAngleY"), "SettledAfter");
            final TestPropertyUndo settledUndo =
                    new TestPropertyUndo("RenameY", secondParam, nameProp, "SettledBefore");
            settledUndo.simulateUndo("SettledAfter");
            final TestGroupUndo innerGroup = new TestGroupUndo("InnerGroup", List.of(lazyPropertyUndo, settledUndo));
            final TestGroupUndo outerGroup = new TestGroupUndo("OuterGroup", List.of(innerGroup));
            final TestBridgeWrapperEdit groupedBridgeEdit = new TestBridgeWrapperEdit(outerGroup);

            final SwingUndoDecoderRegistry.SwingDecodeResult groupedSnapshot = bridgingRegistry.decode(
                    swingResolver,
                    groupedBridgeEdit,
                    SwingUndoDecoderRegistry.SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
            assertTrue(groupedSnapshot.tier2());
            assertTrue(
                    groupedSnapshot.lazyPostStatePending(),
                    "nested GroupUndo with pending child must set lazyPostStatePending=true");
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL, groupedSnapshot.detail().detailLevel());

            final SwingUndoDecoderRegistry.SwingDecodeResult groupedTip = bridgingRegistry.decode(
                    swingResolver, groupedBridgeEdit, SwingUndoDecoderRegistry.SwingUndoDecodeContext.ADD_EDIT_TIP);
            assertTrue(groupedTip.tier2());
            assertFalse(
                    groupedTip.lazyPostStatePending(),
                    "nested GroupUndo resolved via ADD_EDIT_TIP must have lazyPostStatePending=false");
            assertEquals(HistoryAction.DetailLevel.FULL, groupedTip.detail().detailLevel());

            // 4) CompoundEdit wrapping bridged edit bubbles lazyPostStatePending == true under SNAPSHOT_PROJECTION
            final TestCompoundEdit compoundWithBridge = new TestCompoundEdit(List.of(bridgeEdit));
            final SwingUndoDecoderRegistry.SwingDecodeResult compoundSnap = bridgingRegistry.decode(
                    swingResolver,
                    compoundWithBridge,
                    SwingUndoDecoderRegistry.SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
            assertTrue(compoundSnap.tier2());
            assertTrue(
                    compoundSnap.lazyPostStatePending(),
                    "CompoundEdit wrapping bridged pending edit must bubble lazyPostStatePending=true");
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL, compoundSnap.detail().detailLevel());

            final TestCompoundEdit compoundWithGroupedBridge = new TestCompoundEdit(List.of(groupedBridgeEdit));
            final SwingUndoDecoderRegistry.SwingDecodeResult compoundGroupedSnap = bridgingRegistry.decode(
                    swingResolver,
                    compoundWithGroupedBridge,
                    SwingUndoDecoderRegistry.SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
            assertTrue(compoundGroupedSnap.tier2());
            assertTrue(
                    compoundGroupedSnap.lazyPostStatePending(),
                    "CompoundEdit wrapping bridged nested GroupUndo must bubble lazyPostStatePending=true");
        }
    }

    public static final class TestHostId {
        private final String value;

        TestHostId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class TestParameterSource {
        private final TestHostId id;
        private String name;

        TestParameterSource(final TestHostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public TestHostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        void setName(final String name) {
            this.name = name;
        }
    }

    public abstract static class TestAcUndoable {
        private final String name;

        TestAcUndoable(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class TestPropertyUndo extends TestAcUndoable {
        private final Object obj;
        private final KMutableProperty1<?, ?> property;
        private final Object prevValue;
        private Object postValue;
        private boolean canRedo;

        TestPropertyUndo(
                final String name, final Object obj, final KMutableProperty1<?, ?> property, final Object prevValue) {
            super(name);
            this.obj = obj;
            this.property = property;
            this.prevValue = prevValue;
            this.postValue = prevValue;
            this.canRedo = false;
        }

        public Object getObj() {
            return obj;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public boolean getCanRedo() {
            return canRedo;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return postValue;
        }

        void simulateUndo(final Object capturedPostValue) {
            this.postValue = capturedPostValue;
            this.canRedo = true;
        }
    }

    public static final class TestGroupUndo extends TestAcUndoable {
        private final List<TestAcUndoable> edits;

        TestGroupUndo(final String name, final List<TestAcUndoable> edits) {
            super(name);
            this.edits = edits;
        }

        public List<TestAcUndoable> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }

    public static final class TestBridgeWrapperEdit extends AbstractUndoableEdit {
        public final TestAcUndoable a;

        TestBridgeWrapperEdit(final TestAcUndoable wrapped) {
            this.a = wrapped;
        }

        @Override
        public String getPresentationName() {
            return "Bridged Native Edit";
        }
    }

    public static final class TestCompoundEdit extends CompoundEdit {
        public final List<Object> children;

        TestCompoundEdit(final List<Object> children) {
            this.children = children;
            end();
        }
    }

    @Test
    void sceneBlendingAddEditTipWithNullAfterReturnsPartialLazyPending() {
        final VerifiedMemberResolver resolver = sceneBlendingResolver(true);
        final TestSceneBlendingSource before = new TestSceneBlendingSource(
                new TestSbGuid("SB_GUID_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"), "Intro", List.of(new TestSbPlaylistItem(new TestSbGuid("SCENE_1"))))),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "DefaultGroup",
                        List.of(new TestSbSceneGroupItem(new TestSbGuid("SCENE_1"), TestSbBlendType.OVERWRITE, 1.0f)))),
                new TestSbGuid("PL_1"),
                new TestSbGuid("SG_1"));
        final TestSceneBlendingEdit edit = new TestSceneBlendingEdit("Edit Scene Blending", before, before, null);

        final SwingUndoDecoderRegistry.SwingDecodeResult result =
                registry.decode(resolver, edit, SwingUndoDecoderRegistry.SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertTrue(result.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, result.detail().detailLevel());
        assertTrue(result.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.scene-blending.settings-partial"),
                result.detail().degradationCode());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SCENE_BLENDING_SETTINGS_SUMMARY", "1", "1")),
                result.detail().changes().get(0).before());
        assertTrue(result.detail().changes().get(0).after().isEmpty());
    }

    @Test
    void sceneBlendingStructuredFieldDiffCoversAllNonCountAndSelectionEdits() {
        final VerifiedMemberResolver resolver = sceneBlendingResolver(true);

        // 1) Playlist rename
        final TestSceneBlendingSource plRenameBefore = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"), "Intro", List.of(new TestSbPlaylistItem(new TestSbGuid("S_1"))))),
                List.of(),
                new TestSbGuid("PL_1"),
                null);
        final TestSceneBlendingSource plRenameAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"), "MainLoop", List.of(new TestSbPlaylistItem(new TestSbGuid("S_1"))))),
                List.of(),
                new TestSbGuid("PL_1"),
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult plRenameRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Rename Playlist", plRenameAfter, plRenameBefore, plRenameAfter));
        assertFullNonEmptyDiff(plRenameRes, "sceneBlendingPlaylistName", "Intro", "MainLoop");

        // 2) Scene group rename
        final TestSceneBlendingSource sgRenameBefore = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "IdleGroup",
                        List.of(new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.OVERWRITE, 1.0f)))),
                null,
                new TestSbGuid("SG_1"));
        final TestSceneBlendingSource sgRenameAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "TalkGroup",
                        List.of(new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.OVERWRITE, 1.0f)))),
                null,
                new TestSbGuid("SG_1"));
        final SwingUndoDecoderRegistry.SwingDecodeResult sgRenameRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Rename Group", sgRenameAfter, sgRenameBefore, sgRenameAfter));
        assertFullNonEmptyDiff(sgRenameRes, "sceneBlendingSceneGroupName", "IdleGroup", "TalkGroup");

        // 3) Playlist item removal
        final TestSceneBlendingSource plRemoveBefore = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"),
                        "Intro",
                        List.of(
                                new TestSbPlaylistItem(new TestSbGuid("S_1")),
                                new TestSbPlaylistItem(new TestSbGuid("S_2"))))),
                List.of(),
                null,
                null);
        final TestSceneBlendingSource plRemoveAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"), "Intro", List.of(new TestSbPlaylistItem(new TestSbGuid("S_1"))))),
                List.of(),
                null,
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult plRemoveRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Remove Item", plRemoveAfter, plRemoveBefore, plRemoveAfter));
        assertFullDiffPropertyPresent(plRemoveRes, "sceneBlendingPlaylistItems");

        // 4) Playlist item reorder
        final TestSceneBlendingSource plReorderAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(
                        new TestSbGuid("PL_1"),
                        "Intro",
                        List.of(
                                new TestSbPlaylistItem(new TestSbGuid("S_2")),
                                new TestSbPlaylistItem(new TestSbGuid("S_1"))))),
                List.of(),
                null,
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult plReorderRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Reorder Item", plReorderAfter, plRemoveBefore, plReorderAfter));
        assertFullDiffPropertyPresent(plReorderRes, "sceneBlendingPlaylistItems");

        // 5) Scene group item reorder & removal
        final TestSceneBlendingSource sgItemsBefore = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "BlendGroup",
                        List.of(
                                new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.OVERWRITE, 1.0f),
                                new TestSbSceneGroupItem(new TestSbGuid("S_2"), TestSbBlendType.ADDITIVE, 0.5f)))),
                null,
                null);
        final TestSceneBlendingSource sgItemsReordered = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "BlendGroup",
                        List.of(
                                new TestSbSceneGroupItem(new TestSbGuid("S_2"), TestSbBlendType.ADDITIVE, 0.5f),
                                new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.OVERWRITE, 1.0f)))),
                null,
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult sgReorderRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Reorder SG", sgItemsReordered, sgItemsBefore, sgItemsReordered));
        assertFullDiffPropertyPresent(sgReorderRes, "sceneBlendingSceneGroupItems");

        // 6) Scene group item blend type switch (OVERWRITE <-> ADDITIVE)
        final TestSceneBlendingSource blendTypeAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "BlendGroup",
                        List.of(
                                new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.ADDITIVE, 1.0f),
                                new TestSbSceneGroupItem(new TestSbGuid("S_2"), TestSbBlendType.OVERWRITE, 0.5f)))),
                null,
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult blendTypeRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Change Type", blendTypeAfter, sgItemsBefore, blendTypeAfter));
        assertFullNonEmptyDiff(
                blendTypeRes,
                "sceneBlendingItemBlendType",
                HistoryVocabulary.encodeValueToken("SCENE_BLENDING_BLEND_TYPE_OVERWRITE"),
                HistoryVocabulary.encodeValueToken("SCENE_BLENDING_BLEND_TYPE_ADDITIVE"));

        // 7) Scene group item weight float change
        final TestSceneBlendingSource weightAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(),
                List.of(new TestSbSceneGroup(
                        new TestSbGuid("SG_1"),
                        "BlendGroup",
                        List.of(
                                new TestSbSceneGroupItem(new TestSbGuid("S_1"), TestSbBlendType.OVERWRITE, 0.35f),
                                new TestSbSceneGroupItem(new TestSbGuid("S_2"), TestSbBlendType.ADDITIVE, 0.5f)))),
                null,
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult weightRes = registry.decode(
                resolver, new TestSceneBlendingEdit("Change Weight", weightAfter, sgItemsBefore, weightAfter));
        assertFullNonEmptyDiff(weightRes, "sceneBlendingItemWeight", "1.0", "0.35");

        // 8) Selected playlist / scene group change
        final TestSceneBlendingSource selAfter = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                plRenameBefore.getPlaylists(),
                sgRenameBefore.getSceneGroups(),
                new TestSbGuid("PL_2"),
                new TestSbGuid("SG_2"));
        final TestSceneBlendingSource selBefore = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                plRenameBefore.getPlaylists(),
                sgRenameBefore.getSceneGroups(),
                new TestSbGuid("PL_1"),
                new TestSbGuid("SG_1"));
        final SwingUndoDecoderRegistry.SwingDecodeResult selRes =
                registry.decode(resolver, new TestSceneBlendingEdit("Select", selAfter, selBefore, selAfter));
        assertFullDiffPropertyPresent(selRes, "sceneBlendingSelectedPlaylist");
        assertFullDiffPropertyPresent(selRes, "sceneBlendingSelectedSceneGroup");
    }

    @Test
    void sceneBlendingDegradesSafelyOnMissingOptionalAliasesAndCollectionOverLimits() {
        // A) Missing optional granular alias authorization degrades safely to summary without throwing
        final VerifiedMemberResolver minimalResolver = sceneBlendingResolver(false);
        final TestSceneBlendingSource before = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(new TestSbGuid("PL_1"), "Old", List.of())),
                List.of(),
                new TestSbGuid("PL_1"),
                null);
        final TestSceneBlendingSource after = new TestSceneBlendingSource(
                new TestSbGuid("SB_1"),
                List.of(new TestSbPlaylist(new TestSbGuid("PL_1"), "New", List.of())),
                List.of(),
                new TestSbGuid("PL_2"),
                null);
        final SwingUndoDecoderRegistry.SwingDecodeResult minimalRes =
                registry.decode(minimalResolver, new TestSceneBlendingEdit("Rename", after, before, after));
        assertTrue(minimalRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, minimalRes.detail().detailLevel());
        assertEquals(1, minimalRes.detail().changes().size());
        assertEquals(
                Optional.of("sceneBlendingSettings"),
                minimalRes.detail().changes().get(0).property());

        // B) Exceeding traversal limit (>64 playlists) and change limit (>16) with very long names (>256 chars)
        final VerifiedMemberResolver fullResolver = sceneBlendingResolver(true);
        final List<TestSbPlaylist> manyBefore = new ArrayList<>();
        final List<TestSbPlaylist> manyAfter = new ArrayList<>();
        final String longPrefix = "P".repeat(300);
        for (int i = 0; i < 80; i++) {
            final TestSbGuid guid = new TestSbGuid("PL_" + i);
            manyBefore.add(new TestSbPlaylist(guid, longPrefix + "_before_" + i, List.of()));
            manyAfter.add(new TestSbPlaylist(guid, longPrefix + "_after_" + i, List.of()));
        }
        final TestSceneBlendingSource bigBefore =
                new TestSceneBlendingSource(new TestSbGuid("SB_BIG"), manyBefore, List.of(), null, null);
        final TestSceneBlendingSource bigAfter =
                new TestSceneBlendingSource(new TestSbGuid("SB_BIG"), manyAfter, List.of(), null, null);
        final SwingUndoDecoderRegistry.SwingDecodeResult bigRes =
                registry.decode(fullResolver, new TestSceneBlendingEdit("Batch Rename", bigAfter, bigBefore, bigAfter));
        assertTrue(bigRes.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, bigRes.detail().detailLevel());
        assertTrue(bigRes.detail().changes().size() <= SwingSceneBlendingUndoDecoder.MAX_CHANGES);
        assertTrue(bigRes.detail().changes().stream()
                .anyMatch(c -> c.after()
                        .map(v -> v.startsWith("@hv:SCENE_BLENDING_CHANGES_TRUNCATED("))
                        .orElse(false)));
        for (final HistoryChange change : bigRes.detail().changes()) {
            assertTrue(change.before().map(s -> s.length() <= 256).orElse(true));
            assertTrue(change.after().map(s -> s.length() <= 256).orElse(true));
        }
    }

    @Test
    void sceneBlendingReadOnlyAliasesExistAcrossAll21ReviewedCubismVersions() {
        final List<String> expectedAliases = List.of(
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS,
                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS);
        final List<String> versions = List.copyOf(
                dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest.reviewedCubismVersions());
        assertEquals(21, versions.size());
        final DynamicClassLoader loader = new DynamicClassLoader();
        for (final String version : versions) {
            final VerifiedMemberResolver resolver = EditorSwingHistorySliceLoader.loadForVersion(version, loader)
                    .orElseThrow();
            for (final String alias : expectedAliases) {
                assertTrue(
                        resolver.hasAlias(alias),
                        "Missing verified Scene Blending alias " + alias + " in Cubism " + version);
            }
        }
    }

    private static void assertFullNonEmptyDiff(
            final SwingUndoDecoderRegistry.SwingDecodeResult result,
            final String expectedProperty,
            final String expectedBefore,
            final String expectedAfter) {
        assertTrue(result.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, result.detail().detailLevel());
        assertFalse(result.lazyPostStatePending());
        final HistoryChange matched = result.detail().changes().stream()
                .filter(c -> Optional.of(expectedProperty).equals(c.property()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected change for property " + expectedProperty));
        assertEquals(Optional.of(expectedBefore), matched.before());
        assertEquals(Optional.of(expectedAfter), matched.after());
        assertNotEquals(matched.before(), matched.after());
    }

    private static void assertFullDiffPropertyPresent(
            final SwingUndoDecoderRegistry.SwingDecodeResult result, final String expectedProperty) {
        assertTrue(result.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, result.detail().detailLevel());
        assertFalse(result.lazyPostStatePending());
        final HistoryChange matched = result.detail().changes().stream()
                .filter(c -> Optional.of(expectedProperty).equals(c.property()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected change for property " + expectedProperty));
        assertTrue(matched.before().isPresent());
        assertTrue(matched.after().isPresent());
        assertNotEquals(matched.before(), matched.after());
    }

    private static VerifiedMemberResolver sceneBlendingResolver(final boolean includeOptionalGranularAliases) {
        final String sourceDesc = "L" + EditorTestFixtures.internal(TestSceneBlendingSource.class) + ";";
        final String guidDesc = "L" + EditorTestFixtures.internal(TestSbGuid.class) + ";";
        final String blendTypeDesc = "L" + EditorTestFixtures.internal(TestSbBlendType.class) + ";";
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.classSelector(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
                        EditorTestFixtures.internal(TestSceneBlendingEdit.class)),
                StaticSelector.field(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS,
                        EditorTestFixtures.internal(TestSceneBlendingEdit.class),
                        "b",
                        sourceDesc,
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.field(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS,
                        EditorTestFixtures.internal(TestSceneBlendingEdit.class),
                        "c",
                        sourceDesc,
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.field(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS,
                        EditorTestFixtures.internal(TestSceneBlendingEdit.class),
                        "d",
                        sourceDesc,
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS,
                        TestSceneBlendingSource.class,
                        "getGuid",
                        "()" + guidDesc),
                EditorTestFixtures.method(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS,
                        TestSbGuid.class,
                        "getUuidString",
                        "()Ljava/lang/String;"),
                EditorTestFixtures.method(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS,
                        TestSceneBlendingSource.class,
                        "getPlaylists",
                        "()Ljava/util/List;"),
                EditorTestFixtures.method(
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS,
                        TestSceneBlendingSource.class,
                        "getSceneGroups",
                        "()Ljava/util/List;")));
        if (includeOptionalGranularAliases) {
            selectors.addAll(List.of(
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS,
                            TestSceneBlendingSource.class,
                            "getSelectedPlaylistGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS,
                            TestSceneBlendingSource.class,
                            "getSelectedSceneGroupGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS,
                            TestSbPlaylist.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS,
                            TestSbPlaylist.class,
                            "getName",
                            "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS,
                            TestSbPlaylist.class,
                            "getList",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS,
                            TestSbPlaylistItem.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS,
                            TestSbSceneGroup.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS,
                            TestSbSceneGroup.class,
                            "getName",
                            "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS,
                            TestSbSceneGroup.class,
                            "getList",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS,
                            TestSbSceneGroupItem.class,
                            "getSceneGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS,
                            TestSbSceneGroupItem.class,
                            "getType",
                            "()" + blendTypeDesc),
                    EditorTestFixtures.method(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS,
                            TestSbSceneGroupItem.class,
                            "getWeight",
                            "()F"),
                    new StaticSelector(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS,
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS,
                            StaticSelector.Kind.FIELD,
                            EditorTestFixtures.internal(TestSbBlendType.class),
                            "OVERWRITE",
                            blendTypeDesc,
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                            0),
                    new StaticSelector(
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS,
                            EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS,
                            StaticSelector.Kind.FIELD,
                            EditorTestFixtures.internal(TestSbBlendType.class),
                            "ADDITIVE",
                            blendTypeDesc,
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                            0)));
        }
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                selectors,
                SwingUndoDecoderRegistryTest.class.getClassLoader());
    }

    public static final class TestSbGuid {
        private final String uuid;

        TestSbGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }
    }

    public static final class TestSbBlendType {
        public static final TestSbBlendType OVERWRITE = new TestSbBlendType();
        public static final TestSbBlendType ADDITIVE = new TestSbBlendType();
    }

    public static final class TestSbPlaylistItem {
        private final TestSbGuid guid;

        TestSbPlaylistItem(final TestSbGuid guid) {
            this.guid = guid;
        }

        public TestSbGuid getGuid() {
            return guid;
        }
    }

    public static final class TestSbPlaylist {
        private final TestSbGuid guid;
        private final String name;
        private final List<TestSbPlaylistItem> list;

        TestSbPlaylist(final TestSbGuid guid, final String name, final List<TestSbPlaylistItem> list) {
            this.guid = guid;
            this.name = name;
            this.list = list;
        }

        public TestSbGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public List<TestSbPlaylistItem> getList() {
            return list;
        }
    }

    public static final class TestSbSceneGroupItem {
        private final TestSbGuid sceneGuid;
        private final TestSbBlendType type;
        private final float weight;

        TestSbSceneGroupItem(final TestSbGuid sceneGuid, final TestSbBlendType type, final float weight) {
            this.sceneGuid = sceneGuid;
            this.type = type;
            this.weight = weight;
        }

        public TestSbGuid getSceneGuid() {
            return sceneGuid;
        }

        public TestSbBlendType getType() {
            return type;
        }

        public float getWeight() {
            return weight;
        }
    }

    public static final class TestSbSceneGroup {
        private final TestSbGuid guid;
        private final String name;
        private final List<TestSbSceneGroupItem> list;

        TestSbSceneGroup(final TestSbGuid guid, final String name, final List<TestSbSceneGroupItem> list) {
            this.guid = guid;
            this.name = name;
            this.list = list;
        }

        public TestSbGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public List<TestSbSceneGroupItem> getList() {
            return list;
        }
    }

    public static final class TestSceneBlendingSource {
        private final TestSbGuid guid;
        private final List<TestSbPlaylist> playlists;
        private final List<TestSbSceneGroup> sceneGroups;
        private final TestSbGuid selectedPlaylistGuid;
        private final TestSbGuid selectedSceneGroupGuid;

        TestSceneBlendingSource(
                final TestSbGuid guid,
                final List<TestSbPlaylist> playlists,
                final List<TestSbSceneGroup> sceneGroups,
                final TestSbGuid selectedPlaylistGuid,
                final TestSbGuid selectedSceneGroupGuid) {
            this.guid = guid;
            this.playlists = playlists;
            this.sceneGroups = sceneGroups;
            this.selectedPlaylistGuid = selectedPlaylistGuid;
            this.selectedSceneGroupGuid = selectedSceneGroupGuid;
        }

        public TestSbGuid getGuid() {
            return guid;
        }

        public List<TestSbPlaylist> getPlaylists() {
            return playlists;
        }

        public List<TestSbSceneGroup> getSceneGroups() {
            return sceneGroups;
        }

        public TestSbGuid getSelectedPlaylistGuid() {
            return selectedPlaylistGuid;
        }

        public TestSbGuid getSelectedSceneGroupGuid() {
            return selectedSceneGroupGuid;
        }
    }

    public static final class TestSceneBlendingEdit extends AbstractUndoableEdit {
        private final String label;
        public TestSceneBlendingSource b;
        public TestSceneBlendingSource c;
        public TestSceneBlendingSource d;

        TestSceneBlendingEdit(
                final String label,
                final TestSceneBlendingSource target,
                final TestSceneBlendingSource before,
                final TestSceneBlendingSource after) {
            this.label = label;
            this.b = target;
            this.c = before;
            this.d = after;
        }

        @Override
        public String getPresentationName() {
            return label;
        }
    }
}
