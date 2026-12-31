package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Shared helper for dependency pre-capture, batch bytecode capture, {@link ReviewedMethodShape}
 * verification, and abstract-method reflection checks across model-update hook installers.
 */
public final class ModelUpdateDependencyVerifier {

    /**
     * Functional loader for attested host classes.
     *
     * @param <T> input key type
     * @param <R> loaded result type
     */
    @FunctionalInterface
    public interface CheckedFunction<T, R> {

        /**
         * Applies this function to the given argument.
         *
         * @param value input argument
         * @return computed result
         * @throws Exception if the operation fails
         */
        R apply(T value) throws Exception;
    }

    /**
     * Functional batch bytecode capture operation.
     */
    @FunctionalInterface
    public interface BatchCapture {

        /**
         * Captures loaded bytecode for a collection of classes in one retransformation.
         *
         * @param types classes whose loaded bytes should be observed
         * @param unmodifiableMessage failure message when any class cannot be retransformed
         * @param absentMessage failure message when any class is not observed
         * @return observed bytes keyed by class
         * @throws Exception if capture fails
         */
        Map<Class<?>, byte[]> capture(Collection<Class<?>> types, String unmodifiableMessage, String absentMessage)
                throws Exception;
    }

    /**
     * Functional single-class bytecode capture operation.
     */
    @FunctionalInterface
    public interface SingleCapture {

        /**
         * Captures loaded bytecode for a single class.
         *
         * @param type class whose loaded bytes should be observed
         * @param unmodifiableMessage failure message when the class cannot be retransformed
         * @param absentMessage failure message when the class is not observed
         * @return observed bytes for {@code type}
         * @throws Exception if capture fails
         */
        byte[] capture(Class<?> type, String unmodifiableMessage, String absentMessage) throws Exception;
    }

    /**
     * Host-class loading, reference-byte lookup, and live bytecode capture seam supplied by an
     * installer so this sub-package remains acyclic with {@code dev.turboism.bootstrap}.
     */
    public interface VerificationSource {

        /**
         * Loads and attests a host class by its JVM internal name.
         *
         * @param internalName JVM internal class name
         * @return loaded and attested host class
         * @throws Exception if loading or attestation fails
         */
        Class<?> load(String internalName) throws Exception;

        /**
         * Reads official reference bytes for an attested host class.
         *
         * @param type attested host class
         * @return reference class bytes from the admitted artifact
         * @throws Exception if the class entry cannot be read
         */
        byte[] referenceBytes(Class<?> type) throws Exception;

        /**
         * Batch-captures loaded bytes for all requested dependency owners.
         *
         * @param types dependency owner classes to observe
         * @param unmodifiableMessage failure message when any class cannot be retransformed
         * @param absentMessage failure message when any class is not observed
         * @return observed bytes keyed by class
         * @throws Exception if capture fails
         */
        Map<Class<?>, byte[]> captureLoadedBytes(
                Collection<Class<?>> types, String unmodifiableMessage, String absentMessage) throws Exception;

        /**
         * Captures loaded bytes for a single dependency owner.
         *
         * @param type dependency owner class to observe
         * @param unmodifiableMessage failure message when the class cannot be retransformed
         * @param absentMessage failure message when the class is not observed
         * @return observed bytes for {@code type}
         * @throws Exception if capture fails
         */
        byte[] captureLoadedBytes(Class<?> type, String unmodifiableMessage, String absentMessage) throws Exception;

        /**
         * Creates a {@link VerificationSource} from explicit functional delegates.
         *
         * @param loader host class loader/attester
         * @param referenceBytes reference bytecode reader
         * @param batchCapture batch loaded-bytecode observer
         * @param singleCapture single-class loaded-bytecode observer
         * @return composed verification source
         */
        static VerificationSource of(
                final CheckedFunction<String, Class<?>> loader,
                final CheckedFunction<Class<?>, byte[]> referenceBytes,
                final BatchCapture batchCapture,
                final SingleCapture singleCapture) {
            Objects.requireNonNull(loader, "loader");
            Objects.requireNonNull(referenceBytes, "referenceBytes");
            Objects.requireNonNull(batchCapture, "batchCapture");
            Objects.requireNonNull(singleCapture, "singleCapture");
            return new VerificationSource() {
                @Override
                public Class<?> load(final String internalName) throws Exception {
                    return loader.apply(internalName);
                }

                @Override
                public byte[] referenceBytes(final Class<?> type) throws Exception {
                    return referenceBytes.apply(type);
                }

                @Override
                public Map<Class<?>, byte[]> captureLoadedBytes(
                        final Collection<Class<?>> types, final String unmodifiableMessage, final String absentMessage)
                        throws Exception {
                    return batchCapture.capture(types, unmodifiableMessage, absentMessage);
                }

                @Override
                public byte[] captureLoadedBytes(
                        final Class<?> type, final String unmodifiableMessage, final String absentMessage)
                        throws Exception {
                    return singleCapture.capture(type, unmodifiableMessage, absentMessage);
                }
            };
        }
    }

