package dev.turboism.mapping.verification.contract;

import dev.turboism.internal.Requirements;
import java.util.Objects;

/**
 * A single exact class/member selector to verify against JAR metadata.
 *
 * @param mappingId the mapping id
 * @param alias the alias
 * @param kind the kind
 * @param ownerInternalName the owner internal name
 * @param memberName the member name
 * @param descriptor the descriptor
 * @param requiredAccessFlags the required access flags
 * @param forbiddenAccessFlags the forbidden access flags
 */
public record StaticSelector(
        String mappingId,
        String alias,
        Kind kind,
        String ownerInternalName,
        String memberName,
        String descriptor,
        int requiredAccessFlags,
        int forbiddenAccessFlags) {

    /** Access public. */
    public static final int ACCESS_PUBLIC = 0x0001;
    /** JVM {@code ACC_PRIVATE} access flag. */
    public static final int ACCESS_PRIVATE = 0x0002;
    /** JVM {@code ACC_PROTECTED} access flag. */
    public static final int ACCESS_PROTECTED = 0x0004;

    /** Access static. */
    public static final int ACCESS_STATIC = 0x0008;

    /**
     * Creates a new {@code StaticSelector} instance.
     *
     * @param mappingId the mapping id
     * @param alias the alias
     * @param kind the kind
     * @param ownerInternalName the owner internal name
     * @param memberName the member name
     * @param descriptor the descriptor
     * @param requiredAccessFlags the required access flags
     * @param forbiddenAccessFlags the forbidden access flags
     */
    public StaticSelector {
        mappingId = Requirements.text(mappingId, "mappingId");
        alias = Requirements.text(alias, "alias");
        kind = Objects.requireNonNull(kind, "kind");
        ownerInternalName = requireInternalName(ownerInternalName);
        // INHERITS pins a direct declared ancestor in memberName instead of a
        // member/descriptor pair; CLASS keeps both empty as before.
        memberName = kind == Kind.CLASS ? "" : Requirements.text(memberName, "memberName");
        descriptor = kind == Kind.CLASS || kind == Kind.INHERITS ? "" : Requirements.text(descriptor, "descriptor");
        if (kind == Kind.INHERITS) {
            memberName = requireInternalName(memberName);
        }
        if (kind == Kind.CONSTRUCTOR && !"<init>".equals(memberName)) {
            throw new IllegalArgumentException("constructor selector memberName must be <init>");
        }
        if (requiredAccessFlags < 0 || forbiddenAccessFlags < 0) {
            throw new IllegalArgumentException("access flags must not be negative");
        }
        if ((requiredAccessFlags & forbiddenAccessFlags) != 0) {
            throw new IllegalArgumentException("required and forbidden access flags must not overlap");
        }
    }

    /**
     * Selector for a class, using the alias as its mapping id.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @return the exact selector
     */
    public static StaticSelector classSelector(final String alias, final String ownerInternalName) {
        return classSelector(alias, alias, ownerInternalName);
    }

    /**
     * Selector for a class.
     *
     * @param mappingId mapping-pack identity this selector came from
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @return the exact selector
     */
    public static StaticSelector classSelector(
            final String mappingId, final String alias, final String ownerInternalName) {
        return new StaticSelector(mappingId, alias, Kind.CLASS, ownerInternalName, "", "", 0, 0);
    }

    /**
     * Selector pinning that {@code ownerInternalName} directly extends or
     * implements {@code ancestorInternalName}.
     *
     * @param mappingId mapping-pack identity this selector came from
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the class under test
     * @param ancestorInternalName JVM internal name of the required direct
     *     superclass or interface
     * @return the inheritance selector
     */
    public static StaticSelector inheritsFrom(
            final String mappingId,
            final String alias,
            final String ownerInternalName,
            final String ancestorInternalName) {
        return new StaticSelector(mappingId, alias, Kind.INHERITS, ownerInternalName, ancestorInternalName, "", 0, 0);
    }

    /**
     * Selector for an instance method, with no required access flags.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @return the exact selector
     */
    public static StaticSelector method(
            final String alias, final String ownerInternalName, final String memberName, final String descriptor) {
        return method(alias, alias, ownerInternalName, memberName, descriptor, 0);
    }

    /**
     * Selector for an instance method. Static members are rejected.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector method(
            final String alias,
            final String ownerInternalName,
            final String memberName,
            final String descriptor,
            final int requiredAccessFlags) {
        return method(alias, alias, ownerInternalName, memberName, descriptor, requiredAccessFlags);
    }

    /**
     * Selector for an instance method with an explicit mapping id. Static members are
     * rejected, so an instance selector can never silently bind a static member.
     *
     * @param mappingId mapping-pack identity this selector came from
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector method(
            final String mappingId,
            final String alias,
            final String ownerInternalName,
            final String memberName,
            final String descriptor,
            final int requiredAccessFlags) {
        return new StaticSelector(
                mappingId,
                alias,
                Kind.METHOD,
                ownerInternalName,
                memberName,
                descriptor,
                requiredAccessFlags,
                ACCESS_STATIC);
    }

    /**
     * Selector for a static method, using the alias as its mapping id.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector staticMethod(
            final String alias,
            final String ownerInternalName,
            final String memberName,
            final String descriptor,
            final int requiredAccessFlags) {
        return staticMethod(alias, alias, ownerInternalName, memberName, descriptor, requiredAccessFlags);
    }

    /**
     * Selector for a static method. {@code ACC_STATIC} is required, not merely allowed.
     *
     * @param mappingId mapping-pack identity this selector came from
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector staticMethod(
            final String mappingId,
            final String alias,
            final String ownerInternalName,
            final String memberName,
            final String descriptor,
            final int requiredAccessFlags) {
        return new StaticSelector(
                mappingId,
                alias,
                Kind.METHOD,
                ownerInternalName,
                memberName,
                descriptor,
                requiredAccessFlags | ACCESS_STATIC,
                0);
    }

    /**
     * Selector for a constructor.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector constructor(
            final String alias,
            final String ownerInternalName,
            final String descriptor,
            final int requiredAccessFlags) {
        return new StaticSelector(
                alias,
                alias,
                Kind.CONSTRUCTOR,
                ownerInternalName,
                "<init>",
                descriptor,
                requiredAccessFlags,
                ACCESS_STATIC);
    }

    /**
     * Selector for a field.
     *
     * @param alias stable alias callers resolve this selector by
     * @param ownerInternalName JVM internal name of the declaring class
     * @param memberName the member's exact name in the host artifact
     * @param descriptor the member's exact JVM descriptor
     * @param requiredAccessFlags access flags the member must carry
     * @return the exact selector
     */
    public static StaticSelector field(
            final String alias,
            final String ownerInternalName,
            final String memberName,
            final String descriptor,
            final int requiredAccessFlags) {
        return new StaticSelector(
                alias, alias, Kind.FIELD, ownerInternalName, memberName, descriptor, requiredAccessFlags, 0);
    }

    private static String requireInternalName(final String value) {
        final String internalName = Requirements.text(value, "ownerInternalName");
        if (internalName.startsWith("/")
                || internalName.endsWith("/")
                || internalName.contains(".")
                || internalName.contains("..")) {
            throw new IllegalArgumentException("ownerInternalName must be a JVM internal name");
        }
        return internalName;
    }

    /** Which kind of host member a selector pins. */
    public enum Kind {
        /** A host class. */
        CLASS,
        /** A host constructor. */
        CONSTRUCTOR,
        /** A host method, pinned by name and descriptor. */
        METHOD,
        /** A host field. */
        FIELD,
        /**
         * A direct declared ancestor of the owner class: {@code memberName}
         * carries the superclass or interface internal name the owner must
         * directly extend or implement.
         */
        INHERITS
    }
}
