package dev.turboism.adapter.cubism.optimization.extendedinterpolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

final class ExtendedInterpolationSetupBridgeTest {

    private static final String EXTENSION = ExtendedInterpolationSetupTarget.EXTENSION;
    private static final String CONTROLLABLE = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String MODEL_SOURCE = "com/live2d/cubism/doc/model/CModelSource";
    private static final String GUID = "com/live2d/type/Guid";
    private static final String PART_GUID = "com/live2d/type/CPartGuid";
    private static final String PARAMETER_GUID = "com/live2d/type/CParameterGuid";
    private static final String CARRAY_LIST = "com/live2d/type/CArrayList";
    private static final String DEFORMER_GUID = "com/live2d/type/CDeformerGuid";
    private static final String DEFORMER_GUID_COMPANION = OptimizationCommonHostNames.DEFORMER_GUID_COMPANION_OWNER;
    private static final String FORM = "com/live2d/cubism/doc/model/ACForm";
    private static final String GRID = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    private static final String BINDING = "com/live2d/cubism/doc/model/interpolator/KeyformBindingSource";
    private static final String EXT_TYPE =
            "com/live2d/cubism/doc/model/interpolator/extendedInterpolation/ExtendedInterpolationType";
    private static final String MORPH_SET =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    private static final String PROBE_CLASS =
            "dev/turboism/adapter/cubism/optimization/extendedinterpolation/ExtendedInterpolationSetupBridgeTest$Probe";

    /** Records fixture class initialization from the isolated fixture loader. */
    public static final class Probe {
        private static final java.util.concurrent.atomic.AtomicInteger EXT_TYPE_INITIALIZATIONS =
                new java.util.concurrent.atomic.AtomicInteger();
        private static final java.util.concurrent.atomic.AtomicInteger DEFORMER_GUID_INITIALIZATIONS =
                new java.util.concurrent.atomic.AtomicInteger();

        public static void recordExtTypeInitialization() {
            EXT_TYPE_INITIALIZATIONS.incrementAndGet();
        }

        public static void recordDeformerGuidInitialization() {
            DEFORMER_GUID_INITIALIZATIONS.incrementAndGet();
        }

        static int extTypeInitializations() {
            return EXT_TYPE_INITIALIZATIONS.get();
        }

        static int deformerGuidInitializations() {
            return DEFORMER_GUID_INITIALIZATIONS.get();
        }

        static void reset() {
            EXT_TYPE_INITIALIZATIONS.set(0);
            DEFORMER_GUID_INITIALIZATIONS.set(0);
        }
    }

    private FixtureLoader loader;
    private ExtendedInterpolationSetupBridge bridge;
    private Object ownerObject;
    private Object modelSourceObject;
    private Map<Object, Object> modelObjects;

    private static final class FixtureLoader extends ClassLoader {
        FixtureLoader() {
            super(ExtendedInterpolationSetupBridgeTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> type(final String name) throws ClassNotFoundException {
            return Class.forName(name.replace('/', '.'), true, this);
        }

        void setStatic(final String name, final String field, final Object value) throws Exception {
            type(name).getField(field).set(null, value);
        }

        Object getStatic(final String name, final String field) throws Exception {
            return type(name).getField(field).get(null);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        loader = new FixtureLoader();
        defineAllFixtures(loader);
        seedHealthyFixtureState();
        bridge = newBridge();
        bridge.install();
    }

    private static void defineAllFixtures(final FixtureLoader targetLoader) {
        defineFixturesWithoutDeformerGuid(targetLoader);
        targetLoader.define(DEFORMER_GUID_COMPANION, fixtureDeformerGuidCompanion());
        targetLoader.define(DEFORMER_GUID, fixtureDeformerGuid());
    }

    private static void defineFixturesWithoutDeformerGuid(final FixtureLoader targetLoader) {
        targetLoader.define(GUID, fixtureGuid());
        targetLoader.define(PART_GUID, fixtureGuidSubclass(PART_GUID));
        targetLoader.define(PARAMETER_GUID, fixtureGuidSubclass(PARAMETER_GUID));
        targetLoader.define(CARRAY_LIST, fixtureCArrayList());
        targetLoader.define(FORM, fixtureForm());
        targetLoader.define(MODEL_SOURCE, fixtureModelSource());
        targetLoader.define(EXT_TYPE, fixtureExtType());
        targetLoader.define(BINDING, fixtureBinding());
        targetLoader.define(GRID, fixtureGrid());
        targetLoader.define(CONTROLLABLE, fixtureControllable());
        targetLoader.define(MORPH_SET, fixtureMorphSet());
        targetLoader.define(EXTENSION, fixtureExtension());
    }

    @AfterEach
    void tearDown() {
        if (bridge != null) bridge.close();
        ExtendedInterpolationSetupBridge.clearNativeEditIntent();
        System.getProperties().remove(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.STATS_PROPERTY);
        System.getProperties().remove(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY);
    }

    @Test
    void constructorDoesNotInitializeHostEnumClass() throws Exception {
        final FixtureLoader fresh = new FixtureLoader();
        defineAllFixtures(fresh);
        Probe.reset();

        final ExtendedInterpolationSetupBridge freshBridge = new ExtendedInterpolationSetupBridge(fresh);
        freshBridge.close();

        assertEquals(
                0,
                Probe.extTypeInitializations(),
                "bridge binding must not initialize the host enum before the editor language applies");
        assertEquals(
                0,
                Probe.deformerGuidInitializations(),
                "bridge binding must not initialize CDeformerGuid before runtime consult");
    }

    @Test
    void constructorFailsWhenDeformerGuidCompanionIsMissing() {
        final FixtureLoader incomplete = new FixtureLoader();
        defineFixturesWithoutDeformerGuid(incomplete);
        assertThrows(ReflectiveOperationException.class, () -> new ExtendedInterpolationSetupBridge(incomplete));
    }

    @Test
    void withoutEditIntentTheForcedRebuildIsKept() throws Exception {
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
    }

    @Test
    void editIntentCallsTheHostIncrementalUpdateAfterBaselinePrimed() throws Exception {
        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        // First consult after load establishes the ancestor baseline and falls back to native setup.
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.ancestorChanged"));

        // Second consult with unchanged ancestor hierarchy takes the incremental fast path.
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());
        assertEquals(0, lastForce());
        assertEquals(1L, bridge.snapshot().get("incremental"));
    }

    @Test
    void generalIncrementalModeFallsBackOnFirstConsultThenCallsHostIncrementalUpdate() throws Exception {
        final Object ext = currentExtension();
        System.setProperty(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY, "true");
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.ancestorChanged"));

        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());
        assertEquals(1L, bridge.snapshot().get("incremental"));
    }