    private final String unmodifiableMessage;
    private final String inspectionAbsentMessage;
    private final String bodyChangedPrefix;
    private final String abstractAbsentPrefix;

    /**
     * Creates a dependency verifier configured with installer-specific failure messages.
     *
     * @param unmodifiableMessage failure message when a dependency class cannot be retransformed
     * @param inspectionAbsentMessage failure message when loaded bytes for a dependency are not observed
     * @param bodyChangedPrefix prefix prepended when an observed concrete method body diverges from reference
     * @param abstractAbsentPrefix prefix prepended when an expected abstract method is missing or concrete
     */
    public ModelUpdateDependencyVerifier(
            final String unmodifiableMessage,
            final String inspectionAbsentMessage,
            final String bodyChangedPrefix,
            final String abstractAbsentPrefix) {
        this.unmodifiableMessage = Objects.requireNonNull(unmodifiableMessage, "unmodifiableMessage");
        this.inspectionAbsentMessage = Objects.requireNonNull(inspectionAbsentMessage, "inspectionAbsentMessage");
        this.bodyChangedPrefix = Objects.requireNonNull(bodyChangedPrefix, "bodyChangedPrefix");
        this.abstractAbsentPrefix = Objects.requireNonNull(abstractAbsentPrefix, "abstractAbsentPrefix");
    }

    /**
     * Collects modifiable dependency owner classes for phase-level pre-capture while preserving
     * {@link LinkedHashSet} insertion order and deduplicating repeated owners.
     *
     * @param <D> dependency descriptor element type
     * @param dependencies reviewed dependencies whose owners should be pre-captured
     * @param ownerExtractor extracts the JVM internal owner name from each dependency
     * @param classLoader resolves a JVM internal owner name without initializing it, or returns {@code null}
     * @param targetAdder filters and appends a resolved class into the target set
     * @return ordered, deduplicated collection of modifiable dependency owner classes
     */
    public static <D> Collection<Class<?>> collectPrecaptureTargets(
            final Collection<D> dependencies,
            final Function<D, String> ownerExtractor,
            final Function<String, Class<?>> classLoader,
            final BiConsumer<Collection<Class<?>>, Class<?>> targetAdder) {
        final Set<Class<?>> targets = new LinkedHashSet<>();
        for (final D dep : dependencies) {
            targetAdder.accept(targets, classLoader.apply(ownerExtractor.apply(dep)));
        }
        return targets;
    }

    /**
     * Functional method presence verifier for abstract dependencies when the owner is unloaded.
     */
    @FunctionalInterface
    public interface MethodVerifier {

        /**
         * Verifies that {@code owner.name+descriptor} exists.
         *
         * @param owner JVM internal class name
         * @param name exact method name
         * @param descriptor exact JVM method descriptor
         * @throws Exception when the method is missing or mismatched
         */
        void verify(String owner, String name, String descriptor) throws Exception;
    }

    /**
     * Verifies reviewed dependencies statically from raw JAR reference bytes without loading
     * unloaded host classes. Any dependency whose owner is already loaded under the host loader
     * also has its live bytes captured and compared against the attested reference shape.
     *
     * @param <D> dependency descriptor element type
     * @param loadedLookup returns the attested loaded class for an internal name, or {@code null} when unloaded
     * @param referenceReader reads official reference bytes by internal name without loading the class
     * @param batchCapture batch loaded-bytecode observer used only for already-loaded owners
     * @param methodVerifier verifies abstract method presence when {@link ReviewedMethodShape} reports no body
     * @param dependencies reviewed dependencies to verify
     * @param ownerExtractor extracts the JVM internal owner name from each dependency
     * @param nameExtractor extracts the method name from each dependency
     * @param descriptorExtractor extracts the JVM method descriptor from each dependency
     * @param referenceBytesByOwner cache of already-read reference class bytes, updated in place
     * @throws Exception if verification fails
     */
    public <D> void verifyDependencies(
            final CheckedFunction<String, Class<?>> loadedLookup,
            final CheckedFunction<String, byte[]> referenceReader,
            final BatchCapture batchCapture,
            final MethodVerifier methodVerifier,
            final Collection<D> dependencies,
            final Function<D, String> ownerExtractor,
            final Function<D, String> nameExtractor,
            final Function<D, String> descriptorExtractor,
            final Map<String, byte[]> referenceBytesByOwner)
            throws Exception {
        final Map<String, Class<?>> loadedByOwner = new HashMap<>();
        final List<Class<?>> loadedOwners = new ArrayList<>();
        for (final D dep : dependencies) {
            final String owner = ownerExtractor.apply(dep);
            if (!loadedByOwner.containsKey(owner)) {
                final Class<?> alreadyLoaded = loadedLookup.apply(owner);
                loadedByOwner.put(owner, alreadyLoaded);
                if (alreadyLoaded != null) {
                    loadedOwners.add(alreadyLoaded);
                }
            }
        }
        final Map<Class<?>, byte[]> observed = loadedOwners.isEmpty()
                ? Map.of()
                : batchCapture.capture(loadedOwners, unmodifiableMessage, inspectionAbsentMessage);
        final Map<String, ReviewedMethodShape.ClassShapes> referenceShapesByOwner = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        for (final D dep : dependencies) {
            final String owner = ownerExtractor.apply(dep);
            final String name = nameExtractor.apply(dep);
            final String descriptor = descriptorExtractor.apply(dep);
            ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByOwner.get(owner);
            if (referenceShapes == null) {
                byte[] referenceBytes = referenceBytesByOwner.get(owner);
                if (referenceBytes == null) {
                    referenceBytes = referenceReader.apply(owner);
                    referenceBytesByOwner.put(owner, referenceBytes);
                }
                referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
                referenceShapesByOwner.put(owner, referenceShapes);
            }
            final var expected = referenceShapes.read(name, descriptor);
            final Class<?> loadedType = loadedByOwner.get(owner);
            if (expected == null) {
                if (loadedType != null) {
                    verifyAbstract(loadedType, name, descriptor);
                } else {
                    methodVerifier.verify(owner, name, descriptor);
                }
                continue;
            }
            if (loadedType != null) {
                final byte[] actual = observed.get(loadedType);
                if (actual == null) {
                    throw new IllegalStateException(inspectionAbsentMessage + ": " + loadedType.getName());
                }
                ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(loadedType);
                if (observedShapes == null) {
                    observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
                    observedShapesByType.put(loadedType, observedShapes);
                }
                if (!expected.equals(observedShapes.read(name, descriptor))) {
                    throw new IllegalStateException(bodyChangedPrefix + owner + "." + name);
                }
            }
        }
    }

