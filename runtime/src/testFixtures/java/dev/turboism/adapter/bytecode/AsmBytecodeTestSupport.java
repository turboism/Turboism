package dev.turboism.adapter.bytecode;

import dev.turboism.mapping.verification.contract.StaticSelector;

/**
 * Test-fixture facade exposing {@link AsmBytecodeVerificationSupport} to cross-module test suites
 * (such as {@code :bootstrap}) without declaring ASM dependencies outside
 * {@code :runtime:implementation}.
 */
public final class AsmBytecodeTestSupport {

    private AsmBytecodeTestSupport() {}

    /**
     * Verifies structural ASM bytecode legality: full constant pool, frame expansion, method
     * instructions, exception tables, and round-trip serialization.
     *
     * @param classBytes rewritten class bytes to verify
     * @param expectedOwner expected JVM internal class name
     * @param context diagnostic label included in failure messages
     */
    public static void assertValidAsmBytecode(
            final byte[] classBytes, final String expectedOwner, final String context) {
        AsmBytecodeVerificationSupport.verifyBytecodeLegality(classBytes, expectedOwner, context);
    }

    /**
     * Counts {@code INVOKESTATIC} call sites inside the method identified by {@code methodSelector}
     * that target {@code helperSelector}.
     *
     * @param classBytes class bytecode to inspect
     * @param methodSelector selector identifying the enclosing method
     * @param helperSelector selector identifying the static helper target
     * @return number of matching {@code INVOKESTATIC} instructions
     */
    public static int countStaticHelperCalls(
            final byte[] classBytes, final StaticSelector methodSelector, final StaticSelector helperSelector) {
        return AsmBytecodeVerificationSupport.countStaticHelperCalls(
                classBytes,
                methodSelector.memberName(),
                methodSelector.descriptor(),
                helperSelector.ownerInternalName(),
                helperSelector.memberName(),
                helperSelector.descriptor());
    }
}
