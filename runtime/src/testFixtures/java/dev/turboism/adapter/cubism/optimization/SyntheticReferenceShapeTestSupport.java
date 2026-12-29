package dev.turboism.adapter.cubism.optimization;

/**
 * Test-fixture bridge exposing {@link ReviewedMethodShape#allowSyntheticReferenceForTests()} to
 * cross-module test suites (such as {@code :bootstrap}) that construct minimal synthetic host
 * classes without reviewed Cubism JARs.
 */
public final class SyntheticReferenceShapeTestSupport {

    private SyntheticReferenceShapeTestSupport() {}

    /**
     * Allows synthetic reference bytes to bypass declared {@code expectedShape} comparison on the
     * current thread and child threads created while the returned scope is open.
     *
     * @return closeable scope that restores strict {@code expectedShape} enforcement
     */
    public static AutoCloseable allowSyntheticReferenceForTests() {
        return ReviewedMethodShape.allowSyntheticReferenceForTests();
    }

    /**
     * Returns the diagnostic count of {@link ReviewedMethodShape#inspectClass(byte[], String)}
     * fingerprint computations recorded in this JVM.
     *
     * @return cumulative fingerprint count
     */
    public static long fingerprintCountForTests() {
        return ReviewedMethodShape.fingerprintCountForTests();
    }
}