    /**
     * Batch-captures loaded bytes for all dependency owners and verifies every dependency method
     * against its attested reference bytecode or abstract declaration.
     *
     * @param <D> dependency descriptor element type
     * @param source host class loading, reference-byte lookup, and bytecode capture seam
     * @param dependencies reviewed dependencies to capture and verify
     * @param ownerExtractor extracts the JVM internal owner name from each dependency
     * @param nameExtractor extracts the method name from each dependency
     * @param descriptorExtractor extracts the JVM method descriptor from each dependency
     * @param referenceBytesByType cache of already-read reference class bytes, updated in place
     * @throws Exception if class loading, bytecode capture, or method verification fails
     */
    public <D> void captureAndVerifyDependencies(
            final VerificationSource source,
            final Collection<D> dependencies,
            final Function<D, String> ownerExtractor,
            final Function<D, String> nameExtractor,
            final Function<D, String> descriptorExtractor,
            final Map<Class<?>, byte[]> referenceBytesByType)
            throws Exception {
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        final List<Class<?>> dependencyOwners = new ArrayList<>(dependencies.size());
        for (final D dep : dependencies) {
            dependencyOwners.add(source.load(ownerExtractor.apply(dep)));
        }
        // One retransformation observes every dependency; verifying them one at a time paid one
        // retransformation per class.
        observed.putAll(source.captureLoadedBytes(dependencyOwners, unmodifiableMessage, inspectionAbsentMessage));
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        int index = 0;
        for (final D dep : dependencies) {
            verifyMethod(
                    source,
                    dependencyOwners.get(index++),
                    nameExtractor.apply(dep),
                    descriptorExtractor.apply(dep),
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
        }
    }

    void verifyMethod(
            final VerificationSource source,
            final Class<?> type,
            final String name,
            final String descriptor,
            final Map<Class<?>, byte[]> observed,
            final Map<Class<?>, byte[]> referenceBytesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType)
            throws Exception {
        byte[] actual = observed.get(type);
        if (actual == null) {
            actual = source.captureLoadedBytes(type, unmodifiableMessage, inspectionAbsentMessage);
            observed.put(type, actual);
        }
        final String owner = type.getName().replace('.', '/');
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByType.get(type);
        if (referenceShapes == null) {
            byte[] referenceBytes = referenceBytesByType.get(type);
            if (referenceBytes == null) {
                referenceBytes = source.referenceBytes(type);
                referenceBytesByType.put(type, referenceBytes);
            }
            referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
            referenceShapesByType.put(type, referenceShapes);
        }
        final var expected = referenceShapes.read(name, descriptor);
        if (expected == null) {
            // Abstract dependencies have no body to compare; the reviewed table pins the
            // signature and the loaded declaration must still be abstract on the attested class.
            verifyAbstract(type, name, descriptor);
            return;
        }
        ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(type);
        if (observedShapes == null) {
            observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
            observedShapesByType.put(type, observedShapes);
        }
        if (!expected.equals(observedShapes.read(name, descriptor))) {
            throw new IllegalStateException(bodyChangedPrefix + owner + "." + name);
        }
    }

    void verifyAbstract(final Class<?> type, final String name, final String descriptor) throws NoSuchMethodException {
        for (final Method method : type.getMethods()) {
            if (!method.getName().equals(name)) {
                continue;
            }
            final String actual = MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                    .descriptorString();
            if (actual.equals(descriptor) && Modifier.isAbstract(method.getModifiers())) {
                return;
            }
        }
        throw new NoSuchMethodException(abstractAbsentPrefix + type.getName() + "." + name + descriptor);
    }
}