    @Test
    void disabledExtensionFallsBackToForcedRebuild() throws Exception {
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.FALSE);
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.notEnabled"));
    }

    @Test
    void bindingCurveTypeOrScaleChangeFallsBackToForcedRebuild() throws Exception {
        final Object sns = loader.getStatic(EXT_TYPE, "SNS_CURVE");
        final Object ownerBinding = newBinding("p1", sns, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(ownerBinding)));
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.bindingChanged"));

        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object rescaledBinding = newBinding("p1", ellipse, 0.5f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(rescaledBinding)));
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.bindingChanged"));
    }

    @Test
    void hostRebuildStillSkipsTheForcedCall() throws Exception {
        final Object ext = currentExtension();
        loader.setStatic(EXTENSION, "rebuilds", Boolean.TRUE);
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());
        assertEquals(1L, bridge.snapshot().get("hostRebuilds"));
        assertEquals(0L, bridge.snapshot().get("failures"));
    }

    @Test
    void thrownIncrementalUpdateFallsBack() throws Exception {
        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));

        loader.setStatic(EXTENSION, "throwsOnUpdate", Boolean.TRUE);
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("failures"));
        assertEquals(2L, bridge.snapshot().get("nativeFallbacks"));
    }

    @Test
    void reparentingPartFallsBackToForcedRebuildThenResumesIncremental() throws Exception {
        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());

        // Move owner to a different Part.
        setControllableField(ownerObject, "parentGuid", newGuid("part-b"));
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(1, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));

        // Subsequent unchanged edit under the new Part resumes incremental updates.
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(2, updates());
    }

    @Test
    void reparentingTargetDeformerFallsBackToForcedRebuild() throws Exception {
        final Object parentGuidA = newDeformerGuid("deformer-a");
        final Object parentDeformerA = newControllable(newGuid("part-a"), rootDeformerGuid(), List.of(newForm(1)));
        modelObjects.put(parentGuidA, parentDeformerA);
        setControllableField(ownerObject, "targetDeformerGuid", parentGuidA);

        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());

        final Object parentGuidB = newDeformerGuid("deformer-b");
        final Object parentDeformerB = newControllable(newGuid("part-a"), rootDeformerGuid(), List.of(newForm(1)));
        modelObjects.put(parentGuidB, parentDeformerB);
        setControllableField(ownerObject, "targetDeformerGuid", parentGuidB);

        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(1, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));
    }

    @Test
    void parentDeformerKeyformEditVersionBumpFallsBackToForcedRebuild() throws Exception {
        final Object grandGuid = newDeformerGuid("deformer-grand");
        final Object grandForm = newForm(10);
        final Object grandDeformer = newControllable(newGuid("part-root"), rootDeformerGuid(), List.of(grandForm));
        modelObjects.put(grandGuid, grandDeformer);

        final Object parentGuid = newDeformerGuid("deformer-parent");
        final Object parentForm = newForm(5);
        final Object parentDeformer = newControllable(newGuid("part-a"), grandGuid, List.of(parentForm));
        modelObjects.put(parentGuid, parentDeformer);

        setControllableField(ownerObject, "targetDeformerGuid", parentGuid);

        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());

        // Single-object keyform edit with unchanged ancestors keeps the fast path.
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(2, updates());

        // Bumping parent deformer keyform editVersion forces native setupFormStructure.
        loader.type(FORM).getField("editVersion").setInt(parentForm, 6);
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(2, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));

        // Next unchanged single-object edit resumes incremental updates.
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(3, updates());

        // Bumping grandparent deformer keyform editVersion also forces native setupFormStructure.
        loader.type(FORM).getField("editVersion").setInt(grandForm, 11);
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(3, updates());
        assertEquals(3L, bridge.snapshot().get("fallback.ancestorChanged"));
    }

    @Test
    void nullTargetDeformerGuidStillTerminatesSafely() throws Exception {
        setControllableField(ownerObject, "targetDeformerGuid", null);
        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());
    }

    @Test
    void nullCompanionReferenceFailsClosedToNativeRebuild() throws Exception {
        final Object originalCompanion = loader.getStatic(DEFORMER_GUID, "Companion");
        try {
            loader.setStatic(DEFORMER_GUID, "Companion", null);
            final Object ext = currentExtension();
            ExtendedInterpolationSetupBridge.noteNativeEditIntent();
            assertEquals(Boolean.FALSE, consult(ext));
            assertEquals(Boolean.FALSE, consult(ext));
            assertEquals(0, updates());
            assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));
        } finally {
            loader.setStatic(DEFORMER_GUID, "Companion", originalCompanion);
        }
    }

    @Test
    void invalidateNativeEditIntentClearsIntentAndInvalidatesBaseline() throws Exception {
        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(1, updates());

        ExtendedInterpolationSetupBridge.invalidateNativeEditIntent();

        // Without re-arming, the cleared intent causes fallback.noIntent.
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(1, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.noIntent"));

        // Even under GENERAL_INCREMENTAL_PROPERTY, the bumped epoch forces a native fallback first.
        System.setProperty(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY, "true");
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(1, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));

        // Next consult with the refreshed baseline succeeds.
        assertEquals(Boolean.TRUE, consult(ext));
        assertEquals(2, updates());
    }

    @Test
    void ancestorCycleAndMissingLookupFallBackSafely() throws Exception {
        final Object guidA = newDeformerGuid("cycle-a");
        final Object guidB = newDeformerGuid("cycle-b");
        final Object deformerA = newControllable(newGuid("part-a"), guidB, List.of(newForm(1)));
        final Object deformerB = newControllable(newGuid("part-a"), guidA, List.of(newForm(1)));
        modelObjects.put(guidA, deformerA);
        modelObjects.put(guidB, deformerB);
        setControllableField(ownerObject, "targetDeformerGuid", guidA);

        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.ancestorChanged"));

        // Missing target deformer lookup also fails closed.
        setControllableField(ownerObject, "targetDeformerGuid", newDeformerGuid("missing-deformer"));
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(0, updates());
        assertEquals(2L, bridge.snapshot().get("fallback.ancestorChanged"));
    }

    @Test
    void unknownObjectFallsBack() throws Exception {
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(new Object()));
        assertEquals(0L, bridge.snapshot().get("consults"));
    }

    @Test
    void closeStopsTheIncrementalPath() throws Exception {
        bridge.close();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        assertEquals(Boolean.FALSE, consult(currentExtension()));
        assertEquals(0, updates());
    }

    @Test
    void installsAndRemovesItsSlots() {
        assertInstanceOf(
                java.util.function.Function.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY));
        assertInstanceOf(
                java.util.function.Function.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY));
        assertInstanceOf(
                java.util.function.Function.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY));
        assertInstanceOf(
                java.util.function.Supplier.class,
                System.getProperties().get(ExtendedInterpolationSetupBridge.STATS_PROPERTY));
        bridge.close();
        assertNull(System.getProperties().get(ExtendedInterpolationSetupBridge.CONSULT_PROPERTY));
        assertNull(System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY));
        assertNull(System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY));
        assertNull(System.getProperties().get(ExtendedInterpolationSetupBridge.STATS_PROPERTY));
    }

    @Test
    void sharedAncestorChainIsTraversedOncePerSetupScopeAcrossSiblingsAndDescendants() throws Exception {
        // Build a deep deformer chain of depth 5 (4 keyforms each) plus a 2-node cousin branch
        // sharing the upper 3 ancestors: 7 unique ancestors total, 28 keyforms total.
        final int formsPerAncestor = 4;
        final List<Object> mainChainGuids = new ArrayList<>();
        final List<Object> mainChainForms = new ArrayList<>();
        Object parentDeformerGuid = rootDeformerGuid();
        for (int depth = 0; depth < 5; depth++) {
            final Object guid = newDeformerGuid("main-" + depth);
            final List<Object> forms = new ArrayList<>();
            for (int k = 0; k < formsPerAncestor; k++) {
                final Object form = newForm(100 + depth * 10 + k);
                forms.add(form);
                mainChainForms.add(form);
            }
            modelObjects.put(guid, newControllable(newGuid("part-main-" + depth), parentDeformerGuid, forms));
            mainChainGuids.add(guid);
            parentDeformerGuid = guid;
        }
        // Cousin branch hangs off main-2 (depth 3 from root) with 2 additional unique ancestors.
        Object cousinParentGuid = mainChainGuids.get(2);
        for (int branch = 0; branch < 2; branch++) {
            final Object guid = newDeformerGuid("cousin-" + branch);
            final List<Object> forms = new ArrayList<>();
            for (int k = 0; k < formsPerAncestor; k++) {
                forms.add(newForm(200 + branch * 10 + k));
            }
            modelObjects.put(guid, newControllable(newGuid("part-cousin-" + branch), cousinParentGuid, forms));
            cousinParentGuid = guid;
        }

        final int uniqueAncestors = 7;
        final int totalAncestorForms = uniqueAncestors * formsPerAncestor;
        final int mainSiblings = 16;
        final int cousinSiblings = 8;
        final List<Object> mainExtensions = new ArrayList<>();
        final List<Object> cousinExtensions = new ArrayList<>();
        for (int i = 0; i < mainSiblings; i++) {
            mainExtensions.add(currentExtension());
        }
        for (int i = 0; i < cousinSiblings; i++) {
            cousinExtensions.add(currentExtension());
        }

        ExtendedInterpolationSetupBridge.noteNativeEditIntent();

        // Setup cycle 1: prime baselines across all 24 extensions inside one setup scope.
        resetTraversalCounters();
        final Object scope1 = enterScope(modelSourceObject);
        assertNotNull(scope1);
        assertTrue(bridge.hasActiveScope());
        try {
            setControllableField(ownerObject, "targetDeformerGuid", mainChainGuids.get(4));
            for (final Object ext : mainExtensions) {
                assertEquals(Boolean.FALSE, consult(ext));
            }
            setControllableField(ownerObject, "targetDeformerGuid", cousinParentGuid);
            for (final Object ext : cousinExtensions) {
                assertEquals(Boolean.FALSE, consult(ext));
            }
        } finally {
            exitScope(scope1);
        }
        assertFalse(bridge.hasActiveScope());
        assertEquals(uniqueAncestors, getObjectCalls(), "each unique ancestor must be looked up at most once");
        assertEquals(
                totalAncestorForms,
                editVersionCalls(),
                "each unique ancestor keyform editVersion must be read at most once");

        // Setup cycle 2: unchanged ancestors -> all 24 extensions take incremental fast path,
        // and each unique ancestor is traversed once in the fresh scope (proving no stale cross-setup cache).
        resetTraversalCounters();
        final long incrementalBefore = bridge.snapshot().get("incremental");
        final Object scope2 = enterScope(modelSourceObject);
        try {
            setControllableField(ownerObject, "targetDeformerGuid", mainChainGuids.get(4));
            for (final Object ext : mainExtensions) {
                assertEquals(Boolean.TRUE, consult(ext));
            }
            setControllableField(ownerObject, "targetDeformerGuid", cousinParentGuid);
            for (final Object ext : cousinExtensions) {
                assertEquals(Boolean.TRUE, consult(ext));
            }
        } finally {
            exitScope(scope2);
        }
        assertFalse(bridge.hasActiveScope());
        assertEquals(
                incrementalBefore + mainSiblings + cousinSiblings,
                bridge.snapshot().get("incremental"));
        assertEquals(uniqueAncestors, getObjectCalls());
        assertEquals(totalAncestorForms, editVersionCalls());

        // Setup cycle 3: mutate a shared ancestor keyform version (main-1) -> all 24 descendants fall back.
        loader.type(FORM).getField("editVersion").setInt(mainChainForms.get(4), 999);
        resetTraversalCounters();
        final Object scope3 = enterScope(modelSourceObject);
        try {
            setControllableField(ownerObject, "targetDeformerGuid", mainChainGuids.get(4));
            for (final Object ext : mainExtensions) {
                assertEquals(Boolean.FALSE, consult(ext));
            }
            setControllableField(ownerObject, "targetDeformerGuid", cousinParentGuid);
            for (final Object ext : cousinExtensions) {
                assertEquals(Boolean.FALSE, consult(ext));
            }
        } finally {
            exitScope(scope3);
        }
        assertFalse(bridge.hasActiveScope());
        assertEquals(uniqueAncestors, getObjectCalls());
        assertEquals(totalAncestorForms, editVersionCalls());
    }

    @Test
    void nestedSetupScopesAndExceptionExitUnwindThreadLocalCleanly() {
        assertFalse(bridge.hasActiveScope());
        final Object outerToken = enterScope(modelSourceObject);
        assertNotNull(outerToken);
        assertTrue(bridge.hasActiveScope());
        try {
            final Object innerToken = enterScope(new Object());
            assertNotNull(innerToken);
            assertTrue(bridge.hasActiveScope());
            assertThrows(IllegalStateException.class, () -> {
                try {
                    throw new IllegalStateException("simulated setup failure");
                } finally {
                    exitScope(innerToken);
                }
            });
            assertTrue(bridge.hasActiveScope(), "outer scope must remain active after inner scope unwinds");
        } finally {
            exitScope(outerToken);
        }
        assertFalse(bridge.hasActiveScope(), "ThreadLocal scope must be cleared after outermost exit");
    }

    @Test
    void disabledLinearOnlyExtensionSkipsAncestorTraversalAndRemovesStaleBaseline() throws Exception {
        final Object parentGuid = newDeformerGuid("deformer-linear-skip");
        modelObjects.put(parentGuid, newControllable(newGuid("part-a"), rootDeformerGuid(), List.of(newForm(1))));
        setControllableField(ownerObject, "targetDeformerGuid", parentGuid);

        final Object ext = currentExtension();
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();
        // Prime baseline while enabled with ELLIPSE.
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(Boolean.TRUE, consult(ext));

        // Disable extension and switch ownerGrid to LINEAR-only binding.
        final Object linear = loader.getStatic(EXT_TYPE, "LINEAR");
        final Object linearBinding = newBinding("p1", linear, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(linearBinding)));
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.FALSE);

        resetTraversalCounters();
        final Object scope = enterScope(modelSourceObject);
        try {
            assertEquals(Boolean.FALSE, consult(ext));
        } finally {
            exitScope(scope);
        }
        assertEquals(1L, bridge.snapshot().get("fallback.notEnabled"));
        assertEquals(0, getObjectCalls(), "disabled LINEAR-only extension must skip ancestor traversal");
        assertEquals(0, editVersionCalls());

        // Re-enable with ELLIPSE: stale baseline must have been removed so first consult falls back.
        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object ellipseBinding = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(ellipseBinding)));
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.TRUE);
        final long ancestorChangedBefore = bridge.snapshot().get("fallback.ancestorChanged");
        assertEquals(Boolean.FALSE, consult(ext));
        assertEquals(ancestorChangedBefore + 1, bridge.snapshot().get("fallback.ancestorChanged"));
    }

    @Test
    void generalIncrementalPropertyIsSampledOncePerSetupScope() throws Exception {
        final Object ext = currentExtension();
        System.setProperty(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY, "true");
        final Object scope1 = enterScope(modelSourceObject);
        try {
            // Mutate system property after scope entry: scope must keep its entry-time snapshot.
            System.setProperty(ExtendedInterpolationSetupBridge.GENERAL_INCREMENTAL_PROPERTY, "false");
            assertEquals(Boolean.FALSE, consult(ext));
            assertEquals(0L, bridge.snapshot().get("fallback.noIntent"));
            assertEquals(Boolean.TRUE, consult(ext));
            assertEquals(1L, bridge.snapshot().get("incremental"));
        } finally {
            exitScope(scope1);
        }

        // Next scope sees the updated false value.
        final Object scope2 = enterScope(modelSourceObject);
        try {
            assertEquals(Boolean.FALSE, consult(ext));
            assertEquals(1L, bridge.snapshot().get("fallback.noIntent"));
        } finally {
            exitScope(scope2);
        }
    }

    @Test
    void concurrentSetupScopesAndConsultsSucceedWithoutContentionOrErrors() throws Exception {
        final Object parentGuid = newDeformerGuid("deformer-concurrent");
        modelObjects.put(
                parentGuid, newControllable(newGuid("part-c"), rootDeformerGuid(), List.of(newForm(1), newForm(2))));
        setControllableField(ownerObject, "targetDeformerGuid", parentGuid);

        final int threads = 4;
        final int extensionsPerThread = 12;
        final int cycles = 15;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final List<Callable<Integer>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                tasks.add(() -> {
                    final List<Object> localExtensions = new ArrayList<>();
                    for (int i = 0; i < extensionsPerThread; i++) {
                        localExtensions.add(currentExtension());
                    }
                    ExtendedInterpolationSetupBridge.noteNativeEditIntent();
                    int hits = 0;
                    try {
                        for (int c = 0; c < cycles; c++) {
                            final Object token = enterScope(modelSourceObject);
                            try {
                                for (final Object ext : localExtensions) {
                                    if (Boolean.TRUE.equals(consult(ext))) {
                                        hits++;
                                    }
                                }
                            } finally {
                                exitScope(token);
                            }
                        }
                    } finally {
                        ExtendedInterpolationSetupBridge.clearNativeEditIntent();
                    }
                    assertFalse(bridge.hasActiveScope());
                    return hits;
                });
            }
            int totalHits = 0;
            for (final Future<Integer> future : pool.invokeAll(tasks)) {
                totalHits += future.get();
            }
            assertEquals(threads * extensionsPerThread * (cycles - 1), totalHits);
            assertEquals(0L, bridge.snapshot().get("failures"));
        } finally {
            pool.shutdownNow();
        }
    }

    private void seedHealthyFixtureState() throws Exception {
        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object ownerBinding = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, 0.0f, 1.0f));
        final Object rebuiltBinding = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, -0.5f, 0.0f, 0.5f, 1.0f));
        final Object ownerGrid = newGrid(List.of(ownerBinding));
        final Object rebuiltGrid = newGrid(List.of(rebuiltBinding));
        modelObjects = new HashMap<>();
        modelSourceObject = loader.type(MODEL_SOURCE).getDeclaredConstructor().newInstance();
        loader.type(MODEL_SOURCE).getField("objects").set(modelSourceObject, modelObjects);
        ownerObject = newControllable(newGuid("part-a"), rootDeformerGuid(), List.of(newForm(1)));
        final Object morph = loader.type(MORPH_SET).getDeclaredConstructor().newInstance();
        loader.setStatic(CONTROLLABLE, "grid", ownerGrid);
        loader.setStatic(EXTENSION, "enabledFlag", Boolean.TRUE);
        loader.setStatic(EXTENSION, "ownerObj", ownerObject);
        loader.setStatic(EXTENSION, "rebuiltGridObj", rebuiltGrid);
        loader.setStatic(EXTENSION, "normalForms", newCArrayList(List.of(new Object())));
        loader.setStatic(EXTENSION, "morphForms", newCArrayList(List.of()));
        loader.setStatic(EXTENSION, "morphSetObj", morph);
    }

    private Object newCArrayList(final List<?> items) throws Exception {
        final Class<?> cls = loader.type(CARRAY_LIST);
        final Object list = cls.getDeclaredConstructor().newInstance();
        if (items != null) {
            ((List<Object>) list).addAll(items);
        }
        return list;
    }

    private Object newGuid(final String id) throws Exception {
        final Class<?> cls = loader.type(PART_GUID);
        final Object guid = cls.getDeclaredConstructor().newInstance();
        cls.getField("id").set(guid, id);
        return guid;
    }

    private Object newParameterGuid(final String id) throws Exception {
        final Class<?> cls = loader.type(PARAMETER_GUID);
        final Object guid = cls.getDeclaredConstructor().newInstance();
        cls.getField("id").set(guid, id);
        return guid;
    }

    private Object newDeformerGuid(final String id) throws Exception {
        final Class<?> cls = loader.type(DEFORMER_GUID);
        final Object guid = cls.getDeclaredConstructor().newInstance();
        cls.getField("id").set(guid, id);
        return guid;
    }

    private Object rootDeformerGuid() throws Exception {
        final Object companion = loader.getStatic(DEFORMER_GUID, "Companion");
        return companion
                .getClass()
                .getMethod(OptimizationCommonHostNames.GUID_ROOT_ACCESSOR)
                .invoke(companion);
    }

    private Object newForm(final int editVersion) throws Exception {
        final Class<?> cls = loader.type(FORM);
        final Object form = cls.getDeclaredConstructor().newInstance();
        cls.getField("editVersion").setInt(form, editVersion);
        return form;
    }

    private Object newControllable(final Object parentGuid, final Object targetDeformerGuid, final List<?> keyforms)
            throws Exception {
        final Class<?> cls = loader.type(CONTROLLABLE);
        final Object controllable = cls.getDeclaredConstructor().newInstance();
        cls.getField("parentGuid").set(controllable, parentGuid);
        cls.getField("targetDeformerGuid").set(controllable, targetDeformerGuid);
        cls.getField("modelSource").set(controllable, modelSourceObject);
        cls.getField("keyforms").set(controllable, keyforms == null ? null : newCArrayList(keyforms));
        return controllable;
    }

    private void setControllableField(final Object controllable, final String field, final Object value)
            throws Exception {
        loader.type(CONTROLLABLE).getField(field).set(controllable, value);
    }

    @Test
    void fallsBackWhenAnchorKeyValueMovesWithUnchangedCount() throws Exception {
        final Object ellipse = loader.getStatic(EXT_TYPE, "ELLIPSE");
        final Object movedOwner = newBinding("p1", ellipse, 1.0f, 1, List.of(-1.0f, 0.25f, 1.0f));
        loader.setStatic(CONTROLLABLE, "grid", newGrid(List.of(movedOwner)));
        ExtendedInterpolationSetupBridge.noteNativeEditIntent();

        final Object answer = consult(currentExtension());

        assertEquals(Boolean.FALSE, answer);
        assertEquals(0, updates());
        assertEquals(1L, bridge.snapshot().get("fallback.bindingChanged"));
    }

    private Object newGrid(final List<?> bindings) throws Exception {
        final Object grid = loader.type(GRID).getDeclaredConstructor().newInstance();
        loader.type(GRID).getField("bindings").set(grid, bindings);
        return grid;
    }

    private Object newBinding(
            final Object guid, final Object type, final float scale, final int insertPoints, final List<?> keys)
            throws Exception {
        final Class<?> cls = loader.type(BINDING);
        final Object binding = cls.getDeclaredConstructor().newInstance();
        cls.getField("guid").set(binding, guid instanceof String s ? newParameterGuid(s) : guid);
        cls.getField("type").set(binding, type);
        cls.getField("scale").setFloat(binding, scale);
        cls.getField("insertPoints").setInt(binding, insertPoints);
        cls.getField("keys").set(binding, keys);
        return binding;
    }

    private ExtendedInterpolationSetupBridge newBridge() {
        try {
            return new ExtendedInterpolationSetupBridge(loader);
        } catch (ReflectiveOperationException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    @SuppressWarnings("unchecked")
    private Object enterScope(final Object modelSource) {
        final Function<Object, Object> enter = (Function<Object, Object>)
                System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_ENTER_PROPERTY);
        assertNotNull(enter);
        return enter.apply(modelSource);
    }

    @SuppressWarnings("unchecked")
    private void exitScope(final Object token) {
        final Function<Object, Object> exit = (Function<Object, Object>)
                System.getProperties().get(ExtendedInterpolationSetupBridge.SCOPE_EXIT_PROPERTY);
        assertNotNull(exit);
        exit.apply(token);
    }

    private void resetTraversalCounters() throws Exception {
        loader.setStatic(MODEL_SOURCE, "getObjectCalls", 0);
        loader.setStatic(FORM, "editVersionCalls", 0);
    }

    private int getObjectCalls() throws Exception {
        return ((Number) loader.getStatic(MODEL_SOURCE, "getObjectCalls")).intValue();
    }

    private int editVersionCalls() throws Exception {
        return ((Number) loader.getStatic(FORM, "editVersionCalls")).intValue();
    }

    private Object consult(final Object extension) throws Exception {
        final var method = ExtendedInterpolationSetupBridge.class.getDeclaredMethod("onConsult", Object.class);
        method.setAccessible(true);
        return method.invoke(bridge, extension);
    }

    private Object currentExtension() throws Exception {
        return loader.type(EXTENSION).getDeclaredConstructor().newInstance();
    }

    private int updates() throws Exception {
        return ((Number) loader.getStatic(EXTENSION, "updates")).intValue();
    }

    private int lastForce() throws Exception {
        return ((Number) loader.getStatic(EXTENSION, "lastForce")).intValue();
    }

    private static ClassWriter writer() {
        return new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
    }

    private static void emitDefaultCtor(final ClassWriter writer) {
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void emitStaticGetter(
            final ClassWriter writer, final String owner, final String method, final String field, final String desc) {
        final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, method, "()" + desc, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, owner, field, desc);
        mv.visitInsn(returnOpcode(desc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitFieldGetter(
            final ClassWriter writer, final String owner, final String method, final String field, final String desc) {
        final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, method, "()" + desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, owner, field, desc);
        mv.visitInsn(returnOpcode(desc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static int returnOpcode(final String desc) {
        return switch (desc) {
            case "Z", "I" -> IRETURN;
            case "F" -> FRETURN;
            default -> ARETURN;
        };
    }

    private static byte[] fixtureGuidSubclass(final String name) {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, name, null, GUID, null);
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, GUID, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureCArrayList() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, CARRAY_LIST, null, "java/util/ArrayList", null);
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureExtType() {
        final ClassWriter writer = writer();
        final String desc = "L" + EXT_TYPE + ";";
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, EXT_TYPE, null, "java/lang/Object", null);
        for (final String name : new String[] {"LINEAR", "ELLIPSE", "SNS_CURVE"}) {
            writer.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, name, desc, null, null)
                    .visitEnd();
        }
        emitDefaultCtor(writer);
        final MethodVisitor clinit = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitMethodInsn(INVOKESTATIC, PROBE_CLASS, "recordExtTypeInitialization", "()V", false);
        for (final String name : new String[] {"LINEAR", "ELLIPSE", "SNS_CURVE"}) {
            clinit.visitTypeInsn(NEW, EXT_TYPE);
            clinit.visitInsn(DUP);
            clinit.visitMethodInsn(INVOKESPECIAL, EXT_TYPE, "<init>", "()V", false);
            clinit.visitFieldInsn(PUTSTATIC, EXT_TYPE, name, desc);
        }
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureBinding() {
        final ClassWriter writer = writer();
        final String paramGuidDesc = "L" + PARAMETER_GUID + ";";
        final String extTypeDesc = "L" + EXT_TYPE + ";";
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, BINDING, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "guid", paramGuidDesc, null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "type", extTypeDesc, null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "scale", "F", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "insertPoints", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "keys", "Ljava/util/List;", null, null).visitEnd();
        emitDefaultCtor(writer);
        emitFieldGetter(writer, BINDING, "getParameterGuid", "guid", paramGuidDesc);
        emitFieldGetter(writer, BINDING, "getExtendedInterpolationType", "type", extTypeDesc);
        emitFieldGetter(writer, BINDING, "getExtendedInterpolationScale", "scale", "F");
        emitFieldGetter(writer, BINDING, "getInsertPointCount", "insertPoints", "I");
        emitFieldGetter(writer, BINDING, "getKeys", "keys", "Ljava/util/List;");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureGrid() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, GRID, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "bindings", "Ljava/util/List;", null, null)
                .visitEnd();
        emitDefaultCtor(writer);
        emitFieldGetter(writer, GRID, "getKeyformBindings", "bindings", "Ljava/util/List;");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureGuid() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC, GUID, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "id", "Ljava/lang/String;", null, null).visitEnd();
        emitDefaultCtor(writer);

        final MethodVisitor eq = writer.visitMethod(ACC_PUBLIC, "equals", "(Ljava/lang/Object;)Z", null, null);
        eq.visitCode();
        final Label notSame = new Label();
        final Label notInstance = new Label();
        eq.visitVarInsn(ALOAD, 0);
        eq.visitVarInsn(ALOAD, 1);
        eq.visitJumpInsn(IF_ACMPNE, notSame);
        eq.visitInsn(ICONST_1);
        eq.visitInsn(IRETURN);
        eq.visitLabel(notSame);
        eq.visitVarInsn(ALOAD, 1);
        eq.visitTypeInsn(INSTANCEOF, GUID);
        eq.visitJumpInsn(IFEQ, notInstance);
        eq.visitVarInsn(ALOAD, 0);
        eq.visitFieldInsn(GETFIELD, GUID, "id", "Ljava/lang/String;");
        eq.visitVarInsn(ALOAD, 1);
        eq.visitTypeInsn(CHECKCAST, GUID);
        eq.visitFieldInsn(GETFIELD, GUID, "id", "Ljava/lang/String;");
        eq.visitMethodInsn(
                INVOKESTATIC, "java/util/Objects", "equals", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
        eq.visitInsn(IRETURN);
        eq.visitLabel(notInstance);
        eq.visitInsn(ICONST_0);
        eq.visitInsn(IRETURN);
        eq.visitMaxs(0, 0);
        eq.visitEnd();

        final MethodVisitor hc = writer.visitMethod(ACC_PUBLIC, "hashCode", "()I", null, null);
        hc.visitCode();
        hc.visitVarInsn(ALOAD, 0);
        hc.visitFieldInsn(GETFIELD, GUID, "id", "Ljava/lang/String;");
        hc.visitMethodInsn(INVOKESTATIC, "java/util/Objects", "hashCode", "(Ljava/lang/Object;)I", false);
        hc.visitInsn(IRETURN);
        hc.visitMaxs(0, 0);
        hc.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureDeformerGuidCompanion() {
        final ClassWriter writer = writer();
        final String deformerGuidDesc = "L" + DEFORMER_GUID + ";";
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, DEFORMER_GUID_COMPANION, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "root", deformerGuidDesc, null, null).visitEnd();
        emitDefaultCtor(writer);
        emitFieldGetter(
                writer,
                DEFORMER_GUID_COMPANION,
                OptimizationCommonHostNames.GUID_ROOT_ACCESSOR,
                "root",
                deformerGuidDesc);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureDeformerGuid() {
        final ClassWriter writer = writer();
        final String companionDesc = "L" + DEFORMER_GUID_COMPANION + ";";
        final String deformerGuidDesc = "L" + DEFORMER_GUID + ";";
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, DEFORMER_GUID, null, GUID, null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "Companion", companionDesc, null, null)
                .visitEnd();
        final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, GUID, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor clinit = writer.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitMethodInsn(INVOKESTATIC, PROBE_CLASS, "recordDeformerGuidInitialization", "()V", false);
        clinit.visitTypeInsn(NEW, DEFORMER_GUID);
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, DEFORMER_GUID, "<init>", "()V", false);
        clinit.visitInsn(DUP);
        clinit.visitLdcInsn("ROOT");
        clinit.visitFieldInsn(PUTFIELD, GUID, "id", "Ljava/lang/String;");
        clinit.visitVarInsn(ASTORE, 0);
        clinit.visitTypeInsn(NEW, DEFORMER_GUID_COMPANION);
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, DEFORMER_GUID_COMPANION, "<init>", "()V", false);
        clinit.visitInsn(DUP);
        clinit.visitVarInsn(ALOAD, 0);
        clinit.visitFieldInsn(PUTFIELD, DEFORMER_GUID_COMPANION, "root", deformerGuidDesc);
        clinit.visitFieldInsn(PUTSTATIC, DEFORMER_GUID, "Companion", companionDesc);
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureForm() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, FORM, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "editVersionCalls", "I", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC, "editVersion", "I", null, null).visitEnd();
        emitDefaultCtor(writer);
        final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, "getEditVersion", "()I", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, FORM, "editVersionCalls", "I");
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IADD);
        mv.visitFieldInsn(PUTSTATIC, FORM, "editVersionCalls", "I");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, FORM, "editVersion", "I");
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureModelSource() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, MODEL_SOURCE, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "getObjectCalls", "I", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC, "objects", "Ljava/util/Map;", null, null).visitEnd();
        emitDefaultCtor(writer);
        final MethodVisitor getObj =
                writer.visitMethod(ACC_PUBLIC, "getObject", "(L" + GUID + ";Z)L" + CONTROLLABLE + ";", null, null);
        getObj.visitCode();
        getObj.visitFieldInsn(GETSTATIC, MODEL_SOURCE, "getObjectCalls", "I");
        getObj.visitInsn(ICONST_1);
        getObj.visitInsn(IADD);
        getObj.visitFieldInsn(PUTSTATIC, MODEL_SOURCE, "getObjectCalls", "I");
        final Label nonNull = new Label();
        getObj.visitVarInsn(ALOAD, 0);
        getObj.visitFieldInsn(GETFIELD, MODEL_SOURCE, "objects", "Ljava/util/Map;");
        getObj.visitJumpInsn(IFNONNULL, nonNull);
        getObj.visitInsn(ACONST_NULL);
        getObj.visitInsn(ARETURN);
        getObj.visitLabel(nonNull);
        getObj.visitVarInsn(ALOAD, 0);
        getObj.visitFieldInsn(GETFIELD, MODEL_SOURCE, "objects", "Ljava/util/Map;");
        getObj.visitVarInsn(ALOAD, 1);
        getObj.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        getObj.visitTypeInsn(CHECKCAST, CONTROLLABLE);
        getObj.visitInsn(ARETURN);
        getObj.visitMaxs(0, 0);
        getObj.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureControllable() {
        final ClassWriter writer = writer();
        final String gridDesc = "L" + GRID + ";";
        final String partGuidDesc = "L" + PART_GUID + ";";
        final String deformerGuidDesc = "L" + DEFORMER_GUID + ";";
        final String modelSourceDesc = "L" + MODEL_SOURCE + ";";
        final String listDesc = "L" + CARRAY_LIST + ";";
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, CONTROLLABLE, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "grid", gridDesc, null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "parentGuid", partGuidDesc, null, null).visitEnd();
        writer.visitField(ACC_PUBLIC, "targetDeformerGuid", deformerGuidDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC, "modelSource", modelSourceDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC, "keyforms", listDesc, null, null).visitEnd();
        emitDefaultCtor(writer);
        emitStaticGetter(writer, CONTROLLABLE, "getKeyformGridSource", "grid", gridDesc);
        emitFieldGetter(writer, CONTROLLABLE, "getParentGuid", "parentGuid", partGuidDesc);
        emitFieldGetter(writer, CONTROLLABLE, "getTargetDeformerGuid", "targetDeformerGuid", deformerGuidDesc);
        emitFieldGetter(writer, CONTROLLABLE, "getModelSource", "modelSource", modelSourceDesc);
        emitFieldGetter(writer, CONTROLLABLE, "getKeyforms", "keyforms", listDesc);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureMorphSet() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, MORPH_SET, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "enabled", "Z", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "needsSetup", "Z", null, null)
                .visitEnd();
        emitDefaultCtor(writer);
        emitStaticGetter(writer, MORPH_SET, "isExtendedInterpolationEnabled", "enabled", "Z");
        emitStaticGetter(writer, MORPH_SET, "isNeedSetupFormStructure", "needsSetup", "Z");
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Minimal extension fixture exposing the reviewed incremental entry and parity getters. */
    private static byte[] fixtureExtension() {
        final ClassWriter writer = writer();
        writer.visit(V17, ACC_PUBLIC | ACC_FINAL, EXTENSION, null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "updates", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "lastForce", "I", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "rebuilds", "Z", null, null).visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "throwsOnUpdate", "Z", null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "enabledFlag", "Z", null, null)
                .visitEnd();
        final String controllableDesc = "L" + CONTROLLABLE + ";";
        final String gridDesc = "L" + GRID + ";";
        final String listDesc = "L" + CARRAY_LIST + ";";
        final String morphSetDesc = "L" + MORPH_SET + ";";
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "ownerObj", controllableDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "rebuiltGridObj", gridDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "normalForms", listDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "morphForms", listDesc, null, null)
                .visitEnd();
        writer.visitField(ACC_PUBLIC | ACC_STATIC, "morphSetObj", morphSetDesc, null, null)
                .visitEnd();

        emitDefaultCtor(writer);
        emitStaticGetter(writer, EXTENSION, "isExtendedInterpolationEnabled", "enabledFlag", "Z");
        emitStaticGetter(writer, EXTENSION, "getOwner", "ownerObj", controllableDesc);
        emitStaticGetter(writer, EXTENSION, "getExtendedKeyformGridSource", "rebuiltGridObj", gridDesc);
        emitStaticGetter(writer, EXTENSION, "getNormalExtendedKeyforms", "normalForms", listDesc);
        emitStaticGetter(writer, EXTENSION, "getMorphTargetExtendedKeyforms", "morphForms", listDesc);
        emitStaticGetter(writer, EXTENSION, "getExtendedKeyformMorphTargetSet", "morphSetObj", morphSetDesc);

        final MethodVisitor update = writer.visitMethod(ACC_PUBLIC, "updateInterpolatedForms", "(Z)Z", null, null);
        update.visitCode();
        final Label noThrow = new Label();
        update.visitFieldInsn(GETSTATIC, EXTENSION, "throwsOnUpdate", "Z");
        update.visitJumpInsn(IFEQ, noThrow);
        update.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        update.visitInsn(DUP);
        update.visitLdcInsn("boom");
        update.visitMethodInsn(
                INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        update.visitInsn(ATHROW);
        update.visitLabel(noThrow);
        update.visitFieldInsn(GETSTATIC, EXTENSION, "updates", "I");
        update.visitInsn(ICONST_1);
        update.visitInsn(IADD);
        update.visitFieldInsn(PUTSTATIC, EXTENSION, "updates", "I");
        update.visitVarInsn(ILOAD, 1);
        update.visitInsn(ICONST_1);
        update.visitInsn(IAND);
        update.visitFieldInsn(PUTSTATIC, EXTENSION, "lastForce", "I");
        update.visitFieldInsn(GETSTATIC, EXTENSION, "rebuilds", "Z");
        update.visitInsn(IRETURN);
        update.visitMaxs(0, 0);
        update.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
