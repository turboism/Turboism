package dev.turboism.bootstrap.installer.modelupdate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ModelUpdateDependencyVerifierTest {

    private static final String UNMODIFIABLE = "test-dep unmodifiable";
    private static final String ABSENT = "test-dep inspection absent";
    private static final String BODY_CHANGED_PREFIX = "test-dep body changed: ";
    private static final String ABSTRACT_ABSENT_PREFIX = "abstract test-dep absent or concrete: ";

    private static final ModelUpdateDependencyVerifier VERIFIER =
            new ModelUpdateDependencyVerifier(UNMODIFIABLE, ABSENT, BODY_CHANGED_PREFIX, ABSTRACT_ABSENT_PREFIX);

    private record TestDep(String owner, String name, String descriptor) {}

    public static class ConcreteFixture {
        public int value() {
            return 42;
        }
    }

    public static class DriftedFixture {
        public int value() {
            return 99;
        }
    }

    public abstract static class AbstractFixture {
        public abstract int compute(int input);

        public int concreteMethod(final int input) {
            return input + 1;
        }
    }

    @Test
    void collectPrecaptureTargetsDeduplicatesPreservesOrderAndFiltersUnmodifiableOrMissing() {
        final Set<Class<?>> modifiable = Set.of(ConcreteFixture.class, AbstractFixture.class);
        final ClassLoader loader = ModelUpdateDependencyVerifierTest.class.getClassLoader();

        final List<TestDep> deps = List.of(
                new TestDep(internalName(AbstractFixture.class), "compute", "(I)I"),
                new TestDep(internalName(DriftedFixture.class), "value", "()I"),
                new TestDep("dev/turboism/bootstrap/installer/modelupdate/DoesNotExistFixture", "missing", "()V"),
                new TestDep(internalName(ConcreteFixture.class), "value", "()I"),
                new TestDep(internalName(AbstractFixture.class), "concreteMethod", "(I)I"),
                new TestDep(internalName(ConcreteFixture.class), "value", "()I"));

        final Collection<Class<?>> result = ModelUpdateDependencyVerifier.collectPrecaptureTargets(
                deps,
                TestDep::owner,
                owner -> {
                    try {
                        return Class.forName(owner.replace('/', '.'), false, loader);
                    } catch (ClassNotFoundException missing) {
                        return null;
                    }
                },
                (targets, type) -> {
                    if (type != null && modifiable.contains(type)) {
                        targets.add(type);
                    }
                });

        assertTrue(result instanceof LinkedHashSet, "pre-capture targets must preserve LinkedHashSet order");
        assertEquals(List.of(AbstractFixture.class, ConcreteFixture.class), new ArrayList<>(result));
    }

    @Test
    void verifyMethodPassesWhenConcreteBodyMatchesAndReusesCaches() throws Exception {
        final byte[] concreteBytes = classBytes(ConcreteFixture.class);
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        observed.put(ConcreteFixture.class, concreteBytes);
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        referenceBytesByType.put(ConcreteFixture.class, concreteBytes);
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();

        assertDoesNotThrow(() -> VERIFIER.verifyMethod(
                null,
                ConcreteFixture.class,
                "value",
                "()I",
                observed,
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType));
        assertTrue(referenceShapesByType.containsKey(ConcreteFixture.class));
        assertTrue(observedShapesByType.containsKey(ConcreteFixture.class));
    }

    @Test
    void verifyMethodRejectsBodyDriftWithConfiguredPrefix() throws Exception {
        final byte[] referenceBytes = classBytes(ConcreteFixture.class);
        final byte[] driftedObservedBytes = classBytes(DriftedFixture.class);
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        observed.put(ConcreteFixture.class, driftedObservedBytes);
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        referenceBytesByType.put(ConcreteFixture.class, referenceBytes);
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> VERIFIER.verifyMethod(
                        null,
                        ConcreteFixture.class,
                        "value",
                        "()I",
                        observed,
                        referenceBytesByType,
                        referenceShapesByType,
                        observedShapesByType));

        assertEquals(BODY_CHANGED_PREFIX + internalName(ConcreteFixture.class) + ".value", failure.getMessage());
    }

    @Test
    void verifyMethodFallsBackToVerifyAbstractWhenReferenceMethodHasNoBody() throws Exception {
        final byte[] abstractBytes = classBytes(AbstractFixture.class);
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        observed.put(AbstractFixture.class, abstractBytes);
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        referenceBytesByType.put(AbstractFixture.class, abstractBytes);
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();

        assertDoesNotThrow(() -> VERIFIER.verifyMethod(
                null,
                AbstractFixture.class,
                "compute",
                "(I)I",
                observed,
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType));

        final NoSuchMethodException missing = assertThrows(
                NoSuchMethodException.class,
                () -> VERIFIER.verifyMethod(
                        null,
                        AbstractFixture.class,
                        "absentMethod",
                        "()V",
                        observed,
                        referenceBytesByType,
                        referenceShapesByType,
                        observedShapesByType));
        assertEquals(
                ABSTRACT_ABSENT_PREFIX + AbstractFixture.class.getName() + ".absentMethod()V", missing.getMessage());
    }

    @Test
    void verifyAbstractAcceptsAbstractAndRejectsConcreteOrAbsentMethods() {
        assertDoesNotThrow(() -> VERIFIER.verifyAbstract(AbstractFixture.class, "compute", "(I)I"));

        final NoSuchMethodException concrete = assertThrows(
                NoSuchMethodException.class,
                () -> VERIFIER.verifyAbstract(AbstractFixture.class, "concreteMethod", "(I)I"));
        assertEquals(
                ABSTRACT_ABSENT_PREFIX + AbstractFixture.class.getName() + ".concreteMethod(I)I",
                concrete.getMessage());

        final NoSuchMethodException wrongDescriptor = assertThrows(
                NoSuchMethodException.class, () -> VERIFIER.verifyAbstract(AbstractFixture.class, "compute", "()I"));
        assertEquals(
                ABSTRACT_ABSENT_PREFIX + AbstractFixture.class.getName() + ".compute()I", wrongDescriptor.getMessage());

        final NoSuchMethodException absent = assertThrows(
                NoSuchMethodException.class, () -> VERIFIER.verifyAbstract(AbstractFixture.class, "missing", "()V"));
        assertEquals(ABSTRACT_ABSENT_PREFIX + AbstractFixture.class.getName() + ".missing()V", absent.getMessage());
    }

    @Test
    void captureAndVerifyDependenciesBatchCapturesAndReportsUnmodifiableOrAbsent() throws Exception {
        final Map<Class<?>, byte[]> referenceBytes = Map.of(
                ConcreteFixture.class, classBytes(ConcreteFixture.class),
                AbstractFixture.class, classBytes(AbstractFixture.class));
        final List<TestDep> deps = List.of(
                new TestDep(internalName(ConcreteFixture.class), "value", "()I"),
                new TestDep(internalName(AbstractFixture.class), "compute", "(I)I"));

        final ModelUpdateDependencyVerifier.VerificationSource okSource =
                source(Set.of(ConcreteFixture.class, AbstractFixture.class), referenceBytes, referenceBytes);
        final Map<Class<?>, byte[]> referenceCache = new HashMap<>();
        assertDoesNotThrow(() -> VERIFIER.captureAndVerifyDependencies(
                okSource, deps, TestDep::owner, TestDep::name, TestDep::descriptor, referenceCache));
        assertTrue(referenceCache.containsKey(ConcreteFixture.class));
        assertTrue(referenceCache.containsKey(AbstractFixture.class));

        final ModelUpdateDependencyVerifier.VerificationSource unmodifiableSource =
                source(Set.of(ConcreteFixture.class), referenceBytes, referenceBytes);
        final IllegalStateException unmodifiableFailure = assertThrows(
                IllegalStateException.class,
                () -> VERIFIER.captureAndVerifyDependencies(
                        unmodifiableSource, deps, TestDep::owner, TestDep::name, TestDep::descriptor, new HashMap<>()));
        assertEquals(UNMODIFIABLE, unmodifiableFailure.getMessage());

        final ModelUpdateDependencyVerifier.VerificationSource absentSource = source(
                Set.of(ConcreteFixture.class, AbstractFixture.class),
                referenceBytes,
                Map.of(ConcreteFixture.class, classBytes(ConcreteFixture.class)));
        final IllegalStateException absentFailure = assertThrows(
                IllegalStateException.class,
                () -> VERIFIER.captureAndVerifyDependencies(
                        absentSource, deps, TestDep::owner, TestDep::name, TestDep::descriptor, new HashMap<>()));
        assertEquals(ABSENT, absentFailure.getMessage());
    }

    private static ModelUpdateDependencyVerifier.VerificationSource source(
            final Set<Class<?>> modifiable,
            final Map<Class<?>, byte[]> referenceBytesByType,
            final Map<Class<?>, byte[]> observedBytesByType) {
        final ClassLoader loader = ModelUpdateDependencyVerifierTest.class.getClassLoader();
        return ModelUpdateDependencyVerifier.VerificationSource.of(
                internalName -> Class.forName(internalName.replace('/', '.'), false, loader),
                type -> {
                    final byte[] bytes = referenceBytesByType.get(type);
                    if (bytes == null) {
                        throw new IllegalArgumentException("missing reference bytes for " + type.getName());
                    }
                    return bytes;
                },
                (types, unmodifiableMessage, absentMessage) -> {
                    final Map<Class<?>, byte[]> captured = new LinkedHashMap<>();
                    for (final Class<?> type : types) {
                        if (!modifiable.contains(type)) {
                            throw new IllegalStateException(unmodifiableMessage);
                        }
                        final byte[] bytes = observedBytesByType.get(type);
                        if (bytes == null) {
                            throw new IllegalStateException(absentMessage);
                        }
                        captured.put(type, bytes);
                    }
                    return captured;
                },
                (type, unmodifiableMessage, absentMessage) -> {
                    if (!modifiable.contains(type)) {
                        throw new IllegalStateException(unmodifiableMessage);
                    }
                    final byte[] bytes = observedBytesByType.get(type);
                    if (bytes == null) {
                        throw new IllegalStateException(absentMessage);
                    }
                    return bytes;
                });
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] classBytes(final Class<?> type) throws Exception {
        final String resource = "/" + internalName(type) + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing class bytes for " + type.getName());
            }
            return in.readAllBytes();
        }
    }
}
