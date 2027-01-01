package dev.turboism.mapping.verification.contract;

/**
 * Verdict for one selector. {@code VERIFIED_STATIC} is the only passing
 * value; the rest distinguish a wrong artifact, an absent class or member,
 * a member whose descriptor or access flags differ from the reviewed one, a
 * declared ancestor that does not match, a duplicated alias in the request,
 * and an unparsable class file.
 */
public enum StaticVerificationStatus {
    /** Verified static. */
    VERIFIED_STATIC,
    /** Artifact mismatch. */
    ARTIFACT_MISMATCH,
    /** Class missing. */
    CLASS_MISSING,
    /** Member missing. */
    MEMBER_MISSING,
    /** Descriptor mismatch. */
    DESCRIPTOR_MISMATCH,
    /** Access mismatch. */
    ACCESS_MISMATCH,
    /** The declared superclass or interface does not match the selector. */
    SUPERTYPE_MISMATCH,
    /** Duplicate alias. */
    DUPLICATE_ALIAS,
    /** Invalid class file. */
    INVALID_CLASS_FILE
}
