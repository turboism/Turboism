package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativeExtensionBridgeSupportTest {

    private static final String TEST_CAPABILITY = "cubism.editor-model.extension-bridge-support.test";
    private static final String ALIAS_TEST_EXTENSION_CLASS = "cubism.editor-model.test-extension.class";
    private static final String ALIAS_TEST_EXTENSION_CREATE = "cubism.editor-model.test-extension.create";
    private static final String ALIAS_INVALID_EXTENSION_CREATE = "cubism.editor-model.invalid-extension.create";
    private static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";
    private static final String ALIAS_TEST_WARP_CLASS = "cubism.editor-model.warp.class";

    @Test
    void idValueAndGuidValueHandleNullBlankNonStringAndValidValues() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();

        assertNull(NativeExtensionBridgeSupport.idValue(resolver, null));
        assertNull(NativeExtensionBridgeSupport.idValue(resolver, new FakeId("")));
        assertNull(NativeExtensionBridgeSupport.idValue(resolver, new FakeId("   ")));
        assertNull(NativeExtensionBridgeSupport.idValue(resolver, new FakeId(Integer.valueOf(42))));
        assertEquals("ParamAngleX", NativeExtensionBridgeSupport.idValue(resolver, new FakeId("ParamAngleX")));

        assertNull(NativeExtensionBridgeSupport.guidValue(resolver, null));
        assertNull(NativeExtensionBridgeSupport.guidValue(resolver, new FakeGuid("")));
        assertNull(NativeExtensionBridgeSupport.guidValue(resolver, new FakeGuid(" \t ")));
        assertNull(NativeExtensionBridgeSupport.guidValue(resolver, new FakeGuid(Boolean.TRUE)));
        assertEquals("guid-1", NativeExtensionBridgeSupport.guidValue(resolver, new FakeGuid("guid-1")));
    }

    @Test
    void findExtensionHandlesNonListEmptyNullEntriesAndMatchesWithIndex() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();

        try (VerifiedClassCheck extensionCheck = resolver.bindClass(ALIAS_TEST_EXTENSION_CLASS)) {
            final FakeSource nonListSource = new FakeSource("Src0", "not-a-list", null);
            assertNull(NativeExtensionBridgeSupport.findExtension(resolver, nonListSource, h -> extensionCheck));

            final FakeSource emptySource = new FakeSource("Src1", List.of(), null);
            assertNull(NativeExtensionBridgeSupport.findExtension(resolver, emptySource, h -> extensionCheck));

            final FakeSource noMatchSource = new FakeSource("Src2", Arrays.asList(null, new Object()), null);
            assertNull(NativeExtensionBridgeSupport.findExtension(resolver, noMatchSource, h -> extensionCheck));

            final FakeExtension matchingExtension = new FakeExtension();
            final FakeSource matchingSource =
                    new FakeSource("Src3", Arrays.asList(null, new Object(), matchingExtension), null);
            final NativeExtensionBridgeSupport.ExtensionMatch match =
                    NativeExtensionBridgeSupport.findExtension(resolver, matchingSource, h -> extensionCheck);
            assertNotNull(match);
            assertSame(matchingExtension, match.extension());
            assertEquals(2, match.index());
        }
    }

    @Test
    void resolveModelingContextAndCompletePackHandleMissingDocumentAndContextParts() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();

        FakeApp.instance = null;
        final IllegalStateException noApp = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveModelingContext(resolver, "ctx unavailable"));
        assertEquals("The active Cubism document is not a modeling document.", noApp.getMessage());

        FakeApp.instance = new FakeApp(null);
        assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveCompletePack(resolver, "pack unavailable"));

        FakeApp.instance = new FakeApp(new Object());
        assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveModelingContext(resolver, "ctx unavailable"));

        final Object completePack = new Object();
        final FakeModelingDocument docWithoutEditMode = new FakeModelingDocument(null, new FakeView(completePack));
        FakeApp.instance = new FakeApp(docWithoutEditMode);
        final IllegalStateException missingEditMode = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveModelingContext(resolver, "ctx unavailable"));
        assertEquals("ctx unavailable", missingEditMode.getMessage());
        assertSame(completePack, NativeExtensionBridgeSupport.resolveCompletePack(resolver, "pack unavailable"));

        final FakeModelingDocument docWithoutView = new FakeModelingDocument(new Object(), null);
        FakeApp.instance = new FakeApp(docWithoutView);
        final IllegalStateException missingView = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveCompletePack(resolver, "pack unavailable"));
        assertEquals("pack unavailable", missingView.getMessage());

        final Object editMode = new Object();
        FakeApp.instance = new FakeApp(new FakeModelingDocument(editMode, new FakeView(completePack)));
        final NativeExtensionBridgeSupport.ModelingContext context =
                NativeExtensionBridgeSupport.resolveModelingContext(resolver, "ctx unavailable");
        assertSame(completePack, context.completePack());
        assertSame(editMode, context.editMode());
    }

    @Test
    void admitKeyformAndExtensionUndoValidateHandlerAdmissionAndReplayListener() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final FakeEdit edit = new FakeEdit(true);

        final FakeSource missingHandlerSource = new FakeSource("Warp1", List.of(), null);
        final IllegalStateException noHandler = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.admitKeyformUndo(
                        resolver, edit, "Label", missingHandlerSource, "handler missing"));
        assertEquals("handler missing", noHandler.getMessage());

        final FakeSource validSource = new FakeSource("Warp1", List.of(), new FakeHandler());
        NativeExtensionBridgeSupport.admitKeyformUndo(resolver, edit, "Label", validSource, "handler missing");
        assertEquals(1, edit.undos.size());

        final FakeEdit rejectingEdit = new FakeEdit(false);
        assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.admitKeyformUndo(
                        resolver, rejectingEdit, "Label", validSource, "handler missing"));

        final AtomicInteger replayCount = new AtomicInteger();
        final FakeExtension extension = new FakeExtension();
        NativeExtensionBridgeSupport.admitExtensionUndo(
                resolver, edit, "Label", validSource, extension, 3, false, replayCount::incrementAndGet);
        assertEquals(2, edit.undos.size());
        final FakeExtensionUndo extensionUndo = (FakeExtensionUndo) edit.undos.get(1);
        assertSame(validSource, extensionUndo.targetSource);
        assertSame(extension, extensionUndo.extension);
        assertEquals(3, extensionUndo.index);
        assertEquals(false, extensionUndo.isAdd);
        assertEquals(1, extensionUndo.listeners.size());
        extensionUndo.listeners.get(0).executed(null);
        assertEquals(1, replayCount.get());
    }

    @Test
    void parameterResolutionAndIndexingHandleMissingListsSourcesAndGuids() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();

        final FakeModel noParamSetModel = new FakeModel(null, List.of());
        assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveParameter(
                        resolver, noParamSetModel, new ParameterId("ParamX")));
        assertTrue(NativeExtensionBridgeSupport.indexParametersByGuid(resolver, noParamSetModel)
                .isEmpty());

        final FakeParameter noSourceParam = new FakeParameter(new FakeId("ParamNoSource"), null);
        final FakeParameter noGuidParam = new FakeParameter(new FakeId("ParamNoGuid"), new FakeParameterSource(null));
        final FakeParameter blankGuidParam =
                new FakeParameter(new FakeId("ParamBlankGuid"), new FakeParameterSource(new FakeGuid(" ")));
        final FakeGuid validGuid = new FakeGuid("guid-valid");
        final FakeParameterSource validSource = new FakeParameterSource(validGuid);
        final FakeParameter validParam = new FakeParameter(new FakeId("ParamValid"), validSource);

        final FakeModel model = new FakeModel(
                new FakeParameterSet(
                        Arrays.asList(null, new Object(), noSourceParam, noGuidParam, blankGuidParam, validParam)),
                List.of());

        assertThrows(
                NoSuchElementException.class,
                () -> NativeExtensionBridgeSupport.resolveParameter(resolver, model, new ParameterId("Missing")));
        assertSame(
                validParam,
                NativeExtensionBridgeSupport.resolveParameter(resolver, model, new ParameterId("ParamValid")));

        final IllegalStateException missingSource = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveParameterTarget(
                        resolver, model, new ParameterId("ParamNoSource")));
        assertEquals("Editor parameter source is unavailable for: ParamNoSource", missingSource.getMessage());

        final IllegalStateException blankGuid = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveParameterTarget(
                        resolver, model, new ParameterId("ParamBlankGuid")));
        assertEquals("Editor parameter GUID is unavailable for: ParamBlankGuid", blankGuid.getMessage());

        final NativeExtensionBridgeSupport.ParameterTarget target =
                NativeExtensionBridgeSupport.resolveParameterTarget(resolver, model, new ParameterId("ParamValid"));
        assertSame(validParam, target.parameter());
        assertSame(validSource, target.source());
        assertSame(validGuid, target.guid());
        assertEquals("guid-valid", target.guidValue());

        final IllegalStateException missingGuid = assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveParameterGuid(
                        resolver, model, new ParameterId("ParamNoGuid")));
        assertEquals("Editor parameter GUID is unavailable for: ParamNoGuid", missingGuid.getMessage());
        assertSame(
                validGuid,
                NativeExtensionBridgeSupport.resolveParameterGuid(resolver, model, new ParameterId("ParamValid")));

        final Map<String, ParameterId> indexed = NativeExtensionBridgeSupport.indexParametersByGuid(resolver, model);
        assertEquals(Map.of("guid-valid", new ParameterId("ParamValid")), indexed);
    }

    @Test
    void resolveWarpDeformerAndRefreshModelCoverEdgeCases() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();

        final FakeModel noDeformersModel = new FakeModel(null, "not-a-list");
        assertThrows(
                IllegalStateException.class,
                () -> NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver, noDeformersModel, new DeformerId("Warp1"), null, "not warp"));

        final FakeWarpSource warpSource = new FakeWarpSource("Warp1");
        final FakeWarpDeformer warpDeformer = new FakeWarpDeformer(warpSource);
        final FakeDeformer nonWarpDeformerWithWarpSource = new FakeDeformer(new FakeWarpSource("HalfWarp"));
        final FakeDeformer rotationDeformer = new FakeDeformer(new FakeSource("Rot1", List.of(), null));
        final FakeModel model = new FakeModel(
                null,
                Arrays.asList(
                        null, new FakeDeformer(null), rotationDeformer, nonWarpDeformerWithWarpSource, warpDeformer));

        assertThrows(
                NoSuchElementException.class,
                () -> NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver,
                        model,
                        new DeformerId("Missing"),
                        GeneratedEditorBridgeExtensionsCallSites::warpClass,
                        "not warp"));

        final IllegalArgumentException notWarpSource = assertThrows(
                IllegalArgumentException.class,
                () -> NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver, model, new DeformerId("Rot1"), null, "custom not warp"));
        assertEquals("custom not warp", notWarpSource.getMessage());

        // Without requiredDeformerClass, warp source alone suffices; with it, deformer class is enforced.
        final NativeExtensionBridgeSupport.WarpDeformerMatch relaxedMatch =
                NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver, model, new DeformerId("HalfWarp"), null, "strict not warp");
        assertSame(nonWarpDeformerWithWarpSource, relaxedMatch.deformer());
        final IllegalArgumentException strictMismatch = assertThrows(
                IllegalArgumentException.class,
                () -> NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver,
                        model,
                        new DeformerId("HalfWarp"),
                        GeneratedEditorBridgeExtensionsCallSites::warpClass,
                        "strict not warp"));
        assertEquals("strict not warp", strictMismatch.getMessage());

        final NativeExtensionBridgeSupport.WarpDeformerMatch validMatch =
                NativeExtensionBridgeSupport.resolveWarpDeformer(
                        resolver,
                        model,
                        new DeformerId("Warp1"),
                        GeneratedEditorBridgeExtensionsCallSites::warpClass,
                        "strict not warp");
        assertSame(warpDeformer, validMatch.deformer());
        assertSame(warpSource, validMatch.source());

        final FakeModelSource modelSource = new FakeModelSource();
        NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
        assertEquals(1, modelSource.updateCount);
    }

    @Test
    void requireAuthoringRuntimeRejectsNullAndAcceptsNonNull() {
        final UnsupportedOperationException thrown = assertThrows(
                UnsupportedOperationException.class,
                () -> NativeExtensionBridgeSupport.requireAuthoringRuntime(null, "runtime unavailable"));
        assertEquals("runtime unavailable", thrown.getMessage());

        final TestHost host = new TestHost();
        final PhysicsAuthoringRuntime runtime =
                new PhysicsAuthoringRuntime(write -> {}, host.resolver(), (subject, label) -> {});
        NativeExtensionBridgeSupport.requireAuthoringRuntime(runtime, "runtime unavailable");
    }

    @Test
    void admitExtensionApplyUndoHandlesNewValidInvalidAndExistingExtensions() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final PhysicsAuthoringRuntime runtime =
                new PhysicsAuthoringRuntime(write -> {}, resolver, (subject, label) -> {});
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeSource targetSource = new FakeSource("Warp1", new ArrayList<>(), new FakeHandler());

        try (VerifiedConstructorCallSite validCreate = resolver.bindConstructor(ALIAS_TEST_EXTENSION_CREATE);
                VerifiedConstructorCallSite invalidCreate = resolver.bindConstructor(ALIAS_INVALID_EXTENSION_CREATE);
                VerifiedClassCheck extensionCheck = resolver.bindClass(ALIAS_TEST_EXTENSION_CLASS)) {
            // 1. New extension created, type-checked, and admitted with index = -1, isAdd = true.
            final FakeEdit createEdit = new FakeEdit(true);
            final Object created = NativeExtensionBridgeSupport.admitExtensionApplyUndo(
                    resolver,
                    runtime,
                    createEdit,
                    "Apply New",
                    modelSource,
                    targetSource,
                    null,
                    "handler missing",
                    h -> validCreate,
                    h -> extensionCheck,
                    "invalid extension");
            assertTrue(created instanceof FakeExtension);
            assertSame(targetSource, ((FakeExtension) created).owner);
            assertEquals(2, createEdit.undos.size());
            assertEquals("keyform-undo:Apply New", createEdit.undos.get(0));
            final FakeExtensionUndo addUndo = (FakeExtensionUndo) createEdit.undos.get(1);
            assertSame(targetSource, addUndo.targetSource);
            assertSame(created, addUndo.extension);
            assertEquals(-1, addUndo.index);
            assertTrue(addUndo.isAdd);
            assertEquals(1, addUndo.listeners.size());
            addUndo.listeners.get(0).executed(null);
            assertEquals(1, modelSource.updateCount);

            // 2. Invalid extension instance throws IllegalStateException and does not admit extension undo.
            final FakeEdit invalidEdit = new FakeEdit(true);
            final IllegalStateException invalid = assertThrows(
                    IllegalStateException.class,
                    () -> NativeExtensionBridgeSupport.admitExtensionApplyUndo(
                            resolver,
                            runtime,
                            invalidEdit,
                            "Apply Invalid",
                            modelSource,
                            targetSource,
                            null,
                            "handler missing",
                            h -> invalidCreate,
                            h -> extensionCheck,
                            "invalid extension"));
            assertEquals("invalid extension", invalid.getMessage());
            assertEquals(1, invalidEdit.undos.size());

            // 3. Existing extension skips constructor and admits SimpleUndo via PhysicsAuthoringRuntime.
            final FakeEdit updateEdit = new FakeEdit(true);
            final FakeExtension existingExtension = new FakeExtension(targetSource);
            final NativeExtensionBridgeSupport.ExtensionMatch existingMatch =
                    new NativeExtensionBridgeSupport.ExtensionMatch(existingExtension, 1);
            final Object updatedResult = NativeExtensionBridgeSupport.admitExtensionApplyUndo(
                    resolver,
                    runtime,
                    updateEdit,
                    "Apply Existing",
                    modelSource,
                    targetSource,
                    existingMatch,
                    "handler missing",
                    h -> invalidCreate,
                    h -> extensionCheck,
                    "invalid extension");
            assertNull(updatedResult);
            assertEquals(2, updateEdit.undos.size());
            assertEquals("keyform-undo:Apply Existing", updateEdit.undos.get(0));
            final FakeExtensionUndo simpleUndo = (FakeExtensionUndo) updateEdit.undos.get(1);
            assertEquals("Apply Existing", simpleUndo.simpleLabel);
            assertSame(existingExtension, simpleUndo.extension);
            assertEquals(1, simpleUndo.listeners.size());
            simpleUndo.listeners.get(0).executed(null);
            assertEquals(2, modelSource.updateCount);
        }
    }

    @Test
    void attachExtensionIfCreatedAdmitExtensionRemovalUndoAndDetachExtensionRouteThroughHandles() {
        final TestHost host = new TestHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final FakeModelSource modelSource = new FakeModelSource();
        final List<Object> backingExtensions = new ArrayList<>();
        final FakeSource targetSource =
                new FakeSource("Warp1", backingExtensions, backingExtensions, new FakeHandler());
        final FakeExtension extension = new FakeExtension(targetSource);

        NativeExtensionBridgeSupport.attachExtensionIfCreated(resolver, targetSource, null);
        assertTrue(backingExtensions.isEmpty());

        NativeExtensionBridgeSupport.attachExtensionIfCreated(resolver, targetSource, extension);
        assertEquals(List.of(extension), backingExtensions);

        final FakeEdit removeEdit = new FakeEdit(true);
        final NativeExtensionBridgeSupport.ExtensionMatch match =
                new NativeExtensionBridgeSupport.ExtensionMatch(extension, 0);
        NativeExtensionBridgeSupport.admitExtensionRemovalUndo(
                resolver, removeEdit, "Remove Ext", modelSource, targetSource, match);
        assertEquals(1, removeEdit.undos.size());
        final FakeExtensionUndo removeUndo = (FakeExtensionUndo) removeEdit.undos.get(0);
        assertSame(targetSource, removeUndo.targetSource);
        assertSame(extension, removeUndo.extension);
        assertEquals(0, removeUndo.index);
        assertEquals(false, removeUndo.isAdd);
        assertEquals(1, removeUndo.listeners.size());
        removeUndo.listeners.get(0).executed(null);
        assertEquals(1, modelSource.updateCount);

        NativeExtensionBridgeSupport.detachExtension(resolver, targetSource, extension);
        assertTrue(backingExtensions.isEmpty());
    }

    private static final class TestHost {
        VerifiedMemberResolver resolver() {
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            NativeExtensionBridgeSelectors.ALIAS_APP_INSTANCE,
                            internal(FakeApp.class),
                            "getInstance",
                            "()" + EditorTestFixtures.type(FakeApp.class),
                            StaticSelector.ACCESS_PUBLIC),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_CURRENT_DOCUMENT,
                            FakeApp.class,
                            "currentDocument",
                            "()Ljava/lang/Object;"),
                    StaticSelector.classSelector(
                            NativeExtensionBridgeSelectors.ALIAS_MODELING_DOCUMENT_CLASS,
                            internal(FakeModelingDocument.class)),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_MODELING_EDIT_MODE,
                            FakeModelingDocument.class,
                            "editMode",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_MODELING_LAST_ACTIVE_VIEW,
                            FakeModelingDocument.class,
                            "lastActiveView",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_VIEW_COMPLETE_PACK,
                            FakeView.class,
                            "completePack",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_ALL_DEFORMERS,
                            FakeModel.class,
                            "allDeformers",
                            "()Ljava/lang/Object;"),
                    StaticSelector.classSelector(ALIAS_TEST_WARP_CLASS, internal(FakeWarpDeformer.class)),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_DEFORMER_SOURCE,
                            FakeDeformer.class,
                            "source",
                            "()Ljava/lang/Object;"),
                    StaticSelector.classSelector(
                            NativeExtensionBridgeSelectors.ALIAS_WARP_SOURCE_CLASS, internal(FakeWarpSource.class)),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_UPDATE_INSTANCES,
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_PARAMETER_SET,
                            FakeModel.class,
                            "parameterSet",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_PARAMETERS,
                            FakeParameterSet.class,
                            "parameters",
                            "()Ljava/lang/Object;"),
                    StaticSelector.classSelector(
                            NativeExtensionBridgeSelectors.ALIAS_PARAMETER_CLASS, internal(FakeParameter.class)),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_PARAMETER_SOURCE,
                            FakeParameter.class,
                            "source",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_PARAMETER_ID,
                            FakeParameter.class,
                            "id",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_PARAM_GUID,
                            FakeParameterSource.class,
                            "guid",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_SOURCE_ID,
                            FakeSource.class,
                            "id",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_ID_VALUE,
                            FakeId.class,
                            "value",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_GUID_VALUE,
                            FakeGuid.class,
                            "value",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_EXTENSIONS,
                            FakeSource.class,
                            "extensions",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_ADD_EXTENSION,
                            FakeSource.class,
                            "addExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_REMOVE_EXTENSION,
                            FakeSource.class,
                            "removeExtension",
                            "(Ljava/lang/Object;)V"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_HANDLER,
                            FakeSource.class,
                            "handler",
                            "()Ljava/lang/Object;"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_KEYFORM_UNDO,
                            FakeHandler.class,
                            "createUndoForKeyformEdit",
                            "(Ljava/lang/String;)Ljava/lang/Object;"),
                    StaticSelector.constructor(
                            NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD_REMOVE_EXTENSION,
                            internal(FakeExtensionUndo.class),
                            "(Ljava/lang/Object;Ljava/lang/Object;IZ)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            ALIAS_SIMPLE_UNDO_CREATE,
                            internal(FakeExtensionUndo.class),
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD,
                            FakeEdit.class,
                            "add",
                            "(Ljava/lang/Object;Z)Z"),
                    method(
                            NativeExtensionBridgeSelectors.ALIAS_UNDO_ADD_LISTENER,
                            FakeExtensionUndo.class,
                            "addListener",
                            "(" + EditorTestFixtures.type(EditorTestFixtures.UndoListener.class) + ")V"),
                    StaticSelector.classSelector(
                            NativeExtensionBridgeSelectors.ALIAS_UNDO_LISTENER_CLASS,
                            internal(EditorTestFixtures.UndoListener.class)),
                    StaticSelector.classSelector(ALIAS_TEST_EXTENSION_CLASS, internal(FakeExtension.class)),
                    StaticSelector.constructor(
                            ALIAS_TEST_EXTENSION_CREATE,
                            internal(FakeExtension.class),
                            "(Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            ALIAS_INVALID_EXTENSION_CREATE,
                            internal(FakeInvalidExtension.class),
                            "(Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC));
            final List<String> aliases =
                    selectors.stream().map(StaticSelector::alias).toList();
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of(TEST_CAPABILITY),
                    Map.of(TEST_CAPABILITY, aliases),
                    selectors,
                    NativeExtensionBridgeSupportTest.class.getClassLoader());
        }
    }

    public static final class FakeApp {
        static FakeApp instance;
        private final Object document;

        FakeApp(final Object document) {
            this.document = document;
        }

        public static FakeApp getInstance() {
            return instance;
        }

        public Object currentDocument() {
            return document;
        }
    }

    public static final class FakeModelingDocument {
        private final Object editMode;
        private final Object view;

        FakeModelingDocument(final Object editMode, final Object view) {
            this.editMode = editMode;
            this.view = view;
        }

        public Object editMode() {
            return editMode;
        }

        public Object lastActiveView() {
            return view;
        }
    }

    public static final class FakeView {
        private final Object completePack;

        FakeView(final Object completePack) {
            this.completePack = completePack;
        }

        public Object completePack() {
            return completePack;
        }
    }

    public static final class FakeModel {
        private final Object parameterSet;
        private final Object deformers;

        FakeModel(final Object parameterSet, final Object deformers) {
            this.parameterSet = parameterSet;
            this.deformers = deformers;
        }

        public Object parameterSet() {
            return parameterSet;
        }

        public Object allDeformers() {
            return deformers;
        }
    }

    public static final class FakeModelSource {
        int updateCount;

        public void updateInstances() {
            updateCount++;
        }
    }

    public static final class FakeParameterSet {
        private final Object parameters;

        FakeParameterSet(final Object parameters) {
            this.parameters = parameters;
        }

        public Object parameters() {
            return parameters;
        }
    }

    public static final class FakeParameter {
        private final Object id;
        private final Object source;

        FakeParameter(final Object id, final Object source) {
            this.id = id;
            this.source = source;
        }

        public Object id() {
            return id;
        }

        public Object source() {
            return source;
        }
    }

    public static final class FakeParameterSource {
        private final Object guid;

        FakeParameterSource(final Object guid) {
            this.guid = guid;
        }

        public Object guid() {
            return guid;
        }
    }

    public static class FakeDeformer {
        private final Object source;

        FakeDeformer(final Object source) {
            this.source = source;
        }

        public Object source() {
            return source;
        }
    }

    public static final class FakeWarpDeformer extends FakeDeformer {
        FakeWarpDeformer(final Object source) {
            super(source);
        }
    }

    public static class FakeSource {
        private final FakeId id;
        private final Object extensions;
        private final List<Object> mutableExtensions;
        private final Object handler;

        FakeSource(final String id, final Object extensions, final Object handler) {
            this(id, extensions, null, handler);
        }

        FakeSource(
                final String id, final Object extensions, final List<Object> mutableExtensions, final Object handler) {
            this.id = new FakeId(id);
            this.extensions = extensions;
            this.mutableExtensions = mutableExtensions;
            this.handler = handler;
        }

        public Object id() {
            return id;
        }

        public Object extensions() {
            return extensions;
        }

        public Object handler() {
            return handler;
        }

        public void addExtension(final Object extension) {
            if (mutableExtensions != null) {
                mutableExtensions.add(extension);
            }
        }

        public void removeExtension(final Object extension) {
            if (mutableExtensions != null) {
                mutableExtensions.remove(extension);
            }
        }
    }

    public static final class FakeWarpSource extends FakeSource {
        FakeWarpSource(final String id) {
            super(id, List.of(), null);
        }
    }

    public static final class FakeId {
        private final Object value;

        FakeId(final Object value) {
            this.value = value;
        }

        public Object value() {
            return value;
        }
    }

    public static final class FakeGuid {
        private final Object value;

        FakeGuid(final Object value) {
            this.value = value;
        }

        public Object value() {
            return value;
        }
    }

    public static final class FakeHandler {
        public Object createUndoForKeyformEdit(final String label) {
            return "keyform-undo:" + label;
        }
    }

    public static final class FakeEdit {
        final List<Object> undos = new ArrayList<>();
        private final boolean accept;

        FakeEdit(final boolean accept) {
            this.accept = accept;
        }

        public boolean add(final Object undo, final boolean significant) {
            if (accept) {
                undos.add(undo);
            }
            return accept;
        }
    }

    public static final class FakeExtension {
        final Object owner;

        FakeExtension() {
            this(null);
        }

        public FakeExtension(final Object owner) {
            this.owner = owner;
        }
    }

    public static final class FakeInvalidExtension {
        public FakeInvalidExtension(final Object ignoredOwner) {}
    }

    public static final class FakeExtensionUndo {
        final String simpleLabel;
        final Object targetSource;
        final Object extension;
        final int index;
        final boolean isAdd;
        final List<EditorTestFixtures.UndoListener> listeners = new ArrayList<>();

        public FakeExtensionUndo(
                final Object targetSource, final Object extension, final int index, final boolean isAdd) {
            this.simpleLabel = null;
            this.targetSource = targetSource;
            this.extension = extension;
            this.index = index;
            this.isAdd = isAdd;
        }

        public FakeExtensionUndo(final String simpleLabel, final Object extension, final Object ignoredUnused) {
            this.simpleLabel = simpleLabel;
            this.targetSource = null;
            this.extension = extension;
            this.index = -1;
            this.isAdd = false;
        }

        public void addListener(final EditorTestFixtures.UndoListener listener) {
            listeners.add(listener);
        }
    }
}
