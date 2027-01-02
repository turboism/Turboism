package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.CubismSliceCatalog;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedWave1CommandExecutorsTest {

    @TempDir
    Path temporary;

    @Test
    void sliceIsolationFailsClosedOnlyForMissingSliceWhileOtherDomainsExecute() throws Exception {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedTypedEditorCommandAdapterTest.FakeHost base = host.base;
        VerifiedMemberResolver topMenu = base.resolver("5.3.05");

        // Missing modeling slice -> MODELING_REFLECTION is UNAVAILABLE, but canvas & new animation still work.
        VerifiedEditorCommandAdapter noModeling = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                null,
                host.animationResolver("5.3.05"),
                host.exportResolver("5.3.05"),
                null,
                null);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noModeling
                        .execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noModeling.execute(new EditorCanvasSettingsRequest(1200, 1000)).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noModeling.execute(new EditorNewAnimationRequest("Scene A")).status());

        // Missing animation slice -> NEW_ANIMATION is UNAVAILABLE, but modeling reflection works.
        VerifiedEditorCommandAdapter noAnimation = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                host.modelingResolver("5.3.05"),
                null,
                host.exportResolver("5.3.05"),
                null,
                null);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noAnimation.execute(new EditorNewAnimationRequest("Scene B")).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noAnimation
                        .execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.VERTICAL))
                        .status());

        // Missing export slice -> PNG & PSD export are UNAVAILABLE, but reflection & animation work.
        VerifiedEditorCommandAdapter noExport = new VerifiedEditorCommandAdapter(
                topMenu,
                topMenu,
                topMenu,
                null,
                host.modelingResolver("5.3.05"),
                host.animationResolver("5.3.05"),
                null,
                null,
                null);
        Path png = temporary.resolve("isolated.png");
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noExport.execute(
                                new EditorExportModelAsPngRequest(
                                        writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 512, 512),
                                png)
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                noExport.execute(new EditorNewAnimationRequest("Scene C")).status());
    }

    @Test
    void modelingReflectionValidatesSelectionExecutesAndRollsBackOnMidExecutionFailure() {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        // Empty selection -> INVALID_STATE without dirtying document or invoking reflection.
        host.selectedObjects.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.BOTH))
                        .status());
        assertFalse(host.base.document.dirty);
        assertEquals(0, host.reflectionApplyCalls);
        assertEquals(0, host.legacyReflectCalls);
        assertEquals(0, host.base.undoManager.entries.size());

        // Selection without any valid controllable GUID -> INVALID_STATE, clean rollback, document stays clean.
        host.selectedObjects.add(new Wave1FakeHost.FakeControllable(null));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertFalse(host.base.document.dirty);
        assertEquals(0, host.reflectionApplyCalls);
        assertEquals(0, host.legacyReflectCalls);
        assertTrue(host.base.editMode.endEditCalled, "end-edit rollback must close the transaction");
        assertEquals(0, host.base.undoManager.entries.size());

        // Already-editing state -> INVALID_STATE without invoking reflection or dirtying document.
        host.selectedObjects.clear();
        host.selectedObjects.add(new Wave1FakeHost.FakeControllable("guid-artmesh-1"));
        host.base.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertFalse(host.base.document.dirty);
        assertEquals(0, host.reflectionApplyCalls);
        host.base.editing = false;

        // HORIZONTAL -> reflectH=true, reflectV=false; filters out null-GUID entries; never loads GUI settings.
        host.selectedObjects.add(new Wave1FakeHost.FakeControllable(null));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.HORIZONTAL))
                        .status());
        assertEquals(1, host.reflectionApplyCalls);
        assertEquals(0, host.legacyReflectCalls);
        assertTrue(host.lastReflectH);
        assertFalse(host.lastReflectV);
        assertTrue(host.lastSetReflectHCalled, "setReflectH must be invoked explicitly");
        assertTrue(host.lastSetReflectVCalled, "setReflectV must be invoked explicitly");
        assertFalse(host.lastReflectionSettingLoadCalled, "ReflectionSetting.load() must never be called");
        assertEquals(List.of("guid-artmesh-1"), host.lastReflectedTargetGuids);
        assertEquals("Reflect", host.base.editMode.lastEditLabel);
        assertEquals(1, host.inspectorUpdates);
        assertTrue(host.base.document.dirty);

        // VERTICAL -> reflectH=false (explicitly clears MainSetting.<init> default true), reflectV=true.
        host.base.document.dirty = false;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.VERTICAL))
                        .status());
        assertEquals(2, host.reflectionApplyCalls);
        assertEquals(0, host.legacyReflectCalls);
        assertFalse(host.lastReflectH, "VERTICAL must explicitly clear MainSetting default reflectH=true");
        assertTrue(host.lastReflectV);
        assertTrue(host.lastSetReflectHCalled, "setReflectH must be invoked explicitly");
        assertTrue(host.lastSetReflectVCalled, "setReflectV must be invoked explicitly");
        assertFalse(host.lastReflectionSettingLoadCalled, "ReflectionSetting.load() must never be called");
        assertTrue(host.base.document.dirty);

        // BOTH -> reflectH=true, reflectV=true.
        host.base.document.dirty = false;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.BOTH))
                        .status());
        assertEquals(3, host.reflectionApplyCalls);
        assertEquals(0, host.legacyReflectCalls);
        assertTrue(host.lastReflectH);
        assertTrue(host.lastReflectV);
        assertTrue(host.lastSetReflectHCalled, "setReflectH must be invoked explicitly");
        assertTrue(host.lastSetReflectVCalled, "setReflectV must be invoked explicitly");
        assertFalse(host.lastReflectionSettingLoadCalled, "ReflectionSetting.load() must never be called");
        assertTrue(host.base.document.dirty);

        // Mid-execution failure -> rolls back via Undo path, restores undo stack position, and returns FAILED.
        host.base.document.dirty = false;
        host.base.editMode.endEditCalled = false;
        int undoPosBefore = host.base.undoManager.entries.size();
        host.failOnReflect = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new EditorModelingReflectionRequest(EditorModelingReflectionRequest.Axis.VERTICAL))
                        .status());
        assertTrue(host.base.editMode.endEditCalled, "end-edit cleanup must close the transaction");
        assertEquals(1, host.base.undoManager.undoCount, "partial reflection edit must be undone");
        assertEquals(undoPosBefore, host.base.undoManager.entries.size(), "undo stack position must be restored");
        assertFalse(host.base.document.dirty, "document must not be marked dirty after rolled-back failure");
        assertEquals(0, host.legacyReflectCalls);
    }

    @Test
    void modelingReflectionFailsClosedWhenAnyRequiredAliasIsMissing() {
        for (String missingAlias : VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES) {
            Wave1FakeHost host = new Wave1FakeHost();
            VerifiedMemberResolver topMenu = host.base.resolver("5.3.05");
            VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                    topMenu,
                    topMenu,
                    topMenu,
                    null,
                    host.modelingResolverWithout("5.3.05", missingAlias),
                    null,
                    null,
                    null,
                    null);
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    adapter.execute(new EditorModelingReflectionRequest(
                                    EditorModelingReflectionRequest.Axis.HORIZONTAL))
                            .status(),
                    "missing alias must fail closed with UNAVAILABLE: " + missingAlias);
            assertEquals(0, host.reflectionApplyCalls, "missing alias must not invoke reflection: " + missingAlias);
            assertFalse(host.base.document.dirty, "missing alias must not mark document dirty: " + missingAlias);
        }
    }

    @Test
    void modelingReflectionAliasesCoverAllTwentyOneReviewedCubismVersionsWithoutVersionGatedOptionalAliases()
            throws Exception {
        assertFalse(
                VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES.contains(Aliases.MODELING_REFLECT),
                "MODELING_REFLECTION must not require legacy dialog reflect alias");
        assertFalse(
                VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES.contains(
                        Aliases.MODELING_REFLECT_AXIS_HORIZONTAL),
                "MODELING_REFLECTION must not require legacy reflect-axis.horizontal alias");
        assertFalse(
                VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES.contains(
                        Aliases.MODELING_REFLECT_AXIS_VERTICAL),
                "MODELING_REFLECTION must not require legacy reflect-axis.vertical alias");
        assertFalse(
                VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES.contains(
                        Aliases.MODELING_REFLECT_AXIS_BOTH),
                "MODELING_REFLECTION must not require legacy reflect-axis.both alias");
        assertFalse(
                VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES.contains(
                        Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION),
                "MODELING_REFLECTION must not require 5.3.00+ optional reflectRotDeformerPosition alias");

        Path verificationDir = Path.of("build/generated/verification");
        if (!Files.isDirectory(verificationDir)) {
            verificationDir = Path.of("..", "build", "generated", "verification");
        }
        assertTrue(Files.isDirectory(verificationDir), "missing materialized verification directory");

        Set<String> reviewedVersions = ReviewedHostArtifacts.reviewedCubismVersions();
        List<CubismSliceCatalog.Candidate> candidates = CubismSliceCatalog.candidates("editor-command-modeling");
        Set<String> candidateVersions = candidates.stream()
                .map(CubismSliceCatalog.Candidate::cubismVersion)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        assertEquals(reviewedVersions, candidateVersions, "modeling slice must cover all reviewed Cubism versions");

        for (CubismSliceCatalog.Candidate candidate : candidates) {
            Path recordPath = verificationDir.resolve(candidate.recordFileName());
            assertTrue(Files.isRegularFile(recordPath), "missing materialized record: " + recordPath);
            String recordText = Files.readString(recordPath);
            for (String requiredAlias : VerifiedModelingCommandExecutor.MODELING_REFLECTION_ALIASES) {
                assertTrue(
                        recordText.contains("\"" + requiredAlias + "\""),
                        candidate.cubismVersion() + " missing required reflection alias " + requiredAlias);
            }
            boolean hasOptionalRotDeformer = recordText.contains(
                    "\"" + Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION + "\"");
            boolean is53OrLater = candidate.cubismVersion().startsWith("5.3.");
            assertEquals(
                    is53OrLater,
                    hasOptionalRotDeformer,
                    candidate.cubismVersion()
                            + " optional setReflectRotDeformerPosition presence must match 5.3.00+ boundary");
        }
    }

    @Test
    void newAnimationCreatesSetsUpVerifiesAndOpensAnimationDocument() {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        EditorCommandResult result = adapter.execute(new EditorNewAnimationRequest("Intro Cut"));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals("Intro Cut", host.lastAnimationTitle);
        assertTrue(host.animationSetupCalled);
        assertTrue(host.animationVerifyCalled);
        assertTrue(host.animationOpened);
    }

    @Test
    void exportModelAsPngAndPsdEnforceOverwritePolicyAndWriteTargets() throws Exception {
        Wave1FakeHost host = new Wave1FakeHost();
        VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        Path png = temporary.resolve("model.png");
        EditorExportModelAsPngRequest pngReject =
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 1024, 768);
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(pngReject, null).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(pngReject, png).status());
        assertEquals(png.toFile(), host.lastPngWritten);
        assertEquals(1024, host.lastRenderWidth);
        assertEquals(768, host.lastRenderHeight);

        Files.writeString(png, "existing");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(pngReject, png).status());
        EditorExportModelAsPngRequest pngReplace =
                new EditorExportModelAsPngRequest(writeHandle(), EditorOverwritePolicy.REPLACE_EXISTING, 512, 512);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(pngReplace, png).status());

        Path psd = temporary.resolve("model.psd");
        EditorExportModelAsPsdRequest psdReject =
                new EditorExportModelAsPsdRequest(writeHandle(), EditorOverwritePolicy.REJECT_EXISTING, 2048, 2048);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(psdReject, psd).status());
        assertEquals(psd.toFile(), host.lastPsdWritten);

        Files.writeString(psd, "existing");
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                adapter.execute(psdReject, psd).status());
    }

    private static UserFileHandle writeHandle() {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "write-grant";
            }

            @Override
            public String displayName() {
                return "export";
            }

            @Override
            public UserFileMode mode() {
                return UserFileMode.WRITE;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    static final class Wave1FakeHost {
        final VerifiedTypedEditorCommandAdapterTest.FakeHost base =
                new VerifiedTypedEditorCommandAdapterTest.FakeHost();
        final List<Object> selectedObjects = new ArrayList<>(List.of(new FakeControllable("guid-artmesh-1")));
        boolean failOnReflect;
        int legacyReflectCalls;
        int reflectionApplyCalls;
        boolean lastReflectH;
        boolean lastReflectV;
        boolean lastSetReflectHCalled;
        boolean lastSetReflectVCalled;
        boolean lastReflectionSettingLoadCalled;
        List<Object> lastReflectedTargetGuids = List.of();
        int inspectorUpdates;
        String lastAnimationTitle;
        boolean animationSetupCalled;
        boolean animationVerifyCalled;
        boolean animationOpened;
        int lastRenderWidth;
        int lastRenderHeight;
        File lastPngWritten;
        File lastPsdWritten;

        static Wave1FakeHost activeHost;
        public static final FakeReflection REFLECTION = new FakeReflection();
        public static final FakeAnimationCompanion ANIMATION_COMPANION = new FakeAnimationCompanion();
        public static final FakeAnimationOpener ANIMATION_OPENER = new FakeAnimationOpener();

        Wave1FakeHost() {
            activeHost = this;
            base.editMode.selectorHook = FakeModelingBridge::new;
            base.editMode.reflectHook = axis -> {
                legacyReflectCalls++;
                throw new AssertionError("Legacy dialog CModelingEditMode_Main.reflect must not be called");
            };
            base.modelSource.psdHook = (w, h) -> {
                lastRenderWidth = w;
                lastRenderHeight = h;
                return new FakeExportBridge();
            };
        }

        VerifiedEditorCommandAdapter adapter(final String version) {
            VerifiedMemberResolver topMenu = base.resolver(version);
            return new VerifiedEditorCommandAdapter(
                    topMenu,
                    topMenu,
                    topMenu,
                    null,
                    modelingResolver(version),
                    animationResolver(version),
                    exportResolver(version),
                    null,
                    null);
        }

        VerifiedMemberResolver modelingResolver(final String version) {
            return modelingResolverWithout(version, null);
        }

        VerifiedMemberResolver modelingResolverWithout(final String version, final String omittedAlias) {
            String hostOwner = Wave1FakeHost.class.getName().replace('.', '/');
            String editBase = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeEditModeBase.class
                    .getName()
                    .replace('.', '/');
            String editOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeEditModeMain.class
                    .getName()
                    .replace('.', '/');
            String groupOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeGroupUndo.class
                    .getName()
                    .replace('.', '/');
            String modelOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModel.class
                    .getName()
                    .replace('.', '/');
            String appOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeApp.class
                    .getName()
                    .replace('.', '/');
            String updateMgr = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeUpdateManager.class
                    .getName()
                    .replace('.', '/');
            String self = FakeModelingBridge.class.getName().replace('.', '/');
            String ctrlOwner = FakeControllable.class.getName().replace('.', '/');
            String refOwner = FakeReflection.class.getName().replace('.', '/');
            String refDataOwner = FakeReflectData.class.getName().replace('.', '/');
            String refSettingOwner = FakeReflectionSetting.class.getName().replace('.', '/');
            String refMainOwner = FakeReflectionMainSetting.class.getName().replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.MODELING_SELECTOR,
                            editOwner,
                            "getSelector",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_SELECTED_OBJECTS,
                            self,
                            "selectedObjects",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_IS_EDITING,
                            editBase,
                            "isEditing",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                            editOwner,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + groupOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_END_EDIT,
                            editOwner,
                            "endEdit",
                            "(ZLjava/lang/Object;)Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_UPDATE_MANAGER,
                            appOwner,
                            "getUpdateManager",
                            "()L" + updateMgr + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.MODELING_UPDATE_INSPECTOR,
                            self,
                            "updateInspector",
                            "(Ljava/lang/Object;IILjava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_GUID,
                            ctrlOwner,
                            "getGuid",
                            "()Ljava/lang/String;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.field(
                            Aliases.MODELING_REFLECTION_INSTANCE,
                            hostOwner,
                            "REFLECTION",
                            "L" + refOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.constructor(
                            Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR,
                            refDataOwner,
                            "(L" + modelOwner + ";)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            Aliases.MODELING_REFLECTION_SETTING_CTOR,
                            refSettingOwner,
                            "(L" + editOwner + ";)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING,
                            refSettingOwner,
                            "getMainSetting",
                            "()L" + refMainOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H,
                            refMainOwner,
                            "setReflectH",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V,
                            refMainOwner,
                            "setReflectV",
                            "(Z)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_APPLY,
                            refOwner,
                            "apply",
                            "(L" + refDataOwner + ";L" + refSettingOwner + ";Ljava/util/List;L" + groupOwner + ";)V",
                            StaticSelector.ACCESS_PUBLIC));
            List<StaticSelector> filtered = omittedAlias == null
                    ? selectors
                    : selectors.stream()
                            .filter(s -> !omittedAlias.equals(s.alias()))
                            .toList();
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandModelingVerificationManifest.CAPABILITY_ID),
                    filtered,
                    Wave1FakeHost.class.getClassLoader());
        }

        VerifiedMemberResolver animationResolver(final String version) {
            String hostOwner = Wave1FakeHost.class.getName().replace('.', '/');
            String compOwner = FakeAnimationCompanion.class.getName().replace('.', '/');
            String docOwner = FakeAnimationDoc.class.getName().replace('.', '/');
            String openerOwner = FakeAnimationOpener.class.getName().replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.field(
                            Aliases.ANIMATION_COMPANION,
                            hostOwner,
                            "ANIMATION_COMPANION",
                            "L" + compOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_CREATE,
                            compOwner,
                            "create",
                            "(Ljava/lang/String;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_SETUP, docOwner, "setup", "()V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.ANIMATION_VERIFY,
                            docOwner,
                            "verify",
                            "(L" + docOwner + ";ZLjava/lang/Object;ILjava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            Aliases.ANIMATION_OPENER_INSTANCE,
                            hostOwner,
                            "ANIMATION_OPENER",
                            "L" + openerOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_OPEN_CONTENT,
                            openerOwner,
                            "open",
                            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ZLjava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandAnimationVerificationManifest.CAPABILITY_ID),
                    selectors,
                    Wave1FakeHost.class.getClassLoader());
        }

        VerifiedMemberResolver exportResolver(final String version) {
            String viewOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModelingView.class
                    .getName()
                    .replace('.', '/');
            String modelOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModel.class
                    .getName()
                    .replace('.', '/');
            String bridgeOwner = FakeExportBridge.class.getName().replace('.', '/');
            String colorOwner = FakeColor.class.getName().replace('.', '/');
            String modelSourceOwner = VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModelSource.class
                    .getName()
                    .replace('.', '/');
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.EXPORT_VIEW_MODEL,
                            viewOwner,
                            "getModel",
                            "()L" + modelOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_PARAMETER_SET,
                            modelOwner,
                            "getParameterSet",
                            "()Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            Aliases.EXPORT_COLOR_CTOR, colorOwner, "(FFFF)V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            Aliases.EXPORT_RENDER_IMAGE,
                            bridgeOwner,
                            "renderImage",
                            "(Ljava/lang/Object;Ljava/lang/Object;IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            Aliases.EXPORT_WRITE_IMAGE,
                            bridgeOwner,
                            "writeImage",
                            "(Ljava/io/File;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_RENDER_PSD,
                            modelSourceOwner,
                            "renderPsd",
                            "(IILjava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.EXPORT_WRITE_PSD,
                            bridgeOwner,
                            "writePsd",
                            "(Ljava/io/File;)V",
                            StaticSelector.ACCESS_PUBLIC));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandExportVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandExportVerificationManifest.CAPABILITY_ID),
                    selectors,
                    Wave1FakeHost.class.getClassLoader());
        }

        public static final class FakeModelingBridge {
            public List<Object> selectedObjects() {
                return activeHost.selectedObjects;
            }

            public static void updateInspector(
                    final Object manager, final int flags, final int mask, final Object marker) {
                activeHost.inspectorUpdates++;
            }
        }

        public static final class FakeControllable {
            private final String guid;

            public FakeControllable(final String guid) {
                this.guid = guid;
            }

            public String getGuid() {
                return guid;
            }
        }

        public static final class FakeReflectData {
            public FakeReflectData(final VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeModel model) {
                Objects.requireNonNull(model, "model");
            }
        }

        public static final class FakeReflectionMainSetting {
            // Mirrors Cubism MainSetting.<init> default (reflectH=true, reflectV=false).
            boolean reflectH = true;
            boolean reflectV;
            boolean setReflectHCalled;
            boolean setReflectVCalled;

            public void setReflectH(final boolean value) {
                reflectH = value;
                setReflectHCalled = true;
            }

            public void setReflectV(final boolean value) {
                reflectV = value;
                setReflectVCalled = true;
            }
        }

        public static final class FakeReflectionSetting {
            final FakeReflectionMainSetting mainSetting = new FakeReflectionMainSetting();
            boolean loadCalled;

            public FakeReflectionSetting(
                    final VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeEditModeMain editMode) {
                Objects.requireNonNull(editMode, "editMode");
            }

            public FakeReflectionMainSetting getMainSetting() {
                return mainSetting;
            }

            public void load() {
                loadCalled = true;
            }
        }

        public static final class FakeReflection {
            public void apply(
                    final FakeReflectData data,
                    final FakeReflectionSetting setting,
                    final List<?> targetGuids,
                    final VerifiedTypedEditorCommandAdapterTest.FakeHost.FakeGroupUndo groupUndo) {
                Objects.requireNonNull(data, "reflectData");
                Objects.requireNonNull(setting, "setting");
                Objects.requireNonNull(targetGuids, "targetGuids");
                Objects.requireNonNull(groupUndo, "groupUndo");
                activeHost.reflectionApplyCalls++;
                activeHost.lastReflectH = setting.mainSetting.reflectH;
                activeHost.lastReflectV = setting.mainSetting.reflectV;
                activeHost.lastSetReflectHCalled = setting.mainSetting.setReflectHCalled;
                activeHost.lastSetReflectVCalled = setting.mainSetting.setReflectVCalled;
                activeHost.lastReflectionSettingLoadCalled = setting.loadCalled;
                activeHost.lastReflectedTargetGuids = List.copyOf(targetGuids);
                activeHost.base.undoManager.entries.add(new Object());
                if (activeHost.failOnReflect) {
                    activeHost.failOnReflect = false;
                    throw new IllegalStateException("injected reflection failure");
                }
            }
        }

        public static final class FakeAnimationCompanion {
            public Object create(final String title) {
                activeHost.lastAnimationTitle = title;
                return new FakeAnimationDoc();
            }
        }

        public static final class FakeAnimationDoc {
            public void setup() {
                activeHost.animationSetupCalled = true;
            }

            public static void verify(
                    final FakeAnimationDoc doc,
                    final boolean flag,
                    final Object arg,
                    final int mask,
                    final Object marker) {
                activeHost.animationVerifyCalled = true;
            }
        }

        public static final class FakeAnimationOpener {
            public Object open(
                    final Object app, final Object doc, final Object arg, final boolean flag, final Object arg2) {
                activeHost.animationOpened = true;
                return doc;
            }
        }

        public static final class FakeColor {
            public FakeColor(final float r, final float g, final float b, final float a) {}
        }

        public static final class FakeExportBridge {
            public static Object renderImage(
                    final Object source,
                    final Object view,
                    final int width,
                    final int height,
                    final Object params,
                    final Object bg,
                    final Object opt,
                    final int mask,
                    final Object marker) {
                activeHost.lastRenderWidth = width;
                activeHost.lastRenderHeight = height;
                return new FakeExportBridge();
            }

            public void writeImage(final File file) {
                activeHost.lastPngWritten = Objects.requireNonNull(file, "file");
            }

            public void writePsd(final File file) {
                activeHost.lastPsdWritten = file;
            }
        }
    }
}
